package com.spacetraveler.interaction

import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource

/**
 * **抓握键的唯一判据**（用户 2026-12-07 抓握规范，R5.2 的统一口径）。
 *
 * ## 为什么需要一处判据
 *
 * 抓握规范定的是"手保持握拳"——握拳是**手形**，不是平台给的握持强度。
 * 但舱内同时有手部追踪、手柄、调试注入三种来源，各处的"按住没按住"曾经各写一份：
 * 望远镜的右手用分类器、左手用 `HandFrame.gripAmount >= 0.5`。
 * 后者在真机上是**捏合强度**（`HandPoseSource.frameOf` 传的是 `pinchValue`），
 * 于是"左手捏一下"会被读成握拳去抓镜筒，而"左手真的握拳"反而不一定过 0.5。
 *
 * 所以判据按**来源**分，不按调用点分：
 *
 * | 来源 | 判据 |
 * | --- | --- |
 * | 手部追踪 / 调试注入 | 去过抖的**握拳**（掌心位置与手指姿态由分类器给出） |
 * | 手柄 | 握持键强度 ≥ [CONTROLLER_GRIP_THRESHOLD]（手柄没有手指关节，只有这一路信号） |
 *
 * ## 为什么是纯对象
 *
 * 这条判据决定"抓不抓"，错了会表现成"贴着镜筒却抓不住"或"捏一下就乱转"，
 * 两者都很难从画面上归因。放在纯 Kotlin 里，JVM 用例能直接把三种来源各喂一遍。
 */
object GripKeySemantics {

    /**
     * 手柄握持键的按下阈值（0…1）。
     *
     * 0.5 是既有产品口径（`HAND_GRIP_THRESHOLD` 一直是 0.5，模拟器与真机的手柄
     * 握持回调都在 0.9 以上、松开在 0.1 以下），这里只做搬家，不重标定。
     * 手部追踪**不再**读这个阈值 —— 捏合强度与握拳不是同一个量。
     */
    const val CONTROLLER_GRIP_THRESHOLD: Float = 0.5f

    /**
     * 一侧手的抓握键是否按下。
     *
     * @param source 这一帧手的来源（决定用哪条判据）
     * @param fistStable 该侧是否**稳定**为握拳（去过抖；只有手部追踪 / 注入会用到）
     * @param gripAmount 平台握持强度 / 捏合强度 0…1（只有手柄会用到）
     * @return 抓握键是否按下
     */
    fun gripHeldOf(source: HandSource, fistStable: Boolean, gripAmount: Float): Boolean =
        when (source) {
            // 手部追踪与调试注入都有完整关节，握拳由分类器给；捏合强度与握拳无关，
            // 忽略 `gripAmount` 是这条判据的要点（否则捏合会变成抓握键）。
            HandSource.HAND_TRACKING,
            HandSource.INJECTED,
            -> fistStable
            // 手柄没有手指关节，只有握持键。
            HandSource.CONTROLLER -> gripAmount >= CONTROLLER_GRIP_THRESHOLD
        }

    /**
     * 同一侧只留一条：**手部追踪的握拳优先**，手柄只补"那只手没在握拳"的侧。
     *
     * 为什么必须先手后柄：真机上两只来源会同时在线（手部追踪开着、手柄也握着）。
     * 若两侧都并进来，同一只手会出现两条位姿，握屏反解会在两条之间来回跳
     * （表现为屏幕跟着手抖）。反过来，手柄在没有手部数据时必须保留 ——
     * 模拟器只有手柄（KB C37），不给它就没有任何可用的伪手。
     *
     * @param fistsBySide 手部追踪里**正在握拳**的手（键 = 哪只手）
     * @param controllersBySide 手柄位姿（键 = 哪只手）
     * @return 按 [HandSide] 声明顺序（左手在前）的合并结果
     */
    fun <T> fistsBeforeControllers(
        fistsBySide: Map<HandSide, T>,
        controllersBySide: Map<HandSide, T>,
    ): List<T> {
        val merged = ArrayList<T>(fistsBySide.size + controllersBySide.size)
        for (side in HandSide.entries) {
            val fist = fistsBySide[side]
            if (fist != null) {
                merged += fist
            } else {
                controllersBySide[side]?.let { merged += it }
            }
        }
        return merged
    }
}
