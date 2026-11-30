$ErrorActionPreference="Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"
foreach ($m in @(6,7,8,0)) {
    & powershell -ExecutionPolicy Bypass -File $send "cloud debug $m" | Select-Object -Last 2 | ForEach-Object { "  <- $_" }
    Start-Sleep -Seconds 4
    python $shot ".tmp-shots\cal-m$m.png" --burst 2 --hide-panels | Select-Object -Last 1
}
