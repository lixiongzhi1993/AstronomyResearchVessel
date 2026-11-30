$ErrorActionPreference="Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"
foreach ($c in @("0.70","1.00")) {
    & powershell -ExecutionPolicy Bypass -File $send "cloud coverage $c" | ForEach-Object { "  <- $_" }
    Start-Sleep -Seconds 4
    python $shot ".tmp-shots\cov-$c.png" --burst 3 --hide-panels | Select-Object -Last 1
}
