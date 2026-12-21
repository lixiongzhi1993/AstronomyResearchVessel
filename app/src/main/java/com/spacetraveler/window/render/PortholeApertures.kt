package com.spacetraveler.window.render

import com.spacetraveler.room.occlusion.PortholeAperture
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.session.regionOutline
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonCentroid
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 把**吸附在墙上的舷窗**翻译成"墙面上不该挡它的那个柱体"（[PortholeAperture]）。
 *
 * ## 解决什么问题
 *
 * 房间网格的逐像素遮挡体（`room/adapter/RoomMeshOccluder`）把墙面也写进深度。
 * 舷窗玻璃 / Portal 窗面贴在墙面附近，一旦玻璃（或窗框、凸面球冠）落在墙面的
 * **远侧**，就会被墙整块按深度剔除 —— 望远镜的凸面舷窗是第一个受害者（BUG-0255），
 * 但**任何一扇舷窗**只要它的玻璃不在墙的房间侧贴面上，都会踩同一条：
 * 凸窗、内凹窗洞里的窗、以及窗框向外鼓出的那一圈都是。
 *
 * 现实里那里本来就是个洞。所以对每一扇**吸附在墙上**的舷窗，把"边框轮廓 + 窗框 + 余量"
 * 这个截面、沿墙面两侧各 0.5 m 的柱体范围内的墙面三角形，从遮挡体里挖掉。
 *
 * ## 口径（2026-12-03 用户第四版）
 *
 * - **截面 = 舷窗边框轮廓本身**（`regionOutline`，与吸附点 / 融合判据同一份几何），
 *   不是"重心 + 外接半径"的圆：细长窗的外接圆会把两端多挖掉一大块。
 * - 窗框宽度 = 该窗当前边框档的带宽（`FrameThickness.bandWidthM`），窗框画在轮廓**外**。
 * - 柱体厚 1 m（两侧各 0.5 m）、余量与朝向判据等参数都在 [PortholeAperture] 里。
 *
 * ## 哪些窗要挖（2026-12-03 用户口径）
 *
 * **只有吸附在墙上的窗**（`isAttachedToWall`）。离墙的窗**没有**这条防遮挡区间：
 * 它按普通虚拟物体的空间位置关系，被所有物体与房间网格正常遮挡。
 *
 * 吸附在墙上、但这次房间扫描没扫到那面墙的窗（`framesByPlane` 缺项）：渲染侧会退回
 * 默认面把它画出来（[frameOfPorthole]），挖孔也跟着挖同一面 —— 两边不许各猜一面，
 * 否则画面就是"墙上画着一扇窗、墙的深度却整块盖住它"。
 *
 * @param records 当前注册表里的全部舷窗
 * @param framesByPlane 平面 id → 该面的平面坐标 ↔ Stage 坐标换算器（`RoomSurfaceSet.framesByPlane`）
 * @param defaultFrame 默认面（前墙）的坐标系：吸附墙这次没扫到时渲染侧就画在这面墙上
 * @return 每扇**吸附着**的舷窗一条；顺序与 [records] 一致（便于日志比对）
 */
fun aperturesOfPortholes(
    records: List<PortholeRecord>,
    framesByPlane: Map<PlaneId, PlaneFrame>,
    defaultFrame: PlaneFrame,
): List<PortholeAperture> {
    val apertures = ArrayList<PortholeAperture>(records.size)
    for (record in records) {
        // 防墙壁遮挡区间只在吸附状态生效：离墙的窗可以被所有物体与房间网格按位置遮挡。
        if (!record.isAttachedToWall) continue
        val outline = regionOutline(record)
        if (outline.size < 3) continue
        val frame = frameOfPorthole(record, framesByPlane, emptyMap(), defaultFrame)
        apertures +=
            PortholeAperture(
                rimPolygonM = outline.map { point -> frame.toWorld(point) },
                intoRoomNormal = frame.normalAxis,
                bezelWidthM = record.style.thickness.bandWidthM,
            )
    }
    return apertures
}

/**
 * 一扇舷窗在墙面上的**平面内半径**（米）：轮廓最远点离面积重心的距离。
 *
 * 单独抽出来是为了在单测里直接断言"半径覆盖整条轮廓"，不用去构造 `PlaneFrame`。
 * 注意它**不参与挖孔判定**（挖孔按轮廓本身判），只用于日志与旧用例的读数。
 *
 * @return 轮廓点不足 3 个时返回 `0`
 */
fun outlineRadiusM(outline: List<Point2>): Float {
    if (outline.size < 3) return 0f
    val center = polygonCentroid(outline)
    return outline.maxOf { point -> distance(center, point) }
}

/** 平面内两点距离（米）。 */
private fun distance(a: Point2, b: Point2): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    return sqrt(max(0f, dx * dx + dy * dy))
}
