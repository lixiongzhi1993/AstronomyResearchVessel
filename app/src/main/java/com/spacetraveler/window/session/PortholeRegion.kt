package com.spacetraveler.window.session

import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.UnionResult
import com.spacetraveler.window.shape.polygonCentroid
import com.spacetraveler.window.shape.unionPolygons

/**
 * 一扇舷窗占用的**区域**：一组多边形（平面坐标，米）。
 *
 * 真实舷窗只有一条轮廓；虚拟舷窗是若干图元的轮廓，叠在一起。
 * 所有需要"区域"的判定（重叠、并集、重心）都从这里取，避免各处自己写分支。
 */
fun regionPolygons(record: PortholeRecord): List<List<Point2>> =
    if (record.state == PortholeState.REAL) {
        listOf(record.outline)
    } else {
        record.shapes.map { it.outlinePolygon() }
    }

/**
 * 一扇舷窗的区域并集。
 *
 * 虚拟舷窗可能同时存在多个互相重叠的图元，也可能暂时不连通（编辑中）——
 * 是否连通由"图形确定"这一步校验。
 */
fun regionUnion(record: PortholeRecord): UnionResult = unionPolygons(regionPolygons(record))

/**
 * 一扇舷窗的**区域面积重心**（米，平面坐标）。
 *
 * 这是吸附点（ADR-0006 D11）与融合后"是否出墙"的判据（D10）。
 * 用并集的外轮廓算，不扣孔洞——与"孔洞填实"的渲染一致。
 */
fun regionCentroid(record: PortholeRecord): Point2? {
    val outline = regionUnion(record).largestOuterLoop() ?: return null
    return polygonCentroid(outline)
}

/**
 * 一扇舷窗**画出来用的外轮廓**（米，平面坐标，逆时针）。
 *
 * 虚拟舷窗要先把图元求并集，真实舷窗直接用已存的轮廓；两条路径都只取
 * 「面积最大的外环」—— 孔洞按设计填实（§3.1.2），多块不连通区域只画最大那块
 * （不连通本身在「图形确定」时已经被拦掉了，这里只是渲染侧的兜底）。
 *
 * @return 至少 3 个点才算有效轮廓；否则返回空列表
 */
fun regionOutline(record: PortholeRecord): List<Point2> =
    regionUnion(record).largestOuterLoop()?.takeIf { it.size >= 3 } ?: emptyList()

/**
 * 一扇舷窗的区域面积（米²）。真实舷窗取轮廓，虚拟舷窗取并集。
 *
 * 只用于融合时"取面积最大的真实舷窗样式"这类比较，不用于渲染。
 */
fun regionArea(record: PortholeRecord): Float =
    regionUnion(record).totalAreaM2()
