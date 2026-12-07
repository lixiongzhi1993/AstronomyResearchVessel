// ─── 地表世界 GPU 体积云穹顶（Custom Function 源文件，SURF-13 / C1）───────────
//
// 来源：本项目自写。数值配方见 `docs/design/tellux-visual-alignment.md` §1.1 / §1.2，
// 与 `surface/cloud/CloudProfile.kt` 是**同一套公式的两处实现**：
// Kotlin 那份是验收判据（JVM 逐点比对），本文件是产品路径。
// 两侧常量由 `CloudDomeShaderParityTest` 锁住 —— 改一边不改另一边，测试会失败。
//
// 用途：替代 `CloudDomeShading` 在 CPU 上逐顶点烘的云穹顶（SURF-8，保留为降级版本）。
// 片元沿视线做 8 + 2 步体积步进，逐像素软边、逐帧演化，不再有 2.8° 的直线云边。
//
// ## 平台限制（与 `terrainChunk.glsl` 同一份，改这里时不能违反）
// * 不能用 `uniform`：外部数据全走节点 Input 端口（Kotlin `setParameter` 喂）。
// * 不能用 `half`。
// * `Custom Function` 拿不到 `sampler`，所以天气图 / 形状 / 细节**全部是程序化噪声**，
//   不是贴图（§2.3 的通道限制）。
// * 拿不到逐像素 alpha ⇒ 颜色走 `BlendingMode.ADD`，按"预乘 alpha"给出：
//   `colorOut = 该像素的散射光量`，平台把它加到背景上。代价：云只能提亮天空，
//   云底无法比身后天空更暗（§2.5 已记）。缓解手段是 C3 的空气透视，不是这里。
//
// ## 坐标系（三套，别混）
// * `objPos`：穹顶球面顶点的 **object 空间**坐标 = **ENU**（`+X 东、+Y 北、+Z 天顶`，
//   与 `atmosphereDomeMeshModel` 的顶点顺序 `(east, north, up)` 逐字一致）。
//   半径已烘在顶点里（约 2.7 km）。视线方向 = `normalize(objPos)`，"上"分量是 **z**。
// * `sunDirLocal`：同一条 ENU 系里的太阳方向（单位向量），Kotlin 侧旋转好再传。
//   相位函数用它算 ‖ 步光程也沿它走。
// * `noiseOrigin`：眼睛的**天体坐标**（米），只给程序化噪声一个世界锚点。
//   少了它，云会跟着玩家走（噪声坐标以眼为原点），走 25 m 天空一动不动。
//
// ## 步进结构（"16 + 12 + 4"，2026-11-28 第二次调）
// * 低云 + 中云（750–2200 m）：按层各自求解进入 / 离开距离再在层内均匀步进。
//   步数从 4 + 4 提到 16 + 12：4 步时一层只有 4 个样本，画面上是 4 张切片叠起来
//   （用户读成"多层贴图"）；提到 16/12 步距降到 40 / 100 m，密度差连续。
// * 高云（7500–8000 m）：4 步。500 m 厚、密度 0.006，只够把"有 / 没有"与
//   边缘的软过渡画出来。
// * 每命中一个样本，向太阳方向再走 2 步求光学厚度（tellux low 档同值）。
// * 每个样本在步内**逐像素抖动**（`cdInterleavedGradientNoise`）：把残余的层内台阶
//   变成细噪声，避免形成等亮度横带。抖动幅度 = 一个步距，不改变积分的期望值。
//
// 步数上限写死在循环上界（`i < 16`），`stepCount` 只是运行期截断 —— 增删层时两处要一起看。
//
// ## 单位
// 长度一律米；密度是无量纲相对值（0 = 空）；光学厚度 τ 由 `CD_SIGMA_PER_DENSITY`
// 把密度折成 1/米。

// ─── 层参数：必须与 `CloudLayerSpec.LOW / MID / HIGH` 逐项同值 ────────────────
// （`CloudDomeShaderParityTest` 会读这个文件比对数字，别在这里"顺手调一下"）
//
// ## 低 / 中云的滤宽为什么是 0.30 而不是 tellux 的 0.6（2026-11-28 第四次贴地实测）
//
// 滤宽是"从门槛到密度 1"要走多宽的天气值。0.6 时这条路要走 0.6 × 余量：
// 云顶余量只有 0.462 ⇒ 天气值必须比门槛高 0.28 才能饱和，换算到天气分布是 1.4σ。
// 后果不是"云边更软"，而是**云的存在取决于 6 km 级天气格落在哪个尾部** ——
// 同一机位同一云量，云面积在 0% 与 85% 之间跳（实测见 `CD_WEATHER_BROAD_WEIGHT` 段）。
// 0.30 把这条路缩到 0.14（0.7σ）：门槛附近就能成云，云面积对天气格的位置不敏感，
// 云边仍然有 0.7σ 的软过渡（在 2.4 km 格上约 1.7 km），不会退化成长出直线段的硬块。
// ─── 云层高度（2026-11-29 抬升：负责人反馈「云层看起来太低」）──────────────────
//
// 贴地机位看到的是**仰角**：云底高 h、水平距离 d 时仰角 = atan(h/d)。云底 750 m 时
// 3 km 处只有 14°，整片天区的云挤在近地平线一条带里；1500 m 时同距离 27°，
// 云才占满天顶到中天。数值与推导写在 `CloudLayerSpec.LOW` 的注释里。
//
// 中云同时从 1000 m 抬到 3200 m：旧值 1000–2200 m 与低云 750–1400 m **重叠 400 m**，
// 两层被读成"一层糊"，这是"云很规整、没有层次"的一半原因（另一半是缺风侵蚀，
// 见下面的 `CD_WIND_*` 段）。
const float CD_LOW_BOTTOM_M = 1500.0;
const float CD_LOW_THICKNESS_M = 900.0;
const float CD_LOW_DENSITY = 0.2;
const float CD_LOW_SHAPE = 1.0;
const float CD_LOW_DETAIL = 1.0;
const float CD_LOW_FILTER = 0.20;
// 每层分到的云量份额（与 `CloudLayerSpec.COVERAGE_SCALE_*` 同值）。
// `coverage` 说的是整片天；三层各画一份会把并集推到满云（1 − (1−0.44)³ ≈ 82%）。
const float CD_LOW_COVERAGE_SCALE = 1.0;

const float CD_MID_BOTTOM_M = 3200.0;
const float CD_MID_THICKNESS_M = 1600.0;
const float CD_MID_DENSITY = 0.2;
const float CD_MID_SHAPE = 1.0;
const float CD_MID_DETAIL = 1.0;
const float CD_MID_FILTER = 0.20;
const float CD_MID_COVERAGE_SCALE = 0.70;

const float CD_HIGH_BOTTOM_M = 7500.0;
const float CD_HIGH_THICKNESS_M = 500.0;
const float CD_HIGH_DENSITY = 0.006;
const float CD_HIGH_SHAPE = 0.4;
const float CD_HIGH_DETAIL = 0.0;
const float CD_HIGH_FILTER = 0.30;
const float CD_HIGH_COVERAGE_SCALE = 0.90;

// ─── T4（2026-12-03）：三层 → 五层，补 4800–7500 m 的空档 ─────────────────────
//
// 三层的层带是 1500–2400 / 3200–4800 / 7500–8000 m，中间 2.7 km 什么也没有。
// 贴地仰视时这段空档正好落在抬头看天的中央区域（12–40° 仰角），画面上是
// "近处白积云 + 远处一条卷云 + 中间一大片纯蓝"，读起来像两层贴纸而不是大气。
// 加两层：高层云（5600 m，半透明纱）+ 卷云（9400 m，最薄的一层）。
// 每层与相邻层的**展开后**边界至少留 360 m 空隙（不串层的推导见 CloudLayerSpec）。
const float CD_MID_HIGH_BOTTOM_M = 5600.0;
const float CD_MID_HIGH_THICKNESS_M = 400.0;
// 0.03 × 0.08 × 400 ≈ 0.96 ⇒ 上限 62% 遮蔽：隔着纱还看得见蓝天。
// 写成 0.2 就变成第二层雨层云，把中云与高云全挡住（层数上去了、画面更像一层糊）。
// 软宽是**绝对**软宽（`(weather − factor) / filter`）：0.25 配 0.03 时整层平均不透明度
// 只有 0.000（2026-12-03 离线模型实测），所以取 0.08。
const float CD_MID_HIGH_DENSITY = 0.03;
const float CD_MID_HIGH_SHAPE = 0.7;
const float CD_MID_HIGH_DETAIL = 0.4;
const float CD_MID_HIGH_FILTER = 0.08;
const float CD_MID_HIGH_COVERAGE_SCALE = 0.55;

const float CD_HIGH_TOP_BOTTOM_M = 9400.0;
const float CD_HIGH_TOP_THICKNESS_M = 500.0;
// 0.006 × 0.08 × 500 ≈ 0.24 ⇒ 最厚处 21% 遮蔽：只在天顶与太阳附近读成丝缕。
// 软宽 0.12 同理（0.35 时整层恒为 0）。
const float CD_HIGH_TOP_DENSITY = 0.006;
const float CD_HIGH_TOP_SHAPE = 0.3;
const float CD_HIGH_TOP_DETAIL = 0.0;
const float CD_HIGH_TOP_FILTER = 0.12;
const float CD_HIGH_TOP_COVERAGE_SCALE = 0.60;

// ─── 剖面与光学 ──────────────────────────────────────────────────────────────
// 半圆剖面的偏置指数（`CloudProfile.HEIGHT_BIAS` = 0.35）。
const float CD_HEIGHT_BIAS = 0.35;

// ─── 竖向形态（2026-11-28 加：消掉层边界的水平面）───────────────────────────────
//
// ## 为什么必须加（负责人反馈"云有明显的水平底面 / 顶面"）
//
// 旧链路里 `cdLayerDensity` 在层外直接 `return 0`，而剖面 `0.75h + 0.25` 在云底是
// 0.25、云顶是 1.0 —— 两端都不趋于 0。于是每层有两条"从 0 一步跳到最大密度"的水平面，
// 三层共 6 条（750 / 1000 / 1400 / 2200 / 7500 / 8000 m）。抬步数只能把"多层切片"
// 压下去，压不掉这个**几何约定**。
//
// 现在两件事分工：
//   1. 包络（`CD_BASE_TAPER` / `CD_TOP_TAPER`）：只在最靠近两端的份额里把密度压到 0，
//      中段原样保留 —— 不会重演 2026-11-28 那次"半圆当覆盖度 ⇒ 天顶 99.8% 晴"；
//   2. 逐列起伏（`CD_*_WOBBLE_FRACTION`）：用**天气值**（对流强度）推云顶 / 云底的高度，
//      强对流列长得高、弱列长得矮 ⇒ 云顶落在天气等值线上，与 tellux 的机制同源。
//
// 两者都只用已经采过的 `weather`，**不新增噪声调用**。
//
// 云底渐入份额：0.06 × 650 m ≈ 39 m。云底保持"平"（凝结高度本来就是平的），
// 但 39 m 内渐入，不再是刀切；取更大会让低云变薄（竖向积分下降）。
const float CD_BASE_TAPER = 0.06;
// 云顶渐出份额：0.20 × 650 m ≈ 130 m。云顶比云底软得多，才有"一团团"的轮廓。
const float CD_TOP_TAPER = 0.20;
// 云底高度起伏：±0.08 × 厚度（低云 ±52 m）。真实积云底也会随边界层起伏几十一百米。
const float CD_BASE_WOBBLE_FRACTION = 0.08;
// 云顶高度起伏：±0.25 × 厚度（低云 ±162 m、中云 ±300 m、高云 ±125 m）。
// 这一条是"云顶不规则"的主要来源；再大就会让云顶穿到上一层里去。
const float CD_TOP_WOBBLE_FRACTION = 0.25;

// 密度 → 消光系数（1/米）。0.08 的取法：低云密度 0.2、剖面均值约 0.7、厚 650 m ⇒
// τ ≈ 7.3，正对云层是一堵不透光的墙；高云同式只有 τ ≈ 0.08，才是"薄透的卷云"。
// 改它等于整体改云的不透明度，不改任何形状。
const float CD_SIGMA_PER_DENSITY = 0.08;

// ─── 光照 ────────────────────────────────────────────────────────────────────
// 双瓣 HG（`CloudProfile.HENYEY_GREENSTEIN_*`）。
const float CD_HG_FORWARD = 0.70;
const float CD_HG_BACKWARD = -0.20;
const float CD_HG_BLEND = 0.5;
const float CD_PI = 3.141592653589793;
// 相函数的归一化：`1 / 4π = 0.0795775`。
//
// ## 为什么是"除以"而不是"乘"
//
// `cdHenyeyGreenstein` 返回的是**未归一化**的 HG（`(1−g²)/(1+g²−2g·cos)^1.5`），
// 它对整个球面的积分是 4π。要把 `∫p dω = 1` 这一条与 `CloudProfile.dualLobePhase`
// 对齐，必须乘 1/4π。
//
// 这里曾经写成乘 4π（12.566），理由写的是"各向同性值 = 1" —— **量纲错了**：
// 那样各向同性值是 12.57，云会亮到整片纯白（`scatter` 一路饱和），
// 也就是"0/1 判据能过、画面是一块白板"。
const float CD_PHASE_INV_FOUR_PI = 0.079577475;
// 太阳散射强度（线性光）。1.0 ≈ 与地形漫反射的白同量级。
//
// ## 2.0 → 6.0（2026-11-28 合成天空实测）
//
// 2.0 是加法混合时代的标定（那时云直接加到天上，超过 1 就白板）。改成合成天空
// `out = 天空 × T + 散射` 之后，同一组数会把云压成"灰蓝色的墙"：给定时
// `sunLight ≈ (1.0, 0.94, 0.91)`、`phase ≈ 0.05`、`multi ≤ 2`、`powder ≤ 0.8`，
// 单样本太阳项只有 ≈ 0.1，而环境项 `ambientLight × 1.7 ≈ (0.56, 0.66, 0.82)` ——
// 云核全由环境光决定，实测云带 `(168, 188, 215)`、p95 `(183, 197, 221)`，
// 只有"云的影子"没有"云的受光面"（真实积云顶部约 (225–240)）。
// 6.0 让受光面 ≈ 0.55–0.75 线性、阴面仍由环境光压在 0.35–0.45，两者差得出来。
// 加法混合入口 `cloudDome` 仍按 [CD_MAX_SCATTER] 夹住，不会白板。
//
// ## 6.0 → 4.2（2026-11-29 晚：云「白得发光」）
//
// 6.0 是按**云核**（`core ≈ 1`，太阳项被 [CD_CLOUD_CORE_SUN] 顶替）标的。可**薄边**
// （`core ≈ 0`）吃的是完整单次散射 `phase × 6.0`，双瓣 HG 在近太阳方向峰值 ≈ 2.5，
// 于是单样本太阳项到 **15 线性**，任意薄云都会被推到 > 1 再被上限夹平 —— 实测 27% 的
// 天空像素 ≥ 250、云内亮度跨度只有 24 级。降到 4.2 后峰值 ≈ 10，配合肩部
// （[CD_HIGHLIGHT_KNEE]）落到 0.90 以内，薄边的"银边"仍在但不再整段烧白。
const float CD_SUN_GAIN = 4.2;
// Powder（`CloudProfile.POWDER_STRENGTH` = 0.8）。
//
// ## 与 tellux 的指数不同，必须是
//
// tellux 的写法是 `1 − exp(−2 · τ · 0.8 · 150)`，但它的 τ 是**归一到 [0,1] 的覆盖量**
// （天气图直接当遮蔽用）。我们的 τ 是真实光学厚度（0–10），照抄 150 会让
// `exp(−240·τ)` 在 τ > 0.02 之后恒为 1 —— 也就是 Powder **完全不起作用**。
// 这里保留 0.8 这个"强度"，把 150 折进 τ 的量纲：τ 用光学厚度，指数回到 2。
// 这条差异记在 `docs/changes/` 的修改报告里，属于量纲换算，不是算法改动。
const float CD_POWDER_STRENGTH = 0.8;
// 多次散射（`CloudProfile.MULTIPLE_SCATTER_*`）：3 阶，衰减 0.5。
const float CD_MULTI_RATE = 0.62;
const float CD_MULTI_EXTINCTION = 0.5;
// 多云散射封顶：3 阶之和 ≤ 1 + 0.62 + 0.384 = 2.004。
const float CD_MULTI_MAX = 2.004;

// ─── 噪声尺度（米）───────────────────────────────────────────────────────────
// 天气图一格 6.4 km：与 tellux 的天气图（每格约 1/256 周）同量级，决定"云团有多大"。
const float CD_WEATHER_CELL_M = 6400.0;
// 形状腐蚀一格 3.3 km（tellux `shapeRepeat` = 0.0003/m）：决定一朵云的轮廓与云间空隙。
// **这一格不能用 1.8 km 那种"轮廓贴图"理解**：它通过 `1 − shape` 把密度整块挖掉，
// 一格 3.3 km 在 1 km 高度的张角约 60°，所以从地面看是几团云而不是一层灰。
const float CD_SHAPE_CELL_M = 3300.0;
// 细节侵蚀一格 167 m（tellux `shapeDetailRepeat`）：云顶蓬松 / 云底絮状。
const float CD_DETAIL_CELL_M = 167.0;
// 湍流位移（米），tellux 350 m：这是"云在动"的主要来源，随时间偏移。
const float CD_TURBULENCE_M = 350.0;

// ─── 风场与侵蚀（2026-11-29：负责人反馈「缺少风侵蚀，云看起来全部非常规整」）──────
//
// ## 缺的那一半是什么
//
// 现状的云是**各向同性**的：噪声按 x/y/z 等比例采样，高度方向只靠逐列起伏与剖面，
// 于是每团云在水平面上都是圆饼，顶底错不开 —— 读起来像"一层层平铺的棉片"。
// 真实积云被**高度不同的风**推着走：云顶（高空风快）相对云底发生水平位移，
// 得到斜塔、被削掉的顶、以及沿风向拉长的絮状边缘；卷云更是被拉成长条。
//
// 这里加两件**零噪声成本**的事（只改采样位置，不多采一次噪声）：
//
// 1. **高度切变**：采样点沿风向偏移 `altitude × CD_WIND_SHEAR`。900 m 厚的低云
//    顶底错开约 405 m（≈ 云宽的 1/8，读得出倾斜），8 km 处错开 3.6 km（高云被拉长）。
// 2. **沿风向拉伸**：形状噪声沿风向的格距放大 `CD_WIND_STRETCH` 倍（3.3 km → 5.9 km），
//    垂直于风向保持 3.3 km ⇒ 云团沿风向变长，横向仍紧凑，与切变方向一致。
//
// 风向是 ENU 的常数（+X 东、+Y 北）。它必须与 `cdNoiseChannels` 里天气图的漂移方向
// 大致同向（现在漂移是 `(0.003, 0, 0.0011)`/秒 ≈ 19 m/s 向东北），否则"切变方向"
// 与"云整体漂移方向"打架，看起来像两层不同的风。
const float CD_WIND_EAST = 0.94;
const float CD_WIND_NORTH = -0.34;
// 每升高 1 m 的水平位移（无量纲）。0.45 ≈ 24° 的倾斜；再大低云会被压成斜片。
const float CD_WIND_SHEAR = 0.45;
// 沿风向的形状格距放大倍数。1.8 让云团长短比约 5:3，再大会读成"平行的云带"。
const float CD_WIND_STRETCH = 1.8;

// 细节的**第二倍频**（167 m → 62 m）与混权：单倍频值噪声的等高线是"馒头"，
// 叠一层更细的、并取 billow（`1 − |2n − 1|`）之后才出现花椰菜那样的脊与沟。
// 只在 `detailed = true` 的样本上多算 1 次噪声（主步进 32 个样本，光照步不算）。
const float CD_DETAIL_FINE_SCALE = 2.7;
const float CD_DETAIL_FINE_WEIGHT = 0.45;

// ─── 输出上限 ────────────────────────────────────────────────────────────────
// ## 上限的来历（2026-11-28 四次贴地实测）
//
// 0.80 → 0.66 → 0.92 → 0.80 → 0.93。真正解决"云带一片白板"的不是这个数，
// 而是合成方式换成 alpha 合成（见 `surfaceSky` 末尾）：加法合成下任何 >1 的合成值都会被夹平，
// 上限怎么调都只是把"夹平"的位置挪一挪。alpha 合成之后，这个常量回到本来的语义——
// **云自己的最大辐射亮度**。
//
// 0.80（sRGB 231）时实测 57% 的云像素顶在这个夹平值上：云团内部没有层次。
// 抬到 0.93（sRGB 约 246）之后夹平只在正对太阳的边缘出现，云核落在 225–240 一档。
// 再往上就会重新出现"云顶一片纯白"的观感（见 `docs/bugs/` 的云白板记录）。
//
// 2026-11-28 第五次标定：0.93 → 0.97。云核份额抬到 0.74 之后核值约 0.89 线性，
// 0.93 会把核值本身夹平（云核 p90 上不去）；0.97（sRGB 250）只夹正对太阳的高光，
// 判据见 `CD_CLOUD_CORE_SUN` 段的注释。
//
// ## 2026-11-29 晚：0.97 → 0.93，并且**不再用它硬夹**
//
// 负责人反馈「很多云的颜色太白了，似乎在白得发光，看起来没有颜色梯度」。机上 alpha-解算
// 实测：2–25° 仰角带里 **27% 的天空像素被夹在 ≥250**、厚云亮度 p5–p95 只有 24 级
// （标准差 8.4）—— 云核顶在夹平值上，云团内部就没有层次可分。
//
// 两个原因叠在一起：① 直接太阳项 `phase × CD_SUN_GAIN` 在近太阳方向峰值 >10 **线性**，
// 薄边（`core ≈ 0`）整段被推到 1.0 以上；② 到顶之后 `min(x, CD_MAX_SCATTER)` 把
// 1.0 与 3.0 画成同一个值，梯度整段丢掉。
//
// 现在上限只作为**肩部**的渐近值（见 [cdHighlightShoulder]），并把 `CD_SUN_GAIN` 降到 4.2。
const float CD_MAX_SCATTER = 0.93;

// 高光肩部的拐点：低于它的辐射亮度**逐值保留**，高于它的按指数逼近 [CD_MAX_SCATTER]。
//
// 0.70（sRGB 约 229）挑在"云核已经比天空亮一档、但还没到白"的位置：核值（0.913 线性）
// 落在拐点上方不远处，肩部斜率仍有约 0.40 ⇒ 云顶与云底的差被压缩但看得出层次；
// 再低会在 0.9 附近就压平（实测 p95 只有 228），再高则 1.5 以上的薄边直接贴到上限。
// 肩部输出示例（线性 → sRGB）：0.55 → 200、0.80 → 239、0.91 → 240、1.50 → 249、∞ → 246（近似）。
const float CD_HIGHLIGHT_KNEE = 0.70;

// 云的整体亮度标定（乘在每一步的入射光上）。
//
// ## 为什么需要它（2026-11-28 合成天空实测）
//
// 单次散射 + 3 阶多散射近似在本项目的光学厚度量纲下**系统性偏暗**：低云 τ ≈ 7 是
// 不透光的，向阳光 2 步走完就已经 `exp(−τ) ≈ 5e-5`，于是云核的入射光只剩环境项
// `ambientLight × 1.7 ≈ 0.46`。实测同一帧：云带 `(168,188,215)`、天空地平线 `(170,187,209)` ——
// **云比它背后的天空还暗**，画面上是"烟"不是"云"。真实天空里受光云顶的亮度是晴空的 2–4 倍。
//
// 1.8 是把"云核 ≈ 0.83 线性（sRGB 约 236）"标到"云比天空亮一档"的值；但 2026-11-28 第二次
// 贴地实测里 1.8 把 750–2200 m 的底层云整片推到 1.0 以上 —— 地平线一带变成一堵没有结构的
// 白墙（逐行标准差仍有 17，但 95 分位已顶到 255）。1.35 让云核落在 0.72–0.85（sRGB 220–237），
// 比地平线天空（约 240 的蓝通道）亮一档而不饱和，云顶 / 云底层次保留。
const float CD_CLOUD_ALBEDO_GAIN = 1.15;
// ↑ 2026-11-28 第三次贴地实测再降一档：云面积标定后云核密度整体变实，
//   1.35 让云团核心的 `(R,G,B)` 落在 251–255（夹平，云顶云底没有层次）。
//   1.15 把核心拉回 235–245 一档，仍比地平线天空（约 240 的蓝通道、220 的红通道）亮。

// ─── 云核受光（2026-11-28 第四次贴地实测）────────────────────────────────────
//
// ## 问题：云是"蓝雾"不是"白云"
//
// 窗口标到 0.52（云面积 44%）之后，实测云像素 `(182,204,237)`、天空 `(150,188,239)`——
// 云只比天空亮一点点，画面上是一层蓝白薄雾。原因在入射光只有两项：
//   · 直接太阳 `exp(−τ_sun)·multi·powder·phase`：τ_sun ≈ 5 ⇒ `exp(−5) ≈ 0.007`，
//     云核里这一项几乎为零；
//   · 环境光 = **天空色**：它的上限就是天空亮度，再怎么乘也出不了"比天空亮一档"的白。
//
// ## 为什么加"云核份额"
//
// 真实积云的白色来自**多次散射后的太阳光**，与穿透率无关（厚云反照率 ≈ 0.9：
// 入射阳光的大半被散射回来，所以云顶是天空亮度的 2–4 倍）。我们的 3 阶多散射
// 近似（`multi ≤ 2`）补不上 `exp(−5)`，所以显式给一个"云核里的阳光份额"：
//   `sunShare = sunDirect·(1−core) + CD_CLOUD_CORE_SUN·core`，`core = 1 − exp(−τ_view·rate)`
// 薄边（core→0）仍然只吃直接太阳 + 天光，边缘不会被这个近似抬亮；
// 云核（core→1）落回 `sunLight` 色（暖白），天光份额同时压到 [CD_CLOUD_AMBIENT_CORE]。
//
// 数值标定（太阳色 ≈ (1.00,0.94,0.91)、天空色线性 ≈ (0.30,0.50,0.86)）：
// 云核 = (0.62·1.00 + 0.18·0.30, 0.62·0.94 + 0.18·0.50, 0.62·0.91 + 0.18·0.86) × 1.15
//      ≈ (0.77, 0.77, 0.81) 线性 ⇒ sRGB ≈ (226,226,232)：白而不饱和，保留云顶 / 云底层次。
//
// ## 2026-11-28 第五次标定：0.66 → 0.74（云核必须真的白）
//
// 上面那组数（云核 sRGB 226–232）在**新的验收判据**下不合格：开云 / 关云 A/B 实测
// 云像素 p90 = 228、亮度 > 232 的只占天空的 **0.2%**，而天空基线本身就有 199 ——
// 云与天空只差 18 级，画面上是一层"淡灰纱"，不是 tellux 那种一朵朵的白积云。
//
// 物理口径：积云反照率 **0.85–0.95**（厚积云顶），太阳在头顶时云核辐亮度 ≈ 0.9 × 直射。
// 0.74 × [CD_CLOUD_ALBEDO_GAIN] 1.15 ≈ **0.85 的有效反照率**；再乘回天光份额，
// 云核落到 0.88–0.90 线性（sRGB 241–243），比地平线天空的蓝通道高、比它的红通道高 60+ 级。
//
// 为什么不是更高（0.92）：0.92 时核值 1.12 > [CD_MAX_SCATTER]，**所有云核一起夹平**，
// 云顶 / 云底的层次又被削掉（这正是 0.66 时期用 `CD_CLOUD_BASE_SHADE` 补的那件事）。
// 0.74 让核值留在夹平线以下，靠 0.97 的上限只夹住正对太阳的少数高光。
//
// 判据（`tools/emulator/sky_cloud_acceptance.py`）：云像素 p90 ≥ 235、白色云核（>232）
// 占天空 ≥ 8%、云内明暗跨度 ≥ 25 级。改这三个数必须重跑那条脚本，不要凭观感调。
const float CD_CLOUD_CORE_RATE = 0.60;
const float CD_CLOUD_CORE_SUN = 0.74;
const float CD_CLOUD_AMBIENT_EDGE = 0.90;
const float CD_CLOUD_AMBIENT_CORE = 0.18;
// 云顶 / 云底的竖直明暗：`light *= mix(本值, 1, 层内高度份额)`。
//
// 云核受光（上面那条）是"与高度无关"的近似，量出来 57% 的云像素顶在
// [CD_MAX_SCATTER] 的夹平值（sRGB 231），云团内部没有层次。真实积云是**顶亮底暗**，
// 这一项把云底压到 0.72 档（sRGB 约 200），云顶保持 1.0；从地面看云底自然比天空暗一档，
// 逆光边缘仍然被相函数提亮。0.72 是"云底看得清结构又不发黑"的实测值。
//
// ## 2026-11-28 第五次标定：0.72 → 0.55（云核抬亮后层次被压平）
//
// 云核太阳份额抬到 0.74 之后，云顶亮度到了 238，而云底按 0.72 只降到 228 ——
// 开云 / 关云 A/B 实测云像素**明暗跨度只有 10 级**（判据 ≥ 25），云团内部重新变成
// 一块均匀的白板。0.55 把云底压到 0.74·0.55 = 0.41 的太阳份额（叠加天光后 sRGB 约 193），
// 比天空基线 200 略暗 —— 这正是真实积云"顶亮白、底灰暗"的关系，跨度回到 40 级左右。
//
// 为什么不更低（0.45）：云底会暗过地面的雾色，近地平线的云看起来像"悬空的黑块"。
const float CD_CLOUD_BASE_SHADE = 0.55;

// 细节侵蚀的强度（C-D，2026-11-28 晚）：167 m 的 `detail` 噪声按 `mix(detail^6, 1−detail)`
// 的混权**乘法**压密度。0.5 = 最强处只压一半：再大云底会被压成碎絮、云顶发灰。
// 旧写法是归一化对比提升，在密度饱和时同样是空操作（见 `cdLayerDensity` 的 C-D 段）。
const float CD_DETAIL_CARVE = 0.50;

// ─── 云内受光起伏（2026-11-29：负责人反馈「缺少风侵蚀，云看起来全部非常规整」）──────
//
// ## 为什么"改密度"解决不了规整
//
// 云的不透明度在低云里 τ ≈ 7–10：视线进云后十几米就 `transmittance < 0.02`，
// 之后所有样本的贡献都被压到看不见。也就是说**画面的颜色 ≈ 视线第一个样本的颜色**。
// 密度再怎么刻（`CD_DETAIL_CARVE`、`shape` 腐蚀），只要第一段还是"实心"，读数就是同一块白。
// 实测佐证：C-D 之后云内亮度标准差只有 22 级，而边缘一带有 60+ —— 结构全在轮廓上。
//
// ## 补的是"表面朝向"这一半
//
// 真实积云的花椰菜结构之所以读得出，是因为每个凸起的**受光面 / 背光面**亮度不同。
// 我们的单次散射只用 `exp(−τ_sun)`（沿太阳方向的透过率），在这个 τ 量级下它对每个
// 云核样本都是同一个数（≈0），于是云内是**均匀受光**。这里用一个零噪声成本的代理：
// 把当前样本的**相对密度**（`density / densityScale`，0–1）当作"这一小块云有多厚"，
// 厚的地方算受光凸起、薄的地方算沟壑，乘进太阳份额。
//
// 全部复用已经算出来的 `density`：主步进 32 个样本**不增加任何噪声采样**。
// 相对密度的涨落来自 167 m 的 detail 倍频与 62 m 的 billow（见 `cdNoiseChannels`），
// 所以在 1–3 km 距离上给出 3–20° 的花椰菜明暗，而不是逐像素噪点。
//
// ## 三个数怎么标定（2026-11-29，`cloud_layer_area_model.py` 加权统计）
//
// 相对密度**按"对像素颜色的贡献"加权**（w = 透射率 × 该段遮蔽率）之后，
// 低云的分布是 median 0.28 / p75 0.46 / mean 0.31 —— 不是 0.5 附近。
// 第一版取 MID 0.62 直接让 90% 的样本撞在下限：云像素中位亮度 225 → 190，
// "云比天空亮 12 级"这条判据当场翻红。MID 必须落在分布的**中位数**上，
// 且 MIN/MAX 关于 1 近似对称，才叫"加结构不加亮度"：
// 这一组数加权平均受光系数 0.989，p10/p90 = 0.84 / 1.20。
//
// ## 2026-11-29 晚：0.33 → 0.44（参照系被门控挪走了，旧的 MID 让 90% 的样本撞上限）
//
// `MID = 0.33` 是**门控挪到相对密度之前**标的（那时加权中位数 0.31）。门控抬到
// 0.72/0.86 之后，幸存样本的相对密度全部 ≥ 0.72，加权中位数升到 **0.44**
// （`tools/debug/cloud_relief_stats.py` 三层加权 p50 = 0.439、p75 = 0.636）。
// 用 0.33 时 `1 + (relief − 0.33) × 1.15` 让 3/4 的样本越过上限 1.20 ⇒ 云核被同一个
// 系数乘，起伏变成"整体提亮 20%"，画面上仍是均匀白板（实测厚云亮度标准差只有 8.4）。
//
// 现在 MID 落在中位数上、增益降到 1.0、上下限放宽到 0.78/1.22：p10→0.75、p90→1.20，
// 两端只在尾巴上截断，中段是**真的在动**。
const float CD_RELIEF_MID = 0.44;
const float CD_RELIEF_GAIN = 1.00;
const float CD_RELIEF_MIN = 0.78;
const float CD_RELIEF_MAX = 1.22;

// ─── 云核埋深（2026-11-29 晚：云「太白了、没有颜色梯度」）──────────────────────
//
// 云核的太阳份额是**常数** `CD_CLOUD_CORE_SUN`（0.74）—— 这是"厚云反照率高"的近似，
// 但它抹掉了"这块云上面还压着多厚的云"。真实积云被上面的云体挡住阳光的部分是灰蓝的，
// 只有朝天的顶面才是暖白，**这一层明暗差正是云团读得出来的主要来源**。
//
// 这里用已经算好的向阳光学厚度 `sunOpticalDepth` 做只读代理（零额外采样）：
// `buried = smoothstep(LOW, HIGH, τ_sun)`，再按 `buried × core` 压太阳份额、抬天光份额。
//
// 阈值取自 `tools/debug/cloud_relief_stats.py` 的加权分布：τ_sun 的 p50 = 0、p75 = 3.5、
// p90 = 5.7 ⇒ 取 1.0 / 5.0 让 smoothstep 对约四成样本在动，而不是恒 0 或恒 1。
//
// 压到 0.80 而不是更低：云底本身还有 [CD_CLOUD_BASE_SHADE] 的 0.55，两项叠乘后
// 底部 ≈ 0.44，sRGB 约 200（比天空略暗的灰蓝），不会变成"悬空的黑块"。
const float CD_CORE_BURIED_LOW = 1.0;
const float CD_CORE_BURIED_HIGH = 5.0;
const float CD_CORE_BURIED_SHADE = 0.80;
// 埋深处的天光份额倍数（1.0 = 不动）。抬到 1.6 让阴面偏回**天光的冷色**：
// 这是"从暖白的顶到底部的冷灰"的颜色梯度来源（亮度同时被 SHADE 压下去）。
// 不能再高：天空色的蓝 − 红差会把云像素推出"中性色 ≤ 8 级"的判据。
const float CD_CORE_BURIED_AMBIENT = 1.6;

// ─── 空隙门控 ────────────────────────────────────────────────────────────────
// 腐蚀后的密度先过一道 smoothstep 再进光照：云边的低密度薄雾被压掉，云间空隙回到天空底色。
// 没有这一道时，整片天空会被边缘雾抬到 150+ 亮度（实测）。
//
// (0.30, 0.70) → (0.45, 0.85) → (0.62, 0.90) 的来历（2026-11-28 贴地实测，三轮）：
//
// * 0.30/0.70：750–2200 m 的三层在低仰角连成**一整片连续的云被**，云的周长 / 开方面积
//   只有顶点版的 0.64 倍（判据要求 ≥ 1.5 倍）—— 画面上是"一堵白墙"而不是"一朵朵云"。
// * 0.45/0.85：云团分开了，但**薄纱没杀干净**。用 `cloud debug 3`（1 − 透射率）量：
//   48% 的天空有云、其中只有 10% 不透明，整片天平均不透明度 15% —— 观感是一层灰纱，
//   蓝天发白、云也没有轮廓。原因：密度刚好过 0.45 的那一大片区域仍然各贡献 5–15%。
// * 0.62/0.90：把"薄纱"整段压掉。正态里真正的积云是**双峰**的：晴天区必须回到
//   `1 − T = 0`，云区接近 1，中间那一段在真实大气里也不存在（能见度 1 km 的薄雾
//   不会出现在 750 m 高的积云底层）。
//
// 2026-11-28 晚（C-D）再改到 0.10/0.42：那三轮标定都是在**二值密度**上做的 ——
// 密度非 0 即 1，门控实际切的是"天气阈值"，只能把云从"整片"切到"整片更小"。
// 密度改成连续场以后（见 `cdLayerDensity` 的 C-D 段），门控的语义变回"砍掉密度最低
// 的那一小段"：0.62 会把 95% 的云一起砍掉（模型：并集面积 0.52 → 0.005），
// 所以必须跟着密度分布重标。0.10/0.42 是 `cloud_layer_area_model.py` 的读数：
// 并集 52.3%、晴（α<0.1）45.0%、实心（α>0.9）48.9%，与 C-D 之前的 56.5% / 38.1% / 56.1%
// 同量级；薄纱判据仍靠这一道，不靠 `CD_COVERAGE_GAMMA`。
//
// 改这两个值以后必须重扫云量（`tools/emulator/cloud_cover_sweep.py`）：可见云面积
// 会变小，`CD_COVERAGE_GAMMA` 的标定随之漂移。
//
// ## 2026-11-29：门控挪到**相对密度**上，阈值重标
//
// 上一版的门控作用在 `density`（腐蚀后、**未乘包络与剖面、未乘 densityScale**）。
// 低云 densityScale = 0.2、剖面 0.25–1.0，所以"过了门控的密度 0.10–0.42"落到真正的
// 消光上只有 0.10×0.7×0.2 = 0.014 —— 900 m 光程的 τ ≈ **1**，正好是"半透明灰纱"。
// 实测（2026-11-29 开云 / 关云 A/B）：整片天顶被一层均匀灰纱盖住，云像素 `(180,185,193)`，
// 比蓝天 `(155,192,245)` 更暗更灰 —— 观感是"阴天的低云板"，而不是"一朵朵白云"。
//
// 所以门控现在作用在**相对密度** `shaped = density·envelope`（0–1，1 = 本层最实），
// 阈值可以直接按"这张脸有多实"来定，不再随层厚 / 密度尺度漂。
// 剖面（0.25–1.0）**不进**相对密度：它会把整层中部一起拖到门控线下，实心柱也被砍。
// 阈值扫点（`cloud_layer_area_model.py`，GPU 步数 16/12/4，贴地 2–25° 窗口）：
//   gate 0.38/0.70 → 晴 26%、云 64%（截图实测：整片天被灰纱盖住，无一块蓝天）
//   gate 0.60/0.79 → 晴 51%、云 40%、实心 34%
// 门控必须**压到 0**、不能只是变淡：贴地看云是掠射，3–5 km 光程下连相对密度 0.3
// 的"薄裙边"都累到 α ≈ 0.5 —— 低尾不截断就永远没有蓝天。
// 判据与重标读数见 `docs/changes/2026-11-29-cloud-altitude-wind-and-lighting.md`。
const float CD_GAP_GATE_LOW = 0.72;
const float CD_GAP_GATE_HIGH = 0.86;

// ─── 云面积标定（2026-11-28）──────────────────────────────────────────────────
//   169|// 三个指数把"噪声分布"标到"tellux 的烘焙纹理分布"上。tellux 用 worley/FBM 烘焙的
// weather 通道格心接近 1、shape 通道中位偏高；我们的值噪声均值 0.5、几乎不超 0.85，
// 同一窗口下成云面积只有 tellux 的三分之一。离线复算 + 贴地实测给出：
//   · CD_WEATHER_GAMMA ：抬天气图高位（0.75 次幂），让"云有多下"分布变宽
//   · CD_SHAPE_GAMMA   ：抬形状图（0.40 次幂），让腐蚀只挖掉真正的洞而不是磨成灰雾
//   · CD_COVERAGE_GAMMA：1.21，见下面单独一段
// 三者同改时**必须同时改 `CloudProfile` 的同名常量**，否则 `CloudDomeShaderParityTest` 会红。
//
// ## CD_COVERAGE_GAMMA 0.94 → 1.21（第五次标定）
//
// **这一版的标定没有达到它声称的目标，留着这段是为了不再重犯（见 BUG-0221）。**
//
// 当时的推导链：云核抬亮到 0.74 / 上限 0.97 之后，同一窗口的**面积读数整体上移**
// （薄纱的 Δ亮度 从 5 级越过 8 级阈值），实测旧指数 0.94 下：
//
// | 行星云量 | 旧指数 0.94 下的云面积 |
// | --- | --- |
// | 0.30 | 34.7% |
// | 0.44 | 64.5% |
//
// 随后把"44% 面积"反解成窗口 0.44^p = 0.370 ⇒ p ≈ 1.21。**错在 0.370 是抬亮度之前
// 扫出来的窗口**（那轮扫点窗口 0.43 → 52%），亮度抬升和窗口下调被并进了一次改动，
// 两个效应同向叠加。改后实测（贴地、0–25° 仰角带、可透区内不透明度 > 0.5 的面积）：
// **coverage 0.44 → 云面积 54.0% ± 0.7%（n=14）**，不是 44%。
// 若要在当前亮度下真的回到 44%，幂指数约需 1.5（由 (0.462, 64.6%) 与 (0.370, 54.0%)
// 两点幂律拟合外推得到，**未实测**）—— 未经两个以上新扫点不要直接改这个值。
//
// ### 语义契约改写：coverage 不是"仰视可见云面积"
//
// 机位在云底之下时，可见天区的云面积**依赖仰角**：同样的 coverage，天顶方向穿过
// 的云层斜径更长、云区更"满"，近地平线方向被压缩。所以不能要求"任何机位下可见面积
// = coverage"。现在的口径是：
//
// * `coverage` 是**行星级云量参数**（喂给 `CD_COVERAGE_GAMMA` 的那个 0–1）；
// * 验收锚定在**固定参考带**：贴地、眼高 1.6 m、0–25° 仰角带、不透明度 > 0.5 的面积；
// * 该参考带上的合格区间 = **25%–55%**（下限来自"云要看得出来"，上限来自"蓝天要留得住"）；
// * 天顶方向与斜视方向**不做等值要求**，只要求单调（coverage 增大 ⇒ 面积不减）。
//
// 重扫命令见 `tools/debug/cloud-coverage-point.ps1`（单点，带命令回执与关云参照帧）。
const float CD_COVERAGE_GAMMA = 1.21;
const float CD_WEATHER_GAMMA = 0.75;
const float CD_SHAPE_GAMMA = 0.40;
// 天气图的对比度扩展（与 `CloudProfile.WEATHER_CONTRAST` 同值）。
//
// 三倍频平均把标准差压到单倍频的 0.60 倍，天气值挤在 0.5±0.06 里 ⇒ 阈值一低满云、
// 一高全晴，云量不可调。3.0 把标准差还原到 1.8 倍，阈值→面积才是连续的。
const float CD_WEATHER_CONTRAST = 3.0;

// 天气图的三倍频（见 `cdWeatherNoise`）：主格 6.4 km 决定"云区 / 晴区"，
// 2.4 km 次格与 0.8 km 细格把大格子打成"一团团"。2026-11-28 实测：只用一个倍频时
// 头顶整片是同一个格 ⇒ 要么满云要么全空，且同一窗口的云面积在不同时刻差 30 个百分点。
// 三个权重之和必须 = 1（否则均值不再是 0.5，`CD_WEATHER_GAMMA` 的标定作废）。
//
// ## 权重为什么从 0.45/0.35/0.20 改成 0.30/0.42/0.28（2026-11-28 第四次贴地实测）
//
// 主格 6.4 km 拿 0.45 的权重时，"这片天有没有云"几乎全由**一个** 6.4 km 格决定：
// 贴地固定机位连拍 6 张（同一落点、同一云量 0.44），云面积在 0% 与 85% 之间跳，
// 2 分钟内能从满天蓝跳到整片白 —— 可见天区的横跨只有 1–2 个主格，
// 于是"云面积 45%"这个**区域平均**在单个机位上永远落不到中间值。
// 把主格降到 0.30、把 2.4 km 与 0.8 km 抬到 0.42 / 0.28 之后，可见天区里有十几团，
// 同一机位的云面积才会稳定在标定值附近（权重和仍为 1，[CD_WEATHER_GAMMA] 口径不变）。
const float CD_WEATHER_FINE_SCALE = 2.7;
const float CD_WEATHER_MICRO_SCALE = 8.0;
const float CD_WEATHER_BROAD_WEIGHT = 0.30;
const float CD_WEATHER_FINE_WEIGHT = 0.42;
const float CD_WEATHER_MICRO_WEIGHT = 0.28;

// ─── 步进 ────────────────────────────────────────────────────────────────────
// 2026-11-28 第二次调步数（用户反馈「云看着像多层贴图」）：
// 4 + 4 + 2 步时，650 m / 1200 m 两层各只有 4 个样本，相邻样本之间是**一米不采**的
// 空档 —— 每层在画面上退化成 4 张互不相干的等密度切片，叠起来就是"多层贴图"的观感
// （层次来自切片数，不来自体积）。tellux 的 200–500 步在移动端不可能，但 16 + 12 + 4
// 已经让单层步距降到 40 m / 100 m，切片之间的密度差小于 3%，读起来是一整块体积。
// 配合 `cdInterleavedGradientNoise` 的逐像素抖动，残余的层内台阶变成细噪声而不是横带。
//
// 代价：每像素 32 个样本（原 10），真机帧时**未验证**（设计 §2.6 的 C5 门）。
// 若真机不过门，按同一比例整体降档（16/12/4 → 10/8/2），不要只降一层。
const int CD_LOW_STEPS = 16;
const int CD_MID_STEPS = 12;
// T4 新增：高层云 400 m 厚，4 步 ⇒ 100 m/步；卷云 500 m 厚、3 步 ⇒ 167 m/步。
// 两层的单层上限分别是 47% / 11%，画面上读不出"切片"，加步数只花帧时。
const int CD_MID_HIGH_STEPS = 4;
const int CD_HIGH_STEPS = 4;
const int CD_HIGH_TOP_STEPS = 3;
const int CD_LIGHT_STEPS = 2;
// 云层在水平方向的最大延伸（米）：再远的部分被地球曲率压到地平线以下。
// 200 km 覆盖 2026-11-29 抬升后的最低一层（云顶 2400 m 时可见在地距离上界约 175 km），
// 留约 25 km 余量。**云底抬升后这个数不要跟着抬**：200 km 之外已在地平线下。
const float CD_MAX_DISTANCE_M = 200000.0;
// 步距的透视分布指数：`f^1.6` 让靠近观察者的样本更密（远处一块云只占几个像素）。
const float CD_STEP_DISTRIBUTION = 1.6;
// 透射率低于它就提前收工（0.02 之后再加什么都看不见）。
const float CD_EARLY_EXIT_TRANSMITTANCE = 0.02;
// ─── 空气透视（C3 的等效实现）───────────────────────────────────────────────
// tellux 在步进内逐步乘空气透过率、加空气内散射；本实现只做它在这个载体上能做到的
// 那一半：**按视线到云带中面的距离**把云色向天空色混合（单深度，但距离由视线仰角
// 真实算出，不是常数）。为什么不做逐步累计：`Custom Function` 拿不到天空沿视线的
// 辐亮度分布，逐步内散射最终仍要落到同一个 `ssSkyGradient` 上，多花 32 次采样换不到
// 新信息。单深度已经能消掉"地平线上一堵硬边云墙"这个主要形态。
//
// 45 km 的来历：贴地 1.65 m 眼高下，云带中面（低云底 + 半层厚）在 0–5° 仰角带对应的
// 地面距离约 5–40 km（中面 1075 m 时期标定），取 45 km 让 20 km 处（约 2°）云被洗掉 36%、
// 40 km 处（约 1°）洗掉 59%，近处（< 5 km）几乎不洗。上限 0.8 保证远云仍可辨认。
//
// 2026-11-29 云底 750 → 1500 m 后中面抬到 1950 m，同一仰角的距离**整体变远 1.8 倍**
// （5° 处 12 → 22 km、1° 处 61 → 111 km）⇒ 地平线附近的云被洗得更重。这在物理上是对的
// （那批云确实更远），所以**先不动这个数**，按贴地截图判断：若 0–3° 的云被洗成天空色、
// 整条云带消失，再把它按同一比例抬到 80–90 km。改之前不要同时改 `CD_AERIAL_WASH_MAX`。
const float CD_AERIAL_WASH_M = 45000.0;
const float CD_AERIAL_WASH_MAX = 0.8;

// ─── 噪声 ────────────────────────────────────────────────────────────────────

/** 3D 哈希（Dave Hoskins 的 `hash13` 思路，公开的整数混合写法）。返回 [0, 1)。 */
float cdHash13(vec3 p)
{
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

/**
 * 逐像素的低差异抖动（Interleaved Gradient Noise，Jorge Jimenez 2014，公开方法）。
 *
 * 用途：体积步进的样本位置在步内随机偏移 ±半步，把"等亮度横带"打成细噪声。
 * 用 `gl_FragCoord` 而不是 `objPos`：前者像素间统计独立，后者是插值出来的，
 * 相邻像素只差 1e-3，抖不出噪声、反而会形成条带。
 *
 * @return [0, 1) 的伪随机值（同一像素在相邻帧保持不变 ⇒ 不闪）
 */
float cdInterleavedGradientNoise(vec2 pixel)
{
    return fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))));
}

/** 三线性插值值噪声：格点哈希 + smoothstep 权重。返回 [0, 1]。 */
float cdValueNoise(vec3 p)
{
    vec3 i = floor(p);
    vec3 f = fract(p);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float n000 = cdHash13(i);
    float n100 = cdHash13(i + vec3(1.0, 0.0, 0.0));
    float n010 = cdHash13(i + vec3(0.0, 1.0, 0.0));
    float n110 = cdHash13(i + vec3(1.0, 1.0, 0.0));
    float n001 = cdHash13(i + vec3(0.0, 0.0, 1.0));
    float n101 = cdHash13(i + vec3(1.0, 0.0, 1.0));
    float n011 = cdHash13(i + vec3(0.0, 1.0, 1.0));
    float n111 = cdHash13(i + vec3(1.0, 1.0, 1.0));
    float nx00 = mix(n000, n100, u.x);
    float nx10 = mix(n010, n110, u.x);
    float nx01 = mix(n001, n101, u.x);
    float nx11 = mix(n011, n111, u.x);
    return mix(mix(nx00, nx10, u.y), mix(nx01, nx11, u.y), u.z);
}

/**
 * 天气图：**三倍频**值噪声（6.4 km 主格 + 2.4 km 次格 + 0.8 km 细格，权重 0.45/0.35/0.20）。
 *
 * ## 为什么必须多倍频（2026-11-28 贴地实测，两轮）
 *
 * **第一轮（单倍频 6.4 km）**：头顶那一片天（水平几公里）落在**同一个格子里** ⇒
 * 覆盖度对整片头顶是二值的：要么整片有云、要么整片是空。实测一次落地正好落在空格里，
 * 上方 0.0% 云、只有地平线一带堆出一条白带 —— 观感是"一堵墙"，不是云。
 *
 * **第二轮（两倍频 0.65/0.35）**：加 2.4 km 次格能打散大格子，但**面积方差仍然极大**：
 * 同一次安装、同一机位，窗口 0.462 在不同时刻量到云面积 18% / 56% / 60% / 95%。
 * 原因很简单：眼高 336 m、云底 750 m 时，一片 6.4 km 的天气格在 5 km 外就张 65°，
 * 整片可见天顶只有 2–4 个主格 —— 那就是"要么一朵大云、要么全晴"。
 *
 * **现在的配方**：主格权重降到 0.45，再加 0.8 km 的细格（权重 0.20）。
 * 0.8 km 的云团在 5 km 外约 9°，可见天顶里有一二十团 ⇒ 面积随窗口连续变化，
 * 也才有 tellux 那种"一团团、团间有蓝天"的形态（它的天气图是 Worley/FBM 烘焙，
 * 本身就是多倍频）。权重和 = 1，均值仍是 0.5，**不影响** `CD_WEATHER_GAMMA` 的标定口径。
 *
 * 成本：每个采样点多 1 次值噪声（8 次哈希）。实测帧时未越过 50 ms 上限。
 */
float cdWeatherNoise(vec3 p)
{
    float broad = cdValueNoise(p);
    float fine = cdValueNoise(p * CD_WEATHER_FINE_SCALE + vec3(11.3, 4.7, 7.1));
    float micro = cdValueNoise(p * CD_WEATHER_MICRO_SCALE + vec3(-3.7, 19.1, 5.9));
    return broad * CD_WEATHER_BROAD_WEIGHT +
        fine * CD_WEATHER_FINE_WEIGHT +
        micro * CD_WEATHER_MICRO_WEIGHT;
}

/** 线性重映射并夹到 [0, 1]（`CloudProfile.remap`）。 */
float cdRemap(float value, float low, float high)
{
    if (!(high > low))
    {
        return 0.0;
    }
    return clamp((value - low) / (high - low), 0.0, 1.0);
}

/**
 * 覆盖度的竖直调制 `0.65 + 0.35·h`（`CloudProfile.coverageShape`）。
 *
 * 不能再用半圆剖面（旧 `cdHeightScale`，已删）：那会在 h≈0.14 一条窄带里成云、天顶全晴，
 * 抬头就看不到云（2026-11-28 贴地实测：天顶 99.8% 晴、云只挂在地平线上一条）。
 * 现在覆盖度几乎不随高度变，竖向形状交给剖面 —— 一根柱子要么整根有云、要么整根晴。
 */
float cdCoverageShape(float heightFraction)
{
    float h = clamp(heightFraction, 0.0, 1.0);
    return 0.65 + 0.35 * h;
}

/**
 * 行星云量 → 覆盖度窗口（`= pow(c, CD_COVERAGE_GAMMA)`）。
 *
 * 两个量语义不同：行星 `coverage`（0–1）是"云占天空的比例"，而链路的窗口参数是
 * `factor = 1 − coverageWindow · heightScale`（值域要到 1 附近才有云）。
 *
 * ## 三次标定的净结果（2026-11-28）
 *
 * 旧结论"直接映射在 c = 0.44 只有 4% 云面积"**已作废**：那次测量在
 * `CD_WEATHER_GAMMA` / `CD_SHAPE_GAMMA` / 天气第二倍频加进来之前。
 * 现在的链路在窗口 ≈ 云量（0.44）时就能得到一片"有洞的云被"：
 *
 * | 窗口 | 云面积 | 白云占比 | 云 RGB 均值 | 蓝天 |
 * | --- | --- | --- | --- | --- |
 * | 0.43 | 52% | 83% | (220,223,228) | 55% |
 * | 0.45 | 56% | 81% | (218,222,228) | 53% |
 * | 0.46 | 60% | 78% | (216,221,228) | 51% |
 * | 0.49 | 86% | 68% | (209,217,229) | 39% |
 * | 0.52 | 95–100% | — | (213,219,229) | ≤27% |
 *
 * （`tools/emulator/cloud_cover_sweep.py` 在**同一次安装、同一机位**下扫
 * `cloud coverage` 得到；"云面积"= 开云 / 关云两张图的逐像素差 > 8 DN 的占比，
 * 天空带取自无云图的蓝色行。判据与 `docs/bugs/` 里云的记录同一口径。）
 *
 * 0.94 次幂把 c = 0.44（地球）落在窗口 0.462 ⇒ 云面积约 55–65%。
 * c = 0、1 仍是 0、1（两端语义不变；`coverage = 0` 时步进直接空转，云层关断可用）。
 *
 * **注意实测方差**：同一窗口在不同时刻的云面积能差 30 个百分点（云场是阈值链，
 * 6.4 km 天气格 + 时间漂移），所以验收看"有洞的云被 + 明显蓝天"这个形态，
 * 不要拿单帧百分比卡到 ±5%。
 *
 * **已知偏差**：单一幂次只在 0.44 附近接近云面积；c = 0.60 已经接近满云。
 * 地表路径当前只有地球用到这个参数，等第二个云量出现时再换成按实测表反解的分段映射。
 */
float cdCoverageWindow(float coverage)
{
    return pow(clamp(coverage, 0.0, 1.0), CD_COVERAGE_GAMMA);
}

/** 单瓣 HG（`CloudProfile.henyeyGreenstein`，省略 1/4π）。 */
float cdHenyeyGreenstein(float cosTheta, float g)
{
    float c = clamp(cosTheta, -1.0, 1.0);
    float gg = clamp(g, -0.999, 0.999);
    float denominator = 1.0 + gg * gg - 2.0 * gg * c;
    if (denominator <= 1e-6)
    {
        return 0.0;
    }
    return (1.0 - gg * gg) / pow(denominator, 1.5);
}

/** 双瓣 HG，已归一到 `∫p dω = 1`（与 `CloudProfile.dualLobePhase` 同一条）。 */
float cdDualLobePhase(float cosTheta)
{
    float forward = cdHenyeyGreenstein(cosTheta, CD_HG_FORWARD);
    float backward = cdHenyeyGreenstein(cosTheta, CD_HG_BACKWARD);
    return (forward * CD_HG_BLEND + backward * (1.0 - CD_HG_BLEND)) * CD_PHASE_INV_FOUR_PI;
}

/**
 * 高光肩部：`x ≤ knee` 逐值保留，以上按指数逼近 `cap`（`cap` 是渐近值，永不越过）。
 *
 * 为什么不用 `min(x, cap)`：硬夹把 1.0 与 3.0 画成同一个值，云核与近太阳薄边一起变成
 * 一块无梯度的白板（2026-11-29 实测：27% 的天空像素 ≥250、厚云亮度跨度 24 级）。
 * 肩部保持 C¹ 连续（拐点处斜率 1），所以云内受光与相函数造成的明暗差在山顶处仍然
 * 以"压缩但不消失"的形式保留下来。
 *
 * @param x 线性辐射亮度（可以 > 1）
 * @return 不超过 cap 的线性值
 */
vec3 cdHighlightShoulder(vec3 x)
{
    vec3 span = vec3(CD_MAX_SCATTER - CD_HIGHLIGHT_KNEE);
    vec3 over = max(x - vec3(CD_HIGHLIGHT_KNEE), vec3(0.0));
    return min(x, vec3(CD_HIGHLIGHT_KNEE)) + span * (vec3(1.0) - exp(-over / span));
}

/** 单值版（分段判断用）。 */
float cdHighlightShoulderScalar(float x)
{
    float span = CD_MAX_SCATTER - CD_HIGHLIGHT_KNEE;
    float over = max(x - CD_HIGHLIGHT_KNEE, 0.0);
    return min(x, CD_HIGHLIGHT_KNEE) + span * (1.0 - exp(-over / span));
}

/** 多次散射近似 `Σ a^i · exp(−τ · b^i)`（`CloudProfile.multipleScatterOctaves`）。 */
float cdMultipleScatter(float opticalDepth)
{
    float tau = clamp(opticalDepth, 0.0, 10000.0);
    float sum = 0.0;
    float a = 1.0;
    float b = 1.0;
    for (int i = 0; i < 3; i++)
    {
        sum += a * exp(-tau * b);
        a *= CD_MULTI_RATE;
        b *= CD_MULTI_EXTINCTION;
    }
    return min(sum, CD_MULTI_MAX);
}

/** Powder 逆光暗边（`CloudProfile.powderFactor`，τ 是**视线**方向的光学厚度）。 */
float cdPowderFactor(float viewOpticalDepth)
{
    float tau = clamp(viewOpticalDepth, 0.0, 10000.0);
    return clamp(1.0 - exp(-2.0 * tau * CD_POWDER_STRENGTH), 0.0, 1.0);
}
/**
 * 采样点处的三个噪声通道（天气 / 形状 / 细节）。
 *
 * ## 为什么要显式传 `detailed`
 *
 * 向阳光学厚度的 2 步只要"这里有没有云"，不需要细节侵蚀；关掉细节能把每个样本
 * 从 4 次噪声降到 3 次，而光照步的样本数是主步的 2 倍 —— 这是最便宜的一处优化。
 *
 * @param bodyPos 采样点（天体坐标，米）；含 6.4e6 量级的偏移，float32 在
 *   1.8 km 格尺度上的分辨率约 0.7 m，对云来说不可见
 * @param detailed `true` = 连细节噪声一起算
 */
void cdNoiseChannels(vec3 bodyPos, float timeSec, bool detailed, out float weather, out float shape, out float detail)
{
    // ── 风切变（2026-11-29）：采样点按**高度**沿风向平移 ──────────────────────
    // 云顶被高空风推得比云底远，同一列云的上下截面因此错开 —— 画面上是斜塔与被削的顶，
    // 而不是一根竖直的柱子。偏移是绝对高度的线性函数，对噪声场只是整体平移，不改变统计。
    vec3 windDir = vec3(CD_WIND_EAST, CD_WIND_NORTH, 0.0);
    vec3 windPos = bodyPos + windDir * (bodyPos.z * CD_WIND_SHEAR);

    // 天气图：一格 6.4 km。横向漂移 = 风（约 21 m/s：6.4 km 走 5 分钟）。
    vec3 weatherPos = windPos / CD_WEATHER_CELL_M + vec3(timeSec * 0.003, 0.0, timeSec * 0.0011);
    // 天气值：**先扩对比度、再抬高位**（顺序固定，见常量表 [CD_WEATHER_CONTRAST]）。
    // 抬高位（`CD_WEATHER_GAMMA`）让格心 0.5 的天气值不至于被阈值全判成"空"；
    // 扩对比度把三倍频平均压窄的分布还原回来，否则阈值 → 面积是二值的。
    float rawWeather = clamp(cdWeatherNoise(weatherPos), 0.0, 1.0);
    float expandedWeather = clamp((rawWeather - 0.5) * CD_WEATHER_CONTRAST + 0.5, 0.0, 1.0);
    weather = pow(expandedWeather, CD_WEATHER_GAMMA);

    // 形状：一格 3.3 km。湍流位移 350 m 用同一格点的三次噪声做，避免再采一个新尺度。
    // 这一层是"云团 vs 薄雾"的分界：`cdLayerDensity` 用它把密度整块挖掉。
    //
    // 沿风向拉伸（`CD_WIND_STRETCH`）：把噪声坐标里沿风向的分量**除以**拉伸倍数，
    // 等价于把该方向的格距放大 —— 云团因此沿风向变长（真实的积云被风剪成这样的椭圆）。
    vec3 shapePos = windPos / CD_SHAPE_CELL_M;
    float alongWind = dot(shapePos, windDir);
    shapePos = windDir * (alongWind / CD_WIND_STRETCH) + (shapePos - windDir * alongWind);
    vec3 turbulence =
        (vec3(cdValueNoise(shapePos + vec3(0.0, 0.0, timeSec * 0.0026)),
              cdValueNoise(shapePos + vec3(17.3, 5.1, 9.7)),
              cdValueNoise(shapePos - vec3(7.7, 11.3, 3.1))) -
         0.5) *
        (2.0 * CD_TURBULENCE_M / CD_SHAPE_CELL_M);
    shape = pow(clamp(cdValueNoise(shapePos + turbulence), 0.0, 1.0), CD_SHAPE_GAMMA);

    if (!detailed)
    {
        detail = 0.0;
        return;
    }
    // 细节：粗格 167 m + 细格 62 m。细格取 billow（`1 − |2n − 1|`）：
    // 值噪声的等值面本来是"馒头"，取绝对值折回来之后变成脊与沟 —— 云顶的花椰菜、
    // 云边的丝缕都来自这一层高频。混权 0.45 让粗格仍主导，细格只负责边缘的碎。
    vec3 detailPos = windPos / CD_DETAIL_CELL_M + turbulence * 5.0;
    float coarseDetail = cdValueNoise(detailPos);
    float fineDetail =
        cdValueNoise(detailPos * CD_DETAIL_FINE_SCALE + vec3(31.7, -17.9, 11.1));
    fineDetail = 1.0 - abs(2.0 * fineDetail - 1.0);
    detail = mix(coarseDetail, fineDetail, CD_DETAIL_FINE_WEIGHT);
}

/**
 * 一层云**采样**区间的下界（米）：名义云底再往下让出逐列起伏的余量。
 *
 * 逐列起伏会让某些列的云底低于名义云底（最多 `CD_BASE_WOBBLE_FRACTION` × 厚度），
 * 所以射线求交必须按展开后的区间算，否则那一截云根本不会被步进（表现为"云底被削平"）。
 *
 * @param bottomM 名义云底（米）
 * @param thicknessM 名义厚度（米）
 * @return 展开后的下界（夹到 ≥ 0，低云 750 − 52 = 698 m，远高于地面）
 */
float cdExpandedBottom(float bottomM, float thicknessM)
{
    return max(bottomM - thicknessM * CD_BASE_WOBBLE_FRACTION, 0.0);
}

/**
 * 一层云**采样**区间的厚度（米）：名义厚度 + 上下起伏余量。
 *
 * 区间宁大勿小：多出来的部分 `cdLayerDensity` 会按逐列边界返回 0，只多花几步采样；
 * 少了那一段则是可见的削平。
 */
float cdExpandedThickness(float thicknessM)
{
    return thicknessM * (1.0 + CD_BASE_WOBBLE_FRACTION + CD_TOP_WOBBLE_FRACTION);
}

/**
 * 一层云在某点的密度（`CloudProfile.densityAt` 的 GLSL 版，链路与 tellux
 * `sampleWeather` + `sampleMedia` 逐段对应）。
 *
 * 顺序固定，换顺序会改变观感：
 * 逐列云底 / 云顶（天气值当对流强度）→ 覆盖度重映射（竖直调制 `cdCoverageShape`）
 * → **形状腐蚀** → 细节侵蚀 → 空隙门控 → 端点包络 → 剖面 × 密度尺度。
 *
 * 与旧实现的差别（这一处决定"云团还是薄雾"）：求覆盖度时的竖直调制是**几乎不随高度变**的
 * `cdCoverageShape`（0.65→1.0），二维结构来自 3.3 km 的**腐蚀**噪声 `1 − shape`；
 * 旧实现把覆盖度捆在一个半圆剖面上（`cdHeightScale`），结果云只在一条窄带里成云、
 * 抬头就晴；再早的实现把两者混成一个"二维形状噪声 × 温和权重"，整片天空是一层灰雾。
 *
 * 2026-11-28 补：层边界不再是 `if` 一刀切 —— 端点包络 + 逐列起伏把 6 条水平面消掉。
 * 这一步**没有新增噪声调用**（只复用 `weather`），但改变了竖向积分，重测云面积时必须
 * 连不透明度一起看（见 `docs/plans/2026-11-28-cloud-form-and-terrain-meso-structure.md`）。
 *
 * @param altitudeM 采样点高度（米，相对平均球面）
 * @param bottomM / thicknessM 层底与层厚
 * @param densityScale 密度尺度（高云 0.006）
 * @param shapeAmount 形状腐蚀振幅（高云 0.4）
 * @param shapeDetailAmount 细节侵蚀振幅（高云 0）
 * @param filterWidth 覆盖度滤宽
 * @param bodyPos 采样点（天体坐标）
 * @param coverage 云量窗口（0–1.5，由 `cdCoverageWindow` 从行星云量映射来）
 * @param detailed `false` = 跳过细节噪声（光照步用）
 */
float cdLayerDensity(
    float altitudeM,
    float bottomM,
    float thicknessM,
    float densityScale,
    float shapeAmount,
    float shapeDetailAmount,
    float filterWidth,
    vec3 bodyPos,
    float coverage,
    float timeSec,
    bool detailed)
{
    float topM = bottomM + thicknessM;
    // 保守早退：逐列起伏会把云顶抬到名义云顶之上、云底压到名义云底以下，
    // 所以先按**展开后**的范围判。不能把早退留在名义边界上 —— 那样云顶会被削平；
    // 也不能去掉早退 —— 云带只占天空很小一段，每个空天样本都白算 5 次噪声会直接打穿帧时。
    if (altitudeM < bottomM - thicknessM * CD_BASE_WOBBLE_FRACTION ||
        altitudeM > topM + thicknessM * CD_TOP_WOBBLE_FRACTION)
    {
        return 0.0;
    }
    float heightFraction = clamp((altitudeM - bottomM) / thicknessM, 0.0, 1.0);
    float weather;
    float shape;
    float detail;
    cdNoiseChannels(bodyPos, timeSec, detailed, weather, shape, detail);

    // 0) 逐列云底 / 云顶：天气值是"对流强度"，强列长得高、弱列长得矮。
    //    `weather` 均值是 0.5（先扩对比度、再抬高位），所以 wobble 均值 0、不整体抬升。
    //    这一步是"云顶不规则"的主要来源：层顶不再是一条等高的平面，而是天气等值线。
    float wobble = (weather - 0.5) * 2.0;
    float localBottomM = bottomM + wobble * thicknessM * CD_BASE_WOBBLE_FRACTION;
    float localTopM = topM + wobble * thicknessM * CD_TOP_WOBBLE_FRACTION;
    if (altitudeM < localBottomM || altitudeM > localTopM)
    {
        return 0.0;
    }
    // 包络用的是**逐列**份额（这一列真实的云底 / 云顶），不是名义份额：
    // 端点渐隐必须发生在该列自己的边界上，否则又变回一个平面。
    float localFraction = clamp(
        (altitudeM - localBottomM) / max(localTopM - localBottomM, 1e-3), 0.0, 1.0);

    // 1) 覆盖度：密度是**连续场**，不是开关（C-D，2026-11-28 晚）。
    //    行星云量与链路窗口在这里换算一次（不写回参数）。
    //
    // ## 为什么必须改回绝对软宽（不要改回 × headroom）
    //
    // 旧写法 `width × headroom` 在云底把 headroom 压到 0.24：0.30 × 0.24 = 0.073，
    // 天气只要高出阈值 0.073 就饱和到 1 —— 密度实际只有 0 / 1 两种值。数值复核
    // （`coverage = 0.44`、`shape` 取 0.1–0.9）：云内密度**完全相同**，即形状腐蚀与
    // 细节侵蚀全都是空操作（`(1 − erosion)/(1 − erosion)` 恒等于 1），3.3 km 的
    // shape、167 m 的 detail 在云粒内部一点作用都没有 —— 画面上是一层密度均匀的壳，
    // 这正是"一整片灰板"的主因（不是端点削平，端点削平只是轮廓问题）。
    //
    // 现在 `filterWidth` 就是**绝对**软宽（与 tellux `mix(weather, 1, w) / w` 的语义
    // 一致），由每层自己给：低 / 中云 0.20、高云 0.30（见 `CloudLayerSpec`）。
    // 天气值经三倍频 + 对比度扩展后值域接近 0–1，0.20 的软边正好跨过"边缘丝缕 → 云核"，
    // 密度才有得刻。
    float coverageFactor = cdCoverageWindow(coverage);
    float softWidth = max(filterWidth, 1e-4);
    float factor = 1.0 - coverageFactor * cdCoverageShape(heightFraction);
    float density = clamp((weather - factor) / softWidth, 0.0, 1.0);
    if (density <= 0.0)
    {
        return 0.0;
    }

    // 2) 形状腐蚀：**乘法**（C-D）。`density *= 1 − erosion` ⇒ shape = 0 整块挖空、
    //    shape 高的地方保住云核。旧写法 `(d − erosion)/(1 − erosion)` 在 d 饱和到 1 时
    //    恒等于 1，等于没做 —— 这是"云内没有团块"的另一半原因。
    //    这一步也是云底/云顶出现 3.3 km 尺度起伏的来源：α 的等值面被 shape 推着走，
    //    不再只跟着 6.4 km 的天气等值线。
    float erosion = clamp(1.0 - shape, 0.0, 1.0) * shapeAmount;
    density *= 1.0 - erosion;
    if (density <= 0.0)
    {
        return 0.0;
    }

    // 3) 细节侵蚀（同样是乘法）：云顶蓬松（detail^6 的团块）、云底絮状（1 − detail），167 m 尺度。
    //    强度由 `CD_DETAIL_CARVE` 封顶：detail = 1 的云顶团块只压一半，不把云整块打透。
    if (detailed && shapeDetailAmount > 0.0)
    {
        float topBlend = clamp((heightFraction - 0.2) / 0.2, 0.0, 1.0);
        // ⚠️ 两端的顺序是**云底 1 − detail、云顶 detail^6**（`CloudProfile.detailModifier` 与
        // `cloud_layer_area_model.py` 都是这个序）。2026-11-29 之前这里写成
        // `mix(detail^6, 1 − detail, topBlend)` —— 参数反了，于是云顶拿到的是"絮状丝缕"
        // 那一支、云底拿到"蓬松团块"那一支，与注释和 JVM 判据都不一致；
        // 观感上正是"云顶平、结构少"的一半来源。
        float modifier =
            mix(1.0 - detail, pow(clamp(detail, 0.0, 1.0), 6.0), topBlend) * shapeDetailAmount;
        density *= 1.0 - modifier * CD_DETAIL_CARVE;
    }

    // 4) 空隙门控**不在这一步**（2026-11-29 挪到第 6 步之后）：见 `CD_GAP_GATE_LOW` 的注释。
    //    这里保留编号占位，避免与 `CloudProfile.densityAt` 的步骤注释错位。

    // 5) 端点包络：在**逐列**云底 / 云顶附近把密度压到 0。
    //    没有这一步时，剖面 0.25 / 1.0 被 `if` 一刀切成 0 —— 那就是"水平底面 / 顶面"。
    //    云底保持接近水平（凝结高度是平的），云顶由逐列起伏 + 包络共同决定，才是一团团的。
    float envelope =
        smoothstep(0.0, CD_BASE_TAPER, localFraction) *
        (1.0 - smoothstep(1.0 - CD_TOP_TAPER, 1.0, localFraction));

    // 6) 竖直剖面（tellux `DensityProfile`：linear 0.75 + const 0.25）+ 层的密度尺度。
    float profile = 0.75 * heightFraction + 0.25;
    // 相对密度（0–1，1 = 本层最实的那一档）：门控作用在**它**上面。
    // **不能把剖面算进来**：剖面 0.25–1.0 会把整层中部一起拖到门控线下，
    // 结果是"只有云顶留下、云底整段被切掉"（2026-11-29 第一版实测：满条件的云
    // 在 h=0.5 处 shaped 只有 0.31，被 0.30/0.62 的门控压到 1/700）。
    float shaped = clamp(density * envelope, 0.0, 1.0);
    shaped *= smoothstep(CD_GAP_GATE_LOW, CD_GAP_GATE_HIGH, shaped);
    return clamp(shaped * profile * densityScale, 0.0, 1.0);
}

/** 一层云在某点是否"实"（光照步用：只要形状，不要细节）。 */
float cdLayerDensityCoarse(
    float altitudeM,
    float bottomM,
    float thicknessM,
    float densityScale,
    float shapeAmount,
    float filterWidth,
    vec3 bodyPos,
    float coverage,
    float timeSec)
{
    return cdLayerDensity(
        altitudeM,
        bottomM,
        thicknessM,
        densityScale,
        shapeAmount,
        0.0,
        filterWidth,
        bodyPos,
        coverage,
        timeSec,
        false);
}

/**
 * 解 `altitude(s) = target` 的两个根（沿视线的距离，米）。
 *
 * 高度沿视线的近似式（球面曲率二阶展开）：
 * `alt(s) = eyeAlt + dy·s + a·s²`，`a = (1 − dy²) / (2(R + eyeAlt))`。
 * 8 km 处曲率项约 5 m（`cos²e`），正是"远云比地平线低一点"的那一项，不能省。
 *
 * @param dy 视线方向的当地天顶分量（`dir.z`，不是 `dir.y`）
 * @param a 曲率项系数（1/米）
 * @return `true` = 有解；`near/far` 为两个根（可能为负）
 */
bool cdAltitudeCrossings(float targetAlt, float eyeAlt, float dy, float a, out float nearS, out float farS)
{
    float c = eyeAlt - targetAlt;
    if (abs(a) < 1e-9)
    {
        if (abs(dy) < 1e-6)
        {
            nearS = 0.0;
            farS = 0.0;
            return false;
        }
        float s = -c / dy;
        nearS = s;
        farS = s;
        return true;
    }
    float disc = dy * dy - 4.0 * a * c;
    if (disc < 0.0)
    {
        nearS = 0.0;
        farS = 0.0;
        return false;
    }
    float sqrtD = sqrt(disc);
    // 数值稳定的求根写法（避免 a 很小时 q/a 丢精度）
    float q = -0.5 * (dy + (dy >= 0.0 ? sqrtD : -sqrtD));
    float s1 = (abs(q) > 1e-9) ? q / a : 0.0;
    float s2 = (abs(q) > 1e-9) ? c / q : 0.0;
    nearS = min(s1, s2);
    farS = max(s1, s2);
    return true;
}

/**
 * 一层的可见区间（沿视线的距离）。
 *
 * ## 为什么不能直接用 `near` / `far`（2026-11-28 实测回归）
 *
 * `alt(s) = eyeAlt + dy·s + a·s²` 是**开口向上**的抛物线（`a > 0`）。目标高度在眼高
 * 之上时（`c < 0`）两个根是"一个极大的负根 + 一个正常正根"，`near` 拿到的是那个负根。
 * 旧写法把 `nearTop` 当出层点，于是 `exitS ≈ −4.5e7 < enterS` ⇒ **每一层都判成
 * "视线不穿过"**，8 + 2 步一次没跑：debug 2（直接取噪声）有灰、debug 3（步进后的
 * 透射率）全黑，两条一起把根因钉在区间求解上，而不是密度或光照。
 *
 * 正确做法与"眼在层内 / 层上 / 层下"三种情形无关：把 4 个根里 **≥ 0 的那些**按距离
 * 排序，逐段取中点高度，落在 `[bottom, top]` 的第一段就是可见区间。
 *
 * @return `false` = 这条视线不穿过这一层
 */
bool cdLayerInterval(
    float bottomM,
    float thicknessM,
    float eyeAlt,
    float dy,
    float a,
    out float enterS,
    out float exitS)
{
    enterS = 0.0;
    exitS = 0.0;
    float topM = bottomM + thicknessM;
    float bottomNear;
    float bottomFar;
    float topNear;
    float topFar;
    if (!cdAltitudeCrossings(bottomM, eyeAlt, dy, a, bottomNear, bottomFar))
    {
        return false;
    }
    if (!cdAltitudeCrossings(topM, eyeAlt, dy, a, topNear, topFar))
    {
        return false;
    }
    // 只保留沿视线向前的根（≥ 0），同一根重复时去重（`a = 0` 时 near == far）
    float crossings[4];
    int count = 0;
    if (bottomNear > 0.0)
    {
        crossings[count] = bottomNear;
        count++;
    }
    if (bottomFar > 0.0 && abs(bottomFar - bottomNear) > 1e-3)
    {
        crossings[count] = bottomFar;
        count++;
    }
    if (topNear > 0.0)
    {
        crossings[count] = topNear;
        count++;
    }
    if (topFar > 0.0 && abs(topFar - topNear) > 1e-3)
    {
        crossings[count] = topFar;
        count++;
    }
    // 固定 3 趟冒泡（n ≤ 4）：Custom Function 里避免不带上界的 while
    for (int pass = 0; pass < 3; pass++)
    {
        for (int i = 0; i + 1 < 4; i++)
        {
            if (i + 1 >= count)
            {
                continue;
            }
            if (crossings[i] > crossings[i + 1])
            {
                float swap = crossings[i];
                crossings[i] = crossings[i + 1];
                crossings[i + 1] = swap;
            }
        }
    }
    bool found = false;
    float previous = 0.0;
    for (int segment = 0; segment <= 4; segment++)
    {
        if (segment > count)
        {
            break;
        }
        float next = (segment < count) ? crossings[segment] : CD_MAX_DISTANCE_M;
        if (next > previous + 1e-3)
        {
            float middle = 0.5 * (previous + next);
            float middleAltitude = eyeAlt + dy * middle + a * middle * middle;
            if (!found && middleAltitude >= bottomM && middleAltitude <= topM)
            {
                enterS = previous;
                exitS = min(next, CD_MAX_DISTANCE_M);
                found = true;
            }
        }
        previous = next;
    }
    return found;
}

/**
 * 在层内步进，把散射光累加进 `scatter`、透射率乘进 `transmittance`。
 *
 * @param sunDirLocal 太阳方向（ENU，单位）
 * @param phase 本像素的相函数值（与高度无关，算一次就够）
 * @param invTwoA 曲率系数 `1 / (2 · (R + eyeAlt))`（1/米）
 * @param viewOpticalDepth 视线方向已累计的光学厚度（Powder 的输入；本函数只往上加）
 */
void cdMarchLayer(
    float bottomM,
    float thicknessM,
    float densityScale,
    float shapeAmount,
    float shapeDetailAmount,
    float filterWidth,
    float coverageScale,
    int stepCount,
    float eyeAlt,
    float dy,
    float curvatureA,
    float invTwoA,
    vec3 dir,
    vec3 sunDirLocal,
    vec3 noiseOrigin,
    float coverage,
    float timeSec,
    float densityGain,
    vec3 sunLight,
    vec3 ambientLight,
    float phase,
    inout vec3 scatter,
    inout float transmittance,
    inout float viewOpticalDepth)
{
    float enterS;
    float exitS;
    // 求交必须用**展开后**的区间：逐列起伏会让云顶高出名义云顶、云底低于名义云底，
    // 按名义区间求交会把那一截云切掉（画面上就是"云顶被削平"）。
    float intervalBottom = cdExpandedBottom(bottomM, thicknessM);
    float intervalThickness = cdExpandedThickness(thicknessM);
    if (!cdLayerInterval(intervalBottom, intervalThickness, eyeAlt, dy, curvatureA, enterS, exitS))
    {
        return;
    }
    // 光线方向的曲率系数与视线方向不同（`1 − sunDy²`），步光程要用它自己的
    float sunDy = sunDirLocal.z;
    float sunCurvatureA = invTwoA * max(1.0 - sunDy * sunDy, 0.0);
    // 逐像素抖动：同一步内的各像素错开采样位置（见 cdInterleavedGradientNoise 的注释）。
    // 每个像素一个值、整个循环共用 —— 每一步用不同的随机数等于把层内密度打得更碎，
    // 会把"步数不够"伪装成"云很脏"，反而误判。
    float jitter = cdInterleavedGradientNoise(gl_FragCoord.xy);
    for (int i = 0; i < 16; i++)
    {
        if (i >= stepCount)
        {
            break;
        }
        if (transmittance < CD_EARLY_EXIT_TRANSMITTANCE)
        {
            return;
        }
        // 透视分布：近处样本密、远处稀（远处一层云只占几个像素，不配那么多步）
        float f0 = float(i) / float(stepCount);
        float f1 = float(i + 1) / float(stepCount);
        float s0 = enterS + (exitS - enterS) * pow(f0, CD_STEP_DISTRIBUTION);
        float s1 = enterS + (exitS - enterS) * pow(f1, CD_STEP_DISTRIBUTION);
        float ds = s1 - s0;
        if (ds <= 0.0)
        {
            continue;
        }
        float sampleS = 0.5 * (s0 + s1) + (jitter - 0.5) * ds;
        // 抖动可能把样本推出层边界：夹回去，否则层底 / 层顶会出现一条"漏采"的暗线
        sampleS = clamp(sampleS, min(s0, s1), max(s0, s1));
        vec3 localPos = dir * sampleS;
        float altitude = eyeAlt + localPos.z + sampleS * sampleS * curvatureA;
        vec3 bodyPos = noiseOrigin + localPos;
        float density =
            cdLayerDensity(
                altitude,
                bottomM,
                thicknessM,
                densityScale,
                shapeAmount,
                shapeDetailAmount,
                filterWidth,
                bodyPos,
                coverage * coverageScale,
                timeSec,
                true) *
            densityGain;
        if (density <= 0.0)
        {
            continue;
        }
        float sigma = density * CD_SIGMA_PER_DENSITY;
        viewOpticalDepth += sigma * ds;

        // 向阳光学厚度：沿太阳方向走 2 步，只在这一层里累加
        // （跨层遮挡由多次散射近似承担 —— 3 阶几何级数本来就是"被别的层挡掉的那部分"）
        float sunOpticalDepth = 0.0;
        float lightStep = thicknessM * 0.5;
        for (int k = 0; k < CD_LIGHT_STEPS; k++)
        {
            float lightS = float(k + 1) * lightStep;
            vec3 lightLocal = localPos + sunDirLocal * lightS;
            float lightDistance = max(length(lightLocal), 1e-3);
            float lightAltitude = eyeAlt + lightLocal.z + lightDistance * lightDistance * sunCurvatureA;
            float lightDensity =
                cdLayerDensityCoarse(
                    lightAltitude,
                    bottomM,
                    thicknessM,
                    densityScale,
                    shapeAmount,
                    filterWidth,
                    noiseOrigin + lightLocal,
                    coverage * coverageScale,
                    timeSec) *
                densityGain;
            sunOpticalDepth += lightDensity * lightStep;
        }
        sunOpticalDepth *= CD_SIGMA_PER_DENSITY;

        float opticalStep = 1.0 - exp(-sigma * ds); // 这一小段挡住的比例
        float sunTransmittance = exp(-sunOpticalDepth);
        float multi = cdMultipleScatter(sunOpticalDepth);
        // Powder：视线方向已经走了多深（进云越深，正对太阳那侧越暗）
        float powder = cdPowderFactor(viewOpticalDepth);

        // 直接太阳项（薄边 / 受光面）。近太阳一侧相函数峰值可达 2 以上，边缘会被提亮。
        float sunDirect = sunTransmittance * multi * powder * phase;
        // 云核份额：视线光学厚度越大，这块云越接近"厚云"。云核的亮度不能由
        // `exp(−τ_sun)` 决定 —— 见 [CD_CLOUD_CORE_SUN] 的整段说明。
        float core = 1.0 - exp(-viewOpticalDepth * CD_CLOUD_CORE_RATE);
        float sunShare = sunDirect * (1.0 - core) + CD_CLOUD_CORE_SUN * core;
        // 云内受光起伏（见 [CD_RELIEF_MID] 的整段说明）：相对密度 → 凸起 / 沟壑。
        // 只乘太阳份额，不动天光份额 —— 沟壑里也是有天光的，那是"蓝灰阴影"而不是"黑缝"。
        float relativeDensity = clamp(density / max(densityScale * densityGain, 1e-6), 0.0, 1.0);
        sunShare *=
            clamp(
                1.0 + (relativeDensity - CD_RELIEF_MID) * CD_RELIEF_GAIN,
                CD_RELIEF_MIN,
                CD_RELIEF_MAX);
        // 云顶亮 / 云底暗（见 [CD_CLOUD_BASE_SHADE]）：只压太阳份额，天光不压，
        // 否则云底会同时丢掉天光的蓝色，变成脏灰。
        float layerHeightFraction = clamp((altitude - bottomM) / max(thicknessM, 1e-3), 0.0, 1.0);
        sunShare *= mix(CD_CLOUD_BASE_SHADE, 1.0, layerHeightFraction);
        float ambientShare = CD_CLOUD_AMBIENT_EDGE * (1.0 - core) + CD_CLOUD_AMBIENT_CORE * core;
        // 云核埋深（见 [CD_CORE_BURIED_LOW] 的整段说明）：只作用在**厚云核**上。
        // `buried × core` 让薄边（core→0）完全不受影响 —— 银边只由相函数决定。
        float buried =
            smoothstep(CD_CORE_BURIED_LOW, CD_CORE_BURIED_HIGH, sunOpticalDepth) * core;
        sunShare *= mix(1.0, CD_CORE_BURIED_SHADE, buried);
        ambientShare *= mix(1.0, CD_CORE_BURIED_AMBIENT, buried);
        vec3 light = (sunLight * sunShare + ambientLight * ambientShare) * CD_CLOUD_ALBEDO_GAIN;
        scatter += transmittance * opticalStep * light;
        transmittance *= 1.0 - opticalStep;
    }
}

/**
 * 体积云穹顶入口。
 *
 * @param objPos 穹顶顶点（object 空间 = ENU，半径已烘在顶点里）
 * @param sunDirLocal 太阳方向（ENU，单位向量）
 * @param sunLight 太阳散射色（线性光，已乘昼夜因子与增益）
 * @param ambientLight 环境散射色（线性光）：薄边与云底的天光，云核里只占 [CD_CLOUD_AMBIENT_CORE]
 * @param noiseOrigin 眼睛的天体坐标（米）：只给噪声一个世界锚点
 * @param eyeAltitudeM 眼高（米，相对平均球面）
 * @param invTwoA 曲率系数 `1 / (2 · (R + eyeAltitude))`（1/米）
 * @param coverage 云量（0–1）
 * @param timeSec 演化时间（秒）
 * @param densityGain 密度倍率（调试用；1 = 原值）
 * @param debugMode 0 = 正常；1 = 纯品红（0/1 出图判据）；2 = 首层密度灰度；
 *   3 = 透射率灰度；4 = 相函数灰度
 * @param colorOut 输出线性光（**预乘 alpha**：ADD 混合下等于"加多少光"）
 */
void cloudDome(
    vec3 objPos,
    vec3 sunDirLocal,
    vec3 sunLight,
    vec3 ambientLight,
    vec3 noiseOrigin,
    float eyeAltitudeM,
    float invTwoA,
    float coverage,
    float timeSec,
    float densityGain,
    float debugMode,
    out vec3 colorOut)
{
    // 0/1 出图判据：只要这份 GLSL 真的进了 bundle 并参与绘制，就能量到这块品红
    // （KB 06 §4.0.3.1 的判据写法；与地形 / 星系探针同一套）
    if (debugMode > 0.5 && debugMode < 1.5)
    {
        colorOut = vec3(1.0, 0.0, 1.0);
        return;
    }

    vec3 dir = normalize(objPos);
    // 穹顶球面在 **object 空间 = ENU**（`AtmosphereDomeMesh` 的顶点顺序：x 东、y 北、z 上）。
    // 所以"上"分量是 `dir.z`，不是 `dir.y` —— 写成 y 会让云带绕在正东方向的一圈上
    // （看起来"云贴着天空的一侧"），这是最容易一眼看不出来的坐标错。
    float dy = dir.z;
    float curvatureA = invTwoA * max(1.0 - dy * dy, 0.0);

    // 地平线以下不发散任何光：穹顶的整个下半球都走这一条，
    // 不写这一行会让"地面以下"也叠一层云色（远处地形被洗白）。
    if (dy < -0.02)
    {
        colorOut = vec3(0.0);
        return;
    }

    float gain = max(densityGain, 0.0);
    float phase = cdDualLobePhase(dot(dir, sunDirLocal)) * CD_SUN_GAIN;

    vec3 scatter = vec3(0.0);
    float transmittance = 1.0;
    float viewOpticalDepth = 0.0;

    // 低云 4 步 + 中云 4 步（= 主步进 8 步）
    cdMarchLayer(
        CD_LOW_BOTTOM_M,
        CD_LOW_THICKNESS_M,
        CD_LOW_DENSITY,
        CD_LOW_SHAPE,
        CD_LOW_DETAIL,
        CD_LOW_FILTER,
        CD_LOW_COVERAGE_SCALE,
        CD_LOW_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);
    cdMarchLayer(
        CD_MID_BOTTOM_M,
        CD_MID_THICKNESS_M,
        CD_MID_DENSITY,
        CD_MID_SHAPE,
        CD_MID_DETAIL,
        CD_MID_FILTER,
        CD_MID_COVERAGE_SCALE,
        CD_MID_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);
    // 高层云 4 步（T4）
    cdMarchLayer(
        CD_MID_HIGH_BOTTOM_M,
        CD_MID_HIGH_THICKNESS_M,
        CD_MID_HIGH_DENSITY,
        CD_MID_HIGH_SHAPE,
        CD_MID_HIGH_DETAIL,
        CD_MID_HIGH_FILTER,
        CD_MID_HIGH_COVERAGE_SCALE,
        CD_MID_HIGH_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);
    // 高云 4 步
    cdMarchLayer(
        CD_HIGH_BOTTOM_M,
        CD_HIGH_THICKNESS_M,
        CD_HIGH_DENSITY,
        CD_HIGH_SHAPE,
        CD_HIGH_DETAIL,
        CD_HIGH_FILTER,
        CD_HIGH_COVERAGE_SCALE,
        CD_HIGH_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);
    // 卷云 3 步（T4）
    cdMarchLayer(
        CD_HIGH_TOP_BOTTOM_M,
        CD_HIGH_TOP_THICKNESS_M,
        CD_HIGH_TOP_DENSITY,
        CD_HIGH_TOP_SHAPE,
        CD_HIGH_TOP_DETAIL,
        CD_HIGH_TOP_FILTER,
        CD_HIGH_TOP_COVERAGE_SCALE,
        CD_HIGH_TOP_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);

    if (debugMode > 1.5 && debugMode < 2.5)
    {
        // 首层密度灰度：把"这条视线到底有没有云"与"光照算错"分开。
        // 取样点取低云中层（云底 + 0.4 × 厚度）正上方 1 km 处，与主步进同一片噪声。
        float dyProbe = max(dy, 0.02);
        float probeAltitude = CD_LOW_BOTTOM_M + 0.4 * CD_LOW_THICKNESS_M;
        float probeDistance = (probeAltitude - eyeAltitudeM) / dyProbe;
        vec3 noisePos = noiseOrigin + dir * max(probeDistance, 10.0);
        float base =
            cdLayerDensity(
                probeAltitude,
                CD_LOW_BOTTOM_M,
                CD_LOW_THICKNESS_M,
                1.0,
                CD_LOW_SHAPE,
                CD_LOW_DETAIL,
                CD_LOW_FILTER,
                noisePos,
                coverage * CD_LOW_COVERAGE_SCALE,
                timeSec,
                true);
        base = clamp(base / CD_LOW_DENSITY, 0.0, 1.0);
        colorOut = vec3(base, base, base);
        return;
    }
    if (debugMode > 2.5 && debugMode < 3.5)
    {
        float value = clamp(1.0 - transmittance, 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }
    if (debugMode > 3.5 && debugMode < 4.5)
    {
        float value = clamp(phase / (CD_SUN_GAIN * 4.0), 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }
    // 调试档 5–8：只回答"层区间求解与步进有没有真的跑起来"（2026-11-28 排障档）。
    // 5 = 绿(有可见区间) / 红(无)；6 = 进入距离 / 1 km；7 = 离开距离 / 1 km；
    // 8 = 区间中点的低云密度。产品路径不走这里。
    if (debugMode > 4.5)
    {
        float probeEnter;
        float probeExit;
        bool probeHit =
            cdLayerInterval(
                cdExpandedBottom(CD_LOW_BOTTOM_M, CD_LOW_THICKNESS_M),
                cdExpandedThickness(CD_LOW_THICKNESS_M),
                eyeAltitudeM,
                dy,
                curvatureA,
                probeEnter,
                probeExit);
        if (debugMode < 5.5)
        {
            colorOut = probeHit ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
            return;
        }
        if (debugMode < 6.5)
        {
            colorOut = vec3(clamp(probeEnter / 1000.0, 0.0, 1.0));
            return;
        }
        if (debugMode < 7.5)
        {
            colorOut = vec3(clamp(probeExit / 1000.0, 0.0, 1.0));
            return;
        }
        float probeMiddle = 0.5 * (probeEnter + probeExit);
        vec3 probeLocal = dir * probeMiddle;
        float probeAltitude = eyeAltitudeM + probeLocal.z + probeMiddle * probeMiddle * curvatureA;
        float probeDensity =
            cdLayerDensity(
                probeAltitude,
                CD_LOW_BOTTOM_M,
                CD_LOW_THICKNESS_M,
                CD_LOW_DENSITY,
                CD_LOW_SHAPE,
                CD_LOW_DETAIL,
                CD_LOW_FILTER,
                noiseOrigin + probeLocal,
                coverage * CD_LOW_COVERAGE_SCALE,
                timeSec,
                true);
        colorOut = vec3(clamp(probeDensity, 0.0, 1.0));
        return;
    }

    // 加法混合入口的输出上限：**肩部**而不是硬夹（见 [cdHighlightShoulder]）。
    // 硬夹会把薄边与云核画成同一块白（2026-11-29 实测 27% 的天空像素 ≥250）。
    colorOut = cdHighlightShoulder(scatter);
}

// ─── 合成入口：大气渐变 + 云（`surfaceSky`）────────────────────────────────────
//
// ## 为什么需要第二个入口（2026-11-28 实测）
//
// 云穹顶用 `BlendingMode.ADD` 叠在**顶点色天空穹顶**之上。加法混色意味着
// "云 = 天空 + 散射光"，而真实关系是"云**替换**那一块天空"。
// 地表晴天基色 0.60/0.71/0.88（蓝通道 0.88）时，一片不透明的云再亮一档就必然饱和：
// 实测整片天顶读 `(237, 239, 245)`、逐行标准差 < 2 —— 云层每像素都在、每像素都被夹成白，
// 于是"云"在画面上只剩一片没有结构的白板，`coverage` / 密度 / 光照全被这层饱和吃掉。
//
// 平台不给逐像素 alpha（见文件头），两条穹顶无法互相遮挡，所以正确的做法是
// **在同一次绘制里把两者合成**：
//
//     out = 天空色 × 透射率 + 散射光
//
// 这正是 tellux 的"天空一趟画完"结构。Kotlin 侧在 GPU 路径下用本入口替换
// （顶点色天空穹顶 + 云穹顶）两份实体，CPU 路径不受影响。
//
// ## 天空渐变的公式必须与 `AtmosphereSky.shareAt` 逐项一致
//
// `share_c(elev) = 1 − (1 − zenithShare_c) · smoothstep(0, band, elev)`，
// 等价于 `mix(horizonSky, zenithSky, smoothstep)`（zenithSky = horizonSky × shares）。
// `band` = `AtmosphereSky.HORIZON_BAND_DEG` = **45°**，由
// `SurfaceSkyShaderParityTest` 锁住；12° 时仰角 12° 以上是一个常数色，
// 画面上是一堵平的蓝墙（2026-11-28 贴地实测）。

/**
 * 天空渐变带宽度（弧度）。必须与 `AtmosphereSky.HORIZON_BAND_DEG`（45°）同值。
 *
 * 45° = 抬头即深蓝：仰角 0° 是地平线色，45° 以上落到 `zenithSky`。
 * 12° 时仰角 12° 以上全是常数色（平的蓝墙）；90° 时屏幕顶部（约 40° 仰角）只走了
 * 0.44 的 smoothstep、整片天仍接近地平线的浅蓝（像阴天）——两者都是 2026-11-28 贴地实测。
 */
const float SS_HORIZON_BAND_RAD = 0.7853982; // 45° × π / 180

// ─── 太阳晕（2026-11-29 光照环境优化）───────────────────────────────────────
//
// 这一层穹顶只画"渐变 + 云"，太阳本体由星斑层（`showStarGlare`）负责。于是晴空里
// 太阳周围**没有**任何亮度梯度：真实天空在太阳附近有一圈 Mie 前向散射的亮晕
// （宽晕 30–60°、紧晕 2–5°），它既让画面有光源感，也是远云的"银边"来源
// —— 云边被洗向 `sky` 时，洗过去的那个 `sky` 本身在太阳附近更亮。
//
// 两段 `pow(cos, n)` 的叠加（n = 8 / 128）：宽的负责整体朝向感，紧的负责"太阳就在那"。
// ## 2026-11-29 改**乘法**（第一版把整片天烧成白板）
//
// 第一版写成 `sky += sunLight * (0.10·cos⁶ + 0.20·cos⁶⁴)`，`sunLight` 是恒星色 × 昼夜
// 因子（量级 ≈ 1.0，不是辐射度），于是正对太阳处加了 +0.30 线性光；天空本身只有
// 0.6–0.85，太阳角距 40° 以内都会被推过 1.0。实测（`cloud debug 6` = 只有天空渐变、
// 不含云）：**整片天 99.8% 的像素饱和到 255**，云完全看不出来，云面积判据被拖到 99.8%。
// 现在改成 `sky *= 1 + glow`：只按**本地天空亮度**的百分比提亮（最多 +18%），
// cos 的幂也收窄（8 / 128），远处仍有一圈自然的亮晕，但不会削掉蓝天。
const float SS_SUN_GLOW_WIDE = 0.12;
const float SS_SUN_GLOW_TIGHT = 0.06;

/**
 * 天空渐变：地平线色 → 天顶色。
 *
 * @param dir ENU 单位方向（+Z 天顶）
 * @param horizonSky 地平线处的天空色（线性光；已含昼夜与太阳路径色偏）
 * @param zenithSky 天顶处的天空色（线性光）= 地平线色 × `AtmosphereSky.zenithShares`
 * @return 该方向的天空色（线性光，0–1）
 */
vec3 ssSkyGradient(vec3 dir, vec3 horizonSky, vec3 zenithSky)
{
    float elevation = asin(clamp(dir.z, -1.0, 1.0));
    float t = clamp(elevation / SS_HORIZON_BAND_RAD, 0.0, 1.0);
    // ⚠️ 变量名不能叫 `smooth`：MATC（MaterialX 编译器）把它当**插值限定字**（smooth flat …），
    // 报 `unexpected SMOOTH, expecting COMMA or SEMICOLON`，材质静默不出包（2026-11-28 实测）。
    float band = t * t * (3.0 - 2.0 * t);
    return mix(horizonSky, zenithSky, band);
}

/**
 * 地表天空入口：**大气渐变与体积云在同一次绘制里合成**。
 *
 * 输出仍按"预乘 alpha"给出、仍用 `BlendingMode.ADD`：背景（星空）是黑到很暗的，
 * 加法等价于"替换"。与 `cloudDome` 的区别只在最后一行 —— 它多乘了 `transmittance`、
 * 且不再把散射光单独夹到 [CD_MAX_SCATTER]（夹在这里等于把天空一起削掉）。
 *
 * @param objPos 穹顶顶点（object 空间 = ENU，半径已烘在顶点里）
 * @param horizonSky / zenithSky 天空渐变两端（线性光，见 `ssSkyGradient`）
 * @param 其余参数与 `cloudDome` 逐项相同
 * @param debugMode 0 = 正常；1 = 纯品红；2 = 首层密度灰度；3 = 透射率灰度；4 = 相函数灰度
 */
void surfaceSky(
    vec3 objPos,
    vec3 sunDirLocal,
    vec3 sunLight,
    vec3 ambientLight,
    vec3 noiseOrigin,
    float eyeAltitudeM,
    float invTwoA,
    float coverage,
    float timeSec,
    float densityGain,
    float debugMode,
    vec3 horizonSky,
    vec3 zenithSky,
    out vec3 colorOut)
{
    // 0/1 出图判据：品红只在"这份 GLSL 真的进了 bundle 并参与绘制"时出现
    if (debugMode > 0.5 && debugMode < 1.5)
    {
        colorOut = vec3(1.0, 0.0, 1.0);
        return;
    }

    vec3 dir = normalize(objPos);
    vec3 sky = ssSkyGradient(dir, horizonSky, zenithSky);
    // 太阳晕（见 [SS_SUN_GLOW_WIDE]）：**乘在本地天空色上**（不是加绝对光），
    // 因此上限就是"自己亮 18%"，不会把蓝天推过 1.0。它加在天空色上，所以也被 `airWash`
    // 带进远云，"朝阳一侧的云边更亮"照旧成立。
    float sunCos = clamp(dot(dir, sunDirLocal), 0.0, 1.0);
    float sunGlow =
        SS_SUN_GLOW_WIDE * pow(sunCos, 8.0) + SS_SUN_GLOW_TIGHT * pow(sunCos, 128.0);
    sky *= 1.0 + sunGlow;
    // 5 = 方向图（r = x/2+0.5, g = y/2+0.5, b = z/2+0.5）：用来判 `objPos` 到底随不随像素变
    // 6 = 只有天空渐变、不含云：用来判渐变本身是否随仰角变化
    if (debugMode > 4.5 && debugMode < 5.5)
    {
        colorOut = dir * 0.5 + vec3(0.5);
        return;
    }
    if (debugMode > 5.5 && debugMode < 6.5)
    {
        colorOut = clamp(sky, 0.0, 1.0);
        return;
    }
    // 7 = 天气值灰度（扩对比度 + 抬高位之后的最终 weather），8 = 首层覆盖度重映射之后的
    // 密度（腐蚀之前）。这两个档是"云量标定"的判据：只看 7 的直方图就知道门槛落在
    // 天气分布的哪个位置，只看 8 就知道空隙门控吃掉多少（2026-11-28 第四次标定加的）。
    if (debugMode > 6.5 && debugMode < 8.5)
    {
        float probeDy = max(dir.z, 0.02);
        float probeHeightFraction = 0.4;
        float probeAltitude = CD_LOW_BOTTOM_M + probeHeightFraction * CD_LOW_THICKNESS_M;
        float probeDistance = (probeAltitude - eyeAltitudeM) / probeDy;
        vec3 probePos = noiseOrigin + dir * max(probeDistance, 10.0);
        float probeWeather;
        float probeShape;
        float probeDetail;
        cdNoiseChannels(probePos, timeSec, false, probeWeather, probeShape, probeDetail);
        if (debugMode < 7.5)
        {
            colorOut = vec3(probeWeather);
            return;
        }
        float probeWindow = cdCoverageWindow(coverage * CD_LOW_COVERAGE_SCALE);
        float probeFactor = 1.0 - probeWindow * cdCoverageShape(probeHeightFraction);
        // C-D 之后探测档也必须走同一条链：绝对软宽 + 乘法腐蚀（与 `cdLayerDensity` 同式），
        // 否则这一档会继续画旧的二值密度，标定时会"照着错的分布找门槛"。
        float probeDensity = clamp(
            (probeWeather - probeFactor) / max(CD_LOW_FILTER, 1e-4), 0.0, 1.0);
        float probeErosion = clamp(1.0 - probeShape, 0.0, 1.0) * CD_LOW_SHAPE;
        probeDensity *= 1.0 - probeErosion;
        colorOut = vec3(clamp(probeDensity, 0.0, 1.0));
        return;
    }
    float dy = dir.z;
    // 地平线以下没有云，但**必须输出天空色**：地形缺块时看到的是雾色，不是黑洞
    // （`cloudDome` 在这里返回 0 是因为它只负责"加多少光"；本入口要负责整片天）。
    if (dy < -0.02)
    {
        colorOut = sky;
        return;
    }

    float curvatureA = invTwoA * max(1.0 - dy * dy, 0.0);
    float gain = max(densityGain, 0.0);
    float phase = cdDualLobePhase(dot(dir, sunDirLocal)) * CD_SUN_GAIN;

    vec3 scatter = vec3(0.0);
    float transmittance = 1.0;
    float viewOpticalDepth = 0.0;

    cdMarchLayer(
        CD_LOW_BOTTOM_M,
        CD_LOW_THICKNESS_M,
        CD_LOW_DENSITY,
        CD_LOW_SHAPE,
        CD_LOW_DETAIL,
        CD_LOW_FILTER,
        CD_LOW_COVERAGE_SCALE,
        CD_LOW_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);
    // `debug 9` 用：低云单独走完之后的透射率（1 − 它 = 低云不透明度）。
    float transmittanceAfterLow = transmittance;
    cdMarchLayer(
        CD_MID_BOTTOM_M,
        CD_MID_THICKNESS_M,
        CD_MID_DENSITY,
        CD_MID_SHAPE,
        CD_MID_DETAIL,
        CD_MID_FILTER,
        CD_MID_COVERAGE_SCALE,
        CD_MID_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);
    // `debug 10` 用：中云单独贡献的不透明度 = 1 − transmittanceAfterMid / transmittanceAfterLow。
    float transmittanceAfterMid = transmittance;
    // 高层云 4 步（T4）
    cdMarchLayer(
        CD_MID_HIGH_BOTTOM_M,
        CD_MID_HIGH_THICKNESS_M,
        CD_MID_HIGH_DENSITY,
        CD_MID_HIGH_SHAPE,
        CD_MID_HIGH_DETAIL,
        CD_MID_HIGH_FILTER,
        CD_MID_HIGH_COVERAGE_SCALE,
        CD_MID_HIGH_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);
    // `debug 11` 用：高层云单独走完之后的透射率（T4 起 11 号档归它）。
    float transmittanceAfterMidHigh = transmittance;
    cdMarchLayer(
        CD_HIGH_BOTTOM_M,
        CD_HIGH_THICKNESS_M,
        CD_HIGH_DENSITY,
        CD_HIGH_SHAPE,
        CD_HIGH_DETAIL,
        CD_HIGH_FILTER,
        CD_HIGH_COVERAGE_SCALE,
        CD_HIGH_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);
    // `debug 12` 用：高云单独走完之后的透射率。
    float transmittanceAfterHigh = transmittance;

    // 卷云 3 步（T4）
    cdMarchLayer(
        CD_HIGH_TOP_BOTTOM_M,
        CD_HIGH_TOP_THICKNESS_M,
        CD_HIGH_TOP_DENSITY,
        CD_HIGH_TOP_SHAPE,
        CD_HIGH_TOP_DETAIL,
        CD_HIGH_TOP_FILTER,
        CD_HIGH_TOP_COVERAGE_SCALE,
        CD_HIGH_TOP_STEPS,
        eyeAltitudeM,
        dy,
        curvatureA,
        invTwoA,
        dir,
        sunDirLocal,
        noiseOrigin,
        coverage,
        timeSec,
        gain,
        sunLight,
        ambientLight,
        phase,
        scatter,
        transmittance,
        viewOpticalDepth);

    if (debugMode > 1.5 && debugMode < 2.5)
    {
        float dyProbe = max(dy, 0.02);
        float probeAltitude = CD_LOW_BOTTOM_M + 0.4 * CD_LOW_THICKNESS_M;
        float probeDistance = (probeAltitude - eyeAltitudeM) / dyProbe;
        vec3 noisePos = noiseOrigin + dir * max(probeDistance, 10.0);
        float base =
            cdLayerDensity(
                probeAltitude,
                CD_LOW_BOTTOM_M,
                CD_LOW_THICKNESS_M,
                1.0,
                CD_LOW_SHAPE,
                CD_LOW_DETAIL,
                CD_LOW_FILTER,
                noisePos,
                coverage * CD_LOW_COVERAGE_SCALE,
                timeSec,
                true);
        base = clamp(base / CD_LOW_DENSITY, 0.0, 1.0);
        colorOut = vec3(base, base, base);
        return;
    }
    if (debugMode > 2.5 && debugMode < 3.5)
    {
        float value = clamp(1.0 - transmittance, 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }
    if (debugMode > 3.5 && debugMode < 4.5)
    {
        float value = clamp(phase / (CD_SUN_GAIN * 4.0), 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }
    // 分层诊断档（2026-11-28 第五次贴地标定；T4 从三档扩到五档）：天空被打白时先分清"哪一层的账"。
    // 9 = 低云不透明度（1 − 低云单独走完的透射率）；
    // 10 = **中云单独**贡献的不透明度（1 − T_低中 / T_低）；
    // 11 = **高层云单独**贡献的不透明度（1 − T_低中高 / T_低中）；
    // 12 = **高云单独**贡献的不透明度（1 − T_四层 / T_低中高）；
    // 13 = **卷云单独**贡献的不透明度（1 − T_全 / T_四层）。
    //
    // 为什么必须分档：`1 − T` 是全部层合成值，一片白只能说明"有东西挡光"，
    // 分不出是低云太厚还是中云在 5 m 眼高处本来就盖住整片天。五档都是灰度、不含天空与太阳，
    // 判据是"哪一档出现大于 0.5 的成片区域"。
    if (debugMode > 8.5 && debugMode < 9.5)
    {
        float value = clamp(1.0 - transmittanceAfterLow, 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }
    if (debugMode > 9.5 && debugMode < 10.5)
    {
        float lowSurvival = max(transmittanceAfterLow, 1e-4);
        float value = clamp(1.0 - transmittanceAfterMid / lowSurvival, 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }
    if (debugMode > 10.5 && debugMode < 11.5)
    {
        float midSurvival = max(transmittanceAfterMid, 1e-4);
        float value = clamp(1.0 - transmittanceAfterMidHigh / midSurvival, 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }
    if (debugMode > 11.5 && debugMode < 12.5)
    {
        float midHighSurvival = max(transmittanceAfterMidHigh, 1e-4);
        float value = clamp(1.0 - transmittanceAfterHigh / midHighSurvival, 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }
    if (debugMode > 12.5 && debugMode < 13.5)
    {
        float highSurvival = max(transmittanceAfterHigh, 1e-4);
        float value = clamp(1.0 - transmittance / highSurvival, 0.0, 1.0);
        colorOut = vec3(value, value, value);
        return;
    }

    // 合成：**alpha 合成**（2026-11-28 第三次贴地实测后从 `sky·T + scatter` 改过来）。
    //
    // 为什么不是加法：地平线附近的天空项 `sky·T` 本身就有 0.3–0.5（T 是被云削过的），
    // 再叠上一个 0.66 的散射项，合成值必然 > 1 ⇒ 整条云带夹成 255、逐像素几乎一样平
    // （实测 88.6% 的云像素 ≥ 250、亮度标准差 6.5）。加法形式在物理上是辐射亮度叠加，
    // 但显示范围只有 1.0，"亮天空 + 亮云"一定溢出。
    //
    // alpha 合成保住两件事：云核 = 云自己的颜色（不叠天空）、云边 = 天空与云按不透明度混合，
    // 于是"云比天空亮一档但不更亮到夹平"，云顶 / 云底的密度差还能透出来。
    // `scatter` 是**预乘**的（每次步进乘过当前透射率），除以 `cloudAlpha = 1 − T` 得到颜色。
    float cloudAlpha = clamp(1.0 - transmittance, 0.0, 1.0);
    vec3 cloudRadiance = cloudAlpha > 1e-4 ? scatter / cloudAlpha : vec3(0.0);
    // 高光肩部（见 [cdHighlightShoulder]）：不再是 `min(cloudRadiance, CD_MAX_SCATTER)`。
    // 硬夹会把云核与近太阳薄边一起压在同一个值上，云团内部没有层次、也没有色相梯度；
    // 肩部让 >0.55 的部分按指数逼近 0.93，梯度"压缩但不消失"。
    cloudRadiance = cdHighlightShoulder(cloudRadiance);
    // 空气透视（C3 的等效实现）：按视线到云带中面的距离把云色向天空色混合。
    // 没有这一项时，0–3° 仰角带里的云是一条与天空硬切开的亮带 —— 远云被读成"贴在天上的
    // 布"，而不是"被几十公里空气洗过的云"。距离由 `dy` 真实算出：小仰角 ⇒ 远 ⇒ 洗得多。
    float cloudMidAltitudeM = CD_LOW_BOTTOM_M + 0.5 * CD_LOW_THICKNESS_M;
    float cloudDistanceM =
        clamp((cloudMidAltitudeM - eyeAltitudeM) / max(dy, 0.02), 200.0, CD_MAX_DISTANCE_M);
    float airWash = clamp(1.0 - exp(-cloudDistanceM / CD_AERIAL_WASH_M), 0.0, CD_AERIAL_WASH_MAX);
    vec3 washedRadiance = mix(cloudRadiance, sky, airWash);
    colorOut = clamp(mix(sky, washedRadiance, cloudAlpha), 0.0, 1.0);
}
