# 云量 → 云面积：单点标定（带命令回执，便于确认覆盖真的生效）。
#
# 用法：`.\tools\debug\cloud-coverage-point.ps1 -Coverage 0.30`
#
# 契约（与 `sky_cloud_acceptance.py` 同一口径）：
#   1. 先 `cloud coverage off` 拍一张无云参照（同一机位、同一太阳）；
#   2. 再 `cloud coverage <c>` 等 8 s 稳态拍一张；
#   3. 两张相减算云面积，并打印命令回执 —— 覆盖没生效时回执与日志会对不上。
param(
    [Parameter(Mandatory = $true)][double]$Coverage,
    [string]$OutDir = ".tmp-shots\coveragepoint"
)

$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

# 数字必须用不变文化格式化：中文 Windows 的当前文化可能把 0.30 写成 0,30，
# 那样 `cloud coverage` 会被解析器拒绝，而脚本看起来"跑完了"（2026-11-28 踩过）。
$value = $Coverage.ToString([System.Globalization.CultureInfo]::InvariantCulture)

& powershell -ExecutionPolicy Bypass -File $send "cloud coverage off"
# 参照帧必须是**关云**（`surface world cloud off` → coverage = 0），否则减出来的是
# "两个云量之差"，不是云自己的贡献（2026-11-28 踩过：这样量出 68% 面积、云比天空暗）。
& powershell -ExecutionPolicy Bypass -File $send "surface world cloud off"
Start-Sleep -Seconds 8
python $shot "$OutDir\off.png" --burst 3 --hide-panels | Select-Object -Last 1

& powershell -ExecutionPolicy Bypass -File $send "surface world cloud on"
& powershell -ExecutionPolicy Bypass -File $send "cloud coverage $value"
Start-Sleep -Seconds 8
python $shot "$OutDir\c$Coverage.png" --burst 3 --hide-panels | Select-Object -Last 1

python "$repo\tools\emulator\sky_cloud_acceptance.py" "$OutDir\c$Coverage.png" "$OutDir\off.png" --sky-top 150 --sky-bottom 1018

# 收尾：图层 / 云量覆盖 / 冻结三个开关一起收回产品值（BUG-0226：漏一步就是"云全没了"）
& powershell -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot "cloud-restore.ps1") | Out-Null
