package com.spacetraveler.companion.adapter

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.pico.pps.sdk.base.IMatrixSdkLogBridge
import com.pico.pps.sdk.base.PPSSdkCore

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_PPS_LOG = "SpaceTraveler"

/**
 * 把 **PPS SDK 自己的日志**接进项目日志串（`SpaceTraveler`）。
 *
 * ## 为什么必须有这一层（2026-12-14 反编译核实）
 *
 * PPS 的初始化是「先向 Matrix 要 asr 配置，再反射初始化引擎」的两段式，而**失败那一段完全不回调**：
 *
 * ```text
 * SpeechClientImpl.initAsrEngine
 *   → getConfig → Task.addOnSuccessListener / addOnFailureListener
 *   → SpeechClientImpl$1.onFailure(Exception) 里只有一句 MLog.e("getConfig->onFailure() …")
 * ```
 *
 * 也就是说 `get_platform_configuration` 失败时，[com.pico.pps.sdk.speech.listener.SpeechListener]
 * 的 `onSpeechInitResult` **一次都不会被调用** —— 上层只能等自己的超时，永远拿不到 `errMsg`。
 *
 * 而 `MLog` 的落点有两处，默认两处都是关的：
 *
 * | 落点 | 开关 | 不装的后果 |
 * | --- | --- | --- |
 * | `android.util.Log` | `MLog.setEnabled(true)`（静态 `sPrintable`） | 无 |
 * | `PPSSdkCore.logBridge.onLog(...)` | 本类 `enableLog` | **失败原因彻底消失** |
 *
 * 所以"语音指令没反应"在日志里只剩一条 `PPS 初始化`，看不到任何原因。
 * 装上桥之后同一句会变成 `PPS-SDK: getConfig->onFailure() called with: exc = [ … ]`，
 * 可以直接读到 Matrix 那边的拒绝理由（App ID 不匹配 / 无网络 / 服务未就绪）。
 *
 * ## 口径
 *
 * - **幂等**：[install] 可以被重复调用（Application 只调一次，但测试会多次进）。
 * - **只装桥，不打开 `MLog.setEnabled`**：桥已经能拿到全部消息，再打开会让 SDK 以
 *   `matrix_sdk` / `SpeechSDK-ClientImpl` 等标签刷屏，反而淹掉项目自己的日志。
 * - **只在诊断构建里装**：判据与 [`com.spacetraveler.platform.DiagnosticsGate`] 同一套
 *   （`DiagnosticsGate` 依赖 `platform` 包，本类不反向依赖它，由组合根决定调不调）。
 */
internal object PpsLogBridge {

    /** 是否已经装过（幂等标记；只由本对象写）。 */
    private var installed = false

    /**
     * 装桥（幂等）。
     *
     * @param context 任意应用上下文：只用来把清单里的 `pvr.app.id` 打一行读数
     */
    fun install(context: Context) {
        if (installed) return
        installed = true
        // SDK 日志一律带上 "PPS-SDK:" 前缀：和项目自己的 BIRD-STT 行在同一串日志里能一眼分开
        runCatching {
            PPSSdkCore.enableLog(
                object : IMatrixSdkLogBridge {
                    override fun onLog(tag: String, msg: String, tr: Throwable?) {
                        Log.i(TAG_PPS_LOG, "PPS-SDK[$tag]: $msg", tr)
                    }
                },
            )
        }.onFailure { Log.w(TAG_PPS_LOG, "PPS-SDK: 装日志桥失败（PPS 自带日志将不可见）：$it") }
        // 清单里的 APP ID 是初始化的输入前提：每次进程启动打一行，省掉"到底读到没有"的来回猜
        Log.i(TAG_PPS_LOG, "PPS-SDK: 日志桥已装；清单 ${APP_ID_KEY}=${manifestAppId(context) ?: "（空）"}")
    }

    /**
     * 读清单里的 `pvr.app.id`（与 SDK 的 `AppUtils.getAppIdFromManifest` 同一路径）。
     *
     * 单独在这里读一遍的理由：SDK 那条路**没有任何回退**（反编译核实：`PPSSdkCore.getCurrentAppId`
     * 就是 `AppUtils.getAppIdFromManifest(context, "pvr.app.id")`，取不到只返回空串，
     * 不会用包名兜底）。空串会被原样塞进 `GetConfigurationRequest.appId`，
     * 所以"启动日志里 appId 是不是空的"本身就是一条判据。
     *
     * @return APP ID；清单没写 / 写成空串时返回 `null`
     */
    private fun manifestAppId(context: Context): String? =
        runCatching {
            val info =
                context.packageManager.getApplicationInfo(
                    context.packageName,
                    PackageManager.GET_META_DATA,
                )
            info.metaData?.getString(APP_ID_KEY)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    /** 清单 meta-data 的键名（PPS SDK 的 `AppUtils.META_KEY_PVR_APP_ID`）。 */
    const val APP_ID_KEY: String = "pvr.app.id"
}
