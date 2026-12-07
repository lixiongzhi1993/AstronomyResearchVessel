package com.spacetraveler.surface.adapter

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.surface.CloudDeck
import com.spacetraveler.surface.CloudDomeShading
import com.spacetraveler.surface.CloudField
import com.spacetraveler.surface.SurfaceFrame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 地面天空的**云团粒子层**（"穹顶 + 粒子"混合方案的粒子那一半）。
 *
 * ## 它补的是什么
 *
 * [cloudDomeMeshModel] 是一整张球面网格，不透明度只写在顶点上 ⇒ 三角形之间线性插值，
 * 云的边是直线段，角分辨率 `约 2.8° × 1.9°`，一片云看上去就是若干"方块"（BUG-0167 §13）。
 * 本文件生成一到两千片**朝向观察者的软边椭圆**，用"中心不透明、边缘归零"的
 * 顶点 alpha 补掉底云的折线边。
 *
 * ## 软边为什么不用贴图（2026-11-22 模拟器实测后改）
 *
 * 第一版是"四边形 + `CloudPuffSprite` 图集 alpha"。实测结论是**贴图这条路在本引擎不通**：
 * 同一批四边形、同一位置、同一旋转，
 *
 * | 材质 | A/B 逐像素差（`sky puffs on` vs `off`） |
 * | --- | --- |
 * | 不绑贴图（顶点色 + `TRANSPARENT`） | 均值 **15.94**，14.9% 像素差 > 8 |
 * | 绑 2×2 软边图集（`TRANSPARENT`） | 均值 **0.17** |
 * | 绑四格实色图集（`TRANSPARENT`） | 均值 **0.08** |
 * | 绑**已验证可用**的星点晕圈贴图（`TRANSPARENT`） | 均值 **0.09** |
 * | 同上但改 `ADD` | 均值 **0.00** |
 * | 同上但改 `OPAQUE` | 只有 4 597 个像素变化（0.1%），不是"整批四边形" |
 *
 * 也就是说：**只要给这个材质绑了 `setBaseColorTexture`，实体就整批不画**，与混合模式、
 * 图集内容、贴图来源（自建 / 星点晕圈）都无关；不绑图时同一批四边形满屏可见。
 * 所以软边改成**几何做**：每片云团是一个 12 边、四圈的扇形椭圆盘，alpha 从中心
 * 按 [RING_ALPHA_SHARES] 降到边缘 0。代价是每片 49 个顶点（原来 4 个），
 * 换来的是"没有任何贴图依赖、必定画得出来"。
 *
 * **为什么是 12 边四圈（2026-11-22 / 2026-11-28 两轮人眼复核）**：第一版 7 边两圈，
 * alpha 等值线是 7 边形，3° 角径（约 70 px）的大云团上能看见"六 / 七边形直边"。
 * 12 边的内接多边形与外接圆在一个 70 px 的盘上偏差 < 1 px；圈数则决定径向 alpha
 * 能被几段折线逼近 —— 三圈时中圈（0.72 半径）到边缘只有一段 0.68 → 0 的直坡，
 * 那片坡在屏幕上读成"实心白盘 + 一圈羽化"，而不是云团的薄边。
 * 四圈把坡拆成三段（0.74 / 0.40 / 0），边缘多出一段**低 alpha 的宽边**。
 *
 * ## 2026-11-28：边缘半透明（P3）
 *
 * 用户反馈"云全部是不透明白色"。原因不在径向 ramp，而在三件事：
 *
 * 1. 盘心 `opacity^0.75 × 1.60` 常被钳到 1.0 ⇒ 每片云心都是一块**纯不透明**白；
 * 2. 每片的 49 个顶点里只有半径不同，**同一圈上的 12 个顶点 alpha 完全一样** ⇒
 *    轮廓是一个规整椭圆，内部没有浓淡；
 * 3. 整片天空的云都是"一个亮度的圆盘"叠出来的，没有薄处。
 *
 * 所以本轮做两件事（都不改几何预算的阶，顶点只从 37 涨到 49）：
 *
 * | 做法 | 常量 | 作用 |
 * | --- | --- | --- |
 * | 逐顶点**细节密度**：在穹顶壳上按米数采一层 2 倍频值噪声，乘到 alpha 上 | [PUFF_DETAIL_CELL_M] / [PUFF_DETAIL_MIN] / [PUFF_DETAIL_MAX] | 同一片云出现薄处与厚处，边缘被"啃"出缺口，轮廓不再是椭圆 |
 * | 单顶点 alpha 上限 | [PUFF_ALPHA_MAX] | 盘心不再 100% 不透明，最厚的云也透一点天光 |
 *
 * **为什么细节噪声用固定米数、不用 `CloudField.volumeDensity`**：云场最细频带在
 * 天球上是 0.067°（[CloudField.BAND_SCALES] 的 850 那一档按方向空间换算），比一片
 * 云团（1°–11°）细两个量级；逐顶点采它得到的是一圈互不相关的随机数 —— 看起来是
 * 抖动噪点，不是"云有薄有厚"。细节噪声因此在**壳上的米数**里采，格距
 * [PUFF_DETAIL_CELL_M]，同一片云、相邻的几片塔、以及旁边的云团共用同一个连续场，
 * 叠在一起才有"整片云是同一个物体"的读数。
 *
 * **逆光银边没有做，原因**：这一层是**烘死**的顶点色，亮度只来自
 * [CloudDomeShading] 的标量自阴影（太阳按天顶处理，不带方位角），建一次就复用、
 * 不随太阳移动重建。要做方向性银边必须知道太阳方位，那会让网格缓存键跟着太阳走
 * （每次太阳移动重建 1200 片 / 58.8k 顶点）。所以银边留给有 `psSunDir` 的 T2 GPU 路径
 * （见 `.cursor/rules/gpu-dual-path.mdc`），本层只做**无方向**的薄边透光。
 *
 * ## 为什么还要"幂律尺寸 + 竖塔 + 上下明暗"（2026-11-22 第二轮人眼复核）
 *
 * 12 边之后直边没有了，但画面暴露出第二个问题：**所有云片一样大、一样圆、一样亮**，
 * 几十片叠起来是一片"均匀气泡毯"，看不出体积。真实积云是三件事共同撑起来的：
 *
 * | 观感 | 做法 | 常量 |
 * | --- | --- | --- |
 * | 有大块、有多小的碎云 | 半角按 `u^1.70` 抽样：中位数只到量程的 32% | [PUFF_SIZE_POWER] |
 * | 云是"长上去"的柱体，不是平铺的饼 | 厚云方向沿当地竖直方向叠 2–3 片，每上一片缩小、变淡、变亮 | [TOWER_RISE_SHARE] / [TOWER_SHRINK_PER_STEP] |
 * | 云团自己是个球，不是一张圆纸 | 片内顶点亮度按"在该片竖直方向上的位置"加减 | [PUFF_SHADE_GRADIENT] |
 *
 * 三条都不增加顶点预算（每片仍是 [VERTICES_PER_PUFF] 个顶点、[INDICES_PER_PUFF] 个索引），
 * 塔只是把原来"随机抖一片兄弟"换成"往竖直方向长一片"。
 *
 * ## 为什么粒子要放"穹顶壳内"，而不是真实的 2–13 km
 *
 * 本项目的地面天空是**房间尺度的天球**（天球半径 40 km 档、云穹顶 `0.97 × 天球半径`）。云层真实
 * 高度（2–13 km）只用来**采样密度与亮度**（[CloudDomeShading] 的体积步进），不参与顶点位置 ——
 * 一旦把顶点放到真实的公里级，云会插在远处地形块中间，违反"天空是远处背景"的分层约定。
 * 所以粒子分三层壳（`0.960 / 0.978 / 0.996 × 穹顶半径`）：远近视差来自"层与层"，
 * 不来自真实公里数（见 `PortholeSpec` 的距离压缩说明）。
 *
 * ## 每片云团烘什么（建网格时一次算完）
 *
 * 与穹顶走**同一个** [CloudDomeShading.sample]：
 * - alpha = 该方向的不透明度 `opacity^0.75 × PUFF_ALPHA_SHARE`（再乘径向衰减
 *   [RING_ALPHA_SHARES]、逐顶点细节密度 [puffDetailMask]，并夹在 [PUFF_ALPHA_MAX] 以下）
 * - RGB   = 自阴影相对亮度（云顶亮、云底暗）
 *
 * 两者都只依赖天体种子与落点，不随太阳移动 ⇒ 建一次就复用（与云穹顶同样的缓存键）。
 *
 * @param radiusM 云穹顶半径（米）：粒子的壳半径按它取比例
 * @param seed 天体种子（与云穹顶同一个，保证粒子落在同一片云上）
 * @param coverage 云量（与 T2 着色器同一个值）
 * @param enu 落点当地 ENU 基：把穹顶方向换到云场的天体坐标系
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型（无 UV：不绑贴图）
 */
fun cloudPuffMeshModel(
    radiusM: Float,
    seed: Long,
    coverage: Double,
    enu: SurfaceFrame? = null,
    deck: CloudDeck = CloudDeck.EARTH,
): MeshModel {
    require(radiusM > 0f) { "云团半径必须 > 0，收到 $radiusM" }
    val sampler = CloudField.Sampler(seed, deck)
    val scratch = CloudDomeShading.Scratch()
    val frame = enu ?: fallbackFrame()
    val random = PuffRandom(seed xor PUFF_SEED_SALT)
    // 云团表面的薄厚场：与方向流、穹顶底图分开的第三条随机流（见 PUFF_DETAIL_CELL_M）
    val detailNoise = ValueNoise3(seed xor PUFF_DETAIL_SEED_SALT)

    val vertexBudget = MAX_PUFF_COUNT * VERTICES_PER_PUFF
    val positions = ArrayList<Vector3>(vertexBudget)
    val normals = ArrayList<Vector3>(vertexBudget)
    val colors = ArrayList<Color4>(vertexBudget)
    val indices = ArrayList<Int>(MAX_PUFF_COUNT * INDICES_PER_PUFF)

    var accepted = 0
    var candidate = 0
    // 上限按"候选次数"卡，不按"接受的片数"卡：云量低时天空本来就没有云，
    // 死循环式重抽会让低云量天体白烧几秒算力
    while (accepted < MAX_PUFF_COUNT && candidate < CANDIDATE_COUNT) {
        candidate++
        val azimuth = TWO_PI * random.nextDouble()
        // 仰角偏向地平附近：u^2.4 让一半的候选落在 3.6°–17°，
        // 仰角越高越稀（高云 / 卷云带），但不封顶到 42° —— 封顶会让天顶空出一大片，
        // 看起来"云层很低"（2026-11-27 用户反馈）。
        val elevation = MIN_ELEVATION_RAD +
            (MAX_ELEVATION_RAD - MIN_ELEVATION_RAD) * random.nextDouble().pow(2.4)
        val hasCloud =
            CloudDomeShading.sample(
                sampler = sampler,
                frame = frame,
                elevationRad = elevation,
                azimuthRad = azimuth,
                coverage = coverage,
                scratch = scratch,
                // 粒子是「近 / 中云带」：门槛仍是 8°→22°，不参与远云带的封顶
                // （远云带没有粒子，由穹顶底图单独承担）。见 CloudDomeShading.ElevationBand。
                band = CloudDomeShading.ElevationBand.NEAR_BAND,
            )
        if (!hasCloud) continue
        val opacity = scratch.opacity
        if (opacity < MIN_PUFF_OPACITY) continue
        val brightness = scratchedBrightness(scratch, random)
        // 半角在"母片"这一层抽一次，塔上的每一节按 fixed 比例缩小 ——
        // 若每节各自重抽，塔会变成几个大小无关的圆胡乱叠在一起（看起来反而更碎）
        val baseHalfAngleRad = drawHalfAngleRad(random)
        // 密的地方长成竖塔：云团的"厚"不靠单片更亮，而靠几节叠上去 ——
        // 只有单片时轮廓是一个圆规画的椭圆；沿竖直叠起来才有"底宽顶窄"的积云轮廓，
        // 而且不同节的壳半径不同，抬头 / 转头时会有微小视差。
        val members =
            if (opacity >= TOWER_OPACITY_GATE) {
                if (random.nextDouble() < TOWER_THREE_SHARE) 3 else 2
            } else {
                1
            }
        for (member in 0 until members) {
            if (accepted >= MAX_PUFF_COUNT) break
            val memberHalfAngleRad = baseHalfAngleRad * (1.0 - TOWER_SHRINK_PER_STEP * member)
            val memberElevationRad = elevation + TOWER_RISE_SHARE * baseHalfAngleRad * member
            // 塔顶顶到云带上界就不再往上长（不再抬升，保住预算的确定性）
            if (memberElevationRad > MAX_ELEVATION_RAD) break
            accepted++
            // 每一节横向再抖一点：严格同一条竖线上的三片看得出是"串"，不像一团
            val jitterRad = memberHalfAngleRad * TOWER_AZIMUTH_JITTER_SHARE
            val memberAzimuthRad = azimuth + (random.nextDouble() * 2.0 - 1.0) * jitterRad
            emitPuff(
                positions = positions,
                normals = normals,
                colors = colors,
                indices = indices,
                radiusM = radiusM,
                shellIndex = accepted % PUFF_SHELL_SHARES.size,
                elevationRad = memberElevationRad,
                azimuthRad = memberAzimuthRad,
                halfAngleRad = memberHalfAngleRad,
                opacity = opacity,
                brightness = brightness,
                brightnessOffset = TOWER_TOP_BRIGHTEN * member,
                alphaScale = 1.0 - TOWER_ALPHA_FADE * member,
                detailNoise = detailNoise,
                random = random,
            )
        }
    }
    // 一片都没生成时不抛异常：本函数跑在后台烘焙线程里，抛出去没人接（会带走进程）。
    // 调用方按 `positions.isEmpty()` 把粒子层藏起来即可。
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/**
 * 一片云团的亮度：把自阴影相对亮度绕 [PUFF_CONTRAST_PIVOT] **拉开对比度**，再乘一片一档的抖动。
 *
 * 为什么不是"整体调亮"（2026-11-22 第三轮实测后改）：原来的写法是乘一个放大倍数
 * （`brightness × 1.25`），而自阴影输出本身只落在 0.66–0.93（p10–p90，实测评）——
 * 乘 1.25 之后几乎全被钳到 1.0，**明暗差被钳位吃掉**，画面读成"一层均匀的灰白"（用户原话"云太淡"）。
 * 绕枢轴拉伸能同时做到两件事：受光的云顶推到 1.0（贴着云白），背光的云底压到 0.57
 * （比该仰角天空的 0.62 略暗）⇒ 云自身出现"上亮下暗"的立体差，而不是整体提亮一层。
 *
 * @param scratch 上一次 [CloudDomeShading.sample] 的结果（只读 `brightness`）
 * @param random 本片云团的随机流（只读，用于逐片抖动）
 * @return 0–1 的相对亮度
 */
private fun scratchedBrightness(scratch: CloudDomeShading.Scratch, random: PuffRandom): Float {
    val stretched =
        PUFF_CONTRAST_WHITE_BASE +
            (scratch.brightness - PUFF_CONTRAST_WHITE_AT) * PUFF_CONTRAST_GAIN
    val jitter = PUFF_BRIGHTNESS_JITTER_MIN + PUFF_BRIGHTNESS_JITTER_RANGE * random.nextFloat()
    return (stretched * jitter).coerceIn(0.0, 1.0).toFloat()
}

/**
 * 抽一片云团的半角（弧度）：**幂律**分布，不是均匀分布。
 *
 * 均匀抽样时每片角径都落在 `[MIN_HALF_ANGLE_RAD, MAX_HALF_ANGLE_RAD]` 的中段，
 * 一片天空全是同样大小的圆 —— 这正是"均匀气泡毯"的来源。
 * `u^[PUFF_SIZE_POWER]` 把中位数压到量程的 27% 左右（约 2.2°），只留约 8% 的片在
 * 4° 以上，于是画面里有"大块的云主体 + 一群碎云"，层次就出来了。
 *
 * @param random 本帧的确定性随机流
 * @return 半角（弧度），范围 `[MIN_HALF_ANGLE_RAD, MAX_HALF_ANGLE_RAD]`
 */
private fun drawHalfAngleRad(random: PuffRandom): Double =
    MIN_HALF_ANGLE_RAD +
        (MAX_HALF_ANGLE_RAD - MIN_HALF_ANGLE_RAD) * random.nextDouble().pow(PUFF_SIZE_POWER)

/**
 * 生成一片朝向观察者的软边扇形椭圆盘，追加到调用方的顶点 / 索引缓冲。
 *
 * 顶点布局（每片 [VERTICES_PER_PUFF] 个）：
 * `[0]` 盘心 → `[1 .. 12]` 第 1 圈（0.32 半径）→ `[13 .. 24]` 第 2 圈（0.58）
 * → `[25 .. 36]` 第 3 圈（0.80）→ `[37 .. 48]` 外圈（1.0 半径，alpha 归零）。
 * 索引布局见 [appendFanIndices]。
 *
 * @param halfAngleRad 本片半角（弧度）：由 [drawHalfAngleRad] 抽、塔身按节缩小
 * @param brightnessOffset 相对亮度增量（塔顶逐节 +[TOWER_TOP_BRIGHTEN]）
 * @param alphaScale 相对 alpha 份额（塔顶逐节 −[TOWER_ALPHA_FADE]）
 * @param detailNoise 云团表面的细节密度场（与穹顶壳的米数坐标系同一套）
 */

private fun emitPuff(
    positions: ArrayList<Vector3>,
    normals: ArrayList<Vector3>,
    colors: ArrayList<Color4>,
    indices: ArrayList<Int>,
    radiusM: Float,
    shellIndex: Int,
    elevationRad: Double,
    azimuthRad: Double,
    halfAngleRad: Double,
    opacity: Double,
    brightness: Float,
    brightnessOffset: Float = 0f,
    alphaScale: Double = 1.0,
    detailNoise: ValueNoise3,
    random: PuffRandom,
) {
    val cosElevation = cos(elevationRad)
    val eastX = cosElevation * sin(azimuthRad)
    val northY = cosElevation * cos(azimuthRad)
    val upZ = sin(elevationRad)
    val shellRadius = radiusM * PUFF_SHELL_SHARES[shellIndex]
    val centerX = (eastX * shellRadius).toFloat()
    val centerY = (northY * shellRadius).toFloat()
    val centerZ = (upZ * shellRadius).toFloat()
    // 角径随仰角略收：仰角越高 ⇒ 同一块云离眼越远、张角越小
    val elevationShare = ((elevationRad - MIN_ELEVATION_RAD) /
        (MAX_ELEVATION_RAD - MIN_ELEVATION_RAD)).coerceIn(0.0, 1.0)
    val sizedHalfAngleRad = halfAngleRad * (1.0 - 0.45 * elevationShare)
    val halfSize = tan(sizedHalfAngleRad).toFloat() * shellRadius
    // 横向拉长一点（0.72–1.0）：正圆一眼能看出是贴片，椭圆更像被风拉过的云团
    val aspect = 0.72f + 0.28f * random.nextFloat()
    // 切向基：世界"上"取本系的 +Z（穹顶局部系的 up 分量）
    val tangent = normalizedOrFallback(centerY.toDouble(), -centerX.toDouble(), 0.0)
    val bitangent = crossProduct(centerX, centerY, centerZ, tangent)
    // 临时极端取证（BUG-0167 §18）：开关打开时把每片放大 3 倍、alpha 拉满、颜色改纯红。
    // 目的只有一条 —— 一次判定"云团到底有没有被画出来"：若画面出现大片红，说明通道通、
    // 问题是 alpha/尺寸太小；若仍无红，问题在遮挡、剔除或深度，不在调参。
    // 取证完必须把开关置回 false，禁止随产品提交。
    val sizeScale = if (PUFF_EXTREME_DEBUG) 3f else 1f
    val halfWidth = halfSize * sizeScale
    val halfHeight = halfSize * aspect * sizeScale
    val alpha =
        if (PUFF_EXTREME_DEBUG) {
            1f
        } else {
            (opacity.pow(0.75) * PUFF_ALPHA_SHARE * alphaScale *
                (PUFF_ALPHA_JITTER_MIN + PUFF_ALPHA_JITTER_RANGE * random.nextFloat().toDouble()))
                .toFloat()
                .coerceAtMost(PUFF_ALPHA_MAX)
        }
    // 面朝观察者：法线指回原点（与星点四边形同约定，剔除会被关掉）。
    // 中心到原点的长度就是壳半径，直接用除法归一化，不再建临时向量
    val inverseShellRadius = 1f / shellRadius
    val normal =
        Vector3(-centerX * inverseShellRadius, -centerY * inverseShellRadius, -centerZ * inverseShellRadius)
    // 相位：让每片椭圆绕自己的轴转一个随机角度，避免整片天空的椭圆长轴同向
    val phaseRad = random.nextFloat() * (TWO_PI_F * 2f / PUFF_SEGMENTS)
    val puffBrightness = (brightness + brightnessOffset).coerceIn(0f, 1f)
    // 片内"上"的方向：副切向与本系 +Z 同侧才算上，反过来的话参数化角度是朝下的
    // （仰角 0° 时 `center × tangent` 恰好是 −Z，所以这里必须判号）
    val upwardSign = if (bitangent.third >= 0f) 1f else -1f
    // 细节场的格距：按穹顶半径取份额（不是按本片半角），全天空共用一个连续场
    val detailCellM = radiusM * PUFF_DETAIL_CELL_SHARE

    val baseIndex = positions.size
    // 盘心：alpha 最高；法线朝原点
    positions += Vector3(centerX, centerY, centerZ)
    normals += normal
    colors +=
        if (PUFF_EXTREME_DEBUG) {
            Color4(1f, 0f, 0f, alpha)
        } else {
            val centerAlpha =
                (alpha * puffDetailMask(detailNoise, detailCellM, centerX, centerY, centerZ))
                    .coerceIn(0f, PUFF_ALPHA_MAX)
            Color4(puffBrightness, puffBrightness, puffBrightness, centerAlpha)
        }
    val stepRad = TWO_PI_F / PUFF_SEGMENTS
    for (ring in 0 until RING_SHARES.size) {
        val radialShare = RING_SHARES[ring]
        val ringAlpha = alpha * RING_ALPHA_SHARES[ring]
        // 边缘环亮度略降：云团边缘比中心薄，隔着更多空气
        val ringBrightness = puffBrightness * (1f - 0.12f * radialShare)
        for (segment in 0 until PUFF_SEGMENTS) {
            val angle = phaseRad + stepRad * segment
            val cosAngle = cos(angle)
            val sinAngle = sin(angle)
            // 椭圆：切向按 halfWidth、副切向按 halfHeight
            val offsetWidth = cosAngle * radialShare * halfWidth
            val offsetHeight = sinAngle * radialShare * halfHeight
            val rawX = centerX + tangent.first * offsetWidth + bitangent.first * offsetHeight
            val rawY = centerY + tangent.second * offsetWidth + bitangent.second * offsetHeight
            val rawZ = centerZ + tangent.third * offsetWidth + bitangent.third * offsetHeight
            // 投影回壳球面：角径 ≤ 11° 的大片若留在切平面里，远端顶点半径会到 1.02 R，
            // 伸出天球被裁掉（单测 `所有顶点必须落在云穹顶内侧的比例壳上` 会失败）。
            // 球面投影后椭圆略微穹顶化，视觉上更贴天空，也让"片在壳上"这条不变式重新成立。
            val rawInverseLength = shellRadius / sqrt(rawX * rawX + rawY * rawY + rawZ * rawZ)
            val vertexX = rawX * rawInverseLength
            val vertexY = rawY * rawInverseLength
            val vertexZ = rawZ * rawInverseLength
            positions += Vector3(vertexX, vertexY, vertexZ)
            normals += normal
            // 片内上下明暗：这一点的"上"分量就是参数化纬度（−1 下缘、+1 上缘）。
            // 没有它，每片都是一个亮度均匀的圆纸片，几十片叠起来是一床被子；
            // 有了它，同一片云的上缘亮、下缘灰，眼睛才会把圆片读成"朝上的球面"
            val verticalShare = sinAngle * radialShare * upwardSign
            val shade = 1f + PUFF_SHADE_GRADIENT * verticalShare
            val vertexBrightness = (ringBrightness * shade).coerceIn(0f, 1f)
            // 逐顶点细节密度：同一圈上的 12 个顶点不再同值 ⇒ 边缘被啃出缺口、内部有薄厚。
            // 外圈（份额 0）必须保持恰好 0，否则"看不到云团边界"这条不变式会掉。
            val vertexAlpha =
                if (ringAlpha <= 0f) {
                    0f
                } else {
                    (ringAlpha * puffDetailMask(detailNoise, detailCellM, vertexX, vertexY, vertexZ))
                        .coerceIn(0f, PUFF_ALPHA_MAX)
                }
            colors += Color4(vertexBrightness, vertexBrightness, vertexBrightness, vertexAlpha)
        }
    }
    if (!PUFF_EXTREME_DEBUG) {
        enforceRadialFalloff(colors, baseIndex)
    }
    appendFanIndices(indices, baseIndex)
}

/**
 * 把刚写完的一片云团夹成**径向单调不增**，并把盘心提到本片最厚。
 *
 * 细节密度是逐顶点的，若不夹一次，外圈某个顶点可能比内圈更实 —— 屏幕上会看到
 * "云团外沿比中心厚"的环，正好是软边要消掉的那种形态。夹完之后，每一条半径上都是
 * "内实外薄"，而 12 个方向之间仍各厚各薄（这才是边缘被啃出缺口的样子）。
 *
 * 盘心先抬到第 1 圈的最大值再往下夹：盘心是云团的核，必须是最厚的一点；
 * 直接夹会把一段噪声的偶然低值压成"空心云"。
 *
 * @param colors 顶点色列表（本片刚追加的那一段会被原地改写）
 * @param baseIndex 本片盘心的下标
 */
private fun enforceRadialFalloff(colors: ArrayList<Color4>, baseIndex: Int) {
    // 1) 盘心 = max(盘心自己, 第 1 圈的最大 alpha)
    var coreAlpha = colors[baseIndex].alpha
    for (segment in 0 until PUFF_SEGMENTS) {
        val firstRingAlpha = colors[baseIndex + 1 + segment].alpha
        if (firstRingAlpha > coreAlpha) coreAlpha = firstRingAlpha
    }
    val coreColor = colors[baseIndex]
    if (coreAlpha != coreColor.alpha) {
        colors[baseIndex] = Color4(coreColor.red, coreColor.green, coreColor.blue, coreAlpha)
    }
    // 2) 每个分段沿半径夹成不增
    for (segment in 0 until PUFF_SEGMENTS) {
        var runningAlpha = coreAlpha
        for (ring in 0 until RING_SHARES.size) {
            val index = baseIndex + 1 + ring * PUFF_SEGMENTS + segment
            val color = colors[index]
            val clampedAlpha = if (color.alpha < runningAlpha) color.alpha else runningAlpha
            if (clampedAlpha != color.alpha) {
                colors[index] = Color4(color.red, color.green, color.blue, clampedAlpha)
            }
            runningAlpha = clampedAlpha
        }
    }
}

/**
 * 云团表面的**细节密度**：壳上位置（米）采一层两倍频值噪声，映射成 alpha 的乘数。
 *
 * 为什么用"壳上的米数"而不是 [CloudField] 的方向空间：云场最细频带在天球上约 0.067°，
 * 比一片云团（1°–11°）细两个量级，逐顶点采它只会得到一圈互不相关的随机数（读成噪点）。
 * 固定 [PUFF_DETAIL_CELL_M] 的格距让同一片云、相邻的塔节与旁边那片云共用一个连续场，
 * 叠起来才是"一整片云有薄有厚"，而不是一千张各自花掉的圆片。
 *
 * @param detailNoise 与模型同一个种子的细节场
 * @param cellM 细节场的格距（米）：由穹顶半径乘 [PUFF_DETAIL_CELL_SHARE] 得到，
 *   同一帧内所有云团共用，细节场才连续
 * @param x 顶点在壳上的位置 X（米，天体/ENU 局部的穹顶系）
 * @param y 顶点在壳上的位置 Y（米）
 * @param z 顶点在壳上的位置 Z（米）
 * @return alpha 乘数，`[PUFF_DETAIL_MIN, PUFF_DETAIL_MAX]`，均值约 1.0（不改总体墨量）
 */
private fun puffDetailMask(
    detailNoise: ValueNoise3,
    cellM: Double,
    x: Float,
    y: Float,
    z: Float,
): Float {
    val raw =
        detailNoise.fbm(
            x / cellM,
            y / cellM,
            z / cellM,
            octaves = PUFF_DETAIL_OCTAVES,
        )
    // smoothstep 把值噪声本来就集中的中段拉开：云团要么被掏薄、要么留实，
    // 而不是所有地方都"中间灰"（那样加完噪声看起来只是整体变淡）
    val shaped = smoothStepUnit(PUFF_DETAIL_LOW, PUFF_DETAIL_HIGH, raw)
    return (PUFF_DETAIL_MIN + (PUFF_DETAIL_MAX - PUFF_DETAIL_MIN) * shaped).toFloat()
}

/**
 * 单段平滑阶跃：`x ≤ edge0` 返 0，`x ≥ edge1` 返 1，中间用三次 Hermite。
 *
 * @param edge0 下沿（返回 0 的一侧）
 * @param edge1 上沿（返回 1 的一侧），必须大于 [edge0]
 * @param x 输入值
 * @return `[0, 1]`
 */
private fun smoothStepUnit(edge0: Double, edge1: Double, x: Double): Double {
    if (edge1 <= edge0) return if (x < edge0) 0.0 else 1.0
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

/**
 * 往索引表追加一片云团扇形的三角形。
 *
 * 顶点布局（由 [cloudPuffMeshModel] 决定，这里必须与之一致）：
 * `0` = 盘心，之后每 [PUFF_SEGMENTS] 个一组、按 [RING_SHARES] 的顺序排四圈
 * （最外圈 alpha 为 0，即软边）。
 *
 * 盘心与第一圈之间是三角形扇；相邻两圈之间每段用四边形拆两个三角形。
 *
 * @param indices 目标列表
 * @param baseIndex 本片云团第一个顶点的下标
 */
private fun appendFanIndices(indices: ArrayList<Int>, baseIndex: Int) {
    for (segment in 0 until PUFF_SEGMENTS) {
        val next = (segment + 1) % PUFF_SEGMENTS
        // 盘心 → 第一圈：三角形扇
        indices += baseIndex
        indices += baseIndex + 1 + segment
        indices += baseIndex + 1 + next
        // 相邻两圈之间：四边形拆两个三角形（顺时针，与扇同向）
        for (ring in 0 until RING_SHARES.size - 1) {
            val innerStart = baseIndex + 1 + ring * PUFF_SEGMENTS
            val outerStart = innerStart + PUFF_SEGMENTS
            indices += innerStart + segment
            indices += outerStart + segment
            indices += outerStart + next
            indices += innerStart + segment
            indices += outerStart + next
            indices += innerStart + next
        }
    }
}

/**
 * 云场方向退化时的兜底系（与 [cloudDomeMeshModel] 的单测兜底同一约定）：
 * 把穹顶自身的 ENU 当成体坐标。
 *
 * @return 单位基（east = +X、north = +Y、up = +Z）
 */
private fun fallbackFrame(): SurfaceFrame =
    SurfaceFrame(
        anchorDirection = com.spacetraveler.math.DoubleVec3(0.0, 0.0, 1.0),
        bodyRadiusM = 1.0,
    )

/**
 * 把 (x, y, z) 归一化；接近零向量时退到 +X（切向基不能是 NaN）。
 *
 * @return 单位向量（三元组，避免为一个临时切向去建 `Vector3`）
 */
private fun normalizedOrFallback(x: Double, y: Double, z: Double): Triple<Float, Float, Float> {
    val length = sqrt(x * x + y * y + z * z)
    if (length < 1e-9) return Triple(1f, 0f, 0f)
    return Triple((x / length).toFloat(), (y / length).toFloat(), (z / length).toFloat())
}

/**
 * 切向 × 法向 = 副切向（本系右手系）。
 *
 * @return 单位副切向
 */
private fun crossProduct(
    nx: Float,
    ny: Float,
    nz: Float,
    tangent: Triple<Float, Float, Float>,
): Triple<Float, Float, Float> {
    val tx = tangent.first
    val ty = tangent.second
    val tz = tangent.third
    val bx = ny * tz - nz * ty
    val by = nz * tx - nx * tz
    val bz = nx * ty - ny * tx
    return normalizedOrFallback(bx.toDouble(), by.toDouble(), bz.toDouble())
}

/**
 * 确定性伪随机（SplitMix64）：同一 `seed` 在任何平台给出同一串数。
 *
 * 不能用 `kotlin.random.Random` 的默认种子，也不能用 `Math.random()`：
 * 云团位置必须可复现，否则"同一颗天体每次落地云不一样"，也无法写单测。
 *
 * @param seed 起始状态
 */
private class PuffRandom(seed: Long) {
    private var state: Long = seed

    /** 下一个 64 位随机数（SplitMix64 输出函数）。 */
    fun nextLong(): Long {
        state += GOLDEN_GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_MULTIPLIER_ONE
        z = (z xor (z ushr 27)) * MIX_MULTIPLIER_TWO
        return z xor (z ushr 31)
    }

    /** [0, 1) 均匀分布。 */
    fun nextDouble(): Double = (nextLong() ushr 11).toDouble() * DOUBLE_UNIT

    /** [0, 1) 均匀分布（单精度，给顶点属性用）。 */
    fun nextFloat(): Float = ((nextLong() ushr 40).toDouble() * FLOAT_UNIT).toFloat()
}

private const val TWO_PI: Double = PI * 2.0

/** 2π 的单精度版（顶点角度用单精度，省一次转换）。 */
private const val TWO_PI_F: Float = (PI * 2.0).toFloat()

/**
 * 候选片数的上限（不是接受片数）。
 *
 * 一次候选 = 一次 [CloudDomeShading.sample]（30 次 `volumeDensity`），
 * 4000 次候选 ≈ 7 s（2026-11-22 实测 2400 次 = 4.35 s，后台线程）。
 * 云量 0.5 时约接受 700–1000 个候选方向，厚云方向再沿竖直方向长成 2–3 节的塔
 * （见 [TOWER_OPACITY_GATE]），总数触到 [MAX_PUFF_COUNT] 为止。
 */
private const val CANDIDATE_COUNT: Int = 4000

/**
 * 一帧最多画多少片云团。
 *
 * 每片 49 个顶点 / 84 个三角形（见 [VERTICES_PER_PUFF] / [INDICES_PER_PUFF]），
 * 1200 片 = 58.8k 顶点 / 100.8k 三角形。顶点数比三圈时（44.4k）多 33%，但这是**一次静态
 * 烘焙、一次 draw call、每片只占几十像素**的透明几何：手机上真正的瓶颈是填充率
 * （片数 × 屏幕覆盖面积）而不是顶点吞吐，所以圈数从三改四时**没有**降片数 ——
 * 降片数会直接减少覆盖面积，而覆盖面积正是 2026-11-27 实测最缺的那一项（BUG-0167 §18）。
 * 上限卡在 1200 是因为云团的"结构"由大片的轮廓承担，不靠片数堆。
 */
private const val MAX_PUFF_COUNT: Int = 1200

/**
 * 云量高到一个候选方向要长成**竖塔**（2–3 节）的不透明度门槛。
 *
 * 0.45：云带中心（积分饱和处）的不透明度多在 0.6–0.95，稀薄的云边 0.12–0.3。
 * 取 0.45 让"密的地方起塔、稀的地方只留一片"，云的轮廓才是一簇一簇而不是均匀铺一层。
 */
private const val TOWER_OPACITY_GATE: Double = 0.45

/**
 * 过了 [TOWER_OPACITY_GATE] 的方向长成**三节**塔的概率（否则两节）。
 *
 * 0.55：三节塔更高更厚，全给三节会让云带整体抬高、底部露出空档；
 * 一半三节、一半两节，高低错落才像积云。
 */
private const val TOWER_THREE_SHARE: Double = 0.55

/**
 * 塔身每上一节抬升的仰角，单位是**母片半角**（1.0 ⇒ 上一节的中心正好压在母片的上缘）。
 *
 * 小于 1 会挤成一条亮带（节与节之间过度重叠、alpha 累加到饱和）；
 * 大于 1.2 会断成上下两团独立的云。0.85 是让轮廓连成"底宽顶窄"的柱状。
 */
private const val TOWER_RISE_SHARE: Double = 0.85

/**
 * 塔身每上一节缩小的比例（0.18 ⇒ 第 3 节是母片的 64%）。
 *
 * 积云向上收窄；若每节同大，塔看起来像一根等粗的圆柱。
 */
private const val TOWER_SHRINK_PER_STEP: Double = 0.18

/** 塔身每上一节 alpha 的衰减（0.10 ⇒ 第 3 节 80%）：塔顶更薄、更透光。 */
private const val TOWER_ALPHA_FADE: Double = 0.10

/**
 * 塔身每上一节相对亮度的增量（+0.05 ⇒ 第 3 节 +0.10）。
 *
 * 太阳从上方照亮云顶，塔顶必须比塔底亮；没有这条，整个塔是一个同色的剪影，
 * 反而比单片更"平"（实测：只做竖直堆叠、不做亮度差时，人眼读成"一串圆点"）。
 */
private const val TOWER_TOP_BRIGHTEN: Float = 0.05f

/**
 * 塔身每节的横向抖动，单位是该节半角（0.35 ⇒ 最多偏 0.35 个半角）。
 *
 * 严格同一条竖线上的三节容易被读成"串好的糖葫芦"；抖一点才是一团云。
 */
private const val TOWER_AZIMUTH_JITTER_SHARE: Double = 0.35

/**
 * 半角抽样的幂指数：`u^1.70`，把中位数压到量程的 32% 左右。
 *
 * 均匀抽样 ⇒ 满屏同样大小的圆（"气泡毯"）。幂律之后约一半的片是量程下段的碎云，
 * 只有 ~12% 超过量程的 70%（大块云主体）。1.0 等于均匀、3.0 又太极端（大片太少，
 * 云带会显得碎且稀）。
 *
 * **2026-11-27 2.2 → 1.9 → 1.70（BUG-0167 §18）**：2.2 时中位角径只有 1.2°
 * （≈14 px 半径），A/B 实测粒子层在日面只贡献 0.79 级 / 1.2% 像素，肉眼读成
 * "没有云团"；1.9 时中位约 2.2°、净贡献 0.55 级，仍不够。1.70 让大片（云主体）
 * 占比再上一档 —— 云团要成"团"，靠的是大片的轮廓，碎云只是边缘。
 */
private const val PUFF_SIZE_POWER: Double = 1.70

/**
 * 片内竖直方向的亮度梯度（±0.22：上缘 ×1.22、下缘 ×0.78）。
 *
 * 这是把"圆纸片"读成"球面"的关键：没有它，每片亮度均匀，几十片叠起来是一床被子；
 * 有了它，每片自己就是一个小明暗体，叠起来才有翻卷的立体感。
 * 超过 0.3 会在片内出现明显的亮带 / 暗带（一片云里能数出几道环）。
 */
private const val PUFF_SHADE_GRADIENT: Float = 0.22f

/**
 * 每片云团的扇形分段数：**12 边**。
 *
 * 为什么从 7 改到 12（2026-11-22 人眼复核）：7 边扇的 alpha 等值线是 7 边形，
 * 大的云团（3° 角径 ≈ 70 px）在低不透明处一眼就能看出"六 / 七边形的直边"。
 * 12 边的内接多边形与外接圆在一个 70 px 的盘上最大偏差 < 1 px，等值线已是圆弧。
 * 代价是每片 37 个顶点（原 15）；2026-11-28 加到四圈后是 49 个（58.8k / 1200 片），
 * 见 [MAX_PUFF_COUNT] 里"为什么不降片数"。
 */
private const val PUFF_SEGMENTS: Int = 12

/**
 * 径向环的相对半径（相对半宽 / 半高）。
 *
 * **四圈**（0.32 / 0.58 / 0.80 / 1.0）：三圈时 0.72 → 1.0 是一段 0.68 → 0 的直坡，
 * 坡太陡且只有一段，屏幕上的云读成"实心白盘 + 一圈细羽化"。四圈把同一份面积墨量
 * 摊成"核（≤0.32）+ 过渡（0.58）+ 薄边（0.80）+ 归零（1.0）"，
 * 薄边那一段 alpha 只有 0.40，透出天光 —— 这就是"边缘半透明"。
 */
private val RING_SHARES: FloatArray = floatArrayOf(0.32f, 0.58f, 0.80f, 1.0f)

/**
 * 各圈相对盘心的 alpha 份额：第 1 圈 1.0、第 2 圈 0.74、第 3 圈 0.40、最外圈 0（软边）。
 *
 * 外圈必须归零 —— 这是"看不到云团边界"的唯一来源（几何软边，不走贴图，见文件头）。
 *
 * 历次值：
 * - 三圈 0.95 / 0.68 / 0（2026-11-27 §18 把中圈 0.50 提到 0.62，再提到 0.68）；
 * - 四圈 1.0 / 0.74 / 0.40 / 0（2026-11-28，P3）：按环带**面积加权**算总墨量
 *   `Σ(r²ᵢ − r²ᵢ₋₁)·αᵢ`，四圈 = 0.397、三圈 = 0.407，两者只差 2.5% ——
 *   换四圈不是为了加墨量，而是把同一份墨摊成"实心核 + 宽薄边"，中段更薄、边缘更散。
 */
private val RING_ALPHA_SHARES: FloatArray = floatArrayOf(1.0f, 0.74f, 0.40f, 0.0f)

/**
 * 每片云团的 alpha 上限（单顶点）。
 *
 * 1.0 时 `opacity^0.75 × 1.60` 对绝大多数厚云都溢出到 1.0 ⇒ 盘心是一块纯不透明白，
 * 这正是用户 2026-11-28 反馈的"云全部是不透明白色"。0.94 让最厚的部分也留 6% 天光，
 * 而重叠的几片仍能叠到接近不透明（alpha 合成，不是取最大）。
 */
private const val PUFF_ALPHA_MAX: Float = 0.94f

/**
 * 每片云团的顶点数：盘心 1 + 四圈 × 12 段 = 49。
 *
 * `internal` 而不是 `private`：`CloudDomeSkyCoverageTest` 要按"整片数 × 本值"校验顶点总数。
 * 旧写法在测试里硬写 `% 12`（把 12 段当成整片顶点数），只在云团数恰好是 12 的倍数时碰巧通过，
 * 2026-12-05 云团数变成 11 就失败了 —— 断言必须引用这个常量，不能另抄一个数。
 */
internal const val VERTICES_PER_PUFF: Int = 1 + 4 * PUFF_SEGMENTS

/** 每片云团消耗的索引数：盘心扇 3 个 + 三道环带 3×6 个，共 21 个 / 分段。 */
private const val INDICES_PER_PUFF: Int = 21 * PUFF_SEGMENTS

/**
 * 三层壳相对云穹顶半径的比例：全部**比云穹顶靠内**，粒子才不会被那张半透明片整片盖住。
 *
 * **2026-11-27 从 0.975/0.988/0.998 拉开到 0.960/0.978/0.996（BUG-0167 §18）**：
 * 原三层的间距只有 0.7%–1.0%（半径 ~7–10 m），从窗口看过去几乎没有视差，
 * 几十片叠起来像一张平面贴纸。拉开后层距 ~1.8%（~17 m），转头时才有"云有厚度"的读数。
 */
private val PUFF_SHELL_SHARES: FloatArray = floatArrayOf(0.960f, 0.978f, 0.996f)

/** 低于这个不透明度不生成粒子：几乎透明的方向再叠一片只是白烧顶点。 */
private const val MIN_PUFF_OPACITY: Double = 0.12

/**
 * 粒子自身的 alpha 份额：`alpha = opacity^0.75 × 本值 × 抖动`，再和穹顶底图叠。
 *
 * 历次值（都在 `BUG-0167` 里有实测依据）：
 * - 0.55 → 0.78（2026-11-22 第三轮）：0.55 时盘心 p50 = 0.38 / p90 = 0.47，
 *   云只盖住背景不到四成，人眼读成"一层很淡的白雾"（用户原话"云太淡"）。
 * - 0.78 → 0.92（2026-11-22 第四轮）：把盘心 p50 提到 ~0.54 / p90 ~0.66，
 *   同时**没有**改变外形 —— 外圈 alpha 仍是 0，软边仍是几何做的。
 * - 0.92 → 1.10（2026-11-27，§18）：日面 A/B 实测粒子净贡献只有 0.79 级，
 *   而 a=0.2 的穹顶底图有 35.9 级 ⇒ 粒子的"存在感"远低于它应承担的比例。
 *   允许本值 > 1（写入顶点色时按 1 钳位），等于把中低不透明的片整体提实一档。
 * - 1.10 → 2.20 → 1.60（2026-11-27，§18 第二轮）：1.10 时净贡献只有 0.55 级；
 *   "3 倍尺寸 + alpha 1.0"极端取证能做到 16.8 级 ⇒ 与穹顶同量级需要约 30 倍墨量。
 *   本轮先用 2.20 测：净贡献 26.3 级 / 32% 像素，**超过**穹顶的 17.1 级，
 *   窗外读成"一整片云墙"而不是"几朵云"。回落到 1.60 并放宽中圈，
 *   让单层半透、只有重叠处才实 —— 目标是云团与穹顶同级（15–18 级）。
 *
 * 上限提醒：再往上叠片处 alpha 累加会接近饱和，云重新变成"一张白纸"
 * （2026-11-22 实测 0.95 时局部已开始饱和；2026-11-27 实测 2.20 时整片天空已饱和）。
 */
private const val PUFF_ALPHA_SHARE: Double = 1.60

/**
 * 逐片 alpha 抖动范围（相对值，0.88–1.12）。
 *
 * 不加抖动时，所有云片的中心不透明度都是同一个值，几十片叠在一起会形成一片
 * **边缘同样密**的均匀区域；抖动之后同一片云里有的片实、有的片淡，
 * 云的表面才有深浅与"翻卷"的层次（与 [PUFF_BRIGHTNESS_JITTER_RANGE] 是两个独立的量：
 * 一个管透光、一个管受光）。
 */
private const val PUFF_ALPHA_JITTER_MIN: Double = 0.88

/** 逐片 alpha 抖动的幅度。见 [PUFF_ALPHA_JITTER_MIN]。 */
private const val PUFF_ALPHA_JITTER_RANGE: Double = 0.24

/**
 * 云团表面细节密度的格距，单位是**穹顶半径的份额**（0.0255）。
 *
 * 用份额而不是绝对米数，是因为穹顶半径随天空档变（见 [PortholeSpec] 的距离压缩）：
 * 份额固定 ⇒ 细节在**角尺度**上固定（生产档 2 748.7 m 时 70 m ≈ 1.46°），
 * 换天空档时云团的薄厚比例不会跟着变。
 *
 * 1.46° 是按"一片云团要摊到 1–7 格"反推的：云团半角量程 2.0°–11.0°（直径 4°–22°）。
 * 太小（~0.2°）在小片上变成逐顶点噪点；太大（~6°）只有最大的片才有浓淡，
 * 天空会重新回到"每片一个亮度"。
 *
 * 注意这是**全天空同一个场**（不是"每片自己的比例"）：固定格距才能让相邻的云团、
 * 同一座塔的上下节共用同一个连续场（见 [puffDetailMask]）。
 */
private const val PUFF_DETAIL_CELL_SHARE: Double = 0.0255

/** 细节密度噪声的倍频层数：2 层（70 m + 35 m）够出薄厚，再多就是逐顶点噪点。 */
private const val PUFF_DETAIL_OCTAVES: Int = 2

/**
 * 细节密度的下沿：噪声 ≤ 0.34 处 alpha 乘 [PUFF_DETAIL_MIN]。
 *
 * 0.50 是"被掏薄"的下限：再低云心会被啃成空壳，一片云看起来像几个不相连的点。
 */
private const val PUFF_DETAIL_MIN: Double = 0.50

/**
 * 细节密度的上沿：噪声 ≥ 0.66 处 alpha 乘 [PUFF_DETAIL_MAX]。
 *
 * 1.45 与 [PUFF_DETAIL_MIN] 的组合均值 ≈ 0.98（两倍频值噪声的中段近似均匀），
 * 即**总体墨量不变**，只是把同一份墨在云内重新分配成"薄处透光、厚处结实"。
 * 上沿再高只会被 [PUFF_ALPHA_MAX] 钳掉，等于白乘。
 */
private const val PUFF_DETAIL_MAX: Double = 1.45

/** 细节密度的拉开区间下沿（噪声值）：低于它一律按下沿算。 */
private const val PUFF_DETAIL_LOW: Double = 0.34

/** 细节密度的拉开区间上沿（噪声值）。见 [PUFF_DETAIL_LOW]。 */
private const val PUFF_DETAIL_HIGH: Double = 0.66

/** 云团表面细节场的种子盐：与粒子方向流、穹顶底图分开，否则三套图案会重合。 */
private const val PUFF_DETAIL_SEED_SALT: Long = 0x2F6C_5B0E_9A17_3D41L

/**
 * 临时极端取证开关（BUG-0167 §18）。
 *
 * 2026-11-27 已用它完成取证（极端版净贡献 16.8 级 / 17% 像素，确认通道正常、
 * 缺的是覆盖面积），现在置回 false。留着这条开关是为了下次"云团看不出来"时
 * 能一次判定是通道问题还是参数问题；不开时对几何与材质零影响。
 */
private const val PUFF_EXTREME_DEBUG: Boolean = false

/**
 * 云团亮度对比度的**输入白点**：自阴影相对亮度等于这个值时，云团被映射成纯云白（1.0）。
 *
 * 0.86 的依据（**2026-11-27 重标定**）：W2 换成多散射 + 高度环境光 + 相位之后，
 * 自阴影输出不再是旧的 0.53–0.74，实测（`seed=23`、云量 0.7、仰角 3°–42°）为
 * p10–p90 = 0.667–0.838、p50 = 0.742。取 0.86 略高于 p90，让约一成的厚云顶贴到纯白，
 * 其余按同一斜率往暗处铺开 —— 云才有"顶白、底灰"的柱状感。
 *
 * 旧值 0.74 对应旧分布（p90 = 0.74）；W2 上移分布后它会让 p50 也贴近纯白，
 * 片间跨度掉到 0.087（`云团明暗跨度` 锁实测）。
 */
private const val PUFF_CONTRAST_WHITE_AT: Double = 0.86

/** 云白在相对亮度里的上限：`out = 1.0` 就是材质基色（云白 × 昼夜因子）本身。 */
private const val PUFF_CONTRAST_WHITE_BASE: Double = 1.0

/**
 * 云团亮度对比度的**增益**（斜率）：`out = 1 + (in − 0.86) × gain`。
 *
 * 2.50 的依据（2026-11-27 重标定）：新输入 p10 = 0.667 映射到 0.52 ⇒ 云底乘云白后
 * 约 0.48，比该仰角天空的 0.62 暗 0.14 线性（约 −17 级 sRGB，按中心 alpha 0.54 合成后约 −9）；
 * p90 = 0.838 映射到 0.945 ⇒ 云顶约 0.90，比天空亮。再大（3.0 以上）会把云底压到 0.4 以下，
 * 阴天感过强。
 */
private const val PUFF_CONTRAST_GAIN: Double = 2.50

/** 逐片亮度抖动的下限（相对值）：0.94–1.06，只给云面一点颗粒感，不参与明暗拉开。 */
private const val PUFF_BRIGHTNESS_JITTER_MIN: Double = 0.80

/** 逐片亮度抖动的幅度（相对值）。见 [PUFF_BRIGHTNESS_JITTER_MIN]。 */
private const val PUFF_BRIGHTNESS_JITTER_RANGE: Double = 0.30

/**
 * 云团角径下限（弧度）：约 2.0°，2064 宽画面上约 40 像素。
 *
 * 旧值 0.28°（约 7 px）实测铺不过云带：一片云在屏上只有一个点，
 * 粒子层与穹顶同色时等于不存在。1.0° 是本轮上一档，A/B 仍只有 0.55 级油墨。
 *
 * **2026-11-27 0.7° → 1.0° → 2.0°（BUG-0167 §18）**：与上限同步翻倍，保持幂律分布形状；
 * 下限单独上调会把所有片挤成同一尺寸（气泡毯），必须与 [MAX_HALF_ANGLE_RAD] 同比例动。
 */
private const val MIN_HALF_ANGLE_RAD: Double = 0.0350

/**
 * 云团角径上限（弧度）：约 11.0°。
 *
 * 再大就不是"云团"而是糊在天上的一整块棉花：11° 在 40° 高的云带里是一簇云主体。
 *
 * **2026-11-27 4.0° → 5.5° → 11.0°（BUG-0167 §18）**：5.5° 时 A/B 实测粒子层
 * 净贡献仍只有 0.55 级（穹顶 17.1 级），而"3 倍尺寸 + alpha 1.0 + 纯红"的极端取证
 * 能把贡献抬到 16.8 级 —— 说明**缺的是覆盖面积，不是不透明度**。面积与角径平方成正比，
 * 5.5° → 11.0° 即 4 倍覆盖；再配 `PUFF_ALPHA_SHARE` 与片数，合计约 11 倍墨量。
 */
private const val MAX_HALF_ANGLE_RAD: Double = 0.1920

/** 候选仰角下限（弧度）：约 2.5°，贴地平线的粒子会被地形挡住，白生成。 */
private const val MIN_ELEVATION_RAD: Double = 0.0436

/**
 * 候选仰角上限（弧度）：约 80°，即**几乎到天顶**。
 *
 * 2026-11-27 改：原来是 42°（`0.7330`），理由是"再高就进了高空卷云区"，但实测后果是
 * **天顶那 48° 一颗云团都没有** —— 抬头看天是空的，再抬头看近地平线全是云，
 * 人眼据此判断"云层很低"。云穹顶本身覆盖全天（`CloudDomeShading` 的包络在 22° 以上已是 1），
 * 缺的只是粒子层的那一份结构，所以放开到 80° 让头顶也有云塔。
 *
 * 为什么不是 90°：`PUFF_SHELL_SHARES` 是三层同心球壳，极点是切向基的退化点
 * （`centerX ≈ centerY ≈ 0`），留 10° 不采既不丢覆盖，也避开 `tan(89°)` 这种放大。
 */
private const val MAX_ELEVATION_RAD: Double = 1.3963

/** 粒子与穹顶用不同的随机流：同一 seed 下两者不能抽到同一批方向。 */
private const val PUFF_SEED_SALT: Long = 0x5FA9_1D27_9C3B_4461L

/** SplitMix64 的黄金比步长（0x9E3779B97F4A7C15）。 */
private const val GOLDEN_GAMMA: Long = -7046029254386353131L

/** 第一混合乘子（0xBF58476D1CE4E5B9）。 */
private const val MIX_MULTIPLIER_ONE: Long = -4658895280553007687L

/** 第二混合乘子（0x94D049BB133111EB）。 */
private const val MIX_MULTIPLIER_TWO: Long = -7723592293110705685L

/** 2^-53：`nextLong() ushr 11` 的归一化因子。 */
private const val DOUBLE_UNIT: Double = 1.0 / (1L shl 53).toDouble()

/** 2^-24：`nextLong() ushr 40` 的归一化因子（24 位精度够单精度用）。 */
private const val FLOAT_UNIT: Double = 1.0 / (1L shl 24).toDouble()
