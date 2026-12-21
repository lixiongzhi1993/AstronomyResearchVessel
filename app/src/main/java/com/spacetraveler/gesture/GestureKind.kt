package com.spacetraveler.gesture

import com.spacetraveler.avatar.gesture.HandGesture

/**
 * 会被**分配到某个物体**的手势种类（`docs/design/interaction-arbitration.md` §4.6）。
 *
 * ## 为什么需要这一层（2026-12-11 真机反馈）
 *
 * 此前的分配链只看"手离谁近"，不区分手在做什么：握拳与掐捏走的是同一个判定点、
 * 同一份候选清单。于是同一只手可以在同一帧既被当成"抓握"又被当成"点击"，
 * 谁先读谁赢；而物体也没有机会声明"我只接受掐捏 / 我只接受抓握"。
 *
 * 这一层把"手在做什么"变成一个显式输入，让分配层能按能力表过滤候选。
 *
 * ## 只有三种手势参与分配
 *
 * | 手势 | 语义 | 为什么不在这里 |
 * | --- | --- | --- |
 * | [GRAB] | 握拳（抓握键） | — |
 * | [PINCH] | 掐捏（拇指尖 + 食指尖） | — |
 * | [POINT] | 食指指向（手枪姿势） | — |
 * | `OPEN_PALM` | 张开手 | 不选任何东西（"松开"语义） |
 * | `SWORD` | 剑指 | 只做 HUD 显隐的模式切换，**不得**当作点击 / 抓取的开关（手势规范 §二） |
 * | `NONE` | 数据不足 | 不消费任何交互 |
 *
 * ## 一只手同一时刻只有一种状态
 *
 * 平台给的 26 关节可以同时满足多条判据（握拳与掐捏的几何高度相似），而玩家的意图
 * 只有一种。所以由 [resolve] 给出**唯一**结论，调用方不得自己再判一次。
 */
enum class GestureKind {

    /** 握拳：抓握键（替代手柄握持）。 */
    GRAB,

    /** 掐捏：拇指尖与食指尖对捏，用于精确点选小目标。 */
    PINCH,

    /** 食指指向：手枪姿势，用于指向类交互。 */
    POINT,
    ;

    companion object {

        /**
         * 从分类器的语义手势映射到分配层的手势种类。
         *
         * @param gesture 分类器（去抖后）给出的手势
         * @return 参与分配的种类；不参与分配的手势返回 `null`
         */
        fun of(gesture: HandGesture): GestureKind? =
            when (gesture) {
                HandGesture.FIST -> GRAB
                HandGesture.PINCH -> PINCH
                HandGesture.GUN_AIM, HandGesture.GUN_CONFIRM -> POINT
                HandGesture.NONE, HandGesture.OPEN_PALM, HandGesture.SWORD -> null
            }

        /**
         * 把本帧几个**独立**的手势读数压成一只手唯一的状态。
         *
         * ## 优先级为什么是「掐捏 > 指向 > 握拳」
         *
         * 1. **掐捏最具体**：它要求拇指尖与食指尖真正对捏；握拳判据只要求四指蜷起，
         *    掐捏的手形同样满足。两者同时成立时，玩家意图几乎一定是掐捏。
         * 2. **掐捏结束后的握拳必须被忽略**：`CabinFistKeys` 的握拳带 0.25 s 松手保持
         *    （真机握拳会在 FIST 与手枪指向之间闪），若不加这层优先级，玩家掐捏选中唱片、
         *    松手那一瞬间"握拳仍成立"会立刻把唱片机整体抓起来 —— 这是两种手势的串扰。
         * 3. **指向只与握拳竞争**：指向要求食指伸直，握拳要求四指蜷起，二者几何上互斥，
         *    但仍按"更具体者优先"排前面（食指伸出比整只拳头的信息量更大）。
         *
         * @param fistHeld 本帧握拳键是否成立（去抖后，含松手保持）
         * @param pinching 本帧是否稳定掐捏
         * @param pointing 本帧是否指向
         * @return 这只手唯一的手势状态；`null` = 无手势（不参与分配）
         */
        fun resolve(
            fistHeld: Boolean,
            pinching: Boolean,
            pointing: Boolean = false,
        ): GestureKind? =
            when {
                pinching -> PINCH
                pointing -> POINT
                fistHeld -> GRAB
                else -> null
            }
    }
}
