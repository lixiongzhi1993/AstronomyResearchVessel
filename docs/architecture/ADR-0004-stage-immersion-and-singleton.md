# ADR-0004：Stage 的能力边界与沉浸度策略

- 状态：**已实测（模拟器）+ 已拍板**
- 日期：2026-10-30
- 环境：PICO Spatial SDK **BOM 6.1.9** / Spatial runtime **6.1.0.0-rls.24** / PICO Emulator 6.1.0
- 相关：[ADR-0001](ADR-0001-platform-and-track.md)、[ADR-0003](ADR-0003-space-scale-and-coordinates.md)、
  [`docs/design/README.md`](../design/README.md) 决策 P

## 1. 为什么需要这份 ADR

本项目的核心机制「一间屋子既是家也是飞船」依赖 `Stage` 的 **`immersion`（沉浸度）**：
0 = 看得见真实房间，100 = 真实环境完全屏蔽。

如果沉浸度可以由代码驱动，这个机制就是一条渐变曲线；
如果只能由用户手动拖，机制就得改设计。
**这件事必须先实测，不能靠文档推断**——官方文档里出现了 SDK 6.1.9 中并不存在的 API
（`LocalStageImmersionManager`），说明文档版本比 SDK 新。

## 2. 实测结论

验证方式：在模拟器上跑本项目工程（`com.spacetraveler`），读
`LifeCycle: dispatch container info change` 与 `SpatialPack_SpatialContainer` 日志，
并用 `uiautomator dump` 定位控件、`adb shell input tap` 触发。

### 2.1 已验证成立

| # | 结论 | 证据 |
| --- | --- | --- |
| V1 | **默认 WindowContainer + 非默认 Stage 可以共存** | 日志同时出现 `WindowContainer-SpaceTravelerMainWindow ... hasFocus: true` 与 `Stage-UniverseStage ... hasFocus: true`；Stage 的 `callerContainerId=6`（窗口），`callerPkg=com.spacetraveler` |
| V1b | Stage 打开时窗口被压到背景而非销毁 | `SpatialPack_SpatialContainer: WindowContainer-Default onContainerBackground`，且窗口任务仍在 |
| V1c | 声明的 Stage 属性按预期生效 | `stageStyle=2`（= Progressive）、`immersion=50`、`immersion range[0, 100]`、`upperLimbRenderMode=1`（= Default） |
| V2 | Stage 内可渲染**程序化几何**，不需要 `.bundle` | `MeshResource.createSphere()` + `ModelEntity(mesh, material)` 编译并通过；运行无 `ResourceLoadingException`、无 FATAL |
| V3 | 打开/关闭 Stage 走 `LocalSpatialNavigator`，`openStage` 是 suspend | 编译期与运行期均通过；`uiautomator` 点击后容器 id 从 6 变为 7 |

### 2.2 约束（决定了设计，必须记住）

| # | 约束 | 依据 |
| --- | --- | --- |
| C1 | **一个应用只能有一个默认空间容器** | 官方《声明 Stage》原文 |
| C2 | **一次只能打开一个 Stage**；`closeStage()` 无参 | 官方《打开或关闭 Stage》原文 |
| C3 | **`style` 在 Stage 打开后不可动态修改**，只能每次 `openStage()` 时指定 | 同上 |
| C4 | **`bundle` 只是透传数据**，给内容根节点读，不是容器参数 | 同上 |
| C5 | **`immersion` 只能在声明时给「初值 + 区间」**，运行时由用户在区间内调节 | `StageProperties` 只有 getter；`openStage` 签名无 immersion 参数 |
| C6 | **代码无法设置沉浸度** | `StageImmersionManagerImpl`（含 `updateStageImmersion(int,int,int)`）在 Kotlin 元数据中是 `internal`，app 代码编译不通过：`Cannot access ... it is internal in file` |
| C7 | **不配天空盒 + IBL 时 Stage 会是全黑** | 官方《打开或关闭 Stage》原文；平台也没有 skybox 组件（见 `universe-visuals.md`） |
| C8 | 沉浸度只有读取路径：`StageImmersionManager`（`currentImmersionLevel` / `addImmersionListener`） | 接口可读不可写 |

> C6 是最要紧的一条。它不是「没找对 API」，而是三处都堵住了：
> `openStage` 无该参数、`bundle` 只是透传、`updateStageImmersion` 所在对象是 `internal`。
> 想绕过只能用反射调 `internal`，**不做**——公开参赛作品不能依赖私有 API。

### 2.3 `immersion` 到底是什么（2026-11-05 补，B1）

**定义**：`immersion`（沉浸度）是 **Stage 这个空间容器**的一个 0–100 整数参数，
控制平台合成器**保留多少真实环境（摄像头透视画面）**放进最终画面：

| 取值 | 画面 | 对应感官 |
| --- | --- | --- |
| `0` | 真实房间完全可见，虚拟内容叠在真实画面上 | 相当于「没有沉浸」 |
| 中间值 | 真实画面被**部分压暗 / 淡化**，虚拟内容逐渐占主导 | 房间像"褪色"进背景 |
| `100` | 真实环境**完全屏蔽**，只剩虚拟内容（背景无光 ⇒ 需要自备天空盒 / IBL） | 完全沉浸 |

四条容易搞错的性质：

1. **它不归应用所有，只归平台 UI 所有。** 应用只能在**声明 Stage 时**给
   `Immersion(default, min, max)` 三值，平台据此渲染系统滑块，由**用户**拖动；
   应用侧只有读路径（`currentImmersionLevel` / `addImmersionListener`）。
2. **它和 `StageStyle` 是两件事**：`StageStyle` 决定"容器形态"（Mixed / Progressive / Full），
   `immersion` 只在 `Progressive` 下有意义。实测 `Mixed` 恒为 `immersion = 0`
   （日志里区间仍显示 `[0, 100]`，那只是默认值，不代表可调）。
3. **它不是我们的 UI 透明度**：改它不影响任何应用内实体，改的是平台对**透视视频层**的处理。
   想让"虚拟的东西自己变淡"要走材质 `setOpacity`（§4.4 的自建兜底）。
4. **它不是舒适度 / 眩晕设置**，也不是音量、不是过场动画进度。

**本项目为什么不用它**（§4 的产品结论不变）：

- 舱内 = 真实房间（`StageStyle.Mixed`）就是设计本身，沉浸度在 Mixed 下被忽略；
- 「让房间消失」的正确做法是**换 Stage**（`closeStage()` → `openStage(Full)`），
  不是拖沉浸度 —— 平台本就不允许我们拖；
- 依赖 `internal` 的反射路径违反公开参赛纪律（§4.2 的 Portal 反射是**另一回事**：
  那条有降级、且是唯一通路；沉浸度有官方支持的替代做法，没有理由冒险）。

**结论**：`immersion` 在本项目里退化为一个**已核实的平台能力边界**，不进设计。
**2026-11-05 拍板（终局）：完全不用**——不声明 `immersion`、不单开 `Progressive` 调试 Stage、
不做产品内调节。理由是三者都要额外维护一条平台依赖路径，而收益只是"看到房间被盖住"，
这件事用一次性的 `Full` Stage 试验即可覆盖；临时试验代码验完就删，不进产品。若将来要做
"舱内渐隐进入全虚拟"，方案是「两个 Stage + 过渡动画」，不是沉浸度滑块。

## 3. 决策（本条已定）

### 3.1 启动直接进入空间场景

2026-12-16 开发人员取消原「SpaceTraveler」二维首页。已实施，替代 2026-10-30 由默认窗口再开 Stage 的入口。§2 的共存实测及 §4、§6 中关于旧窗口的操作记录保留为历史依据。

- **共用舱内场景**。[Main.kt](../../app/src/main/java/com/spacetraveler/Main.kt) 在 `DefaultStage` 中调用 `HomePage`。它把 `LaunchScene` 交给 `UniverseStage`，用同一内容空间完成开场和进舱。由此避免跨 Stage 重建和二次定位。独立的 `UniverseStage` 入口负责回舱，跳过开场。鸣谢沿用浏览器的独立窗口。
- **黑底先于透明物绘制**。开发人员截图中，眼位处的半球排序中心让黑色遮罩盖住星系，面板整块矩形的深度还会让房间透出。[LaunchRig](../../app/src/main/java/com/spacetraveler/content/LaunchRig.kt) 将黑底排序原点移到远端，在网格内补偿位移，并让背景跳过深度测试。星系和 HUD 按远近叠加，保留按钮周围的星空。进舱全黑另用近眼遮罩，保留平台沉浸度设置。
- **读档前完成调试重置**。2026-12-17 已实施。[HomePage](../../app/src/main/java/com/spacetraveler/content/HomePage.kt) 在诊断构建与编译期开关同时启用时，先在 IO 线程执行 [LaunchSaveReset](../../app/src/main/java/com/spacetraveler/content/LaunchSaveReset.kt)，再构造会在初始化时读取布局的舱内编辑器。用 `rememberSaveable` 记录本次完成状态，避免重组重复清档。回舱不走该入口。

进舱时，近眼遮罩会挡住仍在更新的进度环。`LaunchRig` 用 `SortAsUIElementComponent` 将黑幕排到进度环后方绘制，保留近眼遮罩的空间位置。

交互时序与验收画面见[核心体验 §0.3](../design/core-experience.md#03-启动与进舱)。

### 3.2 教程与正式座舱的隔离

**决定一，延后装配正式座舱（2026-12-18，已实现）。** [LaunchScene](../../app/src/main/java/com/spacetraveler/content/LaunchScene.kt) 在同一个 Stage 内先运行独立练习，结束或跳过后再创建正式飞行会话。练习复用舷窗、锚点、平板与驾驶组件的资源，平板和仪表台只展示界面。星图在正式座舱内使用时讲解。这样能避免进程中断时留下练习数据，也省去退出时用备份覆盖存档的风险。

**决定二，由项目物体拒绝无关输入（已实现）。** [TutorialInteraction](../../app/src/main/java/com/spacetraveler/tutorial/TutorialInteraction.kt) 默认只允许观看，按当前台词开放对应练习动作。教学控制按钮始终独立接收点击。全程保留系统手眼交互设置，避免异常退出影响后续操作。座舱讲解卡显示期间拦住落在卡片上的手眼点击，收起后撤掉命中区域。卡片出现才把首用标识记入正式存档。具体时序见[新手教程](../design/core-experience.md#从新手教程开始)。

## 4. 决案：**不做沉浸度**（2026-10-30 已拍板）

产品决策原文要点：

> 无沉浸度设置，飞船内部就是真实房间，操作台之类的摆件可以用户自行设置移动位置。
> 内部无需看到飞船模型，后续出舱后才能看到飞船外观，即内外「异空间」的做法。
>
> **2026-11-05 更正**：原文后半句「飞船以操作台正前方为飞船前方方向」**已作废**。
> 船头只由**锚点模型姿态**决定（`A·(−Z)`，见 [ADR-0015](ADR-0015-delta-sky-rotation-split.md)）；
> 操作台是家具，摆在哪都不影响船头。

因此：

| 项 | 定案 |
| --- | --- |
| `StageStyle` | **`Mixed`**（真实环境永远可见）。已实测 `stageStyle=1` 按 `openStage` 入参生效 |
| `immersion` | **不声明**。Mixed 下该参数无意义；C5/C6 的两条限制因此不再影响设计 |
| 舱内内容 | 真实房间里叠加**虚拟摆件**（舷窗、操作台）。不渲染飞船模型 |
| 飞船前方 | **锚点模型姿态**（`A·(−Z)`），不是操作台朝向、也不是世界坐标轴 |
| 内外关系 | **异空间**：舱内与外观不要求空间连续，出舱才见**飞船底部**；飞船尺度与房间尺度互不约束 |

### 4.1 这条决策顺带解掉的坑

C7（没天空盒 + IBL 就全黑）在 `Mixed` 下**内部不再成立**：官方原文说 Mixed 的
「基于图像的环境光照**完全来自真实环境的视频透视**」，所以舱内的虚拟摆件直接被真实房间照亮，
**不需要我们自建天空盒或 IBL**。

仍然需要的场合只剩**全虚拟场景**（降落后的星球地表）：那里没有真实环境可借光，
必须自己解决光照。这条已并入 `universe-visuals.md` 的后续工作。

### 4.2 舷窗能不能纯代码做：**半通**（2026-10-30 更正）

原先据 `javap` 认为「Portal 可以纯代码构造」——**这条被 Kotlin 编译器推翻了**。

| 符号 | `javap`（JVM） | Kotlin 应用层 | 结论 |
| --- | --- | --- | --- |
| `PortalWorldComponent()` | public | **可调用** ✅ | 世界根能建 |
| `PortalComponent(Entity, ...)` | public | **可调用** ✅（其余参数全有默认值） | 窗面能绑世界 |
| `components.set(PortalWorldComponent())` | `add`/`set` 存在 | **可调用** ✅ | 组件能挂上 |
| `PortalMaterial(BlendingMode)` | public | ❌ **`internal`，编译期拦截** | 窗面材质**造不出来** |

实测报错原文：

```
Cannot access 'constructor(blendingMode: BlendingMode = ...): PortalMaterial':
it is internal in 'com/pico/spatial/core/ecs/resource/PortalMaterial'
```

想从 Java 侧绕过也不行：该构造器签名里引用了 SDK 内部模块
`com.pico.spatial.foundation.extensions.spatial.resource.PortalMaterial`，
javac 报「找不到类文件」——那个模块**没随任何 AAR 发出来**
（实测：所有 AAR 里 `com/pico/spatial/foundation/` 包下 **0 个类**），
显式加 `com.pico.spatial.foundation:foundation:6.1.9` 依赖也没用。

**但还有第三道门，而且它是开的：反射。** `internal` 只是**编译期**修饰，
`PortalMaterial` 类的字节码里那个构造器是 `public`。运行时实测通过：

```kotlin
val ctor = Class.forName("com.pico.spatial.core.ecs.resource.PortalMaterial")
    .getConstructor(BlendingMode::class.java)
val material = ctor.newInstance(BlendingMode.OPAQUE) as Material
```

模拟器日志（2026-10-30 20:12）：

```
I SpaceTraveler: PORTAL-PROBE: OK, constructed com.pico.spatial.core.ecs.resource.PortalMaterial
```

**结论修正**：`PortalMaterial` **可以**在应用内构造，实现见 `universe/adapter/PortalMaterialProbe.kt`。
所以「纯代码做真 Portal 舷窗」在**材质这一环**上是通的。剩下的风险只有一条：
Portal 的**成像本身**（要不要 `.bundle`、模拟器支不支持）仍需按 V5 验证。

#### V5 已验：**成像也通**（2026-10-30 20:34 实测，负责人目视确认）

一扇 1.2 × 0.8 m 的舷窗（实体窗框 + `PortalComponent` 窗面 → 共享 `UniverseWorld` 里的星空球）
在模拟器上跑出来，观测结果：

| 检查项 | 结果 |
| --- | --- |
| 窗面显示星空而不是洋红占位色 | ✅ Portal 接管了渲染 |
| 窗框可见、有厚度 | ✅ 实体边框正常 |
| 左右移动头部时星星相对窗框位移 | ✅ **真视差**（不是贴图） |

场景实体链（`dumpsys` 无关注，取 logcat `SpatialPack`）：

```
entity 3: Starfield          (child of UniverseWorld)
entity 4: Porthole_Frame      ← ModelComponent
entity 5: Porthole_Glass      ← ModelComponent + PortalComponent
```

**因此「不依赖 Spatial Editor 的 `.bundle`、纯代码做真 3D 舷窗」成立。**
这是本项目 Portal 路线唯一的硬前提，现在已经解除。

⚠️ 走反射有两条纪律：

1. **失败必须降级、不能崩**：反射路径包 `try/catch(Throwable)`（含 `NoClassDefFoundError`），
   拿不到就退回 `UnlitMaterial` 的发光板，并打日志说明。
2. **SDK 升级要重跑探针**：`internal` 一旦变成 `private`、或类被 R8 改名，反射会失效。
   升级 SDK 后先看有没有 `PORTAL-PROBE: OK`。

**当前采取的验证策略**（V5 实验）：穹顶/舷窗暂时仍是两条并排的探针
（`PortalComponent` + 洋红占位 / `UnlitMaterial` 发光板），因为它们解决的是
「Portal 出不出画面」这个问题。**它们都还不是产品形态** —— 产品形态见
`cockpit-systems.md` §2.1：舷窗是**吸附在真实墙面上**的装置，边框是实体模型，窗面才是 Portal。

### 4.3 遗留约束（与沉浸度无关，仍然生效）

- **一次只能打开一个 Stage**（C2）→ 出舱从「舱内 Mixed Stage」到「地表 Full Stage」
  **必须** `closeStage()` 再 `openStage()`，中间会有一次重载。这条要在出舱过渡动画里吃掉。
- **`Stage` 坐标跨会话不稳定**（技能 §二）→ 玩家自己摆的摆件位置**必须**存到**空间锚点**，
  不能存裸坐标。
- **`style` 不可动态修改**（C3）→ 舱内 Mixed、地表 Full，两者是**两个不同的 Stage**。

### 4.4 沉浸度的写入能力：**只读，不能写**（2026-10-30 复查，更正 §4 的表述）

**产品结论不变**（不做沉浸度）。这一节只为**调试**服务：需要「把房间隐去看外面」的手段。

之前在 §4 里写过「`immersion` 参数只在 Progressive 下有意义，故不声明」——
那种写法太笼统。**逐个 API 查过 `javap` 之后**，能力边界是这样的：

| 能力 | API | 可见性 | 结论 |
| --- | --- | --- | --- |
| 声明区间与初值 | `Stage(immersion = Immersion(default, min, max))`（`dsl.StageKt`） | **public** | ✅ 可用，只能在**声明期**给 |
| 读当前值 | `StageImmersionManager.currentImmersionLevel: IntState`（下称 IMM） | **public** 接口 | ✅ 可读，且是 Compose 响应式的 |
| 读区间 | `IMM.immersionMinLevel` / `immersionMaxLevel` | public | ✅ 可读 |
| 听变化 | `IMM.addImmersionListener` / `StageImmersionListener` | public | ✅ 可用 |
| 拿管理器 | `LocalStageImmersionManager`（`SpatialCompositionLocalsKt`） | public | ✅ 由 `SUIStage` 提供，Stage 内容里必然有 |
| **改当前值** | `StageImmersionManagerImpl.updateStageImmersion(int, int, int)` | **internal** | ❌ **不可调用**，无公开替代 |
| 改容器参数 | `StageKt.setImmersion(SpatialContainerInfo/StageParamsBuilder, Immersion)` | public **但**没有公开的「提交参数更新」入口（`StageParamsUpdater` 是空接口） | ❌ 拿不到 |

**推论（决定了调试工具怎么设计）**：

1. **「沉浸度滑块条」必须是平台 UI** —— 我们既不能画一个能生效的滑块，也不能代用户拖。
   能做的只是**读**当前值并让场景跟着变。平台侧确实按 `immersion range[min, max]` 渲染滑块。
2. **`StageStyle.Mixed` 下沉浸度被忽略**：实测日志里 `stageStyle=1`（Mixed）恒为
   `immersion=0`，区间显示 `[0, 100]`（这是默认值，不代表可调）。要真的渐隐房间
   必须 `openStage(style = StageStyle.Progressive)`。
3. 由于 1+2，**若**要调试"房间被盖住后外面什么样"，历史上评估过两条通道：
   - 平台通道：`Progressive` 入口 + 声明 `Immersion`，由玩家拖系统滑块；
   - 自建兜底：我们自己的滑块调**星空穹顶的不透明度**（`UnlitMaterial.setOpacity` /
     `setBlendingMode` 都是 public，见下），`Mixed` 下也能验证。

   **2026-11-05 拍板：两条都不保留。** 产品不设沉浸度，也不为调试常驻一条平台通道；
   需要一次性观察时用 `Full` Stage 临时试验，验完删代码。下表只是能力记录，不是待办。

**自建兜底的关键 API（都已 public，实测可编译）**：

| 用途 | API |
| --- | --- |
| 运行期改不透明度 | `UnlitMaterial.setOpacity(float)` |
| 运行期改混合模式 | `UnlitMaterial.setBlendingMode(BlendingMode)` |
| 运行期增删实体 | `SpatialViewContent.addEntity` / `removeEntity` |
| 改实体的安全时机 | `SpatialView` 的第 4 个参数（`update(content, attachments)`，suspend，反复调用） |

**两个实现坑**：

- `SpatialView` 的第 **4 个参数（update 回调）实测没有被调用** —— 静态场景不触发它。
  所以场景图增删**不能**依赖这个回调，要从组合侧（`LaunchedEffect`）驱动，
  并且把同步函数写成**幂等 + 可重入**（`initial` 可能晚于 `LaunchedEffect` 执行）。
- `SpatialView` 的**后两个 lambda 参数名没有保留在 Kotlin 元数据里**，
  写 `onUpdate = ...` 会编译失败（`No parameter with name 'onUpdate' found`）。
  只能**按位置**传参。`initial` 这个名字是保留的，可以命名。
- 满不透明时**必须切到 `BlendingMode.OPAQUE`**：贴图透明区会渲染成黑色，
  正好是「黑天 + 星点」，而且没有满屏混合开销；停在 `TRANSPARENT` + `opacity = 1`
  一样要看混合成本（就是 §4.1 那个 76–92 ms 的坑）。

### 4.6 模拟器的「指针 / 手柄射线」：**没有**（2026-10-30 实测）

模拟器里用鼠标操作空间 UI 时，鼠标箭头与"实际点中的位置"错位。想开一根指向光线来对齐，
实测三条路都堵住：

| 检查项 | 实测结果 |
| --- | --- |
| SDK 手柄追踪 `ControllerTrackingProvider` | `supportState=DEVICE_NOT_SUPPORTED`，`left=null right=null` |
| 官方能力表（《了解 PICO Emulator 与真机的差异》） | **PICO Spatial 模式交互只支持「系统键盘」**；手柄射线只在 XR / Unity OpenXR 模式 |
| 系统侧 `settings global controller_interaction` | `null`（未设置，走默认）；APK 里存在 `CONTROLLER_INTERACTION_RAY` 常量，但前提是**有被追踪的手柄** |
| AVD `controller_settings.ini` | 有 `[Space_RayOffset]`（射线水平/垂直偏移），说明机制在，但当前没有手柄设备接入 |
| `dumpsys input` | 只有 `pico-virtual-input` 的触摸/键盘设备，无手柄 |

**更关键的一条**：鼠标事件到应用手里只有屏幕像素，**没有 3D 命中**。

```kotlin
detectSpatialPointerEvent(context) { events ->
    // 实测输出：pointer Unknown at (1032.0, 1104.0, 0.0) target=null
}
```

`kind=Unknown`、`z=0.0`、`targetedEntity=null`；给面板加上 `InteractableComponent` +
`CollisionComponent` 后**行为不变**（仍是 2D 触摸）。也就是说：

- 应用侧**拿不到**那根"从眼睛穿过去"的射线，自绘精确指向光线在原理上做不到；
- 平台内部的 2D→3D 命中结果不对外开放，错位无法在应用层校正。

**推论（写代码时按这个办）**：

1. **模拟器阶段，需要点击的控件一律放 2D 窗口**（`WindowContainer`），鼠标在 2D 上是像素精确的；
   `Stage` 只用来"看"（星空、舷窗、几何关系）。
2. 不要在 `Stage` 里设计"靠鼠标点 3D 物件"的调试流程 —— 验不了。
3. 真机上射线来自凝视/手柄，`SpatialPointerInfo` 才会有非零 `z` 与非 `null` 的 `targetedEntity`；
   这条路径**未验证**，要等 Space Pro。
4. 保留 `detectSpatialPointerEvent` 的前 6 条事件日志（`DebugSwitches.pointerEventLogCount`），
   换设备/换输入方式时先看这几行，能立刻判断输入路径有没有变。

### 4.7 应用内立方体测试房间（**已移除**，2026-10-30）

曾经在 Stage 里画过一组实体墙面（`room/CubeRoomSpec.kt` + `room/CubeTestRoom.kt`），
用来在"没有墙面数据"的情况下验舷窗吸附。**这套代码已删除**，原因与替代方案见
[`ADR-0005`](ADR-0005-emulator-environment-and-test-room.md)：

1. 它把房间**嵌套**在模拟器自带的环境里，窗框浮在"两层房间"之间，判断不了贴没贴上；
2. 环境本身**就带空间网格**（实测 69 锚点 / 78388 三角形），直接扫真实几何即可，
   不存在"没有墙面数据"这个前提。

现在房间几何全部来自 `RoomScan.fromMesh()`，应用**不画任何墙**。

留下来的三条经验（与具体实现无关，仍成立）：

1. **模拟器上不要用 `PhysicallyBasedMaterial` 做程序化材质**：每个颜色实例各触发一次着色器编译，
   实测把主线程卡到 **ANR**（`SpatialApplication isn't responding`）。程序化材质一律 `UnlitMaterial`。
2. **调试开关要放在 2D 窗口**（§4.6）：Stage 只在打开时组合，关掉 Stage 后拨开关不会立刻生效。
3. **ANR 弹窗会变成僵尸窗口**：进程已被 `force-stop`，但 "Not Responding" 窗口还留在场景里，
   `input tap` 与 `KEYCODE_BACK` 都关不掉，只能 `adb reboot`。
   顺手 `settings put global hide_error_dialogs 1`。

## 5. 对既有文档的影响

- `docs/design/README.md`：
  - 决策 W（承载模型）不变；
  - **决策 X 已改写**：「沉浸度由玩法驱动」整条作废 → 「不做沉浸度，舱内 = 真实房间（Mixed）」；
  - 新增决策 Y：摆件由玩家自行摆放（需空间锚点持久化）、~~飞船前方 = 操作台朝向~~；
  **2026-11-05 更正**：船头 = 锚点模型姿态 `A·(−Z)`，操作台只是家具（见 [`glossary.md`](../glossary.md) §15）。
- `core-experience.md` §2 的「①→② immersion 渐变」已删除，改为**同一层**：
  舱内始终是真实房间，②的宇宙只出现在舷窗/屏幕里。
- `cockpit-systems.md` 的 V5（Portal）：**不必再等 V7**，`PortalComponent` / `PortalMaterial`
  都能纯代码构造（见 §4.2）。

## 6. 复现方式

```powershell
# 环境变量（见 environment-setup.md §7.2）
$env:JAVA_HOME='E:\AndroidDev\android-studio\jbr'
$env:ANDROID_HOME='E:\AndroidDev\sdk'
$env:GRADLE_USER_HOME='E:\AndroidDev\gradle-home'
E:\AndroidDev\gradle-8.10.2\bin\gradle.bat :app:assembleDebug --no-daemon --console=plain

# 装到模拟器并触发（不要用 uiautomator 文本定位 Compose Button，它没有 text 节点）
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell uiautomator dump /sdcard/ui.xml   # 找 clickable="true" 的 View，取 bounds 中心
adb shell input tap <x> <y>
adb logcat -d | Select-String 'name=UniverseStage'
```

判据：日志出现 `type=stage`、`stageStyle=2`、`immersion=50`、`immersion range[0, 100]`，
且与窗口的 `callerContainerId` 对应。
