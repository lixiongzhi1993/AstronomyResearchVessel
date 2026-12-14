package com.spacetraveler.cockpit.adapter

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.cockpit.CockpitHandSample
import com.spacetraveler.hud.adapter.ControllerHandPose
import com.spacetraveler.math.Vec3
import com.spacetraveler.interaction.GripKeySemantics

/**
 * 把手部追踪 / 手柄位姿翻译成座舱抓握层的**双手样本**（组合根唯一转换点）。
 *
 * ## 为什么要单独一层
 *
 * `CockpitHandSample` 是座舱领域层的类型，不认识 `avatar.HandFrame`（关节树）
 * 也不认识 `hud.adapter.ControllerHandPose`（手柄）。若让领域层直接 import 它们，
 * JVM 用例就要构造整棵假关节，而且座舱会依赖 avatar / hud 两个模块的内部结构
 * （`modular-decoupling.mdc` §四：输入来源与业务判定分离）。
 *
 * 所以转换放在适配层，组合根每帧只调一次 [of] / [ofControllers]。
 *
 * ## 两个必须遵守的口径
 *
 * 1. **握拳状态按真实侧别取**，不要从"控制手"里挑一只 —— 控制手仲裁是给
 *    单手势设备（平板 / 望远镜）用的，座舱要的是"左右手各持一件"（用户 2026-12-09 第 4 条）。
 * 2. **判定点用 `HandFrame.grabPointM`**，不要自己取 `WRIST`：
 *    掌心 / 指根的口径只有那一处（BUG-0328 / BUG-0331）。
 */
object CockpitHandSampler {

    /**
     * 手部追踪 / 调试注入的双手样本。
     *
     * @param hands 本帧有数据的手（0–2 个，顺序不保证）
     * @param fistOf 这只手这一帧是否握拳（由宿主的 `CabinFistKeys.isFist` 给，已去抖）
     * @return 每只有位姿的手一条样本；没有位姿的手直接跳过（不占格子）
     */
    fun of(hands: List<HandFrame>, fistOf: (HandSide) -> Boolean): List<CockpitHandSample> =
        hands.mapNotNull { frame ->
            val point = frame.grabPointM ?: return@mapNotNull null
            CockpitHandSample(
                side = sideOf(frame.side),
                positionM = point,
                rotation = frame.wrist?.rotation,
                fist = GripKeySemantics.gripHeldOf(frame.source, fistOf(frame.side), frame.gripAmount),
            )
        }

    /**
     * 手柄位姿的双手样本（只有手柄 / 手部追踪缺一侧时的兜底）。
     *
     * 手柄没有手指关节，判定点就是腕位姿（见 `HandFrame.grabPointM` 的来源分叉）。
     * 握持状态读每条位姿自己的 `gripHeld`：没收到过握持事件时平台侧恒为 `false`，
     * 不会出现"手柄悬空即被抓"的形态。
     *
     * @param poses 本帧手柄位姿
     * @return 每只手柄一条样本
     */
    fun ofControllers(poses: List<ControllerHandPose>): List<CockpitHandSample> =
        poses.map { pose ->
            CockpitHandSample(
                side = if (pose.hand == ControllerHandPose.Hand.LEFT) {
                    CockpitHandSample.Side.LEFT
                } else {
                    CockpitHandSample.Side.RIGHT
                },
                positionM = Vec3(pose.positionM.x, pose.positionM.y, pose.positionM.z),
                rotation = null,
                fist = pose.gripHeld,
            )
        }

    /**
     * 把没被手部追踪覆盖的那只手用手柄位姿补上（两条输入并集，与旧行为一致）。
     *
     * 手部追踪与手柄同时在线时**手部追踪优先**：手在杆上时不该被手柄的静态占位位姿抢走。
     *
     * @param tracked 手部追踪给出的样本（可 0–2 条）
     * @param poses 本帧手柄位姿（可空表）
     * @return 合并后的手样本，每只手至多一条
     */
    fun withControllers(
        tracked: List<CockpitHandSample>,
        poses: List<ControllerHandPose>,
    ): List<CockpitHandSample> {
        if (poses.isEmpty()) return tracked
        val covered = tracked.mapTo(HashSet()) { it.side }
        return tracked + ofControllers(poses).filter { it.side !in covered }
    }

    /** 项目手别 → 抓握层手别。 */
    private fun sideOf(side: HandSide): CockpitHandSample.Side =
        if (side == HandSide.LEFT) CockpitHandSample.Side.LEFT else CockpitHandSample.Side.RIGHT
}
