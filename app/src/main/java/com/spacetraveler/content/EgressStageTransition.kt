package com.spacetraveler.content

import android.util.Log
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.spacetraveler.SURFACE_STAGE_ID
import com.spacetraveler.UNIVERSE_STAGE_ID
import com.spacetraveler.egress.EgressHandoverLatch
import com.spacetraveler.debug.DEBUG_DROP_STAGE_SETTLED
import com.spacetraveler.debug.DEBUG_FAIL_STAGE_CLOSE
import com.spacetraveler.debug.DEBUG_FAIL_STAGE_OPEN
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
     * 地表 Stage 的形态：**`Mixed`（保留真实房间透传），这是产品值，不是调试值**。
     *
     * ## 为什么不能是 `Full`
     *
     * 成对矩形传送门的 `B2` 面（舱外门正面）要看见**真实房间**（视线通道 V3，
     * `plans/2026-11-30-paired-portal-verification.md` §5），实现方式是
     * `PortalBackgroundMode.PASSTHROUGH`；而 KB C82 实测 **`Full` 下透传被关**，
     * 窗面只剩清屏色。也就是说 `Full` 会让 V3 在结构上不可能成立 —— 这是需求 R4
     * 的直接违反，不是观感取舍。
     *
     * ## 代价与已知风险
     *
     * `Mixed` 下平台会把真实房间合成进画面，所以**天穹 + 地形必须盖满整个视野**；
     * 盖不住的地方会露出玩家自己的房间。G2 只验了平视方向（世界层全开时透传区域被完全盖住），
     * **抬头 / 低头方向 `未验证`**（模拟器头姿固定，无俯仰入口）。
     * 这是已知的 P2 欠账，登记在 `changes/2026-12-02-surface-stage-mixed-product-style.md`。
     */
    private val SURFACE_STAGE_STYLE = StageStyle.Mixed

    /**
     * 出舱：`closeStage()` → `openStage(SURFACE_STAGE_ID, Mixed)`（形态见 [SURFACE_STAGE_STYLE]）。
     *
     * 调用方必须**先把交接单 publish 进** `EgressHandoverLatch` 再调本方法：
     * 这里一开始就会销毁持有交接单的宿主。
     *
     * @param navigator Compose 侧拿到的导航句柄（宿主对象拿不到，只能由组合根当场捕获）
     * @param reason 来源标签，只用于日志
     * @param onSettled **切换结果**回调：`true` = 平台已接受新 Stage；`false` = 没切成。
     *   修 BUG-0236 用：舱内门据此在约 0.75 s 内解锁重试，而不是永远停在"切换中"。
     *   回调在**主线程**执行；调用方必须自己对"宿主已销毁"免疫（见 `CabinPortalRig.closed`）。
     * @return `false` = 已有切换在跑（本次请求被忽略，`onSettled` **不会**被调用）
     */
    fun requestSurface(
        navigator: SpatialNavigator,
        reason: String,
        fullProbe: Boolean = false,
        onSettled: (Boolean) -> Unit = {},
    ): Boolean {
        if (!transitioning.compareAndSet(false, true)) {
            Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: 忽略 —— 上一次切换还没结束")
            return false
        }
        scope.launch {
            var opened = false
            try {
                Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: 出舱开始 closeStage()")
                val closed = closeStageLogged(navigator, reason)
                Log.i(TAG_SWITCH, "STAGE-SWITCH[$reason]: closeStage 完成=$closed，开地表 Stage")
                // 形态固定 `Mixed`：`Full` 会关掉透传，`B2` 面就看不见真实房间了（见 SURFACE_STAGE_STYLE）。
                val style = SURFACE_STAGE_STYLE
                opened =
                    openStageLogged(
                        navigator = navigator,
                        id = SURFACE_STAGE_ID,
                        style = if (fullProbe) StageStyle.Full else style,
                        reason = "$reason → 地表",
                    )
            } finally {
                transitioning.set(false)
                // 结果必须在**解锁之后**才发：回调里可能立刻重试一次切换，
                // 若那时 transitioning 还是 true，重试会被自己挡回去（假成功）。
                notifySettled(reason, opened, onSettled)
            }
        }
        return true
    }

    /**
     * 回舱：`closeStage()` → `openStage(UNIVERSE_STAGE_ID, Mixed)`。
     *
     * **没有 `onSettled`**（与 [requestSurface] 不对称，这是有意的）：回舱这一段没有"穿行锁"消费者 ——
     * 舱外门 `PortalDoorRig` 不切 Stage、也不需要等切换结果（BUG-0236 §9）。等舱外门将来有了
     * 需要等结果的状态，再按 [requestSurface] 的形状补，不要为了对称先加一个没人用的参数。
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
                val closed = closeStageLogged(navigator, reason)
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
     * `closeStage()` 并返回是否成功；调试注入见 [DEBUG_FAIL_STAGE_CLOSE]。
     *
     * @return `true` = 平台关掉了当前 Stage。`false` = 抛异常，或调试注入要求"不关"。
     */
    private suspend fun closeStageLogged(navigator: SpatialNavigator, reason: String): Boolean {
        if (DEBUG_FAIL_STAGE_CLOSE) {
            // 故障注入（仅调试构建）：**不**真关 Stage，直接报失败。
            // 目的不是造假，而是让舱内 Stage 留在原地 —— BUG-0236 的真实形态。
            Log.w(TAG_SWITCH, "STAGE-SWITCH[$reason]: 故障注入 DEBUG_FAIL_STAGE_CLOSE -> 不关 Stage、返回失败")
            return false
        }
        return runCatching { navigator.closeStage() }
            .onFailure { Log.w(TAG_SWITCH, "STAGE-SWITCH[$reason]: closeStage 抛异常 -> ${it.message}") }
            .isSuccess
    }

    /**
     * `openStage` 并**把平台返回码写清楚**。
     *
     * 与 `HomePage.openUniverseStage` 同一纪律：`NotAllowed` 不会抛异常也不会改画面，
     * 不打日志就等于"点了没反应且查不到原因"（2026-11-01 的教训）。
     *
     * @param navigator 导航句柄
     * @param id 容器 id
     * @param style 容器形态（**出舱 = `Mixed`**，见 [SURFACE_STAGE_STYLE]；回舱 = `Mixed`）。
     *   出舱不能用 `Full`：那会关掉 `PortalBackgroundMode.PASSTHROUGH`，`B2` 面看不见真实房间。
     *   形态打开后不可改，所以这里的一个错值要等下一次切换才能纠正。
     * @param reason 日志来源
     * @return `true` = 平台接受（`Allowed`）；`false` = `Error` / 无返回 / 重试用尽仍是 `NotAllowed`。
     *   返回值存在的理由见 BUG-0236：失败分支原来只打日志，调用方拿到 `true` 以为"已完成"。
     */
    private suspend fun openStageLogged(
        navigator: SpatialNavigator,
        id: String,
        style: StageStyle,
        reason: String,
    ): Boolean {
        // 重试用意的边界：`closeStage()` 之后平台可能还在收尾，紧接着调 `openStage`
        // 会拿到 `NotAllowed`。此时重试是安全的（幂等、且 Stage 确实已经关了），
        // 而"设一次就放弃"的后果是玩家停在首页、整条出舱链路断掉。
        // 3 次 × 250 ms = 750 ms 上限，仍在加载遮罩的预算内。
        repeat(OPEN_STAGE_ATTEMPTS) { attempt ->
            val result =
                if (DEBUG_FAIL_STAGE_OPEN) {
                    // 故障注入（仅调试构建）：恒返回 NotAllowed，用来验穿行锁的失败分支。
                    // 必须走"真实的失败路径"，不能伪造 `false` 返回值 —— 否则验的不是同一条分支。
                    Log.w(TAG_SWITCH, "STAGE-OPEN[$reason]: 故障注入 DEBUG_FAIL_STAGE_OPEN -> NotAllowed")
                    OpenStageResult.NotAllowed
                } else {
                    runCatching { navigator.openStage(id = id, style = style) }
                        .onFailure { Log.w(TAG_SWITCH, "STAGE-OPEN[$reason]: 抛异常 -> ${it.message}") }
                        .getOrNull()
                }
            when (result) {
                is OpenStageResult.Allowed -> {
                    Log.i(TAG_SWITCH, "STAGE-OPEN[$reason]: 平台接受（style=$style, id=$id, 第 ${attempt + 1} 次）")
                    return true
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
                    return false
                }
                null -> Log.w(TAG_SWITCH, "STAGE-OPEN[$reason]: 无返回（被取消），状态未改变")
            }
            if (attempt < OPEN_STAGE_ATTEMPTS - 1) delay(OPEN_STAGE_RETRY_DELAY_MS)
        }
        return false
    }

    /**
     * 把切换结果交给调用方，**不许因为回调抛异常而影响切换本身**。
     *
     * 回调里跑的是另一层（门的 rig）的代码；那一层出错不能让 `transitioning` 停在 `true`
     * （那会把整条出舱链路卡死，比原来的 bug 更糟）。
     */
    private fun notifySettled(reason: String, opened: Boolean, onSettled: (Boolean) -> Unit) {
        if (DEBUG_DROP_STAGE_SETTLED) {
            // 故障注入（仅调试构建）：只打日志、不回调 —— 验证 3 s 超时是唯一出口。
            Log.w(TAG_SWITCH, "STAGE-SWITCH[$reason]: 故障注入 DEBUG_DROP_STAGE_SETTLED -> 丢弃结果（opened=$opened）")
            return
        }
        runCatching { onSettled(opened) }
            .onFailure { Log.w(TAG_SWITCH, "STAGE-SWITCH[$reason]: 结果回调抛异常 -> ${it.message}") }
    }

    /** `openStage` 的最多尝试次数（见 [openStageLogged] 的注释）。 */
    private const val OPEN_STAGE_ATTEMPTS = 3

    /** 两次尝试之间的间隔（毫秒）。 */
    private const val OPEN_STAGE_RETRY_DELAY_MS = 250L
}