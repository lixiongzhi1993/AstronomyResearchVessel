package com.spacetraveler.companion

import com.spacetraveler.math.Vec3

/**
 * 舱内主线程持有的花盆加载请求。模型相同，装配前的再次取用只需更新落点。
 * 收起或换容器时撤销旧请求。即使新落点与旧落点相同，旧模型也不能挂到场景里。
 */
internal class FlowerPlacement {
    class Request

    private var active: Request? = null
    var pendingBaseM: Vec3? = null
        private set

    /** 只有首次请求需要启动加载。 */
    fun place(baseM: Vec3): Request? {
        pendingBaseM = baseM
        if (active != null) return null
        return Request().also { active = it }
    }

    fun target(request: Request): Vec3? = if (request === active) pendingBaseM else null

    /** 成功或失败都结束自己的请求，迟到的结果不能结束新请求。 */
    fun finish(request: Request): Boolean {
        if (request !== active) return false
        clear()
        return true
    }

    fun clear() {
        active = null
        pendingBaseM = null
    }
}
