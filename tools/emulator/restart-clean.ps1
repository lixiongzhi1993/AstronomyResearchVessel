<#
.SYNOPSIS
    无快照冷启动 PICO 模拟器，把空间渲染资源池（SPR 池）清零。

.DESCRIPTION
    为什么需要这个脚本：空间渲染资源（`TextureResource` / `MeshResource`）不在应用堆里，
    而在系统服务 `com.pico.spatial.runtime` 的**独立内存池**里
    （docs/knowledge-base\pico-emulator\05-observed-limits.md C30）。

    这个池子有两个特性，决定了应用侧"启动时自己清理一下"这条路走不通：

    1. 池子在**另一个进程**里。应用既没有 API 读余量，也不能调它清空。
       实测 `adb shell am force-stop com.pico.spatial.runtime` 是空操作（服务仍在，
       pid 不变）；`kill` 需要 root，而模拟器是 production build（`adb root` 报
       `adbd cannot run as root in production builds`）。**只有整套模拟器冷启动能清。**
    2. 应用进程死掉后，池子的回收有**滞后**（实测同一次开机内，两个读数间隔约 10 分钟：
       先 `Available 18 MB` 导致 33 MB 的 4K 星空贴图注册失败，后 `Available > 213 MB`）。
       所以"每 10–20 秒装一次包"这种节奏能把它逼到 NO_MEMORY，而"改完等一会儿再装"往往没事。

    ## 为什么必须「无快照」冷启（2026-11-01 实测）

    只做 `adb emu kill` + 用原命令行重启（**带快照恢复**）是**清不掉池子**的：
    快照里含系统服务 `com.pico.spatial.runtime` 的整个进程状态，池子的占用跟着一起还原。
    实测那次“冷启动”后首次注册 4K 贴图仍然失败（`Available: 18.72MB`，需要 42.67MB）；
    改用 `-no-snapshot-load -no-snapshot-save` 真冷启后，同一条路径第一次就注册成功。

    所以默认两个开关都带上：

    - `-no-snapshot-load`：不从旧快照恢复（不把满池带回来）；
    - `-no-snapshot-save`：退出时不把当前（可能已满的）池子写进快照。
      注意：不带 save 意味着下次仍是冷启动（约 60 s），这是有意的取舍。

    ## 并发保护（2026-11-28 加）

    同一台机器上**同时跑两个本脚本**会把模拟器彻底弄坏：两边都发 `emu kill`、
    都等 qemu 退出、然后各起一个 qemu 抢同一个 AVD（`-writable-system` 会锁 userdata），
    表现为起不来、或起来后应用侧读不到设备。这不是理论：本会话里就出现过重复调用。

    判据用**命名互斥体**（`Local\SpaceTraveler-EmulatorRestart`），不用锁文件：

    - 进程崩溃/被杀时互斥体由内核释放，**不会留下需要人工删的死锁文件**；
    - `WaitOne(0)` 非阻塞：拿不到就立刻退出（退出码 **2**），不去等、也不去猜"另一个是不是卡住了"；
    - 上一次持有者异常退出会抛 `AbandonedMutexException`，这种情况视同拿到锁（上一轮确实已经没了）。

    拿不到锁时的唯一正确做法是**等前一个跑完再决定**，不要在同一个终端里连发第二次。

    ## 用法

        powershell -File tools/emulator/restart-clean.ps1

    脚本会：`adb emu kill` → 等 qemu 进程退出 → 无快照冷启 → 等 `adb devices` 就绪。

.PARAMETER Avd
    AVD 名。默认 Pico。

.PARAMETER EmulatorExe
    模拟器可执行文件。默认从环境变量 `PICO_EMULATOR_EXE` 读，
    读不到就用**仓库内**的副本 `<repo>/docs/emulator/pico-sdk/emulator/emulator.exe`
    （2026-11-10 起模拟器随仓库携带，见 `docs/handover/portable-dev-environment.md`）。

.PARAMETER AvdHome
    AVD 目录。默认 `<repo>/docs/emulator/avd`（同样随仓库携带）。
    启动前会写进 `ANDROID_AVD_HOME`，否则报 `Unknown AVD name [Pico]`。

.PARAMETER WaitSeconds
    等 `adb devices` 出现的最长秒数。默认 180（实测 20 s 左右就绪，留足余量）。

.PARAMETER UseSnapshot
    从快照恢复（更快，但**清不掉池子**）。只在"池子本来就健康、只想快点起机"时用。
#>
param(
    [string]$Avd = "Pico",
    [string]$EmulatorExe = $(if ($env:PICO_EMULATOR_EXE) { $env:PICO_EMULATOR_EXE } else { "" }),
    [string]$AvdHome = "",
    [int]$WaitSeconds = 180,
    [switch]$UseSnapshot
)

$ErrorActionPreference = "Stop"

# 默认路径按脚本位置解析（`<repo>/tools/emulator/` → `<repo>/docs/emulator/`），
# 仓库整体搬到别的盘也不用改脚本。
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$portableRoot = Join-Path $repoRoot "docs\emulator"
if (-not $EmulatorExe) { $EmulatorExe = Join-Path $portableRoot "pico-sdk\emulator\emulator.exe" }
if (-not $AvdHome) { $AvdHome = Join-Path $portableRoot "avd" }

if (-not (Test-Path $EmulatorExe)) {
    throw "找不到模拟器：$EmulatorExe（用 -EmulatorExe 指定，或设环境变量 PICO_EMULATOR_EXE）"
}
if (-not (Test-Path $AvdHome)) {
    throw "找不到 AVD 目录：$AvdHome（用 -AvdHome 指定）"
}

# ---------------------------------------------------------------------------
# 并发保护：同一个「杀 + 起」序列只能有一个执行者（见文件头「并发保护」）。
# 放在所有前置检查之后：路径写错时不该占着锁不让别人跑。
# ---------------------------------------------------------------------------
$restartMutexName = "Local\SpaceTraveler-EmulatorRestart"
$restartMutex = [System.Threading.Mutex]::new($false, $restartMutexName)
$restartMutexHeld = $false
try {
    # 超时 0 = 不等待。第二个实例必须立刻退出，而不是排队（排队会变成「先杀两次再起两次」）。
    $restartMutexHeld = $restartMutex.WaitOne(0)
} catch [System.Threading.AbandonedMutexException] {
    # 上一个持有者异常终止（没走 finally）。内核把所有权交给本次调用 ⇒ 视同拿到。
    $restartMutexHeld = $true
}
if (-not $restartMutexHeld) {
    $restartMutex.Dispose()
    Write-Warning "另一个 restart-clean 正在运行（互斥体 $restartMutexName 被占用）；本次直接退出。"
    Write-Warning "等前一个打印「完成」之后再决定要不要重启；同一个终端里连发两次会把 AVD 抢坏。"
    exit 2
}

try {

    # BUG-0062 的结构性修复：拉模拟器必须走「断句柄继承」的启动方式。
    # 直接 Start-Process 时，emulator → qemu 会把调用方捕获输出的那个可继承句柄一起带走，
    # 调用方就永远等不到 EOF（脚本跑到完成行也不返回）。实现与实测见 DetachedLaunch.ps1。
    . (Join-Path $PSScriptRoot "DetachedLaunch.ps1")

    # 三个环境变量缺任何一个都会启动失败（缺 ANDROID_AVD_HOME = Unknown AVD name）
    $env:ANDROID_AVD_HOME = $AvdHome
    $env:ANDROID_SDK_ROOT = Join-Path $portableRoot "pico-sdk"
    $env:ANDROID_HOME = $env:ANDROID_SDK_ROOT

    # adb 常态往 stderr 打进度，在 ErrorActionPreference=Stop 下会被当成异常，
    # 这类"探测型"调用统一降级为 Continue，用输出内容判断成功与否。
    $ErrorActionPreference = "Continue"

    # adb 优先用仓库内 platform-tools（新机器上 PATH 里通常没有 adb）；
    # 找不到才退回 PATH 上的同名命令。
    $repoAdb = Join-Path $portableRoot "pico-sdk\platform-tools\adb.exe"
    $adbExe = if (Test-Path $repoAdb) { $repoAdb } else { "adb" }
    Write-Host "adb：$adbExe"

    Write-Host "[1/4] 关闭模拟器（adb emu kill）..."
    & $adbExe emu kill 2>&1 | Out-Null
    & $adbExe kill-server 2>&1 | Out-Null

    # adb 的 `fork-server server` 是**长命守护进程**：谁拉起它，它就继承谁的可继承句柄。
    # 让它由本脚本的 `adb devices` 顺手拉起，就会把调用方的输出管道一起带走 ——
    # 脚本跑完、模拟器关掉都不释放，调用方永远等不到 EOF（BUG-0062 的真正卡点：
    # 2026-12-05 实测，杀掉 `adb -L tcp:5037 fork-server server` 后，卡了 280 s 的调用方立刻返回）。
    # 所以先经独立启动器把 server 拉起来；之后本脚本里的 adb 调用都只是**短命客户端**，退出即释放。
    Start-DetachedProcess -FilePath $adbExe -Arguments @("start-server") `
        -StandardOutputPath (Join-Path $env:TEMP "st-adb-server.log")
    $serverReady = $false
    for ($elapsed = 0; $elapsed -lt 20; $elapsed += 1) {
        $server = Get-CimInstance Win32_Process -Filter "Name='adb.exe'" -ErrorAction SilentlyContinue |
            Where-Object { $_.CommandLine -like "*fork-server server*" }
        if ($server) { $serverReady = $true; break }
        Start-Sleep -Seconds 1
    }
    # 起不来说明 adb 本身有问题；继续跑会让 `adb devices` 自己再起一个（又回到继承问题），所以直接停。
    if (-not $serverReady) {
        throw "adb server 20 s 内没起来（独立启动器没生效？）；先手动跑 `adb start-server` 看报错"
    }

    # 等 qemu 真正退出：只发 kill 就立刻重启，会出现"两个实例抢同一个 AVD"
    Write-Host "[2/4] 等待 qemu 进程退出..."
    for ($elapsed = 0; $elapsed -lt 120; $elapsed += 3) {
        $qemu = Get-Process -Name qemu-system-x86_64 -ErrorAction SilentlyContinue
        if (-not $qemu) { break }
        Start-Sleep -Seconds 3
    }
    if (Get-Process -Name qemu-system-x86_64 -ErrorAction SilentlyContinue) {
        Write-Warning "qemu 仍在运行，可能还有别的实例；继续启动前请手动确认"
    }

    $argumentList = @("-avd", $Avd, "-gpu", "angle_indirect", "-allow-host-audio", "-writable-system")
    if (-not $UseSnapshot) { $argumentList += @("-no-snapshot-load", "-no-snapshot-save") }

    Write-Host "[3/4] 启动模拟器：$EmulatorExe $($argumentList -join ' ')"
    # 日志仍然拿得到（stdout/stderr 落到 $emulatorLog），但**不再**由本进程直起子进程：
    # 只做重定向挡不住 emulator → qemu 把调用方的可继承句柄带走（模拟器树是否真的持有写端
    # 本轮没有单独判定，见 BUG-0062 §3；两处长命进程都改，是因为规则相同）。
    $emulatorLog = Join-Path $env:TEMP "st-emulator-console.log"
    Start-DetachedProcess -FilePath $EmulatorExe -Arguments $argumentList `
        -WorkingDirectory (Split-Path -Parent $EmulatorExe) `
        -StandardOutputPath $emulatorLog

    Write-Host "[4/4] 等待设备就绪（最多 ${WaitSeconds}s）..."
    $ready = $false
    for ($elapsed = 0; $elapsed -lt $WaitSeconds; $elapsed += 5) {
        Start-Sleep -Seconds 5
        $device = & $adbExe devices 2>$null | Select-String -Pattern "emulator-\d+\s+device"
        if ($device) { $ready = $true; break }
    }
    if (-not $ready) {
        throw "等了 ${WaitSeconds}s 设备仍未就绪；看模拟器窗口是否有报错"
    }

    Write-Host "完成：空间渲染资源池已随冷启动清零。"
    Write-Host "下一步：.\gradlew.bat :app:installDebug"
    Write-Host "提示：装包后若仍见 NO_MEMORY，先等 30 s 再重试，不要连着重启应用（池子回收有滞后）。"
} finally {
    # 显式释放：脚本被 `&` 调用（同一 PowerShell 进程）时，进程不结束、内核不会自动释放。
    if ($restartMutexHeld) {
        $restartMutex.ReleaseMutex()
        $restartMutex.Dispose()
    }
}
