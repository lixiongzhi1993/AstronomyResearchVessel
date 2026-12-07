# 直接验证 helper 能不能把真模拟器拉起来（临时）。
$ErrorActionPreference = 'Continue'
. (Join-Path $env:TEMP '..\..\..\..\..\..\..\..\pico\SpaceTraveler\tools\emulator\DetachedLaunch.ps1') 2>$null
if (-not (Get-Command Start-DetachedProcess -ErrorAction SilentlyContinue)) {
    . 'E:\pico\SpaceTraveler\tools\emulator\DetachedLaunch.ps1'
}

$portableRoot = 'E:\pico\SpaceTraveler\docs\emulator'
$exe = Join-Path $portableRoot 'pico-sdk\emulator\emulator.exe'
$log = Join-Path $env:TEMP 'st-launch-manual.log'
Remove-Item $log -ErrorAction SilentlyContinue
Remove-Item "$log.err" -ErrorAction SilentlyContinue

$env:ANDROID_AVD_HOME = Join-Path $portableRoot 'avd'
$env:ANDROID_SDK_ROOT = Join-Path $portableRoot 'pico-sdk'
$env:ANDROID_HOME = $env:ANDROID_SDK_ROOT

$arguments = @('-avd', 'Pico', '-gpu', 'angle_indirect', '-allow-host-audio', '-writable-system', '-no-snapshot-load', '-no-snapshot-save')
Start-DetachedProcess -FilePath $exe -Arguments $arguments -WorkingDirectory (Split-Path -Parent $exe) -StandardOutputPath $log

Start-Sleep -Seconds 12
"--- 进程 ---"
Get-Process -Name emulator, qemu-system-x86_64 -ErrorAction SilentlyContinue | Select-Object Name, Id, StartTime
"--- log 首行 ---"
if (Test-Path $log) { "size=$((Get-Item $log).Length)"; Get-Content $log -TotalCount 3 } else { 'NO-LOG' }
"--- err 尾部 ---"
if (Test-Path "$log.err") { "size=$((Get-Item "$log.err").Length)"; Get-Content "$log.err" -Tail 5 } else { 'NO-ERR' }
