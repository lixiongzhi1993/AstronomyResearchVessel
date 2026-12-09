# 交互与手势：PICO OS 6 / PICO Space Pro

- 建立时间：**2026-12-03**
- 来源：
  - 官方 agent-vault 6.1 `spatial` 语料：`documentation/spatial-sdk_interaction_spatial-gesture.md`、
    `documentation/spatial-sdk_tracking_hand-tracking.md`、
    `documentation/spatial-design_input-and-interaction_*.md`
  - 官方在线文档与 API 参考（6.3.4）：`developer.picoxr.com` / `developer-cn.picoxr.com`
  - PICO Space Pro 产品页与规格页（2026-12-02 发布）
  - **本机核实**：解包项目依赖 `com.pico.spatial.ui:foundation:6.2.8` 的 `classes.jar` 类表
- 档位总说明：除标 **`本机核实`** 的（AAR 类表 / 本项目清单）之外，本文一律为
  **`官方文档（未实测）`**。**真机运行效果一律 `未验证`**，不要把本文当"已验过"。

> 与 [`../pico-emulator/03-input-modes.md`](../pico-emulator/03-input-modes.md)、
> [`../pico-emulator/06-api-surface.md`](../pico-emulator/06-api-surface.md) §4 的分工：
> 那两篇讲**模拟器实际给什么**（`模拟器已验证`），本文讲**平台设计了哪些手势、接口叫什么**。
> 冲突时以模拟器实测为准，并在 [`../CHANGELOG.md`](../CHANGELOG.md) 记一行。

---

## 1. 事实：Space Pro 上有哪些交互方式

官方规格页的交互控制一栏写的是：**眼手交互、头手交互、Direct Touch 等（默认模式：眼手交互）**；
手柄（2 支 6DoF）为**选配**，包装清单里不含手柄。硬件侧：6 个单色鱼眼摄像头负责手部与 6DoF 定位，
4 个红外眼动摄像头（每眼 2 个），另有 dToF 深度与彩色透视。

PICO OS 6 实际提供的交互模式：

| 模式 | 操作 | 距离 | 备注 |
| --- | --- | --- | --- |
| **眼手协同（Gaze-Pinch）** | 眼睛注视目标 → 食指拇指捏合 | 远/近均可 | 系统默认；选目标靠视线，不需要伸手 |
| **直接手势 · Pinch** | 手靠近物体后捏合，保持捏合并移动 | 近场（一臂内） | 适合抓取/拖动 |
| **直接手势 · Poke** | 食指指尖戳/点；也可在平面内滑动 | 近场 | 适合按钮与页面滚动，不适合空间拖拽 |
| **手部射线（Hand Ray）** | 手掌朝向发出射线，捏合确认 | 远场 | 适合远距离面板 |
| **手柄射线 / 手柄直接交互** | 扳机 = 捏合；手柄前端 = Poke | 远/近 | 手柄选配，不能当唯一路径 |
| 键鼠 / 外设 | 鼠标指针、键盘 | 桌面场景 | OS 6 支持 |

**自动切换**：OS 6 会按用户设置、外设状态与实时意图自动切换模式。手靠近交互物时从眼手切到直接手势；
接上手柄/鼠标时切到对应模式。**应用不应假设只有一种输入**。

> `未核实`：规格页的"头手交互"与"Direct Touch"在 SDK 的 `InteractionKind` 里没有独立枚举，
> 开发上应分别按"注视/头部 + 捏合"与 `Poke` 处理。这个映射没有官方原文逐条对齐。

---

## 2. 事实：SDK 提供的空间手势接口

`本机核实`（2026-12-03，解包 `foundation-6.2.8.aar`）：以下检测器类均存在
（`SpatialTapGestureDetectorKt` / `SpatialDragGestureDetectorKt` / `SpatialRotateGestureDetectorKt` /
`SpatialScaleGestureDetectorKt` / `SpatialTransformGestureDetectorKt` / `SpatialPointerEventDetectorKt`）。
**类存在 ≠ 真机已跑通**，运行效果仍为 `未验证`。

| 手势 | 接口 | 触发动作（官方原话） | 回调类型 / 关键字段 |
| --- | --- | --- | --- |
| 点击 | `detectSpatialTapGesture()` | 单手食指与拇指**迅速捏合再略微张开** | `SpatialTapValue`：`position`、`interactionKind`、`targetEntity` |
| 拖拽 | `detectSpatialDragGesture()` | 单手捏住物体上一点并在空间移动 | `SpatialDragValue`：`dragAmount`（3D，**像素**）、`inputDevicePose`、`interactionKind`、`targetEntity` |
| 旋转 | `detectSpatialRotateGesture()` | 双手捏住两点并同时顺/逆时针旋转 | `SpatialRotateValue`：`rotation`（增量）、`left/rightInteractionKind`、`centroid` |
| 缩放 | `detectSpatialScaleGesture()` | 双手捏住两点，靠近或拉开 | `SpatialScaleValue`：`scaleValue`（增量）、双手 kind、`centroid` |
| 变换 | `detectSpatialTransformGesture()` | 双手同时平移+旋转+缩放；**单手只返回平移增量** | `SpatialTransformValue`：`dragAmount`、`scaleValue`、`rotation`、双手 kind |
| 自定义 | `detectSpatialPointerEvent()` | 按下/移动/抬起的原始指针流 | `SpatialPointerInfo`：`position3D`、`pressed`、`kind`、`targetedEntity` |

补充事实：

1. **旋转 / 缩放 / 变换是 PICO OS 6 新增能力**，官方要求双手捏合；`Transform` 单手时只有平移。
2. `detectSpatialPointerEvent()` 可以自己组合手势（官方示例用途：空间旋转、缩放），
   但**不提供** `InteractionKind` 之外的语义识别。
3. 所有 `detectSpatial*` 都是 `PointerInputScope` 的扩展，挂在 `SpatialView` /
   `Modifier.pointerInput` 上，同一套代码覆盖眼动、手势、手柄与鼠标。
4. `SpatialModelView` 会自动给模型实体补 `InteractableComponent` + `CollisionComponent`；
   普通 `SpatialView` 里的实体**不会**，必须手工加。

---

## 3. 事实：`InteractionKind` 只有六种

```text
Unknown / DirectPinch / Poke / GazePinch / RayBasedPinch / Pointer
```

| 值 | 含义 | 对应输入 |
| --- | --- | --- |
| `DirectPinch` | 直接捏合 | 手在近场捏合 |
| `Poke` | 指尖戳 | 食指指尖触碰 |
| `GazePinch` | 注视 + 捏合 | 眼手协同 |
| `RayBasedPinch` | 射线捏合 | **手柄**射线 + 扳机 |
| `Pointer` | 指针 | 鼠标等指针设备 |
| `Unknown` | 未识别 | 模拟器鼠标 2D 触摸实测就是它（见 KB 06 §4.1） |

- 单手回调带一个 `interactionKind`；双手回调带 `leftInteractionKind` / `rightInteractionKind`。
- 官方用法示例：同一个 `detectSpatialDragGesture()` 里，`DirectPinch`/`GazePinch` 做平移，
  `Poke` 做轴向旋转 —— 用 kind 分流，不要为每种输入各写一套检测器。
- **没有**"握拳 / 张开手掌 / 竖拇指 / OK"这类命名手势的枚举。要做只能读手部关节自己识别（见 §5）。

---

## 4. 事实：使用前提与冲突约束

### 4.1 让 3D 物体可交互的两个条件

| 条件 | 组件 | 说明 |
| --- | --- | --- |
| 有物理边界 | `CollisionComponent` | 包围盒便宜、网格精确但更贵 |
| 允许交互 | `InteractableComponent` | 缺它就只有碰撞、不会响应手势/射线 |

两者缺一，手势回调里的 `targetEntity` 就是 `null`；而 `detectSpatialDragGesture` 的拖拽语义
依赖平台先完成一次**带 3D 命中**的选择。

### 4.2 一个 `pointerInput` 只能放一个空间手势

多个 `detectSpatial*` 放在同一个 `pointerInput` 里会共享同一事件流并互相消费，
表现为"只有一个手势生效"。正确做法：每个手势一个独立的 `Modifier.pointerInput`。

### 4.3 系统手势优先级更高，必须避让

- **看自己的掌心** → 唤出 Home 图标 → 食指拇指捏合 → 触发系统功能。
- 唤出 Home 后，**捏合持续时长**会进入两种不同状态（官方未给具体时长阈值，`未核实`）。
- 系统手势激活时，应用内容应**暂停或静止**，保证用户返回时体验连续。
- 因此不要设计"看掌心 + 捏合"的自定义动作；长按类手势要有明确的进度反馈。

### 4.4 注视 Hover 的具体信息不开放

官方明确：为保护隐私，**不向应用提供用户注视点触发的 hover 细节**，只提供默认 Hover 效果
（Spatial UI 组件自带）。远程交互"我现在指着谁"只能靠 `targetEntity` 或自绘高亮。

### 4.5 自动切换 = 不要写死输入

用户可以在系统设置里改默认交互方式；OS 6 还会按外设与意图自动切换。
应用应尽量同时支持多种输入，用 `InteractionKind` 做**过滤**（例如某操作只接受
`DirectPinch`，或屏蔽 `Poke`），而不是假设"用户一定有手柄/一定用眼手"。

### 4.6 落点量纲：`position` 是**视图局部像素**，不是米（`真机已验证`，2026-12-07）

**事实**：`SpatialTapValue.position` 与 `SpatialPointerInfo.position3D` 都在
**`ViewCoordinateSpace.Local`** 里 —— 虚拟像素、原点在视图左上角、`y` 向下。
官方原文（`api-reference/com.pico.spatial.ui.foundation.gesture.md`）：
*"The position in pixels where a spatial tap happens. And the position 3d value is under view
local coordinate."*

**证据**（真机 `PB3110MGLB140225B`，瞄准一块 30×8.4 cm、中心在 `(-0.02, 0.96, -0.43)` m 的按钮）：

```
SpatialTapValue.position = (1246.0, -1730.0, -396.92)          // 像素
content.convertPosition(…, ViewCoordinateSpace.Local,
                        content.localSpatialCoordinateSpace) = (-0.01, 0.98, -0.41)  // 米
```

换算点与按钮中心相差约 2 cm。**未换算时**同一批点击全部 `未命中`
（`输入路由=6次 认领=0次`），但 `targetEntity` 一直非空 —— 即**平台命中是对的，是应用把像素当米了**。

**档位**：像素口径 `官方文档`；换算后落点与实体摆位吻合、点击生效 `真机已验证`。

**影响**：

1. 任何把 `position` / `position3D` 当米用的代码都是缺陷（该面永远点不中，而日志看起来"只是偏了"）。
2. 换算只能走 `SpatialViewContent.convertPosition(p, ViewCoordinateSpace.Local, localSpatialCoordinateSpace)`
   —— 像素与米的比例取决于视图在空间中的实际尺寸 / 朝向，**不能自己设一个 px/m 常数**。
3. `ViewCoordinateSpace.Local` 与 `SpatialCoordinateSpace` 在 6.2.8 位于 `com.pico.spatial.core.ecs`
   （6.1 语料里写作 `com.pico.spatial.core.coordinate`，`javap` 实测已搬包）。
4. 日志里的量纲后缀必须与真实单位一致：本次正是因为把像素拼成 `…m`，才把"差三个数量级"读成"位置偏了"。

**未验证**：`detectSpatialPointerEvent`（悬停流）在真机本轮 **0 事件**，原因未查；
`position` 的 `z` 分量精确语义（像素深度 vs 视图深度）未单独标定。

### 4.7 捏合的**激活范围不由 collider 决定**（官方原文，2026-12-08 补）

官方 `spatial-design_input-and-interaction_motion-based-interaction.md`（6.1 语料，
本地路径 `docs/pico-cli-corpus/pico-sdk/6.1/agent-vault/spatial/documentation/`）原文：

> "**Pinch** is primarily designed to provide a natural near-field selection and dragging experience.
> Its **activation range does not necessarily strictly correspond to the size of the collider**
> configured for the object by the developer. The system may evaluate the target object based on a
> combination of hand posture, gesture recognition results, and the near-field interaction detection
> range. Therefore, Pinch is better suited for scenarios where users can naturally select and
> manipulate an object by simply bringing their hand close to it.
>
> For applications that require **strict physical contact detection** — for example, when an action
> should be triggered only after a finger makes contact with a specific collider — it is recommended
> to use **hand tracking** and configure colliders for the hand or fingertips, with **collision
> detection and interaction logic implemented by the application**."

**事实**：

1. 平台 `DirectPinch` / `GazePinch` 的"够到"由**系统**按手姿态 + 手势识别 + 近场检测范围综合判定，
   **不**读开发者给物体配的 `CollisionComponent` 尺寸。
2. 要"手指真的碰到这个体积才算"的严格接触判据，官方指定路径是**手部追踪 + 应用自己做碰撞**。

**影响（对本项目）**：

- 本项目"握拳 + 模型外扩 1 cm 壳"的抓握判据**属于官方指定的第二种情形**，因此它必然是
  **自建**的（手部关节 + 自己的壳相交），不能指望平台 pinch 帮忙判定"够到了没有"。
- 反过来说，平台 pinch（`GazePinch` / `DirectPinch`）的语义是"选中 + 拖动"，适合 HUD 按钮、
  面板点击；用它来做"抓握体积"会得到**不可调的**激活半径。
- 这也解释了为什么"平台说点击命中了某实体"与"我们的手球判定没够到"可以同时成立 ——
  两者本就不是同一套判据。

**档位**：官方文档原文（非实测）。派生结论（本项目抓握必须自建）为**推断**，与既有实测
（`PORTHOLE-GRAB` / `TABLET-GRAB` 只在自建壳相交时才命中）一致。

---

## 5. 事实：手部追踪原始数据（自研手势的唯一入口）

| 数据 | 类型 | 内容 |
| --- | --- | --- |
| 26 个关节 | `HandPose.handJoints` / `HandJoint` | 每关节 `position`（米）+ `rotation`（四元数）+ `index`；含 PALM / WRIST / 五指各节与指尖 |
| 捏合 | `HandPinch` | `pinchValue`（0–1，捏合程度）、`pinchPose`（捏合点位置 + 朝向）、`isReady` |
| 指向 | `HandAim` | `aimPose`（射线起点 + 朝向）、`aimValue`（触发程度）、`isReady` |

两个硬前提（官方中文文档原文）：

1. **应用必须处于 Full Space**，手部数据才能读取。
2. **必须动态申请 `com.picovr.permission.HAND_TRACKING`**（运行时权限）。

其它：

- `HandTrackingData(left, right, timestamp)` 这个构造函数**不会**带 pinch/aim，
  后两者默认 `null`；系统只在识别到对应手势时才给。使用前必须查 `isReady`。
- 平台只给关节与捏合/指向，**握拳、掌心朝上、比数字等姿态要应用自己从关节算**。
  推荐写成"吃 26 个关节 → 输出姿态枚举"的**纯函数**，以便 JVM 单测。

---

## 6. 模拟器与真机的边界（不要混）

| 项 | 模拟器 | 真机 |
| --- | --- | --- |
| 眼手模式 | 可用，但手没有深度、不能前后伸 | 可用 |
| 手柄位姿 | **恒为 `null`**（KB 03 §2.2） | 可用 |
| `targetEntity` | **恒为 `null`**（鼠标只给 2D 触摸） | 有 3D 命中才非空 |
| Drag / Rotate / Scale / Transform 回调 | **不触发**（KB 06 §4.2） | 可触发（`未验证`） |
| 手部关节 | 眼手模式 + 实验室开关后有，近场"初步支持" | 可用 |

**结论**：任何"捏合抓住 / 双手旋转 / 手部射线命中"的功能，模拟器里**验不了端到端**；
只能验纯函数（命中、姿态识别、增量映射），画面与手感必须上真机。判据见 KB 03 §5。

---

## 7. 对本项目的结论（SpaceTraveler）

1. **SDK 面已够用**：本项目 BOM `6.2.8` 的 `foundation` AAR 里，六个检测器类全部存在
   （`本机核实`）。语料是 6.1，但 6.1 文档描述的手势接口在 6.2.8 里都能找到；
   `rot / scale / transform` 三个 OS 6 手势也在。
2. **当前只用了 PointerEvent 做诊断**：`UniverseStage.kt` 里 `detectSpatialPointerEvent()`
   只打前几条日志并返回 `false`（不吞事件）。HUD、驾驶台、平板面板目前都是 Compose 2D 拖动，
   **尚未接** `detectSpatialTapGesture` / `detectSpatialDragGesture`。
3. **清单缺手部追踪权限**：`app/src/main/AndroidManifest.xml` 目前只有
   `SPATIAL_DATA`，**没有** `com.picovr.permission.HAND_TRACKING`。接原始手部数据前必须补，
   并在进入 Stage 后动态申请（与 C85 的冷启/重装坑一起看）。
4. **建议接入顺序**（按"模拟器能验多少"排）：
   1. 纯函数先行：把"捏合强度 → 抓取/松手""26 关节 → 姿态""拖拽增量 → 轴值"写成可单测的纯函数；
   2. `detectSpatialTapGesture` + `GazePinch`：替换 HUD/面板里"点一下"的入口，真机验收；
   3. `detectSpatialDragGesture` + `DirectPinch`：驾驶台/望远镜等需要连续拖动的控件；
   4. 原始手部追踪（需权限）：只在确实需要"手势姿态"时接，先做探针日志；
   5. 双手 `Rotate/Scale/Transform`：最后做，且只在有明确双手精调需求时。
5. **不要写死输入方式**：项目默认 Stage 是全空间，用户可能用手、手柄或鼠标；
   业务按 `InteractionKind` 过滤，调试通道继续保留可注入的射线入口（解耦规则）。
6. **口径**：写文档/需求时用"眼手协同（Gaze-Pinch）""直接捏合（DirectPinch）""Poke"
   "手部射线"，不要自造"隔空手势""手势模式"等词（见 `docs/glossary.md`）。

---

## 8. 未核实（不要写成结论）

| 项 | 现状 |
| --- | --- |
| Space Pro 真机上六个手势接口的实际识别率 / 延迟 | `未验证`（本文只有官方文档 + AAR 类表） |
| "头手交互"与 `InteractionKind` 的对应关系 | 官方规格页有词，SDK 没有独立枚举 |
| "Direct Touch"是否等同 `Poke` | 推断，无官方原文逐条对齐 |
| 系统手势"两种状态"的具体捏合时长阈值 | 官方只说按持续时长分两态，未给数值 |
| 手部姿态识别（握拳等）的阈值与稳定性 | 需自己实测调参 |
| 6.2 官方语料 | 未拉取；本文的官方描述来自 6.1 语料 + 在线 6.3.4 文档 |

---

## 9. 来源链接

- 空间手势（SDK）：<https://developer.picoxr.com/zh/document/spatial-sdk/spatial-gesture/>
- 3D 物体基础交互：<https://developer.picoxr.com/zh/document/spatial-sdk/basic-interactions-among-3d-entities/>
- 手部追踪：<https://developer.picoxr.com/zh/document/spatial-sdk/hand-tracking/>
- 交互概览：<https://developer.picoxr.com/zh/document/spatial-design/input-and-interaction/>
- 体感交互（眼手 / 直接手势 / 手部射线）：<https://developer.picoxr.com/zh/document/spatial-design/motion-based-interaction/>
- 系统手势：<https://developer.picoxr.com/zh/document/spatial-design/system-commands/system-gestures/>
- `InteractionKind` API：<https://developer-cn.picoxr.com/spatial-api/6.3.4/spatialui/foundation/com.pico.spatial.ui.foundation.gesture.data/-interaction-kind/index.html>
- Space Pro 规格：<https://www.picoxr.com/cn/products/pico-space-pro/specs>
