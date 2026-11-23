# 修改报告：地形**底色**也走生成途径（真实反照率进 T2 / T3）

- 日期：2026-11-20
- 触发：`next = albedo`（负责人在「真实高程途径已落地」之后选择：**把 T3/T2 底色换成
  真实反照率，保留程序化明暗**，而不是整条着色器改贴图）
- 影响面：设计 · 代码（`skin` / `surface` / `tablet` / `universe`）

## 0. 范围约束（负责人原话，仍然生效）

> 「注意，本条需求**不是**让你将天体地形生成全部推倒重来，而是**增加一条根据天体表面贴图
> 做地形生成的新增途径**。后续需要多条生成途径效果做交叉对比，甚至混合使用。」

所以本轮**只往 `TerrainRelief` 这条既有扩展点上再接一路"颜色"**：
不改 §5.2.1 的形状契约、不改程序化色板（`SurfaceColorizer`）、不删任何既有路径，
程序化途径的像素结果保持逐位不变（`albedoInto` 默认返回 `false` ⇒ 走原色板）。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 扩展点（新增方法） | `TerrainRelief` 只管**形状**（`heightPerAmplitude`） | 增加 `albedoInto(x,y,z,footprintM,out): Boolean`，**默认返回 `false`** | 形状与底色是同一条物理途径的两面，拆成两份配置必然漂移 |
| 2 | 新实现 | — | `ElevationDemTerrainRelief.albedoInto`：按足迹角径选 mip 后取 `EarthSkin` 线性反照率 | `next = albedo` |
| 3 | 混合 | — | `BlendedTerrainRelief.albedoInto`：只对**真有底色**的成员归一化权重 | 程序化成员没有底色，按总权重除会把地面压暗 |
| 4 | T2 画色 | 底色 = `SurfaceColorizer.biomeColorInto(heightRatio)` | 真实底色优先，失败才回落色板；明暗（日照/自阴影/细节/雾）仍由 `SurfaceColorizer.shadeInto` 算 | 「保留程序化明暗」 |
| 5 | T2 水体 | 陆地细节纹理会乘到所有面上 | 有真实底色时，**海面不再乘** ridged 细节 | 平滑海面上出现"藻斑" |
| 6 | T3 顶点色 | 底色 = `biomeColor(heightRatio)` | 逐顶点 `field.albedoInto(..., 块边长/格数)`，失败回落 | 同 4，网格路径也要一致 |
| 7 | 零分配采样 | `EarthSkin` 只有会建 `DoubleVec3` 的高程 API | 增加 `albedoLinearInto(...)` + 256 项 sRGB→线性查表 | 热循环逐纹素/逐顶点 |
| 8 | 传参 | 途径不知道天体半径，无法把"米"换成"弧度" | `bodyRadiusM` 从 `PortholeSpace` → `PortholeEditorHost` → `terrainReliefOf` 注入 | mip 选择要用角径 |

## 2. 展开

### 2.1 为什么把底色挂在 `TerrainRelief` 上，而不是另起一份"配色配置"

几何与底色是同一份数据的两个通道：真实地球的高程图和反照率图是**同一套 UV**。
如果分成两个接口（`TerrainRelief` 管形状、`PlanetPigment` 管颜色），就会出现
"形状切到 DEM、颜色还留在程序化"的合法组合 —— 而那正是 §5.2.1 要避免的
"海岸线对了、山的颜色不对"。

挂在同一个接口上还有两个直接好处：

- **加一条途径 = 加一个类**，形状与底色一起换，组合根仍只有 `terrainReliefOf` 一行；
- 默认实现 `return false`，既有实现（`ProceduralTerrainRelief`）**一行都不用改**。

### 2.2 `albedoInto` 的契约（`TerrainReliefContractTest` 锁住）

```
fun albedoInto(x, y, z, footprintM, out: MutableLinearRgb): Boolean
```

| 项 | 约定 |
| --- | --- |
| `(x,y,z)` | **单位向量**，体固定坐标系（与 `heightPerAmplitude` 同一套坐标） |
| `footprintM` | 该采样覆盖的地面边长（米）。**不是**视距，也**不是**常数 |
| `out` | 线性 RGB，`[0,1]`，**会被覆写**（实现内部不含 sRGB 编码） |
| 返回 `false` | 本途径没有真实底色 ⇒ `out` **不得被修改**，调用方回落到色板 |
| 纯净性 | 零堆分配、纯函数；同输入同输出 |

返回值而不是"返回黑色兜底"是关键：黑色会把"没有数据"和"深海"混成同一件事。

### 2.3 足迹 → mip 级：为什么必须按角径选

地球反照率是 4096×2048，纹素角径 ≈ 0.088°。若固定用最高级 mip：

- 远处（块边长 39 km ≈ 0.35°）一个顶点跨 4 个纹素 ⇒ 高频斑点闪烁；
- 近处（块边长 3 m）又该用最高级，不能用低级的糊色。

所以 `footprintRad = footprintM / bodyRadiusM`，再按 `2^level × 纹素角径 ≤ footprintRad`
选级。T2 传 `sample.texelGroundM`（逐纹素的真实地面覆盖），
T3 传 `key.chunkEdgeM(radiusM) / quads`（顶点间距）—— 两条路径各自用**自己的**采样密度。

### 2.4 双线性在 sRGB 字节空间做，转换走查表

与 GPU 采样器语义一致（`albedoSrgbAt` 也是这么做的），避免"CPU 与 T1 球面贴图颜色不同"。
每纹素要把 3 个通道各做一次 `srgb → linear`（`pow`），T2 一帧几十万纹素 ⇒ 三次超越函数
不可接受。改为 256 项常量表 `LINEAR_FROM_SRGB`，`Byte` 直接索引。
误差上界 1/255 的反照率分辨率，肉眼不可见。

### 2.5 混合途径的权重要**重新归一化**（否则地面被压暗）

`BlendedTerrainRelief` 的形状是 `Σ wᵢ·hᵢ / Σ wᵢ`。底色不能照抄：

- 程序化成员返回 `false`（没有底色）；
- 若仍按 `Σ 全部权重` 除，结果是 `(0.6·0 + 0.4·真实) / 1.0` ⇒ 地面亮度只剩 40%。

所以只累加**成功提供底色**的成员权重做分母。语义上等于"形状混合、底色取混合中真实的那份"。
副作用：`blend:60:40` 与 `blend:20:80` 现在**底色相同**（都由 DEM 提供），只有起伏不同 ——
这是有意的，程序化成员本来就不该伪造地球的颜色。

### 2.6 T2 海面为什么必须关掉细节乘子

`NearSurfaceDetail.albedoMultiplier` 用域扭曲 ridged 噪声造"岩石/植被的破碎感"。
它在程序化底色上是有益的（底色本身是平滑色带），但乘到**真实海洋**上就是
低对比的蓝灰色絮状斑 —— 近地俯视时像长了藻。真实反照率自带纹理，
所以有真实底色且 `heightM < 0.0` 时跳过乘子，保留干净的镜面水色；陆地照旧乘。

### 2.7 没覆盖的

- **T3 片元着色器路径（`TerrainChunkShader.kt` + `terrainChunk.glsl`）仍用程序化色板。**
  该路径要求材质是 Spatial Editor 导出的 `ShaderGraphMaterial`，着色器图里没有贴图采样端口，
  要给它加一路反照率贴图必须走一次 Editor + `spatialbundle` 的构建回合
  （`gpu-dual-path.mdc` 的"asset bundle"通道），本轮不做。
  影响：**同一颗星球在 87 m 以下（T3 接管）与 87 m 以上（T2）底色会不一致**。
- **GPU 路径（`planetSurface.glsl`）**：`usesRealElevation` 仍然强制关掉它（见 §5.2.1），
  所以 ADR-0023 E1/E2 之前，地球在 60°–贴地段没有 GPU 加速。
- **`blend:` 的推荐比例**：仍没有观感依据。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) §5.2.1 | 「已知缺口：颜色仍走色板」改成「底色也走途径」+ `albedoInto` 契约与两条配套约定 |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) §5.2.3（新） | 模拟器量测：三点反照率探针 + 落地画面与程序化构建的像素对照 |
| [`docs/architecture/ADR-0023-planet-skin-single-source.md`](../architecture/ADR-0023-planet-skin-single-source.md) §8 | 记录"底色单源"的当前实现边界（T2/T3 顶点色已接，T3 着色器未接） |
| [`docs/changes/README.md`](README.md) | 加一行索引 |
| `skin/EarthSkin.kt` / `surface/TerrainRelief.kt` | 契约、单位、查表的"为什么"写在代码注释里 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `TerrainReliefContractTest`（18 例，**新增 4 例**） | `程序化途径声称没有真实反照率且不写容器`（返回 `false` 且 `out` 不被改）、`真实高程途径的反照率等于皮肤采样`（同一方向两路采样逐字节一致）、`混合途径的反照率不被无颜色成员压暗`（`blend:60:40` 的底色 == 纯 DEM 的底色）、`混合途径在全员无颜色时返回否` | JVM 已验证 |
| `EarthSkinTest`（9 例，**新增 1 例**） | `线性反照率采样与样本一致且随足迹换级`：与 `albedoSrgbAt` 的 sRGB 值一致（±1/255）、线性值随足迹变大而趋于同一均值、`srgb转线性` 查表端点 0→0 与 255→1 | JVM 已验证 |
| `.\gradlew.bat :app:testDebugUnitTest` 全量 | 通过 | JVM 已验证 |
| 模拟器 `[地形颜色]` 探针（`earth-dem`，足迹 10 km） | 撒哈拉 `0.81/0.67/0.50`（暖沙）、太平洋 `0.01/0.04/0.18`（深水，B 主导）、珠峰 `0.64/0.64/0.64`（雪，三通道齐平） | 模拟器已验证 |
| 同上与 Python 独立解码 `albedo_4096.png` 的对照 | 三点的**通道大小关系**一致（撒哈拉 R>G>B；太平洋 B≫R；珠峰三通道齐平） | 模拟器已验证 |
| 落地画面像素对照（`land 9 2`，同一相机构图，地面区 30×16% 中心块均值） | 地面区色偏从"灰"变"暖"：程序化 `R−B=0.011`、DEM+真实底色 `R−B=0.033`。⚠️ 同一条命令在两次**程序化**构建之间也能差 0.014（`0.011` vs `0.025`，见 §4.1），所以这一项只作方向参考，不作判据 | 模拟器已验证（弱判据） |
| 「山看着像不像真实地貌」 | **未验证** —— 需要人眼 A/B | 未验证 |
| T2 CPU 光栅的帧率 | **未验证** | 未验证 |

### 4.1 为什么像素均值只能当方向参考

`land 9 2` 的落点由当时的船位方向决定，而两条途径的**地形高度不同** ⇒ 同一构图里
"地面 30×16% 中心块"落在不同的坡面上，均值会跟着变。实测两次**程序化**构建之间
`R−B` 就差 0.014（0.011 / 0.025），与 DEM 的增量同量级。

**所以本轮的判据是探针**（`[地形颜色]` 三点，直接读皮肤，与画面无关）：
沙暖、水蓝、雪中性，且与 Python 独立解码同一张反照率图的通道关系一致。
像素均值只用来排除"整片变黑/变白"这类粗暴回归。

### 4.2 收尾：默认构建回到程序化

改回 `DEBUG_TERRAIN_RELIEF = "procedural"` 后重新 `assembleDebug` + `install -r`，
冷启带 `--ez com.spacetraveler.extra.OPEN_STAGE true` 进 Stage：

| 检查 | 结果 |
| --- | --- |
| `[地形途径]` 15 行 | 全部 `procedural`、海平面覆盖 `null`、真实高程 `false`（含地球） |
| `[地形颜色]` | **一行都没有**（程序化途径返回 `false`，不进日志） |
| `land 9 2` + `panel/tablet/hud hide` | 命令全部回执 ok，画面正常出图（方差 66.34，非全黑/全白） |

## 5. 未决问题

1. **T3 着色器路径的底色**：见 §2.7。两条路：
   （甲）给 `terrainChunk.glsl` 的 `ShaderGraphMaterial` 加反照率贴图端口（一次 bundle 回合，
   保留 R-T3-2 的"必须是 ShaderGraphMaterial"）；
   （乙）地球在 T3 段退回顶点色 `UnlitMaterial`（立刻有真实颜色，但违反 R-T3-2，
   并丢掉逐像素阴影/细节）。**建议甲**。
2. **跨带一致性**：T2 与 T3 的采样密度不同（纹素 vs 顶点间距），海岸线附近会有
   不同的 mip ⇒ 颜色能差一点。目前只在切换带上看得见，是否要做"切换时对齐 mip"待定。
3. **默认是否开**：`DEBUG_TERRAIN_RELIEF` 验完已置回 `procedural`，
   所以产品构建里地球仍是程序化形状 + 程序化底色（行为与抽取前一致）。
