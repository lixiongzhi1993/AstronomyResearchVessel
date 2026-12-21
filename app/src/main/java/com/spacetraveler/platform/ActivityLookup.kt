package com.spacetraveler.platform

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/**
 * 从 Compose / 适配层拿到的 [Context] 向外找到真正的 [Activity]。
 *
 * ## 为什么需要
 *
 * 运行时权限（空间数据、手部追踪）必须由 Activity 申请，而适配层拿到的通常是
 * `ContextThemeWrapper`（Compose）或 `Application`。整条包装链上都不一定有 Activity
 * （后台服务 / 单元测试），所以返回 `null` 是**正常结果**，调用方必须能降级。
 *
 * 与 `room/adapter/RoomScanSources.kt` 里那份私有实现同一逻辑：这里收成一处，
 * 以后再加权限就不用第三次抄。
 */
fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
