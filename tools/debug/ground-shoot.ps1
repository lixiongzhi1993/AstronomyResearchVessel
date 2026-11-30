# 贴地取证的**确定性复现序列**：冷启 → 进 Stage → tiled → 摆到地球 5 m → 停靠 → 出舱 → 收飞船 → 平移 25 m。
#
# 为什么必须一条脚本跑完：镜头的最终位置由「land 落点 + landing 停靠 + egress 出舱朝向 + travel」
# 共同决定，任何一步的顺序或等待时间不同，相机就差几米/几度，A/B 逐像素对比全部失效
# （2026-11-28 实测：只差 25 m 平移，近景带均值差 50 级，会被误判成"材质退化"）。
#
# 为什么改成「等日志事件」而不是固定 sleep（2026-11-28 实测两次失败）：
#   * `landing start` 降到 5 m 再交接进 T3 贴地带，模拟器上耗时 12–40 s 不等；固定 12 s 时
#     `egress` 会被拒（"尚未进入 T3 贴地带"），后续指令全部落到飞行态分支。
#   * 更隐蔽的一种：`egress` 被受理、`avatar travel` 也回 ok，但**地表 Stage 根本没装配起来**
#     （`SPR-SeeThroughRenderManager` 的 `immersiveEnabled=false`，logcat 里一条 `SURFACE-WORLD`
#     都没有）。这时拍到的仍是驾驶舱舷窗画面，天空走的是另一条管线，会被误判成"云把天空压灰"。
# 所以两个就绪判据都取日志：
#   * 出舱前：`PORTAL: 可用性=READY_TO_EGRESS`（传送门就绪才允许 egress）
#   * 出舱后：`SURFACE-WORLD: 遮罩已收，地表世界完全可见`（地表世界真的装配完了）
# `avatar status` / `avatar travel` 的回执**不能**当就绪探针：飞行态下它们也会回 ok。
#
# 用法： powershell -ExecutionPolicy Bypass -File tools\debug\ground-shoot.ps1 [输出前缀]
param([string]$Prefix = ".tmp-shots\ground")

$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$adb = Join-Path (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path "docs\emulator\pico-sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { $adb = "adb" }

function Send([string]$c, [int]$wait = 0) {
    $receipt = & powershell -ExecutionPolicy Bypass -File $send $c | ForEach-Object { "  <- $_" }
    $receipt | ForEach-Object { $_ }
    if ($wait -gt 0) { Start-Sleep -Seconds $wait }
    # 2026-11-28 实测的两种「假成功」：指令到达时 Stage 还没切过去，回执是
    # 「地表 Stage 只处理 board / surface world / scene objects」或「未知指令」。
    # 这两种都不会让后续步骤报错 —— 脚本照走，最后拍到的是一张**没摆过位**的帧
    # （实测：`land` 被这样吞掉后整幅均值 25 级，差点被当成"省把地面压黑了"）。
    $text = ($receipt -join " ")
    if ($text.Contains("地表 Stage 只处理")) {
        throw "指令被地表 Stage 拒绝（Stage 还没切回来）：$c"
    }
    if ($text.Contains("未知指令")) {
        throw "调试指令不存在：$c"
    }
}

# 等 logcat 里出现某条日志（宽松包含匹配），返回那一行。
# @param pattern 日志里必须出现的片段（区分大小写，直接当子串比）
# @param timeoutSec 上限；超时抛错 —— 宁可不拍，也不要拿一张"看起来像地表"的驾驶舱画面当验收
function WaitLog([string]$pattern, [int]$timeoutSec = 90) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        $hit = & $adb logcat -d | Select-String -Pattern ([regex]::Escape($pattern)) | Select-Object -Last 1
        if ($hit) {
            Write-Output "  == 日志就绪：$($hit.Line.Trim())"
            return
        }
        Start-Sleep -Seconds 2
    }
    throw "等待日志超时（${timeoutSec}s）：$pattern"
}

& $adb logcat -c
& $adb shell am force-stop com.spacetraveler
Start-Sleep -Seconds 3
& $adb shell am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true | Out-Null
Start-Sleep -Seconds 22

Send "terrain path tiled" 3
Send "land 5 2 23 10" 6
Send "sun phase 45" 3
Send "landing start" 4
WaitLog "PORTAL: 可用性=READY_TO_EGRESS" 90
Send "egress" 2
WaitLog "SURFACE-WORLD: 遮罩已收，地表世界完全可见" 120
# 顺序不能反：先走开 ≥15 m，再关船体图层（`emulator-screenshot` §4.3 硬规则）。
# 反着做时船悬在头顶 5 m，抬头看到船底，整幅亮度 ≈15 级，会被误判成"天空没渲染"。
Send "avatar travel 25 0" 4
Send "surface world ship off" 4

python (Join-Path (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path "tools\emulator\shot.py") "$Prefix.png" --burst 8 --hide-panels
