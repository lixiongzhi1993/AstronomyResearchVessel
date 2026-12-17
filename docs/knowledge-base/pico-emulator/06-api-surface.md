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

### 4.0 SDK 6.2.8 的新能力里，Kotlin 侧到底开了多少（2026-11-14，字节码核实）

判据：解压 `bom 6.2.8` 的各 AAR，在 `classes.jar` 的 class 字节里搜符号名。
**"引擎有" ≠ "Kotlin 能调"**，这一节专记这个差别。

| 能力 | C++ 引擎（`libspatial_client.so`） | Kotlin SDK 6.2.8 | 结论 |
| --- | --- | --- | --- |
| **Bloom 后处理** | ✅ `BloomPostProcessEffectComponent`、`Stage::getBloomPostProcessEffectColor` | ❌ 全 AAR 里搜 `Bloom` **0 命中** | **应用侧用不了**，别照着引擎符号写代码 |
| Vignette / ColorGrading | ✅ 各自有 Component | ❌ 0 命中 | 同上 |
| 后处理配置对象 | — | 只有 `PostProcessingConfig`（唯一字段 `perObjectToneMappingEnabled`），且**只被 `SceneCaptureComponent` 引用** | 不是主画面后处理入口 |
| 粒子 | ✅ 1000 处符号 | ✅ `ParticleComponent`（含 `ParticleSimulation` 等） | **可用，且模拟器已验证能绘制**（见下） |
| RawMesh | ✅ | ✅ `RawMesh` / `MeshResource` | 可用 |
| 传送门 | ✅ `PortalComponent` 等 | ✅ `PortalComponent` | 可用 |
| 场景捕获 | ✅ | ✅ `SceneCaptureComponent` | 可用 |
| 动态阴影 / IBL / 无障碍 / 骨骼姿态 / 视频模糊 | ✅ | ❌ 未在 Kotlin 字节码里找到同名 API | 只能等 SDK 后续版本 |
| Stage 环境调暗 / 颜色乘法 | — | ✅ `StageProperties.getDimming()` / `getColorMultiply()`（`ColorScale`）**是 6.2 新增** | 可用，但 **DSL `Stage()` 没开这两个参数**，得绕过 DSL 直接构造 `StageProperties` |
| 自定义片元着色 | ✅ 完整 filamat（`MaterialBuilder` / `GLSLPostProcessor`）+ `shaderGraphPath` | 未验证 | 不要据此推翻「GPU 双路径」的既有判断 |

**教训**：调研"新 SDK 能做什么"时，先看 AAR 的 Kotlin 侧，再看引擎符号。
反过来会得出"能做 Bloom"的错误结论。

### 4.0.1 粒子最小可用参数（2026-11-14，模拟器已验证）

在 6.2.1 模拟器上把 `ParticleComponent` 挂到 `Entity` 后**默认参数不出图**，
补上三项才看见（判据：红色像素 2 809 → 31 092，差异块集中在正前方 1.75 m）：

| 必须设 | 值 | 不设会怎样 |
| --- | --- | --- |
| `emitterShape` | `ParticleEmitterShape(SPHERE, Vector3(0.3,0.3,0.3), ParticleEmissionLocation.VOLUME, 0f, 0f)` | 默认是零尺寸点，粒子全挤在一个像素里 |
| `blendingMode` | `ParticleBlendingMode.ADDITIVE` | 亮背景（Mixed 房间）下看不出来 |
| `startColor` | `ParticleColorVaryingProperty(CONSTANT, Color4(1,0.1,0.1,1), 同)` | 默认色与背景接近，肉眼分不清 |

其余标量（`birthRate=200` / `lifetime=4 s` / `startSize=0.12 m` / `startSpeed=0.05 m/s` /
`maxParticleCount=512`）只为"1.75 m 外一眼可见"，不是硬要求。

**平台侧证据**：`logcat` 里出现 `add component ParticleComponent, size = 2`（运行时接受组件）、
`perf policy_name:"Particle", total_frames:8141`（粒子策略在跑），
以及遥测 `func_name:"ParticleComponent"`（官方把它当受支持功能上报）。**没有** `NoSuchMethodError`。

**探针代码**：`app/src/main/java/com/spacetraveler/universe/adapter/ParticleProbe.kt`，
开关 `PARTICLE_PROBE_ATTACHED` 默认 `false`，复验时改 `true` 重装。

**档位**：`模拟器已验证`（绘制存在）；粒子在真机上的观感、性能未验。

### 4.0.2 GPU 与自定义着色：把四层分清（2026-11-14 实测）

官方反馈"模拟器已调用本机 GPU"是对的，但**"有 GPU" ≠ "能写自定义片元着色器"**。
四层要分开看，混起来就会得出错误结论：

| 层 | 事实 | 档位 |
| --- | --- | --- |
| ① **硬件层：有没有真 GPU** | 有。guest Vulkan 设备 = **NVIDIA RTX 4060 Laptop**（驱动 617.14，Vulkan 1.3.0），GLES 3.2，`maxImageDimension2D=32768`，SurfaceFlinger 走 Vulkan(Ganesh) | `模拟器已验证`，详见 [`01-capability.md`](01-capability.md) §1.3 |
| ② **SDK 层：能不能指定着色器** | **不能手写 GLSL，但能跑自带着色器图**。Kotlin 只暴露 `ShaderGraphMaterial.loadFromAssetBundle(assetBundle, name)` + 一大批 `setXxx(name, value)` 参数设置器；shader 本体来自 **asset bundle 里的 USD 着色器图**（`materialType="SHADER_GRAPH"` + MaterialX）。本项目已用**自建 `.usda`** 打通整条链路并在模拟器上渲出纯色面（品红 137 653 px，对照跑 0 px） | `模拟器已验证`，见 §4.0.3 |
| ③ **画面层：主画面后处理** | 仍然**没有 Kotlin 入口**。Bloom / Vignette / ColorGrading 只在 C++（`libspatial_client.so`）里有组件；`PostProcessingConfig` 唯一字段 `perObjectToneMappingEnabled` 只服务 `SceneCaptureComponent` | `模拟器已验证`（字节码 0 命中） |
| ④ **离屏渲染层：能不能把材质渲到贴图** | **能**。`Entity.renderMaterialToTexture(material, texture, callback)` + `TextureResource.createRenderTexture(...)` 在模拟器上完整跑通（返回值 / 回调 / 结果贴图三者都有证据） | `模拟器已验证`，见 §4.0.3 |

**可直接用的其他 GPU 相关新 API**：

| API | 签名要点 | 用途 |
| --- | --- | --- |
| `ShaderGraphMaterial` | **只有** `loadFromAssetBundle(bundle, name)`；无参构造是 `internal`（见 §4.0.3） | 用 Spatial Editor 做的着色器材质 |
| `Entity.renderMaterialToTexture(material, texture, callback)` | 6.2 新增，回调给 `(Entity, TextureResource, Long)` | **把材质渲到贴图**（程序化贴图 / 离屏预览）——**模拟器已验证** |
| `TextureResource.createRenderTexture(RenderTextureDescriptor(w, h, pixelFormat), name)` | 6.2 新增的离屏贴图 | 配合上一条当渲染目标 |
| `SceneCaptureComponent` + `PostProcessingConfig` | `perObjectToneMappingEnabled` | 离屏画面 + 逐对象色调映射 |
| `ImageBasedLightingGenerationOption` | 只有引擎侧 | 待 SDK 后续暴露 |

### 4.0.3 材质两条通道的实测结果（2026-11-14，模拟器已验证）

探针：`app/src/main/java/com/spacetraveler/universe/adapter/MaterialProbe.kt`（默认关闭）。

| 结论 | 证据 | 档位 |
| --- | --- | --- |
| `Entity.renderMaterialToTexture` **真能渲** | 返回值 `accepted=true`，回调**真的回来**（`ts=516386`，带回 `TextureResource`） | `模拟器已验证` |
| 渲染结果**真能当贴图用** | 源材质为"白底 + 品红/白 4×4 棋盘"，把结果贴到正前方四边形上，截图里出现**清晰的棋盘**（品红 87 832 px） | `模拟器已验证` |
| 源实体可以**隐藏且移出视野** | 源实体 `ModelComponent.isVisible=false` 且移到 `y=-50 m`，棋盘照样渲出来 | `模拟器已验证` |
| `ShaderGraphMaterial()` 无参构造**应用侧不可用** | 编译期报错：`Cannot access 'constructor(): ShaderGraphMaterial': it is internal` → 唯一入口是 `loadFromAssetBundle` | 编译期核实 |
| 没有 bundle 时 `AssetBundle.load` 的失败形态 | `ResourceLoadingException {error code: NO_ENTRY, message: No such file or directory, url: asset://probe/does-not-exist.bundle}` | `模拟器已验证` |
| **bundle 里装着自建着色器图时能渲染** | 自写 `ProbeScene.usda`（unlit 常量色 `(1,0,1)`）→ `spatialbundle.exe` 打成 `editor-asset.bundle` → 装进 APK assets → `loadFromAssetBundle` → 挂到正前方四边形，截图**纯品红 137 653 px**（`x[931..1490] y[1039..1871]`），同一构建**关掉探针的对照跑 = 0 px** | `模拟器已验证` |
| `loadFromAssetBundle` 的 `path` 要**bundle 内全路径** | 传叶子名 `ProbeMaterial` → `ResourceLoadingException {error code: 2, message: No entry for path: ProbeMaterial}`；传 `ProbeScene/Root/ProbePlane/ProbeMaterial` 才成功。全路径可从 bundle 内 `AssetInfo.json` 读 | `模拟器已验证` |

**asset bundle 生产链路**（本项目已跑通，`editor-asset/` 模块）：

```groovy
// editor-asset/build.gradle
plugins {
    id 'com.android.library'
    id 'com.pico.spatial.tools' version '6.2.2'
}
android { namespace 'com.spacetraveler.editorasset' /* compileSdk 35 / minSdk 26 */ }
spatial { name = "editor-asset"; spatialToolsVersion = 6.2 }
// 源资产：editor-asset/src/main/res3d/probe/（probe.spatialproject + ModelView + Sources/Scenes/*.usda）
```

```kotlin
val bundle = AssetBundle.load("asset://editor-asset.bundle")            // FROM_ASSETS
val material = ShaderGraphMaterial.loadFromAssetBundle(bundle, "ProbeScene/Root/ProbePlane/ProbeMaterial")
```

APK 侧必须 `androidResources { noCompress += listOf(".bundle") }`，否则 assets 里被压缩，运行时读不到。

**`.usda` 里让材质成立的最小结构**（少一项就不出图或报错）：

| 项 | 值 | 作用 |
| --- | --- | --- |
| 材质 `customData` | `materialType = "SHADER_GRAPH"` | 声明走着色器图通道，不声明就按普通 USD 材质处理 |
| `outputs:mtlx:surface.connect` | → `.../UnlitSurface.outputs:out` | MaterialX 表面输出必须接到 shader 上 |
| 末端 Shader | `info:id = "ND_realitykit_unlit_surfaceshader"`，`inputs:color` 给颜色 | 这就是片元输出的颜色；本项目没接贴图，纯色即可证通道通 |
| 几何 prim | `def Plane` + `MaterialBindingAPI` + `material:binding` | 材质必须绑在一个有层级的 prim 上，全路径才有意义 |

**工具链环境坑**（都踩过）：

- `com.pico.spatial.tools:6.2.2` 只在 Volcengine 仓库；插件会调本机 `spatialbundle.exe`，所以要装 Spatial Editor 6.2。
- 插件默认找 `AppData\Local\PICO\sdk\6.2`；Editor 实际装在 `~/.pico/6.2/editor`。二选一：目录联接，或在 `local.properties` 写 `spatial.tools.dir=C\:\\Users\\<用户>\\.pico`。
- `.usda` 里 `RuntimeVersion` / `Version` 只是元数据，不影响打包；不用跟着 Editor 版本改。
- `pico-cli editor install --editor-version 6.2` 会**假失败**：日志里 `Successfully installed editor to C:\Users\<用户>\.pico\6.2\editor` 之后仍打印 `Error: ... version 6.2 was not discovered under PICO_HOME` 并以 **退出码 3** 结束。实际已装好（`spatialbundle.exe` 61.6 MB，能正常打包），**不要因为退出码重装**。判断标准是 `spatialbundle.exe pack` 能跑通，不是 CLI 的退出码。
- `spatialbundle.exe --help` 启动时会尝试联网刷新部署信息（`EditorDeployInfo` 报 `code=5`），**离线不影响 pack**，只是会慢几秒。

**关键消歧手法**（下次验这类"渲染到贴图"时照抄）：不要用纯色当判据（房间、星空、HUD 都可能碰巧同色），
要用**画面里不可能自然出现的图案**（棋盘 / 同心圆），并把源实体**移出视野**，
这样"看到图案"就只可能来自离屏渲染结果。

#### 4.0.3.1 改了 GLSL 却"画面一点没变"——先清材质缓存（2026-11-16，`模拟器已验证`）

`spatialbundle pack` 会按**材质文件名哈希**缓存中间产物，落在工程目录下：

```
editor-asset/src/main/res3d/<工程>/.CacheData/
  MaterialCache/   <场景>_<节点>_<材质>_<哈希>.{mat,material,mtlx,parameterinfo}
  BundleCache/     cache.bundle + cache.json
  EditorAsset.db / lock   ← 由 editor 进程持有，删不掉属正常
```

现象：只改 `Sources/Assets/*.glsl`、`--rerun-tasks` 重打包 → **bundle 字节数不变**，
装机后画面与改前逐像素一致。真因是缓存键不含 GLSL 内容，`.shader.data` 没有重新编译。

处置：删 `MaterialCache/` 与 `BundleCache/`（`EditorAsset.db` / `lock` 被占用，忽略即可），
再 `.\gradlew.bat :editor-asset:spatial_pack_task --rerun-tasks`。
判据是**产物大小变化**：本次 `19.shader.data` 167 056 → 193 039 B，bundle 383 KB → 420 KB。
若是 Gradle 常驻进程占着文件，先 `.\gradlew.bat --stop`。

> 这条与"参数没写进材质"很容易混：参数问题的表现是**画面整块退化成某个常量色**，
> 缓存问题的表现是**画面完全等于上一版**（连抖动与噪声都一致）。
> 最快的区分办法是临时改一个恒为常量的输出（如 `debug 4` 的品红）—— 变了说明走的是新二进制。

**2026-11-17 补第三种表现（更要命）：缓存还会产出"混合"bundle**（`模拟器已验证`）。
同一份 `terrainChunk.glsl` 里把片元出口改成纯洋红（`DEBUG_TERRAIN_MARK=1`）后不清缓存重打包，
装机截图里出现了**一部分地形块是洋红、一部分仍是正常着色**的画面
（`.tmp-shots/probe-06-level-ground.png`：纯洋红 142 210 px 只占窗内一窄条；
清缓存重打包后同一构建的 `T3-POOL … 着色=24/24`、整片地面皆洋红，`.tmp-shots/probe-12-magenta-all.png`）。
推论：**"画面变了但只变了一部分"不能当作 A/B 有效**，必须先清缓存。
判据：清缓存前后 `editor-asset.bundle` 字节数（本次 544 738 → 551 740 B）。

**2026-11-17 晚补：0/1 伪彩判据一次就能把"缓存没清"与"公式没效果"分开**（`模拟器已验证`）。
把片元出口临时写成 `vec3(flagA, flagB, 0.0)`（三个量都是 0 或 1），清洁构建（删 `probe/.CacheData`
+ `editor-asset/build`）+ **完全卸载后重装**：

| 观测 | 结论 |
| --- | --- |
| 地面整条变成饱和纯色（本次 `(255,255,0)`，817 065 px） | 新 GLSL 在 bundle 里、在 GPU 上跑、参数端口对 |
| 屏幕上仍是正常着色 | 改动没进 bundle（除非三个 flag 恰好是 0 以外的一致值，所以 flag 要**无条件**输出） |
| `editor-asset.bundle` 字节数每次都变（553 559 → 563 733 → 565 100 B） | 缓存不是这轮的嫌疑对象 |

**必须"完全卸载"**：`adb uninstall` 会清掉 `com.picovr.permission.SPATIAL_DATA` 的授权，
重装后要补 `adb shell pm grant com.spacetraveler com.picovr.permission.SPATIAL_DATA`，
否则 `ROOM-SCAN` 10 s 后放弃扫描（`SPATIAL_DATA 在 10000ms 内未授权`），窗面/舷窗全部不建立。

**`adb shell pm clear <包名>` 同样会撤授权**（2026-11-23 实测：为了测"首次启动"清了应用数据，
再冷启 → 日志 `ROOM-SCAN: SPATIAL_DATA 在 10000ms 内未授权，跳过网格与平面检测` +
`EDITOR-HOST: 没有可承载的墙，编辑器暂不启用`，舷窗清单 `0 扇`）。修法：`pm grant` 之后必须
`am force-stop` 再 `am start` —— 已开着的进程不会重新申请权限（那一次扫描已经放弃）。
`模拟器已验证`（2026-11-23）。

> 另有一条**推断（未验证）**：`UnlitSurface` + `applyToneMapping = 0` 时，输出的线性色
> 到屏幕仍会做一次 linear→sRGB 编码。依据是把 0.5 打到 G 通道后读回约 187/255
> （= sRGB(0.5)），而 0/1 两端不受影响。取中间值做判据时要按这个换算，
> 否则会把"0.5 显示成 0.73"误读成"公式偏了 20%"。

**结论**：模拟器在硬件上完全够跑体积步进 / 后处理这类重着色；
**通道也已经打通**（自建 `.usda` → bundle → `ShaderGraphMaterial` → 出图），
只剩下"没有 Kotlin 里直接写 GLSL 的入口"这一条限制 —— 想加自定义着色，必须先有
Spatial Editor 侧的场景/材质资产，且主画面后处理仍连入口都没有。
所以 [`gpu-dual-path.mdc`](../../../.cursor/rules/gpu-dual-path.mdc)
的双路径判断**仍然成立**，但理由要改成"SDK/资产通道限制"，不再是"模拟器没有 GPU"。

### 4.0.4 `Custom Function` 节点的 .usda 写法与运行时参数命名（2026-11-16，打包期核实）

**事实**：地表着色**可以**在平台侧跑自定义 GLSL，入口是着色器图里的 `Custom Function` 节点。
三条关键结论都**不需要打开 Spatial Editor**，直接手写 `.usda` + `gradlew :editor-asset:packageDebugAssets` 即可：

| # | 事实 | 用途 |
| --- | --- | --- |
| 1 | `Custom Function` 在 `.usda` 里序列化成 **`def NodeGraph "<名字>"` + `customData.isCustomFunction = 1`**，不是 `def Shader` | 手写材质 |
| 2 | 端口 = NodeGraph 上的 `inputs:Default_N` / `outputs:Default_M`；**声明顺序 = GLSL 形参顺序**；GLSL 文件用 `string inputs:functionName` + `asset inputs:sourceFile` 指定 | 传参、多返回值 |
| 3 | 端口的默认值在运行时是**材质参数**，名字叫 **`<节点名>_<端口名>`**（如 `CustomFunction_Default_4`）；被连接（wired）的端口**不**进参数表 | `ShaderGraphMaterial.setParameter(...)` |

**证据**（本项目 `editor-asset/src/main/res3d/probe/`，两个探针材质）：

- 打包产物 `TerrainProbeScene_Root_ProbeB_ProbeMaterialB_*.parameterinfo` 里
  `uniformValues` 有 `CustomFunction_Default_1` … `CustomFunction_Default_9`，类型 `4`（float）/ `6`（Vector3）；
- 生成的 `.mat` 里 `void material(inout MaterialInputs material)` 实际调用：
  ```
  vec3 Position_out = getPositionObjectSpace();
  terrainProbe(Position_out, materialParams.CustomFunction_Default_1, ... , CustomFunction_Default_10);
  ```
  即 **`ND_position_vector3` + `inputs:space = "object"` 就是 `getPositionObjectSpace()`**，
  这正是"每像素视线方向"的来源；
- 生成的 filamat 从 872 B（空材质体）涨到 19 930 B（内联了整份 GLSL）⇒ GLSL 真的被编进去了。

**踩过的坑**：

- 端口留空（既无 `value` 也无 `connect`）会让**整份材质静默退化成空壳**（`.mat` 只剩 `material.normal = material.normal`），
  `pack` 仍然退出码 0 ⇒ **不能靠 pack 成功判断材质有效**，要看 `.mat` 的大小和内容。
- `vector3f inputs:X = (a,b,c)` 的默认值**不会**被读进去（生成的 mtlx 里该 input 无 `value`），必须写 **`float3`**。
- 子端口名是编辑器自动生成的 `Default` / `Default_N`，`reorder properties` 那一行决定 UI 里的顺序。

#### 4.0.4.0 一份材质**只能有一个** `Custom Function` 节点（2026-11-18，`打包期已验证`）

**事实**：想给 `UnlitSurface.inputs:opacity` 挂一个"标量输出"的第二个 `Custom Function`
（恒等函数，用来把 opacity 暴露成材质参数、做逐层淡入淡出），会让**整份材质从 bundle 里
静默消失** —— `AssetInfo.json` 不再列它，`pack` 仍退出码 0，运行时
`ShaderGraphMaterial.loadFromAssetBundle(..., "…/TerrainChunkMaterial")` 只会静默降级。

| 探针 | `.usda` 变动 | 结果 |
| --- | --- | --- |
| A（对照） | `float inputs:opacity = 1`（常量） | `AssetInfo.json` 有 `TerrainChunkMaterial`；有独立的 `shader_origin_parm_info`，`uniformValues` 里 19 个 `CustomFunction_Default_*` |
| B | 新增 `def NodeGraph "OpacityFunction"`（`float inputs:Default`、`float outputs:Default_1`），`inputs:opacity.connect` 指向它 | `TerrainChunkMaterial` **从 bundle 消失**（`grep` 只剩 scene 里的引用字符串）；`pack` 无 warning、退出码 0 |
| C | 在 B 基础上给该 input 补 `customData.spatial.positionInSubgraph` | 同 B，仍消失 |

**结论 / 影响**：

- 一份材质**只支持一个** `Custom Function` NodeGraph，输出应为 `color3f`。
- 需要"材质级标量"（不透明度、混合权重、曝光等）时，这条通道**没有替代品**：
  平台不给 `uniform`，`getParameterNames()` 恒空（§4.0.4.1 第 5 条），
  最多只能塞进已有的 `color3f` 输出里（那会改变颜色，不是透明度）。
- 因此**跨带淡化的透明度只能做在 `UnlitMaterial` 那一层**（`setOpacity` / 基色 alpha 可用），
  `ShaderGraphMaterial`（T2 的 GPU 窗面、T3 的地形块）**做不到逐帧可变 alpha**。
- **怎么查**：`python` 把 bundle（zip + zstd，method 93）里的 `AssetInfo.json` 解出来，
  搜材质名；`.mat` / mtlx 条目编号与 scene 列表能对上。
  Python 3.12 的 `zipfile` 不认 method 93，要手工读 local header 再用 `zstandard` 解压。

#### 4.0.4.1 模拟器上真跑之后补的三条（2026-11-16，`模拟器已验证`）

探针代码 `app/src/main/java/com/spacetraveler/debug/probe/surface/SurfaceShaderProbe.kt`，
资产 `editor-asset/src/main/res3d/probe/Sources/`，截图 `.tmp-shots/phase5/`。

| # | 事实 | 判据 |
| --- | --- | --- |
| 4 | **`Custom Function` 在模拟器上真能出图**：`ProbeA`（`probePosition`，object 位置→RGB）出平滑渐变，`ProbeB`（`terrainProbe`，10 端口光线步进）出「上方天空 + 下方地形带」 | 同一位置轮播四档的截图逐像素求差 450 901 px 变化；对照块（`UnlitMaterial` 纯品红）四行全 `(254,0,254)` 证明摆位正确 |
| 5 | **`getParameterNames()` 返回 0 个**，即使 `.mat` 的 `parameters` 块里明明有 `CustomFunction_Default_1..9` | 日志 `材质 B 参数名 0 个 ->`。⇒ **不能用它判断参数通道是否可用** |
| 6 | **`getParameter(name)` 无参重载会抛** `IllegalArgumentException: Unsupported parameter type: Object`，必须用 `getParameter(name, Float::class.javaObjectType)` | 日志原文。带 Class 重载后读回与写入一致（`写入 128.0 -> 读出 128.0`）⇒ `setParameter` 真的生效 |

**参数名确认可用**：`CustomFunction_Default_1` … `_9` 逐个 `setParameter` 都成功，
且 `debugMode` 0↔1 切换后**画面内容随之改变**（地形 ↔ 蓝→黄热力图），
这是"参数进了着色器"的最强证据——不只是读回一致。

**两条会影响后续所有探针的坑**（都花了一轮才定位）：

| 坑 | 现象 | 正确做法 |
| --- | --- | --- |
| `ModelComponent.isVisible` 反复切换后不再恢复绘制 | 日志说"已显示"，画面为空 | **挪位置**代替切可见性（挪到 y=−50 m） |
| `Stage` 的 `SpatialViewContent` 会被重建 | 实体挂在旧容器上，日志全对、画面全无 | 每次 `attach(content)` 都调探针，由探针判容器是否换了、换了就重挂 |
| 摆位用写死坐标 | 摆在 `y=0` 落到地板下；摆在 1.75 m 被真实卧室的墙挡掉、只剩舷窗开口一条 12 px 缝 | 用 `HmdPoseSource` 的真实眼位 + 前向摆到 **1.0 m**，法线朝眼睛 |

**性能**：`未验证`，而且**模拟器上测不出来**。实测 `pico-cli perf live run`：
`SPR CPU 96–133%`、`GPU 恒为 0%`、`SPR FPS 10–22`；
`Choreographer` 量的帧间隔在"三块板全藏"的基线就已是 33.3 ms 且 30% 帧超过 40 ms。
⇒ 模拟器自身的渲染进程已经打满 CPU，**任何 GPU 片元着色器的代价都被这层 CPU 瓶颈盖住**。
把板从 0.45×0.34 m 放大到 1.30×1.00 m（填满视野）、步数从 16 扫到 128，帧间隔毫无变化。
结论只能写到"没溢出模拟器的 30 Hz 垂直同步"，**不能**当作真机预算。见 KB `05-observed-limits.md` C70。

**档位**：`模拟器已验证`（通道、出图、参数驱动）；性能 `未验证`（须真机）。

#### 4.0.4.2 坐标、包围盒与混合方式（2026-11-16，`模拟器已验证` + 一条推断）

用星系底盘（`GalaxyDiskScene.usda` / `galaxyDisk.glsl`）做出图判据时又踩到三条，
它们会影响**任何**用 `inputs:space = "object"` 的着色器：

| # | 事实 | 判据 / 证据 |
| --- | --- | --- |
| 7 | **`MeshModel` 的包围盒参与对象空间原点**。单位四边形（顶点 `±0.5`）的包围盒若写成 `[0, +0.85]³`，`fragPos` 会整体带偏移（实测 `fragPos.x` 是干净斜坡 `-0.5→+0.5`，`fragPos.y` 却整片饱和）；改成对称 `±extent` 后两轴都正常 | 调试档读数（`debugMode = 9` ×2 放大 / `10` 不放大）+ 出图从"全黑"变"椭圆盘" 。**机制（原点是否取盒子中心）是推断**，现象是实测 |
| 8 | **逐像素 alpha 拿不到**：`.usda` 里 `ND_realitykit_unlit_surfaceshader` 的 `inputs:opacity` 只能给常量（连线实测不出图）⇒ `BlendingMode.TRANSPARENT` 会把整块四边形按不透明画，`色 0` 的地方变成**盖住房间的黑板** | 同一构建下 `blend alpha` 整幅均值 40.24、`blend add` 105.59（房间基准 103.01） |
| 9 | **`BlendingMode.ADD` 在 `ShaderGraphMaterial` 上可用**：`色 0` 就是"不加光"，房间自然透出 —— 这是"发光面"该用的模式。早先「ADD 一个像素都不出」的结论是 #7 的假象（盘算成全黑，黑 + 加法 = 什么都没加） | 同上；星点 mesh 一直用 ADD 也能出图 |

**可复用的判据设计**（省下几轮构建）：调试档要成对设计 ——
`×2` 放大档看趋势、`×1` 绝对档看偏移量；只留放大档时"偏了多少"永远看不出来。

**档位**：`模拟器已验证`（7 的现象 / 8 / 9）；7 的机制 = 推断。
详见 [`BUG-0118`](../../bugs/BUG-0118-galaxy-disk-object-space-offset.md) 与
[`changes/2026-11-16-galaxy-disk-add-blending.md`](../../changes/2026-11-16-galaxy-disk-add-blending.md)。

**影响**：`gpu-dual-path.mdc` 里"没有 Kotlin 里直接写 GLSL 的入口"这条仍然对，
但"必须先有 Spatial Editor 侧的场景/材质资产"要改成"**可以手写 .usda**"。
改动方向见 [`docs/changes/2026-11-16-gpu-surface-rendering-direction.md`](../../changes/2026-11-16-gpu-surface-rendering-direction.md)。

| API | 给什么 | 模拟器里 |
| --- | --- | --- |
| `detectSpatialPointerEvent` | `SpatialPointerInfo`：`position3D` / `kind` / `targetedEntity` / 按下抬起标志 | `kind=Unknown`、`z=0`、`targetedEntity=null` |
| `detectSpatialDragGesture` | `SpatialDragValue`：拖拽量（像素）、`interactionKind`、`targetEntity`、设备位姿 | **永不触发**（见下） |

#### 4.0.4.3 顶点法线通道：`ND_normal_vector3`（2026-11-17，`模拟器已验证`）

**事实**：平台 MaterialX stdlib 里有 **`ND_normal_vector3`** 节点，与 `ND_position_vector3` 对称——
它是把**顶点法线**送进 `Custom Function` 的通道。现有着色器（`planetSurface.glsl` / 星系底盘）只接了
`ND_position_vector3`，法线要么片元里中心差分现算、要么不用，所以这条通道此前没被用到。

| # | 事实 | 证据 |
| --- | --- | --- |
| 1 | `ND_normal_vector3` 定义在 `spatialbundle/resources/materialx/libraries/stdlib/stdlib_defs.mtlx`（约第 1117 行），`nodeDef.json` 有对应条目 | 本地 Spatial Editor 6.2 安装目录 `C:\Users\<用户>\.pico\6.2\editor\spatialbundle\resources\materialx\libraries\stdlib\` |
| 2 | 输入 `inputs:space` 枚举 `model / object / tangent / world`；输出 `out` 是「指定空间的几何法线」，默认 `(0, 1, 0)` | 同上 nodeDef 的 `inputs` 与 `value` 字段 |
| 3 | `space = "object"` 时对应 GLSL 的"对象空间法线"入口，与 `ND_position_vector3 space="object"` → `getPositionObjectSpace()`（§4.0.4 已验证）对称 | **模拟器已验证**（2026-11-17）：`TerrainChunkScene.usda` 把 `ND_normal_vector3 space="object"` 接进 `terrainChunk` 主函数，地形块出图（见本小节末尾 F1 验证） |

**档位**：`模拟器已验证`（2026-11-17，切片 F1 全链路）。证据链：

| 环节 | 判据 | 结果 |
| --- | --- | --- |
| 编译 | `spatialbundle pack` 把 `ND_position_vector3` + `ND_normal_vector3` + 13 个参数端口打进 `TerrainChunkMaterial` | 退出码 0 |
| 加载 | `ShaderGraphMaterial.loadFromAssetBundle("TerrainChunkScene/Root/TerrainChunk/TerrainChunkMaterial")` 每槽位独立一份 | 无失败日志，24 槽位建满 |
| 参数 | `setParameter` 写 `Default_2`…`Default_14`（8 个 Vector3 + 5 个 float） | 无失败日志 |
| 出图 | `land 9` 后 24 块地形在画（`T3-DIAG 上传=24 失败=0`）；截图见陆地灰绿 / 海面青 `(0,192,190)` / 天空蓝 `(187,188,255)` 三层色板，陆地区域亮度极差 28–205（Lambert 明暗在起作用） | ✅ |

**影响**：T3 切片 F1（片元 Lambert + 色板 + 距离雾）已落地；`ND_normal_vector3` 无需退化方案。
F2（反照率细节 + 微法线 + 跨块连续）见 §4.0.4.4。
见 [`changes/2026-11-17-slice-f-mesh-surface-shader.md`](../../changes/2026-11-17-slice-f-mesh-surface-shader.md)。

#### 4.0.4.4 20 端口 + 32 位哈希噪声：跨块连续靠「整数格号」而不是 `uvec2`（2026-11-17，`模拟器已验证`）

**事实**：`Custom Function` 的端口数只受 `NodeGraph` 声明限制，20 个参数端口 + 2 个连线端口
（`ND_position_vector3` / `ND_normal_vector3`）能一次打包、一次加载、逐槽位写参数，模拟器上不报错。

| # | 事实 | 证据 |
| --- | --- | --- |
| 1 | 22 端口（20 参数 + 2 连线）材质可打包可运行：`TerrainChunkMaterial` 的 `Default_2`…`Default_20` 共 19 个参数端口全部被 `setParameter` 写入 | `land 9` 后 `T3-DIAG … 上传=24次 失败=0`（2026-11-17） |
| 2 | 32 位整数哈希值噪声（`uint` 乘异或链 + `ivec3` 格号）在模拟器（ANGLE/D3D）编译通过，**不需要** `uvec2` 64 位模拟 | 同上，`terrainChunk.glsl` 的 `tcHashU32` / `tcCellNoise` 出图；与 KB 05 C73（真机版 64 位模拟爆编译器）对照 |
| 3 | 跨块细节连续的正确做法是**把格号在 CPU 用 double 取整**，片元只做 `ivec3` 加法 + `fract`；直接把 `fragPos`（块内坐标）当噪声坐标会在每块重复平铺，加「块锚点偏移」也仍受 float32 在 6.4e6 处的量化影响 | BUG-0123 根因 B（ADR-0003 §2.2.1）+ `TerrainChunkDetailFrame` 与其单测 |
| 4 | 细节噪声必须按距离淡出：2 m 格宽在 10 km 视距下远小于一个像素，不淡出即满屏摩尔纹 | 本文件 §9 禁止项 + `terrainChunk.glsl` 的 `TC_DETAIL_FADE_*_SHARE` |
| 5 | **端口数可以继续加，加到 28 个输入仍然正常**：第 28 个输入（`inputs:Default_27`）是 `float hasLiquidWater`，打包、加载、`setParameter`、出图都正常；加了输入后**输出端口必须顺延**（`outputs:Default_27` → `Default_28`） | `land 20 3` 火星 `T3-POOL` 无 `NO_ENTRY`、`T3-DIAG 失败=0`；同时画面从"整片深水"变回"陆地分支"（BUG-0142） |

**加端口的唯一正确做法是三处同序改**（漏一处就是静默失效或材质消失）：

1. `terrainChunk.glsl` 的**形参**（顺序决定下标，追加在末尾）；
2. `.usda` 的 `float inputs:Default_N` 声明；
3. `.usda` 的 `reorder properties` 数组（漏了它端口不进材质）；
4. 连带的 `outputs:Default_M` 顺延与 `UnlitSurface.inputs:color` 的重连。

前 3 条任一处错位的表现是"画面等于上一版"或"参数写了没效果"，**不报错**；
第 4 条错位的表现是整份材质从 bundle 消失（§4.0.4.0）。

**档位**：`模拟器已验证`（编译、加载、写参、出图四条链路）。**未验证**：真机帧率代价、逐像素接缝
是否为零（只有纯函数层面的格坐标一致性单测，没有真机 A/B 截图）。

**影响**：T3 切片 F2 已落地（反照率细节 + 微法线 + 跨块连续）；
`TerrainChunkShaderProbe.ATTACHED = false` 保持关闭，法线探针立方体不再进画面。
见 [`changes/2026-11-17-slice-f2-detail-frame.md`](../../changes/2026-11-17-slice-f2-detail-frame.md)。

#### 4.0.4.5 两条"想照搬桌面渲染"的通道，都必须先过探针（2026-11-28，`未核实`）

做云/地形与桌面项目（tellux → `@takram/three-clouds`）对齐时，会想用两样东西。**两样都还没有实测结论**，
写在这里是为了让下一次不要再重新猜：

| # | 想用的通道 | 已知 | 缺的那一步 | 探针设计（每项半天） |
| --- | --- | --- | --- | --- |
| 1 | `Custom Function` 里**采样贴图**（2D 天气图 / 128³ 形状噪声） | 端口类型只见 `float` / `float3` / `color3f`（§4.0.4.1 的 `uniformValues` 类型 4 / 6）；GLSL 由 `asset inputs:sourceFile` 内联 | **没有见过 sampler 声明或贴图端口** | NodeGraph 上加 `ND_image_color3`（1 张贴图）接进 `color3f` 端口，片元里按 UV 取样；判据 = 屏幕上出现 checker。**注意**：它只证明"节点图能按自己的 UV 采样一次"，**不等于**片元里能任意 UV 采样 |
| 2 | `ShaderGraphMaterial` 的**色调映射** | `UnlitMaterial` 实测为固定曲线（C56 六点：255→205 / 200→176 / 150→129 / 100→71 / 50→22 / 12→2） | 没测过 `ShaderGraphMaterial` 是否同曲线 | 同一张六档灰竖条分别用两种材质并排，同帧截图逐条取均值；判据 = 两条曲线逐点差 ≤ 3 级 |

**影响**：

- 云如果走 GPU 逐像素（`SURF-13`），噪声源默认按"**纯程序化**"设计（不依赖贴图采样）；
- "把平台输出色反解成目标色"（预补偿 LUT）目前只对 `UnlitMaterial` 有实测依据，
  没测之前**不要**把同一张反解表套到 T2 / T3 的 `ShaderGraphMaterial` 上。

**档位**：`未核实`（两条都只是"没找到入口"与"没测过"，不是"确认不支持"）。
项目侧的对齐方案见 [`design/tellux-visual-alignment.md`](../../design/tellux-visual-alignment.md) §2.3 / §5。

### 4.0.5 数值精度：GPU 侧**没有** double，精度只能靠锚点相对坐标（2026-11-17，语言/接口层核实）

**事实**：

| 环节 | 给什么精度 | 证据 |
| --- | --- | --- |
| Kotlin 侧语义坐标 | `Double`（float64） | 项目一贯用法（`DoubleVec3`） |
| `MeshModel` 顶点 | **只有 float32**（位置 / 法线 / 颜色都是 3 分量 float） | 字节码：`MeshModel` 的 setter 收 `FloatArray` |
| `ShaderGraphMaterial` 的 `Custom Function` | **GLSL ES，没有 `double`** | MaterialX → filamat → GLSL ES 链路；语言规范不提供 double |
| 深度缓冲 | **24 位归一化、按 `z²` 退化，且不是 reversed-Z** | 无位宽 API；位宽与退化律由 V3 探针实测，见 §4.0.6 |

**为什么不用 float64 解决**：

1. **没有通道**。顶点入口是 `Float`，片元语言没有 double；Vulkan 的 `shaderFloat64` 需设备特性，
   移动 GPU 普遍不暴露，即使暴露也是 1/2–1/16 速率（**本项目未实测**，属规范层判断）。
2. **根因不是位数，是绝对值太大**。float32 在 6371 km 的 ulp 是 **0.5 m**，但只要**先减锚点**，
   残余量落在几公里，ulp 就变成 **0.24 mm**（4 km 处）—— 比人眼在 9 m 处的分辨率（约 0.6 mm）更细。
   这正是本项目 `SurfaceFrame` / `ChunkMesh` 的做法。
3. **z-fighting 不是位宽问题**。float32 深度精度随距离非线性衰减，正解是 **reversed-Z** 或对数深度 /
   分层清理，换 64 位深度缓冲既不解决投影矩阵的分布问题，也没有 API。

**ulp 对照表**（float32，手算，可直接复用于判据）：

| 坐标绝对值 | ulp |
| --- | --- |
| 6371 km | 0.50 m |
| 60 km | 3.9 mm |
| 10 km | 0.98 mm |
| 4 km | 0.24–0.49 mm |
| 763 m | 0.06 mm |

**档位**：事实（没有 double 通道）为 `已核实（接口/语言层）`；`shaderFloat64` 的移动端不可用性 `未验证`。

**影响**：本项目所有进入渲染的坐标必须满足 `|value| ≤ 10 km`，超过即缺陷 —— 见
[`ADR-0003`](../../architecture/ADR-0003-space-scale-and-coordinates.md) §2.2 与
[`changes/2026-11-17-celestial-3d-mesh-and-gpu-first.md`](../../changes/2026-11-17-celestial-3d-mesh-and-gpu-first.md) §2.4。

#### 4.0.5.1 顶点级"多 float 编码"在本平台不可实现（2026-11-17，接口层核实）

行业里把高精度坐标送进 GPU 的顶点级做法，**全部依赖"一个顶点带两个 position 属性"**：

| 做法 | 顶点属性 | 出处 |
| --- | --- | --- |
| GPU RTE（Cesium） | `positionHigh` + `positionLow`（各 vec3），顶点着色器里相加 | [czm_translateRelativeToEye](https://cesium.com/downloads/cesiumjs/releases/b28/Documentation/czm_translateRelativeToEye.html) |
| RTC（glTF 扩展） | 顶点存**相对中心**的小坐标 + 一个 `center`（double），模型视矩阵在 CPU 用 double 算好再降 float | [CESIUM_RTC](https://github.com/KhronosGroup/glTF/blob/main/extensions/1.0/Vendor/CESIUM_RTC/README.md) |
| quantized-mesh | 顶点是 `uint16 u/v/height`（0–32767），scale 放瓦片头 | [quantized-mesh](https://github.com/CesiumGS/quantized-mesh/) |

本平台 `MeshModel` 的属性是**固定的三种**（位置 / 法线 / 颜色，均 3 分量 float32）+ 索引，
**没有自定义属性、也没有第二组 position**。所以：

- `positionHigh/positionLow` 这条**通道不存在**，不是性能问题；
- `uint16` 顶点也在同一处被挡（入口收 `FloatArray`）；
- 唯一可用的等价物是 **RTC 那条（CPU 用 double 算相对量，只把小数交给 GPU）**，
  也就是本项目已经在做的锚点重定。

**档位**：`已核实（接口层）`。

**影响**：不要为"提高顶点精度"去设计顶点编码/打包方案——通道层就没有地方放。
精度只能在 **CPU 侧减法**与**片元侧的相对量**上做；后者还要求片元里不出现 `R` / `d` 这类绝对量
（[`ADR-0003`](../../architecture/ADR-0003-space-scale-and-coordinates.md) §2.2.1 末尾）。


### 4.0.6 深度缓冲：标准（非 reversed）精度，`z²` 退化，同深度**后画者胜**（2026-11-17，`模拟器已验证`）

**事实**（探针：`surface depth <d> sep <s> behind`，三格同色板，中间蓝块后退 `s` 米，统计"蓝块没被红块挡掉"的像素）：

| 距离 | `s`=0（共面基线） | 开始翻转 | 完全被挡 | 反演出的量子 `q` |
| --- | --- | --- | --- | --- |
| 1 km | 蓝 106 950（100%） | `s`=0.1 → 77% | `s`=1 → 0.6% | **0.4–1 m** |
| 4.65 km | 100% | `s`=1 → 92.8% | `s`=100 → 0% | **8–25 m** |
| 10.7 km | 100% | `s`=30 → 76.8% | `s`=300 → 0% | **120–150 m** |
| 40 km | 100% | `s`=100 → 96.3% | `s`=4000 → 0% | **1 000–2 500 m** |

「开始翻转」判据：蓝块像素数开始低于基线（不是"看起来有点变红"）。
「完全被挡」判据：蓝块像素数 = 0、红块像素数升到 179 730（三格总面积）。

**拟合**：将表中「距离 / 量子」与 `q = z² / (n · 2^24)` 拟合（`n` = 近平面，米）：`n ≈ 0.05` 给出
   1.19 m / 25.8 m / 136 m / 1 907 m，**四档全部落在反演区间内**，且 10.7 km 与 40 km 档几乎是点对点吻合。

**由此可定的四条**：

1. **不是 reversed-Z，也不是对数深度**。reversed-Z 在 40 km 处应给出毫米级分辨（`d = 1/z` 的量子折算到距离是
   `z²·2^-24` 级再乘 `z/f` 的小量）；实测是 `z²` 的**正向**退化，属标准深度缓冲。
2. **位宽无法与 float32 区分，也不需要区分**。归一化 24 位与 float32 都给出 `Δz ∝ z²`，实测精度只够定到
   因子 2；能确定的是「量化步长与 `z²` 成正比、近平面在 0.05–0.1 m 量级」。**任何"换 32 位深度就能救
   z-fighting"的方案都无依据**（而且没有 API，见 §4.0.5 表格）。
3. **深度比较是 `LEQUAL`（含等于），等值时后画的赢**。`s` = 0 的共面对照里，后画的蓝块 100% 覆盖先画的红块。
   这条既是便利（同深度可以靠绘制顺序定前后），也是陷阱（贴地薄壳必须让开至少一个量子，否则谁赢取决于
   绘制顺序，换视角会跳）。
4. **约 150 km 以上深度判定不再可靠**。200 km 档的同一对照没有出现遮挡 —— 未定位是深度 clamp
   （`GL_DEPTH_CLAMP` 或远平面）还是整块被裁剪；不影响结论：**超过 ~100 km 的几何不能靠深度缓冲分前后**。

**对项目的直接影响**（判据，不是建议）：

| 场景 | 允许的最大距离 | 依据 |
| --- | --- | --- |
| 靠深度缓冲分前后（地形块互相遮挡、物体站在地表） | **40 km** | 40 km 处量子 ~2 km，仍是"能分出大小"的上限 |
| 需要米级 / 十米级前后分辨 | **≤ 4.65 km** | 量子 8–25 m |
| 需要亚米级前后分辨（座舱仪表、手柄、贴地薄壳） | **≤ 1 km** | 量子 0.4–1 m |
| 需要**毫米级**前后分辨（脚下碎石、草叶、薄壳边缘） | **≤ 30 m**（50 m 卡边，见 §4.0.7） | 量子 0.5 mm（10 m 档 28 µm） |
| 超过 40 km 的层次（星空、行星、远层大气） | 不靠深度，靠**容器分层 + 绘制顺序** | 见 `docs/design/t3-terrain-implementation-plan.md` §6.4 |

**档位**：`模拟器已验证`（PICO 模拟器，`com.spacetraveler` 宇宙世界容器，2026-11-17）。
真机是否相同 `未验证` —— 真机若用 reversed-Z，结论会从"必须分带"变成"分带仍要做，但 40 km 不是硬上限"。

**怎么复现**：见 [`docs/index`](../../index/files.md) 里 `debug/probe/surface/DepthPrecisionChart.kt`；
调试指令 `surface depth 40000 sep 1000 behind`，脚本 `.tmp-shots/sweep_all.py` + `.tmp-shots/probe_verdict.py`。


### 4.0.7 近距离细档：**1 mm 量子落在 30–50 m**（2026-11-17，`模拟器已验证`）

同一套探针往下补了四档（`surface depth <10|30|50|100> sep <µm 级>`）。判据仍是"蓝块还剩多少面积"，
用 `1 − s/q` 反演量子（一次扫描内蓝块基线都是 ~97 800 px，可横向比）：

| 名义距离 | 5 µm | 10 µm | 20 µm | 50 µm | 300 µm | 600 µm | 1 mm | 3 mm | 6 mm | 10 mm | 反演量子 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 10 m | 83% | 65% | 27% | 1.4% | — | — | 0 | — | — | — | **28 µm** |
| 30 m | — | — | — | — | 24% | 0.3% | 0 | 0 | — | — | **0.5 mm** |
| 50 m | — | — | — | — | — | — | 4.3% | 0 | — | — | **1.0 mm** |
| 100 m | — | — | — | — | — | — | — | 21% | 1.6% | 0 | **4.5 mm** |

（百分数 = 蓝块剩余像素 / 共面基线 97 800。）

**三条结论**：

1. **10 m 档的量子是 28 µm**，比 1 mm 细 **35 倍** —— 这个档做"毫米级"绰绰有余。
2. **50 m 档正好卡在 1 mm**：1 mm 间隔时蓝块只剩 4.3%，再小一点就完全分辨不出。也就是说
   "50 m 做到 1 mm"字面上成立，但**没有余量**，属于崖边取值。
3. **要 1 mm 且留 2 倍余量，取 30 m 档**（0.5 mm）。反解公式（近平面 0.05 m）给 **29.0 m**，
   与实测一致；近平面取实测区间上限 0.14 m 时反解给 47.8 m，正好覆盖"50 m 卡边"这个观测。

**推荐阶梯**（量子每档 ×3 左右）：**10 m（28 µm）→ 30 m（0.5 mm）→ 100 m（4.5 mm）→ 1 km（0.4–1 m）
→ 4.65 km（8–25 m）→ 10.7 km（120–150 m）→ 40 km（1–2.5 km）**。50 m 作为"1 mm 边界档"保留，不做主力。

**两条判读陷阱**（都踩过）：

- **名义距离 ≠ 眼睛距离**。探针挂在**宇宙世界**时，实体原点落在窗心，网格再沿 −Z 铺 `distance`，
  于是有效距离比名义值小约 **4–5 m**（10 m 档实测角面积是 1 km 档的 1.08 倍 ⇒ 有效 ~5.8 m）。
  这个偏差让 10 m 档的量子"看起来比公式好 1.5 倍"，但它**不影响同一次扫描内的横向比较**，
  也不影响"哪一档够 1 mm"的结论（30/50/100 m 的偏差只有 5–17%）。要精确读数就把探针挂**房间容器**
  （`room`），但房间宿主的实体在截图相机里**看不见**（模拟器相机在原点，见 C58），实测变化像素为 0。
- **近平面不是我们设的值**。公里档拟合出 `n ≈ 0.043–0.086 m`，近距离档拟合出 `n ≈ 0.11–0.14 m`，
  同一平台给出两个值 ⇒ 深度的实际映射不完全是教科书里的 `d = f/(f−n)(1−n/z)`（近平面不可设，
  真实值拿不到）。**所以档位不要按公式精确取**，按实测的 3 倍阶梯取，并留一倍余量。

**档位**：`模拟器已验证`（PICO 模拟器，宇宙世界容器，2026-11-17）。真机 `未验证`。


### 4.0.8 顶点着色器阶段**可用**：`outputs:spatial:vertex`（2026-11-19，`模拟器已验证`）

#### 事实

`Custom Function` 节点**可以在顶点着色器阶段求值**，结果能经 `Geometry Modifier` 写进
顶点色的插值通道，再由片元的 `Geom Color` 读回。这意味着"逐顶点烘焙量"（地形自阴影、
顶点位移、风场摆动）**不必由 CPU 承担**，也**不必**为它重建网格。

`.usda` 侧唯一正确的 material 端口名：

```usda
token outputs:mtlx:surface.connect = </Root/X/XMaterial/UnlitSurface.outputs:out>
token outputs:spatial:vertex.connect = </Root/X/XMaterial/GeometryModifier.outputs:out>
```

**前缀是 `spatial:`，不是 `mtlx:`。** 依据是编辑器自带的
`C:\Users\<用户>\.pico\6.2\editor\SpatialEditor\resources\builtin\scenes\default_shadergraph.usda`，
它里面就写着 `token outputs:spatial:vertex`。

节点 id：`ND_geometrymodifier_vertexshader`（`spatialbundle/resources/materialx/libraries/spatial_lib/spatial_lib_defs.mtlx`）。

#### 证据

| 探针 | 结果 |
| --- | --- |
| `outputs:mtlx:vertex` / `mtlx:vertexshader` / `mtlx:modifier`（三个候选） | 材质**从 bundle 静默消失**（`AssetInfo.json` 里 0 次），或 mtlx 里被错接成 `surfaceshader nodename="GeometryModifier"` |
| `outputs:spatial:vertex` | mtlx 生成 `<input name="surfaceshader" nodename="UnlitSurface" />` + `<input name="vertexshader" nodename="GeometryModifier" />`，材质进包，`loadFromAssetBundle` 成功 |
| 运行时（6 面立方体 + 逐顶点 hash 写 `color4`） | A/B 截图差异区 988 176 px；**面内 r 通道相邻差中位 4 / 90 分位 14**（平滑，无 2×2 硬格）⇒ 逐顶点求值 + 插值；sRGB 均值 `(150,188,131)` = 线性 `(0.30,0.50,0.25)`，b 正是哨兵 `0.25`、g 正是侧面法线 `0·0.5+0.5` |

#### 三条硬约束

1. **写 `color` 的前提是网格本身带顶点色属性**：引擎实现
   `mx_geometrymodifier_vertexshader.glsl` 里是
   `#if defined(HAS_ATTRIBUTE_COLOR) && defined(HAS_MODIFIER_COLOR)`。
   `MeshModel` 带 `colors` 就成立。
2. **UV 通道不可用**：`uv0..uv7` 同样受 `HAS_ATTRIBUTE_UV0..7` 保护，而 `MeshModel`
   不暴露 UV ⇒ **Color 是唯一可用的插值通道**。但**采样不受这条限制**：可以自造 UV
   去查贴图，见 §4.0.9 —— 外部数据（高度场等）仍能进顶点阶段，走贴图而不是 UV 属性。
3. **一份材质只能一个 `Custom Function`**（§4.0.4.0）在这条路上**不构成障碍**：
   顶点阶段那个和片元阶段那个**可以是同一个 `Custom Function` 节点图**（2026-12-13 已验证）：
   一个 `Custom Function` 的多个输出可以分别接 `GeometryModifier.modelPositionOffset`（vertex）
   与 `UnlitSurface.inputs:color`（fragment），MaterialX 会在两个阶段各生成一次调用。
   **但**：函数体会被**整体 inline 到引用它的每个阶段**，`dFdx`/`dFdy`（片元专用内置）
   若裸写在函数体里，会泄漏进顶点阶段导致编译失败、材质被 pack 静默丢弃（探针
   `DualStageDfdxMaterial` 只有 `.mat`/`.mtlx`、无 `.material`）。
   **解法**：用 `#ifdef HAS_MODIFIER_POSITION`（生成器在 vertex 阶段注入、fragment 没有）
   把 `dFdx` 隔离在 fragment 分支 —— 探针 `DualStageGuardedMaterial` 进包验证通过。
   探针见 `probe/Sources/Assets/dualStage.glsl`（`dualStageGuarded`）与
   `DualStageProbeScene.usda`；CDLOD 的顶点坡面差分可删掉、片元拿回 dFdx 微法线。

#### 影响

- 地形自阴影（「地平线遮挡」）可以搬 GPU 顶点阶段：太阳方向转动时**零 CPU 成本、
  零网格上传**。CPU 烘焙那条路要付 `replaceWithMeshModel`（625 顶点 9.29 ms，36 块约 335 ms）。
- 但**顶点阶段的噪声成本**仍要算清：`psHeightM` 一次约 500–700 次 32 位哈希（15 段频带），
  22.5k 顶点 × 6 步 × 只取 2–3 个低频段 ≈ 13M 哈希/帧（**推断，未实测帧时间**）。
- 顺带解开 ADR-0022 §2「序 3」：星尘网格重建（2.74 ms 均值 / 12.25 ms 最坏）也压在这条路上。

**档位**：`模拟器已验证`（2026-11-19，PICO 模拟器）。真机 `未验证`（帧成本只能真机量）。

### 4.0.9 顶点阶段**可以采样贴图**，UV 用 position 现造（2026-11-19，`模拟器已验证`）

#### 事实

顶点着色器里能 `texture()` 采样。`MeshModel` 没有 UV 通道（§4.0.5.1），
所以必须自己造 UV —— 用 **object 空间 position** 造即可生效：

```usda
// uv = (position.x + 0.5, position.z + 0.5)
def Shader "ExtractX" { uniform token info:id = "ND_extract_vector3" ... int inputs:index = 0 }
def Shader "ExtractZ" { uniform token info:id = "ND_extract_vector3" ... int inputs:index = 2 }
def Shader "Combine"  { uniform token info:id = "ND_combine2_vector2" ... }
def Shader "Uv"       { uniform token info:id = "ND_add_vector2"  float2 inputs:in2 = (0.5, 0.5) }
def Shader "Image"    { uniform token info:id = "ND_image_color3"  vector2f inputs:texcoord.connect = <...Uv.outputs:out> }
```

`ND_image_color3` → `ND_convert_color3_color4` → `GeometryModifier.inputs:color`，
片元 `ND_geomcolor_color3` 读回 —— 全链路通。

#### 证据（同一张 64×64 四色贴图，`filtertype = "closest"`）

| 立方体 | 采样阶段 | 观测 |
| --- | --- | --- |
| 中 | 片元（`UnlitSurface` 直接吃 `image`） | 硬边纯色象限：红 5 862 / 绿 3 158 / 蓝 1 281 像素（每 4 px 采样），量化色全为 `(224,0,0)` 一类饱和值 |
| 右 | 顶点（`GeometryModifier` 吃 `image`） | **无纯色**（红 979、绿 0、蓝 0），量化色全为混合值 `(224,0,128)` `(192,160,0)` `(160,0,192)` `(224,128,0)`，沿行连续渐变 |
| 左 | 品红基准（`ProbeScene` 老材质） | 纯品红 `(255,0,255)`，证明"实体确实在画面上" |

三条判据互斥：若右块其实在片元阶段跑，它会像中块一样出硬边纯色；若它没采样，
会是纯黑（`image` 的 `default` 是 `(0,0,0)`）。**"渐变 + 零纯色"只有顶点插值能解释。**

#### 硬约束与坑

1. **贴图不能小于 64×64**。第一版用 4×4，运行期拿不到有效 texel：两块立方体都呈
   单色 `(212,216,148)`，看起来像"贴图完全没生效"。换 64×64 后立刻出四色象限。
   验贴图类通道一律 ≥64×64。
2. **必须是 `texture()`（GLES3），不是 `texture2D`**：引擎侧实现
   `stdlib/genglsl/mx_image_color3.glsl` 里就是 `texture(tex_sampler, uv).rgb`。
3. **网格仍需带顶点色**：`GeometryModifier` 写 `color` 受 `HAS_ATTRIBUTE_COLOR` 保护（§4.0.8）。
   本探针的立方体顶点色是白色，正好当"没生效"的对照色。

#### 影响

- **ADR-0022 §2.2.1「路径 C」可走**：地形块建块时只上传一张高度场贴图，
  每个顶点自己去查邻域高度算地平线遮挡，CPU 在太阳转向时**零成本**。
  这比"路径 B（顶点色塞 4 方位 skyline）"精度高（不再是 4 个方位 / 8 bit 0.7°），
  代价只是每块多一张小贴图。
  > **2026-11-19 改判**：数据形态改成"整片一张地平线仰角图 + 片元取样"（路径 C′），
  > 顶点采样这一条留给后续 GPU 建块。见 §4.0.10 与
  > [`design/terrain-horizon-shadow.md`](../../design/terrain-horizon-shadow.md)。
- 顶点纹理单元数量上限（GLES3 保证 ≥16）**未实测**；若一张高度场 + 别的贴图同时用，
  真机需要确认。

**档位**：`模拟器已验证`（2026-11-19，PICO 模拟器）。真机 `未验证`（顶点纹理单元数、采样成本）。


### 4.0.10 贴图**能在运行时替换**，但入口是 `setParameter`、名字是 `<节点名>_file`（2026-11-19，`模拟器已验证`）

#### 事实

`ShaderGraphMaterial` 上的贴图**不是烘焙死的**：可以用**代码里现造**的位图替换材质里
某个 `image` 节点的贴图，不需要回 Spatial Editor 重导 bundle。三件事必须同时对上：

| 项 | 值 | 怎么知道的 |
| --- | --- | --- |
| API | **`material.setParameter(name, textureResource)`** | 公开入口是泛型 `setParameter`。写 `setTextureParameter` **编译不过**（`Unresolved reference`）—— SDK 里那对 `setTextureParameterValue` / `setTextureParameter` 都不是应用侧可见签名 |
| 名字 | **`"<image 节点名>_file"`** | `.usda` 里节点叫 `Image` ⇒ 运行期名字是 `Image_file`。同名规则见 §4.0.4（`CustomFunction_Default_N` 是同一套机制：节点名 + `_` + 输入名） |
| 贴图 | `TextureResource.create(android.graphics.Bitmap)` | 字节码核实 + 运行期生效 |

```kotlin
val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
material.setParameter("Image_file", TextureResource.create(bitmap))
```

#### 三条反直觉的坑（都实测过）

1. **`getParameterNames()` 返回空数组**。材质参数**不能枚举**，名字必须从
   `.parameterinfo` 的 `"samplerParameters"` 键里抄（形如 `Image_file`）。
   所以"找不到参数名"这件事在运行期无法自查，只能事先从打包产物里读。
2. **回读不能当证据**。`getParameter<TextureResource>(name)` 在你 set 过之后**恒非空**
   —— 它是回声，不是"已绑定到着色器槽"的证明。**只有画面能作证。**
3. **采样器设置来自材质，不来自 `TextureResource`**。`filtertype` / `uaddressmode` /
   `vaddressmode` 写在 `.usda` 的 `image` 节点上；运行期换图**不会**改这些。
   要双线性就必须在 `.usda` 里写 `filtertype = "linear"`（本探针用的是 `"closest"`）。
   **`"linear"` 已被接受**（2026-11-19，地形地平线图三张 R8G8B8 图，打包与运行均正常）；
   `u/vaddressmode = "clamp"` 也生效，地图边界外按边缘值取样。

#### 证据（同一机位、同一材质，只换塞进去的位图）

中立方体区域 bbox `x[971,1474] y[981,1341]`（504×361）：

| 塞进去的贴图 | 该区域主色 | 结论 |
| --- | --- | --- |
| 64×64 黑白横条 | 白 `(192,192,192)` 141 485 px + 黑 `(0,0,0)` 35 631 px | 替换生效（原图是红/绿/蓝/黄四象限） |
| 64×64 纯蓝（`Color.BLUE`） | **纯蓝 165 904 px**，全画面纯蓝由 **0 → 165 904** | 替换生效，且**逐实例**（只影响设了参数的那一份材质） |

两次替换都生效 ⇒ 不是"某个固定图案碰巧对上"，是通道本身通了。

#### 影响

- **ADR-0022 §2.2.1「路径 C′」的前置 P0 通过**：地形自阴影的[地平线图](../../design/terrain-horizon-shadow.md)
  可以在运行时换，不必"每块一张烘死贴图"。
- 反过来说：**任何想用贴图当"每帧数据通道"的地方都得重新估成本** —— 本探针证明的是
  "能换"，没有测"换一次多少钱"。大贴图逐帧替换的成本**未实测**。
- 贴图尺寸下限 ≤64×64 拿不到有效 texel（与 §4.0.9 同一条），本探针同样用 64×64。

**档位**：`模拟器已验证`（2026-11-19，PICO 模拟器，SDK 6.2.8）。真机 `未验证`；
逐帧替换成本 `未实测`。

#### 4.0.10.1 非着色器材质里唯一能挂贴图的是 `UnlitMaterial.setBaseColorTexture`（2026-11-20，源码核实）

**事实**：`UnlitMaterial` 的公开方法里有 `setBaseColorTexture(texture: TextureResource)`。
SDK sources jar（`core-6.1.9-sources.jar` → `ecs/resource/UnlitMaterial.kt`）里的完整方法表：
`setBaseColor` / `setBaseColorTexture` / `setOpacity` / `setOpacityThreshold` / `setBlendingMode` /
`setCullingMode` / `setPolygonFillMode` / `setDepthTest` / `setDepthWrite` / `setApplyToneMapping`。

**两个限制（决定了它能用在哪）**：

1. **没有光照**。`Unlit` 的最终色 = 属性值 × 贴图色，与场景光无关。
   所以挂上地球反照率贴图就**失去晨昏线**——比"顶点色 + Lambert"更差。
   需要"贴图 + 光照"只能走 `ShaderGraphMaterial`（§4.0.3 / §4.0.10）。
2. 顶点色是否参与相乘**未验证**。文档只写 `PropertyValue × TextureResource`，
   没有提 `COLOR` 顶点属性；要做"贴图 × 逐顶点明暗"必须先做一次 A/B 探针。

**档位**：源码核实（`core-6.1.9-sources.jar`）。**运行期生效未验证**；
与顶点色的组合行为**未验证**。

#### 4.0.10.2 `UnlitMaterial` 的透明度在**线性色彩空间**里混合（2026-12-04，`模拟器已验证`）

**事实**：`setOpacity(a)` 的 a 是**线性空间**的 alpha，不是设计软件里那个 sRGB 口径的
"不透明度"。屏上看起来的等效不透明度约为 `a^1.5`。

**证据**（SpaceTraveler 四屏 HUD 底板，同一取景、同一块四边形，只改 `setOpacity`；
底板上方有一块加法混合的文字面板，所以取的是没有字的暗蓝区域中位数）：

| `setOpacity` | 屏上中位数（R 通道） | 背景基准 | 换算成 sRGB 等效不透明度 |
| --- | --- | --- | --- |
| 0（底板隐藏） | 224 | 224 | 0 |
| 0.30 | 194 | 224 | **≈ 0.14** |
| 0.60 | 151 | 224 | **≈ 0.34** |
| 1.00 | 11（= 基色 `#0B1A2E`） | 224 | 1.00 |

线性空间预测：`((1−a)·(224/255)^2.2 + a·(11/255)^2.2)^(1/2.2)` → `a=0.3` 得 190，
`a=0.6` 得 149，与实测 194 / 151 吻合（差 2–4 级，落在截图上噪声内）。

**档位**：`模拟器已验证`（2026-12-04，单帧 A/B + 逐档不透明度共 4 张）。

**影响**：
- 设计稿写的"70% 透明度"直接填 0.30 会**明显更淡**（屏上像 14%）。想要设计稿那种
  "30% 灰蓝"，参数取 **≈ 0.5**；要"几乎看不见的衬底"，0.3 正合适。
- 混合走线性空间是**正确**做法（物理上对），不要试图用 `setApplyToneMapping` 之类去"修正"；
  该调的是产品常量。
- 同一条结论适用于所有半透明 `UnlitMaterial`（窗面、挡板、遮挡贴片），凡是要与设计稿
  对色的地方都按 `等效 ≈ a^1.5` 先心算一遍。
- **取景来源已变**（2026-12-04 晚）：那次 HUD 底板当天被用户否掉并整体删除
  （"取消背景色，恢复全透明背景"，见 [`changes/2026-12-04-hud-backdrop-and-console-trapezoid-fill.md`](../../changes/2026-12-04-hud-backdrop-and-console-trapezoid-fill.md) §6）。
  上面的标定数字仍然成立（换的是混合空间这条平台事实），但要复现实验得另找一块
  半透明 `UnlitMaterial`（窗面 / 挡板探针都可以）。


### 4.0.11 节点图的**未接线输入**也是可写参数，且贴图输出能直连 `CustomFunction`（2026-11-19，`模拟器已验证`）

#### 事实

把自定义着色器做成节点图里的 `CustomFunction` 后，只要它的输入端**不是**靠连线喂的，
那个输入就自动变成材质参数，名字是 `<节点名>_<输入端口名>`：

```kotlin
// .usda 里 ND_dotproduct_vector3 节点名 EastDot，in2 未连线（烘焙值 (1,0,0)）
material.setParameter("EastDot_in2", Vector3(0f, 1f, 0f))   // -> true，回读 (0,1,0)
```

同理，`ND_image_color3` 的 `color3f outputs:out` **可以直接连进 `CustomFunction` 的
`color3f` 输入端口**（不需要在 GLSL 里声明 `sampler2D`，也不需要 UV 自己算——UV 由
`ND_position_vector3` + `ND_dotproduct_vector3` 在节点图里算出来）。

#### 证据（同一机位、同一材质，只改一个参数值）

接线材质输出 `vec3(image.r, clamp(dot*2.5+0.5, 0, 1), 0.5)`，第三根立方体 bbox
`x[1490,2000] y[990,1335]`：

| 扫描 | 观测 |
| --- | --- |
| 竖扫 `x=1700`（贴图红象限内） | `R` 恒 255；`G` 由 249 单调降到 2（`corr(G,y) = −0.989`）；`B` 稳在 180–193 |
| 横扫 `y=1150` | `R` 在 255 / 0 之间按贴图像限**整段跳变**；`G` 每列都跟着 `y` 走 |

改前 `EastDot.in2 = (1,0,0)` ⇒ `G` 沿**左右**渐变；改后 `(0,1,0)` ⇒ 沿**上下**渐变。
只改一个参数、不动任何代码路径，所以"变了"只能是参数真的写进了着色器。

#### 顺带量到的：材质输出会走线性 → sRGB

`B = 0.5` 在画面上是 **180–193 而不是 128**（`sRGB(0.5) ≈ 0.735 → 188`）。
**以后凡是用"某常量通道值"当判据的地方，不能按 `值 × 255` 去卡**，要按 sRGB 编码后的值卡。
反过来说：从贴图里读到的数据（在着色器内部）**不**受这层转换影响，才适合当数值通道。

#### 影响

- 地形自阴影的 UV 基向量（每块 / 每次重烘变化的量）**可以走节点输入参数**，
  不必塞进 GLSL 常量，也不必让节点图自引用自己的 `CustomFunction` 端口。
- 判据「节点输入能写」和判据「贴图能进 CustomFunction」（§4.0.10）合起来，
  把「地平线图 → 片元着色器」这条链的 SDK 侧不确定性清空了。

**档位**：`模拟器已验证`（2026-11-19，PICO 模拟器，SDK 6.2.8）。真机 `未验证`。

### 4.0.12 节点图里的 `constant` 节点**不被支持**，会让整份材质静默降级（2026-11-20，`模拟器已验证`）

#### 事实

`spatialbundle` 的 MaterialX 库里**有** `ND_constant_float` / `ND_constant_vector3` 的定义
（`resources/materialx/libraries/stdlib/stdlib_ng.mtlx` 能查到），节点图的「合法 nodedef ≠ 打包器支持」。

只要材质节点图里出现任意一个 `constant` 节点，`spatialbundle` 的 shader 生成就整份失败，
并**静默**降级成默认材质：

| 观测点 | 正常材质 | 含 `constant` 节点的材质 |
| --- | --- | --- |
| `spatial_pack_task` 退出码 / 日志 | 0 | **0（`BUILD SUCCESSFUL`，无任何报错）** |
| bundle 里条目 | 都在 | **都在**（不报缺失） |
| `shader_origin_parm_info.data` 的 `uniformValues` | 76 个键 | **`{}`**（空） |
| 该文件大小 | 7 380 B | 558 B |
| `material.setParameter("CustomFunction_Default_1", …)` | 成功 | `NO_ENTRY: No parameter named …`（**连原本正常的端口一起失效**） |
| 生成的 `shader.data` 里搜 `planetSurface(` | 有 | **没有**（自定义函数整段消失） |

#### 证据

P1 UV 链首次编辑时把 8 个两端量（窗面半宽 / 半高、眼→球心、二次方程常数项、天体三行基）
写成 `ND_constant_vector3` / `ND_constant_float`，打包后：

```
43.shader_origin_parm_info.data 558 B   {"uniformValues":{}, "colorSpaceMap":{"CustomFunction_Default_33":"lin_srgb", ...}}
```

同一次 bundle 里 `TerrainChunkMaterial` 仍是 9 648 B / 参数齐全 ⇒ 不是整包坏了，是那一份材质被丢。
把 8 个节点换成 `ND_add_vector3(in1=未接线, in2=0)` / `ND_add_float(in1=未接线, in2=0)`（输出恒等于 `in1`）后，
两份材质各 76 个参数、`DemCenter_in1 … DemToBodyZ_in1` 全部可写，`setParameter` 无 `NO_ENTRY`。

#### 影响

- **运行时参数的唯一形态仍是 §4.0.11 的「未接线输入」**。需要一个常量时，用「恒等节点 + 未接线输入」
  承载（`add(x, 0)` / `multiply(x, 1)`），不要用 `constant`。
- 判别手法：`python tools/emulator/list_params.py <关键字>` 直接读 bundle 里的 `uniformValues`，
  不依赖运行、不依赖画面。**加节点图之后先跑这一条**，再装应用。
- 表现是「`debug N` 任何档位都没反应 / 窗面一块灰壳」，容易误判成着色器公式写错。

**档位**：`模拟器已验证`（2026-11-20，PICO 模拟器，SDK 6.2.8）。真机 `未验证`。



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

### 4.0.13 `image` → `CustomFunction` 的连线在**片元**阶段逐像素求值（2026-11-20，`模拟器已验证`）

#### 事实

`ND_image_color3` 的 `color3f outputs:out` 连进 `Custom Function` 的 `color3f` 输入端口后，
采样**按片元逐像素**求值：同一像素里 UV 由该像素的 object 空间位置算出来，
不是"顶点算一次、片元插值"。这条结论此前只有顶点阶段的旁证（§4.0.9 是「渐变 + 零纯色」），
本次用产品材质（`planetSurfaceLite.glsl`，34 端口函数）正面判定。

#### 判据怎么做的（一次打包 + 三帧 A/B）

| 项 | 做法 |
| --- | --- |
| 贴图 | 64×64 **单纹素棋盘**（黑白相间），`filtertype = "closest"`、`u/vaddressmode = "clamp"` |
| UV | 由 `ND_position_vector3`（object 空间）的 x/y 现造：`uv = pos.xy + 0.5` |
| 连线 | `ProbeImage.outputs:out` → `CustomFunction.inputs:Default_33`（**第 2 条连线**，第 1 条是 `fragPos`） |
| 出口 | GLSL 的 `debug 18`：`colorOut = probeTexColor; return;`（写在求交之前） |
| 截图 | `land 100 2 23 10` + `surface attitude 0 -10` + `relief procedural`（`earth-dem` 会关掉 GPU 路径，见 BUG-0154） |

窗区（x 300–1700 / y 640–1440）像素统计：

| 档 | 纯黑 (<12) | 纯白 (>243) |
| --- | --- | --- |
| `debug 18`（第 1 次） | **35.95%** | **38.70%** |
| `debug 0`（正常画面，同机位） | 0.00% | 0.00% |
| `debug 18`（第 2 次） | **35.95%** | **38.70%** |

逐行扫描（y=1000）是严格的 `黑 34–37 px → 过渡 1–3 px → 白 34–37 px` 交替，
一条扫描线上 37 个纯黑/纯白段；逐列扫描（x=1000）周期 10–13 px（窗面 6.9 × 3.2 m，横竖比例对得上）。
**窗口只有 4 个顶点**：顶点采样只能给出 4 个角色的双线性渐变，不可能出现纯黑白交替。

#### 算术节点：`atan2` / `asin` / `sqrt` 都在随包携带的 MaterialX 标准库里

`.usda` 里能用的节点 id 由工具链自带的 MaterialX 库决定，**不要凭印象写**。查证位置与结论：

| 项 | 内容 |
| --- | --- |
| 库文件 | `%USERPROFILE%\.pico\6.2\editor\spatialbundle\resources\materialx\libraries\stdlib\stdlib_defs.mtlx` |
| 命名规则 | `ND_<节点名>_<类型>`（`ND_atan2_float`、`ND_asin_float`、`ND_sqrt_float`、`ND_dotproduct_vector3`） |
| 已确认存在 | `atan2` / `asin` / `acos` / `sin` / `cos` / `tan` / `sqrt` / `ln` / `exp` / `dotproduct`（各类型变体） |

影响：ADR-0024 的 P1「片元射线 → 球面命中点 → 经纬度 → 等距柱状 UV」在节点图里**算得出来**，
不必退回窗口局部贴图。代价仍是手写节点数（约 40 个）与每回合 40 s 的打包；
`pack` 对**未知节点 id** 是报错还是静默降级**未实测**（本文档只核实了库里有这些节点）。

#### 顺带纠正一条流传的"上限"

`§4.0.4.4` 的「22 端口（20 参数 + 2 连线）」只是**当时那次探针**的规模，不是上限。
本工程现状：

| 材质 | 参数端口 | 连线端口 |
| --- | --- | --- |
| `PlanetSurfaceLiteMaterial` | 32 | **2**（`fragPos`、`ProbeImage`） |
| `TerrainChunkMaterial` | 19+ | **6**（`fragPos`、`normal`、三张地平线图、`GeomColor`） |

⇒ 规划"两张贴图（DEM / 反照率）"时**不存在连线名额不够**的问题；
真正稀缺的是 `.usda` 手写的节点数与每次打包 40 s 的回合成本。

#### 坑

1. **格边有 1–3 px 过渡带**，即使用了 `closest`。成因未定位（怀疑是 MSAA / 截图上采样的边缘混合，
   与 §4.0.11 记的线性→sRGB 编码无关）。判据要按"是否存在**纯色大块**"读，不要按"相邻像素必须跳变"读。
2. **`debug` 档必须自己带回退**：本档写在求交之前，所以"没打到球"也一样出图；
   若写在 `discriminant < 0 → 天空` 之后，这条出口会把读数藏起来（BUG-0154 的教训）。
3. **`earth-dem` 途径下产品窗面根本不走 GPU**（`supportsGpuPath` 的第三条判据），
   `debug 18` 会读成"探针不存在"或一片正常画面 —— 取证前先 `relief procedural`。

**档位**：`模拟器已验证`（2026-11-20，PICO Emulator 6.2.1，产品窗面材质）。真机 `未验证`。

---

### 4.0.14 贴图节点的**地址模式词表只有 4 个**，写 `wrap` 会让整份材质静默降级（2026-11-20，`模拟器已验证`）

#### 事实

`ND_image_color3` 的 `inputs:uaddressmode` / `inputs:vaddressmode` 只接受 MaterialX 词汇表里的四个词：

```
constant / clamp / periodic / mirror
```

从 UsdUVTexture 习惯搬来的 **`wrap` 不在词表里**。写了 `wrap` 的后果与 §4.0.12 的 `constant` 节点**完全一样**：
`spatialbundle` 静默丢整份材质，`shader_origin_parm_info.data` 的 `uniformValues` 变 `{}`，
运行期所有端口 `setParameter` 全 `NO_ENTRY`，画面一块灰壳。

| 观测点 | `uaddressmode = "clamp"` | `uaddressmode = "wrap"` |
| --- | --- | --- |
| `spatial_pack_task` | `BUILD SUCCESSFUL` | `BUILD SUCCESSFUL`（无警告） |
| 该材质 `uniformValues` 键数 | 86 | **0** |
| `list_params.py` | 列出 `CustomFunction_Default_*` 等 | 一条都没有 |

#### 证据

P2 加 DEM 贴图节点时照 USD 习惯写了 `inputs:uaddressmode = "wrap"`，重打包后
`42.shader_origin_parm_info.data` / `47.shader_origin_parm_info.data` 两份都是 0 参数；
`python tools\emulator\list_params.py Dem` 无输出，logcat 里 DEM 贴图绑定日志一条没有。
把 `wrap` 改成 **`periodic`** 重打包，两份材质各 86 个参数恢复，sampler 参数
（`DemElevationImage_file` / `DemMapPreview_file`）正常出现在 `.parameterinfo` 的 `samplerParameters` 里。

#### 另外两条与贴图有关的实测

1. **贴图参数不在 `uniformValues` 里**：`<ImageNode>_file` 这一类只出现在
   `shader_origin_parm_info.data` 的 **`samplerParameters`**。用 `list_params.py` 只看 uniform 段
   会误判"贴图节点没进材质"，要连 sampler 段一起看。
2. **一份片元着色器里采两张不同 UV 的贴图没问题**：同一材质同时放「按物理射线 UV 采样的高程图」与
   「按 object 空间 x/y 铺满整窗的预览图」，两张都在运行期 `setParameter` 换图成功、互不干扰
   （本工程 `debug 20` / `debug 22` 分别只走一条路径取证）。连线端口数不是瓶颈（§4.0.13）。

#### 影响

- 手写 `.usda` 的贴图节点，地址模式**默认写 `periodic`**（等距柱状图横向环绕正是这个语义），
  纵向需要夹边时写 `clamp`。**不要写 `wrap`**，且写错时不会有任何报错。
- 判别顺序：先 `list_params.py` 读参数表（打包期，不装应用），再看画面。
- 已在 `PlanetSurfaceShaderParityTest` 加锁：`.usda` 里出现 `"wrap"` 即测试失败。

**档位**：`模拟器已验证`（2026-11-20，PICO Emulator，SDK 6.2.8 `spatialbundle`）。真机 `未验证`。

---

### 4.0.15 `SpatialView` 重组会给**新的** `content` 实例，旧引用上加的实体不画（2026-11-20，`模拟器已验证`）

#### 事实

`SpatialView` 的 `content = { ... }` 在**每次重组**时都可能返回一个新的 `SpatialViewContent` 实例。
任何在组合之外持有 `content` 引用的适配层（本项目 `PlanetSurfaceShaderSurface`），如果继续在**旧实例**
上 `addEntity`，实体不会被画 —— 场景换成了新 content，旧 content 已不在渲染图里。

| 观测点 | 结果 |
| --- | --- |
| 日志 | 全部正常（建件、绑参数、进入调试档都有输出） |
| 画面 | 该实体整块**不出现**（本工程表现：`debug 4` 全屏 0 个洋红像素） |
| 修复后 | 同一机位同一档位 **31 177 px**（`preset near`）/ **1 023 998 px**（`preset far`） |

#### 正确做法

在适配层提供 `rebindContent(next)`：接到新 content 时把实体**搬到新 content**（`addEntity` 到新的，
或按平台 API 重挂），而不是继续持旧引用。`attach` 时若发现已有窗面，先 `rebindContent`。

#### 影响

- **"日志全正常但实体不画"** 的第一嫌疑是这个，不是材质/参数名。
- 不要用 `remember { content }` 把 content 钉死来绕过 —— 那会让 `SpatialView` 的其它内容失去重组能力。

**档位**：`模拟器已验证`（2026-11-20）。真机 `未验证`。

---

### 4.0.16 材质出口**编码 sRGB**、贴图采样**解码 sRGB** ⇒ 两段互相抵消（2026-11-20，`模拟器已验证`）

#### 事实

同一份材质里「`ND_image_color3` 采样灰阶贴图 → 原样输出」时，屏幕亮度 ≈ 源图灰度字节
（设计一张 256 列斜坡：u=0 / 0.25 / 0.5 / 0.75 / 1.0 对应屏幕 **7.0 / 79.4 / 128.0 / 188.0 / 248.0**）。

把采样值**乘 0.5** 再输出，就能判出 0.5 乘在哪个空间（同一处屏幕 128 ⇒ 线性值 0.2158）：

| 假设 | 预测屏幕 | 实测 |
| --- | --- | --- |
| 采样解码 sRGB、出口编码 sRGB（乘在**线性**空间） | 92.4 | **92.0** |
| 两端都不变换（乘在**字节**空间） | 64.0 | ✗ |
| 采样当线性、只做出口编码 | 137.0 | ✗ |

#### 影响

- 片元着色器拿到的贴图值 `c` 是**线性值**，要还原源图字节必须 `sRGB_encode(c)`。
  涉及"把贴图当**数据**用"（高程、掩膜、法线图）时这一步不能省，否则量纲整体偏移。
- §4.0.11 记的「常量 0.5 在画面上是 180–193」与本节同源：出口永远做线性→sRGB 编码。
- 若要让贴图值**原样**出现在屏幕上（像素级对拍），把采样值再乘 1.0 即可（两端抵消），
  但**不能**据此判断"采样器没做解码"——要用乘 0.5（或其它非线性系数）才能分开两段。

#### 判据怎么搭（可复用）

在材质里换一张**斜坡**贴图（本工程 `DEBUG_DEM_RAMP` 生成 256×256、第 x 列灰度 = x），
用"整幅预览"那条 uv 链（本工程 `debug 22`）铺满窗面，取列均值即可读出整条曲线。
一帧即可，不需要参考图，也不依赖真实资产。

### 4.0.17 邻域采样的 uv 偏移**小于一个纹素**时，四向必然同值（2026-11-20，`模拟器已验证`）

**事实**：照着"中心差分"给同一张 `ND_image_color3` 加东 / 西 / 南 / 北四个采样节点时，
偏移量若按**屏幕足迹**换算（本工程 `足迹 × 1.5`），近景足迹 60–96 m、而 DEM 纹素 ≈19.5 km
⇒ `Δu ≈ 1e-5`，四个采样全部落回中心纹素，差值恒为 0。

**证据**：一条对拍档（`0.5 + 40·(北 − 中心)`）在 60 m 足迹下是**恒灰 188**
（= 线性 0.5），换成 `Δu = 1/2048`、`Δv = 1/1024` 后同一机位出现 **179–245** 的连续灰度。

**档位**：模拟器已验证（单张等距柱状 2048×1024 高程贴图）。

**影响**：法线 / 梯度类的"边缘检测"必须按**纹素尺度**取偏移，不能沿用屏幕足迹；
确需细节起伏时，细节项要单独用程序化噪声在足迹尺度求差分，不要指望贴图能给出
比纹素更细的坡度。判断"四向是否真的采到不同纹素"最省事的判据就是上面那条对拍档：
**恒定 = 偏移无效，有纹理 = 生效**。

**档位**：`模拟器已验证`（2026-11-20，PICO Emulator，`planetSurfaceLite.glsl` 产品材质）。真机 `未验证`。

---

### 4.0.18 材质可**离线**用 `matc` 预编译校验，不必等真机（2026-11-22，`构建期核实`）

**事实**：随 Spatial Editor 一起装的 `matc.exe` 能把 MaterialX 编出的 `.mat` 直接编成
目标平台的 `filamat`。真机（Android / Vulkan / mobile）用：

```powershell
$matc = "$env:USERPROFILE\.pico\6.2\editor\spatialbundle\prebuilt\windows\amd64\matc.exe"
$sdk  = "$env:USERPROFILE\.pico\6.2\editor\spatialbundle\resources\shader_sdk.db"
& $matc -a vulkan -p mobile -z $sdk -o out.filamat <MaterialCache 里的 *.mat>
```

**证据**：本项目九段版 `PlanetSurfaceMaterial` 的 `.mat`（161 784 B，00:00:25 重烘）编出
`full.filamat` **3 784 553 B**、退出码 0、无 stderr；同一条链路上的 Lite 版同时刻也重烘成功。
`.mat` 是 **MaterialX 已展开的完整着色器文本**（可直接 `Select-String` 找函数名 / 常量名，
本轮就是用它在打包后确认 `psCloudCoreFill` 真的进了产物 —— bundle 是二进制，搜不到）。

**档位**：`构建期核实`（**只证明能编译**，不证明真机跑出正确画面；真机仍需另跑）。

**影响**：

- "九段着色器能不能过真机编译器"这类问题**不需要真机**，改完 GLSL 打一次包 + 一次 `matc` 就能答。
- **别拿它当验证**：编译通过 ≠ 画面正确（符号名、参数绑定、运行时降级都在这条链之外）。
- 判"缓存是不是新烘的"看 `.mat` 的修改时间与内含符号，不要看 `MaterialCache` 目录是否干净 ——
  `Move-Item` 删缓存时文件被占用会静默留下旧文件。

---

### 4.0.19 材质**没有**异步 / 预编译入口；官方把它算"冷加载成本"（2026-12-10，`官方语料核对`）

**API 事实**（`agent-vault/spatial/api-reference/com.pico.spatial.core.ecs.resource.md` 全表逐条核过）：

| 入口 | 存在？ | 说明 |
| --- | --- | --- |
| `bundle.loadMaterial(path)` | ✅ 同步 | 没有 `loadMaterialSuspend` |
| `bundle.loadMeshResource` / `loadTextureResource` | ✅ 同步 | 同上，没有 Suspend 变体 |
| `bundle.loadModelSuspend(name)` | ✅ 异步 | 官方注释："blocking load work runs in `Dispatchers.IO`"；**这是唯一能异步拿到材质的路径**（场景里的材质随实体一起加载） |
| `bundle.preloadModel(name)` | ✅ 同步 | 预热的是**场景**，不是材质，也没有 Suspend 变体 |
| `ShaderGraphMaterial.loadFromAssetBundle(bundle, path)` | ✅ 同步 | 无 suspend 版本，也无预编译 / 管线缓存参数 |

**官方口径**（`experience/patterns/budget-shadergraph-warm-up-in-assetbundle-cold-load-paths.md`）：
把 ShaderGraph 的 PSO 预热当**冷加载成本**处理 —— ① 控制同一批次里的图数量；
② 用异步加载 + loading 过渡承接；③ **ROM 升级后视为一次新的冷启动**（升级前热路径不代表升级后）；
④ 典型图首预热量级：**Lit ≈ 650 ms / Unlit ≈ 450 ms**（单条反馈、`confidence: low`，不是承诺值）。
另一条 `experience/debugging/diagnose-spatialruntime-shader-and-pipeline-compilation-stalls.md` 明写：
**不许声称应用能控制运行时管线缓存填充或编译调度**。

**影响**：

- "预编译一次、以后秒开"这条路**不存在**；应用能控的只有"什么时候加载"与"图有几份 / 有多重"。
- 要做异步材质，只能绕 `loadModelSuspend` 加载整个场景再取材质（`未验证`：是否真的把编译放进 IO 线程）。
- 本项目产品材质 152 557 ms（真机干净进程）是官方典型图量级的 **235×** ⇒ 先减图，再谈开关。
  实测账见 [`docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md`](../../perf/2026-12-10-planet-surface-shader-gpu-feasibility.md) §13。

**档位**：`官方语料核对`（api-reference / experience 原文）；真机行为另见 perf 文档。

### 4.0.20 ShaderGraph 有 `instancecustomdata` 节点读 `MeshInstancesResource` 的逐实例数据（2026-12-12，`官方语料 + 本机 mtlx 核实`）

**事实**（三处来源互相印证）：

| 来源 | 内容 |
| --- | --- |
| 官方 `llms.txt` 节点索引 | `[Instance Custom Data]`：用于返回 `MeshInstancesResource` 实例 custom data 里的浮点值 |
| 本机 `spatial_lib/spatial_lib_defs.mtlx` | `ND_instancecustomdata`：输入 `in1` = `Index`（整数，`uimin=0 uimax=15`），输出 `float` |
| 本机 `spatial_lib/genglsl/spatial_lib_genglsl_impl.mtlx` | GLSL 实现 = `getInstanceCustomData({{in1}} / 4)[{{in1}} % 4]` —— customData 按 `vec4` 分块存，16 个 float = 4 个 `vec4` |

`getInstanceCustomData(i)` 是**引擎注入的内置函数**（编辑器资源里搜不到定义，与 `getPositionObjectSpace()`
同类，§4.0.4），返回第 `i` 个 `vec4`；节点 index 0–15 映射 `vec4[i/4]` 的第 `i%4` 个分量。

**配套 API**（官方文档 + 样例 `sample_mesh.md` `MeshInstancesCustomDataEntity`）：

- `MeshInstancesResource.create(name, customDataCount, instances)`，`customDataCount` 范围 0–16；
- 每实例 `Instance(id, transform, FloatArray(16))`，`transform` 由引擎**自动应用**（`EXT_mesh_gpu_instancing`）；
- 官方样例只演示了**片元阶段**读 customData 给实例上色（`color.r@[1] / g@[5] / b@[9]`），
  **未演示顶点阶段**读 customData（本文件 §4.0.8 只验证了顶点阶段写 `color` / 采样贴图）。

**影响**：

- 这是"行星 CDLOD：一个共享网格 + N 个 chunk 实例 + 1 个 draw call"方案的关键通道
  （见 [`docs/design/seamless-landing-v3-continuous-cdlod.md`](../../design/seamless-landing-v3-continuous-cdlod.md) §3.2）。
- **顶点阶段读 `instancecustomdata` + 改 `modelPositionOffset` 已在模拟器验证**（§4.0.21，闸门 V1/V2），
  **真机尚未验证** —— 模拟器证明了"逐实例读 + 顶点位移"通道成立，真机只差 Adreno 冷编帧时（V3）。

**档位**：`官方语料核对 + 本机 mtlx 核实`（节点与实现确实存在）+ **`模拟器已验证`**（顶点阶段逐实例读 + 顶点位移，§4.0.21）；**真机 `未验证`**（Adreno 冷编帧时、逐实例行为）。

### 4.0.21 `instancecustomdata` 在顶点阶段**严格逐实例**，且驱动 `modelPositionOffset` 真实位移（2026-12-12，`模拟器已验证`）

**实验**（`InstanceCustomDataProbe`，三件套对照，截图 `probe-7-interact.png`）：

- **绿对照**：单方块 + `UnlitMaterial`，`x = −0.5 m`（验证原始网格渲染）。
- **蓝对照**：`MeshInstancesResource` 3 实例 + `UnlitMaterial`，每实例 `transform` 沿 +X 排开 `−0.2 / 0 / +0.2 m`，`customData` 全 0（验证 transform 逐实例）。
- **红探针**：`MeshInstancesResource` 3 实例，`customData[0] = [0.4, 0.1, 0.2]`（**乱序**），
  材质用 `ND_instancecustomdata`（`Index=0`）读 `customData[0]`，**同时**接
  `ND_geometrymodifier_vertexshader.inputs:modelPositionOffset`（X 位移）和 `OffsetColor` 的 R 通道（把同一个值可视化）。

**结果**（像素逐列剖面，标尺 720 px/m、`0 m = 944 px`）：

| 红方块 | 屏幕位置 | 米 | R 值 | 对应 `customData[0]` |
| --- | --- | --- | --- | --- |
| 最暗 | `x≈1010 px` | `+0.10 m` | `98` | `0.1` |
| 中间 | `x≈1060 px` | `+0.20 m` | `136` | `0.2` |
| 最亮 | `x≈1230 px` | `+0.40 m` | `186` | `0.4` |

三个红方块落在**三个不同位置**、亮度**单调随 `customData[0]` 递增**，与乱序的三份 customData
一一对应；蓝对照 3 实例按 transform 排开（`0.3 / 0.5 / 0.7 m`）。绿对照在 `−0.5 m` 原位。

**结论**：

1. `ND_instancecustomdata` 在**顶点阶段严格逐实例**（per-instance）：每个实例读自己的
   `customFloatData[i]`，不是批次统一值、不是"最后一个 / 第一个实例"。
2. `ND_geometrymodifier_vertexshader` 的 `modelPositionOffset` 在顶点阶段**真实产生几何位移**
   （物体空间 X 偏移），与 §4.0.8（顶点阶段写 color / 采样贴图）拼成"顶点阶段三件事"。
3. 二者结合 = **"一个共享网格 + N chunk 实例 + 顶点阶段逐实例位移 + 1 draw call"通道在模拟器上打通**
   —— v3 CDLOD 方案（[`docs/design/seamless-landing-v3-continuous-cdlod.md`](../../design/seamless-landing-v3-continuous-cdlod.md) §3.2）
   的**闸门 V1（顶点读 customData）与 V2（顶点改位置）同时通过**（模拟器档）。

**注意事项（别误读）**：

- 这是**模拟器**（宿主机 NVIDIA 显卡）的结论。`per-instance` 是着色器语义（引擎注入
  `getInstanceCustomData`，不依赖具体 GPU），但**真机 Adreno 的冷编帧时（V3）仍 `未验证`**。
- 同一实验把 `customData[0]` 同时接到 `modelPositionOffset` 和 `OffsetColor`，所以"位移"与"亮度"
  是**同一个值**的两个投影——亮度台阶只是位移的**可视化证据**，不是额外结论。
- 偏移 `0.1` 与 `0.2` 相距 0.1 m（72 px），方块宽约 0.14 m（100 px），故二者在屏上**部分重叠**
  成一段宽约 0.21 m 的连通域，但逐列 R 值仍在 `x≈1020/1030` 处跳变（98→136），证明是两个实例。
- 之前一次取证（`probe-4ctl-v30`，偏移 `[0, 0.2, 0.4]`）只看到 `0.4` 一个方块，是那次**判读条件
  不足**（偏移按升序排列，无法区分"逐实例"与"读到最大/最后一个值"），不是"收缩到一个值"——
  本轮**乱序偏移** + **分离蓝对照**把结论钉死了。

### 4.0.22 顶点直接读取已绑定图像的整数纹素（2026-12-14）

- **事实**：本工程生成的 CDLOD 材质在顶点 `Custom Function` 中可对
  `materialParams_DemElevationImage_file` 使用 `textureSize` / `texelFetch(..., 0)`。
  整数行索引不会经过 `image` 节点的 UV 转换。
- **证据**：`CdlodVertexScene` 保留 `ND_image_color3` 连线，运行时替换为已翻行的
  `EarthDemTexture`。直接按原图行号采样时，东经 90° 的北纬 42° 画海、南纬 42° 画陆；
  见 [BUG-0154 §12](../../bugs/BUG-0154-low-altitude-window-shows-sky-only.md)。
- **档位**：模拟器已验证；真机未验证。生成符号不是 SDK 的稳定 API。
- **影响**：直接读已翻行纹理时，取 `height - 1 - clamp(row, 0, height - 1)`。
  不要再次翻转上传位图，否则会影响仍走 `image` 节点的其它材质。升级工具链须复查生成符号及陆海对照。

### 4.0.23 GeometryModifier 的 `modelPositionOffset` 在**场景根/world** 相加，不代做父实体旋转（2026-12-14）

- **事实**：生成的 `mx_geometrymodifier_vertexshader.glsl` 里，`HAS_MODIFIER_POSITION` 分支是

  ```glsl
  if (SPATIAL_PIPELINE) {
      material.worldPosition.xyz += mulMat3x3Float3(inverse(getWorldToRootMatrix()), modelPositionOffset);
  } else {
      material.worldPosition.xyz += modelPositionOffset;
  }
  ```

  即：位移先按**平台根变换**换到 world，再相加；**父实体的 `TransformComponent.rotation`
  不会被补上**。顶点位置本身（`position`）是被父级正常旋转的。
- **证据**：`editor-asset/src/main/res3d/probe/Sources/Assets/cdlodVertex.glsl` 与生成的
  `.material` 内联体；同机位 A/B 见 [BUG-0386 §8.2](../../bugs/BUG-0386-cdlod-level-band-budget-square-cliffs.md)：
  位移留在体固系、实例被 `skyToStage` 旋转时，斜视出现浮空矩形片，正俯视不可见。
- **档位**：模拟器已验证（几何契约 + 画面）；真机未验证。生成符号不是稳定 API。
- **影响**：挂在**有旋转的父实体**下的几何修改器，位移必须自己乘上 `父→场景根` 的旋转，
  且要**先减掉共享网格（object 空间）的原始顶点位置**，否则每个顶点会多叠一次网格坐标。
  法线同理：输出空间必须与位移一致，否则片元光照会随父级姿态转歪。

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

#### 6.1.1 `hmdPose.position` 是**头显位姿**，不是渲染用的那只眼

| 项 | 内容 |
| --- | --- |
| 事实 | `HMDTrackingData` 只有**一个** `hmdPose`；`HMDPose` 只有 `position` / `rotation`，**没有左右眼字段**（`javap` 核对 6.1.9 的 `spatial-tracking` AAR）。`EyeTrackingProvider` 同样只有一个合成 `eyePose`，且设备是否给数据未核实（§6.2） |
| 推断 | 这一个位姿是**头显刚体**的位姿，位置落在两眼中点附近（OpenXR 的 `HMD` 视图位姿在多数运行时是两眼中点或注视原点，本项目按"中点"处理） |
| 行为证据 | 望远镜目镜（36 mm 内径的孔）用 `hmdPose.position` 做"是否在看孔里"的判定：门槛按孔半径 `18 mm` 取时，真机上玩家单眼贴孔看**永远判成"头在孔外"**（跟随逻辑一次不触发，孔里全黑）。把门槛放宽到 `50 mm`（= `IPD/2` 上界 35 mm + 15 mm 对准余量）后该形态消失的路径与"中点偏 `IPD/2`"完全吻合。见 BUG-0245 第 4 次复现 |
| 档位 | 结构 = `jar 反查已验证`；"位置在两眼中点" = `推断 + 单例行为吻合`；**未直接测量**（没有在真机上同时读 `hmdPose` 与逐眼位姿做差） |

**影响（这是本项目最容易犯的一类错）**：

1. 任何"眼睛/头在某个位置"的空间判定，**门槛要按两眼中点算**，不能按孔半径、面板宽度这类
   单眼几何量算。单眼贴一个 36 mm 孔时，中点必然偏出 `IPD/2 ≈ 31–35 mm`（瞳距 62–70 mm）。
2. 单元测试若只用 `(0, y, 0)` 合成眼位，**结构上不可能覆盖**真机姿势 —— 必须显式加一例
   `x = 0.031 / 0.035`（或按被测门槛取等价的横向偏移）。
3. 需要"这只眼"的时候没有 API：SDK 不给逐眼位姿，所以**不要**设计"左右眼分别对准"这类功能。

---

### 6.2 眼动追踪（`com.pico.spatial.tracking.eye`）—— API 存在，数据未核实

| 成员 | 说明 |
| --- | --- |
| `EyeTrackingProvider()` | 6.1.9 的 `spatial-tracking` AAR 里**确实存在**（`javap` 核对），与手势/头显同一套 `DataProvider` 契约 |
| `latestData` | `EyeTrackingData { eyePose: EyePose, timestamp }` |
| `EyePose.position` / `rotation` | **只有一个合成眼位**，没有左右眼分开的字段、没有开合度、没有注视有效标志 |

**档位**：API 存在 = `jar 反查已验证`；**设备给不给数据 = 真机已验证（2026-12-08）**；
**精度 = 约 1° 且可能未校准（真机已验证）**。

- Space Pro 真机**有数据**：项目 `tablet/EyeRaySource.kt` 在真机上读到非空 `latestData`
  （[BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) §2「眼追已授权（`EYE_TRACKING` 有数据）」）。
- 但**首帧是单位位姿**（`起点=(0,0,0) 方向=(0,0,-1)`），且读数与头视相差 31° 方位 —— 未校准时不可信。
  应用侧必须做零值拒用（项目里是 `eyeRayUsable()`）。
- **1.1 m 处约 1° 的系统性偏差**就能让点击跨一行（BUG-0307），所以：
  **点击/选择判定交给平台 `GazePinch` 落点，自建射线只做悬停反馈**。
- 模拟器没有眼动摄像头 ⇒ 模拟器上永远只能验"注入射线的代码路径"，不能验"眼追准不准"。

**影响**：①「注视点渲染」不能指望 Spatial SDK 提供可变着色率 / 分辨率控制 —— 该 AAR 里
`Foveat` / `Lod` / `Occlus` 全 0 命中，FFR 只在 Unity XR SDK 有文档；
②应用侧能做的是**按注视方向做内容分级**（挂不挂层、烘不烘几何、更新多快），不是像素级降采样；
③拿不到逐眼数据，锥/分级只能用一个合成方向。

### 6.3 空间音频：`SpatialAudioTrackExtension`（实体绑定）—— API + 文档双证

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| 可以把**任意 `AudioTrack`**（PCM 流、ExoPlayer、MediaPlayer 的输出）绑到**某个 `Entity`** 上做 3D 定位 | `javap`：`attachToEntityWithAudioTrack(Entity, AudioTrack)` / `attachToEntityWithBuilder(Entity, AudioTrack.Builder)`；官方《使用 SpatialAudioTrackExtension》给了四个场景的完整示例 | jar 反查 + 官方文档 |
| `SpatialAudioMode.OBJECT` = 完全 3D（位置 + 朝向）；`AMBIENT` = 只跟听者朝向；`CHANNEL` = 不空间化 | 官方 API 索引 `com.pico.spatial.audio.md`：`OBJECT` "Full 3D positional audio with both position and orientation … such as character dialogue in a video panel" | 官方文档 |
| `attachToContainer*` 只跟窗口/容器，不跟实体 | 同上（"Use attachToContainer when the audio only needs to follow the window/container position"） | 官方文档 |
| 另有实体级音频**流**接口：`Entity.playAudioStream(AudioStreamConfig, AudioStreamDataCallback)` → `AudioStreamPlayerController.writeStreamData(ByteBuffer, int, boolean)` | core 6.2.8 AAR `javap`；**官方文档与语料 0 命中** | jar 反查；**行为未验证** |
| **文件型空间音频在模拟器上可用**：`AudioResource.load(name, 绝对路径, LoadType.FROM_STORAGE)` → `entity.playAudio(resource)`，配合实体上的 `ObjectAudioComponent`；wav（PCM）与 ogg（Vorbis）都能载入 | 2026-12-09 实测（`sound ship` 调试通道）：平台日志 `loadFromStorage success!!!`（`cache/ship-cues/takeoffLoop.wav`、`takeoffEnd.ogg` 各一条）、`SpatialPack_ObjectAudioComponent: volume 1.0, soundRadiusLevel 1.0, distanceAttenuationMode: INVERSE_SQUARED`、`SpatialPack_Entity: PlayAudio audioPlayer … isValid 1` | `模拟器已验证`（**通道**：实体 + 资源 + 播放器；出声与方位仍未验证） |
| `soundRadiusLevel` 的语义（0..1 还是米）**无文档**，按"档位"用 `1.0` 起 | 语料 0 命中；本项目只在 `sound/adapter/ShipSpatialCues.kt` 一个常量上取值 | 未验证 |
| **实体级 PCM 流（拉模式）在模拟器上可用**：`Entity.prepareAudioStream(AudioStreamConfig, AudioStreamDataCallback)` 返回 `AudioStreamPlayerController`（`play/setLoop/setVolume/fade/isPlaying/isCompleted`）；平台按实时节奏回调 `onMoreData(bufferData{buffer, frameCount, frameSize})`，`INT16/立体声/48 kHz` 的 `frameSize=4` | 2026-12-09 实测（`StarMusicRig`）：起播后每 12.2 s 墙钟 `已喂` 帧数正好增长 12.2 s 音频；`isCompleted` 在流循环播放时为 `false` | `模拟器已验证`（拉流节奏与控制器；出声未验证） |
| **非循环音效自然播完没有回调**：只能轮询 `isCompleted()`（文件型 `playAudio` 的控制器同样如此）；不轮询就会一直以为"在播" | 2026-12-09 模拟器：`landing`（6.02 s）起播 6.22 s 后 `isCompleted=true`，期间无任何平台回调 | `模拟器已验证`（通道行为） |
| 模拟器**能不能听出方位** = 未验证（模拟器有 Object Audio 组件可看音源导向，见 [`02-emulator.md`](02-emulator.md)；本项目尚未实测声音方位） | —— | 未验证 |

> 影响：这是本项目**第一次拿到"空间音频"的确切实现路径**（此前 `07-window-and-video.md` 记的是
> "官方语料未给结论，按 2D 立体声先做"）。赛事评分把"空间音频"列为交互项里会掉分的一格
> （见 [`competition/scoring.md`](../competition/scoring.md)），这条通道可以直接用来补上。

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

#### 7.1.1.1 `BoundingBox(center, halfExtent)` 也是「中心 + 半尺寸」—— 传错会让整层不画（C77）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| `MeshResource.createWithMeshModel(model, boundingBox, name)` 的第二个参数是 `BoundingBox(中心, 半尺寸)`；以原点为中心的几何**盒心必须写 `Vector3.ZERO`** | 把 `(-r,-r,-r)` 当中心传（等价于盒落到 `(-2r..0)³`）时：实体不带旋转仍能画出来，一旦写非单位四元数就**整颗零像素**；改回 `ZERO` 后带旋转照常出图 | 模拟器已验证（2026-11-21，BUG-0164） |
| 判据要写「**盒心 = 原点**」，不能写「盒包住原点」 | 盒心偏 `(-r,-r,-r)` 时错盒边界恰好穿过原点，"包含球心"照样成立；JVM 单测确认只查包含会漏判 | JVM 已验证（`AtmosphereDomeBoundsTest`） |
| 这个参数错了**不会报错、日志全绿**，只在"同时带旋转"时才表现为整层消失 | 同上；详见 [05-observed-limits.md](05-observed-limits.md) C77 与 `docs/bugs/BUG-0164-*.md` | 模拟器已验证 |

### 7.1.2 一份 `MeshResource` 可以被多个 `ModelEntity` 共用 —— 模拟器已验证（2026-11-06）

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| `ModelEntity(mesh = 同一份 MeshResource, material = 各自一份)` 建多个实体**不抛异常、渲染正常** | 项目里 `orbitRingMesh` / `escapeRingMesh` / `coverMesh` / 星点·晕圈·深空三份网格早已共用；2026-11-06 把 6 扇舷窗的 10 m 星空球也改成共用一份：6 扇窗全出图，单窗建球耗时由 445–973 ms 降到 0–36 ms | 模拟器已验证 |
| 共用网格的 `close()` 由**创建者**做一次，实体不能各自关 | 同上；本项目的所有权约定：共享网格由 `PortholeSpace.dispose()` 统一关，实体只挂引用 | 模拟器已验证（渲染正常；未做"关早了会怎样"的破坏性试验） |
| 材质**不能**这样共用（不透明度、混合、贴图都是材质级状态） | `coverMesh` 共用而材质每窗一份（不透明度逐窗设置）；`panelColor` 是世界级状态的同类结论见 §7.2 | 模拟器已验证 |

**用法**：先把几何参数（半径 / 拓扑 / 顶点数）固定下来再共用；参数会变时不要共用，
改用 `replaceWithMeshModel` 原地替换（见 `bodyImpostorMesh` 的注释）。

### 7.1.3 在同一实体上来回切换材质（2026-12-16）

- **事实**　在 Spatial SDK 6.2.8 上，替换实体持有的最后一份局部材质引用后，代码中保留的旧材质对象可能已经关闭。
- **证据**　星图选中球在占位材质和表面材质间切换，复用已关闭的材质时发生崩溃。用同一份球网格建两个实体，各自固定持有一种材质，再连续换选天体，贴图正常切换，未再崩溃。见 [BUG-0397](../../bugs/BUG-0397-chart-body-material.md)。
- **档位**　模拟器已验证。仅覆盖上述局部材质场景，未验证全局材质或真机行为。
- **影响**　需反复切换的固定几何可复用网格，通过实体显隐切换外观。保留 Kotlin 对象引用不能保证材质仍可绑定。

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
| 窗面可以是**非平面（曲面）网格** —— 外凸球冠直接当 Portal 窗面出图 | 球冠 `R=0.6 m` / 窗缘 `r=0.20 m` / 半角 19.5° / 矢高 0.034 m（16 环 × 48 段，法线朝玩家、绕序按 +Z 逆时针）挂 Portal，品红像素 366,439；与同半径**平面**圆盘对照，掩膜填充率 0.783 / 0.783（方形对照 1.000），归一化行宽剖面在 9 个高度上逐点吻合（最大偏差 0.3%）⇒ **曲面窗面的屏幕轮廓与平面圆盘一致，不是按外接矩形铺满** | 模拟器已验证（2026-12-02，SpaceTraveler 望远镜 P1 探针，见 `docs/changes/2026-12-02-telescope-spherical-cap-portal-p1.md`） |
| 曲面窗面的**光学观感**（鼓面对投影的放大 / 边缘畸变） | `SOLID_COLOR` 纯色下看不出差别；需要真实星图世界 + 侧视对比才能判 | **未验证**（留给望远镜 S4/S5） |
| 关 Portal（`component.enable = false`）对 GPU 成本的影响 | `porthole force back` 关掉全部 6 扇窗的 Portal 前后，宿主 GPU 利用率 37.1 / 41.1 / 41.8 / 38.7（%）交替测量，**差值淹没在噪声里**；runtime 进程 CPU 32–84% 抖动同样无区分度 | **未验证**（模拟器无法定档，只能真机） |

**用法上的两个坑**：

1. **窗面被默认窗口容器挡住**：`DefaultWindowContainer` 那张 2D 面板就悬在玩家正前方约 1.5 m，
   放在那个位置的自定义窗面（洋红像素数 = 0）会被整块遮住，误判成「Portal 没渲染」。
   要在场景里验证自定义窗面，把探针挪到 ±0.5 m 以外或更近（z ≈ -1.1）。
2. 判形状别靠肉眼：用 `SOLID_COLOR` 纯色窗面 + 截图掩膜算「凸包占比 / 四角占用」，
   对透视投影不敏感（投影把凸集映成凸集）。
3. **多块窗面并排时，中心间距必须大于窗面直径**，且整组要落在屏幕可视区内。
   2026-12-02 的望远镜 P1 探针第一版用 `半径 0.36 / 间距 0.55`（间距 < 直径 0.72），
   三块互相压盖、最外侧还被屏幕边缘裁掉，掩膜填充率变成 0.824 / 1.000 这种没有意义的数；
   改成 `半径 0.20 / 间距 0.52 / 距眼 1.0 m`（并在中间那块取判据）后，圆 0.783 / 方 1.000 一次分干净。

### 7.2.1 `PASSTHROUGH` 是**真透出**，`enable=false` + 全透明**彻底不画**（2026-11-30，`模拟器已验证`）

#### 事实

| # | 事实 |
| --- | --- |
| F1 | `PortalBackgroundMode.PASSTHROUGH` 在 SDK 6.2.8 运行时可用（`panelColor` / `backgroundMode` 仍是实验 API，需 `@OptIn`）。窗面渲染的是**真实世界透传内容**，不是把 `panelColor` 铺成纯色 |
| F2 | `PASSTHROUGH` 下 `panelColor` **没有**出现在画面里（设成蓝，全帧蓝像素 `0`）——若它退化，理应出现蓝块 |
| F3 | 窗面 `enable = false` + 材质换 `UnlitMaterial`（`BlendingMode.TRANSPARENT`、`setOpacity(0)`、`setDepthWrite(false)`）⇒ **彻底不画**：窗面背后 `0.20 m` 的绿板完整可见，没有黑底残留（即 BUG-0024 那种"窗面仍画一块不透明底"的形态**不出现**） |
| F4 | 单帧**区分不了**"真洞"与"贴一张跟着视角走的相机图"：两者在同一帧里都是"窗内是房间" |

#### 证据（`SpaceTraveler` 的 `PORTAL-PASSTHROUGH` 探针，四块窗面同帧）

布置：眼位 + 前向 1.10 m，左右 ±0.45 m、上 +0.15 / 下 −0.30 m；窗面 `0.34 × 0.52 m`；
`S1` = `PASSTHROUGH`（`panelColor` 蓝，背后 0.20 m 绿板）/ `S2` = `SOLID_COLOR` 纯红（对照）/
`S3` = 不挂 Portal 的全透明参照 / `S4` = 反向 + `enable=false` + 全透明（背后 0.20 m 绿板）。

| 判据 | 实测 |
| --- | --- |
| 窗内有内容 vs 平色 | 洞内 RGB 标准差 `16.8 / 17.3 / 18.2`；`S2` 红板 `0.5 / 0.0 / 0.0` |
| 是否退化成纯色 | 全帧蓝像素 `0` |
| 绿板是否被遮（洞 vs 什么都不画） | 绿连通域 2 块：`S4` 完整绿板 `597×840`（`fill 0.82`）+ `S1` **被窗面遮住后半透明**的绿框（同一块板只剩三条边，`fill 0.36`）⇒ 没有"第二块完整绿" |
| 洞口与房间的连续性 | 洞内均值 `(204.9, 201.8, 197.3)`，洞外同列房间 `(202,196,190)`；同列色差 `1.2 / 4.4 / 7.4` 级。更关键：洞内左右渐变 `219 → 191`、洞外房间同一渐变 `211 → 186` —— **贴图不会自带这个屏幕空间渐变** |
| `enable=false` 后背后内容 | 绿板完整矩形、`fill 0.82`、RGB 标准差 ≈ 5，无黑底、无缺口 |

#### 档位

`模拟器已验证`（F1–F3）。**F4 的严格判别未验证**：模拟器没有可用的相机控制（C89），
"洞内画面会不会跟着视角滑动"只能真机走一步 0.6 m 看。不要把 F1–F3 说成"已证明是真洞"。

#### 影响

- 出舱门的"舱外→舱内"一侧可以用 `PASSTHROUGH` 做成一个**真正的洞**，前提是这条路要成立。
- `A2` 侧"不画窗面"有两条候选，`enable=false` + 全透明已被证实干净（不必换成 `doubleSide`，
  那条路会留黑块，见 BUG-0024）。
- 探针坑：**必须按头姿摆位**。固定摆到 Stage 的 `z = -1.10 m` 时四块面板会整体偏出画面
  （Stage 原点 ≠ 眼位，且首帧头姿是零值兜底）。

---

### 7.2.2 `PortalWorldComponent` 的子树**搬不到主场景**；跨容器只能**重绑**（2026-12-01，`模拟器已验证`）

#### 事实

| # | 事实 |
| --- | --- |
| F1 | 把窗内世界的子实体 `world.removeChild(e)` 再 `content.addEntity(e)`，**结构上成功**（`removeChild` 返回 `true`，之后 `getParent()` 是主场景根 `RootEntity_View_<id>`），但主场景**一个像素都不画** |
| F2 | 先给 `MeshResource` / `Material` 调 `toGlobal()` 再搬，**仍然不画** ⇒ 不是资源作用域 / GC 问题 |
| F3 | 用**同一套** `toGlobal()` 资源 `new ModelEntity(mesh, material)` 挂主场景 ⇒ **正常出图**（同一位置、同一大小、同一颜色） |
| F4 | 反向（主场景实体 `content.removeEntity` + `world.addChild`）**是通的**，搬回窗内正常出图 |
| F5 | 窗面相机与主相机的投影一致：同一块 `0.16 m` 方块，隔窗 `14 147 px`、搬到主场景 `14 343 px`（差 1.4%） |
| F6 | `PortalComponent` 不设 `backgroundMode` 时窗内背景是**纯黑** `(0,0,0)`，世界实体照常绘制（与 §7.2.1 的 `SOLID_COLOR` 会盖住实体不冲突） |
| F7 | `Entity` 有 `removeChild / addChild / removeFromParent / setParent / hasParent / getParent / destroy`；`removeChild` / `addChild` **返回 `Boolean`**，调试时务必把它打进日志（否则分不清"没搬动"与"搬了不画"） |

#### 证据

探针 `app/src/main/java/com/spacetraveler/debug/probe/scene/PortalWorldPromotionProbe.kt`
（`DEBUG_PORTAL_PROMOTION_PROBE`，三步各 40 s，日志前缀 `PROMOTE-PROBE:`）。同帧内两块对照：

| 组 | 做法 | 结果 |
| --- | --- | --- |
| reparent | `world.removeChild` + `content.addEntity` | **0 px**（两次独立运行、有无 `toGlobal()` 都一致） |
| 对照 A | 自己的新资源直接进主场景 | ✅ 出图 |
| 对照 B | 复用窗内世界那套 `toGlobal()` 资源新建实体 | ✅ 出图，与搬前差 1.4% |
| 回程 | `content.removeEntity` + `world.addChild` | ✅ 出图，与搬前差 ≤ 2% |

#### 档位

`模拟器已验证`（Emulator 6.2.1 / SDK 6.2.8，2026-12-01）。真机未验。
"为什么不画"（渲染图注册时机 / 内部句柄绑定）**未核实**，只核实了行为。

#### 影响

- 任何"世界 → 主场景"的切换（出舱、切 Stage、跨 Stage 复用同一份世界）**不要 reparent**，
  改走"资源 `toGlobal()` 常驻 + 按目标容器重建实体"。
- 内存结论改口径：不需要两套资源副本，只需要两套**实体对象**；但流式地形瓦片池的
  `MeshResource` 是否已 `toGlobal()` 需单独核实（本次只覆盖纯色方块）。
- 调试纪律：涉及父子关系搬移的探针必须把 `removeChild` / `addChild` 的返回值与父节点名打进日志，
  否则会得到"看起来搬了但没画"这类无法归因的结论。

---

### 7.2.3 Portal 窗面**只画正面**：绕序/法线朝错时 `PASSTHROUGH` 变成一块纯黑（2026-12-01，`模拟器已验证`）

#### 事实

| # | 事实 |
| --- | --- |
| F1 | `PortalComponent` 的窗面是**单面**渲染：观察者站在三角形绕序（逆时针）认定的**背面**时，`PASSTHROUGH` 画出来是**纯黑 `(0,0,0)`、RGB 标准差 `0.0`**，不是透传内容、也不是 `panelColor` |
| F2 | 同一位置、同一相机，把绕序反过来（法线也随之翻到 `−Z`）后，`PASSTHROUGH` 立刻画出**真实透传内容**（洞里带纹理、RGB 标准差 `55 / 56 / 57`） |
| F3 | `SOLID_COLOR` 在**背面**仍然正常出 `panelColor` 纯色（实测 `(0, 9, 196)`）⇒ 背面的"黑"不是"没画"，而是 Portal 在没有可用正面时的填充行为 |
| F4 | `enable = false` + 换全透明 `UnlitMaterial`（§7.2.1 F3）**与朝向无关**：背面照样彻底不画 |

#### 证据

`portal/adapter/PortalDoorRig.kt` 的舱外门（`DEBUG_PAIRED_PORTAL_DOOR`），同一机位三版对照，
判读窗口取"`SOLID_COLOR` 那一版里纯蓝像素围成的屏幕掩膜"（同一摆位 ⇒ 窗口足迹一致）：

| 版本 | 窗面区域（掩膜内）均值 | 标准差 | 纯黑占比 |
| --- | --- | --- | --- |
| 绕序 +Z（法线朝 +Z）、`PASSTHROUGH` | `(0.0, 0.0, 0.0)` | `0.0` | `100%` |
| 绕序 +Z、`SOLID_COLOR` 蓝 | `(0.0, 9.0, 196.0)` | `0.0` | `0%` |
| 绕序 −Z（法线朝 −Z）、`PASSTHROUGH` | `(102.7, 97.9, 91.4)` | `55 / 56 / 57` | `0.8%` |

第三种那一版的窗面内**逐行**均值从顶部 `160` 单调降到 `~50`、中段出现暖色 `(73, 55, 42)`，
与"室内：亮顶棚 / 家具 / 暗地板"一致；窗外同帧是天空与沙地 —— 说明画的是透传房间。

#### 档位

`模拟器已验证`（Emulator 6.2.1 / SDK 6.2.8）。真机未验。

#### 影响

- **窗面网格的正面必须朝向"该被看见的那一侧"**：绕序决定正面，法线只影响光照，两者要一起翻
  （只翻法线不改绕序 ⇒ 光照与剔除不一致）。
- 判"窗面画没画对"不能看整帧均值：黑块只占画面一部分。取**同一摆位下 `SOLID_COLOR` 那一版的
  纯色掩膜**做窗口，再在目标版本里读同一批像素，是最省事的判据（本次就是靠它把"黑"与"
  没画"分开的）。
- 与 §7.2.1 F3 联用：正面朝错时虽然黑，但只要 `enable = false` 就仍然干净 ⇒
  背面侧（`A2`）的呈现不受这条影响。

---

### 7.3 `AttachmentPanel`（把 Compose 画进 3D 场景）—— 模拟器已验证

`SpatialView(attachments = { AttachmentPanel(id, size, alignment) { ... } })` 能把一段 Compose
画进 3D 场景。但**只有按下面这个顺序写才画得出来**，三条都踩过坑。

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| Compose 内容**确实能画进 3D 场景** | 项目探针：720×480 dp 青绿面板，截图颜色掩膜命中 3020 采样点（同帧 Portal 探针也在，排除整体没渲染） | 模拟器已验证 |
| 面板实体必须 `modelEntity.addChild(panelEntity)`，再把 `modelEntity` 交给 `content.addEntity(...)` | 直接 `content.addEntity(panelEntity)`：面板窗口建了（`isViewAttachment` 窗口存在、容器 `visible=true`），画面一片空白 | 模拟器已验证 |
| `attachments` 作用域**每次重组都会重跑**，平台按 id 覆盖旧面板；但**已存在面板的 content lambda 不会因此重跑**（见下方 2026-11-24 那条） | 加「只登记一次」的保护后，面板窗口 1 s 后被 `destroy` 且不再重建，同样空白 | 模拟器已验证 |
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
- ❌ 指望「用新参数重新登记同一个 id 的面板」把新值送进去：**外层 `attachments = { ... }` 会重跑，
  但已存在面板的 content lambda 不会因此重跑**。实测（2026-11-24，星图桌边面板）：切语言后
  在登记处用新的 `CompositionLocalProvider(AppTexts_EN)` 包住同一个 id 的面板，面板文案**逐字不变**，
  日志也没有再次组合；把语言改成宿主上的 `mutableStateOf`、由 content lambda 读它，才立刻刷新
  —— `模拟器已验证`。推论：**跨组合边界传值一律走"内容 lambda 读 state"**，
  `CompositionLocal` 只适合"和内容同一次组合"的注入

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

**现场印证（2026-11-10，SpaceTraveler BUG-0065 §12）**：行星轨道线 13 条 × 128 段 = **6.7k 顶点**，
`replaceWithMeshModel` 实测 **79–95 ms**，与 11.5 ms/1000 顶点外推的 77 ms 吻合。
同一路径里纯 Kotlin 的投影 + 顶点构建只有 **20–30 ms** ⇒ 这类卡顿**不能靠"搬到后台线程"解决**
（平台替换只能主线程），只能**减少每次重传的顶点**（拆网格 / 降采样 / 只换变化的那一段）。

档位：`模拟器已验证`（相对关系）／`未验证`（真机绝对值）。

---

### 7.5 骨架关节：`TransformComponent` 可写，但**写了不出画**（2026-11-24，`模拟器已验证`）

**事实**：`Entity.findSkeletonRootEntity()` 的子实体就是关节（节点名 = GLB 里的关节名，本项目的 VRM 骨名
`J_Bip_L_Hand` / `J_Bip_C_Head` 全部对得上），并带 `TransformComponent`；`setQuaternion(...)` 能写、
读回一致、且**动画播放期间不会被回写**。但**写进去的旋转不改变渲染出来的姿态**。

**证据**（模拟器 6.1.9，地表 Stage，`avatar probe` 系列）：

| 检查 | 读数 |
| --- | --- |
| 同帧写 → 读（左手 30°） | 偏差 **0.00°**，还原成功 |
| 跨帧保持（头 90°，45 / 150 帧） | 保持 **45/45** 与 **150/150** 帧，首次偏离「无」，最大偏差 **0.00°** |
| 正控：`avatar body off` vs `on`（同一姿势） | 差异 >8 的像素 **4.35%**（形象确实在画面里） |
| 基线：同一姿势连拍两帧（空闲摆动） | **2.22%** |
| 头 90° 保持 vs 同一姿势 | **1.20%**（形象区比基线还小） |
| 脊椎 90° 保持 vs 同一姿势 | **1.18%** |

脊椎转 90° 会把整个上半身搬走，画面却比"两帧空闲摆动"更接近原样 ⇒ 写入没有进入蒙皮求值。

**影响**：

1. **不能**用"每帧写关节变换"做手部 IK / 逐指弯曲 / 程序化姿势 —— 需要预烘焙动画片段。
2. 反过来说，读关节变换也**读不到动画姿态**（读到的始终是你写进去的那个值）：不要用它做
   "当前手势是什么"的判定，只能读 `AnimationPlaybackController` 的状态。
3. 只有 `playAnimation` + `AnimationPlayConfig` 这一条通道能改变骨骼姿态（见项目
   `docs/design/avatar-and-locomotion.md` §7 V1）。

**档位**：`模拟器已验证`；`未验证`：真机是否同行为、无片段播放时写关节是否出画（对产品无意义）。

### 7.5.1 普通 glTF 节点（`skins = 0`）写 `setQuaternion` **会出画**，且保留节点平移（2026-12-02，`模拟器已验证`）

**事实**：`Entity.loadSuspend("asset://…glb")` 之后，对 GLB 里的**普通节点**（带 `TransformComponent`、
不是骨骼关节）写 `setQuaternion`，渲染姿态会跟着变；该节点原有的平移**不受影响**。

**证据**（模拟器 6.1.9，`telescope_rigged_v4.glb`，四个关节都是 `skins = 0` 的空节点）：

1. `findEntity` 命中 `YawJoint` / `PitchJoint` / `ScreenArmJoint` / `ScreenWristJoint` 四个节点名；
2. 同机位时间 A/B：对四个关节写旋转后，整机区域 **7.3%** 像素变化 >60，画面其余区域 **0%**；
3. `YawJoint` 静止平移 `(0, 1.215, 0)`、`PitchJoint` `(0, 0.240, 0)`，转过之后整机仍在原位
   ⇒ `setQuaternion` 只改旋转分量，不重建局部变换（否则整机会掉到地面）。

**推论**：机械刚性关节（滑块、铰链、球关节）应当用**普通节点层级**表达，不要用蒙皮
（与 ADR-0014 §2.3 一致）。节点在 GLB 里可以以 `matrix` 而不是 `translation`/`rotation` 编码
（trimesh 导出的习惯）；望远镜与座舱操作件都是这么导的，不影响可写性。

**档位**：`模拟器已验证`；`未验证`：真机同行为、对普通节点写 **`setPosition`** 是否出画
（望远镜只验过旋转）、同一 Stage 里两份同名节点的 `findEntity` 取到哪一份。

---

### 7.6 一个 Stage 里的场景光：`DirectionalLightComponent` 生效，环境光是**另一条通道**（2026-11-24，`模拟器已验证`）

**事实**：

1. `DirectionalLightComponent` 挂到一个实体上就能照亮该 Stage 里的 PBR / `LitMaterial` 实体，
   **不需要**任何 Stage 级开关。朝向由该实体的 `TransformComponent` 决定，默认发射方向是局部 **−Z**。
2. 强度是**物理量纲**（lux）。`0…1` 的量级在这个引擎里等于不可见；1 AU 处约 `2000 lx`
   才有明确受光面（项目内 `surface/SurfaceSunLight` 按 `1/d²` 从 2000 lx 起算）。
3. **环境光（ambient / IBL）只能通过 `StageEnvironmentLightingComponent` + 环境贴图**。
   没有"环境光强度"这种标量可以直接设；平行光再多也照不到背光面与朝下的面。
4. 走**自定义着色器图**的实体（本项目的地形）**不吃**场景光：同一帧 A/B 里地形区逐像素差 `0.00`。
   给地形做昼夜必须改地形着色器本身，不能靠加灯。

**证据**（模拟器 6.1.9，地表 Stage，`surface world sun on|off` + 截图逐块求差）：

| 检查 | 读数 |
| --- | --- |
| 日志 | `SURFACE-WORLD: 太阳平行光 方向=(−0.595,0.707,−0.382) 强度=1999.9 色=(1.00,0.94,0.91) 可见=true 仰角=45.0°` |
| 船身受光面区域均值 | **+12.63**（左）/ **+15.03**（右） |
| 单像素最大差 | `(59,27,5) → (249,240,206)`，**+201** |
| 天空（顶部行） | `0.00` |
| 地形区 | `0.00`（自定义着色器，预期不吃场景光） |
| 机腹（法线朝下） | **10.5 → 10.5**，与关灯完全相同 |

**影响**：

1. "物体暗"要先分清是**缺方向光**还是**缺环境光**：朝下的面、背光面只能靠环境光。
   用提高平行光强度去补背光面，只会把受光面烧白。
2. 一个 Stage 里灯是**场景级**的：两盏平行光会叠加，做"太阳 + 补光"要注意总量。
3. 地形 / 天空这类自定义着色器实体的明暗与场景灯无关 —— 想统一光照必须把光源参数
   作为 uniform 喂进着色器，而不是再加一盏灯。

**档位**：`模拟器已验证`；`未验证`：真机是否同行为。

### 7.6.1 环境光 / IBL 的可用形态与三个坑（2026-11-24，`模拟器已验证`）

项目已在 `surface/adapter/SurfaceAmbientRig` 里接上环境光，走的就是 7.6 §3 那条唯一通道。

**可用形态**（`javap` 核对过 `core-6.2.8`）：

```kotlin
// 1) 等距柱状图 + 生成器 → cubemap
val option = ImageBasedLightingGenerationOption().apply {
    name = "任意"
    textureEncoding = TextureEncoding.SRGB      // 与写入字节一致（写 sRGB 编码后的字节）
    colorSpace = TextureColorSpace.SRGB
    desiredCubemapFaceSize = 32                 // 环境光是低频项，32 面够
    sampleQuality = ImageBasedLightingSampleQuality.FAST
}
val tex = TextureResource.load(pngPath, LoadType.FROM_STORAGE, option)

// 2) 挂到 Stage 里的任意一个实体上（组件是场景级的，位置不影响结果）
entity.components.set(
    StageEnvironmentLightingComponent(ImageBasedLightSource.Single(tex), intensityExponent = 7f),
)
```

**三个坑**（都是实测，不是猜测）：

| # | 坑 | 证据 | 结论 |
| --- | --- | --- | --- |
| 1 | **等距柱状图有硬下限 `128×64`** | `64×32` 加载直接失败：`INVALID_ARGS: Equirectangular map size insufficient. Minimum required dimensions: 128x64` | 需求侧写"低频几张像素就够"之前先看这条；低于下限不是"糊"，是**加载不出来** |
| 2 | **`intensityExponent` 是强增益（数量级），`1.0` 不是中性值** | 同一场景扫值，船体掩码均值（不挂组件 = `15.58`）：`0→3.13`、`1→3.14`、`2→3.53`、`4→4.64`、`6→10.14`、`7→17.93`、`8→31.29` | 想"和默认差不多"要取 **7 左右**；取 1 会把整个 Stage 压黑 |
| 3 | **挂上组件是"替换"平台默认环境光，不是叠加；且摘掉后重挂同一实例不生效** | 指数 1 时上方天空带从 `12.91` 掉到 `0.07`；`env off → on` 复用同一 `StageEnvironmentLightingComponent` 后画面逐像素差 `0.000`，按参数**重建**后相同参数两次打开差 `0.000`（一致） | 关灯再开必须重建组件与贴图；调光也走重建，不要只改 `intensityExponent` 字段 |

**影响**：

1. 这一层对环境光**也**作用于天空穹顶（穹顶是 PBR 实体）：指数调低会把穹顶一起压黑，
   所以"穹顶亮度"与"物体环境光"在当前 API 下是**耦合**的，不能分别调。
2. 走自定义着色器的实体（地形）**不吃** IBL：指数 0→8 整段扫过，地形区恒 `212.07`。
3. 昼夜口径可以靠**贴图内容**表达（同一指数，白天贴图亮、夜面贴图暗），不必每帧调指数；
   夜面若低于可见阈值，直接摘组件比挂一张全黑贴图省采样。
4. **贴图的上下半球是两个独立旋钮**：上半球喂"朝上的面"（穹顶 / 甲板），下半球喂"朝下的面"（机腹 / 船底）。
   所以"机腹不够亮"和"穹顶太亮"不是同一个问题：抬 `intensityExponent` 会一起变，
   只改下半球内容才会只影响朝下的面。**下半球份额的可调性已实测**（2026-11-24 深夜，
   `changes/2026-11-24-surface-ambient-light.md` §2.7）：把下半球份额从 `0.22` 扫到 `0 / 0.5 / 0.9`，
   机腹亮度 `1.56 / 14.17 / 29.00 / 46.79`，**同一帧里穹顶只动 `+0.22%`、地形逐像素不变**
   ⇒ 下半球份额是"只抬朝下的面"的有效旋钮，且响应近似线性（`1.6 + 50.3 × 份额`）。
   对 `0.22` 这一档而言，机腹的 `89%` 环境光来自下半球 —— 之前"蓝偏像上半球渗过来"的猜测**被推翻**；
   蓝偏的真正原因是**下半球的内容本身是天空色乘系数**，不是地面反照率色（抬份额只会更蓝）。
   **此后已改成地形底色着色**（见下面第 5 条），这一段是当时的归因结论，不是现行模型。
   `0` 档机腹 `1.56` 低于不挂组件的 `11.21`，再次印证「替换而非叠加」。
   本项目据此把产品份额定为 **`0.40`**（机腹 `24.12/255`、整船 `26.59`、穹顶 `+0.08`），
   见 `changes/2026-11-24-ground-bounce-default.md` —— 平台事实与本项目取值分开放，改值不影响本节结论。

5. **贴图的上下半球色相会被如实应用**：把下半球从"天空色 × 份额"（`(126,136,152)` 蓝）改成
   落点地形底色（`(147,134,117)` 暖沙）后，机腹均值 `(17.1,25.0,36.2) → (23.5,24.5,23.7)`、
   蓝/红 `2.12 → 1.01`，而同批帧**穹顶亮度 `210.22 → 210.18`（上半球没动）**。
   读数从设备内 `cache/surface-ambient-equirect.png`（`128×64`）直接读像素得到：
   行 `0` `(86,94,105)`、行 `30` `(169,183,203)`、行 `33/63` `(147,134,117)`。
   这同时是"行 0 = 天顶"的**间接证据**（若上下翻过来，改的该是穹顶那一侧）。

6. **夜面气辉底色高于可见阈值 ⇒ 环境光夜里仍然挂着**（2026-11-24 深夜，`模拟器已验证`）。
   有大气的天体夜面底光取气辉 `(0.140, 0.160, 0.200)` 线性（亮度 `0.1586`），远高于本项目
   自己定的可见阈值 `0.004` ⇒ `StageEnvironmentLightingComponent` **不会**在夜里自动退场，
   它只是变暗。推论：**"夜里要不要给某一半球光"必须由调用方显式决定**，
   不能指望"天黑了组件自己就没影响"。本项目的做法是把下半球份额再乘一次直射份额
   （`changes/2026-11-24-night-bounce-cutoff.md`）；平台侧没有"按昼夜自动切换贴图"的开关。

**档位**：`模拟器已验证`（2026-11-24）；`未验证`：真机、等距柱状贴图的上下方向语义
（本项目取"行 0 = 天顶"；已有上述间接证据，但**没做翻转反证** —— 天空色上下对称度高，
翻过来仍像"能用"，要单独验就得造一个上下明显不同的贴图）。

---

### 7.7 `SceneCaptureComponent`（离屏相机捕获）—— 模拟器已验证（2026-12-02）

平台**有**离屏渲染入口，只是入口藏在 `SceneCaptureComponent` 里。它不是 `CameraComponent`
（那个确实没有），而是一个挂在实体上的"第二台相机 + 离屏贴图"组件：相机位姿由**实体变换**给出，
输出写进一张渲染贴图，贴图可以当 `UnlitMaterial.setBaseColorTexture` 用。

#### 事实

| # | 事实 | 证据 |
| --- | --- | --- |
| F1 | 默认值就是望远镜要的那套：`filterMode=INCLUDE_RENDER_LIST_ONLY`、`cameraPoseMode=ENTITY_TRANSFORM`、`captureMode=LOOP`、`captureIntervalSeconds=0.33` | 新建组件后读 getter（`ST-TELESCOPE-P0` 日志） |
| F2 | 只有四个 setter 是 Kotlin `internal`（字节码 `public`）：`setFilterMode` / `setCameraPoseMode` / `setCaptureMode` / `setCaptureIntervalSeconds`。产品若恰好用默认值，**一个反射都不用** | 编译期报 `Unresolved reference`；反射调用成功 |
| F3 | 公开可用的方法：`setPerspectiveCameraParameters(fovDegrees, aspect, near, far)`、`setOrthographicCameraParameters`、`setColorRenderTarget(texture)`、`setDepthRenderTarget`、`addEntityToRenderList(entity, includeChildren)`、`removeEntityFromRenderList`、`clearRenderList` | 字节码 + 运行时调用成功 |
| F4 | `setColorRenderTarget` **要求组件已经在实体上**：先 `captureEntity.components.set(capture)` 再调，返回 `true`；反过来返回 `false`（且此后不会再成功） | 两轮实测对比（2026-12-02 第一轮 `colorTarget=false`） |
| F5 | `setPerspectiveCameraParameters` **真的生效**：同一个 0.6 m 白块（1.5 m 外）在 60° 面板里占 `15 583 / 384 843 = 4.1%`，在 20° 面板里占 `152 699 / 301 860 ≈ 51%` 并被贴图边缘裁掉；面积比 `≈12×`（理想 `(60/20)² = 9×`，20° 面板右侧约 1/4 在屏幕外，可见部分偏向标记本身） | 截图 `artifacts/p0_final.png` 两块面板 |
| F6 | 相机前向 = **实体的局部 +Z**（和四边形"法线朝 +Z 面向观察者"同一套约定）。场景前向是 −Z ⇒ 捕获实体要绕 +Y 转 180° 才朝前看 | 恒等旋转时画面里没有前方 1.5 m 处的白块；转 180° 后白块入画 |
| F7 | 捕获**只画虚拟实体，不画透传的真实房间**。`INCLUDE_RENDER_LIST_ONLY` 与 `INCLUDE_ALL_IN_CONTAINER` 两张面板像素统计完全一致（红 384,742 px 两轮相同） | 同一次运行 A/B |
| F8 | 背景色会被写进贴图（纯红 / 纯绿各自出对应颜色），因此"纯背景色"可用来区分"没渲染（黑）"与"渲染了但没东西" | 同上 |
| F9 | 每帧代价在模拟器上**测不出来**：两张 256²、LOOP 0.33 s 捕获开着与关着，`FRAME` 间隔中位数都是 `50 ms`；进程 `%CPU` 采样 OFF 80.7–119 / ON 70.3–103（区间重叠，噪声大于信号） | 同一台模拟器两轮，各 5 次 `top -n 1` |

#### 证据布置（`debug/probe/telescope/SceneCaptureProbe.kt`，取证后已删）

眼位为原点，圆周 1.5 m 摆 8 个白色 0.6 m 立方（每 45°）；两台捕获实体放在眼位、
绕 +Y 转 180°，视场 60° / 20°；各自把 256² 渲染贴图贴到 0.32 m 四边形上，
并排摆在眼前 0.9 m（左右 ±0.28 m）。另挂一块不过捕获的棋盘格作显示链路对照。

#### 影响

- 望远镜的"放大"可以走**真捕获**（成立），不必只做合成采样；但注意三条边界：
  1. 默认刷新 `0.33 s`（≈3 Hz），改不了（setter internal）⇒ 目镜画面是"每秒 3 帧"，静态天区无感，
     快速扫视会像"抽帧"；
  2. 贴图尺寸由调用方定，512² 是像素预算基准（`docs/plans/2026-11-30-telescope-development-plan.md` §5.3）；
  3. 捕获里只有虚拟实体 ⇒ 星空 / 天体必须显式 `addEntityToRenderList`，且**透传房间不会被拍进去**
     （正好符合"像面盘上不许出现舷窗玻璃、窗框、房间"）。
- 判"捕获通没通"别只看黑屏：`colorTarget` 返回值 + 背景色 + 渲染列表三者要分别记日志。

---

### 7.8 碰撞查询：`rayCast` / `convexCast` / 形状与网格（2026-12-10，`签名已核实`）

> 本条只证明**签名在 6.2.8 里存在**（`javap` 反查 `core-6.2.8.aar`），**没有跑过任何一次查询**。
> 命中字段语义、单次耗时、房间网格建体的代价全部 `未验证`。

| 类 / 方法 | 签名要点 |
| --- | --- |
| `Scene.rayCast` | `(origin: Vector3, direction: Vector3, length: Float, hitMode: CollisionCastHitMode, group: CollisionGroup, referenceEntity: Entity?) : CollisionCastHitResults`（后三个有默认值） |
| `Scene.convexCast` | `(shape: ShapeResource, origin: Vector3, orientation: Quat, direction: Vector3, length: Float, hitMode, group, referenceEntity?) : CollisionCastHitResults` |
| `Entity.getScene()` | 公开方法 ⇒ 不必依赖特定容器就能拿到 `Scene` 去查询 |
| `ShapeResource.Companion` | `createBox(Vector3)` / `createSphere(Float)` / `createCapsule(Float, Float)` / `createConvexMesh(MeshResource)` / `createStaticMesh(MeshResource)`；另有 `offsetByTranslation` / `offsetByRotation` 组合偏移 |
| `MeshResource.Companion` | `createWithMeshModel(MeshModel, BoundingBox, String)` / `createWithRawMesh(RawMesh, String)` / `createBox` / `createCapsule` / `createPlane` … |
| `MeshModel` | 构造函数就是 `(positions: List<Vector3>, triangleIndices: List<Int>, …)` ⇒ **任意三角形都能变成网格** |
| `CollisionComponent` | `(shapes: List<ShapeResource>, material, responseMode: CollisionResponseMode, filter: CollisionFilter, detailLevel)` |
| `Entity.createCollisionShapes(Boolean)` | 给已加载的模型实体按网格直接生成碰撞体 |

**落点（项目侧）**

- 「体积碰撞」不必上物理：鸟是运动学飞行，每帧用 `convexCast` 探一次即可（撞前偏转）。
- 房间网格的三角形项目已经有（`room/adapter/RoomMeshOccluder` 在读 `MeshTrackingManager` 的顶点与索引），
  但整张房间网格建碰撞体太大；优先用支撑面 / 墙面 slab 简化体。
- 家具等虚拟物体用 `createBox` 即可，别给每个物件都挂静态网格。

---

## 8. 待复核（别当成已知）

| # | 项 | 为什么要复核 |
| --- | --- | --- |
| 1 | `Scene.rayCast` / `Scene.convexCast` 的**参数语义与命中字段** | 2026-12-10 已把 6.2.8 的签名补进 §7.8（`签名已核实`），但 `CollisionCastHit` 的字段（距离 / 实体 / 点 / 法线）、`CollisionCastHitMode` 与 `CollisionGroup` 的取值语义、单次查询耗时**仍未实测** |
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
