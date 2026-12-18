package com.spacetraveler.musicbox.adapter

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.spacetraveler.platform.queuePermission

/**
 * 读本机音乐所需的运行时权限（`MediaStore.Audio`）。
 *
 * ## 为什么音乐盒不能用系统「选文件」界面
 *
 * 2026-12-08 实测（BUG-0319）：平板的「添加音乐」走 `ACTION_OPEN_DOCUMENT` 拉起
 * `DocumentsUI`，会让 Stage 自己的平台桩 Activity（`SpatialStubActivity`）**onPause → onStop**，
 * 平台随即销毁它的窗口面（`destroySurface … activityStopped`）并把用户送回桌面
 * （`ContainerManager: … reason reuseOrNewTask returnToHome`）。
 * 也就是说：**从 Stage 里拉任何外部 Activity，都会把整个空间场景打没**，玩家看到的就是"闪退"。
 *
 * 所以「添加音乐」改成**应用内列表**：自己在平板里列出本机音频，点一首直接加入草稿。
 * 这条与「流媒体播放」页读本机视频同一条路（`MediaStore` + 运行时权限），不需要任何外部界面。
 *
 * ## 结果怎么回来
 *
 * 与 `MediaPermission` 同一个原因：平台基类没有 `ActivityResultLauncher`，只能走
 * `Activity.requestPermissions` + `onRequestPermissionsResult`；结果由 `LaunchActivity`
 * 转给 [onPermissionResult]，页面用 [setResultHandler] 收。
 *
 * ## 缺权限时 `query` 不报错
 *
 * `MediaStore` 只对**本应用自己写入**的媒体免权限；列下载 / adb push 进来的音频，
 * Android 13（API 33）起要 `READ_MEDIA_AUDIO`，更早是 `READ_EXTERNAL_STORAGE`。
 * 没有权限时查询**安静地返回 0 行**，所以调用方必须先判权限，否则会稳定误报"本机没有音乐"。
 */
object MusicAudioAccess {

    /** 请求码：只用于把结果路由回本对象（与 `MediaPermission` 的 0x4D56 不撞）。 */
    const val REQUEST_CODE = 0x4D41

    /** 页面挂上来的结果回调；`null` = 当前没有页面在等权限结果。 */
    @Volatile
    private var resultHandler: ((Boolean) -> Unit)? = null

    /**
     * 本机音乐的读权限名。
     *
     * API 33 起是 `READ_MEDIA_AUDIO`；32 及以下只有粗粒度的 `READ_EXTERNAL_STORAGE`。
     */
    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    /** 当前是否已持有读音乐权限（被用户在系统设置里撤销也会变回 `false`）。 */
    fun isGranted(context: Context): Boolean =
        context.checkSelfPermission(requiredPermission()) == PackageManager.PERMISSION_GRANTED

    /** 页面订阅权限结果；传 `null` 取消订阅。 */
    fun setResultHandler(handler: ((Boolean) -> Unit)?) {
        resultHandler = handler
    }

    /**
     * 发起一次权限请求。
     *
     * @param context 任意上下文（内部沿 `ContextWrapper` 找出承载 Compose 的 Activity）
     * @return `true` = 请求已发出；`false` = 已授权 / 找不到 Activity（调用方据此换提示文案）
     */
    fun request(context: Context): Boolean {
        val activity = findActivity(context) ?: run {
            Log.w(TAG, "MUSICBOX: 请求读音乐权限失败 -> 上下文里没有 Activity（${context.javaClass.name}）")
            return false
        }
        if (isGranted(activity)) return false
        return runCatching {
                activity.queuePermission(requiredPermission(), REQUEST_CODE, automatic = false)
            }
            .onFailure { Log.w(TAG, "MUSICBOX: 请求读音乐权限失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    /** 由 `LaunchActivity` 转发；只处理本对象发出的请求码。 */
    fun onPermissionResult(requestCode: Int, grantResults: IntArray) {
        if (requestCode != REQUEST_CODE) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        Log.i(TAG, "MUSICBOX: 读音乐权限结果 granted=$granted")
        resultHandler?.invoke(granted)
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
