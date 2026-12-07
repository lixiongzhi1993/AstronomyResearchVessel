# BUG-0062 的回归锁：`Start-DetachedProcess` 必须真的切断句柄继承。
#
# 判据（两条都要成立）：
#   1. 本脚本自己的输出被**接进管道**时，调用方必须在 5 s 内返回 —— 而不是等到那个
#      20 s 的替身子进程退出；
#   2. 替身**确实起来了**（留了标记文件）。
#
# 第 2 条不是多余的：第一版探针就是被"替身根本没起来"骗过去的 ——
# 命令写坏了 → 什么都没跑 → 0.4 s 返回 → 假通过。所以任何"快"都必须配上"真的干了活"。
#
# 为什么用替身而不是真模拟器：真冷启动一次 30–60 s，本条要能"每次编译后跑"。
#
# 通过：打印「PASS 耗时=…s 替身=已在跑」，退出码 0；失败：抛错，退出码 1。
#
# 跑法：
#   powershell -NoProfile -File tools/emulator/test-detached-launch.ps1

$ErrorActionPreference = "Stop"

$innerScript = Join-Path $env:TEMP "st-detached-launch-inner.ps1"
$innerLog = Join-Path $env:TEMP "st-detached-launch-inner.log"
$marker = Join-Path $env:TEMP "st-detached-launch-marker.txt"
$sleeperLog = Join-Path $env:TEMP "st-detached-launch-sleeper.log"

Remove-Item -Path $marker -Force -ErrorAction SilentlyContinue

# 内层：走**被测的那个函数**拉起替身（不复制启动命令，避免锁与实装漂移）。
# 替身先写标记（证明它真的启动了），再睡 20 s（若句柄被继承，调用方就会等这 20 s）。
# 注意 `''` 是 PowerShell 单引号字面量里的转义写法：这里要把路径包成**内层**的字面量。
$sleeperCommand = ("Set-Content -Path ''{0}'' -Value alive; Start-Sleep -Seconds 20" -f $marker)
$innerLines = @(
    "`$ErrorActionPreference = 'Stop'",
    (". '" + (Join-Path $PSScriptRoot 'DetachedLaunch.ps1') + "'"),
    ("Start-DetachedProcess -FilePath 'powershell.exe' -Arguments @('-NoProfile', '-WindowStyle', 'Hidden', '-Command', '" + $sleeperCommand + "') -StandardOutputPath '" + $sleeperLog + "'"),
    "Write-Host 'INNER-DONE'"
)
Set-Content -Path $innerScript -Value $innerLines -Encoding UTF8

$stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
# 管道（不是 `*>`）：BUG-0062 的形态是"等不到 EOF"，只有管道才会等 EOF。
& powershell -NoProfile -File $innerScript | Out-Null
$stopwatch.Stop()
$elapsedSeconds = $stopwatch.Elapsed.TotalSeconds

# 替身是后台起的，标记可能在几十毫秒后才写出来：等到 10 s 为止，别抢跑。
for ($waited = 0; $waited -lt 10 -and -not (Test-Path $marker); $waited += 1) {
    Start-Sleep -Seconds 1
}

# 收尾：替身会自己退出（20 s），但句柄被继承时没必要再等它，直接清掉。
Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" |
    Where-Object { $_.CommandLine -like '*st-detached-launch-marker*' } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }

if (-not (Test-Path $marker)) {
    throw "替身没起来（没有标记文件 $marker）—— 先确认 DetachedLaunch.ps1 / LaunchDetached.ps1 能拉进程，否则本测试是在测空气"
}

# 5 s 是"立刻返回"的门槛：真的断继承时是 0.5–1 s，没断时是 20 s 上下。
if ($elapsedSeconds -gt 5) {
    $message = "句柄继承又回来了：接管道调用耗时 {0:N1} s（应 ≤5 s）。" -f $elapsedSeconds
    $message += "检查 DetachedLaunch.ps1 是否被改回 Start-Process / cmd start 直起；结论见 docs/bugs/BUG-0062。"
    throw $message
}

"PASS 耗时={0:N2}s 替身=已在跑（阈值 5 s；bug 形态 ≈20 s）" -f $elapsedSeconds
