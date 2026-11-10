package com.spacetraveler.navsphere

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * 导航球**目标标记**纯逻辑的锁：权重、6 档亮度、可见区判定、正后方退化、光点距离档。
 *
 * ## 为什么这些必须在 JVM 上锁死
 *
 * 这批规则全是"数值 + 排序"：权重公式错一点、档位边界错一档，画面上的表现只是
 * "箭头看起来差不多亮"或"某个目标偶尔没有箭头"。在模拟器上没人能靠眼睛判断
 * "第 3 档的亮度是不是 0.60"，也没有日志会报错 —— 只有单测能拦住。
 *
 * 另外两条来自需求原文、极易实现错的口径（需求 4 给了具体例子）：
 * 1. **同权重同档**：`10,5,5,5,4,4,...` 得到 `1,2,2,2,3`，不是 `1,2,3,4,5`；
 * 2. **并列取谁必须确定**：随机取会让同一批目标每帧换档，表现为箭头闪。
 */
class NavTargetMarkingTest {

    /**
     * 造一个目标：在**船体坐标**里离船头 [polarDegrees]、方位 [azimuthDegrees]。
     *
     * 测试统一用 `headingSky = IDENTITY`，于是"天球方向"就等于"船体方向"，
     * 可以把注意力放在角度与档位上（姿态换算另有单测覆盖）。
     */
    private fun markerAt(
        id: String,
        polarDegrees: Float,
        azimuthDegrees: Float = 0f,
        distanceLightYears: Double = 1.0,
        stronglyLocked: Boolean = false,
    ): NavTargetMarker {
        val polar = Math.toRadians(polarDegrees.toDouble())
        val azimuth = Math.toRadians(azimuthDegrees.toDouble())
        val side = Vec3.UP * cos(azimuth).toFloat() + Vec3.RIGHT * sin(azimuth).toFloat()
        val direction = (Vec3.FORWARD * cos(polar).toFloat() + side * sin(polar).toFloat()).normalized()
        return NavTargetMarker(
            id = id,
            name = id,
            directionSky = direction,
            distanceLightYears = distanceLightYears,
            stronglyLocked = stronglyLocked,
        )
    }

    /** 角距（度）—— 直接从两个单位方向算，避免与被测函数共用同一条实现。 */
    private fun angleBetweenDegrees(a: Vec3, b: Vec3): Float =
        Math.toDegrees(acos(Vec3.dot(a.normalized(), b.normalized()).coerceIn(-1f, 1f).toDouble())).toFloat()

    @Test
    fun `机身坐标定义与夹角一一对应`() {
        // 用独立的角距算式反查一遍：被测实现不能自己算错自己的输入
        val marker = markerAt("a", 40f, 25f)
        assertEquals(40f, angleBetweenDegrees(marker.directionSky, Vec3.FORWARD), 1e-2f)
        assertEquals(40f, navTargetOffAngleDegrees(marker.directionSky), 1e-2f)
    }

    // ---- 权重 ----

    @Test
    fun `角度项在正前方满分正后方为零`() {
        assertEquals(10f, navTargetAngleWeight(0f), 1e-4f)
        assertEquals(5f, navTargetAngleWeight(90f), 1e-4f)
        assertEquals(0f, navTargetAngleWeight(180f), 1e-4f)
    }

    @Test
    fun `距离项在只有一个目标时给满分`() {
        assertEquals(
            10f,
            navTargetDistanceWeight(distanceLightYears = 42.0, nearestLightYears = 42.0, farthestLightYears = 42.0),
            1e-4f,
        )
    }

    @Test
    fun `距离项按对数归一最近满分最远零分`() {
        assertEquals(10f, navTargetDistanceWeight(1.0, 1.0, 1e6), 1e-3f)
        assertEquals(0f, navTargetDistanceWeight(1e6, 1.0, 1e6), 1e-3f)
        // log10 的中点是 1e3：对数归一下它应当正好在中间，而不是线性归一的 1e-6 附近
        assertEquals(5f, navTargetDistanceWeight(1e3, 1.0, 1e6), 1e-3f)
    }

    @Test
    fun `距离接近时全部给满分而不是互相拉开`() {
        // 差 2% 属于"同一档距离"，浮点差不该让两个目标分出权重
        assertEquals(10f, navTargetDistanceWeight(1.02, 1.0, 1.04), 1e-4f)
    }

    @Test
    fun `总权重是三项之和且量化到零点一`() {
        val marker = markerAt("a", polarDegrees = 90f, distanceLightYears = 1.0, stronglyLocked = true)
        // 角度 5 + 距离 10 + 强锁 21 = 36
        assertEquals(36f, navTargetTotalWeight(marker, 90f, 1.0, 1.0), 1e-4f)
        // 强锁一项（21）比"角度 + 距离"满分之和（20）还高：保证强锁目标永远是最亮那档
        assertTrue(NAV_TARGET_LOCK_WEIGHT > NAV_TARGET_ITEM_WEIGHT_MAX * 2f - 1e-4f)
    }

    // ---- 档位（需求 4 的例子）----

    @Test
    fun `同权重同档且并列按 id 确定取谁`() {
        val markers =
            listOf(
                markerAt("m1", polarDegrees = 10f),
                markerAt("m2", polarDegrees = 40f),
                markerAt("m3", polarDegrees = 40f),
                markerAt("m4", polarDegrees = 40f),
                markerAt("m5a", polarDegrees = 70f),
                markerAt("m5b", polarDegrees = 70f),
                markerAt("m6", polarDegrees = 100f),
            )
        val badges =
            navTargetBadges(
                markers = markers,
                headingSky = FlightQuat.IDENTITY,
                visibleHalfAngleDegrees = NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES,
            )
        val levelById = badges.associate { it.id to it.level }

        assertEquals("权重最高的目标必须是第 1 档", 1, levelById.getValue("m1"))
        // 三个并列的 40° 目标：同权重 ⇒ 同档（需求 4 原文 "2 档指向 5，2 档指向 5"）
        assertEquals(2, levelById.getValue("m2"))
        assertEquals(2, levelById.getValue("m3"))
        assertEquals(2, levelById.getValue("m4"))
        // 前 5 个名额里最后一个属于并列的两个 70°：id 小的那个进第 3 档，另一个退到第 6 档
        assertEquals("并列时按 id 升序取，保证每帧一致", 3, levelById.getValue("m5a"))
        assertEquals(6, levelById.getValue("m5b"))
        assertEquals(6, levelById.getValue("m6"))
        // 一共 7 个目标，但"1–5 档"最多 5 个
        assertEquals(5, badges.count { it.level <= 5 })
    }

    @Test
    fun `并列档位一百次结果完全一致`() {
        val markers =
            listOf(
                markerAt("a", polarDegrees = 40f),
                markerAt("b", polarDegrees = 40f),
                markerAt("c", polarDegrees = 40f),
                markerAt("d", polarDegrees = 40f),
                markerAt("e", polarDegrees = 40f),
                markerAt("f", polarDegrees = 40f),
            )
        val expected =
            navTargetBadges(markers, FlightQuat.IDENTITY, NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES)
                .map { it.id to it.level }
        repeat(100) {
            val actual =
                navTargetBadges(markers.shuffled(), FlightQuat.IDENTITY, NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES)
                    .map { it.id to it.level }
            assertEquals("输入顺序不该影响档位（否则每帧会闪）", expected, actual)
        }
    }

    @Test
    fun `前五档尺寸相同第六档是五分之三`() {
        val markers =
            listOf(
                markerAt("m1", polarDegrees = 10f),
                markerAt("m2", polarDegrees = 40f),
                markerAt("m3", polarDegrees = 40f),
                markerAt("m4", polarDegrees = 40f),
                markerAt("m5a", polarDegrees = 70f),
                markerAt("m5b", polarDegrees = 70f),
                markerAt("m6", polarDegrees = 100f),
            )
        val badges =
            navTargetBadges(
                markers,
                FlightQuat.IDENTITY,
                NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES,
            )
        badges.filter { it.level <= 5 }.forEach { assertEquals(1f, it.sizeScale, 1e-6f) }
        badges.filter { it.level == 6 }.forEach {
            assertEquals(NavSphereSpec.TARGET_MINOR_ARROW_SIZE_SCALE, it.sizeScale, 1e-6f)
            assertEquals(0.6f, it.sizeScale, 1e-6f)
        }
        // 亮度必须随档位单调下降
        val brightnessByLevel = badges.groupBy { it.level }.mapValues { it.value.first().brightness }
        assertEquals(1.00f, brightnessByLevel.getValue(1), 1e-6f)
        assertEquals(0.22f, brightnessByLevel.getValue(6), 1e-6f)
        assertTrue(brightnessByLevel.getValue(1) > brightnessByLevel.getValue(2))
    }

    // ---- 可见区 ----

    @Test
    fun `可见区内的目标不画箭头`() {
        // 默认半角 15°（全角 30°）：10° 在圈内 ⇒ 没有箭头；20° 在圈外 ⇒ 有箭头
        val inside = navTargetBadges(listOf(markerAt("in", 10f)), FlightQuat.IDENTITY)
        val outside = navTargetBadges(listOf(markerAt("out", 20f)), FlightQuat.IDENTITY)
        assertTrue("可见区内不画箭头（玩家一眼能看到光点）", inside.isEmpty())
        assertEquals(1, outside.size)
        assertEquals(
            "默认半角就是 15°",
            15f,
            NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES,
            1e-6f,
        )
    }

    @Test
    fun `可见范围半角被钳制到下限与上限`() {
        // 传 0 ⇒ 钳到 5.2°：5.0° 的目标在圈内
        assertTrue(navTargetBadges(listOf(markerAt("a", 5.0f)), FlightQuat.IDENTITY, 0f).isEmpty())
        // 5.3° 已经在 5.2° 之外
        assertEquals(1, navTargetBadges(listOf(markerAt("a", 5.3f)), FlightQuat.IDENTITY, 0f).size)
        // 传 120 ⇒ 钳到 60°：55° 的目标仍在可见区内
        assertTrue(navTargetBadges(listOf(markerAt("a", 55f)), FlightQuat.IDENTITY, 120f).isEmpty())
        assertEquals(1, navTargetBadges(listOf(markerAt("a", 61f)), FlightQuat.IDENTITY, 120f).size)
    }

    @Test
    fun `可见范围吸附到零点五度网格且默认值正好在网格上`() {
        assertEquals(15f, NavSphereSpec.snapTargetVisibleHalfAngle(15f), 1e-6f)
        assertEquals("0.5° 网格从 0 起算：15.2 回到 15.0", 15f, NavSphereSpec.snapTargetVisibleHalfAngle(15.2f), 1e-6f)
        assertEquals(15.5f, NavSphereSpec.snapTargetVisibleHalfAngle(15.3f), 1e-6f)
        assertEquals(60f, NavSphereSpec.snapTargetVisibleHalfAngle(999f), 1e-6f)
        assertEquals(
            NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES,
            NavSphereSpec.snapTargetVisibleHalfAngle(-5f),
            1e-6f,
        )
        assertEquals(
            "非法值回到默认，而不是最小值",
            NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES,
            NavSphereSpec.snapTargetVisibleHalfAngle(Float.NaN),
            1e-6f,
        )
    }

    // ---- 方位与正后方退化 ----

    @Test
    fun `方位角上为零右为正`() {
        assertEquals(0f, navTargetAzimuthDegrees(Vec3.UP), 1e-3f)
        assertEquals(90f, navTargetAzimuthDegrees(Vec3.RIGHT), 1e-3f)
        assertEquals(-90f, navTargetAzimuthDegrees(-Vec3.RIGHT), 1e-3f)
    }

    @Test
    fun `正后方时箭头固定指正上方`() {
        val rear = -Vec3.FORWARD
        assertEquals(180f, navTargetOffAngleDegrees(rear), 1e-3f)
        assertEquals("正后方方位退化 ⇒ 指正上方", 0f, navTargetAzimuthDegrees(rear), 1e-3f)
        // 178° 也算退化（阈值边界）
        val almostRear = markerAt("r", 178.5f, azimuthDegrees = 120f).directionSky
        assertEquals(0f, navTargetAzimuthDegrees(almostRear), 1e-3f)
    }

    @Test
    fun `箭头方位随目标绕船头移动`() {
        assertEquals(90f, navTargetAzimuthDegrees(markerAt("a", 60f, 90f).directionSky), 1e-2f)
        assertEquals(180f, navTargetAzimuthDegrees(markerAt("a", 60f, 180f).directionSky), 1e-2f)
    }

    @Test
    fun `天球方向经船体姿态换算后才是箭头方位`() {
        // 船头朝天球 +X（即世界 +X 方向）：天球 +X 上的目标就在正前方
        val heading = FlightQuat.facing(Vec3.RIGHT)
        val target = NavTargetMarker("a", "a", Vec3.RIGHT, 1.0)
        assertEquals(0f, navTargetOffAngleDegrees(navTargetBodyDirection(heading, target.directionSky)), 1e-2f)
        // 换了姿态之后（船头仍朝 +X，目标在天球 +Y），目标离船头的角距应当是 90°
        val up = NavTargetMarker("b", "b", Vec3.UP, 1.0)
        assertEquals(
            90f,
            navTargetOffAngleDegrees(navTargetBodyDirection(heading, up.directionSky)),
            1e-2f,
        )
    }

    // ---- 光点亮度 ----

    @Test
    fun `光点内部亮度按距离分六档且星系团级全暗`() {
        val lightYearPerAu = 1.0 / 63241.0
        assertEquals("本系天体（1 AU）最亮", 1f, navTargetDotBrightness(1.0 * lightYearPerAu), 1e-6f)
        assertEquals(1, navTargetDotLevel(1.0 * lightYearPerAu))
        assertEquals("邻近恒星系（5 光年）", 0.70f, navTargetDotBrightness(5.0), 1e-6f)
        assertEquals(3, navTargetDotLevel(5.0))
        assertEquals("百万光年（星系团级）只有光圈", 0f, navTargetDotBrightness(1e6), 1e-6f)
        assertEquals(6, navTargetDotLevel(1e6))
        assertEquals(0f, navTargetDotBrightness(5e7), 1e-6f)
    }

    @Test
    fun `光点亮度随距离单调不增`() {
        var previous = Float.MAX_VALUE
        val samples = doubleArrayOf(1e-6, 1e-5, 1e-3, 1.0, 10.0, 100.0, 1e4, 1e5, 1e6, 1e8)
        samples.forEach { distance ->
            val brightness = navTargetDotBrightness(distance)
            assertTrue("亮度不能随距离变大而变亮（d=$distance）", brightness <= previous)
            previous = brightness
        }
    }

    // ---- 上限与空输入 ----

    @Test
    fun `箭头条数被截断且丢掉的是最暗的`() {
        val markers = (0 until 30).map { index -> markerAt("m$index", polarDegrees = 20f + index) }
        val badges =
            navTargetBadges(markers, FlightQuat.IDENTITY, NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES)
        assertEquals(NavSphereSpec.TARGET_ARROW_LIMIT, badges.size)
        // 前 5 个名额全在，剩下的 19 个全是第 6 档 —— 被丢掉的 6 支都是第 6 档
        assertEquals(5, badges.count { it.level <= 5 })
        assertEquals(NavSphereSpec.TARGET_ARROW_LIMIT - 5, badges.count { it.level == 6 })
    }

    @Test
    fun `没有目标时两部分都为空`() {
        assertTrue(navTargetBadges(emptyList(), FlightQuat.IDENTITY).isEmpty())
        assertEquals(emptyList<NavTargetBadge>(), navTargetBadges(emptyList(), FlightQuat.IDENTITY, 15f))
        assertTrue(navTargetDotRibbons(emptyList()).isEmpty())
    }
}
