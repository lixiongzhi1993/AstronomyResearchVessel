package com.spacetraveler.tablet

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureSynthesis
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import java.util.Locale

/**
 * 舱内**调试手**：在指定位置合成一只指定手势、指定腕姿态的手（`cabin hand [left|right] ...`）。
 *
 * ## 为什么需要
 *
 * 模拟器不派发手部关节（KB C37：手位姿是静态占位），产品路径的"握拳抓住 + 拧手腕
 * 转动物体"在模拟器上**没有任何可变的输入**：单测能锁住数学，但验不到
 * "掌心位置 → 命中 → 3 s → 跟手 → 跟转"整条链路。这里只替换**输入**：
 * 关节几何仍由 [HandGestureSynthesis] 生成，去抖 / 分类 / 抓握状态机全部走产品代码
 * （与 `avatar gesture` 同一条纪律：只伪造输入，不伪造结论）。
 *
 * ## 与 `avatar gesture` 的分工
 *
 * | 指令 | 位置 | 腕姿态 | 用途 |
 * | --- | --- | --- | --- |
 * | `avatar gesture fist` | 固定脸前 | 单位四元数 | 验"分类器 → 抓握键" |
 * | `cabin hand pose ...` | **可指定** | **可指定** | 验"抓到手 → 跟手平移 / 跟手腕转" |
 *
 * ## 线程
 *
 * 只在帧循环里写 / 读（与其它手部状态一致）。本类不读墙钟、不碰 SDK。
 */
class CabinHandProbe {

    /**
     * 一次注入的设置。
     *
     * @param palmM 掌心位置（米，Stage 坐标）
     * @param yawDegrees 腕部偏航（度，绕 Stage +Y，右手定则；正 = 向左转）
     * @param pitchDegrees 腕部俯仰（度，绕手部局部 +X；正 = 指尖向下）
     * @param rollDegrees 腕部滚转（度，绕手部局部 −Z 前向轴）
     * @param fist `true` = 合成握拳（抓握键），`false` = 张开手
     * @param pinch `true` = 合成**捏合**（拇指 + 食指对捏）；与 [fist] 互斥，优先取它
     * @param point `true` = 合成**握拳伸出食指**（手枪指向）；蜂鸟"绕食指飞"认这个手形
     * @param palmUp `true` = 把几何沿 X 镜像，使这只手读起来是**掌心朝上**
     *   （拇指侧决定掌心的哪一面朝外，见 `companion/CompanionHand.kt`）
     */
    data class Pose(
        val palmM: Vec3,
        val yawDegrees: Float = 0f,
        val pitchDegrees: Float = 0f,
        val rollDegrees: Float = 0f,
        val fist: Boolean = true,
        val pinch: Boolean = false,
        val point: Boolean = false,
        val palmUp: Boolean = false,
    ) {
        /** 这一帧要合成的手势：捏合 > 指向 > 握拳 > 张开。 */
        val gesture: HandGesture
            get() = when {
                pinch -> HandGesture.PINCH
                point -> HandGesture.GUN_AIM
                fist -> HandGesture.FIST
                else -> HandGesture.OPEN_PALM
            }
    }

    /** 当前注入；`null` = 没开启（产品路径读真实手部数据）。 */
    private val poses = mutableMapOf<HandSide, Pose>()

    /** 是否正在注入调试手。 */
    val isActive: Boolean
        get() = poses.isNotEmpty()

    /** 开始 / 更新注入；返回人读回执。 */
    fun set(pose: Pose, side: HandSide = HandSide.RIGHT): String {
        poses[side] = pose
        return String.format(
            Locale.US,
            "CABIN-HAND: 调试手 $side = (%+.2f, %+.2f, %+.2f) 偏航%.0f° 俯仰%.0f° 滚转%.0f° %s" +
                "（走产品去抖 / 分类 / 抓握路径）",
            pose.palmM.x,
            pose.palmM.y,
            pose.palmM.z,
            pose.yawDegrees,
            pose.pitchDegrees,
            pose.rollDegrees,
            when (pose.gesture) {
                HandGesture.PINCH -> "捏合"
                HandGesture.GUN_AIM -> "指向（食指）"
                HandGesture.FIST -> "握拳"
                else -> if (pose.palmUp) "张开·掌心向上" else "张开"
            },
        )
    }

    /** 关闭注入；返回人读回执。 */
    fun clear(): String {
        val wasActive = isActive
        poses.clear()
        return if (wasActive) "CABIN-HAND: 调试手已关闭（回到真实手部数据）" else "CABIN-HAND: 调试手本来就没开"
    }

    /**
     * 本帧的合成手；没开启时返回 `null`（调用方继续读真实数据源）。
     *
     * @return 各侧独立更新，关闭注入时返回 null
     */
    fun frames(): List<HandFrame>? {
        if (!isActive) return null
        return poses.map { (side, pose) -> frame(side, pose) }
    }

    private fun frame(side: HandSide, current: Pose): HandFrame {
        val base =
            HandGestureSynthesis.frame(
                gesture = current.gesture,
                palmM = current.palmM,
                side = side,
            )
        val wristRotation =
            FlightQuat.fromLocalEuler(
                yawRadians = Math.toRadians(current.yawDegrees.toDouble()).toFloat(),
                pitchRadians = Math.toRadians(current.pitchDegrees.toDouble()).toFloat(),
                rollRadians = Math.toRadians(current.rollDegrees.toDouble()).toFloat(),
            )
        // 合成帧的关节旋转是单位四元数（只保证形状）；抓握旋转读的是**手腕**，
        // 所以只覆盖腕关节。分类器吃的是关节位置，不受影响。
        val joints =
            base.joints.mapValues { (kind, joint) ->
                if (kind == HandJointKind.WRIST) joint.copy(rotation = wristRotation) else joint
            }
        // 掌心上 / 下：关节形状本身对"哪一面是掌心"是不敏感的（全落在一个平面里），
        // 决定权在拇指侧。沿 X 镜像就换掉了拇指侧 —— 这正是 `CompanionHandGesture`
        // 求法线时用的同一份几何事实（右手掌心朝上 = 拇指在指尖方向的左侧）。
        val shaped =
            if (!current.palmUp) {
                base.copy(joints = joints)
            } else {
                base.copy(
                    joints =
                        joints.mapValues { (_, joint) ->
                            // 以掌心所在的竖平面镜像，位置不变；直接 x → −x 会把手挪到房间另一侧
                            joint.copy(
                                positionM =
                                    Vec3(
                                        2f * current.palmM.x - joint.positionM.x,
                                        joint.positionM.y,
                                        joint.positionM.z,
                                    ),
                            )
                        },
                )
            }
        return shaped
    }
}
