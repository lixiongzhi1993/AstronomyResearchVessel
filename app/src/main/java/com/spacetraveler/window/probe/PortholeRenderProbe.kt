package com.spacetraveler.window.probe

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.debug.DEBUG_PORTHOLE_RENDER_PROBE
import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.PortholeVisual
import com.spacetraveler.window.session.regionCentroid
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.ensureCounterClockwise
import com.spacetraveler.window.shape.unionPolygons
import kotlinx.coroutines.delay

/**
 * R4 探针：渲染层（[PortholeVisual]）是否真的把自定义轮廓画出来、能不能原地换形状。
 *
 * ## 验什么
 *
 * | 项 | 判据 |
 * | --- | --- |
 * | 虚拟舷窗 | 青色半透明窗面 + 深色边框带 + 轮廓细线 + 橙色控制点 |
 * | 形状随更新变化 | 拖动八边形 24 次，边框带跟着变，且**没有**新建实体/闪烁 |
 * | 真实舷窗（凹轮廓） | 边框带沿 L 形凹角走、窗面缺角，不是矩形 |
 * | 更新开销 | 每次 `update` 的三角形数与耗时写进日志 |
 *
 * 真实舷窗的窗面这里**故意不接 Portal**（传 `realFaceMaterial = null`），
 * 用洋红占位色：目的是看清"窗面形状 = 轮廓形状"，Portal 本身已在 R1 验过。
 */

private const val TAG_PORTHOLE_PROBE = "SpaceTraveler"

/** 虚拟舷窗所在的合成墙面：玩家左前方 1.05 m，法线朝玩家（避开正前方 1.5 m 的默认 2D 窗口）。 */
private val VIRTUAL_WALL_ORIGIN = Vec3(-0.42f, 1.46f, -1.05f)

/** 真实舷窗所在的合成墙面：玩家右前方 1.05 m。 */
private val REAL_WALL_ORIGIN = Vec3(0.42f, 1.46f, -1.05f)

/** 拖动模拟的总步数与每步间隔（毫秒）。 */
private const val DRAG_STEPS = 300
private const val DRAG_STEP_INTERVAL_MS = 30L

/**
 * 跑完 R4 探针。
 *
 * 放在 `initial` 里执行（挂起函数），会依次创建两块"虚拟墙面"、各放一扇舷窗，
 * 然后模拟一次拖动。整套约 2 s，只在开关打开时执行。
 */
suspend fun SpatialViewContent.runPortholeRenderProbe() {
    val virtualFrame = syntheticWall(VIRTUAL_WALL_ORIGIN)
    val realFrame = syntheticWall(REAL_WALL_ORIGIN)

    val virtualVisual = PortholeVisual.create(this, VIRTUAL_PORTHOLE_ID, virtualFrame)
    val realVisual = PortholeVisual.create(this, REAL_PORTHOLE_ID, realFrame, realFaceMaterial = null)

    var virtualRecord = hexagonPlusOctagon(0f)
    val realRecord = lShapedRealPorthole()
    virtualVisual.update(virtualRecord)
    realVisual.update(realRecord)
    Log.i(
        TAG_PORTHOLE_PROBE,
        "PORTHOLE-PROBE: 初始 virtual 三角=${triangleSummary(virtualVisual)} real 三角=${triangleSummary(realVisual)}",
    )
    delay(DRAG_STEP_INTERVAL_MS)

    // 模拟拖动八边形：只改图元位置，其余什么都不动。
    //
    // 为什么跑 300 步（约 9 s）而不是 24 步：模拟器上静态场景**不会持续呈现**，
    // `screencap` 稳定拿到的是黑帧；只有在场景持续更新时截屏才能抓到内容
    // （实测同一时刻连拍 10 张只有 1 张有 3D 内容）。所以探针故意让画面动起来，
    // 给截图留出足够长的时间窗。
    for (step in 1..DRAG_STEPS) {
        val startedAt = System.nanoTime()
        virtualRecord = hexagonPlusOctagon(0.06f * kotlin.math.sin(step * 0.12f))
        virtualVisual.update(virtualRecord)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000.0
        if (step % 50 == 0) {
            Log.i(
                TAG_PORTHOLE_PROBE,
                "PORTHOLE-PROBE: 拖动 $step/$DRAG_STEPS 三角=${triangleSummary(virtualVisual)} " +
                    "耗时=%.2fms".format(elapsedMs),
            )
        }
        delay(DRAG_STEP_INTERVAL_MS)
    }
    Log.i(TAG_PORTHOLE_PROBE, "PORTHOLE-PROBE: done")
}

/** 虚拟舷窗的 id（探针里固定值，便于日志对照）。 */
private const val VIRTUAL_PORTHOLE_ID = 9001L

/** 真实舷窗的 id。 */
private const val REAL_PORTHOLE_ID = 9002L

/**
 * 合成一面墙：原点在 [originM]，`x` 轴世界 +X、`y` 轴世界 +Y、法线朝玩家（+Z）。
 *
 * 探针不需要真实房间：渲染层只吃 [PlaneFrame]，与房间扫描解耦正是为了这种用法。
 */
private fun syntheticWall(originM: Vec3): PlaneFrame =
    PlaneFrame(
        originM = originM,
        rightAxis = Vec3(1f, 0f, 0f),
        upAxis = Vec3(0f, 1f, 0f),
        normalAxis = Vec3(0f, 0f, 1f),
        halfWidthM = 1.2f,
        halfHeightM = 0.9f,
    )

/** 虚拟舷窗：正六边形 + 正八边形，八边形按 [octagonOffsetXM] 左右滑动，两块始终重叠。 */
private fun hexagonPlusOctagon(octagonOffsetXM: Float): PortholeRecord {
    val hexagon = RegularPolygonShape(sideCount = 6, center = Point2(0f, 0f), circumradiusM = 0.30f)
    val octagon =
        RegularPolygonShape(
            sideCount = 8,
            center = Point2(0.34f + octagonOffsetXM, 0f),
            circumradiusM = 0.20f,
        )
    val provisional =
        PortholeRecord(
            id = VIRTUAL_PORTHOLE_ID,
            state = PortholeState.EDITING,
            shapes = listOf(hexagon, octagon),
            outline = emptyList(),
            // 探针用白色粗边框：黑色边框在暗场景里几乎看不见，验"有没有画出来"要用亮色
            style = PortholeStyle(FrameThickness.THICK, FrameColor.WHITE),
            host = null,
            anchor = Point2(0f, 0f),
        )
    return provisional.copy(anchor = regionCentroid(provisional) ?: Point2(0f, 0f))
}

/**
 * 真实舷窗：L 形轮廓（凹），用来验证边框带与窗面都沿凹角走。
 *
 * 轮廓必须逆时针，否则边框带的外扩方向会反过来。
 */
private fun lShapedRealPorthole(): PortholeRecord {
    val outline =
        ensureCounterClockwise(
            listOf(
                Point2(-0.30f, -0.24f),
                Point2(0.30f, -0.24f),
                Point2(0.30f, 0.02f),
                Point2(0.02f, 0.02f),
                Point2(0.02f, 0.24f),
                Point2(-0.30f, 0.24f),
            ),
        )
    val provisional =
        PortholeRecord(
            id = REAL_PORTHOLE_ID,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = PortholeStyle(FrameThickness.THICK, FrameColor.WHITE),
            host = null,
            anchor = Point2(0f, 0f),
        )
    val anchor = regionCentroid(provisional) ?: Point2(0f, 0f)
    // 用并集跑一次，确认这条轮廓是"连通的外环"（否则边框带生成会遇到负数宽度）
    val union = unionPolygons(listOf(outline))
    if (union.largestOuterLoop() == null) {
        Log.w(TAG_PORTHOLE_PROBE, "PORTHOLE-PROBE: L 形轮廓无效，真实舷窗可能画不出来")
    }
    return provisional.copy(anchor = anchor)
}

/**
 * 把一扇窗当前各面的三角形数拼成日志串。
 *
 * 用它判断"这次更新真的换了网格"：拖动时三角形数会随轮廓三角化结果变化。
 */
private fun triangleSummary(visual: PortholeVisual): String {
    val (faceTriangles, bandTriangles, outlineTriangles) = visual.triangleCounts
    return "面=$faceTriangles 带=$bandTriangles 线=$outlineTriangles"
}
