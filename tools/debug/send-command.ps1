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

# 被拒绝的指令回 400，但正文里就是原因 + 帮助。`Invoke-WebRequest` 在 400 上会先抛
# WebException，如果只用 `(...).Content`，调用方看到的是 PowerShell 异常、正文被吞掉
# （2026-11-27 排查 `nav target` 时踩过）。这里直接用 WebRequest，把正文取出来打印。
# 退出码：200 → 0；被拒绝 → 1（脚本调用方据此判断，不要靠解析文本）。
$request = [System.Net.WebRequest]::Create($uri)
$request.Method = "GET"
$request.Timeout = 8000
try {
    $response = $request.GetResponse()
    $status = [int]$response.StatusCode
    $reader = New-Object System.IO.StreamReader($response.GetResponseStream())
    try {
        $reader.ReadToEnd()
    } finally {
        $reader.Dispose()
        $response.Dispose()
    }
    if ($status -ne 200) { exit 1 }
} catch [System.Net.WebException] {
    $failed = $_.Exception.Response
    if ($null -eq $failed) {
        Write-Output "error: $($_.Exception.Message)"
        exit 1
    }
    $reader = New-Object System.IO.StreamReader($failed.GetResponseStream())
    try {
        $reader.ReadToEnd()
    } finally {
        $reader.Dispose()
        $failed.Dispose()
    }
    exit 1
}
