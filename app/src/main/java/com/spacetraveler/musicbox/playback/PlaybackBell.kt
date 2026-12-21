package com.spacetraveler.musicbox.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.round

/**
 * 铃铛的几何与"放上哪条带、从哪开始播"的换算（纯函数）。
 *
 * ## 实物是真实米制的
 *
 * `props/bell/handbell_crystal_v1.glb` 的原始尺寸是 **铃口外径 0.1226 m、总高 0.200 m**
 * （2026-12-08 用临时探针按顶点逐层切出来：y ∈ [0, 0.01] 内最大水平半径 0.0613 m）。
 * 需求要求「铃铛底部圆形直径为2cm」，所以缩放系数是
 *
 * ```text
 * scale = 0.020 / 0.1226 = 0.1631
 * ```
 *
 * 缩放后：铃口 Ø 2.00 cm、总高 3.26 cm、铃体（铃口到肩）约 1.44 cm。
 * 资产原点已经在**铃口圆心**（y = 0、XZ 居中），所以吸附到球面时零补偿 ——
 * 只要把实体放在"球心 + 法线 × (R + 悬浮间隙)"处即可。
 *
 * ## 十条带的位置
 *
 * 「以赤道为分界线，上下纬线各分出5条宽度2cm的贴球面hud显示区域」——
 * 每条带宽 2 cm 是**弧长**（贴在球面上），不是纬度差。半径 0.10 m 时：
 *
 * | 带 | 距赤道弧长 | 极角（从北极算） | 纬度 |
 * | --- | --- | --- | --- |
 * | 1 | 1 cm | 84.26° | 5.74° |
 * | 2 | 3 cm | 72.54° | 17.46° |
 * | 3 | 5 cm | 60.00° | 30.00° |
 * | 4 | 7 cm | 45.57° | 44.43° |
 * | 5 | 9 cm | 25.84° | 64.16° |
 *
 * 第 1 条距赤道只有 1 cm 弧长 = 半条带宽，所以它与赤道正好不重叠。
 * 铃口 Ø 2 cm 与带宽 2 cm **同宽**，吸附后圆盘正好压住一条带（需求数值自洽）。
 */
object PlaybackBell {

    /** 铃铛资产（`app/src/main/assets/props/bell/handbell_crystal_v1.glb`）。 */
    const val ASSET_PATH: String = "asset://props/bell/handbell_crystal_v1.glb"

    /** 目标铃口外径（米）：需求"底部圆形直径2cm"。 */
    const val RIM_DIAMETER_M: Float = 0.020f

    /** 资产实测铃口外径（米）：顶点级剖面，y ∈ [0, 0.01] 内最大水平半径 × 2。 */
    const val MEASURED_RIM_DIAMETER_M: Float = 0.1226f

    /** 缩放系数：`0.020 / 0.1226`。**唯一**的缩放来源，其它地方不要再乘别的系数。 */
    const val SCALE: Float = RIM_DIAMETER_M / MEASURED_RIM_DIAMETER_M

    /** 缩放后总高（米）：0.200 × 0.1631。 */
    const val SCALED_HEIGHT_M: Float = 0.200f * SCALE

    /** 天体半径（米）：唱片放大后直径 20 cm。 */
    const val BODY_RADIUS_M: Float = 0.10f

    /** 静止悬挂时铃底距球面的间隙（米）：视觉上"浮着"，但低于拿起阈值。 */
    const val HOVER_GAP_M: Float = 0.005f

    /** 拿起阈值（米）：铃底距表面超过这个值即脱离（需求"脱离天体模型表面1cm高度"）。 */
    const val PICK_GAP_M: Float = 0.010f

    /** 捏取命中球半径（米）：铃体很小，命中球要比视觉略大才捏得住。 */
    const val PICK_RADIUS_M: Float = 0.020f

    /** 捏取命中球心距铃底的高度（米）＝铃体中心：`(1.44 cm + 一点余量) / 2 ≈ 0.0072`。 */
    const val PICK_CENTER_HEIGHT_M: Float = 0.0072f

    /** 每条 HUD 带的弧宽（米）：需求"宽度2cm"。 */
    const val BAND_WIDTH_M: Float = 0.020f

    /** 每个半球 5 条带（需求"上下纬线各分出5条"）。 */
    const val BANDS_PER_HEMISPHERE: Int = 5

    /** 带的条数（北 5 + 南 5）。 */
    const val BAND_COUNT: Int = BANDS_PER_HEMISPHERE * 2

    /** 纬度带序号（0..9）：0 = 最靠北；4 = 北半球最靠赤道；5 = 南半球最靠赤道；9 = 最靠南。 */
    fun bandArcFromEquatorM(bandIndex: Int): Float {
        val perHemisphere = bandIndexOfHemisphere(bandIndex)
        // 第 k 条（k=0..4）的圆心距赤道 = 半条带 + k × 一条带
        return BAND_WIDTH_M * 0.5f + BAND_WIDTH_M * perHemisphere
    }

    /** 带序号 → 该半球内的第几条（0 = 最靠赤道，4 = 最靠极）。 */
    private fun bandIndexOfHemisphere(bandIndex: Int): Int {
        val clamped = bandIndex.coerceIn(0, BAND_COUNT - 1)
        // 北半球序号 0..4 是**从极到赤道**，南半球 5..9 是**从赤道到极**：
        // 两者都要折成"距赤道第几条"，否则南北不对称（band0 与 band9 必须同弧长）。
        return if (clamped < BANDS_PER_HEMISPHERE) {
            BANDS_PER_HEMISPHERE - 1 - clamped
        } else {
            clamped - BANDS_PER_HEMISPHERE
        }
    }

    /**
     * 带的角宽（弧度）：弧宽 2 cm 在半径 R 上张的角。
     *
     * 球面带的几何按**极角**生成（不是平面环的径向半宽），所以带宽必须换算成角。
     * 判据只有这里一份：`SphericalBandGeometryFactory` 与吸附容差都用它。
     *
     * @param bodyRadiusM 天体半径（米，放大态 0.10）
     */
    fun bandWidthRadians(bodyRadiusM: Float = BODY_RADIUS_M): Float =
        BAND_WIDTH_M / bodyRadiusM.coerceAtLeast(1e-4f)

    /** 带序号 → 极角（弧度，从北极算起）。北半球在 `π/2` 之前，南半球在之后。 */
    fun bandPolarAngle(bandIndex: Int, bodyRadiusM: Float = BODY_RADIUS_M): Float {
        val delta = bandArcFromEquatorM(bandIndex) / bodyRadiusM.coerceAtLeast(1e-4f)
        return if (bandIndex < BANDS_PER_HEMISPHERE) {
            (PI / 2.0).toFloat() - delta
        } else {
            (PI / 2.0).toFloat() + delta
        }
    }

    /** 弧长（距赤道）→ 极角（弧度，从北极算起）。 */
    fun polarAngleOfArcDistance(arcFromEquatorM: Float, bodyRadiusM: Float = BODY_RADIUS_M): Float {
        val latitude = arcFromEquatorM / bodyRadiusM.coerceAtLeast(1e-4f)
        return (PI / 2.0).toFloat() - latitude
    }

    /** 带序号 → 纬度（度），供日志与 UI 读数。 */
    fun bandLatitudeDegrees(bandIndex: Int): Float =
        (90.0 - Math.toDegrees(bandPolarAngle(bandIndex, BODY_RADIUS_M).toDouble())).toFloat()

    /**
     * 带序号 → 曲目下标。
     *
     * 播放列表**从上往下**（北半球最靠北 = 第 1 首），没有曲目的带返回 `null`
     * （铃铛放上去无效，这是需求里"滚动输出音乐名称"的自然结果：没歌就没有带）。
     */
    fun trackIndexOfBand(bandIndex: Int, trackCount: Int): Int? {
        if (bandIndex !in 0 until BAND_COUNT) return null
        if (bandIndex >= trackCount) return null
        return bandIndex
    }

    /** 曲目下标 → 带序号（曲目数 ≤ 10）。 */
    fun bandIndexOfTrack(trackIndex: Int): Int = trackIndex.coerceIn(0, BAND_COUNT - 1)

    /**
     * 给定天体本地方向（单位向量），求"表面点的纬 / 经"。
     *
     * 约定：**+X 为经度 0°**，绕 +Y（北极）向 +Z 增加；`y` 分量决定纬度。
     *
     * @return `latitudeRadians ∈ [−π/2, π/2]` 与 `longitudeRadians ∈ [0, 2π)`
     */
    fun latitudeLongitudeOf(localDirection: com.spacetraveler.math.Vec3): Pair<Float, Float> {
        val length = localDirection.length()
        val nx = if (length > 1e-6f) localDirection.x / length else 1f
        val ny = if (length > 1e-6f) localDirection.y / length else 0f
        val nz = if (length > 1e-6f) localDirection.z / length else 0f
        val latitude = asin(ny.coerceIn(-1f, 1f))
        var longitude = atan2(nz, nx)
        if (longitude < 0f) longitude += (2.0 * PI).toFloat()
        return latitude to longitude
    }

    /**
     * 表面点 → 带序号（**吸附判定**）。
     *
     * @param latitudeRadians 铃底所在纬度
     * @param bandCount 有歌的带数（≤ 10）；落在没歌的带上返回 `null`
     * @return 命中的带序号；不在任何带上返回 `null`
     */
    fun bandIndexAtLatitude(latitudeRadians: Float, bandCount: Int = BAND_COUNT): Int? {
        val polar = (PI / 2.0).toFloat() - latitudeRadians
        var best: Int? = null
        var bestDelta = Float.MAX_VALUE
        for (index in 0 until bandCount.coerceIn(0, BAND_COUNT)) {
            val delta = abs(polar - bandPolarAngle(index))
            if (delta < bestDelta) {
                bestDelta = delta
                best = index
            }
        }
        val halfWidthRadians = (BAND_WIDTH_M * 0.5f) / BODY_RADIUS_M
        // 吸附容差略大于半条带（0.6 倍）：半径 1 cm 的铃口圆盘压上去就能吸住，
        // 但半条带以外（两条带之间）就不会误吸。
        val tolerance = halfWidthRadians * 1.2f
        return if (best != null && bestDelta <= tolerance) best else null
    }

    /**
     * 经度 → 播放起点比例（需求"按铃铛底面圆心瞄准的经度值占360度的比例"）。
     *
     * @param longitudeRadians 铃底圆心在天体本地的经度（0 = 播放起点）
     * @return `[0, 1)`
     */
    fun seekFraction(longitudeRadians: Float): Float {
        var value = longitudeRadians / (2.0 * PI).toFloat()
        value -= kotlin.math.floor(value)
        return value.coerceIn(0f, 1f)
    }

    /** 经度（度）→ 播放起点比例，供 UI 读数。 */
    fun seekFractionOfDegrees(longitudeDegrees: Float): Float = seekFraction(
        (longitudeDegrees * PI / 180.0).toFloat(),
    )

    /** 铃铛静止悬挂时，铃底圆心的球心距（米）= `R + 5 mm`。 */
    fun restingCenterDistance(bodyRadiusM: Float = BODY_RADIUS_M): Float = bodyRadiusM + HOVER_GAP_M

    /**
     * 铃铛是否该被"拿起"（铃底距表面超过阈值）。
     *
     * @param bottomDistanceFromCenterM 铃底圆心到球心的距离（米）
     */
    fun isPickedUp(bottomDistanceFromCenterM: Float, bodyRadiusM: Float = BODY_RADIUS_M): Boolean =
        bottomDistanceFromCenterM - bodyRadiusM > PICK_GAP_M

    /**
     * 纬度（弧度）→ 缩放后的铃铛如何朝向：铃身**沿球面法线**立起。
     *
     * 返回值是"铃体本地 +Y 应指向的方向"（世界向，需由调用方转到载体空间）。
     * 静止时与表面法线一致；这样可以保证"铃底圆盘与球面相切"。
     */
    fun bellUpDirection(localDirection: com.spacetraveler.math.Vec3): com.spacetraveler.math.Vec3 {
        val length = localDirection.length()
        return if (length > 1e-6f) localDirection / length else com.spacetraveler.math.Vec3.UP
    }

    /** 十进制度 → 弧度（UI 输入用）。 */
    fun degreesToRadians(degrees: Float): Float = (degrees * PI / 180.0).toFloat()

    /** 四舍五入到 0.1°（日志读数，避免打印一长串小数）。 */
    fun roundDegrees(degrees: Float): Float = round(degrees * 10f) / 10f
}
