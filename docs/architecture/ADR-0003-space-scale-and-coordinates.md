# ADR-0003：空间尺度与坐标分层 —— 语义双精度 / 渲染单精度 + 浮点原点重定 / 近真远假

- 状态：**已采纳（2026-10-30）**，其中「压缩比例」需真机实测后填
- 决策者：项目负责人（分层原则），Agent（数值与接口）
- 影响范围：生成器、飞船驾驶、降落、3D 星图、存档格式
- 上位约束：[`ADR-0002`](ADR-0002-universe-generation.md)、[`core-experience.md`](../design/core-experience.md) R6（8 GB）
- 关联方案：[`navigation.md`](../design/navigation.md)、[`universe-visuals.md`](../design/universe-visuals.md)

---

## 1. 背景：为什么这件事必须先定

本项目的尺度跨度是 **~19 个数量级**：

| 对象 | 典型尺度 |
| --- | --- |
| 房间 / 舱内装置 | 10⁰ m |
| 飞船（飞碟） | 10¹ m |
| 行星半径 | 10⁶–10⁷ m |
| 恒星系（1 AU） | 1.5×10¹¹ m |
| 星系（10 kpc） | 3×10²⁰ m |

而 **Spatial SDK 的 `TransformComponent.setPosition()` 只接受 `Vector3`，分量是 `float`**
（实测：`foundation-6.1.9.aar` 里 `com.pico.spatial.core.math.Vector3` 的字段为
`private final float x / y / z`）。float32 尾数 23 位，相对精度 2⁻²³ ≈ **1.19×10⁻⁷**。

绝对精度随距离线性变差：

| 渲染坐标绝对值 | float32 最小可分辨位移 | 观感 |
| --- | --- | --- |
| 1 m | 0.0000001 m | 无问题 |
| 1 km | 0.12 mm | 无问题 |
| 10 km | 1.2 mm | 临界（XR 近距抖动可见） |
| 100 km | 1.2 cm | 抖动可见 |
| 1,000 km | 12 cm | 不可用 |
| 10⁵ km | 1.2 m | 不可用 |
| 1 AU | 18 km | 完全不可用 |

**结论：任何"把真实天文距离直接塞进 Transform"的做法，都会在 100 km 以外开始抖。**
这不是优化问题，是数值表示问题，只有两种解法：缩小坐标，或换精度（换不了）。

---

## 2. 决策

坐标分三层，**职责不重叠**：

```
① Semantic（语义坐标）    Double，真实单位（m / ly）
   └ 唯一真值。存档、生成、导航、算法只碰这一层

② Scene（场景坐标）       Float32，米
   └ 每帧由 Semantic 减去「浮点原点」得到。|pos| 硬上限 10 km

③ Map（地图坐标）         Float32，符号尺度
   └ 星图沙盘专用。与 Scene 无换算关系，不参与物理
```

### 2.1 Semantic 层：坐标即地址

一个天体的语义坐标同时承担两个职责——**定位**与**派生种子**：

```kotlin
/** 全宇宙唯一、可序列化、可复现的地址。不含浮点数。 */
data class BodyAddress(
    val clusterIndex: Int,          // 星系团
    val galaxyIndex: Int,           // 团内星系
    val sector: SectorKey,          // 星系内的整数立方扇区（默认 64 ly）
    val systemIndex: Int,           // 扇区内恒星系序号
    val bodyIndex: Int,             // 恒星系内天体序号（0 = 主星）
)

/** 语义位置，单位 ly，**全局原点**（宇宙中心），不是相对星系中心。Double 是硬要求。 */
data class UniversalPosition(val xLy: Double, val yLy: Double, val zLy: Double)
```

> **修正（2026-10-30 晚）**：这里原先写的是「相对所属星系中心」，**该表述作废**。
> 原因很具体：跃迁中途跳出可能落在**星系之间的星际空间**，那里没有「所属星系」，
> 局部坐标无法表示。所以位置**必须是全局的**，用 `UniversalPosition`。
> 星系局部坐标仍可用，但它只是 `UniversalPosition` 减去星系中心后的**派生视图**，
> 不单独承担存储职责。

派生路径字符串（与 `universe-generation.md` 第 0 节的 `childSeed` 规则配套）：

```
"cluster/12"  "galaxy/12/3"  "sector/12/3/1042:-77:51"  "system/.../8741"  "body/.../8741/2"
                                    ↑ 扇区用十进制整数三元组，负数带符号，
                                      不允许科学计数法、不允许本地化格式
```

> **不引入真实星表**。Gaia DR3 是 CC BY-NC、HYG 是 CC BY-SA（见 ADR-0002 §5），
> 所以没有"真实恒星名"可用。名称按种子生成（见 §2.4），**坐标与名称都是程序化的**。

#### 2.1.1 位置（Position）与地址（Address）是两件事

两者**必须分开**，否则「跃迁中途跳出」无法表达：

| | 是什么 | 精度 | 典型用途 |
| --- | --- | --- | --- |
| **`UniversalPosition`** | 玩家/飞船**当前在哪** | `Double`，连续，**全局原点** | 当前位置、跃迁插值落点、距离计算 |
| **`BodyAddress`** | 某个**天体**的编号 | 整数，离散，**分层** | 目标锁定、种子派生、存档、日志 |

- **当前位置可以是任意 `Double` 点，不需要对应任何天体。** 飞船漂在星际空间是**合法状态**，
  不是异常。会这样进入：跃迁途中跳出（`navigation.md` §3.3）。
- **`BodyAddress` 只用于"指名道姓地指一个天体"**，不承担"我在哪"的职责。
- 两者互转靠**扇区网格**：`UniversalPosition` → `nearestGalaxyOf()` → 减去星系中心 →
  `sectorOf()` → 该扇区及相邻扇区的恒星系 → 取最近者。

```
UniversalPosition --nearestGalaxyOf()--> galaxy --sectorOf()--> SectorKey
                  --> systemsInSector() --> 最近 BodyAddress
                        ↑ 纯函数、双向可查，不依赖任何缓存或已加载状态
```

##### 一条必须说准的话：不是"任意点都有恒星系"

**恒星只存在于星系的影响域内**，星系之间是**真的空的**（密度场按星系盘衰减，
见 ADR-0002）。所以不能写"任意点都有内容"——那是错的，而且会在 L3 跳出时穿帮：
你在两个星系团之间停下，最近恒星可能在百万光年外。

要保证的不是"到处有恒星"，而是**"玩家永远不会被困住"**：

| 目标查询 | 回退顺序 | 最坏结果 |
| --- | --- | --- |
| 最近**恒星系** | 本扇区 → 相邻 26 扇区 → 本星系全域 | 可能为空 |
| 最近**可跃迁目标** | 恒星系 → 最近星系中心 → 最近星系团中心 | **永不为空** |

最近星系 / 星系团中心用**整数簇网格逐环扩张**求，范围有界，不需要全宇宙扫描。
星图 L0/L1 本来就以「星系」为显示单位，所以"跳去最近星系"永远是玩家能做的动作。

##### 一个不能依赖的东西：地址的连续性

扇区地址在**星系影响域内**是唯一的。跨到星系之间的虚空时，"归属哪个星系"由
**最近星系**决定，于是两个星系的影响域交界处会出现**地址跳变**。
这是可接受的——交界处本身就是无天体的虚空，没人会在那里建立可序列化的状态。
但实现里**不能假设"位置连续 ⇒ 地址连续"**。

### 2.2 Scene 层：浮点原点重定（floating origin）

每帧计算一次原点，所有实体按「语义位置 − 原点」摆放：

| 阶段 | 浮点原点取什么 | 保证 |
| --- | --- | --- |
| 舱内 / 停泊 | 房间锚点 | 舱壁与装置在 10 m 内 |
| 系统内飞行 | **飞船（房间）位置** | 近域天体 1:1，远域走 §2.3 |
| 降落 / 地表 | **玩家脚下地表点** | 地形分块在 ±10 km 内 |
| 星图沙盘 | 不用 Scene 层，走 Map 层 | — |

硬规则：

1. **原点每帧可以变，但同帧内只变一次**，且必须在渲染提交前完成。
2. **不允许把 Semantic 坐标存进 `TransformComponent`**，永远只存差值。
3. **|Scene 坐标| > 10 km 视为缺陷**（调试期加断言/探针）。

#### 2.2.1 多 float 编码（hi/lo、tile+offset）为什么不是本项目的选项

**（2026-11-17 补，起因：负责人提出"四维向量，第 4 维记精度，不同尺度用不同精度"的设想，
要求调研行业做法。结论：设想对应的是真实技术家族，但本平台通道不允许顶点级版本，
且本项目需要的版本就是 §2.2 的浮点原点重定——不该再叠一层。）**

行业把"比 float32 更准"搬进 GPU，只有三条真实路线，共同点都是**一个标量用两个 float 表达**：

| 路线 | 表达方式 | 精度 / 代价 | 谁在用 |
| --- | --- | --- | --- |
| **GPU RTE**（hi/lo 顶点属性） | 每个坐标拆成 `positionHigh` + `positionLow` **两个 vec3 属性**，顶点着色器里再相加成"相对眼睛"的量 | 除数 65536 时全球约 **1.35 cm**；除数降到 2048 时约 **0.27 mm**，但可表示范围缩小 32× | Cesium（WGS84 全球地形） |
| **double-float 算术**（df64） | 一个数存 `float2(hi, lo)`，加减乘除用误差自由变换（TwoSum / TwoProduct）**手写函数**实现 | 尾数约 48 位；每次乘法 5–20 条指令（普通 float 的 5–20 倍） | Andrew Thall 2006；CUDA `dsadd/dsmul`；UE5 `DoubleFloat` 库 |
| **tile + offset** | 每个坐标存「瓦片号 + 瓦片内偏移」两个 float，`value = tile × TILE_SIZE + offset` | 一次加法要拆瓦片进位；UE5 瓦片 `2²¹ cm ≈ 21 km` | UE5 `FLWCVector3`（材质实际走这条，不走 df64）；Cesium quantized-mesh（uint16 顶点 + 瓦片头里的 `double` 中心 / `float` 高差范围） |

**三条都用不上，而且不是"暂时不用"，是通道上做不到：**

1. **顶点属性只有一个 float**。`MeshModel` 只有位置 / 法线 / 颜色（+ 索引）三类属性，**没有自定义属性通道**
   ⇒ Cesium 的 `positionHigh` + `positionLow` 在本平台**无法上传**。RTE 与 df64 的顶点版到此为止。
2. **片元侧没有 double，也没有便宜的手写 df64 位置**。`ShaderGraphMaterial` 的 Custom Function 走
   MaterialX → filamat → GLSL ES，能写的只有 float；在片元里手写 df64 要付 5–20 倍指令，
   而移动端片元预算本来就紧（[`ADR-0022`](ADR-0022-gpu-render-share-order.md)）。
   **只有"一帧只算几个标量"的场合才值得**（例如 `R + h`），而那几个标量在 CPU 上用 double 算完再传更便宜。
3. **tile + offset 等价于我们已经做的块中心**。UE5 的 21 km 瓦片、Cesium 的瓦片 RTC，本质都是
   "先减一个几千公里量级的中心"；`SurfaceFrame` / `ChunkMesh` 就是同一个机制，只是瓦片尺寸取
   1–60 km、中心由地形流送决定。

**"第 4 维记精度"在行业里的真实对应物**（都不是"1 个数 + 1 个精度位"）：

| 出处 | 编码 | 第 4 个分量是什么 |
| --- | --- | --- |
| Cesium 体素方案 | `uniform ivec4 cameraTileCoordinate` + `uniform vec3 cameraTileUv` | `ivec4.w` = **LOD 层级**；小数部分另用 `vec3` 装 |
| UE5 | `struct FLWCScalar { float Tile; float Offset; }` | 没有"第 4 维"，每个轴**两个** float |
| quantized-mesh | `uint16 u/v/height`（0–32767 线性映射到瓦片边界） | scale 放**瓦片头**（`double` 中心 + `float` 高差范围） |

⇒ **"不同尺度用不同精度"是对的，但必须两段式**：整数部分（瓦片号 / 层级）+ 小数部分（瓦片内偏移）。
精度一旦集中成一个标量，坐标本身仍然只有 24 位尾数。顶点级的两段式在本平台没有通道，
uniform 级的两段式**就是**浮点原点重定。

**由此追加一条硬约束**（2026-11-17）：**着色器里不许出现 6.4e6 量级的几何量**。
`radiusM` / `eyeDistanceM` 这类绝对量只能以"已经相减过的小量"进入着色器（`altitudeM`、`1/(2R)`、块中心相对坐标）。
现有的球面求交（`centerStage = centerDirStage * eyeDistanceM` → `tHit = b - sqrt(b² - cTerm)`）
把本应 9 m 的命中距离量化到约 0.5 m 一档：T2（足迹 ≥ 64 m）能容忍，
**T3（足迹 ≈ 1 m）是缺陷**。修法与判据见
[`changes/2026-11-17-celestial-3d-mesh-and-gpu-first.md`](../changes/2026-11-17-celestial-3d-mesh-and-gpu-first.md) §2.4.1。

**参考**：Cesium [`czm_translateRelativeToEye`](https://cesium.com/downloads/cesiumjs/releases/b28/Documentation/czm_translateRelativeToEye.html)（GPU RTE 的 shader 侧）·
[glTF `CESIUM_RTC` 扩展](https://github.com/KhronosGroup/glTF/blob/main/extensions/1.0/Vendor/CESIUM_RTC/README.md)（RTC 的 CPU 侧：中心用 double，模型视矩阵算好再降 float）·
[A. Thall, *Extended-Precision Floating-Point Numbers for GPU Computation*（2006）](https://andrewthall.org/papers/sigg06_df64_mkIV.pdf) ·
[UE5 Large World Coordinates Rendering](https://dev.epicgames.com/documentation/unreal-engine/large-world-coordinates-rendering-in-unreal-engine-5) ·
[quantized-mesh 规范](https://github.com/CesiumGS/quantized-mesh/)

### 2.3 「近真远假」：两级混合渲染

系统内同时存在「飞船旁边 1 km 的行星」和「1 AU 外的恒星」，二者不能共用一个尺度。
分成两域：

| 域 | 范围 | 做法 |
| --- | --- | --- |
| **近域** | 0–20 km | **1:1 真实**。可降落、可碰撞、可量 `heightAt` |
| **远域** | > 20 km | **天体球（celestial sphere）**：半径固定 20 km 的虚拟球面上放 impostor（公告板 / 低模），**角直径与方位角保真**，距离用对数刻度压缩显示 |

- 跨域切换时**保持角尺寸不变**（不改变玩家对"它有多大"的读数）。
  2026-11-13 起交接由「内容就绪」保证（T2 贴图到手之前窗面隐藏、球面代理继续画）；
  **2026-11-18 起补上 0.45 s 透明度斜坡**（`surface/CrossBandFade`），让"旧层消失 / 新层出现"
  在时间上摊开，而不是同一帧跳变。斜坡只能做在 `UnlitMaterial` 层（T1 球面代理、T2 CPU 窗面），
  T2 的 GPU 窗面与 T3 地形块受"一份材质只能有一个 `Custom Function`"限制做不到（见
  [`KB 06 §4.0.4.0`](../knowledge-base/pico-emulator/06-api-surface.md)）。理由与代价见
  [`docs/changes/2026-11-13-t1-t2-handover.md`](../changes/2026-11-13-t1-t2-handover.md) 与
  [`docs/changes/2026-11-18-cross-band-fade.md`](../changes/2026-11-18-cross-band-fade.md)。
- 远域天体**不可降落**；要降落必须先"接近"，接近到 20 km 内才把该天体升格进近域。
- 远域不参与碰撞、不参与 `heightAt`，只有一张「(方向, 角直径, 光谱型, 亮度)」表。

这一条直接解决 `universe-generation.md` 未决第 5 项（飞船尺度 vs 行星尺度）：
**不做"压缩行星半径"，而是做"远处只画角尺寸"**。行星在近域里就是真半径。

### 2.4 名称生成

```
name = 扇区三音节词( hash64(sector) ) + " " + 字母组( hash64(systemIndex) ) + " " + 编号
例：Vek'thara BX-4 4172
```

- 全部由 hash 决定，**同坐标永远同名**，不查表、不联网
- 三音节表自己写（20 辅音 × 5 元音，取 3 段），避免与真实语种撞名
- 名称是 **UI 与存档的字符串真值**，但**不参与定位**（定位永远用 `BodyAddress`）

### 2.5 Map 层：星图不是缩小版宇宙

沙盘上的星图**不是**按比例缩小的星系，而是符号化表示：

- 每个天体在 Map 坐标里是一个**固定大小**的图标（2–8 mm），不是一个按比例缩放的球
- 层级之间用固定 zoom 档切换，不做连续缩放穿越 19 个数量级（那会既卡又看不懂）
- 详见 [`navigation.md`](../design/navigation.md) §3

---

## 3. 代价

| 代价 | 说明 | 缓解 |
| --- | --- | --- |
| 每帧多一次全实体坐标重写 | 实体数在几百量级，可接受；但**不能每帧重建网格** | 只改 `TransformComponent.position` |
| 两套坐标（semantic / scene）容易用错 | 最容易出的 bug：把 ly 直接喂给 setPosition | 类型区分（`UniversalPosition` vs `Vector3`）+ 命名带单位后缀 |
| 远域是"假"的 | 远域天体不能降落、不参与碰撞 | 用"接近才升格"的规则把它变成玩法的一部分 |
| 压缩比例没有实测 | 远域的角尺寸→屏幕像素映射、以及 20 km 的近域上限，都要真机量 | 见 §5 |

---

## 4. 明确不做

- ❌ 把真实天文距离直接写进 `TransformComponent`
- ❌ 用 double 自建一套渲染层（SDK 只有 float 入口）
- ❌ 压缩行星半径来适配 float（会破坏"降落"的物理自洽）
- ❌ 在 Map 层与 Scene 层之间换算（两套坐标系互不通，避免半真半假）
- ❌ 引入真实星表做定位（许可见 ADR-0002 §5）

---

## 5. 待实测（真机，模拟器数据不算）

| # | 项 | 影响 |
| --- | --- | --- |
| 1 | 近域半径取 20 km 是否合适（取决于远/近交叉淡入的观感） | 决定降落的"接近"阈值 |
| 2 | 深度缓冲在近 0.1 m / 远 20 km 的裁剪比下的 z-fighting | 决定远域是否要单独一次渲染 |
| 3 | 每帧重写 N 个 `TransformComponent` 的开销上限 | 决定同屏天体数上限 |
| 4 | `Stage` 内坐标原点漂移量（会话中长时间运行） | 决定浮点原点是否需要定期校准 |

---

## 6. 修订：最小可用版落地范围（2026-11-22，P1-A7）

本节记录**实际做出来的那一部分**，以及与上文理想模型的差额。写在这里而不是散在交接文档里，
是因为下一个人读到 §2.1.1 会以为整条链已经存在。

### 6.1 已落地

| 条目 | 实现 | 位置 |
| --- | --- | --- |
| `UniversalPosition` | `(xLy, yLy, zLy)` 全 `Double`，原点 = 银河系中心 | `math/UniversalPosition.kt` |
| `BodyAddress` | **只保留可解析的三级**：`clusterId` / `galaxyId` / `systemId`（目录里出现过的字符串 id），不引入 `SectorKey` / `systemIndex` 整数索引 | `universe/BodyAddress.kt` |
| 地址 ↔ 旧层级 | `WarpAddress.toBodyAddress` / `toWarpLocation` 是**唯一**双向转换点；未知层级显式返回 `null`，不猜 | `warp/WarpAddress.kt` |
| 换系出口 | 存档只认「有 `systemId` 且能 `PlanetarySystemSources.systemOfOrNull` 解析出来」的地址；否则回默认太阳系开局 | `tablet/PortholeEditorHost.kt` `resolveRestoredFlightScene` |
| 返航锁定 | 母星系（`galaxy:Milky Way`）在**星系外**时动态进目标表：按 `-positionLy` 给方向、距离 = `positionLy.lengthLy`；距离小于 `ORIGIN_TOLERANCE_LY = 1 ly` 时不放（原点方向无意义） | `starmap/HomeReturnTargets.kt`、`warp/WarpTargeting.kt` |

### 6.2 与理想模型的差额（**未做，不是已做**）

| 差额 | 为什么不现在做 | 什么时候必须做 |
| --- | --- | --- |
| 没有 `SectorKey` / `systemIndex` 整数网格 | 现在的目录是"字符串 id 的树"，玩家能到达的层级都能用 id 表达；引入整数网格要先有一份全局目录生成器 | 第一次出现"跳到目录里不存在的恒星系"（真正的任意坐标跳跃）时 |
| 没有 `nearestGalaxyOf()` | 同上：缺"连续坐标 → 星系"的纯函数，只有"当前层级"字符串 | 同上 |
| `UniversalPosition` 目前只在**行星系层**被写（多数时候 `positionLy = 0`） | 跨星系位移仍由 `WarpLocation` 承担；`positionLy` 先服务于"返航方向"与存档字段 | P1-A8 / P3 星图连续移动时 |

### 6.3 存档格式（`FlightSave` v1）

只存"重启后**无法重算**的东西"，其余由生成器重算：

```
v=1
address=<clusterId>/<galaxyId>/<systemId>
pos=<xLy>,<yLy>,<zLy>          ← UniversalPosition，Double，科学计数法
sys=<xAu>,<yAu>,<zAu>          ← 系内船位（Double），相对主星
head=<x>,<y>,<z>               ← 船头单位向量（世界系）
fwd=<x>,<y>,<z>                ← 行星系 +Z 在天球上的参考方向
lock=<目标 id | ->
```

- `fwd` 不可省：没有它，恢复后行星系平面会绕视线任意旋转（天体排布与地表经纬全变）。
- v1 记录的 3 秒写盘周期已由下节的每分钟保存替代。
- **跃迁途中不写**：跃迁速度是伪积分（`10⁷–10⁹ AU`），写下去会把离开前的有效落点覆盖成垃圾。
  判据 `tier.isJump || warp.isInTransit || 到主星 > 1 ly`。
- 存档损坏 / 版本不符 / 缺字段 → 回默认太阳系开局并记一行 `SAVE:` 日志，不崩。
- 星表目标（`chart:group/…`）作为锁定恢复时，若场景重建那一刻星表尚未解析完，
  留一个 30 s 内的补锁待办（`retryPendingLockRestore`），不是直接丢锁定。

### 6.4 飞船位姿的保存与恢复

2026-12-16 开发人员要求每分钟存一次飞船位姿，重启后回到同一区域并保持姿态。已实现。[FlightSaveCodec](../../app/src/main/java/com/spacetraveler/flight/FlightSaveCodec.kt) 写 v3 并兼容 v1、v2。上节为早期格式记录。

- **保留完整参考系**。用天体地址、全局光年坐标及相对主星的双精度 AU 坐标定位。写盘前转回天球参考系，保存船头、船体上方向和行星系参考方向，保留滚转。另存锁定目标与停靠状态。舱内锚点模型的房间坐标独立处理。
- **保留最后一个有效落点**。[PortholeEditorHost](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt) 的 `persistFlightIfDue` 每 60 秒尝试保存，层级变化、暂停、出舱和退出时另行写入。跃迁中、全局位置无法解析、缺系内船位或系内距主星超过 1 光年时跳过。定时写入失败保留到期状态，后续帧重试。
- **区分读档和抵达**。恢复已知行星系不会生成新的跃迁抵达事件，避免重复启动时触发中央天体音乐。无有效飞行档时走[首次进舱](../design/core-experience.md#首次进入与继续游戏)。舷窗与舱内布局各自判定历史记录。

## 7. 舱内布置的坐标与写入时机

> 2026-12-20 更新。下文描述初版存档。现行恢复规则见 [ADR-0035 §4](ADR-0035-room-calibration.md#4-失败回退与持久化)。驾驶组件继续使用头显相对位姿。建立可信房间基准后，星图、唱片机和蜂鸟支架按房间坐标恢复。旧档迁移仍需初版记录。

**2026-12-16 已采纳并实现**。开发人员要求物品重启时相对头显恢复，持续移动时避免反复写盘。范围与交互见[舱内物品位姿存档](../design/cockpit-systems.md#72-舱内物品位姿存档)。

**决定一，分开判断移动和计算存档位姿。** 先用 `StageToContentFrame` 把头显和物品换到同一内容空间。在内容空间比较物品是否移动，避免玩家环顾四周也触发写盘。最后一次调整时冻结相对变换 `H_adjust⁻¹ × T_item`。启动时以同一个可信头姿 `H_launch` 左乘各条记录，模型加载顺序不影响布局。变换包含平移和完整四元数。只在还原时使用启动头姿，之后物品不跟头移动。

**决定二，按物品隔离记录。** `CabinLayoutSession` 负责采样和生命周期，纯 Kotlin 的 `CabinPoseArchive` 负责比较、计时和编解码。`SharedPreferences` 文件 `cabin_head_poses_v1` 中每类物品一键，`off` 表示已收起，缺键或该项解析失败才走默认值。驾驶组件的三个根实体必须同次写全。读入时校验条数、有限数值、50 m 距离上限和四元数长度 0.99 至 1.01。损坏一项不影响其他物品。

**影响。** 物品位姿独立于 `FlightSave`、平板的 `CabinLayoutStore` 和舷窗的 `PortholeSnapshot`。旧版绝对位姿缺少当时的头显参照，无法可靠换算。暂停和释放时补写未完成的调整，强制终止进程仍可能丢失最后一次未提交的调整。

代码见 [CabinPoseArchive.kt](../../app/src/main/java/com/spacetraveler/placement/CabinPoseArchive.kt)、[CabinLayoutSession.kt](../../app/src/main/java/com/spacetraveler/tablet/CabinLayoutSession.kt) 和 [UniverseStage.kt](../../app/src/main/java/com/spacetraveler/content/UniverseStage.kt)。
