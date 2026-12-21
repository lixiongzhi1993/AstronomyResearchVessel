package com.spacetraveler.browser.adapter

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.spacetraveler.platform.queuePermission

/**
 * 读本机视频所需的运行时权限（`MediaStore.Video` 在 Android 13+ 不是"免权限"）。
 *
 * ## 为什么需要这一层
 *
 * `MediaStore` 只对**自己写入**的媒体免权限。要列出相机 / 下载 / adb push 进来的视频，
 * Android 13（API 33）起必须持有 `READ_MEDIA_VIDEO`，更早的系统是 `READ_EXTERNAL_STORAGE`。
 * 没有这条权限时 `ContentResolver.query` 不会抛异常，而是**安静地返回 0 行** ——
 * 早先「流媒体播放」页因此永远显示"本机没有找到视频"，看起来像扫描逻辑写错了。
 *
 * ## 结果怎么回来
 *
 * 平台提供的 `SpatialLaunchActivity` 没有 `ActivityResultLauncher`，所以走最原始的
 * `Activity.requestPermissions` + `onRequestPermissionsResult`；结果由
 * `LaunchActivity` 转给 [onPermissionResult]，页面用 [onResult] 收（**唯一订阅者**是
 * 「流媒体播放」页，离开页面时置 `null`）。
 *
 * @see LocalVideoLibrary.list
 */
object MediaPermission {

    /** 请求码：只用于把结果路由回本对象，不与其它权限请求混用。 */
    const val REQUEST_CODE = 0x4D56

    /** 页面挂上来的结果回调；`null` = 当前没有页面在等权限结果。 */
    @Volatile
    private var resultHandler: ((Boolean) -> Unit)? = null

    /**
     * 本机视频的读权限名。
     *
     * API 33 起是 `READ_MEDIA_VIDEO`；32 及以下只有粗粒度的 `READ_EXTERNAL_STORAGE`。
     */
    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    /** 当前是否已持有读视频权限（被用户在设置里撤销也会变回 `false`）。 */
    fun isGranted(context: Context): Boolean =
        context.checkSelfPermission(requiredPermission()) == PackageManager.PERMISSION_GRANTED

    /** 页面订阅权限结果；传 `null` 取消订阅。 */
    fun setResultHandler(handler: ((Boolean) -> Unit)?) {
        resultHandler = handler
    }

    /**
     * 发起一次权限请求。
     *
     * @param context 任意上下文（内部沿 `ContextWrapper` 往上找 `Activity`）
     * @return `true` = 请求已发出；`false` = 找不到 Activity，页面应显示"需要手动授权"的提示
     */
    fun request(context: Context): Boolean {
        val activity = findActivity(context) ?: return false
        if (isGranted(activity)) return false
        return runCatching {
                activity.queuePermission(requiredPermission(), REQUEST_CODE, automatic = false)
            }
            .onFailure { Log.w(TAG, "BROWSER: 请求视频读权限失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    /** 由 `LaunchActivity` 转发；只处理本对象发出的请求码。 */
    fun onPermissionResult(
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (requestCode != REQUEST_CODE) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        val handler = resultHandler
        Log.i(TAG, "BROWSER: 视频读权限结果 granted=$granted handler=${handler != null}")
        handler?.invoke(granted)
    }

    /** 沿 `ContextWrapper` 链找到承载 Compose 的 Activity；找不到返回 `null`。 */
    fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    private const val TAG = "SpaceTraveler"
}
