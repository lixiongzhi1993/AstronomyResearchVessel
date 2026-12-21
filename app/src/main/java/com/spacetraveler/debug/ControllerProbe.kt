package com.spacetraveler.debug

import android.util.Log
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import kotlinx.coroutines.delay

/**
 * 手柄追踪能力探针：模拟器到底有没有"手柄"这个东西。
 *
 * 为什么要问这个：调试时需要一根「指向光线」，而光线的起点就是手柄位姿。
 * SDK 侧有 `ControllerTrackingProvider`（公开 API，给左右手的位置 + 旋转），
 * 但它是否真的吐数据取决于设备/模拟器有没有被追踪的手柄 —— 这一点必须实测。
 *
 * 输出三行：supportState / start 结果 / 首次数据（含左右手位置）。
 */
suspend fun probeControllerTracking() {
    val provider = ControllerTrackingProvider()
    try {
        Log.i(TAG_CTRL, "CTRL-PROBE: supportState=${provider.supportState}")
        val result = provider.start()
        Log.i(TAG_CTRL, "CTRL-PROBE: start=$result, state=${provider.state}")

        // 手柄位姿是逐帧推的；1 s 足够拿到稳定数据，拿不到就是真的没有
        delay(1000)
        val data = provider.latestData
        if (data == null) {
            Log.w(TAG_CTRL, "CTRL-PROBE: NO DATA (latestData == null)")
        } else {
            Log.i(
                TAG_CTRL,
                "CTRL-PROBE: left=${data.left?.position} right=${data.right?.position}",
            )
        }
    } catch (t: Throwable) {
        Log.w(TAG_CTRL, "CTRL-PROBE: FAILED -> ${t.javaClass.name}: ${t.message}", t)
    } finally {
        provider.stop()
    }
}

private const val TAG_CTRL = "SpaceTraveler"
