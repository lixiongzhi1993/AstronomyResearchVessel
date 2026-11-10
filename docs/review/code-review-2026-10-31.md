# 代码审查：编程规范与架构合规（2026-10-31）

审查对象：`app/src/main/java/com/spacetraveler`（62 个文件 / 13 150 行）、
`app/src/test`（15 个文件 / 2 175 行 / 122 个用例全通过）。

审查依据：`.cursor/rules/` 下 6 条规则
（`modular-decoupling`、`coding-standards`、`research-before-decide`、
`asset-sourcing`、`algorithm-provenance`、`skill-triggers`）。

审查方式：静态阅读 + 跨包 import 图 + 命名/注释扫描脚本 + 构建与单测实跑。
**未做**真机验证与性能测量，本文不含任何性能结论。

---

## 0. 结论

| 维度 | 结论 | 主要问题 |
| --- | --- | --- |
| 单一所有者 / 异步纪律 | ✅ 合规 | 未发现 `GlobalScope` / `runBlocking` / `join` / 跨模块持锁 |
| 外部等待的超时与降级 | ✅ 合规 | 房间扫描、贴图、平面补齐都有超时与降级分支 |
| 命名 | ✅ 合规 | 无 `data1` / `temp` / `foo` / 拼音；单位后缀（`M` / `M2` / `Rad`）用得一致 |
| 注释质量 | ✅ 优于一般水平 | 几乎每个声明都写了「为什么」；少量公开函数缺 KDoc |
| 模块切分（按能力 vs 按技术层） | ⚠️ 部分违规 | `window/` 下 6 个子包全是技术层切分 |
| 依赖方向 | ❌ 违规 | `room/`、`universe/` 直接持有 SDK 类型；`window/ui ⇄ tablet/ui` 循环依赖 |
| 调试/产品隔离 | ❌ 违规 | 3 个演示开关在生产构建里是 `true`；默认窗口有未加开关的调试控件 |
| 算法与资产留痕 | ⚠️ 部分 | 星表/银河全景有 `SOURCE.md` 但不在资产同目录；生成算法未标「自研」 |

一句话：**代码质量本身很好（命名、注释、单一所有者、单测覆盖都达标），
但「谁依赖谁」这一层已经出现实打实的违规，而且有调试代码漏进产品路径。**

---

## 1. P0：必须先修

### P0-1 三个演示/诊断开关在生产构建里是 `true`

| 开关 | 位置 | 当前值 | 后果 |
| --- | --- | --- | --- |
| `DEBUG_MULTI_PORTHOLE_LAYOUT` | `window/demo/MultiPortholeLayout.kt:343` | **true** | 每局都在房间里摆出 6 扇测试舷窗 |
| `DEBUG_FLOATING_GLASS_SAMPLE` | `window/demo/MultiPortholeLayout.kt:346` | **true** | 额外一扇悬浮对照窗 |
| `DEBUG_AIM_GALAXY_CENTER` | `universe/GalacticAim.kt:118` | **true** | 星空朝向**不是真实天空**（注释自己写着「交付前必须置回 `false`」） |

`DEBUG_MULTI_PORTHOLE_LAYOUT` 的注释也写着「验证完这一轮就置回 `false` ——
它会直接改注册表，不属于玩家可见的产品流程」，但仍是 `true`。

### P0-2 调试开关散落在 8 个文件，`DebugSwitches` 的「单一入口」承诺失效

`debug/DebugSwitches.kt` 的类注释写：

> 单独放在一个文件里，是为了让"哪些变量只是为了调试"一目了然 —— 上线前搜这个类即可。

实际有 **10 个编译期开关**分布在 8 个文件：

```
window/demo/MultiPortholeLayout.kt      DEBUG_MULTI_PORTHOLE_LAYOUT / DEBUG_FLOATING_GLASS_SAMPLE
universe/GalacticAim.kt                 DEBUG_AIM_GALAXY_CENTER
tablet/PortholeEditorHost.kt            DEBUG_PORTHOLE_EDIT_DEMO / DEBUG_TABLET_UI_TOUR
tablet/TabletAttachmentProbe.kt         DEBUG_TABLET_ATTACHMENT_PROBE
universe/PortalShapeProbe.kt            DEBUG_PORTAL_SHAPE_PROBE
window/probe/MeshRebuildProbe.kt        DEBUG_MESH_REBUILD_PROBE
window/probe/PortholeRenderProbe.kt     DEBUG_PORTHOLE_RENDER_PROBE
Main.kt                                 DEBUG_SKY_DOME_THRESHOLD
```

「搜这个类即可」这条承诺因此不成立，而它正是本轮 P0-1 能漏出去的机制原因。

### P0-3 默认 2D 窗口里有未加开关的调试控件

`content/HomePage.kt:96-128` 渲染了「调试·星空 …%」滑块、一个「关」按钮和
一个「调试：进入场景（可调沉浸度）」按钮，**没有 `BuildConfig.DEBUG` 保护**。
这一页是应用的第一屏，release 包里同样会出现。
旁边的注释已经承认「产品界面上要删掉」。

### P0-4 `window/ui ⇄ tablet/ui` 循环依赖

| 方向 | 证据 |
| --- | --- |
| `window` → `tablet` | `window/ui/PortholeAppScreens.kt:41-50`（10 个 import）、`PortholeHomeWidget.kt:17-19`、`PortholePreview.kt:15` |
| `tablet` → `window` | `tablet/TabletShell.kt:14-16`、`tablet/PortholeEditorHost.kt:28-31`、`tablet/TabletShellState.kt:7` |

被依赖的东西是 `TabletColors` / `TabletMetrics` / `TabletButton` / `TabletGroup` /
`TabletNavBar` 等**设计系统与通用控件**，它们被放在 `tablet/ui` 下，
于是「舷窗应用的页面」必须反向 import「平板的包」。

这条直接违反 `modular-decoupling.mdc`：

- 「禁止反向依赖」，且
- 验金石「删掉这个新模块，其他模块还能编译吗」—— 删掉 `tablet/`，
  `window/ui` 三个文件立刻编译不过。

---

## 2. P1：应修

### P1-1 领域层直接持有 SDK 类型

规则原文：「领域层不得 import `com.pico.spatial.*`。SDK 类型必须在适配层转成
本项目自己的数据类型再往外传。」

实际情况（62 个文件里 40 个 import 了 `com.pico.spatial`）：

| 包 | 违规内容 |
| --- | --- |
| `room/` | `RoomScan.kt:4-10` 同时 import `PlaneTrackingManager` / `MeshTrackingManager` / `PlaneAnchor` / `MeshAnchor` / `SemanticLabelType`；`WallPlane.center: Vector3`、`HorizontalSurface.center: Vector3` 等模型字段都是 SDK 类型 |
| `universe/` | `Starfield.kt`、`StarPointMesh.kt`、`PortholeSpace.kt` 等直接构造 ECS 实体与材质 |

**副作用已经出现**：`room/RoomScanSnapTest.kt:3` 与 `universe/GalacticAimTest.kt:3`
这两个"纯 JVM 单测"也 import 了 SDK 的 `Vector3`。它们能跑（`Vector3` 是无 Android
依赖的纯数据类），但领域单测与 SDK 版本绑定了 —— 换 SDK 版本时单测跟着一起坏。

对照：`window/shape`、`window/model`、`window/session`（几何、模型、状态机、注册表）
**一个 pico import 都没有**，这是本项目做得最正确的一层，也正是 `modular-decoupling`
第四节想要的形态。

### P1-2 `window/` 按技术层切分

```
window/model(1) window/session(4) window/shape(6) window/render(7) window/ui(6) window/probe(2)
```

规则明确禁止 `managers/` `utils/` `models/` 这类技术层目录，因为「这些目录会变成垃圾桶」。
现在的实际后果：

- `window/ui/PortholeEditorState.kt`（426 行）是**状态机**（形状选择、尺寸、旋转、
  新建/叠加、确定/取消、融合、复制、边框），却放在 `ui/` 下；
  它没有任何 Compose 依赖，被 `window/ui/PortholeEditorStateTest.kt` 直接单测 ——
  即它其实是领域/应用层代码，只是目录名写错了。
- `window/ui/` 里同时有 1121 行的页面文件、17 行的 `PortholePage` 导航枚举、
  79 行的文案映射、117 行的预览绘制，职责跨了 4 类。

### P1-3 `window/ui/PortholeAppScreens.kt` 1121 行承载 6 个页面

文件内顶层 `@Composable`：

```
PortholeApp / PortholeAppLoading
PortholeOverviewPage / CurrentObjectCard
PortholeShapePage / ShapeChoiceTile / drawShapeGlyph
PortholeFramePage / ThicknessTile / ColorSwatchTile
PortholeSavePage / SaveStepStrip / SaveExplanation
PortholeListPage / RecordRow
PortholeCopyPage / RealRecordRow
PortholeScaffold / PreviewPanel / LabeledSlider / EmptyStateCard
```

触发 `modular-decoupling.mdc` 的重构信号第一条：「一个文件承担了两个以上不相关的能力」。
六个页面之间唯一的共享物是 `PortholeScaffold` 与几个 tile —— 拆成
`page/OverviewPage.kt` 等六个文件 + 一个 `widgets/` 是机械操作，风险低。

### P1-4 生产流程无条件执行探针

`content/UniverseStage.kt` 里四个探针**没有开关**，每次进 Stage 都跑：

| 行 | 调用 | 开销 |
| --- | --- | --- |
| 122 | `probePlaneAnchors()` | `PlaneTrackingManager.start()` + 最长 15 s 轮询 |
| 126 | `probeMeshAnchors()` | `MeshTrackingManager.start()` + 轮询 |
| 147 | `probeControllerTracking()` | 新建 `ControllerTrackingProvider`、start/stop、`delay(1000)` |
| 235 | `probePortalMaterial()` | 创建材质做实验 |

`universe/PlaneProbe.kt:15` 自己的注释写着：「用完记得看日志，
**不要把这个函数留在正式流程里**（它只是能力探测）」。

同一文件还按开关挂了另外 4 个探针（`DEBUG_*_PROBE`，默认 `false`）——
即"有开关的探针"和"没开关的探针"两种写法并存，后者是漏的。

### P1-5 注释与代码矛盾（`BuildConfig` 并不存在）

`Main.kt:62` 的 KDoc 写「只在 `BuildConfig.DEBUG` 生效」，
但工程**没有开 `buildFeatures.buildConfig`**（`content/HomePage.kt:50-51` 的注释已说明这一点），
真实判据是 `ApplicationInfo.FLAG_DEBUGGABLE`（`HomePage.kt:53-54`）。

行为上两者等价（都是"仅调试包"），但注释指着一个不存在的符号，
下一个人照它写会编译不过。`coding-standards` 明确要求注释与代码矛盾时把注释改对。

---

## 3. P2：可延后

| # | 问题 | 位置 | 说明 |
| --- | --- | --- | --- |
| P2-1 | `addListener` 没有对应的 `removeListener` | `window/session/PortholeRegistry.kt:31` | 当前靠 `PortholeScene.attachedRegistry` 保证只订阅一次；一旦场景重建（换房间）就会重复订阅、旧场景被强引用 |
| P2-2 | `frontPlaneId!!` | `window/render/RoomSurfaceFrames.kt:126` | 已知非空但用了 `!!`；把 `frontWall?.let{...}` 改成 `if (frontWall != null)` 内的局部变量即可消掉 |
| P2-3 | `room/RoomScan.kt` 792 行，几何算法与 SDK 适配混在一个文件 | `room/RoomScan.kt` | 与 P1-1 一起改：把 `fromSense` / `fromMesh` / `senseRoomScan` / `meshRoomScan` 移到适配层 |
| P2-4 | `normalizedOrZero()` 捕 `Throwable` | `room/RoomScan.kt:772-777` | 意图是接住 `normalize()` 的零向量异常，捕 `IllegalArgumentException` 更准确 |
| P2-5 | 两个 `describe()` / `toCentimeters()` / `TabletFooterNote` / `TabletHairline` / `TabletButtonStyle` 缺 KDoc | `room/RoomScan.kt:779,785,790`、`window/render/PlaneFrame.kt:174`、`tablet/ui/TabletWidgets.kt:172,260,291` | 都是小函数，但规范要求「每个声明都要有注释」 |
| P2-6 | `PANEL_SURFACE_OFFSET_M` 里内联 `0.001f` | `tablet/SettingsTablet.kt` | 1 mm 浮出量应提炼成有名字的常量 |
| P2-7 | 资产与 `SOURCE.md` 不同目录 | `app/src/main/assets/stars/milkyway_equirect_2048.jpg` ↔ `tools/eso/SOURCE.md` | 规则要求「与资产同目录放一行 SOURCE.md」；单独拷走 assets 目录会丢署名义务 |
| P2-8 | 生成算法未标「自研」 | `window/shape/PolygonUnion.kt:63-90` | ADR-0006 §3.5 已说明是自研二维几何（档 0 合规），但文件头没写「算法名称 / 来源 / 许可 / 日期」四项 |
| P2-9 | `RoomScan` 的 `halfWidth` / `halfHeight` 没有单位后缀 | `room/RoomScan.kt:47,49`、`room/HorizontalSurface.kt:51,52` | `window/model` 里用的是 `halfWidthM`；同一份数据两种命名风格 |
| P2-10 | 新增第二个应用要改 3 处 | `tablet/ui/TabletApps.kt:21`、`TabletShell.kt:66-70`、`TabletHomeScreen.glyphOf` | **已知且已在注释里明确接受**（「不要提前搭插件系统」），符合规则「只为已出现的第二个实现抽接口」。到第二个应用时再改成注册表 |

---

## 4. 做得好的地方（不要改坏）

| 项 | 证据 |
| --- | --- |
| 单一所有者执行到位 | `PortholeRegistry` 类注释写明「唯一写者」，`PortholeScene` 只读快照；`TabletShellState` 的 `route` / `portholePage` 都是 `private set` |
| 几何层完全脱离 SDK | `window/shape` 6 个文件、`window/model`、`window/session` 零 pico import，全部可 JVM 单测 |
| 异步纪律 | 全仓 0 处 `GlobalScope` / `runBlocking` / `Thread.sleep` / `join` |
| 超时与降级成对出现 | `meshRoomScan()` 拿不到网格 → 降级 `senseRoomScan()` → 再拿不到 → 返回空扫描并打日志，不是假房间 |
| 注释写「为什么」 | 例：`SettingsTablet.kt` 里记录 `createBox` 半尺寸这个坑时，把标定数据一并写进去；`RoomScan.kt:420-422` 记了「网格 ~2 s、平面 ~5 s，同刻只取一次是空」 |
| 单测覆盖 | 122 个用例、15 个文件，覆盖并集/边框带/三角化/凸包/编辑会话/融合规划/渲染几何约定/导航状态机/文案 |
| 决策留痕 | 7 份 ADR，每条关键取舍都有「代价」与「不做什么」小节 |

---

## 5. 建议的修复顺序

1. **P0-1 + P0-2**：把 10 个编译期开关全部收进 `debug/DebugSwitches.kt`（或 `debug/BuildFlags.kt`），
   并把三个 `true` 置为 `false`。这一步只改常量与 import，不动逻辑，可单独提交。
2. **P0-3**：`HomePage` 的调试块用 `FLAG_DEBUGGABLE` 判断包起来
   （工程没开 `BuildConfig`，沿用 `HomePage.kt:53-54` 已有写法），顺手改掉 `Main.kt:62` 的错误注释（P1-5）。
3. **P0-4**：把 `TabletColors` / `TabletMetrics` / `TabletWidgets` / `AppIconTile` 提到
   中立的 `ui/kit/`（或 `design/`），`tablet/ui` 与 `window/ui` 都只依赖它。
   这一步消掉循环依赖，且**不需要改任何页面代码的逻辑**，只改 import。
4. **P1-4**：给 4 个无条件探针加上开关，默认 `false`。
5. **P1-3**：按页面拆 `PortholeAppScreens.kt`（6 个文件 + 1 个 widgets 文件）。
6. **P1-1 / P1-2**：这两条要动类型与目录，属于结构性重构，需要先定方案（见下）。

### P1-1 与 P1-2 需要决策，不要直接动手

这两条的改法不止一种，代价差别很大：

| 方案 | 做法 | 代价 | 收益 |
| --- | --- | --- | --- |
| A（最小） | 只把 `RoomScan.fromSense` / `fromMesh` / 两个 `scan` 函数移到 `room/adapter/`，模型仍用 `Vector3` | 半天；不动任何调用方 | 满足「适配层是唯一碰 SDK 的地方」，但模型字段仍是 SDK 类型 |
| B（彻底） | 新增 `math/Vec3`，`room/` 与 `universe/` 的模型改用 `Vec3`，适配层做转换 | 约 200 处 `Vector3` 引用、22 个文件 | 领域层真正与 SDK 解耦，单测不再依赖 BOM 版本 |
| C（不动，只记录例外） | 在 `modular-decoupling.mdc` 里补一条「`Vector3` 视作数学值类型，不算平台类型」 | 一行 | 成本最低，但绕过了规则 |

`window/model` 的注释里已经写过「不允许出现 `Vector3` / `Quat` 这类平台类型」，
说明项目内部对这条规则是认真的；`room/` 与 `universe/` 只是还没跟上。
因此建议 **B**，但它是本轮唯一需要成批改动调用方的项，应先单独排期。

---

## 6. 修复记录（本轮已落地）

> 上半部分是**审查当时的快照**，保持原样以便对照；本节记录实际做了什么。
> 验证口径：`./gradlew :app:testDebugUnitTest :app:assembleDebug` 通过，
> **16 个测试类 / 127 条用例全绿**（比审查时多 5 条：新增 `math/Vec3Test`）。
> 仍然**没有**真机验证与性能测量，本节也不含性能结论。

| 项 | 状态 | 落点 |
| --- | --- | --- |
| P0-1 / P0-2 | ✅ 已修 | 10 个开关收进 `debug/DebugSwitches.kt` 单一入口；3 个演示开关默认 `false` |
| P0-3 | ✅ 已修 | `content/HomePage.kt` 的调试块包在可调试判断里；`Main.kt` 的错误注释已改 |
| P0-4 | ✅ 已修 | 新增中立包 `design/`（`DesignTokens` / `DesignWidgets` / `WidgetCard`），`window` 与 `tablet` 都只单向依赖它，循环依赖消失 |
| P1-1 | ✅ 已修（方案 B） | 新增 `math/Vec3`（纯 Kotlin）与 `platform/VectorBridge`（`Vector3 ⇄ Vec3` 唯一换算处）；`quatFromTo` 迁到 `platform/QuatMath`，`math/` 不再碰 SDK |
| P1-2 | ✅ 已修 | `window/ui` 拆成 `window/pages`（页面与骨架）+ `window/editing`（编辑器状态机与文案）；`render` / `probe` / `demo` 保留（分别是渲染适配层、调试探针、调试布置，不是垃圾桶） |
| P1-3 | ✅ 已修 | `PortholeAppScreens.kt` 1121 行 → 12 个文件，单文件最大 209 行 |
| P1-4 | ✅ 已修 | 4 个无条件探针收进 `DEBUG_SENSE_PROBES`（默认关） |
| P1-5 | ✅ 已修 | 随 P0-3 一起改 |
| P2-1 | ✅ 已修 | `buildRoomSurfaces` 里 `frontPlaneId!!` 改成显式非空判断 |
| P2-2 | ✅ 已修 | `PortholeRegistry.removeListener()` 补齐（成对注册/反注册，幂等返回 Boolean） |
| P2-4 | ✅ 已失效 | `normalizedOrZero()` 捕 `Throwable` 的写法随 `Vec3` 删除：`Vec3.normalized()` 对零向量返回 `ZERO`，不抛异常（`Vec3Test` 钉住这条契约） |
| P2-5 | ✅ 已修 | `describe()` / `TabletFooterNote` / `TabletButtonStyle` 补齐 KDoc |
| P2-6 | ✅ 已修 | `SettingsTablet` 的 1 mm 浮出量提炼成 `PANEL_SURFACE_CLEARANCE_M` |
| P2-7 | ✅ 已修 | 新增 `app/src/main/assets/stars/SOURCE.md`（与资产同目录，单独拷走 assets 也不丢署名义务） |
| P2-8 | ✅ 已修 | `PolygonUnion.kt` 文件头补「算法名称 / 来源档位 / 许可证 / 日期 / 参数表位置」 |
| P2-9 | ⏸ 未做 | `halfWidth` → `halfWidthM` 的重命名要改 15 个文件约 90 处（且现有 `halfWidthM` 会被误伤成 `halfWidthMM`），属于纯命名收益、回归风险不成比例；留作独立提交 |
| P2-10 | — 接受 | 维持「不为第二个实现提前搭注册表」的现状 |

### 结构变化（当前形态）

```
math/            Vec3（纯 Kotlin，零 pico import）
platform/        VectorBridge（Vector3 ⇄ Vec3）、QuatMath（quatFromTo）、应用与启动
room/            RoomScan / WallPlane / HorizontalSurface（模型，零 pico import）
room/adapter/    MeshRoomScan、PlaneHorizontalSurfaces、RoomScanSources（唯一碰 sense 的地方）
window/pages/    应用外壳、页面骨架、6 个页面、预览、主屏小组件、页面枚举、数字格式
window/editing/  PortholeEditorState（状态机）、PortholeTexts（文案）
window/render/   PlaneFrame（Vec3）等渲染适配层，仅在 ECS 边界 toVector3()
```

验收方式（可复跑）：

```powershell
rg -l "com\.pico" app/src/main/java/com/spacetraveler/math `
                   app/src/main/java/com/spacetraveler/room/*.kt `
                   app/src/main/java/com/spacetraveler/window/shape `
                   app/src/main/java/com/spacetraveler/window/model `
                   app/src/main/java/com/spacetraveler/window/session
# 期望：只命中注释里提到 com.pico 的文件（Vec3.kt 的规则引用），没有 import
```
