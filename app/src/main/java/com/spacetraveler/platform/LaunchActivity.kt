package com.spacetraveler.platform

import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.spacetraveler.browser.adapter.MediaPermission

/**
 * 应用的宿主 Activity。
 *
 * 目前只做一件事：把运行时权限结果转给 [MediaPermission]（「流媒体播放」页读本机视频用）。
 * 平台基类没有 `ActivityResultLauncher`，所以只能覆写最原始的
 * `onRequestPermissionsResult`；不认识的请求码在 [MediaPermission] 里会被忽略。
 */
class LaunchActivity : SpatialLaunchActivity() {

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        MediaPermission.onPermissionResult(requestCode, grantResults)
    }
}
