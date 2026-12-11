# 航线飞行期的**帧率 / 状态采样器**（一次性调试工具，不参与构建）。
#
# 用途：跑一条复杂航线的同时，每 N 秒把 `res`（帧间隔 / 帧体 / CPU / 内存）与
# `route status`（阶段 / 第几航点 / 跳过数）各打一行到文件，跑完再按时间轴找低谷。
#
# 为什么不用 `res` 的 p95 单独判低谷：`res` 的帧统计是**累计窗口**，
# 一次 20 s 的窗口里 1 次 900 ms 卡顿会被均到 45 ms，看不出来。
# 只有**逐窗口采样**（每 2 s 一个窗口）才能把低谷定位到"哪一段"。
#
# 用法：
#   powershell -NoProfile -File tools\debug\route-sample.ps1 -Seconds 300 -Out log.txt
#   # 另开一个终端跑航线；跑完 Ctrl+C 或到时长自动停
#
# 退出码：0 = 正常结束；1 = 指令通道不可达。
param(
    # 总采样时长（秒）
    [int] $Seconds = 300,
    # 采样间隔（秒）。`res` 的帧统计在 1 s 窗口上最灵敏，但太密会自己吃掉 CPU
    [int] $IntervalSeconds = 2,
    # 输出文件（追加）
    [string] $Out = '',
    # 调试通道端口（与 DebugCommandServer 一致）
    [int] $Port = 8766
)

$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$repoAdb = Join-Path $repoRoot 'docs\emulator\pico-sdk\platform-tools\adb.exe'
$adbExe = if (Test-Path $repoAdb) { $repoAdb } else { 'adb' }

if (-not $Out) {
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $Out = Join-Path $repoRoot "artifacts\route-sample-$stamp.txt"
}
$outDir = Split-Path -Parent $Out
if ($outDir -and -not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }

& $adbExe forward "tcp:$Port" "tcp:$Port" | Out-Null

function Send-DebugCommand([string] $Command) {
    $encoded = [System.Uri]::EscapeDataString($Command)
    $uri = "http://127.0.0.1:$Port/cmd?c=$encoded"
    $request = [System.Net.WebRequest]::Create($uri)
    $request.Method = 'GET'
    $request.Timeout = 5000
    try {
        $response = $request.GetResponse()
        $reader = New-Object System.IO.StreamReader($response.GetResponseStream())
        try { return $reader.ReadToEnd() } finally { $reader.Dispose(); $response.Dispose() }
    } catch [System.Net.WebException] {
        if ($null -eq $_.Exception.Response) { return "error: $($_.Exception.Message)" }
        $reader = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
        try { return $reader.ReadToEnd() } finally { $reader.Dispose() }
    }
}

$startedAt = Get-Date
"===== route-sample 开始 $($startedAt.ToString('yyyy-MM-dd HH:mm:ss')) 时长=${Seconds}s 间隔=${IntervalSeconds}s =====" |
    Out-File -FilePath $Out -Encoding UTF8 -Append
"# t_s 为相对开始秒数；res 的『帧』行是**本窗口**统计，不是累计" |
    Out-File -FilePath $Out -Encoding UTF8 -Append

$tick = 0
while ($tick -le $Seconds) {
    $elapsed = [int]((Get-Date) - $startedAt).TotalSeconds
    $resText = Send-DebugCommand 'res'
    if ($resText -match '^error:') {
        "t=$elapsed ERROR 指令通道不可达：$resText" | Out-File -FilePath $Out -Encoding UTF8 -Append
        Write-Output "t=$elapsed 指令通道不可达，停止"
        exit 1
    }
    # 只留帧与 CPU 两行：内存 / 热线程在同一份窗口里节流输出，没必要每窗口都存
    $perfLine = ($resText -split "`n" | Where-Object { $_ -like '*帧 样本=*' }) -join ''
    $cpuLine = ($resText -split "`n" | Where-Object { $_ -like '*CPU 单核=*' }) -join ''
    $routeText = Send-DebugCommand 'route'
    $routeLine = ($routeText -split "`n" | Where-Object { $_ -like '*ROUTE*' }) -join ''
    $statusText = Send-DebugCommand 'status'
    $statusLine = ($statusText -split "`n" | Where-Object { $_ -like '*档位=*' }) -join ''

    "t=$elapsed | $perfLine | $cpuLine" | Out-File -FilePath $Out -Encoding UTF8 -Append
    "t=$elapsed | $routeLine" | Out-File -FilePath $Out -Encoding UTF8 -Append
    "t=$elapsed | $statusLine" | Out-File -FilePath $Out -Encoding UTF8 -Append

    Start-Sleep -Seconds $IntervalSeconds
    $tick += $IntervalSeconds
}

$finishedAt = Get-Date
"===== route-sample 结束 $($finishedAt.ToString('yyyy-MM-dd HH:mm:ss')) 实际=$(($finishedAt - $startedAt).TotalSeconds)s =====" |
    Out-File -FilePath $Out -Encoding UTF8 -Append
Write-Output "采样完成：$Out"
