# 量「单层不透光面积」随云量的变化（`cloud coverage` × `cloud debug 9/10/11`）。
#
# ## 为什么要这张表
#
# 三层各自分到的云量份额（`COVERAGE_SCALE_LOW/MID/HIGH` = 1.0 / 0.5 / 0.25）是**猜**出来的：
# 份额按"三层独立时并集 = 目标"反解，但真正决定面积的是 `cdLayerDensity` 里那条
# 「门槛 + 形状腐蚀 + 空隙门控」的链，不是线性的覆盖率。2026-11-28 实测：份额 1.0 / 0.5 / 0.25
# 三层的不透光面积是 42% / 33% / 29%，几乎一样 —— 份额基本没起作用，三片云叠加后
# 并集 68%，整片天被打白。
#
# 所以必须先量出「面积 → 云量」的曲线，再按目标面积反解份额。本脚本用运行期开关扫：
# `cloud coverage <c>` 顶替行星云量，`cloud debug 9/10/11` 只显示单层的不透明度，
# 于是**不需要重新打包**就能得到每层在多个云量下的面积。
#
# 前置：应用已经停在贴地 Stage（先跑 `ground-shoot.ps1` 或 `cloud-layer-sweep.ps1`）。
# 用法： powershell -File tools\debug\cloud-layer-coverage-sweep.ps1 [输出目录]
param([string]$OutDir = ".tmp-shots\covsweep")

$ErrorActionPreference = "Stop"
$send = Join-Path $PSScriptRoot "send-command.ps1"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$shot = Join-Path $repo "tools\emulator\shot.py"

foreach ($c in @("0.44", "0.30", "0.20", "0.12")) {
    & powershell -ExecutionPolicy Bypass -File $send "cloud coverage $c" | Out-Null
    foreach ($m in @(9, 10, 11)) {
        & powershell -ExecutionPolicy Bypass -File $send "cloud debug $m" | Out-Null
        Start-Sleep -Seconds 3
        python $shot "$OutDir\c$c-m$m.png" --burst 2 --hide-panels | Select-Object -Last 1
    }
}
# 恢复产品云量与正常档位，避免留下调试状态影响后续验收
& powershell -ExecutionPolicy Bypass -File $send "cloud coverage off" | Out-Null
& powershell -ExecutionPolicy Bypass -File $send "cloud debug 0" | Out-Null
