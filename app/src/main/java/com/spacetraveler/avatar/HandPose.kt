package com.spacetraveler.avatar

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/** 哪只手。 */
enum class HandSide {
    LEFT,
    RIGHT,
}

/**
 * 手部关节的**项目口径**（与 PICO SDK 的 26 个关节一一对应）。
 *
 * ## 为什么要自己再列一遍
 *
 * `modular-decoupling.mdc` 规定领域层不得 import `com.pico.spatial.*`：
 * 绑定与手势判定是纯逻辑，必须能在 JVM 上喂假数据单测。所以 SDK 的
 * `HandJoint.Index` 只能出现在适配层，跨过来的只有这个枚举。
 *
 * ## 命名口径
 *
 * 与 SDK 同名同义（`PALM` 掌心、`WRIST` 手腕、五指的 `METACARPAL / PROXIMAL /
 * INTERMEDIATE / DISTAL / TIP`）。拇指没有 `INTERMEDIATE`，SDK 里是
 * `THUMB_METACARPAL / THUMB_PROXIMAL / THUMB_DISTAL / THUMB_TIP`，这里照抄。
 *
 * 现在只消费 `WRIST`（第一人称手挂件的位姿根），其余关节留给以后的手指姿态识别
 * —— 平台只给关节，不给你"握拳 / 张掌"这种语义（见
 * `docs/knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md` §5）。
 */
enum class HandJointKind {
    PALM,
    WRIST,
    THUMB_METACARPAL,
    THUMB_PROXIMAL,
    THUMB_DISTAL,
    THUMB_TIP,
    INDEX_METACARPAL,
    INDEX_PROXIMAL,
    INDEX_INTERMEDIATE,
    INDEX_DISTAL,
    INDEX_TIP,
    MIDDLE_METACARPAL,
    MIDDLE_PROXIMAL,
    MIDDLE_INTERMEDIATE,
    MIDDLE_DISTAL,
    MIDDLE_TIP,
    RING_METACARPAL,
    RING_PROXIMAL,
    RING_INTERMEDIATE,
    RING_DISTAL,
    RING_TIP,
    LITTLE_METACARPAL,
    LITTLE_PROXIMAL,
    LITTLE_INTERMEDIATE,
    LITTLE_DISTAL,
    LITTLE_TIP,
}

/**
 * 一个关节的一次采样。
 *
 * @param positionM 关节位置（米，Stage 坐标：原点在会话开始时的脚下，`+Y` 向上，`−Z` 为前）
 * @param rotation 关节姿态（单位四元数，**局部 → 世界**；局部 `−Z` 是"指向前方"的约定与头显一致）
 */
data class HandJointPose(
    val positionM: Vec3,
    val rotation: FlightQuat,
)

/** 一帧手部数据的来源（决定绑定时要不要补偏移、要不要降级）。 */
enum class HandSource {
    /** 手部追踪（26 关节，需要 Full Space + `HAND_TRACKING` 权限）。 */
    HAND_TRACKING,

    /** 手柄位姿（只有腕位姿，没有手指关节；模拟器给的是静态占位，KB C37）。 */
    CONTROLLER,

    /** 调试注入（`avatar hand inject`），用来在没有输入的机器上验通路。 */
    INJECTED,
}

/**
 * 一只手的一帧数据。
 *
 * @param side 左 / 右
 * @param joints 有数据的关节（手部追踪给 26 个；手柄只给 [HandJointKind.WRIST]）
 * @param source 数据来源
 * @param gripAmount 握持程度 0…1（手柄握持键 / 手部捏合强度；拿不到时为 0）
 */
data class HandFrame(
    val side: HandSide,
    val joints: Map<HandJointKind, HandJointPose>,
    val source: HandSource,
    val gripAmount: Float = 0f,
) {

    /** 手腕（手部追踪优先取 `WRIST`，手柄与调试注入也填在 `WRIST` 上）；没有就退到掌心。 */
    val wrist: HandJointPose? get() = joints[HandJointKind.WRIST] ?: joints[HandJointKind.PALM]
}

/**
 * **手关节动作数据的读取接口**（本项目唯一入口）。
 *
 * ## 为什么是一个接口而不是直接调 SDK
 *
 * 手部有两个来源，运行时的绑定逻辑必须与来源无关：
 *
 * | 来源 | 实现 | 给什么 | 前提 |
 * | --- | --- | --- | --- |
 * | 手部追踪 | `adapter/HandPoseSource` 里的 `HandTrackingProvider` | 26 关节 + 捏合 | Full Space + `HAND_TRACKING` 权限 |
 * | 手柄 | 同一个适配层里的 `ControllerTrackingProvider` | 腕位姿 | 手柄在线 |
 *
 * 组合根选一个（或按可用性自动降级），领域层只认这个接口的返回值。
 * 以后要做"26 关节 → 握拳 / OK 手势"的识别，就是在这个接口之上写**纯函数**，
 * 而不是再开一条 SDK 通道。
 *
 * ## 失败口径
 *
 * `sample()` **不抛异常**：没权限、追踪没启动、平台还没给第一帧时返回空列表。
 * 调用方（`AvatarRigEntity`）把空列表当成"这一帧没有手"，保持上一帧姿势或隐藏手挂件，
 * 不要用上一次的旧数据硬撑（旧数据会让手粘在空气里）。
 */
interface HandJointSource {

    /** 日志用的名字（"手部追踪" / "手柄" / "调试注入"）。 */
    val label: String

    /**
     * 启动数据源。**幂等**。
     *
     * @return 是否至少有一条可用通道；false 时 [sample] 恒为空列表
     */
    fun start(): Boolean

    /** 停止数据源。**幂等**；不调用会一直占着追踪会话。 */
    fun stop()

    /**
     * 读本帧的双手数据。
     *
     * @return 有数据的手（0–2 个），顺序不保证；空列表 = 这一帧没有手
     */
    fun sample(): List<HandFrame>
}
