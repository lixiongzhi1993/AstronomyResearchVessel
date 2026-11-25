package com.spacetraveler.content

import android.util.Log
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.spacetraveler.SURFACE_STAGE_ID
import com.spacetraveler.UNIVERSE_STAGE_ID
import com.spacetraveler.egress.EgressHandoverLatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** 日志标签：与其余模块共用，方便一次筛出整条链路。 */
private const val TAG_SWITCH = "SpaceTraveler"

/**
 * 出舱 / 回舱的 **Stage 切换执行者**（进程级、单写者、串行）。
 *
 * ## 为什么不能放在 Compose 的 `rememberCoroutineScope` 里
 *
 * 切换的第一步就是 `closeStage()`，而关掉 Stage 会**销毁发起这次切换的那棵组合树**：
 * 组合作用域随即被取消，`closeStage()` 之后的那半句 `openStage(...)` 永远跑不到 ——
 * 症状是"出舱后回到房间、地表再也没出现"。所以这次切换必须由**活得比两个 Stage 都长**
 * 的东西发起。
 *
 * ## 为什么不是 `GlobalScope`
 *
 * `modular-decoupling.mdc` §三禁止匿名全局作用域。这里给出唯一所有者与明确生命周期：
 * 作用域是**进程级**（应用退出才结束），可变面只有 [transitioning] 一个标志位，
 * 且只有本对象的 `requestXxx` 能写。它不是状态容器，只负责"把一次三段的平台调用跑完"。
 *
 * ## 线程
 *
 * 平台导航 API 在 `Dispatchers.Main.immediate` 上调用；`requestXxx` 可被任意线程调
 * （当前唯一来源是主线程帧循环），`transitioning` 用原子量防重入。
 */
object EgressStageTransition {

    /**
     * 进程级作用域：必须活过 `closeStage()` 引起的组合销毁。
     *
     * `SupervisorJob` 让一次失败的回舱不影响下一次出舱。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 切换进行中（防重入）。**唯一写者**是本对象；重入请求被拒并打日志。 */
    private val transitioning = AtomicBoolean(false)

    /**
     * 出舱：`closeStage()` → `openStage(SURFACE_STAGE_ID, Full)`。
     *
     * 调用方必须**先把交接单 publish 进** `EgressHandoverLatch` 再调本方法：
     * 这里一开始就会销毁持有交接单的宿主。
     *
     * @param navigator Compose 侧拿到的导航句柄（宿主对象拿不到，只能由组合根当场捕获）
     * @param reason 来源标签，只用于日志
     * @return `false` = 已有切换在跑（本次请求被忽略）
     */
    fun requestSurface(navigator: SpatialNavigator, reason: String): Boolean {
        if (!transitioning.compareAndSet(false, true)) {
            Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: 忽略 —— 上一次切换还没结束")
            return false
        }
        scope.launch {
            try {
                Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: 出舱开始 closeStage()")
                val closed = runCatching { navigator.closeStage() }
                    .onFailure { Log.w(TAG_SWITCH, "STAGE-SWITCH[$reason]: closeStage 抛异常 -> ${it.message}") }
                    .isSuccess
                Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: closeStage 完成=$closed，开地表 Stage")
                openStageLogged(
                    navigator = navigator,
                    id = SURFACE_STAGE_ID,
                    style = StageStyle.Full,
                    reason = "$reason → 地表",
                )
            } finally {
                transitioning.set(false)
            }
        }
        return true
    }

    /**
     * 回舱：`closeStage()` → `openStage(UNIVERSE_STAGE_ID, Mixed)`。
     *
     * @param navigator 地表 Stage 组合侧拿到的导航句柄
     * @param reason 来源标签，只用于日志
     * @return `false` = 已有切换在跑
     */
    fun requestCabin(navigator: SpatialNavigator, reason: String): Boolean {
        if (!transitioning.compareAndSet(false, true)) {
            Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: 忽略 —— 上一次切换还没结束")
            return false
        }
        // 留存作废：回舱后若有人再开地表 Stage，必须靠新的 publish，
        // 不能复用到上一颗天体 / 上一个落点的参数（否则地形会突变）。
        EgressHandoverLatch.clearLastConsumed()
        scope.launch {
            try {
                Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: 回舱开始 closeStage()")
                val closed = runCatching { navigator.closeStage() }
                    .onFailure { Log.w(TAG_SWITCH, "STAGE-SWITCH[$reason]: closeStage 抛异常 -> ${it.message}") }
                    .isSuccess
                Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: closeStage 完成=$closed，开舱内 Stage")
                openStageLogged(
                    navigator = navigator,
                    id = UNIVERSE_STAGE_ID,
                    style = StageStyle.Mixed,
                    reason = "$reason → 舱内",
                )
            } finally {
                transitioning.set(false)
            }
        }
        return true
    }

    /**
     * `openStage` 并**把平台返回码写清楚**。
     *
     * 与 `HomePage.openUniverseStage` 同一纪律：`NotAllowed` 不会抛异常也不会改画面，
     * 不打日志就等于"点了没反应且查不到原因"（2026-11-01 的教训）。
     *
     * @param navigator 导航句柄
     * @param id 容器 id
     * @param style 容器形态（出舱 = Full，回舱 = Mixed；形态打开后不可改）
     * @param reason 日志来源
     */
    private suspend fun openStageLogged(
        navigator: SpatialNavigator,
        id: String,
        style: StageStyle,
        reason: String,
    ) {
        // 重试用意的边界：`closeStage()` 之后平台可能还在收尾，紧接着调 `openStage`
        // 会拿到 `NotAllowed`。此时重试是安全的（幂等、且 Stage 确实已经关了），
        // 而"设一次就放弃"的后果是玩家停在首页、整条出舱链路断掉。
        // 3 次 × 250 ms = 750 ms 上限，仍在加载遮罩的预算内。
        repeat(OPEN_STAGE_ATTEMPTS) { attempt ->
            val result =
                runCatching { navigator.openStage(id = id, style = style) }
                    .onFailure { Log.w(TAG_SWITCH, "STAGE-OPEN[$reason]: 抛异常 -> ${it.message}") }
                    .getOrNull()
            when (result) {
                is OpenStageResult.Allowed -> {
                    Log.i(TAG_SWITCH, "STAGE-OPEN[$reason]: 平台接受（style=$style, id=$id, 第 ${attempt + 1} 次）")
                    return
                }
                is OpenStageResult.NotAllowed ->
                    if (attempt < OPEN_STAGE_ATTEMPTS - 1) {
                        Log.i(
                            TAG_SWITCH,
                            "STAGE-OPEN[$reason]: NotAllowed（style=$style），" +
                                "${OPEN_STAGE_RETRY_DELAY_MS}ms 后重试（${attempt + 1}/$OPEN_STAGE_ATTEMPTS）",
                        )
                    } else {
                        Log.w(TAG_SWITCH, "STAGE-OPEN[$reason]: 平台拒绝（NotAllowed, style=$style, id=$id）")
                    }
                is OpenStageResult.Error -> {
                    Log.w(TAG_SWITCH, "STAGE-OPEN[$reason]: 失败 code=${result.code} reason=${result.reason}")
                    return
                }
                null -> Log.w(TAG_SWITCH, "STAGE-OPEN[$reason]: 无返回（被取消），状态未改变")
            }
            if (attempt < OPEN_STAGE_ATTEMPTS - 1) delay(OPEN_STAGE_RETRY_DELAY_MS)
        }
    }

    /** `openStage` 的最多尝试次数（见 [openStageLogged] 的注释）。 */
    private const val OPEN_STAGE_ATTEMPTS = 3

    /** 两次尝试之间的间隔（毫秒）。 */
    private const val OPEN_STAGE_RETRY_DELAY_MS = 250L
}