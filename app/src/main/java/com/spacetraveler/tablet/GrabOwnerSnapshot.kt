package com.spacetraveler.tablet

/** 帧首继承上一帧的持有者。空手帧第一次起抓即占用，后续模块不能抢占。 */
class GrabOwnerSnapshot {
    /** 上帧持有者先占位，其余模块只在空闲时按优先级尝试起抓。 */
    fun beginFrame(previous: String?, music: String?, chartHeld: Boolean) {
        partId = previous ?: music ?: com.spacetraveler.interaction.GrabPartPriority.CHART_PAN.takeIf { chartHeld }
    }

    fun chartAvailable(): Boolean =
        partId == null || partId == com.spacetraveler.interaction.GrabPartPriority.CHART_PAN

    private var partId: String? = null

    fun set(partId: String?) {
        this.partId = partId
    }

    fun claim(id: String?) {
        if (partId == null) partId = id
    }

    fun get(): String? = partId
}
