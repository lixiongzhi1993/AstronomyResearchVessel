package com.spacetraveler.telescope

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.warp.WarpAim
import com.spacetraveler.warp.WarpTargeting

/**
 * 望远镜锁定的**结构检索入口**：给定一条天球方向与锥半角，在这一层里找可锁定结构。
 *
 * ## 为什么要接口而不是直接拿目标表
 *
 * 目标表由驾驶会话**唯一持有**（`FlightSession`，星图按需补表也在那里）。望远镜是
 * 只读消费者：它不知道"现在在哪一层"、也不该能改目标表
 * （`modular-decoupling.mdc` §三 单一所有者）。
 * 所以领域层这里只声明"我需要查一次"，由组合根接到 `FlightSession.acquireStructuralTarget`。
 *
 * @see TelescopeLock.acquire
 */
fun interface TelescopeStructuralFinder {

    /**
     * 在天球方向 [axis] 的 [coneHalfAngleDegrees] 锥内找最该锁定的上层结构。
     *
     * @param axis 天球坐标方向（单位向量；与 `WarpTarget.direction` 同一套）
     * @param coneHalfAngleDegrees 锥半角（度）
     * @return 命中的目标；锥内没有合格目标时 `null`
     */
    fun find(axis: Vec3, coneHalfAngleDegrees: Float): WarpAim?
}

/**
 * 十字准星锁定的结果。
 *
 * @param target 要交给 `FlightSession.lockTarget` 的目标（星图高亮的是**同一个 id**）
 * @param angularDistanceDegrees 目标偏离准星（= 逻辑视向 θ）的角距（度）
 * @param viaSystemBody 是否由窗外**本系星体**命中（`false` = 上层结构）
 */
data class TelescopeLockResult(
    val target: WarpTarget,
    val angularDistanceDegrees: Double,
    val viaSystemBody: Boolean,
) {

    /** 一行回执：名字 / 类别 / 角距 / 来源。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "%s（%s）角距 %.2f° · %s · id=%s",
            target.name,
            target.kind,
            angularDistanceDegrees,
            if (viaSystemBody) "窗外星体" else "上层结构",
            target.id,
        )
}

/**
 * 望远镜**十字准星**在该锁谁（方案 §5.8 的两级优先级，纯函数、零 SDK）。
 *
 * ```
 * ① 窗外本系星体（有 bodyId 且能对上本系目标表）—— 角距最小者
 * ② 上层结构（恒星系 / 星系 / 团）—— 交给 TelescopeStructuralFinder，走 WarpTargeting 的层级规则
 * ```
 *
 * ## 为什么先星体
 *
 * 望远镜架在舷窗边，玩家人眼看到的是**这颗天体**（"锁那颗土星"），
 * 而上层结构是星图上的目标。先星体符合"指着谁锁谁"，也不会出现
 * "准星对着土星、锁到了 30 光年外的恒星系"。
 *
 * ## 锥半角为什么不直接用视场
 *
 * 准星是像面中心的一个十字，它覆盖的天区随 F 变细（这正是望远镜能精瞄的原因），
 * 所以锥取 [crosshairConeDegrees]：`F/2`，但**不超过** [WarpTargeting.ACQUIRE_CONE_HALF_ANGLE_DEGREES]
 * （30° 档下若取 15°，会锁到远离准星的边缘天体），也**不低于** [CROSSHAIR_MIN_CONE_DEGREES]
 * （0.01° 档下 `F/2 = 0.005°` 比手抖还小，几乎永远锁不上）。
 *
 * ## 不做的事
 *
 * - 不改任何状态：本函数只返回"该锁谁"；`addWarpTargets` / `lockTarget` 由组合根调。
 * - 不处理"相位不允许"：`FlightSession.lockTarget` 在跃迁中会拒绝，那是它的守卫。
 */
object TelescopeLock {

    /**
     * 准星锥的下限（度）。
     *
     * 0.02° ≈ 1.2 角分：在 0.01° 档（3000×）下，一件真实仪器的抖动就在这个量级；
     * 再小就变成"必须像素级对准"，那是校准台的活，不是玩家的手。
     */
    const val CROSSHAIR_MIN_CONE_DEGREES: Double = 0.02

    /**
     * 准星锥半角（度）：`F/2`，夹在 [CROSSHAIR_MIN_CONE_DEGREES] 与
     * [WarpTargeting.ACQUIRE_CONE_HALF_ANGLE_DEGREES] 之间。
     *
     * @param fieldDegrees 当前视场全角（度，`> 0`）
     */
    fun crosshairConeDegrees(fieldDegrees: Double): Double {
        val half = if (fieldDegrees.isFinite() && fieldDegrees > 0.0) fieldDegrees / 2.0 else 0.0
        return half
            .coerceAtLeast(CROSSHAIR_MIN_CONE_DEGREES)
            .coerceAtMost(WarpTargeting.ACQUIRE_CONE_HALF_ANGLE_DEGREES.toDouble())
    }

    /**
     * 在该锁谁：先窗外本系星体，再上层结构。
     *
     * @param axis 准星方向（**天球坐标**单位向量；与 `SkyBody.direction` 同一套）
     * @param fieldDegrees 当前视场全角（度）
     * @param bodies 本帧窗外画出的天体（`telescope` 的星表输入，与舷窗同一份）
     * @param systemBodies 当前行星系的可锁定星体目标（`FlightSession.systemBodyList()`）
     * @param finder 上层结构检索（组合根接到驾驶会话；`null` = 没有目标表）
     * @param coneHalfAngleDegrees 指定检索锥半角（度）。`null` = 按视场算（[crosshairConeDegrees]）；
     *   给值时用于"画面里没有可导航光点 → 在整个指向锥里找最近目标"的兜底
     * @return 该锁谁；准星下什么都没有时 `null`
     */
    fun acquire(
        axis: Vec3,
        fieldDegrees: Double,
        bodies: List<SkyBody>,
        systemBodies: List<WarpTarget>,
        finder: TelescopeStructuralFinder?,
        coneHalfAngleDegrees: Double? = null,
    ): TelescopeLockResult? {
        if (!axis.isFiniteDirection()) return null
        val cone =
            coneHalfAngleDegrees
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?: crosshairConeDegrees(fieldDegrees)
        nearestSystemBody(axis, cone, bodies, systemBodies)?.let { return it }
        val structural = finder?.find(axis, cone.toFloat()) ?: return null
        return TelescopeLockResult(
            target = structural.target,
            angularDistanceDegrees = structural.angularDistanceDegrees.toDouble(),
            viaSystemBody = false,
        )
    }

    /**
     * 在锥内挑角距最小的本系星体。
     *
     * 配对只用 `bodyId`（生产者自己写的 id），**不按索引对齐**：多出卫星以后
     * 位置错一格就会"指着月亮锁到木星"（`SkyBody.bodyId` 的注释有实测教训）。
     * 没写 id 的老快照直接不参与 —— 宁可锁上层结构，也不要锁错天体。
     *
     * @param axis 准星方向（天球坐标）
     * @param coneDegrees 锥半角（度）
     * @param bodies 本帧窗外天体
     * @param systemBodies 本系星体目标表（按 id 查）
     */
    private fun nearestSystemBody(
        axis: Vec3,
        coneDegrees: Double,
        bodies: List<SkyBody>,
        systemBodies: List<WarpTarget>,
    ): TelescopeLockResult? {
        if (bodies.isEmpty() || systemBodies.isEmpty()) return null
        val byId = systemBodies.associateBy { it.id }
        var bestTarget: WarpTarget? = null
        var bestAngle = Double.MAX_VALUE
        bodies.forEach { body ->
            val id = body.bodyId ?: return@forEach
            val target = byId[id] ?: return@forEach
            val angle = angularDistanceDegrees(axis, body.direction).toDouble()
            if (angle > coneDegrees) return@forEach
            if (angle < bestAngle) {
                bestAngle = angle
                bestTarget = target
            }
        }
        return bestTarget?.let {
            TelescopeLockResult(target = it, angularDistanceDegrees = bestAngle, viaSystemBody = true)
        }
    }

    /** 方向是否可用（三个分量有限且长度不为零）。 */
    private fun Vec3.isFiniteDirection(): Boolean =
        x.isFinite() && y.isFinite() && z.isFinite() && lengthSquared() > 1e-8f
}
