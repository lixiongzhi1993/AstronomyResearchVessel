# BUG-0217：贴地脚下有一圈很明显的地面边界（雾没盖住 / 地面在 10 m 处换了个亮法）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-28 |
| 最后更新 | 2026-11-28 |
| 状态 | **已修复 · 模拟器已验证**（方案 B：天空层按 `1.5 × 地形视距` 缩放实体，见 §4） |
| 复现次数 | 1（用户 2026-11-28 报，附截图） |
| 影响模块 | `surface` / `universe`（天穹半径）+ `content/SurfaceStage`（组合根） |
| 回归锁 | `app/src/test/java/com/spacetraveler/surface/SurfaceSkyDistanceTest.kt`（半径规则 5 条） |
| 相关文档 | [`design/landing-and-terrain.md` §8](../design/landing-and-terrain.md)、`BUG-0125`、`BUG-0164`、KB C36 / C71 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「登陆场景下玩家视角一定范围内雾没有覆盖，有一圈很明显边界痕迹，如图所示」

| 关键词 | 说明 |
| --- | --- |
| `一圈边界` / `雾没有覆盖` / `一定范围内` | 用户的口径：近处没有"雾"，外面一层被雾压亮 |
| `雾饱和` / `雾启动` | 第一反应会去查地形着色器的 `TC_HAZE_START_FRACTION`（错方向，见 §3） |
| `AtmosphereDome` / `大气穹顶` / `天空球` | 真正在画的就是这一层 |
| `PORTHOLE_SKY_RADIUS_M` / `SKY_DOME_RADIUS_SHARE` | 半径来源：`10 m × 0.98 = 9.8 m` |
| `depthTest` / `depthWrite` / `BlendingMode.ADD` | 机制：加法透明层 + 读深度不写深度 |
| `dome off` / `surface world dome off` | 分层取证入口（但**画面冻结时它不改变像素**，见 §7.4） |

**可观察的行为**：

- T3 停靠落地、出舱后站在飞船下方，地面在离脚下约 **10 m** 处出现一条**圆弧硬边**；
  圈内地面是地形本色（偏暗），圈外整片地面被**抬亮到接近天空色**。
- 用户把它读成"这一圈雾没有覆盖"，但圈外更亮 —— 方向与雾相反（雾是把远处拉向天空色，
  这里是**整片**被拉向天空色，包括 20 m 处的中景）。

**不成立的行为**：

- 不是地形着色器的雾：`TC_HAZE_START_FRACTION = 0.55` ⇒ 起雾距离 `0.55 × 1948 ≈ 1071 m`，
  5 m 眼高时该距离在地平线以下 **0.27°**，屏幕上只有几行像素，不可能落在画面下方 1/3 处。
- 不是恒星的眩光、不是逃逸圈 / 视界线（`ring horizon off` 与该项无关）。
- 不是"地形没画"：`dome off` / `cloud off` 时地面结构照常在，只是暗一档。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 6.2.1，调试包，`2064×2208` |
| 前置 | `landing start` 降到 5 m 进 T3（地球 −30°/273°，`sun phase -4`），`egress` 出舱 |
| 步骤 | 1. 出舱后站在停靠点（船在正前方 6.25 m、5 m 高）<br>2. 视线压到 −8°，看自己脚下与前方 5–30 m 的地面 |
| 触发概率 | 必现（只要在地表 Stage 且地形接管） |
| 取证 | `.tmp-shots/arc/dusk_dome.png`（用户同款黄昏场景）、`.tmp-shots/arc/dome_only.png`（地形 off + 穹顶 on） |

## 3. 根因

**一句话**：T3 地表世界的**大气穹顶是一个半径 9.8 m 的加法球**，而地形画到 **1948 m** ——
球比地形近两个数量级，于是这个"天空"整片盖在地面上，只在离锚点 `√(R² − h²) ≈ 9.7 m`
以内被地形挡掉，边界就是球与地面的交线（一个圆）。

### 3.1 半径来源（组合根）

| 位置 | 值 |
| --- | --- |
| `content/SurfaceStage.kt:300` `PortholeSpace(skyRadiusM = PORTHOLE_SKY_RADIUS_M)` | 10 m |
| `content/SurfaceStage.kt:313` `SurfaceWorldRig(skyRadiusM = PORTHOLE_SKY_RADIUS_M)` | 10 m |
| `universe/PortholeSpec.kt:54` `PORTHOLE_SKY_RADIUS_M = 10f` | 舱内舷窗档 |
| `universe/SkyDome.kt:169` `SKY_DOME_RADIUS_SHARE = 0.98f` | ⇒ 穹顶 **9.8 m** |
| `universe/SkyDome.kt:182` `CLOUD_DOME_RADIUS_SHARE = 0.97f` | ⇒ 云穹顶 **9.7 m** |
| `universe/SkyDome.kt:194` 云团壳 `0.960 / 0.978 / 0.996 ×` | ⇒ **9.3–9.66 m** |
| `universe/Starfield.kt` / 太阳盘 `bodyImpostorRadiusM(skyRadiusM) × 0.995` | ⇒ **≈9.95 m** |

而 `surface/TerrainLodPolicy.kt:85` 的 `RING_COUNT = 4` + 每环 `3×3` 块 ⇒ 覆盖半径
**≈1948 m**（`T3-DIAG 雾饱和=1948m` 同一份数）。

### 3.2 为什么它会被画到地形上面（材质语义）

`universe/SkyDome.kt:95` 的 `createSkyDomeEntity`：

```kotlin
UnlitMaterial.create(BlendingMode.ADD)   // 加法
setCullingMode(MaterialCullingMode.NONE)
setDepthWrite(false)                     // 不写深度
setDepthTest(true)                       // 读深度 —— 注释原话：
// 「不写深度：不会挡住地形 / 星点；读深度让地形自己遮住地平线以下的部分」
```

这条注释写明了**它依赖的不变式**：

> 地形必须比穹顶近，穹顶才会被地形挡住。

半径 9.8 m 时这条不变式**反向成立**：地形在 10 m–1948 m，穹顶在 ~9.8 m ⇒ 透明通道
（ADD 在 opaque 之后画）里穹顶**通过了深度测试**，于是整片地面被叠上一层天空色。
唯一没被叠的是"地面比穹顶近"的那一小片 —— 水平半径
`√(9.8² − 1.51²) = 9.68 m`（1.51 m 是 `surface world` 读出的眼高）。

这正好解释三件事：

1. 圆半径约 10 m，与屏幕上的圆弧位置吻合；
2. 圈内是地形本色、圈外被抬亮（加法），**越远的像素被抬得越多**（雾/加法的直觉相反）；
3. 用户读成"雾没有覆盖"——因为圈内是唯一没有被天空色叠过的区域。

### 3.3 为什么以前没发现

- 单测与探针都在验"穹顶有没有画出来 / 颜色对不对"，**没有一条验证"穹顶比地形远"**；
- 视觉上它表现为"贴地画面发灰白、地面是一块平色"，长期被归因到雾 / 反照率 / 曝光
  （BUG-0125、BUG-0153、BUG-0123 §16 都在这条链上绕）；
- `dome off` 只在**地形也关掉**的探针里用过，没做过"地形开、穹顶关"的同机位 A/B。

## 4. 修复

**已按 §9 的方案 B 实施**（2026-11-28）：只把**穹顶这一类几何**整体推到地形之外，
不重建网格、不动天球壳 / 星点 / 深空。

### 4.1 半径规则（纯函数，可单测）

`surface/SurfaceSkyDistance.kt`（新增）：

```kotlin
fun layerRadiusM(terrainReachM: Double): Double =
    (terrainReachM * 1.5).coerceIn(10.0, 40_000.0)   // OVER_TERRAIN_SCALE / MIN / MAX
```

- **1.5 ×**：留 50% 余量，眼高变化、LOD 抖动都不会让地形重新越过天空层；
- **下限 10 m**：地形视距还没报出来时（启动首帧）退回舱内档，不许建出零半径球；
- **上限 40 km**：超过就停在 40 km 并在日志里报"不变式失效"（地形再远就该改 LOD，不是继续放大球）。

### 4.2 怎么"放大"（缩放实体，不重建网格）

半径只烘在顶点里、**顶点数不随半径变**，所以均匀缩放实体与重建网格在画面上完全等价，
而代价只有一次 `TransformComponent.setScaleVector`（`MeshResource.createWithMeshModel`
实测约 0.5 s/次，逐档重建会在起降过程中卡顿，并且碰 KB C36 那类大几何的内存账）。

| 位置 | 作用 |
| --- | --- |
| `universe/SkyDome.kt` `setRadiusScale(scale)` | 写实体缩放；幂等（同值不写）、非法值忽略 |
| `porthole/PortholeSpace.kt` `setSkyLayerRadiusM(radiusM)` | 由期望半径算出缩放倍数（`radius / 已烘半径`），写到**已装上**的四层：大气穹顶 / 云穹顶 / 云团壳 / 太阳盘；相对变化 < `SKY_LAYER_SCALE_STEP = 0.02`（2%）不写，避免逐帧 ECS 写 |
| `porthole/PortholeSpace.kt` `buildDome` / `showSunDisk` | **建件时**就把 `skyLayerRadiusScale` 套上去 —— 否则第一帧仍会渲染 9.8 m 的球 |
| `surface/adapter/TerrainSurfaceRig.kt` `viewDistanceM` | 地形实际覆盖半径（`T3-DIAG 雾饱和=` 同一个数） |
| `surface/adapter/SurfaceWorldRig.kt` `applySkyLayerRadius()` | 组合根每帧调一次：读地形视距 → 算半径 → 写 `PortholeSpace`；顶到上限时只报一次警告 |
| `tablet/PortholeEditorHost.kt` `advanceTerrainBand`（舱内 T3） | 窗内同一条不变式：地形块画到 `rig.viewDistanceM`（≈1.8 km）而舱内天球半径只有 1 km，所以画天穹前**先**把这四层推到地形之外 —— 用的是同一个 `SurfaceSkyDistance`，不另立口径 |

组合根只在**一处**决定这个量，渲染循环里没有 `if (radius > x)` 这类分支。

**舱内 T3 也是同一个问题**：窗内天球半径是 1 000 m（穹顶 980 m），而地形块画到 ≈1.8 km；
所以 `PortholeEditorHost.advanceTerrainBand` 在画天穹前调同一个 `setSkyLayerRadiusM`。
窗内没有逐层显隐开关，像素级 A/B 做不了 ⇒ 这一侧的判据只到"日志里半径真的写了"。

不变式（修复后必须一直成立，可断言）：

> 地表 Stage 的天空层（大气穹顶 / 云穹顶 / 云团壳 / 太阳盘）半径 **必须大于同一帧地形
> 的最远覆盖半径**：`skyRadiusM × SKY_DOME_RADIUS_SHARE > 地形视距`，否则加法天空层会用
> 深度测试压在地形上，出现以锚点为圆心、半径 `√(R² − 眼高²)` 的硬边。

### 4.3 同源问题：`skyAnchor` 是否跟眼（§9 末尾那条）

`porthole/PortholeSpace.kt` `worldFullyDormant(state)` 对 `state.apertureless`（地表 Stage）
**恒返回 `false`** ⇒ `followEye()` 不会进入休眠分支；`SurfaceWorldRig.update()` 每帧调
`space.followEye(...)`。本轮复测：出舱后 `avatar travel 20 0`，`dome on/off` 的差异**全部**
压在地平线以上（§5），说明锚点确实跟着眼睛走、没有"走出 10 m 就看到一个亮球"的残留。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 代码取证 | 半径链 `10 × 0.98 = 9.8 m` vs 地形 1948 m，材质 `ADD + depthTest` | — |
| 模拟器 · 分层 A/B（修复前） | 离锚点 25 m 处 `surface world ship off` → `dome off`，差异**只出现在近场底部条带**（`y=1643..2063`），其余像素逐点相同 | `模拟器已验证` |
| 模拟器 · 隔离（修复前） | `terrain off` + `dome on`（其余图层关）→ 画面出现**一个约 10 m 的亮球**（`.tmp-shots/arc/dome_only.png`）；`terrain off` + `dome off` → 全黑 | `模拟器已验证` |
| 单测 · 半径规则 | `SurfaceSkyDistanceTest` 5 条：`1.5 × 1832 m = 2748 m > 1832 m`、未报视距退回 10 m、视距变大则单调变远、顶到 40 km 要报不变式失效、上限边界 `40 km / 1.5` | `JVM 已验证` |
| 日志 · 半径真的写了 | `PORTHOLE-SPACE: 地表天空层半径 -> 2748.7m 缩放=280.475× 网格半径=9.80m 天球半径=10.00m`（`T3-DIAG 雾饱和=1832m`） | `模拟器已验证` |
| **修复后 · 同机位 A/B** | `P1_dome_on.png` vs `P2_dome_off.png`（出舱 + `avatar travel 20 0` + `ship off`）：全图平均差 **35.22**，上半屏 **70.44**，**下半屏 0.00**；差异行区间 `y=134..1101`（968 行）**全部在地平线以上** | `模拟器已验证` |
| 修复后 · 圆弧 | 地平线以下逐点相同 ⇒ 叠在路面上的那圈硬边消失（硬边 = 两层之间的差，差为 0 就不存在边界） | `模拟器已验证` |

**未验证的部分**：

- ~~云穹顶 / 云团壳的缩放只验证了"写进实体"，画面上验证不了~~ → **2026-11-28 已在钉点补验，见 §5.1**；
- **太阳盘缩放**：已补像素判据（见 [BUG-0216](BUG-0216-t3-sun-disk-not-rendered.md) §5，同一轮修复 + 取证）；
- 真机未验证。

### 5.1 云层在"有云落点"的补验（2026-11-28，钉点 `-60°/30°`）

**为什么必须换落点**：上一轮的落点（`0°N/180°E` 一带）整片天空 `alpha>0.02` 占比 0.0%，
云层本来就不出像素，`cloud on/off` 差 0.00 是**内容正确**，判不了缩放。按
[BUG-0167](BUG-0167-t3-has-no-volumetric-clouds.md) §25.4 的钉点复测。

| 项 | 读数 / 结论 |
| --- | --- |
| 落点 | `land 5 2 -60 30` → `landing start` → `DOCKED` → `sun phase 30` → `egress`（`T3-DIAG 太阳·地法线=0.50`） |
| 云层真的建起来了 | `云穹顶不透明度 顶点=12513 alpha>0.02 占比=19.1% max=0.135 mean=0.011`；`云团粒子 已建 … 顶点=44400`，探针首片 `色 alpha=0.784 可见=true` |
| 缩放真的写了 | `PORTHOLE-SPACE: 地表天空层半径 -> 2748.7m 缩放=280.475× 网格半径=9.80m 天球半径=10.00m` |
| 同机位 A/B（`ship off` + `avatar travel 20 0`，`cloud on` vs `off`） | 全图平均差 **60.60**、最大 **201**、`diff>10` 占 **36.99%**；差异区 `y=134..1358` |
| 不压地 | 地平线在 `y≈1748`；差异最大行 **1358**（高出地平线约 18°）；**底部地面带 `y≥1800` 逐点相同（平均差 0.000、最大 0）** |
| 没有"以锚点为圆心的圆盘 / 圆环" | 差异图是**两组分离的亮团 + 中间暗缝**，且一直延伸到画面左右边缘（左缘 `y=156..1144` 全是强差）⇒ 结构由云场内容决定，不是缩放后的球面轮廓 |
| 明暗跨度 | 有云区 ≈200/255、晴空缝 ≈50/255 ⇒ 云不是"一层灰"（与 `CloudPuffMeshTest` 的明暗跨度判据同向） |

档位：`模拟器已验证`（形状/遮蔽/是否压地）。**不能**据此断言真机观感或帧率。

**仍未验**：云穹顶与云团各自单独出图的份额（调试通道没有把它们分开的开关）；
真机。


## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.*"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.*"
```

人工 / 日志判据（无法 JVM 化）：

1. `landing start` → 5 m 停靠 → `egress` → `avatar travel 25 0`（先离开船体，避免遮挡）。
2. `surface world dome off` / `on` 同机位各一张：**地平线以下的地面像素必须逐点不变**
   （允许 ±2/255 的抖动）；若仍有大块差异 ⇒ 穹顶仍在压地形。
   跑法（本轮实测的那条）：
   ```powershell
   .\tools\debug\send-command.ps1 "surface world dome off"; python tools\emulator\shot.py .tmp-shots\a.png
   .\tools\debug\send-command.ps1 "surface world dome on";  python tools\emulator\shot.py .tmp-shots\b.png
   python .tmp-shots\arc\rowdiff.py .tmp-shots\a.png .tmp-shots\b.png   # 要求「下半屏平均差=0.00」
   ```
3. `adb logcat -s SpaceTraveler | Select-String "地表天空层半径"` 必须打出
   `-> <N>m 缩放=<k>× 网格半径=9.80m`，且 `<N>` **大于** 同一条 `T3-DIAG` 里的 `雾饱和=`。
4. 抬头：天空梯度（地平线→天顶）必须照旧；夜面必须照旧（不许因为半径变化变黑）。
   本轮复测：地平线以上仍有 70.44 的平均差（天空层照常画），天顶份额 `(0.105, 0.182, 0.378)`
   未变。
5. 云层（钉点 `-60°/30°`，判据见 §5.1）：
   ```powershell
   .\tools\debug\send-command.ps1 "land 5 2 -60 30"; .\tools\debug\send-command.ps1 "landing start"
   # 等 DOCKED → sun phase 30 → egress → avatar travel 20 0 → surface world ship off
   .\tools\debug\send-command.ps1 "surface world cloud on";  python tools\emulator\shot.py .tmp-shots\c1.png --burst 6
   .\tools\debug\send-command.ps1 "surface world cloud off"; python tools\emulator\shot.py .tmp-shots\c2.png --burst 6
   ```
   判据：`diff>10` 的像素占 **20% 以上**（本轮 36.99%）、最大差 >150、且差异区**全部在地平线以上**、
   底部地面带 `y≥1800` 平均差 **0.000**。日志侧同时要看到
   `云穹顶不透明度 … alpha>0.02 占比≈19%` 与 `云团粒子 … 顶点=44400`。
   ⚠ 在**没有云**的落点上 `cloud on/off` 差 0.00 是合法的（`BUG-0167` §25），不要当回归。

## 7. 踩坑教训

1. **"天空层"不是一个 10 m 的小球就该当背景用**：只要它开 `depthTest` 又不写深度，
   它就必然和任何更远的东西比深度。半径必须先满足"比场景里所有东西远"，再谈颜色。
2. **加法天空层会把缺陷伪装成"曝光/雾/反照率"**：它抬亮的是整片中远景，
   看起来像"地面发白"，而不是某个图层错位。
3. **分层 A/B 必须留"地形开、只关天空"这一档**。本轮之前所有 A/B 都是
   "地形整体开关"，这个组合没被跑过，所以 10 m 半径活了很久。
4. 屏幕定格时 `dome off` 的截图与 `dome on` **逐字节相同**（`.tmp-shots/arc/dusk_dome.png`
   与 `dusk_nodome.png` 同 hash）——别把"没变化"当成"这一层不影响画面"，
   先证明帧是活的（`recheck.png` 也是同一 hash 才确认定格）。
5. **"这一层开关差 0.00"要先查"这一层有没有东西"**：本轮查云的可见性时，
   `cloud on/off` 差 0.00，第一反应是"我刚才把它的缩放改坏了"；实际是那一天的落点上
   顶点 alpha **全为 0**（`T3-SKY: 云穹顶不透明度 … max=0.000`）。判据要落在**数据**上，
   不要只用"开关没有视觉差"推断原因。为此在 `buildCloudDome` 加了一行一次性的
   alpha 分布探针（注意：alpha 全 0 也可能是该落点的晴空内容，见 `BUG-0167` §25）。

**如果只能留一句**：地表世界的天空球半径必须大于地形视距，否则加法层会用深度测试
盖住地面，留下一圈以锚点为圆心的硬边。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-28 | 模拟器 6.2.1（地表 Stage） | 5 m 停靠 + 出舱 + 视线 −8° | —（首次） | — |

## 9. 决策记录与遗留

### 9.1 三条修法的裁决（2026-11-28 拍板：方案 B）

| 方案 | 做法 | 代价 | 裁决 |
| --- | --- | --- | --- |
| **B（采纳）** | 只给**穹顶这一类几何**单独一个半径 `clamp(1.5 × 地形视距, 10 m, 40 km)`（本轮实测 **2748.7 m**），天球壳 / 星点 / 深空仍留 10 m | 同一个世界里出现两个"半径"口径，需要一条断言与注释锁住 | ✅ 顶点数不变、内存几乎不变（C36 风险最小）；星点角径本来就按角度给，视觉无差 |
| 甲 | 整个地表世界的 `skyRadiusM` 放大到 1.5 × 地形视距 | 星点 / 晕圈 / 深空 / 闪光壳全部等比放大 | ❌ 要走一遍 C36 复测（2 km 档在模拟器上曾 OOM），收益与 B 相同 |
| 乙 | 壳留 10 m，靠"背景壳先画、地形后画"的提交顺序 | 地形比壳远 200 倍，顺序一变整层消失 | ❌ 判据不可靠 |

### 9.2 遗留（不属于本缺陷）

1. **云层在本地表落点上整片透明**：`T3-SKY: 云穹顶不透明度 … alpha>0.02 占比=0.0% max=0.000`
   + `云团粒子 顶点=0`。按 `BUG-0167` §25 这既可能是"该落点就是晴空格子"（内容正确），
   也可能是又一次 `slabSpan` 判成地下；本轮**没有**按钉点判据复测，故记 `未验证`。
   为此在 `buildCloudDome` 加了一行一次性的 alpha 分布探针，下次按钉点复测时直接读它。
2. **太阳盘是否出像素**仍是 `BUG-0168` / V7 尾项；它现在同样被缩放到 2748.7 m，
   一旦云的 alpha 或日盘的可见性有结论，要在同一条判据下复测。
3. 真机未验证。
