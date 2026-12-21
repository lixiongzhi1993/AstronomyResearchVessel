package com.spacetraveler.media.adapter

import android.util.Log
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.spacetraveler.UNIVERSE_STAGE_ID
import com.spacetraveler.media.MediaOriginBookkeeper
import com.spacetraveler.media.MediaPanelSpec
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 沉浸播放的 **Stage 切换执行者**（进程级、单写者、串行）。
 *
 * ## 为什么需要它
 *
 * 180° / 360° 只能在 Stage 里画：`WindowContainer` 是矩形视口，球会被裁成一块切片
 * （用户 2026-12-06 反馈的"一直保持平直形态"）。平台同一时刻只允许一个 Stage
 * （ADR-0004 C2），所以进沉浸 = `closeStage()` + `openStage(media)`，
 * 出沉浸 = `closeStage()` + `openStage(来源 Stage)`。
 *
 * 「来源 Stage」由 [MediaOriginBookkeeper] 记账（2026-12-07 修"地表播放 180° 视频后退化回房间"）：
 * 从舱内进就回舱内，从地表进就回地表。打开多媒体窗口的一方负责先调 [noteOriginStage]。
 *
 * ## 为什么必须是进程级的对象，而不是窗口里的协程
 *
 * `closeStage()` 会销毁发起这次切换的**那个 Stage 的组合树**（这里是舱内
 * `UniverseStage`）。窗口容器活得更久，理论上可以在窗口页里发起；但这个对象
 * 还要承担"失败后把舱内 Stage 重开回来"的兜底 —— 那段必须能活过任何一棵组合树。
 * 与出舱的 `EgressStageTransition` 同一条理由、同一套写法。
 *
 * ## 状态
 *
 * [immersiveOpen] 是"沉浸 Stage 是否由我们打开"的唯一真值。窗口页据此决定
 * 投影切换要不要真的进出；不要在别处再存一份布尔值。
 */
object MediaStageTransition {

    /** 进程级作用域：必须活过 `closeStage()` 引起的组合销毁。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 只在从座舱进沉浸前通知当前宿主。由宿主在拆场时解除注册。 */
    internal var beforeCabinClose: (() -> Unit)? = null

    /** 切换进行中（防重入）。**唯一写者**是本对象。 */
    private val transitioning = AtomicBoolean(false)

    /** 切换进行中收到的"进入"请求：等本次切换结束，按**真实结果**回答它们。 */
    private val queuedEnterCallbacks = ArrayList<(Boolean) -> Unit>(2)

    /** 切换进行中收到的"退出"请求（同上）。 */
    private val queuedExitCallbacks = ArrayList<(Boolean) -> Unit>(2)

    /** 沉浸 Stage 是否开着。**唯一写者**是本对象；读方是窗口页与调试读数。 */
    @Volatile
    var immersiveOpen: Boolean = false
        private set

    /**
     * 「进沉浸之前玩家在哪个 Stage」的账本。
     *
     * 写：开多媒体窗口的一方（舱内 `PortholeEditorHost` / 地表 `SurfaceStage`）在
     * `openWindowContainer` 前调 [noteOriginStage]；读：本对象的失败兜底与退出还原。
     */
    private val origin = MediaOriginBookkeeper(UNIVERSE_STAGE_ID)

    /**
     * 记账"本次沉浸播放是从哪个 Stage 打开的"。
     *
     * 必须在打开多媒体窗口**之前**调用（窗口活过任何一个 Stage，它自己不知道来源）。
     * 没有记账时兜底舱内宇宙 Stage，与 2026-12-07 之前的行为一致。
     *
     * @param stageId 来源 Stage id（`SURFACE_STAGE_ID` / `UNIVERSE_STAGE_ID`）
     */
    fun noteOriginStage(stageId: String?) {
        origin.note(stageId)
        Log.i(TAG, "MEDIA-STAGE: 记账来源 Stage -> ${origin.describe()}")
    }

    /** 一行来源读数（`media stage` 调试指令用）。 */
    fun originLine(): String = origin.describe()

    /**
     * 进入沉浸：`closeStage()` → `openStage(MediaImmersiveStage, Mixed)`。
     *
     * 失败时**把舱内 Stage 重开回来**（否则玩家会停在一片空白里），并把原因写进日志。
     * 窗口页会把 `false` 记成错误读数，不假装已进沉浸。
     *
     * @param navigator 窗口页拿到的导航句柄
     * @param reason 日志来源标签
     * @param onSettled 切换结束回调（`true` = 沉浸 Stage 已打开）
     */
    fun requestEnter(
        navigator: SpatialNavigator,
        reason: String,
        onSettled: (Boolean) -> Unit = {},
    ) {
        if (immersiveOpen) {
            onSettled(true)
            return
        }
        if (!transitioning.compareAndSet(false, true)) {
            // 上一次切换还在跑：**把回调挂上去**，等它结束按真实结果回答。
            // 不能立刻回 `false` —— 调用方会把"正在打开沉浸"误报成"沉浸打不开"并进 ERROR
            //（2026-12-07 实测：`media webplay 180` 之后明明球面已建好，播放器却是 ERROR
            // phase、暂停在 0 s）。
            synchronized(queuedEnterCallbacks) { queuedEnterCallbacks += onSettled }
            Log.i(TAG, "MEDIA-STAGE[$reason]: 进入请求排队 —— 上一次切换还没结束")
            return
        }
        scope.launch {
            var opened = false
            try {
                Log.i(TAG, "MEDIA-STAGE[$reason]: 进入沉浸，先关当前 Stage")
                if (origin.stageToRestore() == UNIVERSE_STAGE_ID) beforeCabinClose?.invoke()
                closeStageLogged(navigator, reason)
                opened = openStageLogged(navigator, MediaPanelSpec.IMMERSIVE_STAGE_ID, reason)
                if (opened) {
                    immersiveOpen = true
                } else {
                    // 兜底开回来的是**进沉浸之前的那个 Stage**，不是无条件舱内：
                    // 从地表进沉浸失败时把玩家丢进舱内，等于凭空"退化回房间"。
                    val restore = origin.stageToRestore()
                    Log.w(TAG, "MEDIA-STAGE[$reason]: 沉浸 Stage 打不开，回退 $restore")
                    openStageLogged(navigator, restore, "$reason-recover")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "MEDIA-STAGE[$reason]: 进入沉浸异常 -> ${t.message}")
            } finally {
                transitioning.set(false)
                onSettled(opened)
                drainQueued(queuedEnterCallbacks, immersiveOpen)
            }
        }
    }

    /**
     * 退出沉浸：`closeStage()` → `openStage(UniverseStage, Mixed)`。
     *
     * 没进过沉浸时**什么都不做**（不要在这里顺手开舱内 Stage：那会把当前
     * 地表 Stage 顶掉）。
     *
     * @param onSettled `true` = 舱内 Stage 已回来
     */
    fun requestExit(
        navigator: SpatialNavigator,
        reason: String,
        onSettled: (Boolean) -> Unit = {},
    ) {
        if (!immersiveOpen) {
            onSettled(true)
            return
        }
        if (!transitioning.compareAndSet(false, true)) {
            // 与"进入"同一条理由：排队等本次切换的真实结果，别立刻回 false。
            synchronized(queuedExitCallbacks) { queuedExitCallbacks += onSettled }
            Log.i(TAG, "MEDIA-STAGE[$reason]: 退出请求排队 —— 上一次切换还没结束")
            return
        }
        scope.launch {
            var opened = false
            try {
                Log.i(TAG, "MEDIA-STAGE[$reason]: 退出沉浸，先关沉浸 Stage")
                closeStageLogged(navigator, reason)
                // 回到**进沉浸之前的那个 Stage**：从地表进来就回地表（保留同一份交接单，
                // `EgressHandoverLatch.consumeOrLast()` 会让地形与播放前完全一致）。
                val restore = origin.stageToRestore()
                opened = openStageLogged(navigator, restore, reason)
                if (opened) {
                    immersiveOpen = false
                }
            } catch (t: Throwable) {
                Log.w(TAG, "MEDIA-STAGE[$reason]: 退出沉浸异常 -> ${t.message}")
            } finally {
                transitioning.set(false)
                onSettled(opened)
                drainQueued(queuedExitCallbacks, !immersiveOpen)
            }
        }
    }

    /**
     * 把排队中的回调按本次切换的真实结果回答掉。
     *
     * @param queue 排队列表（进入或退出）
     * @param result 本次切换结束后**实际**达成的状态
     */
    private fun drainQueued(queue: ArrayList<(Boolean) -> Unit>, result: Boolean) {
        val waiting =
            synchronized(queue) {
                val copy = queue.toList()
                queue.clear()
                copy
            }
        waiting.forEach { callback -> callback(result) }
    }

    /**
     * 窗口被关闭时的兜底：如果沉浸 Stage 还开着，先退回舱内。
     *
     * 必须在释放播放器**之前**调用（球面还引用着播放器）。
     */
    fun exitIfImmersive(navigator: SpatialNavigator?, reason: String) {
        if (!immersiveOpen) return
        val handle = navigator
        if (handle == null) {
            Log.w(TAG, "MEDIA-STAGE[$reason]: 没有导航句柄，无法退出沉浸")
            return
        }
        requestExit(handle, reason)
    }

    private suspend fun closeStageLogged(navigator: SpatialNavigator, reason: String): Boolean =
        runCatching { navigator.closeStage() }
            .onFailure { Log.w(TAG, "MEDIA-STAGE[$reason]: closeStage 抛异常 -> ${it.message}") }
            .isSuccess

    /**
     * 打开 Stage 并重试。
     *
     * 重试理由与出舱一致：`closeStage()` 之后平台可能还在收尾，紧接着 `openStage`
     * 会拿到 `NotAllowed`；3 次 × 250 ms 仍在"一帧黑"的预算内。
     */
    private suspend fun openStageLogged(
        navigator: SpatialNavigator,
        id: String,
        reason: String,
    ): Boolean {
        repeat(OPEN_STAGE_ATTEMPTS) { attempt ->
            val result =
                runCatching { navigator.openStage(id = id, style = STAGE_STYLE) }
                    .onFailure { Log.w(TAG, "MEDIA-STAGE[$reason]: openStage 抛异常 -> ${it.message}") }
                    .getOrNull()
            when (result) {
                is OpenStageResult.Allowed -> {
                    Log.i(TAG, "MEDIA-STAGE[$reason]: 已打开 $id（第 ${attempt + 1} 次）")
                    return true
                }
                is OpenStageResult.NotAllowed ->
                    Log.w(TAG, "MEDIA-STAGE[$reason]: $id NotAllowed（第 ${attempt + 1} 次）")
                is OpenStageResult.Error ->
                    Log.w(TAG, "MEDIA-STAGE[$reason]: $id Error code=${result.code} ${result.reason}")
                null -> Log.w(TAG, "MEDIA-STAGE[$reason]: $id 返回 null（第 ${attempt + 1} 次）")
            }
            kotlinx.coroutines.delay(RETRY_INTERVAL_MS)
        }
        return false
    }

    /**
     * 形态固定 `Mixed`：真实房间仍透传，球面把视野盖住即可。
     * `Full` 会把透传关掉，退出沉浸时舱内画面会闪一下黑（与出舱 `Mixed` 同一条理由）。
     */
    private val STAGE_STYLE = StageStyle.Mixed

    /** 打开重试次数（3 次 × 250 ms）。 */
    private const val OPEN_STAGE_ATTEMPTS = 3

    /** 重试间隔（毫秒）。 */
    private const val RETRY_INTERVAL_MS = 250L

    private const val TAG = "SpaceTraveler"
}
