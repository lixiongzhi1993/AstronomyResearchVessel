package com.spacetraveler.universe.adapter

import com.spacetraveler.math.StructureApproachGeometry
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.galaxy.GalaxyCloud
import com.spacetraveler.galaxy.GalaxyModelAtlas
import kotlin.math.hypot
import kotlin.math.asin
import com.spacetraveler.math.RadialProjection
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * 把一份 [GalaxyCloud] 与一张底盘贴片建成**一个** mesh：星系逼近到"贴脸"时的 3D 模型。
 *
 * ## 模型是什么（不是"几万个面"）
 *
 * | 部件 | 几何 | 给什么 |
 * | --- | --- | --- |
 * | 底盘面 | 1 个正方形四边形 | 弥散光 + 尘埃 + 核球（`GalaxyBake` 烘的像素） |
 * | 星点 | 每颗 1 个四边形（[GalaxyCloud] 的 6 k 颗） | 亮星 / HII 的**体积感与视差** |
 *
 * 两者在**同一个 mesh、同一个材质、同一张图集**里：底盘采样图集左方块，
 * 星点采样右方块（PSF）。这样整件只需一次 `createWithMeshModel` —— 建件成本主要
 * 是"调用次数"而不是顶点数（KB 06 §7.4.1），多一次建件就多 0.5–1.0 s。
 *
 * ## 坐标系与倾角必须与底盘**逐像素对齐**
 *
 * 底盘由 `GalaxyBake.impostor(axisRatio = …)` 把倾角**烘进像素**（相机仰角
 * `= 90° − acos(axisRatio)`，方位角恒 0）。所以点云也必须按同一个相机投到画面上，
 * 否则"贴脸时看到的旋臂"与"底盘上的旋臂"会错开一个倾角 —— 那正是
 * `galaxy-model-and-approach.md` §1「同 id 必须同星系」要防的错误。
 *
 * 相机方位角 0 时相机在 `+X` 一侧，屏幕轴为
 * `right = (0,0,−1)`、`up = (−sinθ, cosθ, 0)`、`forward = (−cosθ, −sinθ, 0)`
 * （推导见 `GalaxyCamera`）。因此盘坐标 `(x, y, z)`（kpc，+Y 为盘法线）映射到模型空间：
 *
 * ```
 * X = −z
 * Y = −sinθ·x + cosθ·y
 * Z =  cosθ·x + sinθ·y      （+Z 指向观察者，与 Stage 一致）
 * ```
 *
 * 其中 `sinθ = axisRatio`（轴比就是倾角的余弦的余角正弦，见 `GalaxyBake.cameraFor`）。
 *
 * ## 为什么四边形朝 +Z（不逐帧转向相机）
 *
 * 与 `StarPointMesh` 同一取舍：模型摆在窗前、飞船沿视线正对目标飞，
 * 视线在整段逼近里几乎不变；侧头最大 ±20° 时四边形宽度缩到 94%，肉眼读不出。
 * 换来的是**建件之后零上传** —— 逼近过程只改实体变换。
 *
 * @param cloud 点云（`GalaxyCloudBuilder.build` 的产物，星已按光度降序）
 * @param atlas 模型图集（[GalaxyModelAtlas.compose] 的产物，只用到两块 UV）
 * @param diskRadiusM 盘半径在**米**下的渲染尺寸（逼近时盘要长到铺满整扇窗）
 * @param axisRatio 短轴 / 长轴（0–1）：必须与烘底盘时用的值**相同**
 * @param plateMarginRatio 底盘贴片里盘半径占半幅的比例（`GalaxyBake.impostor` 的 `marginRatio`）
 * @param includeDiskPlate 是否画底盘四边形。`false` = 只有星点（底盘由着色器另画，
 *   见 ADR-0022 §2.1）；此时 [atlas] 应当来自 [GalaxyModelAtlas.psfOnly]
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createGalaxyModelMeshModel(
    cloud: GalaxyCloud,
    atlas: GalaxyModelAtlas.AtlasPixels,
    diskRadiusM: Float,
    axisRatio: Double = 1.0,
    plateMarginRatio: Double = DEFAULT_PLATE_MARGIN_RATIO,
    includeDiskPlate: Boolean = true,
    approach: Boolean = false,
    trails: Boolean = false,
    referencePeak: Double? = null,
    lensStrength: Float = 0f,
    detailPlate: Boolean = false,
): MeshModel {
    require(diskRadiusM > 0f) { "盘半径必须为正，收到 $diskRadiusM" }

    val positions = ArrayList<Vector3>(cloud.stars.size * VERTICES_PER_STAR + VERTICES_PER_DISK)
    val normals = ArrayList<Vector3>(cloud.stars.size * VERTICES_PER_STAR + VERTICES_PER_DISK)
    val colors = ArrayList<Color4>(cloud.stars.size * VERTICES_PER_STAR + VERTICES_PER_DISK)
    val uvs = ArrayList<Vector2>(cloud.stars.size * VERTICES_PER_STAR + VERTICES_PER_DISK)
    val indices = ArrayList<Int>(cloud.stars.size * INDICES_PER_STAR + INDICES_PER_DISK)

    // 盘面倾角：轴比 = sinθ（见类注释的推导）。夹到 (0.02, 0.9998] 与 `GalaxyBake.cameraFor`
    // 完全一致 —— 两处取值不同就会让点云与底盘错开一个角度。
    val sinTilt = axisRatio.coerceIn(0.02, 0.9998)
    val cosTilt = cos(asin(sinTilt))
    val metersPerKpc = metersPerKpcOf(cloud, diskRadiusM)

    // 参考光度：点云已按光度降序，第一颗就是最亮的。空云时用 1 避免除零。
    val referenceFlux = (referencePeak ?: cloud.stars.firstOrNull()?.flux)?.takeIf { it > 0.0 } ?: 1.0

    // ---- 底盘面（先写：它是"面"，星点是"点"，绘制顺序无关但语义上底盘在下）----
    // GPU 底盘路（`includeDiskPlate = false`）：这一块由着色器材质所在的另一个实体画，
    // 这里不能画 —— 否则会多出一块采样 PSF 方块的四边形，叠在盘面上。
    if (includeDiskPlate) {
        val diskHalfSize = (diskRadiusM * plateMarginRatio).toFloat()
        val diskBaseIndex = positions.size
        // 顶点顺序：左下 → 右下 → 右上 → 左上（与 UV 的 (u0,v0) (u1,v0) (u1,v1) (u0,v1) 对应）
        // CPU 兜底盘也沿相同的径向曲线投影，普通盘仍只用一格。
        val grid = if (detailPlate || lensStrength > 0f) 32 else 1
        val uv = if (detailPlate) requireNotNull(atlas.detailUv) else atlas.diskUv
        // 两层都保持等距采样；轴心分辨率来自更小的物理覆盖范围。
        fun offset(t: Float): Float = diskHalfSize * (2f * t - 1f)
        for (j in 0..grid) for (i in 0..grid) {
            val u = i.toFloat() / grid
            val v = j.toFloat() / grid
            val x = offset(u)
            val y = offset(v)
            val k = RadialProjection.projectedScale(x, y, diskRadiusM, lensStrength)
            positions += Vector3(x * k, y * k, 0f)
            uvs += Vector2(uv.u0 + u * (uv.u1 - uv.u0), uv.v0 + v * (uv.v1 - uv.v0))
            normals += Vector3(0f, 0f, 1f)
            colors += Color4(1f, 1f, 1f, 1f)
            if (i < grid && j < grid) {
                val a = diskBaseIndex + j * (grid + 1) + i
                val b = a + grid + 1
                indices.addAll(listOf(a, a + 1, b + 1, a, b + 1, b))
            }
        }
    }

    // ---- 星点 ----
    val starUv = atlas.starUv
    cloud.stars.forEach { star ->
        val modelX = -star.zKpc
        val modelY = -sinTilt * star.xKpc + cosTilt * star.yKpc
        val modelZ = cosTilt * star.xKpc + sinTilt * star.yKpc
        val rawX = (modelX * metersPerKpc).toFloat()
        val rawY = (modelY * metersPerKpc).toFloat()
        val lens = RadialProjection.projectedScale(rawX, rawY, diskRadiusM, lensStrength)
        val centerX = rawX * lens
        val centerY = rawY * lens
        val rawZ = (modelZ * metersPerKpc).toFloat()
        val centerZ = if (approach) approachDepthM(rawZ) else rawZ
        // 非有限值（坏配方）直接跳过：写进网格会让整块 mesh 变成花屏
        if (!centerX.isFinite() || !centerY.isFinite() || !centerZ.isFinite()) return@forEach

        val brightness = starBrightness(star.flux, referenceFlux)
        val baseHalfSize = starSpriteHalfSizeM(brightness, diskRadiusM)
        // 边缘合并出来的团块带物理半径（kpc）：四边形要放大成一片软光，而不是一颗粒子。
        // 面积变大后按面积比压暗顶点色，总光通量才不会因为"合并成一颗"而暴涨。
        val blobHalfSize = (star.radiusKpc * metersPerKpc).toFloat() * BLOB_RADIUS_SCALE
        val halo = if (approach) StructureApproachGeometry.haloWeight(hypot(centerX, centerY) / diskRadiusM) else 0f
        val halfSize = if (approach) {
            // 星团的物理尺寸已由云层表达。将独立星点的末段亮核限制在几像素内。
            val core = diskRadiusM * (0.00059f + 0.00058f * brightness.toFloat())
            core + (diskRadiusM * 0.009f - core) * halo
        } else maxOf(baseHalfSize, blobHalfSize)
        val areaCompensation = if (approach) 1f - 0.965f * halo else (baseHalfSize / halfSize).coerceAtMost(1f)
        val intensity = starIntensity(brightness) * areaCompensation * if (trails) 1f - halo else 1f
        val color = starColorOf(star.red, star.green, star.blue, intensity) ?: return@forEach

        val baseIndex = positions.size
        // 拖迹在投影平面沿半径伸展，内端指向消失点。中心点没有径向速度。
        val length = if (trails) kotlin.math.hypot(centerX, centerY) else 0f
        val ux = if (trails && length > 1e-6f) centerX / length else 1f
        val uy = if (trails && length > 1e-6f) centerY / length else 0f
        val along = if (trails) length * 0.105f else halfSize
        val across = if (trails) halfSize * 0.55f else halfSize
        val x = if (trails) centerX - ux * along else centerX
        val y = if (trails) centerY - uy * along else centerY
        positions += Vector3(x - ux * along + uy * across, y - uy * along - ux * across, centerZ)
        positions += Vector3(x + ux * along + uy * across, y + uy * along - ux * across, centerZ)
        positions += Vector3(x + ux * along - uy * across, y + uy * along + ux * across, centerZ)
        positions += Vector3(x - ux * along - uy * across, y - uy * along + ux * across, centerZ)
        uvs += Vector2(starUv.u0, starUv.v0)
        uvs += Vector2(starUv.u1, starUv.v0)
        uvs += Vector2(starUv.u1, starUv.v1)
        uvs += Vector2(starUv.u0, starUv.v1)
        repeat(VERTICES_PER_STAR) {
            normals += Vector3(0f, 0f, 1f)
            colors += color
        }
        indices += baseIndex
        indices += baseIndex + 1
        indices += baseIndex + 2
        indices += baseIndex
        indices += baseIndex + 2
        indices += baseIndex + 3
    }

    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/**
 * 建星系模型的 mesh 资源。
 *
 * @param model [createGalaxyModelMeshModel] 的产物
 * @param diskRadiusM 盘半径（米），只用于包围盒
 * @return 可直接挂到实体上的网格资源
 */
fun createGalaxyModelMesh(model: MeshModel, diskRadiusM: Float): MeshResource =
    MeshResource.createWithMeshModel(model, galaxyModelBoundingBox(diskRadiusM), "GalaxyModel")

/**
 * 星系模型的包围盒。
 *
 * 半边取 `1.6 × 盘半径`：点云里核球星有 ±0.15 盘半径的高度、盘外还有晕，
 * 而底盘面按 `marginRatio ≈ 1.02` 放大过；1.6 倍留足余量。包围盒偏小会被渲染层
 * 当成"不在视锥内"整体剔除 —— 症状是"模型建成功、画面里什么都没有"
 * （`VoidGalaxyMeshTest` 锁过同一条）。
 *
 * @param diskRadiusM 盘半径（米）
 */
fun galaxyModelBoundingBox(diskRadiusM: Float): BoundingBox {
    val extent = diskRadiusM * GALAXY_MODEL_BOUNDING_RADIUS_SCALE
    return BoundingBox(Vector3.ZERO, Vector3(extent, extent, extent))
}

/**
 * 着色器底盘用的**单位四边形**（object 空间 ±0.5，法线 +Z）。
 *
 * ## 为什么是 ±0.5 而不是米
 *
 * 着色器按 `fragPos.xy * 2` 得到「盘半径 = 1」的归一化坐标（见
 * `editor-asset/.../galaxyDisk.glsl`），所以**盘半径由实体缩放给**：
 * `scale = 2 × diskRadiusM`。这样盘半径改变不需要重建网格，
 * 逼近过程只改变换（与 [GalaxyModelRig] 的取舍一致）。
 *
 * ## UV 是摆设
 *
 * 材质是 `ShaderGraphMaterial`（片元自己算颜色），不采样任何贴图；
 * 这里仍写标准 UV，因为 `MeshModel` 在部分平台上要求 `uv0` 与顶点数一致。
 *
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型
 */
fun createGalaxyDiskQuadMeshModel(): MeshModel = glowQuad(0.5f, 0f, 0f, 1f, 1f)

/** 复用现有图集的光核格。单独一层，远处模型尚不足以分辨时保持光点可见。 */
internal fun glowQuad(half: Float, u0: Float, v0: Float, u1: Float, v1: Float): MeshModel {
    return MeshModel(
        positions = mutableListOf(
            Vector3(-half, -half, 0f),
            Vector3(half, -half, 0f),
            Vector3(half, half, 0f),
            Vector3(-half, half, 0f),
        ),
        triangleIndices = mutableListOf(0, 1, 2, 0, 2, 3),
        normals = MutableList(4) { Vector3(0f, 0f, 1f) },
        colors = MutableList(4) { Color4(1f, 1f, 1f, 1f) },
        uv0 = mutableListOf(
            Vector2(u0, v0),
            Vector2(u1, v0),
            Vector2(u1, v1),
            Vector2(u0, v1),
        ),
    )
}

/**
 * 单位四边形的包围盒（局部空间，几何 ±0.5 再留 1.7 倍余量）。
 *
 * 实体缩放由 `TransformComponent` 承担，包围盒只需覆盖局部几何。
 *
 * ## 必须关于原点对称（2026-11-16 实测）
 *
 * 这里一度写成 `BoundingBox(ZERO, +extent)`，即 `[0, +0.85]³`，而几何是 `±0.5`
 * —— 盒子根本包不住几何，且**盒子中心落在 +0.425**。实测后果：着色器里
 * `inputs:space = "object"` 的 `fragPos` 会以盒子中心为原点交出坐标，于是
 * `fragPos.y` 整体偏 -0.425（表现为 debug 9 里 x 是正常 -0.5→+0.5、y 却整片饱和），
 * 盘面因此在屏幕上只剩一条边、中心全黑。改成对称盒后 `fragPos` 与几何一致。
 *
 * 教训：**MeshModel 的包围盒不是"随便给个非空值就行"**，它参与对象空间原点。
 *
 * 2026-11-21 复核：`BoundingBox(中心, 半尺寸)` 的第一个参数是**中心**。这里当时写成
 * `(-extent,-extent,-extent)`，盒实际落在 `(-2e..0)³`，比上面描述的情形偏得更多
 * （KB C77 / BUG-0164）。对称盒的正确写法是中心 `Vector3.ZERO`。
 */
fun galaxyDiskQuadBoundingBox(): BoundingBox {
    val extent = 0.5f * GALAXY_DISK_QUAD_BOUNDING_SCALE
    return BoundingBox(
        Vector3.ZERO,
        Vector3(extent, extent, extent),
    )
}

/**
 * 盘半径（kpc）→ 米 的换算比例。
 *
 * 模型的**物理尺寸**由渲染尺寸决定，与真实 kpc 无关（ADR-0003 §4 近真远假）：
 * 逼近到贴脸时盘要长到铺满整扇窗，所以"盘半径 = 3 m"这类渲染尺度才是唯一有意义的量。
 *
 * @param cloud 点云（给出真实盘半径）
 * @param diskRadiusM 渲染盘半径（米）
 * @return 每 kpc 多少米；盘半径为 0 的坏配方返回 0（调用方会得到零尺寸点云）
 */
fun metersPerKpcOf(cloud: GalaxyCloud, diskRadiusM: Float): Double {
    val diskRadiusKpc = cloud.diskRadiusKpc
    if (diskRadiusKpc <= 0.0) return 0.0
    return diskRadiusM / diskRadiusKpc
}

/**
 * 光度 → 归一化亮度（0–1，幂律压缩）。
 *
 * ## 为什么必须压缩
 *
 * 同一个星系里核球星与盘星的光度差 3–4 个数量级（`GalaxySampler` 按指数盘采样）。
 * 线性映射会把暗星全部压成 0、只留十几颗亮星，盘面变成"几个孤零零的点"。
 *
 * ## 为什么是幂律而不是对数
 *
 * 对数 `ln(1 + k·f)/ln(1 + k)` 在**小比值**处塌得极快：
 * `f = 1/1000` 时只有 0.01（实测），暗星等于消失。
 * 幂律 `f^(1/4)` 在同一位置给 0.18、`f = 1/100` 给 0.32、`f = 1` 给 1 ——
 * 亮暗层次保留、暗星仍然看得见，正是这一层要的效果。
 *
 * @param flux 该星的光度
 * @param referenceFlux 点云里最亮那颗的光度（必须 > 0）
 * @return 0–1
 */
fun starBrightness(flux: Double, referenceFlux: Double): Double {
    if (referenceFlux <= 0.0 || flux <= 0.0) return 0.0
    val ratio = (flux / referenceFlux).coerceIn(0.0, 1.0)
    if (!ratio.isFinite()) return 0.0
    return ratio.pow(FLUX_COMPRESSION_EXPONENT).coerceIn(0.0, 1.0)
}

/**
 * 星点四边形半边长（米）。
 *
 * 基准 [STAR_SPRITE_BASE_RATIO] × 盘半径：3 m 盘半径下是 6.6 mm，在 2.4 m 处约 0.16°，
 * 2K 窗面上约 8–10 像素 —— 与 `BodyImpostorMesh` 的行星下限同一量级，
 * 是"一眼能看出是个亮点"而不是"一块方块"的上限。
 *
 * 亮星再放大到 1.6 倍：真实星系里最亮的那些是 HII 复合体 / 超巨星，
 * 本来就比单颗星"占地方"；但不能无限放大，否则密集区会糊成一片。
 *
 * @param brightness 归一化亮度（0–1）
 * @param diskRadiusM 盘半径（米）
 */
fun starSpriteHalfSizeM(brightness: Double, diskRadiusM: Float): Float =
    (diskRadiusM * STAR_SPRITE_BASE_RATIO * (1.0 + STAR_SPRITE_BRIGHTNESS_GROWTH * brightness)).toFloat()

/**
 * 星点顶点色强度（0–1）。
 *
 * 与 [starBrightness] 分开：亮度决定"多大"，强度决定"多亮"。两者都用对数压缩后的
 * 同一个量，是为了让"大"和"亮"一致（不会出现又小又亮的怪点）。
 *
 * 下限 [STAR_MIN_INTENSITY] 而不是 0：加法混合里 0 就是不可见，
 * 而盘星的**存在感**正是这一层的意义（底盘已经有弥散光了）。
 *
 * @param brightness 归一化亮度（0–1）
 */
fun starIntensity(brightness: Double): Float =
    (STAR_MIN_INTENSITY + (1.0 - STAR_MIN_INTENSITY) * brightness).toFloat().coerceIn(0f, 1f)

/**
 * 星点顶点色：保留色相、把峰值通道压到 [intensity]。
 *
 * ## 为什么必须归一化
 *
 * `GalaxyCloudStar` 的 RGB 是**线性光**、允许 HDR（`LinearColor` 的约定）。
 * 顶点色上限是 1.0，直接写 HDR 值会被截断成白色 —— 核球里的星全部变成白点。
 * 按峰值归一之后色相不变、强度由 [intensity] 控制。
 *
 * @return 顶点色；三个通道全为 0（坏数据）时返回 `null`，调用方跳过这颗星
 */
fun starColorOf(red: Double, green: Double, blue: Double, intensity: Float): Color4? {
    val peak = maxOf(red, green, blue)
    if (!peak.isFinite() || peak <= 0.0) return null
    val safeIntensity = intensity.coerceIn(0f, 1f)
    return Color4(
        (red / peak * safeIntensity).toFloat().coerceIn(0f, 1f),
        (green / peak * safeIntensity).toFloat().coerceIn(0f, 1f),
        (blue / peak * safeIntensity).toFloat().coerceIn(0f, 1f),
        1f,
    )
}

/**
 * 星系模型在**给定观察距离**下的盘半径（米）—— 逼近动画的唯一驱动量。
 *
 * ## 为什么用距离而不是缩放
 *
 * 单眼画面里"放大"与"靠近"逐帧等价，但**视差**只有靠近才有
 * （`sky-backdrop-and-approach.md` §3.2）。所以逼近改的是实体到眼的距离，
 * 盘半径始终是同一个渲染尺寸。用缩放做逼近时真机一侧头就看得出是贴纸。
 *
 * 这里给的是"要让盘张角达到 [targetHalfAngleDegrees] 需要多近"：
 * `distance = diskRadiusM / tan(半角)`。
 *
 * @param diskRadiusM 盘半径（米）
 * @param targetHalfAngleDegrees 目标半角（度）
 * @return 观察距离（米）；目标半角非正时返回 [Double.POSITIVE_INFINITY]（调用方夹紧）
 */
fun distanceForHalfAngle(diskRadiusM: Float, targetHalfAngleDegrees: Double): Double {
    if (targetHalfAngleDegrees <= 0.0) return Double.POSITIVE_INFINITY
    val halfAngleRadians = Math.toRadians(targetHalfAngleDegrees)
    val tangent = kotlin.math.tan(halfAngleRadians)
    if (tangent <= 0.0) return Double.POSITIVE_INFINITY
    return diskRadiusM / tangent
}

/** 每颗星 4 个顶点（两个三角形拼一个四边形）。 */
private const val VERTICES_PER_STAR = 4

/** 每颗星 6 个索引。 */
private const val INDICES_PER_STAR = 6

/** 底盘面 4 个顶点。 */
private const val VERTICES_PER_DISK = 4

/** 底盘面 6 个索引。 */
private const val INDICES_PER_DISK = 6

/**
 * 星点四边形半边长相对盘半径的基准比例。
 *
 * 0.0022：3 m 盘半径 → 6.6 mm。取值的判据写在 [starSpriteHalfSizeM] 的注释里
 * （2.4 m 处约 8–10 屏幕像素）。
 */
private const val STAR_SPRITE_BASE_RATIO = 0.0022

/** 亮星的尺寸放大倍数上限（见 [starSpriteHalfSizeM]）。 */
private const val STAR_SPRITE_BRIGHTNESS_GROWTH = 0.6

/** 星点强度下限（见 [starIntensity]）。 */
private const val STAR_MIN_INTENSITY = 0.12f

/**
 * 带物理半径的团块（[GalaxyCloudStar.radiusKpc] > 0）在网格里的尺寸系数。
 *
 * 1.0 = 直接用物理半径；团块的 `radiusKpc` 已由 `GalaxyPointLod.mergeRim`
 * 取成"该格子角向弧长与径向宽度的合成半宽"，再放大会糊成一片。
 */
private const val BLOB_RADIUS_SCALE = 1.0f

/** 光度幂律压缩的指数（见 [starBrightness]）：1/4 让 1/1000 光度的星保留 0.18 的亮度。 */
private const val FLUX_COMPRESSION_EXPONENT = 0.25

/** 底盘贴片里盘半径占半幅的比例，与 `GalaxyBake.impostor` 的默认值一致。 */
const val DEFAULT_PLATE_MARGIN_RATIO = 1.02

/** 包围盒相对盘半径的倍数（见 [galaxyModelBoundingBox]）。 */
private const val GALAXY_MODEL_BOUNDING_RADIUS_SCALE = 1.6f

/** 单位四边形包围盒相对半边长的倍数（见 [galaxyDiskQuadBoundingBox]）。 */
private const val GALAXY_DISK_QUAD_BOUNDING_SCALE = 1.7f

/** 局部深度只保留近远排序和微弱立体感；相对目标中心始终在 ±0.6 m 内。 */
internal fun approachDepthM(localZ: Float): Float =
    0.6f * localZ / (1f + kotlin.math.abs(localZ))
