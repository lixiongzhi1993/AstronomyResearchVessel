package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「前墙 = 船头墙，取不到才退回最近的墙」的纯函数契约（零 SDK）。
 *
 * 背景（2026-12-05）：选墙口径曾经分叉 —— 注册表为空用 `noseWall`、非空用 `bestWall`，
 * 恢复出舷窗后的重扫把前墙换成 0.66 m 外的床头板。现在只有一个出口
 * [chooseFrontWall]，这个测试钉住两条判据：
 * 1. 有 ≥ 1.8 m 高的船头墙时，**必须**用它（不是"最近的墙"）；
 * 2. 没有够高的墙时，退回 `bestWall` 找到的可承载墙（兜底是真的会触发，不是死代码）。
 *
 * 模拟器房间与演示房间都有 ≥ 1.8 m 的墙，所以兜底分支**无法在模拟器上构造**；
 * 这条测试是它唯一的验收手段，交接文档里必须按"JVM 已验证"记档。
 */
class FrontWallChoiceTest {

    private val windowWidth = 1.2f
    private val windowHeight = 0.8f
    private val sillHeight = 0.95f

    /** 一面朝房间内、底面落在地面（y=0）的竖直墙。 */
    private fun wall(
        centerX: Float,
        centerZ: Float,
        normal: Vec3,
        halfWidth: Float,
        halfHeight: Float,
    ): WallPlane =
        WallPlane(
            center = Vec3(centerX, halfHeight, centerZ),
            normal = normal,
            halfWidth = halfWidth,
            halfHeight = halfHeight,
            semantics = "WALL(test)",
        )

    private fun scan(vararg walls: WallPlane): RoomScan =
        RoomScan(source = "test://front-wall", walls = walls.toList())

    @Test
    fun `有船头墙时选它 而不是更近的矮墙`() {
        val bigFront = wall(0f, -4f, Vec3(0f, 0f, 1f), halfWidth = 3.0f, halfHeight = 1.6f)
        val nearLeft = wall(-1.0f, -0.5f, Vec3(1f, 0f, 0f), halfWidth = 1.0f, halfHeight = 1.0f)
        val chosen = scan(bigFront, nearLeft).chooseFrontWall(windowWidth, windowHeight, sillHeight)

        assertEquals("面积更大的船头墙必须赢，不能被'最近'带偏", bigFront, chosen)
    }

    @Test
    fun `没有够高的墙时退回 bestWall 的可承载墙`() {
        // 1.76 m 高：canHost 通过（≥ 窗台 0.95 + 窗高 0.8 = 1.75），但低于 noseWall 的 1.8 m 下限。
        val lowWall = wall(0f, -2f, Vec3(0f, 0f, 1f), halfWidth = 1.5f, halfHeight = 0.88f)
        val roomScan = scan(lowWall)

        assertNull("前提：这面墙确实不被当成船头墙", roomScan.noseWall())
        assertEquals("兜底必须真的选到它（否则前墙永远 null）", lowWall, roomScan.chooseFrontWall(windowWidth, windowHeight, sillHeight))
    }

    @Test
    fun `没有任何可承载的墙时返回 null`() {
        // 0.6 m 高：窗台 0.95 m 都够不到，canHost 与 noseWall 全部拒绝
        val tooLow = wall(0f, -1f, Vec3(0f, 0f, 1f), halfWidth = 1.0f, halfHeight = 0.3f)
        assertNull(scan(tooLow).chooseFrontWall(windowWidth, windowHeight, sillHeight))
    }

    @Test
    fun `完全没有墙时返回 null`() {
        assertNull(scan().chooseFrontWall(windowWidth, windowHeight, sillHeight))
    }
}
