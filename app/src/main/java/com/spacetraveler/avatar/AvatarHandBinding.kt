package com.spacetraveler.avatar

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.PI

/**
 * 一只手挂件要摆到哪（世界位姿 + 来源）。
 *
 * @param side 左 / 右
 * @param positionM 手腕位置（米，Stage 坐标）—— 挂件几何的原点就在手腕
 * @param rotation 手腕姿态（单位四元数，局部 → 世界；挂件几何的局部轴见
 *   `tools/asset/build_avatar_fp_rig.py` 文件头：`+X` 指尖、`+Z` 掌心）
 * @param source 数据来源（日志与降级判定用）
 */
data class HandTarget(
    val side: HandSide,
    val positionM: Vec3,
    val rotation: FlightQuat,
    val source: HandSource,
)

/**
 * 手部数据 → 手挂件目标的**换算**（纯函数，JVM 可测）。
 *
 * ## 三件事
 *
 * 1. **手腕在控制器后面**：手柄位姿给的是握持点（掌心），挂件原点是手腕。
 *    所以沿着"手的 −X"（= 手柄 +Z，朝手背方向）退 [WRIST_BACK_M] 米。
 * 2. **对齐挂件的局部轴**：离线烘焙出的挂件 `+X` 是指尖方向；
 *    手柄的瞄准方向是局部 `−Z`。二者差一个绕 `+Y` 的 90°（见 [PROP_ALIGNMENT]）。
 * 3. **挡掉坏数据**：NaN、位置离玩家几十米、四元数长度退化 —— 全部返回 `null`，
 *    宁可这一帧没有手，也不要让手挂件飞到天边（这类实体一旦跑飞就"看不见了"，
 *    排查成本很高，见 BUG-0091 同类的"实体消失"现象）。
 */
object AvatarHandBinding {

    /**
     * 手柄握持点 → 手腕的后退量（米）。
     *
     * 0.06 m：成人手腕到掌心的距离约 6 cm（Shibu 交付件实测手掌长 ≈ 0.09 m）。
     * 偏大 → 手挂在手柄后面像"脱手"；偏小 → 手指穿过手柄模型。
     * 真机上按握持手感微调这一个数即可，不涉及几何重烘。
     */
    const val WRIST_BACK_M: Float = 0.06f

    /**
     * 挂件局部轴 → 手柄局部轴的固定对齐（绕 `+Y` 的 90°）。
     *
     * 把挂件的 `+X`（指尖）转到手柄的 `−Z`（瞄准方向），`+Y` 保持向上。
     * 这是**几何约定**，不是手感参数：改了就必须重新烘挂件。
     */
    val PROP_ALIGNMENT: FlightQuat =
        FlightQuat.fromAxisAngle(Vec3.UP, (PI / 2.0).toFloat())

    /**
     * 掌心滚转（弧度，绕指尖轴）。
     *
     * 0 = 由离线烘焙时"指尖 × 拇指"定出的掌心朝向。若在模拟器截图里发现掌心朝上/朝外，
     * 把它调成 `±π`（180°）即可 —— 只影响观感，不影响位置与跟随。
     */
    const val HAND_ROLL_RADIANS: Float = 0f

    /** 挂件在"对齐后再滚转"之后的完整姿态补偿。 */
    val PROP_ORIENTATION: FlightQuat =
        PROP_ALIGNMENT * FlightQuat.fromAxisAngle(Vec3.RIGHT, HAND_ROLL_RADIANS)

    /**
     * 数据可用性门槛：离 Stage 原点超过这个距离就当没数据。
     *
     * 3 m：房间尺度的上限（KB 说真实房间 2–4 m，摇杆走才是远距离移动）。
     * 手柄/手部追踪一旦给出几十米的坐标，说明坐标系用错了，此时绝不能把挂件摆过去。
     */
    const val MAX_REACH_M: Float = 3.0f

    /**
     * 一帧手部数据 → 挂件目标。
     *
     * @param frame 手部数据（手部追踪 26 关节 / 手柄腕位姿 / 调试注入）
     * @return 目标；没有腕关节、位置非有限或超出 [MAX_REACH_M] 时返回 `null`
     */
    fun targetOf(frame: HandFrame): HandTarget? {
        val wrist = frame.wrist ?: return null
        val position = wrist.positionM
        if (!position.isFinite()) return null
        if (position.length() > MAX_REACH_M) return null
        val rotation = wrist.rotation.normalized()
        // 只有手柄来源要在"握持点（掌心）→ 手腕"上补一段；手部追踪给的就是腕关节，
        // 调试注入也是直接给手腕，补了反而会把手往后拽 6 cm。
        val offset =
            if (frame.source == HandSource.CONTROLLER) {
                rotation.rotate(Vec3(-WRIST_BACK_M, 0f, 0f))
            } else {
                Vec3.ZERO
            }
        return HandTarget(
            side = frame.side,
            positionM = position + offset,
            rotation = rotation,
            source = frame.source,
        )
    }

    /** 一只手的数据是否可用（日志 / 调试用一句话）。 */
    fun describe(frame: HandFrame): String {
        val wrist = frame.wrist
        return if (wrist == null) {
            "${frame.side} 无腕关节（source=${frame.source}）"
        } else {
            "${frame.side} ${frame.source} 腕=${wrist.positionM.describe()} 关节=${frame.joints.size}"
        }
    }
}

/** 分量是否是有限数（NaN / Inf 都是坏数据）。 */
private fun Vec3.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
