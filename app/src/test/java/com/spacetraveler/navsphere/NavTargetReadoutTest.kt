package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 准星右侧"锁定读数"的锁：**只有锁定才显示**，而且是"目标自身那一级"的名字。
 *
 * 需求原文（负责人 2026-11-19）：
 * "右侧显示目标名称（只显示简略名称，不要显示各级天文结构名）……未锁定目标时，
 * 不显示瞄准目标以及剩余距离，即仅锁定目标后显示这些信息，准星始终显示"。
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 没有标记 ⇒ `null` | 把上一帧的名字留在屏幕上 |
 * | 有标记但 `stronglyLocked = false` ⇒ `null` | 把"球上画了标记"当成"已锁定" |
 * | 距离读不出来 ⇒ `null` | 只画半块字（名字有、距离空） |
 * | 简名走 `shortNameOf` | 右侧被 34 字的虚拟全名挤爆 |
 */
class NavTargetReadoutTest {

    private val lockedMarker =
        NavTargetMarker(
            id = "chart:group/12345/g0/s0",
            name = "(虚拟)未知行星系-III-J183742+422911-A9F2K",
            directionSky = Vec3(0.3f, -0.1f, -0.9f),
            distanceLightYears = 7.25,
            stronglyLocked = true,
        )

    @Test
    fun `锁定时给出简名与距离两行`() {
        val readout =
            navTargetReadoutOf(
                markers = listOf(lockedMarker),
                distanceTextOf = { "7.25 ly" },
                shortNameOf = { "J183742+422911" },
            )
        assertEquals("J183742+422911", readout?.name)
        assertEquals("7.25 ly", readout?.distanceText)
    }

    @Test
    fun `没有标记时不产出读数`() {
        assertNull(
            navTargetReadoutOf(
                markers = emptyList(),
                distanceTextOf = { "7.25 ly" },
                shortNameOf = { it },
            ),
        )
    }

    @Test
    fun `有标记但未锁定时不产出读数`() {
        assertNull(
            "未锁定 ⇒ 右侧不显示任何字",
            navTargetReadoutOf(
                markers = listOf(lockedMarker.copy(stronglyLocked = false)),
                distanceTextOf = { "7.25 ly" },
                shortNameOf = { it },
            ),
        )
    }

    @Test
    fun `距离读不出来时不产出读数`() {
        // 只有名字没有距离的半块字比不显示更像坏掉
        assertNull(
            navTargetReadoutOf(
                markers = listOf(lockedMarker),
                distanceTextOf = { null },
                shortNameOf = { it },
            ),
        )
        assertNull(
            navTargetReadoutOf(
                markers = listOf(lockedMarker),
                distanceTextOf = { "   " },
                shortNameOf = { it },
            ),
        )
    }

    @Test
    fun `简名为空时退回原名而不是画一条空白`() {
        val readout =
            navTargetReadoutOf(
                markers = listOf(lockedMarker.copy(name = "LHS 283")),
                distanceTextOf = { "7.25 ly" },
                shortNameOf = { "" },
            )
        assertEquals("LHS 283", readout?.name)
    }

    @Test
    fun `同时有多个强锁定标记时只取第一个`() {
        val other =
            lockedMarker.copy(
                id = "other",
                name = "地球",
            )
        val readout =
            navTargetReadoutOf(
                markers = listOf(lockedMarker, other),
                distanceTextOf = { marker -> if (marker.id == "other") "1.00 AU" else "7.25 ly" },
                shortNameOf = { it },
            )
        assertEquals("同一时刻只显示一个目标", lockedMarker.name, readout?.name)
        assertEquals("距离必须取自同一个目标", "7.25 ly", readout?.distanceText)
    }

    @Test
    fun `读数可见性跟着锁定与 hud hide 一起收`() {
        val state =
            NavSphereRenderState(
                centerM = Vec3.ZERO,
                modelAttitude = FlightQuat.IDENTITY,
                skyRotation = FlightQuat.IDENTITY,
                radiusM = NavSphereSpec.DEFAULT_RADIUS_M,
                anchorVisible = true,
                linesVisible = true,
                escapeAxisUniverseDirection = null,
                escapeHalfAngleDegrees = 30f,
                escapeAligned = false,
                targetMarkers = listOf(lockedMarker),
                targetBadges = emptyList(),
                targetVisibleHalfAngleDegrees = 60f,
                targetVisiblePreviewActive = false,
                targetReadout = NavTargetReadout(name = "J183742+422911", distanceText = "7.25 ly"),
            )
        assertEquals("有读数 ⇒ 画", true, navSphereLayerVisibility(state).targetReadout)
        assertEquals(
            "hud hide ⇒ 读数一起收",
            false,
            navSphereLayerVisibility(state.copy(linesVisible = false)).targetReadout,
        )
        assertEquals(
            "没有锁定 ⇒ 读数不画",
            false,
            navSphereLayerVisibility(state.copy(targetReadout = null)).targetReadout,
        )
    }
}
