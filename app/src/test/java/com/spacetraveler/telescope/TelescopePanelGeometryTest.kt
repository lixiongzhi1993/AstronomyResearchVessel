package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [TelescopePanelLayout]：控制屏面几何与刻度换算的纯函数锁。
 *
 * ## 钉住的用户口径（2026-12-02）
 *
 * - 无放大时，左条从上划到下 = 整个最大俯仰行程 `2θ_max`；下条从左划到右 = 整个最大方位行程；
 * - 放大 `M` 倍时，满行程除以 `M`；
 * - 两条刻度**每格角度不同**，严格按屏幕长宽比缩放。
 *
 * `θ_max` 取 46°（本项目球冠舷窗的实际值）作为典型值。
 */
class TelescopePanelGeometryTest {

    /** 指向锥半角（屏幕测试用的典型值：46°）。 */
    private val thetaMax = Math.toRadians(46.0)

    @Test
    fun `面板尺寸与刻度数量是资产事实`() {
        assertEquals(0.186, TelescopePanelLayout.WIDTH_M, 1e-12)
        assertEquals(0.112, TelescopePanelLayout.HEIGHT_M, 1e-12)
        assertEquals(14, TelescopePanelLayout.verticalTickCount())
        assertEquals(23, TelescopePanelLayout.horizontalTickCount())
    }

    @Test
    fun `无放大时满行程等于整个最大转角`() {
        assertEquals(2.0 * thetaMax, TelescopePanelLayout.fullStrokeRadians(thetaMax, 1.0), 1e-12)
    }

    @Test
    fun `放大 M 倍时满行程除以 M`() {
        listOf(2.0, 10.0, 300.0, 3000.0).forEach { magnification ->
            assertEquals(
                2.0 * thetaMax / magnification,
                TelescopePanelLayout.fullStrokeRadians(thetaMax, magnification),
                1e-12,
            )
        }
        // 非法倍率按 1× 处理，不能出现除零 / NaN
        assertEquals(2.0 * thetaMax, TelescopePanelLayout.fullStrokeRadians(thetaMax, 0.0), 1e-12)
        assertEquals(2.0 * thetaMax, TelescopePanelLayout.fullStrokeRadians(thetaMax, Double.NaN), 1e-12)
    }

    @Test
    fun `满行程拖动量直接映射到角度`() {
        assertEquals(
            2.0 * thetaMax,
            TelescopePanelLayout.pitchDeltaRadians(deltaV = 1.0, thetaMaxRadians = thetaMax, magnification = 1.0),
            1e-12,
        )
        assertEquals(
            -2.0 * thetaMax,
            TelescopePanelLayout.yawDeltaRadians(deltaU = 1.0, thetaMaxRadians = thetaMax, magnification = 1.0),
            1e-12,
        )
    }

    @Test
    fun `每格角度比等于面板长短边比`() {
        val pitchPerTick = TelescopePanelLayout.pitchPerTickRadians(thetaMax, 1.0)
        val yawPerTick = TelescopePanelLayout.yawPerTickRadians(thetaMax, 1.0)
        assertEquals(
            TelescopePanelLayout.WIDTH_M / TelescopePanelLayout.HEIGHT_M,
            pitchPerTick / yawPerTick,
            1e-12,
        )
        // 竖条更长（格数更少），所以每格对应更大的角度
        assertEquals(true, pitchPerTick > yawPerTick)
        // 每格 × 实际可用格数 = 满行程（横条铺不满 0.186 m，最后一格是 0.184–0.192 m 的余量）
        assertEquals(2.0 * thetaMax, pitchPerTick * (TelescopePanelLayout.HEIGHT_M / TelescopePanelLayout.TICK_SPACING_M), 1e-9)
        assertEquals(2.0 * thetaMax, yawPerTick * (TelescopePanelLayout.WIDTH_M / TelescopePanelLayout.TICK_SPACING_M), 1e-9)
    }

    @Test
    fun `射线垂直打中面板中心得到 u v 为一半`() {
        val frame = flatFrame()
        val hit =
            TelescopePanelLayout.hit(
                frame,
                TelescopePanelRay(originM = DoubleVec3(0.0, 0.0, 1.0), directionM = DoubleVec3(0.0, 0.0, -1.0)),
            )
        assertNotNull(hit)
        assertEquals(0.5, hit!!.u, 1e-12)
        assertEquals(0.5, hit.v, 1e-12)
        assertEquals(1.0, hit.distanceM, 1e-12)
        // 面板正中现在是**准星命中区**（点它 = 锁定 / 解除锁定），不再是只显示的预览区
        assertEquals(TelescopePanelZone.RETICLE, hit.zone)
    }

    @Test
    fun `平行射线与背后交点都不产生命中`() {
        val frame = flatFrame()
        assertNull(
            TelescopePanelLayout.hit(
                frame,
                TelescopePanelRay(originM = DoubleVec3(0.0, 0.0, 1.0), directionM = DoubleVec3(1.0, 0.0, 0.0)),
            ),
        )
        assertNull(
            TelescopePanelLayout.hit(
                frame,
                TelescopePanelRay(originM = DoubleVec3(0.0, 0.0, 1.0), directionM = DoubleVec3(0.0, 0.0, 1.0)),
            ),
        )
    }

    @Test
    fun `射线划出面板仍然给越界的 u v`() {
        val frame = flatFrame()
        val halfWidth = TelescopePanelLayout.WIDTH_M * 0.5
        val hit =
            TelescopePanelLayout.hit(
                frame,
                TelescopePanelRay(
                    originM = DoubleVec3(halfWidth * 2.0, 0.0, 1.0),
                    directionM = DoubleVec3(0.0, 0.0, -1.0),
                ),
            )
        assertNotNull(hit)
        assertEquals(1.5, hit!!.u, 1e-9)
        assertEquals(false, hit.inside)
        assertEquals(TelescopePanelZone.OUTSIDE, hit.zone)
    }

    @Test
    fun `平台米制落点覆盖准星和三条刻度但排除屏幕后方`() {
        val frame = flatFrame()
        for ((uv, zone) in listOf(
            (0.5 to 0.5) to TelescopePanelZone.RETICLE,
            (0.05 to 0.6) to TelescopePanelZone.LEFT_PITCH,
            (0.95 to 0.4) to TelescopePanelZone.RIGHT_ZOOM,
            (0.5 to 0.07) to TelescopePanelZone.BOTTOM_YAW,
        )) {
            val point = frame.pointAt(uv.first, uv.second, 0.003)
            assertEquals(zone, TelescopePanelLayout.project(frame, point)?.zone)
            assertNull(TelescopePanelLayout.project(frame, point - frame.normal * 0.05))
        }
    }

    @Test
    fun `捏住刻度后沿屏幕两轴拖动 深度变化不改变读数`() {
        val frame = flatFrame()
        val start = TelescopePanelHit(0.05, 0.6, 1.0)
        val delta = frame.rightAxis * (0.2 * frame.widthM) + frame.upAxis * (0.5 * frame.heightM) + frame.normal * 0.3
        val moved = requireNotNull(TelescopePanelLayout.dragHit(frame, start, delta))
        assertEquals(0.25, moved.u, 1e-6)
        assertEquals(1.1, moved.v, 1e-6)
        assertNull(TelescopePanelLayout.dragHit(frame, start, frame.normal * Double.NaN))
    }

    @Test
    fun `分区按三条边加中央准星`() {
        assertEquals(TelescopePanelZone.LEFT_PITCH, TelescopePanelLayout.zoneOf(0.05, 0.5))
        assertEquals(TelescopePanelZone.RIGHT_ZOOM, TelescopePanelLayout.zoneOf(0.95, 0.5))
        assertEquals(TelescopePanelZone.BOTTOM_YAW, TelescopePanelLayout.zoneOf(0.5, 0.05))
        // 正中央 = 准星命中区（点它锁定 / 解除锁定）
        assertEquals(TelescopePanelZone.RETICLE, TelescopePanelLayout.zoneOf(0.5, 0.5))
        // 中间偏上但不在准星小方块里 = 只显示不响应的预览区
        assertEquals(TelescopePanelZone.PREVIEW, TelescopePanelLayout.zoneOf(0.5, 0.75))
        assertEquals(TelescopePanelZone.PREVIEW, TelescopePanelLayout.zoneOf(0.3, 0.5))
        // 左下角：下条优先（否则"从左划到右"会在角上断掉）
        assertEquals(TelescopePanelZone.BOTTOM_YAW, TelescopePanelLayout.zoneOf(0.05, 0.05))
        assertEquals(TelescopePanelZone.OUTSIDE, TelescopePanelLayout.zoneOf(-0.01, 0.5))
        assertEquals(TelescopePanelZone.OUTSIDE, TelescopePanelLayout.zoneOf(Double.NaN, 0.5))
    }

    @Test
    fun `准星命中区是中央一块小方块`() {
        val halfU = TelescopePanelLayout.reticleHalfU()
        val halfV = TelescopePanelLayout.reticleHalfV()
        // 物理尺寸 18×18 mm：横竖各按自己的边长换算（与画出来的 30 mm 十字同步放大）
        assertEquals(0.018 / TelescopePanelLayout.WIDTH_M, halfU, 1e-12)
        assertEquals(0.018 / TelescopePanelLayout.HEIGHT_M, halfV, 1e-12)
        // 必须比"整块画面"小得多，否则点星空与点准星没区别。
        // 上限按各自边长换算：18 mm / 186 mm ≈ 0.10，18 mm / 112 mm ≈ 0.16 —— 竖向上限必须跟着
        // 屏更窄这一事实放宽（0.15 会让"横向合格、纵向不合格"，而 16% 的实际手感仍是"中央一小块"）。
        assertEquals(true, halfU < 0.15)
        assertEquals(true, halfV < 0.20)
        // 面积占比仍必须远小于半屏，这才是"点星空 ≠ 点准星"的判据
        assertEquals(true, halfU * halfV < 0.02)
        // 命中区必须**包住整块画出来的准星**（2026-12-02 第三次改后臂长 7.5 mm），
        // 否则"点在准星臂上却没锁定"；命中区仍保留 18 mm 的余量，点准星附近也算点准星。
        assertEquals(true, TelescopePanelLayout.RETICLE_HALF_WIDTH_M >= 0.0075)
        assertEquals(true, TelescopePanelLayout.RETICLE_HALF_HEIGHT_M >= 0.0075)
        assertEquals(TelescopePanelZone.RETICLE, TelescopePanelLayout.zoneOf(0.5 + halfU * 0.9, 0.5 + halfV * 0.9))
        assertEquals(TelescopePanelZone.PREVIEW, TelescopePanelLayout.zoneOf(0.5 + halfU * 1.5, 0.5))
    }

    @Test
    fun `准星线宽臂长与中心空白符合 2026-12-02 第三次要求`() {
        val lineHalf = TelescopePanelLayout.RETICLE_LINE_HALF_WIDTH_M
        val armHalf = TelescopePanelLayout.RETICLE_ARM_HALF_M
        val holeHalf = TelescopePanelLayout.RETICLE_CENTER_HOLE_HALF_M
        // ① 线宽 = 上一版（2.6 mm）的 1/3 ≈ 0.87 mm
        assertEquals(0.0026 / 3.0, lineHalf * 2.0, 5e-5)
        // ② 四臂长 = 上一版（15 mm）的 1/2 = 7.5 mm
        assertEquals(0.015 / 2.0, armHalf, 1e-9)
        // ③ 臂必须长于"中心空白"，否则准星退化成四个孤立方块、读不出十字
        assertEquals(true, armHalf > holeHalf)
        // ④ 中心空白必须比瞄准光点（核心 + 2.8× 光晕）更宽，否则光晕仍被四条臂压住
        //    判据用像素口径：空白 4.1 mm 在 1.2 px/mm（实测屏面尺度）下 ≈ 5 px，够一颗光点完整露出
        assertEquals(true, holeHalf * 2.0 >= 0.004)
        assertEquals(true, holeHalf * 2.0 * 1000.0 * 1.2 >= 4.0)
        // ⑤ 十字必须整体落在命中区里，否则"点在臂上却没锁定"
        assertEquals(true, armHalf < TelescopePanelLayout.RETICLE_HALF_WIDTH_M)
        // ⑥ 15 mm 见方的准星仍然"小"：面积不超过显示区的 3%
        val area = (armHalf * 2.0) * (armHalf * 2.0)
        assertEquals(true, area / (TelescopePanelLayout.WIDTH_M * TelescopePanelLayout.HEIGHT_M) < 0.03)
        // ⑦ 十字在屏上仍然成"十字"而不是几个点：整块跨度在 1.2 px/mm 下约 18 px
        assertEquals(true, armHalf * 2.0 * 1000.0 * 1.2 >= 15.0)
    }

    @Test
    fun `星场铺满整块显示区`() {
        // 投影半径 = 面板半对角线：矩形四角正好贴住视场圆，画面铺满且不拉扁
        val expected = kotlin.math.hypot(TelescopePanelLayout.WIDTH_M * 0.5, TelescopePanelLayout.HEIGHT_M * 0.5)
        assertEquals(expected, TelescopePanelLayout.fieldRadiusM(), 1e-12)
        assertEquals(true, TelescopePanelLayout.fieldRadiusM() > TelescopePanelLayout.WIDTH_M * 0.5)
        assertEquals(true, TelescopePanelLayout.fieldRadiusM() > TelescopePanelLayout.HEIGHT_M * 0.5)
    }

    @Test
    fun `支架屏画幅是目镜视场圆的内接矩形`() {
        // 用户 2026-12-03 的口径：「目镜圆形显示屏中扣出来一个内接矩形区域显示到支架屏」。
        val halfW = TelescopePanelLayout.WIDTH_M * 0.5
        val halfH = TelescopePanelLayout.HEIGHT_M * 0.5
        val radius = TelescopePanelLayout.fieldRadiusM()
        // ① 四角正好落在圆上：halfW² + halfH² = R²（否则四角出圆 / 圆内留白）
        assertEquals(radius * radius, halfW * halfW + halfH * halfH, 1e-12)
        // ② 两个方向各自保留的比例：左右 ≈ 0.857、上下 ≈ 0.516
        assertEquals(halfW / radius, TelescopePanelLayout.fieldInsetHalfU(), 1e-12)
        assertEquals(halfH / radius, TelescopePanelLayout.fieldInsetHalfV(), 1e-12)
        assertEquals(0.857, TelescopePanelLayout.fieldInsetHalfU(), 0.002)
        assertEquals(0.516, TelescopePanelLayout.fieldInsetHalfV(), 0.002)
        // ③ 内接矩形的归一化半对角线 = 1：面板的四角就是视场圆的四个交点
        val cornerX = halfW / radius
        val cornerY = halfH / radius
        assertEquals(1.0, kotlin.math.hypot(cornerX, cornerY), 1e-12)
        // ④ 面板长宽比（1.66）不能被"铺满"改写：换成半宽当半径会让上下的星星错位
        assertEquals(
            TelescopePanelLayout.WIDTH_M / TelescopePanelLayout.HEIGHT_M,
            cornerX / cornerY,
            1e-12,
        )
    }

    @Test
    fun `面板平面由两个关节旋转决定`() {
        // 单位关节 = 资产静止姿态 R0：平面法线仍是屏幕本地 −Z 经 R0 转出来的方向
        val frame =
            TelescopePanelLayout.frameOf(
                armRotation = com.spacetraveler.math.DoubleQuat.IDENTITY,
                wristRotation = com.spacetraveler.math.DoubleQuat.IDENTITY,
                assemblyPositionM = DoubleVec3(0.0, 0.0, 0.0),
                assemblyRotation = com.spacetraveler.math.DoubleQuat.IDENTITY,
                scale = 1.0,
            )
        val expected = TelescopePanelLayout.REST_ROTATION.rotate(DoubleVec3(0.0, 0.0, -1.0)).normalized()
        assertEquals(expected.x, frame.normal.x, 1e-12)
        assertEquals(expected.y, frame.normal.y, 1e-12)
        assertEquals(expected.z, frame.normal.z, 1e-12)
        // 正交基
        assertEquals(1.0, frame.rightAxis.length(), 1e-12)
        assertEquals(1.0, frame.upAxis.length(), 1e-12)
        assertEquals(0.0, DoubleVec3.dot(frame.rightAxis, frame.upAxis), 1e-12)
        assertEquals(0.0, DoubleVec3.dot(frame.normal, frame.rightAxis), 1e-12)
    }

    @Test
    fun `观测者的右是屏幕局部负 X`() {
        // 屏面正面朝本地 −Z（右手系）⇒ 本地 +X 落在观测者左手边。
        // 2026-12-02 用户反馈「标尺互动时望远镜转向方向不符合需求」，根因就是这里取过 +X：
        // 射线打在屏幕左边却算出 u>0.5，于是"右滑"实际发生在左侧 ⇒ 整体反向。
        val frame =
            TelescopePanelLayout.frameOf(
                armRotation = com.spacetraveler.math.DoubleQuat.IDENTITY,
                wristRotation = com.spacetraveler.math.DoubleQuat.IDENTITY,
                assemblyPositionM = DoubleVec3(0.0, 0.0, 0.0),
                assemblyRotation = com.spacetraveler.math.DoubleQuat.IDENTITY,
                scale = 1.0,
            )
        val expectedRight = TelescopePanelLayout.REST_ROTATION.rotate(DoubleVec3(-1.0, 0.0, 0.0)).normalized()
        assertEquals(expectedRight.x, frame.rightAxis.x, 1e-12)
        assertEquals(expectedRight.y, frame.rightAxis.y, 1e-12)
        assertEquals(expectedRight.z, frame.rightAxis.z, 1e-12)
        // 与世界空间里"本地 +X"的朝向必须相反 —— 这就是观测者左侧
        val localPlusX = TelescopePanelLayout.REST_ROTATION.rotate(DoubleVec3(1.0, 0.0, 0.0)).normalized()
        assertEquals(true, DoubleVec3.dot(frame.rightAxis, localPlusX) < -0.999)
    }

    @Test
    fun `射线打在观测者右手边得到 u 大于一半`() {
        val frame = flatFrame()
        // flatFrame 的 rightAxis = 世界 +X，所以"世界 +X 一侧"就是观测者右侧
        val halfWidth = TelescopePanelLayout.WIDTH_M * 0.5
        val hit =
            TelescopePanelLayout.hit(
                frame,
                TelescopePanelRay(
                    originM = DoubleVec3(halfWidth * 0.5, 0.0, 1.0),
                    directionM = DoubleVec3(0.0, 0.0, -1.0),
                ),
            )
        assertNotNull(hit)
        assertEquals(0.75, hit!!.u, 1e-9)
        // 右滑（Δu > 0）= 向右转 = 方位角减小
        assertEquals(
            true,
            TelescopePanelLayout.yawDeltaRadians(deltaU = hit.u - 0.5, thetaMaxRadians = thetaMax, magnification = 1.0) < 0.0,
        )
    }

    private fun flatFrame(): TelescopePanelFrame =
        TelescopePanelFrame(
            centerM = DoubleVec3(0.0, 0.0, 0.0),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normal = DoubleVec3(0.0, 0.0, 1.0),
            widthM = TelescopePanelLayout.WIDTH_M,
            heightM = TelescopePanelLayout.HEIGHT_M,
        )
}
