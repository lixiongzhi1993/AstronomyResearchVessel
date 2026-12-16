package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.DeepSkyType
import com.spacetraveler.universe.GalaxySpectrum
import com.spacetraveler.universe.NebulaSpectrum
import com.spacetraveler.universe.deepSkyTileOf
import com.spacetraveler.universe.isDeepSkyTileColorBaked
import com.spacetraveler.universe.surfaceBrightnessFactor
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * 把深空星表（星系 / 星云 / 星团 / 星系团）画成**一个 mesh、一次 draw call**。
 *
 * ## 为什么不贴图、而是几何四边形
 *
 * 与星点同一个理由（见 [StarPointMesh] 的头部注释）：舷窗内可见天区只有十几度，
 * 把深空天体烘进星空贴图会被稀释成看不见的灰雾。四边形由 GPU 光栅化，
 * 角尺寸直接由"球面上的实际张角"决定，与贴图分辨率无关。
 *
 * ## 形状按星表的形态来画
 *
 * 每个天体选 [deepSkyTileOf] 给出的图集格（旋涡画旋臂、椭圆画 `r^(1/4)` 核、
 * 行星状星云画环、星团画颗粒……），四边形在切平面里按 `MajAx / MinAx / PosAng`
 * 拉成观测到的椭圆 —— **形状来自数据，不是从类型硬编码的圆点**。
 * 贴图格画的是正面圆盘，倾斜全部由几何提供，两者相乘才是看到的样子。
 *
 * ## 尺寸做了可见性下限
 *
 * 真实的小星系长轴只有 1–2 角分，在 26 px/° 的窗面上不到 1 个像素。
 * 所以角尺寸取 `max(真实角尺寸, [MIN_HALF_ANGLE_DEG])`：
 * **这是显示约定，不是物理尺寸**。只有 M31 / M42 / 大小麦哲伦云这类大天体
 * 才会体现出真实的大小差异；上限 [MAX_HALF_ANGLE_DEG] 防止大麦哲伦云糊满半个天球。
 *
 * @param catalog 深空星表
 * @param radiusM 四边形所在球半径（米）。必须**小于**星空球半径，避免共面闪烁
 * @param brightnessScale 顶点色亮度倍数（1.0 = 星表原来的显示强度）。虚空档取
 *   `VOID_DEEP_SKY_BRIGHTNESS_SCALE`（1.6），乘完夹到 1.0 —— 只提亮暗的那些，
 *   已经接近饱和的天体不会被推成纯白
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createDeepSkyMeshModel(
    catalog: DeepSkyCatalog,
    radiusM: Float,
    brightnessScale: Float = 1f,
): MeshModel {
    val objectCount = catalog.objects.size
    val positions = ArrayList<Vector3>(objectCount * 4)
    val normals = ArrayList<Vector3>(objectCount * 4)
    val colors = ArrayList<Color4>(objectCount * 4)
    val uvs = ArrayList<Vector2>(objectCount * 4)
    val indices = ArrayList<Int>(objectCount * 6)
    val tileUsage = IntArray(DEEP_SKY_ATLAS_TILE_COUNT)

    catalog.objects.forEach { deepSky ->
        val direction = celestialDirection(deepSky.rightAscensionHours, deepSky.declinationDegrees)
        val center = direction.times(radiusM)

        // 切平面里的北 / 东方向：位置角是"从北向东量"的
        val north = northTangent(direction)
        val east = crossProduct(north, direction).normalize()
        val angleRadians = Math.toRadians((deepSky.positionAngleDegrees ?: 0f).toDouble()).toFloat()
        val majorAxis = north.times(cos(angleRadians)).plus(east.times(sin(angleRadians))).normalize()
        val minorAxis = north.times(-sin(angleRadians)).plus(east.times(cos(angleRadians))).normalize()

        // 小于分辨率的壳层不能用普通深空天体的最小尺寸放大成同款彩环。
        val shell = deepSky.type == DeepSkyType.PLANETARY_NEBULA ||
            deepSky.type == DeepSkyType.SUPERNOVA_REMNANT
        val floor = if (shell) 0.045f else MIN_HALF_ANGLE_DEG
        val halfMajorM = halfSizeMeters(deepSky.majorAxisArcmin, floor) * radiusM
        val halfMinorM = halfSizeMeters(deepSky.effectiveMinorAxisArcmin, floor) * radiusM

        val brightness =
            (displayBrightness(deepSky.magnitude) * surfaceBrightnessFactor(deepSky.surfaceBrightness) *
                brightnessScale).coerceAtMost(1f)
        // 形态图集：不同天体取不同的格，所以 UV 不再统一是 0–1
        val tileIndex = deepSkyTileOf(deepSky)
        // 色度：烘了色的格（星系 / 四种星云）由贴图逐像素承担，顶点色只给亮度；
        // 其余格（弥散辉光 / 星团颗粒）仍由类型 tint 承担。见 `DeepSkyTileColor.kt`。
        val color =
            if (isDeepSkyTileColorBaked(tileIndex)) {
                Color4(brightness, brightness, brightness, 1f)
            } else {
                val tint = NebulaSpectrum.displayColorOf(deepSky.type)
                Color4(
                    tint.first * brightness,
                    tint.second * brightness,
                    tint.third * brightness,
                    1f,
                )
            }
        // 四边形朝球心：从房间内部任何角度看都是正面
        val normal = direction.times(-1f)

        val tileRect = deepSkyTileUvRect(tileIndex)
        tileUsage[tileIndex]++

        val baseIndex = positions.size
        positions += center.plus(majorAxis.times(-halfMajorM)).plus(minorAxis.times(-halfMinorM))
        positions += center.plus(majorAxis.times(halfMajorM)).plus(minorAxis.times(-halfMinorM))
        positions += center.plus(majorAxis.times(halfMajorM)).plus(minorAxis.times(halfMinorM))
        positions += center.plus(majorAxis.times(-halfMajorM)).plus(minorAxis.times(halfMinorM))

        repeat(4) {
            normals += normal
            colors += color
        }
        // UV 顺序与上面的顶点顺序一一对应
        uvs += Vector2(tileRect.u0, tileRect.v1)
        uvs += Vector2(tileRect.u1, tileRect.v1)
        uvs += Vector2(tileRect.u1, tileRect.v0)
        uvs += Vector2(tileRect.u0, tileRect.v0)

        indices += baseIndex
        indices += baseIndex + 1
        indices += baseIndex + 2
        indices += baseIndex
        indices += baseIndex + 2
        indices += baseIndex + 3
    }

    Log.i(
        TAG_DEEP_SKY_MESH,
        "DEEP-SKY: 网格 ${catalog.objects.size} 个天体，图集使用 " +
            tileUsage.withIndex().filter { it.value > 0 }.joinToString(" ") { "${it.index}:${it.value}" },
    )
    Log.i(TAG_DEEP_SKY_MESH, "DEEP-SKY: 星云配色（按发射线） ${NebulaSpectrum.describePalette()}")
    Log.i(TAG_DEEP_SKY_MESH, "DEEP-SKY: 星系配色（恒星族） ${GalaxySpectrum.describePalette()}")

    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/**
 * 建深空天体的 mesh 资源。
 *
 * @param radiusM 天体所在球半径（米）；建议取星空球半径的 0.99 左右
 * @param brightnessScale 顶点色亮度倍数；见 [createDeepSkyMeshModel]
 */
fun createDeepSkyMesh(
    catalog: DeepSkyCatalog,
    radiusM: Float,
    brightnessScale: Float = 1f,
): MeshResource {
    val model = createDeepSkyMeshModel(catalog, radiusM, brightnessScale)
    return MeshResource.createWithMeshModel(model, deepSkyBoundingBox(radiusM), "DeepSky")
}

/**
 * 深空层的包围盒。
 *
 * 深空四边形最大半角 12°，最远顶点到 `tan(12°) ≈ 0.21` 倍半径之外；这里直接取整球，
 * 偏大只影响视锥剔除、不影响绘制。
 *
 * 盒心必须是实体原点（`BoundingBox(中心, 半尺寸)` 的第一个参数是中心，见 KB C77 /
 * BUG-0164）；旧写法把 `(-r,-r,-r)` 当中心，盒落到 `(-2r..0)³`。
 *
 * @param radiusM 深空层球半径（米）
 */
fun deepSkyBoundingBox(radiusM: Float): BoundingBox =
    BoundingBox(
        Vector3.ZERO,
        Vector3(radiusM, radiusM, radiusM),
    )

/**
 * 视星等 → 显示强度（0–1）。
 *
 * **不是物理换算**，是为了"在舷窗里能同时看到 M31 和 12 等的背景星系"而做的显示映射：
 *
 * | 星等 | 强度 |
 * | --- | --- |
 * | 0 | ≈ 0.87 |
 * | 6 | ≈ 0.66 |
 * | 10 | ≈ 0.40 |
 * | 12 | ≈ 0.10 |
 *
 * 真实的辐照度差是 `2.512^12 ≈ 6 万倍`，照搬会让除 M31 之外的天体全部不可见。
 * 映射用 `((12 − m)/12)^0.65` 压缩，再乘一个基础项，保证 12 等也留一点微光。
 *
 * @param magnitude 视星等；`null`（星表未记录）按 9.0 等处理，避免既看不到又排在最暗
 */
internal fun displayBrightness(magnitude: Float?): Float {
    val effective = magnitude ?: UNKNOWN_MAGNITUDE_FALLBACK
    val normalized = ((MAGNITUDE_LIMIT_FOR_DISPLAY - effective) / MAGNITUDE_LIMIT_FOR_DISPLAY).coerceIn(0f, 1f)
    return (BRIGHTNESS_FLOOR + BRIGHTNESS_RANGE * normalized.pow(BRIGHTNESS_GAMMA)).coerceIn(0f, 1f)
}

/**
 * 角尺寸 → 四边形的**半边长比例**（相对于球半径）。
 *
 * 用 `tan()` 而不是弧度近似：大麦哲伦云这类 5° 量级的天体，
 * 小角近似会让它明显偏小。
 *
 * @param diameterArcmin 视直径（角分）
 * @return `tan(半角)`，乘以球半径就是半边长的米数
 */
internal fun halfSizeMeters(diameterArcmin: Float, minimum: Float = MIN_HALF_ANGLE_DEG): Float {
    val halfAngleDegrees = (diameterArcmin / 60f / 2f).coerceIn(minimum, MAX_HALF_ANGLE_DEG)
    return tan(Math.toRadians(halfAngleDegrees.toDouble())).toFloat()
}

/**
 * 赤纬增加方向的单位切向量（"北"）。
 *
 * @param direction 单位方向（天球 → Stage 坐标）
 * @return 与该方向垂直、指向北天极一侧的单位向量；在天极附近退化时退回 +X
 */
private fun northTangent(direction: Vector3): Vector3 {
    val pole = Vector3(0f, 1f, 0f)
    val projected = pole.minus(direction.times(dot(pole, direction)))
    return if (projected.length() < NORTH_TANGENT_EPSILON) Vector3(1f, 0f, 0f) else projected.normalize()
}

/** 点积（SDK `Vector3` 的静态方法签名不明确，这里自己实现）。 */
private fun dot(a: Vector3, b: Vector3): Float = a.x * b.x + a.y * b.y + a.z * b.z

/** 叉积（右手系）。 */
private fun crossProduct(a: Vector3, b: Vector3): Vector3 =
    Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x,
    )

/** 顶点色的基础强度：12 等也有微光，不会因为"太暗"而完全消失。 */
private const val BRIGHTNESS_FLOOR = 0.08f

/** 顶点色随亮度增长的幅度。 */
private const val BRIGHTNESS_RANGE = 0.79f

/** 亮度压缩指数：小于 1 让中等亮度的天体不至于黑掉。 */
private const val BRIGHTNESS_GAMMA = 0.65f

/** 显示映射的星等上限：12 等。与生成脚本的筛选阈值一致。 */
private const val MAGNITUDE_LIMIT_FOR_DISPLAY = 12f

/** 星表没有星等时的替代值（9 等：暗但可见）。 */
private const val UNKNOWN_MAGNITUDE_FALLBACK = 9f

/**
 * 四边形**半角**下限（度）。
 *
 * 0.11° ≈ 26 px/° 视场下 5.7 个屏幕像素（全宽 11 px）：
 * 再小就会被光栅化漏掉，再大则小星系会看起来一样大。
 */
private const val MIN_HALF_ANGLE_DEG = 0.11f

/**
 * 四边形**半角**上限（度）。
 *
 * 12°：大麦哲伦云（646′ ≈ 10.8° 全宽）刚好放得下，
 * 再大就会糊住整扇窗、盖掉恒星。
 */
private const val MAX_HALF_ANGLE_DEG = 12f

/** 天极附近"北"切向量退化阈值。 */
private const val NORTH_TANGENT_EPSILON = 1e-4f

/** 深空网格的日志标签（与全局 TAG 一致，便于 `adb logcat -s SpaceTraveler` 过滤）。 */
private const val TAG_DEEP_SKY_MESH = "SpaceTraveler"
