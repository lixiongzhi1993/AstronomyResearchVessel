param([string]$Prefix = ".tmp-shots\sentinel")
$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$adb = Join-Path $repo "docs\emulator\pico-sdk\platform-tools\adb.exe"
$shot = Join-Path $repo "tools\emulator\shot.py"
function WaitLog([string]$pattern, [int]$timeoutSec = 90) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        $hit = & $adb logcat -d | Select-String -Pattern ([regex]::Escape($pattern)) | Select-Object -Last 1
        if ($hit) { Write-Output "  == $($hit.Line.Trim())"; return }
        Start-Sleep -Seconds 2
    }
    throw "等待日志超时：$pattern"
}
& powershell -ExecutionPolicy Bypass -File $send "terrain path tiled" | Out-Null
& powershell -ExecutionPolicy Bypass -File $send "land 5 2 23 10" | Out-Null
Start-Sleep -Seconds 4
& powershell -ExecutionPolicy Bypass -File $send "sun phase 45" | Out-Null
& powershell -ExecutionPolicy Bypass -File $send "landing start" | Out-Null
WaitLog "PORTAL: 可用性=READY_TO_EGRESS" 120
& powershell -ExecutionPolicy Bypass -File $send "egress" | Out-Null
WaitLog "SURFACE-WORLD: 遮罩已收" 150
& powershell -ExecutionPolicy Bypass -File $send "avatar travel 25 0" | Out-Null
& powershell -ExecutionPolicy Bypass -File $send "surface world ship off" | Out-Null
Start-Sleep -Seconds 3
& powershell -ExecutionPolicy Bypass -File $send "cloud debug 7" | Out-Null
Start-Sleep -Seconds 4
python $shot "$Prefix-m7.png" --burst 3 --hide-panels | Select-Object -Last 1
& powershell -ExecutionPolicy Bypass -File $send "cloud debug 0" | Out-Null
Start-Sleep -Seconds 4
python $shot "$Prefix-m0.png" --burst 3 --hide-panels | Select-Object -Last 1
