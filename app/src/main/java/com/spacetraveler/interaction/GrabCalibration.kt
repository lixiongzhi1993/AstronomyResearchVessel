package com.spacetraveler.interaction

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs

/**
 * 握持标点用的房间平移（米，Stage 坐标）。
 *
 * 玩家用食指点中模型上预先算好的顶点时，追踪到的食指尖与这个顶点的差就是
 * 「手部追踪原点相对实体坐标」的房间向量。之后判定把追踪点减去这份平移，
 * 让视觉上贴着模型的手落进壳里。
 *
 * 平移**不跟物体偏航转**：壳自己已经随实体旋转，再把房间向量转进局部坐标，
 * 物体一转 90° 抓握区就会甩开大约两倍偏移。未标过的部位平移是 0，壳保持原样。
 *
 * 每个部位一份，因为没标过的部位必须留在现在的壳上；八点收得拢才写入。
 */
class GrabPointCorrection {

    /** 部位 id → 房间平移（米）。没有条目 = 不平移。 */
    private val shifts = HashMap<String, Vec3>()

    /**
     * 这个部位已经采用的房间平移（米）。
     *
     * @param partId 部位 id（[GrabCatalog]）
     * @return 已采用的平移；没标过是 [Vec3.ZERO]
     */
    fun shiftOf(partId: String): Vec3 = shifts[partId] ?: Vec3.ZERO

    /**
     * 把追踪点换到与实体同一套数字里。
     *
     * @param partId 正在判定的部位；不同部位可以有不同平移
     * @param trackedM 追踪给出的手点（米，未做房间修正）
     * @return `tracked − shift`；没标过时原样返回
     */
    fun adjusted(partId: String, trackedM: Vec3): Vec3 = trackedM - shiftOf(partId)

    /**
     * 采用一份新的房间平移（覆盖该部位的旧值）。
     *
     * @param partId 部位 id
     * @param shiftM 房间平移（米）：食指尖减顶点的平均
     */
    fun set(partId: String, shiftM: Vec3) {
        shifts[partId] = shiftM
    }

    /**
     * 读出全部已采用的平移（存档用）。
     *
     * @return 部位 id → 平移（米）；调用方改这张表不会写回本对象
     */
    fun export(): Map<String, Vec3> = shifts.toMap()

    /**
     * 用存档覆盖内存（启动时调用一次）。
     *
     * @param saved 部位 id → 平移（米）
     */
    fun import(saved: Map<String, Vec3>) {
        shifts.clear()
        shifts.putAll(saved)
    }
}

/**
 * 标点认的手势：食指伸直、中指 / 无名指 / 小指收拢、拇指张开。
 *
 * 与剑指（食指 + 中指一起伸）分开，避免标点时被划页手势抢走。
 * 比例阈值与 [com.spacetraveler.avatar.gesture.HandGestureClassifier] 同一套：
 * 伸直 ≥ 1.10、蜷曲 ≤ 0.92、拇指张开 ≥ 0.65。尺度是掌心到中指近节的距离，
 * 夹在 4–18 cm，避免手离相机太近时比例失真。
 *
 * 这里只看指尖到掌心的距离比，不看关节弯曲角：这只手势里伸直指和蜷曲指的
 * 比例差了一大截，距离比已经分得开。
 */
object GrabCalibrationGesture {

    /** 伸直：指尖到掌心 ≥ 尺度的这个倍数（与手势分类器一致）。 */
    const val EXTENDED_CURL_RATIO: Float = 1.10f

    /** 蜷曲：指尖到掌心 ≤ 尺度的这个倍数。 */
    const val CURLED_CURL_RATIO: Float = 0.92f

    /** 拇指张开：拇指尖到食指近节 ≥ 尺度的这个倍数。 */
    const val THUMB_EXTENDED_MIN_BASE_RATIO: Float = 0.65f

    /** 尺度下限（米）：再近就当这帧关节不可信。 */
    const val SCALE_MIN_M: Float = 0.04f

    /** 尺度上限（米）：再远就当这帧关节不可信。 */
    const val SCALE_MAX_M: Float = 0.18f

    /**
     * 这帧手是不是标点手势。
     *
     * @param frame 一只手的关节；缺掌心 / 指尖时返回 `false`（不要猜）
     */
    fun matches(frame: HandFrame): Boolean {
        val palm = frame.joints[HandJointKind.PALM]?.positionM ?: return false
        val middleProximal = frame.joints[HandJointKind.MIDDLE_PROXIMAL]?.positionM ?: return false
        val scale = (middleProximal - palm).length().coerceIn(SCALE_MIN_M, SCALE_MAX_M)
        val indexTip = tip(frame, HandJointKind.INDEX_TIP) ?: return false
        if ((indexTip - palm).length() / scale < EXTENDED_CURL_RATIO) return false
        for (kind in CURLED_TIPS) {
            val point = tip(frame, kind) ?: return false
            if ((point - palm).length() / scale > CURLED_CURL_RATIO) return false
        }
        val thumb = tip(frame, HandJointKind.THUMB_TIP) ?: return false
        val indexProximal = tip(frame, HandJointKind.INDEX_PROXIMAL) ?: return false
        return (thumb - indexProximal).length() / scale >= THUMB_EXTENDED_MIN_BASE_RATIO
    }

    /**
     * 食指尖（米，与关节同一套坐标）。
     *
     * @param frame 一只手
     * @return 食指尖；这帧没有这个关节时 `null`
     */
    fun indexTipM(frame: HandFrame): Vec3? = tip(frame, HandJointKind.INDEX_TIP)

    /** 取一个关节的位置；没有这个关节时 `null`。 */
    private fun tip(frame: HandFrame, kind: HandJointKind): Vec3? = frame.joints[kind]?.positionM

    /** 必须收拢的三指。 */
    private val CURLED_TIPS: List<HandJointKind> =
        listOf(HandJointKind.MIDDLE_TIP, HandJointKind.RING_TIP, HandJointKind.LITTLE_TIP)
}

/**
 * 八个偏差收成一个房间平移的结果。
 *
 * 收得拢（最大偏离 ≤ [CLUSTER_TOLERANCE_M]）才采用平均；散开说明误差不是纯平移，
 * 这次不改该部位的壳。
 */
sealed interface GrabCalibrationFit {

    /** 八点收在容差内。 [shiftM] 是房间平移（米），[spreadM] 是离平均最远的那点（米）。 */
    data class Applied(val shiftM: Vec3, val spreadM: Float) : GrabCalibrationFit

    /** 八点散开，不采用。 [spreadM] 是离平均最远的那点（米）。 */
    data class Rejected(val spreadM: Float) : GrabCalibrationFit
}

/**
 * 把八个「食指尖 − 顶点」收成一个平移。
 *
 * @param deltasM 每个顶点的偏差（米，食指尖减该顶点）；必须正好 8 个
 * @param toleranceM 收拢容差（米）：离平均超过它就判成不是纯平移
 * @return 不满 8 个时按散开拒绝（spread 为无穷），避免半套数据写进抓握
 */
fun fitGrabCalibration(deltasM: List<Vec3>, toleranceM: Float = CLUSTER_TOLERANCE_M): GrabCalibrationFit {
    if (deltasM.size != CORNER_COUNT) {
        return GrabCalibrationFit.Rejected(Float.POSITIVE_INFINITY)
    }
    val mean = deltasM.fold(Vec3.ZERO) { acc, delta -> acc + delta } * (1f / deltasM.size.toFloat())
    val spread = deltasM.maxOf { (it - mean).length() }
    return if (spread <= toleranceM) {
        GrabCalibrationFit.Applied(mean, spread)
    } else {
        GrabCalibrationFit.Rejected(spread)
    }
}

/** 八点必须收在这个半径里才当成同一个房间平移（米）。2 cm：比指尖点偏的手抖大，比「明显不是平移」小。 */
const val CLUSTER_TOLERANCE_M: Float = 0.02f

/**
 * 握持标点**存储口径**的版本号。
 *
 * 存的是「食指尖 − 顶点」的平移，两端必须在**同一个坐标空间**里取，否则这个平移会把
 * 两个空间之间的差也一起吸进去。2026-12-09 之前座舱三件套的根用设计值（Stage 口径的
 * x/z）配 content 口径的地板高度，手部又在 content 口径 —— 那时候标出来的平移可能含
 * 一份 0.256 m 的空间差补偿。两端口径统一之后，这份补偿会变成**双倍偏差**。
 *
 * 所以旧数据一律作废重标，不做数值迁移：旧平移到底含不含补偿、含多少，事后无法判断。
 * 改动这里等于让所有人重标一次，只在口径真的变了时才动。
 */
const val GRAB_CALIBRATION_SPACE_VERSION: Int = 1

/**
 * 旧标定是否必须丢掉。
 *
 * @param savedVersion 偏好里记下的口径版本；`null` = 这一份偏好是带版本号之前写的
 * @param hasEntries 偏好里还有没有部位条目（有 = 真的标过）
 * @return `true` = 清掉这份偏好、让用户重标
 */
fun shouldDiscardGrabCalibration(savedVersion: Int?, hasEntries: Boolean): Boolean =
    when (savedVersion) {
        // 带版本号之前写的：只要有数据，就不知道它是在哪个口径下标的
        null -> hasEntries
        else -> savedVersion != GRAB_CALIBRATION_SPACE_VERSION
    }

/** 一个抓握区的顶点数。底面四角再顶面四角。 */
const val CORNER_COUNT: Int = 8

/** 手势要停稳这么久才算点中（秒）。松手之前不会接着点下一个，避免按住一次连吞八点。 */
const val CALIBRATION_HOLD_SECONDS: Float = 0.30f

/**
 * 一次标点的进度。
 *
 * 变绿只认手势停稳，**不**看食指离数字顶点有多近——那个距离测试被同一个错位挡住，
 * 用它当门槛会让人永远点不中。
 */
class GrabCalibrationSession {

    /** 已经变绿的顶点数（0..8）。 */
    var captured: Int = 0
        private set

    /** 手势必须先松开才能点下一个。按住不放只算当前这一个点。 */
    private var armed: Boolean = true

    /** 当前这一下已经停稳的秒数。松开就清零。 */
    private var holdSeconds: Float = 0f

    /** 已采集的偏差（食指尖 − 顶点，米）。满 8 个才拟合。 */
    private val deltas = ArrayList<Vec3>(CORNER_COUNT)

    /** 最近一次拟合；还在点的时候是 [GrabCalibrationFit] 之外的空。 */
    var fit: GrabCalibrationFit? = null
        private set

    /** 清空进度，准备标另一件（或把这一件重标一遍）。已写入的房间平移不在这里清。 */
    fun reset() {
        captured = 0
        armed = true
        holdSeconds = 0f
        deltas.clear()
        fit = null
    }

    /**
     * 推进一帧。
     *
     * @param deltaSeconds 距上一帧的秒数；超过 0.1 s 的按 0.1 s 算，避免卡顿一帧就把点吞掉
     * @param gestureHeld 这帧标点手势是否成立
     * @param cornerM 当前待点的顶点（米）；物体还没放出来时 `null`，这一帧不计
     * @param tipM 食指尖（米）；手势成立但没有食指尖时不计
     * @return 这一帧有没有新变绿、以及满八点后的拟合（没满是 `null`）
     */
    fun advance(
        deltaSeconds: Float,
        gestureHeld: Boolean,
        cornerM: Vec3?,
        tipM: Vec3?,
    ): GrabCalibrationStep {
        if (captured >= CORNER_COUNT) {
            return GrabCalibrationStep(justCaptured = false, fit = fit)
        }
        if (!gestureHeld || cornerM == null || tipM == null) {
            armed = true
            holdSeconds = 0f
            return GrabCalibrationStep(justCaptured = false, fit = null)
        }
        if (!armed) {
            return GrabCalibrationStep(justCaptured = false, fit = null)
        }
        holdSeconds += deltaSeconds.coerceIn(0f, MAX_HOLD_STEP_SECONDS)
        if (holdSeconds < CALIBRATION_HOLD_SECONDS) {
            return GrabCalibrationStep(justCaptured = false, fit = null)
        }
        deltas += tipM - cornerM
        captured += 1
        armed = false
        holdSeconds = 0f
        val fitted = if (captured == CORNER_COUNT) fitGrabCalibration(deltas) else null
        fit = fitted
        return GrabCalibrationStep(justCaptured = true, fit = fitted)
    }
}

/**
 * 标点会话推进一帧的结果。
 *
 * @param justCaptured 这一帧有一个顶点刚变绿（调用方用来改提示，不要每帧刷）
 * @param fit 满八点时的拟合；还没满是 `null`
 */
data class GrabCalibrationStep(
    val justCaptured: Boolean,
    val fit: GrabCalibrationFit?,
)

/** 单帧最多累加这么多秒，避免掉帧后一次跨过 0.3 s 的确认。 */
private const val MAX_HOLD_STEP_SECONDS: Float = 0.10f

/**
 * 给玩家看的标点提示（中文，与日志同一口径）。
 *
 * 设置页直接显示这些句子。变绿的条件写在句子里，避免人去凑「指尖要离点多近」。
 */
object GrabCalibrationTexts {

    /**
     * 还没放出来。
     *
     * @return 提示句
     */
    fun missing(): String = "这件还没放出来，先召唤或装上它再标点"

    /**
     * 正在点第几个（从 0 起）。
     *
     * @param captured 已经变绿的个数
     */
    fun prompt(captured: Int): String =
        "第 ${captured + 1}/$CORNER_COUNT 个顶点：食指竖起，其余三指收拢，拇指张开，停稳 0.3 秒。变绿只认这个手势。"

    /**
     * 八点收拢，已采用。
     *
     * @param shiftM 房间平移（米）
     * @param spreadM 最大偏离（米）
     */
    fun applied(shiftM: Vec3, spreadM: Float): String =
        "八点收在 ${cm(spreadM)} cm 内，已采用房间平移 (${cm(shiftM.x)}, ${cm(shiftM.y)}, ${cm(shiftM.z)}) cm"

    /**
     * 八点散开，不改抓握。
     *
     * @param spreadM 最大偏离（米）
     */
    fun rejected(spreadM: Float): String =
        "八点散开（最大 ${cm(spreadM)} cm），不是单一平移，这次不改抓握"

    /** 米转厘米，保留一位小数。 */
    private fun cm(meters: Float): String = "%.1f".format(meters * 100f)
}

/**
 * 标点用的局部长方体（实体局部坐标，米）。
 *
 * 自锁定取底座网格的整盒，不再用比底座更矮的旧壳。推杆即时抓握是**两只握把包进一个盒**
 * （八个点，不是十六个）。中心与半尺寸写在这里，世界顶点由实体的位置和姿态再算。
 */
object GrabCalibrationBoxes {

    /**
     * 局部盒：中心与半尺寸都在实体根的局部坐标里（米）。
     *
     * @param centerM 盒心（局部米）
     * @param halfM 三个半尺寸（局部米）
     */
    data class LocalBox(val centerM: Vec3, val halfM: Vec3)

    /** 天体唱片机中心乐器的半尺寸（米）：核心球半径 0.10，八点是这个球的外接立方体角。 */
    const val MUSIC_BOX_HALF_M: Float = 0.10f

    /** 锚点模型标点盒的半尺寸（米）：与 [com.spacetraveler.navsphere.NavAnchorHandGrab] 的 0.12 m 球一致。 */
    const val NAV_ANCHOR_HALF_M: Float = 0.12f

    /**
     * 座舱件与平板的局部盒。
     *
     * 舷窗 / 星图桌 / 传送门的尺寸跟着现场壳走，不在这里写死。
     * 唱片机与锚点的盒心在世界里，半尺寸用上面两个常量，由调用方摆到物体中心。
     *
     * @param partId 部位 id
     * @return 局部盒；这个 id 不在固定盒表里时 `null`
     */
    fun of(partId: String): LocalBox? =
        when (partId) {
            // 摇杆底座网格 Y 只到 0.086 m。旧壳半高 0.060、心在 0.060，盒子比底座高一截。
            GrabCatalog.joystick.id ->
                LocalBox(Vec3(0f, 0.043f, 0f), Vec3(0.102f, 0.043f, 0.098f))
            // 握把网格：X ±0.023，Y 0.086..0.290，Z −0.046..+0.054。
            GrabCatalog.joystickLever.id ->
                LocalBox(Vec3(0f, 0.188f, 0.004f), Vec3(0.023f, 0.102f, 0.050f))
            // 推杆底座网格 Y 0..0.054。
            GrabCatalog.throttle.id ->
                LocalBox(Vec3(0f, 0.027f, 0f), Vec3(0.1635f, 0.027f, 0.134f))
            // 两只握把（x = ±0.062，半尺寸 0.025×0.059×0.075，心高 0.117）包成一个盒。
            GrabCatalog.throttleLever.id ->
                LocalBox(Vec3(0f, 0.117f, 0f), Vec3(0.087f, 0.059f, 0.075f))
            // 仪表台：局部 0.552×0.320×1.000 × CONSOLE_SCALE / 2，跟装配共用包络。
            // 不预转 −90°：根实体的四元数会转。
            GrabCatalog.console.id ->
                LocalBox(
                    Vec3(0f, com.spacetraveler.cockpit.CockpitLayout.CONSOLE_LIFT_M, 0f),
                    requireNotNull(com.spacetraveler.cockpit.CockpitGrabEnvelope.envelopeHalfExtentsM(GrabCatalog.console.id)),
                )
            // 平板背板半尺寸，与 TabletGrab.HALF_* 一致（背板原点即盒心）。
            GrabCatalog.tablet.id ->
                LocalBox(Vec3.ZERO, Vec3(0.312f, 0.216f, 0.006f))
            else -> null
        }
}

/**
 * 局部盒的八个世界顶点。
 *
 * 顺序：底面四角（局部 −Y）再顶面四角；每一圈是 −X−Z、+X−Z、+X+Z、−X+Z。
 * 世界点 = 原点 + 姿态 ×（局部中心 + 符号 × 半尺寸）。姿态是局部 → 世界。
 *
 * @param centerLocalM 盒心（局部米）
 * @param halfM 半尺寸（局部米，分量都为正）
 * @param originM 实体根位置（米，Stage）
 * @param rotation 实体根姿态（局部 → 世界）
 * @return 正好 8 个点
 */
fun grabBoxCorners(
    centerLocalM: Vec3,
    halfM: Vec3,
    originM: Vec3,
    rotation: FlightQuat,
): List<Vec3> {
    val corners = ArrayList<Vec3>(CORNER_COUNT)
    for (upSign in floatArrayOf(-1f, 1f)) {
        for ((rightSign, forwardSign) in CORNER_RING) {
            val local =
                Vec3(
                    centerLocalM.x + rightSign * halfM.x,
                    centerLocalM.y + upSign * halfM.y,
                    centerLocalM.z + forwardSign * halfM.z,
                )
            corners += originM + rotation.rotate(local)
        }
    }
    return corners
}

/** 一圈四角的（右, 前）符号。底面和顶面各用一次。 */
private val CORNER_RING: List<Pair<Float, Float>> =
    listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)

/**
 * 现场壳的八个标点。
 *
 * 单个有朝向的长方体用它自己的八个角（转过的窗不要收成轴对齐盒，点会离开窗角）。
 * 多段壳（窗框、桌、门）收成包住全部子壳的一个轴对齐盒，仍然是八个点。
 *
 * @return 八个点；壳是空复合时返回空表
 */
fun GrabShell.calibrationCorners(): List<Vec3> =
    when (this) {
        is GrabShell.Box -> orientedBoxCorners()
        is GrabShell.Sphere -> axisBoxCorners(centerM, Vec3(radiusM, radiusM, radiusM))
        is GrabShell.Capsule -> capsuleCorners()
        is GrabShell.Cylinder -> cylinderCorners()
        is GrabShell.Compound ->
            when {
                shells.isEmpty() -> emptyList()
                shells.size == 1 -> shells[0].calibrationCorners()
                else -> axisAlignedCorners(shells.flatMap { it.calibrationCorners() })
            }
    }

/** 有朝向长方体的八个角（底面再顶面）。 */
private fun GrabShell.Box.orientedBoxCorners(): List<Vec3> {
    val corners = ArrayList<Vec3>(CORNER_COUNT)
    for (upSign in floatArrayOf(-1f, 1f)) {
        for ((rightSign, forwardSign) in CORNER_RING) {
            corners +=
                centerM +
                    rightAxis * (rightSign * halfExtentsM.x) +
                    upAxis * (upSign * halfExtentsM.y) +
                    forwardAxis * (forwardSign * halfExtentsM.z)
        }
    }
    return corners
}

/** 胶囊的外接轴对齐盒。 */
private fun GrabShell.Capsule.capsuleCorners(): List<Vec3> {
    val minX = minOf(aM.x, bM.x) - radiusM
    val minY = minOf(aM.y, bM.y) - radiusM
    val minZ = minOf(aM.z, bM.z) - radiusM
    val maxX = maxOf(aM.x, bM.x) + radiusM
    val maxY = maxOf(aM.y, bM.y) + radiusM
    val maxZ = maxOf(aM.z, bM.z) + radiusM
    return boundsCorners(minX, minY, minZ, maxX, maxY, maxZ)
}

/** 圆柱的外接盒：轴线当局部上方向，半径是另外两轴的半尺寸。 */
private fun GrabShell.Cylinder.cylinderCorners(): List<Vec3> {
    val axis = if (axisM.length() < 1e-4f) Vec3.UP else axisM.normalized()
    val helper = if (abs(axis.y) < 0.9f) Vec3.UP else Vec3(1f, 0f, 0f)
    val right = Vec3.cross(helper, axis).normalized()
    val forward = Vec3.cross(axis, right).normalized()
    return GrabShell.Box(
        centerM = centerM,
        rightAxis = right,
        upAxis = axis,
        forwardAxis = forward,
        halfExtentsM = Vec3(radiusM, halfHeightM, radiusM),
    ).orientedBoxCorners()
}

/** 轴对齐盒的八个角。 */
private fun axisBoxCorners(centerM: Vec3, halfM: Vec3): List<Vec3> =
    grabBoxCorners(Vec3.ZERO, halfM, centerM, FlightQuat.IDENTITY)

/** 一组点的轴对齐外接盒的八个角。空表返回空表。 */
private fun axisAlignedCorners(points: List<Vec3>): List<Vec3> {
    if (points.isEmpty()) return emptyList()
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var minZ = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var maxZ = Float.NEGATIVE_INFINITY
    for (point in points) {
        minX = minOf(minX, point.x)
        minY = minOf(minY, point.y)
        minZ = minOf(minZ, point.z)
        maxX = maxOf(maxX, point.x)
        maxY = maxOf(maxY, point.y)
        maxZ = maxOf(maxZ, point.z)
    }
    return boundsCorners(minX, minY, minZ, maxX, maxY, maxZ)
}

/** 由最小角和最大角得到八个顶点（底面再顶面）。 */
private fun boundsCorners(
    minX: Float,
    minY: Float,
    minZ: Float,
    maxX: Float,
    maxY: Float,
    maxZ: Float,
): List<Vec3> {
    val center = Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
    val half = Vec3((maxX - minX) * 0.5f, (maxY - minY) * 0.5f, (maxZ - minZ) * 0.5f)
    return axisBoxCorners(center, half)
}
