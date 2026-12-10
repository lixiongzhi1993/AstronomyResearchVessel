package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * `RoomScan.transformedPoints` 的回归锁：房间几何从 Stage 换到内容空间。
 *
 * ## 为什么要锁一个"只是加了个向量"的函数
 *
 * 这是本项目**唯一**把房间几何搬进 content 域的入口（`supplyRoom` 调用它一次）。
 * 它错了不会抛异常 —— 只会让窗离墙 26 cm、挖孔挖在窗旁边、座舱悬空半个房间向量，
 * 而这些都是"画面看起来还行"的形态，靠人眼很难判断哪一条错了。
 * 所以把**能断言的**部分全部钉住：
 *
 * 1. 点换、方向换、派生轴自动跟随；
 * 2. `patches` / `source` / 尺寸这些**与坐标系无关**的字段一个都不许动；
 * 3. 反向换一次能**逐位收回**（说明换算可逆、没有夹取/归一化带来的漂移）。
 *
 * 档位：JVM 已验证（纯函数，不碰 SDK）。
 */
class RoomScanTransformTest {

    /** 一面竖直墙 + 一块地板的最小房间，数值取好读的整数。 */
    private fun sampleScan(): RoomScan =
        RoomScan(
            source = "test",
            walls =
                listOf(
                    WallPlane(
                        center = Vec3(0f, 1.5f, -2f),
                        normal = Vec3(0f, 0f, 1f),
                        halfWidth = 2f,
                        halfHeight = 1.5f,
                        semantics = "WALL",
                        patches = listOf(WallPatch(minU = -1f, maxU = 1f, minV = -1f, maxV = 1f)),
                    ),
                ),
            horizontalSurfaces =
                listOf(
                    HorizontalSurface(
                        kind = HorizontalKind.FLOOR,
                        center = Vec3(0f, 0f, -2f),
                        halfWidth = 2f,
                        halfHeight = 1.5f,
                        semantics = "FLOOR(mesh)",
                    ),
                ),
        )

    /** 只平移的换算（模拟实测 `d = (0, 0, −0.256)` 这一形态）。 */
    private val translate: (Vec3) -> Vec3 = { point -> Vec3(point.x, point.y, point.z - 0.256f) }

    /** 只旋转的换算替身：绕 Y 转 90°，用来验证"方向和点走不同的换算"。 */
    private val rotateQuarterY: (Vec3) -> Vec3 = { direction -> Vec3(direction.z, direction.y, -direction.x) }

    @Test
    fun `平移会作用到墙心与水平面心，尺寸与语义不动`() {
        val scan = sampleScan()
        val moved = scan.transformedPoints(mapPoint = translate, mapDirection = { it })

        val wall = moved.walls.single()
        assertEquals(0f, wall.center.x, 1e-6f)
        assertEquals(1.5f, wall.center.y, 1e-6f)
        assertEquals(-2.256f, wall.center.z, 1e-6f)
        // 尺寸 / 语义 / 补丁与坐标系无关，必须原样
        assertEquals(2f, wall.halfWidth, 0f)
        assertEquals(1.5f, wall.halfHeight, 0f)
        assertEquals("WALL", wall.semantics)
        assertEquals(scan.walls.single().patches, wall.patches)

        val floor = moved.horizontalSurfaces.single()
        assertEquals(-2.256f, floor.center.z, 1e-6f)
        assertEquals(HorizontalKind.FLOOR, floor.kind)
        assertEquals(2f, floor.halfWidth, 0f)
    }

    @Test
    fun `方向换算独立于点换算，法线被归一化`() {
        val scan = sampleScan()
        // 把法线放大 5 倍：`transformedPoints` 必须重新归一化，否则下游点积 / 距离全错
        val moved =
            scan.transformedPoints(
                mapPoint = { it },
                mapDirection = { direction -> Vec3(direction.x, direction.y, direction.z).let { Vec3(it.z * 5f, it.y, -it.x * 5f) } },
            )
        val normal = moved.walls.single().normal
        // 原法线 (0,0,1) 绕 Y 转 90° → (1,0,0)
        assertEquals(1f, normal.x, 1e-6f)
        assertEquals(0f, normal.y, 1e-6f)
        assertEquals(0f, normal.z, 1e-6f)
        assertEquals(1f, normal.length(), 1e-6f)
    }

    @Test
    fun `墙上沿 Y 轴的正交基跟着法线一起转`() {
        val scan = sampleScan()
        val moved = scan.transformedPoints(mapPoint = { it }, mapDirection = rotateQuarterY)
        val wall = moved.walls.single()
        // right = UP × normal；surfaceUp = normal × right，两者都必须与转后的法线正交
        assertEquals(0f, Vec3.dot(wall.right, wall.normal), 1e-5f)
        assertEquals(0f, Vec3.dot(wall.surfaceUp, wall.normal), 1e-5f)
        assertEquals(0f, Vec3.dot(wall.right, wall.surfaceUp), 1e-5f)
        assertEquals(1f, wall.right.length(), 1e-5f)
        assertEquals(1f, wall.surfaceUp.length(), 1e-5f)
    }

    @Test
    fun `换算可逆：正反各一次逐位收回`() {
        val scan = sampleScan()
        val forward = translate
        val backward: (Vec3) -> Vec3 = { point -> Vec3(point.x, point.y, point.z + 0.256f) }
        val roundTrip =
            scan.transformedPoints(forward, { it })
                .transformedPoints(backward, { it })
        assertEquals(scan.walls.single().center.z, roundTrip.walls.single().center.z, 1e-6f)
        assertEquals(scan.horizontalSurfaces.single().center.z, roundTrip.horizontalSurfaces.single().center.z, 1e-6f)
    }

    @Test
    fun `恒等换算只复制外壳，内容逐位相同`() {
        val scan = sampleScan()
        val same = scan.transformedPoints({ it }, { it })
        assertEquals(scan.walls, same.walls)
        assertEquals(scan.horizontalSurfaces, same.horizontalSurfaces)
        assertSame(scan.source, same.source)
    }
}
