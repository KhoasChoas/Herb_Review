"""Run inference with a checkpoint produced by train_herb_classifier.py."""
from __future__ import annotations

import argparse
import importlib.util
import json
import sys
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
from PIL import Image
from torchvision import models, transforms


def build_model(backbone: str, num_classes: int) -> nn.Module:
    b = backbone.lower()
    if b == "resnet50":
        m = models.resnet50(weights=None)
        m.fc = nn.Linear(m.fc.in_features, num_classes)
        return m
    if b == "efficientnet_b2":
        m = models.efficientnet_b2(weights=None)
        m.classifier[1] = nn.Linear(m.classifier[1].in_features, num_classes)
        return m
    raise ValueError(backbone)


def val_transform(backbone: str) -> transforms.Compose:
    b = backbone.lower()
    if b.startswith("efficientnet"):
        size = 288 if b == "efficientnet_b2" else 256
        crop = 260 if b == "efficientnet_b2" else 224
        return transforms.Compose(
            [
                transforms.Resize((size, size)),
                transforms.CenterCrop(crop),
                transforms.ToTensor(),
                transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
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


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("--ckpt", type=str, required=True, help="Path to best_model.pt")
    p.add_argument("--image", type=str, required=True)
    p.add_argument("--topk", type=int, default=5)
    p.add_argument(
        "--device",
        type=str,
        default="auto",
        choices=["auto", "cpu", "cuda"],
        help="auto: 有 CUDA 则用 GPU",
    )
    args = p.parse_args()

    if args.device == "auto":
        device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    else:
        device = torch.device(args.device)

    ckpt_path = Path(args.ckpt)
    try:
        blob = torch.load(ckpt_path, map_location=device, weights_only=False)
    except TypeError:
        blob = torch.load(ckpt_path, map_location=device)
    backbone = str(blob["backbone"])
    classes: list[str] = list(blob["classes"])
    model = build_model(backbone, len(classes))
    model.load_state_dict(blob["state_dict"])
    model.to(device)
    model.eval()

    tfm = val_transform(backbone)
    img = Image.open(args.image).convert("RGB")
    x = tfm(img).unsqueeze(0).to(device)

    with torch.no_grad():
        logits = model(x)
        prob = torch.softmax(logits, dim=1).squeeze(0)
    topk = min(args.topk, prob.numel())
    vals, idx = torch.topk(prob, topk)
    out = [{"class": classes[int(i)], "confidence": float(v)} for v, i in zip(vals.tolist(), idx.tolist())]
    print(json.dumps(out, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
