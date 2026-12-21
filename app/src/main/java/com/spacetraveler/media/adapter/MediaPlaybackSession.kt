package com.spacetraveler.media.adapter

import android.content.Context
import android.util.Log

/**
 * 一次多媒体会话的**进程级持有者**：让「系统显示屏窗口」与「沉浸 Stage」共用**同一个**
 * `CypressMediaPlayer`。
 *
 * ## 为什么必须共享，而不是各建一个
 *
 * 180° / 360° 的画面在 Stage 的球面上，而控制条在窗口里。两边如果各建一个播放器：
 * 进度、音量、解码位置会各自漂移 —— 窗口里显示 0:12，球面上播到 0:30；
 * 暂停也只停一边。官方样例（"Play spatial video in an app"）同样是一个播放器喂两个载体，
 * 靠依赖注入把同一个实例给两个容器；本项目没有 DI 框架，用这个对象承载。
 *
 * ## 生命周期与**单一所有者**
 *
 * | 角色 | 谁 | 做什么 |
 * | --- | --- | --- |
 * | 所有者 | 系统显示屏窗口（`MediaScreenPage`） | 第一次 `acquire` 建实例；窗口 `ON_DESTROY` 时 `releaseOwner` |
 * | 借用者 | 沉浸 Stage（`MediaImmersivePage`） | 只 `current()` 读取，**不释放** |
 *
 * 窗口容器在 Stage 切换时**不会**被销毁（窗口不是 Stage 的子容器），所以"关闭窗口"
 * 仍然是唯一会真正释放播放器的路径，M6（关闭即清缓存）语义不变。
 *
 * ## 为什么不是全局可写单例
 *
 * 这里只有一个可写入口（[acquire] / [releaseOwner]），且写者只有一个（窗口页）。
 * Stage 页只读；模块外无法改播放器状态。若将来出现第二个写者，应改成显式所有权参数，
 * 不要往这个对象上再加 setter。
 */
object MediaPlaybackSession {

    /** 当前会话的播放器（`null` = 窗口没打开 / 已关闭）。 */
    private var rig: MediaPlayerRig? = null

    /**
     * 取得会话播放器；没有就建一个。
     *
     * 只在窗口页的 `remember { }` 里调用（主线程）。
     *
     * @param context 用 `applicationContext`，不持有 Activity
     */
    fun acquire(context: Context): MediaPlayerRig {
        rig?.let { return it }
        val created = MediaPlayerRig(context.applicationContext)
        rig = created
        Log.i(TAG, "MEDIA-SESSION: 新建会话播放器")
        return created
    }

    /** 当前会话播放器（Stage 页 / 调试读数用）；`null` = 窗口还没打开。 */
    fun current(): MediaPlayerRig? = rig

    /**
     * 窗口销毁：释放播放器并清空会话。
     *
     * 幂等；调用前必须先把沉浸 Stage 关掉（球面还引用着这个播放器），
     * 见 `MediaScreenPage` 的 `ON_DESTROY` 分支。
     */
    fun releaseOwner() {
        val existing = rig ?: return
        rig = null
        existing.release()
        Log.i(TAG, "MEDIA-SESSION: 已释放会话播放器")
    }

    private const val TAG = "SpaceTraveler"
}
