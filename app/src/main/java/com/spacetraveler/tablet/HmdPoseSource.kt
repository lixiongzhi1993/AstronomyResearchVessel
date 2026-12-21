package com.spacetraveler.tablet

import android.util.Log
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3

/**
 * 头部一次采样：位置 + 前向。
 *
 * @param positionM 头部位置（米，Stage 坐标：原点在打开 Stage 那一刻的脚下）
 * @param forward 头部前向（单位向量，Stage 坐标；不是水平化后的值）
 */
data class HeadPose(val positionM: Vec3, val forward: Vec3, val rotation: FlightQuat = FlightQuat.IDENTITY)

/**
 * 头部追踪的**适配层**（唯一 import `com.pico.spatial.tracking.*` 的地方）。
 *
 * ## 为什么要读头姿
 *
 * 「把平板刷新到玩家附近」必须知道玩家现在站在哪、朝哪看。`Stage` 的坐标原点
 * 固定在会话开始时的脚下，玩家的真实位置会随时间漂移，固定常量做不到"附近"。
 *
 * ## SDK 侧
 *
 * `HMDTrackingProvider`（`com.pico.spatial.tracking.hmd`，BOM 6.1.9）公开可用：
 * `start()` / `latestData` / `stop()`，数据是 `HMDTrackingData.hmdPose`
 * （`HMDPose.position: Vector3` + `HMDPose.rotation: Quat`）。
 *
 * ## 坐标约定（**必须实测确认**）
 *
 * 代码按"Stage 坐标"处理：位置单位米、`Y` 向上、`−Z` 是玩家正前方。
 * 这是本项目所有几何的公共约定（`ADR-0003`），也是 `Stage` 文档给出的说法；
 * 但**模拟器与真机是否真的这么给**属于必须实测的项 —— 首次读取时会打一行日志
 * `HMD: pos=... forward=...`，站立不动时位置应接近 `(0, 1.6, 0)`。
 *
 * ## 零值不是"没有数据"
 *
 * `latestData` 在启动后立刻为 `null`，等第一帧追踪数据到达才有值。
 * 调用方必须把 `null` 当作"还不知道"，退回默认前方，而不是把 `(0,0,0)` 当有效位置
 * （那会把平板放到脚下）。
 */
class HmdPoseSource {

    /** 平台的头显追踪提供者。只在 [start] 成功后才读它的数据。 */
    private val provider = HMDTrackingProvider()

    /** 是否已启动；`stop()` 之后置回 false，可重复启动。 */
    private var started = false

    /** 是否已经打过首次位姿日志（只打一次，避免逐帧刷屏）。 */
    private var loggedFirstPose = false

    /**
     * 上一次 [current] 是否用了兜底眼位（平台给的是零值占位）。
     *
     * 平台在 `start()` 之后的第一两次读取会返回 `position = (0,0,0)`（实测 2026-11-01），
     * 一秒左右才变成真实眼高。调用方据此判断"这次摆位是按兜底眼位算的"，
     * 好把"等真实头姿到了再摆一次"的请求挂起来（见 `PortholeEditorHost`）。
     */
    var lastReadUsedFallbackPosition: Boolean = false
        private set

    /**
     * 最近一次读到的**原始**头位（修正前，米，Stage 坐标）；一次都没读到过为 `null`。
     *
     * 只用于诊断（`hud status` / 日志）。为什么要留它：`lastReadUsedFallbackPosition`
     * 只告诉你"修正了没有"，不告诉你平台到底给了什么 —— 排查"HUD 高度不跟头显"时
     * 必须能同时看到原始值、修正值与兜底状态，否则只能猜。
     */
    var lastRawPositionM: Vec3? = null
        private set

    /** 从什么时候开始连续读到"平台零值"（纳秒）；0 = 当前不是零值状态。 */
    private var fallbackSinceNanos: Long = 0L

    /** 上一次重启会话的时间（纳秒）；0 = 还没重启过。冷却用。 */
    private var lastRestartNanos: Long = 0L

    /**
     * 启动追踪。
     *
     * @return 是否启动成功；失败时 [current] 恒为 `null`，调用方退回默认前方
     */
    fun start(): Boolean {
        if (started) return true
        return runCatching {
                Log.i(TAG_HMD, "HMD: supportState=${provider.supportState}")
                val result = provider.start()
                started = true
                Log.i(TAG_HMD, "HMD: start=$result state=${provider.state}")
                true
            }
            .onFailure { Log.w(TAG_HMD, "HMD: 启动失败 -> ${it.javaClass.name}: ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 读一次当前头姿。
     *
     * @return 头姿（位置已过 [usableHeadPose] 修正）；还没启动、平台没给数据（首帧之前）
     *   或读取异常时返回 `null`。是否走了兜底眼位看 [lastReadUsedFallbackPosition]
     */
    fun current(): HeadPose? {
        if (!started) return null
        val data = runCatching { provider.latestData }.getOrNull() ?: return null
        val pose = data.hmdPose
        val positionM = pose.position.toVec3()
        if (!positionM.lengthSquared().isFinite()) return null
        lastRawPositionM = positionM
        val rotation = FlightQuat(pose.rotation.x, pose.rotation.y, pose.rotation.z, pose.rotation.w)
        // 局部 −Z 是头显的正前方（与 Stage 约定一致）；四元数是"局部 → 世界"
        if (rotation.length() !in 0.9f..1.1f) return null
        val forward = rotation.rotate(LOCAL_FORWARD).normalized()
        if (forward.lengthSquared() < MIN_FORWARD_LENGTH_SQUARED) return null
        val usable = usableHeadPose(HeadPose(positionM = positionM, forward = forward, rotation = rotation.normalized()))
        lastReadUsedFallbackPosition = usable.positionM != positionM
        // 只在**这次没走兜底**时记账：兜底值（1.6 m）不是测出来的眼高，存它等于没修
        if (!lastReadUsedFallbackPosition) lastValidEyeHeightM = usable.positionM.y
        if (!loggedFirstPose) {
            loggedFirstPose = true
            if (usable.positionM != positionM) {
                Log.w(
                    TAG_HMD,
                    "HMD: pos=${positionM.describe()} 不可用（平台零值），" +
                        "修正为 ${usable.positionM.describe()} forward=${forward.describe()}",
                )
            } else {
                Log.i(
                    TAG_HMD,
                    "HMD: pos=${positionM.describe()} forward=${forward.describe()}（按 Stage 坐标解释）",
                )
            }
        }
        return usable
    }

    /** 停止追踪。**幂等**；不调用会一直占着追踪会话。 */
    fun stop() {
        if (!started) return
        started = false
        runCatching { provider.stop() }
            .onFailure { Log.w(TAG_HMD, "HMD: 停止失败 -> ${it.message}") }
    }

    /**
     * 追踪会话"活着但一直在给零值"时自我修复：停掉再起一次。
     *
     * ## 为什么需要（2026-12-08 真机日志）
     *
     * 同一进程里 Stage 重建之后，新起的 provider `start()` 报 `SUCCESS`，但第一次读到的
     * 就是 `(0,0,0)`（`full-0420.log` 04:23:01），**而且之后一直是零值**。
     * 后果不是"少一帧数据"：`usableHeadPose` 把它修正成 1.6 m 兜底，HUD 从此被钉在
     * 1.6 m、不再跟头显 —— 用户看到的就是「HUD 在很高的位置，像被钉在空中」。
     *
     * 先停再起能把会话重新握在手里（平台侧对同进程重复 `start()` 不保证幂等，
     * 而 `stop()` 会显式释放）。这一招只解决"会话被占住"，不解决"平台就是不给"，
     * 所以失败时仍然只有日志，不做任何位置伪造。
     *
     * @param nowNanos 当前时间（纳秒）；默认取 [System.nanoTime]
     * @return `true` = 本次真的重启了会话（调用方可以打一条日志）
     */
    fun healIfStuck(nowNanos: Long = System.nanoTime()): Boolean {
        if (!started) return false
        if (!lastReadUsedFallbackPosition) {
            fallbackSinceNanos = 0L
            return false
        }
        if (fallbackSinceNanos == 0L) {
            fallbackSinceNanos = nowNanos
            return false
        }
        if (nowNanos - fallbackSinceNanos < STALL_BEFORE_RESTART_NANOS) return false
        // 冷却：重启本身要几十毫秒，连续重启只会让会话一直起不来
        if (lastRestartNanos != 0L && nowNanos - lastRestartNanos < RESTART_COOLDOWN_NANOS) return false
        fallbackSinceNanos = 0L
        lastRestartNanos = nowNanos
        Log.w(
            TAG_HMD,
            "HMD: 连续 %.1f s 只拿到平台零值（原始=%s）→ 重启追踪会话"
                .format(
                    STALL_BEFORE_RESTART_NANOS / 1_000_000_000.0,
                    lastRawPositionM?.describe() ?: "未取样",
                ),
        )
        stop()
        start()
        return true
    }

    companion object {

        /** 连续读到零值多久才重启会话（纳秒）：2 s。 */
        private const val STALL_BEFORE_RESTART_NANOS: Long = 2_000_000_000L

        /** 两次重启之间的最短间隔（纳秒）：5 s（重启本身要几十毫秒，连着重启反而起不来）。 */
        private const val RESTART_COOLDOWN_NANOS: Long = 5_000_000_000L

        /**
         * **进程内**最后一次有效眼高（米，Stage 坐标的 Y）。
         *
         * 为什么要跨 Stage 保留：Stage 重建会新建一个 host，`eyePositionM` 的初值是 1.6 m
         * 兜底；如果新会话的头几秒又只拿到零值，HUD 就被钉在 1.6 m —— 而玩家实际眼高
         * 可能是 0.97 m（2026-12-08 真机日志），于是「HUD 忽地升到高处」。
         * 用上一轮实测眼高当初值，最坏情况只是"停在原地"，不会"跳到站姿眼高"。
         */
        @Volatile
        var lastValidEyeHeightM: Float = DEFAULT_EYE_HEIGHT_M
            private set

        /**
         * 没有（或没有可信）头姿时的兜底"头部"：站立眼高 1.6 m、Stage 原点、看向正前方 −Z。
         *
         * 与 `universe/GalacticAim.playerEyePositionM()` 同一个量级；
         * 那里只用来算视线方向，这里用来摆实体，所以也只需要"像个成年人"。
         */
        val DEFAULT_HEAD_POSE =
            HeadPose(positionM = Vec3(0f, DEFAULT_EYE_HEIGHT_M, 0f), forward = Vec3.FORWARD)
    }
}

/** 头显局部的正前方（Stage 约定下 `−Z`；SDK 的 `Vector3.FORWARD` 是 `+Z`，别混）。 */
private val LOCAL_FORWARD = Vec3(0f, 0f, -1f)

/** 前向向量的最小模长平方：低于它就当作没有姿态（退化四元数会给零向量）。 */
private const val MIN_FORWARD_LENGTH_SQUARED = 1e-6f

private const val TAG_HMD = "SpaceTraveler"
