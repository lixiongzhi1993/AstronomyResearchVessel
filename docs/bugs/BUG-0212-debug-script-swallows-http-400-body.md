# BUG-0212：调试命令被拒时，脚本只打印一大段 PowerShell 报错，看不到服务端的解释

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-27 |
| 最后更新 | 2026-11-27 |
| 状态 | **已修复 · 模拟器已验证** |
| 复现次数 | **1** |
| 影响模块 | 调试工具（`tools/debug/send-command.ps1`）、调试命令参数提示（`debug/command/DebugCommandParser.kt`） |
| 回归锁 | 无 JVM 锁（PowerShell 宿主行为）；人工判据见 §6 |
| 相关文档 | [`docs/review/loop1-audit-2026-11-27.md`](../review/loop1-audit-2026-11-27.md) C1/C2 |

## 1. 现象

| 关键词 | 说明 |
| --- | --- |
| `远程服务器返回错误: (400) 错误的请求` | `Invoke-WebRequest` 的通用壳 |
| `error: nav target 需要子指令` | 服务端真正的解释，**只出现在服务端日志里** |
| `starmap layer` 少了 `waypoints` | 参数提示与实现不一致 |
| `没有这一层「dots」…（支持 … dots …）` | 见 [BUG-0210](BUG-0210-starmap-dots-layer-never-built.md) |

**可观察的行为**：

- 发一条会被拒的命令（例：`nav target` 少了子指令）时，`send-command.ps1` 在控制台只留
  `Invoke-WebRequest : 远程服务器返回错误: (400) 错误的请求。`，**看不到**服务端写的那句
  `error: nav target 需要子指令：body / galaxy / …`；退出码也不可靠。
- `starmap layer` 参数缺失时的提示列了 `table / ring / tier / dots / shell / ship`，漏了实际支持的 `waypoints`。

**不成立的行为**：

- 不是服务端没写解释：`adb logcat` 里能看到完整原因，HTTP 响应体里也有。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | Windows PowerShell 5.1 + 模拟器（服务端跑在设备里） |
| 前置 | adb 端口转发正常 |
| 步骤 | `.\tools\debug\send-command.ps1 "nav target"` |
| 触发概率 | 必现（任何 4xx 都这样） |

## 3. 根因

**一句话**：`Invoke-WebRequest` 在 4xx 时抛异常，异常对象吞掉了响应体，脚本没有去读 `WebException.Response`。

- 根因 A（`tools/debug/send-command.ps1`）：只 `catch` 后 `Write-Error`，没有读异常里的响应流。
- 根因 B（`DebugCommandParser.kt` 的参数提示串）：手写列表，新增 `waypoints` 时漏改这一处。

**为什么以前没发现**：正常路径全 2xx；只有排查一个具体错误时才触发 400，而那时人已经切到 logcat 了。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 换成 `[System.Net.WebRequest]::Create($uri)` + 手动读流；`WebException` 分支读 `Response` 的 body 原样打印，`exit 1` | `tools/debug/send-command.ps1` |
| 2 | 参数提示补 `waypoints` | `DebugCommandParser.kt` |

**不变式**：

> 服务端用 4xx 表达"命令被拒"时，脚本必须在 stderr 输出**服务端的原文**（不是 HTTP 状态壳），
> 且退出码非 0。参数提示列表 = 实际接受的参数集合。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · `nav target` | 输出 `error: nav target 需要子指令：body / galaxy / …`，退出码 1 | 模拟器已验证 |
| 模拟器 · 正常命令 | `starmap status` / `landing status` 200 路径行为不变 | 模拟器已验证 |
| 模拟器 · `starmap layer` | 缺参提示里出现 `waypoints` | 模拟器已验证 |

**未验证的部分**：无（纯工具链）。

## 6. 复测清单

```powershell
.\tools\debug\send-command.ps1 "nav target"; echo "exit=$LASTEXITCODE"
```

必须同时满足：输出含 `error: nav target 需要子指令`、`exit=1`。

## 7. 踩坑教训

1. **写工具报错路径比写成功路径更重要**：这一轮排查 BUG-0210 时，真正耽误时间的正是"看不到服务端解释"。
2. 手写枚举列表（参数提示）必须与解析分支放在一起读，否则一定漂。

**如果只能留一句**：调试工具的失败输出必须原样转述被调试者的话。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-27 | 模拟器 + PowerShell 5.1 | 任意被拒命令 | —（首次） | — |

## 9. 未决 / 边界

- PowerShell 7 与 5.1 的 `WebRequest` 行为略有差异；当前只在 5.1 上验过（本机默认）。
