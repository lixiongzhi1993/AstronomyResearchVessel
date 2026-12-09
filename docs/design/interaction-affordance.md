# 交互可负担性（HUD / 虚拟按钮的三态与命中）

> 现行设计。规则原文见 [`.cursor/rules/interactive-affordance.mdc`](../../.cursor/rules/interactive-affordance.mdc)；
> 本文只写"现在是什么、为什么这么定、怎么验"。
> 2026-12-07 首次落地：出舱 / 返舱弹窗（`EgressPromptRig`）与「隐藏 / 显示 HUD」按钮（`HudToggleChipRig`）。

## 1. 判据一句话

**玩家在按下去之前，就能从画面上看出"它可点、现在指着它、刚刚按到了"。**

三件事缺一，这个按钮就算没做完。不可点也必须看得出来（低对比 + 细描边），
不能靠"点了没反应"表达。

## 2. 每个按钮必须有的四样东西

| # | 属性 | 判据 | 现行实现 |
| --- | --- | --- | --- |
| 1 | 命中范围 | 一条纯函数回答"这条射线 / 这个落点算不算按到它"，且与**绘制**共用同一组几何常量 | `EgressPrompt.buttonAt(u, v)`；`hudToggleChipHitTest(pose, origin, direction)` |
| 2 | 悬停反馈 | 指着它时描边加粗 / 提亮；只在**状态变化**时重画贴图 | `EgressPromptAffordance.hovered` → `EgressPromptRasterizer.render(kind, hovered, pressed)`；`HudToggleChipRig` 的贴图键含悬停位 |
| 3 | 按下反馈 | 点击那一帧填充 + 最亮描边，并保持 **0.12 s**（一帧在头显上几乎看不见） | `EgressPromptAffordance.press()` / `PRESSED_HOLD_SECONDS`；按钮点击同样换 pressed 贴图 |
| 4 | 单一事件 | 一次按下只产生一次动作；按住不放不连发 | 扳机走 `consumeTriggerClick()` 上升沿；停留触发走 `HudToggleChipDwell`（触发后立刻 `reset()`） |

按下反馈**不延迟动作**：动作在点击那一帧执行，多留的 0.12 s 只是画出来的高亮。

## 3. 几何：画多大就判多大

- 绘制与命中的矩形来自**同一组归一化常量**（弹窗是 `EgressPrompt.BUTTON_TOP_V` 这一类；
  按钮是 `HudToggleChipSpec.WIDTH_M / HEIGHT_M`）。在绘制侧另写一套像素数字，必然漂移成"看得见点不中"。
- 允许一个**命中容差**放宽（`HudToggleChipSpec.HIT_TOLERANCE = 1.15`），但它只能比绘制大、不能更小。
- 射线命中必须**先把方向归一化**再算交点：未归一化的方向会把落点沿射线多推 `|d|` 倍，
  表现为"正对着却点不中"（`HudToggleChipTest` 有反例锁）。

## 4. 反馈是纯状态，不是渲染实现

- 悬停 / 按下状态放在**纯 Kotlin 类**里（`EgressPromptAffordance`、`HudToggleChipDwell`），
  时间由调用方传入（`deltaSeconds`），JVM 可测、可重放。
- 贴图只在**视觉状态变化**时重画并去重（键 = 文案 + 悬停位 + 按下位 + 进度分档）。
  不去重 = 每秒几十次 `TextureResource.create`（模拟器单张 0.8 s 级，KB C50）。
- 弹窗与按钮各自只有**一个**视觉状态对象；不存在"看起来悬停但内部还是常态"的第二份真值。

## 5. 输入与排帧（谁吃这一帧的点击）

| 顺序 | 消费者 | 说明 |
| --- | --- | --- |
| 1 | 出舱 / 返舱弹窗 | 弹窗在场时它先吃扳机（回舱是强意图） |
| 2 | 「隐藏 / 显示 HUD」按钮 | `HudToggleChipRig.hitTest` 命中才 `consumeTriggerClick()`，不命中不消费 |
| 3 | 四屏 HUD / 平板 / 其他 | 前面没人认领才轮到它 |

- 手柄扳机、系统捏合、`hud click` 调试注入、注视停留 —— 都是**同一个点击事件**，按钮不区分来源。
- **同一次手势只允许一个语义**：剑指（`HandGesture.SWORD`）期间 `SwordSwipeFeedback.suppressPointer`
  为真，滑动当帧及其后 0.25 s 冷却内的点击 / 抓取全部吞掉，避免一次下滑顺手点中扫过的东西。

## 6. 「隐藏 / 显示 HUD」按钮的专项口径

| 项 | 现行值 | 理由 |
| --- | --- | --- |
| 默认位 | 正前方 0.55 m、下移 0.30 m（约 29° 俯角） | 一臂之内够得着；不压视线中心 |
| 召唤位 | 剑指下滑起点为锚，上沿对齐锚点、整块向下；低于 0.35 m 则整体上移 | 手势规范 §四：菜单出现在手下方、站得住点得到 |
| 朝向 | 只跟**水平朝向**，不跟平移 | 走动时按钮不乱飘；固定世界朝向也不会镜像文字 |
| 触发 | 悬停 1.1 s **或** 扳机 / 捏合点击 | 读得完标签又不易误触；注视停留带进度条反馈 |
| 收起 | 剑指上滑 | 只收按钮，不改 HUD 显隐 |
| 独立性 | 不挂在四屏 HUD 层里 | HUD 整块隐藏时它必须还在——它是"把 HUD 找回来"的唯一入口 |

## 7. 验收

| 手段 | 判据 |
| --- | --- |
| JVM | 命中边界（含接缝 / 空白 / 面板外）、悬停切换、按下保持与熄灭、去重键相等性、未归一化射线反例 |
| 日志 | 点击那一行写清"落点 = 哪个按钮 / 空白 / 面板外"；按钮动作写清切换前后状态 |
| 截图 | 悬停与常态肉眼可分（描边粗细 / 亮度差）；按下态在同一位置能看到填充 |

只有"代码里有个 `hovered` 变量"不算验收：贴图没换，玩家看不到任何东西。

## 8. 未决

- 真机上的手部捏合与截图取证尚未做（模拟器不给手部位姿，见 KB 05 C15）。
- 按钮的可读性（0.30 m 宽、贴图 512×144）只在模拟器按角尺寸核算过，真机佩戴后未验。

## 9. 相关

- 规则：[`interactive-affordance.mdc`](../../.cursor/rules/interactive-affordance.mdc)
- 指针样式唯一权威：`pointer/PointerCursorStyle.kt`
- HUD 面板与切换按钮：[`navigation-hud.md`](navigation-hud.md) §5.9
- 剑指判定：`avatar/gesture/SwordFingerSwipe.kt`
