package com.spacetraveler.platform

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial

/**
 * 把贴图交给 `UnlitMaterial` 的**唯一入口**（带有效性守卫）。
 *
 * ## 为什么需要它（2026-11-30 实测）
 *
 * 平台的 `UnlitMaterial.setBaseColorTexture` **不是同步生效的**：它把真正的写入排进
 * 平台线程池里的协程，协程的父 Job 是**调用方所在的那个 Job**。所以：
 *
 * 1. 调用点上 `try/catch` / `runCatching` **拦不住**它 —— 异常从线程池协程里冒出来，
 *    一路回传到调用方的 Job（组合作用域里就是 `ComposeInternal: Error was captured in
 *    composition` 然后整个进程被杀）；
 * 2. 如果这张贴图在"调用"与"平台真正写入"之间被 `close()` 掉，写入时就会抛
 *    `You can't setBaseColorTexture with a closed TextureResource`。
 *
 * 木星停靠 5 m（T2 窗面在画光谱海）执行 `egress` 时实测命中：进程直接闪退，
 * 栈里只有 `UnlitMaterial.a → ... → core.thread.b.invokeSuspend`，**没有任何应用帧**，
 * 所以只能在这里守卫：贴图已关闭就**不绑**（画面停在上一帧），并留下一行能指明站点的日志。
 *
 * ## 边界
 *
 * - 只守 `UnlitMaterial.setBaseColorTexture`（项目里唯一能挂贴图的非着色器材质，
 *   见 KB 06 §4.0.10.1）；`ShaderGraphMaterial.setParameter(..., TextureResource)` 不走这条。
 * - `site` 是**固定的短标签**（不是每帧变化的字符串）：日志要能用 `rg` 一次数清
 *   "哪个站点被守卫拦下过几次"。
 * - 守卫**不负责**关贴图：所有权仍归调用方（与本项目既有的"先绑新、再关旧"纪律一致）。
 */
object TextureBinding {

    /** 与项目其它日志同一串标签（`adb logcat -s SpaceTraveler` 一次筛出）。 */
    private const val TAG = "SpaceTraveler"

    /** 守卫日志里打印身份哈希的十六进制位数：够认出"同一张图被关掉又拿来绑"。 */
    private const val IDENTITY_HEX_DIGITS = 8

    /**
     * 把 [texture] 绑成 [material] 的基色贴图。
     *
     * @param material 目标材质（本函数不持有所有权）
     * @param texture 贴图（本函数不持有所有权，**不会** `close()` 它）
     * @param site 调用点短标签（例：`"T2窗面槽"`），用于日志归因
     * @return `true` = 已交给平台；`false` = 贴图已关闭，本帧保持原贴图
     */
    fun bindBaseColor(material: UnlitMaterial, texture: TextureResource, site: String): Boolean {
        if (!texture.valid) {
            Log.w(
                TAG,
                "TEXTURE-GUARD: 拒绝绑定已关闭的贴图 site=$site " +
                    "identity=${identityOf(texture)}（保持原贴图，不崩）",
            )
            return false
        }
        // 仍是异步生效：这里的 runCatching 只兜"平台当场拒绝"的同线程失败
        // （如材质已关闭），异步那条由上面的 valid 守卫挡住。
        return runCatching { material.setBaseColorTexture(texture) }
            .onFailure {
                Log.w(
                    TAG,
                    "TEXTURE-GUARD: 绑定当场失败 site=$site " +
                        "identity=${identityOf(texture)} -> ${it.javaClass.simpleName}: ${it.message}",
                )
            }
            .isSuccess
    }

    /**
     * 把贴图绑成材质的基色贴图，但**允许这次绑定失效**（会话已结束时用它）。
     *
     * 与 [bindBaseColor] 的唯一区别是日志措辞：这里先查 `valid`，无效时**不打印** ——
     * 用于"场景已经在拆、本来就不该再绑"的收尾路径，避免拆除期间刷日志。
     *
     * @return 是否真的交给了平台
     */
    fun bindBaseColorIfAlive(material: UnlitMaterial, texture: TextureResource): Boolean {
        if (!texture.valid) return false
        return runCatching { material.setBaseColorTexture(texture) }.isSuccess
    }

    /** 贴图身份哈希（固定宽度十六进制），用于跨行对齐"同一张图被关掉 / 又被绑"。 */
    fun identityOf(texture: TextureResource): String =
        System.identityHashCode(texture).toUInt().toString(16).padStart(IDENTITY_HEX_DIGITS, '0')

    /**
     * 退役一张贴图（**延迟关闭**），用于"刚交给材质、可能还有写入在排队"的场合。
     *
     * ## 为什么不能直接 close
     *
     * [bindBaseColor] 的 `valid` 守卫只能挡住"调用时就已关闭"这一种情况。
     * 平台把真正的写入排进线程池协程，**调用返回之后**才执行；如果主线程在下一拍就把
     * 这张图 `close()`（换图、拆窗、拆场），协程里仍会抛
     * `You can't setBaseColorTexture with a closed TextureResource`，而这个异常不在
     * 我们的调用栈上，`runCatching` 与 `valid` 检查都拦不住（2026-11-30 木星出舱闪退）。
     *
     * 所以收尾 / 换图一律走这里：把 `close()` 推迟 [RETIRE_GRACE_MILLIS]，
     * 让排队的写入先落地。对同一张图重复调用是无害的（`close()` 幂等，多次排队只关一次
     * 由平台保证）。
     *
     * ## 代价
     *
     * 宽限期内这张图的显存不释放。窗面贴图 900² RGBA ≈ 3 MB，按 5 Hz 换图 × 4 扇窗计算
     * 峰值多占 ≈ 12 MB（**估算，未实测**）；换来的是"拆场不闪退"，优先级更高。
     *
     * @param texture 要释放的贴图（所有权移交本函数；`null` 直接返回）
     * @param site 日志站点短标签（例：`"T2窗面槽-收尾"`）
     */
    fun retire(texture: TextureResource?, site: String) {
        if (texture == null) return
        val mainLooper = Looper.getMainLooper()
        if (mainLooper == null || Looper.myLooper() != mainLooper) {
            // 非主线程（或没有主线程 Looper 的单测环境）：不能 post，退回立即关闭。
            runCatching { texture.close() }
                .onFailure { Log.w(TAG, "TEXTURE-GUARD: 退役失败 site=$site -> ${it.message}") }
            return
        }
        val dueAt = SystemClock.uptimeMillis() + RETIRE_GRACE_MILLIS
        RETIRE_HANDLER.postAtTime(
            {
                runCatching { texture.close() }
                    .onFailure { Log.w(TAG, "TEXTURE-GUARD: 退役失败 site=$site -> ${it.message}") }
            },
            dueAt,
        )
    }

    /**
     * 贴图退役的宽限期（毫秒）。
     *
     * 平台协程是线程池里的短任务，正常在**一帧内**完成；这里取 200 ms（≈12 帧 @60 fps）
     * 作为保守余量。**这是估算**：平台没有暴露"写入完成"的回调，所以只能按量级取；
     * 若要调小，判据是"连续 20 次出舱拆场不出现 `closed TextureResource`"。
     */
    private const val RETIRE_GRACE_MILLIS = 200L

    /** 退役队列用的主线程 Handler（懒创建一次，避免每条贴图新建）。 */
    private val RETIRE_HANDLER: Handler by lazy { Handler(Looper.getMainLooper()) }
}
