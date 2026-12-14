# 一轮真机测试的“开始 / 结束”包装：部署 + 日志落盘 + 测完读日志。
#
# 为什么要有它：
#   戴上头显测试时，人不在键盘前，`adb logcat` 的前台窗口看不到；测完再回头抓
#   logcat 已经滚掉。这里在测试开始就把日志写成**两个本机文件**：
#     1) 宿主机流式日志（adb logcat 输出到 artifacts/device-logs/<会话>/host-logcat.log）
#     2) 设备侧滚动日志（/sdcard/Download/SpaceTravelerLogs/live.log，`nohup` 起，
#        拔掉 USB / adb 断开也继续写；2026-12-06 模拟器验证过进程能活过 adb server 重启）
#   测完 `-Action finish` 停下两条日志、把设备侧日志拉回本机、合并并打印摘要。
#
# 用法：
#   powershell -File tools\device\test-session.ps1 -Action start
#   powershell -File tools\device\test-session.ps1 -Action start -Label "降落-A"
#   powershell -File tools\device\test-session.ps1 -Action start -SkipDeploy   # 只开日志，不重装
#   powershell -File tools\device\test-session.ps1 -Action status
#   powershell -File tools\device\test-session.ps1 -Action finish
#
# 日志目录在 `artifacts/` 下（已 gitignore），不会进公开仓库。
#
# 退出码：0 = 成功；1 = 参数 / 状态错误；2 = 没有可用真机。

param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('start', 'finish', 'status')]
    [string]$Action,

    [string]$Serial = '',

    # 会话名，只用于目录名，方便回头找（例：landing-A / warp-02）
    [string]$Label = '',

    # 只开日志，不构建 / 不安装 / 不启动
    [switch]$SkipDeploy,

    # 不启动设备侧 `nohup logcat`（只留宿主机流式日志）
    [switch]$NoDeviceLog,

    # 结束时不强停应用
    [switch]$KeepAppRunning,

    # start 时覆盖一个残留会话（只在旧会话的宿主机进程已经死掉时）
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\device-common.ps1"

trap {
    Write-Output ("错误：" + $_.Exception.Message)
    exit 1
}

$repoRoot = Get-SpaceTravelerRepoRoot
$sessionRoot = Join-Path $repoRoot 'artifacts\device-logs'
$statePath = Join-Path $sessionRoot 'session.json'
$packageName = 'com.spacetraveler'
$deviceLogDir = '/sdcard/Download/SpaceTravelerLogs'
$deviceLogPath = "$deviceLogDir/live.log"

function Read-SessionState {
    if (-not (Test-Path -LiteralPath $statePath)) { return $null }
    return (Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json)
}

function Test-HostLogProcessAlive {
    param([int]$ProcessId)
    if (-not $ProcessId) { return $false }
    return $null -ne (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue)
}

function Test-DeviceLogProcessAlive {
    param([string]$Serial, [int]$ProcessId)
    if (-not $ProcessId) { return $false }
    $result = Invoke-SpaceTravelerAdb -Serial $Serial -Arguments @('shell', "kill -0 $ProcessId 2>/dev/null && echo alive || echo dead")
    return (($result.Lines -join ' ') -match 'alive')
}

<# 给设备侧滚动日志排「从旧到新」的键。
   规则来自 logcat 的 -r 滚动命名：`live.log.N` 里 N 越大越旧，无后缀的 `live.log` 最新。
   返回 N 供 Sort-Object 降序用（.4=4 → ... → .1=1 → live.log=0）。
   为什么不能按 mtime：`adb pull` 会把本地 mtime 改写成拉取时刻，mtime 顺序就是拉取顺序，
   直接按它排会得到倒序（BUG-0374）。 #>
function Get-RollingLogOrder {
    param([System.IO.FileInfo]$File)
    if ($File.Name -eq 'live.log') { return 0 }
    $suffix = $File.Name -replace '^live\.log\.', ''
    $number = 0
    if ([int]::TryParse($suffix, [ref]$number)) { return $number }
    return 0
}

function Start-Session {
    $target = Select-SpaceTravelerRealDevice -Serial $Serial
    $adb = $target.Adb
    $serial = $target.Serial

    $existing = Read-SessionState
    if ($existing) {
        $hostAlive = Test-HostLogProcessAlive -ProcessId ([int]$existing.hostPid)
        $deviceAlive = Test-DeviceLogProcessAlive -Serial $existing.serial -ProcessId ([int]$existing.devicePid)
        if (($hostAlive -or $deviceAlive) -and -not $Force) {
            throw "已有一轮会话在记录（$($existing.sessionDir)）。先执行 -Action finish，或确认它已失效后加 -Force。"
        }
        Write-Output "发现残留会话（宿主机存活=$hostAlive 设备侧存活=$deviceAlive），按 -Force 覆盖。"
        # 覆盖前先把上一轮的采集进程停掉，否则本轮会有两条 logcat 同时写
        if ($hostAlive) {
            Stop-Process -Id ([int]$existing.hostPid) -Force -ErrorAction SilentlyContinue
        }
        if ($deviceAlive) {
            & $adb -s ([string]$existing.serial) shell "kill $([int]$existing.devicePid) 2>/dev/null" | Out-Null
        }
        Remove-Item -LiteralPath $statePath -Force -ErrorAction SilentlyContinue
    }

    New-Item -ItemType Directory -Force -Path $sessionRoot | Out-Null
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $safeLabel = if ($Label) { '-' + ($Label -replace '[^\w\-]', '_') } else { '' }
    $sessionDir = Join-Path $sessionRoot "$stamp$safeLabel"
    New-Item -ItemType Directory -Force -Path $sessionDir | Out-Null

    $hostLog = Join-Path $sessionDir 'host-logcat.log'
    $hostErr = Join-Path $sessionDir 'host-logcat.err.log'

    Write-Output ("目标真机：{0}（{1}）" -f $serial, $target.Model)
    Write-Output ("会话目录：{0}" -f $sessionDir)

    # 先清设备缓冲，避免上一轮的错误混进这一轮
    & $adb -s $serial logcat -c 2>&1 | Out-Null

    Write-Output '== 启动宿主机流式日志 =='
    $hostProcess = Start-Process -FilePath $adb `
        -ArgumentList @('-s', $serial, 'logcat', '-v', 'threadtime') `
        -RedirectStandardOutput $hostLog `
        -RedirectStandardError $hostErr `
        -PassThru -WindowStyle Hidden
    Write-Output ("宿主机日志：{0}（pid={1}）" -f $hostLog, $hostProcess.Id)

    # adb logcat 正常会一直阻塞；300 ms 内就退出说明设备刚掉线 / 命令被拒。
    Start-Sleep -Milliseconds 300
    if ($hostProcess.HasExited) {
        $errText = if (Test-Path -LiteralPath $hostErr) { (Get-Content -LiteralPath $hostErr -Raw) } else { '' }
        throw ("宿主机 logcat 启动后立即退出（exit={0}）。{1}" -f $hostProcess.ExitCode, $errText.Trim())
    }

    $devicePid = 0
    if (-not $NoDeviceLog) {
        Write-Output '== 启动设备侧滚动日志（拔线后继续写）=='
        # 远程命令整体作为一个参数传给 adb shell。`$!` 用单引号字符串保留，
        # 由设备上的 sh 展开成后台进程 pid。
        $remote = 'mkdir -p {0}; rm -f {0}/live.log*; nohup logcat -v threadtime -f {0}/live.log -r 8192 -n 4 >/dev/null 2>&1 & echo $!' -f $deviceLogDir
        $started = Invoke-SpaceTravelerAdb -Serial $serial -Arguments @('shell', $remote)
        $pidText = ($started.Lines | Where-Object { "$_" -match '^\s*\d+\s*$' } | Select-Object -Last 1)
        if ($pidText) {
            $devicePid = [int]($pidText.Trim())
            Write-Output ("设备侧日志：{0}（pid={1}）" -f $deviceLogPath, $devicePid)
        } else {
            Write-Output '设备侧日志没有起来（拿不到 pid）；宿主机日志仍然有效。'
            Write-Output (($started.Lines | Select-Object -Last 3) -join "`n")
        }
    }

    if (-not $SkipDeploy) {
        Write-Output '== 构建 / 安装 / 启动 =='
        & "$PSScriptRoot\install-run.ps1" -Serial $serial
        if ($LASTEXITCODE -ne 0) {
            # devicePid=0 时绝不能执行 `kill 0`（会杀整个进程组）
            if ($devicePid -gt 0) {
                & $adb -s $serial shell "kill $devicePid 2>/dev/null" | Out-Null
            }
            Stop-Process -Id $hostProcess.Id -Force -ErrorAction SilentlyContinue
            throw "部署失败，已撤销本轮日志采集。"
        }
    }

    $state = [ordered]@{
        version     = 1
        startedAt   = (Get-Date).ToString('o')
        label       = $Label
        serial      = $serial
        sessionDir  = $sessionDir
        hostLog     = $hostLog
        hostErr     = $hostErr
        hostPid     = $hostProcess.Id
        deviceLogDir = $deviceLogDir
        deviceLog   = $deviceLogPath
        devicePid   = $devicePid
    }
    $state | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $statePath -Encoding UTF8

    Write-Output ''
    Write-Output '现在开始戴头显测试。结束后执行：'
    Write-Output ("  powershell -File tools\device\test-session.ps1 -Action finish")
}

function Finish-Session {
    $state = Read-SessionState
    if (-not $state) {
        throw "没有进行中的会话（$statePath 不存在）。先执行 -Action start。"
    }

    $adb = Resolve-SpaceTravelerAdb
    $serial = [string]$state.serial
    $sessionDir = [string]$state.sessionDir
    $hostLog = [string]$state.hostLog
    $hostPid = [int]$state.hostPid
    $devicePid = [int]$state.devicePid

    Write-Output '== 停止日志 =='
    if (Test-HostLogProcessAlive -ProcessId $hostPid) {
        Stop-Process -Id $hostPid -Force -ErrorAction SilentlyContinue
        Write-Output ("宿主机日志已停（pid={0}）" -f $hostPid)
    } else {
        Write-Output ("宿主机日志进程已不在（pid={0}）" -f $hostPid)
    }

    if ($devicePid -gt 0) {
        & $adb -s $serial shell "kill $devicePid 2>/dev/null" | Out-Null
        Write-Output ("设备侧日志已停（pid={0}）" -f $devicePid)
    }

    Start-Sleep -Milliseconds 800

    # 设备缓冲里最后几秒可能还没写进滚动文件，补一份快照
    $finalSnapshot = Join-Path $sessionDir 'device-final-snapshot.log'
    $snapshot = & $adb -s $serial logcat -d -v threadtime 2>&1
    $snapshot | Set-Content -LiteralPath $finalSnapshot -Encoding UTF8

    Write-Output '== 拉回设备侧日志 =='
    $localDeviceDir = Join-Path $sessionDir 'device'
    New-Item -ItemType Directory -Force -Path $localDeviceDir | Out-Null
    $pull = & $adb -s $serial pull $state.deviceLogDir $localDeviceDir 2>&1
    $pullText = ($pull | ForEach-Object { "$_" }) -join "`n"
    Write-Output $pullText

    $combinedDeviceLog = Join-Path $sessionDir 'device-log-combined.log'
    $deviceFiles = @(Get-ChildItem -LiteralPath $localDeviceDir -Recurse -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -like 'live.log*' } | Sort-Object { Get-RollingLogOrder -File $_ } -Descending)
    if ($deviceFiles.Count -gt 0) {
        # 排序**不按 mtime**：`adb pull` 会把本地文件的修改时间改写成拉取时刻，
        # 于是 mtime 顺序 = 拉取顺序（live.log 最先被拉），合并出来是**倒序**——
        # 实测 BUG-0374 前：合并文件第一行 06:43:10、最后一行 06:36:44，摘要的
        # 「时间范围」和 tail 全都指错方向。滚动文件名的数字越大越旧、`live.log` 最新，
        # 按这个规则排序才是真正的从旧到新。
        # 用 List 逐行 Add：几十万行时 `$array +=` 是 O(n²)，会把 finish 拖到几分钟。
        $merged = New-Object System.Collections.Generic.List[string]
        foreach ($file in $deviceFiles) {
            foreach ($line in [System.IO.File]::ReadLines($file.FullName, [System.Text.Encoding]::UTF8)) {
                $merged.Add($line)
            }
        }
        # 无 BOM：与 logcat 原始字节一致，也避免下游工具把 BOM 当第一行内容
        [System.IO.File]::WriteAllLines($combinedDeviceLog, $merged, (New-Object System.Text.UTF8Encoding($false)))
        Write-Output ("设备侧日志：{0}（{1} 个滚动文件，合并 {2} 行）" -f $combinedDeviceLog, $deviceFiles.Count, $merged.Count)
    } else {
        Write-Output '没有拉到设备侧日志（可能 -NoDeviceLog 或设备侧进程没起来）。'
    }

    # 设备上的日志清掉，避免下一轮 / 存储越积越多（本机已有副本）
    & $adb -s $serial shell "rm -f $($state.deviceLogDir)/live.log*" 2>&1 | Out-Null

    if (-not $KeepAppRunning) {
        & $adb -s $serial shell am force-stop $packageName 2>&1 | Out-Null
    }

    Remove-Item -LiteralPath $statePath -Force -ErrorAction SilentlyContinue

    Write-Output '== 日志摘要 =='
    if (Test-Path -LiteralPath $hostLog) {
        # 用子进程跑，避免 log-read 的 exit 影响到本脚本
        & powershell -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\log-read.ps1" -Path $hostLog -Tail 30
    }
    if (Test-Path -LiteralPath $combinedDeviceLog) {
        Write-Output ''
        Write-Output '-- 设备侧（独立于 adb 连接，覆盖拔线时段）--'
        & powershell -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\log-read.ps1" -Path $combinedDeviceLog -Tail 10
    }

    Write-Output ''
    Write-Output ("本轮全部证据：{0}" -f $sessionDir)
    Write-Output '   host-logcat.log        宿主机流式日志'
    Write-Output '   device-log-combined.log 设备侧滚动日志（拔线也写）'
    Write-Output '   device-final-snapshot.log 结束时的 logcat 快照'
    Write-Output '   device\                原始滚动文件'
}

function Show-SessionStatus {
    $state = Read-SessionState
    if (-not $state) {
        Write-Output '没有进行中的会话。'
        return
    }
    $hostAlive = Test-HostLogProcessAlive -ProcessId ([int]$state.hostPid)
    $deviceAlive = Test-DeviceLogProcessAlive -Serial $state.serial -ProcessId ([int]$state.devicePid)
    Write-Output ("会话目录：{0}" -f $state.sessionDir)
    Write-Output ("开始时间：{0}" -f $state.startedAt)
    Write-Output ("目标设备：{0}" -f $state.serial)
    Write-Output ("宿主机日志：{0}（存活={1}）" -f $state.hostLog, $hostAlive)
    Write-Output ("设备侧日志：{0}（存活={1}）" -f $state.deviceLog, $deviceAlive)
    if (Test-Path -LiteralPath $state.hostLog) {
        $size = (Get-Item -LiteralPath $state.hostLog).Length
        Write-Output ("宿主机日志大小：{0:N0} B" -f $size)
    }
}

switch ($Action) {
    'start' { Start-Session }
    'finish' { Finish-Session }
    'status' { Show-SessionStatus }
}
