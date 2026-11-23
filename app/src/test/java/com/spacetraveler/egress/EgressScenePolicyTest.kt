package com.spacetraveler.egress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [EgressScenePolicy]：**舱内永不画飞船、出舱后才见飞船**。
 *
 * 这组断言就是负责人 2026-11-24 反复强调的那条概念的可执行版本：
 * 房间驾驶舱是飞船内的"异空间舱室"，两者在体积 / 位置上解耦，
 * 所以渲染内容也必须严格互斥。
 */
class EgressScenePolicyTest {

    @Test
    fun `舱内任何阶段都不画飞船与光柱`() {
        for (phase in EgressPhase.entries) {
            val content = EgressScenePolicy.contentFor(
                scene = EgressScene.CABIN,
                phase = phase,
                docked = true,
            )
            assertFalse("舱内 ${phase} 画出了飞船外壳", content.shipHull)
            assertEquals("舱内 ${phase} 点亮了光柱", 0, content.lightPillarCount)
            assertFalse("舱内 ${phase} 画出了地表地形", content.surfaceTerrain)
            assertFalse("舱内 ${phase} 画出了虚拟形象", content.avatar)
        }
    }

    @Test
    fun `舱内只在已降落且未出舱时显示传送门`() {
        assertTrue(
            EgressScenePolicy.contentFor(EgressScene.CABIN, EgressPhase.IN_CABIN, docked = true).portal,
        )
        assertFalse(
            EgressScenePolicy.contentFor(EgressScene.CABIN, EgressPhase.IN_CABIN, docked = false).portal,
        )
        assertFalse(
            EgressScenePolicy.contentFor(EgressScene.CABIN, EgressPhase.EGRESSING, docked = true).portal,
        )
    }

    @Test
    fun `地表阶段画飞船整机与一根光柱但不画房间`() {
        val content = EgressScenePolicy.contentFor(
            scene = EgressScene.SURFACE,
            phase = EgressPhase.ON_SURFACE,
            docked = true,
            playerCount = 1,
        )
        assertTrue(content.shipHull)
        assertEquals(1, content.lightPillarCount)
        assertTrue(content.surfaceTerrain)
        assertTrue(content.avatar)
        assertFalse(content.cabinRoom)
        assertFalse(content.portal)
    }

    @Test
    fun `还在出舱过渡时不提前画飞船`() {
        // 遮罩期间 Stage 可能已经在加载，但阶段还没落定：此时画飞船会露出半成品。
        val content = EgressScenePolicy.contentFor(
            scene = EgressScene.SURFACE,
            phase = EgressPhase.EGRESSING,
            docked = true,
        )
        assertFalse(content.shipHull)
        assertEquals(0, content.lightPillarCount)
        assertFalse(content.surfaceTerrain)
        assertFalse(content.avatar)
    }

    @Test
    fun `单机只点亮中间那一根光柱`() {
        assertEquals(listOf(HatchAnchors.DEFAULT_SLOT), EgressScenePolicy.litPillarSlots(1))
        assertEquals(listOf(HatchAnchors.DEFAULT_SLOT), EgressScenePolicy.litPillarSlots(0))
        assertEquals(1, EgressScenePolicy.litPillarCount(1))
    }

    @Test
    fun `联机按人数点亮对应槽位且最多三根`() {
        assertEquals(listOf(0, 1), EgressScenePolicy.litPillarSlots(2))
        assertEquals(listOf(0, 1, 2), EgressScenePolicy.litPillarSlots(3))
        assertEquals(3, EgressScenePolicy.litPillarCount(9))
        assertEquals(listOf(0, 1, 2), EgressScenePolicy.litPillarSlots(9))
    }

    @Test
    fun `越界槽位回退到中间口`() {
        assertEquals(HatchAnchors.middle, HatchAnchors.forSlot(99))
        assertEquals(HatchAnchors.middle, HatchAnchors.forSlot(-1))
        assertEquals(HatchAnchors.left, HatchAnchors.forSlot(0))
        assertEquals(HatchAnchors.right, HatchAnchors.forSlot(2))
    }

    @Test
    fun `回舱过渡期仍留在地表内容里直到 Stage 关闭`() {
        // BOARDING 是先关地表 Stage 再开舱内：阶段落定前飞船还在，不能提前抹掉。
        val content = EgressScenePolicy.contentFor(
            scene = EgressScene.SURFACE,
            phase = EgressPhase.BOARDING,
            docked = true,
        )
        assertTrue(content.shipHull)
        assertFalse(content.cabinRoom)
    }
}
