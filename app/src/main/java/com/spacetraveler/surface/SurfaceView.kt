package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.WindowViewport
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 一次「窗内投影」的结果：一张**窗面图像** + 几个可判定的读数。
 *
 * ## 为什么是图像而不是网格
 *
 * 平台每帧能重写的顶点预算只有约 700 个（`landing-and-terrain.md` §6.1：`replace` ≈ 11.5 ms/1000 顶点），
 * 而"看得见地表放大"需要的像素级细节远多于 700 个顶点能表达的。
 * 贴图走的另一条路径：一张 144×96 的位图是 **13,824 个采样点**，
 * `TextureResource.create` 的成本与像素数几乎无关（对象成本），所以这才是能进帧预算的载体。
 *
 * @param widthPx 宽（纹素）
 * @param heightPx 高（纹素）
 * @param argb 逐像素 ARGB（0xAARRGGBB）。未命中地表（地平线以上）的像素 alpha = 0
 * @param hitPixelCount 命中地表（看得见地表）的像素数
 * @param texelGroundSizeM 窗心处**一个纹素**覆盖的地表米数。这个数随高度下降而变小，
 *   它就是"地表在放大"的量化读数
 * @param windowGroundSpanM 整扇窗覆盖的地表水平跨度（米）= 窗心纹素地距 × 宽纹素数
 */
class SurfaceViewImage(
    val widthPx: Int,
    val heightPx: Int,
    val argb: IntArray,
    val hitPixelCount: Int,
    val texelGroundSizeM: Double,
    val windowGroundSpanM: Double,
) {
    init {
        require(widthPx > 0 && heightPx > 0) { "图像尺寸必须为正：${widthPx}x$heightPx" }
        require(argb.size == widthPx * heightPx) {
            "像素数必须等于 ${widthPx * heightPx}，收到 ${argb.size}"
        }
        require(hitPixelCount in 0..argb.size) { "命中像素数越界：$hitPixelCount" }
    }

    /** 整扇窗是否**全部**落在天体可见圆面内。 */
    val isFullyCovered: Boolean get() = hitPixelCount == argb.size

    /** 命中所占比例（0–1），日志用。 */
    val coverage: Float get() = hitPixelCount.toFloat() / argb.size

    /** 一行说明，用于 `SURFACE-VIEW` 日志。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "%dx%d 覆盖=%.1f%% 纹素地距=%.1fm 窗跨=%.1fm",
            widthPx,
            heightPx,
            coverage * 100f,
            texelGroundSizeM,
            windowGroundSpanM,
        )
}

/**
 * 射线与**平均球面**的交点。
 *
 * @param surfaceNormal 交点处的表面单位法线（Stage 坐标，指向天外）
 * @param distanceM 眼睛到交点的距离（米）
 */
class SurfaceRayHit(
    val surfaceNormal: DoubleVec3,
    val distanceM: Double,
)

/**
 * 一条射线的**命中样本**：光栅器逐纹素复用同一个实例，避免每像素建对象。
 *
 * ## 为什么是可变类
 *
 * T2 光栅化每次要跑 7,552 个纹素，每个纹素都要把"表面法线 + 射线 + 纹素地距"
 * 交给 painter。用不可变数据类意味着每像素 2 个对象 + painter 内部十几个中间向量，
 * 模拟器实测每帧 GC 12 MB（见 [com.spacetraveler.math.MutableLinearRgb] 的说明）。
 *
 * ## 使用约束
 *
 * - 只在**单线程**的光栅循环里复用；**不要**存进任何容器或跨帧使用。
 * - painter 只读不写（写只由 [SurfaceViewRasterizer] 做）。
 */
class SurfaceSample {

    /** 命中点表面单位法线的 X 分量（Stage 坐标） */
    var normalX: Double = 0.0

    /** 同上，Y 分量 */
    var normalY: Double = 0.0

    /** 同上，Z 分量 */
    var normalZ: Double = 0.0

    /** 从眼睛出发的单位射线 X 分量（Stage） */
    var rayX: Double = 0.0

    /** 同上，Y 分量 */
    var rayY: Double = 0.0

    /** 同上，Z 分量 */
    var rayZ: Double = 0.0

    /** 该纹素覆盖的地表米数（**物理米**，已按入射角拉伸） */
    var texelGroundM: Double = 0.0

    /** 眼睛到命中点的距离（米） */
    var distanceM: Double = 0.0

    /**
     * 这一帧的**天气演化时间**（秒，单调递增，来自 `System.nanoTime()`）。
     *
     * 只有需要时间演化的配方（气巨 / 冰巨的 [com.spacetraveler.atmosphere.GasGiantWeather]）
     * 会读它；岩质行星不看。由 [SurfaceViewRasterizer.SliceJob] 在**建任务时**写死一次 ——
     * 分片任务跨多帧，时间必须冻结在"这张图的时刻"，否则片与片之间会断层。
     */
    var timeSeconds: Double = 0.0

    /** 一次性写入命中几何（光栅器内部用）。 */
    fun setHit(normalX: Double, normalY: Double, normalZ: Double, distanceM: Double) {
        this.normalX = normalX
        this.normalY = normalY
        this.normalZ = normalZ
        this.distanceM = distanceM
    }

    /** 一次性写入射线与纹素地距（光栅器内部用）。 */
    fun setRay(rayX: Double, rayY: Double, rayZ: Double, texelGroundM: Double) {
        this.rayX = rayX
        this.rayY = rayY
        this.rayZ = rayZ
        this.texelGroundM = texelGroundM
    }
}

/**
 * 「窗外那块地表长什么样」的唯一接口。
 *
 * 光栅器只负责"每条射线打到球面哪一点、离多远"，具体颜色交给实现：
 * 岩质行星用 [TerrainSurfacePainter]、气巨用 [GasGiantSurfacePainter]、
 * 恒星用 `star/PhotosphereSurfacePainter`。
 */
interface SurfaceViewPainter {

    /** 天体半径（米）。光栅器用它判断命中，所以必须与画出来的是同一颗球。 */
    val radiusM: Double

    /**
     * 眼睛到天体**中心**的距离（米）。
     *
     * 必须与 [radiusM] 是同一次物理读数：`asin(radiusM / eyeDistanceM)` 就是物理半角，
     * 两者取自不同的时间点会让"地平线"与"球面位置"互相矛盾。
     */
    val eyeDistanceM: Double

    /**
     * 从眼睛指向天体中心的单位方向（**天球坐标**）。
     *
     * 光栅器要用它算每条射线的偏角 ψ，所以它必须由**组合根**按天球方向给出，
     * 不能由 painter 自己猜（天体在窗里的位置与窗的朝向无关）。
     *
     * ## 为什么是天球坐标而不是 Stage
     *
     * `SurfaceViewRasterizer.render` 的调用方（`PortholeSpace.showSurfaceView`）会把
     * 眼位与窗面一起换到天球坐标再光栅化，这样**转向**才会改变射线与球心的夹角
     * （旧实现留在 Stage，整窗永远糊满地表，见 `SkyFrameGeometry` 的类注释）。
     * 所以本方向与本坐标系必须与传入的 [WindowViewport] 一致。
     */
    val centerDirectionUnit: DoubleVec3

    /**
     * **渲染尺度 → 物理尺度**的换算系数（默认 1.0）。
     *
     * ## 什么时候不等于 1
     *
     * 近域为了让球面停在窗外、又不越出天球壳，会用 `CelestialDepthCompression`
     * 把球心推远、半径同比缩小（`R_c = sinθ · d_c`）。此时光栅器的几何（[radiusM] /
     * [eyeDistanceM]）是**渲染米**，而带限门槛（地形最细特征 2.5 km、米粒 1000 km）
     * 是**物理米**：不换算的话，"离地 5 km"会被当成"离地 5 渲染米"，
     * 细节会在错误的距离上淡入淡出。
     *
     * 换算系数 = `物理半径 / 渲染半径`。两个视角下张角相同，所以角度推导不必改。
     */
    val texelToPhysicalScale: Double get() = 1.0

    /**
     * 命中点的表面颜色，**写进复用容器**（热循环的唯一入口）。
     *
     * @param sample 命中样本（只读；光栅器逐纹素复用同一实例）
     * @param out 写入线性 RGB（0–1）；调用方复用同一实例，不要保存引用
     */
    fun colorInto(sample: SurfaceSample, out: MutableLinearRgb)

    /**
     * 射线**未命中地表**（地平线以上）时该画什么。
     *
     * ## 为什么需要它
     *
     * 光栅器命中地表才写像素，未命中一律透明 —— 这在远处没问题（背后有真实星空层），
     * 但贴到地表时"向上看"会得到一片**透明**：近地世界还没有远景层，
     * 玩家会以为窗外漏了。填一层大气渐变后，至少"地面 + 天空"是连续的。
     *
     * ## 什么时候返回 `false`
     *
     * 无大气的天体：天上应该是星空，填成纯黑会把真实星空层盖掉。
     * 所以只有"有大气的岩质 / 气巨"才填，其余保持透明。
     *
     * @param rayX 从眼睛出发的单位射线 X 分量（与 `colorInto` 收到的射线同一坐标系）
     * @param rayY 同上，Y 分量
     * @param rayZ 同上，Z 分量
     * @param out 写入线性 RGB（0–1）
     * @param timeSeconds 天气演化时间（秒）；只有气巨 / 冰巨会读它
     * @return `true` = 已写入（该像素不透明）；`false` = 保持透明
     */
    fun skyColorInto(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        out: MutableLinearRgb,
        timeSeconds: Double = 0.0,
    ): Boolean = false

    /**
     * 命中点的表面颜色（**会分配对象**的便利版本）。
     *
     * 只给单测 / 离线预览 / 文档示例用；运行时的光栅循环一律走 [colorInto]。
     *
     * @param hit 射线与平均球面的交点
     * @param rayUnit 从眼睛出发的单位射线（Stage）
     * @param texelGroundM 该纹素覆盖的地表米数
     * @return 线性 RGB 颜色
     */
    fun colorAt(hit: SurfaceRayHit, rayUnit: DoubleVec3, texelGroundM: Double): LinearRgb {
        val sample = SurfaceSample()
        sample.setHit(hit.surfaceNormal.x, hit.surfaceNormal.y, hit.surfaceNormal.z, hit.distanceM)
        sample.setRay(rayUnit.x, rayUnit.y, rayUnit.z, texelGroundM)
        val out = MutableLinearRgb()
        colorInto(sample, out)
        return out.toLinearRgb()
    }
}

/**
 * 射线与球面求交 + 把"屏幕角"换算成"地表角"。
 *
 * ## 数学（这是 T2 的核心，也是"地表会放大"的来源）
 *
 * 记眼睛到球心距离 `d`、球半径 `R`、物理半角 `sinθ = R/d`。
 * 一条与"眼 → 球心"夹角为 `ψ` 的射线，其到球心的垂距是 `b = d·sinψ`；
 * 命中点处表面法线与"指向眼睛的方向"的夹角 `β` 满足 `sinβ = b/R = sinψ / sinθ`。
 * 而在球心看，命中点相对**次观察点**的地表角 `α = β − ψ`（三角形外角）。
 *
 * 为什么要 `α` 而不是直接按 `ψ` 贴图：
 *
 * - `ψ` 是**屏幕**角，`α` 才是**地表**角。同一块地表在 1000 km 高与 5 m 高占的屏幕角差 5 个数量级，
 *   只有按 `α` 采样，纹素才对得上地表，特征才会随下降而变大；
 * - `α` 在地平线处趋于 `90° − θ`（真实地平距角），所以"地平线在画面里向下弯"是算出来的，不是画的。
 *
 * 参考：球面地平线的解析式（Ray–sphere intersection + 地平线剔除）是公开教科书内容，
 * 公开实现可对照 CesiumJS 的 `EllipsoidalOccluder`（Apache-2.0，仅作核对，未移植代码）。
 */
object SurfaceRaycast {

    /** 单位化的安全阈值：低于它认为射线与轴完全重合（退化，取轴的垂直任意方向即可）。 */
    private const val AXIS_PARALLEL_EPSILON = 1e-14

    /**
     * 求射线与平均球面的交点。
     *
     * @param rayUnit 从眼睛出发的单位射线（Stage）
     * @param toCenterUnit 从眼睛指向球心的单位方向（Stage）
     * @param eyeDistanceM 眼睛到球心的距离（米）；必须 > [radiusM]
     * @param radiusM 球半径（米）
     * @return 交点；射线在**地平线以上**（或眼睛已在球内）时返回 `null`
     */
    fun hit(
        rayUnit: DoubleVec3,
        toCenterUnit: DoubleVec3,
        eyeDistanceM: Double,
        radiusM: Double,
    ): SurfaceRayHit? {
        val sample = SurfaceSample()
        val hit = hitInto(
            rayX = rayUnit.x,
            rayY = rayUnit.y,
            rayZ = rayUnit.z,
            toCenterX = toCenterUnit.x,
            toCenterY = toCenterUnit.y,
            toCenterZ = toCenterUnit.z,
            eyeDistanceM = eyeDistanceM,
            radiusM = radiusM,
            out = sample,
        )
        if (!hit) return null
        return SurfaceRayHit(
            surfaceNormal = DoubleVec3(sample.normalX, sample.normalY, sample.normalZ),
            distanceM = sample.distanceM,
        )
    }

    /**
     * 射线是否打得到这颗平均球面（**只看可见性，不算交点法线**）。
     *
     * 与 [hitInto] 的判据逐条一致，但跳过命中的法线 / 地表角推导 —— 只回答"看得到 / 看不到"。
     * 抗锯齿的覆盖率统计要对一个纹素做几十次可见性询问（见 `SurfaceViewRasterizer`），
     * 用 [hitInto] 会顺带算一整套三角函数，白花三倍时间。
     *
     * @param rayX/Y/Z 从眼睛出发的单位射线
     * @param toCenterX/Y/Z 眼睛 → 球心的单位方向
     * @param eyeDistanceM 眼睛到球心（米）
     * @param radiusM 球半径（米）
     * @return `true` = 该方向看得到球面
     */
    @Suppress("LongParameterList")
    fun isSurfaceVisibleInto(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        toCenterX: Double,
        toCenterY: Double,
        toCenterZ: Double,
        eyeDistanceM: Double,
        radiusM: Double,
    ): Boolean {
        if (!(eyeDistanceM > radiusM)) return false
        if (!radiusM.isFinite() || !eyeDistanceM.isFinite()) return false
        val sinTheta = (radiusM / eyeDistanceM).coerceIn(0.0, 1.0)
        val cosPsi = (rayX * toCenterX + rayY * toCenterY + rayZ * toCenterZ).coerceIn(-1.0, 1.0)
        // 与 hitInto 同一条：ψ ≥ 90° 一定在可见球冠之外
        if (cosPsi <= 0.0) return false
        val sinPsiSquared = (1.0 - cosPsi * cosPsi).coerceAtLeast(0.0)
        // 相切算地平线以上（面积为零）
        if (sinPsiSquared >= sinTheta * sinTheta) return false
        val discriminant = radiusM * radiusM - eyeDistanceM * eyeDistanceM * sinPsiSquared
        if (discriminant < 0.0) return false
        return eyeDistanceM * cosPsi - sqrt(discriminant) > 0.0
    }

    /**
     * [hit] 的**零分配版本**：射线、球心方向、输出全部走标量 / 复用容器。
     *
     * 数学与 [hit] 逐位相同（[hit] 就是转发到这里）。热循环里每纹素省下约 10 个
     * `DoubleVec3`。
     *
     * @param rayX/Y/Z 从眼睛出发的单位射线（Stage）
     * @param toCenterX/Y/Z 从眼睛指向球心的单位方向（Stage）
     * @param eyeDistanceM 眼睛到球心的距离（米）；必须 > [radiusM]
     * @param radiusM 球半径（米）
     * @param out 命中时写入表面单位法线与距离（复用容器，调用方自备）
     * @return 命中返回 `true`；射线在**地平线以上**（或眼睛已在球内）返回 `false`
     */
    @Suppress("LongParameterList")
    fun hitInto(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        toCenterX: Double,
        toCenterY: Double,
        toCenterZ: Double,
        eyeDistanceM: Double,
        radiusM: Double,
        out: SurfaceSample,
    ): Boolean {
        if (!(eyeDistanceM > radiusM)) return false
        if (!radiusM.isFinite() || !eyeDistanceM.isFinite()) return false

        val sinTheta = (radiusM / eyeDistanceM).coerceIn(0.0, 1.0)
        val cosPsi = (rayX * toCenterX + rayY * toCenterY + rayZ * toCenterZ).coerceIn(-1.0, 1.0)
        // ψ ≥ 90°：射线已经转到"背离球心"的一侧，一定在可见球冠之外。
        // 必须显式判这一条：`sinψ ≥ sinθ` 只在 ψ ∈ [0°, 90°] 上单调，
        // 过了 90° 之后 sinψ 反而下降，于是"向上看"的射线会被误判为命中地表
        // （2026-11-03 实测：贴地 5 m、窗口水平朝前时，上半窗被整片填成地表）。
        if (cosPsi <= 0.0) return false
        val sinPsiSquared = (1.0 - cosPsi * cosPsi).coerceAtLeast(0.0)
        // 相切也算"地平线以上"：那一圈的面积为零，画出来只会是一条锯齿
        if (sinPsiSquared >= sinTheta * sinTheta) return false

        val sinPsi = sqrt(sinPsiSquared)
        val bSquared = eyeDistanceM * eyeDistanceM * sinPsiSquared
        val discriminant = radiusM * radiusM - bSquared
        if (discriminant < 0.0) return false
        val distanceM = eyeDistanceM * cosPsi - sqrt(discriminant)
        if (!distanceM.isFinite() || distanceM <= 0.0) return false

        val beta = asin((sinPsi / sinTheta).coerceIn(0.0, 1.0))
        val psi = acos(cosPsi)
        val alpha = beta - psi

        // 次观察点的法线指向眼睛，即 −toCenter；沿射线方位偏转 α 即命中点的法线
        val nadirX = -toCenterX
        val nadirY = -toCenterY
        val nadirZ = -toCenterZ
        val perpendicularX = rayX - toCenterX * cosPsi
        val perpendicularY = rayY - toCenterY * cosPsi
        val perpendicularZ = rayZ - toCenterZ * cosPsi
        val perpendicularLengthSquared =
            perpendicularX * perpendicularX + perpendicularY * perpendicularY +
                perpendicularZ * perpendicularZ
        if (perpendicularLengthSquared < AXIS_PARALLEL_EPSILON) {
            out.setHit(nadirX, nadirY, nadirZ, distanceM)
            return true
        }
        val perpendicularLength = sqrt(perpendicularLengthSquared)
        val unitPerpendicularX = perpendicularX / perpendicularLength
        val unitPerpendicularY = perpendicularY / perpendicularLength
        val unitPerpendicularZ = perpendicularZ / perpendicularLength
        val cosAlpha = cos(alpha)
        val sinAlpha = sin(alpha)
        val normalX = nadirX * cosAlpha + unitPerpendicularX * sinAlpha
        val normalY = nadirY * cosAlpha + unitPerpendicularY * sinAlpha
        val normalZ = nadirZ * cosAlpha + unitPerpendicularZ * sinAlpha
        val normalLength = sqrt(normalX * normalX + normalY * normalY + normalZ * normalZ)
        if (normalLength < AXIS_PARALLEL_EPSILON) {
            // 与 DoubleVec3.normalized() 一致：零向量返回零向量
            out.setHit(0.0, 0.0, 0.0, distanceM)
        } else {
            out.setHit(normalX / normalLength, normalY / normalLength, normalZ / normalLength, distanceM)
        }
        return true
    }
}

/**
 * 把一扇窗的每个纹素**光栅化成一条射线**，交给 [SurfaceViewPainter] 上色。
 *
 * ## 为什么在 CPU 上做
 *
 * 平台没有 `CameraComponent`、没有离屏渲染、`ShaderGraphMaterial` 只能从 `.bundle` 读
 * （`universe-visuals.md` §1.1，aar 全类名核对过）。所以"每个像素朝哪看"必须在 CPU 上算，
 * 结果只能以**贴图**形式交给 GPU。这与真实图形管线里的"屏幕空间投影"是同一件事，
 * 只是把片元阶段搬到了 Kotlin 里。
 *
 * ## 图像方向
 *
 * 位图第 0 行是**顶部**，而 [WindowViewport.planePointAt] 的 `v = 1` 是上边缘，
 * 所以这里把行号翻成 `v = 1 − (row + 0.5)/height`。贴图自身的 `v` 方向没有文档
 * （见 `universe-visuals.md` 的图集踩坑记录），若实测上下颠倒，只改这一个地方。
 */
object SurfaceViewRasterizer {

    /** 纹素在掠射角下的最大拉伸倍数：再大就认为该像素只是地平线边缘，按上限截断。 */
    private const val MAX_GRAZING_STRETCH = 12.0

    /**
     * 一次可**分帧推进**的窗面光栅化任务。
     *
     * ## 为什么需要它（BUG-0065 §9 未决项 1）
     *
     * 一扇窗整幅光栅化在模拟器上要 130–270 ms，远超真机 13.9 ms 的帧预算。
     * 帧预算（`SURFACE_VIEW_FRAME_BUDGET_NANOS`）只能限制"一帧画几扇"，
     * **限制不了单扇本身的成本**。分片把这 130–270 ms 摊到 N 帧上，
     * 让单帧成本降到 1/N。
     *
     * ## 期间画面是"冻结快照"
     *
     * 任务一创建就固定住 [eyeM] / [viewport] / [painter]。分片跑完之前不换参数 ——
     * 否则不同片来自不同时刻的几何，拼起来会看到错位（船在动时尤其明显）。
     * 代价是这张图的时刻比当前帧早 N 帧，所以**只适合贴表面这类近距低速场景**
     * （T2 本来就是 200 ms 抽帧）。
     *
     * ## 生命周期
     *
     * [renderNextSlice] 每次推进一片；[isComplete] 为真后调 [finish] 拿结果。
     * 中途放弃（窗休眠 / 天体换了）直接丢弃实例即可，没有需要释放的原生资源。
     */
    class SliceJob(
        private val eyeM: DoubleVec3,
        private val viewport: WindowViewport,
        private val painter: SurfaceViewPainter,
        val widthPx: Int,
        val heightPx: Int,
        private val timeSeconds: Double = 0.0,
    ) {
        /** 逐像素 ARGB；未完成时只有已渲染过的行有意义。 */
        private val pixels = IntArray(widthPx * heightPx)

        /** 地 / 天掩码（1 = 命中地表），羽化阶段要整幅都齐了才算得出边界。 */
        private val hitMask = ByteArray(widthPx * heightPx)

        /** 逐纹素复用的样本与颜色：热循环里不建对象。 */
        private val sample = SurfaceSample()
        private val color = MutableLinearRgb()

        /** 一个纹素的角宽（小角近似）。退化摆位时不可用，[degenerate] 会把它挡在前面。 */
        private val angularTexelRad: Double

        /** 渲染米 → 物理米（见 `SurfaceViewPainter.texelToPhysicalScale`）。 */
        private val texelScale: Double = painter.texelToPhysicalScale

        /** 眼到天体中心的渲染米距离与单位方向。 */
        private val eyeDistanceM: Double = painter.eyeDistanceM
        private val centerDirection: DoubleVec3 = painter.centerDirectionUnit

        /**
         * 退化摆位（眼贴窗 / 眼在天体内）：整幅全透明，[finish] 的读数按 0 返回。
         *
         * 这两种情形原实现都是**提前返回**，不可能写出任何像素，所以直接把行游标推到末尾。
         */
        private val degenerate: Boolean

        /** 下一片要渲染的起始行（0 = 顶部）。 */
        private var nextRow = 0

        /** 已命中地表的纹素数（跨片累加）。 */
        private var hitPixelCount = 0

        /** 窗心纹素的地表米数；中心像素未命中时保持 0，由 [finish] 兜底。 */
        private var centerTexelGroundM = 0.0

        init {
            require(widthPx > 0 && heightPx > 0) { "图像尺寸必须为正：${widthPx}x$heightPx" }
            // 时间在**建任务时**冻结：分片跨多帧跑，若逐片取当前时刻，
            // 上半张与下半张会来自不同时刻，云在接缝处断层（贴地低速时尤其明显）。
            sample.timeSeconds = timeSeconds
            val windowDistanceM = (viewport.centerM - eyeM).length()
            val tooClose = windowDistanceM <= MIN_WINDOW_DISTANCE_M
            val insideBody = !(eyeDistanceM > painter.radiusM)
            degenerate = tooClose || insideBody
            angularTexelRad =
                if (tooClose) {
                    0.0
                } else {
                    2.0 * viewport.halfWidthM / windowDistanceM / widthPx
                }
            if (degenerate) nextRow = heightPx
        }

        /** 是否所有行都渲染完了（可以 [finish]）。 */
        val isComplete: Boolean get() = nextRow >= heightPx

        /** 是否一行都还没画（用于日志区分"新开"与"接着画"）。 */
        val hasRenderedRows: Boolean get() = nextRow > 0

        /** 已渲染比例（0–1），给日志读数用。 */
        val progressFraction: Double get() = nextRow.toDouble() / heightPx

        /**
         * 渲染下一片：从 [nextRow] 开始**逐行**往下画，直到画完或到 [deadlineNanos]。
         *
         * ## 为什么改成按行判截止（2026-12-11 真机）
         *
         * 旧实现每片固定 `height / SURFACE_VIEW_SLICE_COUNT` 行（64 px 窗面 = 8 行 = 512 纹素），
         * 于是一片就是一个不可分割的计时单位。低空（600–1500 m）参与的高度频带变多，
         * 单片实测 **26–30 ms**，已经超过当时的帧预算（25 ms）；
         * 而预算检查发生在**开始下一片之前**，它限制不了"这一片本身就超预算"，
         * 真机表现为每 0.5 s 一次 44 ms 的卡顿（帧体 p95）。
         *
         * 按行判之后预算是真正的**上界**：单帧最多超出一行（64 纹素 ≈ 3 ms）。
         *
         * **至少画一行**：否则"截止时间已过"的调用永远不推进，`isComplete` 永假。
         *
         * @param deadlineNanos 本帧允许画到的时刻（`System.nanoTime()` 口径）；
         *   默认 `Long.MAX_VALUE` = 一片画完整幅（离线渲染与单测用）
         */
        fun renderNextSlice(deadlineNanos: Long = Long.MAX_VALUE) {
            if (degenerate) return
            if (nextRow >= heightPx) return
            val centerRow = heightPx / 2
            val centerColumn = widthPx / 2
            val centerX = viewport.centerM.x
            val centerY = viewport.centerM.y
            val centerZ = viewport.centerM.z
            val rightX = viewport.rightAxis.x
            val rightY = viewport.rightAxis.y
            val rightZ = viewport.rightAxis.z
            val upX = viewport.upAxis.x
            val upY = viewport.upAxis.y
            val upZ = viewport.upAxis.z
            val eyeX = eyeM.x
            val eyeY = eyeM.y
            val eyeZ = eyeM.z
            val centerDirectionX = centerDirection.x
            val centerDirectionY = centerDirection.y
            val centerDirectionZ = centerDirection.z
            // 逐行画：**行**是截止时间的最小单位（见方法注释）。
            for (row in nextRow until heightPx) {
                // 行号 0 = 图像顶部；窗面 v = 1 = 上边缘
                val v = 1.0 - (row + 0.5) / heightPx
                val upOffset = (2.0 * v - 1.0) * viewport.halfHeightM
                for (column in 0 until widthPx) {
                    val u = (column + 0.5) / widthPx
                    val rightOffset = (2.0 * u - 1.0) * viewport.halfWidthM
                    // 射线 = normalize(窗面点 − 眼)，与 WindowViewport.planePointAt 同一个几何
                    val pointX = centerX + rightX * rightOffset + upX * upOffset
                    val pointY = centerY + rightY * rightOffset + upY * upOffset
                    val pointZ = centerZ + rightZ * rightOffset + upZ * upOffset
                    val rawX = pointX - eyeX
                    val rawY = pointY - eyeY
                    val rawZ = pointZ - eyeZ
                    val rawLength = sqrt(rawX * rawX + rawY * rawY + rawZ * rawZ)
                    val index = row * widthPx + column
                    if (rawLength < RAY_ZERO_LENGTH_EPSILON) {
                        pixels[index] = 0
                        continue
                    }
                    val unitX = rawX / rawLength
                    val unitY = rawY / rawLength
                    val unitZ = rawZ / rawLength
                    val kind =
                        sampleRayInto(
                            rayX = unitX,
                            rayY = unitY,
                            rayZ = unitZ,
                            painter = painter,
                            centerDirectionX = centerDirectionX,
                            centerDirectionY = centerDirectionY,
                            centerDirectionZ = centerDirectionZ,
                            eyeDistanceM = eyeDistanceM,
                            angularTexelRad = angularTexelRad,
                            texelScale = texelScale,
                            sample = sample,
                            color = color,
                        )
                    if (kind == SAMPLE_HIT) {
                        hitPixelCount++
                        hitMask[index] = 1
                        if (row == centerRow && column == centerColumn) {
                            centerTexelGroundM = sample.texelGroundM
                        }
                    }
                    pixels[index] =
                        if (kind == SAMPLE_TRANSPARENT) {
                            0
                        } else {
                            OPAQUE_ALPHA or encodeArgb24(color.red, color.green, color.blue)
                        }
                }
                // 行游标逐行推进：中途 return 也不会丢掉已画的这一行。
                nextRow = row + 1
                // 至少一行：第一行画完一定退出，避免"截止时间已过 ⇒ 永远不推进"
                if (System.nanoTime() >= deadlineNanos) return
            }
        }

        /**
         * 收尾：羽化地 / 天边界并产出图像。
         *
         * **必须**在 [isComplete] 之后调用 —— 羽化要看上下左右四个邻居，
         * 用半幅掩码算边界会在分片接缝处画出一排假边界（那正是锯齿）。
         *
         * @return 图像与读数；退化摆位返回全透明图（`hitPixelCount = 0`、地距 0）
         */
        fun finish(): SurfaceViewImage {
            if (degenerate) {
                return SurfaceViewImage(widthPx, heightPx, pixels, 0, 0.0, 0.0)
            }
            require(isComplete) { "分片未完成就收尾：${nextRow}/${heightPx} 行" }
            // 只在"地 / 天"边界上做 8×8 覆盖率羽化。边界纹素只有 O(宽 + 高) 个，
            // 但需要整幅 hitMask 才算得出边界，所以必须放在所有片之后。
            featherHorizonEdges(
                pixels = pixels,
                hitMask = hitMask,
                widthPx = widthPx,
                heightPx = heightPx,
                viewport = viewport,
                painter = painter,
                eyeM = eyeM,
                centerDirectionX = centerDirection.x,
                centerDirectionY = centerDirection.y,
                centerDirectionZ = centerDirection.z,
                eyeDistanceM = eyeDistanceM,
                angularTexelRad = angularTexelRad,
                texelScale = texelScale,
            )
            // 中心像素可能刚好未命中（窗口一半在地平线外）：取一个保守的下界即可，它只用于日志读数
            val texelGroundSizeM =
                if (centerTexelGroundM > 0.0) {
                    centerTexelGroundM
                } else {
                    eyeDistanceM * angularTexelRad * texelScale
                }
            return SurfaceViewImage(
                widthPx = widthPx,
                heightPx = heightPx,
                argb = pixels,
                hitPixelCount = hitPixelCount,
                texelGroundSizeM = texelGroundSizeM,
                windowGroundSpanM = texelGroundSizeM * widthPx,
            )
        }
    }

    /**
     * 开一个可分帧推进的任务，**不立即渲染**。
     *
     * 调用方（`PortholeSpace.showSurfaceView`）按帧预算推进 [SliceJob.renderNextSlice]，
     * 完成后 [SliceJob.finish] 并上传。
     *
     * @param eyeM 眼睛位置（米，与该坐标系一致；天球坐标里恒为原点）
     * @param viewport 窗面位姿（米，同一坐标系）
     * @param painter 表面着色器（决定"这块地表是什么颜色"）
     * @param widthPx 宽（纹素）
     * @param heightPx 高（纹素）
     */
    fun newJob(
        eyeM: DoubleVec3,
        viewport: WindowViewport,
        painter: SurfaceViewPainter,
        widthPx: Int,
        heightPx: Int,
        timeSeconds: Double = 0.0,
    ): SliceJob = SliceJob(eyeM, viewport, painter, widthPx, heightPx, timeSeconds)

    /**
     * 光栅化一张窗面图像。
     *
     * **所有几何必须在同一个坐标系里**：[eyeM]、[viewport] 与
     * `painter.centerDirectionUnit` 三者一致。运行时的 T2 一律在**天球坐标**里算
     * （见 `SkyFrameGeometry.skyFrameViewport`），因为天体的方向就是天球方向；
     * 单测与离线预览用 Stage 且姿态为单位阵时两者等价。
     *
     * @param eyeM 眼睛位置（米，与该坐标系一致；天球坐标里恒为原点）
     * @param viewport 窗面位姿（米，同一坐标系）
     * @param painter 表面着色器（决定"这块地表是什么颜色"）
     * @param widthPx 宽（纹素）
     * @param heightPx 高（纹素）
     * @return 图像与读数；窗在眼睛背后等退化情形返回**全透明图**（`hitPixelCount = 0`）
     */
    fun render(
        eyeM: DoubleVec3,
        viewport: WindowViewport,
        painter: SurfaceViewPainter,
        widthPx: Int,
        heightPx: Int,
        timeSeconds: Double = 0.0,
    ): SurfaceViewImage {
        // 一次性渲染 = 把分片任务跑到完再收尾。分帧推进走 `newJob`（见 `SliceJob`），
        // 两条路径共用同一份主循环，行为与实际出图逐位一致。
        val job = newJob(eyeM, viewport, painter, widthPx, heightPx, timeSeconds)
        while (!job.isComplete) {
            job.renderNextSlice()
        }
        return job.finish()
    }

    /** 眼到窗心低于它就当作退化（玩家把脸贴在窗上时也不该出现除零）。 */
    private const val MIN_WINDOW_DISTANCE_M = 0.05

    /** 一次采样命中了地表（像素不透明，颜色来自 painter）。 */
    private const val SAMPLE_HIT = 1

    /** 一次采样未命中地表，但 painter 给了不透明的天空色（有大气的天体）。 */
    private const val SAMPLE_SKY = 2

    /** 一次采样未命中地表、painter 也不接管（无大气 → 让背景星空透出）。 */
    private const val SAMPLE_TRANSPARENT = 0

    /** 不透明像素的 alpha 字节（`0xFF shl 24` 在 Int 里就是负数，这里显式写出来避免误读）。 */
    private val OPAQUE_ALPHA = 0xFF shl 24

    /**
     * 边界覆盖率的抽样步数（每边）：8 → 每像素 64 次"看不看得到"的判定。
     *
     * 为什么不用 2×2 超采样：2×2 只有 4 档覆盖率（0/25/50/75/100%），
     * 而地平线是一条**几乎水平的连续线**，它可以在一个半像素内落下 ——
     * 4 个样本很可能全落在同一侧，覆盖率读成 0 或 1，台阶原样保留（实测：
     * 24 行高的窗口里地平线落在两行之间，羽化完全没触发）。
     *
     * 8×8 把量化误差压到 1.6%，肉眼不可分；而每次判定只做点积与一次开方
     * （`SurfaceRaycast.isSurfaceVisibleInto`），64 次的代价远低于 4 次 painter 调用。
     */
    private const val EDGE_COVERAGE_STEPS = 8

    /**
     * 追一条射线并把结果写进 [color]（**零分配**，热循环与超采样共用）。
     *
     * @param rayX/Y/Z 已单位化的射线（与 [painter] 的坐标系一致）
     * @param painter 表面着色器
     * @param centerDirectionX/Y/Z 眼睛 → 天体中心的单位方向
     * @param eyeDistanceM 眼睛到天体中心（米）
     * @param angularTexelRad 一个纹素的角宽（弧度）
     * @param texelScale 渲染米 → 物理米
     * @param sample 复用样本；命中时写入表面法线与纹素地距
     * @param color 复用颜色；返回时已 `clamp()`
     * @return [SAMPLE_HIT] / [SAMPLE_SKY] / [SAMPLE_TRANSPARENT]
     */
    @Suppress("LongParameterList")
    private fun sampleRayInto(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        painter: SurfaceViewPainter,
        centerDirectionX: Double,
        centerDirectionY: Double,
        centerDirectionZ: Double,
        eyeDistanceM: Double,
        angularTexelRad: Double,
        texelScale: Double,
        sample: SurfaceSample,
        color: MutableLinearRgb,
    ): Int {
        val hit =
            SurfaceRaycast.hitInto(
                rayX = rayX,
                rayY = rayY,
                rayZ = rayZ,
                toCenterX = centerDirectionX,
                toCenterY = centerDirectionY,
                toCenterZ = centerDirectionZ,
                eyeDistanceM = eyeDistanceM,
                radiusM = painter.radiusM,
                out = sample,
            )
        if (!hit) {
            // 地平线以上：有大气的天体填大气渐变，其余保持透明（让背景星空透出）
            if (!painter.skyColorInto(rayX, rayY, rayZ, color, sample.timeSeconds)) return SAMPLE_TRANSPARENT
            color.clamp()
            return SAMPLE_SKY
        }
        // 入射角越掠，一个纹素在地表上摊得越长：cosβ = 法线与"指向眼睛"的夹角余弦
        val cosIncidence =
            (sample.normalX * -rayX + sample.normalY * -rayY + sample.normalZ * -rayZ)
                .coerceAtLeast(1.0 / MAX_GRAZING_STRETCH)
        sample.setRay(
            rayX = rayX,
            rayY = rayY,
            rayZ = rayZ,
            texelGroundM = sample.distanceM * angularTexelRad / cosIncidence * texelScale,
        )
        painter.colorInto(sample, color)
        // painter 内部各自钳过；这里再压一次，保证"编码进 8 位"之前一定在 0–1
        color.clamp()
        return SAMPLE_HIT
    }

    /**
     * 在"地 / 天"分界的纹素上做 2×2 超采样，把硬台阶变成渐变（消除地平线锯齿）。
     *
     * ## 为什么只在边界上做
     *
     * 未命中地表的有大气天体本来就填了天空色（不透明），所以**整扇窗都是不透明的**，
     * 唯一会出现硬切换的地方就是"命中 / 未命中"的交界 —— 地平线与天体的临边。
     * 只在交界处羽化，边界纹素数约 `宽 + 高`（一扇窗约 200 个，占 2.6%），
     * 对主线程耗时可忽略；而全图 4× 会把实测 15–20 ms 推到 60 ms 以上。
     *
     * ## 无大气天体怎么羽化
     *
     * 天空是透明的（让背景星空透出），所以只有一部分子样本命中地表。
     * 此时 **alpha = 命中子样本比例**，颜色只按命中子样本平均
     * （把透明像素的"无颜色"混进来会让临边发暗）。材质是 `BlendingMode.TRANSPARENT`，
     * 平台会按 alpha 混合，于是临边自然过渡到星空。
     *
     * @param pixels 第一阶段的像素（就地改写边界纹素）
     * @param hitMask 第一阶段的地 / 天掩码（1 = 命中地表）
     */
    @Suppress("LongParameterList")
    private fun featherHorizonEdges(
        pixels: IntArray,
        hitMask: ByteArray,
        widthPx: Int,
        heightPx: Int,
        viewport: WindowViewport,
        painter: SurfaceViewPainter,
        eyeM: DoubleVec3,
        centerDirectionX: Double,
        centerDirectionY: Double,
        centerDirectionZ: Double,
        eyeDistanceM: Double,
        angularTexelRad: Double,
        texelScale: Double,
    ) {
        val sample = SurfaceSample()
        val groundColor = MutableLinearRgb()
        val skyColor = MutableLinearRgb()
        val eyeX = eyeM.x
        val eyeY = eyeM.y
        val eyeZ = eyeM.z
        val centerX = viewport.centerM.x
        val centerY = viewport.centerM.y
        val centerZ = viewport.centerM.z
        val rightX = viewport.rightAxis.x
        val rightY = viewport.rightAxis.y
        val rightZ = viewport.rightAxis.z
        val upX = viewport.upAxis.x
        val upY = viewport.upAxis.y
        val upZ = viewport.upAxis.z
        val steps = EDGE_COVERAGE_STEPS
        val sampleCount = steps * steps
        for (row in 0 until heightPx) {
            for (column in 0 until widthPx) {
                val index = row * widthPx + column
                if (!isHorizonEdge(hitMask, widthPx, heightPx, row, column)) continue
                // ---- 覆盖率：只问"看不看得到球面"，不跑 painter（8×8 = 64 次点积级判定）----
                var visible = 0
                for (subRow in 0 until steps) {
                    val v = 1.0 - (row + (subRow + 0.5) / steps) / heightPx
                    val upOffset = (2.0 * v - 1.0) * viewport.halfHeightM
                    for (subColumn in 0 until steps) {
                        val u = (column + (subColumn + 0.5) / steps) / widthPx
                        val rightOffset = (2.0 * u - 1.0) * viewport.halfWidthM
                        val rawX = centerX + rightX * rightOffset + upX * upOffset - eyeX
                        val rawY = centerY + rightY * rightOffset + upY * upOffset - eyeY
                        val rawZ = centerZ + rightZ * rightOffset + upZ * upOffset - eyeZ
                        val rawLength = sqrt(rawX * rawX + rawY * rawY + rawZ * rawZ)
                        if (rawLength < RAY_ZERO_LENGTH_EPSILON) continue
                        val visibleHere =
                            SurfaceRaycast.isSurfaceVisibleInto(
                                rayX = rawX / rawLength,
                                rayY = rawY / rawLength,
                                rayZ = rawZ / rawLength,
                                toCenterX = centerDirectionX,
                                toCenterY = centerDirectionY,
                                toCenterZ = centerDirectionZ,
                                eyeDistanceM = eyeDistanceM,
                                radiusM = painter.radiusM,
                            )
                        if (visibleHere) visible++
                    }
                }
                val coverage = visible.toFloat() / sampleCount
                // 全命中 / 全空：没有部分覆盖，保持第一阶段的像素（这一步保证"不整体变糊"）
                if (coverage <= 0f || coverage >= 1f) continue
                // ---- 颜色：地表取"覆盖区内偏下"的一条射线，天空取"边界上方"的一条 ----
                // 为什么各只取一条：颜色的变化尺度比覆盖率慢得多（地表纹理至少几十米，
                // 天空渐变整片连续），一条足以代表这一像素；把 painter 也做 64 次
                // 会把 15–20 ms 的帧成本直接翻倍。
                val centerU = (column + 0.5) / widthPx
                // 代表射线取在**各自区域的中心**：覆盖区在最下方 coverage 那一块，
                // 天空区在最上方 (1−coverage) 那一块（v 越大越靠上）。
                val groundV = 1.0 - (row + 1.0 - coverage * 0.5) / heightPx
                val skyV = 1.0 - (row + (1f - coverage) * 0.5) / heightPx
                val groundRightOffset = (2.0 * centerU - 1.0) * viewport.halfWidthM
                val groundUpOffset = (2.0 * groundV - 1.0) * viewport.halfHeightM
                val groundRawX = centerX + rightX * groundRightOffset + upX * groundUpOffset - eyeX
                val groundRawY = centerY + rightY * groundRightOffset + upY * groundUpOffset - eyeY
                val groundRawZ = centerZ + rightZ * groundRightOffset + upZ * groundUpOffset - eyeZ
                val groundLength = sqrt(
                    groundRawX * groundRawX + groundRawY * groundRawY + groundRawZ * groundRawZ,
                )
                if (groundLength < RAY_ZERO_LENGTH_EPSILON) continue
                val groundKind =
                    sampleRayInto(
                        rayX = groundRawX / groundLength,
                        rayY = groundRawY / groundLength,
                        rayZ = groundRawZ / groundLength,
                        painter = painter,
                        centerDirectionX = centerDirectionX,
                        centerDirectionY = centerDirectionY,
                        centerDirectionZ = centerDirectionZ,
                        eyeDistanceM = eyeDistanceM,
                        angularTexelRad = angularTexelRad,
                        texelScale = texelScale,
                        sample = sample,
                        color = groundColor,
                    )
                if (groundKind != SAMPLE_HIT) continue
                val skyUpOffset = (2.0 * skyV - 1.0) * viewport.halfHeightM
                val skyRawX = centerX + rightX * groundRightOffset + upX * skyUpOffset - eyeX
                val skyRawY = centerY + rightY * groundRightOffset + upY * skyUpOffset - eyeY
                val skyRawZ = centerZ + rightZ * groundRightOffset + upZ * skyUpOffset - eyeZ
                val skyLength = sqrt(skyRawX * skyRawX + skyRawY * skyRawY + skyRawZ * skyRawZ)
                if (skyLength < RAY_ZERO_LENGTH_EPSILON) continue
                val skyKind =
                    sampleRayInto(
                        rayX = skyRawX / skyLength,
                        rayY = skyRawY / skyLength,
                        rayZ = skyRawZ / skyLength,
                        painter = painter,
                        centerDirectionX = centerDirectionX,
                        centerDirectionY = centerDirectionY,
                        centerDirectionZ = centerDirectionZ,
                        eyeDistanceM = eyeDistanceM,
                        angularTexelRad = angularTexelRad,
                        texelScale = texelScale,
                        sample = sample,
                        color = skyColor,
                    )
                val skyFraction = 1f - coverage
                if (skyKind == SAMPLE_HIT) continue
                if (skyKind == SAMPLE_SKY) {
                    // 天空不透明（有大气的天体）：按覆盖率把天空混进地表颜色
                    pixels[index] =
                        OPAQUE_ALPHA or
                            encodeArgb24(
                                groundColor.red * coverage + skyColor.red * skyFraction,
                                groundColor.green * coverage + skyColor.green * skyFraction,
                                groundColor.blue * coverage + skyColor.blue * skyFraction,
                            )
                } else {
                    // 天空透明（无大气）：颜色只用地表，覆盖率交给 alpha，
                    // 由平台的 TRANSPARENT 混合把它叠到星空上
                    val alpha = (coverage * 255f + 0.5f).toInt().coerceIn(0, 255)
                    pixels[index] =
                        (alpha shl 24) or
                            encodeArgb24(groundColor.red, groundColor.green, groundColor.blue)
                }
            }
        }
    }

    /**
     * 这个纹素是不是"地 / 天"交界（4 邻域里有不同状态）。
     *
     * 用 4 邻域而不是 8 邻域：对角线上的差异不会形成水平或垂直的台阶，
     * 而 8 邻域会把边界像素数放大近一倍。
     *
     * @return `true` = 需要超采样羽化
     */
    private fun isHorizonEdge(
        hitMask: ByteArray,
        widthPx: Int,
        heightPx: Int,
        row: Int,
        column: Int,
    ): Boolean {
        val self = hitMask[row * widthPx + column]
        if (column > 0 && hitMask[row * widthPx + column - 1] != self) return true
        if (column < widthPx - 1 && hitMask[row * widthPx + column + 1] != self) return true
        if (row > 0 && hitMask[(row - 1) * widthPx + column] != self) return true
        if (row < heightPx - 1 && hitMask[(row + 1) * widthPx + column] != self) return true
        return false
    }

    /**
     * 射线长度的判零阈值：与 `DoubleVec3.normalized()` 的 `NORMALIZE_EPSILON` 同一个数。
     *
     * 窗面点与眼睛重合时（退化摆位）保持"零射线不命中"，与向量版行为一致。
     */
    private const val RAY_ZERO_LENGTH_EPSILON = 1e-12

    /** 线性 RGB → 0xRRGGBB（sRGB 编码，IEC 61966-2-1 传输曲线）。 */
    internal fun LinearRgb.toArgb24(): Int = encodeArgb24(red, green, blue)

    /**
     * 三个线性分量 → 0xRRGGBB（热循环用：不收 `LinearRgb`，只收标量）。
     *
     * @param red 线性红（0–1，调用方保证已钳位）
     * @param green 线性绿
     * @param blue 线性蓝
     */
    internal fun encodeArgb24(red: Float, green: Float, blue: Float): Int {
        val r = encodeSrgb(red)
        val g = encodeSrgb(green)
        val b = encodeSrgb(blue)
        return (r shl 16) or (g shl 8) or b
    }

    /** 单个线性分量 → 8 位 sRGB。 */
    internal fun encodeSrgb(linear: Float): Int {
        val value = linear.coerceIn(0f, 1f)
        val encoded =
            if (value <= 0.0031308f) {
                value * 12.92f
            } else {
                1.055f * Math.pow(value.toDouble(), 1.0 / 2.4).toFloat() - 0.055f
            }
        return (encoded * 255f + 0.5f).toInt().coerceIn(0, 255)
    }
}

/**
 * 一帧最多允许推进几"片"（每片 = 从行游标开始、画到 25 ms 截止时间的一批行）。
 *
 * ## 它现在限制什么（2026-12-11 改）
 *
 * 这个数**不再决定每片画几行**：片的大小由 `SliceJob.renderNextSlice(deadlineNanos)`
 * 按行判截止时间动态决定（低空单纹素更贵时，一片自然变短）。
 * 它只剩一个作用：同一帧里最多推进几次 —— 3 扇窗同时在途时，
 * 防止某一帧把 25 ms 预算反复重开、把帧体拖成 3 × 25 ms。
 *
 * ## 为什么还是 8
 *
 * 正常只有 1–2 扇窗在途（其余被 200 ms 抽帧 / 外周节流挡掉），8 只是"不会先到"的兜底上限；
 * 真正的截断发生在时间预算那一层。真实窗数见 `render gaze` 的"在途 N 扇"。
 */
internal const val SURFACE_VIEW_SLICE_COUNT = 8
