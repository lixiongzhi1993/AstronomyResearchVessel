package com.spacetraveler.window.demo

import android.util.Log
import com.spacetraveler.debug.DEBUG_FLOATING_GLASS_SAMPLE
import com.spacetraveler.debug.DEBUG_MULTI_PORTHOLE_LAYOUT
import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.RoomSurfaceSet
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.Shape2D
import kotlin.math.sqrt

/**
 * 一扇已摆进注册表的测试舷窗。
 *
 * @param id 注册表分配的 id
 * @param label 中文说明（日志 / 交接文档用）
 * @param attachedToWall 是否贴在承载面上。`false` 的那扇只有玻璃，窗内没有星空
 */
data class PlacedPorthole(
    val id: Long,
    val label: String,
    val attachedToWall: Boolean,
)

/**
 * 多舷窗测试布置的结果。
 *
 * @param placed 本次新建的全部舷窗（贴墙的 + 悬浮对照窗）
 */
class MultiPortholeLayoutResult(val placed: List<PlacedPorthole>) {

    /**
     * 不贴墙那扇窗要用的"空中坐标系"（按记录 id 索引）。
     *
     * `PortholeScene` 拿它来摆放 `host == null` 的窗：记录里没有墙可参照，
     * 位置只能由布置方显式给出（见 `PortholeScene.detachedFrames` 的注释）。
     */
    val detachedFrames: Map<Long, PlaneFrame> =
        placed.filterNot { it.attachedToWall }.associate { it.id to FREE_STANDING_FRAME }

    /** 一句话摘要（一次性打进日志，便于对着截图核对）。 */
    fun describe(): String =
        placed.joinToString(separator = "；") { item ->
            "#${item.id} ${item.label}（${if (item.attachedToWall) "贴墙=有星空" else "悬浮=仅玻璃"}）"
        }
}

/**
 * **五向观察舷窗**：天顶 / 地面 / 左墙 / 右墙 / 后墙，各一扇**尺寸适中**的窗。
 *
 * ## 需求
 *
 * 负责人 2026-11-05：*"增加上下左右后，5 个方向的观察舷窗（尺寸适中即可，不要占整面墙）"*。
 * 前墙那扇整墙风挡**不动**（它是船头视野，见 `installFlightViewport`）；
 * 这里只补另外五个方向，用于实测"星尘在每扇窗的局部坐标里是否都对"。
 *
 * ## 为什么这五个方向必须齐
 *
 * 星尘几何烘在**窗面局部坐标**里，`v_rel = −(v_local + ω_local × p)`。
 * 前窗做对了、侧窗 / 后窗 / 顶窗做错了这类缺陷，只看前窗的截图发现不了：
 *
 * | 动作 | 前 / 后窗 | 左 / 右窗 | 顶 / 底窗 |
 * | --- | --- | --- | --- |
 * | 前进 | 迎面冲来（后窗反向） | 横向掠过 | 横向掠过 |
 * | 原地偏航 | 有前后分量 | 一侧迎面、一侧流走 | 横向掠过 |
 * | 原地翻滚 | 绕视线轴切向转 | 切向 + 前后分量 | 绕视线轴切向转 |
 *
 * ## 尺寸
 *
 * 半径 0.26–0.30 m（直径 0.5–0.6 m，加 7 cm 边框后约 0.65–0.75 m）。
 * 之所以不再放大：整墙风挡已经负责"大视野"，这五扇的职责是**多朝向取证**；
 * 窗越大、同时开六扇 Portal 的星空层内存与绘制开销越高（BUG-0005 / BUG-0032 的教训）。
 *
 * ## 什么时候用
 *
 * 组合根在**注册表为空**（首次进入房间）时调用，并把五扇都记成 `REAL` 贴墙记录，
 * 等价于"加载了一份已保存的舷窗布置"，不经过编辑会话。
 *
 * @param registry 舷窗注册表（唯一写者）
 * @param surfaces 本次房间扫描得到的各方位承载面
 * @param style 新窗的边框样式（默认中粗 / 黑色）
 */
fun installObservationPortholes(
    registry: PortholeRegistry,
    surfaces: RoomSurfaceSet,
    style: PortholeStyle = PortholeStyle(),
): MultiPortholeLayoutResult {
    val placed = placeSlots(registry, surfaces, OBSERVATION_SLOTS, style)
    if (placed.isEmpty()) {
        Log.w(TAG_MULTI_PORTHOLE, "OBSERVATION-PORTHOLE: 一个面都没找到，五向观察窗没有装上")
    }
    return MultiPortholeLayoutResult(placed)
}

/**
 * 多舷窗测试布置：把不同形状的舷窗装到**上下左右前后**六个面上，检验同时开多扇窗的效果。
 *
 * ## 布置表（对应需求：正三角形 / 正七边形 / 圆形 / 椭圆，上 / 下 / 左 / 右）
 *
 * | 面 | 形状 | 说明 |
 * | --- | --- | --- |
 * | 前墙 | 正五边形 | 正对玩家视角，检验"最常看的那扇"的边框与厚度观感 |
 * | 左墙 | 正三角形 | 边数最少的一档，最容易看出多边形采样是否对 |
 * | 右墙 | 正七边形 | 奇数边、非对称，检验边框带在非对称轮廓上是否均匀 |
 * | 天花板 | 圆形 | 向上看；圆的采样段数最多，检验三角化 |
 * | 地板 | 椭圆 | 向下看；长短轴不等，检验边框带在曲率变化处不出缺口 |
 *
 * 前墙可以摆窗：2026-10-31 起旧的矩形舷窗已删除（场景里只剩组合几何舷窗），
 * 前墙空出来了，正好用来验证"正对玩家"的那扇。
 *
 * 三种多边形取 3 / 5 / 7 边，而不是重复同一个形状：
 * 这样一眼就能看出"每个面各自一套坐标系"有没有搞混。
 *
 * ## 为什么每扇都是 `REAL` + 贴墙
 *
 * 需求是"贴墙附着后窗内才看得到星空"。测试布置必须让四扇都贴在面上，
 * 才能验证"多扇同时开 Portal"的观感与开销；不贴墙那一态另有一扇对照窗（见下）。
 *
 * ## 悬浮对照窗（不贴墙 = 只是玻璃）
 *
 * 模拟器只产生 2D 触摸，抓不到 3D 实体（KB C13），所以"把窗从墙上拿下来"没法用手演示。
 * 这里额外摆一扇 `host = null` 的窗在侧前方：它和贴墙的几扇**同时**出现，
 * 一张截图就能对比"贴墙的有星空 / 悬浮的只有玻璃"。
 *
 * ## 什么时候用
 *
 * 只在调试开关 [DEBUG_MULTI_PORTHOLE_LAYOUT] 打开时由组合根调用。
 * 它直接往注册表里写 `REAL` 记录（相当于"加载已保存的舷窗"），
 * 不经过编辑会话 —— 编辑会话的规则（融合需要真实窗等）仍然只服务于玩家操作。
 *
 * @param registry 舷窗注册表（唯一写者）
 * @param surfaces 本次房间扫描得到的各方位承载面
 * @param style 新窗的边框样式（默认中粗 / 黑色）
 */
fun installMultiPortholeLayout(
    registry: PortholeRegistry,
    surfaces: RoomSurfaceSet,
    style: PortholeStyle = PortholeStyle(),
): MultiPortholeLayoutResult {
    val placed = placeSlots(registry, surfaces, DEMO_SLOTS, style)

    if (DEBUG_FLOATING_GLASS_SAMPLE) {
        val id = placeFloatingGlass(registry, style)
        placed += PlacedPorthole(id = id, label = "悬浮玻璃对照窗（圆形）", attachedToWall = false)
        Log.i(TAG_MULTI_PORTHOLE, "MULTI-PORTHOLE: 装上悬浮玻璃对照窗 id=$id")
    }

    if (placed.isEmpty()) {
        Log.w(TAG_MULTI_PORTHOLE, "MULTI-PORTHOLE: 一个面都没找到，测试布置没有生效")
    }
    return MultiPortholeLayoutResult(placed)
}

/**
 * 把一组槽位逐个装到对应的承载面上。
 *
 * 面不存在（房间没扫到那一侧）时跳过该槽位并记一条警告 —— **不**让整次布置失败：
 * 少一扇窗只是少一个取证角度，装不上整批才是真问题。
 *
 * @return 实际装上的舷窗（可能少于槽位数）
 */
private fun placeSlots(
    registry: PortholeRegistry,
    surfaces: RoomSurfaceSet,
    slots: List<DemoSlot>,
    style: PortholeStyle,
): MutableList<PlacedPorthole> {
    val placed = mutableListOf<PlacedPorthole>()
    slots.forEach { slot ->
        val surface = surfaces.allOf(slot.kind).firstOrNull()
        if (surface == null) {
            Log.w(TAG_MULTI_PORTHOLE, "MULTI-PORTHOLE: 房间没有可用「${slot.kind}」面，跳过 ${slot.label}")
            return@forEach
        }
        val id = placeAttached(registry, surface, slot, style)
        placed += PlacedPorthole(id = id, label = slot.label, attachedToWall = true)
        // 窗心打到世界坐标：地面窗要不要让开星图桌，靠这一行核对（平面坐标读不出左右）
        val centerWorld = registry.find(id)?.anchor?.let { anchor -> surface.frame.toWorld(anchor) }
        val centerText =
            centerWorld?.let {
                String.format(java.util.Locale.US, "(%.2f,%.2f,%.2f)", it.x, it.y, it.z)
            }
        Log.i(
            TAG_MULTI_PORTHOLE,
            "MULTI-PORTHOLE: 装上 ${slot.label} id=$id 面=${surface.describe()}" +
                (centerText?.let { text -> " 窗心=$text" } ?: ""),
        )
    }
    return placed
}

/**
 * 一个测试位置：要装在哪一类面上、用哪种形状。
 *
 * @param kind 目标面的方位
 * @param label 中文说明（同时决定日志与交接文档里的称呼）
 * @param shape 形状规格
 * @param lateralM 落点沿 Stage **−X（玩家左侧）**额外偏移的米数。见 [FLOOR_LEFT_OFFSET_M]
 */
private data class DemoSlot(
    val kind: SurfaceKind,
    val label: String,
    val shape: ShapeSpec,
    val lateralM: Float = 0f,
)

/** 形状规格：只描述"多大、几条边"，落点由面决定。 */
private sealed interface ShapeSpec {
    /** 正多边形：边数 + 外接圆半径（米）。 */
    data class Polygon(val sideCount: Int, val circumradiusM: Float) : ShapeSpec

    /** 圆：半径（米）。 */
    data class Circle(val radiusM: Float) : ShapeSpec

    /** 椭圆：半长轴 + 半短轴（米）。 */
    data class Ellipse(val semiMajorM: Float, val semiMinorM: Float) : ShapeSpec

    /** 这个形状"从中心到最远点"的距离（米），用于留出边框与墙面边距。 */
    fun outerRadiusM(): Float =
        when (this) {
            is Polygon -> circumradiusM
            is Circle -> radiusM
            is Ellipse -> semiMajorM
        }
}

/**
 * **默认房间布置**用的五向观察窗表（不含前墙）。
 *
 * 前墙由整墙风挡负责（`installFlightViewport`），这里只补另外五个方向：
 * 后 / 左 / 右 / 顶 / 底。尺寸取 0.26–0.30 m 半径，见 [installObservationPortholes]。
 *
 * 形状仍然各异（三角 / 七边 / 六边 / 圆 / 椭圆）：**每个面一套坐标系**，
 * 形状不同才能在截图里一眼认出"哪扇窗是哪一个方向"，也能顺带验证边框带在各轮廓上的采样。
 */
private val OBSERVATION_SLOTS =
    listOf(
        // 后墙：与前进方向相反。前进时这里的尘埃**朝窗外流走**（远离观察者），
        // 与前三扇窗的"迎面冲来"在局部坐标里符号相反 —— 最容易被漏测的一向。
        DemoSlot(SurfaceKind.BACK, "后墙 / 正六边形", ShapeSpec.Polygon(sideCount = 6, circumradiusM = 0.28f)),
        DemoSlot(SurfaceKind.LEFT, "左墙 / 正三角形", ShapeSpec.Polygon(sideCount = 3, circumradiusM = 0.30f)),
        DemoSlot(SurfaceKind.RIGHT, "右墙 / 正七边形", ShapeSpec.Polygon(sideCount = 7, circumradiusM = 0.30f)),
        // 顶 / 底：翻滚时这里的尘埃沿窗面转圈，**不应有上下方向的轨迹**（ω × p 的竖直分量 ∝ p_x）。
        DemoSlot(SurfaceKind.CEILING, "天花板 / 圆形", ShapeSpec.Circle(radiusM = 0.28f)),
        // 地面：横向让开 1.0 m（见 [FLOOR_LEFT_OFFSET_M]）。全息星图沙盘的圆柱桌立在
        // 正前方 1.05 m，桌底投影正好压住"正前方 1 m"那个默认落点。
        DemoSlot(
            SurfaceKind.FLOOR,
            "地面 / 椭圆",
            ShapeSpec.Ellipse(semiMajorM = 0.30f, semiMinorM = 0.20f),
            lateralM = FLOOR_LEFT_OFFSET_M,
        ),
    )

/**
 * 测试布置表：**六向各一扇**。
 *
 * 为什么必须六向齐：星尘的几何烘在**窗面局部坐标**里，`v_rel = −(v_local + ω_local × p)`。
 * 前窗做对了、侧窗 / 后窗 / 顶窗做错了这类缺陷，只看前窗的截图是发现不了的。
 * 六向齐备后，"前进 / 后退 / 原地偏航 / 原地翻滚 / 前进翻滚"每种动作都能在同一张
 * 场景里被六个不同朝向的窗同时检验（2026-11-05 用户要求）。
 *
 * 尺寸都取 0.30–0.36 m 半径：直径 0.6–0.7 m，加 7 cm 边框后约 0.8 m 宽 ——
 * 在 2.4 m 外的墙上占视野十几度，既看得清形状差异，又不会互相挤在一起。
 */
private val DEMO_SLOTS =
    listOf(
        DemoSlot(SurfaceKind.FRONT, "前墙 / 正五边形", ShapeSpec.Polygon(sideCount = 5, circumradiusM = 0.30f)),
    ) + OBSERVATION_SLOTS

/**
 * 在一个承载面上装一扇真实舷窗。
 *
 * @return 新记录 id
 */
private fun placeAttached(
    registry: PortholeRegistry,
    surface: HostSurface,
    slot: DemoSlot,
    style: PortholeStyle,
): Long {
    val center = spawnPointOn(surface, slot.shape, slot.lateralM)
    val outline = buildShape(slot.shape, center).outlinePolygon()
    val id = registry.allocateId()
    registry.add(
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = style,
            // 程序自动铺的窗（调试五向窗 / 六向测试窗）：与整墙窗同一口径，
            // 房间缩小后允许"放不进当前墙就按当前墙重铺"（2026-12-10）。
            autoInstalled = true,
            // 贴上去了：`PortholeScene` 会为它建一套星空，窗内看得见星
            host = surface.hostPlane,
            anchor = centroidOf(outline, center),
        ),
    )
    return id
}

/**
 * 造一扇**不贴墙**的真实舷窗：窗面只会是玻璃。
 *
 * 它的坐标系是空中一块假想的竖直面（法线朝玩家 `+Z`），位置在玩家右前方：
 * 既不挡前墙那扇正五边形，又能在同一张截图里和贴墙的窗并排比较。
 */
private fun placeFloatingGlass(registry: PortholeRegistry, style: PortholeStyle): Long {
    val spec = ShapeSpec.Circle(radiusM = 0.24f)
    val center = Point2(0f, 0f)
    val outline = buildShape(spec, center).outlinePolygon()
    val id = registry.allocateId()
    registry.add(
        PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = style,
            // 关键：host 为 null = 不贴墙 = 窗面只能是玻璃，看不见星空
            host = null,
            anchor = center,
        ),
    )
    return id
}

/**
 * 形状在某面平面坐标里的有效重心。
 *
 * 轮廓是精确的形状采样，重心就用它的面积重心；算不出来（退化）时退回几何中心，
 * 避免 `anchor` 变 null 或跳到原点。
 */
private fun centroidOf(outline: List<Point2>, fallback: Point2): Point2 =
    com.spacetraveler.window.shape.polygonCentroid(outline).takeIf { it.isFinite() } ?: fallback

/** `Point2` 分量是否为有限值（退化轮廓会产生 NaN，不能写进记录）。 */
private fun Point2.isFinite(): Boolean = !(x.isNaN() || y.isNaN() || x.isInfinite() || y.isInfinite())

/**
 * 按规格造形状，中心放在 [center]（平面坐标，米）。
 *
 * 椭圆的半焦距由 `c = √(a² − b²)` 算出：两个焦点对称落在中心两侧，
 * 这样 `EllipseShape` 的 `semiMinorM` 才真的等于 [ShapeSpec.Ellipse.semiMinorM]。
 */
private fun buildShape(spec: ShapeSpec, center: Point2): Shape2D =
    when (spec) {
        is ShapeSpec.Polygon -> RegularPolygonShape(spec.sideCount, center, spec.circumradiusM)
        is ShapeSpec.Circle -> EllipseShape.circle(center, spec.radiusM)
        is ShapeSpec.Ellipse -> {
            val halfFocalM =
                sqrt((spec.semiMajorM * spec.semiMajorM - spec.semiMinorM * spec.semiMinorM).coerceAtLeast(0f))
            EllipseShape(
                focusA = Point2(center.x - halfFocalM, center.y),
                focusB = Point2(center.x + halfFocalM, center.y),
                semiMajorM = spec.semiMajorM,
            )
        }
    }

/**
 * 窗心在承载面上的落点（平面坐标，米）。
 *
 * 判据是"玩家看得到它"：
 *
 * - **墙**：把玩家眼睛投到墙面上（`x` 沿墙面水平、`y` 沿墙面竖直），
 *   所以窗就在玩家正对的位置，而不是 7 m 长墙的中心；
 * - **地板 / 天花板**：把"玩家前方 [FLOOR_CEILING_FORWARD_M] 米"那一点投上去。
 *   正头顶 / 正脚下要仰到 90° 才看得见，往前挪一点既自然又能进截图。
 *
 * 最后把落点夹进面内（留出形状半径 + 边框 + 边距），保证整扇窗压在面上。
 *
 * @param surface 目标承载面
 * @param spec 形状规格（只用它的外接半径来算边距）
 * @param lateralM 落点沿 Stage −X（玩家左侧）的额外偏移（米）。见 [FLOOR_LEFT_OFFSET_M]
 */
private fun spawnPointOn(surface: HostSurface, spec: ShapeSpec, lateralM: Float = 0f): Point2 {
    val frame = surface.frame
    val probe =
        if (surface.kind == SurfaceKind.FLOOR || surface.kind == SurfaceKind.CEILING) {
            Vec3(lateralM, PLAYER_EYE_HEIGHT_M, -FLOOR_CEILING_FORWARD_M)
        } else {
            Vec3(lateralM, PLAYER_EYE_HEIGHT_M, 0f)
        }
    val projected = frame.toPlane(probe)
    val marginM = spec.outerRadiusM() + FRAME_BAND_RESERVE_M + SURFACE_EDGE_MARGIN_M
    val limitX = (frame.halfWidthM - marginM).coerceAtLeast(0f)
    val limitY = (frame.halfHeightM - marginM).coerceAtLeast(0f)
    return Point2(
        x = projected.x.coerceIn(-limitX, limitX),
        y = projected.y.coerceIn(-limitY, limitY),
    )
}

/** 玩家眼睛离地高度（米）。只用于把落点投到面上，Stage 原点在玩家脚下。 */
internal const val PLAYER_EYE_HEIGHT_M = 1.6f

/**
 * 地板 / 天花板舷窗沿玩家前方偏移的距离（米）。
 *
 * 1.0 m：眼睛离地 1.6 m 时，正前方 1 m 的天花板点约抬头 55°，低头看地板约 60°，
 * 都在人的自然视野内，也能进入截图。
 */
private const val FLOOR_CEILING_FORWARD_M = 1.0f

/**
 * 地面观察窗让开全息星图沙盘的横向偏移（米，Stage −X = 玩家左侧，负值即向左）。
 *
 * **为什么必须有这个偏移**：星图沙盘的圆柱桌（半径 0.34 m）就立在正前方 1.05 m，
 * 桌底在 Stage 上的投影是 z∈[−1.39,−0.71]、x∈[−0.34,0.34] 的一个圆，正好压住
 * "正前方 1 m"这个默认落点 —— 2026-11-13 用户反馈「圆柱星图桌面落在地面舷窗上
 * 有重叠遮挡」。桌是常驻展件、地面窗是观察布置，让位的应该是窗。
 *
 * 1.0 m 的取法：几何硬下限是 [FLOOR_CLEARANCE_MIN_M]（0.64 m），
 * 取 1.0 m 留 0.36 m 余量，且仍落在玩家一低头就能看到的左前方（约 45°）。
 */
internal const val FLOOR_LEFT_OFFSET_M = -1.0f

/**
 * 地面窗与星图桌**不重叠**所需的最小横向间距（米）。
 *
 * = 地面椭圆窗半长轴 0.30 m + 星图桌半径 0.34 m。比这更小，桌面投影就会擦到窗沿。
 * 由 `MultiPortholeLayoutTest` 卡住 [FLOOR_LEFT_OFFSET_M] 不得小于它。
 */
internal const val FLOOR_CLEARANCE_MIN_M = 0.64f

/**
 * 边框带宽度预留（米）。
 *
 * 取最粗一档 11 cm 再加一点余量：测试布置用的是默认中粗 7 cm，
 * 但玩家之后可能换更粗的边框，留够就不用重新摆窗。
 */
private const val FRAME_BAND_RESERVE_M = 0.13f

/** 窗边到面边的最小留白（米）：与吸附规则里的 5 cm 一致。 */
internal const val SURFACE_EDGE_MARGIN_M = 0.05f

/**
 * 悬浮玻璃对照窗的空中坐标系。
 *
 * 原点在玩家右前方 1.6 m、离地 1.25 m；法线朝玩家（`+Z`），
 * 与墙上那几扇**不在同一位置**，并排看得到"贴墙 = 星空 / 悬浮 = 玻璃"。
 *
 * 半宽高给 1 m 只是占位：这扇窗不贴墙，`HostPlane` 的边界判定用不到它。
 */
private val FREE_STANDING_FRAME =
    PlaneFrame(
        originM = Vec3(FLOATING_SAMPLE_X_M, FLOATING_SAMPLE_Y_M, FLOATING_SAMPLE_Z_M),
        rightAxis = Vec3(1f, 0f, 0f),
        upAxis = Vec3(0f, 1f, 0f),
        normalAxis = Vec3(0f, 0f, 1f),
        halfWidthM = 1f,
        halfHeightM = 1f,
    )

/** 悬浮对照窗的位置（米，Stage 坐标）：玩家右前方、略低于视线。 */
private const val FLOATING_SAMPLE_X_M = 0.85f
private const val FLOATING_SAMPLE_Y_M = 1.25f
private const val FLOATING_SAMPLE_Z_M = -1.6f

private const val TAG_MULTI_PORTHOLE = "SpaceTraveler"
