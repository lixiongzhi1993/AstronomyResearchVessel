# 降落近域：未实施部分的详细实施方案

- 状态：**方案稿（待下一会话实施）**，不是现行已接线行为
- 日期：2026-11-03
- 上位：[`landing-and-terrain.md`](landing-and-terrain.md)、[`ADR-0003`](../architecture/ADR-0003-space-scale-and-coordinates.md)、[`ADR-0012`](../architecture/ADR-0012-gaze-proxy-lod.md)
- 修改报告指针：[`changes/2026-11-03-landing-prep-all-bodies-p0-s2.md`](../changes/2026-11-03-landing-prep-all-bodies-p0-s2.md)
- 算法来源纪律：只引用**公开论文 / 公开工程笔记 / 本项目自研**；禁止逆向 SpaceEngine 或任何商业客户端（见 `algorithm-provenance.mdc`）

---

## 0. 当前落地对照（2026-11-03 代码事实）

| 能力 | 状态 | 证据路径 |
| --- | --- | --- |
| 全体天体类型**允许降落**（门控） | ✅ 设计已定；逼停对主星+行星生效 | `SurfaceProximity`、Host `SURFACE-GATE`、`landing-and-terrain.md` §11 #8 |
| P0 眼外钳制 | ✅ 已接线（2026-11-03 改为**推远球心** + **窗平面间隙**） | `CelestialDepthCompression.placementOf`：`d_c = max(压缩距, c/(1−sinθ))`、`R_c = sin(θ)·d_c`；`c` 必须 ≥ **眼睛到窗平面** + 0.35 m（`PortholeSpace.windowPlaneDistanceM`）。`clampOutsideEye` 只留作缩半径兜底 |
| P0 表面刷回 + 强制退超巡 | ✅ 已接线 | `SurfaceProximity` + `PortholeEditorHost.advanceSystemCruise` |
| 干扰范围内**禁止升档** | ✅ 已接线（2026-11-03；判据由高度改为角径） | `SurfaceProximity.blocksUpshift(半角, 锁存)`（进 72.5° 锁、退 60° 解锁）+ `TierController.advance(upshiftBlocked)` + `FlightSession.setUpshiftLocked` |
| S2 行星 T1 `SphereProxy` | ✅ 组合根已接线（2026-11-03 修结构缺陷） | `PortholeSpace.updatePlanetSphereProxies`（θ≥12°）；原实现被「中心体 <2° 就整表 impostor」的早退分支挡死，现已解耦 |
| 主星近域视觉仍为星体三层 | ✅ 有意保留 | `showCenterBodySphere` / `StarLayer`（类型登陆视觉未做） |
| 注视锥 LOD（ADR-0012） | ✅ 已接线（2026-11-03） | `surface/GazeConeLod.kt` + `PortholeSpace.isPlanetInsideWindowGazeCone`：锥轴 = **每扇窗的外法线**，逐窗成员资格、±2° 回滞、0.4 s 最短停留；`landing-and-terrain.md` §10.3 |
| 分类型登陆视觉（岩质/气巨/恒星/致密） | ✅ 四档已接线（2026-11-03；2026-11-23 接触面改口径） | `surface/LandingVisualProfile.kt` + `universe/PlanetLanding.kt`：岩质 / **流体层顶 10 bar** / 光球 / 吸积盘四档；气巨·冰巨最低带 = `LandingVisualProfiles.fluidTop`（**不是** 旧 `× 1.02` 云顶）、禁位移；T1 条带壳与 T2 共用 `celestial` 气巨公式（2026-11-16 起，旧 `bandBrightness` 已删）。**未做**：恒星观光带、大气辉光壳、冰巨独立色板 |
| T2 曲壳带 | 🔶 窗面贴图已实现（2026-11-03） | `surface/SurfaceView.kt` + 三种 painter；**不是** §4.2 的环带网格，取舍未拍板（`landing-and-terrain.md` §10.2） |
| T3 流式地形 + 解析碰撞 | ❌ 域层 S3 有网格生成；无组合根 / 无 streamer | S3 ✅ 几何；S5/S6 ❌ |
| T4 落地 5 m / 出舱 | ❌ 未做 | S7 |
| 模拟器飞近人眼验收 P0+S2 | ⚠️ 判据已验、人眼未验 | 三条读数已实测（贴星面：物理 87.40°、渲染 27.7°、眼净空 4.82 m > 眼到窗 4.47 m，见 `handover/handoff-2026-11-03.md` §9.3）；窗内观感与真实拖杆链路未验 |

**下一会话不要重做已 ✅ 项**；从 §1 起按阶段推进。每阶段结束必须能单独验收，再开下一阶段。

---

## 1. 阶段 V：P0+S2 模拟器验收（0.5–1 天，无新架构）

### 1.1 目标

证明「飞近不穿模、强制退超巡、行星变真球」在运行时发生，而不只是单测绿。

### 1.2 步骤（可判定）

1. `assembleDebug` → `adb install -r`；产品开关保持 `DEBUG_*=false`，必要时临时加日志开关。
2. 跃迁到有 ≥2 颗行星的系；超巡朝一颗行星飞。
3. 日志断言（缺一不可）：
   - `SURFACE-GATE: 强制退出超巡` 在天体**物理半角**达到 `CRUISE_EXIT_HALF_ANGLE_DEG = 72.5°` 前或当时出现
     （旧文案是"高度进入 `FORCE_SUBLIGHT_ALTITUDE_AU`"，那个常量已删除）；
   - 穿模时出现「表面刷回」分支；
   - `PORTHOLE-SPACE` / 代理相关日志显示行星代理实体可见（或 `ModelComponent` 可见性翻转为 true）。

   > **2026-11-03 已补**：`PORTHOLE-SPACE: 行星球面代理 激活=N …` 是变化沿日志，
   > 含天体 / 细分 / 显示半角 / 渲染距 / 渲染半径。稳态不重复打印，看不到不代表没激活。
4. 人眼（模拟器）：半角越过 ~12° 后行星由圆面变为有大陆色斑的球；继续靠近不出现「在球内看背面」。
5. 结果写入知识库或本文件「验证」表，档位只能是 `模拟器已验证` / `未验证`。

### 1.3 失败时的退路

| 症状 | 优先查 |
| --- | --- |
| 从不退超巡 | Host 是否每帧走 `advanceSystemCruise`；`surfaceAltitudeAu` 符号 |
| 退档但仍穿模观感 | `clampOutsideEye` 是否被后续 `setRenderPlacement` 覆盖；行星代理 scale 是否用压缩后半径 |
| 从不出现代理 | `sky.halfAngleDegrees` 是否被 `MAX_HALF_ANGLE` 卡住；`SurfaceBandSpec.T0_T1_BOUNDARY_DEG` |
| 行星角径很大但仍是贴片 | 检查 `updateCruiseSkyBodies` 是否走了「中心体角径 < 2° → 整表 impostor」的早退分支（2026-11-03 已修：行星代理与中心体的画法解耦） |
| 亚光速顶着球面飞不停 | `session.haltForwardSpeed()` 是否每帧被调用（`surfaceContactLatched` 锁存）；同档 `setTier` 不会归零速度 |

---

## 2. 阶段 G：注视锥 LOD 接线（ADR-0012 落地）

> **状态：已实施（2026-11-03）**。落地后的细节以 [`landing-and-terrain.md`](landing-and-terrain.md) §10.3
> 与 [`ADR-0012`](../architecture/ADR-0012-gaze-proxy-lod.md) §3.1 为准 —— 下面是当初的方案稿，
> 与实现有一处偏差：锥轴是**每扇窗的外法线**，不是"Stage 前向"。

### 2.1 行业依据（对象空间近似，非 GPU FFR）

| 来源 | 结论 | 对本项目的用法 |
| --- | --- | --- |
| Guenter et al., *Foveated 3D Graphics*, ACM TOG 2012 ([PDF](https://www.microsoft.com/en-us/research/wp-content/uploads/2012/11/foveated_final15.pdf)) | 注视点周围高采样、外周降采样；acuity 随离心角近似线性变差；用户研究给出 ~1.32–1.65′/° | **不接眼动**时，用头朝向代替注视点；做**对象级**升降格，不做像素级多层渲染 |
| Patney et al., *Towards Foveated Rendering for Gaze-Tracked VR*, ACM TOG 2016 ([NVIDIA](https://research.nvidia.com/publication/2016-12_towards-foveated-rendering-gaze-tracked-virtual-reality)) | VR 下外周可更激进降质；须防对比度塌陷与闪烁 | 锥外降格要有**回滞**与**最短停留时间**，避免扫视时代理闪烁 |
| 本项目 ADR-0012 | 头朝向代理；禁止 GPU FFR | 唯一权威产品决策 |

> 说明：Guenter/Patney 是**图像空间**注视渲染。一体机 Portal 管线无自定义多分辨率 FB，故移植为「锥内才升 T1+/细档细分，锥外保持 T0 或粗档」。

### 2.2 数据与接口（只新增文件 + 组合根一行）

新建（建议）：

```
surface/GazeConeLod.kt          // 纯函数：方向×半角锥 → 是否「注视优先」
```

```kotlin
/**
 * 头朝向注视锥：判断天体方向是否落在优先锥内。
 *
 * @param headForwardNormalized 头/天球前向（Stage，单位向量）
 * @param bodyDirectionNormalized 天体方向（Stage，单位向量）
 * @param halfAngleRad 锥半角（弧度）；初值 30°，真机再调
 */
fun isInsideGazeCone(
    headForwardNormalized: DoubleVec3,
    bodyDirectionNormalized: DoubleVec3,
    halfAngleRad: Double = Math.toRadians(30.0),
): Boolean
```

回滞选择器（可放同文件）：

- 进入：`angle ≤ halfAngle − 2°`
- 退出：`angle ≥ halfAngle + 2°`
- 与 `SurfaceBandSpec.BAND_HYSTERESIS_DEG` 同量级，避免与换带回滞打架时各自一套魔法数——**共享常量或明确注释同源**。

### 2.3 接线点（最小改动）

| 位置 | 改动 |
| --- | --- |
| `PortholeEditorHost` | 每帧取当前朝向（已有 `headingDirection` / 天球朝向），传入 `updateCruiseSkyBodies` 或单独 `setGazeForward` |
| `PortholeSpace.updatePlanetSphereProxies` | 对 θ≥12° 的行星：锥外 → **不建/隐藏**代理，继续 impostor；锥内 → 现逻辑。细分 4↔5 仅锥内评估 |
| 主星 | 本阶段**不**降格（玩家通常对准主星；且已是真球路径） |

### 2.4 单测清单

- 前向与天体夹角 0° → inside
- 夹角 = 半角 − ε → inside；半角 + ε → outside（无回滞函数）
- 带回滞：从内扫出再扫入不抖
- 非法零向量 → false / 安全降级

### 2.5 验收

- JVM 单测绿
- 模拟器：转头离开行星方向，代理应隐藏或回 impostor；转回头再升格，无每帧闪烁
- 档位：逻辑 `模拟器已验证`；观感阈值真机

### 2.6 明确不做

- ❌ 眼动 SDK / Tobii / 系统 FFR API
- ❌ 改 Portal 分辨率或后处理
- ❌ 把注视开关与 `SURFACE-GATE` 绑同一布尔

---

## 3. 阶段 L：分类型登陆视觉（全体可降落的「看起来不同」）

> **状态：L0 已实施（2026-11-03）**。现行契约见 [`landing-and-terrain.md`](landing-and-terrain.md) §10.1；
> §3.2 的类型矩阵里，**恒星观光带 / 大气辉光壳 / 冰巨独立色板** 仍未做。

### 3.1 产品约束（已拍板）

- **门控**：全部类型可降落（已定）。
- **本阶段只做视觉与近域表现契约**，不做完整 T3 地形差异（地形差异在阶段 T）。

### 3.2 类型矩阵（实施清单）

| `PlanetKind` / 中心类型 | 近域碰撞 | T1 外观策略 | 进入 T2+ 时叙事 | 参考（公开） |
| --- | --- | --- | --- | --- |
| 岩质 / 类地 | 平均球壳 → 后接高度场 | 现有 `SphereProxy` + `TerrainHeightField` 大陆色 | 标准地形 | Michelic 2018 程序化行星管线思路（地形+大气分层） |
| 气巨 | **禁止**落到「硬地表」；改为大气层高度带悬停 | 多层未位移球壳 + 经向拉伸 fBm 色带；外层散射壳 | 「沉入云层」而非着陆腿 | Seed of Andromeda 公开笔记（拉伸噪声做条带）；O’Neil 散射（公开实现） |
| 冰巨 / 冻土 | 同岩质，色板偏蓝白、振幅更低 | 换 `SurfaceColorizer` 色板参数 | 同岩质 | Michelic 色板分型 |
| 恒星（主序） | 光球壳逼停（已有语义） | **保持 StarLayer**；登陆视觉 = 光球米粒放大 + 日冕亮度曲线，**不做岩石地形** | 「日冕层观光」高度带 | 现有 `CenterBodySurface`；不引入真实日震模拟 |
| 中子星 | 同光球壳，半径极小 | 平滑高温面（已有）；近域加强光晕衰减 | 极近即强制亚光速 | 已有致密表面 |
| 黑洞 | 同语义壳（阴影球） | 吸积盘已有；近域强调光子环，**禁止**「落到事件视界内玩」——刷回在盘外安全壳 | 盘面观光高度 | 2026-11-25 起盘面与光子环来自**零测地线烘焙**（`blackhole/`），含盘的次级像与多普勒色差；`AccretionRing` 降级为烘焙未就绪时的兜底 |

### 3.3 行业依据如何落地到本平台

平台无雾、无自定义 fragment 散射积分（`universe-visuals.md` §1.1）。因此：

1. **气巨条带**：在 CPU/`SphereProxy` 顶点色阶段做「纬度拉伸 fBm」（与 Seed of Andromeda 公开步骤同思路），**不**上 GPU 噪声着色器。
2. **大气辉光**：用**加法外球壳 + 预烘焙径向渐变贴图**（与日冕同一套路），近似散射；禁止引入不可商用的第三方 LUT 资源除非许可核清。
3. **恒星登陆**：复用三层实体的 `setRenderPlacement`，增加「光球观光带」高度常量（AU），不切 `SphereProxy`。

### 3.4 模块切分

```
surface/LandingVisualProfile.kt     // 由 BodyScale + PlanetKind/CenterKind → 视觉档
surface/GasGiantBandColorizer.kt    // 纯函数顶点色（气巨）
star/StellarNearfieldCue.kt         // 可选：光球观光带参数（若放 star 包需保持无 SDK）
```

组合根：`updatePlanetSphereProxies` / `showCenterBodySphere` 按 profile 选 colorizer 或跳过地形代理。

### 3.5 气巨「可降落」的语义（必须先写进设计再写代码）

> **2026-11-23 已作废并改口径（本节的数字不要再引用）**：本节原写"最低带 = 云顶参考半径 +
> clearance、`cloudDeckRadiusAu = radiusAu × 1.02`"。现行口径是**流体层顶（10 bar）**：
> 木星对名义半径 **−90 km**、冰巨 **+20 km**，`LandingVisualProfiles.fluidTop` 与
> `universe/PlanetLanding` 是唯一入口。`× 1.02` 对木星是名义半径 **+1 430 km**（约 25 个标高、
> 气压 ~10⁻¹¹ bar），那是外层空间，不是云。见
> [`changes/2026-11-23-gas-giant-deep-atmosphere.md`](../changes/2026-11-23-gas-giant-deep-atmosphere.md)
> 与 [`landing-and-terrain.md`](landing-and-terrain.md) §10.1 / §11 #10。

```
可降落 = 可进入该天体的近域状态机，并停在类型允许的最低高度带
气巨最低带 = 流体层顶（10 bar）            ← 2026-11-23 起（旧：云顶参考半径 + clearance）
固体 R 对气巨仅作「参考壳」；接触面 = 流体层顶，平坦伪高度场（contactHeightM 恒 0）
```

### 3.6 验收

- 单测：每种 profile 对同一 seed 色稳定；气巨高度场振幅为 0 或禁用 displacement
- 模拟器：气巨近域不出现岩质大陆斑；恒星近域仍是光球而非石头球
- 文档：回写 `landing-and-terrain.md` §11 新拍板行（**流体层顶 10 bar** 语义；原"云顶"口径 2026-11-23 作废）

---

## 4. 阶段 T2：曲壳带（θ 60°–85°）

> **状态：现行实现是"窗面贴图"（2026-11-03），不是本节的环带网格**。
> 见 [`landing-and-terrain.md`](landing-and-terrain.md) §10.2 与
> [`changes/2026-11-03-t2-surface-view-window-projection.md`](../changes/2026-11-03-t2-surface-view-window-projection.md)。
> 本节环带网格方案**未实施、取舍未拍板**，不要默认按它开工。

> **2026-11-03 现状对照（本节方案尚未按此实施）**：已落地的是**窗面贴图路径** ——
> `surface/SurfaceView` + `SurfaceViewRasterizer` 把「窗面 → 射线 → 地表着色」光栅化成位图，
> 由 `surface/adapter/SurfaceViewAdapter` 贴到一块单位四边形上；三种 painter 分别处理
> 岩质/冰质、气巨/冰巨、光球。**本节 §4.2 的「玩家下点为中心的环带网格
> （`CurvedShellRing`）」一行代码都还没写**。
> 两条路径的取舍（贴图 vs 环带网格；是否并存）**尚未拍板**，下一会话先对齐再动手，
> 不要默认按本节实现。缺陷记录见 [`docs/bugs/BUG-0011`](../bugs/BUG-0011-surface-view-alloc.md)。

### 4.1 行业依据

| 来源 | 要点 | 映射 |
| --- | --- | --- |
| Clasen & Hege, *Terrain Rendering using Spherical Clipmaps*, EuroVis 2006 ([PDF](https://malteclasen.de/zib/download/SphericalClipmaps_Electronic.pdf)) | 球面 clipmap：静态顶点 + 高度纹理位移；视点为中心 | T2 **低频曲壳**用「玩家下点为心的环带网格」，不做全行星细四叉树 |
| KSP 0.4 公开回顾（Harvester） | 近距地形盘 + 远距纹理球；盘随玩家移动；碰撞用更小区域 | T1 球 ≈ 远距球；T2/T3 ≈ 玩家中心盘；碰撞子集 |
| 本项目 S0 | `create` 贵、`replace` 按顶点线性 | **槽位池预建**；T2 只 `replace` ≤625 顶点/块 |

### 4.2 几何方案（与现有设计对齐并补可执行细节）

1. **进入条件**：`SurfaceBandSelector` 进入 T2（已有回滞）。
2. **对象**：
   - 保留 T1 单位球作「行星轮廓 / 远缘」；
   - 新建 `CurvedShellRing`：以 `SurfacePosition.up` 为心，环半径按 θ 反算的地平可见弧（见 `BodyScale` 地平距），网格为环形条带（建议 8 槽 × 625 顶点，与 §6.5 一致）。
3. **高度**：只采 `continentHeightM` + 低频 `base`（不要 ridged），避免 T2 距离下山脉闪烁。
4. **交接（2026-11-13 已改口径）**：**不做**交叉淡入（原 `CROSS_FADE_SECONDS=0.4` 从未被读取，已删除）。
   T1↔T2 改为"内容就绪门控 + 阈值锁定"：T2 贴图就绪前窗面不可见、T1 代理继续画；
   接管阈值在进带那一帧锁定（见 [`2026-11-13-t1-t2-handover.md`](../changes/2026-11-13-t1-t2-handover.md)）。
5. **坐标**：开始启用 `SurfacePosition` + 锚点（`landing-and-terrain.md` §4）；语义船位从 `SystemCruiseState` **切换**到表面系的条件写清：
   - 触发：首次进入 T2 或强制退超巡后且对准该体；
   - 转换：`up = normalize(ship − bodyCenter)`，`altitudeM = |ship−center| − R`。

### 4.3 文件地图

```
surface/SurfacePosition.kt          // 若尚未存在则新建
surface/SurfaceFrame.kt             // ENU / 锚点
surface/CurvedShellMesher.kt        // 纯数据环带
surface/adapter/CurvedShellAdapter.kt
tablet 或 universe 组合根：BandPresenter
```

### 4.4 验收

- 单测：环带内外半径、裙边无缝、seed 稳定
- 模拟器：θ≈70° 时能看出曲率（地平下垂），不是平面贴片
- **禁止**用模拟器帧率定环数

---

## 5. 阶段 T3：流式地形（θ≥85°）与碰撞

### 5.1 行业依据

| 来源 | 要点 | 映射 |
| --- | --- | --- |
| Losasso & Hoppe, *Geometry Clipmaps*, SIGGRAPH 2004 ([项目页](https://hhoppe.com/proj/geomclipmap/)) | 视点中心嵌套规则格；增量填充；粗→细更新；预算耗尽则停在粗层 | 我们的「环带槽位 + 每帧上传预算」；优雅降级 |
| Cignoni / Marvie 等自适应地形流（WSCG 2009/2010） | 重要性队列、异步 split/merge、父块占位 | `TerrainStreamer` 优先级 = 注视锥 × 距离 |
| planetmap / 立方球实践（公开博文） | 立方球避极点；渲染异步、碰撞同步固定 LOD | 与现有 `TerrainChunkKey` 一致 |
| 本项目 S0/S3 | 625 顶点块、高度纯函数、裙边 | **不得**改回「每环一网格万级顶点」 |

### 5.2 调度状态机（必须实现的显式状态）

```
Idle → Warming (跃迁期预热槽位)
     → Tracking (T3 内按环调度)
     → Degraded (预算不足，冻结最外环)
     → Evicting (离开 T3，LRU 丢块保 seed)
```

每帧预算（初值，真机改）：

- CPU 生成 ≤ 2 块
- `replaceWithMeshModel` ≤ 1 块（或累计顶点 ≤ 700，见 design §0）
- 注视锥内块优先（接阶段 G）

### 5.3 碰撞（S6）

- **解析高度场** `heightM(up)`，不用渲染网格（design §12 禁止项）。
- 飞船约束：`altitudeM >= heightAt(up) + 5 m`（T4）或巡航间隙。
- 气巨：碰撞高度改为**流体层顶（10 bar）的常值**（`TerrainHeightField.flat`，`contactHeightM` 恒 0），避免「落到核」——2026-11-23 已按此实现，旧"云顶函数"作废

### 5.4 与浮点原点

进入 T3 必须锚点重定（§4.2）；单测锁 `|scene| > 10 km` 为缺陷日志。

### 5.5 验收

- 以设计速度飞 3 min：块数 ≤ 上限、回到原点地形一致（seed）
- 穿地单测失败为回归红线
- 真机帧率档位单独记，模拟器数字不进预算表

---

## 6. 阶段 T4 / 出舱（摘要，细节已有 design §2 T4 + S7）

1. `h≤5 m` 进入落地视图；抖动配方 `ShakeModel` 降落 CC（若仍仅记录则补驱动）。
2. 出舱 = 全虚拟 Stage，复用同一 `surface` 域（拍板 #1）。
3. 前置：T3 稳定 + 真机深度/壳半径 V3/V4。

本阶段不在「下一会话立即开工」默认范围内，除非用户点名。

---

## 7. 推荐实施顺序（给下一会话）

```
V（验收 P0+S2）
 → G（注视锥 LOD 接线）
 → L0（`LandingVisualProfile` + 气巨**流体层顶 10 bar** 语义 + 恒星观光带参数）【可与 G 部分并行，但合并前各自可测】
 → T2（SurfacePosition 切换 + 曲壳）
 → T3（Streamer + 碰撞）
 → T4
```

**默认下一会话只做 V → G →（若有余力）L0**。T2+ 需单独确认，因触及坐标切换与预热窗口。

---

## 8. 风险与禁止项（实施时贴在任务旁）

| 风险 | 缓解 |
| --- | --- |
| 每帧 `createWithMeshModel` | 网格只在换细分/换带时建；运动只改 Transform / replace |
| 气巨被岩质色板画成石头 | profile 强制 `displacement=0` + 条带 colorizer |
| 注视锥导致代理闪烁 | 回滞 + 最短 0.4 s 停留 |
| 坐标切换双系统打架 | 单一所有者：表面系写入后 `SystemCruiseState` 只读镜像或停更 |
| 引用 SpaceEngine 内部 | 禁止；UX 对标只用公开手册级描述 |
| 把「官方文档支持」写成已验证 | 档位纪律不变 |

---

## 9. 文献与公开资料索引（便于交接核对）

1. Guenter et al., Foveated 3D Graphics, TOG 2012 — https://www.microsoft.com/en-us/research/wp-content/uploads/2012/11/foveated_final15.pdf  
2. Patney et al., Towards Foveated Rendering for Gaze-Tracked VR, TOG 2016 — https://research.nvidia.com/publication/2016-12_towards-foveated-rendering-gaze-tracked-virtual-reality  
3. Losasso & Hoppe, Geometry Clipmaps, SIGGRAPH 2004 — https://hhoppe.com/proj/geomclipmap/  
4. Clasen & Hege, Spherical Clipmaps, EuroVis 2006 — https://malteclasen.de/zib/download/SphericalClipmaps_Electronic.pdf  
5. Michelic, Real-Time Rendering of Procedurally Generated Planets, CESCG 2018 — https://cescg.org/wp-content/uploads/2018/04/Michelic-Real-Time-Rendering-of-Procedurally-Generated-Planets-2.pdf  
6. Seed of Andromeda, Procedural Gas Giant Rendering（工程公开笔记）— https://www.indiedb.com/games/seed-of-andromeda/news/procedural-gas-giant-rendering-with-gpu-noise  
7. KSP 0.4 planetary terrain disk reminiscence（公开开发回顾）— https://kerbalspace.tumblr.com/post/17827181033/the-story-of-ksp-ksp-04  
8. Ralith, Planetary Terrain（立方球 + 异步 LOD 综述）— https://ralith.com/blog/planetary-terrain/

---

## 10. 与 `landing-and-terrain.md` 的关系

- **现行行为与分带参数**：仍以 `landing-and-terrain.md` 为准。
- **本文**：只覆盖「已拍板但未实施 / 下一阶段怎么做」的可执行计划；实施后应把结论回写进 `landing-and-terrain.md` §10 阶段表，并出 `docs/changes/` 报告，避免两份正文长期分叉。
