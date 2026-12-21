package com.spacetraveler.window.session

import com.spacetraveler.window.model.PortholeRecord

/**
 * 注册表订阅的**成对**持有者：`attach` 一次、`detach` 一次，中间只保留一个监听。
 *
 * ## 为什么单独抽出来（缺口 #34，`P4-D4`）
 *
 * `PortholeScene` 会随房间重扫 / 画质切换**重建**（组合根 `sync()` 新建一个实例）。
 * 早先的场景只在构造后 `attach(registry)`，**从不摘监听**：
 *
 * - 旧场景继续收到快照，把同一批窗在同一个 `content` 上**再建一遍**（窗画两遍）；
 * - 旧场景的实体树与宇宙世界没人调 `destroy()`，原生网格一直占着（KB C30）；
 * - 每重扫一次就多一个永久监听，越用越慢，且 `revision` 脏判断彻底失效。
 *
 * 抽成这个纯 Kotlin 类有两个目的：
 *
 * 1. **成对**：`attach` 自己会先 `detach`，重复 `attach` 同一份注册表不会叠监听；
 *    `detach` 幂等，销毁路径可以放心重复调用。
 * 2. **能脱离模拟器测**：`PortholeRegistry` 是纯 Kotlin，监听只是 lambda，
 *    所以订阅计数与回调行为都能用 JVM 单测钉住 —— 不必等一台模拟器去数。
 *
 * 线程约定：与注册表一致，只在主线程使用（注册表的变更通知也是主线程发出的）。
 *
 * @param onSnapshot 收到快照时做什么（通常是"把场景对齐到这份快照"）
 */
class PortholeRegistrySubscription(
    private val onSnapshot: (List<PortholeRecord>) -> Unit,
) {

    /** 当前订阅的注册表；`null` = 未订阅。 */
    private var subscribedRegistry: PortholeRegistry? = null

    /** 真正交给注册表的那个 lambda（`detach` 必须用同一个引用才能摘掉）。 */
    private var registeredListener: ((List<PortholeRecord>) -> Unit)? = null

    /** 是否已订阅。 */
    val isSubscribed: Boolean
        get() = subscribedRegistry != null

    /**
     * 订阅 [registry]，并**立刻**用它当前的快照回调一次。
     *
     * 已订阅同一份注册表时直接返回（幂等，不会叠监听）；换了另一份注册表时先摘旧的。
     */
    fun subscribe(registry: PortholeRegistry) {
        if (subscribedRegistry === registry) return
        detach()
        val listener: (List<PortholeRecord>) -> Unit = { snapshot -> onSnapshot(snapshot) }
        subscribedRegistry = registry
        registeredListener = listener
        registry.addListener(listener)
        onSnapshot(registry.snapshot())
    }

    /** 摘掉监听。幂等；之后可以再 [subscribe] 别的注册表。 */
    fun detach() {
        val registry = subscribedRegistry
        val listener = registeredListener
        // 先把自己的引用清掉再摘：监听回调里若又触发 detach，不会重复摘同一个
        subscribedRegistry = null
        registeredListener = null
        if (registry != null && listener != null) registry.removeListener(listener)
    }
}
