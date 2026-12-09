# 自绘 HUD / 3D UI 的标准空间交互规范

- 定稿：2026-12-07（**2026-12-08 修正 §2.4：开放源是「眼手协同 Gaze-Pinch」而不是"只开手势"；
  点击判定归平台、抓握与姿态判定归我们，依据官方 motion-based-interaction 与 switch-interaction-modes**）
- 适用范围：本项目所有**自己画的**可点面（贴图四边形、HUD 面板、浮动控制条、按钮片）
- 不适用：`AttachmentPanel` 等平台托管窗口（交互由系统负责，本项目不接）
- 关联：`interaction-affordance.md`（画多大判多大）、`pointer-cursor.md`（指向点唯一样式）、
  `docs/bugs/BUG-0296` 起的手势验收记录、`docs/knowledge-base/pico-emulator/06-api-surface.md`

---

## 0. 一句话

**平台只认挂了 `CollisionComponent` + `InteractableComponent` 的实体。**
自己画的四边形没有这两个组件，眼追/捏合在平台命中阶段就被丢弃，Compose 侧的
`detectSpatialTapGesture` 永远收不到事件 —— 这就是"自绘 UI 手势不灵、系统窗口正常"的唯一原因。

所以本项目定一条硬规矩：

> **一块面要能点，必须四样齐全：几何（能命中）· 组件（平台认它）· 视觉（看得出能点）· 路由（只有一个人处理）。**

---

## 1. 平台链路（实测结论，2026-12-07）

```
头显眼追 / 手部关节
  → 平台空间输入服务：对场景做射线检测，只保留挂 IsInteractable 的实体
  → SpatialView 上的 Modifier.pointerInput(context)
      ├─ detectSpatialTapGesture(context, TargetEntity.any()) { SpatialTapValue }
      │     position: Offset3D（**ViewCoordinateSpace.Local：虚拟像素**）· interactionKind · targetEntity
      └─ detectSpatialPointerEvent(context) { SpatialPointerInfo }
            position3D（**同上是视图局部像素**）· kind · targetedEntity · pressed（悬停/按下流）
  → 本项目的适配层 SpatialTapSource（SDK 类型 → 领域类型）
      └─ content.convertPosition(p, ViewCoordinateSpace.Local, localSpatialCoordinateSpace)
           ⇒ 米、原点在视图中心（**唯一合法的换算**，见 C4）
  → SpatialClickRouter（优先级路由，第一个 contains 的面认领）
  → SpatialSurface.consume(pointM)（纯 Kotlin，JVM 可测）
```

### 1.1 三条实测约束

| # | 约束 | 证据 |
| --- | --- | --- |
| C1 | 同一个 `Modifier.pointerInput(context)` 块里只能放**一个**空间手势检测器，放两个会互相吞事件 | 见 KB `06-api-surface.md` §5 |
| C2 | 实体可见性 ≠ 可命中：`isEnabled=false` 与 `visible=false` 都要同步，否则会点到看不见的面 | `MediaBarEntity` 的 `setSurfaceInteractive` |
| C3 | `Offset3D.isValid()` 是**方法**，未命中时 `position` 是垃圾值，必须先判有效再投影 | `SpatialTapSource` |
| C4 | `position` / `position3D` 是 **`ViewCoordinateSpace.Local`（虚拟像素）**，**不是**米。必须先 `content.convertPosition(p, ViewCoordinateSpace.Local, content.localSpatialCoordinateSpace)` 换成米再判几何 | 2026-12-07 真机：像素 `(1246,-1730,-397)` → 米 `(-0.01,0.98,-0.41)`，与按钮中心 `(-0.02,0.96,-0.43)` 相差 2 cm；换算前 6 次点击全部 `未命中`（`输入路由=6次 认领=0次`） |

### 1.2 输入种类

| `InteractionKind` | 本项目 `ClickKind` | 含义 |
| --- | --- | --- |
| `GazePinch` | `GAZE_PINCH` | 眼追瞄准 + 拇指食指捏合（PICO OS 6 默认） |
| `DirectPinch` | `DIRECT_PINCH` | 直接伸手捏合，不用眼追 |
| `Poke` | `POKE` | 手指戳，带接触深度 |
| `RayBasedPinch` | `RAY_PINCH` | 手柄射线 + 扳机 |
| `Pointer` | `POINTER` | 鼠标 / 触摸（模拟器与 2D 回退） |

**业务代码不许判断"是哪种输入才有用"**：四种都必须能触发同一个动作。
只有在需要区分反馈形态时才看 `kind`（例：Poke 的按下反馈更短）。

---

## 2. 四件套（缺一不可）

| 件 | 落点 | 判据 | 谁负责 |
| --- | --- | --- | --- |
| **几何** | `contains(pointM)` | 点在面内（含厚度容差），返回布尔 | `SpatialSurface` 实现 |
| **组件** | `attachInteractableSurface(label)` | 实体上有 `CollisionComponent` + `InteractableComponent` | `platform/InteractableSurface.kt` |
| **视觉** | 悬停 / 按下 / 命中态 | 琥珀环 + 心点（`PointerCursorStyle`）或按钮底色变化 | 各自的 rig |
| **路由** | `SpatialClickRouter.register(this)` | 一个面只有一个 owner，不被穿透 | `interaction/SpatialClickRouter.kt` |

### 2.1 最小接入模板

```kotlin
// 1) 显隐变化时同步（每次）：true 挂 / false 撤，**不要**在建实体时就挂上
entity.setSurfaceInteractive(visible, "hud.toggle.chip")

// 2) 实现面
class HudToggleChipRig(...) : SpatialSurface {
    override val surfaceId: String = "hud.toggle.chip"
    override fun contains(pointM: Vec3): Boolean =
        projectOnSurface(centerM = lastCenterM, toEye = lastToEye, upAxis = Vec3.UP,
            widthM = lastWidthM, heightM = lastHeightM, pointM = pointM) != null
    override fun consume(pointM: Vec3): Boolean { /* 真正执行动作，返回是否已处理 */ }
}

// 3) 组合根注册（一行）
clickRouter.register(chipRig)

// 4) SpatialView 上挂输入源（两个 modifier，各自一个 pointerInput 块）
SpatialView(modifier = Modifier
    .spatialHoverInput(context) { p, kind, pressed -> rig.hoverAt(p, kind, pressed) }
    .spatialTapInput(context) { click -> clickRouter.route(click) })
```

**为什么不在建实体时挂**（2026-12-07 模拟器实测踩到）：
新建的按钮 / 弹窗**第一帧是隐藏的**（贴图还在算）。先挂组件再撤，会打两条日志；
更要紧的是"先挂"这一步只要有人后来删掉"撤"的那一行，**看不见的面板就会一直留在命中表里**，
表现为"看着画面中央点一下，却被一块看不见的东西拿走"。
正确写法：建时**不挂**，只由 `setSurfaceInteractive(visible)` 一处决定挂 / 撤。

`setSurfaceInteractive` 的同步**不能放在 `if (visible != value)` 的早退之后**：
新建时 `visible` 字段已经是 `false`，第一次 `setVisible(false)` 会早退，
撤销永远不会执行 —— 所以要单独记一个 `surfaceInteractive: Boolean?`。

### 2.2 不许做的事

- ❌ 在 `consume` 里调 `Thread.sleep` / 阻塞 IO（回调里三不做，见 `modular-decoupling.mdc`）
- ❌ 自己写平台手势检测器（必须走 `SpatialTapSource`，否则会出现两个 `pointerInput` 互相吞）
- ❌ 判断 `kind == GAZE_PINCH` 才执行（真机可能给 `DirectPinch`，模拟器给 `Pointer`）
- ❌ 让业务类直接 `import com.pico.spatial.*`（适配层之外禁止）
- ❌ 只挂组件不画悬停反馈（用户看不出这块能点，等于没接）

### 2.3 悬停 / 瞄准的指向链路（自建射线，2026-12-07 补）

平台只给"点了哪块面"（`SpatialTapValue`），**不开放"现在看着哪块面"**。
所以高亮、展开、行选中这一类**连续**反馈只能由本项目自己算射线，顺序固定：

| 顺位 | 来源 | 适配层 | 缺数据时 |
| --- | --- | --- | --- |
| 1 | 右手柄射线 | `hud/adapter/ControllerRaySource` | 往下 |
| 2 | **眼球注视射线** | `tablet/EyeRaySource` | 往下 |
| 3 | 头显朝向 | `tablet/HmdPoseSource` | 这就是兜底 |

- 眼球射线读 `EyeTrackingProvider.latestData.eyePose`（**眼球** 6DoF，不是头部），
  方向取局部 `−Z` 旋转到世界（与手柄同一约定）。只动眼不转头时**只有它能跟上**。
- 需要运行时权限 `com.picovr.permission.EYE_TRACKING`（清单里声明只是第一步）。
  没授权 / 设备不给数据时 `currentRay()` 返回 `null`，自动退到头朝向，
  **不阻塞帧、不改画面状态**（退化形态就是 2026-12-07 之前的"头往哪看 = 指向哪"）。
- 舱内（`PortholeEditorHost`）、地表（`SurfaceStage`）、沉浸播放（`MediaImmersivePage`）
  三处都是同一条三级顺序，新增可点面**不要**自己再写一套。

**这条链路的唯一职责是"看起来指向哪"**：悬停高亮、面板展开、行预览。
平台**不开放注视 hover 细节**（隐私，官方原文见 KB 06 §4.4），所以这一层只能我们自算；
但反过来，**它不得用于判定"玩家点了哪一行 / 哪一块"** —— 判定一律用平台派发的
`SpatialTapValue`（`targetEntity` 优先，`position` 换算成米后仅作兜底）。见 §2.4.3。

### 2.4 交互源：以**眼手协同**为唯一开放源（2026-12-08 用户定；**代码已实施**，2026-12-08 22:5x 审计更正）

> **口径修正（2026-12-08 第二稿，以此为准）**：用户原话是「当前仅开放手势操作源」，
> 但按官方资料，PICO OS 6 / Space Pro 上**默认且应开放的是「眼手协同（Gaze-Pinch）」**，
> 不是"只有手"。眼负责"选哪个"，食指拇指捏合负责"确认"，两者是同一次交互的两个环节，
> 拆开就不再是平台默认模式。**上一稿把"只开 `HAND`"写成结论是错的，已作废。**

#### 2.4.1 官方事实（先读这段，再谈我们的实现）

来源：[KB 06 §1 / §3 / §4.4 / §4.5 / §4.7](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md)、
官方语料 `spatial-design_input-and-interaction_motion-based-interaction.md` 与
`..._switch-interaction-modes.md`（本地：
`docs/pico-cli-corpus/pico-sdk/6.1/agent-vault/spatial/documentation/`）。

| # | 官方事实 | 原文 / 依据 | 对我们的约束 |
| --- | --- | --- | --- |
| F1 | Space Pro 的**默认交互模式是眼手交互** | 官方 overview：「The default eye-hand interaction in the system enables users to quickly select targets through gaze and pinch operations」；规格页"眼手交互、头手交互、Direct Touch（默认模式：眼手交互）" | 我们不设计"只用手的模式"当作产品主路径 |
| F2 | 眼手协同的流程 = **注视选目标 → 食指拇指捏合确认 → 保持捏合并移动 = 拖动**；双手可旋转 / 缩放 | 官方 motion-based-interaction「use gaze to navigate and identify the target object, then pinch with the index finger and thumb to trigger an interaction… After pinching, moving your hand allows you to drag the object. Two-handed gestures can also be used to rotate, scale」 | 点击 / 选择 / 拖动这些"平台已有语义"的动作，**用平台的，不自己重写** |
| F3 | 应用按**事件来源类型**过滤，不按 "有没有设备" 猜：`.gazePinch` / `.directPinch` / `.poke` | 同上（三条标签原文）＋ `InteractionKind` 六值（KB 06 §3） | 每个接收点写清"我接受哪些 kind"，见 §2.4.3 |
| F4 | **OS 6 会自动切换模式**（手靠近物体：眼手 → 直接手势；接上手柄 / 鼠标：切对应模式） | 官方 switch-interaction-modes「PICO OS 6 automatically switches between interaction modes… when the user's hand approaches an interactive object, the primary interaction mode will switch from eye-hand interaction (gaze and pinch) to direct gesture interaction」 | **不许写死"玩家一定用哪种"**；我们的"源开关"是**限制**某些源，不是替玩家选模式 |
| F5 | 平台**不开放注视 hover 细节**（隐私），只给标准 Spatial UI 组件的默认 Hover Effect | 官方 motion-based-interaction「To protect user privacy, we currently do not provide specific information about hover events triggered by the user's gaze point」 | 自绘悬停高亮是我们自己的近似（§2.3），**不得**用它反推"玩家点了哪里" |
| F6 | **捏合的激活范围不由 collider 决定**；要"手指真的碰到才算"必须用 hand tracking + 自建碰撞 | 官方原文与推导见 [KB 06 §4.7](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md) | 抓握体积 → 自建（[`grab-interaction.md`](grab-interaction.md) §2.1）；按钮点击 → 平台 pinch |
| F7 | 系统手势优先级最高；看自己掌心 → Home，应用内容应暂停或静止 | 官方 system-gestures（KB 06 §4.3） | 不要设计"看掌心 + 捏合"的自定义动作 |

#### 2.4.2 我们的四类交互，各自归谁算

| 交互 | 谁判 | 输入 | 我们的角色 |
| --- | --- | --- | --- |
| **点击 / 选择按钮、标签页、行** | **平台**（`detectSpatialTapGesture` → `SpatialTapValue`） | 眼手协同 `GazePinch`（主）/ 近场 `DirectPinch`、`Poke` | 只做"换算 + 路由"，见 §2.4.3 |
| **悬停高亮 / 展开 / 行预览** | **我们**（平台不给 hover 细节，F5） | 自建射线（§2.3 的三级顺序） | 必须是**纯反馈**，不产生状态变更 |
| **抓握（即时 / 自锁定）** | **我们**（官方指定路径，F6） | 手部追踪 26 关节 + 握拳去抖 | 判据 = 模型外扩 1 cm 壳（`grab-interaction.md` §2.1） |
| **滑动（剑指上下滑显隐 HUD）** | **我们** | 手部关节（自定姿态） | 平台没有"剑指"语义，只能自判 |

> 一句话：**"点哪块"交给平台，"够不够得到"和"什么姿态"由我们自己算。**
> 两者都不许跨界 —— 平台落点不能被我们自算的射线覆盖，自建抓握也不能指望平台 pinch。

#### 2.4.3 落点唯一：怎么用 `SpatialTapValue`

| 层 | 规定 |
| --- | --- |
| **命中实体** | 以平台给的 `targetedEntity` / `targetEntity` 为准（平台用的是真正的眼追射线） |
| **精细位置** | `position` 是**视图局部像素**，必须 `convertPosition(..., ViewCoordinateSpace.Local, localSpatialCoordinateSpace)` 换米后才可用（[KB 06 §4.6](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md)、[BUG-0300](../bugs/BUG-0300-spatial-tap-view-pixel-unit.md)） |
| **同一实体内部的子区域**（如 hud-4 的每一行） | **优先拆成独立实体**（每行一个小四边形 / 子实体，各自挂 `CollisionComponent` + `InteractableComponent`），让 `targetEntity` 直接区分到行；只有在"一个实体必须承载多个子区域"时才用 `uv → 行` 反算，并把误差算在我们的账上（[BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md)） |
| **kind 过滤** | 每个面写清接受哪些 kind：按钮接受 `GAZE_PINCH` / `DIRECT_PINCH` / `POKE`；**不接受** `RAY_BASED_PINCH`（无手柄）、`POINTER`（鼠标）、`UNKNOWN` |
| **禁止** | 用自算射线结果去改"这次点击落在哪一行"；用 `position` 未经换算当米用 |

#### 2.4.4 源开关（保留，但含义变了）

| 项 | 规定 |
| --- | --- |
| 枚举 | `GAZE_PINCH`（眼手协同，**当前唯一开放**）/ `DIRECT_PINCH` + `POKE`（近场补充，随眼手一起）/ `RAY_BASED_PINCH`（手柄，**关**）/ `POINTER`（鼠标，**关**）/ `HEAD_GAZE`（我们自建的头朝向兜底，**仅用于悬停反馈，不参与判定**） |
| 单点 | 开关只在 `interaction/InputSourceSwitch` 一处，编译期常量 + 调试覆盖；消费方问"哪些 kind 允许"，不判断设备存在与否 |
| 为什么还要开关 | 不是为了"选模式"（那是系统的事，F4），而是为了让"我们自建的几种替代路径"能各自关掉做排查：真机眼手不准时，先确认"我们没在偷偷用头朝向 / 手柄位姿判命中" |
| 退化 | 眼追或手部追踪授权失败时，**不自动换源**：点击类退化为"看得到但点不动 + 明确提示"，抓握类退化为"抓不动 + 读数说明原因"。不许悄悄切到头朝向判定 |

#### 2.4.5 这一条为什么和 BUG-0307 是同一件事

真机上"眼追极差、点按钮靠碰运气"的三条实测（[BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) §8.1）
在官方口径下都能翻译成"用错了源"：

| 现象 | 官方口径下的说法 |
| --- | --- |
| `EYE-RAY: 眼球 起点=(0,0,0) 方向=(0,0,-1)` | 这是我们**自建**的悬停射线，首帧单位位姿没拒用 ⇒ 悬停反馈乱跳（与平台点击无关） |
| `hud pointer=auto` 时手柄排第一 | 违反 F4：模式由系统决定，我们不该让手柄位姿去顶掉眼追 |
| 平台 `uv` 反算出的行与看着的行差一行 | 拆行成独立实体可绕过 `uv` 反算；不拆时误差全在我们这边（§2.4.3） |

#### 2.4.6 自建注入的点击：寿命按**帧**，不按墙钟

除平台派发的点击外，我们还有一条**自建注入**通道（舱内手势捏合 → `ControllerRaySource.injectClick`，
用于我们自己判出来的 `DIRECT_PINCH`）。它的寿命口径如下，与真实扳机**分开**：

| 项 | 规定 |
| --- | --- |
| 自建注入 | 注入时记下**帧序号**；**同一帧内必收**（哪怕这一帧耗时 1 s 以上），**跨帧必弃** |
| 帧首 | `beginFrame()` 推进帧序号，并作废上一帧注入、没人认领的点击（防幽灵点击） |
| 真实扳机 | 异步回调，保留 0.25 s 墙钟有效期（`TRIGGER_CLICK_MAX_AGE_SECONDS`） |
| 判定唯一 | 只有 `triggerClickLifetime(...)` 一处裁决，**禁止**在消费点另写年龄闸 |
| 归因 | 每个消费者申报认领标签；没认领的点击必须落到一个丢弃原因上（无目标 / 面板外 / 源开关拒绝 / 过期） |

依据与实测：[BUG-0326](../bugs/BUG-0326-gesture-clicks-expire-in-heavy-frames.md)
（注入在帧首、消费在帧末，重帧时同帧点击被判超龄 ⇒ 手势"一开始好用、场景一重就失灵"）；
计数表与响应率口径见 [`hand-eye-interaction-lessons.md`](hand-eye-interaction-lessons.md)。

### 2.5 调试与数据口径（指针，不在这里重复正文）

眼手协同的**采集铁律、六项指标（M1–M6）、已证失败形态、经验条目（E1–E9）与每轮实验记录**
统一放在 [`hand-eye-interaction-lessons.md`](hand-eye-interaction-lessons.md)。

本节只固定三条与设计有关的结论，细节不再另写：

1. 自算射线的起点应与 HUD 实际使用的眼位同源（当前**未实施**，先取证再改）。
2. 眼追方向需要滤波，并在帧间夹角过大时退回头朝向（当前**未实施**）。
3. 落点判定永不读取悬停行；悬停锁存只能兜底"点空"，不能把"点错行"改成"点对行"（§2.4.3 已有）。

> 下一轮的施工清单与完成门槛见
> [`tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md`](../requirements/tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md)。

---

## 3. 准入闸（自动卡住，不靠自觉）

`app/src/test/java/com/spacetraveler/architecture/SpatialInputRulesTest.kt` 每次单测都会跑：

| 规则 | 判据 |
| --- | --- |
| **R1** 已迁移的面必须挂组件 | `MIGRATED` 条目的目录里必须出现 `attachInteractableSurface(` 或 `setSurfaceInteractive(` |
| **R2** 已迁移的面必须在目录里注册路由 | 必须出现 `SpatialClickRouter` 或 `clickRouter` |
| **R3** 欠账必须可 grep | `PENDING` 条目的目录必须有 `TODO(交互标准)` 标记 |
| **R4** 欠账有上限 | `PENDING` 条目数 ≤ `InteractiveSurfaceCatalog.PENDING_MAX`（当前 1） |
| **R5** 平台面板不许自己接 | `SYSTEM_PANEL` 条目的文件里不得出现上面两个入口 |
| **R6**（2026-12-08 起，待实现）每个可交互面 / 可抓物体登记**唯一交互源** | 条目必须声明 `source ∈ {GAZE_PINCH, DIRECT_PINCH, POKE, RAY_BASED_PINCH, POINTER, HEAD_GAZE}` 与"判定方 = 平台 / 自建"；同一类交互出现两套判定 = 判红（§2.4） |

**新增一块可点面时的动作**：往 `InteractiveSurfaceCatalog.entries` 加一行。
不加 = 没登记 = 评审看不见 = 下一个人会重新踩"点不到"的坑。

**降低欠账时的动作**：改 `MIGRATED` + 把 `PENDING_MAX` 减一（数字是往回走的棘轮，
不许为了让测试过而调大）。

---

## 4. 现状清单（2026-12-07）

| surfaceId | 位置 | 状态 |
| --- | --- | --- |
| `media.immersive.bar` | 沉浸播放浮动控制条（7 按钮 + 进度条） | ✅ MIGRATED |
| `egress.prompt` | 出舱 / 回舱确认弹窗（舱内 + 地表两处） | ✅ MIGRATED（2026-12-07） |
| `hud.toggle.chip` | 隐藏 / 显示 HUD 按钮（舱内 + 地表两处） | ✅ MIGRATED（2026-12-07） |
| `hud.deck.panel` | 四屏 HUD 面板 | ⏳ PENDING（最后一块欠账，`PENDING_MAX = 1`） |
| `tablet.settings` | 设置平板 | 平台托管 |
| `cockpit.console` | 中央仪表台中间屏 | 平台托管 |

---

## 5. 调试通道

模拟器没有真实手部关节时，用调试指令伪造平台点：

```
media tap <u>              # u ∈ [0,1]，模拟一次平台点击落在控制条横向比例处
media tap 0.055            # 播放/暂停

spatial status             # 登记了哪些可点面 / 路由次数 / 认领次数
spatial tap <x> <y> <z>    # 把一次平台点击注入到 Stage 坐标的某一点（米）
spatial hover <x> <y> <z>  # 同上，只喂悬停高亮
```

两条指令走的都是**和平台事件同一条路**（构造 `SpatialClick(source = DEBUG)` → 路由器 → 面），
不是旁路调用，所以它们验证的正是真机上会发生的那一段。

### 5.1 怎么拿到该点哪里

面自己会打印几何（`hud chip status` 里有 `中心=(x, y, z) 尺寸=…`）。
没有读数时按面的摆位算：HUD 面都在 `眼睛 + 前向 × 距离`。

`egress.prompt` / `board.prompt` 的面板参数（`EgressPrompt`）：
中心距眼 0.90 m、宽 0.56 m、高 0.28 m；按钮带 `v ∈ [0.60, 0.90]`，
左右以 `u = 0.50` 分开。所以**确认按钮中心 ≈ 中心 + 右 0.14 m − 上 0.07 m**。

### 5.2 截图取证的一个坑（2026-12-07 实测）

空间层**不会因为内容变化就重新合成**：HUD 收起 / 展开后立刻 `screencap`，
拿到的仍是变化前那一帧（两帧逐像素差 0.000，方差一模一样）。
**判据**：内容变了但截图没变 → 先 `walk 0.05`（或任何改变眼位的指令）逼一次重绘，再截。

所以"状态读数对了、截图没变"不能直接判成"没画出来"，
反过来"截图没变"也不能当成"状态没变"的证据 —— 状态一律以读数 / 日志为准。

---

## 6. 验收口径

| 判据 | 档位 |
| --- | --- |
| JVM：投影 / 路由 / 调试探针 / 准入闸单测（`SpatialInputHubTest`、`DebugCommandSpatialProbeParseTest`、`SpatialInputRulesTest`） | 模拟器已验证（JVM） |
| 模拟器：`hud.toggle.chip` —— `spatial tap` 落在按钮中心 → `面=hud.toggle.chip 处理=true` → `切换次数` +1 且 HUD 四屏真的收起 / 展开 | 模拟器已验证（2026-12-07） |
| 模拟器：`egress.prompt` —— 站上舱盖（`land` → `landing start` → `walk 0.75`）后 `spatial hover` 命中、`spatial tap` 打出 `平台点击 uv=(0.75,0.75) → CONFIRM`，随后真的切到地表 Stage | 模拟器已验证（2026-12-07） |
| 模拟器：隐藏的面不抢点（未站上舱盖时同一落点 `未命中任何面`） | 模拟器已验证（2026-12-07） |
| 模拟器：`media.immersive.bar` —— `media tap` 触发每个按钮 | 模拟器已验证（2026-12-07，见 `2026-12-07-media-immersive-floating-bar-and-browser-ux.md`） |
| 模拟器：`board.prompt`（地表回舱）—— 尚未站进登船光束，弹窗未进入可见态 | 未验证 |
| 真机：眼追瞄准 + 捏合，四种 `InteractionKind` 至少各覆盖一次 | 未验证（待开发人员批准上真机） |
| 真机：**眼球注视射线**（`EyeRaySource`）—— 只动眼球不转头，`hud.toggle.chip` / `egress.prompt` 的高亮跟着眼球走；日志出现 `EYE-RAY: 眼球 起点=… 方向=…` | 未验证（需真机 + 授权 `EYE_TRACKING`） |
