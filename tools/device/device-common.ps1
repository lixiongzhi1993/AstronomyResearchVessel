# 真机测试公共函数：解析 adb、列出设备、选定目标、读取属性。
#
# 用法（在本目录的脚本里 dot-source）：
#   . "$PSScriptRoot\device-common.ps1"
#
# 三条约定：
#   1. **默认只认真机**（序列号不以 `emulator-` 开头）。真机测试脚本绝不悄悄挑模拟器。
#   2. 同时连着模拟器与真机时，**不自动挑**：报错并列出候选，让调用方用 `-Serial` 指定。
#   3. adb 优先用仓库内 `docs/emulator/pico-sdk/platform-tools/adb.exe`，新机器 PATH 上通常没有 adb。
#
# 这些函数只读设备状态，不安装、不改设置；写操作留在调用脚本里，便于审阅。

$script:RepoRootPath = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path

# 返回仓库根目录（绝对路径）。
function Get-SpaceTravelerRepoRoot {
    return $script:RepoRootPath
}

# 解析可用的 adb 可执行文件。
#
# 优先仓库内 platform-tools（与模拟器脚本同一口径），其次 PATH。
# 都找不到时抛错，而不是让后续命令报“找不到 adb”这种含糊信息。
function Resolve-SpaceTravelerAdb {
    $repoAdb = Join-Path $script:RepoRootPath "docs\emulator\pico-sdk\platform-tools\adb.exe"
    if (Test-Path -LiteralPath $repoAdb) { return $repoAdb }
    $command = Get-Command adb -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    throw "找不到 adb：仓库内 $repoAdb 不存在，PATH 上也没有。先装 Android SDK platform-tools。"
}

# 列出 `adb devices -l` 里的设备。
#
# 返回每个元素含 Serial / State / Model / Device / IsEmulator / Raw。
# `unauthorized` / `offline` 也会返回，由调用方区分并给出人话提示。
function Get-SpaceTravelerAdbDevices {
    param([string]$Adb = (Resolve-SpaceTravelerAdb))

    $devices = @()
    $lines = & $Adb devices -l 2>&1
    foreach ($line in $lines) {
        $text = "$line"
        if ($text -notmatch '^(?<serial>\S+)\s+(?<state>device|unauthorized|offline|no permissions|recovery|sideload)\b(?<rest>.*)$') {
            continue
        }
        # 先取出来：下面的 -match 会覆盖 $Matches
        $serial = $Matches['serial']
        $state = $Matches['state']
        $rest = $Matches['rest']
        $model = ''
        $device = ''
        if ($rest -match 'model:(?<value>\S+)') { $model = $Matches['value'] }
        if ($rest -match 'device:(?<value>\S+)') { $device = $Matches['value'] }
        $devices += [pscustomobject]@{
            Serial     = $serial
            State      = $state
            Model      = $model
            Device     = $device
            IsEmulator = ($serial -like 'emulator-*')
            Raw        = $text.Trim()
        }
    }
    return $devices
}

# 把设备列表格式化成一行一台，用于报错时让人看清候选。
function Format-SpaceTravelerDevices {
    param([object[]]$Devices)

    if (-not $Devices -or $Devices.Count -eq 0) { return '（没有设备）' }
    return (($Devices | ForEach-Object {
        "  {0}  state={1}  model={2}  emulator={3}" -f $_.Serial, $_.State, $_.Model, $_.IsEmulator
    }) -join "`n")
}

# 选定一台**真机**。
#
# -Serial 显式序列号；为空时要求“恰好一台在线真机”。
# 返回含 Adb / Serial / Model / IsEmulator 的对象。
#
# 失败分支都给出可执行的下一步，不只说“失败”：
# - 没有真机：叫用户插线 / 开 USB 调试；
# - 未授权：叫用户戴上头显点“允许”；
# - 多台真机：列出候选，要求 -Serial。
function Select-SpaceTravelerRealDevice {
    param([string]$Serial = '')

    $adb = Resolve-SpaceTravelerAdb
    $devices = @(Get-SpaceTravelerAdbDevices -Adb $adb)

    if ($Serial) {
        $hit = @($devices | Where-Object { $_.Serial -eq $Serial })
        if ($hit.Count -eq 0) {
            throw "指定的设备 $Serial 不在 adb devices 里。当前设备：`n$(Format-SpaceTravelerDevices $devices)"
        }
        if ($hit[0].State -ne 'device') {
            throw "设备 $Serial 的状态是 $($hit[0].State)，不是 device。戴上头显确认 USB 调试授权后再试。"
        }
        return [pscustomobject]@{
            Adb        = $adb
            Serial     = $hit[0].Serial
            Model      = $hit[0].Model
            IsEmulator = $hit[0].IsEmulator
        }
    }

    $realDevices = @($devices | Where-Object { -not $_.IsEmulator -and $_.State -eq 'device' })
    if ($realDevices.Count -eq 1) {
        return [pscustomobject]@{
            Adb        = $adb
            Serial     = $realDevices[0].Serial
            Model      = $realDevices[0].Model
            IsEmulator = $false
        }
    }
    if ($realDevices.Count -gt 1) {
        throw "检测到多台在线真机，不自动挑。请用 -Serial 指定：`n$(Format-SpaceTravelerDevices $realDevices)"
    }

    $unauthorized = @($devices | Where-Object { -not $_.IsEmulator -and $_.State -eq 'unauthorized' })
    if ($unauthorized.Count -gt 0) {
        throw "真机已连接但未授权。戴上头显，在「允许 USB 调试？」弹窗里勾选『一律允许』并确定。`n$(Format-SpaceTravelerDevices $unauthorized)"
    }

    throw "没有检测到真机。检查：`n  1) USB 数据线是否支持数据传输；`n  2) 设置 > 通用 > 开发者 > USB 调试是否打开；`n  3) 是否只连着模拟器。`n当前设备：`n$(Format-SpaceTravelerDevices $devices)"
}

# 执行一条 adb 命令并保留退出码。
#
# Arguments 是传给 adb 的参数数组；远程 shell 命令整体作为一个元素传入。
# 返回含 ExitCode 与 Lines 的对象（Lines 已把 stderr 合并进来）。
function Invoke-SpaceTravelerAdb {
    param(
        [Parameter(Mandatory = $true)][string]$Serial,
        [Parameter(Mandatory = $true)][string[]]$Arguments
    )

    $adb = Resolve-SpaceTravelerAdb
    $output = & $adb -s $Serial @Arguments 2>&1
    $code = $LASTEXITCODE
    return [pscustomobject]@{
        ExitCode = $code
        Lines    = @($output | ForEach-Object { "$_" })
    }
}

# 执行一条 **不带 `-s`** 的 adb 命令（`connect` / `disconnect` / `usb` / `tcpip` 这类全局命令），保留退出码。
#
# 为什么不直接写 `& $adb ... 2>&1`：调用方脚本普遍设了 `$ErrorActionPreference = 'Stop'`，
# 而原生命令写 stderr 会被 PowerShell 包成**终止错误**。典型后果是「断开一个本来就没连的端点」
# —— adb 回 `error: no such device` 并退出 1 —— 把整个脚本打断，后面的状态文件清理与
# USB 还原一行都跑不到（2026-12-06 实测：`wifi-debug.ps1 -Action stop` 在设备离线时直接退出 1）。
# 这里只在**这一条调用**的生命周期内把错误偏好降成 Continue，调用方自己按 ExitCode 判断。
function Invoke-SpaceTravelerAdbGlobal {
    param(
        [Parameter(Mandatory = $true)][string[]]$Arguments
    )

    $adb = Resolve-SpaceTravelerAdb
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $output = & $adb @Arguments 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousPreference
    }
    return [pscustomobject]@{
        ExitCode = $code
        Lines    = @($output | ForEach-Object { "$_" })
    }
}

# 读一条 `getprop`；读不到返回空串（不抛，调用方决定怎么显示）。
function Get-SpaceTravelerDeviceProperty {
    param(
        [Parameter(Mandatory = $true)][string]$Serial,
        [Parameter(Mandatory = $true)][string]$Name
    )

    $result = Invoke-SpaceTravelerAdb -Serial $Serial -Arguments @('shell', 'getprop', $Name)
    return (($result.Lines -join "`n").Trim())
}
