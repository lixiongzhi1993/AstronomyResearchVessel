package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.universe.adapter.distanceForHalfAngle
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ApproachCorridor] 的锁：**一帧不得跨过超巡退出壳**。
 *
 * 这条锁的来源是一次实测缺陷（2026-11-18 模拟器）：从地球半角 4° 满杆飞向地球，
 * 超巡一帧位移约 10⁶ km，直接穿到地表下 6,138 km，靠 `SurfaceContact` 的扫掠最小值捞回来。
 * 日志里 `天体半角=0.85° 门槛=72.5°` 就是"从来没有经过占满视野那一刻"的证据。
 *
 * ## 测试几何（统一约法，避免又一次把距离写错）
 *
 * - 船在**原点**；
 * - 目标天体在 `+Z` 轴 `d` 处（`d` = `d = R / sin θ`，θ 是它的半角）；
 * - 主星放在 `−2d`（**船背后**，闭合余弦为负，必须被跳过）；
 * - 船头 `+Z` = 正对目标，`−Z` = 背对，`+X` = 横向掠过。
 */
class ApproachCorridorTest {

    /** 地球平均半径（km）。 */
    private val earthRadiusKm = 6371.0

    /** 一帧 1/60 s。 */
    private val frame = 1.0 / 60.0

    /** 超巡满速 5.999×10⁷ km/s（≈200 c）换成 AU/s。 */
    private val supercruiseAuPerSecond =
        SystemCruiseState.distanceAuOf(forwardKmPerSecond = 5.999e7, deltaSeconds = 1.0)

    /** 半径（km）→ AU。 */
    private fun kmToAu(km: Double): Double = km / SurfaceProximity.KM_PER_AU

    private val earthRadiusAu = kmToAu(earthRadiusKm)

    /** 半角 θ 对应的球心距（AU）：`d = R / sin θ`。 */
    private fun distanceForHalfAngle(degrees: Double): Double =
        earthRadiusAu / sin(Math.toRadians(degrees))

    /** 球心距反推半角（度）。 */
    private fun halfAngleOf(distanceAu: Double): Double =
        Math.toDegrees(asin(earthRadiusAu / distanceAu))

    /**
     * 主星（放在**侧向 1000 AU**，闭合余弦为 0）＋ 目标天体（船前 `+Z` 的 `d` 处）。
     *
     * 主星刻意不放在 Z 轴上：放在船后就帮"背离"用例作弊、放在船前就帮"倒车"用例作弊。
     * 侧向摆放让它在两个方向上都不参与，用例才能真正只测"目标天体"那一条。
     */
    private fun bodyLayout(earthDistanceAu: Double): List<DoubleVec3> =
        listOf(
            DoubleVec3(-1000.0, 0.0, 0.0),
            DoubleVec3(0.0, 0.0, earthDistanceAu),
        )

    /** 船头正对目标（+Z）。 */
    private val facingTarget = Vec3(0f, 0f, 1f)

    /** 沿 +Z 推进 `stepAu` 后的船位（测试几何里位移恒在 Z 轴上）。 */
    private fun advanceZ(stepAu: Double): DoubleVec3 = DoubleVec3(0.0, 0.0, stepAu)

    /** 船在 `originAu` 处、朝目标推进 `stepAu` 后，到目标天体的距离（AU）。 */
    private fun distanceAfter(earthDistanceAu: Double, stepAu: Double): Double =
        earthDistanceAu - stepAu

    @Test
    fun `正对天体时把一帧位移压到闭合速度上限`() {
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val requested = supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = facingTarget,
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = bodyLayout(earthDistanceAu),
                deltaSeconds = frame,
            )

        // 一帧最多缩掉 d × (1 − e^(−Δt/T))：4° ≈ 9.13 万 km 时约 152 km，而请求位移约 10⁶ km
        val allowedClosingAu = earthDistanceAu * (1.0 - Math.exp(-frame / ApproachCorridor.TIME_TO_IMPACT_SECONDS))
        assertEquals("压到的位移必须等于允许闭合量（正对时 cosθ=1）", allowedClosingAu, step, allowedClosingAu * 1e-6)
        assertTrue(
            "一帧位移必须远小于请求位移（请求 $requested AU，压后 $step AU）",
            step < requested * 0.01,
        )
    }

    @Test
    fun `4 度半角满杆一帧不会跨过超巡退出壳（回归锁）`() {
        // 缺陷现场：这一帧结束后船位在地表下 6138 km，半角从 4° 直接变成 0.85°。
        // 修好之后：半角只增加一点点，且永远小于退出角 72.5°。
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val requested = supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = facingTarget,
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = bodyLayout(earthDistanceAu),
                deltaSeconds = frame,
            )
        val halfAngleAfter = halfAngleOf(distanceAfter(earthDistanceAu, step))
        assertTrue(
            "一帧之后必须仍远小于退出角 72.5°（实际 ${"%.2f".format(halfAngleAfter)}°）",
            halfAngleAfter < 10.0,
        )
        assertTrue("位移方向必须朝地球（不倒车）", step > 0.0)
    }

    @Test
    fun `背离天体时不限速`() {
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val requested = supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = Vec3(0f, 0f, -1f),
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = bodyLayout(earthDistanceAu),
                deltaSeconds = frame,
            )

        assertEquals("背离时原样放行", requested, step, 0.0)
    }

    @Test
    fun `横向掠过天体时几乎不限制`() {
        // 行进方向与"指向目标"垂直：闭合分量为 0，限速不该生效（严格来说 cosθ=0 就跳过了）
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val requested = supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = Vec3(1f, 0f, 0f),
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = bodyLayout(earthDistanceAu),
                deltaSeconds = frame,
            )

        assertEquals("纯横向不闭合，原样放行", requested, step, 0.0)
    }

    @Test
    fun `倒车朝目标时同样限速且保留负号`() {
        // 船头朝 −Z（背对目标），倒车 = 沿 +Z 走向目标 —— 必须被限速
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val requested = -supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = Vec3(0f, 0f, -1f),
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = bodyLayout(earthDistanceAu),
                deltaSeconds = frame,
            )

        val allowedClosingAu = earthDistanceAu * (1.0 - Math.exp(-frame / ApproachCorridor.TIME_TO_IMPACT_SECONDS))
        assertTrue("倒车被限速后仍必须是负值（实际 $step）", step < 0.0)
        assertEquals("倒车朝目标：位移幅度等于允许闭合量", -allowedClosingAu, step, allowedClosingAu * 1e-6)
    }

    @Test
    fun `倒车背离目标时不限速`() {
        // 船头正对目标、倒车 = 沿 −Z 后退 —— 不靠近，必须原样放行
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val requested = -supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = facingTarget,
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = bodyLayout(earthDistanceAu),
                deltaSeconds = frame,
            )

        assertEquals("倒车背离时原样放行", requested, step, 0.0)
    }

    @Test
    fun `多天体时取最紧的一条`() {
        // 船前：1 AU 处挡着一颗、10 AU 处再一颗；船后 0.5 AU：一颗**更近但不该参与**的天体
        // （若限速器错把"船后"算成闭合，结果会被压到 0.5 AU 那一档，断言立刻红）
        val centers =
            listOf(
                DoubleVec3(0.0, 0.0, -0.5),
                DoubleVec3(0.0, 0.0, 1.0),
                DoubleVec3(0.0, 0.0, 10.0),
            )
        val requested = supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = facingTarget,
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = centers,
                deltaSeconds = frame,
            )

        val tightest = 1.0 * (1.0 - Math.exp(-frame / ApproachCorridor.TIME_TO_IMPACT_SECONDS))
        assertEquals("必须取船前最近那颗给出的上限", tightest, step, tightest * 1e-6)
        assertTrue("前置：请求位移必须大于最紧上限", requested > tightest)
    }

    @Test
    fun `满杆逼近到退出壳至少需要 20 秒`() {
        // 规则本身（T = 10 s）要求 4° → 72.5° 约 26 s。留一半余量卡 20 s：
        // 若哪天有人把 TIME_TO_IMPACT_SECONDS 调到 3 s，这条会立刻红。
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val centers = bodyLayout(earthDistanceAu)
        val dt = 1.0 / 60.0
        var travelledAu = 0.0
        var elapsedSeconds = 0.0
        var crossedSeconds = -1.0

        while (elapsedSeconds < 60.0) {
            val step =
                ApproachCorridor.clampedStepAu(
                    requestedAu = supercruiseAuPerSecond * dt,
                    headingLocal = facingTarget,
                    shipAu = advanceZ(travelledAu),
                    bodyCentersAu = centers,
                    deltaSeconds = dt,
                )
            travelledAu += step
            elapsedSeconds += dt
            if (halfAngleOf(distanceAfter(earthDistanceAu, travelledAu)) >= 72.5) {
                crossedSeconds = elapsedSeconds
                break
            }
        }

        assertTrue("必须能在 60 s 内飞到退出壳（否则限速过头）", crossedSeconds > 0.0)
        assertTrue(
            "满杆逼近也必须留足反应时间（实际 ${"%.1f".format(crossedSeconds)} s）",
            crossedSeconds > 20.0,
        )
    }

    @Test
    fun `与帧率无关：一秒拆成 30 帧与 120 帧的闭合比例相同`() {
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val centers = bodyLayout(earthDistanceAu)
        val requestedPerSecond = supercruiseAuPerSecond

        fun remainingAfterOneSecond(steps: Int): Double {
            var travelledAu = 0.0
            val dt = 1.0 / steps
            repeat(steps) {
                val step =
                    ApproachCorridor.clampedStepAu(
                        requestedAu = requestedPerSecond * dt,
                        headingLocal = facingTarget,
                        shipAu = advanceZ(travelledAu),
                        bodyCentersAu = centers,
                        deltaSeconds = dt,
                    )
                travelledAu += step
            }
            return earthDistanceAu - travelledAu
        }

        val slowRate = remainingAfterOneSecond(30)
        val fastRate = remainingAfterOneSecond(120)
        assertTrue("30 fps 下必须减速（实际剩余 $slowRate AU）", slowRate < earthDistanceAu)
        assertEquals(
            "30 fps 与 120 fps 的一秒闭合比例必须一致（差 ${abs(slowRate - fastRate) / earthDistanceAu}）",
            slowRate,
            fastRate,
            earthDistanceAu * 1e-3,
        )
    }

    @Test
    fun `非法输入原样返回（限速器不是闸门）`() {
        val centers = listOf(DoubleVec3(0.0, 0.0, 1.0))
        assertEquals(
            0.0,
            ApproachCorridor.clampedStepAu(0.0, facingTarget, DoubleVec3.ZERO, centers, frame),
            0.0,
        )
        assertEquals(
            Double.NaN,
            ApproachCorridor.clampedStepAu(Double.NaN, facingTarget, DoubleVec3.ZERO, centers, frame),
            0.0,
        )
        assertEquals(
            1.0,
            ApproachCorridor.clampedStepAu(1.0, facingTarget, DoubleVec3.ZERO, centers, 0.0),
            0.0,
        )
        assertEquals(
            1.0,
            ApproachCorridor.clampedStepAu(1.0, Vec3.ZERO, DoubleVec3.ZERO, centers, frame),
            0.0,
        )
        assertEquals(
            1.0,
            ApproachCorridor.clampedStepAu(1.0, facingTarget, DoubleVec3.ZERO, emptyList(), frame),
            0.0,
        )
    }

    // ---- 到瞄准点的总步长（2026-11-25 模拟器实测后补：转身在大速度下就是瞬移） ----

    /**
     * 背对瞄准点时的超巡步长也必须被压住。
     *
     * 缺陷现场（2026-11-25）：船到绕行门之后要转身 154° 去瞄落点，这 2 s 沿旧船头
     * 飞了 0.16 AU、第 14 s 到 1.386 AU。旧的 [ApproachCorridor.clampedStepAu] 对此
     * **完全不限**（闭合余弦为负），所以必须另有一条"到瞄准点的总步长"限制。
     */
    @Test
    fun `背对瞄准点时总步长也压到十秒到站律`() {
        val aimDistanceAu = 0.0003
        val aim = DoubleVec3(0.0, 0.0, -aimDistanceAu) // 船后
        val requested = supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.cappedStepTowardAim(
                stepAu = requested,
                aimPointAu = aim,
                shipAu = DoubleVec3.ZERO,
                deltaSeconds = frame,
            )

        val allowed = aimDistanceAu * (1.0 - Math.exp(-frame / ApproachCorridor.TIME_TO_IMPACT_SECONDS))
        assertEquals("背对时也要压到同一上限", allowed, step, allowed * 1e-6)
        assertTrue("原请求位移必须远大于上限（否则用例没意义）", requested > allowed * 100.0)
    }

    /** 侧向（纯横向）也不许放行：任何方向走太远都是瞬移。 */
    @Test
    fun `侧向飞离瞄准点时同样限速`() {
        val aimDistanceAu = 0.0003
        val aim = DoubleVec3(aimDistanceAu, 0.0, 0.0)
        val requested = supercruiseAuPerSecond * frame

        val step =
            ApproachCorridor.cappedStepTowardAim(
                stepAu = requested,
                aimPointAu = aim,
                shipAu = DoubleVec3.ZERO,
                deltaSeconds = frame,
            )

        val allowed = aimDistanceAu * (1.0 - Math.exp(-frame / ApproachCorridor.TIME_TO_IMPACT_SECONDS))
        assertEquals(allowed, step, allowed * 1e-6)
    }

    /**
     * 藏材质预热（2026-12-10）：时间常数被放大后，**同一条律**允许的一帧闭合量变小
     * （每帧走得少 ⇒ 从 d₀ 磨到换带边界的时间按 `T · ln(d₀/d换带)` 拉长）。
     *
     * 这正是"用可见的逼近吃掉编译时间"的算术：`T` 从 10 s 提到 80 s，单帧允许闭合量
     * 缩小到约 1/8 —— 但从 4° 磨到换带边界仍然是一段看得见的减速，不是瞬移。
     */
    @Test
    fun `藏预热时放大时间常数让单帧走得更少`() {
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val requested = supercruiseAuPerSecond * frame
        val warmSeconds = 80.0

        val warmStep =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = facingTarget,
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = bodyLayout(earthDistanceAu),
                deltaSeconds = frame,
                timeToImpactSeconds = warmSeconds,
            )
        val expectedWarm = earthDistanceAu * (1.0 - Math.exp(-frame / warmSeconds))
        assertEquals(expectedWarm, warmStep, expectedWarm * 1e-6)

        val baseStep =
            ApproachCorridor.clampedStepAu(
                requestedAu = requested,
                headingLocal = facingTarget,
                shipAu = DoubleVec3.ZERO,
                bodyCentersAu = bodyLayout(earthDistanceAu),
                deltaSeconds = frame,
            )
        val expectedBase = earthDistanceAu * (1.0 - Math.exp(-frame / ApproachCorridor.TIME_TO_IMPACT_SECONDS))
        assertEquals(expectedBase, baseStep, expectedBase * 1e-6)
        assertTrue(
            "放大 T 必须让单帧闭合量变小（实际 $warmStep vs $baseStep）",
            warmStep < baseStep / 5.0,
        )
    }

    /** 非法的时间常数（NaN / 0 / 负数）不许把限速器变成闸门：退回基准常数。 */
    @Test
    fun `时间常数非法时退回基准常数`() {
        val earthDistanceAu = distanceForHalfAngle(4.0)
        val requested = supercruiseAuPerSecond * frame
        val expected = earthDistanceAu * (1.0 - Math.exp(-frame / ApproachCorridor.TIME_TO_IMPACT_SECONDS))
        listOf(0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY).forEach { bad ->
            val step =
                ApproachCorridor.clampedStepAu(
                    requestedAu = requested,
                    headingLocal = facingTarget,
                    shipAu = DoubleVec3.ZERO,
                    bodyCentersAu = bodyLayout(earthDistanceAu),
                    deltaSeconds = frame,
                    timeToImpactSeconds = bad,
                )
            assertEquals("非法 T=$bad 必须按基准常数压", expected, step, expected * 1e-6)
        }
    }

    /**
     * 到瞄准点的总步长也必须吃**同一个**时间常数。
     *
     * 否则常量 10 s 那条会先收紧，把接近段的减速抵消掉（`corridorAu` 被放大后又被它压回）。
     */
    @Test
    fun `到瞄准点的总步长用同一个放大时间常数`() {
        val aimDistanceAu = 0.0003
        val aim = DoubleVec3(0.0, 0.0, aimDistanceAu)
        val requested = supercruiseAuPerSecond * frame
        val warmSeconds = 80.0

        val step =
            ApproachCorridor.cappedStepTowardAim(
                stepAu = requested,
                aimPointAu = aim,
                shipAu = DoubleVec3.ZERO,
                deltaSeconds = frame,
                timeToImpactSeconds = warmSeconds,
            )
        val expected = aimDistanceAu * (1.0 - Math.exp(-frame / warmSeconds))
        assertEquals(expected, step, expected * 1e-6)
    }

    /** 请求位移本来就在上限内：原样放行（不倒车、不改方向）。 */
    @Test
    fun `请求位移在上限内原样放行`() {
        val aim = DoubleVec3(0.0, 0.0, 1.0)
        val requested = 1e-9
        assertEquals(
            requested,
            ApproachCorridor.cappedStepTowardAim(requested, aim, DoubleVec3.ZERO, frame),
            0.0,
        )
        val backward = -1e-9
        assertEquals(
            backward,
            ApproachCorridor.cappedStepTowardAim(backward, aim, DoubleVec3.ZERO, frame),
            0.0,
        )
    }

    /**
     * 极限：已经在瞄准点上时没有"剩余距离"可限，原样放行（限速器不是闸门）；
     * 非法输入同样原样返回。
     *
     * 交接判据看的是**到天体中心**的距离（`≤ 1.02 × 接近壳`），不是 `d_aim`；
     * 瞄准点在壳面上，交接时 `d_aim` 还有约 0.2 壳，所以这里不会卡死交接。
     */
    @Test
    fun `瞄准点上原样放行且非法输入原样返回`() {
        val aim = DoubleVec3(0.0, 0.0, 0.0)
        assertEquals(
            1e-6,
            ApproachCorridor.cappedStepTowardAim(1e-6, aim, DoubleVec3.ZERO, frame),
            0.0,
        )
        assertEquals(
            -1e-6,
            ApproachCorridor.cappedStepTowardAim(-1e-6, aim, DoubleVec3.ZERO, frame),
            0.0,
        )
        val validAim = DoubleVec3(0.0, 0.0, 1.0)
        assertEquals(
            1.0,
            ApproachCorridor.cappedStepTowardAim(1.0, validAim, DoubleVec3.ZERO, 0.0),
            0.0,
        )
        assertEquals(
            Double.NaN,
            ApproachCorridor.cappedStepTowardAim(Double.NaN, validAim, DoubleVec3.ZERO, frame),
            0.0,
        )
    }

    /** 转身期间到瞄准点的距离最多按 `e^(t/T)` 放大：3 s 的转身不许放大到 1.5 倍以上。 */
    @Test
    fun `转身三秒内到瞄准点的距离放大不超过一点五倍`() {
        val aimDistanceAu = 0.0003
        val aim = DoubleVec3(0.0, 0.0, -aimDistanceAu)
        val dt = frame
        var travelledAwayAu = 0.0
        var elapsed = 0.0
        while (elapsed < 3.0) {
            val step =
                ApproachCorridor.cappedStepTowardAim(
                    stepAu = supercruiseAuPerSecond * dt,
                    aimPointAu = aim,
                    shipAu = DoubleVec3(0.0, 0.0, travelledAwayAu),
                    deltaSeconds = dt,
                )
            travelledAwayAu += step
            elapsed += dt
        }
        val finalDistanceAu = aimDistanceAu + travelledAwayAu
        assertTrue(
            "3 s 背离后到瞄准点的距离 ${finalDistanceAu / aimDistanceAu} 倍，必须 < 1.5 倍",
            finalDistanceAu < aimDistanceAu * 1.5,
        )
    }
}
