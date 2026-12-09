# BUG-0334：调试直达抵达后没有背景音乐，而且一句日志都没有

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-09 |
| 最后更新 | 2026-12-09 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1（2026-12-09 模拟器） |
| 影响模块 | `sound`（`sound/adapter/StarMusicRig`） |
| 回归锁 | 无纯函数可锁（帧内状态机）；判据见第 6 节日志 |
| 相关文档 | [设计 §4.3](../design/flight-audio.md)、[修改报告 §6.7](../changes/2026-12-09-flight-audio.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| 没有背景音乐 / 没声音 / `STAR-MUSIC` 零行 / `tryStart` / `预生成缺失` / `bh` / `arrival` | "到了新系但音乐不响、日志也不说为什么" |

**可观察的行为**：

- 用调试指令直达其他行星系（`bh`、`arrival`）后：
  - `sound ship` 一侧的到站急停音效正常（`SOUND: play cue=warpArrival`）；
  - 但 `STAR-MUSIC` 一行都没有，既没有 `预生成请求`，也没有"没生成"的说明。

**不成立的行为**：

- 不是渲染慢（真慢会有 `渲染开始` / `渲染完成`）；
- 不是平台拒绝流（那会打 `建流失败` / `播放器无效`）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（emulator-5554，debug 包） |
| 前置 | 进程刚启动；当前系不是"由产品跃迁抵达"的（调试摆位直达 / 读档） |
| 步骤 | 1. 启动进入 Stage；2. `bh` 或 `arrival`；3. 等 10 s；4. 查 `STAR-MUSIC` |
| 触发概率 | 必现 |

## 3. 根因

**两条各自成立**：

- **根因 A（`StarMusicRig.advance` 换系分支）**：`systemId != playbackSystemId` 时先
  `releasePlayer()`、然后 `tryStart(); return`。`tryStart` 在缓冲没渲好时**静默返回**，
  而"补请求"只写在后面的"同系等待"分支 —— 换系分支提前 `return`，永远走不到。
- **根因 B（设计缺口）**：预生成依赖 `preloadArrivalBodies` 的调用；调试直达 / 读档
  不经过它，于是没人请求渲染。`tryStart` 的"缓冲没有 = 直接 return"让这个缺口
  **完全无声**，既没日志也没有任何读数可查。

**为什么以前没发现**：正常产品路径（跃迁）总是先走预加载，掩盖了 A 分支；
而"没请求"与"请求了但没渲好"在旧读数里长得一模一样的（都显示 `未请求`）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 抽 `requestRenderIfNeeded(systemId, nowSeconds)`：没渲好、没在渲、没排队时补一次 `prefetch`，日志 `STAR-MUSIC: 抵达后才请求（预生成缺失）` | `StarMusicRig.requestRenderIfNeeded` |
| 2 | 换系分支与"同系等待"分支**都调**它（换系分支不再绕过） | `StarMusicRig.advance` |
| 3 | 30 s 节流（`REQUEST_RETRY_SECONDS`）：渲染失败时不能每帧刷一条日志 | 同上 |
| 4 | 新增调试入口 `sound star [系统id]`：读 `已渲好 / 渲染中 / 渲染请求 / 线程 / 已喂秒数`，也可按 id 补请求 | `DebugCommand.SoundStar`、`FlightSoundHost.starMusicLine`、`PortholeEditorHost` |

**不变式**：

> 当前系 id 非空且没有可播缓冲时，至多 30 s 内必须出现一次
> `STAR-MUSIC: 抵达后才请求（预生成缺失）`；不允许出现"系里有 id、播放静默、日志零行"。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 启动后自动补请求（模拟器） | 进入 Stage 约 2 s 内：`抵达后才请求（预生成缺失）system=debug-star-ahead-0` → `预生成请求` → `渲染开始`；85.9 s 后 `起播`；`已喂` 12.2 s 内增长 12.2 s | 模拟器已验证 |
| 换系后补请求（模拟器） | `bh` → `抵达后才请求 system=BH-Test` → 59.1 s 渲染 → `起播` | 模拟器已验证 |
| `DebugCommandParserTest` | `sound star` / `sound star BH-Test` 解析正确；`sound star a b` 被拒 | JVM 已验证 |

**未验证的部分**：真机上"预生成确实赶在抵达之前完成"需要一次真实跃迁计时（模拟器渲染 59–86 s，
真机数字未测）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.debug.command.DebugCommandParserTest"
```

日志判据：

- 新进程进入 Stage 后，`STAR-MUSIC: 抵达后才请求` 必须出现（除非当前系不是"直接进入"）；
- `sound star` 的 `已喂` 必须随墙钟增长（每 10 s 约 +10 s），否则"约起播了但平台没拉数据"；
- 不允许在"有当前系 id"的情况下同时出现 `状态=未请求` 且长时间无 `预生成请求`。

## 7. 踩坑教训

1. **静默 return 是取证黑洞**：一条"条件不满足就返回"的路径，如果不打日志，
   会同时伪装成"没触发"和"触发了但失败"。
2. **分支提前 return 会吃掉后面的兜底**：往状态机里加兜底时，先数清有几处 `return`。
3. 预生成这类"依赖某条产品路径"的优化，必须有"路径没走到时"的兜底 —— 否则调试 /
   读档 / 新入口进来就是无声失败。

**如果只能留一句**：兜底要写在所有会 `return` 的分支之前，静默 return 必须留日志。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-09 | 模拟器 | `bh` / `arrival` 直达其他行星系 | —（首次） | — |

## 9. 未决 / 边界

- 兜底请求发生在"抵达之后"，如果渲染慢（模拟器 60–86 s），这段抵达是静音的；
  正常产品路径仍以 `preloadArrivalBodies` 的预生成为主。
