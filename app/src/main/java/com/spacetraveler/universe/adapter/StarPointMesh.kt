package com.spacetraveler.universe.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.blackhole.GravitationalLens
import com.spacetraveler.platform.toVector3
import com.spacetraveler.universe.SkyStarSpeckle
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.celestialUnitDirection
import com.spacetraveler.universe.colorIndexToKelvin
import com.spacetraveler.universe.kelvinToRgb
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * 用**几何四边形**画星点，而不是把星点烘进星空贴图。
 *
 * ## 为什么必须这样做（实测过的坑）
 *
 * 贴图方案在舷窗这个场景里有个绕不过去的下限：窗内有效天区约 11°，
 * 2048 宽的等距圆柱贴图只有 63 个纹素覆盖这个范围，而它在屏幕上要占 300–500 像素。
 * 结果每个 1 纹素、alpha≈115 的星点被双线性插值摊到 5–8 屏幕像素上，
 * 每像素 alpha 只剩个位数 —— **肉眼看到的是纯黑**。
 *
 * 加大贴图治不了：4096 宽时会把进程 RSS 顶到 539 MB，被模拟器 lowmemorykiller 杀掉。
 *
 * 几何四边形由 GPU 直接光栅化，尺寸按"球面上的实际尺度"给定，
 * 所以星点始终是 1–4 个像素宽的锐利点，与贴图分辨率无关。
 *
 * ## 构造
 *
 * 每颗星是一个朝向球心的小四边形（2 个三角形、4 个顶点）：
 *
 * - 位置：天球方向 × [radiusM]
 * - 法线：指向球心（这样从房间里任何角度看都是正面）
 * - 顶点色：由 B−V 色指数换算的色温色 + 由视星等换算的 alpha
 *
 * 全部星点合成**一个 mesh、一次 draw call**（实测 8920 颗 → 35 680 顶点，
 * 对一体机是可接受量级；这是选择"单 mesh"而不是"每颗星一个实体"的原因）。
 *
 * ## 视差
 *
 * 四边形朝向球心而不是朝向相机。玩家在半径 6 m 的球内移动最多约 3 m，
 * 最坏情况侧视 26°，星点视觉宽度缩到 90% —— 观感上察觉不到，
 * 换来的是完全不需要每帧更新 35 680 个顶点。
 *
 * @param catalog 星表
 * @param radiusM 星点所在球半径（米）。**必须略小于背景银河带球的半径**，
 *   否则两者共面会 z-fighting
 * @param lens 引力透镜（黑洞在场时非空）：星点会按爱因斯坦偏折**移到主像的位置**
 *   （阴影背后的星从环里透出来，不会被丢弃）。null = 不透镜（与旧行为逐顶点一致）
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createStarPointMeshModel(
    catalog: StarCatalog,
    radiusM: Float,
    /** 星等上限；默认 [FULL_SKY_MAGNITUDE_LIMIT]（全质量档） */
    magnitudeLimit: Float = FULL_SKY_MAGNITUDE_LIMIT,
    lens: GravitationalLens? = null,
): MeshModel =
    buildStarQuadModel(
        catalog = catalog,
        radiusM = radiusM,
        halfAngleDegrees = ::coreHalfAngleDegrees,
        intensity = ::coreIntensity,
        magnitudeLimit = magnitudeLimit,
        lens = lens,
    )

/**
 * 亮星的**晕圈**网格（与 [createStarPointMeshModel] 同心，仅覆盖亮于或等于 3.8 等的子集）。
 *
 * ## 为什么需要单独一层
 *
 * 真实星空里亮星之所以"亮得有光晕"，是因为 PSF（点扩散函数）与眼睛/镜头的散射：
 * 核心之外还有一段按幂律衰减的能量裙。本平台**没有任何后期处理**
 * （见 `docs/design/universe-visuals.md` §1.1），做不出全屏 glare，
 * 于是改成"每颗星自带一圈更大的、很淡的加法四边形"来近似。
 *
 * 与核心的区别：
 * - 半角是核心的 1.7–3.8 倍（越亮越大），但单位面积强度只有核心的 1/3 左右；
 * - 必须配 `BlendingMode.ADD` 与 [createStarGlareTexture] 的径向衰减贴图，
 *   否则会看到硬边方块，而不是光晕。
 *
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createStarHaloMeshModel(
    catalog: StarCatalog,
    radiusM: Float,
    lens: GravitationalLens? = null,
): MeshModel =
    buildStarQuadModel(
        catalog = catalog,
        radiusM = radiusM,
        halfAngleDegrees = { brightness ->
            coreHalfAngleDegrees(brightness) *
                (HALO_HALF_ANGLE_FACTOR_BASE + HALO_HALF_ANGLE_FACTOR_PER_BRIGHTNESS * brightness)
        },
        intensity = { brightness ->
            HALO_INTENSITY_BASE + HALO_INTENSITY_PER_BRIGHTNESS * brightness
        },
        withUv = true,
        magnitudeLimit = 3.8f,
        lens = lens,
    )

/**
 * 把星表里"肉眼可辨"的星批量做成四边形集合（单 mesh、单 draw call）。
 *
 * @param halfAngleDegrees 由归一化亮度决定四边形**半角**（度）。用角度而不是米，
 *   是为了球半径变化时视角大小恒定（舷窗可被拖远，见 `PORTHOLE_SKY_RADIUS_M`）
 * @param intensity 顶点色强度（0–1，乘到色温色上）。加法混合下这就是"加多少光"
 * @param withUv 是否输出 UV（晕圈要采样径向衰减贴图；核心不需要，省内存）
 * @param magnitudeLimit 星等上限；越小星越少（世界级降档用，见 [PERIPHERAL_STAR_MAGNITUDE_LIMIT]）
 * @param lens 引力透镜。非空时每颗星先求"主像的方向"，再在像的位置建四边形。
 *   落在阴影角径内的源**也会保留**（它的主像在环上），见 `GravitationalLens` 的类注释
 */
private fun buildStarQuadModel(
    catalog: StarCatalog,
    radiusM: Float,
    halfAngleDegrees: (normalizedBrightness: Float) -> Float,
    intensity: (normalizedBrightness: Float) -> Float,
    withUv: Boolean = false,
    magnitudeLimit: Float = FULL_SKY_MAGNITUDE_LIMIT,
    lens: GravitationalLens? = null,
): MeshModel {
    // 母星系底图只有弥散光。完整档用同一张网格补 HYG 暗星，保持一个 draw call；
    // 轻量档仍按传入的星等截断，晕圈只给明亮恒星。透镜作用于同一批方向。
    val stars = catalog.stars.filter { it.magnitude <= magnitudeLimit }
    val starCount = stars.size
    val positions = ArrayList<Vector3>(starCount * 4)
    val normals = ArrayList<Vector3>(starCount * 4)
    val colors = ArrayList<Color4>(starCount * 4)
    val indices = ArrayList<Int>(starCount * 6)
    // 只有晕圈需要 UV（要采样径向衰减贴图）；核心不加，省下 1638×4 个 Vector2
    val uvs = if (withUv) ArrayList<Vector2>(starCount * 4) else null

    // 透镜输出复用同一个数组：1638 颗星不该分配 1638 个 DoubleArray
    val lensOutput = if (lens != null) DoubleArray(LENS_OUTPUT_SIZE) else null

    stars.forEach { star ->
        var direction = celestialDirection(star.rightAscensionHours, star.declinationDegrees)
        // 透镜增益（1 = 不动）。星点核心 / 晕圈各自乘一次，环上的星会被"拉亮"，
        // 与"爱因斯坦环上是同一颗星的多个像叠在一起"的观感一致。
        var lensGain = 1f
        if (lens != null) {
            val output = lensOutput!!
            val hasImage = lens.imageOf(
                direction.x.toDouble(),
                direction.y.toDouble(),
                direction.z.toDouble(),
                output,
            )
            // 目前恒为 true（主像总在阴影外）；保留判断是为了"以后真出现被吞的源"时
            // 不必改这里的结构
            if (!hasImage) return@forEach
            direction = Vector3(output[0].toFloat(), output[1].toFloat(), output[2].toFloat())
            val magnification = output[3].toFloat()
            lensGain = 1f + (magnification - 1f) * LENS_BRIGHTNESS_GAIN
        }
        // 归一化亮度：由视星等按辐照度 E ∝ 10^(−0.4·m) 换算，再取对数压缩到 0–1。
        //
        // 为什么必须取对数：星等本身已经是对数量（每 1 等 = 2.512 倍），
        // 直接线性映射会让 0 等星比 5 等星亮 100 倍，屏幕上只剩几个白点；
        // 取 ln 之后再压缩，才接近人眼对亮度差的感知。
        // 旧实现用 `2.512^Δm` 再 `^0.32` 幂函数，亮暗比例仍会随参照星漂移，
        // 这也是"亮星像光斑、暗星看不见"的一部分原因，见 ADR-0007 R1/R4。
        val brightness = normalizedBrightness(star.magnitude)
        val faint = ((star.magnitude - GEOMETRIC_STAR_MAGNITUDE_LIMIT) /
            (FULL_SKY_MAGNITUDE_LIMIT - GEOMETRIC_STAR_MAGNITUDE_LIMIT)).coerceIn(0f, 1f)
        val (red, green, blue) = kelvinToRgb(colorIndexToKelvin(star.colorIndex))
        appendStarQuad(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = indices,
            uvs = uvs,
            direction = direction,
            radiusM = radiusM,
            halfAngleDegrees = halfAngleDegrees(brightness) * (1f - 0.18f * faint),
            red = red,
            green = green,
            blue = blue,
            // alpha 恒为 1，强度**全部编码在 RGB 里**。原因：加法混合模式下引擎究竟按
            // `src.rgb×a + dst` 还是 `src.rgb + dst` 实现，文档没写；把强度放进色值，
            // 两种实现结果一致（a 不参与）。代价是单通道上限 1.0，超过的部分靠
            // "加法叠层"（核心 + 晕圈 + 贴图）自然饱和，这也更接近真实相机的过曝行为。
            intensity = intensity(brightness).coerceIn(0f, 1f) * lensGain * (1f - 0.65f * faint),
        )
    }

    // 只给 position / index / normal / color：Unlit 无贴图时 UV 与切线用不到，
    // 省下的 2 个 List 在内存吃紧的设备上很关键
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = uvs ?: emptyList(),
    )
}

/** 超过此星等开始渐弱，防止密集暗星与亮星亮度相同。 */
const val GEOMETRIC_STAR_MAGNITUDE_LIMIT = 5.0f

/** 完整星核档，覆盖到 HYG 星表的肉眼极限，外围另有轻量档。 */
private const val FULL_SKY_MAGNITUDE_LIMIT = 6.5f

/**
 * 往顶点数组里追加**一颗星**的四边形（2 个三角形、4 个顶点）。
 *
 * ## 为什么单独一个函数（2026-12-06）
 *
 * 这条路径有两个调用方：HYG 星表（[createStarPointMeshModel]）与**程序化星点**
 * （[createProceduralStarPointMeshModel]）。两边的差别只有"方向 / 亮度 / 颜色从哪来"，
 * 几何必须逐顶点一致 —— 否则同一颗星在两种档位下会一大一小、朝向反转。
 * 抽成一处之后，"朝向球心、UV 顺序、索引绕序"只有一个实现。
 *
 * ## 角尺寸与朝向（单位：度 / 米）
 *
 * - 半角给的是**球面上的角度**，内部按 `tan(半角)·半径` 换成半边长：
 *   球半径变化时视角大小恒定（舷窗可被拖远）。
 * - 法线指向**球心**（不是相机）：玩家在球内最多移动 3 m，最坏侧视 26°，
 *   视觉宽度只缩到 90%，但换来"完全不需要每帧更新顶点"。
 * - 半角下限 0.030° 的依据见 [coreHalfAngleDegrees]：低于 1 屏幕像素的四边形会被光栅化漏掉。
 *
 * @param positions / normals / colors / indices 顶点数组（原地追加 4 顶点 / 6 索引）
 * @param uvs 非空时同时追加 4 个 UV（只有需要采样径向衰减贴图的晕圈要）
 * @param direction **单位**方向（Stage 坐标系，天球 → 世界）
 * @param radiusM 四边形所在球的半径（米）
 * @param halfAngleDegrees 四边形半角（度）
 * @param red / green / blue 星的颜色（线性 0–1，未乘强度）
 * @param intensity 亮度（0–1，乘到颜色上；加法混合下这就是"加多少光"）
 */
internal fun appendStarQuad(
    positions: MutableList<Vector3>,
    normals: MutableList<Vector3>,
    colors: MutableList<Color4>,
    indices: MutableList<Int>,
    uvs: MutableList<Vector2>?,
    direction: Vector3,
    radiusM: Float,
    halfAngleDegrees: Float,
    red: Float,
    green: Float,
    blue: Float,
    intensity: Float,
) {
    val center = direction.times(radiusM)
    val halfSize = (tan(Math.toRadians(halfAngleDegrees.toDouble())) * radiusM).toFloat()

    // 在切平面里给四边形定两个正交轴。用"与天球极轴叉乘"构造，
    // 天极附近的星改用另一条参考轴，避免叉乘退化。
    val referenceAxis =
        if (kotlin.math.abs(direction.y) > 0.99f) Vector3(1f, 0f, 0f) else Vector3(0f, 1f, 0f)
    val tangent = crossProduct(referenceAxis, direction).normalize()
    val bitangent = crossProduct(direction, tangent).normalize()

    val color =
        Color4(
            (red * intensity).coerceIn(0f, 1f),
            (green * intensity).coerceIn(0f, 1f),
            (blue * intensity).coerceIn(0f, 1f),
            1f,
        )

    // 朝向球心：从房间内部看是正面
    val normal = direction.times(-1f)
    val baseIndex = positions.size

    positions += center.plus(tangent.times(-halfSize)).plus(bitangent.times(-halfSize))
    positions += center.plus(tangent.times(halfSize)).plus(bitangent.times(-halfSize))
    positions += center.plus(tangent.times(halfSize)).plus(bitangent.times(halfSize))
    positions += center.plus(tangent.times(-halfSize)).plus(bitangent.times(halfSize))

    repeat(4) {
        normals += normal
        colors += color
    }
    uvs?.let {
        // 径向衰减贴图是中心对称的，所以四个角的 UV 顺序不影响观感；
        // 只要覆盖 0–1 全幅即可
        it += Vector2(0f, 1f)
        it += Vector2(1f, 1f)
        it += Vector2(1f, 0f)
        it += Vector2(0f, 0f)
    }

    indices += baseIndex
    indices += baseIndex + 1
    indices += baseIndex + 2
    indices += baseIndex
    indices += baseIndex + 2
    indices += baseIndex + 3
}

/**
 * 把**程序化星点**（[SkyStarSpeckle.Speck]）批量做成四边形集合（单 mesh、单 draw call）。
 *
 * ## 为什么需要这一层（2026-12-06 负责人反馈"星光像素太低、有明显方格"）
 *
 * 程序化档的星点原来只烘在**天图贴图**里（[SkyStarSpeckle.stamp]）：2048 宽的贴图上
 * `u` 方向每纹素 0.176°，舷窗 12.5° 的视野里一个纹素约占 4–5 屏幕像素，于是一颗
 * "1 纹素亮"的星被双线性放大成 9 px 的软方块 —— 这就是"方格样式"的全部来源。
 *
 * **加大贴图治不了**：星点要做到 1–2 屏幕像素，2048 宽要乘到 8000+（单张 128 MB 级，
 * 见 [com.spacetraveler.universe.HomeGalaxyPanorama] 记的 4096 宽 OOM 实测）。
 * 几何四边形由 GPU 直接光栅化，尺寸按球面角给定，**与贴图分辨率无关**。
 *
 * ## 与贴图层的关系（不是替换，是叠加）
 *
 * 贴图里的星点**照旧保留**（它是失败时的降级路径），几何星点在同一方向上再点一个
 * 1–3 px 的锐利核心 —— 净效果是"锐利光点 + 淡光晕"，接近真实相机 PSF。
 * 两者的方向由同一份种子与同一张权重表给出（[SkyStarSpeckle.directionOf]），
 * 所以不会出现"两颗星"。
 *
 * @param specks 该星系的全部星点（[SkyStarSpeckle.specks]，确定性）
 * @param radiusM 星点所在球半径（米）；**必须略小于背景银河带球**，否则共面 z-fighting
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型；没有可见星点时返回 `null`
 */
fun createProceduralStarPointMeshModel(
    specks: List<SkyStarSpeckle.Speck>,
    radiusM: Float,
): MeshModel? {
    val visible = specks.filter { it.brightness >= PROCEDURAL_MIN_BRIGHTNESS }
    if (visible.isEmpty() || radiusM <= 0f) return null
    val positions = ArrayList<Vector3>(visible.size * 4)
    val normals = ArrayList<Vector3>(visible.size * 4)
    val colors = ArrayList<Color4>(visible.size * 4)
    val indices = ArrayList<Int>(visible.size * 6)
    visible.forEach { speck ->
        // 亮度 → 强度：幂律采样的中位数只有 0.11（`ξ^3.2`），线性映射会让绝大多数星
        // 变成"几乎看不见的灰点"；取 0.45 次方（≈ 平方根的更缓一档）拉出中间调，
        // 同时保持"亮星仍然亮、暗星仍然暗"的次序。
        val intensity = Math.pow(speck.brightness.toDouble(), PROCEDURAL_INTENSITY_EXPONENT.toDouble()).toFloat()
        appendStarQuad(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = indices,
            uvs = null,
            direction = SkyStarSpeckle.directionOf(speck).toVector3(),
            radiusM = radiusM,
            // 角尺寸与 HYG 星点同一套标定：0.030°–0.052° 半角，舷窗里约 1.6–2.7 屏幕像素
            halfAngleDegrees = coreHalfAngleDegrees(speck.brightness),
            red = speck.red,
            green = speck.green,
            blue = speck.blue,
            intensity = intensity,
        )
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 建**程序化星点** mesh 资源。
 *
 * 包围盒与 HYG 星点共用 [starShellBoundingBox]（以实体原点为中心的对称盒 `±radiusM`）：
 * 盒写错会让整层消失（KB C77 / BUG-0164），两条路径不该各算一遍。
 *
 * @param specks 该星系的全部星点
 * @param radiusM 星点球半径（米）
 * @param name 资源名（日志 / 调试辨识用）
 * @return 网格；没有可见星点时返回 `null`（调用方照常只放银河带）
 */
fun createProceduralStarPointMesh(
    specks: List<SkyStarSpeckle.Speck>,
    radiusM: Float,
    name: String = "ProceduralStarPoints",
): MeshResource? {
    val model = createProceduralStarPointMeshModel(specks, radiusM) ?: return null
    return MeshResource.createWithMeshModel(model, starShellBoundingBox(radiusM), name)
}

/**
 * 低于这个亮度的星点**不建四边形**。
 *
 * 0.02：`ξ^3.2` 下约 30% 的星落在这一侧；它们的核心强度 < 8%，在贴图里也只有
 * 5/255 的亮度，画成几何四边形既看不见，又要多付 4 个顶点（24000 颗星是 9.6 万顶点）。
 */
private const val PROCEDURAL_MIN_BRIGHTNESS = 0.02f

/**
 * 程序化星点"相对亮度 → 顶点色强度"的幂指数。
 *
 * 0.45：把 `ξ^3.2` 的中位数 0.11 提到约 0.36，暗星仍明显比亮星暗。
 * 取 1.0（线性）时整片星野只有最亮那一撮可见，取 0.25 时亮暗差被压平。
 */
private const val PROCEDURAL_INTENSITY_EXPONENT = 0.45f

/**
 * **世界级轻量档**下星点的星等上限（ADR-0017 §6.5）。
 *
 * 4.0 等 ≈ 全天 500 颗（5.0 等的 1638 颗的约 30%）。选 4.0 而不是 3.0：
 * - 3.0 等只剩约 170 颗，窗内视野只有十几度，往往一顆都没有 ⇒ 看起来像"星星没了"；
 * - 4.0 等丢掉的都是"要努力才看得到"的暗星，而且它们仍在银河带贴图里，
 *   不会被察觉成"那片天变空了"。
 *
 * 顶点数随之从 1638×4 = 6552 降到约 500×4 = 2000。
 */
const val PERIPHERAL_STAR_MAGNITUDE_LIMIT = 4.0f

/**
 * 归一化亮度的参照星等（星等越小越亮）。
 *
 * 取 4.0 等：它是"窗内一眼就能看到"和"要努力才看得到"的分水岭，
 * 用它的辐照度作为亮度 0.5 附近的锚点，映射出来的明暗层次最贴近肉眼。
 */
private const val REFERENCE_STAR_MAGNITUDE = 4.0f

/**
 * 亮度归一化用的**最大辐照度倍数**：天狼星（−1.46 等）相对 4 等星的比例。
 *
 * `2.512^(4 − (−1.46)) ≈ 160`。归一化时取 `ln(1 + E) / ln(1 + 160)`，
 * 所以全天最亮的星正好压到 1.0，不会因为出现更亮的星而整体漂移。
 */
private const val MAX_RELATIVE_IRRADIANCE = 160f

/**
 * 视星等 → 归一化亮度（0–1）。
 *
 * 先把星等换成辐照度 `E = 2.512^(m_ref − m)`（真实物理关系，见
 * `docs/astronomy/star-catalog.md`），再取 `ln(1 + E)` 压缩。
 *
 * 为什么压缩：E 跨越 160 倍，直接当亮度会让 5 等星彻底消失；
 * 而人眼对亮度差是对数感知的，`ln` 压缩后 5 等 ↔ 0 等仍有可见层次，
 * 又不会把亮星压成和暗星一样。
 *
 * @param magnitude 视星等
 * @return 0（最暗）到 1（天狼星量级）
 */
private fun normalizedBrightness(magnitude: Float): Float {
    val relativeIrradiance = 2.512f.pow(REFERENCE_STAR_MAGNITUDE - magnitude)
    return (ln(1f + relativeIrradiance) / ln(1f + MAX_RELATIVE_IRRADIANCE)).coerceIn(0f, 1f)
}

/**
 * 星点**核心**四边形的半角（度）。
 *
 * 只随亮度缓慢增长（0.030°–0.052° 半角，即 0.06°–0.10° 全宽）：
 * 真实恒星在屏幕上恒为亚像素点，尺寸差主要来自光学，不该由星等决定。
 * 下限 0.030° 是"26 px/° 视场下仍能光栅化出 1.6 像素"的经验值。
 */
private fun coreHalfAngleDegrees(normalizedBrightness: Float): Float =
    CORE_HALF_ANGLE_BASE_DEG + CORE_HALF_ANGLE_PER_BRIGHTNESS_DEG * normalizedBrightness

/**
 * 星点**核心**的顶点色强度（0–1）。
 *
 * 亮度差主要由这里承担：最暗 0.45、最亮 1.0。
 * 不取到 0 是因为暗星仍需可见，不取超过 1 是因为颜色通道会截断。
 */
private fun coreIntensity(normalizedBrightness: Float): Float =
    CORE_INTENSITY_BASE + CORE_INTENSITY_PER_BRIGHTNESS * normalizedBrightness

/** 最暗星的核心半角（度）。见 [coreHalfAngleDegrees] 的推导。 */
private const val CORE_HALF_ANGLE_BASE_DEG = 0.030f

/** 最亮星额外增加的半角（度）。 */
private const val CORE_HALF_ANGLE_PER_BRIGHTNESS_DEG = 0.022f

/** 最暗星的核心强度。 */
private const val CORE_INTENSITY_BASE = 0.45f

/** 最亮星额外增加的核心强度。 */
private const val CORE_INTENSITY_PER_BRIGHTNESS = 0.55f

/**
 * 晕圈相对核心的**最小**放大倍数（最暗星）。
 *
 * 暗星几乎不加晕圈：真实天空里 5 等星不产生可见光晕，
 * 给它们加只会让星密集区发雾。
 */
private const val HALO_HALF_ANGLE_FACTOR_BASE = 1.7f

/**
 * 亮度每满 1 时晕圈额外放大的倍数。
 *
 * 最亮星总倍率 = 1.7 + 2.1 = 3.8 → 约 0.20° 半角，
 * 这是"能看出光晕、又不至于像一团雾"的折中；要更强就调这个系数。
 */
private const val HALO_HALF_ANGLE_FACTOR_PER_BRIGHTNESS = 2.1f

/** 晕圈中心强度（最暗星）。必须远小于核心，叠两三层后才像光晕。 */
private const val HALO_INTENSITY_BASE = 0.06f

/** 晕圈强度的亮度增量。 */
private const val HALO_INTENSITY_PER_BRIGHTNESS = 0.20f

/**
 * 引力透镜输出的分量数：`[0..2]` 像的方向 + `[3]` 亮度放大率。
 * 与 [GravitationalLens.imageOf] 的约定一致。
 */
private const val LENS_OUTPUT_SIZE = 4

/**
 * 放大率落到顶点色上的**转换系数**：`color ×= 1 + (μ − 1) × 0.35`。
 *
 * 理论放大率在阴影边缘附近可达 5 倍，但顶点色的上限是 1.0（加法混合会自然饱和），
 * 直接把 μ 乘上去会让环上所有星一律变成纯白点，反而看不出"环"是一圈星。
 * 取 0.35 后 μ = 5 只提亮 2.4 倍：亮星略微过曝、暗星明显变亮，层次还在。
 * 要更亮的环就调大这个系数（代价是环变成一条白线）。
 */
private const val LENS_BRIGHTNESS_GAIN = 0.35f


/**
 * 赤经 / 赤纬 → 天球单位方向（**Stage 坐标**：+Y 向上 = 北天极）。
 *
 * 约定：赤经 0h 指向 +X，赤纬 +90° 指向 +Y，赤经 6h 指向 −Z。
 * 与背景银河带贴图的等距圆柱映射必须一致，否则星点会与银河带错位。
 *
 * @param raHours 赤经（小时，0–24）
 * @param decDegrees 赤纬（度，−90–+90）
 */
fun celestialDirection(raHours: Float, decDegrees: Float): Vector3 =
    celestialUnitDirection(raHours, decDegrees).toVector3()

/**
 * 建星点 mesh 资源。
 *
 * 包围盒是**以实体原点为中心**的对称盒 `±radiusM`（`BoundingBox(中心, 半尺寸)` 的
 * 第一个参数是中心；旧写法把 `(-r,-r,-r)` 当中心，盒落到 `(-2r..0)³`，见 KB C77 /
 * BUG-0164）。
 *
 * @param radiusM 星点球半径（米）
 * @param magnitudeLimit 星等上限（越小星越少）；默认全质量档
 * @param name 资源名（日志 / 调试辨识用）
 * @param lens 引力透镜（黑洞在场时非空）；null = 不透镜
 */
fun createStarPointMesh(
    catalog: StarCatalog,
    radiusM: Float,
    magnitudeLimit: Float = FULL_SKY_MAGNITUDE_LIMIT,
    name: String = "StarPoints",
    lens: GravitationalLens? = null,
): MeshResource {
    val model = createStarPointMeshModel(catalog, radiusM, magnitudeLimit, lens)
    return MeshResource.createWithMeshModel(
        model,
        starShellBoundingBox(radiusM),
        name,
    )
}

/**
 * 星点球壳（核心 / 晕圈共用）的包围盒：**以实体原点为中心**的对称盒 `±radiusM`。
 *
 * `BoundingBox(中心, 半尺寸)` 的第一个参数是中心。旧写法把 `(-r,-r,-r)` 当中心，
 * 盒实际落到 `(-2r..0)³`，球心只贴在盒角上（KB C77 / BUG-0164）。
 * 两层共用这一个函数，是为了让"核心与晕圈用同一个盒"变成代码事实而不是约定。
 *
 * @param radiusM 星点球半径（米），两层必须完全一致
 */
internal fun starShellBoundingBox(radiusM: Float): BoundingBox =
    BoundingBox(Vector3.ZERO, Vector3(radiusM, radiusM, radiusM))

/**
 * 建星点**晕圈** mesh 资源（与 [createStarPointMesh] 成对使用）。
 *
 * @param radiusM 晕圈球半径（米）。必须与核心 mesh **完全相同**，
 *   否则两层的星点会错位（同一颗星的核心与晕圈不在一条视线上）
 * @param lens 引力透镜，必须与核心 mesh 传**同一个实例**，否则核心与晕圈错位
 */
fun createStarHaloMesh(
    catalog: StarCatalog,
    radiusM: Float,
    lens: GravitationalLens? = null,
): MeshResource {
    val model = createStarHaloMeshModel(catalog, radiusM, lens)
    return MeshResource.createWithMeshModel(
        model,
        starShellBoundingBox(radiusM),
        "StarHalos",
    )
}

/**
 * 三维叉乘。
 *
 * SDK 的 `Vector3` 虽然带一个静态 `cross`，但签名与 Kotlin 调用方式不清晰
 * （`javap` 里显示为静态方法），这里自己实现，避免依赖它的具体绑定形式。
 */
private fun crossProduct(a: Vector3, b: Vector3): Vector3 =
    Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x,
    )
