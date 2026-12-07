package com.spacetraveler.avatar

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 一条"肩 → 肘 → 腕"刚性手臂链的**静止尺寸**（纯数据，模型空间，米）。
 *
 * ## 为什么需要它
 *
 * 平台**写骨骼关节不出画**（`docs/knowledge-base/pico-emulator/06-api-surface.md` §7.5），
 * 所以第一人称的手臂只能是三块 `skins = 0` 的刚性网格（同文 §7.5.1：普通节点写旋转会出画）。
 * 三块之间的连接由这里的两段长度与两条静止方向唯一决定 —— 它们是 GLB 里烘死的节点平移：
 *
 * ```
 * 上臂节点.translation = 肩             => 肩位置
 * 前臂节点.translation = 肘 − 肩        => 上臂长度 + 静止方向
 * 手节点.translation   = 腕 − 肘        => 前臂长度 + 静止方向
 * ```
 *
 * 运行时从节点回读（[com.spacetraveler.avatar.adapter.AvatarRigEntity.load] 里读一次），
 * 不写进 Kotlin 常量：换资产（换成 Shibu / 玩家上传的 VRM）时这些数字必须跟着资产走。
 *
 * @param shoulderM 肩关节位置（模型空间，米）—— 上臂绕它转，它**不动**
 * @param upperArmLengthM 肩 → 肘长度（米）
 * @param forearmLengthM 肘 → 腕长度（米）
 * @param restUpperArmDirection 静止时肩 → 肘的单位方向（模型空间）
 * @param restForearmDirection 静止时肘 → 腕的单位方向（模型空间）
 */
data class ArmChainGeometry(
    val shoulderM: Vec3,
    val upperArmLengthM: Float,
    val forearmLengthM: Float,
    val restUpperArmDirection: Vec3,
    val restForearmDirection: Vec3,
) {
    /** 手臂完全伸直时的可达距离（米）。 */
    val reachM: Float get() = upperArmLengthM + forearmLengthM

    /** 手贴到肩上时肘到腕的最小距离（米）= |上臂 − 前臂|。 */
    val minimumReachM: Float get() = abs(upperArmLengthM - forearmLengthM)

    /** 这三个量是否可用于求解（NaN、零长都会让 IK 除零）。 */
    fun isUsable(): Boolean =
        upperArmLengthM.isFinite() && forearmLengthM.isFinite() &&
            upperArmLengthM > MIN_SEGMENT_M && forearmLengthM > MIN_SEGMENT_M &&
            restUpperArmDirection.length() > MIN_DIRECTION_LENGTH &&
            restForearmDirection.length() > MIN_DIRECTION_LENGTH

    private companion object {
        /** 单段长度下限（米）：比 1 mm 还短说明节点平移没读到，必须走降级。 */
        const val MIN_SEGMENT_M = 0.001f

        /** 静止方向长度下限：单位向量应接近 1，这里只挡"零向量"。 */
        const val MIN_DIRECTION_LENGTH = 1e-4f
    }
}

/**
 * 一次求解的结果：三个节点的**局部旋转**与两个关节点实际落到的位置（模型空间，米）。
 *
 * 三个旋转都是**相对于父节点的绝对局部旋转**（不是增量），可以直接写进 `TransformComponent`：
 *
 * ```
 * 上臂（父 = 模型根）：upperRotation
 * 前臂（父 = 上臂）  ：forearmRotation
 * 手  （父 = 前臂）  ：handRotation
 * ```
 *
 * @param clamped 目标超出了手臂可达范围（被夹到边界）；调用方可以用来打日志
 */
data class ArmChainPose(
    val upperRotation: FlightQuat,
    val forearmRotation: FlightQuat,
    val handRotation: FlightQuat,
    val elbowM: Vec3,
    val wristM: Vec3,
    val clamped: Boolean,
)

/**
 * 两骨 IK：给定"手腕要落在哪、手要朝哪"，算出上臂 / 前臂 / 手三块刚性网格的旋转。
 *
 * ## 为什么是"两骨"而不是"三骨"
 *
 * 手腕位置由肩→肘→腕两段决定，手的姿态**不再影响手腕位置**（手绕腕转），所以只有两段要解。
 * 解出来之后手的旋转直接用数据给的姿态 ⇒ "手部骨骼绑定 VR 手映射数据"这条要求成立，
 * 同时腕点永远落在前臂末端 ⇒ "胳膊和手两处连接正确"这条要求成立。
 *
 * ## 侧向（肘朝哪弯）
 *
 * 用**静止姿势的肘方向**投影到"肩→目标"的垂直平面上当弯曲方向：人的肘本来就不会随便翻转，
 * 用静止方向当极点（pole）能让抬手 / 放手的肘轨迹与真手臂一致，也天然避免"肘反关节"。
 *
 * ## 够不着怎么办
 *
 * 夹到可达边界（[ArmChainPose.clamped] = true），**手落在链的末端**而不是数据给的位置。
 * 这条取舍是用户明确要求的："确保胳膊和手两处连接正确即可" —— 宁可手差几厘米，
 * 也不要手臂末端与手之间裂开一个洞。
 *
 * @see ArmChainGeometry
 */
object ArmChainSolver {

    /**
     * 可达距离的使用比例。
     *
     * 0.999：完全伸直（cos = 1）时 `sin` 为 0，肘位置由 0/0 的极限决定，数值上会抖；
     * 留 0.1% 的余量让手臂永远有一点点弯，肘的方向始终有定义。
     */
    const val REACH_FRACTION: Float = 0.999f

    /** 长度 / 方向比较用的数值容差（米 / 单位向量）。 */
    private const val EPSILON = 1e-5f

    /**
     * 求解一次。
     *
     * @param geometry 静止尺寸（节点平移回读）
     * @param wristTargetM 手腕目标位置（**模型空间**，米）
     * @param handRotation 手的期望姿态（**模型空间**，局部 → 模型；不必预先归一化）
     * @return 三个局部旋转与实际落点；几何不可用时返回 `null`（调用方保持静止姿势）
     */
    fun solve(geometry: ArmChainGeometry, wristTargetM: Vec3, handRotation: FlightQuat): ArmChainPose? {
        if (!geometry.isUsable()) return null
        if (!wristTargetM.isFiniteComponents()) return null

        val shoulder = geometry.shoulderM
        val upperLength = geometry.upperArmLengthM
        val forearmLength = geometry.forearmLengthM
        val reach = geometry.reachM
        val limitMax = reach * REACH_FRACTION
        val limitMin = geometry.minimumReachM + EPSILON

        var offset = wristTargetM - shoulder
        var distance = offset.length()
        var clamped = false
        if (distance < EPSILON) {
            // 目标正好在肩上：方向没有定义，按"上臂方向"取一个最短可达点
            offset = geometry.restUpperArmDirection.normalized() * limitMin
            distance = offset.length()
            clamped = true
        }
        if (distance > limitMax) {
            offset = offset.normalized() * limitMax
            distance = limitMax
            clamped = true
        } else if (distance < limitMin) {
            offset = offset.normalized() * limitMin
            distance = limitMin
            clamped = true
        }

        val axis = offset / distance
        val bend = bendDirection(axis, geometry.restUpperArmDirection)
        val wrist = shoulder + offset

        // 余弦定理：上臂与"肩→腕"的夹角
        val cosine = ((upperLength * upperLength + distance * distance - forearmLength * forearmLength) /
            (2f * upperLength * distance)).coerceIn(-1f, 1f)
        val sine = sqrt(max(0f, 1f - cosine * cosine))
        val elbow = shoulder + (axis * cosine + bend * sine) * upperLength

        val upperDirection = (elbow - shoulder).normalized()
        val forearmDirection = (wrist - elbow).normalized()
        val upperRotation = FlightQuat.aligning(geometry.restUpperArmDirection, upperDirection)
        val forearmWorld = FlightQuat.aligning(geometry.restForearmDirection, forearmDirection)
        val handWorld = handRotation.normalized()
        return ArmChainPose(
            upperRotation = upperRotation,
            forearmRotation = (upperRotation.conjugate() * forearmWorld).normalized(),
            handRotation = (forearmWorld.conjugate() * handWorld).normalized(),
            elbowM = elbow,
            wristM = wrist,
            clamped = clamped,
        )
    }

    /**
     * 弯曲方向（单位向量，垂直于 [axis]）：静止上臂方向在"垂直于 axis 的平面"上的投影。
     *
     * 退化（静止方向与 axis 平行 ⇒ 投影长度 0）时依次退到"向下""向右"，
     * 保证任何输入都能算出唯一的肘位置，不会因为方向没定义而抖成 NaN。
     *
     * @param axis 肩 → 腕的单位方向
     * @param restDirection 静止上臂方向（不必单位化）
     */
    private fun bendDirection(axis: Vec3, restDirection: Vec3): Vec3 {
        val projected = restDirection - axis * Vec3.dot(restDirection, axis)
        if (projected.length() > EPSILON) return projected.normalized()
        val down = Vec3(0f, -1f, 0f)
        val downward = down - axis * Vec3.dot(down, axis)
        if (downward.length() > EPSILON) return downward.normalized()
        val sideways = Vec3(1f, 0f, 0f)
        return (sideways - axis * Vec3.dot(sideways, axis)).normalized()
    }
}

/** 三个分量是否都是有限数（NaN / Inf 都是坏数据）。 */
private fun Vec3.isFiniteComponents(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
