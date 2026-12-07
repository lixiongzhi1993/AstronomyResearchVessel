# 局域网红外真机调试通道开关（WiFi ADB / 经典 TCP 模式）。
#
# 为什么需要它：
#   真机戴在头上测试时，USB 线不可靠（社区实测有 UsbFfs 反复断连）。
#   本脚本把「用 USB 开一次无线端口 → 之后全靠 Wi-Fi 调试 → 收工还原 USB 模式」
#   做成两条命令，避免每次手工拼 `adb tcpip` / `adb connect` / `adb disconnect`。
#
# 用法：
#   powershell -File tools\device\wifi-debug.ps1 -Action start            # 开启（默认端口 8020）
#   powershell -File tools\device\wifi-debug.ps1 -Action start -Port 8020
#   powershell -File tools\device\wifi-debug.ps1 -Action status
#   powershell -File tools\device\wifi-debug.ps1 -Action stop             # 关闭并还原 USB 模式
#
# 三条硬事实（真机实测 2026-12-06）：
#   1. `tcpip` 之后 USB 连接仍然可用，两条连接同时在线是正常的；
#   2. 二者是同一台物理机（ro.serialno 相同），按 serial 计数会误判成两台；
#   3. 设备重启后端口失效（persist.adb.tcp.port 为空），必须重新 start。
#
# 退出码：0 = 成功；1 = 参数 / 环境错误；2 = 没有可用真机。

param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('start', 'stop', 'status')]
    [string]$Action,

    # 设备端 adbd 的 TCP 端口。本机约定 8020（用户 2026-12-06 分配），
    # AOSP 默认 5555；与「应用内调试指令通道 8766」完全无关，别混。
    [int]$Port = 8020,

    # 显式指定 USB 侧序列号（同时连着多台真机时必须给）
    [string]$Serial = '',

    # start 时如果端口已被占用 / 已连接，是否重来一次
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\device-common.ps1"

trap {
    Write-Output ("错误：" + $_.Exception.Message)
    exit 1
}

$repoRoot = Get-SpaceTravelerRepoRoot
$stateDir = Join-Path $repoRoot 'artifacts\device-state'
$statePath = Join-Path $stateDir 'wifi-debug.json'

# 无线设备的 serial 形如 192.168.31.124:8020，用「以数字开头且含冒号」识别。
# 不写成 -like 'emulator-*' 的反面：USB 序列号也可能有冒号以外的形态，这里只认 IPv4:端口。
function Test-WifiSerial {
    param([string]$Value)
    return ($Value -match '^\d{1,3}(\.\d{1,3}){3}:\d{1,5}$')
}

function Read-WifiState {
    if (-not (Test-Path -LiteralPath $statePath)) { return $null }
    try {
        return (Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json)
    } catch {
        return $null
    }
}

function Save-WifiState {
    param([string]$IpAddress, [string]$SerialNumber, [int]$TcpPort)
    New-Item -ItemType Directory -Force -Path $stateDir | Out-Null
    $state = [ordered]@{
        version     = 1
        ip          = $IpAddress
        serial      = $SerialNumber
        port        = $TcpPort
        startedAt   = (Get-Date).ToString('o')
        endpoint    = "$IpAddress`:$TcpPort"
    }
    $state | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath $statePath -Encoding UTF8
}

# 读设备在 wlan0 上的 IPv4。
#
# 优先 `ip route`（一行内的 `src` 就是首选源地址，最可靠）；
# 拿不到时退回 `ip addr show wlan0`。两者都拿不到就返回空串。
function Get-DeviceWifiAddress {
    param([string]$Adb, [string]$TargetSerial)

    $route = & $Adb -s $TargetSerial shell 'ip route' 2>&1
    foreach ($line in @($route)) {
        $text = "$line"
        if ($text -match 'wlan0' -and $text -match 'src\s+(?<ip>\d{1,3}(\.\d{1,3}){3})') {
            return $Matches['ip']
        }
    }
    $address = & $Adb -s $TargetSerial shell 'ip addr show wlan0' 2>&1
    foreach ($line in @($address)) {
        $text = "$line"
        if ($text -match 'inet\s+(?<ip>\d{1,3}(\.\d{1,3}){3})') {
            return $Matches['ip']
        }
    }
    return ''
}

# 把无线连接连上来：adbd 重启后头一两次 connect 常失败（端口还没起），所以重试。
function Connect-WifiEndpoint {
    param([string]$Adb, [string]$Endpoint, [int]$Attempts = 5)

    for ($attempt = 1; $attempt -le $Attempts; $attempt++) {
        $output = & $Adb connect $Endpoint 2>&1
        $text = (@($output) | ForEach-Object { "$_" }) -join ' '
        $devices = @(Get-SpaceTravelerAdbDevices -Adb $Adb)
        $hit = @($devices | Where-Object { $_.Serial -eq $Endpoint })
        if ($hit.Count -gt 0 -and $hit[0].State -eq 'device') {
            return [pscustomobject]@{ Ok = $true; Message = $text }
        }
        if ($hit.Count -gt 0 -and $hit[0].State -eq 'unauthorized') {
            return [pscustomobject]@{ Ok = $false; Message = 'unauthorized' }
        }
        Start-Sleep -Seconds $attempt
    }
    return [pscustomobject]@{ Ok = $false; Message = 'connect 重试 5 次仍未变成 device' }
}

function Start-WifiDebug {
    $adb = Resolve-SpaceTravelerAdb
    $devices = @(Get-SpaceTravelerAdbDevices -Adb $adb)
    if ($devices.Count -eq 0) {
        throw "没有检测到任何 adb 设备。先插 USB 线并打开『开发者 > USB 调试』。"
    }

    $wifiDevices = @($devices | Where-Object { (Test-WifiSerial $_.Serial) })
    $existing = @($wifiDevices | Where-Object { $_.Serial -match ":$Port$" -and $_.State -eq 'device' })
    if ($existing.Count -gt 0 -and -not $Force) {
        $endpoint = $existing[0].Serial
        $serialNumber = (& $adb -s $endpoint shell getprop ro.serialno 2>&1 | Out-String).Trim()
        Write-Output "无线调试已经在运行：$endpoint（ro.serialno=$serialNumber）"
        Write-Output '不需要重复开启。要关闭请执行 -Action stop。'
        return
    }

    # 开端口需要一条「现在就能执行 adb」的连接：优先 USB（serial 不含冒号）。
    $usbDevices = @($devices | Where-Object { -not (Test-WifiSerial $_.Serial) -and -not $_.IsEmulator })
    if ($Serial) {
        $usbDevices = @($usbDevices | Where-Object { $_.Serial -eq $Serial })
    }
    if ($usbDevices.Count -eq 0) {
        # 没有 USB，但也许已经连着一台无线设备：那就用它重新开端口（换端口场景）。
        $fallback = @($wifiDevices | Where-Object { $_.State -eq 'device' })
        if ($fallback.Count -eq 1) {
            $usbDevices = $fallback
            Write-Output "没有 USB 侧的设备，改用已连接的无线设备 $($fallback[0].Serial) 重设端口。"
        } else {
            $unauthorized = @($devices | Where-Object { -not $_.IsEmulator -and $_.State -eq 'unauthorized' })
            if ($unauthorized.Count -gt 0) {
                throw "真机已连接但未授权。戴上头显，在「允许 USB 调试？」里勾『一律允许』再试。`n$(Format-SpaceTravelerDevices $unauthorized)"
            }
            throw "没有可用的真机 USB 连接，无法开启无线端口。`n当前设备：`n$(Format-SpaceTravelerDevices $devices)"
        }
    }
    if ($usbDevices.Count -gt 1) {
        throw "检测到多台真机，不自动挑。请用 -Serial 指定：`n$(Format-SpaceTravelerDevices $usbDevices)"
    }

    $target = $usbDevices[0]
    if ($target.State -ne 'device') {
        throw "目标设备 $($target.Serial) 状态是 $($target.State)，不是 device。先在头显上确认授权。"
    }

    $serialNumber = (& $adb -s $target.Serial shell getprop ro.serialno 2>&1 | Out-String).Trim()
    if (-not $serialNumber) { throw "读不到 ro.serialno（设备 $($target.Serial) 可能刚掉线）。" }

    $ipAddress = Get-DeviceWifiAddress -Adb $adb -TargetSerial $target.Serial
    if (-not $ipAddress) {
        throw "读不到设备的 Wi-Fi 地址。确认头显已连上与本机同一个 Wi-Fi 网段。"
    }
    $endpoint = "$ipAddress`:$Port"

    Write-Output "目标真机：$($target.Serial)（ro.serialno=$serialNumber）"
    Write-Output "设备 Wi-Fi 地址：$ipAddress，准备监听端口 $Port"

    $tcpipOutput = & $adb -s $target.Serial tcpip $Port 2>&1
    Write-Output (($tcpipOutput | ForEach-Object { "$_" }) -join ' ')

    # adbd 重启需要一点时间；马上 connect 会拿到 connection refused。
    Start-Sleep -Seconds 2
    $connect = Connect-WifiEndpoint -Adb $adb -Endpoint $endpoint
    if (-not $connect.Ok) {
        if ($connect.Message -eq 'unauthorized') {
            throw "无线连接 $endpoint 需要授权：戴上头显点『允许 USB 调试』（这次是网络密钥提示）。再跑一次 -Action start。"
        }
        throw "连接 $endpoint 失败：$($connect.Message)。`n排查顺序：1) 同网段；2) 设备防火墙；3) 重插 USB 后重跑本命令。"
    }

    # 归一校验：无线侧读到的 ro.serialno 必须与 USB 侧一致，否则「一台机器两个名字」会被当成两台。
    $remoteSerial = (& $adb -s $endpoint shell getprop ro.serialno 2>&1 | Out-String).Trim()
    if ($remoteSerial -and $remoteSerial -ne $serialNumber) {
        throw "无线端点 $endpoint 的 ro.serialno=$remoteSerial，与 USB 侧 $serialNumber 不一致；拒绝把两台不同设备当成一台。"
    }

    Save-WifiState -IpAddress $ipAddress -SerialNumber $serialNumber -TcpPort $Port

    Write-Output ''
    Write-Output "无线调试已就绪：$endpoint"
    Write-Output '  之后所有命令都要带 -s（模拟器与真机同时在线时尤其重要）：'
    Write-Output "    adb -s $endpoint shell getprop ro.serialno"
    Write-Output "  应用内调试通道（真机可直连，不需要 adb forward）："
    Write-Output "    http://$ipAddress`:8766/cmd?c=status"
    Write-Output '  收工请执行 -Action stop（会断开无线并还原 USB 模式）。'
}

function Stop-WifiDebug {
    $adb = Resolve-SpaceTravelerAdb
    $state = Read-WifiState
    $devices = @(Get-SpaceTravelerAdbDevices -Adb $adb)

    # 要断开的端点：状态文件里那个 + 当前匹配本端口的无线设备（防止状态文件丢过）。
    $targets = New-Object System.Collections.Generic.List[string]
    if ($state -and $state.endpoint) { $targets.Add([string]$state.endpoint) }
    foreach ($device in $devices) {
        if ((Test-WifiSerial $device.Serial) -and ($device.Serial -match ":$Port$") -and -not $targets.Contains($device.Serial)) {
            $targets.Add($device.Serial)
        }
    }

    if ($targets.Count -eq 0) {
        Write-Output "没有发现端口 $Port 上的无线连接，无需断开。"
    }
    foreach ($endpoint in $targets) {
        # 用 Invoke-SpaceTravelerAdbGlobal 而不是 `& $adb disconnect ...`：端点本来就没连时
        # adb 会往 stderr 写 `error: no such device` 并退 1，在 Stop 偏好下会打断整个脚本。
        $result = Invoke-SpaceTravelerAdbGlobal -Arguments @('disconnect', $endpoint)
        $text = (($result.Lines -join ' ').Trim())
        if ($result.ExitCode -eq 0) {
            Write-Output ("断开 {0}：{1}" -f $endpoint, $text)
        } elseif ($text -match 'no such device') {
            # 幂等：状态文件里记着、但连接早已断了（换网段 / 设备重启 / 手工 disconnect 过）。
            Write-Output ("断开 {0}：本来就没连（adb: no such device），已跳过" -f $endpoint)
        } else {
            Write-Output ("断开 {0}：失败（退出码 {1}）：{2}" -f $endpoint, $result.ExitCode, $text)
        }
    }

    # 还原 USB 模式：让 adbd 不再监听 TCP 端口。
    # 只有在 USB 侧确实在线时才执行——否则这一步会把当前唯一的链路弄断，
    # 而无法确认设备是否真的退出 TCP 模式（下一轮 start 仍会重设一遍，不会留下隐患）。
    $usbDevices = @($devices | Where-Object { -not (Test-WifiSerial $_.Serial) -and -not $_.IsEmulator -and $_.State -eq 'device' })
    if ($usbDevices.Count -eq 1) {
        # 同上面的理由：adbd 正在重启时 `adb usb` 可能失败并写 stderr，不能让它打断收尾。
        $result = Invoke-SpaceTravelerAdbGlobal -Arguments @('-s', $usbDevices[0].Serial, 'usb')
        $text = (($result.Lines -join ' ').Trim())
        if ($result.ExitCode -eq 0) {
            Write-Output ("还原 USB 模式：{0}" -f $text)
        } else {
            Write-Output ("还原 USB 模式：失败（退出码 {0}）：{1} —— 下次 start 会重设端口。" -f $result.ExitCode, $text)
        }
    } elseif ($usbDevices.Count -gt 1) {
        Write-Output '检测到多台真机，跳过 usb 还原（避免打错设备）；下次 start 会重新设端口。'
    } else {
        Write-Output 'USB 侧不在线，跳过 usb 还原（adbd 仍可能在监听 TCP 端口；下次 start 会重设）。'
    }

    if (Test-Path -LiteralPath $statePath) {
        Remove-Item -LiteralPath $statePath -Force -ErrorAction SilentlyContinue
    }

    Write-Output ''
    Write-Output '无线调试已关闭。剩余设备：'
    Write-Output (Format-SpaceTravelerDevices @(Get-SpaceTravelerAdbDevices -Adb $adb))
}

function Show-WifiDebugStatus {
    $adb = Resolve-SpaceTravelerAdb
    $devices = @(Get-SpaceTravelerAdbDevices -Adb $adb)
    $state = Read-WifiState

    Write-Output '=== adb 设备 ==='
    Write-Output (Format-SpaceTravelerDevices $devices)
    Write-Output ''
    Write-Output "=== 端口 $Port 的无线连接 ==="
    $wifi = @($devices | Where-Object { (Test-WifiSerial $_.Serial) -and ($_.Serial -match ":$Port$") })
    if ($wifi.Count -eq 0) {
        Write-Output '（无）—— 当前是 USB 模式或未开启无线调试。'
    } else {
        foreach ($device in $wifi) {
            $serialNumber = (& $adb -s $device.Serial shell getprop ro.serialno 2>&1 | Out-String).Trim()
            Write-Output ("  {0}  state={1}  ro.serialno={2}" -f $device.Serial, $device.State, $serialNumber)
        }
    }
    if ($state) {
        Write-Output ''
        Write-Output ("状态文件：{0}（{1} 开启）" -f $statePath, $state.startedAt)
    }
}

switch ($Action) {
    'start' { Start-WifiDebug }
    'stop' { Stop-WifiDebug }
    'status' { Show-WifiDebugStatus }
}
