# 连拍取证 + 确定性选帧（不用 shot.py 的"方差最大"启发式）。
#
# 为什么需要它：模拟器的空间层只在部分帧里被合成（KB C20），shot.py 按方差选帧会挑到
# "窗口没进这一帧"的画面，于是跨构建的 A/B 会拿两种合成状态互相比较，差值没有意义。
#
# 这里的选帧规则是确定性的、且与外观无关：
#   在窗区裁切块里取 **平均亮度最大** 的那一帧（白天地形窗远比舱内亮；
#   若该帧没合成空间层，窗区就是舱内暗色，均值显著更低）。
#
# 用法： powershell -File tools/emulator/_ab-capture.ps1 -Out .tmp-shots/x.png -Crop 700,600,600,600 -Count 8

param(
    [Parameter(Mandatory = $true)][string]$Out,
    [string]$Crop = "700,600,600,600",
    [int]$Count = 8
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$adb = Join-Path $repoRoot "docs\emulator\pico-sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { $adb = "adb" }

$deviceTmp = "/sdcard/ab-shot"
& $adb shell "rm -rf $deviceTmp; mkdir -p $deviceTmp" | Out-Null

for ($i = 1; $i -le $Count; $i++) {
    & $adb shell "screencap -p $deviceTmp/f$i.png" | Out-Null
    Start-Sleep -Milliseconds 120
}

$work = Join-Path $repoRoot ".tmp-shots\ab-raw"
if (Test-Path $work) { Remove-Item $work -Recurse -Force }
New-Item -ItemType Directory -Path $work | Out-Null
& $adb pull $deviceTmp $work | Out-Null
& $adb shell "rm -rf $deviceTmp" | Out-Null

$src = Join-Path $work "ab-shot"
$picked = & python (Join-Path $PSScriptRoot "pick_window_frame.py") $src $Crop
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Copy-Item $picked $Out -Force
Write-Output "选中帧：$picked -> $Out"
