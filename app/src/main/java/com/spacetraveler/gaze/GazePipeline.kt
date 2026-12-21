package com.spacetraveler.gaze

import com.spacetraveler.math.Vec3

/**
 * 眼追 → 指向射线的**整条合成链**（稳定器 + 起点选择 + 退化边沿）。
 *
 * ## 为什么单独一个类（`HostBudgetTest` 的"涨之前先搬"）
 *
 * 组合根已经是 2.6 万行、370 多个可变字段的巨类，加一条链路就涨一个字段是不允许的。
 * 这条链路自己的状态只有两样（滤波窗口 / 上次是否退化），与 HUD 的其它状态**没有交集**，
 * 正好整块搬出来；组合根只多一个 `val` 句柄、0 个可变字段。
 *
 * ## 口径（BUG-0307 R4 / R5）
 *
 * | 问题 | 做法 |
 * | --- | --- |
 * | 起点与 HUD 眼位不同源 | 交给 [gazeOriginChoice]：同源用真眼位，不同源用 HUD 眼位 |
 * | 方向逐样本跳 20°–31° | 交给 [GazeStabilizer]：中值滤波 + 跳变需两次同向确认 |
 * | 数据持续不稳 | 连续跳变 ⇒ 退回头朝向，并给出一行**只在边沿**输出的日志 |
 *
 * 它**只喂悬停**（展开 / 高亮 / 光标）。点击落点仍只认平台 `SpatialTapValue`
 * （见 `interaction-standard.md` §2.4.2 与 BUG-0307 E1）。
 *
 * ## 输入为什么是三个纯量而不是某个模块的位姿类型
 *
 * 眼手协同是**下层能力**（`modular-decoupling.mdc` 的依赖方向）：HUD、唱片机、舷窗都在它上面。
 * 如果这里收 `HudViewerPose`，`gaze` 就得反向依赖 `hud`，删掉 HUD 时眼链路会跟着一起死。
 *
 * 线程：只在帧循环里调。
 */
class GazePipeline {

    /** 方向稳定器（见 [GazeStabilizer]）。 */
    private val stabilizer = GazeStabilizer()

    /** 上一帧是否处于"退回头朝向"（只在边沿给日志，避免逐帧刷屏）。 */
    private var degradedLast = false

    /**
     * 本次清空以来**眼追方向与头朝向的最大夹角**（度）。
     *
     * 它是"平台到底给没给真正的眼动"的唯一自证量（2026-12-09 真机实测）：
     * 真人只要用眼球扫一眼旁边，眼头夹角就会到 5°–30°；如果整轮一直是 0.0°，
     * 说明 `EyeTrackingProvider.eyePose` 的旋转**就是头姿态的复制**，此时"眼手协同"
     * 实际是"头手协同"，任何眼追参数调优都不会有效果。
     */
    private var maxEyeHeadDegrees = 0f

    /** [maxEyeHeadDegrees] 的样本数（只统计有眼追数据的帧）。 */
    private var eyeHeadSamples = 0

    /**
     * 推进一帧。
     *
     * @param eyeGaze 本帧眼追样本；`null` = 没授权 / 不支持 / 位姿不可用
     * @param headEyeM 本帧头部眼位（Stage 坐标，米）—— 没有眼追数据时的射线起点
     * @param headForward 本帧头朝向（单位向量）—— 退化时用它代替注视方向
     * @return 本帧的指向射线 + 读数所需的全部中间量
     */
    fun advance(eyeGaze: EyeGazeRay?, headEyeM: Vec3, headForward: Vec3): GazeResult {
        if (eyeGaze != null) {
            val eyeHead = gazeAngleDegrees(eyeGaze.direction, headForward)
            if (eyeHead.isFinite()) {
                eyeHeadSamples += 1
                if (eyeHead > maxEyeHeadDegrees) maxEyeHeadDegrees = eyeHead
            }
        }
        val stabilized =
            eyeGaze?.let { stabilizer.push(it.direction, headForward, it.timestampMs) }
        val origin = gazeOriginChoice(headEyeM, eyeGaze?.originM)
        val originM: Vec3
        val direction: Vec3
        if (stabilized != null) {
            // 退化时方向是头朝向，起点也必须回到 HUD 眼位：
            // "头朝向 + 眼球位置"又是一套混合源，会把 3–7 cm 的眼球偏移带进判定。
            originM = if (stabilized.degraded) headEyeM else origin.originM
            direction = stabilized.direction
        } else {
            originM = headEyeM
            direction = headForward
        }
        val edgeMessage =
            if (stabilized != null && stabilized.degraded != degradedLast) {
                degradedLast = stabilized.degraded
                if (stabilized.degraded) {
                    "HUD 眼追退化：连续 ${stabilized.jumpStreak} 次跳变" +
                        "（> ${"%.0f".format(GAZE_JUMP_THRESHOLD_DEGREES)}°）" +
                        "→ 悬停改用头朝向 · 样本率=${"%.1f".format(stabilized.sampleRateHz)}Hz"
                } else {
                    "HUD 眼追恢复：连续稳定样本已够 → 悬停回到滤波后的眼追方向" +
                        " · 样本率=${"%.1f".format(stabilized.sampleRateHz)}Hz"
                }
            } else {
                null
            }
        return GazeResult(
            originM = originM,
            direction = direction,
            hasEyeData = eyeGaze != null,
            stabilized = stabilized,
            originSource = if (stabilized == null || stabilized.degraded) GazeOriginSource.HUD_EYE else origin.source,
            originDeltaM = origin.deltaM,
            eyeTimestampMs = eyeGaze?.timestampMs ?: 0L,
            edgeMessage = edgeMessage,
        )
    }

    /** 清空（HUD 整块隐藏 / 眼追重连时调，避免旧样本把高亮拽回隐藏前的位置）。 */
    fun reset() {
        stabilizer.reset()
        degradedLast = false
        maxEyeHeadDegrees = 0f
        eyeHeadSamples = 0
    }

    /**
     * 一行稳定器自检（`hud status` 的「眼追稳定=」段）。
     *
     * 判读口径：`跳变` 是"被压掉的单帧尖峰"数，`退化` 为「是」表示当前悬停用的是头朝向
     * 而不是眼追方向 —— 出现这种情况时高亮跟着头走是**预期**（E8），不是算法不准。
     */
    fun statusLine(): String =
        "样本=${stabilizer.sampleCount} 跳变=${stabilizer.jumpCount}" +
            " 退化=${if (stabilizer.isDegraded) "是" else "否"}" +
            " 率=${"%.1f".format(stabilizer.sampleRateHz)}Hz" +
            " 眼头最大=" +
            if (eyeHeadSamples > 0) {
                "%.1f".format(maxEyeHeadDegrees) + "°（$eyeHeadSamples 帧）"
            } else {
                "—（无眼追帧）"
            }
}

/**
 * 一帧的注视合成结果（读数与断言都要它，避免组合根再存几个临时字段）。
 *
 * @param originM 本帧用于悬停的射线起点（Stage 坐标，米）
 * @param direction 本帧用于悬停的射线方向（单位向量）
 * @param hasEyeData 本帧有没有可用眼追样本（`false` = 退回头朝向）
 * @param stabilized 稳定器输出；`false` 时 `null`
 * @param originSource 起点取自哪一边
 * @param originDeltaM 眼追原点与 HUD 眼位的距离（米）
 * @param eyeTimestampMs 平台样本时间戳（毫秒，用来算样本龄）
 * @param edgeMessage 非空 = 这一帧要打一行"退化 / 恢复"日志
 */
data class GazeResult(
    val originM: Vec3,
    val direction: Vec3,
    val hasEyeData: Boolean,
    val stabilized: StabilizedGaze?,
    val originSource: GazeOriginSource,
    val originDeltaM: Float,
    val eyeTimestampMs: Long,
    val edgeMessage: String?,
)
