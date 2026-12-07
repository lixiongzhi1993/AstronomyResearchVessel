package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.VirtualDesignation
import com.spacetraveler.universe.centerDesignationOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「虚拟天体命名规则」的回归锁（第二版：坐标 + 校验）。
 *
 * 负责人 2026-11-16：没有观测数据的天体一律虚拟命名、不附任何天文资料；
 * 10:05 追加**不能是"上一个编号 +1"**，且编号要能撑起可观测宇宙的量级。
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 名字形如 `(虚拟)未知恒星-IV-J183742+422911-A9F2K` | 有人改了拼接顺序 / 丢了罗马数字 / 丢了校验段 |
 * | 同一 key + 同一方向永远同一个名字 | 用了 `Random` / 计数器，重启后名字漂移 |
 * | 名字与调用顺序无关（打乱生成顺序结果不变） | 悄悄引入"第 N 个生成"的序号 |
 * | 坐标是整秒量化：同方向重复算一致、微动不换名 | 浮点抖动让同一颗星每次刷新换名字 |
 * | 坐标对**方位**敏感（不同方向必不同坐标） | 传错方向（例如传了行星实时方位），名字失去"按位置命名"的意义 |
 * | 真实系统（太阳系）**不**被虚拟命名 | 把"太阳"显示成"(虚拟)未知恒星" |
 * | 行星 / 卫星后缀 `-b` / `-b-I` | 一个系统里所有行星同名 |
 */
class VirtualDesignationTest {

    /** 与 2MASS 同构：`J` + 6 位时分秒 + 正负号 + 6 位度分秒 + 5 位 Crockford base32。 */
    private val fullNamePattern =
        Regex("""^\(虚拟\)未知[^\-]+-[IV]+-J\d{6}[+\-]\d{6}-[0-9A-HJKMNP-TV-Z]{5}$""")

    private val sampleDirection = Vec3(0.4f, 0.2f, -0.9f)

    @Test
    fun `名字由前缀 类型 分区 坐标 校验五段拼成`() {
        val name = VirtualDesignation.star(sampleDirection, "chart:group/12345/g0/s0")
        assertTrue("恒星名 $name 不符合坐标式格式", fullNamePattern.matches(name))
        assertTrue(name.startsWith("(虚拟)未知恒星-IV-J"))
        assertEquals("恒星", VirtualDesignation.typeLabelOf(name))
    }

    @Test
    fun `五个结构分区的罗马数字固定`() {
        assertEquals("I", VirtualDesignation.Tier.CLUSTER.numeral)
        assertEquals("II", VirtualDesignation.Tier.GALAXY.numeral)
        assertEquals("III", VirtualDesignation.Tier.SYSTEM.numeral)
        assertEquals("IV", VirtualDesignation.Tier.BODY.numeral)
        assertEquals("V", VirtualDesignation.Tier.FALLBACK.numeral)
    }

    @Test
    fun `不同类型用不同中文类型名但共用天体分区`() {
        val key = "chart:group/7/g0/s1/planet"
        assertTrue(VirtualDesignation.star(sampleDirection, key).startsWith("(虚拟)未知恒星-IV"))
        assertTrue(VirtualDesignation.planet(sampleDirection, key).startsWith("(虚拟)未知行星-IV"))
        assertTrue(VirtualDesignation.moonOf(sampleDirection, key).startsWith("(虚拟)未知卫星-IV"))
        assertTrue(VirtualDesignation.dwarfPlanet(sampleDirection, key).startsWith("(虚拟)未知矮行星-IV"))
        assertTrue(VirtualDesignation.system(sampleDirection, key).startsWith("(虚拟)未知行星系-III"))
        assertTrue(VirtualDesignation.galaxy(sampleDirection, key).startsWith("(虚拟)未知星系-II"))
        assertTrue(VirtualDesignation.cluster(sampleDirection, key).startsWith("(虚拟)未知星系团-I"))
    }

    @Test
    fun `同一个 key 与方向永远得到同一个名字`() {
        // 星图里锁定的名字与抵达后 HUD 上的名字必须一致，靠的就是"无状态可重算"
        val key = "chart:group/12345/g0/s3"
        assertEquals(VirtualDesignation.star(sampleDirection, key), VirtualDesignation.star(sampleDirection, key))
        assertEquals(VirtualDesignation.checkOf(key), VirtualDesignation.checkOf(key))
    }

    @Test
    fun `名字与生成顺序无关 —— 没有计数器`() {
        // 第一版的"五位序号"会被判成"上一个 +1"；这里打乱生成顺序，
        // 每个 key 得到的名字必须一模一样（名字只由 key 与方向决定）。
        val keys = (0 until 40).map { "chart:group/9/g0/s$it" }
        val inOrder = keys.associateWith { VirtualDesignation.system(sampleDirection, it) }
        val shuffled = keys.reversed().associateWith { VirtualDesignation.system(sampleDirection, it) }
        keys.forEach { key -> assertEquals(inOrder.getValue(key), shuffled.getValue(key)) }
    }

    @Test
    fun `相邻 key 的校验段没有先后关系`() {
        // 名字不是主键、允许重号；但"连续 key ⇒ 连续名字"是必须没有的形态
        val checks = (0 until 64).map { VirtualDesignation.checkOf("chart:group/9/g0/s$it") }
        assertTrue(
            "64 个 key 的校验段重复太多（${checks.size - checks.toSet().size} 个重复）",
            checks.toSet().size >= 60,
        )
        // 逐位递增会暴露"序号"心态：这里要求"后一个不是前一个 +1"至少覆盖绝大多数
        val textualSuccessors =
            checks.zipWithNext().count { (a, b) -> valueOfCheck(b) == valueOfCheck(a) + 1 }
        assertTrue("校验段看起来像连续计数器（$textualSuccessors 对相邻）", textualSuccessors <= 1)
    }

    /** 把 5 位校验段读回整数（Crockford base32；测试里自己解码，不复用生产实现）。 */
    private fun valueOfCheck(check: String): Long {
        val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        var value = 0L
        check.forEach { char -> value = value * 32L + alphabet.indexOf(char) }
        return value
    }

    @Test
    fun `坐标是整秒量化 —— 同方向恒定 长度不影响`() {
        val sameDirectionDifferentLength =
            Vec3(sampleDirection.x * 3.7f, sampleDirection.y * 3.7f, sampleDirection.z * 3.7f)
        assertEquals(
            VirtualDesignation.coordinateOf(sampleDirection),
            VirtualDesignation.coordinateOf(sameDirectionDifferentLength),
        )
        assertTrue(VirtualDesignation.coordinateOf(sampleDirection).matches(Regex("""J\d{6}[+\-]\d{6}""")))
    }

    @Test
    fun `坐标随方位变化 —— 不同的天体不会共用一段坐标`() {
        val a = VirtualDesignation.coordinateOf(Vec3(0f, 0f, -1f))
        val b = VirtualDesignation.coordinateOf(Vec3(1f, 0f, 0f))
        val c = VirtualDesignation.coordinateOf(Vec3(0f, 1f, 0f))
        assertNotEquals(a, b)
        assertNotEquals(b, c)
        assertNotEquals(a, c)
    }

    @Test
    fun `零向量走兜底坐标而不是抛异常`() {
        assertEquals(
            VirtualDesignation.UNKNOWN_DIRECTION_COORDINATE,
            VirtualDesignation.coordinateOf(Vec3.ZERO),
        )
        assertEquals(
            VirtualDesignation.UNKNOWN_DIRECTION_COORDINATE,
            VirtualDesignation.coordinateOf(Vec3(Float.NaN, 0f, 0f)),
        )
    }

    @Test
    fun `行星与卫星按母系统坐标加后缀`() {
        val system = PlanetarySystemGenerator.generate("chart:group/12345/g0/s0")
        val forward = Vec3(0.3f, -0.1f, -0.9f)
        val center = VirtualDesignation.centerNameOf(system, forward)
        // 中心与行星只在**类型词**上不同，坐标 + 校验这一段必须完全相同：读起来是一条链
        val coordinateAndCheck = center.substringAfter("-IV-")
        val first = VirtualDesignation.planetNameOf(system, system.planets[0], 0, forward)
        val second = VirtualDesignation.planetNameOf(system, system.planets[1], 1, forward)
        assertEquals(VirtualDesignation.PREFIX + VirtualDesignation.UNKNOWN + system.planets[0].kind.label + "-IV-$coordinateAndCheck-b", first)
        assertTrue("第二个行星应挂在同一条链上并以 -c 结尾", second.endsWith("-$coordinateAndCheck-c"))
        assertNotEquals(first, second)
    }

    @Test
    fun `能认出虚拟命名并取出类型`() {
        val name = VirtualDesignation.system(sampleDirection, "chart:group/1/g0/s0")
        assertTrue(VirtualDesignation.isVirtual(name))
        assertEquals("行星系", VirtualDesignation.typeLabelOf(name))
        assertFalse(VirtualDesignation.isVirtual("太阳"))
        assertFalse(VirtualDesignation.isVirtual(null))
        assertNull(VirtualDesignation.typeLabelOf("太阳"))
    }

    @Test
    fun `生成的行星系中心与行星都走虚拟命名`() {
        val system = PlanetarySystemGenerator.generate("chart:group/12345/g0/s0")
        val forward = Vec3(0.3f, -0.1f, -0.9f)
        assertTrue("生成器产出的行星系必须标成虚拟", system.virtual)
        val center = VirtualDesignation.centerNameOf(system, forward)
        assertTrue("中心天体名 $center 不是虚拟恒星", center.startsWith("(虚拟)未知恒星-IV"))
        system.planets.forEachIndexed { index, planet ->
            val name = VirtualDesignation.planetNameOf(system, planet, index, forward)
            assertTrue("行星 $name 不是虚拟命名", VirtualDesignation.isVirtual(name))
        }
        // id 不受命名影响：窗外那颗与锁定那颗仍按同一个键对齐
        assertEquals("中心天体的 id 必须保持 <系统 id> A", "${system.id} A", centerDesignationOf(system.id))
    }

    @Test
    fun `真实太阳系保留正式名`() {
        val system = ProceduralUniverse.planetarySystemOf(SolarSystem.ID)
        val forward = Vec3(0f, 0.2f, -0.98f)
        assertFalse("太阳系是真实数据，不能标成虚拟", system.virtual)
        assertEquals("太阳", VirtualDesignation.centerNameOf(system, forward))
        val earth = system.planets.first { it.name == "地球" }
        val earthIndex = system.planets.indexOf(earth)
        assertEquals("地球", VirtualDesignation.planetNameOf(system, earth, earthIndex, forward))
    }

    @Test
    fun `虚拟天体不给资料文字只给一句无资料说明`() {
        // 有资料文字就等于"编造观测结论"，所以只允许这一句
        assertTrue(VirtualDesignation.NO_DATA_NOTE.startsWith("无天文资料"))
        assertTrue(VirtualDesignation.NO_DATA_NOTE.isNotBlank())
    }

    @Test
    fun `读数简名把虚拟长名压成坐标加序号`() {
        // 负责人 2026-11-19：准星右侧只显示简略名称，不显示各级天文结构名。
        // 虚拟名的坐标段是唯一可读可复述的部分，尾巴（-b / -b-I）用来区分同一系统的天体。
        assertEquals(
            "J183742+422911-b",
            VirtualDesignation.shortDisplayNameOf("(虚拟)未知行星-IV-J183742+422911-A9F2K-b"),
        )
        assertEquals(
            "J183742+422911",
            VirtualDesignation.shortDisplayNameOf("(虚拟)未知行星系-III-J183742+422911-A9F2K"),
        )
        // 负赤纬：坐标段自己带一个 '-'，按 '-' 拆开后会多出一截，必须拼回去
        assertEquals(
            "J121503-214022",
            VirtualDesignation.shortDisplayNameOf("(虚拟)未知星系团-I-J121503-214022-7Q3MX"),
        )
        assertEquals(
            "J121503-214022-b-I",
            VirtualDesignation.shortDisplayNameOf("(虚拟)未知卫星-IV-J121503-214022-7Q3MX-b-I"),
        )
    }

    @Test
    fun `真实名不压缩也不按斜杠拆父级`() {
        // 「室女 A / M87」是真实星系名里自带的斜杠，拆了会只剩 M87
        assertEquals("地球", VirtualDesignation.shortDisplayNameOf("地球"))
        assertEquals("LHS 283", VirtualDesignation.shortDisplayNameOf("LHS 283"))
        assertEquals("室女 A / M87", VirtualDesignation.shortDisplayNameOf("室女 A / M87"))
        assertEquals("真实名两端空白要去掉", "地球", VirtualDesignation.shortDisplayNameOf("  地球  "))
    }

    @Test
    fun `生成器产出的每一个名字都能压成不含前缀的简名`() {
        val system = PlanetarySystemGenerator.generate("chart:group/12345/g0/s0")
        val forward = Vec3(0.3f, -0.1f, -0.9f)
        val names =
            listOf(VirtualDesignation.centerNameOf(system, forward)) +
                system.planets.mapIndexed { index, planet ->
                    VirtualDesignation.planetNameOf(system, planet, index, forward)
                }
        names.forEach { name ->
            val short = VirtualDesignation.shortDisplayNameOf(name)
            assertFalse("简名 $short 不能还带虚拟前缀", short.contains(VirtualDesignation.PREFIX))
            assertFalse("简名 $short 不能还带类型词", short.contains(VirtualDesignation.UNKNOWN))
            assertTrue("简名 $short 必须含坐标段", short.startsWith("J"))
            assertTrue("简名必须比全名短", short.length < name.length)
        }
    }
}
