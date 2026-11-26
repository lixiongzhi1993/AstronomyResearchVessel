param([string]$Tag = "probe")
# 依次切 debug 档并连拍两帧，供后续在「品红遮罩」上对比读数。
$ErrorActionPreference = "Stop"
$dir = ".tmp-shots/$Tag"
New-Item -ItemType Directory -Force -Path $dir | Out-Null
foreach ($mode in @(4, 6, 3, 0)) {
    powershell -File tools/debug/send-command.ps1 "surface gpu debug $mode" | Select-Object -First 1
    Start-Sleep -Seconds 2
    python tools/emulator/shot.py "$dir/m${mode}-a.png" | Select-Object -Last 1
    Start-Sleep -Milliseconds 600
    python tools/emulator/shot.py "$dir/m${mode}-b.png" | Select-Object -Last 1
}
