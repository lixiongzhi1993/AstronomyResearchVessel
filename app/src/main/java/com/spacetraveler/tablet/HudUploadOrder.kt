package com.spacetraveler.tablet

import com.spacetraveler.hud.HudPanelSlot

/**
 * HUD 面板贴图换绑的**排队顺序**（纯函数，零 SDK，JVM 可测）。
 *
 * ## 为什么顺序需要一条规则（2026-12-14 真机，BUG-0344 §3.3.1 / §4.1）
 *
 * 换绑（`material.setBaseColorTexture`）是主线程上的 GPU 写，**每帧只允许一张**：
 * 四张同帧换绑实测一帧 **320–324 ms**（`FRAME … 324ms@ST/updateHud`），
 * GPU 一侧在等 fence 时更糟（崩溃那次就卡在这里）。既然一帧只有一张的额度，
 * 就必然要回答"这一张给谁"。
 *
 * 规则只有一条：**正在展开的面板优先**。理由是可观察的 —— 玩家点开一块面板时，
 * 眼睛盯着的就是它；收起态那几块的预烘焙图晚一两帧换上没人看得出来
 * （它们正贴在身体侧后方，且旧图仍然留在面板上，不会变白）。
 *
 * ## 为什么单独成文件
 *
 * 「谁先谁后」是这段逻辑里唯一有判断、也可能出错的部分，其余（取面板实体、
 * 调上传、记失败）都是本帧的 I/O。把它从组合根里摘出来，
 * 组合根就少一个函数、且这条顺序可以被 JVM 用例直接锁住
 * （`HostBudgetRules` 的棘轮要求：能搬的先搬）。
 */
internal object HudUploadOrder {

    /**
     * 本帧的候选槽位顺序（**不含去重**：一个槽位只出现一次）。
     *
     * @param slots 全部槽位（通常是 `HudPanelSlot.entries`，保持枚举声明顺序当稳定序）
     * @param expandedSlots 当前处于展开态、且**应当**优先换绑的槽位
     *   （面板整体隐藏时调用方传空集：隐藏时没有任何一块在玩家眼前）
     * @return 展开中的槽位在前，其余按 [slots] 原顺序在后
     */
    fun candidates(
        slots: List<HudPanelSlot>,
        expandedSlots: Set<HudPanelSlot>,
    ): List<HudPanelSlot> {
        if (expandedSlots.isEmpty()) return slots
        val front = slots.filter { it in expandedSlots }
        val rest = slots.filter { it !in expandedSlots }
        return front + rest
    }
}
