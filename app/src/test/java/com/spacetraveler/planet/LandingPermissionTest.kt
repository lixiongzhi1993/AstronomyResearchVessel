package com.spacetraveler.planet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 登陆许可（`LandingPermission`）的**产品口径锁**。
 *
 * 这个开关决定"哪一类天体能落、能进近域"：改错一个 `Set` 元素，主分支就会重新
 * 放开未验收的天体（气巨 / 恒星 / 黑洞），而这种回归在模拟器上要飞十几分钟才看得出来。
 * 所以把口径写成断言：**主分支必须只有类地行星**。
 *
 * 刻意不测 `describe()` 的逐字文本（措辞会变），只测它同时包含开放与关闭两侧。
 */
class LandingPermissionTest {

    @Test
    fun `主分支只开放类地行星`() {
        assertEquals(setOf(LandingBodyClass.TERRESTRIAL), LandingPermission.enabled)
        assertTrue(LandingPermission.allows(LandingBodyClass.TERRESTRIAL))
    }

    @Test
    fun `气巨 冰巨 恒星 黑洞 在未开放时一律拒绝`() {
        val closed =
            listOf(
                LandingBodyClass.GAS_GIANT,
                LandingBodyClass.ICE_GIANT,
                LandingBodyClass.STAR,
                LandingBodyClass.BLACK_HOLE,
            )
        closed.forEach { bodyClass ->
            assertFalse("$bodyClass 不应在主分支开放", LandingPermission.allows(bodyClass))
        }
    }

    @Test
    fun `三种表面类别各自映射到唯一登陆类别`() {
        assertEquals(
            LandingBodyClass.TERRESTRIAL,
            LandingPermission.classOf(PlanetSurfaceKind.ROCKY),
        )
        assertEquals(
            LandingBodyClass.GAS_GIANT,
            LandingPermission.classOf(PlanetSurfaceKind.GAS_GIANT),
        )
        assertEquals(
            LandingBodyClass.ICE_GIANT,
            LandingPermission.classOf(PlanetSurfaceKind.ICE_GIANT),
        )
    }

    @Test
    fun `读数同时写明开放与关闭两侧`() {
        val text = LandingPermission.describe()
        assertTrue("读数必须写开放项：$text", text.contains(LandingBodyClass.TERRESTRIAL.label))
        assertTrue("读数必须写关闭项：$text", text.contains(LandingBodyClass.BLACK_HOLE.label))
    }
}
