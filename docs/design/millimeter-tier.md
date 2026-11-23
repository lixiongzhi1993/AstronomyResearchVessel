# 毫米档：定义、落地与验收

- 定案日期：2026-11-17
- 适用：T3 真几何地形的近场（`docs/design/t3-terrain-implementation-plan.md` §6.4 / §7 的展开）
- 依据：V3 深度实测（KB [`06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) §4.0.6 / §4.0.7）
- 档位：定义与算术 `模拟器已验证`；**调试读数（`surface mm` / `used`）`模拟器已验证`（2026-11-17 现场四条回执）**；
  近带常驻 **`模拟器已验证`（合成位姿，`surface pin` 回执）** —— 真实相机驱动仍 `未验证`（等切片 D）；
  薄壳接线 `未验证`（依赖切片 D）
- 状态：**M0–M3 已落地（2026-11-17）** —— 纯逻辑 18 例单测 + `surface mm` 调试读数 +
  近带常驻（`pinnedChunks`）+ 薄壳审计（`auditShell`）；M4 已拿到 V-1 / V-2 / V-4 / V-8 的现场回执

---

## 0. 一句话结论

**毫米档 = 以眼睛为中心、半径 30 m 的距离带；契约是"前后差 1 mm 的两层靠深度缓冲必须分得开"**
（实测在 30 m 处量子 0.5 mm，1 mm 间隔时后方块完全被挡，余量 2 倍）。

它**不是**新的渲染层，也不产生新的 LOD 档，只有三个职责：

1. **薄壳让位的唯一算法**（贴地薄壳 / 水膜 / 航线 / 足迹 / 接触阴影离地表多远）；
2. **近带常驻的判据**（毫米档内的地形块不许被淘汰）；
3. **细节可见性的边界**（哪种尺度的起伏在这个距离上还值得画）。

| 量 | 定案值 | 依据 |
| --- | --- | --- |
| 档半径 | **30 m** | 实测 30 m 处量子 0.5 mm ⇒ 1 mm 契约成立且留 2× 余量 |
| 契约量子 | **1 mm** | 用户要求"量子做到 1 mm"；等于 2 × 实测量子 |
| 薄壳让位（沿视线） | `max(1 mm, 2·q(d))` | 档内恰好 1 mm；档外随量子涨 |
| 薄壳让位（沿法线） | 深度让位 ÷ `max(cos, 1/12)`；**算出来超过 50 mm 就不许画这层薄壳** | 掠射时深度差 = 法线让位 × 入射余弦；> 50 mm 的缝隙已经看得出来 |
| 薄壳最远距离 | **1 km** | 1 km 处让位要 2 m，已不是"薄壳" |
| 毫米起伏可见上限 | **≈ 1–2 m**（1 px ≈ 1 mrad） | 30 m 处一个像素覆盖 3 cm，1 mm 起伏只有 0.03 px |
| **不做** | 顶点级毫米位移、单独 10 m / 50 m 渲染层、polygon offset | 见 §7 |

---

## 1. 定义：为什么"深度精度"必须比像素足迹细

空间精度（1 px 覆盖多少米）与深度精度（前后差多少米才分得开）是两个量，差一个数量级。
下表的"1 px"按 **1 mrad/px** 算 —— 产品窗的实际角宽在 **0.5–1 mrad/px** 之间
（`2 × 半宽 / 眼到窗距离 / 窗宽像素`，逐窗不同），取 1 mrad 是偏保守的一端：

| 距离 | 1 px 约覆盖（1 mrad/px） | 该距离的深度量子 | 比值 |
| --- | --- | --- | --- |
| 1 m | 1 mm | 0.3 µm | 3 000× |
| 3 m | 3 mm | 2.7 µm | 1 100× |
| 10 m | 10 mm | 28 µm | 360× |
| **30 m** | **30 mm** | **0.5 mm** | **60×** |
| 100 m | 100 mm | 4.5 mm | 22× |
| 1 km | 1 m | 1 m | 1× |

两点后果：

1. **看得见的起伏尺度**由像素决定：30 m 处 1 mm 只有 0.03 px，画出来也没用 ⇒
   "毫米级几何"只在 **1–2 m** 内有视觉意义（座舱装置、着陆支架、0.5 m 悬停时的碎石）。
2. **闪烁**由深度决定，是**时间域**伪影：两层表面相差 1 mm 时，像素本身分不出它们，
   但深度缓冲会随视点变化在两个面之间反复选边 ⇒ 大面积闪。
   **所以深度契约必须比像素足迹细 1–2 个数量级，这正是毫米档存在的理由。**

一句话：**毫米档保证"不闪"，不承诺"看得见毫米"**。这两件事不要混写进验收。

---

## 2. 尺度推导：为什么是 30 m（而不是 10 / 50 / 100）

实测（KB 06 §4.0.7，宇宙世界容器，名义距离；探针原点的有效距离比名义小 4–5 m）：

| 名义距离 | 实测量子 | 1 mm 契约的余量 | 结论 |
| --- | --- | --- | --- |
| 10 m | 28 µm | 35× | 精度富余，但**几何上没有第二档**：L19 块边长 19 m、顶点间距 0.8 m，10 m 内只有一块的一部分 |
| **30 m** | **0.5 mm** | **2×** | **取它**：与最近一环（19 m 块）同量级，且 1 mm 时有确定的 2 倍余量 |
| 50 m | 1.0 mm | 1×（卡边） | 实测 1 mm 时蓝块只剩 4.3%，任何偏差（真机 / 视点）都会掉出契约 |
| 100 m | 4.5 mm | 0.22× | 差 4.5 倍，不能叫毫米档 |

补三条工程理由：

- **30 m ≈ 1.5 × 最近环块边长（19 m）**：毫米档跨"中心块 + 邻块的一半"，
  与 `TerrainLodPolicy` 的 ring0 3×3 布局对齐，不需要为它单独开一档。
- **30 m 的浮点余量**：锚点相对坐标下 float32 在 30 m 的 ulp 是 **3.8 µm**，
  比深度量子（0.5 mm）小 130 倍 ⇒ 几何精度永远不是瓶颈，`size` 只由深度决定。
- **不再设 10 m 档**：没有任何几何落点需要它（见上表第一行）。
  它的量子（28 µm）作为"档内最深余量"留在读数里，不单独成档。

**反解校验**：`DepthPrecisionModel.distanceForDepthResolutionM(0.5 mm, n = 0.05 m, far = 40 km)`
给 20.5 m，`n = 0.14 m` 给 34.3 m；实测值 30 m 落在两者之间 ⇒ 阶梯以**实测值**为准，
公式只用于反算与自查（KB 06 §4.0.7 的"近平面不可设"那条）。

---

## 3. 三条规则

### 3.1 深度契约（薄壳让位）

任何两层"本应贴在同一个地表上"的面（水膜、航线、足迹、标线、接触阴影、草地贴片），
沿**视线方向**的间隙必须 ≥

```
requiredDepthGapM(d) = max(1 mm, 2 · quantumM(d))
```

档内恒为 **1 mm**（因为 `quantumM(30 m) = 0.5 mm`）；档外按阶梯涨到 2 mm（50 m）/ 9 mm（100 m）/ 2 m（1 km），
**超过 1 km 禁止薄壳**（2 m 的缝隙已经看得出来）。

沿**法线**的让位要除以入射余弦：掠射时法线挪 1 mm 只换来 `1 mm × cos` 的深度差。

```
requiredNormalOffsetM(d, cos) = gapM / clamp(cos, 1/12, 1)     // 不夹上限
placementFor(d, cos)          = null  若 d > 1 km 或上式 > 50 mm
```

**为什么"不夹上限而是拒绝"**：把 24 m 的让位夹到 50 mm，等于悄悄破坏 1 mm 契约 ——
那一层会照旧闪。正确的降级是**不画这层薄壳**（或者让它退化成顶点色/贴图的一部分）。
50 mm 在 30 m 处是 1.7 px，已经是肉眼可辨的"浮空"，不是薄壳了。

`1/12` 与 `PlanetSurfaceRecipe.MIN_INCIDENCE_COS` / CPU 光栅的 `MAX_GRAZING_STRETCH = 12`
是同一个数，不要另立一个。

**算例**（地球，眼高 9 m）：

| 薄壳位置 | 入射余弦 | 深度让位 | 法线让位 | 常见落点 |
| --- | --- | --- | --- | --- |
| 正下方 1 m | 1.0 | 1 mm | **1 mm** | 着陆支架底座、贴地标线 |
| 前方 10 m | 0.67 | 1 mm | **1.5 mm** | 停机坪标线、足迹 |
| 前方 30 m | 0.29 | 1 mm | **3.5 mm** | 航线、水膜边缘 |
| 前方 30 m，眼高 1.6 m | 0.05 → 夹到 1/12 | 1 mm | **12 mm** | 贴地航拍视角的水膜 |

12 mm 在 30 m 处 = 0.4 px，**看不出来**；这就是"毫米档的让位是免费的"的量化依据。

### 3.2 近带常驻（**M2 已落地 2026-11-17**）

- 判据：**块中心到眼睛**的距离 ≤ `MillimeterTier.RADIUS_M`（30 m）⇒ 该块进入常驻集。
  几何连接在 `TerrainLodPolicy.millimeterPinnedChunks(...)`，阈值只在 `MillimeterTier`；
  `TerrainStreamer` 只消费 `TerrainStreamRequest.pinnedChunks`，它不知道 30 m 这个数。
- 常驻块**不许被 LRU 淘汰**，哪怕这一帧已经不在计划里（环数下调 / 槽位裁剪 / 漂过半块）。
  这就是常驻的全部意义：先按"是否在本帧计划里"过滤一遍，常驻就退化成本来已有的保护。
- 常驻块排在生成 / 上传队列**最前**；计划外的常驻块在任务里记 `ringIndex = -1`。
- 槽位不够时**降级而不是死锁**：钉超过槽位总数的点按地址序保留前 `slotCapacity` 个，
  其余计入 `TerrainStreamTick.droppedPinnedCount`；`statusText()` 与 `describe()` 都带 `常驻=`。
- **离开地形带时（`isTerrainEnabled = false`）常驻不拦路**：那条分支照旧逐帧全部归还，
  否则状态机会永远停在 `EVICTING`（这正是曾经踩过的坑）。
- 为什么需要它：薄壳只对"看得见的那块地面"有意义；块被淘汰又重建，薄壳会跟着重建，
  表现为"脚下标线周期性闪一下"。这不是深度问题，是**生命周期**问题。

**实测（JVM，2026-11-17）**：9 m 悬停时最近一环 9 块的中心距是
`31.04 / 23.26 / 33.07 / 23.84 / 9.00 / 23.84 / 33.07 / 23.26 / 31.04` 米 ⇒ **常驻 5 块**
（中心 + 四邻；两个对角在 31–33 m 外）。所以"贴地就常驻 9 块"是错的：gnomonic 网格在离面心
远的地方中心距被拉宽（≈22.5 m 而不是块边 19.1 m）。305 m 巡航时 0 块。

**设备回执（2026-11-17，`surface pin`，合成位姿）**：脚下方向取立方球面心 `(0,1,0)` 时是
**4 块**；也就是说常驻块数**随脚下方向落在格内的位置变**（4–6），不能当常数。
回执里 `常驻被淘汰=0`、三段的 `槽位=9/9` 守恒、`上传=18 次 均=5.55ms 最坏=10.05ms`。

### 3.3 细节可见性边界

用 `visibleFeatureM(d, angularTexelRad) = d · angularTexelRad` 判断"这个尺度的起伏在 d 处还有没有 1 px"：

- 足迹 / 标线 / 薄壳的**图案**（不是让位）只在 `特征尺寸 ≥ visibleFeatureM` 时生成；
- 更细的图案交给片元的高频噪声（`PlanetSurfaceRecipe` 的细节频带），不生成几何；
- **毫米档不新增细节频带**：`NearSurfaceDetail` 已按纹素地距从 8 m 淡出到 400 m，
  再加一层"毫米门控"就是第二个闸门，违反"扩展点唯一"。

---

## 4. 接口设计

### 4.1 M0：`surface/MillimeterTier.kt`（纯逻辑，**已落地 2026-11-17**）

```kotlin
object MillimeterTier {
    /** 档半径（米）：实测 30 m 处量子 0.5 mm，1 mm 契约留 2 倍余量。 */
    const val RADIUS_M = 30.0

    /** 契约量子（米）：前后差 1 mm 的两层必须靠深度缓冲分得开。 */
    const val CONTRACT_QUANTUM_M = 1.0e-3

    /** 掠射拉伸上限，与 PlanetSurfaceRecipe.MIN_INCIDENCE_COS 同源（12 倍）。 */
    const val GRAZING_STRETCH_LIMIT = 12.0

    /** 法线让位上限（米）：算出来超过它 ⇒ `placementFor` 返回 null（不夹上限、不静默画）。 */
    const val MAX_NORMAL_OFFSET_M = 0.05

    /** 允许画贴地薄壳的最远距离（米）。 */
    const val THIN_SHELL_MAX_DISTANCE_M = 1_000.0

    /** 实测阶梯的一个锚点：距离（米）与它上面实测出的量子（米，取区间上界）。 */
    data class Anchor(val distanceM: Double, val quantumM: Double)

    /** 实测阶梯（距离 m → 量子 m），取每次实测区间的**上界**。 */
    val MEASURED_LADDER: List<Anchor>

    /**
     * 该距离上的深度量子（米）。
     *
     * 相邻锚点之间按 `q ∝ z²` 在 log-log 上插值；**小于首个锚点（10 m）时按
     * `q = (q₁/z₁²)·z²` 外推**（1 m 处给 0.3 µm，与几何 ulp 同量级）；
     * 超过 40 km 按最后一个锚点的系数外推，调用方不得把结果用于 > 40 km 的深度判据。
     */
    fun quantumM(distanceM: Double): Double

    /** 某个量子能维持的最大距离（米）。 */
    fun distanceForQuantumM(quantumM: Double): Double

    /** 是否落在毫米档内（只按距离判，不参与渲染决策）。 */
    fun isInTier(distanceM: Double): Boolean

    /** 沿视线的薄壳让位（米）。 */
    fun requiredDepthGapM(distanceM: Double): Double

    /** 沿法线的薄壳让位（米，不夹上限）；`incidenceCosine` 取 |dot(视线, 法线)|。 */
    fun requiredNormalOffsetM(distanceM: Double, incidenceCosine: Double): Double

    /** 该距离一个像素覆盖的米数（"多细的起伏还有 1 px"）。 */
    fun visibleFeatureM(distanceM: Double, angularTexelRad: Double): Double

    /** 一行读数，给 `surface mm status` 与日志用；只含本对象能算的量。 */
    fun describeStatus(distanceM: Double, angularTexelRad: Double, incidenceCosine: Double): String
}
```

**阶梯表（唯一真相，来自实测，取上界）**

| 距离 (m) | 量子 (m) | 出处 |
| --- | --- | --- |
| 10 | 3.0e-5 | 测 28 µm，向上取整 |
| **30** | **5.0e-4** | 测 0.5 mm（0.40–0.60 两点拟合） |
| 50 | 1.0e-3 | 测 1.0 mm |
| 100 | 4.5e-3 | 测 4.5 mm |
| 1 000 | 1.0 | 测 0.4–1 m，取上界 |
| 4 650 | 25.0 | 测 8–25 m，取上界 |
| 10 700 | 150.0 | 测 120–150 m，取上界 |
| 40 000 | 2 500.0 | 测 1 000–2 500 m，取上界 |

**不变式（写成单测）**

| 编号 | 不变式 |
| --- | --- |
| I-1 | `quantumM(30.0) == 5.0e-4`（±1e-12），且 `2 · quantumM(30) ≤ CONTRACT_QUANTUM_M` |
| I-2 | `quantumM` 严格单调递增；每个锚点处等于表值 |
| I-3 | `isInTier(d)` 当且仅当 `d ≤ 30`；`distanceForQuantumM(5e-4) ≈ 30`（±0.05） |
| I-4 | `requiredDepthGapM(d) ≥ 2 · quantumM(d)`，且 `d ≤ 30` 时恒为 1 mm |
| I-5 | `requiredNormalOffsetM(d, 1.0) == requiredDepthGapM(d)`；掠射时等于 12 倍（不夹上限） |
| I-6 | `visibleFeatureM(d, w) = d · w`，且 `visibleFeatureM(30, 1e-3) = 30 mm` |
| I-7 | `placementFor(d, cos)` 在 `d > 1 km` **或**法线让位 > 50 mm 时返回 **`null`**（不许夹上限后静默画薄壳） |

### 4.2 M1：`surface mm`（调试入口，**已落地 2026-11-17**）

```
surface mm [distance <米>] [cos <余弦>] [angle <毫弧度>] [gap]
```

| 写法 | 回什么 |
| --- | --- |
| `surface mm` / `surface mm status` | 整段读数（下面两块） |
| `surface mm distance 100` / `surface mm 100` | 换考察距离（裸数字按米处理，与 `surface depth <米>` 同口径） |
| `surface mm cos 0.29` | 给入射余弦（掠射时让位放大 1/cos） |
| `surface mm angle 2` | 给一个像素的张角（**毫弧度**，进来除 1000），用于"可见特征"那一行 |
| `surface mm used 3.45` | 给某个薄壳**实际用的**法线让位（毫米），末尾追加合规判定（M3） |
| `surface mm gap` | 只回薄壳落位与"这一层该不该画" |

回执（30 m / 正对 / 1 mrad 的缺省情形）：

```
MM-TIER: 半径=30.0m 契约=1.0mm 量子@30.0m=0.50mm 余量=2.0x 档内=是
         薄壳让位(视线)=1.00mm 法线@cos1.00=1.00mm 可见特征=30.0mm
薄壳：允许 深度让位=1.00 mm 法线让位=1.00 mm（d=30.0m cos=1.00）
```

给了 `used` 时末尾再追加一行审计（M3）：

```
surface mm distance 30 cos 0.29 used 1
→ 薄壳审计：**让位不足** 使用=1.00mm 应然=3.45mm 差=2.45mm
```

- 第一段（`MM-TIER:`）来自 [MillimeterTier.describeStatus]；第二段来自执行端，把
  [MillimeterTier.placementFor] 的 `null` 拆成**具体理由**（超 1 km / 让位超 50 mm），
  并明确写"拒绝"——只回 `null` 会让排查反过来猜是哪个判据没过。
- **三个输入都不给时用固定缺省**（30 m / cos 1 / 1 mrad），不读眼位与当前场景：
  读数必须两次下发之间可比（截图 A/B 的纪律），眼位在真机上一直在动、模拟器里恒为 0（KB C58），
  混进输入会让"同一个问题"给出不同数字。
- **只读**，不改渲染状态（探针类指令不产生副作用，便于连拍对比）。
- 原计划里的"第三行 = 最细环 / 块边 / 常驻数"：**M2 落地后可以在回执里追加 `常驻=k`**
  （`TerrainStreamer` 已有 `pinnedChunkCount`），但那需要调试指令拿到流式调度的当前帧 —— 等切片 D
  把 streamer 接进组合根时一起加，现在不写一个恒为 `0` 的假读数。

### 4.3 M2：`TerrainStreamer` 常驻（**已落地 2026-11-17**）

`TerrainStreamRequest` 增一个字段：

```kotlin
/** 本帧禁止淘汰的块（毫米档内）。空集 = 无常驻。 */
val pinnedChunks: Set<TerrainChunkKey> = emptySet()
```

`TerrainStreamTick` 增两个只读字段：`pinnedChunkCount`（生效的常驻数）、
`droppedPinnedCount`（钉了但槽位总量装不下的数），两者都进 `describe()` / `statusText()`。

行为（四条，都有单测）：

| 规则 | 为什么 |
| --- | --- |
| 淘汰循环跳过常驻块（**不按"是否在本帧计划里"过滤**） | 常驻的意义就是"不在计划里也不许淘汰"；先过滤等于没做 |
| 生成 / 上传队列把常驻排最前，计划外的常驻记 `ringIndex = -1` | 脚下缺一块比外环缺一块严重得多 |
| 钉超过槽位总数时按地址序保留前 `slotCapacity` 个，其余计 `droppedPinnedCount` | 降级要可数，不能静默丢 |
| `isTerrainEnabled = false` 时**忽略**常驻，照旧逐帧全部归还 | 否则状态机永远停在 `EVICTING`（已踩过的坑，有回归锁） |
| 常驻集由 `TerrainLodPolicy.millimeterPinnedChunks(...)` 算，阈值仍只在 `MillimeterTier` | 单一所有者：streamer 不知道 30 m 这个数 |

`onBuildFinished` 的"算完还需不需要"也把常驻算进去（否则常驻块的生成结果会被当场丢弃）。

### 4.4 M3：薄壳单一入口（**已落地 2026-11-17**）

```kotlin
// 都在 MillimeterTier 里：让位与"该不该画"是同一个判据，拆开会出现两套阈值。
MillimeterTier.ThinShellPlacement(val depthGapM: Double, val normalOffsetM: Double)

/** 所有贴地薄壳的唯一入口（水膜 / 航线 / 足迹 / 标线 / 接触阴影 / 草地贴片）。`null` = 禁止薄壳。 */
fun MillimeterTier.placementFor(distanceM: Double, incidenceCosine: Double): ThinShellPlacement?

/** 对**实际用的数值**下判断（M3 的验收工具）：合规 / 让位不足（含差额）/ 应拒绝。 */
fun MillimeterTier.auditShell(distanceM: Double, incidenceCosine: Double, usedNormalOffsetM: Double): ShellAudit
```

- 薄壳构造器**只能**通过 `placementFor` 取让位；禁止各自写 `1 mm` / `2 mm` 常量。
- **现状（2026-11-17 检索结论）**：项目里**还没有**任何一种贴地薄壳（水膜 / 航线 / 足迹 / 标线 /
  接触阴影 / 草地贴片），所以"改各构造器"这一步无对象可改。M3 先把**入口 + 验收工具**做实：
  第一种薄壳出现时直接调用，并有 `surface mm used <毫米>` 可以当场判"你写的常量够不够"。
- 散落的 1 mm / 2 mm 都已确认是 **Room 容器内**的装置间隙，**不属于**毫米档：
  `StarMapConsoleMount.PANEL_SURFACE_GAP_M`、`SettingsTablet.PANEL_SURFACE_CLEARANCE_M`、
  `PortholeVisual.ROOT_LIFT_OFF_NORMAL_M`。三处注释已改为指向本文档，说明"数值碰巧相同、
  深度预算差三个数量级"（2.5 m 处量子 < 1 µm）。
- 为什么必须有 `auditShell` 而不是只有 `placementFor`：后者只管算，管不住"有没有人绕过它"。
  绕过的症状是**偶发闪烁**（视点一动才闪），单帧截图看不出来 —— 必须能对任意实际数值下判断。

### 4.5 不新增的接口

- 不加 `isVisibleMillimeterDetail(d)` 之类的第二个可见性闸门（§3.3 已说明理由）。
- 不加"毫米档 LOD 级别"：级别仍由 `TerrainLodPolicy.finestLevel` 按离地高度算。

---

## 5. 切片与验收

| 片 | 内容 | 出什么 | 验收 | 阻塞 |
| --- | --- | --- | --- | --- |
| **M0** | `MillimeterTier.kt` + `MillimeterTierTest.kt`（I-1…I-7 共 18 例） | ✅ **已落地（2026-11-17）**：纯逻辑，`surface` 包可直接引用 | `:app:testDebugUnitTest` 全绿（18 例） | 已完成 |
| **M1** | `surface mm [distance\|cos\|angle\|gap]` 调试指令 + 两段读数 | ✅ **已落地（2026-11-17）**：`DebugCommand.ShowMillimeterTier` + 解析 + 执行端；4 例解析单测（含越界拒绝） | 模拟器已验证：四条指令（默认 / `used` 不足 / `used` 合规 / `gap`）都有回执，读数与 §1 定案值一致（见 §5.1） | 已完成 |
| **M2** | `TerrainStreamRequest.pinnedChunks` + 淘汰跳过 + 优先生成 + 降级记账 | ✅ **已落地（2026-11-17）**：`TerrainLodPolicy.millimeterPinnedChunks` + `TerrainStreamer` 消费；5 例调度单测 + 4 例几何单测；另加设备侧驱动探针 `surface pin`（`debug/probe/surface/TerrainStreamProbe` + `surface/adapter/TerrainMeshPool`） | JVM：常驻块出了计划不归还、离开 T3 不拦路、优先生成、超槽位记账、贴地/巡航的常驻块数。**模拟器已验证（合成位姿）**：`常驻生效=是（悬停 4 块 / 巡航 0 块） 常驻被淘汰=0 槽位守恒=是 上传失败=0 离带清空=是`（§5.2）。**仍未验证**：真实相机驱动（要等切片 D 的 `terrainRoot`，模拟器没有着陆路径） | 已完成 |
| **M3** | `placementFor` 单一入口 + `auditShell` 审计 + `surface mm used` | ✅ **已落地（2026-11-17）**：`auditShell` / `ShellAudit`（合规 / 不足含差额 / 应拒绝）+ 4 例审计单测 + `used` 子指令 2 例解析；三处 Room 间隙常量加指向注释。**当前没有贴地薄壳实现**，无构造器可改 | JVM：四态判定、单位（毫米进、米出）、越界拒绝；模拟器已验证：三种判定（不足 2.45 mm / 合规 / 应拒绝）都能从 CLI 触发 | 已完成 |
| **M4** | 验收取证 | 截图 / 日志证据 | 见下面四条 | M1 + M2 + M3 |

**验收判据（M4）**

| # | 手段 | 通过条件 | 档位 |
| --- | --- | --- | --- |
| V-1 | `surface depth 30 sep 0.001 behind` | 蓝块像素 **= 0**（1 mm 完全分得开） | 模拟器已验证（2026-11-17 已有此数据） |
| V-2 | `surface depth 30 sep 0.0006 behind` | 蓝块 < 1%（余量下限的取证） | 模拟器已验证（实测 0.3%） |
| V-3 | 薄壳 A/B：同一薄壳分别按 `requiredNormalOffsetM` 与 **一半**让位摆，5 个视点连拍 | 合规组逐像素差 = 0；一半组出现变化像素 | 未验证（等第一种贴地薄壳实现） |
| V-4 | `surface mm` 与实测表一致 | 读数里 `量子@30.0m=0.50mm`、`余量=2.0x`、`可见特征=30.0mm` | 模拟器已验证（2026-11-17 回执，见 §5.1） |
| V-6 | 常驻集几何（JVM） | 9 m 悬停常驻 4–6 块（实测 5 块于脚下方向 `(0.2,0.3,0.9)`、4 块于面心 `(0,1,0)`；对角 31–33 m 外）、305 m 巡航 0 块、90 m 高度 0 块 | JVM 已验证（`TerrainChunkPlanTest`）；**模拟器已验证（合成位姿，§5.2）** |
| V-7 | 常驻不淘汰（JVM，60 帧） | 环数 3→1 时常驻块 5 帧内不出现 eviction；离开 T3 仍能回到 IDLE | JVM 已验证（`TerrainStreamerTest`）；**模拟器已验证（合成位姿：`常驻被淘汰=0`、`离带清空=是`）** |
| V-8 | 薄壳审计四态（JVM） | 1 mm@30 m 正对合规；1 mm@cos0.29 报差 2.45 mm；1 km 报应拒绝；cos 低于 1/12 仍按 12 mm 封顶 | JVM 已验证（`MillimeterTierTest`）；模拟器已验证前两态（§5.1） |
| V-5 | 真机重复 V-1 | 未测 | 未验证 |

V-1 / V-2 是**已经拿到的数据**，所以毫米档的定义不是推测；M4 只是把它变成可重跑的验收。

### 5.1 模拟器现场回执（2026-11-17）

进 Stage：`adb shell am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true`
（**不带 extra 会停在 2D 脚手架首页，调试端口连不上**，见 KB C57），
然后 `adb forward tcp:8766 tcp:8766` + `powershell -File tools/debug/send-command.ps1 "<指令>"`。

```
> surface mm
MM-TIER: 半径=30.0m 契约=1.0mm 量子@30.0m=0.50mm 余量=2.0x 档内=是
         薄壳让位(视线)=1.00mm 法线@cos1.00=1.00mm 可见特征=30.0mm
薄壳：允许 深度让位=1.00 mm 法线让位=1.00 mm（d=30.0m cos=1.00）

> surface mm distance 30 cos 0.29 used 1
薄壳：允许 深度让位=1.00 mm 法线让位=3.45 mm（d=30.0m cos=0.29）
薄壳审计：**让位不足** 使用=1.00mm 应然=3.45mm 差=2.45mm

> surface mm distance 30 cos 0.29 used 3.45
薄壳审计：合规 使用=3.45mm 应然=3.45mm

> surface mm gap
薄壳：允许 深度让位=1.00 mm 法线让位=1.00 mm（d=30.0m cos=1.00）

> surface mm distance 2000 cos 0.5 used 60
MM-TIER: 半径=30.0m 契约=1.0mm 量子@2000.0m=4270.60mm 余量=0.0x 档内=否
薄壳：拒绝 —— 距离 2.00km 超过 1 km 上限（这一距离的深度量子已是 4.27 m，不算薄壳了）；不许夹到上限（夹完照样闪）
薄壳审计：**应拒绝** —— 这个距离/掠射角下不该画薄壳，实际用了 60.00mm
```

结论：档半径 / 量子 / 余量 / 让位 / 审计四态在设备上与 §1、§3.1 的定案值逐位一致，
`used` 的差额算到 0.01 mm（2.45 mm = 3.45 − 1.00）。**档位：`模拟器已验证`。**

### 5.2 常驻集的设备回执（`surface pin`，合成位姿）

**为什么必须合成位姿**：模拟器没有着陆路径（调试指令只有 `arrival` / `star` / `tier` / `lever`），
相机到不了天体表面 9 m 处；切片 D 的 `terrainRoot`（ENU→Stage）也还没定型。
所以驱动方式是"真实流送器 + 真实 625 顶点网格 + 显式位姿"，池子里的实体**不可见**
（摆放要等 `terrainRoot`）。**回执只对调度 / 槽位 / 上传成本负责，不主张画面。**

```
> surface pin run
T3-PIN: 已开始（悬停 9m / 巡航 305m 各 90 帧，槽位 9）；稍后发 `surface pin` 读回执

> surface pin          （30 s 后）
槽位=9/建件9 占用=0 上传=18 次 均=5.55ms 最坏=10.05ms 失败=0
T3-PIN: A 悬停9m 帧=90 状态=DEGRADED 计划=9 丢=18 常驻=4 弃常驻=0 生成=9 上传=9 归还=0 淘汰常驻=0 在画=9 槽位=9/9 建件失败=0
T3-PIN: B 巡航305m 帧=90 状态=DEGRADED 计划=9 丢=18 常驻=0 弃常驻=0 生成=9 上传=9 归还=9 淘汰常驻=0 在画=9 槽位=9/9 建件失败=0
T3-PIN: C 离带（仍悬停9m） 帧=90 状态=IDLE 计划=9 丢=18 常驻=0 弃常驻=0 生成=0 上传=0 归还=9 淘汰常驻=0 在画=0 槽位=9/9 建件失败=0
T3-PIN: 判据 常驻生效=是（悬停 4 块 / 巡航 0 块） 常驻被淘汰=0 槽位守恒=是 上传失败=0 离带清空=是 综合=是
```

读法：

| 字段 | 含义 | 本次值 |
| --- | --- | --- |
| `槽位=9/建件9` | 池子建满 9 个 625 顶点槽位（会话内只 replace） | 9/9 |
| `上传=18 次 均=5.55ms 最坏=10.05ms` | 一次 `replaceWithMeshModel` 的真实成本 | 均值 5.55 ms，最坏 10.05 ms（S0 当年 9.29 ms 的口径复现） |
| `A … 常驻=4` | 悬停段的常驻块数（面心方向 ⇒ 4；`(0.2,0.3,0.9)` ⇒ 5） | 4 |
| `A … 淘汰常驻=0` | 常驻块一次都没被 LRU 归还 | 0 |
| `A/B … 丢=18` | 三环 27 块 > 9 槽 ⇒ 槽位裁剪 18 块、状态 `DEGRADED` | 18 |
| `B … 常驻=0` | 305 m 巡航时 30 m 档内一块都没有 | 0 |
| `C … 状态=IDLE 在画=0` | 离开地形带逐帧归还，最终干净退出 | ✔ |
| `槽位=9/9` | `在画 + 在飞 + 待传 + 上传中 + 空闲` 守恒 | ✔ |

**档位：`模拟器已验证`（合成位姿）。** 它证明的是"调度 + 槽位 + 上传成本"，
**不证明**"地形在画面上的位置对不对" —— 后者是切片 D 的验收。

---

## 6. 成本

| 项 | 成本 | 说明 |
| --- | --- | --- |
| M0 运行时代价 | **0** | 纯函数，只在调试读数与薄壳构造时调用 |
| M1 | 0 | 只在发指令时执行 |
| M2 内存 | ≈0 | 常驻集是既有块地址的子集（**实测 9 m 悬停 4–5 个**，理论上限 9；内部只有一个 `HashSet` 与一个 `Int`） |
| M2 帧时 | ≈ 0 | 每帧 27 次 `sqrt`（块中心距）+ 淘汰循环多一次 `contains` |
| M3 | 每薄壳常数次乘除 | 构造期一次，不在每帧 |
| 几何顶点 | **0** | 毫米档不新增几何层、不加顶点 |

**唯一的实际代价是"常驻"**：毫米档内 9 块左右不被淘汰，等于把 LRU 的有效槽位从 27 降到 18。
若实测发现外环因此装不下，按 §3.2 的顺序降级（先解除最远常驻块），不改档半径。

---

## 7. 风险与禁止项

| 禁止 | 为什么 |
| --- | --- |
| ❌ 用毫米档承诺"看得见 1 mm 起伏" | 30 m 处 1 mm = 0.03 px；契约管的是**不闪**（时间域），不是空间分辨 |
| ❌ 让顶点承载毫米级位移 | 顶点数爆炸（1 m² 百万顶点），且远看不见（§1） |
| ❌ 为 10 m / 50 m 各开一个渲染层 | 没有几何落点（§2）；档位是**契约**，不是 LOD |
| ❌ 用 `polygon offset` / depth bias 代替让位 | 平台**没有给出**这个入口（KB 06 §4.0.5 的顶点 / 材质通道表里没有 depth bias；材料参数表是否完全穷举 `未验证`）；而且 bias 在掠射角同样要跟随视图，救不了 |
| ❌ 薄壳各自写 `1 mm` / `2 mm` 常量 | 让位必须走 `placementFor`，否则量子一变就有一半地方闪 |
| ❌ 在 > 1 km 处画贴地薄壳 | 需要 2 m 让位，已经不是薄壳；远景靠绘制顺序（§6.4.2） |
| ❌ 常驻块被淘汰后靠"重建"补回来 | 薄壳会跟着重建，表现为周期性闪（§3.2） |
| ❌ 把 Room 容器的 1–2 mm 装置间隙改走 `placementFor` | 那是另一个容器、另一套深度预算（≤ 2.5 m 处量子 < 1 µm），不要合并 |
| ❌ 用模拟器读数填真机预算 | `shared-knowledge-base.mdc` 档位纪律 |

---

## 8. 未决项

1. **真机量子** `未验证`：若真机是 reversed-Z，毫米档可以扩到远得多；但契约本身（1 mm）不变，
   扩展只需改阶梯表，不改接口。
2. **常驻块数**：已量出来 —— 9 m 悬停 **4–6 块**（实测 5 块于脚下方向 `(0.2,0.3,0.9)`、
   4 块于面心 `(0,1,0)`；305 m 巡航 0 块），理论天花板 9（ring0 3×3）。
   读数已进 `TerrainStreamTick.pinnedChunkCount` / `statusText()`；
   切片 D 接真机相机后要复核一遍实际数字（高度不同 → 中心距不同）。
3. **薄壳清单**：水膜 / 航线 / 足迹 / 标线 / 接触阴影 / 草地贴片，哪些进第一版由切片 D 决定；
   `placementFor` 先只服务已存在的那几种。
4. **`visibleFeatureM` 用哪个角宽**：窗内 CPU 光栅是 `2·halfWidth/distance/widthPx`（逐窗不同），
   GPU 路径取窗心一次。M1 **没有**自动取 `largestWindowViewport()`，而是缺省写死 1 mrad
   （`DEFAULT_MILLIMETER_TIER_ANGLE_RAD`），要现场比就用 `surface mm angle <毫弧度>` 手动给。
   理由：读数要能在两次下发之间比较，而窗与眼位都在动。等 M4 取证时再决定是否自动读窗。

---

## 9. 与既有文档的关系

- 深度事实与实测表：[KB `06-api-surface.md` §4.0.6 / §4.0.7](../knowledge-base/pico-emulator/06-api-surface.md)
- 分带与壳半径：`docs/design/t3-terrain-implementation-plan.md` §6.2 / §6.4.2
- 目标口径（近处厘米级 / 远处放粗糙）：同文档 §7
- 环带与级别：`TerrainLodPolicy`（本文档不改它的判据）
- 术语：`docs/glossary.md` §8.1
