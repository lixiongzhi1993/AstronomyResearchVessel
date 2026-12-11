# 真机防息屏保活（PICO Space Pro / Wi-Fi ADB）。
#
# 为什么需要它：
#   真机戴在头上时看不见宿主在跑什么，一旦设备睡过去，应用退到后台、帧循环停、
#   应用内调试通道（8766）的 `/cmd` 也会排队不执行 —— 表现为"命令超时 / 读数不动"，
#   很容易被误判成链路故障或性能回归。
#
# 已确认的既有设置（2026-12-11 真机读数）：
#   screen_off_timeout = 2147483647、stay_on_while_plugged_in = 15、mStayOn = true。
#   但这两条都**依赖供电**：拔掉电源或系统判定闲置后仍会睡。所以本脚本做两件事：
#     1) start 时把上面两条设置重新钉死（幂等），并 `svc power stayon true`；
#     2) 起一个后台循环，**只在 `mWakefulness` 不是 Awake 时**补一发 `KEYCODE_WAKEUP`。
#   只在睡着时发唤醒：清醒时零输入事件，不会给前台应用/输入派发看门狗添噪声。
#
# 用法：
#   powershell -File tools\device\device-keepalive.ps1 -Action start
#   powershell -File tools\device\device-keepalive.ps1 -Action start -IntervalSeconds 30
#   powershell -File tools\device\device-keepalive.ps1 -Action status
#   powershell -File tools\device\device-keepalive.ps1 -Action stop
#
# 参数：
#   -Action           start / stop / status；`loop` 是内部动作（后台进程用），不要手工调。
#   -Serial           显式指定真机序列号（同时连着多台真机时必须给）。默认要求恰好一台在线真机。
#   -IntervalSeconds  巡检间隔（秒），默认 60。间隔越小越不容易让应用停摆太久，代价是 adb 调用更频繁。
#
# 退出码：0 = 成功；1 = 参数 / 环境错误；2 = 没有可用真机。

param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('start', 'stop', 'status', 'loop')]
    [string]$Action,

    # 显式指定真机序列号；空 = 由 device-common 选「恰好一台在线真机」。
    [string]$Serial = '',

    # 巡检间隔（秒）。默认 60：设备睡着后最多 1 分钟恢复，且每分钟只有一次 adb 往返。
    [int]$IntervalSeconds = 60
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\device-common.ps1"

trap {
    Write-Output ("错误：" + $_.Exception.Message)
    exit 1
}

$repoRoot = Get-SpaceTravelerRepoRoot
$stateDir = Join-Path $repoRoot 'artifacts\device-state'
$statePath = Join-Path $stateDir 'keepalive.json'
$logPath = Join-Path $stateDir 'keepalive.log'

# 读状态文件；不存在或损坏返回 $null（与 wifi-debug.ps1 同一套写法）。
function Read-KeepaliveState {
    if (-not (Test-Path -LiteralPath $statePath)) { return $null }
    try {
        return (Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json)
    } catch {
        return $null
    }
}

# 写状态文件：后台循环靠 `pid` 判断"我是不是当前这一轮"，stop 靠它杀进程。
function Save-KeepaliveState {
    param([int]$ProcessId, [string]$DeviceSerial, [int]$Interval)
    New-Item -ItemType Directory -Force -Path $stateDir | Out-Null
    $state = [ordered]@{
        version         = 1
        pid             = $ProcessId
        serial          = $DeviceSerial
        intervalSeconds = $Interval
        startedAt       = (Get-Date).ToString('o')
        logPath         = $logPath
    }
    $state | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath $statePath -Encoding UTF8
}

# 追加一行带时间戳的日志；日志超过 1 MB 时在 start 阶段滚动一次（见 Reset-KeepaliveLog）。
function Write-KeepaliveLog {
    param([string]$Message)
    $line = "{0}  {1}" -f (Get-Date).ToString('HH:mm:ss'), $Message
    Add-Content -LiteralPath $logPath -Value $line -Encoding UTF8
}

# 启动前滚动过大日志：只留一份 .1，避免长跑会话把 artifacts 撑大。
function Reset-KeepaliveLog {
    if (Test-Path -LiteralPath $logPath) {
        $size = (Get-Item -LiteralPath $logPath).Length
        if ($size -gt 1MB) {
            Move-Item -LiteralPath $logPath -Destination "$logPath.1" -Force
        }
    }
    New-Item -ItemType Directory -Force -Path $stateDir | Out-Null
    if (-not (Test-Path -LiteralPath $logPath)) {
        New-Item -ItemType File -Path $logPath | Out-Null
    }
}

# 读 `dumpsys power` 的 mWakefulness（Awake / Asleep / Dozing / Dreaming）。
# 读不到返回空串，由调用方按"不动作 + 记一行"处理（不抛：设备抖一下不该打断保活）。
function Get-Wakefulness {
    param([string]$DeviceSerial)
    try {
        $result = Invoke-SpaceTravelerAdb -Serial $DeviceSerial -Arguments @('shell', 'dumpsys', 'power')
        foreach ($line in $result.Lines) {
            if ("$line" -match 'mWakefulness=(\w+)') { return $Matches[1] }
        }
    } catch {
        return ''
    }
    return ''
}

# 钉死"不自动息屏"的三条设置（幂等）。
# 注意：这只是把时间窗口拉到最大，**不能替代**周期性唤醒 —— 断电或系统策略仍会让设备睡。
function Set-StayAwake {
    param([string]$DeviceSerial)
    $commands = @(
        @('shell', 'settings', 'put', 'system', 'screen_off_timeout', '2147483647'),
        @('shell', 'settings', 'put', 'global', 'stay_on_while_plugged_in', '15'),
        @('shell', 'svc', 'power', 'stayon', 'true')
    )
    foreach ($command in $commands) {
        $result = Invoke-SpaceTravelerAdb -Serial $DeviceSerial -Arguments $command
        if ($result.ExitCode -ne 0) {
            Write-KeepaliveLog ("设置失败：" + ($command -join ' ') + " -> " + ($result.Lines -join ' '))
        }
    }
}

# 后台巡检循环（内部动作）。
# 退出条件：状态文件消失，或状态里的 pid 不是自己（被 stop 或新一轮 start 取代）。
function Invoke-KeepaliveLoop {
    param([string]$DeviceSerial, [int]$Interval)
    $selfPid = $PID
    $heartbeatCounter = 0
    Write-KeepaliveLog "保活循环启动：serial=$DeviceSerial 间隔=${Interval}s pid=$selfPid"
    while ($true) {
        $state = Read-KeepaliveState
        if (-not $state -or [int]$state.pid -ne $selfPid) {
            Write-KeepaliveLog "保活循环退出：状态文件已被替换或删除（pid=$selfPid）"
            return
        }

        $wakefulness = Get-Wakefulness -DeviceSerial $DeviceSerial
        if ($wakefulness -eq '') {
            Write-KeepaliveLog "读不到 mWakefulness（设备可能离线），本轮跳过"
        } elseif ($wakefulness -ne 'Awake') {
            # 只有睡着时才补唤醒：清醒时发 KEYCODE_WAKEUP 会给输入链路添噪声。
            $wake = Invoke-SpaceTravelerAdb -Serial $DeviceSerial -Arguments @('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
            # 解锁只是尽力而为：PICO 通常没有锁屏，失败不影响唤醒本身。
            $null = Invoke-SpaceTravelerAdb -Serial $DeviceSerial -Arguments @('shell', 'wm', 'dismiss-keyguard')
            $wakeOk = if ($wake.ExitCode -eq 0) { 'ok' } else { "失败($($wake.ExitCode))" }
            Write-KeepaliveLog "设备状态=$wakefulness -> 已补唤醒 $wakeOk"
        } else {
            # 清醒时每 10 轮记一次心跳，证明循环还活着；逐轮记会把日志刷满。
            $heartbeatCounter++
            if ($heartbeatCounter -ge 10) {
                Write-KeepaliveLog "心跳：设备 Awake，循环存活"
                $heartbeatCounter = 0
            }
        }

        Start-Sleep -Seconds $Interval
    }
}

# start：选设备 -> 钉设置 -> 起后台循环 -> 写状态。
function Start-Keepalive {
    param([string]$SerialArg, [int]$Interval)
    $device = Select-SpaceTravelerRealDevice -Serial $SerialArg

    # 已有循环在跑就先停掉，避免两个循环同时发唤醒。
    $existing = Read-KeepaliveState
    if ($existing) {
        $process = Get-Process -Id ([int]$existing.pid) -ErrorAction SilentlyContinue
        if ($process) {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
        }
    }

    New-Item -ItemType Directory -Force -Path $stateDir | Out-Null
    Reset-KeepaliveLog
    Set-StayAwake -DeviceSerial $device.Serial

    $arguments = @(
        '-NoProfile', '-ExecutionPolicy', 'Bypass',
        '-File', $PSCommandPath,
        '-Action', 'loop',
        '-Serial', $device.Serial,
        '-IntervalSeconds', "$Interval"
    )
    $process = Start-Process -FilePath 'powershell.exe' -ArgumentList $arguments -WindowStyle Hidden -PassThru
    Save-KeepaliveState -ProcessId $process.Id -DeviceSerial $device.Serial -Interval $Interval
    Write-KeepaliveLog "保活已开启：serial=$($device.Serial) 间隔=${Interval}s 后台pid=$($process.Id)"

    Write-Output "保活已开启"
    Write-Output "  设备      : $($device.Serial)"
    Write-Output "  巡检间隔  : ${Interval}s"
    Write-Output "  后台 pid  : $($process.Id)"
    Write-Output "  日志      : $logPath"
    Write-Output "  停止      : powershell -File tools\device\device-keepalive.ps1 -Action stop"
}

# stop：杀后台循环并删状态文件（日志保留，便于回看这一轮睡过几次）。
function Stop-Keepalive {
    $state = Read-KeepaliveState
    if (-not $state) {
        Write-Output "保活没有在运行（没有状态文件）"
        return
    }
    $process = Get-Process -Id ([int]$state.pid) -ErrorAction SilentlyContinue
    if ($process) {
        Stop-Process -Id $process.Id -Force
        Write-KeepaliveLog "保活已停止（pid=$($state.pid)）"
        Write-Output "保活已停止（后台 pid $($state.pid)）"
    } else {
        Write-Output "后台进程 $($state.pid) 已不在，清理状态文件"
    }
    Remove-Item -LiteralPath $statePath -Force -ErrorAction SilentlyContinue
}

# status：后台是否活着 + 当前设备电源状态 + 日志尾巴。
function Show-KeepaliveStatus {
    $state = Read-KeepaliveState
    if (-not $state) {
        Write-Output "保活：未开启"
    } else {
        $process = Get-Process -Id ([int]$state.pid) -ErrorAction SilentlyContinue
        $alive = if ($process) { "运行中（pid=$($state.pid)）" } else { "已退出（状态文件残留 pid=$($state.pid)）" }
        Write-Output "保活：$alive"
        Write-Output "  设备      : $($state.serial)"
        Write-Output "  巡检间隔  : $($state.intervalSeconds)s"
        Write-Output "  开启时间  : $($state.startedAt)"
        Write-Output "  日志      : $($state.logPath)"
    }

    # 电源状态单独读一次：即使保活没开，也让人看到设备现在会不会睡。
    try {
        $device = Select-SpaceTravelerRealDevice -Serial $(if ($state) { $state.serial } else { '' })
        $wakefulness = Get-Wakefulness -DeviceSerial $device.Serial
        $timeout = (Invoke-SpaceTravelerAdb -Serial $device.Serial -Arguments @('shell', 'settings', 'get', 'system', 'screen_off_timeout')).Lines -join ''
        $stayOn = (Invoke-SpaceTravelerAdb -Serial $device.Serial -Arguments @('shell', 'settings', 'get', 'global', 'stay_on_while_plugged_in')).Lines -join ''
        Write-Output "设备：$($device.Serial)"
        Write-Output "  mWakefulness              : $wakefulness"
        Write-Output "  screen_off_timeout        : $timeout"
        Write-Output "  stay_on_while_plugged_in  : $stayOn"
    } catch {
        Write-Output "设备电源状态读取失败：$($_.Exception.Message)"
    }

    if (Test-Path -LiteralPath $logPath) {
        Write-Output "--- 日志尾部 ---"
        Get-Content -LiteralPath $logPath -Tail 8 | ForEach-Object { Write-Output $_ }
    }
}

switch ($Action) {
    'start' { Start-Keepalive -SerialArg $Serial -Interval $IntervalSeconds }
    'stop' { Stop-Keepalive }
    'status' { Show-KeepaliveStatus }
    'loop' {
        # 后台进程入口：只跑循环，不写状态（状态由 start 写）。
        $target = Select-SpaceTravelerRealDevice -Serial $Serial
        Invoke-KeepaliveLoop -DeviceSerial $target.Serial -Interval $IntervalSeconds
    }
}
