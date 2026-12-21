package com.spacetraveler.media.adapter

import com.pico.spatial.core.ecs.video.CypressMediaPlayer

/**
 * 播放器换源时**跟着重建渲染载体**的接收者。
 *
 * ## 为什么需要它
 *
 * 平台的 `VideoPlayerComponent` 的 `player` 属性没有 setter；而 `CypressMediaPlayer`
 * 又不能二次 `setDataSource`（实测见 `MediaPlayerRig.open` 的注释）。所以换片源 =
 * 换播放器实例，绑在旧实例上的实体 / 组件必须**先拆再装**：
 *
 * ```
 * 旧实体 + 旧组件 --onPlayerDetached--> 拆掉
 * 新播放器实例   --onPlayerAttached--> 重建实体 + 组件
 * ```
 *
 * ## 为什么是集合而不是单个回调
 *
 * 同一个播放器现在有两个渲染载体：系统显示屏窗口里的平面预览（`MediaScreenRig`）和
 * 沉浸 Stage 里的球面（`MediaImmersiveRig`）。换源时两边都要重建；单槽会让后登记的
 * 那个悄悄顶掉前一个，症状是"换投影后有一边永远黑着"。
 */
interface MediaPlayerSink {

    /** 旧播放器即将销毁：把绑在它上面的实体 / 组件拆掉（幂等）。 */
    fun onPlayerDetached()

    /**
     * 新播放器已建好：用新实例重建实体 / 组件。
     *
     * @param player 新播放器（接收方只把它交给平台组件，不持有、不释放）
     */
    fun onPlayerAttached(player: CypressMediaPlayer)
}
