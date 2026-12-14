# BUG-0383：全沉浸取证 `omni on` 漏关导航球球面线条，截图被装饰层污染

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-13 |
| 最后更新 | 2026-12-13 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1 |
| 影响模块 | `tablet`（`PortholeEditorHost.omniCapture`）+ `debug/immersive`（`OmniCaptureHost`） |
| 回归锁 | 无（JVM 无法表达「截图污染」；用 `omni on` 后 `nav status` 的 `线条=关（强制）` 读数复测） |
| 相关文档 | [`seamless-landing-v3-continuous-cdlod.md`](../design/seamless-landing-v3-continuous-cdlod.md) · [`real-device-debug-start` 技能](../../.cursor/skills/real-device-debug-start/SKILL.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前截图不可信，需要沉浸模式截图」（2026-12-13，真机 CDLOD 地表截图后）

| 关键词 | 说明 |
| --- | --- |
| `截图不可信` `沉浸模式` `omni` `装饰层` `导航球` `逃逸圈` `准星` | 用户与实现里的说法 |
| `nav lines` `navLinesOverride` `setNavLinesVisible` `linesVisible` | 代码里的同义开关 |

**可观察的行为**：

- `omni on`（全沉浸取证）后真机空间截图，画面右上角出现一块占 **27.2%** 的大片亮区
  （ASCII 预览里一片 `%%%`），把火星地表与天空都污染掉，无法当画面判据。

**不成立的行为**（用来排除误解）：

- 不是穹顶没建：`OMNI: 全沉浸取证穹顶已开 半径=5.0m` 日志正常，画面主体确实是火星地表。
- 不是太阳盘：手工补发 `nav lines off` 后亮区整块消失，太阳盘（`sun phase 45`）只剩 2.6% 面积在右上角。
- 不是 HUD 面板 / 首页面板 / 平板：三件套本来就在 `onEnter` 里收起了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（Wi-Fi 沉浸截图）；模拟器同形态可复现 |
| 前置 | `surface cdlod rig on` + `land 200 3` + `omni on`；导航球线条保持默认（常显） |
| 步骤 | 1. `omni on`；2. `pico-cli capture screenshot --spatial`；3. 观察画面右上 / 视野内是否残留亮色装饰层 |
| 触发概率 | 必现（只要 `omni on` 时导航球线条未提前关掉） |

## 3. 根因

**一句话**：`OmniCaptureHost` 的 `onEnter` 清场回调只收起了「房间遮挡体 + HUD 三件套」，
漏了导航球**球面装饰层**（准星 / 逃逸圈 / 目标标记 / 读数）——它是独立开关，不跟 HUD 面板联动。

- 根因 A（`tablet/PortholeEditorHost.kt` 的 `omniCapture` 构造）：`onEnter` 里只有
  `roomOccluder?.setActive(false)` + `setHudPanelVisible(false)` + `setHomePanelVisible(false)` +
  `setTabletVisible(false)`，没有 `setNavLinesVisible(false)`。
- 根因 B（口径分离，`navsphere/NavSphereRenderState.kt:203`）：`navSphereLinesVisible(override) = override ?: true`
  默认**常显**；而 `hud hide` 只收四块 HUD 面板，不碰球面装饰层（用户 2026-12-08 已定「玩家 HUD 仅那 4 块 hud 显示屏」，
  球面装饰层归导航球）。所以"收起房间环境"不等于"收起导航球装饰层"。

**为什么以前没发现**：`omni` 是 2026-12-13 本轮刚加的取证模式，首次真机截图就踩到；
`OmniCaptureHost` 注释写「收起房间环境（遮挡体 + 三件套）」时把「导航球线条」当成了 HUD 面板的一部分，
而实际上它是独立开关。判据只靠人眼截图，JVM 测不到。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `onEnter` 补 `setNavLinesVisible(false)`：进入全沉浸强制关掉球面装饰层 | `tablet/PortholeEditorHost.kt` |
| 2 | `onExit` 补 `setNavLinesVisible(null)`：退出取证恢复默认（常显） | `tablet/PortholeEditorHost.kt` |
| 3 | `OmniCaptureHost` 头注释把「三件套」扩成「三件套 + 导航球球面装饰层」 | `debug/immersive/OmniCaptureHost.kt` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> `omni on` 之后 `nav status` 必须报 `线条=关（强制）`；`omni off` 之后回到 `线条=开（默认）`。
> 全沉浸取证画面不得残留任何导航球装饰层（准星 / 逃逸圈 / 目标标记 / 读数）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机 `omni on` 后 `nav status` | `线条=关（强制）`（修复前是 `开（默认）`） | `真机已验证` |
| 真机沉浸截图亮区（>180）占比 | 27.2% → **0.0%**（污染消除） | `真机已验证` |

**未验证的部分**：

- 模拟器同形态复测（本机模拟器截图管道有冻结问题，只做了真机）；
- `omni off` 后导航球线条是否回到默认常显（真机未单独验这一侧，读数为逻辑推断）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.tablet.*"
```

人工 / 日志判据（无法 JVM 化时）：

- 真机 `omni on` 后发 `nav status`，判据 `线条=关（强制）`；
- 真机 `omni off` 后发 `nav status`，判据 `线条=开（默认）`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **「收起房间环境」不等于「收起所有叠加层」**：导航球球面装饰层是独立开关，不跟 HUD 面板组联动。
   取证清场时，凡是有独立开关的叠加层（HUD 面板 / 导航球线条 / 云穹 / 星图），都要逐个收，
   不能靠「收起房间环境」一句带过。
2. **取证截图的判据要落到「读数」而不是「截图观感」**：`nav status` 的 `线条=` 是能 grep 的硬判据，
   截图亮区占比只能事后量。凡是有开关的层，先用读数确认关掉，再截图。

**如果只能留一句**：取证清场要按「开关」逐个收，每个叠加层发一条明确的关指令，并用量化读数（不是截图观感）确认它真的关了。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-13 | 真机沉浸截图 | `omni on` 未关导航球线条 | —（首次） | — |

## 9. 未决 / 边界

- `omni off` 的恢复（`setNavLinesVisible(null)`）只做逻辑推断、未真机实测；若要更稳，可改回记忆取证前状态。
- 全沉浸取证是否还需要收掉其它叠加层（云穹、星图、中心球装饰）未逐一审计，本轮只修了截图里实际看到的导航球线条。
