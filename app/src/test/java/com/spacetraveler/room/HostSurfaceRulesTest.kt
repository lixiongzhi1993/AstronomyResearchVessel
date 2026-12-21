package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 承载面准入判定的纯函数测试（缺口 #32，`P4-D3`）。
 *
 * 这三条规则原来都散在适配层里"能过就过"，错了的表现是"舷窗装在门上 / 床上 / 坡顶上"，
 * 而这类错误在模拟器画面上很难一眼看出（墙与坡面都是灰的）。所以把它们做成纯函数，
 * 用 JVM 单测逐条钉住：**门 / 窗不当墙、超过 45° 的坡面不当墙、桌面 / 床面不当地板或天花板**。
 *
 * 坐标系与 Stage 一致：原点在玩家脚下，Y 向上，−Z 是正前方，单位米。
 * 高度判据一律**相对最低那块地板**（模拟器实测地板在 y ≈ 0.39 m，Stage 原点不在脚下）。
 */
class HostSurfaceRulesTest {

    /** 一面竖直墙（法线水平、指向玩家），默认语义 `WALL`。 */
    private fun wall(
        normal: Vec3 = Vec3(0f, 0f, 1f),
        semantics: String = "WALL",
        center: Vec3 = Vec3(0f, 1.6f, -3f),
    ) = WallPlane(
        center = center,
        normal = normal,
        halfWidth = 3f,
        halfHeight = 1.5f,
        semantics = semantics,
    )

    /** 一块水平面（法线由 [HorizontalKind] 决定，[centerY] 是 Stage 高度，单位米）。 */
    private fun horizontal(kind: HorizontalKind, centerY: Float) =
        HorizontalSurface(
            kind = kind,
            center = Vec3(0f, centerY, -3f),
            halfWidth = 3f,
            halfHeight = 2f,
            semantics = kind.name,
        )

    // ---- 语义：门 / 窗不是墙皮 ------------------------------------------------

    @Test
    fun `door labelled wall is not a hosting surface`() {
        // 网格扫描会把门扇也当承重面收进来（STRUCTURAL_SEMANTICS 含 DOOR），必须在准入时去掉
        assertEquals(HostRejection.NOT_STRUCTURAL, wall(semantics = "DOOR").rejection())
        assertEquals(HostRejection.NOT_STRUCTURAL, wall(semantics = "DOOR(mesh)").rejection())
        assertEquals(HostRejection.NOT_STRUCTURAL, wall(semantics = "door").rejection())
    }

    @Test
    fun `existing window is not a hosting surface`() {
        assertEquals(HostRejection.NOT_STRUCTURAL, wall(semantics = "WINDOW").rejection())
        assertEquals(HostRejection.NOT_STRUCTURAL, wall(semantics = "WINDOW(mesh)").rejection())
    }

    @Test
    fun `semantics outside the wall whitelist are not hosting surfaces`() {
        // 家具（SOFA / TABLE）与其它非承重标签都不该装舷窗
        assertEquals(HostRejection.NOT_STRUCTURAL, wall(semantics = "SOFA").rejection())
        assertEquals(HostRejection.NOT_STRUCTURAL, wall(semantics = "CEILING").rejection())
    }

    @Test
    fun `unlabelled mesh walls are still admitted`() {
        // 模拟器整套房的承重面几乎都在无标签锚点里（69 个锚点只有 1 个标 WALL），
        // 收紧到"只认 WALL"会让模拟器上一扇窗都装不上
        assertNull(wall(semantics = "WALL").rejection())
        assertNull(wall(semantics = "WALL(mesh)").rejection())
        assertNull(wall(semantics = "UNKNOWN").rejection())
        assertNull(wall(semantics = "NONE").rejection())
        assertNull(wall(semantics = "").rejection())
    }

    // ---- 倾角：45° 是墙与坡面的分界 ------------------------------------------

    @Test
    fun `wall tilted past 45 degrees is treated as a slope`() {
        // 法线竖直分量 0.8 ≈ 从水平面量起 53°：斜顶 / 斜坡，不是墙
        val slope = wall(normal = Vec3(0f, 4f, 3f).normalized())
        assertEquals(HostRejection.TOO_OBLIQUE, slope.rejection())
    }

    @Test
    fun `wall just inside 45 degrees stays a wall`() {
        // 44°（|n.y| ≈ 0.695）仍在墙的一侧：斜墙也要能装窗
        val tilted = wall(normal = Vec3(0f, 0.695f, 0.719f).normalized())
        assertNull(tilted.rejection())
    }

    @Test
    fun `exactly 45 degrees falls on the slope side`() {
        // 45° 是唯一的分界，恰好落在线上时按坡面处理：判定必须稳定，不随浮点误差左右摇
        val diagonal = wall(normal = Vec3(0f, 1f, 1f).normalized())
        assertEquals(HostRejection.TOO_OBLIQUE, diagonal.rejection())
    }

    @Test
    fun `tilt test normalizes the normal first`() {
        // 调用方给的可能是未归一化法线：按模长折算，否则长法线会被误判成坡面
        assertNull(wall(normal = Vec3(0f, 0f, -10f)).rejection())
        // 模长 0.5 的斜法线折算后 |n.y| = 0.8，仍算坡面
        assertEquals(HostRejection.TOO_OBLIQUE, wall(normal = Vec3(0f, 0.4f, 0.3f)).rejection())
    }

    @Test
    fun `zero length normal is rejected instead of crashing`() {
        assertEquals(HostRejection.TOO_OBLIQUE, wall(normal = Vec3.ZERO).rejection())
    }

    // ---- 高度：相对最低地板，桌面 / 床面排除 ---------------------------------

    @Test
    fun `floor reference is the lowest floor candidate`() {
        // 模拟器实测地板 0.39 m；桌面 0.72 m 也被标成 FLOOR 时，基准必须是 0.39
        val candidates = listOf(horizontal(HorizontalKind.FLOOR, 0.72f), horizontal(HorizontalKind.FLOOR, 0.39f))
        assertEquals(0.39f, floorReferenceYOf(candidates)!!, 1e-4f)
    }

    @Test
    fun `floor reference is null when nothing was scanned as floor`() {
        assertNull(floorReferenceYOf(listOf(horizontal(HorizontalKind.CEILING, 2.7f))))
        assertNull(floorReferenceYOf(emptyList()))
    }

    @Test
    fun `desk and bed surfaces are not floors`() {
        // 地板 0.39 m（模拟器实测）；桌面高出地板 0.33 m、床面高出 0.45 m ⇒ 都不是能装舷窗的地面
        val floorReference = 0.39f
        assertEquals(
            HostRejection.ABOVE_FLOOR_BAND,
            horizontal(HorizontalKind.FLOOR, 0.72f).rejection(floorReference),
        )
        assertEquals(
            HostRejection.ABOVE_FLOOR_BAND,
            horizontal(HorizontalKind.FLOOR, 0.84f).rejection(floorReference),
        )
    }

    @Test
    fun `residential step stays on the same floor level`() {
        // 台阶 0.15–0.20 m 仍是同一层地面：带高 0.20 m 的余量就是为了它
        assertNull(horizontal(HorizontalKind.FLOOR, 0.39f).rejection(0.39f))
        assertNull(horizontal(HorizontalKind.FLOOR, 0.57f).rejection(0.39f))
    }

    @Test
    fun `low ceiling is not a ceiling`() {
        // 桌面 / 柜顶 / 书架隔板被标成 CEILING 时，离地板不到 1.8 m
        assertEquals(
            HostRejection.BELOW_HEADROOM,
            horizontal(HorizontalKind.CEILING, 1.05f).rejection(0.39f),
        )
        assertNull(horizontal(HorizontalKind.CEILING, 2.7f).rejection(0.39f))
    }

    @Test
    fun `ceiling without any floor falls back to stage origin`() {
        // 没扫到地板时基准取 0 m（玩家脚下）：宁可多认一块天花板，也不让头顶的窗整片消失
        assertNull(horizontal(HorizontalKind.CEILING, 2.7f).rejection(null))
        assertEquals(
            HostRejection.BELOW_HEADROOM,
            horizontal(HorizontalKind.CEILING, 1.0f).rejection(null),
        )
        // 没有地板基准时地板本身也无法判高低，按准入放行（不能因为缺参考就整间屋无承载面）
        assertNull(horizontal(HorizontalKind.FLOOR, 0.72f).rejection(null))
    }

    @Test
    fun `admitted horizontals keep the real floor and ceiling and drop the desk`() {
        val candidates =
            listOf(
                horizontal(HorizontalKind.FLOOR, 0.39f),
                horizontal(HorizontalKind.FLOOR, 0.72f),
                horizontal(HorizontalKind.CEILING, 2.70f),
            )

        val admitted = admittedHorizontals(candidates)

        assertEquals(2, admitted.size)
        assertTrue(admitted.any { it.kind == HorizontalKind.FLOOR && it.center.y == 0.39f })
        assertTrue(admitted.any { it.kind == HorizontalKind.CEILING })
        assertTrue(admitted.none { it.center.y == 0.72f })
    }

    @Test
    fun `scan exposes only admitted walls`() {
        val door = wall(normal = Vec3(0f, 0f, 1f), semantics = "DOOR", center = Vec3(0f, 1.6f, -3f))
        val slope = wall(normal = Vec3(0f, 0.8f, 0.6f).normalized(), center = Vec3(3f, 1.6f, 0f))
        val real = wall(normal = Vec3(-1f, 0f, 0f), semantics = "UNKNOWN", center = Vec3(3f, 1.6f, 0f))

        val scan = RoomScan(source = "test", walls = listOf(door, slope, real))

        assertEquals(3, scan.walls.size)
        assertEquals(listOf(real), scan.hostWalls())
    }

    // ---- 能不能装窗：`walls` 非空 ≠ 有能承载的墙（BUG-0313） -------------------

    @Test
    fun `only door and slope means no hostable wall`() {
        // 2026-12-08 真机 05:04 的原始输入：网格只扫到一面 1.53×2.50 m 的 DOOR。
        // 旧判据看 `walls.isNotEmpty()` ⇒ 不降级到平面检测 ⇒ 相位定死 NO_WALL
        // ⇒ 组合根不建飞行会话 ⇒ HUD / 手部 / 平板抓握全部停摆。
        val door = wall(semantics = "DOOR(mesh)", center = Vec3(2.8f, 1.27f, -1.64f))
        val scan = RoomScan(source = "sense://mesh-tracking", walls = listOf(door))

        assertTrue(scan.walls.isNotEmpty())
        assertEquals(emptyList<WallPlane>(), scan.hostWalls())
        assertTrue(!scan.hasHostableWall())
    }

    @Test
    fun `one unlabelled wall is enough to host`() {
        // 模拟器与真机的大部分承重面都是无标签锚点：只要有它就不该再去问平面检测
        val scan = RoomScan(source = "sense://mesh-tracking", walls = listOf(wall(semantics = "UNKNOWN")))

        assertTrue(scan.hasHostableWall())
    }

    @Test
    fun `empty scan has nothing to host`() {
        val scan = RoomScan(source = "none://no-wall", walls = emptyList())

        assertTrue(!scan.hasHostableWall())
    }

    @Test
    fun `scan does not offer a desk as its floor`() {
        // 地板 0.39 m 与桌面 0.72 m 都被标成 FLOOR：按高度取真正那块地板
        val scan =
            RoomScan(
                source = "test",
                walls = emptyList(),
                horizontalSurfaces =
                    listOf(
                        horizontal(HorizontalKind.FLOOR, 0.72f),
                        horizontal(HorizontalKind.FLOOR, 0.39f),
                    ),
            )

        assertEquals(0.39f, scan.admittedHorizontal(HorizontalKind.FLOOR)?.center?.y ?: -1f, 1e-4f)
    }

    @Test
    fun `single floor candidate becomes its own reference and is admitted`() {
        // 已知边界：只有一块 FLOOR 候选时它就是基准，任何高度都判不出来 —— 一律准入。
        // 取舍是"错认一块桌面"比"整间屋无承载面、一扇窗都装不上"更容易被玩家发现并重扫。
        val scan =
            RoomScan(
                source = "test",
                walls = emptyList(),
                horizontalSurfaces = listOf(horizontal(HorizontalKind.FLOOR, 0.72f)),
            )

        assertNotNull(scan.admittedHorizontal(HorizontalKind.FLOOR))
    }

    // ---- 方位：45° 是左右与前后之间的分界 ------------------------------------

    @Test
    fun `facing is classified by the dominant horizontal axis`() {
        assertEquals(WallFacing.LEFT, wallFacingOf(Vec3(1f, 0f, 0f)))
        assertEquals(WallFacing.RIGHT, wallFacingOf(Vec3(-1f, 0f, 0f)))
        assertEquals(WallFacing.FRONT, wallFacingOf(Vec3(0f, 0f, 1f)))
        assertEquals(WallFacing.BACK, wallFacingOf(Vec3(0f, 0f, -1f)))
    }

    @Test
    fun `exactly 45 degree diagonal wall is stable`() {
        // 分量相等时归前后：只要稳定可复现，斜角墙落在哪一档都不影响可用性
        assertEquals(WallFacing.FRONT, wallFacingOf(Vec3(1f, 0f, 1f)))
        assertEquals(WallFacing.BACK, wallFacingOf(Vec3(-1f, 0f, -1f)))
        // 稍微偏一点就归左右
        assertEquals(WallFacing.LEFT, wallFacingOf(Vec3(1.01f, 0f, 1f)))
    }

    @Test
    fun `facing alignment is one for an axis aligned wall and 0_707 at 45 degrees`() {
        assertEquals(1f, wallFacingAlignment(Vec3(0f, 0f, -1f)), 1e-4f)
        assertEquals(0.7071f, wallFacingAlignment(Vec3(1f, 0f, 1f)), 1e-4f)
        // 法线完全竖直（没有水平分量）时给 0，不返回 NaN
        assertEquals(0f, wallFacingAlignment(Vec3.UP), 1e-4f)
    }

    @Test
    fun `rejection descriptions name the reason in plain words`() {
        // 文案只在 describe 里出：日志与调试回执必须说清"为什么这面不能装"
        assertTrue(HostRejection.NOT_STRUCTURAL.describe().contains("门"))
        assertTrue(HostRejection.TOO_OBLIQUE.describe().contains("45"))
        assertTrue(HostRejection.ABOVE_FLOOR_BAND.describe().contains("0.2"))
        assertTrue(HostRejection.BELOW_HEADROOM.describe().contains("1.8"))
    }
}
