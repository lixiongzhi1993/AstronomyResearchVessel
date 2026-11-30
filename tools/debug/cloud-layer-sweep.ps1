# 分层云诊断：贴地摆位后逐档拍「低云 / 中云 / 高云」各自的不透明度（`cloud debug 3 / 9 / 10 / 11`）。
#
# 为什么单独一个脚本：`ground-shoot.ps1` 的职责是"拍一张验收图"，它跑完就退出；
# 分层诊断要在**同一机位、同一次启动**里连切四档，机位一变（哪怕 25 m 平移）云的采样点
# 就换了，四张图不能互相比较（`emulator-screenshot` 的 A/B 纪律）。
#
# 前置：`tools/debug/ground-shoot.ps1` 能跑通（说明冷启、装包、出舱链路都正常）。
# 用法： powershell -File tools\debug\cloud-layer-sweep.ps1 [输出前缀] [云量]
param(
    [string]$Prefix = ".tmp-shots\layer",
    [string]$Coverage = ""
)

$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$adb = Join-Path $repo "docs\emulator\pico-sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { $adb = "adb" }
$shot = Join-Path $repo "tools\emulator\shot.py"

function Send([string]$c) {
    & powershell -ExecutionPolicy Bypass -File $send $c | Select-Object -Last 2 | ForEach-Object { "  <- $_" }
}

# 等日志出现（宽松包含匹配）；超时抛错，宁可不拍也不拿错的机位当证据
function WaitLog([string]$pattern, [int]$timeoutSec = 120) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        $hit = & $adb logcat -d | Select-String -Pattern ([regex]::Escape($pattern)) | Select-Object -Last 1
        if ($hit) { Write-Output "  == $($hit.Line.Trim())"; return }
        Start-Sleep -Seconds 2
    }
    throw "等待日志超时（${timeoutSec}s）：$pattern"
}

& $adb logcat -c
& $adb shell am force-stop com.spacetraveler
Start-Sleep -Seconds 3
& $adb shell am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true | Out-Null
Start-Sleep -Seconds 22

Send "terrain path tiled"
Send "land 5 2 23 10"
Send "sun phase 45"
Send "landing start"
WaitLog "PORTAL: 可用性=READY_TO_EGRESS" 150
Send "egress"
WaitLog "SURFACE-WORLD: 遮罩已收" 180
# 顺序不能反：先走开 ≥15 m，再关船体图层（`emulator-screenshot` §4.3 硬规则）
Send "avatar travel 25 0"
Send "surface world ship off"
Start-Sleep -Seconds 3

if ($Coverage) { Send "cloud coverage $Coverage" }

# 3 是全三层合成不透明度（对照）；9/10/11 分别是低 / 中 / 高云的单独贡献
foreach ($mode in @(3, 9, 10, 11, 0)) {
    Send "cloud debug $mode"
    Start-Sleep -Seconds 4
    python $shot "$Prefix-m$mode.png" --burst 2 --hide-panels | Select-Object -Last 1
}
