package com.spacetraveler.universe.adapter

import com.pico.spatial.core.ecs.Entity

/**
 * 「宇宙世界的附加层」：每建好一个舷窗的 Portal 世界，就往里挂一次自己的实体。
 *
 * ## 为什么需要这个钩子
 *
 * 舷窗的窗外宇宙是**按窗创建**的（`PortholeSpace.createUniverseWorld`），
 * 而"窗外的宇宙里还要画什么"属于别的模块：例如导航球面在半径超过房间后，
 * 只能透过舷窗看到（`navsphere/adapter/NavSpherePortalLayer`）。
 *
 * 如果让 [PortholeSpace] 直接认识导航球，`universe` 就会反向依赖 `navsphere`；
 * 反过来让导航球自己去"找窗"，它又得知道窗的生命周期。所以这里只留一个
 * **单向钩子**：窗建好 / 拆掉 → 通知组合根 → 组合根决定挂什么、清什么。
 *
 * ## 谁实现、谁注册
 *
 * 只由组合根（`content/UniverseStage` → `tablet/PortholeEditorHost`）实现并注册。
 * [PortholeSpace] 只负责"建好就调一次"，不关心挂上去的是什么。
 *
 * ## 生命周期
 *
 * 钩子拿到的 [Entity] 是**宇宙世界根**：它是这个世界的身份，也是父实体。
 * 世界被摘掉时挂上去的子实体会一起消失 —— 但**实现方手里的引用不会**：
 * 它得靠 [undecorate] 被通知一次，否则会一直握着已删除的实体（BUG-0027）。
 * 同一个世界只会被通知一次建 / 一次删（见 `setWorldDecorator` 的补挂逻辑）。
 */
interface UniverseWorldDecorator {

    /**
     * 往一个已经挂进场景的宇宙世界里加东西。
     *
     * 抛异常会被 [PortholeSpace] 吞掉并记一条日志：一个附加层建不出来，
     * 不该让整扇窗的星空一起消失。
     *
     * @param world 宇宙世界根实体（Stage 坐标下位于窗心）
     */
    fun decorate(world: Entity)

    /**
     * 世界要被摘掉了：丢掉对它的引用（**幂等**，重复调用无害）。
     *
     * ## 为什么要有这一半
     *
     * 只有 [decorate] 的钩子是"注册路径有、注销路径没有"：附加层里的 `Map<Entity, …>`
     * 只增不减，`worldCount()` 会多报、每帧还会遍历已删除的世界。
     *
     * 默认空实现是为了不强迫既有实现接手一个它根本不需要的生命周期；
     * 但**凡是按世界根持有引用的实现都必须实现它**（导航球的窗外侧镜像就是这类）。
     *
     * @param world 即将被摘掉的宇宙世界根实体；此时实体仍有效
     */
    fun undecorate(world: Entity) = Unit
}
