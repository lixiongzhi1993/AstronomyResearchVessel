# 拉起"跑完就不管"的长命子进程，同时**切断句柄继承**（BUG-0062 的结构性修复）。
#
# ## 问题
#
# 调用方把脚本输出接进管道 / `*>` 时，调用方要先看到管道 EOF 才会往下走。
# 而 `Start-Process` 起子进程时，调用方**可继承的句柄**会被一起带进去；
# emulator.exe 再派生 qemu / crashpad 时继续往后带 ⇒ 调用方永远等不到 EOF，
# 表现为"脚本打印了完成行也不返回"（实测挂到 21.6 h，一直挂到模拟器退出为止）。
#
# ## 为什么不能只用 `cmd /c start`（这是第一版方案，已被实测否决）
#
# cmd 的 `start` 同样要把 std 句柄传给新进程，所以它**也**是 bInheritHandles 语义：
# 实测内层 `cmd /c "emulator ... > log"` 会一直等到模拟器退出，同时握着调用方的输出句柄，
# 脚本照样不返回。**别把"start 会断继承"当成常识写进代码。**
#
# ## 现在的做法：经由一个「不共享我们句柄」的启动器
#
# 1. 把启动参数写成一个 JSON（避免任何引号拼接）；
# 2. 用 `UseShellExecute = $true` 起 `LaunchDetached.ps1`。这是关键：由 shell 代为创建进程，
#    新进程拿到的是**全新的 std 句柄**，与调用方的管道无关；
# 3. 启动器读 JSON，用 `Start-Process ... -RedirectStandardOutput` 起目标进程，随即退出。
#    目标进程继承的是**启动器**的句柄（全新），不是调用方的。
#
# 实测（2026-12-05，同一台机器，"30 s 长命子进程 + 调用方接管道"的形态）：
#   A. Start-Process 直接起 + 重定向 ......... 调用方等 31.3 s（= 等子进程退出，BUG 复现）
#   B. cmd /c start + 内层重定向 ............. 仍不返回（内层 cmd 握着调用方句柄）
#   D. UseShellExecute 启动器 + 启动器重定向 ... 0.6 s（管道）/ 0.7 s（`*>`），替身进程确认在跑
#
# 用法（dot-source 后调用）：
#   . (Join-Path $PSScriptRoot "DetachedLaunch.ps1")
#   Start-DetachedProcess -FilePath $exe -Arguments $args -WorkingDirectory $dir -StandardOutputPath $log
#
# 回归判据见 `test-detached-launch.ps1`：接管道跑一次，5 s 内必须返回，且替身确实起来。

function Start-DetachedProcess {
    <#
    .SYNOPSIS
        用「独立启动器」拉起一个与本进程句柄无关的后台进程。

    .DESCRIPTION
        目标进程的 stdout/stderr 写进 -StandardOutputPath / -StandardErrorPath
        （缺省为前者 + `.err`），但**不继承**调用方的可继承句柄。函数立即返回，不等目标进程。

    .PARAMETER FilePath
        可执行文件全路径。

    .PARAMETER Arguments
        参数数组，原样交给 Start-Process。

    .PARAMETER WorkingDirectory
        目标进程工作目录；空表示继承启动器的当前目录。

    .PARAMETER StandardOutputPath
        stdout 日志文件（会被截断）。

    .PARAMETER StandardErrorPath
        stderr 日志文件；缺省为 `<StandardOutputPath>.err`。
    #>
    param(
        [Parameter(Mandatory = $true)][string]$FilePath,
        [string[]]$Arguments = @(),
        [string]$WorkingDirectory = "",
        [Parameter(Mandatory = $true)][string]$StandardOutputPath,
        [string]$StandardErrorPath = ""
    )

    $launcher = Join-Path $PSScriptRoot "LaunchDetached.ps1"
    if (-not (Test-Path $launcher)) {
        throw "找不到启动器：$launcher（DetachedLaunch.ps1 必须与它同目录）"
    }

    if (-not $StandardErrorPath) { $StandardErrorPath = "$StandardOutputPath.err" }

    # JSON 里不要出现任何需要转义的东西：路径与参数原样存，启动器原样读。
    $spec = [ordered]@{
        filePath         = $FilePath
        arguments        = $Arguments
        workingDirectory = $WorkingDirectory
        standardOutput   = $StandardOutputPath
        standardError    = $StandardErrorPath
    }
    $specPath = Join-Path $env:TEMP ("st-launch-spec-" + [Guid]::NewGuid().ToString("N") + ".json")
    $spec | ConvertTo-Json -Depth 4 | Set-Content -Path $specPath -Encoding UTF8

    # UseShellExecute = $true 是整条修复的关键：shell 建进程，新进程不继承本进程句柄。
    $startInfo = [System.Diagnostics.ProcessStartInfo]::new(
        "powershell.exe",
        "-NoProfile -ExecutionPolicy Bypass -File `"$launcher`" -SpecPath `"$specPath`""
    )
    $startInfo.UseShellExecute = $true
    $startInfo.WindowStyle = "Hidden"
    [System.Diagnostics.Process]::Start($startInfo) | Out-Null
}
