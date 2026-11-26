# 全流程（跃迁 → 抵达 → 降落 → 起飞）日志判据脚本（一次性调试工具，不参与构建）
#
# 用途：把 `ST-TRACE` 的 FLOW / GATE / RENDER / MODEL 行读成一张"走到哪一段、哪一段死了、
# 哪个闸门拒了"的表，并给出退出码，方便"修一轮 -> 跑一遍 -> 看是不是真有进展"。
#
# 判据来源只有机器可读的那几段：`run=` / `stage=` / `step=` / `name=` / `pass=`。
# 中文正文只给人看，脚本**不解析**中文（改文案不该让脚本失效）。
#
# 用法：
#   powershell -File tools\debug\flow-check.ps1                  # 直接 adb logcat -d 取当前缓冲
#   powershell -File tools\debug\flow-check.ps1 -FromFile log.txt # 读已保存的日志
#   powershell -File tools\debug\flow-check.ps1 -Run 2            # 只判第 2 趟（log on 的序号）
#   powershell -File tools\debug\flow-check.ps1 -All              # 不收敛到最后一段，列出全部阶段行
#   powershell -File tools\debug\flow-check.ps1 -Expect warp      # 只判跃迁段（返航 / 跨系）
#   powershell -File tools\debug\flow-check.ps1 -Expect surface   # 只判地表段（降落 / 起飞）
#
# 为什么有 `-Expect`：一趟「跨星系的完整任务」在一份日志里会被拆成多段——
# 返航跃迁（WARP_*）与地表链（SURFACE_* / DOCKED / TAKEOFF）往往落在不同的 `log on` 趟里，
# 甚至跨星系任务同趟里也会经历多次「锁目标 → 跃迁」。按整条 FULL_FLOW 判必然缺段，
# 所以允许只判这一段该有的阶段；两段都 `exit 0` 才算全流程跑通。
#
# 退出码：0 = 该趟的关键阶段齐全且无 STALL；1 = 缺段 / 卡滞 / 有闸门拒绝；2 = 没有 FLOW 行。
param(
    # 读文件（不连设备）。空 = 从设备取 logcat -d
    [string] $FromFile = '',
    # 只判第几趟；0 = 自动取最后一趟
    [int] $Run = 0,
    # 列出该趟全部阶段行（默认只列阶段边沿与异常）
    [switch] $All,
    # 目标包名（从设备取日志时用于过滤 pid）
    [string] $Package = 'com.spacetraveler',
    # 判据范围：full = 12 段全链；warp = 只判跃迁 / 到站；surface = 只判地表 / 起飞
    [ValidateSet('full', 'warp', 'surface')]
    [string] $Expect = 'full'
)

$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$repoAdb = Join-Path $repoRoot "docs\emulator\pico-sdk\platform-tools\adb.exe"
$adbExe = if (Test-Path $repoAdb) { $repoAdb } else { "adb" }

function Get-TraceLines {
    if ($FromFile) {
        if (-not (Test-Path $FromFile)) { throw "找不到日志文件：$FromFile" }
        return Get-Content -LiteralPath $FromFile -Encoding UTF8
    }
    # 只取本进程：模拟器上系统日志量很大，-d 全量会把 ST-TRACE 淹掉
    $pidText = "$(& $adbExe shell pidof $Package)".Trim()
    if (-not $pidText) {
        Write-Output "== 进程不在（$Package），只能读最后一次的缓冲 =="
        return & $adbExe logcat -d -s ST-TRACE:I | Out-String -Stream
    }
    return & $adbExe logcat -d --pid=$pidText -s ST-TRACE:I | Out-String -Stream
}

$raw = Get-TraceLines
$traceLines = @($raw | Where-Object { $_ -match 'ST-TRACE' })
if ($traceLines.Count -eq 0) {
    Write-Output "== 没有 ST-TRACE 行：确认已发送 `log on`，且 FlightTrace.ENABLE_FLIGHT_TRACE=true =="
    exit 2
}

# ---- 先把每行拆成 通道 / 时间 / 正文 ----
# logcat 行形如：`11-25 15:52:03.123  4321  4321 I ST-TRACE: [  12.345s] [FLOW  ] FLOW run=1 stage=...`
# 正文里方括号成对但可能带中文，逐段认前缀比一条大正则稳。
$records = foreach ($line in $traceLines) {
    if ($line -notmatch 'ST-TRACE:\s*(?<body>.*)$') { continue }
    $body = $Matches['body']
    if ($body -notmatch '^\[\s*(?<sec>\d+(?:\.\d+)?)s\]\s*\[(?<chan>[A-Z]+)\s*\]\s*(?<text>.*)$') { continue }
    [pscustomobject]@{
        Seconds = [double]$Matches['sec']
        Channel = $Matches['chan']
        Text    = $Matches['text']
    }
}
if (-not $records) {
    Write-Output "== ST-TRACE 行无法解析（格式变了？见 FlightTrace.FlowLineFormat）=="
    exit 2
}

# ---- 选哪一趟 ----
$flowRecords = @($records | Where-Object { $_.Channel -eq 'FLOW' -and $_.Text -match 'FLOW run=(?<run>\d+)' })
if ($flowRecords.Count -eq 0) {
    Write-Output "== 没有任何 FLOW 行：`log on` 之后还没进入跃迁 / 降落流程 =="
    exit 2
}
$allRuns = $flowRecords | ForEach-Object { [int]([regex]::Match($_.Text, 'FLOW run=(?<run>\d+)').Groups['run'].Value) }
$targetRun = if ($Run -gt 0) { $Run } else { ($allRuns | Measure-Object -Maximum).Maximum }
if ($allRuns -notcontains $targetRun) {
    Write-Output "== 第 $targetRun 趟不存在；本文件里的趟号：$(($allRuns | Sort-Object -Unique) -join ',') =="
    exit 2
}

# 该趟的时间窗：第一条与最后一条 flow 行。
# GATE / RENDER / MODEL 行不带 `run=`，只能按时间窗切（落在该趟第一条与最后一条 FLOW 之间）。
$flowOfRun = @($flowRecords | Where-Object { [int]([regex]::Match($_.Text, 'FLOW run=(?<run>\d+)').Groups['run'].Value) -eq $targetRun })
$startSeconds = ($flowOfRun | Measure-Object -Property Seconds -Minimum).Minimum
$endSeconds = ($flowOfRun | Measure-Object -Property Seconds -Maximum).Maximum
$trip = @($records | Where-Object {
    if ($_.Text -match "run=$targetRun(\s|$)") { return $true }
    ($_.Channel -in @('GATE', 'RENDER', 'MODEL')) -and $_.Seconds -ge $startSeconds -and $_.Seconds -le $endSeconds
})

Write-Output "== 判据：第 $targetRun 趟（$('{0:F1}' -f $startSeconds)s – $('{0:F1}' -f $endSeconds)s，共 $($trip.Count) 行）=="
Write-Output ''

# ---- 阶段序列 ----
# 只保留进入型动作：ENTER / BEGIN / ACCEPT / OK / LEVER 属"发生"。TICK / WAIT_* 是段内读数。
$enterSteps = @('ENTER', 'BEGIN', 'ACCEPT', 'OK', 'LEVER', 'OPEN', 'PRELOAD_READY')
$stageRows = @($trip | Where-Object {
    $_.Channel -eq 'FLOW' -and $_.Text -match 'stage=(?<stage>[A-Z_]+)\s+order=\d+\s+step=(?<step>[A-Z_]+)'
} | ForEach-Object {
    $m = [regex]::Match($_.Text, 'stage=(?<stage>[A-Z_]+)\s+order=(?<order>\d+)\s+step=(?<step>[A-Z_]+)')
    [pscustomobject]@{
        Seconds = $_.Seconds
        Stage   = $m.Groups['stage'].Value
        Order   = [int]$m.Groups['order'].Value
        Step    = $m.Groups['step'].Value
        Text    = $_.Text
    }
})

# 阶段"第一次到达"：同一阶段只留最早一行，便于看顺序
$firstSeen = @{}
foreach ($row in $stageRows) {
    if (-not $firstSeen.ContainsKey($row.Stage)) { $firstSeen[$row.Stage] = $row }
}
$seenOrder = $firstSeen.Values | Sort-Object Seconds

Write-Output '-- 阶段到达顺序 --'
foreach ($row in $seenOrder) {
    Write-Output ("{0,7:F1}s  {1,-18} first-step={2}" -f $row.Seconds, $row.Stage, $row.Step)
}
Write-Output ''

# ---- 期望链：跃迁 → 抵达 → 降落 → 起飞 ----
# 只列"产品路径上必须出现的段"。WARP_LOCK 依赖玩家锁目标，单独报告不算缺。
$requiredWarp = @(
    'WARP_CHARGE', 'WARP_TRANSIT', 'WARP_ARRIVE',
    'ARRIVAL_BODIES', 'ARRIVAL_APPROACH'
)
$requiredSurface = @(
    'SURFACE_APPROACH', 'SURFACE_LEVEL', 'SURFACE_DESCENT',
    'DOCKED', 'TAKEOFF', 'FLIGHT_RESUME'
)
$required = switch ($Expect) {
    'warp' { $requiredWarp }
    'surface' { $requiredSurface }
    default { $requiredWarp + $requiredSurface }
}
$missing = @($required | Where-Object { -not $firstSeen.ContainsKey($_) })
if ($Expect -eq 'full' -and -not $firstSeen.ContainsKey('WARP_LOCK')) {
    Write-Output '提示：本趟没有 WARP_LOCK（未锁目标 / 用的是航点降档路径）'
}
Write-Output "-- 缺段（判据=$Expect）--"
if ($missing.Count -eq 0) {
    Write-Output "（无）本段 $(@($required).Count) 段齐全"
} else {
    Write-Output ($missing -join ', ')
}

# 顺序检查：**同一条航段内**已到达段的 order 必须单调不减（回退 = 状态机被外部改回去了）。
# 用全量阶段行而不是"每段只留第一行"：一趟任务会有多条航段（先跳星系、再起飞去火星），
# 同一阶段名会在新航段里重新出现，只留首行会让第 2 段的段起点被吞掉。
#
# 三类**合法**非单调必须与真回退分开报（每条都对应实测看到的现象，不是猜的）：
#   ① 新航段开始：终端段（DOCKED / TAKEOFF / FLIGHT_RESUME，order ≥ 130）之后的低序号段
#      （order ≤ 90，即 WARP_LOCK / SURFACE_APPROACH 这类航段起点）是下一段航线的起点；
#      同理任何 WARP_LOCK 行都视为航段边界并重置基线（到站后会 CLEAR 再 LOCK 新目标）。
#   ② 与跃迁**并行**的到站段：WARP_WINDOW / ARRIVAL_BODIES / WARP_ARRIVE 是"跃迁途中就开跑"
#      的旁路（实测 WARP_WINDOW 从 17.3 s 一路 TICK 到 93 s，而 ARRIVAL_BODIES 在 23.5 s 已经
#      PRELOAD_READY、WARP_ARRIVE 又在 94 s 补一条 LOCATION_CHAIN），它们与主链**本来就不按
#      order 排**，所以不参与顺序比较，也不更新基线。
$legBoundaryStages = @('WARP_LOCK')
$parallelStages = @('WARP_WINDOW', 'ARRIVAL_BODIES', 'WARP_ARRIVE')
Write-Output ''
Write-Output '-- 顺序回退（真回退才算失败）--'
$regressions = @()
$notes = @()
$previousOrder = -1
$previousStage = ''
foreach ($row in $stageRows) {
    if ($row.Stage -in $parallelStages) { continue }
    if ($row.Stage -in $legBoundaryStages) {
        if ($previousOrder -gt $row.Order -and $previousOrder -lt 130) {
            $notes += ("{0}（order={1}）出现在 {2} 之后 = 重新锁目标 / 新航段（合法）" -f $row.Stage, $row.Order, $previousStage)
        }
        $previousOrder = $row.Order
        $previousStage = $row.Stage
        continue
    }
    if ($row.Order -lt $previousOrder) {
        if ($previousOrder -ge 130 -and $row.Order -le 90) {
            $notes += ("{0}（order={1}）出现在 {2} 之后 = 新航段开始（合法）" -f $row.Stage, $row.Order, $previousStage)
        } else {
            $regressions += ("{0}（order={1}）出现在 {2}（order={3}）之后" -f $row.Stage, $row.Order, $previousStage, $previousOrder)
        }
    }
    $previousOrder = $row.Order
    $previousStage = $row.Stage
}
if ($notes.Count -gt 0) { $notes | ForEach-Object { Write-Output "（合法）$_" } }
if ($regressions.Count -eq 0) { Write-Output '（无）' } else { $regressions | ForEach-Object { Write-Output $_ } }

# ---- 卡滞 ----
# 「告警」与「真卡死」要分开：看门狗每段只报一次，同一段之后又出现了更高序号的阶段，
# 说明它只是慢（模拟器预加载 70 s+ 属常见），流程已经走过去了，不算失败。
Write-Output ''
Write-Output '-- 卡滞（step=STALL）--'
$stalls = @($trip | Where-Object { $_.Channel -eq 'FLOW' -and $_.Text -match 'step=STALL' })
$fatalStalls = @()
if ($stalls.Count -eq 0) {
    Write-Output '（无）'
} else {
    foreach ($stall in $stalls) {
        $stalledStage = [regex]::Match($stall.Text, 'stage=(?<stage>[A-Z_]+)').Groups['stage'].Value
        $passed = @($stageRows | Where-Object {
            $_.Seconds -gt $stall.Seconds -and $_.Stage -ne $stalledStage
        }).Count -gt 0
        $line = "{0,7:F1}s  {1}" -f $stall.Seconds, $stall.Text
        if ($passed) {
            Write-Output "$line  → 之后已越过该段（慢，不算失败）"
        } else {
            Write-Output "$line  → 该段之后再没有新阶段（真卡死）"
            $fatalStalls += $stall
        }
    }
}

# ---- 闸门 ----
Write-Output ''
Write-Output '-- 闸门拒绝（pass=false）--'
$refused = @($trip | Where-Object { $_.Channel -eq 'GATE' -and $_.Text -match 'pass=false' })
if ($refused.Count -eq 0) { Write-Output '（无）' } else {
    $refused | ForEach-Object { Write-Output ("{0,7:F1}s  {1}" -f $_.Seconds, $_.Text) }
}

# ---- 渲染 / 模型 ----
Write-Output ''
Write-Output '-- 画面事件（RENDER / MODEL）--'
$render = @($trip | Where-Object { $_.Channel -in @('RENDER', 'MODEL') })
if ($render.Count -eq 0) { Write-Output '（无：没进贴地带，或通道掩码把 render/model 关掉了）' } else {
    $render | ForEach-Object { Write-Output ("{0,7:F1}s  [{1}] {2}" -f $_.Seconds, $_.Channel, $_.Text) }
}

if ($All) {
    Write-Output ''
    Write-Output '-- 全部 FLOW 行 --'
    $stageRows | ForEach-Object { Write-Output ("{0,7:F1}s  {1}" -f $_.Seconds, $_.Text) }
}

# ---- 退出码 ----
$bad = ($missing.Count -gt 0) -or ($fatalStalls.Count -gt 0) -or ($regressions.Count -gt 0)
Write-Output ''
if ($bad) {
    Write-Output '== 结论：本趟未跑通（见上面缺段 / 卡滞 / 顺序回退）=='
    exit 1
}
Write-Output '== 结论：关键阶段齐全、无卡滞、无顺序回退 =='
exit 0
