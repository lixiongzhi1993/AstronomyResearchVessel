package com.spacetraveler.navsphere.adapter

import android.util.Log
import com.pico.spatial.core.ecs.Entity

/**
 * 实体可见性的**幂等写入**：值没变就不碰 ECS。
 *
 * ## 为什么不能每帧写
 *
 * 写 `ModelComponent.isVisible` 会让平台重新走一遍渲染资源绑定，而"显示 / 隐藏"
 * 是玩家会反复拨的开关（`hud hide`、锁定 / 解锁）。只在值变化时写，稳帧期就是 0 次调用。
 *
 * ## 为什么写整棵子树
 *
 * GLB 的网格常挂在子节点上，只写根节点等于什么都没做（模型"加载成功但看不见"的典型原因）。
 * 锁定读数的根实体也靠这一条把子面片一起收掉。
 *
 * 导航球的准星 / 逃逸圈 / 目标标记 / 锁定读数共用本类；两处各写一份必然有一处漏掉
 * `setSubtreeModelVisible` 或漏掉幂等判断。
 */
internal class VisibilityGate {

    /** 上一次写进去的值；`null` = 还没写过。 */
    private var applied: Boolean? = null

    /**
     * 写一次可见性（值没变时直接返回）。
     *
     * @param entity 要写的实体（子树一起写）
     * @param visible 目标可见性
     */
    fun apply(entity: Entity, visible: Boolean) {
        if (applied == visible) return
        applied = visible
        runCatching { entity.setSubtreeModelVisible(visible) }
            .onFailure { Log.w(TAG_NAV_ADAPTER, "NAV: 可见性写入失败 -> ${it.message}") }
    }

    /** 忘掉"上次写过的值"，让下一次 [apply] 一定真写（实体被换掉时必须调）。 */
    fun reset() {
        applied = null
    }
}

/** 日志标签：与其余模块共用，方便一次筛出整条链路。 */
private const val TAG_NAV_ADAPTER = "SpaceTraveler"
