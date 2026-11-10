# Spatial SDK（Kotlin）关键 API 地形图

- 核实时间：2026-10-31
- 版本：BOM **6.1.9**（与 Spatial Plugin 6.1.1 配套）
- 依据：`E:\SpaceTraveler` 实际 import 与调用 + 本地 aar 反查
- 档位：标 `已用` 的是项目里真跑过的；标 `待复核` 的只确认存在，签名/行为未验证

> 这不是 API 大全，是**容易找错、容易用错**的那部分。
> 精确签名以 IDE 跳转为准；本文用来避免「以为没有」或「以为有」。

---

## 1. 包结构（真实 import 路径）

```
com.pico.spatial.core.container.SpatialViewContent      ← 空间内容的坐标/转换入口
com.pico.spatial.core.ecs
    Entity / ModelEntity / TransformComponent
    CollisionComponent / InteractableComponent
    PortalComponent / PortalWorldComponent
    ViewCoordinateSpace / BoundingBox
com.pico.spatial.core.ecs.resource
    MeshResource / MeshModel / ShapeResource
    UnlitMaterial / PhysicallyBasedMaterial / Material / PhysicsMaterialResource
    TextureResource / BlendingMode / MaterialCullingMode
    PrimitiveSphereTopology / SphereOption
com.pico.spatial.core.math
    Vector3 / Quat / Color4
com.pico.spatial.sense
    mesh.MeshTrackingManager / mesh.MeshAnchor
    plane.PlaneTrackingManager / plane.PlaneAnchor / plane.PlaneOrientation
    base.SemanticLabelType
com.pico.spatial.tracking.controller.ControllerTrackingProvider
com.pico.spatial.ui
    design.*                    （PicoTheme / Button / Slider / Text）
    foundation.content.SpatialView
    foundation.gesture.*        （detectSpatialPointerEvent / detectSpatialDragGesture / TargetEntity）
    foundation.dsl.*            （Stage / Immersion / DefaultWindowContainer / SpatialAppScope / launch）
    platform.containers.*       （LocalSpatialNavigator / StageStyle）
    platform.LocalStageImmersionManager
    platform.ability.UpperLimbRenderMode
    platform.stub.SpatialLaunchActivity
```

**注意**：`sense` 是**独立顶层包**（`com.pico.spatial.sense.*`），不在 `core` 下。
找「空间感知」时不要在 `core` 里翻。

---

## 2. 容器与沉浸度

| 能力 | 入口 | 状态 |
| --- | --- | --- |
| 声明窗口容器 | `DefaultWindowContainer { }` | 已用 |
| 声明 Stage | `Stage(style = StageStyle..., immersion = Immersion(...)) { }` | 已用 |
| 容器导航 | `LocalSpatialNavigator.current` | 已用 |
| 读沉浸度 | `LocalStageImmersionManager.current`（`currentImmersionLevel` / `addImmersionListener`） | 已用（**只读**） |

### 2.1 三个已知限制

| 限制 | 表现 | 应对 |
| --- | --- | --- |
| `StageImmersionManagerImpl` 在元数据里是 `internal` | 应用层直接调不到；`LocalStageImmersionManager` **也只提供读**（`currentImmersionLevel` / `addImmersionListener`），**没有写入口** | 只能由用户在平台滑块里拖；应用侧不要设计"代码设沉浸度" |
| `openStage` **没有 immersion 参数** | 一次 open 定不住沉浸度；`bundle` 只是透传元数据 | 只能在**声明 Stage 时**给 `Immersion(default, min, max)` 初值与区间；运行期改不了 |
| `Stage` 与 `WindowContainer` 可共存 | 一个默认容器 + 一个 Stage | 多窗口/多容器是评分要求，见赛事文档 |

### 2.2 收纳 / 恢复容器：无参重载只作用于**当前**容器

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| `SpatialNavigator.minimizeWindowContainer()` / `restoreWindowContainer()` / `closeWindowContainer()`（**无参**）作用于 `DefaultSpatialNavigator.currentContainerId`，也就是**调用方所在的那个容器** | 反编译 `com.pico.spatial.ui.platform.containers.DefaultSpatialNavigator`：无参重载直接 `SpatialContainerManager.minimizeWindowContainerById(currentContainerId)`；两参重载走 `minimizeWindowContainer(name, className)` | 模拟器已验证（2026-11-03） |
| 在 **Stage 的组合里**调无参 `minimizeWindowContainer()` 收回的是 Stage 自己，不会收起默认窗口容器；返回 `true` 也**不代表**默认面板被收起 | SpaceTraveler 项目实测：`panel hide` 初版用无参重载，返回 `已收起`，画面（`screencap` 中心区均值 134.8）毫无变化 | 模拟器已验证（2026-11-03） |
| 要收某个具名窗口容器，必须走两参重载 `minimizeWindowContainer(name, className = null)`；名字是容器名（日志里的 `name=` / `default container name ...`） | 同上；改用具名重载后同一指令使画面中心区均值 134.8 → 54.8，前后差分包围盒 1253×672 px（正是那块 2D 面板） | 模拟器已验证（2026-11-03） |
| 默认容器名没有公开 getter：`SpatialContainerManager.defaultContainerName` 是**公开静态字段**，但 Kotlin 侧的访问器是 `internal` | `javap` 输出：`public static java.lang.String defaultContainerName;` + `getDefaultContainerName$spatialsdk_core_core()` | 模拟器已验证（2026-11-03，debug 包不做 R8，反射可读；release 包未验证） |

---

## 3. 坐标：像素 → 米

`SpatialView` 内的指针坐标是**像素**，舞台是**米**。转换入口：

```kotlin
val space = content.localSpatialCoordinateSpace
val meters = content.convertPosition(
    Vector3(pxX, pxY, pxZ),        // 视图局部像素坐标
    ViewCoordinateSpace.Local,     // 源坐标系
    space,                         // 目标：空间坐标系（米）
)
```

要点：

- `z` 是**深度像素**，不是距离米；别直接当距离用。
- 拖拽时要保留**按下时的那一帧**作为基准，累加位移再转一次，而不是每帧转增量
  （否则误差累积，物体漂移）。
- 转换结果是**Stage 坐标**（原点在玩家脚下、Y 向上、−Z 向前）。

---

## 4. 指针与手势（模拟器里必踩的坑）

| API | 给什么 | 模拟器里 |
| --- | --- | --- |
| `detectSpatialPointerEvent` | `SpatialPointerInfo`：`position3D` / `kind` / `targetedEntity` / 按下抬起标志 | `kind=Unknown`、`z=0`、`targetedEntity=null` |
| `detectSpatialDragGesture` | `SpatialDragValue`：拖拽量（像素）、`interactionKind`、`targetEntity`、设备位姿 | **永不触发**（见下） |

### 4.1 `InteractionKind` 的取值

```
Unknown / DirectPinch / Poke / GazePinch / RayBasedPinch / Pointer
```

- `RayBasedPinch` 需要**手柄射线** → 模拟器给不了位姿 → 拿不到。
- `Pointer` 是「像鼠标指针」的那类；模拟器鼠标给的是 `Unknown`。

### 4.2 为什么拖拽手势需要 `targetEntity`

`detectSpatialDragGesture` 只有在**平台先完成一次带 3D 命中的选择**时才会给出非空
`targetEntity`；而空间拖拽的语义是「抓住这个实体」。所以：

```
有碰撞体 + 可交互组件  ≠  能被抓住
能被抓住  =  平台射线/捏合命中 → targetEntity 非空
```

模拟器既没有手柄射线，鼠标又只给 2D 触摸 → `targetEntity` 恒为 `null`
→ 回调不触发。**这是平台能力缺失，不是组件没配对。**

### 4.3 正确的解耦写法（绕开模拟器限制）

把「输入」和「命中」拆成两层：

```kotlin
// 输入层：真机用平台射线，模拟器用调试代码伪造。产出统一为一条射线。
data class PickRay(val originMeters: Vector3, val directionNormalized: Vector3)

// 命中层：只吃 PickRay，不关心它从哪来
fun pickEntity(scene: Scene, ray: PickRay): Entity?
```

这样模拟器里可以用固定射线断言命中/拖拽算法，真机换成手柄射线，两边跑同一份逻辑。
**这是本库推荐的标准做法**，也写进了架构规则。

---

## 5. 空间感知（`com.pico.spatial.sense`）

| 管理器 | 用途 | 关键点 |
| --- | --- | --- |
| `MeshTrackingManager` | 空间网格 | 数据是 `MeshAnchor` 列表，**逐顶点语义**，顶点为锚点局部坐标 |
| `PlaneTrackingManager` | 平面检测 | `PlaneAnchor` + `PlaneOrientation`，带 `SemanticLabelType` |

### 5.1 共用套路（两个都一样）

```kotlin
val manager = MeshTrackingManager()          // 或 PlaneTrackingManager()
manager.start()
// ❌ 立刻取：稳定返回 0
// ✅ 轮询到非空：实测 1–8 s，上限自己定（15 s 足够）
```

| 坑 | 说明 |
| --- | --- |
| 立刻取是 0 | 不是「不支持」，是还没到 |
| 不持久 | 进程退出即失效，想留住自己存 |
| 约 5 m 半径 | 只加载头显附近 |
| 启动/停止要成对 | 拿到数据后可以 `stop()` 省开销 |

详细数据结构见 [04-scene-and-sense.md](04-scene-and-sense.md) §3.2。

---

## 6. 追踪（`com.pico.spatial.tracking.controller`）

| 成员 | 说明 |
| --- | --- |
| `supportState` | 进 Full Space 后短暂 `SUPPORTED`，其余时间 `DEVICE_NOT_SUPPORTED` / `PENDING` |
| `start()` / `stop()` | 成对调用 |
| `latestData` | `ControllerTrackingData { left, right, timestamp }`，`left/right` 是 `ControllerPose { position, rotation }` |
| `dataFlow` | 位姿流（逐帧） |
| `addControllerActionListener` / `remove...` | 按键动作（A/B/X/Y、扳机、握持、摇杆） |

**模拟器实测**：`left` / `right` 恒为 `null`（见 [05](05-observed-limits.md) C15）。
**Full Space 前提**：Shared Space 下这个 provider 不 work。

> 按键侧：模拟器的 `controller_settings.ini` 里有方向键（`LC_Up/Down/Left/Right` 等）的键位映射，
> 但 SDK 的动作回调里观察到的是 A/B/X/Y、扳机、握持、摇杆。**方向键是否有独立字段未确认**
> （`待复核`）。需要方向输入时优先用 `thumbstick`，不要假设有 dpad。

### 6.1 头显位姿（`com.pico.spatial.tracking.hmd`）—— 公开可用

| 成员 | 说明 |
| --- | --- |
| `HMDTrackingProvider()` | 直接构造，无参 |
| `supportState` / `start()` / `stop()` | 与手柄同一套 `DataProvider` 契约；Stage（Full Space）里 `SUPPORTED` |
| `latestData` | `HMDTrackingData { hmdPose: HMDPose, timestamp }`；**首帧之前是 `null`** |
| `HMDPose.position` / `rotation` | `Vector3`（米）+ `Quat(x, y, z, w)`，局部 −Z 是头显正前方 |
| `dataFlow` | 位姿流 |

**模拟器实测（2026-11-01）**：启动与状态都正常；**`start()` 之后的第一次读取** `position` 是
`(0,0,0)` 占位，**约 1 s 后**同一会话给出真实眼高 `(0.00, 1.65, 0.00)`；
`rotation` 有值但基本静止（`forward ≈ (0, −0.12, −0.99)`，拖动宿主鼠标不改）。
见 [05](05-observed-limits.md) C34。
**结论**：可以读；**零值必须当"还没数据"**，拿到真实值后再摆一次；
模拟器里"当前视角"恒定 ≈ −Z，可以用它摆正前方的物体，但**不能**用它验证"转头后跟随"。

---

### 6.2 眼动追踪（`com.pico.spatial.tracking.eye`）—— API 存在，数据未核实

| 成员 | 说明 |
| --- | --- |
| `EyeTrackingProvider()` | 6.1.9 的 `spatial-tracking` AAR 里**确实存在**（`javap` 核对），与手势/头显同一套 `DataProvider` 契约 |
| `latestData` | `EyeTrackingData { eyePose: EyePose, timestamp }` |
| `EyePose.position` / `rotation` | **只有一个合成眼位**，没有左右眼分开的字段、没有开合度、没有注视有效标志 |

**档位**：API 存在 = `jar 反查已验证`；**设备是否给数据 = `未核实`**（模拟器没有眼动摄像头；
文档只列过 Neo3 Pro Eye / 4 Pro / 4 Enterprise 支持，Space Pro 未核实）。

**影响**：①「注视点渲染」不能指望 Spatial SDK 提供可变着色率 / 分辨率控制 —— 该 AAR 里
`Foveat` / `Lod` / `Occlus` 全 0 命中，FFR 只在 Unity XR SDK 有文档；
②应用侧能做的是**按注视方向做内容分级**（挂不挂层、烘不烘几何、更新多快），不是像素级降采样；
③拿不到逐眼数据，锥/分级只能用一个合成方向。

---

## 7. 资源与材质

| 类 | 用途 | 注意 |
| --- | --- | --- |
| `MeshResource` | 程序化网格 | 可以完全在代码里造，**不依赖 `.bundle`** |
| `MeshModel` | 网格数据载体 | |
| `ShapeResource` | 基础几何（盒/球等） | |
| `TextureResource` | 贴图 | `TextureResource.create(Bitmap)` 可用；避免 ≥4096 宽 |
| `UnlitMaterial` | 无光照材质 | 模拟器里最稳，颜色可精确断言 |
| `PhysicallyBasedMaterial` | PBR | 无光源场景下可能全黑，需自发光兜底 |
| `BlendingMode` / `MaterialCullingMode` | 混合 / 剔除 | 做星空的加法混合要设 |

### 7.1 性能红线（模拟器上踩过的）

- 单张 4096×2048 贴图就会把模拟器逼到 OOM。
- 星空点云用 `PrimitiveSphereTopology` + 单 Draw 优于逐个实体。
- 无光源 Stage 里 PBR 的反照率**不会自己变亮**，需要环境光/IBL 或自发光兜底。

### 7.1.1 `MeshResource.createBox(size, cornerRadius)` 的第一参数是**半尺寸**

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| `createBox(Vector3, Float)` 的 `size` 是**半尺寸**（half extent），实际盒体 = `2 × size` | 项目标定：同一位置放一块平板屏幕（`AttachmentPanel` 640×520 dp = 51.2×41.6 cm，平台日志实测）+ 背板 `createBox(Vector3(0.524, 0.428, 0.012))`，截图里背板 560 px 宽、屏幕 260 px 宽（比例 2.15）；把入参改成一半 `Vector3(0.262, 0.214, 0.006)` 后，背板 270 px、屏幕 266 px（比例 1.015，与 52.4/51.2 = 1.023 吻合） | 模拟器已验证（2026-10-31） |
| 这个坑的表现是「屏幕只占背板的一小块」：屏占比 20% 而非 95%，很容易被误判成"面板渲染得比声称的尺寸小" | 同上；改前必须靠反推才知道是哪一边错了 | 模拟器已验证 |

- 标定方法（可复用）：把背板材质换成纯色 `UnlitMaterial`（品红）+ 面板内容换成纯色（青绿），
  一次截图里同时量出两个颜色掩膜的包围盒，比值就是真实尺寸比，不依赖推测的 FOV。
- `ShapeResource.createBox(Vector3)`（碰撞盒）**未单独标定**，别默认它和 `MeshResource` 同一约定。

### 7.1.2 一份 `MeshResource` 可以被多个 `ModelEntity` 共用 —— 模拟器已验证（2026-11-06）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| `ModelEntity(mesh = 同一份 MeshResource, material = 各自一份)` 建多个实体**不抛异常、渲染正常** | 项目里 `orbitRingMesh` / `escapeRingMesh` / `coverMesh` / 星点·晕圈·深空三份网格早已共用；2026-11-06 把 6 扇舷窗的 10 m 星空球也改成共用一份：6 扇窗全出图，单窗建球耗时由 445–973 ms 降到 0–36 ms | 模拟器已验证 |
| 共用网格的 `close()` 由**创建者**做一次，实体不能各自关 | 同上；本项目的所有权约定：共享网格由 `PortholeSpace.dispose()` 统一关，实体只挂引用 | 模拟器已验证（渲染正常；未做"关早了会怎样"的破坏性试验） |
| 材质**不能**这样共用（不透明度、混合、贴图都是材质级状态） | `coverMesh` 共用而材质每窗一份（不透明度逐窗设置）；`panelColor` 是世界级状态的同类结论见 §7.2 | 模拟器已验证 |

**用法**：先把几何参数（半径 / 拓扑 / 顶点数）固定下来再共用；参数会变时不要共用，
改用 `replaceWithMeshModel` 原地替换（见 `bodyImpostorMesh` 的注释）。

### 7.2 `PortalComponent`（窗内渲染另一个场景）—— 模拟器已验证

一个 Portal = 一扇窗：窗面由**这个实体自己的 mesh 决定**，窗内渲染 `PortalWorldComponent` 那个世界。

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| 窗面可以是**非凸（凹）自定义 mesh**，不必凸、不必矩形 | 项目探针：正六边形对照 + L 形（右上角挖 0.4×0.4）同时跑，截图掩膜 L 那块凸包占比 0.917、右上角占用 0.00，六边形那块 1.000 / 四角留空 | 模拟器已验证 |
| `MeshModel(positions, indices, normals)` + `MeshResource.createWithMeshModel(model, BoundingBox(center, halfExtent), name)` 可以直接当 Portal 窗面 | 同上，面板正常出图 | 模拟器已验证 |
| 同一个 `PortalComponent` 实例**只能挂一个实体** | 第二次 `components.set` 抛 `IllegalArgumentException: ... already been attached to Entity` | 模拟器已验证 |
| `panelColor` / `backgroundMode` 是实验 API | 编译需 `@OptIn(ExperimentalSpatialApi::class)`；getter 内部调 `ExperimentalApiFeature.ensureEnabled()` | 模拟器已验证 |
| 纯色窗内背景可用 `backgroundMode = SOLID_COLOR` + `panelColor` | 洋红窗面稳定出图，可直接做像素判定 | 模拟器已验证 |
| **一个世界可以被多个 Portal 引用** | 两个独立 `PortalComponent` 用**同一个** `PortalWorldComponent` 实体构造、各挂一块窗面：都不抛异常，两块同时出图（尺寸 0.26/0.16 m、高度 1.55/1.28 m 的两块，截图里是两个大小明显不同的方块） | 模拟器已验证（2026-11-06，SpaceTraveler `PORTAL-SHARE-PROBE`） |
| `panelColor` / `backgroundMode` 是**世界级**状态，不是窗面级 | 两块共用同一世界的窗面分别设洋红与青绿，最终**两块同色**（后设的覆盖先设的）。两个独立世界会各留各的颜色 | 模拟器已验证（同上） |
| `SOLID_COLOR` 会**盖住世界里的实体** | 同一世界内放白标记方块，`SOLID_COLOR` 窗面里看不到它；改成默认背景才可能看到 | 模拟器已验证（同上） |
| 窗面网格允许**互不相连的多块（多岛）** | 一块 mesh 里两个 0.16 m 方块、净距 0.14 m，挂同一个 Portal：两块都出图、**中间缝隙不出图**（不是按外接矩形铺满） | 模拟器已验证（2026-11-06） |
| 关 Portal（`component.enable = false`）对 GPU 成本的影响 | `porthole force back` 关掉全部 6 扇窗的 Portal 前后，宿主 GPU 利用率 37.1 / 41.1 / 41.8 / 38.7（%）交替测量，**差值淹没在噪声里**；runtime 进程 CPU 32–84% 抖动同样无区分度 | **未验证**（模拟器无法定档，只能真机） |

**用法上的两个坑**：

1. **窗面被默认窗口容器挡住**：`DefaultWindowContainer` 那张 2D 面板就悬在玩家正前方约 1.5 m，
   放在那个位置的自定义窗面（洋红像素数 = 0）会被整块遮住，误判成「Portal 没渲染」。
   要在场景里验证自定义窗面，把探针挪到 ±0.5 m 以外或更近（z ≈ -1.1）。
2. 判形状别靠肉眼：用 `SOLID_COLOR` 纯色窗面 + 截图掩膜算「凸包占比 / 四角占用」，
   对透视投影不敏感（投影把凸集映成凸集）。

---

### 7.3 `AttachmentPanel`（把 Compose 画进 3D 场景）—— 模拟器已验证

`SpatialView(attachments = { AttachmentPanel(id, size, alignment) { ... } })` 能把一段 Compose
画进 3D 场景。但**只有按下面这个顺序写才画得出来**，三条都踩过坑。

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| Compose 内容**确实能画进 3D 场景** | 项目探针：720×480 dp 青绿面板，截图颜色掩膜命中 3020 采样点（同帧 Portal 探针也在，排除整体没渲染） | 模拟器已验证 |
| 面板实体必须 `modelEntity.addChild(panelEntity)`，再把 `modelEntity` 交给 `content.addEntity(...)` | 直接 `content.addEntity(panelEntity)`：面板窗口建了（`isViewAttachment` 窗口存在、容器 `visible=true`），画面一片空白 | 模拟器已验证 |
| `attachments` 作用域**每次重组都会重跑**，平台按 id 覆盖旧面板 | 加「只登记一次」的保护后，面板窗口 1 s 后被 `destroy` 且不再重建，同样空白 | 模拟器已验证 |
| 面板实体上**没有** `AttachmentPanelComponent` | 实测 `components` 始终只有 `TransformComponent`；即便面板正常显示 | 模拟器已验证 |
| `SpatialApp` 初始化日志会打 `Spatial App attachment V2 enabled: false`（读 `AttachmentPanelComponent.isV2Enabled()`） | 本机（OS 0.11.24）为 false，但面板照常出图 → **不是排查方向** | 模拟器已验证 |
| `AttachmentPanelBuilder.AttachmentPanel(id: Any, size: IntSize? = null, alignment: AttachmentPanelComponent.Alignment = UNSPECIFIED, content: @Composable () -> Unit)`；`SpatialViewAttachments.entity(id)` 取实体 | 官方文档 6.1.9 + 本地 `classes.jar` 签名一致 | 官方文档 + 反查 |

**可直接抄的最小结构**：

```kotlin
SpatialView(
    attachments = { AttachmentPanel("tablet", IntSize(720, 480)) { TabletUi() } },
    initial = { content, attachments ->
        val panel = attachments.entity("tablet") ?: return@SpatialView
        val host = ModelEntity(mesh = tabletBodyMesh, material = bodyMaterial) // 必须是能渲染的模型
        host.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 1.4f, -1.2f))
        host.addChild(panel)
        content.addEntity(host)
    },
)
```

**别做的**：

- ❌ 加「attachment 只登记一次」的 flag（面板会被销毁且不重建）
- ❌ 用「实体上有没有 `AttachmentPanelComponent`」判断是否挂上
- ❌ 把面板放在正前方 z≈−1.2 m、x≈0：会被 `DefaultWindowContainer` 的 2D 面板挡住（同 §7.2 的坑）
- ❌ 在**登记时**把可变状态的值当参数传进面板（`AttachmentPanel(...) { Ui(host.state) }` 才对，
  `registerPanel(host.state)` 传值会**永远停留在登记那次的值**：实测面板一直显示「扫描中」，
  日志里没有第二次组合；改成在内容 lambda 内部读 `host.state` 后，状态就绪时立刻重组合）
  —— `模拟器已验证`（2026-10-31，设置平板）

---

### 7.4 `MeshResource` 重建开销 —— 模拟器已验证（数量级结论）

程序化网格在编辑期要频繁改顶点（例如拖动控制点）。**不要每次 `createWithMeshModel` 新建**。

测量条件：项目实测，模拟器 6.1.9，几何为两个图元并集 + 7 cm 外扩边框带（63–75 个三角形），
每种做法各 40 次；时间在 `initial` 的挂起函数里测，含 `yield()` / `delay(16)`。

| 做法 | 几何计算 均值/最大 | 资源操作 均值/最大 | native 堆增量 | 档位 |
| --- | --- | --- | --- | --- |
| `createWithMeshModel` 新建，不关旧的 | 1.83 / 3.20 ms | **510.79 / 1004.28 ms** | +135 KB | 模拟器已验证 |
| 新建 + 旧实例 `close()` | 1.19 / 1.99 ms | **471.66 / 979.00 ms** | −522 KB | 模拟器已验证 |
| `replaceWithMeshModel(model, boundingBox)` 原地换 | 0.81 / 1.85 ms | **2.74 / 12.25 ms** | +3 KB | 模拟器已验证 |

结论（都按"事实 → 影响"写）：

1. **`createWithMeshModel` 约 0.5 s/次，最坏 1 s。** 任何"每帧重建网格"的写法必然卡死主线程，
   不是"有点卡"的量级差别。→ 一个网格对象只建一次，之后一律原地替换。
2. **`close()` 释放有效，但不省时间**（与不关旧的同级）。→ 不要指望靠释放解决卡顿；
   只有在确实要丢弃网格（销毁舷窗）时才 `close()`。
3. **`replaceWithMeshModel` 比新建快约 180 倍**，且**顶点数变化也能替换**：同一实例在
   63 ↔ 75 三角形之间反复换了 40 次，全部返回 true、没有异常。
4. 2.74 ms 均值在一帧 16 ms 预算内 → 编辑期可以按帧节流实时更新，不需要"占位符 + 低频重建"降级。

未验证：真机绝对耗时。模拟器是 x86 + houdini 混合环境，**绝对数字不能当真机性能预算**；
可用的只有「原地替换比新建快两个数量级」这个相对结论。

#### 7.4.1 补充（2026-11-02）：**`replace` 随顶点数近似线性**，2.74 ms 不能外推

上面第 3、4 条只覆盖 63–75 个三角形（约 100–225 顶点）。用 625 / 5,329 / 37,249 顶点各测一遍之后，
线性关系很明显（`create` 每档 3 次，`replace` 每档 20 次，间隔 `delay(16)`，同时带顶点色）：

| 顶点 / 三角形 | `create` 均值 / 最大 | `replace` 均值 / 最大 |
| --- | --- | --- |
| 625 / 1,152 | 659 / 992 ms | **9.29 / 12.11 ms** |
| 5,329 / 10,368 | 818 / 997 ms | **66.23 / 78.15 ms** |
| 37,249 / 73,728 | 1,037 / 1,095 ms | **433.13 / 464.05 ms** |
| 8 个 × 5,329 连建 | **总 7,920 ms**（avg 989 / max 1,015） | — |

结论：

1. **`replace` ≈ 11.5 ms / 1000 顶点**（这三点拟合）。一帧 16.7 ms 里留一半给上传 → **每帧 ≤ 700 顶点**。
   「原地替换便宜」只在**几十个三角形**的量级成立；程序化地形（万级顶点）**必须拆小**。
2. **`create` 的成本主要不是顶点数**：顶点涨 60 倍，耗时只涨 1.6 倍（659 → 1,037 ms）。
   → 要省的是**网格对象数**，所以"预建固定数量的槽位、之后只 `replace`"是对的形状。
3. 8 个 5,329 顶点网格连建要 **7.9 s**，任何"抵达那一帧才建"的设计都起不来。

档位：`模拟器已验证`（相对关系）／`未验证`（真机绝对值）。

---

## 8. 待复核（别当成已知）

| # | 项 | 为什么要复核 |
| --- | --- | --- |
| 1 | `Scene.rayCast(origin, direction, maxDistance, mode, ...)` 的参数表 | 本地 aar 里见过 `CollisionCastHitMode {NEAREST, ALL}` 与 `CollisionCastHitResults`，但项目尚未使用，落地前用 IDE 跳转核对 |
| 2 | `CollisionCastHit` 的字段（距离 / 实体 / 点 / 法线） | 同上；命中逻辑依赖它 |
| 3 | 空间锚点管理器的持久化 API | 只确认「有锚点概念」，未确认读写接口 |
| 4 | `SpatialPointerInfo.getInputDevicePose()` 在模拟器是否恒为空 | 与 C15 相关，但没单独测 |

---

## 9. 读官方文档的正确入口

- 全部 Spatial 文档的 Markdown 原文索引：
  <https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt>
  里面每一条都是 `.../xxx.md`，可以直接抓，比翻 HTML 快且能搜。
- 手柄追踪：`spatial-sdk_追踪_手柄追踪.md`
- 空间手势：`spatial-sdk_交互_空间手势.md`
- 3D 物体基础交互：`spatial-sdk_交互_3d-物体的基础交互.md`
- 空间网格：`spatial-sdk_环境感知（混合现实）_空间网格.md`
