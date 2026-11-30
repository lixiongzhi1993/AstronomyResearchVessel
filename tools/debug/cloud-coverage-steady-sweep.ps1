# 稳态扫「云量 → 不透光面积」：`cloud coverage` 顶替行星云量，`debug 9` 只看低云，`debug 3` 看三层合成。
#
# 为什么两档都要：低云是主角（实测单层 54%），三层并集才决定"天上还有没有蓝"。
# 每档等 8 s 再拍（切档不是同帧生效，见 `cloud-layer-steady.ps1` 的说明）。
param([string]$OutDir = ".tmp-shots\covsteady")

$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"

foreach ($c in @("0.44", "0.30", "0.20", "0.12", "0.08")) {
    & powershell -ExecutionPolicy Bypass -File $send "cloud coverage $c" | Out-Null
    Start-Sleep -Seconds 8
    foreach ($m in @(9, 3)) {
        & powershell -ExecutionPolicy Bypass -File $send "cloud debug $m" | Out-Null
        Start-Sleep -Seconds 8
        python $shot "$OutDir\c$c-m$m.png" --burst 2 --hide-panels | Select-Object -Last 1
    }
}
& powershell -ExecutionPolicy Bypass -File $send "cloud coverage off" | Out-Null
& powershell -ExecutionPolicy Bypass -File $send "cloud debug 0" | Out-Null
