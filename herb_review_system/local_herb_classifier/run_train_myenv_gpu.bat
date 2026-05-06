@echo off
setlocal EnableExtensions

REM GPU training. Extra args: run_train_myenv_gpu.bat --epochs 100 --batch_size 8

set "PY=E:\Other\Work\myenv\python.exe"
if not exist "%PY%" (
  echo ERROR: not found: %PY%
  exit /b 1
)

set "PYTHONNOUSERSITE=1"
set "SCRIPT=%~dp0train_herb_classifier.py"
set "DATA=E:\Other\Work\Image\HerbImage"

echo Python: %PY%
echo Script: %SCRIPT%
echo.

if exist "%DATA%" (
  "%PY%" "%SCRIPT%" --data_root "%DATA%" --backbone efficientnet_b2 --batch_size 12 --epochs 80 --workers 0 %*
) else (
  "%PY%" "%SCRIPT%" --backbone efficientnet_b2 --batch_size 12 --epochs 80 --workers 0 %*
)
set "EC=%ERRORLEVEL%"
endlocal & exit /b %EC%
