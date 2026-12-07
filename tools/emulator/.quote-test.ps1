# 只测"内层带引号时 start 还能不能跑起来"（临时）。
$log = Join-Path $env:TEMP 'st-quote-test.log'

function Read-Log([string]$tag) {
    if (Test-Path $log) { "$tag=" + (Get-Content $log -Raw).Trim() } else { "$tag=NO-FILE" }
}

Remove-Item $log -ErrorAction SilentlyContinue

# A：内层**不带**引号
$innerA = 'cmd.exe /c echo A-OK > ' + $log
Start-Process -FilePath 'cmd.exe' -WindowStyle Hidden -ArgumentList @('/c', 'start', '""', '/b', 'cmd.exe', '/c', $innerA) | Out-Null
Start-Sleep -Seconds 2
Read-Log 'A'

Remove-Item $log -ErrorAction SilentlyContinue
# B：内层**带**引号（模拟真实路径里加引号）
$innerB = '"cmd.exe" /c echo B-OK > "' + $log + '"'
Start-Process -FilePath 'cmd.exe' -WindowStyle Hidden -ArgumentList @('/c', 'start', '""', '/b', 'cmd.exe', '/c', $innerB) | Out-Null
Start-Sleep -Seconds 2
Read-Log 'B'

# C：shim 文件方式
Remove-Item $log -ErrorAction SilentlyContinue
$shim = Join-Path $env:TEMP 'st-quote-shim.cmd'
Set-Content -Path $shim -Value @('@echo off', "echo C-OK > `"$log`"") -Encoding ASCII
Start-Process -FilePath 'cmd.exe' -WindowStyle Hidden -ArgumentList @('/c', 'start', '""', '/b', 'cmd.exe', '/c', ('"' + $shim + '"')) | Out-Null
Start-Sleep -Seconds 2
Read-Log 'C'
