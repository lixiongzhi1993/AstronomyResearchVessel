# 读一份（或一目录）真机测试日志，打印时间范围 / 致命标记 / 关键事件 / 末尾若干行。
#
# 用法：
#   powershell -File tools\device\log-read.ps1 -Path artifacts\device-logs\<会话>\host-logcat.log
#   powershell -File tools\device\log-read.ps1 -Path <目录> -Tail 80
#   powershell -File tools\device\log-read.ps1 -Path <文件> -Pattern "DOCK|SURFACE|NO_ENTRY"
#
# 判据口径：
#   - 只有日志行能当证据；“画面看着对”不算。
#   - `FATAL EXCEPTION` / `ANR in` / `Process ... has died` 出现即退出码 1，
#     调用方据此判定这一轮有崩溃，不需要人再逐行看。
#
# 退出码：0 = 没发现致命标记；1 = 发现致命标记；2 = 文件不存在 / 读不到。

param(
    [Parameter(Mandatory = $true)]
    [string]$Path,

    # 末尾打印多少行（只打印应用相关行，避免被系统日志淹没）
    [int]$Tail = 40,

    # 额外正则；命中行会全量列出（最多 300 行）
    [string]$Pattern = '',

    # 是否把致命标记当失败（默认是；做“只看一眼”时可关）
    [bool]$FailOnFatal = $true,

    # 只把这个包的崩溃算作本轮失败（系统里别的进程崩了不算）
    [string]$Package = 'com.spacetraveler'
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $Path)) {
    Write-Output "找不到日志：$Path"
    exit 2
}

$sourceFiles = @()
if ((Get-Item -LiteralPath $Path).PSIsContainer) {
    $sourceFiles = @(Get-ChildItem -LiteralPath $Path -Recurse -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -like '*.log*' } | Sort-Object LastWriteTime)
    if ($sourceFiles.Count -eq 0) {
        Write-Output "目录里没有日志文件：$Path"
        exit 2
    }
} else {
    $sourceFiles = @(Get-Item -LiteralPath $Path)
}

# 逐文件读入内存；真机单轮测试的日志通常在几 MB 到几十 MB，按行处理而不是整份字符串拼接。
$lines = New-Object System.Collections.Generic.List[string]
foreach ($file in $sourceFiles) {
    foreach ($line in [System.IO.File]::ReadLines($file.FullName, [System.Text.Encoding]::UTF8)) {
        $lines.Add($line)
    }
}

if ($lines.Count -eq 0) {
    Write-Output "日志是空的：$Path"
    exit 2
}

# 应用相关行：本项目 TAG 不统一（SpaceTraveler / ST-TRACE / ST-TELESCOPE-* 等），
# 再加崩溃与进程死亡的系统行。只用于摘要与末尾打印，不影响致命标记的全量扫描。
$appPattern = 'SpaceTraveler|ST-TRACE|ST-COCKPIT|ST-TELESCOPE|EARTH-|IMMERSIVE-CHART|CockpitOcclusion|GroundDetailTextures|com\.spacetraveler|AndroidRuntime|ActivityManager|FATAL|ANR in'
$appLines = @($lines | Where-Object { $_ -match $appPattern })

# 崩溃不能只看“有没有 AndroidRuntime”：系统里别的进程崩了也会出现同样的 TAG。
# `FATAL EXCEPTION` 行本身不带包名，取它后面 40 行找 `Process: <包名>`；
# ANR / 进程死亡 / native abort 的行通常自带包名，直接匹配。
$escapedPackage = [regex]::Escape($Package)
$fatalLines = New-Object System.Collections.Generic.List[string]
for ($index = 0; $index -lt $lines.Count; $index++) {
    $line = $lines[$index]
    if ($line -match 'FATAL EXCEPTION') {
        # 只看这一份崩溃的头部：遇到下一条 FATAL EXCEPTION 就停，
        # 否则后一份崩溃的 `Process: com.spacetraveler` 会把前一份别的进程的崩溃也算进来。
        $end = [Math]::Min($index + 40, $lines.Count - 1)
        $blockLines = New-Object System.Collections.Generic.List[string]
        for ($cursor = $index; $cursor -le $end; $cursor++) {
            if ($cursor -gt $index -and $lines[$cursor] -match 'FATAL EXCEPTION') { break }
            $blockLines.Add($lines[$cursor])
        }
        $block = $blockLines -join "`n"
        if ($block -match ("Process:\s*{0}[,\s]" -f $escapedPackage)) {
            $fatalLines.Add($line)
        }
    } elseif ($line -match ("ANR in {0}|Process {0}.*has died|Force finishing.*{0}" -f $escapedPackage)) {
        $fatalLines.Add($line)
    } elseif ($line -match 'Abort message|SIGSEGV|SIGABRT' -and $line -match $escapedPackage) {
        $fatalLines.Add($line)
    }
}

function Get-TimeBounds {
    param([System.Collections.Generic.List[string]]$LogLines)
    $timePattern = '^(?<time>\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3})'
    $first = ''
    $last = ''
    foreach ($line in $LogLines) {
        if ($line -match $timePattern) {
            $first = $Matches['time']
            break
        }
    }
    for ($i = $LogLines.Count - 1; $i -ge 0; $i--) {
        if ($LogLines[$i] -match $timePattern) {
            $last = $Matches['time']
            break
        }
    }
    return [pscustomobject]@{ First = $first; Last = $last }
}

$bounds = Get-TimeBounds -LogLines $lines

Write-Output "== 日志 =="
Write-Output ("来源      : {0}" -f ($sourceFiles.FullName -join '; '))
Write-Output ("总行数    : {0}" -f $lines.Count)
Write-Output ("应用相关  : {0}" -f $appLines.Count)
Write-Output ("时间范围  : {0}  ->  {1}" -f $(if ($bounds.First) { $bounds.First } else { '未知' }), $(if ($bounds.Last) { $bounds.Last } else { '未知' }))
Write-Output ("致命标记  : {0}" -f $fatalLines.Count)
Write-Output ''

# 关键事件计数：这些是本项目调试最常拿来当判据的几类
$markers = [ordered]@{
    'OPENING（启动）'        = 'OPENING'
    'CABIN-LAYOUT（进 Stage）' = 'CABIN-LAYOUT'
    'FLIGHT-SAVE（存档）'    = 'FLIGHT-SAVE'
    'DEBUG-CMD（指令通道）'  = 'DEBUG-CMD'
    'ST-TRACE（飞行追踪）'   = 'ST-TRACE'
    'NO_ENTRY（材质缺条目）' = 'NO_ENTRY'
    'Exception'              = 'Exception'
    'Killed / died'          = 'Killed|has died'
}
Write-Output '== 关键事件 =='
foreach ($key in $markers.Keys) {
    $count = @($lines | Where-Object { $_ -match $markers[$key] }).Count
    Write-Output ("{0,-24}: {1}" -f $key, $count)
}
Write-Output ''

if ($fatalLines.Count -gt 0) {
    Write-Output '== 致命标记（全部）=='
    $fatalLines | Select-Object -First 80 | ForEach-Object { Write-Output $_ }
    if ($fatalLines.Count -gt 80) { Write-Output ("... 还有 {0} 行" -f ($fatalLines.Count - 80)) }
    Write-Output ''
}

if ($Pattern) {
    $matches = @($lines | Where-Object { $_ -match $Pattern })
    Write-Output ("== 正则命中：$Pattern（{0} 行）==" -f $matches.Count)
    $matches | Select-Object -First 300 | ForEach-Object { Write-Output $_ }
    if ($matches.Count -gt 300) { Write-Output ("... 还有 {0} 行" -f ($matches.Count - 300)) }
    Write-Output ''
}

Write-Output ("== 末尾 {0} 行（应用相关）==" -f $Tail)
$appLines | Select-Object -Last $Tail | ForEach-Object { Write-Output $_ }

if ($FailOnFatal -and $fatalLines.Count -gt 0) {
    exit 1
}
exit 0
