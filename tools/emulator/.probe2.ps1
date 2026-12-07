# 句柄继承探针 v2（临时，测完删除）。
#
# 上一版探针的教训：替身命令里再嵌引号会让 cmd 解析失败、替身根本没起来，
# 于是"0.4 s 返回"是假通过。本版两个硬要求：
#   1. 替身必须留下**标记文件**，证明它真的起来了；
#   2. 用**管道**（`| Out-Null`）量耗时，而不是 `*>` —— BUG-0062 的形态是"等不到 EOF"，
#      管道才会等 EOF。
#
# 被测方案 D：先用 UseShellExecute=true 起一个**启动器**（它不继承我们的句柄），
# 由启动器去 Start-Process 替身（重定向到日志）。启动器随即退出。
param(
    [ValidateSet("D")]
    [string]$Mode = "D"
)

$marker = Join-Path $env:TEMP 'st-probe-marker.txt'
Remove-Item $marker -ErrorAction SilentlyContinue

$launcherPath = Join-Path $env:TEMP 'st-probe-launcher.ps1'
$childLog = Join-Path $env:TEMP 'st-probe-child.log'
$launcherBody = @(
    "Start-Process -FilePath 'powershell.exe' -ArgumentList @('-NoProfile','-WindowStyle','Hidden','-Command','Start-Sleep -Seconds 20; Set-Content -Path $marker -Value alive') -RedirectStandardOutput '$childLog' -RedirectStandardError '$childLog.err' | Out-Null"
)
Set-Content -Path $launcherPath -Value $launcherBody -Encoding UTF8

$psi = [System.Diagnostics.ProcessStartInfo]::new('powershell.exe', "-NoProfile -File `"$launcherPath`"")
$psi.UseShellExecute = $true
$psi.WindowStyle = 'Hidden'
[System.Diagnostics.Process]::Start($psi) | Out-Null

Write-Host "DISPATCHED"
