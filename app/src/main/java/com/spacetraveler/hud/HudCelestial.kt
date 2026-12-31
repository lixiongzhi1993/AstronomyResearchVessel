package com.spacetraveler.hud

import com.spacetraveler.universe.MoonDiagram

import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.universe.GalaxyClass
import com.spacetraveler.universe.GalaxyMorphology
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.centerKindToTargetKind
import kotlin.math.cos
import kotlin.math.sin

/**
 * hud-2 当前展示的是哪一档天文结构。
 *
 * 判定优先级（用户需求第 5 条）：**已登录在天体表面 ⇒ 天体页**；否则按所在层级
 * 从细到粗：行星系 → 星系 → 星系团。
 */
enum class HudCelestialMode {

    /** 星系团：只画文字资料。 */
    CLUSTER,

    /** 星系：星系形态示意图 + 名称。 */
    GALAXY,

    /** 行星系：轨道线与天体相对位置示意图（可选中 / 锁定）。 */
    SYSTEM,

    /** 已登录天体：天体球面示意 + 名称。 */
    BODY,
    ;

    /** 日志用中文名。 */
    val label: String
        get() = when (this) {
            CLUSTER -> "星系团"
            GALAXY -> "星系"
            SYSTEM -> "行星系"
            BODY -> "天体"
        }
}

/**
 * 星系形态（只用于**画示意图**）。
 *
 * 真实星表的 `GalaxyClass` 有 6 档，这里合并成 4 种画法：
 * 椭圆 / 不规则各一种，螺旋与棒旋共用"旋臂"画法（棒旋多画一条棒）。
 */
enum class HudGalaxyVisual {

    /** 不画星系形态（集群页 / 行星系页 / 天体页）。 */
    NONE,

    /** 螺旋。 */
    SPIRAL,

    /** 棒旋。 */
    BARRED_SPIRAL,

    /** 椭圆。 */
    ELLIPTICAL,

    /** 不规则。 */
    IRREGULAR,
}

/**
 * 页面上的"实物示意"参数（不承载任何模拟状态，只是画法）。
 *
 * @param galaxy 星系形态（[HudGalaxyVisual.NONE] = 不画）
 * @param bodyTintArgb 天体球面底色（`null` = 不画天体）
 * @param banded `true` = 画水平条带（气态巨行星 / 恒星观感）
 * @param seed 确定性的抖动种子（同一天体每次画出来一样）
 */
data class HudCelestialVisual(
    val galaxy: HudGalaxyVisual = HudGalaxyVisual.NONE,
    val bodyTintArgb: Int? = null,
    val banded: Boolean = false,
    val seed: Long = 0L,
)

/**
 * 轨道图上的一颗天体。
 *
 * @param name 名称（选中时显示在旁边）
 * @param orbitFraction 轨道的归一化示意半径（0..1）；0 = 最内侧
 * @param azimuthDegrees 当前相位角（度，0 = 右）；来自项目既有的确定性相位
 * @param tintArgb 点的颜色（按天体类型）
 * @param kindLabel 类型短标签（`行星` / `矮行星` / `卫星` / `恒星`）
 * @param targetId 可锁定目标的 id（`FlightSession.systemBodyList()` 的键）；`null` = 不可锁定
 */
data class HudDiagramBody(
    val name: String,
    val orbitFraction: Float,
    val azimuthDegrees: Float,
    val tintArgb: Int,
    val kindLabel: String,
    val targetId: String? = null,
    val isCenter: Boolean = false,
    /** 卫星沿用母行星的外圈位置，另有自己的局部轨道。 */
    val moon: MoonDiagram? = null,
    /** 行星半径占可用径向区间的上限，卫星继承母行星的尺寸基准。 */
    val bodyFraction: Float = 1f,
)

/**
 * hud-2：所在天文结构信息页（用户需求第 5 条）。
 *
 * @param title 标题
 * @param mode 当前档位
 * @param name 结构名（星系团 / 星系 / 行星系 / 天体）
 * @param lines 文字资料行（星系团页是主角；其他页是辅助读数）
 * @param visual 实物示意参数
 * @param bodies 轨道图天体（仅 [HudCelestialMode.SYSTEM] 有）
 * @param selectedIndex 被点选的天体下标（黄圈）；`null` = 没有选中
 * @param lockedIndex 已锁定的天体下标（绿圈）；`null` = 没有
 * @param use3dModel 是否由组合根在面板前叠真实 3D 模型（贴图只留文字）；
 *   `false` 时退回贴图里的二维示意图（模拟器兜底与 JVM 测试用）
 */
data class HudCelestialPage(
    override val title: String,
    val mode: HudCelestialMode,
    val name: String,
    val lines: List<String> = emptyList(),
    val visual: HudCelestialVisual = HudCelestialVisual(),
    val bodies: List<HudDiagramBody> = emptyList(),
    val selectedIndex: Int? = null,
    val lockedIndex: Int? = null,
    val use3dModel: Boolean = true,
) : HudPage

/** hud-2 的一行式读法。 */
fun HudCelestialPage.describeCelestial(): String =
    buildString {
        append(title)
        append(" | 档位=")
        append(mode.label)
        append(" 名称=")
        append(name)
        lines.forEach { append(" | ").append(it) }
        if (bodies.isNotEmpty()) {
            append(" | 天体=")
            append(bodies.size)
            append("[")
            bodies.forEachIndexed { index, body ->
                if (index > 0) append(" ")
                if (index == selectedIndex) append("*")
                if (index == lockedIndex) append("✓")
                append(body.name)
                append(" r=")
                append(String.format(java.util.Locale.US, "%.2f", body.orbitFraction))
                append(" az=")
                append(String.format(java.util.Locale.US, "%.0f", body.azimuthDegrees))
            }
            append("]")
        }
    }

/**
 * 行星系轨道图的**几何唯一来源**（光栅化与命中判定共用）。
 *
 * ## 为什么用对数刻度
 *
 * 行星半长轴跨好几个数量级（水星 0.39 AU、海王星 30 AU）。线性刻度下内侧四颗
 * 挤在圆心附近，玩家点不中；对数刻度把"相对顺序"保住，同时让每颗都有一块可点的面积。
 * 用户明确"不要求使用真实比例"，所以这是被需求允许的简化。
 *
 * ## 为什么长宽要分开算
 *
 * 贴图是 640×512（宽高比 1.25），归一化 u/v 的单位长度不同。要让轨道看起来是**圆**，
 * v 方向半径必须乘 640/512。写成一个系数 [V_PER_U]，只此一处。
 */
object HudSystemDiagramLayout {

    /** 圆心（归一化）：横向居中，纵向略高于几何中心（给标题与底部读数留位）。 */
    const val CENTER_U = 0.5f

    /** 圆心纵坐标。 */
    const val CENTER_V = 0.5f

    /** 最内侧轨道的半径（归一化 u）：太小会与中心天体叠在一起。 */
    const val MIN_RADIUS_U = 0.075f

    /** 最外侧轨道的半径（归一化 u）：再大就会压到标题或底部按钮。 */
    const val MAX_RADIUS_U = 0.295f
    private const val FAMILY_MIN = 0.06f
    private const val FAMILY_MAX = 0.337f

    /** 归一化 v 半径 / u 半径：贴图宽高比（640 / 512）。 */
    const val V_PER_U = 640f / 512f

    /** 天体点半径（归一化 u）：约 0.012 × 640 ≈ 7.7 px。 */
    const val BODY_RADIUS_U = 0.012f

    /** 选中环半径（归一化 u）。 */
    const val SELECT_RING_U = 0.026f

    /** 选中环半径（归一化 v）。 */
    const val SELECT_RING_V = SELECT_RING_U * V_PER_U

    private fun orbitRadius(fraction: Float, spread: Boolean): Float {
        val start = if (spread) FAMILY_MIN else MIN_RADIUS_U
        val end = if (spread) FAMILY_MAX else MAX_RADIUS_U
        return start + (end - start) * fraction.coerceIn(0f, 1f)
    }

    /**
     * 某颗天体在面板上的位置（归一化）。
     *
     * @param orbitFraction 轨道归一化半径（0..1，超界钳住）
     * @param azimuthDegrees 相位角（度，0 = 右，逆时针为正 —— 与贴图 v 轴向下相反）
     */
    fun pointOf(orbitFraction: Float, azimuthDegrees: Float, spread: Boolean = false): HudPanelPoint {
        val radiusU = orbitRadius(orbitFraction, spread)
        val radians = Math.toRadians(azimuthDegrees.toDouble())
        // 贴图 v 向下，所以 sin 取负才是"逆时针"
        return HudPanelPoint(
            u = CENTER_U + cos(radians).toFloat() * radiusU,
            v = CENTER_V - sin(radians).toFloat() * radiusU * V_PER_U,
        )
    }

    /** 某颗天体在面板上的位置。 */
    fun bodyRadiusOf(body: HudDiagramBody): Float =
        minOf(BODY_RADIUS_U, (FAMILY_MAX - FAMILY_MIN) * body.bodyFraction)

    fun pointOf(body: HudDiagramBody): HudPanelPoint {
        if (body.isCenter) return HudPanelPoint(CENTER_U, CENTER_V)
        val parent = pointOf(body.orbitFraction, body.azimuthDegrees, body.bodyFraction < 1f)
        val moon = body.moon ?: return parent
        val distance = moon.distance(bodyRadiusOf(body))
        return HudPanelPoint(parent.u + moon.x * distance, parent.v - moon.y * distance * V_PER_U)
    }

    /** 轨道圆心，面板归一化坐标。 */
    fun originOf(body: HudDiagramBody): HudPanelPoint =
        if (body.moon == null) HudPanelPoint(CENTER_U, CENTER_V)
        else pointOf(body.orbitFraction, body.azimuthDegrees, body.bodyFraction < 1f)

    /** 轨道半径，按面板宽度归一化。 */
    fun radiusOf(body: HudDiagramBody): Float =
        body.moon?.distance(bodyRadiusOf(body)) ?: orbitRadius(body.orbitFraction, body.bodyFraction < 1f)

    /**
     * 落点命中的天体下标（取最近的、且在容差内的一颗）。
     *
     * @param point 归一化落点
     * @param bodies 本帧画出的天体（顺序即 [HudCelestialPage.bodies]）
     * @return 下标；没命中 → `null`
     */
    fun bodyAt(point: HudPanelPoint, bodies: List<HudDiagramBody>): Int? {
        var bestIndex: Int? = null
        var bestDistance = Float.MAX_VALUE
        bodies.forEachIndexed { index, body ->
            val center = pointOf(body)
            val du = kotlin.math.abs(point.u - center.u)
            val dv = kotlin.math.abs(point.v - center.v)
            if (du > HIT_RADIUS_U || dv > HIT_RADIUS_V) return@forEachIndexed
            val distance = du * du + dv * dv
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
        return bestIndex
    }

    /**
     * 右下角「已锁定」文字的矩形（归一化）。
     *
     * 尺寸按 1.15 m 距离折算约 5 cm 高，头动误差 1–2° 也点得中。
     */
    fun lockedStatusRect(): HudPanelRect =
        HudPanelRect(u0 = LOCK_BUTTON_LEFT_U, v0 = LOCK_BUTTON_TOP_V, u1 = LOCK_BUTTON_RIGHT_U, v1 = LOCK_BUTTON_BOTTOM_V)

    /** 锁定状态左边界（归一化）。 */
    private const val LOCK_BUTTON_LEFT_U = 0.63f

    /** 锁定状态右边界。 */
    private const val LOCK_BUTTON_RIGHT_U = 0.95f

    /** 锁定状态上边界。 */
    private const val LOCK_BUTTON_TOP_V = 0.855f

    /** 锁定状态下边界。 */
    private const val LOCK_BUTTON_BOTTOM_V = 0.955f

    /** 点选容差（归一化 u）：约 28 px。 */
    private const val HIT_RADIUS_U = 0.044f

    /** 点选容差（归一化 v）。 */
    private const val HIT_RADIUS_V = 0.055f
}

/**
 * 行星系 → 轨道图天体列表（纯函数）。
 *
 * ## 为什么是**对数刻度** + 确定性相位
 *
 * 用户明确"不要求使用真实比例"，但**相对顺序**必须对：水星 0.39 AU 与海王星 30 AU
 * 若按线性刻度，内侧四颗会挤成一团、点不中（见 [HudSystemDiagramLayout] 的注释）。
 * 相位角用项目既有的 `SystemSkyFromCruise` 确定性扇格，所以同一系统每次打开
 * 看到的天体位置一致，也与窗外那颗是同一相位（同一份实现，不另算）。
 *
 * ## 为什么 targetId 靠名字匹配
 *
 * `systemBodyList()` 是"已抵达系统现场摊出来的可锁定天体"，它的 id 与
 * `PlanetarySystem` 里的名字一一对应（行星名就是 id）。名字对不上时给 `null`，
 * 这颗天体只画不可锁 —— 不猜 id，猜错会锁到另一个天体。
 *
 * @param system 已抵达的行星系
 * @param bodyTargets `session.systemBodyList()`（可锁定天体）；用于取 id
 * @return 行星 / 矮行星 / 卫星 / 伴生天体的顺序列表（不含中心天体）
 */
fun hudSystemBodiesOf(
    system: PlanetarySystem,
    bodyTargets: List<WarpTarget> = emptyList(),
): List<HudDiagramBody> {
    data class Entry(val name: String, val radiusAu: Double, val kind: WarpTargetKind, val index: Int)
    val entries = ArrayList<Entry>(system.planets.size + system.companions.size + system.moons.size)
    system.planets.forEachIndexed { index, planet ->
        entries.add(Entry(planet.name, planet.semiMajorAxisAu, kindOf(planet.kind), index))
    }
    system.companions.forEachIndexed { index, companion ->
        entries.add(
            Entry(
                name = companion.name,
                radiusAu = companion.semiMajorAxisAu,
                kind = centerKindToTargetKind(companion.kind),
                index = system.planets.size + index,
            ),
        )
    }
    // 卫星只在母星的局部坐标中排布，绝不参与主星轨道的对数归一化。
    val radii = entries.map { it.radiusAu }.filter { it > 0.0 }
    val inner = radii.minOrNull() ?: 0.0
    val outer = radii.maxOrNull() ?: 0.0
    val span = outer - inner
    val center = bodyTargets.firstOrNull { it.id == com.spacetraveler.universe.centerDesignationOf(system.id) }
    val layout = system.orbitDiagram
    val primaries = entries.map { entry ->
        val fraction =
            when {
                span <= 0.0 -> 0.5f
                else -> (kotlin.math.ln(entry.radiusAu / inner) / kotlin.math.ln(outer / inner)).toFloat()
            }
        // 从轨道面上方看，局部 +Z 在图的下方。伴星和行星分别使用各自的序号。
        val azimuth = -Math.toDegrees(
            if (entry.index < system.planets.size) {
                SystemSkyFromCruise.planetAzimuthRadians(system.id, entry.index, system.planets.size)
            } else {
                SystemSkyFromCruise.companionAzimuthRadians(
                    system.id, entry.index - system.planets.size, system.companions.size,
                )
            },
        ).toFloat()
        val target = bodyTargets.firstOrNull { it.id == entry.name || it.name == entry.name }
        HudDiagramBody(
            name = target?.name ?: entry.name,
            orbitFraction = layout?.fraction(entry.name) ?: fraction.coerceIn(0f, 1f),
            bodyFraction = layout?.bodyFraction ?: 1f,
            azimuthDegrees = azimuth,
            tintArgb = hudBodyTintArgbOf(entry.kind),
            kindLabel = entry.kind.label,
            targetId = target?.id,
        )
    }
    val satellites = system.moons.mapNotNull { moon ->
        val slot = system.moonDiagrams[moon.name] ?: return@mapNotNull null
        val parent = primaries.getOrNull(system.planets.indexOfFirst { it.name == slot.parentId }) ?: return@mapNotNull null
        val target = bodyTargets.firstOrNull { it.id == moon.name }
        parent.copy(
            name = target?.name ?: moon.name, kindLabel = WarpTargetKind.MOON.label,
            targetId = target?.id, tintArgb = hudBodyTintArgbOf(WarpTargetKind.MOON), moon = slot,
        )
    }
    return primaries + satellites + listOfNotNull(center?.let {
        HudDiagramBody(
            name = it.name, orbitFraction = 0f, azimuthDegrees = 0f,
            tintArgb = hudBodyTintArgbOf(it.kind), kindLabel = it.kind.label,
            targetId = it.id, isCenter = true,
        )
    })
}

/**
 * 行星类型 → 轨道图上的点色。
 *
 * 只表达"一类天体看起来是什么色"，不是物理反照率：这张图是示意图，
 * 用同一色族让玩家一眼分出岩石 / 冰 / 气巨。
 *
 * @param kind 行星类型
 */
private fun kindOf(kind: PlanetKind): WarpTargetKind =
    when (kind) {
        PlanetKind.TERRESTRIAL, PlanetKind.SUPER_EARTH -> WarpTargetKind.PLANET
        PlanetKind.ICE_GIANT, PlanetKind.GAS_GIANT -> WarpTargetKind.PLANET
        PlanetKind.DWARF_PLANET -> WarpTargetKind.DWARF_PLANET
    }

/** 天体类型 → 轨道图点色（ARGB）。 */
fun hudBodyTintArgbOf(kind: WarpTargetKind): Int =
    when (kind) {
        WarpTargetKind.STAR -> 0xFFFFE9AE.toInt()
        WarpTargetKind.BLACK_HOLE -> 0xFF2A2A34.toInt()
        WarpTargetKind.NEUTRON_STAR -> 0xFFCFE6FF.toInt()
        WarpTargetKind.WHITE_DWARF -> 0xFFE6F2FF.toInt()
        WarpTargetKind.PLANET -> 0xFF8FB8DE.toInt()
        WarpTargetKind.DWARF_PLANET -> 0xFFB9AC93.toInt()
        WarpTargetKind.MOON -> 0xFFA6ADB4.toInt()
        WarpTargetKind.PLANETARY_SYSTEM -> 0xFF9CC7FF.toInt()
        WarpTargetKind.GALAXY -> 0xFFD8C8FF.toInt()
        WarpTargetKind.GALAXY_CLUSTER -> 0xFFFFD8A8.toInt()
    }

/**
 * 星表的星系形态 → 页面画法（纯函数）。
 *
 * 透镜星系按椭圆画（有盘但无可辨旋臂，画成旋臂是错的）；未知形态按不规则画，
 * 不猜成螺旋 —— 用户能一眼看出"这团没有旋臂"，猜成螺旋反而是在编数据。
 *
 * @param morphology 星表形态；`null` = 表里没这颗
 */
fun hudGalaxyVisualOf(morphology: GalaxyMorphology?): HudGalaxyVisual =
    when (morphology?.galaxyClass) {
        GalaxyClass.SPIRAL -> HudGalaxyVisual.SPIRAL
        GalaxyClass.BARRED_SPIRAL -> HudGalaxyVisual.BARRED_SPIRAL
        GalaxyClass.ELLIPTICAL, GalaxyClass.LENTICULAR -> HudGalaxyVisual.ELLIPTICAL
        GalaxyClass.IRREGULAR, GalaxyClass.UNKNOWN, null -> HudGalaxyVisual.IRREGULAR
    }

/**
 * 天体页的球面示意参数：底色 + 是否画条带。
 *
 * 气巨 / 冰巨画水平条带，恒星不画（用户能看出"这是一颗球"即可）；
 * 黑洞用近黑底色，避免在白底面板上看起来"空了一块"。
 *
 * @param kind 天体类型
 * @param planetKind 若是本系行星，给出更细的类型（可空）
 */
fun hudBodyVisualOf(
    kind: WarpTargetKind,
    planetKind: PlanetKind? = null,
): HudCelestialVisual {
    val banded = kind == WarpTargetKind.PLANET && planetKind != null &&
        (planetKind == PlanetKind.GAS_GIANT || planetKind == PlanetKind.ICE_GIANT)
    val tint =
        when {
            kind == WarpTargetKind.PLANET && planetKind == PlanetKind.GAS_GIANT -> 0xFFD9B98A.toInt()
            kind == WarpTargetKind.PLANET && planetKind == PlanetKind.ICE_GIANT -> 0xFF8FD3E8.toInt()
            else -> hudBodyTintArgbOf(kind)
        }
    return HudCelestialVisual(bodyTintArgb = tint, banded = banded, seed = kind.ordinal.toLong())
}
