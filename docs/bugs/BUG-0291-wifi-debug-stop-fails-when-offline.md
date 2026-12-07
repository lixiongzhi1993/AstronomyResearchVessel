# BUG-0291：`wifi-debug.ps1 -Action stop` 在设备已离线时直接退出 1，没断开也没清状态

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-06 |
| 最后更新 | 2026-12-06 |
| 状态 | 已修复 |
| 复现次数 | 1（同一现象被独立报告或复现的次数） |
| 影响模块 | `tools/device`（开发工具链，不是产品代码） |
| 回归锁 | 无 JVM 锁（PowerShell 工具）；用「§6 复测清单」的三条命令行判据复测 |
| 相关文档 | [`testing/real-device-debugging.md`](../testing/real-device-debugging.md) §1.4、[`.cursor/skills/real-device-debug-stop/SKILL.md`](../../.cursor/skills/real-device-debug-stop/SKILL.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「停止调试」。

| 关键词 | 说明 |
| --- | --- |
| `错误：error: no such device '192.168.31.124:8020'` | 脚本唯一输出 |
| `-Action stop` 退出码 1 | 让人以为「停失败了」 |
| 状态文件还在 | `artifacts/device-state/wifi-debug.json` 未被删除 |
| 本来就没连 | 设备换网段 / 重启 / 早已手工 `adb disconnect` |

**可观察的行为**：

- 真机不在线（只连着模拟器）时执行 `powershell -File tools\device\wifi-debug.ps1 -Action stop`：
  只输出一行 `错误：error: no such device '…:8020'`，**退出码 1**；
  `-Action status` 仍报告「状态文件：… 14:17:57 开启」，看上去像"还开着"。

**不成立的行为**（用来排除误解）：

- 不是「无线调试关不掉」：adbd 侧本来就没在监听（`adb devices` 里从来没有该端点），
  设备上不存在残留的 TCP 监听。
- 不是「设备被误操作」：脚本在失败点之前只读过状态文件与 `adb devices`，没有写设备。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 宿主 PowerShell 5.1（`$ErrorActionPreference = 'Stop'`） |
| 前置 | `artifacts/device-state/wifi-debug.json` 存在（上次 `start` 留下的）；真机 USB 已拔且无线端点不在线 |
| 步骤 | 1. `wifi-debug.ps1 -Action start`（成功）2. 拔线 / 设备离线 3. `wifi-debug.ps1 -Action stop` |
| 触发概率 | 必现（只要端点不在线就走这条） |

## 3. 根因

**一句话**：`& $adb disconnect <端点>` 在端点本来就没连时会往 **stderr** 写
`error: no such device` 并退出 1；脚本顶部设了 `$ErrorActionPreference = 'Stop'`，
原生命令的 stderr 被 PowerShell 包成**终止错误**，`trap` 立刻 `exit 1`，
于是 `Stop-WifiDebug` 里排在后面的**状态文件清理**与 **USB 还原**一行都没执行。

- 根因 A（路径：`tools/device/wifi-debug.ps1` 的 `Stop-WifiDebug`，旧第 228 行）：
  `$output = & $adb disconnect $endpoint 2>&1` —— `2>&1` 只是把流合并，
  **不改变**「stderr 在 Stop 偏好下是终止错误」这件事。
- 根因 B（路径：同文件第 38–42 行的 `trap`）：`trap` 不区分"可忽略的重复操作"与"真错误"，
  一律 `exit 1`，把幂等操作报成故障。

两条**必须同时成立**才会出现现象：只有 A 时会被外层 try 捕获；只有 B 时 `disconnect` 成功不会触发。

**为什么以前没发现**：`start` 路径上的 adb 调用都期望成功（`tcpip` / `connect` 失败本就该报错），
只有 `stop` 会碰到"对已经不存在的连接再断一次"这种**幂等**场景，而该场景需要
「start 之后设备掉线」才出现 —— 2026-12-06 首次发生。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `Invoke-SpaceTravelerAdbGlobal`：执行不带 `-s` 的 adb 命令，**只在该条调用期间**把 `$ErrorActionPreference` 降成 `Continue`，返回 `ExitCode` 与合并后的输出 | `tools/device/device-common.ps1` |
| 2 | `stop` 的断开改用上面的 helper，并把 `no such device` 判为**幂等成功**（输出"本来就没连，已跳过"），真失败才报失败 | `tools/device/wifi-debug.ps1` `Stop-WifiDebug` |
| 3 | `adb usb` 还原同样走 helper：adbd 重启期间失败不再打断收尾，改为一行提示（"下次 start 会重设端口"） | 同上 |
| 4 | 技能「停止调试」§四「已知坑」补一行：这条是**预期行为**，不是故障 | `.cursor/skills/real-device-debug-stop/SKILL.md` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> `wifi-debug.ps1 -Action stop` **无论设备是否在线都返回 0**，并且一定删除
> `artifacts/device-state/wifi-debug.json`；"没连上"与"真失败"必须在输出里可区分。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 设备离线时 `-Action stop` | 退出码 **0**；输出 `断开 …：本来就没连（adb: no such device），已跳过` + `USB 侧不在线，跳过 usb 还原` + `无线调试已关闭` | `模拟器已验证`（现场即离线环境） |
| 状态文件 | 执行后 `Test-Path artifacts\device-state\wifi-debug.json` = **False** | `模拟器已验证` |
| `-Action status` 复核 | 8020 无连接；状态文件不再被报告 | `模拟器已验证` |
| 残留检查 | `adb forward --list` 为空；`netstat` 无 8020 监听 | `模拟器已验证` |

**未验证的部分**（不许省略，没有就写"无"）：

- **正常在线时的 `stop`**（端点真实存在、`adb disconnect` 退 0）：本轮设备已离线，没复测；
  旧代码该路径本就正常，新代码只是换了调用方式 —— 下次真机在线的收工要跑一遍并回填这一行。
- `adb usb` 还原的失败分支（adbd 重启中）：模拟器无 USB 概念，只能真机复现。

## 6. 复测清单（每次编译后）

工具链无 JVM 测试，用命令判据：

```powershell
# 1. 设备离线时必须退出码 0，且状态文件被清
powershell -NoProfile -File tools\device\wifi-debug.ps1 -Action stop
$LASTEXITCODE                                   # 期望 0
Test-Path artifacts\device-state\wifi-debug.json # 期望 False

# 2. 幂等提示必须出现（而不是"错误："）
#    期望含「本来就没连（adb: no such device），已跳过」

# 3. 复核无残留
powershell -NoProfile -File tools\device\wifi-debug.ps1 -Action status
```

真机在线时（收工流程）：

- `-Action stop` 的 `断开 …` 行应为**成功**形态（无"本来就没连"），
  且随后 `adb -s <USB 序列号> shell getprop service.adb.tcp.port` 回 `0`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **`2>&1` 不等于"忽略错误"**。在 `$ErrorActionPreference = 'Stop'` 下，
   原生命令的 stderr 依旧是终止错误；要"按退出码自己判断"必须临时把偏好降成 `Continue`。
2. **`trap` 不加区分就等于"任何 stderr 都是致命错误"**。工具脚本里凡是**幂等操作**
   （disconnect / usb 还原 / 删状态文件）都要显式判 `ExitCode`，不能让 `trap` 接管。
3. **清理动作必须排在可能失败的动作之前**，或者失败后仍要走到清理 ——
   本次是"先断开、后删状态文件"，一次失败就把状态留在"看起来还开着"。
4. 收工脚本的退出码会被当成结论（"停失败了吗？"），**幂等跳过不能返回 1**。

**如果只能留一句**：PowerShell 工具脚本里，凡是"对可能已不存在的对象操作"，
都要降级错误偏好 + 判 `ExitCode`，并把清理放在不会被它挡住的位置。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-06 | 宿主 PowerShell（设备离线） | `start` 之后拔线，再 `-Action stop` | —（首次） | — |

## 9. 未决 / 边界

- `start` 路径上的 `tcpip` / `connect` 仍用 `& $adb … 2>&1`（失败本就该报错），
  没有换成新 helper；如果将来这两个也出现"重复执行即失败"的场景，按同一方式改。
- 本 bug 只影响**开发工具链**，与产品行为无关；不改任何 `app/` 代码。
