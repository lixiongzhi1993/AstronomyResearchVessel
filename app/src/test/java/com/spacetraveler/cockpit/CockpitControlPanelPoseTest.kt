package com.spacetraveler.cockpit

import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.cockpit.CockpitControlLayout.Panel
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 倾斜 45° 按钮面板的**几何与命中**（用户 2026-12-09 需求第 1、3 条）。
 *
 * 判据（`interactive-affordance.mdc`：画多大就判多大）：
 *
 * 1. 面板法线是"向上 + 朝玩家"的 45°（低头 45° 看得见正面）；
 * 2. 面板 UV 的三等分与按钮一一对应，缝隙判不中；
 * 3. 射线打到面板上时按落点解析按钮，面板外 / 背后 / 超距都返回 `null`；
 * 4. 底座被转动 / 搬走后，面板与命中**跟着走**（不是建件时算一次的世界姿态）；
 * 5. 跃迁档下 Min / 0 置灰，Max 与模式按钮一直可用。
 */
class CockpitControlPanelPoseTest {

    private val base = Vec3(0f, 0f, 0f)

    /** 推杆面板（3 个按钮）。 */
    private fun throttlePose(rotation: FlightQuat? = null): CockpitControlPanelPose =
        CockpitControlPanelPose.of(Panel.THROTTLE, base, rotation)

    /** 从玩家一侧看向面板中心的眼睛位。 */
    private fun eyeOf(pose: CockpitControlPanelPose): Vec3 = pose.centerM + pose.toEye * 0.5f

    @Test
    fun `面板正面是向上朝玩家的45度`() {
        val pose = throttlePose()
        val expectedY = cos(CockpitControlLayout.PANEL_TILT_RADIANS)
        val expectedZ = sin(CockpitControlLayout.PANEL_TILT_RADIANS)
        assertEquals("法线朝上分量", expectedY, pose.toEye.y, 1e-5f)
        assertEquals("法线朝玩家一侧（+Z）", expectedZ, pose.toEye.z, 1e-5f)
        // 上方向垂直于法线、且指向远端（−Z）
        assertEquals(0f, Vec3.dot(pose.toEye, pose.upAxis), 1e-5f)
        assertTrue("上方向指向远端（−Z）", pose.upAxis.z < 0f)
        // 右方向是底座局部 +X
        assertEquals(1f, pose.rightAxis.x, 1e-5f)
    }

    @Test
    fun `推杆面板三等分对应三个速度按钮`() {
        val pose = throttlePose()
        val left = pose.centerM + pose.rightAxis * (-CockpitControlLayout.THROTTLE_PANEL_WIDTH_M * 0.3f)
        val middle = pose.centerM
        val right = pose.centerM + pose.rightAxis * (CockpitControlLayout.THROTTLE_PANEL_WIDTH_M * 0.3f)
        assertEquals(Button.SPEED_MIN, pose.buttonAt(left))
        assertEquals(Button.SPEED_ZERO, pose.buttonAt(middle))
        assertEquals(Button.SPEED_MAX, pose.buttonAt(right))
    }

    @Test
    fun `芯片之间的缝隙与面板外都判不中`() {
        val pose = throttlePose()
        // u ≈ 0.333 是前两枚芯片之间的缝隙（两侧各留 GAP_U/2）
        val firstChip = CockpitControlLayout.chipBounds(Panel.THROTTLE, Button.SPEED_MIN)!!
        val gapU = (firstChip.u1 + CockpitControlLayout.chipBounds(Panel.THROTTLE, Button.SPEED_ZERO)!!.u0) * 0.5f
        val x = (gapU - 0.5f) * CockpitControlLayout.THROTTLE_PANEL_WIDTH_M
        assertNull("芯片缝隙不许判成按钮", pose.buttonAt(pose.centerM + pose.rightAxis * x))

        // 面板外侧 1 cm
        assertNull(
            "面板外面不许判中",
            pose.buttonAt(pose.centerM + pose.rightAxis * (CockpitControlLayout.THROTTLE_PANEL_WIDTH_M * 0.5f + 0.01f)),
        )
        // 竖直方向上外（芯片上下留白之外）
        assertNull(
            "芯片上下留白不许判中",
            pose.buttonAt(pose.centerM + pose.upAxis * (CockpitControlLayout.THROTTLE_PANEL_HEIGHT_M * 0.45f)),
        )
    }

    @Test
    fun `射线打到面板上按落点解析按钮`() {
        val pose = throttlePose()
        val eye = eyeOf(pose)
        val hit = pose.rayHitM(eye, pose.centerM - eye, maxDistanceM = 5f)
        assertNotNull("正对面板必须命中", hit)
        assertEquals(Button.SPEED_ZERO, pose.buttonAt(hit!!))

        // 斜着打到左侧芯片：从右前方斜看向左移后的点
        val target = pose.centerM + pose.rightAxis * (-CockpitControlLayout.THROTTLE_PANEL_WIDTH_M * 0.3f)
        val hitLeft = pose.rayHitM(eye, target - eye, maxDistanceM = 5f)
        assertNotNull(hitLeft)
        assertEquals(Button.SPEED_MIN, pose.buttonAt(hitLeft!!))
    }

    @Test
    fun `射线太短 从背面来 与面板平行都判不中`() {
        val pose = throttlePose()
        val eye = eyeOf(pose)
        assertNull("超距不命中", pose.rayHitM(eye, pose.centerM - eye, maxDistanceM = 0.1f))
        assertNull("从背面射来不命中", pose.rayHitM(pose.centerM - pose.toEye * 0.5f, pose.toEye, maxDistanceM = 5f))
        assertNull("与面板平行不命中", pose.rayHitM(eye, pose.rightAxis, maxDistanceM = 5f))
        assertNull("零方向不命中", pose.rayHitM(eye, Vec3.ZERO, maxDistanceM = 5f))
    }

    @Test
    fun `底座被搬走后面板与命中跟着走`() {
        val moved = CockpitControlPanelPose.of(Panel.THROTTLE, Vec3(1.2f, 0.9f, -0.4f), null)
        val original = throttlePose()
        assertEquals("面板中心随底座平移", original.centerM + Vec3(1.2f, 0.9f, -0.4f), moved.centerM)

        // 站在旧位置朝旧中心看：新面板已经不在那条射线上
        val oldEye = eyeOf(original)
        assertNull("搬走后旧射线不该还命中", moved.rayHitM(oldEye, original.centerM - oldEye, maxDistanceM = 5f))

        val newEye = eyeOf(moved)
        assertEquals(Button.SPEED_ZERO, moved.buttonAt(moved.rayHitM(newEye, moved.centerM - newEye, maxDistanceM = 5f)!!))
    }

    @Test
    fun `底座被转动后面板法线随之转动`() {
        // 绕 +Y 转 90°：法线从"向上 + 朝 +Z"变成"向上 + 朝 +X"
        val rotation = FlightQuat.fromAxisAngle(Vec3.UP, (Math.PI / 2.0).toFloat())
        val rotated = throttlePose(rotation)
        assertEquals("转动后法线的 +Z 分量转到 +X", 0f, rotated.toEye.z, 1e-5f)
        assertEquals(sin(CockpitControlLayout.PANEL_TILT_RADIANS), rotated.toEye.x, 1e-5f)

        val eye = eyeOf(rotated)
        assertEquals(Button.SPEED_ZERO, rotated.buttonAt(rotated.rayHitM(eye, rotated.centerM - eye, maxDistanceM = 5f)!!))
    }

    @Test
    fun `摇杆面板只有一个按钮且铺满`() {
        val pose = CockpitControlPanelPose.of(Panel.STICK, base, null)
        assertEquals(Button.STICK_MODE, pose.buttonAt(pose.centerM))
        assertNull(
            "摇杆面板没有第二个按钮",
            CockpitControlLayout.chipBounds(Panel.STICK, Button.SPEED_MIN),
        )
    }

    @Test
    fun `两块面板各自贴住自己的底座且近边净距5厘米`() {
        for (panel in Panel.entries) {
            val pose = CockpitControlPanelPose.of(panel, base, null)
            val nearEdgeZ = pose.centerM.z - CockpitControlLayout.panelHalfHeightAlongZ()
            assertEquals(
                "${panel.name} 面板近边到底座后沿（用户 2026-12-09：与模型距离 5cm 左右）",
                CockpitControlLayout.PANEL_BASE_GAP_M,
                nearEdgeZ - CockpitControlLayout.baseBackZ(panel),
                1e-5f,
            )
            assertEquals("两块面板仍同高（相同摆放姿势）", CockpitControlLayout.PANEL_CENTER_Y_M, pose.centerM.y, 1e-5f)
        }
        assertTrue(
            "摇杆底座更浅 ⇒ 面板中心的局部 z 必须更小（共用会有一块离底座 10 cm）",
            CockpitControlLayout.panelCenterZ(Panel.STICK) < CockpitControlLayout.panelCenterZ(Panel.THROTTLE),
        )
    }

    @Test
    fun `推杆面板贴到 5 厘米后仍不碰满行程握把`() {
        val pose = CockpitControlPanelPose.of(Panel.THROTTLE, base, null)
        // 满行程（杆位 0）握把：滑架 max z = 0.070、握把半长 0.075 ⇒ 后沿 z = 0.145；
        // 竖直范围 0.058…0.176（见 tools/asset/build_flight_controls.py）。
        // 面板放低后离握把最近的是**后下角**（旧高度下是冠顶），两个角都要留够。
        for (cornerY in listOf(0.058f, 0.176f)) {
            val clearance = panelClearanceM(pose, Vec3(0f, cornerY, 0.145f))
            assertTrue(
                "面板本体到满行程握把后角（y=$cornerY）至少要留 4 cm，当前 ${clearance}m",
                clearance >= 0.040f,
            )
        }
    }

    /**
     * 点到面板**矩形本体**的最短距离（米）。
     *
     * 不能拿"中心距离减半高"当净距：面板是 0.270 × 0.0788 的矩形，
     * 点在横向落在板内时，最近点是板上的一点，净距就是法向距离。
     *
     * @param pose 面板位姿（世界）
     * @param pointM 待测点（世界，米）
     */
    private fun panelClearanceM(pose: CockpitControlPanelPose, pointM: Vec3): Float {
        val delta = pointM - pose.centerM
        val normal = Vec3.dot(delta, pose.toEye)
        val vertical = Vec3.dot(delta, pose.upAxis)
        val lateral = Vec3.dot(delta, pose.rightAxis)
        val overVertical =
            (kotlin.math.abs(vertical) - CockpitControlLayout.PANEL_HEIGHT_M * 0.5f).coerceAtLeast(0f)
        val overLateral =
            (kotlin.math.abs(lateral) - CockpitControlLayout.THROTTLE_PANEL_WIDTH_M * 0.5f).coerceAtLeast(0f)
        return kotlin.math.sqrt(normal * normal + overVertical * overVertical + overLateral * overLateral)
    }

    @Test
    fun `面板放低后下沿落在底座甲板顶面附近`() {
        val pose = CockpitControlPanelPose.of(Panel.THROTTLE, base, null)
        val halfHeight = CockpitControlLayout.PANEL_HEIGHT_M * 0.5f
        val lowerEdgeY = pose.centerM.y - halfHeight * sin(CockpitControlLayout.PANEL_TILT_RADIANS)
        val upperEdgeY = pose.centerM.y + halfHeight * sin(CockpitControlLayout.PANEL_TILT_RADIANS)
        // 推杆甲板顶 0.046、摇杆顶板 0.024（tools/asset/build_flight_controls.py）
        assertTrue(
            "用户 2026-12-09：面板要贴近底座 —— 下沿 ${lowerEdgeY}m 应在甲板顶面附近（0.03–0.06）",
            lowerEdgeY in 0.030f..0.060f,
        )
        assertTrue(
            "上沿 ${upperEdgeY}m 不能高到握把高度（那是改之前的 0.178）",
            upperEdgeY <= 0.110f,
        )
    }

    @Test
    fun `跃迁档下速度Min与速度0置灰`() {
        assertEquals("速度Min", CockpitControlLayout.label(Button.SPEED_MIN, CockpitStickMode.TURN))
        assertEquals("速度0", CockpitControlLayout.label(Button.SPEED_ZERO, CockpitStickMode.TURN))
        assertEquals("速度Max", CockpitControlLayout.label(Button.SPEED_MAX, CockpitStickMode.TURN))

        assertTrue(CockpitControlLayout.enabled(Button.SPEED_MIN, ThrottleTier.SUPERCRUISE))
        assertTrue(CockpitControlLayout.enabled(Button.SPEED_ZERO, ThrottleTier.SUBLIGHT))
        assertTrue(
            "跃迁档的 Min / 0 一律置灰（退化到命令层也是同一条判据）",
            !CockpitControlLayout.enabled(Button.SPEED_MIN, ThrottleTier.JUMP_STELLAR) &&
                !CockpitControlLayout.enabled(Button.SPEED_ZERO, ThrottleTier.JUMP_CLUSTER),
        )
        assertTrue(CockpitControlLayout.enabled(Button.SPEED_MAX, ThrottleTier.JUMP_STELLAR))
        assertTrue(CockpitControlLayout.enabled(Button.STICK_MODE, ThrottleTier.JUMP_STELLAR))
    }

    @Test
    fun `模式按钮的文案跟着模式变`() {
        assertEquals("转向模式", CockpitControlLayout.label(Button.STICK_MODE, CockpitStickMode.TURN))
        assertEquals("滚转模式", CockpitControlLayout.label(Button.STICK_MODE, CockpitStickMode.ROLL))
        assertEquals("横移模式", CockpitControlLayout.label(Button.STICK_MODE, CockpitStickMode.STRAFE))
    }
}
