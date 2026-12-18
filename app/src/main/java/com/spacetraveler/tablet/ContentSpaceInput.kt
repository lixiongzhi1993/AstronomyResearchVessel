package com.spacetraveler.tablet

import com.spacetraveler.gaze.EyeGazeRay
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.MountedWindow
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SnapFootprint

/**
 * 追踪入点 → 内容空间的**便捷换算**（射线 / 注视样本 / 方向）。
 *
 * ## 为什么是扩展函数而不是组合根的私有方法
 *
 * 三件事（眼位、手柄射线、眼追射线）在舱内 Stage 的每一帧都要各做一次，
 * 但换算口径只有一份，组合根不该为它们各开一个成员函数
 * （`HostBudgetTest` 的结构棘轮会拦，且这些函数没有任何私有状态）。
 * 放在本文件里：0 个字段、0 个可变状态，调用方只多一行。
 *
 * ## 为什么接收可空 [StageToContentFrame]
 *
 * `stageFrame` 只在 `SpatialView` 的 content 绑定之后才存在（`bindContent`）。
 * 启动帧 / 容器重建期间它可能是 `null`，此时**原样返回**：宁可等价于修复前行为，
 * 也不要把 `null` 当成"原点"去算（会把射线吸到 Stage 原点）。
 *
 * ## 域标记
 *
 * 本文件的输出是**内容空间**；不要再对同一份数据调用第二次（会双倍偏一个房间向量）。
 * 唯一入口纪律：每个 Stage 只在"从平台 provider 取值的那一处"换算一次。
 */

/**
 * 方向：Stage → 内容空间（只转不平移）。
 *
 * @param directionStage 追踪给出的方向（不必归一，长度原样保留）
 * @return 内容空间里的同长度方向；换算器不可用时原样返回
 */
fun StageToContentFrame?.toContentDirectionOrSelf(directionStage: Vec3): Vec3 =
    this?.toContentDirection(directionStage) ?: directionStage

/**
 * 指向射线：Stage → 内容空间（原点平移 + 方向旋转）。
 *
 * 判定对象（HUD 面板 / 座舱按钮面 / 望远镜支架屏 / 舷窗框）都是 content 实体；
 * 只换原点或只换方向都会让命中点绕一个房间向量转。
 *
 * @param pointer 平台射线（原点 Stage 米、方向 Stage 单位向量）
 * @return 内容空间里的同一根射线；`null` 原样返回
 */
fun StageToContentFrame?.toContentPointer(pointer: HudPointer?): HudPointer? {
    if (this == null || pointer == null) return pointer
    return HudPointer(
        originM = toContent(pointer.originM),
        direction = toContentDirection(pointer.direction),
    )
}

/**
 * 眼追样本：Stage → 内容空间（原点平移 + 方向旋转），时间戳原样保留。
 *
 * `HudGazePipeline` 会拿它和观察者位姿（content）比较"眼手是否同源"，
 * 再用它算悬停点（content 面板），所以两边必须同域。
 *
 * @param gaze 平台眼追样本（Stage）
 * @return 内容空间里的同一样本；`null` 原样返回
 */
fun StageToContentFrame?.toContentGaze(gaze: EyeGazeRay?): EyeGazeRay? {
    if (this == null || gaze == null) return gaze
    return EyeGazeRay(
        originM = toContent(gaze.originM),
        direction = toContentDirection(gaze.direction),
        timestampMs = gaze.timestampMs,
    )
}

/**
 * 把换算器包成"点 → 点"的函数句柄，供**批量几何**调用（房间扫描 / 网格锚点）。
 *
 * ## 为什么需要它
 *
 * `RoomScan.transformedPoints` / `RoomMeshOccluder.attach` / `RoomSupportSlabs.load`
 * 都吃 `(Vec3) -> Vec3` 而不是 `StageToContentFrame`：它们是纯领域 / 适配层，
 * 不该认识舱内 Stage 这个具体容器。组合根只负责把帧适配成函数。
 *
 * 写成 lambda 而不是 `frame::toContent`：`toContent` 是**扩展函数**，
 * Kotlin 的方法引用不能取"已绑定接收者的扩展"。
 *
 * @return 点换算函数；换算器不可用（container 未绑定）时为 `null` = 调用方走不换算的旧路径
 */
fun StageToContentFrame?.asPointMapper(): ((Vec3) -> Vec3)? =
    this?.let { frame -> { point: Vec3 -> frame.toContent(point) } }

/**
 * 房间扫描：整份几何 Stage → 内容空间。
 *
 * 墙 / 地板 / 天花板 / 遮挡 / 挖孔 / 座舱高度全从这一份 [RoomScan] 出发，
 * 所以在**入口换一次**就够了；换两次会双倍偏（见文件头「域标记」）。
 *
 * @param scan 平台扫描结果（Stage 坐标）
 * @return 同内容的一份扫描；换算器不可用时原样返回
 */
fun StageToContentFrame?.toContentRoomScan(scan: RoomScan): RoomScan {
    val frame = this ?: return scan
    // 一个扫描快照共用刚体变换，不为几万个采样点逐次调用 SDK。
    val origin = frame.toContent(Vec3.ZERO)
    val right = frame.toContentDirection(Vec3.RIGHT)
    val up = frame.toContentDirection(Vec3.UP)
    val back = frame.toContentDirection(-Vec3.FORWARD)
    fun rotate(v: Vec3) = right * v.x + up * v.y + back * v.z
    return scan.transformedPoints(
        mapPoint = { point -> origin + rotate(point) },
        mapDirection = ::rotate,
    )
}

/** 在主线程取一次刚体变换，把窗形逆变换到扫描空间。后台判定不访问 SDK 实体。 */
internal fun StageToContentFrame?.mountedWindows(
    records: List<PortholeRecord>, frames: Map<PlaneId, PlaneFrame>,
): List<MountedWindow> {
    val attached = records.filter { it.isAttachedToWall && !it.isVirtual && it.outline.size >= 3 }
    if (attached.isEmpty()) return emptyList()
    val origin = this?.toContent(Vec3.ZERO) ?: Vec3.ZERO
    val right = toContentDirectionOrSelf(Vec3.RIGHT)
    val up = toContentDirectionOrSelf(Vec3.UP)
    val back = toContentDirectionOrSelf(-Vec3.FORWARD)
    fun inverse(v: Vec3) = Vec3(Vec3.dot(v,right), Vec3.dot(v,up), Vec3.dot(v,back))
    return attached.mapNotNull { record ->
        val frame = frames[record.host?.planeId] ?: return@mapNotNull null
        val stage = frame.copy(originM = inverse(frame.originM - origin), rightAxis = inverse(frame.rightAxis),
            upAxis = inverse(frame.upAxis), normalAxis = inverse(frame.normalAxis))
        val footprint = SnapFootprint(stage, listOf(record.outline))
        val center = stage.toWorld(record.anchor)
        val radius = record.outline.maxOf { stage.toWorld(it).distanceTo(center) }
        MountedWindow(record.id, center, stage.normalAxis, radius) { footprint.project(it, .20f) != null }
    }
}
