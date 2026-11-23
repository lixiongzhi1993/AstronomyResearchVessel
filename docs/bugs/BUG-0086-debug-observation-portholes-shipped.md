# BUG-0086：产品包里每局多出 5 扇调试舷窗（`DEBUG_OBSERVATION_PORTHOLES` 一直为 true）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | **已修复**（开关置 `false` + 新增布置开关的 JVM 锁；JVM 已验证） |
| 复现次数 | 1（代码审查发现） |
| 影响模块 | `debug`（开关）/ `tablet`（布置入口）/ 场景规模 |
| 回归锁 | `DebugScenePlacementSwitchesTest`（3 例；把开关改回 `true` 会失败，已实测） |
| 相关文档 | 审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §3；KB C38 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：无（审查发现）。

| 关键词 | 说明 |
| --- | --- |
| 墙上多出窗 / 5 扇 / 天顶 / 后墙 | 玩家看到的天花板与墙面上不该出现的窗 |
| `DEBUG_OBSERVATION_PORTHOLES` | 那个一直是 `true` 的编译期开关 |
| `五向观察舷窗` | 布置完成后打印的日志串 |
| 截图里总有几扇窗 | 视觉回归时"多出来的东西"要先扣掉它 |

**可观察的行为**：

- 每局房间扫描完成后，天顶 / 地面 / 左墙 / 右墙 / 后墙各多一扇观察窗（不含前墙，前墙是整墙风挡）。
- 连同前墙风挡一共 6 扇，每扇各有一套天空层，场景规模升到 KB C38 记过的 ANR 量级。

**不成立的行为**（用来排除误解）：

- 不是玩家的建造 / 舷窗编辑功能留下的窗：这些窗**不在注册表的产品流程里**，是直接插入的。
- 不是"多几块玻璃只多几次绘制"：每扇窗是独立的一套天空层（球 / 星点 / 晕圈 / 星尘 / 深空 / impostor / 轨道环）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机，debug 与 release 都受影响（`const val`，不带构建变体判断） |
| 前置 | 无（默认配置即可） |
| 步骤 | 1. 进 Stage 并完成房间扫描；2. 看天花板 / 后墙 |
| 触发概率 | 必现（有墙的房间） |

## 3. 根因

**一句话**：2026-11-05 的验收布置开关在验收结束后没有改回 `false`，而它没有构建变体兜底，
所以每个包（含产品包）都带着这 5 扇窗。

- 根因 A（`debug/DebugSwitches.kt`）：`const val DEBUG_OBSERVATION_PORTHOLES = true`。
- 根因 B（`tablet/PortholeEditorHost.kt:3001`）：`if (DEBUG_OBSERVATION_PORTHOLES) installObservationPortholes(...)`，
  没有 `BuildConfig.DEBUG` 之类的第二道闸（本模块也未开 `buildConfig`）。
- 根因 C（流程）：这类开关是编译期常量，"临时打开"与"忘了改回"在 diff 上完全看不出区别，
  而当时没有任何测试或检查项会因此变红。

**为什么以前没发现**：验收期间的截图本来就"应该有这些窗"，看的人默认为正常；
而开窗只影响场景规模与画面内容，不产生任何错误日志。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `DEBUG_OBSERVATION_PORTHOLES` 改回 `false`，注释写清"为什么必须 false / 怎么临时打开 / 验完必须改回" | `debug/DebugSwitches.kt` |
| 2 | 新增 `DebugScenePlacementSwitchesTest`：锁住三个**会改变产品场景**的布置开关（五向观察舷窗 / 多舷窗取证布置 / 悬浮对照窗） | `app/src/test/java/com/spacetraveler/debug/DebugScenePlacementSwitchesTest.kt` |

**为什么锁的是"布置"而不是全部开关**：纯日志类（`*_LOG`）打开不影响画面，不会让人误判截图，
锁进去只会制造噪音；会往场景里塞实体的这几个才是"忘了改回就会进产品包"的。

**不变式**（修复后必须一直成立）：

> 产品构建里，`DEBUG_OBSERVATION_PORTHOLES` / `DEBUG_MULTI_PORTHOLE_LAYOUT` /
> `DEBUG_FLOATING_GLASS_SAMPLE` 三个开关恒为 `false`；任一为 `true` 时
> `:app:testDebugUnitTest` 必须变红。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests DebugScenePlacementSwitchesTest` | 3 例全绿（开关为 `false`） | `JVM 已验证` |
| 反向验证（把开关改回 `true` 再跑） | `五向观察舷窗不得进产品包 FAILED`，构建失败 —— 锁确实能拦住 | `JVM 已验证` |
| 装机冷启进 Stage | 进程存活、无 `FATAL`；无 `五向观察舷窗` 日志 | `模拟器已验证` |
| 肉眼确认墙上没有 5 扇窗 | 未取证：本次模拟器房扫 `state=PAUSED`、`walls=0`，本来也不会有窗 | `未验证` |

**未验证的部分**：

- 有墙房间里的画面确认（判据：天花板 / 后墙无窗，日志无 `五向观察舷窗`）；
- 真机未测（开关是编译期常量，行为与平台无关）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.debug.DebugScenePlacementSwitchesTest"
```

人工 / 日志判据（有墙房间）：

- logcat 不应出现 `EDITOR-HOST: 五向观察舷窗`；
- 天花板 / 后墙 / 左右墙无多余窗（前墙整墙风挡仍在，那是产品内容）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"验完改回 false"是一条靠人记的约定，等于没有约定**。编译期开关需要一个会变红的检查项，
   否则它迟早会以 `true` 出现在产品包里（这是本项目第二次出现同类问题，
   上一次见 `DebugSwitches.kt` 文件头的 2026-10-31 审查记录）。
2. **调试布置与调试日志不是一个风险等级**。日志只影响日志，布置会改变画面与帧预算，
   锁定范围要按"会不会进画面"划，不要按"是不是 DEBUG 前缀"划。
3. **产品构建缺第二道闸**。本模块没开 `buildConfig`，所以连 `BuildConfig.DEBUG` 的兜底都没有；
   将来若要更硬的保证，应让布置入口在 release 变体里被整段裁掉。

**如果只能留一句**：调试布置开关必须配一条会失败的测试，否则"验完改回"永远会漏。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-14 | 代码审查 | 直接看 `DebugSwitches.kt` | —（首次） | — |

## 9. 未决 / 边界

- 项目里还有 30+ 个 `DEBUG_*` 开关，本轮只锁了三个"会改变产品场景"的；纯日志类没有锁，
  这是有意的取舍（见 §4）。
- 若要更硬的保证，需要给模块开 `buildConfig` 并在布置入口加 `BuildConfig.DEBUG`；
  那属于构建配置改动，不在本轮范围。
