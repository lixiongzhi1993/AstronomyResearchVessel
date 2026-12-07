# 真机连接自检：确认 adb 能看见 PICO Space Pro，并打印测试需要的设备事实。
#
# 用法：
#   powershell -File tools\device\doctor.ps1
#   powershell -File tools\device\doctor.ps1 -Serial <序列号>
#
# 判据（任何一条不成立就先修连接，不要继续装包）：
#   1. `adb devices -l` 里真机状态是 `device`（不是 unauthorized / offline）；
#   2. `ro.build.version.sdk` >= 35（PICO Space Pro / OS 6 = Android 16）；
#   3. `pm path com.spacetraveler` 有输出时，versionName 与本地构建一致。
#
# 退出码：0 = 可以开始测试；2 = 没有可用真机或设备状态不对。

param(
    [string]$Serial = ''
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\device-common.ps1"

# 真机没接 / 未授权是“环境没准备好”，不是脚本 bug：打印人话并回 2，
# 不要把 PowerShell 的异常栈甩给用户。
trap {
    Write-Output ("错误：" + $_.Exception.Message)
    exit 2
}

$adb = Resolve-SpaceTravelerAdb
Write-Output "== adb =="
Write-Output $adb
$versionLine = (& $adb version 2>&1 | Select-Object -First 1)
Write-Output "$versionLine"
Write-Output ''

Write-Output "== adb devices =="
$devices = @(Get-SpaceTravelerAdbDevices -Adb $adb)
if ($devices.Count -eq 0) {
    Write-Output '（没有设备）'
    Write-Output ''
    Write-Output '没有检测到真机。先做三件事：'
    Write-Output '  1) 头显：设置 > 通用 > 关于本机，连续点「软件版本号」直到出现「开发者」；'
    Write-Output '  2) 开发者 > 打开「USB 调试」；'
    Write-Output '  3) 用支持数据传输的 USB 线连接电脑，戴上头显点「允许」。'
    exit 2
}
$devices | Format-Table Serial, State, Model, IsEmulator -AutoSize

$target = Select-SpaceTravelerRealDevice -Serial $Serial
$serial = $target.Serial

Write-Output "== 目标真机 =="
Write-Output ("序列号     : {0}" -f $serial)
Write-Output ("型号       : {0}" -f (Get-SpaceTravelerDeviceProperty -Serial $serial -Name 'ro.product.model'))
Write-Output ("设备代号   : {0}" -f (Get-SpaceTravelerDeviceProperty -Serial $serial -Name 'ro.product.device'))
Write-Output ("系统版本   : {0}" -f (Get-SpaceTravelerDeviceProperty -Serial $serial -Name 'ro.build.version.release'))
Write-Output ("SDK        : {0}" -f (Get-SpaceTravelerDeviceProperty -Serial $serial -Name 'ro.build.version.sdk'))
Write-Output ("构建号     : {0}" -f (Get-SpaceTravelerDeviceProperty -Serial $serial -Name 'ro.build.display.id'))
Write-Output ("ABI        : {0}" -f (Get-SpaceTravelerDeviceProperty -Serial $serial -Name 'ro.product.cpu.abi'))
Write-Output ''

Write-Output "== 电量 / 存储 / 屏幕 =="
$battery = Invoke-SpaceTravelerAdb -Serial $serial -Arguments @('shell', 'dumpsys', 'battery')
$batteryLevel = ($battery.Lines | Where-Object { $_ -match '^\s*level:\s*\d+' } | Select-Object -First 1)
$batteryStatus = ($battery.Lines | Where-Object { $_ -match '^\s*status:\s*\d+' } | Select-Object -First 1)
Write-Output ("电量       : {0}" -f $(if ($batteryLevel) { $batteryLevel.Trim() } else { '未知' }))
Write-Output ("电池状态   : {0}" -f $(if ($batteryStatus) { $batteryStatus.Trim() } else { '未知' }))
$storage = Invoke-SpaceTravelerAdb -Serial $serial -Arguments @('shell', 'df', '-h', '/sdcard')
$storage | Select-Object -ExpandProperty Lines | Select-Object -Last 1 | ForEach-Object { Write-Output ("存储       : {0}" -f $_.Trim()) }
$size = Invoke-SpaceTravelerAdb -Serial $serial -Arguments @('shell', 'wm', 'size')
$size | Select-Object -ExpandProperty Lines | Where-Object { $_ -match '\d+x\d+' } | ForEach-Object { Write-Output ("屏幕       : {0}" -f $_.Trim()) }
Write-Output ''

Write-Output "== 应用 =="
$packagePath = Invoke-SpaceTravelerAdb -Serial $serial -Arguments @('shell', 'pm', 'path', 'com.spacetraveler')
if ($packagePath.ExitCode -eq 0 -and ($packagePath.Lines -join '') -match 'package:') {
    $dump = Invoke-SpaceTravelerAdb -Serial $serial -Arguments @('shell', 'dumpsys', 'package', 'com.spacetraveler')
    $nameLine = ($dump.Lines | Where-Object { $_ -match 'versionName=' } | Select-Object -First 1)
    Write-Output ("已安装     : 是")
    if ($nameLine) { Write-Output ("版本       : {0}" -f $nameLine.Trim()) }
} else {
    Write-Output '已安装     : 否（下一步运行 tools\device\install-run.ps1）'
}
Write-Output ''

Write-Output "== 结论 =="
$sdk = Get-SpaceTravelerDeviceProperty -Serial $serial -Name 'ro.build.version.sdk'
if ($sdk -match '^\d+$' -and [int]$sdk -lt 35) {
    Write-Output "SDK=$sdk 低于 35：PICO OS 6 / PICO Space Pro 才是本项目基线，先升级设备系统。"
    exit 2
}
Write-Output "可以开始测试。下一步：powershell -File tools\device\install-run.ps1 -Serial $serial"
exit 0
