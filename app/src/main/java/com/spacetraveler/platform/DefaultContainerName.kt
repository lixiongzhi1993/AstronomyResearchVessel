package com.spacetraveler.platform

import android.util.Log

/**
 * 读平台的**默认窗口容器名**（SDK 没有公开 getter，只能反射）。
 *
 * ## 为什么需要它
 *
 * 调试要"收起房间里那张 2D 首页面板"，好让 `screencap` 只留 Stage 的 3D 内容。
 * `SpatialNavigator.minimizeWindowContainer()` 的**无参重载作用于当前容器**
 * （`DefaultSpatialNavigator` 里 `currentContainerId` 就是组合所在的那个 Stage），
 * 所以在 Stage 里调它收的是 Stage 自己，收不到默认窗口 —— 实测现象是
 * "指令回 success，画面一点没变"。
 *
 * 要收默认窗口就必须给**名字**：`minimizeWindowContainer(name, className)`。
 * 名字由 SDK 在 `launch()` 里写进 `SpatialContainerManager.defaultContainerName`
 * （模拟器日志里能看到 `default container name SpaceTravelerMainWindow`），
 * 但这个字段只暴露给平台内部（Kotlin 侧是 `internal`），所以只能反射读。
 *
 * ## 边界
 *
 * - 只读一个量，不调平台方法；拿不到就返回 `null`，调用方退回"如实报告不可用"。
 * - 反射失败**不是**致命错误：release 包根本不会走到这里（调试通道只在 debuggable 包启动），
 *   而 debug 包不做 R8，字段名不会被混淆。
 */
object DefaultContainerName {

    /** 日志标签：与其余模块共用。 */
    private const val TAG = "SpaceTraveler"

    /**
     * SDK 里承载该名字的类。
     *
     * 这个类属于 `com.pico.spatial.core`，是 SDK 内部实现，**升级 SDK 时字段可能变**；
     * 所以 [resolve] 失败时只打一行日志并返回 `null`，绝不抛。
     */
    private const val MANAGER_CLASS = "com.pico.spatial.core.container.SpatialContainerManager"

    /** 静态字段名（Kotlin `object` 的 `@JvmField` / 平台写入的那个）。 */
    private const val NAME_FIELD = "defaultContainerName"

    /** 只解析一次：启动期就定下来了，运行期不会变（变也只影响调试指令）。 */
    @Volatile
    private var cached: String? = null

    /** 是否已经尝试过解析（无论成功失败，避免每次指令都反射一遍并刷日志）。 */
    @Volatile
    private var resolved: Boolean = false

    /**
     * 取默认窗口容器名。
     *
     * @return 容器名；拿不到（类被裁掉 / 字段改名 / 还没初始化）时 `null`
     */
    fun resolve(): String? {
        if (resolved) return cached
        synchronized(this) {
            if (resolved) return cached
            cached = runCatching { readName() }.onFailure { Log.w(TAG, "NAV: 读默认容器名失败 -> ${it.message}") }.getOrNull()
            resolved = true
            if (cached == null) {
                Log.w(TAG, "NAV: 拿不到默认容器名，`panel hide/show` 将退回无参重载（收的是当前容器）")
            } else {
                Log.i(TAG, "NAV: 默认窗口容器名=$cached")
            }
            return cached
        }
    }

    private fun readName(): String? {
        val managerClass = Class.forName(MANAGER_CLASS)
        // 优先字段（平台写入的就是它）；字段被改成私有的话退回 getter
        val fromField =
            runCatching {
                    managerClass.getField(NAME_FIELD).get(null) as? String
                }
                .getOrNull()
        if (!fromField.isNullOrBlank()) return fromField
        return runCatching {
                managerClass.getMethod("getDefaultContainerName").invoke(null) as? String
            }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }
}
