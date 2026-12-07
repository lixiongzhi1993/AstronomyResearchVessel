package com.spacetraveler.navsphere

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航球细带网格"换页判定"的锁（BUG-0047）。
 *
 * ## 为什么这些必须在 JVM 上锁死
 *
 * 这两条判据的失效方式**在画面上都不报错**，只表现为"标记闪"：
 *
 * 1. 空集被送进 `replaceWithMeshModel` → 平台返回 `INVALID_CONTENT: Need Positions`，
 *    而失败不会让调用方记住"试过了" → 每帧重试 60 次（实测一局 3,540 次）。
 *    这一条只能在纯逻辑层断言"空集永不产生 REBUILD"。
 * 2. 方位判据若用"量化档位是否变化"，那么在档位边界上来回抖 0.01° 也会每帧重建。
 *    改用"与已烘进网格的方位比差值"之后，抖动不触发、真转向才触发。
 *
 * 两条都测到边界值（恰好等于量化步长 / 略小于 / 略大于），因为这两类 bug 都住在边界上。
 */
class RibbonRefreshPolicyTest {

    /** 造一支箭头（只填判据用得到的字段；`id` / `level` 按参数给）。 */
    private fun badge(
        id: String = "t",
        level: Int = 1,
        azimuthDegrees: Float = 0f,
    ): NavTargetBadge =
        NavTargetBadge(
            id = id,
            name = id,
            offAngleDegrees = 20f,
            azimuthDegrees = azimuthDegrees,
            totalWeight = 40f,
            level = level,
            brightness = NAV_TARGET_ARROW_BRIGHTNESS[level - 1],
            sizeScale = navTargetArrowSizeScale(NavTargetRole.PERMANENT, level),
        )

    // ---- 箭头：空集只隐藏 ----

    @Test
    fun `空箭头集合且网格本来就是空的 - 什么都不做`() {
        assertEquals(RibbonRefresh.KEEP, navTargetArrowRibbonRefresh(emptyList(), emptyList()))
    }

    @Test
    fun `空箭头集合但网格里有旧箭头 - 只隐藏_绝不重建`() {
        // 这是 BUG-0047 的主路径：目标进了可见范围 ⇒ badges 变空。
        // 旧实现照样拿空模型去替换 ⇒ INVALID_CONTENT ⇒ 每帧重试。
        val baked = navTargetArrowBake(listOf(badge(azimuthDegrees = 30f)))
        assertEquals(RibbonRefresh.HIDE, navTargetArrowRibbonRefresh(baked, emptyList()))
    }

    @Test
    fun `从空到有 - 重建`() {
        assertEquals(RibbonRefresh.REBUILD, navTargetArrowRibbonRefresh(emptyList(), listOf(badge())))
    }

    // ---- 箭头：集合变化 ----

    @Test
    fun `换了目标 id - 重建`() {
        val baked = navTargetArrowBake(listOf(badge(id = "a")))
        assertEquals(RibbonRefresh.REBUILD, navTargetArrowRibbonRefresh(baked, listOf(badge(id = "b"))))
    }

    @Test
    fun `档位变了 - 重建（亮度写在顶点色里）`() {
        val baked = navTargetArrowBake(listOf(badge(level = 1)))
        assertEquals(RibbonRefresh.REBUILD, navTargetArrowRibbonRefresh(baked, listOf(badge(level = 2))))
    }

    @Test
    fun `箭头角色变了 - 重建（颜色与尺寸写在顶点里）`() {
        val permanent = badge(id = "t", level = 1)
        val temporary = permanent.copy(role = NavTargetRole.TEMPORARY)
        val baked = navTargetArrowBake(listOf(permanent))
        assertEquals(RibbonRefresh.REBUILD, navTargetArrowRibbonRefresh(baked, listOf(temporary)))
    }

    @Test
    fun `临时目标恒定使用小箭头`() {
        // 只有常驻 + 临时两个目标时，临时目标按权重落在第 2 档；若只按档位缩放
        // 它会是 ×1.0（比常驻箭头还大），违背"更小一些的箭头"
        repeat(NAV_TARGET_ARROW_BRIGHTNESS.size) { index ->
            val level = index + 1
            assertEquals(
                NavSphereSpec.TARGET_MINOR_ARROW_SIZE_SCALE,
                navTargetArrowSizeScale(NavTargetRole.TEMPORARY, level),
                1e-6f,
            )
        }
        assertEquals(1f, navTargetArrowSizeScale(NavTargetRole.PERMANENT, 1), 1e-6f)
    }

    @Test
    fun `条数变了 - 重建`() {
        val baked = navTargetArrowBake(listOf(badge(id = "a")))
        assertEquals(
            RibbonRefresh.REBUILD,
            navTargetArrowRibbonRefresh(baked, listOf(badge(id = "a"), badge(id = "b"))),
        )
    }

    // ---- 箭头：方位量化 + 抖动 ----

    @Test
    fun `方位抖动小于量化步长 - 一百帧都不重建`() {
        // 目标在球面上"钉住"时，方位会因浮点 / 姿态噪声抖 ±0.2°。
        // 用"量化档位"判会每帧跨界重建；用"与已烘方位比"则一帧都不该重建。
        var baked = navTargetArrowBake(listOf(badge(azimuthDegrees = 0f)))
        repeat(100) { frame ->
            val jitter = if (frame % 2 == 0) 0.2f else -0.2f
            val refresh = navTargetArrowRibbonRefresh(baked, listOf(badge(azimuthDegrees = jitter)))
            assertEquals("第 $frame 帧不该重建", RibbonRefresh.KEEP, refresh)
            // 真的不重建 ⇒ 签名不变（模拟适配层的行为）
            if (refresh == RibbonRefresh.REBUILD) baked = navTargetArrowBake(listOf(badge(azimuthDegrees = jitter)))
        }
    }

    @Test
    fun `方位刚好达到量化步长 - 重建`() {
        val baked = navTargetArrowBake(listOf(badge(azimuthDegrees = 10f)))
        val refresh =
            navTargetArrowRibbonRefresh(
                baked,
                listOf(badge(azimuthDegrees = 10f + NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES)),
            )
        assertEquals(RibbonRefresh.REBUILD, refresh)
    }

    @Test
    fun `方位差略小于量化步长 - 不重建`() {
        val baked = navTargetArrowBake(listOf(badge(azimuthDegrees = 10f)))
        val refresh =
            navTargetArrowRibbonRefresh(
                baked,
                listOf(badge(azimuthDegrees = 10f + NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES * 0.99f)),
            )
        assertEquals(RibbonRefresh.KEEP, refresh)
    }

    @Test
    fun `方位跨 ±180 接缝 - 按最短差值判_不重建`() {
        val baked = navTargetArrowBake(listOf(badge(azimuthDegrees = -179.8f)))
        // 从 −179.8 到 +179.8 只挪了 0.4°（接缝两侧是同一个点），不该重建
        assertEquals(
            RibbonRefresh.KEEP,
            navTargetArrowRibbonRefresh(baked, listOf(badge(azimuthDegrees = 179.8f))),
        )
    }

    @Test
    fun `最短差值归一化到 -180 到 180`() {
        // 接缝两侧是同一个方位：量值必须是 0.4°（而不是 359.6°）。朝哪边转本身是歧义的，
        // 判据只用绝对值，所以这里也只断言量值。
        assertEquals(0.4f, kotlin.math.abs(navTargetAzimuthDeltaDegrees(-179.8f, 179.8f)), 1e-4f)
        assertEquals(0.4f, kotlin.math.abs(navTargetAzimuthDeltaDegrees(179.8f, -179.8f)), 1e-4f)
        assertEquals(10f, navTargetAzimuthDeltaDegrees(0f, 10f), 1e-4f)
        assertEquals(170f, navTargetAzimuthDeltaDegrees(0f, 170f), 1e-4f)
        assertEquals(-170f, navTargetAzimuthDeltaDegrees(0f, -170f), 1e-4f)
        // 180 与 −180 是同一个方位：差值为 0，而不是 360
        assertEquals(0f, navTargetAzimuthDeltaDegrees(180f, -180f), 1e-4f)
        // 非有限值不给 NaN（NaN 会让所有比较为 false，等于静默永不重建）
        assertEquals(0f, navTargetAzimuthDeltaDegrees(Float.NaN, 10f), 0f)
    }

    @Test
    fun `非法量化步长退回默认值而不是每帧重建`() {
        val baked = navTargetArrowBake(listOf(badge(azimuthDegrees = 0f)))
        listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY).forEach { badQuantum ->
            val refresh = navTargetArrowRibbonRefresh(baked, listOf(badge(azimuthDegrees = 0.1f)), badQuantum)
            assertEquals("步长=$badQuantum 时不该重建", RibbonRefresh.KEEP, refresh)
        }
    }

    // ---- 光点 ----

    @Test
    fun `没有光点目标 - 只隐藏_绝不重建`() {
        assertEquals(RibbonRefresh.KEEP, navTargetDotRibbonRefresh(emptyList(), emptyList()))
        assertEquals(RibbonRefresh.HIDE, navTargetDotRibbonRefresh(listOf("t|1"), emptyList()))
    }

    @Test
    fun `光点距离档变了 - 重建`() {
        val marker = NavTargetMarker(
            id = "t",
            name = "t",
            directionSky = com.spacetraveler.math.Vec3.FORWARD,
            distanceLightYears = 5.0,
        )
        val level = navTargetDotLevel(marker.distanceLightYears)
        assertEquals(
            RibbonRefresh.REBUILD,
            navTargetDotRibbonRefresh(listOf("other|$level|PERMANENT"), listOf(marker)),
        )
        // 相同签名不该重建（转向时靠实体旋转跟随星空）
        assertEquals(
            RibbonRefresh.KEEP,
            navTargetDotRibbonRefresh(navTargetDotBake(listOf(marker)), listOf(marker)),
        )
    }

    @Test
    fun `光点角色变了 - 重建（换色要重烘顶点色）`() {
        val temporary = NavTargetMarker(
            id = "t",
            name = "t",
            directionSky = com.spacetraveler.math.Vec3.FORWARD,
            distanceLightYears = 5.0,
            role = NavTargetRole.TEMPORARY,
        )
        // 只有角色不同、id / 距离档相同：不重建就看不到从绿换成黄橙
        assertEquals(
            RibbonRefresh.REBUILD,
            navTargetDotRibbonRefresh(navTargetDotBake(listOf(temporary)), listOf(temporary.copy(role = NavTargetRole.PERMANENT))),
        )
    }

    // ---- 通用签名判据 ----

    @Test
    fun `通用签名判据_空集只隐藏_同签名不动`() {
        assertEquals(RibbonRefresh.KEEP, ribbonSignatureRefresh(emptyList(), emptyList()))
        assertEquals(RibbonRefresh.HIDE, ribbonSignatureRefresh(listOf("a"), emptyList()))
        assertEquals(RibbonRefresh.KEEP, ribbonSignatureRefresh(listOf("a", "b"), listOf("a", "b")))
        assertEquals(RibbonRefresh.REBUILD, ribbonSignatureRefresh(listOf("a"), listOf("b")))
    }

    /**
     * 最要紧的一条不变式：**空集永远不产生一次网格替换**。
     *
     * 平台会把"零顶点"的模型判成 `INVALID_CONTENT`，而失败不会改变签名 ⇒ 每帧重试。
     * 这里把"空集"这条输入穷举一遍（箭头 / 光点 / 通用三套判据），断言结果永远不是 REBUILD。
     */
    @Test
    fun `不变式_空集永远不会要求重建网格`() {
        val nonEmptyBake = navTargetArrowBake(listOf(badge(), badge(id = "b", level = 6)))
        assertNotEquals(RibbonRefresh.REBUILD, navTargetArrowRibbonRefresh(emptyList(), emptyList()))
        assertNotEquals(RibbonRefresh.REBUILD, navTargetArrowRibbonRefresh(nonEmptyBake, emptyList()))
        assertNotEquals(RibbonRefresh.REBUILD, navTargetDotRibbonRefresh(emptyList(), emptyList()))
        assertNotEquals(RibbonRefresh.REBUILD, navTargetDotRibbonRefresh(listOf("a|1|PERMANENT"), emptyList()))
        assertNotEquals(RibbonRefresh.REBUILD, ribbonSignatureRefresh(emptyList(), emptyList()))
        assertNotEquals(RibbonRefresh.REBUILD, ribbonSignatureRefresh(listOf("a"), emptyList()))
    }

    @Test
    fun `转向时重建次数只与转角成正比_不与帧数成正比`() {
        // 90° 的转向按 0.1°/帧推进。判据是"与已烘进网格的方位差 ≥ 0.75°"，
        // 于是每 8 帧才换一次网格（0.8°），共约 112 次；旧写法（量化档位比较）
        // 在边界附近会退化成"每帧一次"（900 次），这一条把两种极端分开。
        var baked = navTargetArrowBake(listOf(badge(azimuthDegrees = 0f)))
        var rebuilds = 0
        var azimuth = 0f
        repeat(900) {
            azimuth += 0.1f
            val badges = listOf(badge(azimuthDegrees = azimuth))
            if (navTargetArrowRibbonRefresh(baked, badges) == RibbonRefresh.REBUILD) {
                rebuilds++
                baked = navTargetArrowBake(badges)
            }
        }
        assertTrue("重建 $rebuilds 次，应约为 90° / 0.75° ≈ 120 次，且远小于 900 帧", rebuilds in 100..130)
    }

    @Test
    fun `空集生成的细带确实是空的（说明为什么必须拦住）`() {
        // 判据的另一半：navTargetArrowRibbons / navTargetDotRibbons 在空输入下返回空表，
        // coloredRibbonMeshModel 于是给出 0 个顶点的模型 —— 那正是平台拒收的东西。
        assertTrue(navTargetArrowRibbons(emptyList()).isEmpty())
        assertTrue(navTargetDotRibbons(emptyList()).isEmpty())
    }
}
