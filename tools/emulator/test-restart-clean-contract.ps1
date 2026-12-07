# restart-clean.ps1 的静态约定锁（1 s 内可跑完，编译后复测用）。
#
# 锁的是 BUG-0062 的结构性修复规则，而不是某一段代码的写法：
#   **凡是长命进程（模拟器、adb fork-server），都必须经独立启动器拉起。**
# 由脚本自己的管道顺手拉起时，长命进程会继承调用方的输出句柄，脚本跑完也不释放写端，
# 调用方等不到 EOF（2026-12-05 实测：卡 280 s，杀掉 adb 守护进程后立刻返回）。
#
# 这一层能拦住"改回 & $adbExe start-server"这类回退；真正的行为判据在
# test-detached-launch.ps1（独立启动器是否真的断开继承）。
#
# 只看代码、不看注释：注释里提到 fork-server 是解释用，不能拿来判顺序。

$ErrorActionPreference = "Stop"
$scriptPath = Join-Path $PSScriptRoot "restart-clean.ps1"
$source = Get-Content -Path $scriptPath -Raw -Encoding UTF8
$codeText = (($source -split "`r?`n") | Where-Object { $_.TrimStart() -notlike "#*" }) -join "`n"
$failures = New-Object System.Collections.Generic.List[string]

function Get-CodeIndex {
    param([string]$Haystack, [string]$Needle)
    return $Haystack.IndexOf($Needle, [StringComparison]::Ordinal)
}

function Assert-Contains {
    param([string]$Haystack, [string]$Needle, [string]$Message)
    if ((Get-CodeIndex $Haystack $Needle) -lt 0) {
        $failures.Add("缺：$Message（找不到 `"$Needle`"）")
    }
}

function Assert-NotContains {
    param([string]$Haystack, [string]$Needle, [string]$Message)
    if ((Get-CodeIndex $Haystack $Needle) -ge 0) {
        $failures.Add("不该有：$Message（出现 `"$Needle`"）")
    }
}

# 1) 独立启动器必须被引入并使用
Assert-Contains $codeText "DetachedLaunch.ps1" "restart-clean.ps1 要 dot-source DetachedLaunch.ps1"
Assert-Contains $codeText 'Start-DetachedProcess' "要用 Start-DetachedProcess 起长命进程"

# 2) adb server 必须由独立启动器拉起，不能再用内联形式起
Assert-Contains $codeText '-Arguments @("start-server")' "adb server 要经独立启动器 start-server"
Assert-NotContains $codeText '& $adbExe start-server' "内联 adb start-server 会把调用方句柄带进守护进程"

# 3) 顺序：先把 server 拉起并确认它真的在跑，之后才允许 adb 客户端调用；
#    否则客户端自己起 server，又回到继承问题。
$startServerIndex = Get-CodeIndex $codeText '-Arguments @("start-server")'
$serverWaitIndex = Get-CodeIndex $codeText 'fork-server server'
$firstClientIndex = Get-CodeIndex $codeText '& $adbExe devices'
if ($startServerIndex -lt 0 -or $serverWaitIndex -lt 0) {
    $failures.Add("缺：拉起 adb server 后必须显式确认它已经起来（查 fork-server server）")
} elseif ($serverWaitIndex -lt $startServerIndex) {
    $failures.Add("顺序反了：等 adb server 就绪的判断出现在拉起之前")
} elseif ($firstClientIndex -ge 0 -and $firstClientIndex -lt $startServerIndex) {
    $failures.Add("顺序反了：adb 客户端调用出现在拉起 server 之前（客户端会自己起守护进程）")
}

# 4) 模拟器也必须经独立启动器起（它派生 qemu，句柄会被带下去）
Assert-Contains $codeText 'Start-DetachedProcess -FilePath $EmulatorExe' "模拟器要经独立启动器起，不要内联 Start-Process"

if ($failures.Count -gt 0) {
    Write-Host "restart-clean.ps1 约定锁：失败 $($failures.Count) 条" -ForegroundColor Red
    $failures | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
    exit 1
}

Write-Host "restart-clean.ps1 约定锁：通过（长命进程一律经独立启动器拉起）" -ForegroundColor Green
exit 0
