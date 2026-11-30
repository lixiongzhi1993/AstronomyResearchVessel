# 单档稳态取证：切一档 → 等 8 s → 连拍两次（间隔 5 s）→ 两次统计必须一致才算数。
#
# 2026-11-28 的教训：切档后 3 s 就拍，两次运行量到的同一档面积是 42% 与 69%，
# 读数不可比（`cloud debug` 的参数写入与重建不是同帧生效）。宁可慢，不要拿漂的读数改参数。
#
# 前置：应用停在贴地 Stage，云量为产品值。
param([string]$OutDir = ".tmp-shots\steady")

$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"

foreach ($m in @(3, 9, 10, 11)) {
    & powershell -ExecutionPolicy Bypass -File $send "cloud debug $m" | Out-Null
    Start-Sleep -Seconds 8
    python $shot "$OutDir\m$m-a.png" --burst 2 --hide-panels | Select-Object -Last 1
    Start-Sleep -Seconds 5
    python $shot "$OutDir\m$m-b.png" --burst 2 --hide-panels | Select-Object -Last 1
}
& powershell -ExecutionPolicy Bypass -File $send "cloud debug 0" | Out-Null
