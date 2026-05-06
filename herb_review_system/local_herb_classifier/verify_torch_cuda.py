"""Print torch / CUDA info after loading windows_cuda_torch_dlls (for .bat / CI, no PowerShell here-string)."""
from __future__ import annotations

import importlib.util
import os
import sys
from pathlib import Path

ROOT = Path(os.environ.get("HERB_CLASSIFIER_ROOT", Path(__file__).resolve().parent))
stub = ROOT / "windows_cuda_torch_dlls.py"
if stub.is_file():
    spec = importlib.util.spec_from_file_location("_herb_win_cuda_dlls", stub)
    if spec and spec.loader:
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)

import torch  # noqa: E402

print("torch", torch.__version__)
print("cuda_available", torch.cuda.is_available())
if torch.cuda.is_available():
    print("device", torch.cuda.get_device_name(0))
    print("torch_cuda", torch.version.cuda)
sys.exit(0)
