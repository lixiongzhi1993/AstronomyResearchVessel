package com.spacetraveler.cockpit

import com.spacetraveler.landing.LandingSite
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 座舱操作三件套的**纯函数**判据。
 *
 * 这一层不碰 SDK：杆位 → 平移、两轴 → 四元数、3 秒长按状态机、六边形取点、线框资产解析
 * 全部能在 JVM 上验完。模拟器只负责验"写进 `TransformComponent` 之后画不画得出来"。
 */
class CockpitThrottleMotionTest {

    @Test
    fun `杆位 0 拉到最底 偏移为正半行程`() {
        assertEquals(0.035f, CockpitThrottleMotion.slideOffsetM(0f), TOLERANCE_M)
    }

    @Test
    fun `杆位 0_5 正中 偏移为零`() {
        assertEquals(0f, CockpitThrottleMotion.slideOffsetM(0.5f), TOLERANCE_M)
    }

    @Test
    fun `杆位 1 推到最前 偏移为负半行程`() {
        assertEquals(-0.035f, CockpitThrottleMotion.slideOffsetM(1f), TOLERANCE_M)
    }

    @Test
    fun `杆位与偏移可以往返`() {
        val positions = listOf(0f, 0.03f, 0.25f, 0.5f, 0.72f, 0.96f, 1f)
        for (lever in positions) {
            val offset = CockpitThrottleMotion.slideOffsetM(lever)
            assertEquals("lever=$lever", lever, CockpitThrottleMotion.leverOf(offset), 1e-5f)
        }
    }

    @Test
    fun `越界与非法值被夹紧`() {
        assertEquals(0.035f, CockpitThrottleMotion.slideOffsetM(-3f), TOLERANCE_M)
        assertEquals(-0.035f, CockpitThrottleMotion.slideOffsetM(9f), TOLERANCE_M)
        assertEquals(0f, CockpitThrottleMotion.slideOffsetM(Float.NaN), TOLERANCE_M)
        assertEquals(0.5f, CockpitThrottleMotion.leverOf(Float.POSITIVE_INFINITY), TOLERANCE_M)
    }
}

class CockpitStickMotionTest {

    @Test
    fun `两轴归零时为单位四元数`() {
        val rotation = CockpitStickMotion.rotationForInputs(0f, 0f)
        assertEquals(1.0, rotation.w, 1e-9)
        assertEquals(0.0, rotation.x, 1e-9)
        assertEquals(0.0, rotation.y, 1e-9)
        assertEquals(0.0, rotation.z, 1e-9)
    }

    @Test
    fun `每轴夹到 18 度`() {
        assertEquals(Math.toRadians(18.0), CockpitStickMotion.pitchRadians(5f), 1e-9)
        assertEquals(Math.toRadians(-18.0), CockpitStickMotion.pitchRadians(-5f), 1e-9)
    }

    @Test
    fun `右转输入让杆顶向加 X 倒`() {
        // +yaw 是右转；绕 +Z 的正角把 +Y 推向 −X，所以这里必须反号。
        val top = CockpitStickMotion.rotationForInputs(0f, 1f).rotate(DoubleVec3.AXIS_Y)
        assertTrue("杆顶应朝 +X 倒，实际 x=${top.x}", top.x > 0.0)
    }

    @Test
    fun `抬头输入让杆顶向后倒`() {
        // 抬头 = +pitch；机头是 −Z，所以"向后"是 +Z。
        val top = CockpitStickMotion.rotationForInputs(1f, 0f).rotate(DoubleVec3.AXIS_Y)
        assertTrue("杆顶应朝 +Z 倒，实际 z=${top.z}", top.z > 0.0)
    }

    @Test
    fun `对角合成角约为 25_46 度`() {
        val rotation = CockpitStickMotion.rotationForInputs(1f, 1f)
        assertEquals(Math.toRadians(25.46), rotation.angleRadians(), 0.01)
    }

    @Test
    fun `合成顺序是 qX 乘 qZ 而不是反过来`() {
        val composed = CockpitStickMotion.rotationForInputs(1f, 1f)
        val swapped =
            (DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Z, Math.toRadians(-18.0)) *
                DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, Math.toRadians(18.0))).normalized()
        val difference =
            (composed * swapped.conjugate()).normalized().angleRadians()
        assertTrue("两种顺序应当可分辨，差角=$difference", difference > 1e-3)
    }
}

class CockpitAttitudeDisplayTest {

    @Test
    fun `持续输入时逼近上限但不越过`() {
        val display = CockpitAttitudeDisplay()
        var angles = display.current()
        repeat(600) { angles = display.update(pitchInput = 1f, yawInput = 0f, rollInput = 0f, deltaSeconds = 1f / 60f) }
        assertTrue("pitch=${angles.pitchDegrees}", angles.pitchDegrees > 21.5f)
        assertTrue("pitch=${angles.pitchDegrees}", angles.pitchDegrees <= CockpitAttitudeDisplay.MAX_PITCH_DEGREES)
    }

    @Test
    fun `松手后回到正前方`() {
        val display = CockpitAttitudeDisplay()
        repeat(300) { display.update(1f, 1f, 1f, 1f / 60f) }
        var angles = display.current()
        repeat(600) { angles = display.update(0f, 0f, 0f, 1f / 60f) }
        assertEquals(0f, angles.pitchDegrees, 0.2f)
        assertEquals(0f, angles.yawDegrees, 0.2f)
        assertEquals(0f, angles.rollDegrees, 0.2f)
    }

    @Test
    fun `偏航上限比俯仰更大`() {
        val display = CockpitAttitudeDisplay()
        repeat(600) { display.update(0f, 1f, 0f, 1f / 60f) }
        val angles = display.current()
        assertTrue(angles.yawDegrees > CockpitAttitudeDisplay.MAX_PITCH_DEGREES)
        assertTrue(angles.yawDegrees <= CockpitAttitudeDisplay.MAX_YAW_DEGREES)
    }

    @Test
    fun `非正帧间隔不推进`() {
        val display = CockpitAttitudeDisplay()
        repeat(120) { display.update(1f, 0f, 0f, 1f / 60f) }
        val before = display.current()
        val after = display.update(1f, 0f, 0f, 0f)
        assertEquals(before.pitchDegrees, after.pitchDegrees, 0f)
    }
}

class CockpitGearDisplayTest {

    @Test
    fun `收起与放下按固定时间线性推进`() {
        val display = CockpitGearDisplay(transitionSeconds = 1.0)
        assertEquals(1f, display.current(), 0f)
        assertEquals(0.5f, display.update(false, 0.5f), 1e-6f)
        assertEquals(0f, display.update(false, 0.5f), 1e-6f)
        assertEquals(0f, display.update(false, 5f), 0f)
        assertEquals(0.25f, display.update(true, 0.25f), 1e-6f)
        assertEquals(1f, display.update(true, 5f), 1f)
    }

    @Test
    fun `直接落位不播动画`() {
        val display = CockpitGearDisplay()
        display.snapTo(0f)
        assertEquals(0f, display.current(), 0f)
        display.snapTo(Float.NaN)
        assertEquals(1f, display.current(), 0f)
    }
}

class CockpitGrabHoldTest {

    @Test
    fun `按住 3 秒才抓起`() {
        val hold = CockpitGrabHold(3.0)
        assertEquals(CockpitGrabHold.Phase.CHARGING, hold.update("throttle", true, 10.0).phase)
        val mid = hold.update("throttle", true, 11.5)
        assertEquals(CockpitGrabHold.Phase.CHARGING, mid.phase)
        assertEquals(0.5f, mid.progress, 1e-3f)
        val grabbed = hold.update("throttle", true, 13.0)
        assertEquals(CockpitGrabHold.Phase.GRABBED, grabbed.phase)
        assertEquals(1f, grabbed.progress, 0f)
    }

    @Test
    fun `松手放下即重新锁定 再拿要重新长按`() {
        val hold = CockpitGrabHold(3.0)
        hold.update("console", true, 0.0)
        hold.update("console", true, 3.0)
        assertEquals(CockpitGrabHold.Phase.GRABBED, hold.state().phase)
        val released = hold.update("console", false, 3.1)
        assertEquals(CockpitGrabHold.Phase.IDLE, released.phase)
        assertNull(released.targetId)
        val pressedAgain = hold.update("console", true, 3.2)
        assertEquals(CockpitGrabHold.Phase.CHARGING, pressedAgain.phase)
        assertEquals(0f, pressedAgain.progress, 0f)
    }

    @Test
    fun `长按期间指走开或换目标都取消`() {
        val hold = CockpitGrabHold(3.0)
        hold.update("throttle", true, 0.0)
        val lostAim = hold.update(null, true, 1.0)
        assertEquals(CockpitGrabHold.Phase.IDLE, lostAim.phase)

        hold.update("throttle", true, 2.0)
        val switched = hold.update("joystick", true, 3.0)
        assertEquals(CockpitGrabHold.Phase.IDLE, switched.phase)
        assertNull(switched.targetId)
    }

    @Test
    fun `瞬时类别按上就抓住`() {
        val hold = CockpitGrabHold(0.0)
        val state = hold.update("free", true, 42.0)
        assertEquals(CockpitGrabHold.Phase.GRABBED, state.phase)
    }

    @Test
    fun `固定件的长按时长不可达`() {
        assertTrue(CockpitGrabCatalog.holdSecondsOf(CockpitGrabClass.FIXED).isInfinite())
        assertEquals(3.0, CockpitGrabCatalog.holdSecondsOf(CockpitGrabClass.ANCHORED), 0.0)
        assertEquals(0.0, CockpitGrabCatalog.holdSecondsOf(CockpitGrabClass.FREE), 0.0)
    }

    @Test
    fun `清单里的六件都是锚定抓握`() {
        assertEquals(6, CockpitGrabCatalog.all.size)
        for (target in CockpitGrabCatalog.all) {
            assertEquals(target.id, CockpitGrabClass.ANCHORED, target.grabClass)
            assertTrue(target.grabArea.isNotBlank())
        }
        assertEquals(
            setOf("porthole", "starmap", "portal", "throttle", "joystick", "console"),
            CockpitGrabCatalog.all.map { it.id }.toSet(),
        )
    }

    @Test
    fun `强制松手与自然松手同一条路径`() {
        val hold = CockpitGrabHold(1.0)
        hold.update("portal", true, 0.0)
        hold.update("portal", true, 1.0)
        hold.release()
        assertEquals(CockpitGrabHold.Phase.IDLE, hold.state().phase)
        val again = hold.update("portal", true, 5.0)
        assertEquals(CockpitGrabHold.Phase.CHARGING, again.phase)
    }
}

class CockpitGrabAimTest {

    private val anchor = DoubleVec3(0.0, 0.0, -1.0)

    @Test
    fun `正对抓握点命中`() {
        assertTrue(
            aimedAtGrabPoint(
                rayOriginM = DoubleVec3(0.0, 0.0, 0.0),
                rayDirection = DoubleVec3(0.0, 0.0, -1.0),
                anchorM = anchor,
                radiusM = 0.05,
                maxDistanceM = 2.0,
            ),
        )
    }

    @Test
    fun `偏离半径之外不命中`() {
        assertFalse(
            aimedAtGrabPoint(
                rayOriginM = DoubleVec3(0.0, 0.0, 0.0),
                rayDirection = DoubleVec3(0.0, 0.0, -1.0),
                anchorM = DoubleVec3(0.2, 0.0, -1.0),
                radiusM = 0.05,
                maxDistanceM = 2.0,
            ),
        )
    }

    @Test
    fun `背后的抓握点不命中`() {
        assertFalse(
            aimedAtGrabPoint(
                rayOriginM = DoubleVec3(0.0, 0.0, 0.0),
                rayDirection = DoubleVec3(0.0, 0.0, -1.0),
                anchorM = DoubleVec3(0.0, 0.0, 1.0),
                radiusM = 0.05,
                maxDistanceM = 2.0,
            ),
        )
    }

    @Test
    fun `超出最大距离不命中`() {
        assertFalse(
            aimedAtGrabPoint(
                rayOriginM = DoubleVec3(0.0, 0.0, 0.0),
                rayDirection = DoubleVec3(0.0, 0.0, -1.0),
                anchorM = DoubleVec3(0.0, 0.0, -3.0),
                radiusM = 0.05,
                maxDistanceM = 2.0,
            ),
        )
    }

    @Test
    fun `方向向量不必单位化`() {
        assertTrue(
            aimedAtGrabPoint(
                rayOriginM = DoubleVec3(0.0, 0.0, 0.0),
                rayDirection = DoubleVec3(0.0, 0.0, -7.0),
                anchorM = anchor,
                radiusM = 0.05,
                maxDistanceM = 2.0,
            ),
        )
    }
}

class CockpitTerrainHexTest {

    /** 12 方位 / 3 环的合成采样：第 r 环第 s 个点的东向 = r × cos(s·30°)。 */
    private fun syntheticPatch(): LandingSite.Patch {
        val points = ArrayList<LandingSite.PatchPoint>()
        points.add(LandingSite.PatchPoint(0.0, 0.0, 0.0))
        for (ring in 1..3) {
            for (sector in 0 until 12) {
                val azimuth = 2.0 * Math.PI * sector / 12.0
                points.add(
                    LandingSite.PatchPoint(
                        eastM = ring * Math.cos(azimuth),
                        northM = ring * Math.sin(azimuth),
                        heightM = ring * 0.1,
                    ),
                )
            }
        }
        return LandingSite.Patch(points = points, rings = 3, sectors = 12, footprintRadiusM = 3.0)
    }

    @Test
    fun `12 方位降成 6 方位`() {
        val hex = CockpitTerrainHex.hexPatchOf(syntheticPatch())
        assertNotNull(hex)
        hex!!
        assertEquals(6, hex.sectors)
        assertEquals(3, hex.rings)
        assertEquals(1 + 3 * 6, hex.points.size)
    }

    @Test
    fun `每环取到的点落在 60 度整数倍上`() {
        val hex = CockpitTerrainHex.hexPatchOf(syntheticPatch())!!
        for (ring in 1..3) {
            for (corner in 0 until 6) {
                val point = hex.points[1 + (ring - 1) * 6 + corner]
                val expectedEast = ring * Math.cos(Math.toRadians(corner * 60.0))
                val expectedNorth = ring * Math.sin(Math.toRadians(corner * 60.0))
                assertEquals("ring=$ring corner=$corner", expectedEast, point.eastM, 1e-9)
                assertEquals("ring=$ring corner=$corner", expectedNorth, point.northM, 1e-9)
            }
        }
    }

    @Test
    fun `方位数不是 6 的倍数时拒绝`() {
        val patch = syntheticPatch().copy(sectors = 8, points = syntheticPatch().points.take(1 + 3 * 8))
        assertNull(CockpitTerrainHex.hexPatchOf(patch))
    }

    @Test
    fun `采样与几何都能建出来`() {
        val geometry = CockpitTerrainHex.build(syntheticPatch(), displayRadiusM = 0.045f)
        assertNotNull(geometry)
        geometry!!
        assertTrue(geometry.positions.isNotEmpty())
        assertTrue(geometry.indices.isNotEmpty())
        assertEquals(geometry.positions.size / 3, geometry.gray.size)

        val flat = CockpitTerrainHex.flat(displayRadiusM = 0.045f, footprintRadiusM = 1.0)
        assertTrue(flat.positions.isNotEmpty())
        assertTrue(flat.indices.isNotEmpty())
    }
}

class CockpitShipWireTest {

    @Test
    fun `单条边展开成两条正交薄带`() {
        val part =
            WirePart(
                vertices = listOf(DoubleVec3(0.0, 0.0, 0.0), DoubleVec3(0.0, 0.0, -1.0)),
                edges = listOf(WireEdge(0, 1)),
            )
        val geometry = CockpitWireGeometry.build(part, scale = 1.0, halfWidthM = 0.001)
        // 两条正交带 × 每条 4 个顶点 × 3 个分量
        assertEquals(24, geometry.positions.size)
        assertEquals(12, geometry.indices.size)
    }

    @Test
    fun `非法缩放或线宽给出空几何`() {
        val part = WirePart(listOf(DoubleVec3(0.0, 0.0, 0.0), DoubleVec3(1.0, 0.0, 0.0)), listOf(WireEdge(0, 1)))
        assertTrue(CockpitWireGeometry.build(part, 0.0, 0.001).positions.isEmpty())
        assertTrue(CockpitWireGeometry.build(part, 1.0, 0.0).positions.isEmpty())
        assertTrue(CockpitWireGeometry.build(part, Double.NaN, 0.001).positions.isEmpty())
    }

    @Test
    fun `退化边被跳过`() {
        val part = WirePart(listOf(DoubleVec3(1.0, 2.0, 3.0), DoubleVec3(1.0, 2.0, 3.0)), listOf(WireEdge(0, 1)))
        assertTrue(CockpitWireGeometry.build(part, 1.0, 0.001).positions.isEmpty())
    }

    @Test
    fun `姿态合成与起落架折角`() {
        val identity = CockpitShipPose.rotation(0f, 0f, 0f)
        assertEquals(1.0, identity.w, 1e-9)

        // 抬头：机头 −Z 应转到 +Y 一侧
        val nose = CockpitShipPose.rotation(20f, 0f, 0f).rotate(DoubleVec3(0.0, 0.0, -1.0))
        assertTrue("nose.y=${nose.y}", nose.y > 0.0)

        // 右偏航（+yaw）：机头 −Z 应转向 +X（右）。旧实现绕 +Y 正角，会转向 −X（左），
        // 与 FlightDynamics 的 `targetYawRate = -yawInput` 相反。
        val yawed = CockpitShipPose.rotation(0f, 20f, 0f).rotate(DoubleVec3(0.0, 0.0, -1.0))
        assertTrue("右转时机头应在 +X（右），实际 nose.x=${yawed.x}", yawed.x > 0.0)

        // 右翻滚（+roll）：右翼（本体 +X）应向下（−Y）。绕 +Z 正角会让右翼抬起，必须取负。
        val rolled = CockpitShipPose.rotation(0f, 0f, 20f).rotate(DoubleVec3(1.0, 0.0, 0.0))
        assertTrue("右翻滚时右翼应向下，实际 right.y=${rolled.y}", rolled.y < 0.0)

        assertEquals(0.0, CockpitShipPose.gearFoldRadians(1f), 1e-9)
        assertEquals(Math.toRadians(78.0), CockpitShipPose.gearFoldRadians(0f), 1e-9)
        assertEquals(Math.toRadians(39.0), CockpitShipPose.gearFoldRadians(0.5f), 1e-9)
        // 非法值按"放下"处理：读不到状态时宁可让腿伸着，也不要凭空收起。
        assertEquals(0.0, CockpitShipPose.gearFoldRadians(Float.NaN), 1e-9)
    }

    @Test
    fun `最小 JSON 能解析出机身与起落架`() {
        val text =
            """
            {
              "scale_reference_m": 17.5,
              "hull": {
                "vertices": [[0,0,0],[1,0,0]],
                "edges": [[0,1]]
              },
              "gears": [
                {"name":"front","hip":[0,1,0],"vertices":[[0,0,0],[0,0,1]],"edges":[[0,1]]}
              ]
            }
            """.trimIndent()
        val frame = CockpitWireAsset.parse(text)
        assertNotNull(frame)
        frame!!
        assertEquals(17.5, frame.scaleReferenceM, 1e-9)
        assertEquals(1, frame.hull.edges.size)
        assertEquals(1, frame.gears.size)
        assertEquals("front", frame.gears[0].name)
        assertEquals(2, frame.edgeCount())
    }

    @Test
    fun `结构不对时返回 null 而不是抛`() {
        assertNull(CockpitWireAsset.parse("{}"))
        assertNull(CockpitWireAsset.parse("not json"))
        assertNull(CockpitWireAsset.parse("""{"scale_reference_m":0,"hull":{"vertices":[],"edges":[]}}"""))
    }

    @Test
    fun `真实资产能被解析且边数与生成脚本一致`() {
        val file = locateAsset(CockpitWireAsset.ASSET_PATH)
        assertNotNull("找不到 ${CockpitWireAsset.ASSET_PATH}（工作目录=${File(".").absolutePath}）", file)
        val frame = CockpitWireAsset.parse(file!!.readText())
        assertNotNull("真实资产解析失败", frame)
        frame!!
        assertEquals(17.4413, frame.scaleReferenceM, 1e-4)
        assertEquals(353, frame.hull.edges.size)
        assertEquals(158, frame.hull.vertices.size)
        assertEquals(3, frame.gears.size)
        assertEquals(682, frame.edgeCount())
        assertTrue(CockpitWireAsset.describe(frame).contains("682") || CockpitWireAsset.describe(frame).contains("线框"))
    }

    @Test
    fun `真实资产缩放后俯视外接圆与托盘圆内切`() {
        val file = locateAsset(CockpitWireAsset.ASSET_PATH)!!
        val frame = CockpitWireAsset.parse(file.readText())!!
        val scale = CockpitLayout.SHIP_WIRE_LENGTH_M / frame.scaleReferenceM
        assertTrue(scale > 0.0 && scale < 0.01)
        val geometry =
            CockpitWireGeometry.build(
                frame.hull,
                scale,
                CockpitLayout.SHIP_WIRE_HALF_WIDTH_M.toDouble(),
            )
        assertTrue(geometry.positions.isNotEmpty())

        // 俯视外接圆半径（含机翼、含线宽）：要顶到盘沿但不能压出盘外。
        var planformRadius = 0.0
        for (index in 0 until geometry.positions.size / 3) {
            val x = geometry.positions[index * 3].toDouble()
            val z = geometry.positions[index * 3 + 2].toDouble()
            planformRadius = maxOf(planformRadius, Math.hypot(x, z))
        }
        val trayRadius = CockpitLayout.TRAY_RADIUS_LOCAL_M * CockpitLayout.CONSOLE_SCALE
        assertTrue("俯视半径=$planformRadius 超出盘面=$trayRadius", planformRadius <= trayRadius + 1e-4)
        assertTrue("俯视半径=$planformRadius 太小（应≈$trayRadius）", planformRadius >= trayRadius * 0.9)
    }

    /** 资产在工作目录（`app/`）或仓库根下都能找到。 */
    private fun locateAsset(relative: String): File? =
        listOf(File("src/main/assets/$relative"), File("app/src/main/assets/$relative"))
            .firstOrNull { it.isFile }
}

class CockpitLayoutTest {

    /** 盘面圆的尺度（米，装配根）：模型局部的实测半径乘导入缩放。 */
    private val trayRadiusM: Double =
        CockpitLayout.TRAY_RADIUS_LOCAL_M * CockpitLayout.CONSOLE_SCALE

    @Test
    fun `托盘锚点比盘面正好高一个显示抬起量`() {
        val normal = CockpitLayout.trayNormalLocal()
        for (tray in listOf(CockpitLayout.leftTrayM(), CockpitLayout.rightTrayM())) {
            // 反推盘面上的点：锚点减抬起量，应当落在实测的模型局部坐标上。
            val surfaceX = tray.x - normal.x * CockpitLayout.TRAY_DISPLAY_LIFT_M
            val surfaceY = tray.y - normal.y * CockpitLayout.TRAY_DISPLAY_LIFT_M - CockpitLayout.CONSOLE_LIFT_M
            val localY = surfaceY / CockpitLayout.CONSOLE_SCALE
            assertTrue("盘面高度应≈0.024 m，实际 $localY", localY > 0.02 && localY < 0.03)
            assertTrue("盘面 X 必须为正（旧值符号反了）", surfaceX > 0.0)
            assertTrue(
                "抬起量应在「明显浮起但不离开托盘包络」区间，实际 ${CockpitLayout.TRAY_DISPLAY_LIFT_M}",
                CockpitLayout.TRAY_DISPLAY_LIFT_M >= 0.012f && CockpitLayout.TRAY_DISPLAY_LIFT_M <= 0.060f,
            )
        }
    }

    @Test
    fun `两个托盘在模型前后两端而不是左右并排`() {
        // 模型局部的两个托盘 X 都是正的（同一侧），差别在 Z：+Z / −Z 两端；
        // 仪表台转过 −90° 之后 Z 的两端才成为玩家的左右手。
        val left = CockpitLayout.leftTrayM()
        val right = CockpitLayout.rightTrayM()
        assertTrue(left.z > 0.0)
        assertTrue(right.z < 0.0)
        assertEquals(left.y, right.y, 0.01)
    }

    @Test
    fun `托盘法线与倾斜角自洽`() {
        val normal = CockpitLayout.trayNormalLocal()
        assertEquals(1.0, Math.sqrt(normal.x * normal.x + normal.y * normal.y), 1e-9)
        assertEquals(0.0, normal.z, 1e-12)
        // 24.8°：sin/cos 与实测法线 (0.4198, 0.9076) 同一档。
        assertEquals(0.4198, normal.x, 1e-4)
        assertEquals(0.9076, normal.y, 1e-4)
    }

    @Test
    fun `倾斜四元数把几何的向上方向转到盘面法线`() {
        val up = CockpitLayout.trayTiltQuat().rotate(DoubleVec3.AXIS_Y)
        val normal = CockpitLayout.trayNormalLocal()
        assertEquals(normal.x, up.x, 1e-9)
        assertEquals(normal.y, up.y, 1e-9)
        assertEquals(normal.z, up.z, 1e-9)
    }

    @Test
    fun `平铺四元数把高度的 +Z 转到盘面法线且盘面不竖立`() {
        val quat = CockpitLayout.trayFlatQuat()
        val normal = CockpitLayout.trayNormalLocal()
        val height = quat.rotate(DoubleVec3(0.0, 0.0, 1.0))
        assertEquals(normal.x, height.x, 1e-9)
        assertEquals(normal.y, height.y, 1e-9)
        assertEquals(normal.z, height.z, 1e-9)
        // 地形几何的"北"（+Y）必须落在盘面内、且不指向盘面法线方向以外。
        val north = quat.rotate(DoubleVec3.AXIS_Y)
        assertEquals(0.0, north.dot(normal), 1e-9)
    }

    @Test
    fun `小飞船机头指向玩家正前方`() {
        // 完整链路：机身局部 −Z →（基础偏航）→（盘面倾斜）→（仪表台 −90°）→ Stage。
        val tray = CockpitLayout.trayTiltQuat() *
            DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, CockpitLayout.SHIP_WIRE_YAW_RADIANS)
        val console = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, CockpitLayout.CONSOLE_YAW_RADIANS)
        val nose = console.rotate(tray.rotate(DoubleVec3(0.0, 0.0, -1.0)))
        assertTrue("机头应在 Stage −Z（正前方），实际 $nose", nose.z < -0.9)
        // 机身向上要朝上（不能竖着立起来），且与机头正交。
        val up = console.rotate(tray.rotate(DoubleVec3.AXIS_Y))
        assertTrue("机身向上应朝上，实际 $up", up.y > 0.85)
        assertTrue("机头与机身上方向必须正交", Math.abs(nose.dot(up)) < 1e-9)
    }

    @Test
    fun `右转输入让托盘飞船机头朝玩家右侧`() {
        // 完整链路：机身局部 −Z → 姿态 →（基础偏航）→（盘面倾斜）→（仪表台 −90°）→ Stage。
        // 这一条抓的是"各层组合之后方向还对不对"，单看 CockpitShipPose 抓不到底座朝向的错。
        val base = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, CockpitLayout.SHIP_WIRE_YAW_RADIANS)
        val tilt = CockpitLayout.trayTiltQuat()
        val console = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, CockpitLayout.CONSOLE_YAW_RADIANS)

        val turned = console.rotate(tilt.rotate(base.rotate(CockpitShipPose.rotation(0f, 20f, 0f).rotate(DoubleVec3(0.0, 0.0, -1.0)))))
        assertTrue("右转时机头应朝 Stage +X，实际 $turned", turned.x > 0.1)

        val pitched = console.rotate(tilt.rotate(base.rotate(CockpitShipPose.rotation(20f, 0f, 0f).rotate(DoubleVec3(0.0, 0.0, -1.0)))))
        assertTrue("抬头时机头应朝上，实际 $pitched", pitched.y > 0.1)
    }

    @Test
    fun `地形与飞船的俯视尺寸都与盘面圆内切`() {
        assertTrue(
            "地形外接圆=${CockpitLayout.TERRAIN_HEX_RADIUS_M} 盘面=$trayRadiusM",
            CockpitLayout.TERRAIN_HEX_RADIUS_M <= trayRadiusM + 1e-4,
        )
        assertTrue(
            "地形太小，直径只到盘面的 ${CockpitLayout.TERRAIN_HEX_RADIUS_M / trayRadiusM}",
            CockpitLayout.TERRAIN_HEX_RADIUS_M >= trayRadiusM * 0.9,
        )
        assertTrue(
            "小飞船长度=${CockpitLayout.SHIP_WIRE_LENGTH_M} 应≈盘面直径",
            CockpitLayout.SHIP_WIRE_LENGTH_M >= trayRadiusM * 1.6,
        )
    }


    @Test
    fun `推杆在玩家右手 摇杆在玩家左手`() {
        assertTrue(CockpitLayout.THROTTLE_POSITION_M.x > 0.0)
        assertTrue(CockpitLayout.JOYSTICK_POSITION_M.x < 0.0)
        assertEquals(0.0, CockpitLayout.THROTTLE_POSITION_M.y, 0.0)
        assertEquals(0.0, CockpitLayout.JOYSTICK_POSITION_M.y, 0.0)
    }
}

/** 推杆行程判据的公差（米）：几何常量是 70 mm，1 µm 足够分辨换算错误。 */
private const val TOLERANCE_M = 1e-6f
