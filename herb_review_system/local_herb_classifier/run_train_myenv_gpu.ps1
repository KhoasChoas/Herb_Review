# 使用 E:\Other\Work\myenv 在 GPU 上训练药材分类模型（RTX 4060 8GB 默认 batch 略保守）。
# 用法：在仓库内执行
#   cd herb_review_system\local_herb_classifier
#   .\run_train_myenv_gpu.ps1
# 或传参给训练脚本：
#   .\run_train_myenv_gpu.ps1 --epochs 100 --batch_size 10
$ErrorActionPreference = "Stop"

$MyEnvPython = "E:\Other\Work\myenv\python.exe"
if (-not (Test-Path $MyEnvPython)) {
    throw "未找到：$MyEnvPython"
}

$env:PYTHONNOUSERSITE = "1"
$TrainScript = Join-Path $PSScriptRoot "train_herb_classifier.py"

$DefaultData = "E:\Other\Work\Image\HerbImage"
$TrainArgs = [System.Collections.Generic.List[string]]::new()
if (Test-Path $DefaultData) {
    $null = $TrainArgs.Add("--data_root")
    $null = $TrainArgs.Add($DefaultData)
}
# RTX 4060 8GB：EfficientNet-B2 + AMP；Windows 下 DataLoader 多进程易出问题，默认 workers=0（Linux 可传 --workers 4）
$workersDefault = if ($env:OS -like "*Windows*") { "0" } else { "4" }
$TrainArgs.AddRange(
    [string[]]@(
        "--backbone", "efficientnet_b2",
        "--batch_size", "12",
        "--epochs", "80",
        "--workers", $workersDefault
    )
)
foreach ($a in $args) { $null = $TrainArgs.Add([string]$a) }

Write-Host "Python: $MyEnvPython" -ForegroundColor Cyan
Write-Host "训练脚本: $TrainScript" -ForegroundColor Cyan
& $MyEnvPython $TrainScript @($TrainArgs.ToArray())
