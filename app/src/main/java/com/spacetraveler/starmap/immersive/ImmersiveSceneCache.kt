package com.spacetraveler.starmap.immersive

/**
 * 沉浸星图**基场景缓存**：重投影按节拍，指向每帧（BUG-0314 R15）。
 *
 * ## 为什么单独抽一个类
 *
 * `ImmersiveStarMapHost.frame()` 里要同时满足三条：
 *
 * 1. 节拍到点的那一帧必须真的重投影（否则读数停在旧值）；
 * 2. 节拍外的帧复用上一份场景，**不能**用空场景覆盖已经画出来的东西；
 * 3. 首帧就落在节拍外时，这一帧什么都不写，等下一次节拍（宁可晚一帧画，也不要闪一下）。
 *
 * 三条都是"缓存的取值规则"，写成内联 `if` 时很难被单测覆盖，而错一条就是整屏消失。
 * 抽成纯数据类之后可以用 JVM 用例逐条锁住；泛型只是为了让测试不必构造真实场景。
 *
 * @param S 场景类型（生产上是 [ImmersiveChartScene]）
 * @param E 眼位类型（生产上是立方体本地的 `Vec3`）
 */
class ImmersiveSceneCache<S, E> {

    /** 最近一次重投影出来的场景；没装配过任何一帧时为 `null`。 */
    var cachedScene: S? = null
        private set

    /** 与 [cachedScene] 配套的眼位（同一帧算出来的，不能跨帧混用）。 */
    var cachedEye: E? = null
        private set

    /**
     * 喂一帧。
     *
     * @param rebuild 本帧要不要重投影
     * @param build 装配函数：**只在 [rebuild] 为真时调用**（重投影是重活，不能每帧跑）
     * @return 本帧可用的 `场景 to 眼位`；节拍外且从未装配过时 `null`
     *   —— 调用方必须"返回 null 就这一帧什么都不写"
     */
    fun frame(rebuild: Boolean, build: () -> Pair<S, E>): Pair<S, E>? {
        if (rebuild) {
            val built = build()
            cachedScene = built.first
            cachedEye = built.second
        }
        val scene = cachedScene ?: return null
        val eye = cachedEye ?: return null
        return scene to eye
    }

    /** 清空（释放 / 换 Stage：下一次必须重新装配，不能复用上一场景的眼位）。 */
    fun clear() {
        cachedScene = null
        cachedEye = null
    }
}
