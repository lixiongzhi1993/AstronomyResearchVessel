package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64
import kotlin.math.roundToInt

/**
 * 虚空档里窗外的一颗**外部星系**（团成员星系）。
 *
 * 单位与 `SkyBody` 一致：方向是**天球单位方向**（本项目坐标系，无物理距离含义），
 * 角径是**半角（度）**。颜色是**已乘过亮度**的顶点色（0–1），
 * 直接当顶点色喂给网格，不再在渲染层做第二次乘法。
 *
 * ## 为什么不是复用 [SkyBody]
 *
 * [SkyBody] 描述的是"一个圆形光斑"（颜色 + 角半径 + 是否恒星），
 * 而这里还要一样东西：**图集格号**（旋涡 / 椭圆的形状）。
 * 硬塞进 [SkyBody] 会让行星系那一层的每个天体都带一个无意义的格号，
 * 也让"这一层怎么画"变成 `if (tileIndex != null)` 的分支 —— 所以单独一个类型。
 *
 * @param direction 天球单位方向（指向该星系）
 * @param halfAngleDegrees 半角（度），= 四边形半边的张角，4° 表示全宽 8°
 * @param tileIndex 形态图集格号（`DeepSkyAppearance.galaxyTileOf` 的输出）
 * @param red 顶点色红分量（0–1，已乘亮度）
 * @param green 顶点色绿分量（0–1，已乘亮度）
 * @param blue 顶点色蓝分量（0–1，已乘亮度）
 * @param label 显示名（面板与日志用），如 `Abell 1656 G3`
 * @param rollDegrees 贴片绕自身视轴的**转角**（度，0–360）。
 *
 * 0 = 用 `voidGalaxyTangentBasis` 给的默认取向（四边形横边沿切向）。
 * 星系在天上的**位置角是随机的**：同一格里烘死一个朝向、几百片排在一起，
 * 会立刻读成"同一张图复制粘贴"（负责人 2026-11-16 11:56 的原话：
 * 「星系贴图太统一了，应该形象各异，角度不同」）。所以转角与图集格一样由 id 派生。
 *
 * 默认值 0 让不需要转角的调用方（单颗目的地占位）不必关心它。
 */
data class VoidGalaxy(
    val direction: Vec3,
    val halfAngleDegrees: Float,
    val tileIndex: Int,
    val red: Float,
    val green: Float,
    val blue: Float,
    val label: String,
    val rollDegrees: Float = 0f,
) {
    /** 与另一颗星系的角距（度）：用来断言"它们没有挤在一起"。 */
    fun angularSeparationDegrees(other: VoidGalaxy): Float =
        angularDistanceDegrees(direction, other.direction)
}

/**
 * 虚空档的天图：**团成员星系摊在四周**。
 *
 * ## 与 `GalacticSkyLayout` 的区别（两个不同的观景点）
 *
 * `GalacticSkyLayout.clusterBodiesOf` 是"**在团外**看这个团"：
 * 成员挤在中心方向 4.5°–16° 的小圈里，核心是一团弥散光。
 *
 * 本对象是"**站在团内的虚空里**看四周"：没有中心光斑（你就在团里），
 * 成员分布在整个前半球 14°–52° 的环带上 —— 一抬头能看到好几个别的星系。
 * 这正是阶段 C 的验收判据（"跳出星系后看到这个团的其他星系，而不是一片黑"）。
 *
 * ## 角位置是显示约定，不是物理位置
 *
 * 本项目**没有团内坐标**：`WarpLocation` 只记"在哪个团里"，不记"在团里哪个位置"。
 * 所以这里不假装算出真实方位，只按序号等分 + 确定性抖动摊开：
 *
 * | 量 | 约定 | 理由 |
 * | --- | --- | --- |
 * | 与团中心方向的角距 | 14°–52° 等分 | 14° 之外才能与"团中心方向"分开读；52° 之内才在整墙舷窗（半视场 ~45–60°）里 |
 * | 方位角 | 按序号均分 + 抖动 | 均分避免全挤一侧；抖动让两个都有 6 个成员的团不雷同 |
 * | 半角 | 1.5°–0.7°（外圈更小）+ 抖动 | 内圈在几何上更近，读起来更大；0.45° 是下限（再小会被光栅化漏掉） |
 *
 * 抖动种子一律是 `"<团 id>/void<序号>"` 与 `"<星系 id>/void-size"`，
 * 所以**同一个团永远同一张天图**，回访不会变成另一次随机。
 *
 * ## 为什么颜色与形状要和团外那套一致
 *
 * 两者都走 `GalacticSkyLayout.morphologyOfGalaxy(id)`：同一个星系在团外看是偏蓝的旋涡，
 * 进团之后不该变成橙色椭圆。星系的形态是它的固有属性，观景点不是。
 */
object VoidSkyLayout {

    /** 最内侧成员与团中心方向的角距（度）。 */
    const val INNERMOST_OFFSET_DEG = 14f

    /** 最外侧成员与团中心方向的角距（度）。 */
    const val OUTERMOST_OFFSET_DEG = 52f

    /** 最内侧成员星系的半角（度）：离得最近，看起来最大。 */
    const val INNERMOST_HALF_ANGLE_DEG = 1.5f

    /** 最外侧成员星系的半角（度）。 */
    const val OUTERMOST_HALF_ANGLE_DEG = 0.7f

    /**
     * 半角下限（度）。
     *
     * 0.45° 在 26 px/° 的窗面上约 23 个屏幕像素（全宽）：再小就会被光栅化漏掉，
     * 出现"日志说画了 6 个星系、画面只有 4 个"这种最难查的缺层。
     */
    const val MIN_HALF_ANGLE_DEG = 0.45f

    /** 方位角抖动幅度（占一个扇格的比例）。0.28 保证相邻成员不会靠到一起。 */
    private const val AZIMUTH_JITTER_FRACTION = 0.28f

    /** 半角抖动幅度（度）：避免同圈的星系看起来一样大。 */
    private const val HALF_ANGLE_JITTER_DEG = 0.12f

    /**
     * 成员星系的顶点色亮度。
     *
     * 0.78：虚空档下它们与增亮后的深空层（×1.6）在同一个画面里，
     * 亮度要略高于深空天体才能读出"这是近处的星系、那是远处的背景"，
     * 又不能到 1.0（那会与最亮的深空天体糊成一片纯白）。
     */
    private const val GALAXY_BRIGHTNESS = 0.78f

    /**
     * 把一个星系团的成员摊成虚空天图。
     *
     * @param cluster 所在星系团（提供**团中心方向**与抖动种子）
     * @param members 成员星系（`ProceduralUniverse.galaxiesOf` 的结果，顺序即角距由内到外）
     * @return 与 [members] 一一对应、顺序相同的星系列表；成员为空时返回空列表
     */
    fun galaxiesOf(cluster: WarpTarget, members: List<WarpTarget>): List<VoidGalaxy> {
        if (members.isEmpty()) return emptyList()
        val forward = cluster.direction.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it }
        val basis = tangentBasisOf(forward)
        return members.mapIndexed { index, galaxy ->
            val offsetDegrees =
                evenlySpacedOffsetDegrees(
                    index = index,
                    count = members.size,
                    innermostDegrees = INNERMOST_OFFSET_DEG,
                    outermostDegrees = OUTERMOST_OFFSET_DEG,
                )
            val azimuthDegrees =
                evenlySpacedAzimuthDegrees(
                    seedKey = "${cluster.id}/void",
                    index = index,
                    count = members.size,
                    jitterFraction = AZIMUTH_JITTER_FRACTION,
                )
            val halfAngleDegrees = halfAngleOf(index, members.size, galaxy.id)
            val tint = GalacticSkyLayout.tintOfGalaxy(galaxy.id)
            VoidGalaxy(
                direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees),
                halfAngleDegrees = halfAngleDegrees,
                tileIndex = galaxyTileOf(GalacticSkyLayout.morphologyOfGalaxy(galaxy.id)),
                red = tint.red * GALAXY_BRIGHTNESS,
                green = tint.green * GALAXY_BRIGHTNESS,
                blue = tint.blue * GALAXY_BRIGHTNESS,
                label = galaxy.name,
                rollDegrees = rollDegreesOf(galaxy.id),
            )
        }
    }

    /**
     * 一个成员的半角（度）：内圈大、外圈小，再叠一个确定性抖动。
     *
     * @param index 序号（0 = 最内侧）
     * @param count 成员总数
     * @param galaxyId 星系 id（抖动种子）
     * @return 半角（度），不小于 [MIN_HALF_ANGLE_DEG]
     */
    private fun halfAngleOf(index: Int, count: Int, galaxyId: String): Float {
        val base =
            evenlySpacedOffsetDegrees(
                index = index,
                count = count,
                innermostDegrees = INNERMOST_HALF_ANGLE_DEG,
                outermostDegrees = OUTERMOST_HALF_ANGLE_DEG,
            )
        val random = SplitMix64(fnv1a64("$galaxyId/void-size"))
        val jitter = (random.nextDouble() * 2.0 - 1.0).toFloat() * HALF_ANGLE_JITTER_DEG
        // 保留 3 位小数：日志里读得清，也避免浮点噪声让"同一个团两次"看起来略有不同
        return ((base + jitter).coerceAtLeast(MIN_HALF_ANGLE_DEG) * 1000f).roundToInt() / 1000f
    }

    /**
     * 一个成员贴片绕自身视轴的转角（度，`0..360`）。
     *
     * 由星系 id 确定性派生：星系在天上的位置角是随机的，这一屏里"全都正着摆"
     * 会读成同一张图复制粘贴（负责人 2026-11-16 11:56）。用**同一个** id 派生，
     * 所以回访同一个团时每一片的朝向也不变。
     *
     * 保留 2 位小数：135.7° 与 135.71° 在画面上没有区别，但浮点误差会让"两次逐位相同"的单测发抖。
     *
     * @param galaxyId 星系稳定 id（种子来源）
     * @return 转角（度）
     */
    private fun rollDegreesOf(galaxyId: String): Float {
        val random = SplitMix64(fnv1a64("$galaxyId/void-roll"))
        return (random.nextDouble().toFloat() * 360f * 100f).roundToInt() / 100f
    }
}
