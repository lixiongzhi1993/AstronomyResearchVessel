package com.spacetraveler.platform

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.ActivityCompat
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.spacetraveler.browser.adapter.BrowserEngineHost
import com.spacetraveler.browser.adapter.MediaPermission
import com.spacetraveler.musicbox.adapter.MusicAudioAccess
import java.lang.ref.WeakReference

/**
 * 应用的宿主 Activity。
 *
 * 串行申请运行时权限，保留媒体和音乐模块的结果回调。追踪提供者仍轮询实际授权状态。
 *
 * ## 为什么**没有** `onActivityResult`
 *
 * 原先音乐盒的「添加音乐」走系统选文件界面（`ACTION_OPEN_DOCUMENT`），结果靠
 * `onActivityResult` 转回。2026-12-08 实测（BUG-0319）：从 Stage 拉起任何外部 Activity
 * 都会让平台桩 Activity 停止、窗口面被销毁、用户被送回桌面 —— 整个空间场景随之消失。
 * 所以音乐盒改成应用内列表，这个回调连同 `MusicBoxTrackPicker` 一起删除了。
 */
class LaunchActivity : SpatialLaunchActivity() {
    internal companion object {
        // 空间面板的 LocalContext 可能是 SDK 桩 Activity，权限结果只在应用宿主分发。
        @Volatile private var foreground: WeakReference<LaunchActivity>? = null
        fun panelHost(): LaunchActivity? = foreground?.get()
    }

    internal var gameMenuObserver: ((Long) -> Unit)? = null

    /** 仅观察实际下发的 Android 菜单事件，保留系统和普通单击默认处理。 */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.isControllerMenuDown()) gameMenuObserver?.invoke(event.downTime)
        return super.dispatchKeyEvent(event)
    }

    private val queue = PermissionQueue()
    private val main = Handler(Looper.getMainLooper())
    private var resumedForPermissions = false
    private val drain = Runnable { dispatchNext() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 空间宿主先初始化，随后在首个 onResume 前注册 GeckoView 136 生命周期监听。
        // 等到舱内预热再创建，补发的 onResume 可能早于 Gecko 线程的 Handler。
        if (!isFinishing && !isDestroyed) BrowserEngineHost.ensureStarted(this)
    }

    override fun onResume() {
        super.onResume()
        resumedForPermissions = true
        foreground = WeakReference(this)
        scheduleNext()
    }

    override fun onPause() {
        resumedForPermissions = false
        if (foreground?.get() === this) foreground = null
        main.removeCallbacks(drain)
        super.onPause()
    }

    internal fun enqueuePermission(permission: String, code: Int, automatic: Boolean) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            queue.enqueue(PermissionQueue.Request(permission, code), automatic)
            scheduleNext()
        }
    }

    private fun scheduleNext(delayMs: Long = 0L) {
        if (!resumedForPermissions || main.hasCallbacks(drain)) return
        main.postDelayed(drain, delayMs)
    }

    private fun dispatchNext() {
        if (!resumedForPermissions || isFinishing || isDestroyed) return
        val request = queue.take() ?: return
        val permission = request.permission
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            finishPermission(request.code, intArrayOf(PackageManager.PERMISSION_GRANTED))
            return
        }
        Log.i("SpaceTraveler", "PERMISSION: request $permission attempt=${request.retries + 1}")
        try {
            ActivityCompat.requestPermissions(this, arrayOf(permission), request.code)
        } catch (error: RuntimeException) {
            Log.w("SpaceTraveler", "PERMISSION: request failed $permission", error)
            finishPermission(request.code, intArrayOf())
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        finishPermission(requestCode, grantResults)
    }

    private fun finishPermission(requestCode: Int, grantResults: IntArray) {
        val request = queue.active?.takeIf { it.code == requestCode }
        val retry = queue.finish(requestCode, cancelled = grantResults.isEmpty())
        val result = when (grantResults.firstOrNull()) {
            null -> "cancelled"
            PackageManager.PERMISSION_GRANTED -> "granted"
            else -> "denied"
        }
        Log.i("SpaceTraveler", "PERMISSION: result ${request?.permission ?: requestCode} $result retry=$retry")
        // 离开权限回调栈后再提交下一组，暂停期间等到 onResume。
        scheduleNext(if (retry) 750L else 0L)
        if (retry) return
        deliverMediaPermission(requestCode, grantResults)
    }
}

internal fun deliverMediaPermission(requestCode: Int, grantResults: IntArray) {
    MediaPermission.onPermissionResult(requestCode, grantResults)
    MusicAudioAccess.onPermissionResult(requestCode, grantResults)
}

/** 点击触发的媒体选择允许用户主动重试，自动请求在同一个宿主内只排队一次。 */
internal fun Activity.queuePermission(permission: String, code: Int, automatic: Boolean = true): Boolean {
    val host = this as? LaunchActivity ?: if (!automatic) LaunchActivity.panelHost() else null
    // 沉浸播放结束后，系统可能只重建空间面板。主动点选时由仍在前台的面板接收结果。
    if (host == null && !automatic) return PanelMediaRequest.start(this, permission, code)
    if (host == null || host.isFinishing || host.isDestroyed || isFinishing || isDestroyed) {
        Log.w("SpaceTraveler", "PERMISSION: inactive host ${javaClass.name} for $permission")
        return false
    }
    host.enqueuePermission(permission, code, automatic)
    return true
}
