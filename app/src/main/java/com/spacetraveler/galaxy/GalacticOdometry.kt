package com.spacetraveler.galaxy

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 观察者在**星系盘内**的位置（星系模型系；长度 kpc、角度度）。
 *
 * ## 坐标系
 *
 * 与 [GalaxyModel] / [GalacticFrame] 同一套模型坐标：
 * 中心在原点、盘面 = XZ 平面、`+Y` = **北银极**。
 * 方位角从 `+X`（观察者进入时所在的那条半径）量起、朝 `+Z`（银经 `l = 90°` 的方向）为正。
 *
 * 方位角在模型系内连续累计。存档用原始位置，采样用夹紧位置。
 */
data class GalacticObserver(
    val galaxyId: String,
    val radiusKpc: Double,
    val heightKpc: Double,
    val azimuthDegrees: Double,
)

/**
 * **星系内位置追踪**：把"这一帧飞了多少光年、朝天上哪个方向"积分成星系模型系里的位移。
 *
 * 同一份位移用于边界和天图。只有绑定成功后才能提交订单中的采样位置。
 */
class GalacticOdometry {

    /** 当前星系 id；`null` = 不在任何星系内（虚空 / 系外）。 */
    var galaxyId: String? = null
        private set

    /** 是否正在跟踪（在星系内）。 */
    val isTracking: Boolean get() = galaxyId != null

    /** 当前所在星系的盘半径（kpc）：夹紧范围的基准，`enter` 时写入。 */
    var diskRadiusKpc: Double = 0.0
        private set

    /** 姿态：天球方向 ↔ 模型方向的旋转，`enter` 时写入（每颗星系的盘面朝向不同）。 */
    var frame: GalacticFrame? = null
        private set

    /** 基线（进入点）参数；`null` = 不在跟踪。 */
    private var entryRadiusKpc: Double = 0.0
    private var entryHeightKpc: Double = 0.0

    /**
     * "盘外边界"半径（kpc）：原始半径超过它就算**离开星系**，见 [hasLeftDisk]。
     *
     * 在 [enter] 时算好，之后不变 —— 边界是星系的属性，不该随飞行抖动。
     */
    var boundaryRadiusKpc: Double = 0.0
        private set

    /** 模型系里的累计位移（kpc）：从进入点算起，不夹紧 —— 夹紧只作用于**读数**。 */
    private var offsetX: Double = 0.0
    private var offsetY: Double = 0.0
    private var offsetZ: Double = 0.0

    /** 累计方位角（弧度，带符号）：每帧按两段方位向量的夹角累加，跨 ±180° 不会跳。 */
    private var azimuthRadians: Double = 0.0

    /** 上一次烘图用的半径 / 高度（kpc）：[rebakeDue] 的参照。 */
    private var baked: GalacticObserver? = null
    private var spiral = false

    private var minReadRadiusKpc: Double = 0.0
    private var maxReadRadiusKpc: Double = 0.0

    /**
     * 当前观察者；不在星系内时为 `null`。
     *
     * 每次读取都现算（`hypot` + 夹紧），不缓存 —— 缓存一份就要保证两边同步，
     * 而这里每秒只有 6 次（60 fps）调用，算一次是免费的。
     */
    val observer: GalacticObserver?
        get() {
            val id = galaxyId ?: return null
            return GalacticObserver(
                galaxyId = id,
                radiusKpc = currentRadiusKpc(),
                heightKpc = currentHeightKpc(),
                azimuthDegrees = Math.toDegrees(azimuthRadians),
            )
        }

    /**
     * 进入（或重新进入）一个星系：把**当前位置**设为基线。
     *
     * 只在"抵达星系 / 换星系"时调用。同一次抵达里重复调用会把已经飞过的位移清掉，
     * 表现为天图回退到进入点那一张。
     *
     * @param observer 星图落点或存档中的原始半径、高度与方位
     * @param diskRadiusKpc 该星系的盘半径（kpc）：半径读数的夹紧基准
     * @param frame 该星系盘面在天球里的姿态（`GalacticFrame`，由外面看到的极轴反解）
     */
    fun enter(
        observer: GalacticObserver, diskRadiusKpc: Double, frame: GalacticFrame,
        spiral: Boolean = false, boundaryKpc: Double? = null,
    ) {
        this.spiral = spiral
        require(diskRadiusKpc > 0.0) { "盘半径必须为正（现在是 $diskRadiusKpc kpc）" }
        galaxyId = observer.galaxyId
        this.diskRadiusKpc = diskRadiusKpc
        this.frame = frame
        entryRadiusKpc = observer.radiusKpc
        entryHeightKpc = observer.heightKpc
        // 夹紧区间在进入时算好：**进入点本身永远合法**。
        // 配方盘半径最小 6 kpc，而进入点固定 8.15 kpc（太阳位置）—— 拿 1.30×R 当上限
        // 会把进入点直接夹掉，第一张跟随图就与抵达图不在同一个桶里。
        minReadRadiusKpc = MIN_RADIUS_FRACTION * diskRadiusKpc
        maxReadRadiusKpc = (MAX_RADIUS_FRACTION * diskRadiusKpc).coerceAtLeast(observer.radiusKpc)
        // 盘外边界：先按 1.30 × 盘半径；但进入点本身可能已经在 1.30R 之外
        // （配方最小盘半径 6 kpc，进入点固定 8.15 kpc），这时至少要求再往外飞 20%，
        // 否则"刚进星系就判定离开"，天球与离场动画都会在第一帧被触发。
        boundaryRadiusKpc = boundaryKpc ?: maxOf(MAX_RADIUS_FRACTION * diskRadiusKpc,
            observer.radiusKpc * BOUNDARY_ENTRY_MARGIN)
        azimuthRadians = Math.toRadians(observer.azimuthDegrees)
        offsetX = entryRadiusKpc * (cos(azimuthRadians) - 1.0)
        offsetY = 0.0
        offsetZ = entryRadiusKpc * sin(azimuthRadians)
        baked = this.observer
    }

    /** 存档保留未夹紧的盘内位置，读档不重新扩张边界。 */
    val rawObserver: GalacticObserver?
        get() = galaxyId?.let {
            GalacticObserver(it, rawRadiusKpc, entryHeightKpc + offsetY, Math.toDegrees(azimuthRadians))
        }

    fun leave() {
        galaxyId = null
        boundaryRadiusKpc = 0.0
        frame = null
        diskRadiusKpc = 0.0
        entryRadiusKpc = 0.0
        entryHeightKpc = 0.0
        offsetX = 0.0
        offsetY = 0.0
        offsetZ = 0.0
        azimuthRadians = 0.0
        baked = null
        minReadRadiusKpc = 0.0
        maxReadRadiusKpc = 0.0
    }

    /**
     * 推进一帧：把**这一帧飞过的距离**沿天空方向累加进模型系位移。
     *
     * @param deltaLightYears 本帧飞过的里程（光年，**非负**）。不在跃迁中时传 0
     *   （系内巡航天球不该动）；负值按 0 处理，不做"倒着飞会退回去"的假设。
     * @param skyDirection 本帧前进方向在**天球**（Stage 系）里的单位向量。
     *   取船头方向（与前进分量同向）；退化（零向量）时本帧不积分。
     */
    fun advance(deltaLightYears: Double, skyDirection: DoubleVec3) {
        val frame = frame ?: return
        if (!(deltaLightYears > 0.0) || !deltaLightYears.isFinite()) return
        val modelDirection = frame.toModelDirection(skyDirection)
        if (modelDirection.length() < 1e-9) return

        // 方位角是**位移带来的角度变化**，不是位置的角度：先记下位移前的方位向，
        // 位移后用两段方位向的夹角累加。跨 ±180° 时夹角仍然连续，不会翻 2π。
        val previousX = entryRadiusKpc + offsetX
        val previousZ = offsetZ

        val stepKpc = deltaLightYears / LIGHT_YEARS_PER_KPC
        offsetX += modelDirection.x * stepKpc
        offsetY += modelDirection.y * stepKpc
        offsetZ += modelDirection.z * stepKpc

        val nextX = entryRadiusKpc + offsetX
        val nextZ = offsetZ
        // 穿过星系中心（半径 → 0）时方位角没有定义，这一帧不累加
        val previousRadius = hypot(previousX, previousZ)
        val nextRadius = hypot(nextX, nextZ)
        if (previousRadius > MIN_AZIMUTH_RADIUS_KPC && nextRadius > MIN_AZIMUTH_RADIUS_KPC) {
            val cross = previousX * nextZ - previousZ * nextX
            val dot = previousX * nextX + previousZ * nextZ
            if (hypot(cross, dot) > 1e-12) azimuthRadians += atan2(cross, dot)
        } else if (nextRadius > MIN_AZIMUTH_RADIUS_KPC) {
            azimuthRadians = atan2(nextZ, nextX)
        }
    }

    /** 以最敏感的轴计量。螺旋盘在穿过薄盘时的亮度变化更大。 */
    fun distanceTo(point: GalacticObserver): Double {
        val radius = abs(currentRadiusKpc() - point.radiusKpc)
        val height = abs(currentHeightKpc() - point.heightKpc)
        val angle = abs(Math.IEEEremainder(Math.toDegrees(azimuthRadians) - point.azimuthDegrees, 360.0))
        return maxOf(
            radius / (if (spiral) SPIRAL_RADIAL_KPC else RADIAL_REBAKE_THRESHOLD_KPC),
            height / (if (spiral) SPIRAL_HEIGHT_KPC else HEIGHT_REBAKE_THRESHOLD_KPC),
            angle / (if (spiral) SPIRAL_ANGLE_DEGREES else DEFAULT_ANGLE_DEGREES),
        )
    }

    fun rebakeDue(): Boolean = baked?.let { distanceTo(it) >= 1.0 - 1e-9 } ?: false

    fun markBaked(point: GalacticObserver? = observer) {
        if (point != null && point.galaxyId == galaxyId) baked = point
    }

    fun bucketKey(): String? {
        val id = galaxyId ?: return null
        return bucketKeyOf(id, currentRadiusKpc(), currentHeightKpc(), Math.toDegrees(azimuthRadians))
    }

    /**
     * **未夹紧**的当前半径（kpc）：飞出盘外时继续增长。
     *
     * 与 [observer] 的 `radiusKpc` 的区别只在盘外：读数是夹到
     * `max(1.30 × 盘半径, 进入点)` 的（天图在盘外没有意义），
     * 而这里保留真实值 —— "离开星系"这件事必须能被判定，
     * 夹紧之后它就永远不比边界大。
     */
    val rawRadiusKpc: Double
        get() = if (!isTracking) 0.0 else currentRawRadiusKpc()

    /**
     * 是否已飞出**盘外边界**（[boundaryRadiusKpc]）。
     *
     * 这是需求 1b 的**产品触发条件**（第二条）：层级 `galaxyId` 该不该清空，
     * 由"真的飞到盘外"决定，而不是由某个 UI 动作决定。
     * 只读、纯判定，不修改任何状态 —— 清层级由 `FlightSession.crossGalaxyBoundary()` 做。
     *
     * 判据用**未夹紧**半径（见 [rawRadiusKpc]）：用夹紧后的读数永远判不出来。
     */
    fun hasLeftDisk(): Boolean = isTracking && rawRadiusKpc > boundaryRadiusKpc

    /** 一行状态（日志 `SKY-FOLLOW` 用）：没有跟踪时给"未追踪"。 */
    fun statusText(): String {
        val observer = observer ?: return "未追踪"
        return "星系=${observer.galaxyId} 半径=%.3f kpc 高度=%.3f kpc 方位=%.1f° 桶=%s".format(
            observer.radiusKpc,
            observer.heightKpc,
            observer.azimuthDegrees,
            bucketKey() ?: "-",
        )
    }

    /** 未夹紧的半径（kpc）：径向位移 + 基线半径，可能超出盘外。 */
    private fun currentRawRadiusKpc(): Double = hypot(entryRadiusKpc + offsetX, offsetZ)

    /** 夹紧后的半径（kpc）：`[0.25, 1.30] × 盘半径`，但上限不低于进入点（见 `enter`）。 */
    private fun currentRadiusKpc(): Double {
        if (!isTracking) return 0.0
        return currentRawRadiusKpc().coerceIn(minReadRadiusKpc, maxReadRadiusKpc)
    }

    /**
     * 当前高度（kpc）：基线高度 + 纵向位移，夹到 [MAX_READ_HEIGHT_KPC]。
     *
     * ## 为什么必须夹
     *
     * 实测 2026-11-15（模拟器，星系档 1.89e17 km/s）：船头朝下飞 4 s，
     * 高度读数到 −3.8×10⁵ kpc，而高度桶每帧跨几百个 —— 表现是**每帧排一次烘焙**
     * （`SKY-FOLLOW: 越过阈值` 一帧十条），缓存与烘焙线程被彻底打满。
     * 物理上盘外 4 kpc 以上只剩晕（亮度低 3 个数量级），天图已无意义，
     * 夹紧后读数收敛，桶号也就收敛了。
     */
    private fun currentHeightKpc(): Double =
        (entryHeightKpc + offsetY).coerceIn(-MAX_READ_HEIGHT_KPC, MAX_READ_HEIGHT_KPC)

    companion object {

        /** 1 kpc 合多少光年（1 pc = 3.26156 ly）。 */
        const val LIGHT_YEARS_PER_KPC: Double = 3261.56

        /** 椭圆等较平缓的盘面使用原间距。旋涡盘在穿越薄盘时需要更小的步长。 */
        const val RADIAL_REBAKE_THRESHOLD_KPC: Double = 0.30
        const val HEIGHT_REBAKE_THRESHOLD_KPC: Double = 0.40
        private const val SPIRAL_RADIAL_KPC = 0.15
        private const val SPIRAL_HEIGHT_KPC = 0.10
        private const val SPIRAL_ANGLE_DEGREES = 5.0
        private const val DEFAULT_ANGLE_DEGREES = 10.0

        /** 半径读数下限占盘半径的比例：再往里就贴核球，公式退化。 */
        const val MIN_RADIUS_FRACTION: Double = 0.25

        /** 半径读数上限占盘半径的比例：再往外就飞出盘，天图已经没有意义。 */
        const val MAX_RADIUS_FRACTION: Double = 1.30

        /**
         * 盘外边界的最小余量（相对**进入点**半径的倍数）。
         *
         * 为什么需要它：配方盘半径最小 6 kpc，而进入点固定 8.15 kpc ——
         * 对这种小星系，进入点已经在 `1.30 × 盘半径 = 7.8 kpc` 之外。
         * 若边界只按 `1.30R` 算，飞船在抵达那一帧就会被判"已离开星系"
         * （天球切虚空 + 离场动画立刻开始），显然是错的。
         * 取 1.20 的意思是"至少比进入点再往外 20%"，与"飞出盘面"的意图一致。
         */
        const val BOUNDARY_ENTRY_MARGIN: Double = 1.20

        /**
         * 高度读数的夹紧上限（kpc，正负对称）。
         *
         * 4.2 = 子项目积分器的步进层半高（`InteriorGalaxySky.SLAB_HALF_HEIGHT_KPC` = 4 kpc）
         * 再加 5% 余量。超出这一层只剩低 3 个数量级的晕，天图看不出差别；
         * 不夹的话高速纵向飞行会让高度桶每帧跳几百个，把烘焙线程打满。
         * 与盘半径**无关**：步进层半高是固定值，不是 `× 盘半径`。
         */
        const val MAX_READ_HEIGHT_KPC: Double = 4.2

        // 缓存格细于触发阈值。烘焙和命名用同一格点，折返重用时也有确定的采样位置。
        fun samplePoint(id: String, radius: Double, height: Double, angle: Double) = GalacticObserver(
            id, (radius * 100).roundToInt().coerceAtLeast(1) / 100.0,
            (height * 100).roundToInt() / 100.0,
            ((angle % 360.0) * 4).roundToInt().mod(1440) / 4.0,
        )

        fun bucketKeyOf(galaxyId: String, radiusKpc: Double, heightKpc: Double, angle: Double = 0.0): String =
            keyOf(samplePoint(galaxyId, radiusKpc, heightKpc, angle))

        fun keyOf(point: GalacticObserver): String =
            "${point.galaxyId}|r${point.radiusKpc}|h${point.heightKpc}|a${point.azimuthDegrees}"

        private const val MIN_AZIMUTH_RADIUS_KPC: Double = 1e-6
    }
}
