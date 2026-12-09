# 实施计划：HUD 常驻 / 启动界面 / 浏览器重构 / 剑指滑动

- 运行账本：`2026-12-07-1456-hud-hud`
- 日期：2026-12-07
- 来源：用户 2026-12-07 的 7 条需求（原话见本文每节「需求原话」）
- 原则归属：P1 模拟 / P2 画面状态 / P3 交互（见 `.cursor/rules/first-principles.mdc`）

> 本文件只做「需求原话 → 设计落点 → 验收判据」的映射，避免长上下文丢失原语义。
> 每条需求的**完整原话**都抄在这里，后续上下文被压缩后以本文件为准。

---

## R1 天体世界 HUD 常驻 + 隐藏地面飞行器

**需求原话**：「跟随玩家的hud需要始终存在，并且在天体世界HUD当前应该隐藏地面飞行器选项」

| 项 | 落点 |
| --- | --- |
| 常驻 | `HudInventory.hudInventoryItemsOf(BODY_SURFACE)` 是 hud-4 的唯一数据源；`SurfaceStage` 每帧都建 HUD 面板实体 |
| 隐藏飞行器 | `HudInventory.HOVER_VEHICLE.surfaceLabel` 置空 → 地表上下文不再返回它 |
| 不做的 | 不删条目本身（舱内仍可用），不动 hud-4 布局代码 |

**验收**：`HudInventory` 单测断言 `hudInventoryItemsOf(BODY_SURFACE)` 只含 `MEDIA_BROWSER`；
`hud inventory` 调试输出在地表只列一项。

---

## R2 出舱 / 返舱弹窗交互 + 虚拟按钮交互规则

**需求原话**：「出舱/返舱弹窗需要做交互；增加一条规则，hud/虚拟按钮必须增加交互属性」

| 项 | 落点 |
| --- | --- |
| 悬停 | `EgressPromptRig` 增加「指针悬停到哪个键」的状态；射线命中即高亮，不要求点击 |
| 按下 | 触发（扳机 / 捏合）时该键进入 pressed 视觉，抬起后回到 hover |
| 视觉 | `EgressPromptPanel` 增加 per-button `hovered` / `pressed` 字段，光栅化器画高亮描边 + 填充 |
| 规则 | 新增 `.cursor/rules/interactive-affordance.mdc`：任何 HUD / 虚拟按钮必须声明 `hover / pressed / disabled` 三态 + 命中体 |
| 同类补齐 | `HudToggleChipRig`（R3 新增）按同一规则实现三态 |

**验收**：`EgressPromptRig` 单测（JVM）：射线命中 → `hovered` 变化；点击只返回被按下的键；
`docs/design/navigation-hud.md` 增加「交互态」一节。

---

## R3 启动界面改版 + HUD 默认开启自动跟随 + HUD 切换按钮

**需求原话**：「游戏开始时显示的如图所示界面，删除上面所有的按钮，仅显示一段版权信息，下方有启动游戏的按钮，
并有文本描述打开游戏即同意条款的描述；打开游戏后会跟随玩家的HUD默认开启，并且默认自动跟随模式。
玩家前方正下方有一个"隐藏HUD/显示HUD"切换玩家HUD状态的按钮，此按钮由玩家使用特殊手势来召唤/收起」

| 项 | 落点 |
| --- | --- |
| 启动界面 | 重写 `content/compose/StartScreen.kt`：标题 `SpaceTraveler` → 版权行 → 「启动游戏」按钮 → 条款小字。删除进入宇宙/打开平板/调沉浸度/调试滑杆等全部旧控件 |
| 启动行为 | `Main.kt` 的 `onStart` → `openUniverseStage()`；HUD 默认展开 + `HudOrientationMode.AUTO` |
| 切换按钮 | 新增 `hud/adapter/HudToggleChipRig.kt`：独立小面板，摆在玩家正前方偏下（俯角 −26°、距离 0.55 m），只跟随水平朝向 |
| 交互 | 射线悬停 1.1 s 或扳机/捏合点击 → 切换 HUD 显示；`隐藏 HUD` / `显示 HUD` 文案随状态变 |
| 召唤/收起 | 由 R7 的剑指竖直滑动事件驱动；下滑 = 召唤（出现在滑动起点下方），上滑 = 收起 |

**验收**：JVM：`HudToggleChipRig` 摆位单测（正前下方、正面朝向玩家、无镜像）；
模拟器：`hud chip toggle` 能切换 HUD 并截图 A/B。

---

## R4 天体世界播放 180° 3D 视频不再退化回房间

**需求原话**：「在天体世界场景播放180度3D视频会导致场景退化回房间场景，需要修复」

**根因**：`MediaStageTransition.requestExit / recover` 无条件 `openStageLogged(UNIVERSE_STAGE_ID)`。
从 `SURFACE_STAGE_ID` 进入沉浸播放时地表 Stage 被关掉，退出时又打开了宇宙 Stage。

| 项 | 落点 |
| --- | --- |
| 记住来源 | `requestEnter` 增加 `originStageId` 参数（默认 `UNIVERSE_STAGE_ID`），进入时记录 |
| 还原 | `requestExit` 用记录的 `originStageId` 恢复；`SurfaceStage` 侧保留 `EgressHandoverLatch` 避免重放出舱动画 |
| 兜底 | 恢复失败（Stage 未注册）→ 回落 `UNIVERSE_STAGE_ID` 并记日志 |

**验收**：`MediaStageTransition` 单测：从 `SURFACE_STAGE_ID` 进入再退出 → 恢复 `SURFACE_STAGE_ID`；
从 `UNIVERSE_STAGE_ID` 进入再退出 → 仍回宇宙 Stage。

---

## R5 浏览器窗体内平面视频被遮挡

**需求原话**：「浏览器窗体内平面视频似乎存在很大问题，有一层被遮挡的感觉，需要修复」

**可疑链路（按证据排序）**：

1. `MediaScreenPage` 里 `SpatialView` 与 Compose 层叠：`Box.alignDepth(DepthBack)` 只是空间深度，
   **不参与 Compose 绘制排序**；页面自身 `Column.background(TabletColors.appBackground)` 会铺在视频之上。
2. 视频网格与 UI 面板同深度：平台需要 `SortAsUIElementComponent` 才能把 3D 视频面插进 Compose 深度排序
   （已确认 `com.pico.spatial.core.ecs.SortAsUIElementComponent(distanceBias)` 存在）。
3. `VideoMaterial` 为 `OPAQUE` + `BACK` culling：从侧面 / 背面看会被剔除，看起来像"盖了一层黑"。

| 项 | 落点 |
| --- | --- |
| 页面底色 | 播放页背景改为主题色 / 透明，不再整块铺 `appBackground` |
| 深度排序 | 视频实体加 `SortAsUIElementComponent(distanceBias = -0.02f)`，让视频面稳定压在版式层 |
| 剔除 | 视频材质改 `MaterialCullingMode.NONE`（180° 半球从侧面看不再消失） |
| 取证 | `media surface probe` 打一行布局 + 深度偏置 |

**验收**：模拟器连拍：播放中帧中心区颜色 ≠ 页面底色（`emulator-screenshot` A/B 法）；
`MediaSurfaceProbe` 输出 `sortAsUI=true culling=NONE`。

---

## R6 浏览器浅色主题 + 布局与交互重构

**需求原话**：「当前浏览器应该采用如图所示的底色，而不是暗蓝色，并且需要调整美化页面布局，
参考网上的相关资料，理解网页/播放器的UI布局设计理念/原则，梳理当前浏览器的交互逻辑，
重构浏览器页面布局与交互体验」

**参考图底色**：暖白纸感（≈ `#F6F4EE`），深灰文字，圆角卡片，弱阴影。

| 项 | 落点 |
| --- | --- |
| 调色板 | 新增 `browser/BrowserTheme.kt`：`paper #F6F4EE` / `surface #FFFFFF` / `ink #1F2124` / `muted #6B6E73` / `accent #2F6BFF` / `divider #E4DFD4` |
| 版式 | 顶部 56 dp 工具栏（后退 / 地址 / 刷新 / 关闭）→ 内容区 → 底部 44 dp 状态条；内容区左右 24 dp、上下 20 dp |
| 内容页 | 首页 = 大标题 + 两张入口卡；播放页 = 16:9 视频卡 + 标题 / 描述 / 操作行 |
| 交互逻辑 | 单击 = 选中；返回键 = 上一页，首页再返回 = 关闭；卡片 hover 抬升 |
| 设计依据 | 播放器控制条「底部集中、可扫视」、F 型阅读动线、单主操作（一次只突出一件事）→ `docs/design/browser-ui.md` |

**验收**：`BrowserTheme` 单测断言色值与对比度（正文 ≥ 7:1，次要文字 ≥ 4.5:1）；
模拟器截图与参考图色板对照。

---

## R7 剑指竖直滑动（Sword Finger Vertical Swipe）

**需求原话**：见用户消息第七节全文（手形判据 / 滑动判据 / 触发表现 / 工程约束 / 不要做 / 验收），
以及 `xr-hand-gesture-playbook(2).md`。

| 项 | 落点 |
| --- | --- |
| 手形 | `avatar/gesture/HandGesture.kt` 增加 `SWORD`；`HandGestureClassifier` 增加相对掌宽判据 |
| 掌宽 | `palmWidth = |INDEX_METACARPAL − LITTLE_METACARPAL|`，下限 0.02 m |
| 伸直 / 蜷起 | `dist(tip, wrist)/palmWidth`：伸直 > 1.85、蜷起 < 1.55 |
| 并拢 | `dist(indexTip, middleTip)/palmWidth < 0.75` |
| 折指 | `dist(tip,palm)_index − dist(tip,palm)_ring > 0.35 * palmWidth`，小指同理；与 `< 1.55` **或**连接 |
| 优先级 | 捏合 > 剑指 > 手枪 > 握拳 |
| 滑动 | 新文件 `avatar/gesture/SwordFingerSwipe.kt`：0.9 s 环形缓冲（128 点）、`≥0.15 s`、`|Δy| ≥ 0.12 m`、水平 `≤ tan35°·|Δy|` |
| 冷却 / 宽限 | 触发后清空轨迹 + 0.25 s 冷却；剑指丢失 0.12 s 宽限 |
| 时间 | 全部 `nowSeconds: Float` 由调用方传入（单调递增），内部不读墙钟 / 帧号 |
| 事件 | `SwordSwipeEvent.Down(origin)` / `Up(origin)`，`origin` = 窗口最早一点 |
| 诊断 | 触发日志：`from y / to y / distance / elapsed / fires`；每帧打印 `idx/mid/ring/little/sep/fold/pinch` 原始比值 |
| 互斥 | 剑指期间不产生捏合点击 / 抓取（分类优先级天然保证；滑动触发当帧吞掉点击） |
| 接线 | 舱内 `PortholeEditorHost`、地表 `SurfaceWorldRig`（已有 HandPoseSource）各挂一个 detector |
| 调试 | `hud chip <show|hide|toggle|status>`、`hand swipe <down|up>`（注入合成轨迹，走同一份 detector） |

**验收（无头）**：`SwordFingerSwipeTest` 覆盖：0.12 m/0.3 s 触发；0.10 m 不触发；横向挥手不触发；
冷却期不重复；剑指丢失 0.1 s 仍触发；触发后轨迹清空；`摆好剑指 → 停 1.2 s → 下滑 16 cm` 恰好触发一次。

---

## 执行顺序与依赖

```
R7 纯逻辑 + 单测  ─┐
R1 库存          ─┤
R4 Stage 溯源     ─┤
R2 弹窗交互       ─┼─→ R3 启动界面 + 切换按钮（依赖 R7 事件、R2 交互规则）
R6 浏览器主题     ─┤
R5 视频遮挡       ─┘
```

先做可 JVM 验证的部分（R1/R4/R7/R6 色板/R2 命中），再做需要模拟器取证的视觉部分（R3/R5/R6 版式）。

## 文档义务（本轮收尾前）

| 文档 | 内容 |
| --- | --- |
| `docs/changes/2026-12-07-hud-chip-start-screen-and-browser.md` | R1–R7 设计变更报告 |
| `docs/design/browser-ui.md` | 浏览器版式与交互逻辑（新） |
| `docs/design/navigation-hud.md` | HUD 常驻 / 切换按钮 / 交互态 |
| `docs/design/interaction-affordance.md` | 虚拟按钮三态规范（新） |
| `docs/bugs/BUG-0296-media-video-occlusion.md` | 平面视频遮挡缺陷记录 |
| `docs/bugs/BUG-0297-surface-immersive-video-stage-fallback.md` | 180° 视频退化回房间缺陷记录 |
| `.cursor/rules/interactive-affordance.mdc` | 用户明确要求「增加一条规则」 |
| 索引 | `maintain-index` 结账（新增文件 / 类；无新增一级包） |
