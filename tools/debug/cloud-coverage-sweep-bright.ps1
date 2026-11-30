# 云量 → 云面积曲线（新亮度标定后重扫）。
#
# 为什么必须重扫：`cloud coverage` 的旧表（`cdCoverageWindow` 注释里 0.43→52% 那张）
# 是在云核 0.66 时量的。云核抬到 0.74 之后，原来"Δ亮度 < 8 级"的薄纱现在越过了阈值，
# 同一云量的面积读数整体上移（实测默认 0.44：34.8% → 64.5%），旧表不能再用。
#
# 面积口径与 `sky_cloud_acceptance.py` 完全一致（开云 / 关云逐像素 Δ亮度 > 8）。
#
# 前置：应用已贴地，且同机位已有一张 `coverage = 0` 的关云图。
param(
    [string]$OffImage,
    [double[]]$Levels = @(0.26, 0.32, 0.38, 0.44),
    [string]$OutDir = ".tmp-shots\coveragesweep"
)

$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

# 关云基线：coverage = 0（云层步进空转），与开云图的机位 / 太阳 / 天空完全一致
& powershell -ExecutionPolicy Bypass -File $send "surface world cloud off" | Out-Null
Start-Sleep -Seconds 8
python $shot "$OutDir\off.png" --burst 3 --hide-panels | Select-Object -Last 1

foreach ($c in $Levels) {
    & powershell -ExecutionPolicy Bypass -File $send "cloud coverage $c" | Out-Null
    & powershell -ExecutionPolicy Bypass -File $send "surface world cloud on" | Out-Null
    # 8 s 稳态：`cloud coverage` 走命令队列，参数要下一帧才生效；云场还要漂移到位
    Start-Sleep -Seconds 8
    python $shot "$OutDir\c$c.png" --burst 3 --hide-panels | Select-Object -Last 1
    python "$repo\tools\emulator\sky_cloud_acceptance.py" "$OutDir\c$c.png" "$OutDir\off.png" |
        Select-String -Pattern "云面积|白色云核|云亮度" | ForEach-Object { "  c=$c $($_.Line)" }
}

# 收尾：图层 / 云量覆盖 / 冻结三个开关一起收回产品值（BUG-0226：漏一步就是"云全没了"）
& powershell -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot "cloud-restore.ps1") | Out-Null
Start-Sleep -Seconds 2
