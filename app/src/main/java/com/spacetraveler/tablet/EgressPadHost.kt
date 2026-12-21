package com.spacetraveler.tablet

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.spacetraveler.egress.adapter.EgressHatchRig
import com.spacetraveler.egress.adapter.EgressPadGrab
import com.spacetraveler.math.HorizontalPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 舱内地面传送出口的 **GLB 异步加载器**（2026-12-11）。
 *
 * ## 为什么单独一件而不是留在组合根里
 *
 * `PortholeEditorHost` 被 `HostBudgetTest` 卡结构规模：每多一个可变字段 / 函数都要上调预算并写理由。
 * 这里的三件状态（作用域 / 正在加载 / 本次停靠已尝试）都是「一次加载的进行时」，与组合根的
 * 帧节拍、Stage 生命周期没有耦合 —— 搬出来是纯收益，组合根只留一个 `val`。
 *
 * ## 生命周期
 *
 * - [ensureModel] 由舱内出舱推进每帧调；已挂上 / 正在加载 / 本次停靠已试过就直接返回；
 * - 加载期间 rig 被重建（切 Stage / 重新摆位）时，用调用方给的 `isCurrent` 判一次，
 *   不把模型挂到已销毁的旧根上（BUG-0027 的形态）；
 * - [release] 在宿主销毁时调：先取消作用域，再让实体随 rig 一起释放；
 * - [resetForNextLanding] 在起飞时调：下一次降落允许再试一次加载。
 *
 * 加载失败只打日志、保留 [EgressHatchRig] 的程序化占位层 —— 不能因为一个 GLB 失败就没有出舱装置。
 */
class EgressPadHost {

    /** 加载作用域；跟宿主走，[release] 取消。 */
    private var scope: CoroutineScope? = null

    /** 正在加载（防止同一帧发两次 `loadSuspend`）。 */
    private var loading: Boolean = false

    /** 本次停靠已经尝试过加载（失败不逐帧重试；下次降落会再试一次）。 */
    private var attempted: Boolean = false

    /**
     * 异步把传送出口 GLB 挂到出舱台上（只成功一次）。
     *
     * ## 为什么不在 [EgressHatchRig.create] 里同步加载
     *
     * `Entity.loadSuspend` 是平台唯一稳定的 GLB 入口（ADR-0014 §2.7），它要主线程协程；
     * 建件函数是同步的，写不进去。所以先建程序化占位层（保证"降落了就有东西可站"），
     * 加载完再把占位层藏掉、把 GLB 挂上去 —— 加载失败也不会出现"看不见的出舱台"。
     *
     * @param hatch 当前出舱台
     * @param isCurrent 加载完成时再判一次"这个 hatch 还是当前那个吗"；
     *   返回 `false` 时模型直接销毁，不挂上去
     */
    fun ensureModel(hatch: EgressHatchRig, isCurrent: () -> Boolean) {
        if (hatch.hasPadModel || loading || attempted) return
        attempted = true
        loading = true
        val activeScope =
            scope
                ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
                    scope = it
                }
        activeScope.launch {
            try {
                val model =
                    runCatching { Entity.loadSuspend(EGRESS_PAD_ASSET) }
                        .onFailure {
                            Log.w(TAG_EGRESS_PAD_HOST, "HATCH: 传送出口 GLB 加载失败（保留占位层）-> ${it.message}")
                        }
                        .getOrNull()
                if (model == null) return@launch
                if (!isCurrent()) {
                    // 加载期间 rig 已被重建 / 宿主已释放：模型不能挂，直接还回池子。
                    runCatching { model.destroy() }
                    return@launch
                }
                runCatching { hatch.attachPad(model) }
                    .onFailure {
                        Log.w(TAG_EGRESS_PAD_HOST, "HATCH: 传送出口 GLB 装配失败（保留占位层）-> ${it.message}")
                        runCatching { model.destroy() }
                    }
            } finally {
                loading = false
            }
        }
    }

    /** 起飞（`!docked`）：下一次降落允许再试一次加载。 */
    fun resetForNextLanding() {
        attempted = false
    }

    /** 宿主销毁：取消加载作用域。已挂上的模型属于 rig，由 rig 一起释放。 */
    fun release() {
        scope?.cancel()
        scope = null
        loading = false
        attempted = false
    }
}

/** 传送出口台的自锁定抓握端口（同包工厂：组合根因此不需要多一条 import）。 */
fun egressPadGrabPort(
    rig: () -> EgressHatchRig?,
    playerFloor: () -> HorizontalPoint,
): EgressPadGrab = EgressPadGrab(rig, playerFloor)

private const val TAG_EGRESS_PAD_HOST = "SpaceTraveler"

/** 传送出口台资产：水平 1.000 × 0.978 m、高 0.166 m、底面 y = 0（见 `assets/portal/SOURCE.md`）。 */
private const val EGRESS_PAD_ASSET = "asset://portal/teleport_pad_v1.glb"
