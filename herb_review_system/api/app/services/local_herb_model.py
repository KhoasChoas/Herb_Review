"""Load train_herb_classifier.py checkpoint and run Top-K inference (same result shape as baidu_plant)."""
from __future__ import annotations

import base64
import io
import logging
import os
import sys
import sysconfig
import threading
from pathlib import Path
from typing import Any

if sys.platform == "win32":
    _tl = os.path.join(sysconfig.get_paths()["platlib"], "torch", "lib")
    if os.path.isdir(_tl) and hasattr(os, "add_dll_directory"):
        os.add_dll_directory(_tl)
        os.environ["PATH"] = _tl + os.pathsep + os.environ.get("PATH", "")

import torch
import torch.nn as nn
from PIL import Image
from torchvision import models, transforms

from app.config import settings
from app.services.baidu_plant import (
    PlantCandidate,
    PlantRecognitionResult,
    normalize_image_base64,
)

logger = logging.getLogger(__name__)

_LOCK = threading.Lock()
_MODEL: nn.Module | None = None
_CLASSES: list[str] | None = None
_BACKBONE: str | None = None
_DEVICE: torch.device | None = None
_CKPT_META: dict[str, Any] | None = None
_WARMUP_DONE: bool = False


def _build_model(backbone: str, num_classes: int) -> nn.Module:
    b = backbone.lower()
    if b == "resnet50":
        m = models.resnet50(weights=None)
        m.fc = nn.Linear(m.fc.in_features, num_classes)
        return m
    if b == "efficientnet_b2":
        m = models.efficientnet_b2(weights=None)
        m.classifier[1] = nn.Linear(m.classifier[1].in_features, num_classes)
        return m
    raise ValueError(f"Unsupported backbone in checkpoint: {backbone}")


def _val_transform(backbone: str) -> transforms.Compose:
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


def _resolve_device() -> torch.device:
    pref = (settings.herb_local_model_device or "auto").strip().lower()
    if pref == "cuda":
        if not torch.cuda.is_available():
            raise RuntimeError("HERB_LOCAL_MODEL_DEVICE=cuda but torch.cuda.is_available() is False")
        return torch.device("cuda")
    if pref == "cpu":
        return torch.device("cpu")
    if pref == "auto":
        if torch.cuda.is_available():
            return torch.device("cuda")
        return torch.device("cpu")
    raise RuntimeError(f"Invalid HERB_LOCAL_MODEL_DEVICE: {settings.herb_local_model_device}")


def _load_locked() -> None:
    global _MODEL, _CLASSES, _BACKBONE, _DEVICE, _CKPT_META
    path = settings.herb_local_model_path
    if path is None:
        raise RuntimeError("HERB_LOCAL_MODEL_PATH is not set")
    p = Path(path).expanduser().resolve()
    if not p.is_file():
        raise RuntimeError(f"Local herb model file not found: {p}")

    try:
        blob_obj: Any = torch.load(p, map_location="cpu", weights_only=False)
    except TypeError:
        blob_obj = torch.load(p, map_location="cpu")
    if not isinstance(blob_obj, dict):
        raise RuntimeError("Checkpoint must be a dict with backbone, classes, state_dict")
    blob = blob_obj
    backbone = str(blob.get("backbone") or "efficientnet_b2")
    classes: list[str] = list(blob.get("classes") or [])
    if not classes:
        raise RuntimeError("Checkpoint missing 'classes' list")

    device = _resolve_device()
    model = _build_model(backbone, len(classes))
    model.load_state_dict(blob["state_dict"], strict=True)
    model.to(device)
    model.eval()

    _MODEL = model
    _CLASSES = classes
    _BACKBONE = backbone
    _DEVICE = device
    _CKPT_META = {
        "val_acc": blob.get("val_acc"),
        "epoch": blob.get("epoch"),
        "val_mean_conf_when_correct": blob.get("val_mean_conf_when_correct"),
    }
    logger.info(
        "Loaded local herb model path=%s backbone=%s classes=%s device=%s",
        p,
        backbone,
        len(classes),
        device,
    )


def ensure_local_model_loaded() -> None:
    with _LOCK:
        if _MODEL is not None:
            return
        _load_locked()


def _run_warmup_under_lock() -> None:
    """One forward at training input size so first real request avoids CUDA/cuDNN compile during HTTP."""
    global _WARMUP_DONE
    if _WARMUP_DONE or _MODEL is None or _DEVICE is None or _BACKBONE is None:
        return
    b = _BACKBONE.lower()
    if _DEVICE.type == "cuda":
        torch.backends.cudnn.benchmark = True
    if b == "efficientnet_b2":
        dummy = torch.zeros(1, 3, 260, 260, device=_DEVICE, dtype=torch.float32)
    elif b == "resnet50":
        dummy = torch.zeros(1, 3, 224, 224, device=_DEVICE, dtype=torch.float32)
    else:
        dummy = torch.zeros(1, 3, 224, 224, device=_DEVICE, dtype=torch.float32)
    with torch.inference_mode():
        _MODEL(dummy)
    if _DEVICE.type == "cuda":
        torch.cuda.synchronize()
    _WARMUP_DONE = True
    logger.info("Local herb model CUDA warmup finished (first /recognition/herb should be fast).")


def warmup_local_model_at_startup() -> None:
    """Load + warmup while holding lock; call from FastAPI lifespan if HERB_LOCAL_MODEL_PATH is set."""
    with _LOCK:
        if _MODEL is None:
            _load_locked()
        _run_warmup_under_lock()


def recognize_local_herb(image_base64: str, top_num: int = 5) -> PlantRecognitionResult:
    """Return PlantRecognitionResult compatible with recognition router."""
    image_b64 = normalize_image_base64(image_base64)
    if len(image_b64) < 16:
        raise RuntimeError("image_base64 too short after normalization (need raw base64 or data-uri)")

    ensure_local_model_loaded()
    assert _MODEL is not None and _CLASSES is not None and _BACKBONE is not None and _DEVICE is not None

    raw_bytes = base64.b64decode(image_b64, validate=False)
    img = Image.open(io.BytesIO(raw_bytes)).convert("RGB")
    tfm = _val_transform(_BACKBONE)
    x = tfm(img).unsqueeze(0).to(_DEVICE)

    top_num = max(1, min(20, int(top_num)))
    with torch.inference_mode():
        logits = _MODEL(x)
        prob = torch.softmax(logits.float(), dim=1).squeeze(0)

    vals, idx = torch.topk(prob, min(top_num, prob.numel()))

    candidates: list[PlantCandidate] = []
    rows: list[dict[str, Any]] = []
    for v, i in zip(vals.tolist(), idx.tolist()):
        name = _CLASSES[int(i)]
        score = float(v)
        candidates.append(PlantCandidate(name=name, score=score))
        rows.append({"name": name, "score": score})

    raw = {
        "provider": "local_torch",
        "backbone": _BACKBONE,
        "result": rows,
        "checkpoint_meta": dict(_CKPT_META or {}),
    }

    return PlantRecognitionResult(candidates=candidates, raw=raw)


def invalidate_local_model_cache() -> None:
    """Release GPU/CPU model; next request reloads from disk."""
    global _MODEL, _CLASSES, _BACKBONE, _DEVICE, _CKPT_META, _WARMUP_DONE
    with _LOCK:
        _MODEL = None
        _CLASSES = None
        _BACKBONE = None
        _DEVICE = None
        _CKPT_META = None
        _WARMUP_DONE = False
