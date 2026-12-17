# ADR-0026：外部观察视角复用「窗面逐像素着色器」——先按覆盖角接管，再给 T0 换圆面网格

- 状态：**阶段 A + B 已落地（2026-11-21）**。§2 的覆盖角判据（A）已实现并单测通过；§3 的圆面网格（B）
  已在模拟器出图：20 000 km（半角 14.0°）与 3 000 km（半角 42.9°）都能看到逐像素地表 + 体积云，
  不再有 icosphere 的折面与"远看无云"。修好过程中发现的量纲缺陷另记
  [BUG-0165](../bugs/BUG-0165-sky-disc-shaded-in-render-meters.md)。阶段 C 的地球真实反照率已在模拟器出图，当前范围见 §9。
- 决策者：项目负责人（「外部视角云效果很差」+ 选定「T1 + T0 一起换」「体积步进」）、Agent（取证与方案）
- 触发：2026-11-21 需求「有大气行星的外部观察视角 + 体积云」，参考 `E:\pico\labs\pre_dev_celestial_lab`
- 关联：[ADR-0012](ADR-0012-gaze-proxy-lod.md)（注视锥代理）· [ADR-0017](ADR-0017-tiered-activity-rendering.md)（逐窗档位）
  · [ADR-0022](ADR-0022-gpu-render-share-order.md)（渲染归 GPU）· [ADR-0023](ADR-0023-planet-skin-single-source.md)（天体一层皮）
  · [ADR-0024](ADR-0024-gpu-dem-texture-channel.md)（DEM 贴图通道）
- 关联缺陷：[BUG-0147](../bugs/BUG-0147-body-appearance-grey-translucent-ball.md)（贴片只有径向剖面）
  · [BUG-0149](../bugs/BUG-0149-t0-earth-disc-hemisphere-fixed.md)（T0 圆面朝向）· [BUG-0156](../bugs/README.md)（云边缘直线段）
- 关联知识库：`05-observed-limits.md` C72（舷窗成像矩形与 ±7.5°×±5.0° 半视场）· C20（空间层不一定进截图）

---

## 0. 一句话

T2 那一套「窗面逐像素射线 + 16 步体积云」**本来就支持从太空看**（`psCloudSlabSpan` 有
`camRadiusM >= topRadiusM` 分支），今天没用上它只是因为**分带判据**：T1 一律用球面代理顶点色、
T0 一律用离线烘焙的圆面。所以第一刀不是写着色器，而是**把接管判据从「代理保角径顶到 27.7°」
下移到「圆面刚好铺满舷窗的那一个角」**，第二刀才是给 T0 补一块**圆面网格**（不是四边形）。

---

## 1. 取证：外部视角到底落在哪一带（2026-11-21，模拟器）

| 事实 | 证据 |
| --- | --- |
| 舷窗在 2064×2208 截图里占 x 321–2063 / y 618–1709，窗的半视场 **±7.5°（横）× ±5.0°（竖）**，对角线角 **9.0°** | KB C72（`porthole force back/auto` A/B 实测） |
| 所以**半角 ≥ 9.0° 的天体在窗里根本看不见边缘**（圆面溢出整窗）；想拍边缘必须让它偏心 | 同上 |
| 生产代码里 T2 的接管角是 `surfaceShellHandoverDeg()` = **27.7°**（房间尺度算出的代理保角径上限），不是 60° | `PortholeSpace.kt` `surfaceShellHandoverDeg`；`PortholeEditorHost.advanceSurfaceShellBand` |
| 12°–27.7° 由球面代理（icosphere，L4/L5，顶点间距 4.3°/2.2° = 地球 478/245 km）用**顶点色**画 | `PortholeSpace.updatePlanetSphereProxies` → `SphereProxy.buildBandedShell` |
| < 12° 由 `BodyDiscSkin` 离线烘焙的圆面贴片画（256 px 级，只有径向亮/alpha 剖面） | BUG-0147 实测（锥外退回贴片后角向 std 从 33 掉到 11） |
| 上一轮交接里标的「T1 带 `land 60000` / `land 250000`」其实是 T2 带：60 km / 250 km 高度对应地球半角 **82.4° / 87.6°** | `asin(6371/(6371+h))`：h=60 km → 82.4°，h=250 km → 87.6° |
| 云的最差观感区间是 **半角 1°–27°**（地球高度 985 km–40 000 km），即 T0 全程 + T1 全程 | 本轮需求 + 上述两条 |
| 着色器里云壳求交**已经有太空分支**：眼在云带上方 → 顶壳近交点进、底壳近交点出 | `planetSurface.glsl` `psCloudSlabSpan`（`camRadiusM >= topRadiusM`） |

**结论**：用户说的「外部观察视角云很差」= 半角 1°–27° 这一段，正好是**唯一没走体积云**的一段。

---

## 2. 为什么第一刀可以只改判据（方案 A）

T2 的窗面四边形在 `showSurfaceView` 里已经实现：位置 = 窗心、朝向 = 窗法线、尺寸 = 窗的米数、
参数 = `PlanetSurfaceRecipe`（中心方向 / 眼距 / 足迹 / 云量 / 种子 / 太阳方向 / 色板）。
`supportsGpuPath` 的两条判据在轨道上都成立：

| 判据 | 轨道上的值 | 结论 |
| --- | --- | --- |
| `texelGroundM >= 64` | 12° 时约 2 000 m/px（2K 屏、128 纹素光栅更粗） | 成立 |
| `eyeDistanceM > radiusM` | 24 000 km ≫ 6 371 km | 成立 |

**唯一的差别是"圆面有没有铺满窗"**：铺满时四边形画的每一个像素都是天体，没有背景像素，
不需要 alpha；没铺满时四边形会把圆面外面的像素也画成 `psSky`（一条假大气渐变），
把星空糊掉。所以判据取**覆盖角**：

```
angle(窗朝外法线 → 天体中心) + 9.0°(窗对角半角) ≤ 天体角半径  ⇒  四边形接管
```

- 该角对居中的地球 ≈ **9.5°**（圆面 + 云顶 13 km ≈ +0.1°），对应高度约 42 000 km。
- 接管点两侧的图像**几乎连续**：正好是"圆面边缘贴住窗角"的那一帧，
  再往外圆面溢出窗框、再往里贴片接管，玩家看到的是同一条边在同一个位置。
- 天体偏心时条件自动变严（`angle` 变大），不满足就**保持现状**（12°–27.7° 仍用球面代理），
  不会把星空糊掉。

### 与现有回滞的关系

`surfaceHandover.update(enterDegrees, degrees)` 只吃一个标量，所以改一行：

```kotlin
// 组合根：唯一决定"什么时候换画法"的地方（本轮已落地，见 §7）
val liveEnterDegrees = minOf(
    space.surfaceShellHandoverDeg(),          // 代理保角径上限（27.7°）
    space.surfaceQuadCoverageDeg(gravity.body.direction) ?: Double.MAX_VALUE,  // 圆面铺满整窗的角
)
```

`surfaceQuadCoverageDeg` 用窗视场的四个角 + 天体偏心角，**纯函数**在
[`SurfaceQuadCoverage`](../../app/src/main/java/com/spacetraveler/surface/SurfaceQuadCoverage.kt)，
JVM 单测锁住。

### ⚠️ 2026-11-21 实测：调试房间的窗太大，这条判据在模拟器里**不生效**

| 量 | 值 | 来源 |
| --- | --- | --- |
| 调试房间最大窗（`id=1`）半尺寸 | **3.45 × 1.62 m** | `nav face window` 实测 |
| 眼到窗面 | 4.20 m | `porthole side` |
| ⇒ 窗内最大偏离角（对角） | **atan(hypot(3.45,1.62)/4.20) = 42.2°** | 手算，与 `SurfaceQuadCoverage` 同式 |
| ⇒ 四边形接管所需半角 | 42.2 + 0.5 = **42.7°** | 同上 |
| 实测（新包，`land 20000000 2` = 地球 14.0°） | 仍是球面代理：`BAND-FADE: 地球 球面代理 到达 alpha=1.00`，无 `SURFACE-BAND: 进入曲壳带` | 2026-11-21 18:2x |

**结论**：在**这个**房间里覆盖判据退化成"永不接管"（42.7° > 代理上限 27.7°），
所以 T1（12°–27.7°）依旧用 icosphere 顶点色。产品舷窗若是 1.2 × 0.8 m 那一档，
窗角只有约 9.7°、接管点会从 27.7° 掉到 10.2° —— 但**本机模拟器无法验证**。

⇒ 真正的通解是 §3 的**圆面网格**：它不依赖"圆面铺满窗"，可以一直用到角径只剩几十像素。
而且它同时能替掉 T2 的窗面四边形（见 §3 末），把 T1/T2 收成一条路径。

---

## 3. 第二刀：T0（< 覆盖角）换圆面网格

四边形在"圆面没铺满窗"时不可用（背景像素无法丢弃），但**圆面网格**可以：

| 做法 | 可行性 |
| --- | --- |
| 四边形 + 片元 alpha 丢弃 | ❌ 材质是 `OPAQUE`；换 `TRANSPARENT` 在部分配置下整张图静默失效（KB 06 §4.0.3） |
| **圆面三角扇形网格 + 现有材质** | ✅ 网格只栅格化圆面内部，圆面外根本没像素；`fragPos.z = 0` 与着色器现有射线公式**完全兼容** |
| 保留烘焙圆面、只提高烘焙质量 | ✅ 最省，但仍然是"一张平面图"，没有前后遮挡与云顶云底 |

选**圆面网格**：着色器一行不用改，只多一块纯几何（三角扇形，object 空间半径 0.5，
`z = 0`）与一个"按角径摆位"的入口。摆在 `dir × renderDistance`、半径 `distance × tan(角半径)`。
"未命中"像素在精确贴边的圆面上只剩**亚像素环**，画出来的 `psSky` 正好是临边大气，不会露馅。

### 3.1 为什么它也能替掉 T2 四边形

球面在**任意**视角下的投影都是圆：把圆面做成垂直于「眼 → 球心」的平面，它的投影恒等于
球面剪影（与视角无关），圆面内的射线交给着色器与**物理球**求交 —— 与 §2 的四边形同一个公式，
只是载体从"铺满窗的矩形"换成"贴着剪影的圆"。于是：

| 好处 | 说明 |
| --- | --- |
| 不再有"假天空角" | 圆面之外根本没有像素，窗外的星空由星空层照常画（T2 四边形在大窗角下会在四角糊掉星空，这是现存缺陷） |
| 不需要 alpha | 载体的边界就是剪影边界 |
| 角径可以小到几十像素 | 不依赖"铺满整窗"，T0/T1/T2 收成一条路径 |
| 视口裁剪天然正确 | 圆面超出窗框的部分由 Portal 的窗口形状裁掉 |

代价：每个天体一个实体（现在是每扇窗一个），`PlanetSurfaceShaderSurface` 的
参数映射（42 个端口）需要抽成共用函数，否则会出现两份端口顺序表。

---

## 4. 分阶段（每阶段都能单独验收、单独回退）

| 阶段 | 改什么 | 判据 | 状态 |
| --- | --- | --- | --- |
| **A** | 覆盖角判据（§2）：组合根取 `min(代理上限, 圆面覆盖角)` | `SURFACE-BAND: 进入曲壳带 ... 圆面覆盖=xx°`；`land 20000000 2`（14°）窗内是逐像素地表 + 体积云 | **已落地（2026-11-21）**，但本机调试房间的窗角 42.2° ⇒ 判据退化为"永不接管"，**模拟器里看不到变化**（未验证收益，只验证了不回归） |
| **B** | 圆面网格（§3）：每天体一个 `0.5` 半径的三角扇形 + 同一套 `ShaderGraphMaterial`，按角径摆到 `dir × renderDistance` | 14° 与 5.3° 两个机位（`land 20000000 2` / `land 60000000 2`）窗内圆面都有云顶/云底层次（`debug 0` vs `debug 10` 差分非零），圆面外是**真星空**而不是假大气 | **已落地（2026-11-21）**，见 §7 |
| **C**（可选） | 地球真实反照率：在 `.usda` 加一个 `image` 节点 → 新连线端口 → 着色器混进 `psBiome` | 轨道上能看到真实海岸线 | 未做（已定为"先程序化色板"） |

阶段 C 之前，地球在轨道上会显示**程序化色板**（与 T2 落地时看到的一致），不是真实海岸线 ——
这是**已知取舍**（§5 问题 2 已拍板"先程序化"）。

---

## 5. 已拍板（2026-11-21）

1. **接管点按覆盖角算，接受接缝从 27.7° 挪到覆盖角**（负责人选「接受」）。
   由于本机房间的窗角是 42.2°，这条只在**产品窗**（1.2 × 0.8 m 那一档）上真正生效。
2. **地球先用程序化色板**（负责人选「先程序化色板跑通体积云，反照率下一轮」）。

### 5.1 下一轮的建议顺序

1. 抽 `PlanetSurfaceShaderSurface.applyParameters` 成包内共用函数（避免两份 42 端口顺序表）。
2. 新增圆面网格 + `SkyDiscPlanetSurface`（挂在**天球根**下、进 `rotatingEntities`，
   参数一律写在**天球未旋转系**里 —— 与球面代理的顶点色同一套坐标系）。
3. 分带收口：角径 ≥ 圆面最小可分辨角（约 1.5°）的天体都用圆面；
   T2 的窗面四边形保留为"圆面摆不出/着色器不可用"的降级路径，等圆面在真机上稳定后再评估合并。
4. 验收顺序按交接文档 §3.1 的 8 条清单，**补一条**：圆面边缘无"假大气环"（窗角透视）。

---

## 6. 不要做

- ❌ 给 T2 四边形加 alpha 来做 T0（材质在 `TRANSPARENT` 下会整张图失效）
- ❌ 在渲染循环里散落 `if (半角 < x)`：接管角只在组合根的 `advanceSurfaceShellBand` 决定
- ❌ 为外部视角另写一套云：`CloudField.kt` 是四条路径的唯一权威（T1 顶点色 / T2 CPU / T2 GPU / T3 云穹顶）
- ❌ 只改着色器不改分带：着色器已经支持太空视角（§1 最后一行），缺的是判据
- ❌ 用「模拟器里看不出变化」证明阶段 A 没用：它的收益只在产品窗尺寸上出现，本机测不到

---

## 7. 落地记录：阶段 B（2026-11-21）

### 7.1 改了什么

| 位置 | 内容 |
| --- | --- |
| `surface/adapter/PlanetSurfaceShaderSurface.kt` | 新增 `SurfaceCarrier.SKY_DISC`：三角扇形网格（object 空间半径 0.5、`z = 0`）+ `placeDisc` + `updateDisc` + `planetDiscBoundingBox`；`applyParameters` 由 T2 四边形与圆面共用 |
| `porthole/SkyRig.kt` | 世界状态新增 `planetDiscs: HashMap<String, PlanetSurfaceShaderSurface>`（每天体一份，挂在宇宙世界根下） |
| `porthole/PortholeSpace.kt` | `skyDiscRecipeOf` / `ensureSkyDisc` / 圆面可见性与代理互斥 / 圆面诊断读数 / `discSkipReasons` |
| `debug/command/*` · `tablet/PortholeEditorHost.kt` | `face window body [下标]`、`face window star`：把**窗外法线**对准目标（原 `face body` 只对船头）；`surface gpu status` 追加圆面 ECS 读数 |

### 7.2 参数口径（必须一直成立）

| 量 | 单位 | 依据 |
| --- | --- | --- |
| `recipe.eyeDistanceM` / `recipe.radiusM` / `texelGroundM` | **物理米** | 着色器的大气标高 8 km、云壳 6–12 km、DEM 高程都是物理量；用渲染米会让整颗行星被判成"泡在大气最底层"（BUG-0165） |
| 实体位置 / 缩放（`placeDisc` 的 `distanceM` / `radiusM`） | **渲染米** | 与 `CelestialDepthCompression` 同一套深度；剪影由 `sinθ = R/d` 在两套单位下取同值 |
| `texelGroundM` 的窗宽 / 窗距 | **窗自己的几何 + 渲染米**（`halfWidthM × 2`、眼到窗面、1776 px） | 足迹的语义是"一个像素覆盖多少米地表"，输入只能是窗 |

### 7.3 接管与降级

- 角径 ≥ `MIN_DISC_HALF_ANGLE_DEG = 1.2°` 且 recipe 可用 ⇒ 圆面画，球面代理当帧隐藏；
  更小的天体照旧走 impostor。
- 圆面建不出来（世界根未建 / 网格或材质失败 / 着色器不可用）⇒ **每帧**退回球面代理，
  日志 `SURFACE-DISC: 圆面建件失败`，并在 `surface gpu status` 的「圆面未接管原因」里留一行。
- 圆面接管时环照旧摆（环是半透明尘层，与"表面怎么画"无关）；跨带斜坡归零
  （圆面没有 alpha 淡入，留着只会让回退时闪一下）。
- 模拟器只能 Lite 版着色器，档位选择只在 `ensureSkyDisc` 一处（`gpu-dual-path.mdc`）。

### 7.4 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `land 20000000 2`（地球半角 14.0°）+ `face window body 2` | 窗内出现地球圆面：昼夜半球、晨昏线、大气散射、云层；窗区亮度 p90 141.7 | `模拟器已验证` |
| `land 3000000 2`（半角约 42.9°） | 圆面铺满窗，云结构可辨；亮度均值 133.4 / std 58.4 | `模拟器已验证` |
| 全量单测 | `:app:testDebugUnitTest` 通过 | — |
| 圆面外仍是真星空 | 未单独取证（本轮只截窗内） | `未验证` |
| 云的形态人眼复核 / 真机 | 未做 | `未验证` |

当时的下一步为阶段 C（§4），后续接入见 §9。

---

## 8. 追加：临边大气光晕（2026-11-21 晚，阶段 B 的补充件）

### 8.1 为什么圆面网格解决不了"剪影外那一圈"

圆面网格的边界**就是**天体剪影：着色器在片元里对物理球求交，命中即画地表，
边缘靠网格边界收口。临边大气（`psApplyLimbHaze`）只能画在剪影**以内**。
所以"大气比行星本体稍大一点"的那一圈发光在几何上**没有任何像素可以承载** ——
地球与真空水星在窗里都退化成一颗硬边球（这正是用户反馈"外部视角观感差"里的一半）。

### 8.2 方案：再摆一件加法圆面（贴图圆环，不是新着色器）

| 项 | 值 | 依据 |
| --- | --- | --- |
| 形状 | 与行星圆面**共面同向**的加法四边形（`UnlitMaterial(ADD)`） | 加色在没有 bloom 的平台上就是"发光"本身 |
| 外径 | 圆面平面半径 × **1.16** | 与 `pre_dev_celestial_lab` 的 `HALO_RADIUS` 逐字同值（≈ 1 000 km 可见大气层） |
| 径向分布 | `t = saturate((1.16 − r)/0.16)`，`glow = t²(3−2t)` | lab 同式；预烘进 256² 位图的 RGB |
| 颜色 | `hazeColor × 0.55` 作材质基色，与贴图相乘 | 与圆面里 `psApplyLimbHaze` 的 `hazeColor` 同源 |
| 深度 | `depthWrite=false` + `depthTest=true` | 不能挡住同方向的星空 / 轨道弧，但必须被窗框挡住 |
| 共面竞争 | 沿法线朝眼睛抬 **0.2% 外径** | 严格共面时深度胜者取决于浮点误差（会闪）；0.2% 在 14° 半角上 ≈ 0.03°，不到 1 px |

**为什么用贴图而不是着色器**：这一圈的亮度只有**径向一维**，预烘成圆环位图后改观感只改常量，
不占 Editor → asset bundle 的构建回合（`gpu-dual-path.mdc`）。加色下黑色是恒等元。

**已知取舍**：光晕整圈均匀，不区分昼夜 —— 夜面那一半也会亮一圈，与 lab 一致。
要按昼夜收窄必须进片元（等于再要一份着色器），当前不值得；`surface gpu halo off` 可即时关掉做 A/B。

### 8.3 开发经验（三条，都踩过）

1. **"剪影"是硬边界**：凡是画在剪影以内的东西（临边大气、云、地表）都救不了剪影外的那一圈，
   必须另起一件。判断某条大气效果能否复用，先问"它有没有像素可以落在剪影外"。
2. **`TextureResource.create` 不吃"几乎全透明"的位图**（报 `INVALID_CONTENT`，HUD 面板踩过）⇒
   加法层用**黑底 + `alpha = 255`** 表达"不发光"，完全不依赖 alpha 通道。见 KB C79。
3. **共面一定会闪**：两件严格共面的半透明件，深度测试的胜者由浮点误差决定。
   沿法线抬一个"角径上不到 1 px"的量（这里 0.2% 外径）既稳定又看不出来。

### 8.4 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PlanetLimbHaloTest`（7 例） | 剪影内为 0、临边 = 1、外径 1.16 处回 0、单调、中点 0.5、羽化连续、非有限数返回 0 | JVM |
| 同机位 `surface gpu halo off` vs `on`（地球 3 000 km） | 像素平均差 **1.504**、最大 89、>8 的像素 **3.01%**（142 862 px）；其中 **84.8%** 落在盘外深空，加法颜色 `+68/+82/+103`（与 `hazeColor` 同色的天蓝） | `模拟器已验证` |
| 连拍基线 | 同一档连拍内平均差 **0.000**（最大 2）⇒ 上面的差不是噪声 | `模拟器已验证` |
| 真机 / 人眼昼夜取舍 | 未做 | `未验证` |

代码：`surface/adapter/PlanetLimbHalo.kt` + `PlanetSurfaceShaderSurface` 的转发（位置 / 尺寸 / 显隐 / 基色），
开关 `surface gpu halo on|off`，读数为 `skyDiscStatesText()` 的 `光晕=在画|关|圆面不可见`。
修改报告见 [`changes/2026-11-21-planet-limb-halo.md`](../changes/2026-11-21-planet-limb-halo.md)。


## 9. 光滑圆面的采样与遮挡（2026-12-15）

来源为本轮实现与模拟器往返复测。已实现，真机待验。

1. **高程与外观分别采样**。球冠切换不应改变高程坐标。完整版与 Lite 的 `DemElevationImage` 继续使用 `DemUv`，`AlbedoImage` 使用 `MapUV`。全球模式下球冠轴为零，将 `CapSafe` 平方下限设为 0.0001，降低半精度除零风险。此前蓝色还涉及预设配色，未单独证明下溢是唯一原因。实现和测试见 `PlanetSurfaceScene.usda`、`PlanetSurfaceShaderParityTest.kt`。
2. **深度球跟随低模代理**。圆面位于球心平面，重访时残留的代理前半球会遮住圆面。`PortholeSpace.kt` 在圆面接管时同时隐藏低模代理和深度球，回到低模分支才恢复。12 月 18 日补记，开发人员已接受目前的[盘面漏星](../design/universe-visuals.md#天体盘面的遮挡范围)，环体遮挡仍需复查。见 [BUG-0393](../bugs/BUG-0393-planet-disc-capture.md)。
3. **世界持有共享纹理**。`AppearanceAssets.kt` 用单工作线程解码、翻行并创建纹理，尝试通过 `toGlobal()` 保持纹理跨圆面重建有效。遇到失效句柄会重新请求。世界关闭时释放缓存。代价是没有容量淘汰，不能从进程 PSS 推算显存。覆盖规则及资产范围见[外观设计](../design/smooth-landing-appearance.md)。

## 10. 球面代理的遮挡球与可见球共享变换（2026-12-17）

**背景**。开发人员报告天体表面有规则黑纹。模拟器单幅画面能复现，关闭遮挡或仅绘制遮挡球背面后黑纹消失，恢复原设置又出现。该对照支持前半球深度冲突的判断。原方案让两层三角面共用半径，外球单独旋转或换档后，内球局部可能穿出外球。

**决定，已实现**。[`PortholeSpace`](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt) 将可见球挂在内缩的遮挡球下，统一写位置与缩放。可见球独立旋转、换贴图和换细分档。这样即使飞船进退时跳帧，也无需估算一帧位移来选半径。圆面接管仍按 §9 同时隐藏两者。

**资源与失效处理**。[`SphereProxyOccluders`](../../app/src/main/java/com/spacetraveler/surface/adapter/SphereProxyAdapter.kt) 在同一世界内共享一份网格，每颗天体保留自己的遮挡实体。外球重建时复用内球，拆场或销毁时释放网格。若创建内球失败，记录错误，外球直接挂在天空根节点，保留天体显示，此时背景星光可能透出。

**代价**。接受边缘少量漏星，换取内外球几何分离并降低遮挡网格开销。半径核算、测试条件与仍待真机确认的项目见[宇宙视觉 §6.5.1](../design/universe-visuals.md#球面代理复测)。

## 11. 飞越时按本帧摆位结果收起旧实体（2026-12-17）

**决定**。注视锥仅说明有窗口可能看见该天体。远景贴片接管或建件失败时，旧实体即使还在锥内也可能没有新变换。`PortholeSpace.updatePlanetSphereProxies` 分别登记本帧摆位的球体和圆面。未登记的球体与深度球一起隐藏，星环在两种载体都未登记时隐藏，圆面按自己的名单退出。

**平台约束和代价**。沿用圆面移至地下 50 m 的停放方式，避免频繁切换模型可见性。近掠时圆面半径可能大于停放距离，因此圆面与光晕还要缩至 0.001 m，保留非零尺度。恢复时按当前尺寸重设变换。此法保留缓存实体，释放仍由拆场负责。见 [BUG-0403](../bugs/BUG-0403-flyby-residue.md)。

## 12. 行星材质按进程选择（2026-12-17）

**背景。** 开发人员反馈头显上的材质细节和光照弱于预期，要求查明 Debug 与 Release 的差异。[BUG-0343](../bugs/BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md) 记录过加载无响应、长时间编译和原生进程中止。保护范围是外部行星圆面，其他着色器仍可使用。

**决定，已实现。** [PlanetShaderMode](../../app/src/main/java/com/spacetraveler/surface/adapter/PlanetShaderMode.kt) 按运行环境和进程首次读取的 `debug.spacetraveler.gpuwarm` 选择路径。Debug 与 Release 共用选择逻辑。正常产品路径下的结果如下。

| 属性 | 模拟器 | 真机 |
|---|---|---|
| 未设置 | Lite | 球面代理 |
| `0` | 球面代理 | 球面代理 |
| `lite` | Lite | Lite |
| `1` | Lite | Full 实验 |

[PlanetSurfaceShaderSurface](../../app/src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt) 统一预热、就绪判断与绘制使用的路径。预热成功且路径匹配才允许接管，失败进入 `WARM_FAILED`。实验探针预热成功也不能代替产品材质就绪。未就绪时跳过重复建件，保留[球面回退](../design/universe-visuals.md#全球图与球面光照)。改变模式需要重启应用进程。

**取舍。** 真机继续默认使用球面代理。临时 Lite 已验证一次近景接管，尚无持续稳定性或同场景低帧对照支持默认切换。见[候选包实测](../testing/release-081.md)和[模式测试](../../app/src/test/java/com/spacetraveler/surface/adapter/PlanetShaderModeTest.kt)。

### 12.1 关闭世界时的纹理释放

模拟器回放曾在纹理关闭时出现 `InterruptedException`。[AppearanceAssets](../../app/src/main/java/com/spacetraveler/surface/adapter/AppearanceAssets.kt) 已将中断工作线程改成有序关闭。锁内标记关闭并移出缓存，锁外释放纹理，避免在持锁时等待渲染线程。已开始上传的任务完成后自行释放迟到的结果。此举降低中断风险，尚需连续拆场重进验证。

## 圆面随天体姿态刷新

**2026-12-18，已实现。** 等距绕行时若持续对准球心，球心在视野中的方向、圆面大小和体固系中的主星方向都可能不变。着色器仍需用新的天体坐标轴把视线和法线换到体固系。忽略三轴会让圆面保留上一侧的地貌与光照，见 [BUG-0409](../bugs/BUG-0409-planet-disc-lighting.md)。

为控制每帧跨进程写入的开销，保留圆面实体逐帧摆位和材质按需更新的分工。[PlanetSurfaceRecipe.discDirectionsChangedSince](../../app/src/main/java/com/spacetraveler/surface/gpu/PlanetSurfaceRecipe.kt) 对比上次成功写入的参数。球心方向或任一天体轴偏转超过 0.02°、体固系主星方向偏转超过 0.3°，或渲染眼距、平面半径的相对变化超过 0.1%，均触发重写。方向比较使用单位向量差的长度平方，小幅偏转能相对上一次写入累积。

[PlanetSurfaceShaderSurface](../../app/src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt) 仅在参数写入成功后更新比较基准。部分写入失败会使缓存失效，下一帧重试。静止时仍按原有间隔检查异步到达的纹理。复测见[圆面姿态测试](../../app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceRecipeTest.kt)及[模拟器截图](../testing/lighting-1218/README.md#行星居中时亮面停在原处)。
