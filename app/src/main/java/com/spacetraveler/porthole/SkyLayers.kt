package com.spacetraveler.porthole

import com.spacetraveler.universe.BODY_SOLID_DRAW_STYLE
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.BoundingBox
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import android.util.Log
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.spacetraveler.universe.adapter.ORBIT_LINE_HALF_WIDTH_DEG
import com.spacetraveler.universe.SkyFrameGeometry
import com.spacetraveler.universe.SkyLayerBlending
import com.spacetraveler.universe.SkyLayerDrawStyle
import com.spacetraveler.universe.SkyLayerRadii
import com.spacetraveler.universe.SkyTint
import com.spacetraveler.surface.SphereProxy
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.math.Vec3
import com.pico.spatial.core.math.Vector3
import kotlin.math.asin
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import com.spacetraveler.math.fnv1a64
import kotlin.math.sqrt

/**
 * 这张网格模型里所有顶点离原点的最大距离（米）。
 *
 * 穹顶是"原点在球心的球"，所以这个值就是半径 —— 只用于日志与包围盒，
 * 不参与任何几何计算（免得为了拿半径在别处再传一遍）。
 *
 * @param model 网格模型；空模型返回 0
 * @return 最大半径（米）
 */
internal fun atmosphereDomeRadiusM(model: MeshModel): Float {
    var maximum = 0f
    model.positions.forEach { position ->
        val length = kotlin.math.sqrt(position.x * position.x + position.y * position.y + position.z * position.z)
        if (length > maximum) maximum = length
    }
    return maximum
}

/**
 * 穹顶网格的包围盒（以原点为中心的立方体）。
 *
 * 包围盒**按真实半径算**：视锥剔除用世界空间轴对齐盒，写死常数迟早小于真实尺寸，
 * 症状是"建件成功、画面里什么都没有"（与 `TerrainMeshPool.boundingBoxOf` 同一坑）。
 *
 * ## 必须是 `BoundingBox(中心, 半尺寸)`，**中心要给 `ZERO`**（BUG-0164）
 *
 * SDK 这个构造的参数是「中心 + 半尺寸」，不是「min + max」（`SphereProxyAdapter` §
 * `unitSphereBoundingBox` 同一口径）。旧写法把 `(-r,-r,-r)` 当中心传进去，
 * 得到的盒实际落在 `(-2r..0)³` —— 原点（= 相机 = 球心）只贴在盒的一个角上。
 * 实体不带旋转时这个错盒仍与视锥相交，所以画面看起来正常；一旦给穹顶写 `ENU → Stage`
 * 的四元数，平台把错盒再转一次就整个落到视锥外，**整颗穹顶零像素**
 * （见 `docs/bugs/BUG-0164-window-sky-ignores-dome-color.md`）。
 *
 * @param model 网格模型
 * @return 包围盒；空模型给 1 m 的退化合，避免零尺寸盒把实体整件剔掉
 */
internal fun atmosphereDomeBoundingBox(model: MeshModel): BoundingBox {
    val radius = atmosphereDomeRadiusM(model).takeIf { it > 0f } ?: 1f
    return BoundingBox(
        Vector3.ZERO,
        Vector3(radius, radius, radius),
    )
}

/**
 * 把一个**太阳方向**量化成球面代理网格缓存键的片段。
 *
 * ## 为什么缓存键里必须有它
 *
 * 代理的顶点色是把 Lambert 项**烘进网格**的（`SphereProxy.build` / `buildBandedShell`），
 * 光源换了就必须重建网格。旧缓存键只有 `label#subdivision`，于是"方向算对了"之后
 * 仍然只有第一次的结果（BUG-0067 的第二层根因）。
 *
 * ## 为什么量化
 *
 * 方向每帧可能有极小抖动，按原始浮点做键等于每帧重建 2 562–10 242 个顶点
 * （`Icosphere.vertices` + 逐顶点高度场采样）。每轴 1/8（约 6° 一档）远细于
 * 4.3° 的顶点间距，肉眼看不出档与档的差别，却能保证稳态不重建。
 *
 * @param direction 太阳方向（天球系，单位向量；全零 = 只有环境光）
 * @return 形如 `"8/-2/1"` 的键片段
 */
internal fun quantizedSunDirectionKey(direction: DoubleVec3): String {
    fun bucket(component: Double): Int =
        kotlin.math.round(component * SUN_DIRECTION_KEY_BUCKETS_PER_UNIT).toInt()
    return "${bucket(direction.x)}/${bucket(direction.y)}/${bucket(direction.z)}"
}

/**
 * 观察者方向（天球未旋转系）→ 缓存键。量化密度见 [VIEW_DIRECTION_KEY_BUCKETS_PER_UNIT]。
 *
 * @param direction 从**天体中心指向观察者**的单位方向
 */
internal fun quantizedViewDirectionKey(direction: DoubleVec3): String {
    fun bucket(component: Double): Int =
        kotlin.math.round(component * VIEW_DIRECTION_KEY_BUCKETS_PER_UNIT).toInt()
    return "#v${bucket(direction.x)}/${bucket(direction.y)}/${bucket(direction.z)}"
}

/**
 * 天球**未旋转系**里「从天体中心指向观察者」的单位方向。
 *
 * 代理实体把球心放在 `dir × 眼距`（未旋转系，`SkyFrameGeometry.localPositionM` 才乘姿态），
 * 而眼睛在原点，所以从球心看眼睛就是 `−dir`。海面高光只认这个方向。
 *
 * @param dir 天球未旋转系里指向天体中心的方向（单位；平台 `Vector3`）
 */
internal fun viewDirectionInSkyFrame(dir: Vec3): DoubleVec3 =
    DoubleVec3(-dir.x.toDouble(), -dir.y.toDouble(), -dir.z.toDouble()).normalized()

/** 太阳方向缓存键的量化密度（每单位方向分量切成几格）。见 [quantizedSunDirectionKey]。 */
internal const val SUN_DIRECTION_KEY_BUCKETS_PER_UNIT = 8.0

/**
 * 观察者方向的缓存键量化密度：`20` ⇒ 每单位分量 0.05 一格，方向误差约 5.7°。
 *
 * 为什么需要它：真实地球的海面高光按**观察者方向**烘进顶点色（`OceanGlint`）。
 * 不量化的话飞船一移动就重建 2 562–10 242 个顶点；量化到约 6° 之后，
 * 高光斑（约 30° 宽）的位置误差远小于它自己的尺寸，看不出跳动。
 */
internal const val VIEW_DIRECTION_KEY_BUCKETS_PER_UNIT = 20.0

/** [PortholeSpace.skyRingAxes] 里「这一帧的轴用谁转的」：飞行姿态 / 贴地覆盖 / 还没设。 */
enum class SkyRingAxisFrame {
    /** 还没有任何天球旋转（圈画在基准系里，等价于不转）。 */
    NONE,

    /** 用飞行姿态 `setSkyRotation` 的旋转（巡航 / 超巡 / 轨道）。 */
    FLIGHT,

    /** 用贴地覆盖 `setGroundSkyOrientation` 的旋转（T3 地形贴地）。 */
    GROUND,
}

/**
 * 两条天空圈当前的轴向快照（只读，见 [PortholeSpace.skyRingAxes]）。
 *
 * 轴方向都是 **Stage（世界）单位向量**，就是网格顶点实际所在的方向 —— 两条圈不跟着
 * 天球旋转，所以不存在"再转一次"的中间量（BUG-0145）。
 *
 * @param escapeAxisStage 逃逸圈轴（背离天体）；`null` = 这条圈还没建
 * @param escapeHalfAngleDegrees 逃逸圈**半角**（度）；< 0 = 未设
 * @param horizonAxisStage 世界视界线轴（指向天体中心）；`null` = 还没建
 * @param horizonHalfAngleDegrees 世界视界线**半角**（度）；< 0 = 未设
 * @param skyFrameSource 这一帧**天球装饰层**用的旋转来源（圈自身不用它，只作诊断）
 */
data class SkyRingAxes(
    val escapeAxisStage: Vec3?,
    val escapeHalfAngleDegrees: Float,
    val horizonAxisStage: Vec3?,
    val horizonHalfAngleDegrees: Float,
    val skyFrameSource: SkyRingAxisFrame,
)

/**
 * 把「天球方向」换算成「两条辅助圈画在世界里的方向」—— 纯函数，JVM 可测。
 *
 * ## 为什么需要这一步（BUG-0145 的结构性修法）
 *
 * 天体、星点、银河带都活在**天球装饰层**里，那一层每帧吃一个旋转
 * （飞行姿态 `R = Δ·A⁻¹`，贴地时换成 `R_ground`）。辅助圈**不在这层**：
 * 它们的顶点直接是 Stage（世界）方向，实体挂在 `skyAnchor` 下、不进 `rotatingEntities`。
 * 于是"天球方向"必须在这里显式补上那一步旋转，否则圈会与天体错开一整个姿态角。
 *
 * ## 两条路径
 *
 * - **飞行域**：乘一次 `skyRotation` 即得世界方向（与 `applyRotationToStarLayer` 同源）。
 * - **贴地域**：`R_ground` 只是"让星星相对地平线不动"的装饰性朝向，不承载天体几何，
 *   所以星与视界线的真实方向只由当地 ENU 决定 —— 舍掉天球方向，直接用 ±当地天顶。
 *
 * ## 不变式（可断言）
 *
 * 贴地且 `awayFromBody = true` 时，结果与 `groundUpStage` 的夹角为 0°；
 * `awayFromBody = false` 时为 180°。两种情况下结果都**不再**被 `skyRotation` 触碰。
 */
object SkyRingAxis {

    /**
     * @param skyAxis 由 `SystemSkyFromCruise.stageDirectionOf` 得到的**天球**方向（非零）
     * @param skyRotation 这一帧飞行姿态给出的天球旋转（`applySkyOrientation` 同源）
     * @param groundUpStage 贴地时的当地天顶（Stage 系，单位向量）；`null` = 未知
     * @param groundSkyActive 这一帧天球是否被贴地覆盖接管（`PortholeSpace.isGroundSkyActive`）
     * @param awayFromBody true = 背离天体（逃逸圈）；false = 指向天体（世界视界线）
     * @return 单位化后的 Stage 方向；输入退化时返回 [Vec3.FORWARD]
     */
    fun worldAxis(
        skyAxis: Vec3,
        skyRotation: FlightQuat,
        groundUpStage: Vec3?,
        groundSkyActive: Boolean,
        awayFromBody: Boolean,
    ): Vec3 {
        if (groundSkyActive && groundUpStage != null) {
            val up = groundUpStage.normalized()
            if (up.lengthSquared() > 0.5f) {
                return if (awayFromBody) up else Vec3(-up.x, -up.y, -up.z)
            }
        }
        val rotated = skyRotation.rotate(skyAxis).normalized()
        return if (rotated.lengthSquared() > 0.5f) rotated else Vec3.FORWARD
    }
}

internal const val TAG_PORTHOLE_SPACE = "SpaceTraveler"

/** 逃逸圈重建的轴向阈值：与上一帧轴向的内积低于它（约 0.25°）才重建。 */
internal val ESCAPE_RING_REBUILD_DOT: Float =
    kotlin.math.cos(Math.toRadians(0.25)).toFloat()

/** 逃逸圈每个虚线段的小圆点半角（度）。0.10° 在 2K 舷窗上约 1.5 px。 */
internal const val ESCAPE_RING_DASH_HALF_ANGLE_DEG = 0.10f

/**
 * 世界视界线重建的轴向阈值：与上一帧轴向的内积低于它（约 0.15°）才重建。
 *
 * 比逃逸圈（0.25°）更严一点：视界圈是整圈贴地平线的 90° 大圆，轴向偏 0.25° 会让整圈平移
 * 几十像素，而这个圈平时挂在屏幕上几乎不动，多重建几次不心疼。
 */
internal val WORLD_HORIZON_REBUILD_DOT: Float =
    kotlin.math.cos(Math.toRadians(0.15)).toFloat()

/**
 * 世界视界线的整圈段数：128 段，任意角半径下每段 `360/128 = 2.81°`。
 *
 * 2.81° 的弦高（`R(1−cos(δ/2))`）折算到视场里约 0.017°，在 2K 舷窗上不到半个像素 ——
 * 也就是说折线在视觉上就是圆弧，不需要为了"圆滑"继续加段数。
 *
 * **不要为了省顶点把它调小**：细线网格走 `createOrbitRingMeshModel`，它会丢掉"两端夹角
 * > 6°"的段（弦会切进天球），`360/6 = 60` ⇒ 少于 60 段的整圈会一段不剩，画面上就是
 * "这条线没画出来"（`ClosedSkyLineMeshTest` 有锁）。
 */
internal const val WORLD_HORIZON_SEGMENTS = 128

/**
 * 世界视界线的**线宽半角**（度）：全宽 0.20°。
 *
 * 与逃逸圈虚线的圆点直径（`ESCAPE_RING_DASH_HALF_ANGLE_DEG × 2 = 0.20°`）取同一个数：
 * 两条圈同屏时线宽一致，读起来是"同一族的辅助线"，差别只在实线 / 虚线。
 * 0.20° 在 2K 舷窗上约 3–4 px —— 是一条细线，而不是旧画法那串 1.7° 的珠子。
 */
internal const val WORLD_HORIZON_LINE_HALF_WIDTH_DEG = 0.10f

/**
 * 世界视界线的顶点色（线性空间）：与船头准星同一支导航黄，读作"这是导航辅助线"。
 *
 * 取 1.0 / 0.86 / 0.24 而不是更暗的 0.5 一档：线宽只有 3–4 px，加法混合下再压暗
 * 就会被银河带吃掉（与 `OrbitRingStyle` 里"细线必须够亮"是同一条理由）。
 */
internal val WORLD_HORIZON_TINT = SkyTint(1.0f, 0.86f, 0.24f)

/** 光斑偏移控制在约一个像素，避免亮核脱离小圆面。 */
internal val STAR_GLARE_REBUILD_DOT: Float =
    kotlin.math.cos(Math.toRadians(0.05)).toFloat()

/**
 * 恒星光斑重建的半角阈值（度）。
 *
 * 0.02°：2K 舷窗上不到半个像素，低于它重建纯属浪费；超过它说明"看得见的大小"变了。
 */
internal const val STAR_GLARE_REBUILD_HALF_ANGLE_DEG = 0.02f

/**
 * 地表天空层半径缩放的**写入阈值**（相对变化量，无量纲）。
 *
 * 组合根每帧都会调 `PortholeSpace.setSkyLayerRadiusM`，而眼高连续变化会让"地形覆盖半径"
 * 在换 LOD 档前后抖一点。2% 在 2.9 km 的球上是 58 m —— 对深度测试的结果没有可见影响，
 * 却能挡住"每帧一次 ECS 写 + 一行日志"。
 */
internal const val SKY_LAYER_SCALE_STEP = 0.02f

/**
 * `hideSunDisk` 前几次真的翻成隐藏时**附调用栈**的次数上限。
 *
 * 3：BUG-0216 要回答"谁把它关了"，调用栈是唯一能直接指到调用方的证据；但如果真有两个
 * 所有者逐帧互抢，带栈日志会把 logcat 冲爆，所以只留前 3 次。
 */
internal const val SUN_DISK_HIDE_STACK_TRACE_COUNT = 3

/**
 * 云穹顶顶点 alpha 的"这条视线真的有云"判据下限（0–1，无量纲）。
 *
 * 只用于建件时那一行诊断（`T3-SKY: 云穹顶不透明度`）：alpha 0.02 以下与晴空（alpha 0）在
 * 屏幕上的差不到半级灰阶，算进"有云"会把占比抬到误导性的高位。取值与
 * [com.spacetraveler.surface.CloudDomeShading] 的晴空早退阈值同一量级。
 */
internal const val CLOUD_ALPHA_VISIBLE_THRESHOLD = 0.02f

/* 轨道线的线宽 / 颜色已移到 `OrbitRingMesh.kt`：那条线现在完全由投影结果描述，
   线宽是它自己的属性（`ORBIT_LINE_HALF_WIDTH_DEG`），不再由本类持有第二份。 */

/* 星点 / 晕圈 / 深空的球半径比例已移到 `SkyLayerRadii`：那是可被单测断言的纯数据，
   见 `SkyLayerVisibilityTest`。这里不要再留一份，否则两处会漂移。 */

/**
 * 把（可单测的）混合策略翻译成 SDK 的 [BlendingMode]。
 *
 * **这里是 SDK 类型的唯一落点**：策略本身（[SkyLayerDrawStyle]）是纯 Kotlin，
 * 单测不改一行业务代码就能断言"背景必须 OPAQUE"，而 SDK 的枚举只出现在这一处。
 *
 * 注意策略里**只有一格**用 `TRANSPARENT`：[SkyLayerBlending.ALPHA]，专供天体圆面
 * （实体必须遮挡背景，见 `BODY_SOLID_DRAW_STYLE`）。背景是整张不透明贴图、
 * 前景光源全是加法 —— 除天体层之外不要再加第三个 alpha 层：半透明层要参与排序，
 * 而窗外宇宙里各图层的世界坐标是并列的（见 [SkyLayerDrawStyle] 类注释）。
 */
internal fun SkyLayerBlending.toSdkBlending(): BlendingMode =
    when (this) {
        SkyLayerBlending.OPAQUE -> BlendingMode.OPAQUE
        SkyLayerBlending.ADD -> BlendingMode.ADD
        SkyLayerBlending.ALPHA -> BlendingMode.TRANSPARENT
    }

/**
 * 缺失图层补建的最小间隔（纳秒，0.5 s）。
 *
 * 为什么是 0.5 s：一次 `MeshResource.createWithMeshModel` 实测约 0.5 s（ADR-0006 R3），
 * 也就是一次重建就要吃掉半秒。补建失败时状态不变化，没有理由比"一次重建的耗时"
 * 更频繁地重试；成功时第一次就停。取 0.5 s 既能让消失的星空在半秒内回来，
 * 又不会在资源确实不够时把帧率打穿。
 */
internal const val SKY_LAYER_REPAIR_INTERVAL_NANOS = 500_000_000L

/**
 * 三份**共用天空层网格**的标识（2026-11-07 Phase 1.5）。
 *
 * 顺序即补建顺序：星点是主体（先出现的那一帧至少"有星星"），
 * 晕圈是亮星的裙，深空面片最后补 —— 观感上"星星先到、光晕再厚、星云最后"最不突兀。
 *
 * @property label 日志与错误信息里的中文名（不要用 `name`，那是英文枚举名）
 */
internal enum class SharedSkyLayer(val label: String) {
    STAR_POINTS("星点"),
    STAR_HALOS("星点晕圈"),
    DEEP_SKY("深空"),
    STAR_POINTS_LIGHT("轻量星点"),

    /**
     * 程序化档的几何星点（2026-12-06）。
     *
     * 排在最后：它只在**程序化档**需要，而且它要等星点权重表烘好才能建
     * （见 `SkyStarPlacement.cachedFieldOf`），其它几层先到位观感更稳。
     */
    PROCEDURAL_STARS("程序化星点"),
}

/**
 * 天球跟眼的日志前几次逐条打（之后按 [FOLLOW_LOG_EVERY] 抽样）。
 *
 * 走动时每走过 1 cm 就会写一次，逐条打会把飞行数据挤出 logcat；
 * 而"第一次跟眼是否成功"必须看得到，所以前几次保留。
 */
internal const val FOLLOW_LOG_VERBOSE_LIMIT = 5

/** 天球跟眼日志的抽样间隔（每 N 次写入打一条）。 */
internal const val FOLLOW_LOG_EVERY = 100

/**
 * 银河带方位角的**写入阈值**（弧度）。
 *
 * 约 0.006°：比单精度在 2π 附近的量化步长（≈1e-7）大两个量级，既不会把浮点抖动写进 ECS，
 * 又远小于任何能看出来的偏转（2K 窗上 1 像素 ≈ 0.03°）。方位角本身每秒才变几个角秒
 * （4 ly/s 在 8 kpc 半径上 ≈ 2e-5 rad/s），所以这个阈值基本等于"每帧都算、几乎不写"。
 */
internal const val BAND_YAW_EPSILON_RADIANS = 1e-4f

/**
 * 方位角旋转轴的**长度平方下限**。
 *
 * 传进来的轴会被单位化；长度接近 0 时方向没有意义（除法的结果随浮点噪声乱跳），
 * 退回天球 `+Y`。1e-9 对应长度 3e-5，比任何真实银极方向小十几个量级。
 */
internal const val BAND_YAW_AXIS_EPSILON_SQUARED = 1e-9f

/**
 * 主星改画"真球 + 日冕"的半角阈值（度）。
 *
 * ## 为什么从 12° 降到 2°（2026-11-02）
 *
 * 12° 是**四边形 impostor 的上限**（弓高 < 0.5 px），但它被当成了"该不该画真球"的
 * 判据，结果是：只有调试入口（0.0103 AU，25° 半角）能看到程序生成的恒星，
 * 正常跃迁抵达永远落在 impostor 上 —— 调好的星体层等于没上线。
 *
 * 抵达距离现在按恒星半径反算（`SystemSkyLayout.arrivalDistanceAu`，半角 14° = 全角 28°），
 * 所以 12° 这条线在抵达路径上根本不会触发。留 2° 是为了**远景层**：
 * 星系成员的行星系被画成 0.6° 的光点时仍然走 impostor
 * （10,242 顶点的球对 10 像素的盘是纯浪费）。
 *
 * 代价：0.6°–2° 之间的天体从"低顶点球"退回"贴片"。目前没有调用方会给出这个区间
 * （抵达 14°、远景成员 0.6°），是刻意留的空档。
 */
internal const val SPHERE_STAR_MIN_HALF_ANGLE_DEG = 2f

/**
 * 纳秒 → 秒（`1e-9`）：注视锥的"最短停留"以秒表达（人眼可分辨量级），
 * 而帧循环里的单调时钟是 `System.nanoTime()` 的纳秒，这里是唯一换算处。
 */
internal const val NANOS_TO_SECONDS = 1e-9

/**
 * 天体球心最远能放到天球壳的多少比例。
 *
 * 0.90：背景闪光壳在 `0.92 × 天球半径`，天体必须站在它**前面**，
 * 否则会被背景壳挡住或参与错误的混合。
 *
 * 这个上限与"球面停在窗平面之后 0.35 m"一起决定了**角径能保住到多大**。
 * 舷窗实测 ~4.55 m 远、1.2 × 0.8 m（半角 7.5° × 5.0°），
 * 而这里能画到的半角约 `asin((0.90×10 − 4.9)/9) ≈ 26°` —— 已经是舷窗视野的 3 倍以上，
 * 也就是**贴脸时窗内全是天体表面**。再往里需要的不是更大的球，而是 T2 曲壳带
 * （以眼睛为心的内表面穹顶），那才谈得上"看得见地表在放大"。
 */
internal const val SKY_BODY_DEPTH_FRACTION = 0.90

/**
 * 抵达逼近动画的时长（秒）。
 *
 * 1.4 s 与退出跃迁的 `AC` 抖动（2 s）大致同长：天体逼近完成时抖动还在收尾，
 * 两件事读起来是"同一次减速"。再短会像瞬移，再长会让玩家等一个不动的画面。
 */
internal const val STAR_ARRIVAL_APPROACH_SECONDS = 1.4f

/**
 * 抵达逼近的**起点距离上限**（米）：远平面预算下限，不是天文事实。
 *
 * 起点距离本来是"起点角径"反算出来的（14° ÷ 0.05 ⇒ 到站距离的 20 倍）。
 * 调用处会再与**本窗到站距**取 max：天球半径 ≥ 2 km 时到站距本身就超过 300 m，
 * 若仍用裸 300 会触发 `forArrival` 前置检查失败，星体一层都挂不上
 * （2026-11-03：`远平面预算不能小于到站距离：max=300 arrival=2000`，窗外只剩轨道环）。
 *
 * 真机 P0 量出远平面后，应改成 `0.8 × 实测远平面`；在那之前宁可起点被压到
 * 到站距（无扑面动画、满尺寸出现），也不能让真球装失败。
 */
internal const val APPROACH_MAX_START_DISTANCE_M = 300f

/**
 * 星体表面的默认种子。
 *
 * 只在"还没有任何恒星"时占位；真正的种子由 [starSeedOf] 按天体名派生。
 * 派生而不是随机：同一个系统每次看到的表面必须一样，否则截图前后对比时
 * 米粒组织与黑子的位置会变，无法判断改动有没有效果。
 */
internal const val STAR_DEFAULT_SEED = 0x5EA7_0001L

/**
 * 由天体名派生星体表面种子。
 *
 * 用 `fnv1a64` 而不是 `hashCode()`：Kotlin 字符串哈希是 32 位，几百万个系统里
 * 冲突概率不可忽略（两颗星长成同一张脸）；FNV-1a 64 位与星表 / 天体布局用的是同一套。
 *
 * @param label 天体名（系统内中心天体的编号，全局唯一）
 * @return 64 位种子；`label` 为空时退回 [STAR_DEFAULT_SEED]
 */
internal fun starSeedOf(label: String): Long =
    if (label.isEmpty()) STAR_DEFAULT_SEED else fnv1a64("star/$label")

/**
 * 关掉一个 GPU 网格资源，失败只记日志。
 *
 * 为什么不直接 `mesh.close()`：`close()` 在资源已经被平台回收（例如舞台先一步拆掉）时
 * 会抛异常；释放路径上抛异常会把后面的清理一起中断，所以逐个包一层。
 *
 * @param mesh 要释放的网格
 * @param label 日志里的中文名（哪种网格），方便定位是哪一份没关掉
 */
internal fun closeQuietly(mesh: MeshResource, label: String) {
    runCatching { mesh.close() }
        .onFailure { Log.w(TAG_PORTHOLE_SPACE, "PORTHOLE-SPACE: 释放$label 失败 -> ${it.message}") }
}

/**
 * 把一张贴图交给无光照材质（**带有效性守卫**），供舷窗 / 星空各层统一使用。
 *
 * 平台这个写入是**异步生效**的（见 [com.spacetraveler.platform.TextureBinding] 文件头），
 * 所以"贴图已关闭"必须在调用点就挡住：`runCatching` 拦不住线程池里那条协程的异常，
 * 它会把整个组合作用域带走（2026-11-30 木星出舱闪退的成因）。
 *
 * @param texture 贴图（所有权仍归调用方，本函数不会 `close()`）
 * @param site 日志站点短标签（例：`"星点晕圈"`）
 * @return `true` = 已交给平台
 */
internal fun UnlitMaterial.bindGuarded(texture: TextureResource, site: String): Boolean =
    com.spacetraveler.platform.TextureBinding.bindBaseColor(this, texture, site)

/**
 * 纳秒 → 毫秒的除数。
 *
 * 用 `Long` 除法（整数毫秒）而不是浮点：建窗耗时的判据是"有没有越过 ANR 线"，
 * 亚毫秒精度没有意义，而整数日志更好比对。
 */
internal const val NANOS_PER_MILLISECOND = 1_000_000L

/**
 * 单调时钟的毫秒数（`System.nanoTime` 时基）。
 *
 * 退避计时必须用单调时钟：墙钟会被对时 / 用户改时间拉走，退避可能变成"很久不重试"
 * 或"立刻重试"。
 */
internal fun nowMilliseconds(): Long = System.nanoTime() / NANOS_PER_MILLISECOND

/** 中心天体建失败后的首次重试间隔（毫秒）。1 s ≈ 一次烘焙的时长，太短等于没退避。 */
internal const val STAR_LAYER_RETRY_INITIAL_DELAY_MS = 1_000L

/** 中心天体建失败后的重试间隔上限（毫秒）。8 s：可恢复的资源池紧张仍能在几秒内自愈。 */
internal const val STAR_LAYER_RETRY_MAX_DELAY_MS = 8_000L

/** 天球系中先转盘面再偏航，窗口外层统一乘飞行或地平姿态。 */
internal class GalaxyBandPose {
    private var yaw = 0f
    private var pole = Vec3.UP
    private var disk = FlightQuat.IDENTITY
    var bandToSky = FlightQuat.IDENTITY
        private set
    var starsToSky = FlightQuat.IDENTITY
        private set

    fun update(yawRadians: Float, axis: Vec3, orientation: FlightQuat): Boolean {
        if (!yawRadians.isFinite()) return false
        if (axis == pole && orientation == disk && kotlin.math.abs(yawRadians - yaw) < BAND_YAW_EPSILON_RADIANS) {
            return false
        }
        pole = axis
        disk = orientation
        yaw = yawRadians
        val normal = if (axis.lengthSquared() < BAND_YAW_AXIS_EPSILON_SQUARED) Vec3.UP else axis.normalized()
        bandToSky = FlightQuat.fromAxisAngle(normal, yaw) * disk
        // SkyStarPlacement 是同一星系的远方恒星方向场。盘内位置只改变弥散光的视线，
        // 不应把整片远星绕银极转动。两层仍使用同一盘面法线。
        starsToSky = (disk * com.spacetraveler.universe.GalaxySkyPlacement.equatorialToLocal).normalized()
        return true
    }
}
