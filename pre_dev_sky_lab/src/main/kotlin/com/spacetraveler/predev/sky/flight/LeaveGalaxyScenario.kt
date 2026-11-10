package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.PI
import kotlin.math.sin

/**
 * 脚本化飞行：给离线帧序列一个**可复现**的相机轨迹。
 *
 * 场景"飞出银河"：
 * 1. 从太阳圈外（距银心 30,000 ly，太阳约 26,000 ly）朝 +X 起飞，前方是银河盘与星际尘埃；
 * 2. 速度按 `sin²` 曲线加速到 5,000 ly/s，再减速；
 * 3. 在 55,000 ly 处越过"本天空球范围"的边界，弥散天从银河内部切到星系外虚空；
 * 4. 星点不切：它们本来就在世界坐标里，越往外越稀。
 *
 * 场景不依赖真实天文距离，只要求"同参数同轨迹"。
 *
 * @param seed 星场种子（相机轨迹本身与 seed 无关，seed 供星场 / 天图使用）
 * @param startPositionLightYears 起点（光年，世界坐标）
 * @param boundaryDistanceLightYears 天空球边界到锚点（银心）的距离
 * @param durationSeconds 总时长
 * @param peakSpeedLightYearsPerSecond 峰值速度
 */
class LeaveGalaxyScenario(
    val seed: Long,
    val startPositionLightYears: Vec3 = Vec3(30_000.0, 400.0, 0.0),
    val boundaryDistanceLightYears: Double = 55_000.0,
    val durationSeconds: Double = 30.0,
    val peakSpeedLightYearsPerSecond: Double = 5_000.0,
) {
    /** 天空球锚点：银心。距离判定都用它。 */
    val anchorLightYears: Vec3 = Vec3.ZERO

    /** 起点到锚点的距离。 */
    private val startDistanceLightYears: Double = startPositionLightYears.length()

    /** 轨迹沿 +X；起点到终点的位移都落在这条轴上。 */
    private val flightDirection: Vec3 = Vec3(1.0, 0.0, 0.0)

    /**
     * 给定时点的相机状态。
     *
     * @param timeSeconds 场景时间（秒）
     * @param previousTimeSeconds 上一帧时间；用于算流星条的起点
     */
    fun stateAt(timeSeconds: Double, previousTimeSeconds: Double = timeSeconds - 1.0 / 30.0): FlightScenarioState {
        val time = timeSeconds.coerceIn(0.0, durationSeconds)
        val previous = previousTimeSeconds.coerceIn(0.0, durationSeconds)
        val distance = startDistanceLightYears + travelledDistanceLightYears(time)
        val previousDistance = startDistanceLightYears + travelledDistanceLightYears(previous)
        val position = startPositionLightYears + flightDirection * (distance - startDistanceLightYears)
        val previousPosition = startPositionLightYears + flightDirection * (previousDistance - startDistanceLightYears)
        return FlightScenarioState(
            timeSeconds = time,
            camera = cameraAt(position, time),
            previousCamera = cameraAt(previousPosition, previous),
            speedLightYearsPerSecond = speedAt(time),
            distanceFromAnchorLightYears = position.length(),
        )
    }

    /** 已飞过的路程（光年）：`∫ peak·sin²(πt/T) dt`。 */
    fun travelledDistanceLightYears(timeSeconds: Double): Double {
        val time = timeSeconds.coerceIn(0.0, durationSeconds)
        return peakSpeedLightYearsPerSecond *
            (time * 0.5 - durationSeconds / (4.0 * PI) * sin(2.0 * PI * time / durationSeconds))
    }

    /** 速度（光年/秒）：两端为 0、中间为峰值的 `sin²` 曲线。 */
    fun speedAt(timeSeconds: Double): Double {
        val time = timeSeconds.coerceIn(0.0, durationSeconds)
        val normalized = time / durationSeconds
        val wave = sin(PI * normalized)
        return peakSpeedLightYearsPerSecond * wave * wave
    }

    /**
     * 姿态：朝 +X，叠一点很慢的 yaw/pitch/roll 摆动。
     *
     * 摆动不是为了好看：完全静止的姿态会让"运动视差"和"转头视差"混在一起，
     * 评审时分不清画面在动是因为相机平移还是因为转了一下。
     */
    private fun cameraAt(position: Vec3, timeSeconds: Double): FlightCamera =
        FlightCamera(
            positionLightYears = position,
            yawDegrees = 90.0 + 4.0 * sin(0.21 * timeSeconds),
            pitchDegrees = 8.0 + 2.5 * sin(0.17 * timeSeconds),
            rollDegrees = 14.0 + 6.0 * sin(0.13 * timeSeconds),
        )
}

/**
 * 一帧的飞行快照。
 *
 * @param timeSeconds 场景时间
 * @param camera 当前相机
 * @param previousCamera 上一帧相机（流星条用）
 * @param speedLightYearsPerSecond 当前速度
 * @param distanceFromAnchorLightYears 到天空球锚点的距离
 */
data class FlightScenarioState(
    val timeSeconds: Double,
    val camera: FlightCamera,
    val previousCamera: FlightCamera,
    val speedLightYearsPerSecond: Double,
    val distanceFromAnchorLightYears: Double,
)

/**
 * 交互 demo 的飞行状态：位置、速度、姿态与切换机。
 *
 * 与 [LeaveGalaxyScenario] 的分工：脚本场景用于离线复现；这里用于键盘飞行，
 * 但仍然用同一套 [FlightCamera] / [SkyRangeTransition]，保证两种入口看到的是同一套规则。
 *
 * ## 两种路线
 *
 * | 路线 | `corridor` | 天空怎么换 |
 * | --- | --- | --- |
 * | 飞出银河 | `null` | 到银心距离越过边界，银河内部 ↔ 虚空 |
 * | 穿越走廊 | 非空 | 按相机到每颗星系的距离，虚空 ↔ 该星系的内部天空 |
 *
 * 两条路线共用同一套推进逻辑；差别只在"哪片天生效"与"要不要在星系附近自动减速"。
 *
 * @param seed 星场种子
 * @param initialMode 初始切换策略
 * @param boundaryDistanceLightYears 天空球边界到银心的距离（只在飞出银河路线生效）
 * @param corridor 走廊路线的星系表；`null` = 飞出银河路线
 * @param cruiseSpeedLightYearsPerSecond 巡航速度（光年/秒）；走廊路线默认更慢
 * @param startCamera 起点相机；默认是太阳圈外
 */
class FlightSimulation(
    val seed: Long,
    initialMode: SkyTransitionMode = SkyTransitionMode.PHYSICAL,
    val boundaryDistanceLightYears: Double = 55_000.0,
    val corridor: GalaxyCorridor? = null,
    cruiseSpeedLightYearsPerSecond: Double = CRUISE_SPEED_LIGHT_YEARS_PER_SECOND,
    startCamera: FlightCamera = initialCamera(),
) {
    /** 巡航速度（光年/秒）：油门 1.0 时的目标速度。 */
    val cruiseSpeedLightYearsPerSecond: Double = cruiseSpeedLightYearsPerSecond

    /** 起点相机；[reset] 回到这里。 */
    private val startCamera: FlightCamera = startCamera

    /** 当前相机。 */
    var camera: FlightCamera = startCamera
        private set

    /** 上一帧相机；流星条用。 */
    var previousCamera: FlightCamera = camera
        private set

    /** 当前速度（光年/秒）。 */
    var speedLightYearsPerSecond: Double = cruiseSpeedLightYearsPerSecond * 0.9
        private set

    /** 已飞行时间（秒）。 */
    var elapsedSeconds: Double = 0.0
        private set

    /** 当前切换策略。 */
    var mode: SkyTransitionMode = initialMode
        private set

    /** 切换机；换模式时重建。 */
    var transition: SkyRangeTransition = SkyRangeTransition(
        initialMode,
        boundaryDistanceLightYears,
        BLEND_HALF_WIDTH_LIGHT_YEARS,
    )
        private set

    /** 最近一次 tick；HUD 与渲染都读它。 */
    var lastTick: SkyTransitionTick = transition.update(0.0, 0.0)
        private set

    /** 走廊路线本帧的天球混合结果；飞出银河路线下永远是"虚空"。 */
    var deckTick: GalaxyDeckTick = corridor?.deckAt(camera.positionLightYears)
        ?: GalaxyDeckTick(-1, 0.0, "", Double.MAX_VALUE)
        private set

    /** 当前星场世代。 */
    val starEpoch: Int
        get() = transition.starEpoch

    /** 换切换策略（数字键 1/2/3）。星表回到当前策略的初始世代，避免上一轮 epoch 干扰。 */
    fun setMode(newMode: SkyTransitionMode) {
        mode = newMode
        transition = SkyRangeTransition(newMode, boundaryDistanceLightYears, BLEND_HALF_WIDTH_LIGHT_YEARS)
        lastTick = transition.update(camera.positionLightYears.length(), 0.0)
    }

    /**
     * 推进一帧。
     *
     * @param deltaSeconds 帧时长
     * @param throttle 油门倍率（0 = 停，1 = 巡航，>1 加速）
     * @param yawRateDegreesPerSecond 偏航速率
     * @param pitchRateDegreesPerSecond 俯仰速率
     * @param rollRateDegreesPerSecond 滚转速率
     * @param autoForward 是否自动沿视线前进
     */
    fun advance(
        deltaSeconds: Double,
        throttle: Double = 1.0,
        yawRateDegreesPerSecond: Double = 0.0,
        pitchRateDegreesPerSecond: Double = 0.0,
        rollRateDegreesPerSecond: Double = 0.0,
        autoForward: Boolean = true,
    ) {
        val dt = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds else 0.0
        previousCamera = camera

        val newYaw = camera.yawDegrees + yawRateDegreesPerSecond * dt
        val newPitch = (camera.pitchDegrees + pitchRateDegreesPerSecond * dt).coerceIn(-89.0, 89.0)
        val newRoll = camera.rollDegrees + rollRateDegreesPerSecond * dt
        // 走廊路线在星系附近自动减速：不然一颗 2,000 ly 的星系 4 秒就穿完了，
        // 近景观察根本来不及。减速倍率只依赖位置，是可复现的纯函数。
        val proximity = corridor?.slowdownFactor(camera.positionLightYears) ?: 1.0
        val targetSpeed = cruiseSpeedLightYearsPerSecond * proximity * throttle.coerceIn(0.0, 4.0)
        // 速度渐变而不是瞬移：突然改变速度会让流星条长度跳变。
        speedLightYearsPerSecond += (targetSpeed - speedLightYearsPerSecond) * (1.0 - kotlin.math.exp(-dt / SPEED_RESPONSE_SECONDS))

        val moved = if (autoForward) {
            camera.positionLightYears + camera.forward * (speedLightYearsPerSecond * dt)
        } else {
            camera.positionLightYears
        }
        camera = FlightCamera(moved, newYaw, newPitch, newRoll)
        elapsedSeconds += dt
        lastTick = transition.update(camera.positionLightYears.length(), dt)
        // 飞过走廊尽头就回到起点重飞：交互 demo 要能"一颗又一颗"地反复观察，
        // 否则穿过最后一颗之后只剩虚空，测换天还得手动按 R。
        if (isPastCorridorEnd(camera.positionLightYears)) reset()
        deckTick = corridor?.deckAt(camera.positionLightYears)
            ?: GalaxyDeckTick(-1, 0.0, "", Double.MAX_VALUE)
    }

    /**
     * 相机是否已经飞过走廊尽头（最后一颗星系再往外一个间距）。
     *
     * 为什么留一个间距而不是停在最后一颗上：出星系之后先让"天变回虚空"被看见，
     * 下一帧才回到起点；否则穿过最后一颗的当帧就跳回去，看不到退出的混合段。
     */
    private fun isPastCorridorEnd(positionLightYears: Vec3): Boolean {
        val scene = corridor ?: return false
        if (scene.galaxies.isEmpty()) return false
        val axis = scene.axis
        val lastAlong = scene.galaxies.last().positionLightYears.dot(axis)
        return positionLightYears.dot(axis) > lastAlong + GalaxyCorridor.SPACING_LIGHT_YEARS
    }

    /** 回到起点。 */
    fun reset() {
        camera = startCamera
        previousCamera = camera
        speedLightYearsPerSecond = cruiseSpeedLightYearsPerSecond * 0.9
        elapsedSeconds = 0.0
        transition.reset()
        lastTick = transition.update(camera.positionLightYears.length(), 0.0)
        deckTick = corridor?.deckAt(camera.positionLightYears)
            ?: GalaxyDeckTick(-1, 0.0, "", Double.MAX_VALUE)
    }

    /** 跳到边界前 2%，用于快速看切换。 */
    fun jumpNearBoundary() {
        val targetDistance = boundaryDistanceLightYears * 0.98
        val direction = camera.forward
        camera = camera.withPosition(direction * targetDistance)
        previousCamera = camera
        lastTick = transition.update(targetDistance, 0.0)
        deckTick = corridor?.deckAt(camera.positionLightYears)
            ?: GalaxyDeckTick(-1, 0.0, "", Double.MAX_VALUE)
    }

    /**
     * 跳到"下一颗还没穿过的星系"前方，用于快速看近景与换天。
     *
     * 判据是**沿走廊轴**的投影：已经飞到轴坐标之前的星系算"穿过了"。
     * 没有走廊（飞出银河路线）时退回 [jumpNearBoundary]。
     */
    fun jumpBeforeNextGalaxy() {
        val scene = corridor
        if (scene == null || scene.galaxies.isEmpty()) {
            jumpNearBoundary()
            return
        }
        val axis = scene.axis
        val along = camera.positionLightYears.dot(axis)
        val next = scene.galaxies.firstOrNull { it.positionLightYears.dot(axis) > along }
            ?: scene.galaxies.last()
        // 停在进入"该星系天空"之前：这一段正好能看到贴片从大变小、再由内部天空接管。
        val approachDistance = next.skyEntryRadiusLightYears * 2.2 + 400.0
        val target = next.positionLightYears - axis * approachDistance
        camera = FlightCamera.facing(target, axis, camera.rollDegrees)
        previousCamera = camera
        speedLightYearsPerSecond = cruiseSpeedLightYearsPerSecond * 0.9
        lastTick = transition.update(camera.positionLightYears.length(), 0.0)
        deckTick = scene.deckAt(camera.positionLightYears)
    }

    companion object {
        /** 巡航速度（光年/秒）。数值是"几十秒内能看出视差、又不至于一帧飞出星场"的折中。 */
        const val CRUISE_SPEED_LIGHT_YEARS_PER_SECOND: Double = 2_400.0

        /** 走廊路线的巡航速度（光年/秒）：比飞出银河慢，才来得及看近景。 */
        const val CORRIDOR_CRUISE_SPEED_LIGHT_YEARS_PER_SECOND: Double = 1_000.0

        /** 速度跟随油门的响应时间（秒）。 */
        private const val SPEED_RESPONSE_SECONDS: Double = 0.35

        /** 物理渐变的半宽（光年）。 */
        private const val BLEND_HALF_WIDTH_LIGHT_YEARS: Double = 8_000.0

        /** 交互起点：太阳附近，抬离银道面 400 ly，避免恰好贴在尘埃中面。 */
        fun initialCamera(): FlightCamera = FlightCamera(
            positionLightYears = Vec3(30_000.0, 400.0, 0.0),
            yawDegrees = 90.0,
            pitchDegrees = 8.0,
            rollDegrees = 14.0,
        )
    }
}
