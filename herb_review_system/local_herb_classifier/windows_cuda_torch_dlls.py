"""
Windows：在 import torch 之前把 PyTorch 自带的 CUDA/cuBLAS 目录加入 DLL 搜索路径，
避免系统 PATH 里其它软件（如 PhysX）携带的旧版 cudart 被优先加载。

与 basic_demo/cli_demo.py 中 _ensure_pytorch_cuda_dlls_first 行为一致。
"""
from __future__ import annotations

import os
import sys
import sysconfig


def ensure_pytorch_cuda_dlls_first() -> None:
    if sys.platform != "win32":
        return
    torch_lib = os.path.join(sysconfig.get_paths()["platlib"], "torch", "lib")
    if not os.path.isdir(torch_lib):
        return
    if hasattr(os, "add_dll_directory"):
        os.add_dll_directory(torch_lib)
    os.environ["PATH"] = torch_lib + os.pathsep + os.environ.get("PATH", "")


ensure_pytorch_cuda_dlls_first()
