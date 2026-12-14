package com.spacetraveler.tablet

/** 帧首继承上一帧的持有者。空手帧第一次起抓即占用，后续模块不能抢占。 */
class GrabOwnerSnapshot {
    private var partId: String? = null

    fun set(partId: String?) {
        this.partId = partId
    }

    fun claim(id: String?) {
        if (partId == null) partId = id
    }

    fun get(): String? = partId
}
