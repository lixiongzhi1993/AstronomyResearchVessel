package com.spacetraveler.media.adapter

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.pico.spatial.ui.foundation.content.SpatialView
import com.spacetraveler.media.MediaSessionSnapshot

/**
 * **沉浸播放 Stage** 的内容：把与窗口共用的播放器贴到球 / 半球内壁。
 *
 * ## 它解决什么
 *
 * 用户 2026-12-06 反馈「180° 3D 必然弯曲、360° 全景应该完全替换视野」。在
 * `WindowContainer` 里做不到：窗口是矩形视口，球会被裁成一块切片，看起来仍是一块平面屏。
 * 所以 180° / 360° 切到本 Stage，球面**换掉整个视野**；窗口只留控制条与平面预览。
 *
 * ## 生命周期
 *
 * Stage 由 `MediaStageTransition.requestEnter` 打开、`requestExit` 关闭。播放器**不归它所有**：
 * 它从 [MediaPlaybackSession] 借用，窗口关闭时由窗口释放。这里的 `onDispose` 只释放
 * 自己建的球面网格。
 *
 * ## 没有 2D 控件是**有意**的
 *
 * Stage 里不放按钮：控制条仍在那块系统显示屏窗口上（它不会被 Stage 切换销毁）。
 * 这样"暂停 / 拖动 / 换投影 / 退出"只有一套 UI，不会两处各画一份、状态各说各话。
 */
@Composable
fun MediaImmersivePage() {
    val playerRig = MediaPlaybackSession.current()
    if (playerRig == null || playerRig.isReleased) {
        // 窗口已关闭（播放器已释放）：Stage 此刻只剩一帧寿命，画不出东西是正常的，
        // 由 MediaStageTransition 把它关掉。这里不能新建播放器，否则会出现两个解码器。
        Log.w(TAG, "MEDIA-IMMERSIVE: 会话播放器已不存在（窗口已关闭），本帧不渲染")
        return
    }
    var snapshot by remember { mutableStateOf(playerRig.state.snapshot) }
    val sphereRig = remember(playerRig) { MediaImmersiveRig(playerRig.state) }

    DisposableEffect(playerRig, sphereRig) {
        val listener: (MediaSessionSnapshot) -> Unit = { snapshot = it }
        playerRig.state.addListener(listener)
        playerRig.addSink(sphereRig)
        onDispose {
            playerRig.state.removeListener(listener)
            playerRig.removeSink(sphereRig)
            sphereRig.release()
        }
    }

    // 投影变化（180 ↔ 360）：只换网格，不换播放器。
    LaunchedEffect(snapshot.projection) {
        sphereRig.setProjection(snapshot.projection, playerRig.player)
    }

    SpatialView(
        Modifier.fillMaxSize(),
        // 与窗口页同一条约定：content / initial 两个 lambda 都调 attach，attach 必须幂等。
        { scene, _ -> sphereRig.attach(scene, playerRig.player, snapshot.projection) },
        {},
        { scene, _ -> sphereRig.attach(scene, playerRig.player, snapshot.projection) },
    )
}

private const val TAG = "SpaceTraveler"
