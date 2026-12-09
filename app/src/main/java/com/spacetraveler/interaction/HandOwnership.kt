package com.spacetraveler.interaction

import com.spacetraveler.avatar.HandSide

/**
 * 抓握**控制手**的仲裁结果。
 *
 * @param controller 本帧掌握"抓握键"的那只手；`null` = 两只手都没握拳
 * @param handoff `true` = 这一帧发生了接管（控制手从一只手换到另一只手）
 * @param reason 一行读数（日志 / 调试回执用）
 */
data class HandOwnership(
    val controller: HandSide?,
    val handoff: Boolean,
    val reason: String,
) {
    /** 本帧是否有可用的抓握键（= 控制手存在）。 */
    val fistHeld: Boolean get() = controller != null
}

/**
 * **当前控制手**的仲裁（纯函数，JVM 可测）。
 *
 * ## 为什么必须只有一只控制手
 *
 * 抓握是"握拳 + 几何重叠"的即时判定，而四件可抓物体（平板 / 舷窗玻璃 / 望远镜支架 /
 * 家具整件）在同一帧里各自判一次。如果两只手的拳都往下传，同一帧会有两个抓握状态机
 * 同时成立：家具被两只手各拽一次、平板被两只手各算一个跟随偏移（位置在两手之间跳）。
 * 用户口径（2026-12-08 交接 §3.4）：**单手只能抓一件**。
 *
 * ## 仲裁规则（顺序固定）
 *
 * 1. 两只手都没握拳 → 没有控制手；
 * 2. 上一帧的控制手**仍然握着**且**仍有数据** → 继续用它（不因为另一只手也握拳就换手，
 *    否则双手同时握拳时每帧都在换，物体来回抖）；
 * 3. 否则在**有数据且握着**的手里挑一只：右手优先（项目主手口径，与
 *    `CabinFistKeys` 的"右优先，只有一只手时按右手语义"一致）；
 * 4. 控制手从 A 换到 B 时置 `handoff`，调用方据此打一条"接管"日志并复位跟随偏移。
 *
 * **没有数据的手不能当控制手**：握拳状态来自去抖器，手消失时去抖器会保持几帧，
 * 此时把拳当"还在握"会让物体跟着上一帧的旧位置走。
 *
 * @param previous 上一帧的控制手
 * @param rightFist 右手本帧是否稳定握拳
 * @param leftFist 左手本帧是否稳定握拳
 * @param rightUsable 右手本帧是否有数据（`false` 时即使 [rightFist] 为真也不采纳）
 * @param leftUsable 左手本帧是否有数据
 */
fun resolveHandController(
    previous: HandSide?,
    rightFist: Boolean,
    leftFist: Boolean,
    rightUsable: Boolean,
    leftUsable: Boolean,
): HandOwnership {
    val rightHeld = rightFist && rightUsable
    val leftHeld = leftFist && leftUsable
    val previousStillHeld =
        when (previous) {
            HandSide.RIGHT -> rightHeld
            HandSide.LEFT -> leftHeld
            null -> false
        }
    val controller =
        when {
            previousStillHeld -> previous
            rightHeld -> HandSide.RIGHT
            leftHeld -> HandSide.LEFT
            else -> null
        }
    val handoff = controller != null && previous != null && controller != previous
    val reason =
        when {
            controller == null ->
                "无控制手（右=${describe(rightFist, rightUsable)} 左=${describe(leftFist, leftUsable)}）"
            handoff -> "控制手接管 ${previous?.name} → ${controller.name}"
            previous == null -> "控制手=${controller.name}（新建立）"
            else -> "控制手=${controller.name}（保持）"
        }
    return HandOwnership(controller = controller, handoff = handoff, reason = reason)
}

/** 一侧手的读数：`拳` / `开` + 是否缺数据。 */
private fun describe(fist: Boolean, usable: Boolean): String =
    when {
        !usable -> "无数据"
        fist -> "拳"
        else -> "开"
    }
