package com.spacetraveler.room.occlusion

import com.spacetraveler.math.Vec3
import com.spacetraveler.room.WallPlane

/**
 * 一块**矩形遮挡面**（米，Stage 坐标）：一段墙或一块水平面的近似。
 *
 * ## 为什么用矩形而不是房间网格的三角形
 *
 * 房间网格有 ~7.8 万个三角形（实测模拟器：69 个锚点 / 78 388 面）。逐帧拿它做视线求交
 * 在移动端太贵，而且 `MeshAnchor` 的三角形只在扫描那一趟里出现一次
 * （`RoomScan.fromMesh` 用完就丢），要留下来就得改整条扫描链。
 *
 * 房间扫描已经按"竖直面聚类 + 水平面准入"产出了少量矩形（实测 12–14 面墙 + 地面 + 天花板），
 * 每块带中心、法线、半宽、半高。用它当遮挡体：
 *
 * - **便宜**：十几个矩形 × 每件 9 个采样点 × 4 Hz，纯浮点，无分配；
 * - **不依赖另一次扫描**：`RoomScan` 本来就是产品输入（舷窗、门都靠它）；
 * - **覆盖率**：墙面上的家具（柜子 / 桌子侧面）不在里面 —— 已知缺口，见 [RoomOcclusion]。
 *
 * ## 坐标
 *
 * 矩形 = `center + right·u + up·v`，`u ∈ [-halfWidth, halfWidth]`、`v ∈ [-halfHeight, halfHeight]`。
 * [right] 与 [up] 必须正交且都是单位向量，否则投影会算错。
 */
data class OccluderRect(
    /** 矩形中心（米，Stage 坐标）。 */
    val center: Vec3,
    /** 面内水平方向（单位向量）。 */
    val right: Vec3,
    /** 面内竖直方向（单位向量）。 */
    val up: Vec3,
    /** 半宽（米）。 */
    val halfWidth: Float,
    /** 半高（米）。 */
    val halfHeight: Float,
) {

    /** 面法线（单位向量，`right × up`）。 */
    val normal: Vec3 = Vec3.cross(right, up)

    /**
     * 线段 `from → to` 是否穿过本矩形。
     *
     * 单面求交（不区分朝哪一侧）：判定只关心"中间有没有东西"，
     * 面朝哪边不该改变结论 —— 斜着看一面墙的背面时也得挡住。
     *
     * @param from 起点（米，Stage 坐标）
     * @param to 终点（米，Stage 坐标）
     * @param minStartGapM 交点距起点至少要这么远（米）
     * @param minEndGapM 交点距终点至少要这么远（米）
     * @return 穿过则 `true`
     */
    fun blocks(
        from: Vec3,
        to: Vec3,
        minStartGapM: Float,
        minEndGapM: Float,
    ): Boolean {
        val direction = to.minus(from)
        val segmentLength = direction.length()
        if (segmentLength < MIN_SEGMENT_M) return false

        val denominator = Vec3.dot(normal, direction)
        // 与面平行（|cos| 极小）：要么永不相交，要么整段贴在面上，两种都不该判黑
        if (kotlin.math.abs(denominator) < PARALLEL_EPSILON) return false

        val t = Vec3.dot(normal, center.minus(from)) / denominator
        if (t.isNaN() || t < 0f || t > 1f) return false
        if (t * segmentLength < minStartGapM) return false
        if ((1f - t) * segmentLength < minEndGapM) return false

        val hit = from.plus(direction.times(t))
        val offset = hit.minus(center)
        val u = Vec3.dot(offset, right)
        val v = Vec3.dot(offset, up)
        return kotlin.math.abs(u) <= halfWidth && kotlin.math.abs(v) <= halfHeight
    }

    private companion object {
        /** 与面平行的判据：|n·d| 小于它时当成平行，避免除零后爆出巨大 t。 */
        const val PARALLEL_EPSILON = 1e-6f

        /** 线段短于它就没有"中间"可言。 */
        const val MIN_SEGMENT_M = 1e-4f
    }
}

/**
 * 视线遮挡判定：**被房间承重面挡住就不画**。
 *
 * ## 为什么是"整件"而不是"逐像素"
 *
 * 平台没有给"只写深度、不写颜色"的材质（`UnlitMaterial` 只有 `setDepthWrite`，
 * 颜色一写就覆盖真实房间）。逐像素遮挡必须先有深度预写通道，方案对比见
 * `docs/changes/2026-12-03-cockpit-grab-and-room-occlusion.md`。
 * 本类走 **CPU 可见性**：对每件取若干采样点，全部被挡才隐藏该件。
 *
 * 采样取"中心 + 包围盒八个角"：只看中心的话，半个身子探出墙角就会被整件藏掉；
 * 只要一个角看得见就保留 —— 观感上"被挡的部分仍然画着"，比整件消失容易接受。
 *
 * ## 已知缺口（必须知道）
 *
 * 只挡**结构性承重面**。真实房间里横在中间的一张桌子、半截柜子不挡，
 * 因为扫描阶段就把它们当家具剔掉了。要覆盖家具得留一份网格三角形副本，
 * 属于另一条通道，不在本类范围。
 *
 * ## 为什么在这里而不是在 cockpit 包
 *
 * 判定读的是 `WallPlane`（room 模块的类型），写在 room 里方向是"room → 无"；
 * 写在 cockpit 里就变成 cockpit 依赖 room 再被 room 反向依赖，两边都会绕。
 */
object RoomOcclusion {

    /** 交点距眼位的最小距离（米）：贴在脸上的面不该把东西判黑。 */
    private const val MIN_START_GAP_M = 0.10f

    /** 交点距采样点的最小距离（米）：物体自己靠着的墙面不参与判定。 */
    private const val MIN_END_GAP_M = 0.12f

    /**
     * 把房间扫描的墙面变成遮挡矩形。
     *
     * 倾斜的墙也照收：`WallPlane` 的 `right` / `surfaceUp` 已经正交且是单位向量
     * （`surfaceUp` 专门为斜墙算过，不能用 `UP` 顶替）。
     *
     * @param walls 房间扫描的墙面
     * @return 遮挡矩形表（顺序与输入一致）
     */
    fun rectsOf(walls: List<WallPlane>): List<OccluderRect> =
        walls.map { wall ->
            OccluderRect(
                center = wall.center,
                right = wall.right,
                up = wall.surfaceUp,
                halfWidth = wall.halfWidth,
                halfHeight = wall.halfHeight,
            )
        }

    /**
     * 眼位到采样点的连线上是否被任一矩形挡住。
     *
     * @param eyeM 眼位（米，Stage 坐标）
     * @param sampleM 采样点（米，Stage 坐标）
     * @param rects 房间承重面矩形
     * @return 挡住则 `true`
     */
    fun isBlocked(
        eyeM: Vec3,
        sampleM: Vec3,
        rects: List<OccluderRect>,
    ): Boolean = rects.any { it.blocks(eyeM, sampleM, MIN_START_GAP_M, MIN_END_GAP_M) }

    /**
     * 一组采样点里**是否至少有一个**看得到。
     *
     * @param eyeM 眼位（米）
     * @param samplesM 采样点（米）；空表按"看得到"处理（没有包围盒信息时不要误藏）
     * @param rects 房间承重面矩形
     * @return 可见（至少一个采样点没被挡，或采样表为空）
     */
    fun anyVisible(
        eyeM: Vec3,
        samplesM: List<Vec3>,
        rects: List<OccluderRect>,
    ): Boolean {
        if (samplesM.isEmpty()) return true
        return samplesM.any { sample -> !isBlocked(eyeM, sample, rects) }
    }

    /**
     * 以 [centerM] 为中心、半尺寸 [halfExtentM] 的轴对齐盒的九个采样点（中心 + 八角）。
     *
     * 轴对齐而不是跟着物体姿态转：物体在 Stage 里只有平移与绕 Y 的朝向，
     * 轴对齐盒只会偏大，代价是"多留一点可见"，方向与误藏相反，可接受。
     *
     * @param centerM 盒中心（米，Stage 坐标）
     * @param halfExtentM 三轴半尺寸（米）
     */
    fun samplesOf(centerM: Vec3, halfExtentM: Vec3): List<Vec3> {
        val x = halfExtentM.x
        val y = halfExtentM.y
        val z = halfExtentM.z
        return listOf(
            centerM,
            Vec3(centerM.x - x, centerM.y - y, centerM.z - z),
            Vec3(centerM.x + x, centerM.y - y, centerM.z - z),
            Vec3(centerM.x - x, centerM.y + y, centerM.z - z),
            Vec3(centerM.x + x, centerM.y + y, centerM.z - z),
            Vec3(centerM.x - x, centerM.y - y, centerM.z + z),
            Vec3(centerM.x + x, centerM.y - y, centerM.z + z),
            Vec3(centerM.x - x, centerM.y + y, centerM.z + z),
            Vec3(centerM.x + x, centerM.y + y, centerM.z + z),
        )
    }
}
