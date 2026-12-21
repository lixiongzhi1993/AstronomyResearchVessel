package com.spacetraveler.gaze.adapter

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.eye.EyeTrackingProvider
import com.spacetraveler.gaze.EyeGazeRay
import com.spacetraveler.gaze.expiredEyeSample
import com.spacetraveler.gaze.eyeGazeDirection
import com.spacetraveler.gaze.eyeRayUsable
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.findActivity
import com.spacetraveler.platform.queuePermission
import com.spacetraveler.platform.toVec3

/**
 * **眼球注视射线**的适配层（`gaze` 包里唯一 import `com.pico.spatial.tracking.eye.*` 的地方）。
 *
 * ## 为什么需要它（与头朝向射线的区别）
 *
 * 平台**不向应用开放"注视点 hover"细节**（KB `06-interaction-and-gestures.md` §4.4），
 * 所以"看着哪块面"只能自己算。在此之前项目用**头朝向**当代替（`HmdPoseSource.forward`）：
 * 只动眼、不转头时高亮不跟，玩家读起来就是"没有眼动追踪"（2026-12-07 真机反馈）。
 *
 * `EyeTrackingProvider` 给的是**眼球的 6DoF 位姿**（`EyeTrackingData.eyePose`：
 * `position` 米 + `rotation` 四元数，全局坐标），拿它当射线就是真注视射线。
 *
 * ## 权限（缺了永远拿不到数据）
 *
 * `com.picovr.permission.EYE_TRACKING` 是**运行时权限**：清单里声明只是第一步，
 * 必须在 Activity 上 `requestPermissions`。没授权时 `latestData` 恒为 `null`，
 * 本类就退化成"没有输入"（调用方退回头朝向），**不抛异常、不阻塞帧**。
 *
 * ⚠️ 警告（眼手交互可用性属于本项目第一优先级，BUG-0411 同类根因，禁止删除 / 回退）：
 * 构造传入的 [Context] 必须保留 Activity 包装链（禁止传 `applicationContext`），否则
 * `findActivity()` 拿不到 Activity，`EYE_TRACKING` 不会弹出申请，眼手协同退化为头朝向。
 *
 * ## 坐标约定
 *
 * 与 `ControllerRaySource` 同一约定：`position` 按 Stage 坐标（米）解释，
 * `rotation` 是"局部 → 世界"，局部 **−Z** 是注视方向（SDK 的 `Vector3.FORWARD` 是 `+Z`，别混）。
 * 返回值是 **Stage** 坐标；判定前必须过 `StageToContentFrame`（`coordinate-space.mdc`）。
 *
 * ## 线程
 *
 * `latestData` 由平台回填；[currentGaze] 在帧循环主线程调用，只读一次快照。
 * 所有状态都是 `@Volatile` 或只写一次的 `Boolean`，不持锁。
 */
class EyeTrackingSource(private val context: Context) {

    /** 平台的眼动追踪提供者。只在 [start] 成功后读数据。 */
    private val provider = EyeTrackingProvider()

    /** 是否已启动；[stop] 之后置回 false，可重复启动。 */
    private var started = false
    private var pending = false
    private var pendingSinceMs = 0L
    private var lastUsableAtMs = 0L
    private var restartedAfterSilence = false

    /** 是否已经申请过权限（用户拒绝后不反复弹窗）。 */
    private var permissionRequested = false

    /** 下一次允许尝试 `start()` 的时刻（毫秒）：授权弹窗刚点完要尽快生效，又不许逐帧打日志。 */
    private var nextStartAttemptAtMs = 0L

    /** 是否已经打过"首次拿到眼球位姿"的日志（只打一次，避免逐帧刷屏）。 */
    private var loggedFirstRay = false

    /** 是否已经打过"位姿不可用"的日志（只在第一次拒绝时打，避免逐帧刷屏）。 */
    private var loggedRejectedPose = false

    /** 上一次打读数的时间（纳秒）；按 0.2 s 节流，不用帧数（帧率会变）。 */
    private var lastReadoutAtNs = 0L

    /** 累计读到的样本数（含不可用）；`hud status` 判"到底有没有数据"。 */
    private var totalSamples = 0L

    /** 累计可用样本数。 */
    private var usableSamples = 0L

    /** 累计被拒（零值 / 退化位姿）的样本数。 */
    private var rejectedSamples = 0L

    /** 平台时间戳的上一个值（毫秒）；用于算样本间隔。 */
    private var lastSampleTimestampMs = 0L

    /** 最近一次样本间隔（毫秒）；0 = 还没有两个样本可比。 */
    private var lastSampleGapMs = 0L

    /**
     * 启动眼动追踪（幂等）；没有权限时顺手申请一次。
     *
     * 调用方每帧调用也没关系：内部按 [START_RETRY_INTERVAL_MS] 限频，
     * 限频窗口内复用状态，窗口到期后复核权限及提供者状态。
     *
     * @return `true` = 提供者已启动（**不代表有数据**：首帧 `latestData` 仍可能是 `null`）
     */
    fun start(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now < nextStartAttemptAtMs) return started
        nextStartAttemptAtMs = now + START_RETRY_INTERVAL_MS
        if (!permissionGranted()) {
            if (started || pending) stop()
            requestPermissionOnce()
            return false
        }
        return runCatching {
                if (pending || started) {
                    val state = provider.state
                    if (state == DataProvider.State.STARTED) {
                        if (pending) Log.i(TAG_EYE_RAY, "EYE-RAY: pending -> STARTED")
                        started = true
                        pending = false
                        if (restartedAfterSilence || now - lastUsableAtMs < SILENCE_TIMEOUT_MS) return true
                        // 同一段无数据只重启一次，避免未校准时反复重建。
                        restartedAfterSilence = true
                    } else if (state == DataProvider.State.PENDING &&
                        (now - pendingSinceMs < SILENCE_TIMEOUT_MS ||
                            provider.supportState != DataProvider.SupportState.SUPPORTED || restartedAfterSilence)
                    ) {
                        started = false
                        pending = true
                        return false
                    } else if (state == DataProvider.State.PENDING) {
                        restartedAfterSilence = true
                    }
                    Log.w(TAG_EYE_RAY, "EYE-RAY: 重新检查追踪 state=$state")
                    stop()
                }
                val result = provider.start()
                started = result == DataProvider.StartResult.SUCCESS
                pending = !started
                pendingSinceMs = now
                lastUsableAtMs = now
                Log.i(TAG_EYE_RAY, "EYE-RAY: start=$result state=${provider.state} support=${provider.supportState}")
                started
            }
            .onFailure { Log.w(TAG_EYE_RAY, "EYE-RAY: 启动失败 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 读一次注视射线（**带平台时间戳**，供稳定器算样本率 / 样本龄）。
     *
     * @return 射线（起点 = 眼球位置、方向 = 注视方向、时间戳 = 平台 UTC 毫秒）；
     *   未启动 / 没授权 / 平台还没给数据 / 位姿不可用时为 `null`
     *   （调用方据此退回头朝向，**不要**用零向量当方向）
     */
    fun currentGaze(): EyeGazeRay? {
        if (!started) return null
        val data = runCatching { provider.latestData }.getOrNull() ?: return null
        val timestampMs = data.timestamp
        if (expiredEyeSample(timestampMs, System.currentTimeMillis())) return null
        val pose = data.eyePose
        val originM = pose.position.toVec3()
        val direction =
            eyeGazeDirection(
                FlightQuat(pose.rotation.x, pose.rotation.y, pose.rotation.z, pose.rotation.w),
            )
        val usable = eyeRayUsable(originM, direction)
        if (usable) {
            lastUsableAtMs = SystemClock.elapsedRealtime()
            restartedAfterSilence = false
        }
        val fresh = timestampMs <= 0L || timestampMs != lastSampleTimestampMs
        if (fresh) totalSamples += 1
        if (timestampMs > 0L) {
            if (lastSampleTimestampMs > 0L && timestampMs > lastSampleTimestampMs) {
                lastSampleGapMs = timestampMs - lastSampleTimestampMs
            }
            lastSampleTimestampMs = timestampMs
        }
        if (fresh) {
            if (usable) usableSamples += 1 else rejectedSamples += 1
        }
        // 每 0.2 s 一行读数：真机 BUG-0307 只能从"起点是不是 (0,0,0)"这类读数分辨
        // "平台还没给数据"与"平台给的是错的"，逐帧打又会把 logcat 冲爆。
        val nowNs = System.nanoTime()
        if (nowNs - lastReadoutAtNs >= EYE_RAY_READOUT_INTERVAL_NS) {
            lastReadoutAtNs = nowNs
            Log.i(
                TAG_EYE_RAY,
                "EYE-RAY: 读数 起点=${originM.describe()} 方向=${direction.describe()} 可用=$usable" +
                    " 间隔=${lastSampleGapMs}ms 可用样本=$usableSamples/$totalSamples",
            )
        }
        if (!usable) {
            // 占位零值（首帧 / 未校准）绝不能当真射线：那会让高亮在原点与真实注视之间跳。
            if (!loggedRejectedPose) {
                loggedRejectedPose = true
                Log.w(
                    TAG_EYE_RAY,
                    "EYE-RAY: 位姿不可用（起点=${originM.describe()} 方向=${direction.describe()}）" +
                        "→ 本帧不提供射线，调用方退回头朝向",
                )
            }
            return null
        }
        if (!loggedFirstRay) {
            loggedFirstRay = true
            Log.i(TAG_EYE_RAY, "EYE-RAY: 眼球 起点=${originM.describe()} 方向=${direction.describe()}（按 Stage 坐标解释）")
        }
        return EyeGazeRay(originM = originM, direction = direction, timestampMs = timestampMs)
    }

    /**
     * 眼追自己的**状态自检**（H9）。
     *
     * 一行里同时回答四件事：启动了吗 / 有权限吗 / 有没有最新数据 / 数据率与可用比例。
     * 缺了它，"高亮跟着头走"会被误读成"眼追算法不准"（E8）。
     *
     * @param nowMs 宿主时钟（毫秒），用于算"距上一样本多久"
     */
    fun statusLine(nowMs: Long): String {
        val permission = if (permissionGranted()) "有" else "无"
        val dataAgeMs =
            if (lastSampleTimestampMs > 0L) (nowMs - lastSampleTimestampMs).coerceAtLeast(0L) else -1L
        val ageText = if (dataAgeMs >= 0L) "${dataAgeMs}ms" else "无"
        return buildString {
            append(if (started) "已启动" else if (pending) "等待启动" else "未启动")
            append(" 权限=")
            append(permission)
            append(" 最新数据龄=")
            append(ageText)
            append(" 样本间隔=")
            append(if (lastSampleGapMs > 0L) "${lastSampleGapMs}ms" else "—")
            append(" 可用=")
            append(usableSamples)
            append("/")
            append(totalSamples)
            append(" 拒用=")
            append(rejectedSamples)
        }
    }

    /** 停止眼动追踪（幂等）；不调用会一直占着追踪会话。 */
    fun stop() {
        if (!started && !pending) return
        started = false
        pending = false
        lastSampleTimestampMs = 0L
        lastSampleGapMs = 0L
        runCatching { provider.stop() }
            .onFailure { Log.w(TAG_EYE_RAY, "EYE-RAY: 停止失败 -> ${it.message}") }
    }

    /** 当前进程是否已拿到眼动追踪权限。 */
    private fun permissionGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, EYE_TRACKING_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED

    /** 运行时申请 `EYE_TRACKING`；没有 Activity 时等下次重试。 */
    private fun requestPermissionOnce() {
        if (permissionRequested) return
        // ⚠️ 警告（手眼交互第一优先级，禁止删掉下面的 Activity 判空 / 禁止把置位提前到判空前）：
        // 与 BUG-0411 同类根因——判空失败会静默跳过 `EYE_TRACKING` 申请，HUD 只剩头朝向。
        val activity = context.findActivity()
        if (activity == null) {
            Log.w(TAG_EYE_RAY, "EYE-RAY: 没有 Activity，无法申请 $EYE_TRACKING_PERMISSION（退回头朝向）")
            return
        }
        if (!activity.queuePermission(EYE_TRACKING_PERMISSION, EYE_TRACKING_REQUEST_CODE)) return
        permissionRequested = true
        Log.i(TAG_EYE_RAY, "EYE-RAY: 已排队 $EYE_TRACKING_PERMISSION，等待授权")
    }
}

/** 每隔多久打一行眼追读数（纳秒）。0.2 s：足够看清抖动，又不至于把 logcat 冲爆。 */
private const val EYE_RAY_READOUT_INTERVAL_NS = 200_000_000L

/** 眼动追踪权限（官方《眼动追踪》原文；只写在清单里不够，必须运行时申请）。 */
private const val EYE_TRACKING_PERMISSION = "com.picovr.permission.EYE_TRACKING"

/** 权限请求码（任意非 0 且本应用内唯一即可）。 */
private const val EYE_TRACKING_REQUEST_CODE = 0x4559

/** 启动 / 授权后重试间隔（毫秒）：用户点完系统弹窗后最多这么久就能用上，又不至于逐帧戳平台。 */
private const val START_RETRY_INTERVAL_MS = 1000L

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_EYE_RAY = "SpaceTraveler"

private const val SILENCE_TIMEOUT_MS = 5_000L
