package com.spacetraveler.starmap

import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.readout.StarMapMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 全息沙盘的纯逻辑：坐标变换、点云预算与剔除、飞船标记、交互状态机。
 *
 * 这些断言全部在 JVM 上跑，不需要模拟器 —— 因为"沙盘上画在哪"是纯数学，
 * 一旦它错了，模拟器截图只能告诉你"看起来不对"，说不出错在哪一层坐标。
 */
class StarMapSandboxTest {

    /**
     * 提示的中文那一份（日志 / 调试回执 / 中文界面都用它）。
     *
     * 状态机只产出结构化 [StarMapMessage]；断言读这里，才不用把句子写进状态机。
     */
    private fun StarMapControls.noticeText(): String =
        notice?.let { ReadoutTexts.Chinese.starMapMessage(it) }.orEmpty()

    // ------------------------------------------------------------------ 坐标

    /**
     * 核心不变式：`局部坐标 + 内容平移 = 直接换算的沙盘位置`。
     *
     * 这条成立，才能"顶点只建一次 + 每帧只写实体变换"；一旦漂了，
     * 表现是"星图标着某一个目标，实际画的是另一个位置"。
     */
    @Test
    fun `局部坐标加平移等于沙盘位置`() {
        val views = listOf(
            StarMapView.HOME,
            StarMapView.HOME.zoomedBy(-3),
            StarMapView.HOME.zoomedBy(-8).panned(20.0, -5.0, 3.0),
            StarMapView.HOME.orbited(0.7, -0.3),
        )
        val points = listOf(
            ChartVector.ZERO,
            ChartVector(120.0, -8.0, 44.0),
            ChartVector(-1500.0, 30.0, 900.0),
        )
        for (view in views) {
            val buildFocus = view.focusMpc
            val offset = StarMapSandbox.contentOffsetM(buildFocus, view)
            for (point in points) {
                val local = StarMapSandbox.localPointM(point, buildFocus, view)
                val direct = StarMapSandbox.sandboxPositionM(point, view)
                assertEquals(direct.x, local.x + offset.x, 1e-9)
                assertEquals(direct.y, local.y + offset.y, 1e-9)
                assertEquals(direct.z, local.z + offset.z, 1e-9)
            }
        }
    }

    /** 开局时模型边界球半径与壳半径的换算必须对得上。 */
    @Test
    fun `开局壳铺满模型边界球`() {
        val shellEdge = StarMapSandbox.sandboxPositionM(
            ChartVector(StarMapView.SHELL_RADIUS_MPC, 0.0, 0.0),
            StarMapView.HOME,
        ).length()
        // 壳半径 / 边界半径 = 1 / 1.10
        assertEquals(StarMapSandbox.MODEL_RADIUS_M / StarMapScale.MODEL_BOUNDARY_FRACTION, shellEdge, 1e-9)
    }

    /**
     * 模型直径必须**等于**桌面直径（用户 2026-11-13：「缩小到直径与圆柱桌面直径相同」）。
     *
     * 这条是需求，不是实现细节：写成同一个常量就是为了让它不可能单边漂掉。
     */
    @Test
    fun `模型边界球半径与桌子半径相等`() {
        assertEquals(StarMapSandbox.TABLE_RADIUS_M, StarMapSandbox.MODEL_RADIUS_M, 0f)
        assertEquals(
            2.0 * StarMapSandbox.TABLE_RADIUS_M,
            2.0 * StarMapSandbox.MODEL_RADIUS_M,
            1e-6,
        )
    }

    /** 拖转大约 3° 才算朝向过期；没上传过（NaN）不触发。 */
    @Test
    fun `星图转过约3度才重算光点朝向`() {
        assertFalse(ChartRotation.rotationStale(Double.NaN, 0.0, 1.0, 0.0))
        assertFalse(ChartRotation.rotationStale(0.55, 0.42, 0.57, 0.42))
        assertTrue(ChartRotation.rotationStale(0.55, 0.42, 0.55 + 0.2, 0.42))
        assertTrue(ChartRotation.rotationStale(0.55, 0.42, 0.55, 0.42 + 0.2))
    }

    /** 内容旋转必须与相机基互逆：右→+X、上→+Y、前→−Z。 */
    @Test
    fun `内容旋转与相机基互逆`() {
        val cases = listOf(0.0 to 0.0, 0.6 to 0.42, -1.2 to -0.5, 2.4 to 0.9)
        for ((yaw, pitch) in cases) {
            val basis = ChartCamera.basis(yaw, pitch)
            val rotation = ChartRotation.yawPitch(yaw, pitch)
            assertVectorEquals(ChartVector(1.0, 0.0, 0.0), rotation.rotate(basis.right), 1e-6, "right")
            assertVectorEquals(ChartVector(0.0, 1.0, 0.0), rotation.rotate(basis.up), 1e-6, "up")
            assertVectorEquals(ChartVector(0.0, 0.0, -1.0), rotation.rotate(basis.forward), 1e-6, "forward")
        }
    }

    /**
     * 光点四边形在**网格局部**朝 `inverse(内容旋转) · 眼睛`，实体再按内容旋转摆回去之后，
     * 世界朝向必须仍指向眼睛。
     *
     * 这就是"拖转星图后圆面变扁"的回归锁：网格是静态的，法线一旦按旧旋转烘进去，
     * 转动之后就会斜到眼睛侧面，圆面按 cos 收窄。锁住这条等式，重算逻辑才有意义。
     */
    @Test
    fun `局部朝向经内容旋转后仍指向眼睛`() {
        val eyeParent = ChartVector(1.35, 2.05, 0.62)
        // 网格局部坐标：相对内容原点、未被旋转的点与平移量（对应 pose.offsetM）
        val pointMesh = ChartVector(0.08, -0.03, 0.11)
        val offsetM = ChartVector(-0.2, 0.05, 0.3)
        val cases = listOf(0.0 to 0.0, 0.7 to 0.3, 2.1 to -0.8, -1.4 to 0.55)
        for ((yaw, pitch) in cases) {
            val rotation = ChartRotation.yawPitch(yaw, pitch)
            val inverse = ChartRotation(-rotation.x, -rotation.y, -rotation.z, rotation.w)
            // 与 `StarMapRig.eyeInMeshSpace` 同一套坐标：眼睛先减掉旋转后的平移量，再乘旋转的逆
            val eyeMesh = inverse.rotate(eyeParent) - offsetM
            val normalMesh = (eyeMesh - pointMesh).normalized()
            // 实体随后按 rotation 摆回去（p_parent = rotation · (p_mesh + offsetM)）
            val normalParent = rotation.rotate(normalMesh)
            val pointParent = rotation.rotate(pointMesh + offsetM)
            assertVectorEquals(
                (eyeParent - pointParent).normalized(),
                normalParent,
                1e-6,
                "yaw=${yaw} pitch=${pitch} 的法线",
            )
        }
    }

    /** 相机基是右手基，而且是水平不侧倾的（`right` 没有 Y 分量）。 */
    @Test
    fun `相机基是右手基且不侧倾`() {
        for ((yaw, pitch) in listOf(0.0 to 0.0, 0.9 to 0.3, -2.1 to -0.6)) {
            val basis = ChartCamera.basis(yaw, pitch)
            val cross = basis.right.cross(basis.up)
            assertVectorEquals(basis.forward * -1.0, cross, 1e-9, "right×up = −forward")
            assertEquals(0.0, basis.right.y, 1e-9)
        }
    }

    /** 正仰角 = 从上往下看：眼睛必须在焦点上方。 */
    @Test
    fun `正仰角时眼睛在焦点上方`() {
        val view = StarMapView.HOME
        assertTrue(view.eyeMpc().y > view.focusMpc.y)
    }

    // ------------------------------------------------------------------ 点云

    /** 放大到行星系尺度后，远处的群必须被剔除（不能在边界球外留孤点）。 */
    @Test
    fun `放大后边界外的光点被剔除`() {
        val catalog = syntheticCatalog()
        // 这批群成员只有 1–30，开局视半径下不到 1 像素，不会进点云。放到刚好能看见的尺度再测剔除。
        val wideView = StarMapView.HOME.copy(
            viewRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC / StarMapDotSize.CAP_PIXELS,
        )
        val home = StarMapPointCloud.universeCloud(catalog, wideView, wideView.focusMpc)
        assertTrue("这个尺度应该有很多点", home.count > 0)

        // 聚焦到第一个群并放大：其它群跑到边界外
        val target = catalog.groups.first().positionMpc
        val zoomed = StarMapView.HOME.copy(focusMpc = target, viewRadiusMpc = 0.4)
        val near = StarMapPointCloud.universeCloud(catalog, zoomed, zoomed.focusMpc)
        assertTrue("放大后点数必须变少（说明真的在剔除）", near.count < home.count)
        // 保留下来的点必须真的在边界球里（用它们的世界位置反算）
        for (index in 0 until near.count) {
            val dx = near.positionsM[index * 3].toDouble()
            val dy = near.positionsM[index * 3 + 1].toDouble()
            val dz = near.positionsM[index * 3 + 2].toDouble()
            assertTrue(kotlin.math.sqrt(dx * dx + dy * dy + dz * dz) <= StarMapSandbox.MODEL_RADIUS_M + 1e-6)
        }
    }

    /** 点云预算：超出预算时正好抽稀到预算，不是全部画出来。 */
    @Test
    fun `点云按预算抽稀`() {
        val catalog = syntheticCatalog()
        val visible = StarMapView.HOME.copy(
            viewRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC / StarMapDotSize.CAP_PIXELS,
        )
        val cloud = StarMapPointCloud.universeCloud(
            catalog = catalog,
            view = visible,
            buildFocusMpc = visible.focusMpc,
            budget = 40,
        )
        assertEquals(40, cloud.count)
        assertEquals(40 * StarMapCloud.VERTICES_PER_DOT, cloud.dotVertexCount)
    }

    /** 抽稀必须稳定：同一份星表连算两次得到同一批点（不会"缩放一下就换了一批星星"）。 */
    @Test
    fun `抽稀稳定`() {
        val catalog = syntheticCatalog()
        val view = StarMapView.HOME
        val first = StarMapPointCloud.universeCloud(catalog, view, view.focusMpc, budget = 30)
        val second = StarMapPointCloud.universeCloud(catalog, view, view.focusMpc, budget = 30)
        assertEquals(first.count, second.count)
        for (index in 0 until first.count * 3) {
            assertEquals(first.positionsM[index], second.positionsM[index], 0f)
        }
    }

    /** 空星表不炸，返回空点云。 */
    @Test
    fun `空星表给出空点云`() {
        val catalog = ChartCatalog(emptyList(), IntArray(0), IntArray(0))
        val cloud = StarMapPointCloud.universeCloud(catalog, StarMapView.HOME, ChartVector.ZERO)
        assertEquals(0, cloud.count)
    }

    // -------------------------------------------------------------- 飞船标记

    /** 壳半透明（地图已移动）时，飞船在边界里：绿色线框（未在途中）。 */
    @Test
    fun `飞船在边界里显示绿色轮廓`() {
        val shifted = shiftedShellView()
        // 前置：壳半透明，内部（含标记）才看得见
        assertEquals(0.50, shifted.cmbOpacity(), 1e-12)
        val marker = shipMarkerOf(ChartVector(100.0, 0.0, 0.0), shifted, inTransit = false)
        assertEquals(ShipMarkerStyle.DOCKED_OUTLINE, marker.style)
        assertTrue(marker.visible)
        // 位置就是沙盘位置（未旋转：由内容实体继承）
        val expected = StarMapSandbox.sandboxPositionM(ChartVector(100.0, 0.0, 0.0), shifted)
        assertEquals(expected.x, marker.positionM.x, 1e-9)
    }

    /**
     * 壳不透明（开局姿势）时标记不画，哪怕飞船就在边界里。
     *
     * 负责人 2026-11-15 第 1 条：壳不透明时飞船标记不可见，与光点、絮状结构同一条判据。
     * 观感上不透明壳本来就把中心那段挡住，改的是规则一致：不再画一层看不见的东西。
     */
    @Test
    fun `壳不透明时飞船标记不画`() {
        val home = StarMapView.HOME
        assertEquals(1.0, home.cmbOpacity(), 1e-12)
        assertFalse(StarMapScale.interiorVisible(home))
        // 一个在球心、一个在 100 Mpc：两者都该藏（判据与位置无关）
        for (ship in listOf(ChartVector.ZERO, ChartVector(100.0, 0.0, 0.0))) {
            assertEquals(ShipMarkerStyle.HIDDEN, shipMarkerOf(ship, home, inTransit = false).style)
            assertEquals(ShipMarkerStyle.HIDDEN, shipMarkerOf(ship, home, inTransit = true).style)
        }
    }

    /** 途中改成红色半透明。 */
    @Test
    fun `飞船在途中显示红色实心`() {
        val marker = shipMarkerOf(ChartVector(100.0, 0.0, 0.0), shiftedShellView(), inTransit = true)
        assertEquals(ShipMarkerStyle.TRANSIT_SOLID, marker.style)
    }

    /**
     * 标记投影面积是放大前的 2 倍（负责人 2026-11-15："标识太小了，面积需增大到当前 2 倍左右"）。
     *
     * 面积 ∝ 半径² ⇒ 半径应乘 √2。锁的是这个关系，不是具体毫米数：
     * 以后要再调大小，改 `SHIP_MARKER_RADIUS_M` 时把这条一起改，别让"2 倍"悄悄漂掉。
     */
    @Test
    fun `飞船标记面积是瞄准圈贴合版的两倍`() {
        val fitsReticle = StarMapSandbox.RETICLE_RADIUS_M * 0.82f
        val ratio = (StarMapSandbox.SHIP_MARKER_RADIUS_M / fitsReticle).toDouble()
        assertEquals(2.0, ratio * ratio, 1e-3)
        // 顺带锁住"现在比黄圈大"：半径已超过瞄准圈半径
        assertTrue(StarMapSandbox.SHIP_MARKER_RADIUS_M > StarMapSandbox.RETICLE_RADIUS_M)
    }

    /**
     * 壳半透明视图：开局姿势平移 2 Mpc。
     *
     * 飞船标记的常规用例用它做前提 —— 开局壳不透明时标记按设计不画（见上一条）。
     */
    private fun shiftedShellView(): StarMapView =
        StarMapView.HOME.panned(rightMpc = 2.0, upMpc = 0.0, forwardMpc = 0.0)

    /** 飞船在边界外：隐藏，而且位置不参与绘制（不能留一个球外的孤点）。 */
    @Test
    fun `飞船在边界外隐藏`() {
        // 放大后 100 Mpc 处已经在边界球外（zoomedBy 单次最多 6 格，所以连缩几次）
        val zoomed = (0 until 6).fold(StarMapView.HOME) { view, _ -> view.zoomedBy(-2) }
        // 放大后壳装不下 ⇒ 壳隐藏、内部可见：这里被藏的原因必须是"出了边界"，不是壳不透明
        assertEquals(0.0, zoomed.cmbOpacity(), 1e-12)
        assertTrue(StarMapScale.interiorVisible(zoomed))
        assertFalse(StarMapScale.insideModel(ChartVector(100.0, 0.0, 0.0), zoomed))
        val marker = shipMarkerOf(ChartVector(100.0, 0.0, 0.0), zoomed, inTransit = false)
        assertEquals(ShipMarkerStyle.HIDDEN, marker.style)
        assertFalse(marker.visible)
    }

    /** 不知道飞船在哪时不画（而不是画在原点）。 */
    @Test
    fun `不知道飞船位置时不画`() {
        assertEquals(ShipMarkerStyle.HIDDEN, shipMarkerOf(null, StarMapView.HOME, false).style)
    }

    // -------------------------------------------------------------- 交互状态

    /**
     * 锁定**也**能缩放（2026-11-27 星图导航联动起）。
     *
     * 旧需求是"锁定后星图无法放大和缩小"；联动引入后瞄准圈跟着"下一个航点"走，
     * 不再靠冻结视角维持对齐，星图按"可以抓住的三维物体"对待 —— 玩家随时能放大。
     */
    @Test
    fun `锁定后仍可缩放`() {
        val catalog = syntheticCatalog()
        val locked = StarMapControls().copy(lockedId = "chart:group/1", lockedName = "星系群 PGC 1")
        val zoomed = locked.zoom(-2, catalog)
        assertTrue(zoomed.view.viewRadiusMpc < locked.view.viewRadiusMpc)
        assertTrue(zoomed.canZoom)
        assertEquals(locked.lockedId, zoomed.lockedId)
    }

    /**
     * 锁定**也**能拖动星图（2026-11-27 星图导航联动起）。
     *
     * 与「定位」不同：定位会把焦点抢到飞船身上、把瞄准圈从目标挪开，所以仍锁着；
     * 拖拽是玩家的主动操作，属于"抓住三维物体"的常规手势。
     */
    @Test
    fun `锁定后仍可平移星图`() {
        val locked = StarMapControls().copy(lockedId = "chart:group/1", lockedName = "星系群 PGC 1")
        val panned = locked.pan(rightMeters = 0.05, upMeters = 0.0, forwardMeters = 0.0)
        assertTrue(panned.view != locked.view)
        assertTrue(panned.canPan)
        assertEquals(locked.lockedId, panned.lockedId)
        // 旋转仍可用
        assertTrue(locked.orbit(0.2, 0.0).view != locked.view)
        // 未锁定时平移照常生效
        val free = StarMapControls()
        assertTrue(free.pan(0.05, 0.0, 0.0).view != free.view)
        assertTrue(free.canPan)
    }

    /** 调试指令可以在锁定时直接跳到星系层视半径。 */
    @Test
    fun `调试视半径不受锁定限制`() {
        val catalog = syntheticCatalog()
        val locked = StarMapControls().copy(lockedId = "chart:group/1", lockedName = "星系群 PGC 1")
        val jumped = locked.debugViewRadius(0.2, catalog)
        assertEquals(0.2, jumped.view.viewRadiusMpc, 1e-9)
        assertEquals(StarMapLevel.GALAXY, jumped.view.level)
        assertEquals(locked.lockedId, jumped.lockedId)
        val clamped = locked.debugViewRadius(1.0e9, catalog)
        assertEquals(StarMapView.HOME_VIEW_RADIUS_MPC, clamped.view.viewRadiusMpc, 1.0)
    }

    /** 一直放大到停住时，焦点落在最近的恒星上，点云是这一颗行星系。 */
    @Test
    fun `放到最近时画出行星系`() {
        val catalog = ChartCatalog(
            groups = listOf(GalaxyGroupRecord(7, 3, ChartVector(0.12, 0.0, 0.0))),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )
        var controls = StarMapControls()
        repeat(12) { controls = controls.zoom(-6, catalog) }
        assertTrue(StarMapScale.showsWholeSystem(catalog, controls.view.focusMpc, controls.view.viewRadiusMpc))
        assertTrue(controls.view.viewRadiusMpc > StarMapScale.MIN_VIEW_MPC * 100.0)
        val cloud = StarMapPointCloud.systemCloud(catalog, controls.view, controls.view.focusMpc)
        assertTrue(cloud.count >= 2)
    }

    /** 未锁定时可以缩放，并且真的变了。 */
    @Test
    fun `未锁定可以缩放`() {
        val catalog = syntheticCatalog()
        val zoomed = StarMapControls().zoom(-2, catalog)
        assertTrue(zoomed.view.viewRadiusMpc < StarMapView.HOME.viewRadiusMpc)
    }

    /** 锁定按钮把瞄准圈里的目标写进 `lockedId`（id 走 `StarMapTargets` 的三层路径）。 */
    @Test
    fun `锁定写入星图目标 id`() {
        val catalog = syntheticCatalog()
        // 把焦点放在某个群上：星系团区域档一定能锁
        val group = catalog.groups[3]
        val controls = StarMapControls(view = StarMapView.HOME.copy(focusMpc = group.positionMpc))
        val locked = controls.toggleLock(catalog)
        assertNotNull(locked.lockedId)
        assertEquals(StarMapTargets.clusterIdOf(group.pgc), locked.lockedId)
        assertTrue(locked.noticeText().contains("已锁定"))
    }

    /** 圈里没有东西时锁定不动，只给提示。 */
    @Test
    fun `空域锁定不生效`() {
        val catalog = syntheticCatalog()
        // 焦点在很远的地方：捕获半径内没有群
        val controls = StarMapControls(view = StarMapView.HOME.copy(focusMpc = ChartVector(9000.0, 9000.0, 9000.0)))
        val result = controls.toggleLock(catalog)
        assertNull(result.lockedId)
        assertTrue(result.noticeText().isNotEmpty())
    }

    /** 再次点锁定 = 解锁，视角保持不动。 */
    @Test
    fun `再点一次锁定是解锁`() {
        val catalog = syntheticCatalog()
        val group = catalog.groups[2]
        val locked = StarMapControls(view = StarMapView.HOME.copy(focusMpc = group.positionMpc)).toggleLock(catalog)
        val unlocked = locked.toggleLock(catalog)
        assertNull(unlocked.lockedId)
        assertEquals(locked.view, unlocked.view)
    }

    /** 定位飞船：把焦点搬到飞船位置，缩放不变。 */
    @Test
    fun `定位飞船把焦点移到飞船`() {
        val ship = ChartVector(12.0, 3.0, -7.0)
        val before = StarMapControls()
        val after = before.locateShip(ship)
        assertEquals(ship.x, after.view.focusMpc.x, 1e-12)
        assertEquals(before.view.viewRadiusMpc, after.view.viewRadiusMpc, 1e-12)
    }

    /**
     * 定位引发的星图偏移与手动移动是**同一套判据**（负责人 2026-11-15 第 2 条）。
     *
     * 视半径不变；壳装得下时按位移判半透明，装不下时隐藏。
     * "同一套"做成逐字段相等：定位后的视角必须和"手动把焦点挪到同一个世界点"完全一样。
     */
    @Test
    fun `定位与手动移动给出同一个视角`() {
        val before = StarMapControls()
        // 1000 Mpc：位移 > 1 Mpc（半透明），壳仍装得下（1000 + 13930 < 15323）
        val near = ChartVector(1000.0, 0.0, 0.0)
        val located = before.locateShip(near).view
        val manuallyMoved = before.view.copy(focusMpc = near)
        assertEquals(manuallyMoved, located)
        assertEquals(0.50, located.cmbOpacity(), 1e-12)
        assertTrue(StarMapScale.interiorVisible(located))
        assertEquals(before.view.viewRadiusMpc, located.viewRadiusMpc, 0.0)
        // 此时标记重新出现：壳半透明，飞船（焦点）就在瞄准圈里
        assertEquals(ShipMarkerStyle.DOCKED_OUTLINE, shipMarkerOf(near, located, false).style)
    }

    /** 定位到很远（壳装不下）：壳隐藏，标记仍在（标记在边界里）。 */
    @Test
    fun `定位到远处时壳隐藏而标记保留`() {
        val far = ChartVector(5000.0, 0.0, 0.0)
        val located = StarMapControls().locateShip(far).view
        assertEquals(0.0, located.cmbOpacity(), 1e-12)
        assertTrue(StarMapScale.interiorVisible(located))
        assertEquals(StarMapView.HOME_VIEW_RADIUS_MPC, located.viewRadiusMpc, 1e-9)
        val marker = shipMarkerOf(far, located, inTransit = false)
        assertEquals(ShipMarkerStyle.DOCKED_OUTLINE, marker.style)
        // 焦点=飞船 ⇒ 标记落在沙盘中心
        assertEquals(0.0, marker.positionM.length(), 1e-9)
    }

    /** 定位到银河系（开局焦点）：地图没动，壳仍不透明，标记仍不画。 */
    @Test
    fun `定位到开局焦点时壳仍不透明且标记不画`() {
        val located = StarMapControls().locateShip(ChartVector.ZERO).view
        assertEquals(StarMapView.HOME, located)
        assertEquals(1.0, located.cmbOpacity(), 1e-12)
        assertEquals(ShipMarkerStyle.HIDDEN, shipMarkerOf(ChartVector.ZERO, located, false).style)
    }

    /** 锁定时不能定位飞船 / 不能复位。 */
    @Test
    fun `锁定后定位飞船与复位都不可用`() {
        val locked = StarMapControls().copy(lockedId = "chart:group/1", lockedName = "X")
        val ship = ChartVector(1.0, 0.0, 0.0)
        assertEquals(locked.view, locked.locateShip(ship).view)
        assertEquals(locked.view, locked.reset().view)
        assertFalse(locked.canLocateShip(ship))
        assertFalse(locked.canReset)
    }

    /** 复位回到开局视角。 */
    @Test
    fun `复位回到开局视角`() {
        val moved = StarMapControls().orbit(1.1, -0.4).zoom(-4, syntheticCatalog())
        assertFalse(moved.view == StarMapView.HOME)
        assertEquals(StarMapView.HOME, moved.reset().view)
    }

    /** 外部解锁 / 外部锁定都要能镜像到星图上（真值在飞行会话，星图只显示）。 */
    @Test
    fun `外部锁定镜像到星图`() {
        val target = StarMapTargets.clusterTargetOf(syntheticCatalog().groups.first())
        assertNotNull(target)
        val mirrored = StarMapControls().mirrorLock(target)
        assertEquals(target!!.id, mirrored.lockedId)
        assertNull(mirrored.mirrorLock(null).lockedId)
    }

    // ------------------------------------------------------------------ 工具

    /** 断言两个 `ChartVector` 逐分量接近。 */
    private fun assertVectorEquals(expected: ChartVector, actual: ChartVector, tolerance: Double, label: String) {
        assertTrue(
            "$label: expected=$expected actual=$actual",
            abs(expected.x - actual.x) <= tolerance &&
                abs(expected.y - actual.y) <= tolerance &&
                abs(expected.z - actual.z) <= tolerance,
        )
    }

    /**
     * 一份合成的星系群表：比真表小得多，但结构一致（位置 / 成员数 / 近邻连线）。
     *
     * 用合成表而不是 38k 行的真表：单测要在毫秒级跑完，而且要能断言"哪一群被抽到"。
     */
    private fun syntheticCatalog(): ChartCatalog {
        val groups = ArrayList<GalaxyGroupRecord>(400)
        var seed = 12345L
        fun nextDouble(): Double {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            return ((seed ushr 11).toDouble() / (1L shl 53).toDouble())
        }
        repeat(400) { index ->
            // 半径 3–600 Mpc 的球内均匀分布（与真表的量级一致）
            val radius = 3.0 + nextDouble() * 597.0
            val cosLatitude = nextDouble() * 2.0 - 1.0
            val sinLatitude = kotlin.math.sqrt(1.0 - cosLatitude * cosLatitude)
            val longitude = nextDouble() * Math.PI * 2.0
            groups += GalaxyGroupRecord(
                pgc = 1000 + index,
                memberCount = 1 + (nextDouble() * 30.0).toInt(),
                positionMpc = ChartVector(
                    radius * sinLatitude * kotlin.math.cos(longitude),
                    radius * cosLatitude,
                    radius * sinLatitude * kotlin.math.sin(longitude),
                ),
            )
        }
        val positions = groups.map { it.positionMpc }
        val (from, to) = ChartCatalog.linkNearest(positions, ChartCatalog.LINK_SEPARATION_MPC, 1)
        return ChartCatalog(groups, from, to)
    }
}
