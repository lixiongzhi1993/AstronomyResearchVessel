package com.spacetraveler.tablet

import android.util.Log
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3

/**
 * 头部一次采样：位置 + 前向。
 *
 * @param positionM 头部位置（米，Stage 坐标：原点在打开 Stage 那一刻的脚下）
 * @param forward 头部前向（单位向量，Stage 坐标；不是水平化后的值）
 */
data class HeadPose(val positionM: Vec3, val forward: Vec3)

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
        val rotation = FlightQuat(pose.rotation.x, pose.rotation.y, pose.rotation.z, pose.rotation.w)
        // 局部 −Z 是头显的正前方（与 Stage 约定一致）；四元数是"局部 → 世界"
        val forward = rotation.rotate(LOCAL_FORWARD).normalized()
        if (forward.lengthSquared() < MIN_FORWARD_LENGTH_SQUARED) return null
        val usable = usableHeadPose(HeadPose(positionM = positionM, forward = forward))
        lastReadUsedFallbackPosition = usable.positionM != positionM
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

    companion object {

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
