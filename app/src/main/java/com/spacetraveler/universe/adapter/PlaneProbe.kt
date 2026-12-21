package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneTrackingManager
import kotlinx.coroutines.delay

/**
 * 墙面检测探针：`sense` 的平面追踪在当前设备/模拟器上到底给不给数据。
 *
 * 舷窗要「吸附在墙面上」，墙体就只能来自 `PlaneTrackingManager`。
 * 如果连"有几面竖直墙、语义是不是 WALL"都拿不到，那吸附方案在开发期无法验证。
 *
 * 只读不改状态：`start()` 之后轮询 `loadAllAnchors()`，拿到非空结果就打一行汇总。
 * 用完记得看日志，不要把这个函数留在正式流程里（它只是能力探测）。
 *
 * ## 为什么要轮询，不能只等 2 s
 *
 * 实测：模拟器的环境系统（`com.pxr.scenarioprovider`）**是按需加载场景的**。
 * 应用刚请求平面数据时它才去加载 `Prefabs/LivingroomDay`、生成 69 个 mesh 与 97 个平面，
 * 这期间 `loadAllAnchors()` 返回空。
 *
 * 第一版只 `delay(2000)` 就取一次，同一份代码出现过 `count=0` 与 `count=57` 两种结果 ——
 * 结论完全相反。所以必须轮询到"前若干秒内出现过非空"再下判断。
 */
suspend fun probePlaneAnchors() {
    try {
        PlaneTrackingManager.start()

        // 轮询到非空为止，最多等 15 s。实测通常 3~8 s 内出结果，取决于场景加载速度。
        var anchors: List<PlaneAnchor> = emptyList()
        var waitedMs = 0L
        while (waitedMs < PROBE_TIMEOUT_MS) {
            delay(PROBE_INTERVAL_MS)
            waitedMs += PROBE_INTERVAL_MS
            anchors = PlaneTrackingManager.loadAllAnchors().toList()
            if (anchors.isNotEmpty()) break
        }
        val summary =
            anchors.joinToString(separator = " | ") {
                "${it.planeOrientation}/${it.semantics} " +
                    "size=${it.boundingBoxSize.x.round2()}x${it.boundingBoxSize.y.round2()} " +
                    "verts=${it.vertices.size}"
            }
        Log.i(
            TAG_PLANE,
            "PLANE-PROBE: state=${PlaneTrackingManager.state} waited=${waitedMs}ms " +
                "count=${anchors.size} $summary",
        )
    } catch (t: Throwable) {
        Log.w(TAG_PLANE, "PLANE-PROBE: FAILED -> ${t.javaClass.name}: ${t.message}", t)
    }
}

private fun Float.round2(): String = String.format("%.2f", this)

/** 轮询间隔。太密没意义（服务端按场景加载推进），1 s 够。 */
private const val PROBE_INTERVAL_MS = 1000L

/** 总超时：15 s 覆盖"场景冷启动 + 生成 97 个平面"的实测最慢情况。 */
private const val PROBE_TIMEOUT_MS = 15_000L

private const val TAG_PLANE = "SpaceTraveler"
