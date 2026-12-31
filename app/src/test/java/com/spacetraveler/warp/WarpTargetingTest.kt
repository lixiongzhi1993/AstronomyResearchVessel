package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 目标捕获的单测：**8° 瞄准锥 + 60° 兜底锥 + 60° 确认锥 + 层级优先级**。
 *
 * 断言全部对应方案文档 `docs/design/throttle-tiers-and-warp.md` §6.2 的表格，
 * 文档与代码一旦漂了这里就会挂。
 *
 * ## 为什么测试里到处要区分"瞄准 / 兜底"
 *
 * 2026-11-01 实测缺陷：手推杆瞄 2° 成功率极低，玩家以为"自动捕获坏了"。
 * 现在的规则是「瞄准锥里没有 → 在 60° 兜底锥里取最近的可捕获目标」，
 * 于是**同一个角距可能走两条路径**，两者对 HUD 的提示完全不同，
 * 不能只断言"非空"。见 [WarpAim.viaFallback]。
 */
class WarpTargetingTest {

    /** 船头方向：Stage 约定里的正前方（−Z）。 */
    private val heading = Vec3(0f, 0f, -1f)

    /**
     * 构造一个与船头夹角为 [degrees] 的方向。
     *
     * 用 −Z 为 0°、绕 +Y 旋转 θ，落在 XZ 平面上：
     * `(−sin θ, 0, −cos θ)`。这样 90° 指向 +X，符合右手系。
     */
    private fun directionAt(degrees: Float): Vec3 {
        val radians = Math.toRadians(degrees.toDouble())
        return Vec3(
            x = -sin(radians).toFloat(),
            y = 0f,
            z = -cos(radians).toFloat(),
        )
    }

    private fun target(
        id: String,
        kind: WarpTargetKind,
        degrees: Float,
        distanceLightYears: Double = 1.0e8,
        parentId: String? = null,
    ): WarpTarget =
        WarpTarget(
            id = id,
            name = id,
            kind = kind,
            direction = directionAt(degrees),
            distanceLightYears = distanceLightYears,
            parentId = parentId,
        )

    // ---- 一、瞄准锥 ----

    @Test
    fun repeatedQueriesKeepTheSameAimUntilTheHeadingLocationOrConeChanges() {
        val a = target("A", WarpTargetKind.GALAXY_CLUSTER, 4f, 800.0)
        val b = target("B", WarpTargetKind.GALAXY_CLUSTER, 12f, 200.0)
        val finder = WarpTargeting(listOf(a, b))
        val space = WarpLocation()
        val initial = finder.acquire(heading, space)
        assertEquals(a, initial?.target)
        assertTrue(initial === finder.acquire(heading, space.copy()))
        assertEquals(b, finder.acquire(heading, space, 1f)?.target)
        assertEquals(b, finder.acquire(heading, WarpLocation(clusterId = a.id))?.target)
        assertNull(finder.acquire(directionAt(-90f), space))
        assertNull(finder.acquire(directionAt(-90f), space))
        assertEquals(b, finder.acquire(directionAt(11f), space)?.target)
        assertEquals(initial, finder.acquire(heading, space))
        val moved = finder.seenFrom(space) { it.copy(direction = directionAt(110f)) }
        assertNull(moved.acquire(heading, space))
    }

    @Test
    fun broadPhaseMatchesOriginalAngularTestAtBothEdgesAndAllHeadings() {
        val space = WarpLocation()
        val cones = listOf(0f, 1f, 8f, 60f, 90f, 150f, 180f)
        for (step in 0..360) {
            val axis = directionAt(step.toFloat()) * 19f
            for (cone in cones) {
                val target = target("A", WarpTargetKind.GALAXY_CLUSTER, step + cone)
                    .copy(direction = directionAt(step + cone) * 7f)
                val finder = WarpTargeting(listOf(target))
                val angle = angularDistanceDegrees(axis.normalized(), target.direction)
                for (radius in listOf(Math.nextDown(angle), angle, Math.nextUp(angle), cone)) {
                    val expected = if (angle <= radius) WarpAim(target, angle) else null
                    assertEquals(expected, finder.acquireWithin(axis, space, radius))
                }
            }
        }
    }

    @Test
    fun `瞄准锥内自动锁定`() {
        val inside = WarpTargeting(listOf(target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 1.5f)))
        val aim = inside.acquire(heading, WarpLocation())
        assertNotNull(aim)
        assertFalse("1.5° 在瞄准锥内，不该算兜底", aim!!.viaFallback)
    }

    @Test
    fun `瞄准锥边界在 8 度`() {
        val atEdge = WarpTargeting(listOf(target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 7.99f)))
        val aim = atEdge.acquire(heading, WarpLocation())
        assertNotNull(aim)
        assertFalse("7.99° 仍属瞄准捕获", aim!!.viaFallback)

        val justOutside = WarpTargeting(listOf(target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 8.5f)))
        assertTrue(
            "8.5° 出了瞄准锥，应由兜底锥接住（负责人要求：不要表现成「捕获坏了」）",
            justOutside.acquire(heading, WarpLocation())!!.viaFallback,
        )
    }

    @Test
    fun `兜底锥里取最近的可捕获目标`() {
        // 两个都在 60° 内、层级相同：瞄准锥里一个都没有，此时"最近的"才有用
        val targeting =
            WarpTargeting(
                listOf(
                    target("far", WarpTargetKind.GALAXY_CLUSTER, degrees = 12f, distanceLightYears = 9e8),
                    target("near", WarpTargetKind.GALAXY_CLUSTER, degrees = 40f, distanceLightYears = 1e8),
                ),
            )
        val aim = targeting.acquire(heading, WarpLocation())
        assertEquals("near", aim?.target?.id)
        assertTrue(aim!!.viaFallback)
        assertEquals("角距读数是真实角距，不是锥边界", 40f, aim.angularDistanceDegrees, 0.1f)
    }

    @Test
    fun `兜底锥外不锁定`() {
        // 90° = 完全在侧面：玩家看不见它，锁上只会得到"目标在后方 XX°"这种无意义提示
        val targeting = WarpTargeting(listOf(target("side", WarpTargetKind.GALAXY_CLUSTER, degrees = 90f)))
        assertNull(targeting.acquire(heading, WarpLocation()))
    }

    @Test
    fun `同样角距时取更近的那个`() {
        val targeting =
            WarpTargeting(
                listOf(
                    target("far", WarpTargetKind.GALAXY_CLUSTER, degrees = 1f, distanceLightYears = 9e8),
                    target("near", WarpTargetKind.GALAXY_CLUSTER, degrees = 1f, distanceLightYears = 1e8),
                ),
            )
        assertEquals("near", targeting.acquire(heading, WarpLocation())?.target?.id)
    }

    @Test
    fun `瞄准锥里优先取更端正的那个`() {
        // 两个都在瞄准锥内、层级相同：先比角距（正对的优先），不是先比距离
        val targeting =
            WarpTargeting(
                listOf(
                    target("nearerButOffAxis", WarpTargetKind.GALAXY_CLUSTER, degrees = 6f, distanceLightYears = 1e6),
                    target("fartherButCentered", WarpTargetKind.GALAXY_CLUSTER, degrees = 0.5f, distanceLightYears = 9e8),
                ),
            )
        assertEquals("fartherButCentered", targeting.acquire(heading, WarpLocation())?.target?.id)
    }

    // ---- 二、层级优先级（不跨级）----

    @Test
    fun `星系内优先捕获同星系的恒星系`() {
        val targeting =
            WarpTargeting(
                listOf(
                    // 星系团更正中（0.2°），但层级不对，不该压过恒星系
                    target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0.2f),
                    target("G1", WarpTargetKind.GALAXY, degrees = 0.5f, parentId = "C1"),
                    target("S1", WarpTargetKind.PLANETARY_SYSTEM, degrees = 1.6f, parentId = "G1"),
                ),
            )
        val aim = targeting.acquire(heading, WarpLocation(clusterId = "C1", galaxyId = "G1"))
        assertEquals("同星系的恒星系优先级最高", "S1", aim?.target?.id)
    }

    @Test
    fun `星系内没有恒星系时退到同团的其他星系`() {
        val targeting =
            WarpTargeting(
                listOf(
                    // 团中心更正中也更优先「层级」——但团比星系低一层，所以选 G2
                    target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0.2f),
                    target("G2", WarpTargetKind.GALAXY, degrees = 1.0f, parentId = "C1"),
                ),
            )
        val aim = targeting.acquire(heading, WarpLocation(clusterId = "C1", galaxyId = "G1"))
        assertEquals("G2", aim?.target?.id)
    }

    @Test
    fun `不能跃迁到自己所在的那一层`() {
        // 距离会退化成 0（倒计时算不出来），所以自己所在的团 / 星系一律不是候选
        val targeting =
            WarpTargeting(
                listOf(
                    target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0.2f),
                    target("G1", WarpTargetKind.GALAXY, degrees = 0.3f, parentId = "C1"),
                ),
            )
        assertNull(
            "在 G1 里时既不能跃到 G1，也不能跃到 G1 所属的 C1",
            targeting.acquire(heading, WarpLocation(clusterId = "C1", galaxyId = "G1")),
        )
    }

    @Test
    fun `星系内最后才选任意星系团`() {
        val targeting = WarpTargeting(listOf(target("C2", WarpTargetKind.GALAXY_CLUSTER, degrees = 0.2f)))
        val aim = targeting.acquire(heading, WarpLocation(clusterId = "C1", galaxyId = "G1"))
        assertEquals("C2", aim?.target?.id)
    }

    @Test
    fun `团内虚空优先同团星系`() {
        val targeting =
            WarpTargeting(
                listOf(
                    target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0.1f),
                    target("G1", WarpTargetKind.GALAXY, degrees = 1.5f, parentId = "C1"),
                ),
            )
        val aim = targeting.acquire(heading, WarpLocation(clusterId = "C1"))
        assertEquals("G1", aim?.target?.id)
    }

    @Test
    fun `团外深空只认星系团`() {
        // 团外的星系不该被自动捕获：玩家在这一层看不到它属于哪个团。
        val targeting =
            WarpTargeting(
                listOf(
                    target("G1", WarpTargetKind.GALAXY, degrees = 0.3f, parentId = "C1"),
                    target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 1.5f),
                ),
            )
        val aim = targeting.acquire(heading, WarpLocation())
        assertEquals("C1", aim?.target?.id)
    }

    @Test
    fun `已经身处的层级不会被当成目标`() {
        val targeting = WarpTargeting(listOf(target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0.1f)))
        assertNull("已经在 C1 里，不能把 C1 再当目标", targeting.acquire(heading, WarpLocation(clusterId = "C1")))
    }

    @Test
    fun `别的星系的恒星系不参与捕获`() {
        val targeting =
            WarpTargeting(
                listOf(target("S9", WarpTargetKind.PLANETARY_SYSTEM, degrees = 0.5f, parentId = "G9")),
            )
        assertNull(targeting.acquire(heading, WarpLocation(clusterId = "C1", galaxyId = "G1")))
    }

    // ---- 三、确认锥 ----

    @Test
    fun `60 度以内算在视野里`() {
        val target = target("G1", WarpTargetKind.GALAXY, degrees = 59f)
        val targeting = WarpTargeting(listOf(target))
        assertTrue(targeting.isWithinConfirmCone(heading, target))

        val behind = target("G2", WarpTargetKind.GALAXY, degrees = 61f)
        assertFalse("61° 已在视野外，不能自动转向", WarpTargeting(listOf(behind)).isWithinConfirmCone(heading, behind))
    }

    @Test
    fun `角距读数与构造角度一致`() {
        val target = target("G1", WarpTargetKind.GALAXY, degrees = 30f)
        val targeting = WarpTargeting(listOf(target))
        assertEquals(30f, targeting.angleTo(heading, target), 0.05f)
    }

    // ---- 四、抵达后的层级迁移 ----

    @Test
    fun `抵达星系团后进入团内`() {
        val cluster = target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f)
        val targeting = WarpTargeting(listOf(cluster))
        val location = targeting.locationAfterArrival(cluster)
        assertEquals("C1", location.clusterId)
        assertNull(location.galaxyId)
        assertTrue(location.isInsideCluster)
    }

    @Test
    fun `抵达星系后进入星系内并继承所属团`() {
        val cluster = target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f)
        val galaxy = target("G1", WarpTargetKind.GALAXY, degrees = 0f, parentId = "C1")
        val location = WarpTargeting(listOf(cluster, galaxy)).locationAfterArrival(galaxy)
        assertEquals("C1", location.clusterId)
        assertEquals("G1", location.galaxyId)
        assertTrue(location.isInsideGalaxy)
    }

    @Test
    fun `抵达恒星系后仍在所属星系内`() {
        val cluster = target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f)
        val galaxy = target("G1", WarpTargetKind.GALAXY, degrees = 0f, parentId = "C1")
        val system = target("S1", WarpTargetKind.PLANETARY_SYSTEM, degrees = 0f, parentId = "G1")
        val location = WarpTargeting(listOf(cluster, galaxy, system)).locationAfterArrival(system)
        assertEquals("G1", location.galaxyId)
        assertEquals("C1", location.clusterId)
        assertEquals("到站要记住是哪颗星", "S1", location.systemId)
        assertTrue(location.isAtSystem)
    }

    @Test
    fun `到站后同一颗恒星不会再被当成目标`() {
        // 不排除它的话，顶着油门会以约 7 s 周期反复"抵达同一颗星"（实测日志刷屏）
        val system = target("S1", WarpTargetKind.PLANETARY_SYSTEM, degrees = 0.2f, parentId = "G1")
        val other = target("S2", WarpTargetKind.PLANETARY_SYSTEM, degrees = 5f, parentId = "G1")
        val targeting = WarpTargeting(listOf(system, other))
        val aim = targeting.acquire(heading, WarpLocation(galaxyId = "G1", systemId = "S1"))
        assertEquals("应改锁同星系里的另一颗星", "S2", aim?.target?.id)
    }

    @Test
    fun `空目标表什么也捕获不到`() {
        assertNull(WarpTargeting(emptyList()).acquire(heading, WarpLocation()))
    }

    @Test
    fun `退化方向不会崩溃`() {
        val targeting = WarpTargeting(listOf(target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f)))
        assertNull("零方向视为没有视线", targeting.acquire(Vec3.ZERO, WarpLocation()))
    }

    // ---- 五、结构的下级（虚空档天图 / 未来的远景层都按它来） ----

    @Test
    fun `下级的顺序与目标表一致`() {
        val targeting =
            WarpTargeting(
                listOf(
                    target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f),
                    target("chart:group/1/g0", WarpTargetKind.GALAXY, degrees = 1f, parentId = "C1"),
                    target("chart:group/2/g0", WarpTargetKind.GALAXY, degrees = 2f, parentId = "C1"),
                ),
            )
        assertEquals(
            "顺序必须与目标表一致：星图与虚空档用的是同一份排布依据",
            listOf("chart:group/1/g0", "chart:group/2/g0"),
            targeting.childrenOf("C1").map { it.id },
        )
    }

    @Test
    fun `没有下级的层级返回空而不是最近的一级`() {
        // 行星系下面的星体不进目标表；这里是"问不出下级就是真的没有"，
        // 不能退化成"返回某个别的结构"——虚空档据此决定窗外有几个成员。
        val targeting =
            WarpTargeting(
                listOf(
                    target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f),
                    target("S1", WarpTargetKind.PLANETARY_SYSTEM, degrees = 1f, parentId = "G1"),
                ),
            )
        assertTrue(targeting.childrenOf("S1").isEmpty())
        assertTrue("不存在的 id 也是空", targeting.childrenOf("nope").isEmpty())
    }

    // ---- 六、按需补表（2026-11-16：抽样外成员的动态并入） ----

    /**
     * 补进来的目标要能被 `childrenOf` 查到 —— 这是"只降一档就丢目标"的正面修复。
     *
     * 星图只预采样了固定数量的群；锁到采样外的群时，表里只有那个群、没有成员，
     * 下潜判定就会以为"这层没有下级"，于是落到群上直接结束（旧行为：清目标）。
     */
    @Test
    fun `补进来的成员能被上级查到`() {
        val cluster = target("chart:group/1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f)
        val before = WarpTargeting(listOf(cluster))
        assertTrue("前提：预采样表里没有成员", before.childrenOf("chart:group/1").isEmpty())

        val merged =
            before.mergedWith(
                listOf(
                    target("chart:group/1/g0", WarpTargetKind.GALAXY, degrees = 0f, parentId = "chart:group/1"),
                    target("chart:group/1/g0/s3", WarpTargetKind.PLANETARY_SYSTEM, degrees = 0f, parentId = "chart:group/1/g0"),
                ),
            )

        assertEquals(
            listOf("chart:group/1/g0"),
            merged.childrenOf("chart:group/1").map { it.id },
        )
        assertEquals(
            listOf("chart:group/1/g0/s3"),
            merged.childrenOf("chart:group/1/g0").map { it.id },
        )
        assertTrue("原实例不许被改（它可能还被别处读着）", before.childrenOf("chart:group/1").isEmpty())
    }

    /** 同一批目标补两次不产生重复条目，也不会互相覆盖。 */
    @Test
    fun `重复补同一个目标不会产生两份`() {
        val cluster = target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f)
        val galaxy = target("G1", WarpTargetKind.GALAXY, degrees = 1f, parentId = "C1")
        val targeting = WarpTargeting(listOf(cluster))

        val twice = targeting.mergedWith(listOf(galaxy)).mergedWith(listOf(galaxy))

        assertEquals(listOf("G1"), twice.childrenOf("C1").map { it.id })
        assertEquals("原有目标也要还在", 1, twice.childrenOf("C1").size)
    }

    /** 空批次原样返回，不做无意义的重建（每帧都可能调到）。 */
    @Test
    fun `空批次原样返回`() {
        val targeting = WarpTargeting(listOf(target("C1", WarpTargetKind.GALAXY_CLUSTER, degrees = 0f)))
        assertTrue(targeting.mergedWith(emptyList()) === targeting)
    }
}
