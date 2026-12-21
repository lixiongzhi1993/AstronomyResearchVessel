package com.spacetraveler.musicbox.grab

import com.spacetraveler.gesture.GestureKind
import com.spacetraveler.gesture.GestureRouting
import com.spacetraveler.gesture.GestureTarget
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 点选命中的回归锁（需求 B-1 #6「玩家手指点击选中此天体」）。
 *
 * 2026-12-11 用户报「没有看到铃铛」时，产品路径上真正缺的一环就是这条：
 * 点选只走平板列表与调试指令，站在唱片机前点天体没有任何反应。
 */
class RecordPickTest {

    private val a = Vec3(0f, 1f, -2f)
    private val b = Vec3(0.12f, 1f, -2f)

    @Test
    fun 特殊天体在球心捏合也无法选中但能握拳搬移() {
        fun hit(bodyClass: String, gesture: GestureKind): String? {
            val target = GestureTarget(bodyClass, a, 0f, 0.05f, RecordPick.acceptedGestures(bodyClass))
            return GestureRouting.route(gesture, a, listOf(target), latchedTargetId = null).targetId
        }
        for (kind in listOf("NEUTRON_STAR", "BLACK_HOLE")) {
            assertNull(hit(kind, GestureKind.PINCH))
            assertEquals(kind, hit(kind, GestureKind.GRAB))
        }
        for (kind in listOf("GAS_GIANT", "STAR", "WHITE_DWARF")) {
            assertEquals(kind, hit(kind, GestureKind.PINCH))
        }
    }

    private fun centers() = mapOf("a" to a, "b" to b)

    /** 命中球内（半径 6 cm）点最近那颗。 */
    @Test
    fun 命中球内选中目标() {
        val hit = RecordPick.nearest(
            targetM = Vec3(0.02f, 1f, -2f),
            centers = centers(),
            hitRadiusOf = { 0.06f },
        )
        assertEquals("a", hit)
    }

    /** 两颗都在半径内时取更近的那颗，而不是遍历顺序里的第一颗。 */
    @Test
    fun 两颗都在半径内取最近() {
        val hit = RecordPick.nearest(
            targetM = Vec3(0.09f, 1f, -2f),
            centers = centers(),
            hitRadiusOf = { 0.10f },
        )
        assertEquals("b", hit)
    }

    /** 当前焦点那颗不会被点选（它已经是 20 cm 的放大态）。 */
    @Test
    fun 排除当前焦点() {
        val hit = RecordPick.nearest(
            targetM = Vec3(0.02f, 1f, -2f),
            centers = centers(),
            hitRadiusOf = { 0.06f },
            excludeId = "a",
        )
        assertNull(hit)
    }

    /** 点空：既不误选，也不返回"随便一颗"。 */
    @Test
    fun 点空返回空() {
        val hit = RecordPick.nearest(
            targetM = Vec3(0f, 1.5f, -2f),
            centers = centers(),
            hitRadiusOf = { 0.06f },
        )
        assertNull(hit)
    }

    /** 边界相等算命中：球面上的点本来就够得着。 */
    @Test
    fun 半径边界相等算命中() {
        val hit = RecordPick.nearest(
            targetM = Vec3(0.06f, 1f, -2f),
            centers = mapOf("a" to a),
            hitRadiusOf = { 0.06f },
        )
        assertEquals("a", hit)
    }

    /** 命中半径 = 档位半径 + 余量，且不低于下限（设计 §9.1「≥2.5 cm 保证可点」）。 */
    @Test
    fun 命中半径按档位放宽且不低于下限() {
        // 3.5 cm 档位（地球）：1.75 + 4 = 5.75 cm
        assertEquals(0.0575f, RecordPick.hitRadiusM(0.035f, marginM = 0.04f, minimumM = 0.04f), 1e-6f)
        // 1 cm 档位（小行星）：0.5 + 4 = 4.5 cm，高于下限
        assertEquals(0.045f, RecordPick.hitRadiusM(0.01f, marginM = 0.04f, minimumM = 0.04f), 1e-6f)
        // 余量很小时由下限兜底
        assertEquals(0.04f, RecordPick.hitRadiusM(0.01f, marginM = 0.01f, minimumM = 0.04f), 1e-6f)
    }
}
