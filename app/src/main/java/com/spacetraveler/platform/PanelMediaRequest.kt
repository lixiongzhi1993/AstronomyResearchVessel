package com.spacetraveler.platform

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.spacetraveler.browser.adapter.MediaPermission
import com.spacetraveler.musicbox.adapter.MusicAudioAccess
import java.lang.ref.WeakReference

/** 没有启动宿主时，在用户实际点击的面板申请一次媒体权限。取消、拒绝均不自动重试。 */
internal class PanelMediaRequest private constructor(
    private val panel: ComponentActivity,
    private val code: Int,
) : LifecycleEventObserver {
    private var launcher: ActivityResultLauncher<String>? = null

    private fun launch(permission: String): Boolean {
        active = WeakReference(this)
        panel.lifecycle.addObserver(this)
        return try {
            val key = "spacetraveler.panel.media.$code"
            val request = panel.activityResultRegistry.register(key, ActivityResultContracts.RequestPermission()) { granted ->
                finish()
                Log.i(TAG, "PERMISSION: panel result $permission granted=$granted")
                val result = if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
                deliverMediaPermission(code, intArrayOf(result))
            }
            // 组件重建可能在注册时直接交回此前的结果。
            if (active?.get() !== this) {
                request.unregister()
            } else {
                launcher = request
                Log.i(TAG, "PERMISSION: panel request $permission")
                request.launch(permission)
            }
            true
        } catch (failure: RuntimeException) {
            finish()
            Log.w(TAG, "PERMISSION: panel request failed $permission", failure)
            false
        }
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_DESTROY) finish()
    }

    private fun finish() {
        if (active?.get() === this) active = null
        panel.lifecycle.removeObserver(this)
        launcher?.unregister()
        launcher = null
    }

    companion object {
        private const val TAG = "SpaceTraveler"
        private var active: WeakReference<PanelMediaRequest>? = null

        fun start(activity: Activity, permission: String, code: Int): Boolean {
            if (Looper.myLooper() !== Looper.getMainLooper() || activity !is ComponentActivity) return false
            if (activity.isFinishing || activity.isDestroyed ||
                !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) return false
            val expected = when (code) {
                MediaPermission.REQUEST_CODE -> MediaPermission.requiredPermission()
                MusicAudioAccess.REQUEST_CODE -> MusicAudioAccess.requiredPermission()
                else -> return false
            }
            if (permission != expected) return false
            active?.get()?.let { return it.panel === activity && it.code == code }
            return PanelMediaRequest(activity, code).launch(permission)
        }
    }
}
