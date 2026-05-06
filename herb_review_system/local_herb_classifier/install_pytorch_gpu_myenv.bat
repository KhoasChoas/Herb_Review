@echo off
setlocal EnableExtensions

REM Install GPU PyTorch into E:\Other\Work\myenv (ASCII-only for CMD code pages).

set "PY=E:\Other\Work\myenv\python.exe"
if not exist "%PY%" (
  echo ERROR: not found: %PY%
  exit /b 1
)

set "PYTHONNOUSERSITE=1"
set "HERB_CLASSIFIER_ROOT=%~dp0"
if "%HERB_CLASSIFIER_ROOT:~-1%"=="\" set "HERB_CLASSIFIER_ROOT=%HERB_CLASSIFIER_ROOT:~0,-1%"

echo ==^> pip upgrade
"%PY%" -m pip install --upgrade pip --disable-pip-version-check
if errorlevel 1 exit /b 1

echo ==^> uninstall old torch / torchvision if any
"%PY%" -m pip uninstall -y torch torchvision torchaudio 2>nul

echo ==^> install torch + torchvision (cu126)
"%PY%" -m pip install --no-cache-dir torch torchvision --index-url https://download.pytorch.org/whl/cu126 --extra-index-url https://pypi.org/simple
if errorlevel 1 (
  echo cu126 failed, trying cu124...
  "%PY%" -m pip install --no-cache-dir torch torchvision --index-url https://download.pytorch.org/whl/cu124 --extra-index-url https://pypi.org/simple
  if errorlevel 1 exit /b 1
)

echo ==^> Pillow tqdm
"%PY%" -m pip install --no-cache-dir Pillow tqdm --disable-pip-version-check
if errorlevel 1 exit /b 1

echo ==^> verify CUDA
"%PY%" "%~dp0verify_torch_cuda.py"
if errorlevel 1 exit /b 1

echo.
echo OK. Train with: run_train_myenv_gpu.bat
endlocal
exit /b 0
