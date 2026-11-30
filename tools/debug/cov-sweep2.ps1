$ErrorActionPreference="Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"
& powershell -ExecutionPolicy Bypass -File $send "cloud debug 0" | Out-Null
foreach ($c in @("0.10","0.20","0.30")) {
    & powershell -ExecutionPolicy Bypass -File $send "cloud coverage $c" | Select-Object -Last 2 | ForEach-Object { "  <- $_" }
    Start-Sleep -Seconds 4
    python $shot ".tmp-shots\covs-$c.png" --burst 2 --hide-panels | Select-Object -Last 1
}
