package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.surface.adapter.PlanetSurfaceShaderSurface
import com.spacetraveler.surface.gpu.SurfaceWarmupTrigger
import com.spacetraveler.surface.gpu.WarmupCandidate
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.math.Vec3

/**
 * 行星表面 GPU 材质的**预热触发宿主**：把每帧的会话状态翻译成"起不起一次编译"。
 *
 * ## 为什么单独一个文件（而不是组合根里一个 `if`）
 *
 * 三件事让它必须存在，而它又不是组合根该承担的责任：
 *
 * 1. **判据本身是纯函数**（[SurfaceWarmupTrigger]），这里只做**数据装配**
 *    （哪个是锁定目标、哪个是临时目标、船头指哪、在不在行星系内）；
 * 2. **组合根已经有规模棘轮**（`HostBudgetTest`）：第一版把这段直接写在组合根里，
 *    实测 +3 import / +1 字段 / +1 函数，被拦下；收成同包的 `val` 句柄后
 *    **0 import / 0 可变字段 / 0 函数**（同包不加 import），与本项目
 *    `GrabArbitrationHost` / `HudGazePipeline` / `CockpitShakeHost` 同一种做法；
 * 3. **触发判据每帧评估**：不对准 → 对准会反复穿越 5.2° 阈值，
 *    日志需要一次性闩，这个闩属于本类而不是组合根。
 *
 * ## 幂等与降级
 *
 * [PlanetSurfaceShaderSurface.warmInBackground] 内部是原子状态位（重复调用不重复编译），
 * 真机上还会被 `DeviceShaderWarmPolicy` 直接挡掉（会冻渲染线程）。所以本类在真机当前是
 * **空转**的 —— 这是有意为之：产品行为等策略放行后才变，测试与模拟器先按口径跑通。
 */
class SurfaceWarmupHost {

    /**
     * 是否已经为"首次对准"打过一次请求日志。
     *
     * 预热本身幂等，但**判据每帧评估**：玩家在锥边漂移会反复穿越阈值，
     * 没有这个闩日志会每帧刷一行，把真机取证真正有用的行淹掉。
     */
    private var requestLogged = false

    /**
     * 一帧的判定与请求。
     *
     * @param lockedTarget 导航球的**常驻锁定**目标（绿圈）；`null` = 没有锁定
     * @param temporaryTarget 导航球的**临时目标**（黄圈，驾驶台「定位」页点选）；`null` = 没有
     * @param inPlanetarySystem 是否已抵达某个行星系（`arrivedSystem != null`）
     * @param shipHeading 船头方向（天球坐标，与 `WarpTarget.direction` 同基）
     */
    fun tick(
        lockedTarget: WarpTarget?,
        temporaryTarget: WarpTarget?,
        inPlanetarySystem: Boolean,
        shipHeading: Vec3,
    ) {
        /**
         * 把一个锁定目标转成预热候选。
         *
         * 夹角用 `angularDistanceDegrees`：与导航球提示、准星读数**同一个函数**，
         * 避免"提示说对准了、预热却不认"这种两套判据的经典毛病。
         * 排序量直接沿用光年口径（同量纲即可，不做单位换算）。
         */
        fun candidateOf(
            target: WarpTarget?,
            isTemporary: Boolean,
        ): WarmupCandidate? =
            target?.let {
                WarmupCandidate(
                    id = it.id,
                    offAxisDegrees = angularDistanceDegrees(shipHeading, it.direction).toDouble(),
                    distanceRank = it.distanceLightYears,
                    isPlanetLike = it.kind.isOrbitingBody,
                    isTemporary = isTemporary,
                )
            }

        val lockedCandidate = candidateOf(lockedTarget, isTemporary = false)
        val temporaryCandidate = candidateOf(temporaryTarget, isTemporary = true)
        if (
            !SurfaceWarmupTrigger.shouldWarm(
                locked = lockedCandidate,
                temporary = temporaryCandidate,
                inPlanetarySystem = inPlanetarySystem,
            )
        ) {
            return
        }
        // 顺序只对"每目标产物"（圆面图集槽 / DEM）有意义 —— 着色器全项目共用一份，
        // 所以这里只记一次读数，把顺序留给贴图分片消费（perf 文档 §15.3）。
        if (!requestLogged) {
            requestLogged = true
            val ordered = SurfaceWarmupTrigger.plan(lockedCandidate, temporaryCandidate)
            Log.i(
                TAG,
                "SURFACE-WARM: 准星对准 -> 请求预热 顺序=" +
                    ordered.joinToString(",") {
                        "${it.id}@${String.format(java.util.Locale.US, "%.2f", it.offAxisDegrees)}°"
                    },
            )
        }
        PlanetSurfaceShaderSurface.warmInBackground()
    }

    private companion object {
        /** 日志标签：与 `SURFACE-GPU` 前缀同族，方便 `logcat -s` 一次抓全预热链路。 */
        const val TAG = "ST-SurfaceWarm"
    }
}
