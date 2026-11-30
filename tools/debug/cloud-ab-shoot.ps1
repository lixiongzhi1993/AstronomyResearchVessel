# 同机位「开云 / 关云」A/B 取证：`surface world cloud off` 只把 coverage 拉成 0，
# 其余参数（太阳、天空、地形、机位）完全一致，于是 |on − off| 就是云自己的贡献。
#
# 必须在两张图之间**冻结云演化**（`cloud freeze on`）：云场随风漂移约 19 m/s，
# 6.4 km 天气格 5 分钟走完一格，不冻结时两张图看的是两片不同的云
# （2026-11-28 实测：中位亮度 234 → 190、白色云核 37% → 7%）。
#
# 前置：应用已停在贴地 Stage（`ground-shoot.ps1` 跑过）。
param([string]$OutDir = ".tmp-shots\cloudab", [string]$Tag = "cur")

$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"
$accept = Join-Path $repo "tools\emulator\sky_cloud_acceptance.py"

function Shot([string]$path) {
    python $shot $path --burst 3 --hide-panels | Select-Object -Last 1
}

& powershell -ExecutionPolicy Bypass -File $send "cloud debug 0" | Out-Null
# 先冻结，再关/开云：冻结时刻对两张图相同
& powershell -ExecutionPolicy Bypass -File $send "cloud freeze on" | Out-Null
& powershell -ExecutionPolicy Bypass -File $send "surface world cloud on" | Out-Null
Start-Sleep -Seconds 5
Shot "$OutDir\$Tag-on.png"

& powershell -ExecutionPolicy Bypass -File $send "surface world cloud off" | Out-Null
Start-Sleep -Seconds 5
Shot "$OutDir\$Tag-off.png"

& powershell -ExecutionPolicy Bypass -File $send "surface world cloud on" | Out-Null
& powershell -ExecutionPolicy Bypass -File $send "cloud freeze off" | Out-Null
Start-Sleep -Seconds 2
python $accept "$OutDir\$Tag-on.png" "$OutDir\$Tag-off.png"
