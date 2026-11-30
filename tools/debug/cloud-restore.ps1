# 把云相关的三个调试状态一起收回产品值：图层可见 / 云量覆盖 / 演化冻结。
#
# 为什么需要它（BUG-0226，2026-11-29）：取证脚本做 A/B 时会 `surface world cloud off`，
# 这个开关**不会被 `cloud coverage off` 恢复**，而 `cloud status` 的"云量"把三个原因
# 折成同一个 0.00 ⇒ 用户看到的现场是"云层全部消失"，看上去像着色器坏了。
# 规则：任何改了云状态的脚本，收尾必须调用本脚本（而不是各自写三行、漏一行）。
#
# 用法（脚本尾部 / 异常分支里都调用）：
#   & powershell -ExecutionPolicy Bypass -File tools\debug\cloud-restore.ps1
param([string]$Repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path)

$ErrorActionPreference = "Stop"
$send = Join-Path $Repo "tools\debug\send-command.ps1"

foreach ($command in @("surface world cloud on", "cloud coverage off", "cloud freeze off")) {
    try {
        & powershell -ExecutionPolicy Bypass -File $send $command | Out-Null
    } catch {
        # 地表 Stage 没装配时这几条会被拒；这时本来就画不出云，不该让收尾把脚本弄挂
        Write-Warning "恢复失败（可以先忽略）：$command -> $($_.Exception.Message)"
    }
}

# 回读一次：把"到底恢复成什么样"留在终端里，别只打印"已恢复"。
# 注意 `send-command.ps1` 返回的是**逐行**数组，末行是空串 ⇒ 不能用 `-Last 1`（会印空格子），
# 要按内容过滤出读数行。
$readout =
    & powershell -ExecutionPolicy Bypass -File $send "cloud status" |
        Where-Object { $_ -match "CLOUD|cloud" }
if ($readout) { Write-Output $readout } else { Write-Output "已发送恢复指令（没拿到 cloud 读数行）" }
