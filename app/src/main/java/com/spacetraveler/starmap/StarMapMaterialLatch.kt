package com.spacetraveler.starmap

/**
 * 「材质」与「贴图」谁先到都能配上对的**一次性配对器**。
 *
 * ## 为什么需要它（BUG-0075 复发）
 *
 * 星图的微波背景壳有两个异步来源：材质在建件队列里（每件间隔 2.5 s，排在第四件，
 * 实测要 20 s 才建到），贴图在独立协程里解码（实测 9 s 就到）。两者顺序**不确定**，
 * 而绑定只写在一个方向（"贴图到了就绑到材质上"）时，只要贴图先到，`material` 还是 null，
 * `?.` 把这次绑定静默吞掉 —— 壳从此永远是一块**没有贴图的纯白球**，
 * 把里面的银河点云与微波背景纹理一起糊掉。
 *
 * 配对器把两个方向都记住：先到的留着等后到的，后到的一到就绑，且**只绑一次**。
 * 纯 Kotlin、不碰平台类型，所以能在 JVM 上锁住（见 `StarMapMaterialLatchTest`）。
 *
 * @param applyTexture 真正把贴图交给材质的动作（适配层传 SDK 调用进来；抛异常表示绑定失败）
 * @param M 材质类型
 * @param T 贴图类型
 */
class StarMapMaterialLatch<M : Any, T : Any>(
    private val applyTexture: (M, T) -> Unit,
) {
    /** 已登记的材质（可能还在等贴图）。 */
    private var material: M? = null

    /** 已登记的贴图（可能还在等材质）。 */
    private var texture: T? = null

    /** 最后一次**绑定成功**的材质；`null` = 还没绑上。 */
    private var boundMaterial: M? = null

    /**
     * 材质是否已经拿到贴图。
     *
     * **壳的可见性必须问这个值，而不是"贴图对象是否为 null"**：
     * 贴图对象先到、材质后到时，前者为 true 而实际什么都没绑上 ——
     * 那正是白球出现的那一刻。
     */
    val isBound: Boolean
        get() = boundMaterial != null

    /** 当前卡在哪一步（写日志 / 调试读数用，不参与判定）。 */
    val pendingReason: String
        get() = when {
            isBound -> "已绑定"
            material == null && texture == null -> "材质与贴图都未就绪"
            material == null -> "等材质"
            texture == null -> "等贴图"
            else -> "待绑（上一次绑定失败）"
        }

    /**
     * 登记材质（建件时调）。
     *
     * @param value 新建出来、还没有贴图的材质
     * @return true = 这次登记顺手把贴图绑上了（调用方可据此打一行日志）
     * @throws Exception 绑定失败时原样抛出（`boundMaterial` 不会被写成已绑）
     */
    fun provideMaterial(value: M): Boolean {
        material = value
        if (boundMaterial === value) return false
        val readyTexture = texture ?: return false
        bind(value, readyTexture)
        return true
    }

    /**
     * 登记贴图（解码完成时调）。
     *
     * @param value 新建出来的贴图资源
     * @return true = 这次登记顺手绑上了材质
     * @throws Exception 绑定失败时原样抛出
     */
    fun provideTexture(value: T): Boolean {
        texture = value
        val readyMaterial = material ?: return false
        if (boundMaterial === readyMaterial) return false
        bind(readyMaterial, value)
        return true
    }

    /** 真正绑定：成功后才记账，失败时保持"未绑"，下一次登记还能重试。 */
    private fun bind(target: M, texture: T) {
        applyTexture(target, texture)
        boundMaterial = target
    }
}
