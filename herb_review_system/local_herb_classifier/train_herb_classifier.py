"""
Train a herb image classifier from folder names under data_root.
Folder names: leading digits are stripped; folders sharing the same suffix merge into one class.

Example: 10白芍 and 12白芍 -> class 白芍.

Outputs: best_model.pt (state_dict), classes.json, training_log.json

Model choice: 使用 torchvision 预训练 EfficientNet-B2 / ResNet50 做迁移学习，数据效率与收敛
远好于从零手写的教学向仓库（如 https://github.com/ddsggcs/cv_learning_resnet50 ）。

环境: Windows 下用 **CMD** 可在本目录执行 install_pytorch_gpu_myenv.bat、run_train_myenv_gpu.bat
（myenv 路径 E:\\Other\\Work\\myenv）；PowerShell 用户仍可用 .ps1。脚本在 import torch 前加载与
basic_demo/cli_demo.py 相同的 CUDA DLL 路径。若仍失败，可安装 VC++ 2015–2022 x64 或使用 Dockerfile。

指标: summary.json 中 best_val_acc 为验证集 Top-1；best_val_mean_conf_when_correct 为
预测正确时模型对真实类别的平均 softmax 概率（可对照“置信度>90%”目标）。
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import math
import os
import platform
import random
import re
import sys
import time
from collections import Counter
from pathlib import Path

if sys.platform == "win32":
    _dll_stub = Path(__file__).resolve().parent / "windows_cuda_torch_dlls.py"
    if _dll_stub.is_file():
        _spec = importlib.util.spec_from_file_location("_herb_win_cuda_dlls", _dll_stub)
        if _spec and _spec.loader:
            _m = importlib.util.module_from_spec(_spec)
            _spec.loader.exec_module(_m)

import torch
import torch.nn as nn
from PIL import Image, ImageFile
from torch import amp
from torch.utils.data import DataLoader, Dataset, WeightedRandomSampler
from torchvision import models, transforms
from tqdm import tqdm

ImageFile.LOAD_TRUNCATED_IMAGES = True

IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".bmp", ".webp", ".gif"}


def strip_numeric_prefix(folder_name: str) -> str:
    return re.sub(r"^\d+", "", folder_name)


def collect_samples(data_root: Path) -> tuple[list[tuple[Path, int]], list[str]]:
    class_dirs: dict[str, list[Path]] = {}
    for child in sorted(data_root.iterdir()):
        if not child.is_dir():
            continue
        label = strip_numeric_prefix(child.name)
        class_dirs.setdefault(label, []).append(child)

    classes = sorted(class_dirs.keys())
    class_to_idx = {c: i for i, c in enumerate(classes)}
    samples: list[tuple[Path, int]] = []
    for label, dirs in class_dirs.items():
        idx = class_to_idx[label]
        for d in dirs:
            for p in d.rglob("*"):
                if p.is_file() and p.suffix.lower() in IMAGE_EXTS:
                    samples.append((p, idx))
    if not samples:
        raise SystemExit(f"No images under {data_root}")
    return samples, classes


class HerbImageDataset(Dataset):
    def __init__(self, items: list[tuple[Path, int]], transform) -> None:
        self.items = items
        self.transform = transform

    def __len__(self) -> int:
        return len(self.items)

    def __getitem__(self, i: int):
        path, y = self.items[i]
        img = Image.open(path).convert("RGB")
        return self.transform(img), y


def stratified_split(
    samples: list[tuple[Path, int]],
    val_ratio: float,
    seed: int,
) -> tuple[list[tuple[Path, int]], list[tuple[Path, int]]]:
    rng = random.Random(seed)
    by_class: dict[int, list[tuple[Path, int]]] = {}
    for p, y in samples:
        by_class.setdefault(y, []).append((p, y))
    train: list[tuple[Path, int]] = []
    val: list[tuple[Path, int]] = []
    for y, group in by_class.items():
        group = group[:]
        rng.shuffle(group)
        n_val = max(1, int(round(len(group) * val_ratio))) if len(group) > 1 else 0
        if len(group) == 1:
            n_val = 0
        val.extend(group[:n_val])
        train.extend(group[n_val:])
    rng.shuffle(train)
    rng.shuffle(val)
    return train, val


def build_model(backbone: str, num_classes: int) -> nn.Module:
    b = backbone.lower()
    if b == "resnet50":
        m = models.resnet50(weights=models.ResNet50_Weights.IMAGENET1K_V2)
        in_features = m.fc.in_features
        m.fc = nn.Linear(in_features, num_classes)
        return m
    if b == "efficientnet_b2":
        m = models.efficientnet_b2(weights=models.EfficientNet_B2_Weights.IMAGENET1K_V1)
        in_features = m.classifier[1].in_features
        m.classifier[1] = nn.Linear(in_features, num_classes)
        return m
    raise ValueError(f"Unknown backbone: {backbone} (use resnet50 or efficientnet_b2)")


def make_transforms(train: bool, backbone: str) -> transforms.Compose:
    b = backbone.lower()
    if b.startswith("efficientnet"):
        size = 288 if b == "efficientnet_b2" else 256
        crop = 260 if b == "efficientnet_b2" else 224
        if train:
            return transforms.Compose(
                [
                    transforms.Resize((size, size)),
                    transforms.RandomResizedCrop(crop, scale=(0.65, 1.0)),
                    transforms.RandomHorizontalFlip(),
                    transforms.RandomRotation(15),
                    transforms.ColorJitter(0.25, 0.25, 0.25, 0.08),
                    transforms.ToTensor(),
                    transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
                    transforms.RandomErasing(p=0.15, scale=(0.02, 0.12)),
                ],
            )
        return transforms.Compose(
            [
                transforms.Resize((size, size)),
                transforms.CenterCrop(crop),
                transforms.ToTensor(),
                transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
            ],
        )
    # resnet50
    if train:
        return transforms.Compose(
            [
                transforms.Resize(256),
                transforms.RandomResizedCrop(224, scale=(0.65, 1.0)),
                transforms.RandomHorizontalFlip(),
                transforms.RandomRotation(12),
                transforms.ColorJitter(0.25, 0.25, 0.25, 0.08),
                transforms.ToTensor(),
                transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
                transforms.RandomErasing(p=0.12, scale=(0.02, 0.1)),
            ],
        )
    return transforms.Compose(
        [
            transforms.Resize(256),
            transforms.CenterCrop(224),
            transforms.ToTensor(),
            transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
        ],
    )


@torch.no_grad()
def evaluate(
    model: nn.Module,
    loader: DataLoader,
    device: torch.device,
    use_amp: bool,
) -> tuple[float, float, float]:
    """Returns (accuracy, mean confidence on correct preds, mean max prob)."""
    model.eval()
    total = 0
    correct = 0
    conf_correct_sum = 0.0
    conf_correct_n = 0
    maxprob_sum = 0.0
    autocast_dtype = torch.float16 if device.type == "cuda" else torch.bfloat16
    for x, y in loader:
        x = x.to(device, non_blocking=True)
        y = y.to(device, non_blocking=True)
        with amp.autocast(device_type=device.type, dtype=autocast_dtype, enabled=use_amp):
            logits = model(x)
        probs = torch.softmax(logits.float(), dim=1)
        pred = probs.argmax(dim=1)
        ok = pred == y
        correct += int(ok.sum().item())
        total += y.size(0)
        maxp, _ = probs.max(dim=1)
        maxprob_sum += float(maxp.sum().item())
        if ok.any():
            conf_correct_sum += float(probs[ok, y[ok]].sum().item())
            conf_correct_n += int(ok.sum().item())
    acc = correct / max(1, total)
    mean_conf_correct = conf_correct_sum / max(1, conf_correct_n)
    mean_max_prob = maxprob_sum / max(1, total)
    return acc, mean_conf_correct, mean_max_prob


def train_one_epoch(
    model: nn.Module,
    loader: DataLoader,
    optimizer: torch.optim.Optimizer,
    scheduler: torch.optim.lr_scheduler._LRScheduler | None,
    device: torch.device,
    use_amp: bool,
    label_smoothing: float,
    scaler: amp.GradScaler | None,
) -> float:
    model.train()
    criterion = nn.CrossEntropyLoss(label_smoothing=label_smoothing)
    total_loss = 0.0
    n = 0
    autocast_dtype = torch.float16 if device.type == "cuda" else torch.bfloat16
    for x, y in loader:
        x = x.to(device, non_blocking=True)
        y = y.to(device, non_blocking=True)
        optimizer.zero_grad(set_to_none=True)
        with amp.autocast(device_type=device.type, dtype=autocast_dtype, enabled=use_amp):
            logits = model(x)
            loss = criterion(logits, y)
        if scaler is not None:
            scaler.scale(loss).backward()
            scaler.unscale_(optimizer)
            torch.nn.utils.clip_grad_norm_(model.parameters(), max_norm=2.0)
            scaler.step(optimizer)
            scaler.update()
        else:
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), max_norm=2.0)
            optimizer.step()
        total_loss += float(loss.item()) * y.size(0)
        n += y.size(0)
        if scheduler is not None:
            scheduler.step()
    return total_loss / max(1, n)


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("--data_root", type=str, default=r"E:\Other\Work\Image\HerbImage")
    p.add_argument("--out_dir", type=str, default="")
    p.add_argument("--epochs", type=int, default=80)
    p.add_argument("--batch_size", type=int, default=16)
    p.add_argument("--lr", type=float, default=3e-4)
    p.add_argument("--weight_decay", type=float, default=0.05)
    p.add_argument("--label_smoothing", type=float, default=0.05)
    p.add_argument("--val_ratio", type=float, default=0.18)
    p.add_argument("--seed", type=int, default=42)
    p.add_argument("--backbone", type=str, default="efficientnet_b2", choices=["efficientnet_b2", "resnet50"])
    p.add_argument(
        "--workers",
        type=int,
        default=0 if platform.system() == "Windows" else 4,
        help="Windows 下建议 0，避免多进程 DataLoader 开销或偶发问题。",
    )
    args = p.parse_args()

    data_root = Path(args.data_root)
    out_dir = Path(args.out_dir) if args.out_dir else Path(__file__).resolve().parent / "runs" / time.strftime("%Y%m%d_%H%M%S")
    out_dir.mkdir(parents=True, exist_ok=True)

    torch.manual_seed(args.seed)
    random.seed(args.seed)

    if torch.cuda.is_available():
        device = torch.device("cuda")
    elif getattr(torch.backends, "mps", None) is not None and torch.backends.mps.is_available():
        device = torch.device("mps")
    else:
        device = torch.device("cpu")
    # MPS autocast dtype support varies; CUDA fp16 is the well-tested path.
    use_amp = device.type == "cuda"

    samples, classes = collect_samples(data_root)
    train_items, val_items = stratified_split(samples, args.val_ratio, args.seed)
    counts = Counter(y for _, y in samples)
    if device.type == "cuda":
        print(
            f"device={device} ({torch.cuda.get_device_name(0)}) backbone={args.backbone}",
            flush=True,
        )
    else:
        print(f"device={device} backbone={args.backbone}", flush=True)
    print(f"classes={len(classes)} train={len(train_items)} val={len(val_items)} total={len(samples)}", flush=True)
    print(f"min/max per class: {min(counts.values())} / {max(counts.values())}", flush=True)

    train_tf = make_transforms(True, args.backbone)
    val_tf = make_transforms(False, args.backbone)
    train_ds = HerbImageDataset(train_items, train_tf)
    val_ds = HerbImageDataset(val_items, val_tf)

    # class-balanced sampling on train
    train_labels = [y for _, y in train_items]
    class_count = Counter(train_labels)
    weights = [1.0 / class_count[y] for y in train_labels]
    sampler = WeightedRandomSampler(weights, num_samples=len(weights), replacement=True)

    pin_memory = device.type == "cuda"
    train_loader = DataLoader(
        train_ds,
        batch_size=args.batch_size,
        sampler=sampler,
        num_workers=args.workers,
        pin_memory=pin_memory,
        persistent_workers=args.workers > 0,
    )
    val_loader = DataLoader(
        val_ds,
        batch_size=args.batch_size,
        shuffle=False,
        num_workers=args.workers,
        pin_memory=pin_memory,
        persistent_workers=args.workers > 0,
    )

    model = build_model(args.backbone, num_classes=len(classes)).to(device)

    optimizer = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=args.weight_decay)
    scheduler = torch.optim.lr_scheduler.OneCycleLR(
        optimizer,
        max_lr=args.lr,
        epochs=args.epochs,
        steps_per_epoch=len(train_loader),
        pct_start=0.12,
        div_factor=20.0,
        final_div_factor=5e3,
    )
    scaler: amp.GradScaler | None
    if device.type == "cuda":
        scaler = amp.GradScaler("cuda", enabled=True)
    else:
        scaler = None

    best_acc = -1.0
    best_conf_correct = 0.0
    log_rows: list[dict] = []

    for epoch in tqdm(range(1, args.epochs + 1), desc="epoch"):
        t0 = time.perf_counter()
        train_loss = train_one_epoch(
            model,
            train_loader,
            optimizer,
            scheduler,
            device,
            use_amp,
            args.label_smoothing,
            scaler,
        )
        val_acc, conf_ok, mean_max = evaluate(model, val_loader, device, use_amp)
        dt = time.perf_counter() - t0
        row = {
            "epoch": epoch,
            "train_loss": train_loss,
            "val_acc": val_acc,
            "val_mean_conf_when_correct": conf_ok,
            "val_mean_max_prob": mean_max,
            "sec": round(dt, 2),
        }
        log_rows.append(row)
        print(json.dumps(row, ensure_ascii=False), flush=True)

        if val_acc > best_acc or (math.isclose(val_acc, best_acc) and conf_ok > best_conf_correct):
            best_acc = val_acc
            best_conf_correct = conf_ok
            ckpt = {
                "backbone": args.backbone,
                "classes": classes,
                "state_dict": model.state_dict(),
                "val_acc": val_acc,
                "val_mean_conf_when_correct": conf_ok,
                "epoch": epoch,
            }
            torch.save(ckpt, out_dir / "best_model.pt")
            with (out_dir / "classes.json").open("w", encoding="utf-8") as f:
                json.dump(classes, f, ensure_ascii=False, indent=2)

        with (out_dir / "training_log.json").open("w", encoding="utf-8") as f:
            json.dump(log_rows, f, ensure_ascii=False, indent=2)

    summary = {
        "best_val_acc": best_acc,
        "best_val_mean_conf_when_correct": best_conf_correct,
        "out_dir": str(out_dir),
        "classes": len(classes),
    }
    with (out_dir / "summary.json").open("w", encoding="utf-8") as f:
        json.dump(summary, f, ensure_ascii=False, indent=2)
    print("DONE", json.dumps(summary, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("interrupted", file=sys.stderr)
        sys.exit(130)
