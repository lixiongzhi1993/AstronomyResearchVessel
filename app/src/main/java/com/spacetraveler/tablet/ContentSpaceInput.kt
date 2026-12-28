package com.spacetraveler.tablet

import com.spacetraveler.gaze.EyeGazeRay
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.math.Vec3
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

/** 头部的方向与完整姿态一同过界，平移只用于眼位。 */
internal fun StageToContentFrame?.toContentHead(head: HeadPose): HeadPose =
    if (this == null) head else HeadPose(
        toContent(head.positionM),
        toContentDirection(head.forward).normalized(),
        toContentRotation(head.rotation),
    )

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

/** 扫描与挂窗已经统一到房间空间。保留真实窗轮廓，不重复逆变换。 */
internal fun mountedWindows(
    records: List<PortholeRecord>, frames: Map<PlaneId, PlaneFrame>,
): List<MountedWindow> {
    val attached = records.filter { it.isAttachedToWall && !it.isVirtual && it.outline.size >= 3 }
    if (attached.isEmpty()) return emptyList()
    return attached.mapNotNull { record ->
        val frame = frames[record.host?.planeId] ?: return@mapNotNull null
        val footprint = SnapFootprint(frame, listOf(record.outline))
        val center = frame.toWorld(record.anchor)
        val radius = record.outline.maxOf { frame.toWorld(it).distanceTo(center) }
        MountedWindow(record.id, center, frame.normalAxis, radius) { footprint.project(it, .20f) != null }
    }
}
