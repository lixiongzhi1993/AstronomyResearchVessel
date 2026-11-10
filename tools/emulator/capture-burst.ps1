<#
.SYNOPSIS
    连拍模拟器截图并挑出「确实含 3D 空间内容」的那一帧。

.DESCRIPTION
    连拍模拟器截图并挑出「确实含 3D 空间内容」的那一帧。

    2026-11-04 起：**通用取证请用 `python tools/emulator/shot.py --burst N --hide-panels`**，
    它一条命令做完采集 + 筛帧 + 可用性判定。本脚本保留的价值只在最后一步——
    星空专项判据（analyze_frames.py 的「孤立亮点 + 深空黑」）。

    为什么不用 adb exec-out 直接重定向到文件：PowerShell 的重定向会破坏二进制
    （写 BOM / 换行转换），拿到的 png 打不开。这里改成「设备内截图 → adb pull」，
    逐字节完整。

    ## 为什么必须连拍

    模拟器的空间层不一定进截图：静态场景连拍 10 张，通常只有 1–2 张含 3D 内容
    （docs/knowledge-base\pico-emulator\05-observed-limits.md C20）。
    单张截图不能用来断言"没渲染出来"。

    ## 用法

        powershell -File tools/emulator/capture-burst.ps1 -Count 10

    结束后会打印逐帧统计，并把最佳帧复制到 .tmp-shots/review/best.png。

.PARAMETER Count
    连拍张数。默认 10（C20 记录的命中率约 1–2/10）。

.PARAMETER OutDir
    本地输出目录，默认 .tmp-shots/burst。

.PARAMETER DevicePath
    设备上的临时目录，默认 /sdcard/st-burst（截完会删）。

.PARAMETER HidePanels
    拍之前先收起**挡视线的东西**（`panel hide` + `tablet hide`），拍完自动恢复（`panel show` + `tablet show`）。
    这是本项目截图取证的默认姿势：2D 首页面板悬在正前方约 1.5 m，
    不收起的话窗内观感会被它挡掉一半（见 `docs/design/navigation-hud.md` 的截图流程）。

.PARAMETER NoRestore
    配合 [HidePanels]：拍完**不恢复**面板（连续拍多组时用，避免中间闪一下面板）。

.EXAMPLE
    powershell -File tools/emulator/capture-burst.ps1 -Count 8 -HidePanels
    powershell -File tools/emulator/capture-burst.ps1 -Count 10
#>
param(
    [int]$Count = 10,
    [string]$OutDir = ".tmp-shots/burst",
    [string]$DevicePath = "/sdcard/st-burst",
    [string]$Keep = ".tmp-shots/review/best.png",
    [switch]$HidePanels,
    [switch]$NoRestore
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)

# adb 优先用仓库内 platform-tools（模拟器随仓库携带，新机器 PATH 上通常没有 adb）
$repoAdb = Join-Path $repoRoot "docs\emulator\pico-sdk\platform-tools\adb.exe"
$adbExe = if (Test-Path $repoAdb) { $repoAdb } else { "adb" }

Push-Location $repoRoot
try {
    New-Item -ItemType Directory -Force $OutDir | Out-Null
    Get-ChildItem $OutDir -Filter *.png -ErrorAction SilentlyContinue | Remove-Item -Force

    # 收起挡视线的东西：2D 首页面板（`panel hide`）+ 模拟平板（`tablet hide`）。
    # 走调试通道而不是 adb 手势：面板在**空间层**里，adb tap 的坐标进不了它的窗口坐标系。
    if ($HidePanels) {
        $ErrorActionPreference = "Continue"
        & "$repoRoot/tools/debug/send-command.ps1" "panel hide" | Out-Null
        & "$repoRoot/tools/debug/send-command.ps1" "tablet hide" | Out-Null
        # 两条指令都在下一帧落地；给平台 400 ms 完成收起的动画 / 重排
        Start-Sleep -Milliseconds 400
        Write-Host "已收起 2D 首页面板与模拟平板" -ForegroundColor DarkGray
    }

    & $adbExe shell mkdir -p $DevicePath | Out-Null

    # adb 往 stderr 打进度信息，在 ErrorActionPreference=Stop 下会被当成异常，
    # 所以这里降级为 Continue，靠 $LASTEXITCODE 判断成功与否
    $ErrorActionPreference = "Continue"
    for ($index = 1; $index -le $Count; $index++) {
        $deviceFile = "$DevicePath/f$index.png"
        $localFile = Join-Path $OutDir ("f{0}.png" -f $index)
        & $adbExe shell screencap -p $deviceFile | Out-Null
        & $adbExe pull $deviceFile $localFile 2>&1 | Out-Null
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "第 $index 帧拉取失败（adb 退出码 $LASTEXITCODE）"
        }
        # 间隔 300 ms：太快会拿到同一帧，太慢又会错过动态场景
        Start-Sleep -Milliseconds 300
    }

    & $adbExe shell rm -rf $DevicePath | Out-Null

    python tools/emulator/analyze_frames.py $OutDir --keep $Keep

    if ($HidePanels -and -not $NoRestore) {
        $ErrorActionPreference = "Continue"
        & "$repoRoot/tools/debug/send-command.ps1" "panel show" | Out-Null
        & "$repoRoot/tools/debug/send-command.ps1" "tablet show" | Out-Null
        Write-Host "已恢复 2D 首页面板与模拟平板" -ForegroundColor DarkGray
    }
}
finally {
    Pop-Location
}
