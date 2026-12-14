package com.spacetraveler.companion.adapter

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.spacetraveler.platform.findActivity

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_PERMISSION = "SpaceTraveler"

/**
 * 麦克风权限的**唯一入口**（两条 STT 通道共用：`PpsSpeechInput` 与 `SystemSpeechInput`）。
 *
 * ## 为什么收成一个对象
 *
 * 2026-12-14 之前这段逻辑只写在 `SystemSpeechInput` 里；接 PICO PPS STT 时若各抄一份，
 * "申请一次就不重复弹窗"、"授权弹窗的结果不回本类只能轮询"这两条口径就会在两边漂移
 * （`modular-decoupling.mdc`：同一份可变状态只能有一个写者）。
 *
 * ## 口径（与房间扫描的 SPATIAL_DATA 权限同一套做法）
 *
 * 1. **先查**：[granted] 为 `false` 才申请；[REQUEST_CODE] 是唯一请求码。
 * 2. **只申请一次**：谁先调谁负责发弹窗，调用方自己记住"问过了"（两条通道各问一次）。
 * 3. **授权结果不回传**：`Activity.onRequestPermissionsResult` 不接这条链路，
 *    所以用 [await] 轮询权限位，拿到就回调；超时只记一行日志，不重开弹窗。
 * 4. 没有 Activity（例如纯后台服务）时只记日志：可用 `adb shell pm grant` 授权。
 */
internal object MicrophoneAccess {

    /**
     * 运行时权限请求码。
     *
     * 取 `0x5354`（ASCII "ST"）：与项目其它权限码（房间扫描 / 手 / 眼）都不重复，
     * 这样 `onRequestPermissionsResult` 里一眼能认出是哪条链路。
     */
    const val REQUEST_CODE: Int = 0x5354

    /** 轮询间隔（毫秒）：玩家在头显里点「允许」后 1 s 内开麦就够快，250 ms 留足余量。 */
    const val POLL_MS: Long = 250L

    /**
     * 等授权的上限（毫秒）。
     *
     * 取 12 s：玩家要在头显里看清弹窗再抬手点「允许」，比手机慢；
     * 超时就不再弹（调用方已记"问过了"），只留读数等下一次 `bird mic on`。
     */
    const val WAIT_MS: Long = 12_000L

    /** 是否已授予 `RECORD_AUDIO`。 */
    fun granted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * 申请一次录音权限。
     *
     * @return `true` = 真的发起了系统弹窗；`false` = 没有 Activity，弹不出来（等 `pm grant`）
     */
    fun request(context: Context): Boolean {
        val activity = context.findActivity()
        if (activity == null) {
            Log.w(TAG_PERMISSION, "BIRD-STT: 没有 Activity，无法申请 RECORD_AUDIO（可 pm grant）")
            return false
        }
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.RECORD_AUDIO),
            REQUEST_CODE,
        )
        Log.i(TAG_PERMISSION, "BIRD-STT: 已请求 RECORD_AUDIO，等待授权")
        return true
    }

    /**
     * 轮询等待授权，拿到就调 [onGranted]（在主线程）。
     *
     * 调用方必须保证 `onGranted` 幂等：轮询只会在"还没授权"时继续，
     * 一旦授权立刻回调并停止轮询，但调用方自己的状态仍要能承受重复进入。
     *
     * @param handler 调用方的主线程 Handler（与它自己的生命周期绑定，[Handler.removeCallbacksAndMessages] 能一次收掉）
     * @param elapsedMs 已等待毫秒数（递归用，外部不用传）
     * @param onGranted 授权到位后的动作
     */
    fun await(
        context: Context,
        handler: Handler,
        elapsedMs: Long = 0L,
        onGranted: () -> Unit,
    ) {
        if (granted(context)) {
            Log.i(TAG_PERMISSION, "BIRD-STT: RECORD_AUDIO 已授权")
            onGranted()
            return
        }
        if (elapsedMs >= WAIT_MS) {
            Log.w(TAG_PERMISSION, "BIRD-STT: 等 RECORD_AUDIO 超时（$WAIT_MS ms 未授权）")
            return
        }
        handler.postDelayed(
            { await(context, handler, elapsedMs + POLL_MS, onGranted) },
            POLL_MS,
        )
    }
}
