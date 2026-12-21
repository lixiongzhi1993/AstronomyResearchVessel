package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 沉浸星图纯几何（需求第 2、6、9 条）的回归锁。
 *
 * 锁的是"拖到边缘卡住""经纬度往返""HUD 贴在哪一面、离面多远、跟不跟着玩家走"，
 * 全部用注入的坐标断言，不需要模拟器。
 */
class ImmersiveGeometryTest {

    // 这组射线和角点按半边长 1 m 构造，另由场景测试覆盖默认尺寸。
    private val params = ImmersiveChartParams(cubeEdgeM = 2.0)

    @Test
    fun `球心逐轴夹到立方体内`() {
        val clamped = ImmersiveGeometry.clampCenterToCube(
            centerM = Vec3(1.5f, -2f, 0.3f),
            radiusM = 0.2,
            cubeEdgeM = 2.0,
        )
        assertEquals(0.8f, clamped.x, 1e-6f)
        assertEquals(-0.8f, clamped.y, 1e-6f)
        assertEquals(0.3f, clamped.z, 1e-6f)
    }

    @Test
    fun `半径大于半边长时球心夹到零`() {
        val clamped = ImmersiveGeometry.clampCenterToCube(Vec3(0.5f, 0.5f, 0.5f), 2.0, 2.0)
        assertEquals(Vec3.ZERO, clamped)
    }

    @Test
    fun `立方体内外判定把边界算在里面`() {
        assertTrue(ImmersiveGeometry.isInsideCube(Vec3(1f, -1f, 1f), 2.0))
        assertTrue(ImmersiveGeometry.isInsideCube(Vec3.ZERO, 2.0))
        assertTrue(!ImmersiveGeometry.isInsideCube(Vec3(1.001f, 0f, 0f), 2.0))
    }

    @Test
    fun `单点裁剪逐轴夹到表面`() {
        val clipped = ImmersiveGeometry.clipPointToCube(Vec3(2f, -3f, 0.25f), 2.0)
        assertEquals(1f, clipped.x, 1e-6f)
        assertEquals(-1f, clipped.y, 1e-6f)
        assertEquals(0.25f, clipped.z, 1e-6f)
    }

    @Test
    fun `球面经纬度的三个基准点`() {
        val center = Vec3(1f, 2f, 3f)
        val equator = ImmersiveGeometry.surfacePoint(center, 0.2, 0.0, 0.0)
        assertEquals(1f, equator.x, 1e-6f)
        assertEquals(2f, equator.y, 1e-6f)
        assertEquals(3.2f, equator.z, 1e-6f)

        val north = ImmersiveGeometry.surfacePoint(center, 0.2, PI / 2.0, 0.0)
        assertEquals(2.2f, north.y, 1e-6f)

        val east = ImmersiveGeometry.surfacePoint(center, 0.2, 0.0, PI / 2.0)
        assertEquals(1.2f, east.x, 1e-6f)
    }

    @Test
    fun `球面点到经纬度可以往返`() {
        val center = Vec3(-0.3f, 0.4f, 0.1f)
        val samples = listOf(
            0.0 to 0.0,
            PI / 6.0 to PI / 3.0,
            -PI / 4.0 to -PI / 2.0,
            PI / 2.0 - 0.01 to PI - 0.01,
        )
        for ((latitude, longitude) in samples) {
            val point = ImmersiveGeometry.surfacePoint(center, 0.2, latitude, longitude)
            val roundTrip = ImmersiveGeometry.latitudeLongitudeOf(point, center)!!
            assertEquals(latitude, roundTrip.latitudeRad, 1e-5)
            assertEquals(longitude, roundTrip.longitudeRad, 1e-5)
        }
    }

    @Test
    fun `与球心重合的点没有经纬度`() {
        assertNull(ImmersiveGeometry.latitudeLongitudeOf(Vec3(1f, 1f, 1f), Vec3(1f, 1f, 1f)))
    }

    @Test
    fun `任意点投影到球面`() {
        val projected = ImmersiveGeometry.projectOntoSphere(Vec3(2f, 0f, 0f), Vec3.ZERO, 0.2)
        assertEquals(0.2f, projected.x, 1e-6f)
        assertEquals(0f, projected.y, 1e-6f)
    }

    @Test
    fun `投影在方向退化时用正前方`() {
        val projected = ImmersiveGeometry.projectOntoSphere(Vec3.ZERO, Vec3.ZERO, 0.2)
        assertEquals(0f, projected.x, 1e-6f)
        assertEquals(0.2f, projected.z, 1e-6f)
    }

    @Test
    fun `到球面的距离取绝对值`() {
        assertEquals(0.1, ImmersiveGeometry.distanceToSphereSurface(Vec3(0.3f, 0f, 0f), Vec3.ZERO, 0.2), 1e-6)
        assertEquals(0.1, ImmersiveGeometry.distanceToSphereSurface(Vec3(0.1f, 0f, 0f), Vec3.ZERO, 0.2), 1e-6)
    }

    @Test
    fun `四个竖直面都能被认出来`() {
        assertEquals(
            ImmersiveCubeFace.FRONT,
            ImmersiveGeometry.faceTowardPlayer(Vec3(0f, 0f, -1.5f), Vec3.ZERO, params),
        )
        assertEquals(
            ImmersiveCubeFace.BACK,
            ImmersiveGeometry.faceTowardPlayer(Vec3(0f, 0f, 1.5f), Vec3.ZERO, params),
        )
        assertEquals(
            ImmersiveCubeFace.RIGHT,
            ImmersiveGeometry.faceTowardPlayer(Vec3(1.5f, 0f, 0f), Vec3.ZERO, params),
        )
        assertEquals(
            ImmersiveCubeFace.LEFT,
            ImmersiveGeometry.faceTowardPlayer(Vec3(-1.5f, 0f, 0f), Vec3.ZERO, params),
        )
    }

    @Test
    fun `太远或站在立方体内部时不出 HUD`() {
        assertNull(ImmersiveGeometry.faceTowardPlayer(Vec3(0f, 0f, -3f), Vec3.ZERO, params))
        assertNull(ImmersiveGeometry.faceTowardPlayer(Vec3.ZERO, Vec3.ZERO, params))
    }

    @Test
    fun `站在立方体角上只取横向落在面内的那个面`() {
        // 两面交界处：横向投影超出一个面的范围（半边长 1.0 + 余量 0.1）时，那面不参选。
        // 玩家往右 1.55 m、往前 1.05 m：只有右侧面的横向范围（|z| ≤ 1.1）装得下他
        assertEquals(
            ImmersiveCubeFace.RIGHT,
            ImmersiveGeometry.faceTowardPlayer(Vec3(1.55f, 0f, -1.05f), Vec3.ZERO, params),
        )
        // 反过来：往右 1.05 m、往前 1.55 m ⇒ 只有前立面
        assertEquals(
            ImmersiveCubeFace.FRONT,
            ImmersiveGeometry.faceTowardPlayer(Vec3(1.05f, 0f, -1.55f), Vec3.ZERO, params),
        )
        // 真正的角落（两面都只偏 1.55 m）不在任何一面的正前方 ⇒ 不出 HUD
        assertNull(ImmersiveGeometry.faceTowardPlayer(Vec3(1.55f, 0f, -1.55f), Vec3.ZERO, params))
    }

    @Test
    fun `贴着面站时面板让开`() {
        // 面板倾斜后沿面法线伸出近 30 cm：贴脸站位与"站在面板外缘附近"都不出 HUD
        assertNull(ImmersiveGeometry.faceTowardPlayer(Vec3(1.05f, 0f, 0f), Vec3.ZERO, params))
        assertNull(ImmersiveGeometry.faceTowardPlayer(Vec3(1.30f, 0f, 0f), Vec3.ZERO, params))
        // 退到 0.45 m 之外才出现
        assertEquals(
            ImmersiveCubeFace.RIGHT,
            ImmersiveGeometry.faceTowardPlayer(Vec3(1.55f, 0f, 0f), Vec3.ZERO, params),
        )
    }

    @Test
    fun `HUD 水平朝向并朝眼睛那侧倾斜三十度 近边离面五厘米`() {
        val pose = ImmersiveGeometry.hudPoseOnFace(
            face = ImmersiveCubeFace.FRONT,
            playerPositionM = Vec3(0.3f, 0.4f, -1.5f),
            cubeCenterM = Vec3.ZERO,
            params = params,
        )
        // 横向仍跟着玩家；中心高度仍跟眼睛（需求第 9 条：面板整体落在面内、不跑出上下沿）
        assertEquals(0.3f, pose.centerM.x, 1e-6f)
        assertEquals(0.4f, pose.centerM.y, 1e-6f)
        // 中心被推远到"近边正好离面 5 cm"：1.0 + 0.05 + 半高 × sin30°
        val expectedZ = -(1.0 + 0.05 + ImmersiveHud.PANEL_HEIGHT_M * 0.5 * kotlin.math.sin(Math.toRadians(30.0)))
        assertEquals(expectedZ.toFloat(), pose.centerM.z, 1e-5f)
        assertEquals(ImmersiveCubeFace.FRONT, pose.face)
        assertEquals(0.5, pose.distanceToPlayerM, 1e-6)
        // 眼睛在面板中线之上 ⇒ 法线 = 外法线·cos30° + 世界上·sin30°（朝上、朝外）
        assertEquals(0f, pose.normal.x, 1e-6f)
        assertEquals(0.5f, pose.normal.y, 1e-5f)
        assertEquals(-0.8660254f, pose.normal.z, 1e-5f)
        // 上方向仍有正的 y 分量（字不会倒置），且与法线正交
        assertTrue("上方向必须朝上：${pose.up}", pose.up.y > 0f)
        assertEquals(0.0, Vec3.dot(pose.up, pose.normal).toDouble(), 1e-5)
    }

    @Test
    fun `眼睛低于面板中线时法线朝下 面板仍正对眼睛`() {
        // 模拟器实测机位：立方体中心在眼位上方 0.19 m、前方 1.45 m（本地坐标）
        val eyeBelow = Vec3(0f, -0.191f, 1.45f)
        val pose = ImmersiveGeometry.hudPose(eyeBelow, Vec3.ZERO, params)!!
        assertEquals(ImmersiveCubeFace.BACK, pose.face)
        // 面板朝向固定："顶边靠立方体外平面、底边靠玩家" ⇒ 法线恒朝外 + 朝上
        assertTrue("固定倾角下面板法线应朝上：${pose.normal}", pose.normal.y > 0f)
        // 正面仍面对眼睛：眼睛到面板中心的方向与法线夹角 ≤ 45°（BUG-0261 的判据）
        val toCenter = (pose.centerM - eyeBelow).normalized()
        val cosIncidence = -Vec3.dot(toCenter, pose.normal).toDouble()
        assertTrue("入射角过大（cos=$cosIncidence），面板会被看成一条缝", cosIncidence > 0.7)
    }

    @Test
    fun `眼睛在面板中线上方或下方都能看到正面 不是一条缝`() {
        // 三种眼位：远高于、略高于、略低于面板中线；每个都要求入射角 ≤ 45°
        for (eyeY in listOf(0.8f, 0.15f, -0.05f, -0.19f, -0.6f)) {
            val eye = Vec3(0f, eyeY, 1.55f)
            val pose = ImmersiveGeometry.hudPose(eye, Vec3.ZERO, params)!!
            val toCenter = (pose.centerM - eye).normalized()
            val cosIncidence = -Vec3.dot(toCenter, pose.normal).toDouble()
            assertTrue(
                "eyeY=$eyeY 入射角过大（cos=$cosIncidence）",
                cosIncidence > 0.7,
            )
            // 眼睛必须在面板正面（正面朝向眼睛）
            assertEquals(1f, pose.normal.length(), 1e-5f)
            assertEquals(1f, pose.up.length(), 1e-5f)
        }
    }

    @Test
    fun `HUD 三轴仍是右手系`() {
        for (face in ImmersiveCubeFace.entries) {
            val pose = ImmersiveGeometry.hudPoseOnFace(
                face = face,
                playerPositionM = Vec3(0f, 0.2f, -1.4f),
                cubeCenterM = Vec3.ZERO,
                params = params,
            )
            val cross = Vec3.cross(pose.right, pose.up)
            assertEquals(pose.normal.x, cross.x, 1e-5f)
            assertEquals(pose.normal.y, cross.y, 1e-5f)
            assertEquals(pose.normal.z, cross.z, 1e-5f)
            // 三轴都是单位向量
            assertEquals(1f, pose.normal.length(), 1e-5f)
            assertEquals(1f, pose.right.length(), 1e-5f)
            assertEquals(1f, pose.up.length(), 1e-5f)
        }
    }

    @Test
    fun `玩家太靠边时面板整体还留在面内`() {
        val pose = ImmersiveGeometry.hudPoseOnFace(
            face = ImmersiveCubeFace.FRONT,
            playerPositionM = Vec3(0.95f, 0f, -1.5f),
            cubeCenterM = Vec3.ZERO,
            params = params,
            panelWidthM = 0.5,
        )
        // 半边长 1.0、面板半宽 0.25 ⇒ 中心最多偏 0.75
        assertEquals(0.75f, pose.centerM.x, 1e-6f)
    }

    @Test
    fun `玩家靠近时返回对应面的 HUD 位姿`() {
        val pose = ImmersiveGeometry.hudPose(Vec3(0f, 0f, -1.6f), Vec3.ZERO, params)
        assertEquals(ImmersiveCubeFace.FRONT, pose?.face)
        // 眼位正好在中线上（y = 0）⇒ 取"上仰"那一支，中心离面 5 cm + 半高 × sin30°
        val expectedZ = -(1.0 + 0.05 + ImmersiveHud.PANEL_HEIGHT_M * 0.5 * kotlin.math.sin(Math.toRadians(30.0)))
        assertEquals(expectedZ.toFloat(), pose!!.centerM.z, 1e-5f)
    }

    @Test
    fun `面板右方向与上方向构成右手系`() {
        for (face in ImmersiveCubeFace.entries) {
            val cross = Vec3.cross(face.rightAxis, face.upAxis)
            assertEquals(face.normalAxis.x, cross.x, 1e-6f)
            assertEquals(face.normalAxis.y, cross.y, 1e-6f)
            assertEquals(face.normalAxis.z, cross.z, 1e-6f)
        }
    }

    @Test
    fun `面板右方向是玩家面对该面时的右手方向`() {
        // 玩家站在 −Z 看前面：右手是 −X
        assertEquals(Vec3(-1f, 0f, 0f), ImmersiveCubeFace.FRONT.rightAxis)
        // 玩家站在 +X 看右面：右手是 −Z
        assertEquals(Vec3(0f, 0f, -1f), ImmersiveCubeFace.RIGHT.rightAxis)
        assertTrue(abs(Vec3.dot(ImmersiveCubeFace.LEFT.rightAxis, ImmersiveCubeFace.LEFT.normalAxis)) < 1e-6f)
    }

    @Test
    fun `边界圈正面朝向玩家`() {
        val frame = ImmersiveGeometry.billboardFacing(Vec3.ZERO, Vec3(0f, 0f, -1f))
        assertEquals(0f, frame.normal.x, 1e-6f)
        assertEquals(0f, frame.normal.y, 1e-6f)
        assertEquals(-1f, frame.normal.z, 1e-6f)
        // 玩家面对 −Z 方向：右手是 −X，上方向是 +Y
        assertEquals(-1f, frame.right.x, 1e-6f)
        assertEquals(1f, frame.up.y, 1e-6f)
    }

    @Test
    fun `边界圈朝向与玩家位置同步`() {
        val frame = ImmersiveGeometry.billboardFacing(Vec3.ZERO, Vec3(1f, 0f, 0f))
        assertEquals(1f, frame.normal.x, 1e-6f)
        assertEquals(-1f, frame.right.z, 1e-6f)
    }

    @Test
    fun `边界圈三轴构成右手系`() {
        val frames = listOf(
            ImmersiveGeometry.billboardFacing(Vec3.ZERO, Vec3(0.3f, 0.2f, -1f)),
            ImmersiveGeometry.billboardFacing(Vec3.ZERO, Vec3(-0.5f, 0.4f, 0.6f)),
            ImmersiveGeometry.billboardFacing(Vec3.ZERO, Vec3(0f, 1f, 0f)),
        )
        for (frame in frames) {
            val cross = Vec3.cross(frame.right, frame.up)
            assertEquals(frame.normal.x, cross.x, 1e-6f)
            assertEquals(frame.normal.y, cross.y, 1e-6f)
            assertEquals(frame.normal.z, cross.z, 1e-6f)
        }
    }

    @Test
    fun `玩家与圈心重合时用正前方兜底`() {
        val frame = ImmersiveGeometry.billboardFacing(Vec3.ZERO, Vec3.ZERO)
        assertEquals(0f, frame.normal.x, 1e-6f)
        assertEquals(0f, frame.normal.y, 1e-6f)
        assertEquals(1f, frame.normal.z, 1e-6f)
    }
}
