package com.spacetraveler.media.adapter

/**
 * 平面窗口和沉浸球面可同时登记。换源时各自先解绑旧材质，再接入同一条新视频输出。
 * 销毁任一场景都不会释放另一场景仍在使用的解码器或纹理。
 */
interface MediaPlayerSink {
    /** 旧视频输出即将关闭，幂等地清理实体和材质绑定。 */
    fun onPlayerDetached()

    /** 只绑定材质，输出的生命周期由 [MediaPlayerRig] 管理。 */
    fun onPlayerAttached(output: MediaVideoOutput)
}
