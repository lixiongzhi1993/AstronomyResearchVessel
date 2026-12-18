package com.spacetraveler.platform

/** 主线程状态。Android 只接受一个在途请求，空结果表示取消，非空拒绝不能自动重弹。 */
internal class PermissionQueue {
    data class Request(val permission: String, val code: Int, val retries: Int = 0)

    private val pending = ArrayDeque<Request>()
    private val completedAutomatic = mutableSetOf<Int>()
    var active: Request? = null
        private set

    fun enqueue(request: Request, automatic: Boolean) {
        if (active?.code == request.code || pending.any { it.code == request.code }) return
        if (automatic && !completedAutomatic.add(request.code)) return
        pending.addLast(request)
    }

    fun take(): Request? {
        if (active != null) return null
        return pending.removeFirstOrNull()?.also { active = it }
    }

    /** 必须在调用系统接口前设置 active，系统忙时可能在调用栈内同步回调。 */
    fun finish(code: Int, cancelled: Boolean): Boolean {
        val request = active?.takeIf { it.code == code } ?: return false
        active = null
        if (!cancelled || request.retries >= 2) return false
        pending.addLast(request.copy(retries = request.retries + 1))
        return true
    }
}
