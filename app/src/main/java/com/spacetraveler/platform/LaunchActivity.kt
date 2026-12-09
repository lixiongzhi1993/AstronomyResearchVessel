package com.spacetraveler.platform

import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.spacetraveler.browser.adapter.MediaPermission
import com.spacetraveler.musicbox.adapter.MusicAudioAccess

/**
 * 应用的宿主 Activity。
 *
 * 只做一件事：把运行时权限的结果按请求码转给对应模块 ——
 * [MediaPermission]（「流媒体播放」页读本机视频）与 [MusicAudioAccess]（音乐盒读本机音乐）。
 * 平台基类没有 `ActivityResultLauncher`，所以只能覆写最原始的回调；
 * 不认识的请求码在两个接收方里都会被忽略。
 *
 * ## 为什么**没有** `onActivityResult`
 *
 * 原先音乐盒的「添加音乐」走系统选文件界面（`ACTION_OPEN_DOCUMENT`），结果靠
 * `onActivityResult` 转回。2026-12-08 实测（BUG-0319）：从 Stage 拉起任何外部 Activity
 * 都会让平台桩 Activity 停止、窗口面被销毁、用户被送回桌面 —— 整个空间场景随之消失。
 * 所以音乐盒改成应用内列表，这个回调连同 `MusicBoxTrackPicker` 一起删除了。
 */
class LaunchActivity : SpatialLaunchActivity() {

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        MediaPermission.onPermissionResult(requestCode, grantResults)
        MusicAudioAccess.onPermissionResult(requestCode, grantResults)
    }
}
