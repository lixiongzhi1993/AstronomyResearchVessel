package com.spacetraveler.interaction.adapter

import android.util.Log
import com.spacetraveler.room.RoomPose
import com.spacetraveler.platform.RoomWorldRoot
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Quat
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import java.util.Locale

/**
 * **追踪空间（Stage）→ 场景内容空间** 的唯一换算入口。
 *
 * ## 为什么必须有这一层（BUG-0328 §11）
 *
 * 平台把追踪数据（`HandTrackingProvider` / `ControllerTrackingProvider` /
 * `HMDTrackingProvider` / `PlaneTrackingManager`）报在**当前 Stage 坐标系**里；
 * 而 `content.addEntity(entity)` 之后的 `TransformComponent` 是 **`SpatialView` 内容空间**
 * 里的坐标（官方原文：内容空间原点在**视图的几何中心**）。
 *
 * 两者只有在"内容空间恰好与 Stage 重合"时才相等 —— 那是巧合，不是契约。
 * 官方每个示例在把追踪值写进实体、或拿它与实体几何比较之前都会做一次
 * `convertPositionFrom(value, null)`：
 *
 * - `sample_tracking.md`：手 / 头 / 手柄 / 眼追
 * - `sample_raycast.md`：手柄射线原点
 * - `..._plane-detection.md`：平面锚点
 *
 * 本项目此前六处追踪/感知入点都是"原样抄"，于是"判定用的手"与"画出来的模型"差一个
 * **房间向量 T**：手要越过看得见的模型才够得到壳，且这个偏差**不跟物体偏航转**
 * （T 是把内容空间摆进房间的那一下，锚在房间里）。
 *
 * ## 实现要点（照官方写法）
 *
 * `convertPositionFrom(value, null)` 的 `null` 表示"输入是容器坐标"、返回值是
 * 相对调用者的坐标。舱内以 RoomWorldRoot 作为调用者，直接拿到房间局部坐标。
 * 另建一个单位实体只测 SDK 内容空间偏置，其它 Stage 仍按单位实体转换。
 * 空实体没有 `ModelComponent`，不会画出任何东西。
 *
 * 线程：`convertPositionFrom` 标了 `@MainThread`，本类只在帧循环（主线程）用。
 *
 * ## 诊断
 *
 * 每 [LOG_INTERVAL_SECONDS] 秒打一行 `SPACE-FRAME:` 读数（原始点 / 换算后点 / Δ 的模），
 * 那是"两个空间到底差多少厘米"的唯一同帧证据；`|Δ|` 恒为 0 说明这台设备上两者重合。
 * 调试指令 `space frame off` 可临时关掉换算做 A/B（`on` 恢复）。
 */
class StageToContentFrame(private val content: SpatialViewContent) {

    /**
     * 换算锚点：变换为单位阵、直接挂在 content 下的空实体。
     *
     * `null` = 建不出来（容器还没就绪 / 平台异常）⇒ 所有换算退化为"原样返回"，
     * 并在日志里说清退化了什么（不许静默）。
     */
    private val probe: Entity? =
        runCatching { Entity().also { content.addEntity(it) } }
            .onFailure { Log.w(TAG_SPACE_FRAME, "SPACE-FRAME: 换算锚点建不出来，追踪值原样使用 -> ${it.message}") }
            .getOrNull()

    // The neutral probe measures C_from_T independently of the currently applied root.
    // Entity.convert*From on the room root gives R_from_T directly, including SDK offsets.
    private val room = RoomWorldRoot.of(content)
    private val anchor get() = room?.entity ?: probe

    internal fun contentFromStage(): RoomPose? {
        val entity = probe ?: return null
        return runCatching {
            val p = entity.convertPositionFrom(Vec3.ZERO.toVector3(), null).toVec3()
            val q = entity.convertRotationFrom(Quat(0f, 0f, 0f, 1f), null)
            val result = RoomPose.checked(p, FlightQuat(q.x, q.y, q.z, q.w)) ?: return null
            val check = entity.convertPositionFrom(Vec3.RIGHT.toVector3(), null).toVec3()
            result.takeIf { check.distanceTo(it.point(Vec3.RIGHT)) < .002f }
        }.getOrNull()
    }

    internal fun roomFromStage(): RoomPose? {
        val raw = contentFromStage() ?: return null
        return room?.contentFromRoom?.inverse()?.times(raw) ?: raw
    }

    internal fun placeRoom(pose: RoomPose) {
        checkNotNull(room).place(pose)
    }

    /**
     * 是否启用换算（调试 A/B 用）。
     *
     * 关掉时行为与修复前完全一致（追踪值原样进判定），用来在真机上做"开/关"对比：
     * 开着能抓到、关掉要越过模型才抓到 ⇒ 这条换算就是根因。
     */
    var enabled: Boolean = true
        private set

    /** 上一次诊断日志的时间戳（纳秒）；0 = 还没打过。 */
    private var lastLogNanos: Long = 0L

    /** 上一次诊断日志里的 |Δ|（米）；用于"Δ 变了才再打"的限流。 */
    private var lastLoggedDeltaM: Float = Float.NaN

    /** 换算是否真的生效过（第一次成功后置真；给 `space frame status` 用）。 */
    private var conversionWorked: Boolean = false

    /** 锚点是否可用。 */
    val ready: Boolean
        get() = anchor != null

    /**
     * 一个点：Stage 坐标 → 内容空间坐标。
     *
     * @param pointStageM 追踪给出的点（米，Stage）
     * @return 内容空间坐标（米）；锚点不可用 / 换算抛异常 / 已关闭时**原样返回**
     */
    fun toContent(pointStageM: Vec3): Vec3 {
        val converted = convertRaw(pointStageM) ?: return pointStageM
        // 平台在容器还没合成时会返回全 0 / 非有限值：那种结果不能进判定（会把判定点吸到原点）
        if (!converted.isFinite()) return pointStageM
        if (room == null && converted.lengthSquared() < MIN_PLAUSIBLE_LENGTH_SQUARED &&
            pointStageM.lengthSquared() > MIN_PLAUSIBLE_LENGTH_SQUARED
        ) {
            return pointStageM
        }
        return converted
    }

    /**
     * 一个**方向**：Stage 坐标 → 内容空间坐标（只转不平移）。
     *
     * 用"基点 + 基点加方向"两点之差求旋转，避免依赖平台是否提供方向换算 API。
     *
     * @param directionStage 方向（不必归一；长度会原样保留）
     * @return 内容空间里的同长度方向；不可用时原样返回
     */
    fun toContentDirection(directionStage: Vec3): Vec3 {
        val origin = convertRaw(Vec3.ZERO) ?: return directionStage
        val tip = convertRaw(directionStage) ?: return directionStage
        val result = tip - origin
        return if (result.isFinite()) result else directionStage
    }

    /**
     * 真正的换算（不带有效性闸）。
     *
     * @return 内容空间坐标；锚点不可用 / 已关闭 / 平台抛异常时为 `null`
     */
    private fun convertRaw(pointStageM: Vec3): Vec3? {
        val entity = anchor ?: return null
        if (!enabled) return null
        val converted =
            runCatching { entity.convertPositionFrom(pointStageM.toVector3(), null) }
                .onFailure {
                    Log.w(TAG_SPACE_FRAME, "SPACE-FRAME: 位置换算失败，原样使用 -> ${it.message}")
                }
                .getOrNull() ?: return null
        val result = converted.toVec3()
        if (result.isFinite()) conversionWorked = true
        return result
    }

    /**
     * 一个朝向：Stage 坐标 → 内容空间坐标。
     *
     * @param rotationStage 追踪给出的四元数（局部 → Stage）
     * @return 内容空间的朝向；锚点不可用 / 关闭 / 异常时原样返回
     */
    fun toContentRotation(rotationStage: FlightQuat): FlightQuat {
        val entity = anchor ?: return rotationStage
        if (!enabled) return rotationStage
        val sdk = Quat(rotationStage.x, rotationStage.y, rotationStage.z, rotationStage.w)
        val converted =
            runCatching { entity.convertRotationFrom(sdk, null) }
                .onFailure {
                    Log.w(TAG_SPACE_FRAME, "SPACE-FRAME: 朝向换算失败，原样使用 -> ${it.message}")
                }
                .getOrNull() ?: return rotationStage
        val result = FlightQuat(converted.x, converted.y, converted.z, converted.w).normalized()
        return if (result.isFinite()) result else rotationStage
    }

    /**
     * 一整帧手：所有关节位置与朝向换进内容空间。
     *
     * 官方示例就是这么做的（`handsEntity.convertPositionFrom(joint.position, null)` 逐关节）。
     * 换算失败或关闭时返回**原帧**（不复制，省一次分配）。
     *
     * @param frame 追踪帧（关节坐标是 Stage 量）
     * @return 内容空间的帧；调试注入帧同样会被换算（它在 Stage 数字上本来就是假的）
     */
    fun toContent(frame: HandFrame): HandFrame {
        if (anchor == null || !enabled) return frame
        val joints = LinkedHashMap<HandJointKind, HandJointPose>(frame.joints.size)
        for ((kind, pose) in frame.joints) {
            joints[kind] =
                HandJointPose(
                    positionM = toContent(pose.positionM),
                    rotation = toContentRotation(pose.rotation),
                )
        }
        return frame.copy(joints = joints)
    }

    /** 开关换算（`space frame on|off`）；切换时清掉日志限流，让下一次读数立刻打出来。 */
    fun setEnabled(value: Boolean): String {
        enabled = value
        lastLogNanos = 0L
        lastLoggedDeltaM = Float.NaN
        return if (value) {
            "空间换算：已开启（追踪值 → 内容空间）"
        } else {
            "空间换算：已关闭（追踪值原样进判定，等价于修复前行为）"
        }
    }

    /**
     * 打一行诊断读数（每秒最多一次；|Δ| 变了才打）。
     *
     * @param sampleStageM 本帧用来判定的那个点（Stage，换算前）；`null` = 本帧没有手
     */
    fun logIfDue(sampleStageM: Vec3?) {
        val now = System.nanoTime()
        if (now - lastLogNanos < LOG_INTERVAL_NANOS) return
        val point = sampleStageM ?: return
        val converted = toContent(point)
        val delta = converted - point
        val deltaM = delta.length()
        if (!lastLoggedDeltaM.isNaN() && kotlin.math.abs(deltaM - lastLoggedDeltaM) < DELTA_CHANGE_EPSILON_M) {
            // Δ 没变：只推进时间戳，不刷屏（一秒一行的重复读数没有信息量）
            lastLogNanos = now
            return
        }
        lastLogNanos = now
        lastLoggedDeltaM = deltaM
        Log.i(
            TAG_SPACE_FRAME,
            String.format(
                Locale.US,
                "SPACE-FRAME: 换算=%s 锚点=%s raw=%s content=%s Δ=(%.3f, %.3f, %.3f) |Δ|=%.1fcm",
                if (enabled) "开" else "关",
                if (anchor != null) "有" else "无",
                point.describe(),
                converted.describe(),
                delta.x,
                delta.y,
                delta.z,
                deltaM * 100f,
            ),
        )
    }

    /** 一行状态（`space frame status`）。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "空间换算=%s 锚点=%s 生效过=%s 上次|Δ|=%.1fcm",
            if (enabled) "开" else "关",
            if (anchor != null) "有" else "无",
            if (conversionWorked) "是" else "否",
            if (lastLoggedDeltaM.isNaN()) 0f else lastLoggedDeltaM * 100f,
        )

    private companion object {

        /** 日志标签（与项目其它模块同一串 `SpaceTraveler`，正文前缀区分）。 */
        const val TAG_SPACE_FRAME = "SpaceTraveler"

        /** 诊断日志间隔（纳秒）：1 s。 */
        const val LOG_INTERVAL_NANOS: Long = 1_000_000_000L

        /** Δ 变化小于这个量（米）视为"没变"，不重复打日志。1 mm。 */
        const val DELTA_CHANGE_EPSILON_M: Float = 0.001f

        /**
         * 可信长度下限（米）的平方：1 cm²。
         *
         * 用途只有一条：识别"平台返回全 0"这种无效换算结果。
         * 判定点不会出现在 Stage 原点 1 cm 内却对应一个远离原点的输入 —— 那是容器没合成好的形态。
         */
        const val MIN_PLAUSIBLE_LENGTH_SQUARED: Float = 0.0001f
    }
}

/** 向量分量是否都是有限数（NaN / Inf 的换算结果不能进判定）。 */
private fun Vec3.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

/** 四元数分量是否都是有限数。 */
private fun FlightQuat.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite() && w.isFinite()
