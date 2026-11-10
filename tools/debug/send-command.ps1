# 把一条调试指令发给正在运行的 debug 包（局域网调试通道）。
#
# 用法：
#   .\tools\debug\send-command.ps1 "planet 80"
#   .\tools\debug\send-command.ps1 "status"
#   .\tools\debug\send-command.ps1 "turn 30 0"
#   .\tools\debug\send-command.ps1 "face escape"
#   .\tools\debug\send-command.ps1 "panel hide"     # 收起房间里那张 2D 首页面板（截图取证用）
#   .\tools\debug\send-command.ps1 "tablet hide"    # 收起 Stage 里的模拟平板
#   .\tools\debug\send-command.ps1 "res"            # 本进程 CPU / 内存 / 帧统计 / GPU 读数
#   .\tools\debug\send-command.ps1 "res reset"      # 清零资源峰值与帧统计，重新开一段
#   .\tools\debug\send-command.ps1 "help"
#
# 指令在**下一帧**执行，结果同步回在 HTTP 响应里（不用再翻 logcat）。
# 需要更多日志时：adb logcat -s SpaceTraveler | Select-String "DEBUG-CMD"
#
# 真机（同一 Wi-Fi、不走 adb）直接把 URL 里的 127.0.0.1 换成设备 IP：
#   Invoke-WebRequest "http://<设备IP>:8766/cmd?c=planet%2080"
#
# 端口必须与 `debug/command/DebugCommandServer.kt` 的 DEBUG_COMMAND_PORT 一致。

param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string]$Command,

    [int]$Port = 8766,

    # 给真机用：走 adb 时留空；填了就用这个主机名/地址，跳过 adb forward
    [string]$HostName = "127.0.0.1"
)

$ErrorActionPreference = "Stop"

# adb 优先用仓库内的 platform-tools（新机器 PATH 里通常没有 adb）
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$repoAdb = Join-Path $repoRoot "docs\emulator\pico-sdk\platform-tools\adb.exe"
$adbExe = if (Test-Path $repoAdb) { $repoAdb } else { "adb" }

if ($HostName -eq "127.0.0.1") {
    # 模拟器 / USB 真机：把设备端口映射到本机回环
    & $adbExe forward "tcp:$Port" "tcp:$Port" | Out-Null
}

$encoded = [System.Uri]::EscapeDataString($Command)
$uri = "http://${HostName}:$Port/cmd?c=$encoded"
(Invoke-WebRequest -UseBasicParsing -Uri $uri -TimeoutSec 8).Content
