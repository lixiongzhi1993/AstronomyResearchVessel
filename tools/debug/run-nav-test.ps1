# 导航球闪烁回归用的模拟器跑测脚本（一次性调试工具，不参与构建）
#
# 用途：把「装包 -> 进 Stage -> 等调试通道就绪 -> 发一串指令」压成一次调用，
# 因为模拟器上 6 扇舷窗同帧建宇宙世界会把主线程卡到 ANR（KB C38），
# 进程只剩约 20–40 s 的观测窗口，人工分步发送经常赶不上。
#
# 用法：powershell -File tools\debug\run-nav-test.ps1 -Commands "nav table 90","nav status"
param(
    # 调试通道就绪后按顺序发送的指令（每条等前一条执行完）
    [string[]] $Commands,
    # 包名 / 启动 Activity
    [string] $Package = 'com.spacetraveler',
    [string] $Activity = 'com.spacetraveler/.platform.LaunchActivity',
    # 调试通道端口（见 DebugCommandServer.DEBUG_COMMAND_PORT）
    [int] $Port = 8766,
    # 等待通道就绪的最长秒数
    [int] $ReadyTimeoutSeconds = 90
)

$ErrorActionPreference = 'Stop'
$base = "http://127.0.0.1:$Port/cmd?c="

# adb 优先用仓库内 platform-tools（模拟器随仓库携带，新机器 PATH 上通常没有 adb）
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$repoAdb = Join-Path $repoRoot "docs\emulator\pico-sdk\platform-tools\adb.exe"
$adbExe = if (Test-Path $repoAdb) { $repoAdb } else { "adb" }

function Send-DebugCommand([string] $command) {
    $encoded = [uri]::EscapeDataString($command)
    try {
        return (curl.exe -s --max-time 8 "$base$encoded")
    } catch {
        return "<curl 失败: $($_.Exception.Message)>"
    }
}

Write-Output "== 启动应用 =="
& $adbExe shell am start -n $Activity | Out-Null
Start-Sleep -Seconds 6

Write-Output "== 点「进入宇宙场景」 =="
& $adbExe shell input tap 200 385 | Out-Null

$deadline = (Get-Date).AddSeconds($ReadyTimeoutSeconds)
$ready = $false
$pidText = ''
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 2
    $pidText = "$(& $adbExe shell pidof $Package)".Trim()
    if (-not $pidText) { Write-Output "== 进程已退出（ANR 被杀）=="; break }
    $answer = Send-DebugCommand 'nav status'
    if ($answer -match '^ok: nav status') {
        $ready = $true
        Write-Output "== 调试通道就绪 pid=$pidText =="
        Write-Output $answer
        break
    }
}

if (-not $ready) { Write-Output "== 未就绪，结束 =="; exit 1 }

foreach ($command in $Commands) {
    Write-Output "--- 发送「$command」 ---"
    Write-Output (Send-DebugCommand $command)
    Start-Sleep -Seconds 1
}

# 应用被杀时 `pidof` 会给出空输出（PowerShell 里是 `$null`），直接 `.Trim()` 会抛
# `InvalidOperation: 不能对 Null 值表达式调用方法`，把"确实崩了"混淆成"脚本写错了"。
# 读到空就记成 `<无>`，让判据落在输出里。
$pidText = & $adbExe shell pidof $Package
$pidAfter = if ([string]::IsNullOrWhiteSpace($pidText)) { "<无>" } else { $pidText.Trim() }
Write-Output "== 结束 pid=$pidAfter =="
