param([string]$Prefix = ".tmp-shots\dbg")
$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$adb = Join-Path $repo "docs\emulator\pico-sdk\platform-tools\adb.exe"
$shot = Join-Path $repo "tools\emulator\shot.py"
foreach ($m in @(7,8,6,0)) {
    & powershell -ExecutionPolicy Bypass -File $send "cloud debug $m" | ForEach-Object { "  <- $_" }
    Start-Sleep -Seconds 4
    python $shot "$Prefix-m$m.png" --burst 3 --hide-panels | Select-Object -Last 2
}
