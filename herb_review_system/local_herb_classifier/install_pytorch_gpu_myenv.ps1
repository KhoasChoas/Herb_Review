# 在 E:\Other\Work\myenv 中安装 GPU 版 PyTorch（优先 CUDA 12.6 wheel；与 nvidia-smi 报告的驱动 CUDA 12.x 兼容）。
# 以管理员或普通用户均可；建议在 PowerShell 中执行： .\install_pytorch_gpu_myenv.ps1
$ErrorActionPreference = "Stop"

$MyEnvPython = "E:\Other\Work\myenv\python.exe"
if (-not (Test-Path $MyEnvPython)) {
    throw "未找到封装环境 Python：$MyEnvPython"
}

# 避免混入用户目录下损坏的 torch 包
$env:PYTHONNOUSERSITE = "1"

Write-Host "==> pip upgrade" -ForegroundColor Cyan
& $MyEnvPython -m pip install --upgrade pip --disable-pip-version-check

Write-Host "==> 卸载旧版 torch / torchvision（若存在）" -ForegroundColor Cyan
& $MyEnvPython -m pip uninstall -y torch torchvision torchaudio 2>$null
Write-Host "==> 安装 CUDA 版 torch + torchvision（官方 wheel，cu126 或 cu124）" -ForegroundColor Cyan
$cu126 = @(
    "--index-url", "https://download.pytorch.org/whl/cu126",
    "--extra-index-url", "https://pypi.org/simple"
)
& $MyEnvPython -m pip install --no-cache-dir torch torchvision @cu126
if ($LASTEXITCODE -ne 0) {
    Write-Host "cu126 索引失败，回退 cu124..." -ForegroundColor Yellow
    & $MyEnvPython -m pip install --no-cache-dir torch torchvision `
        --index-url https://download.pytorch.org/whl/cu124 `
        --extra-index-url https://pypi.org/simple
}

Write-Host "==> 训练脚本依赖" -ForegroundColor Cyan
& $MyEnvPython -m pip install --no-cache-dir Pillow tqdm --disable-pip-version-check

Write-Host "==> 校验 CUDA 与显卡名称" -ForegroundColor Cyan
$env:HERB_CLASSIFIER_ROOT = $PSScriptRoot
$verifyScript = Join-Path $PSScriptRoot "verify_torch_cuda.py"
& $MyEnvPython $verifyScript
Remove-Item Env:HERB_CLASSIFIER_ROOT -ErrorAction SilentlyContinue

Write-Host "完成。训练请用: .\run_train_myenv_gpu.ps1 或 run_train_myenv_gpu.bat（CMD）。" -ForegroundColor Green
