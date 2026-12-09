# 修改报告：天体表面接上随头跟随四屏 HUD，并把 hud-4 的「平板电脑」换成「多媒体浏览器」

- 日期：2026-12-07
- 触发：开发人员报「我注意到在天体世界 HUD 不见了，按照设计跟随玩家的 hud 应该始终都在」；
  同一轮追问确认了两件事：① 范围 = 与舱内同口径的完整实现（四块面板 + 中央球 + 门框竖线 + 注视展开 /
  5 s 收起 + 手柄指向与点击 + 4 Hz 重绘）；② 地表 hud-4「没有平板选项，只有多媒体浏览器选项，直接打开多媒体浏览器」。
- 影响面：需求 · 设计 · 代码（`hud/` · `hud/adapter/` · `content/SurfaceStage` · `placement/adapter/SummonGhostRig` ·
  `tablet/PortholeEditorHost`）；调试通道（`hud show|hide|toggle|status|elevation|ray|click`、`media ...`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求补齐 | 地表 Stage 只有四屏**内容**（`hudSurfacePagesOf` 纯函数），面板实体「留给下一轮」 | 地表 Stage 有自己的随头跟随四屏整组：4 块面板实体 + 中央球 + 门框竖线 + 伸出光效 + 开合动画 + 注视展开 / 5 s 收起 + 指向光标与扳机点击 | 开发人员 2026-12-07 原话 |
| 2 | 需求修正 | 地表 hud-4 = 平板电脑 / 行星飞行器（平板在地表没有实体） | 地表 hud-4 = **多媒体浏览器** / 行星飞行器；第一行右侧状态写「打开」，点击直接开系统多媒体显示屏窗口 | 开发人员 2026-12-07「没有平板选项……直接打开多媒体浏览器」 |
| 3 | 行为修正 | `advanceSurfaceHud` 在平台头姿还没到时**整帧跳过** | 头姿为 `null` 时用 `HmdPoseSource.DEFAULT_HEAD_POSE` 兜底推进（阻尼跟随，不硬跳）；头姿到达后自然接上 | 自查：跳过会让四屏永远停在"不可见"，正是"HUD 不见了"的一种形态 |
| 4 | 调试通道 | `hud elevation` 只在舱内 Stage 可用；地表 Stage 回「不支持」 | 地表 Stage 也接受 `hud elevation <-60..60>`（只给取证用，产品值恒 0），四屏与中央球一起转 | 模拟器相机不在应用假想眼位（KB C58），没有偏移就拍不到近场 HUD |
| 5 | 调试通道 | 地表 Stage 的 `hud ray` / `hud click` 只服务回舱弹窗 | 注入射线同时喂四屏 HUD；`hud click` 按「回舱弹窗 → 四屏 HUD」优先级认领（弹窗在场时它先吃，这是既有契约） | 模拟器不派发手柄位姿 / 扳机（KB C37） |
| 6 | 结构 | — | 四屏装配抽成 `hud/adapter/HudDeckRig`（不 import `tablet` / `surface`），与舱内共用摆位 / 开合 / 命中纯函数 | `surface → tablet` 是分层规则禁止方向；见 `docs/design/navigation-hud.md` §5.7 |

## 2. 每条变更的展开

### 2.1 地表四屏从「只有内容」变成「内容 + 实体」

- **原来的设计**：`docs/design/navigation-hud.md` §5.7 标题写明「内容先对齐，面板实体未接」，
  并列出「未做：四块面板实体 / 开合 / 注视展开 / 手柄指向」。
- **新的设计**：新增 `hud/adapter/HudDeckRig`，由 `content/SurfaceStage` 装配到同一个场景容器上。
  它每帧按与舱内**同一顺序**推进：换绑后台建好的贴图 → 写姿态 / 裁剪窗口 / 可见性 → 4 Hz 重画 →
  视线展开 / 抓球 / 命中 / 点击 / 光标。四块面板共用舱内的 `hudDeckSlotPose` /
  `hudPanelCrop` / `HudDeckRuntime` / `hudDeckPickVisible`，所以槽位、开合与命中口径与舱内一致；
  差异只有「画什么内容」（`hudSurfacePagesOf`）与「点一行做什么」（`activateHudRow`）。
- **为什么改**：开发人员要求「跟随玩家的 hud 应该始终都在」。只画内容不挂实体，玩家在天体世界
  看不到任何四屏。
- **影响**：`content/SurfaceStage.kt`（装配、每帧推进、调试指令）、`hud/adapter/HudDeckRig.kt`（新增）。
  舱内 `PortholeEditorHost` 里的那一份**没有拆**：它与飞行会话 / 平板 / 标定物共享手势状态，
  硬拆会把「抓标定物时握持键归谁」变成跨模块协议（`modular-decoupling` §一）。
- **没覆盖的**：地表的 `hud orient auto`（视线偏出后自动追随）没有接线，整组方位仍是「手动抓球」；
  经纬度仍取出舱落点，不是走过的位置（与 §5.7 既有缺口一致）。

### 2.2 地表 hud-4：平板电脑 → 多媒体浏览器

- **原来的设计**：`docs/design/navigation-hud.md` §5.7 的地表清单是「平板电脑 / 行星飞行器」，
  且只有飞行器有实体显隐；平板在地表没有可召唤的实体。
- **新的设计**：
  - `HudInventoryItem` 新增 `MEDIA_BROWSER("media_browser", …)`：舱内标签为空（舱内用平板里的多媒体应用），
    地表标签「多媒体浏览器」，`deployable = false`。
  - `HudInventoryEntry.stateLabel` 新增（`null` = 按「已放出 / 已收起」写；一次性动作写「打开」），
    由枚举的 `actionStateLabel` 统一给字，不在光栅化里按 id 分支。
  - 地表 hud-4 行序：**多媒体浏览器 / 行星飞行器**。
  - 点击第一行 → 组合根回调 → `SpatialNavigator.openWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)`；
    同一 id + tag 再点一次是**提到前台**（复用窗口，不是重复创建）。
  - `TABLET` 的 `surfaceLabel` 置空 ⇒ 它不再出现在地表清单里；舱内清单不变。
- **为什么改**：开发人员明确「没有平板选项，hud-4 只有多媒体浏览器选项，直接打开多媒体浏览器」。
- **影响**：`hud/HudInventory.kt`、`hud/HudDeckRasterizer.kt`（状态文字）、`content/SurfaceStage.kt`（`activateHudRow`）、
  `placement/adapter/SummonGhostRig.kt`（该行没有幽灵几何）、`tablet/PortholeEditorHost.kt`（舱内误点该行时给出口径提示）。
- **没覆盖的**：窗口的位姿 / 尺寸不在本轮范围（平台没有窗口位姿 API，见 `2026-12-06-media-player-app.md`）。

### 2.3 头姿缺失时不再整帧跳过

- **原来的设计**：`advanceSurfaceHud` 的注释写「`null` = 平台还没给（这一帧不推进，不拿兜底眼位乱摆 HUD）」。
- **新的设计**：`null` 时用 `HmdPoseSource.DEFAULT_HEAD_POSE`（原点 + 1.6 m、看向 −Z）推进这一帧。
  摆位用的是**阻尼跟随**（`followHudPanelPose`），真实头姿到达后是平滑过渡，不会硬跳。
- **为什么改**：追踪启动失败或首帧之前，跳过 = 四块面板永远停在"不可见"（`setVisible(false)` 之后再没人改），
  表现就是"HUD 不见了"，与开发人员报的现象同形。
- **影响**：`content/SurfaceStage.kt`。指针 / 注视的兜底方向也改成同一份 fallback 头姿。
- **没覆盖的**：`null` 期间（真实头姿还没到）玩家如果正好移动，HUD 会先按兜底眼位摆一帧再追上；
  模拟器上不可见，真机首帧窗口通常只有几十毫秒。

### 2.4 调试通道：`hud elevation` / `hud ray` / `hud click` 在地表可用

- **原来的设计**：地表 Stage 对 `hud elevation` 回「不支持」；`hud ray` 只喂回舱弹窗。
- **新的设计**：
  - `SetHudElevation` → `HudDeckRig.setElevationOffset`：整组仰角偏移，**四块面板与中央球一起转**，
    命中按同一偏移计算（否则"看得见的那块"与"打中的那块"不是同一块）。
  - `hud ray <方位> <仰角>` 注入的射线同时作为四屏 HUD 的指针来源；`hud click` 注入一次扳机。
  - 扳机优先级不变：**回舱弹窗在场时它先吃**（`advanceBoardPrompt` 返回 `true` 就不再传给 HUD），
    这是 2026-12-06 定下的契约（避免"点弹窗确认"同时点中背后的 hud-4）。
- **为什么改**：模拟器不派发手柄位姿 / 扳机（KB C37），且镜像相机与应用假想眼位不在同一处（KB C58）。
  没有这两条调试通道，地表的「展开 / 点行 / 开窗口」在模拟器上一行都验不到。
- **影响**：`content/SurfaceStage.kt`、`hud/adapter/HudDeckRig.kt`。
- **没覆盖的**：地表没有 `hud expand|collapse` 单条指令；`hud show` 已经是「四屏展开终态」，
  逐屏展开仍由视线 / 射线决定（与舱内口径一致）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/navigation-hud.md` §5.7 | 标题去掉「面板实体未接」；补实体装配、hud-4 改为多媒体浏览器、调试通道与遥测口径；「未做」清单收敛为自动朝向 / 走过位置的经纬度 |
| `docs/design/navigation-hud.md` §5.7 表格 | 地表 hud-4 行改为「多媒体浏览器 / 行星飞行器」，判定列补 `hud status` |
| `docs/requirements/notes-2026-12-07.md` | 追加「同日第三轮」：开发人员原话、采纳的设计、已实现未记录 |
| `docs/changes/README.md` | 索引顶部加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `hud status`（落地后首查） | `实体=4/4`、`球=有贴图`、四槽贴图 640×512 | 模拟器已验证 |
| `hud elevation -60` + `hud show` | `hud-1 几何 pos=(-0.478,1.030,-0.658) scale=(0.32,0.26,1.00) vis=true`；四槽 `shown/1.00`；截图里能看到四块面板（另见下条"观测位置说明"） | 模拟器已验证 |
| `hud ray 36 -10` | `命中=面板 hud-4 行=media_browser` | 模拟器已验证 |
| `hud click`（离开舱外门后） | 日志 `HUD: 点击 media_browser → 多媒体浏览器：已请求打开（MediaScreen）`；系统日志 `LifeCycle: handleContainerStateChanged … name=MediaScreen … life=foreground`、`logContainerDisplayed id=61` | 模拟器已验证 |
| 回舱弹窗优先 | 站在舱外门附近点同一行：日志 `BOARD: 弹窗点击 落点=面板外`，HUD 未收到这次点击（设计如此） | 模拟器已验证 |
| `:app:testDebugUnitTest` | BUILD SUCCESSFUL（本轮另加一条 `HudDeckSpecTest.仰角偏移把四块一起压下去且命中跟着走`） | JVM 已验证 |
| 索引校验 | `python tools/index/build_index.py --check` 退出码 0（登记 `hud/adapter/HudDeckRig.kt`、新增跨包链路一行） | 2026-12-07 通过 |
| 真机 | 未测（本轮没有真机授权） | 未验证 |

**观测位置说明**：模拟器的镜像相机在开发机同一次会话里位于 `(-2.34, 0.19, -1.56)`、
朝向 yaw≈+90°，而应用按 KB C58 把眼位修正到 `(0, 1.6, 0)` / 后续实测 `(0, 1.84, 0)`。
两者不在同一处，所以**产品默认仰角 0° 时近场 HUD 不在镜像画面里**；
上面两次截图取证分别用了 `hud elevation` 与相机相关操作。这不改变产品行为，
只是模拟器取证条件 —— 真机头姿就是真实眼位。

## 5. 未决问题

1. 地表整组**自动朝向**（舱内 `hud orient auto` 的对应物）没有接线。玩家在天体表面转 180° 后
   四屏仍在世界 −Z 方向（可用中央球手动转）。是否需要"视线偏出 1 s 自动追随"待定。
2. 经纬度仍取出舱落点，不随走动更新（0.1° 精度下走 10 km 才有可见变化，见 §5.7 既有缺口）。
3. 真机未验证：头姿缺失兜底、阻尼跟随手感、5 s 收起是否过长。
