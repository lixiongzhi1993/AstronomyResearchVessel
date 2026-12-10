package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.navigation.ApproachCorridor
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.adapter.PlanetSurfaceShaderSurface
import com.spacetraveler.surface.gpu.SurfaceWarmupApproachLaw
import com.spacetraveler.surface.gpu.SurfaceWarmupTrigger
import com.spacetraveler.surface.gpu.WarmupCandidate
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.math.Vec3
import kotlin.math.sqrt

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

    /**
     * 这一帧接近段的"到站时间常数"（秒）：把**预热剩余时间**翻译成 [ApproachCorridor] 的限速斜率。
     *
     * ## 什么时候生效（三条全真，否则返回基准 [ApproachCorridor.TIME_TO_IMPACT_SECONDS]）
     *
     * 1. 有锁定的目标，且它是**行星系内的星体**（`WarpTargetKind.isOrbitingBody`）；
     * 2. 材质预热**正在进行**（[PlanetSurfaceShaderSurface.warmupRemainingSeconds] > 0）；
     * 3. 飞船正**朝着它飞**（船头与"指向目标"的余弦 > [CORRIDOR_DECEL_COSINE]）。
     *
     * 第 3 条是必须的：玩家放弃接近、转身或侧掠时，预热仍在后台跑，但**不许**继续压速度 ——
     * 那会把编译成本变成对玩家的惩罚。转身后本方法立刻回到基准常数。
     *
     * ## 解析半径与中心（不许猜）
     *
     * `WarpTarget.id` 在 `SystemBodyTargets` 里就是 `Planet.name` / `Moon.name`，所以按**同名**
     * 去 [PlanetarySystem] 里认领。认领不到（伴生致密天体、老快照里没有这一颗）⇒ 返回基准常数，
     * 不用任何默认半径去凑 —— 半径错会让减速在错误的距离上结束。
     *
     * 中心列表**必须**用调用方同一帧交给限速器的那两份（`SystemSkyFromCruise` 的产物），
     * 两处各算一次会在换基 / 缓存重入时错位一格（与 `moonsWithCentersLocalAu` 的注释同一条理由）。
     *
     * ## 单位
     *
     * 中心距与船位是 **AU**（系内局部），半径是**米**：转成米后再交给
     * [SurfaceWarmupApproachLaw.corridorTimeConstantSeconds]，避免两边单位各写一半。
     *
     * @param target 导航球上锁定的目标（`session.navigationTarget() ?: session.warpTarget()`）
     * @param system 当前已抵达的行星系；`null` = 不在系内
     * @param shipAu 本帧起点船位（AU，系内局部）
     * @param planetCentersAu 行星中心（AU，系内局部，与 `system.planets` 同序）
     * @param moonEntries 卫星与它的中心（AU，系内局部）
     * @param headingLocal 船头单位方向（系内局部）
     * @param remainingWarmSeconds 预热剩余秒数；默认读适配层的当前值（测试可显式传）
     * @return 时间常数（秒）；任何一条判据不成立 ⇒ `ApproachCorridor.TIME_TO_IMPACT_SECONDS`
     */
    fun corridorTimeToImpactSeconds(
        target: WarpTarget?,
        system: PlanetarySystem?,
        shipAu: DoubleVec3,
        planetCentersAu: List<DoubleVec3>,
        moonEntries: List<Pair<Moon, DoubleVec3>>,
        headingLocal: Vec3,
        remainingWarmSeconds: Double = PlanetSurfaceShaderSurface.warmupRemainingSeconds(),
    ): Double {
        val baseSeconds = ApproachCorridor.TIME_TO_IMPACT_SECONDS
        val locked = target ?: return baseSeconds
        if (!locked.kind.isOrbitingBody) return baseSeconds
        if (!remainingWarmSeconds.isFinite() || remainingWarmSeconds <= 0.0) return baseSeconds
        val currentSystem = system ?: return baseSeconds

        val planetIndex = currentSystem.planets.indexOfFirst { it.name == locked.id }
        val planet = currentSystem.planets.getOrNull(planetIndex)
        val moonEntry = moonEntries.firstOrNull { it.first.name == locked.id }
        val radiusEarth = planet?.radiusEarth ?: moonEntry?.first?.radiusEarth ?: return baseSeconds
        val centerAu = if (planet != null) planetCentersAu.getOrNull(planetIndex) else moonEntry?.second
        if (centerAu == null) return baseSeconds

        val dx = centerAu.x - shipAu.x
        val dy = centerAu.y - shipAu.y
        val dz = centerAu.z - shipAu.z
        val distanceAu = sqrt(dx * dx + dy * dy + dz * dz)
        if (!distanceAu.isFinite() || distanceAu <= 0.0) return baseSeconds
        // 只在"往它走"时减速：`cos <= 0` 是背向 / 侧掠，此时预热与本段飞行无关。
        val headingLength = sqrt(headingLocal.x * headingLocal.x + headingLocal.y * headingLocal.y + headingLocal.z * headingLocal.z)
        if (!(headingLength > 0.0f)) return baseSeconds
        val closingCosine =
            (headingLocal.x * dx + headingLocal.y * dy + headingLocal.z * dz) / (distanceAu * headingLength)
        if (!(closingCosine > CORRIDOR_DECEL_COSINE)) return baseSeconds

        val seconds =
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = remainingWarmSeconds,
                targetRadiusM = radiusEarth * BodyScale.EARTH_RADIUS_M,
                shipToTargetCenterM = distanceAu * AstronomicalUnit.METERS_PER_AU,
                baseSeconds = baseSeconds,
            )
        if (seconds > baseSeconds) {
            // 限频 1 s：接近段每秒都有一帧，逐帧打会把 logcat 冲掉（与 BUG-0199 同一类）。
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastDecelLogMs >= CORRIDOR_DECEL_LOG_INTERVAL_MS) {
                lastDecelLogMs = nowMs
                Log.i(
                    TAG,
                    "SURFACE-WARM: 接近段减速 目标=${locked.name} 剩余=%.1fs T=%.1fs 中心距=%.0fkm".format(
                        java.util.Locale.US,
                        remainingWarmSeconds,
                        seconds,
                        distanceAu * AstronomicalUnit.KM_PER_AU,
                    ),
                )
            }
        }
        return seconds
    }

    /** 上一行"接近段减速"日志的时刻（`System.currentTimeMillis`）；限频用。 */
    private var lastDecelLogMs = 0L

    private companion object {
        /** 日志标签：与 `SURFACE-GPU` 前缀同族，方便 `logcat -s` 一次抓全预热链路。 */
        const val TAG = "ST-SurfaceWarm"

        /**
         * 判"正朝目标飞"的余弦下限：**0.5 = 夹角 60°**。
         *
         * 取 60° 而不是 90°：走廊只约束闭合分量，90° 时闭合量已经趋近 0，减速几乎没有意义；
         * 60° 以内减速才真的能拉长跑道。背向 / 侧后（< 0.5）一律不减速。
         */
        const val CORRIDOR_DECEL_COSINE = 0.5

        /** 「接近段减速」日志的最小间隔（毫秒）：1 s。 */
        const val CORRIDOR_DECEL_LOG_INTERVAL_MS = 1_000L
    }
}
