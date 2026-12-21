package com.spacetraveler.navigation

import com.spacetraveler.flight.AttitudeFrame
import com.spacetraveler.flight.FlightState
import com.spacetraveler.math.Vec3

/**
 * 船头与"系内局部方向"之间的**唯一**换算口径（按姿态口径分两条，不再各写一份）。
 *
 * ## 为什么必须有它（BUG-0375）
 *
 * `FlightState.shipAttitude`（`A`）这一个字段被两种口径写过（见
 * [BUG-0148](../../../../../../docs/bugs/BUG-0148-ground-flips-above-ship-on-landing.md) §10.4）：
 *
 * | 口径 | 判据 | `A` 的含义 |
 * | --- | --- | --- |
 * | **地形态** | `FlightState.attitudeFrame == BODY`（摆平段 / 调试贴地摆位 / `surface attitude` 写入） | 船体 → **天体固定系**（= 系内局部） |
 * | **飞行态** | 其余（`attitudeFrame == SKY`） | 船体 → 天球，必须过 `SystemSkyFromCruise.localDirectionOf` 才回到系内局部 |
 *
 * 判据用显式口径状态，**不用** `terrainSurfaceRigBodyLabel != null`：全程分级加载后 T3 在曲壳带
 * 边界（60° 半角）就接管，而 `A` 要到摆平段才写成天体固定系，旧判据会把"超巡接近"误判成
 * 地形态，接近走廊把对天体的 closingCosine 算负、船满速穿过地球（BUG-0375 复现第 2 次）。
 *
 * 2026-12-11 模拟器实测（BUG-0375）：贴地 21 km、`surface attitude 0 -60`
 * （船头 60° 压向地面）后推杆 0.9，`advanceSystemCruise` 仍按**飞行态**换算，
 * 把船头多转了一层星向局部基：`船头·外法线` 从真值 **−0.866** 变成 **+0.921**，
 * 于是"低头加速"把船推成了**爬升**（21 km → 553 km），而星尘方向是对的。
 *
 * 判据（可断言）：`船头(系内局部) · 外法线 == sin(俯仰角)`。
 * 地形态下 `A` 本身就在系内局部系里，这一步只许**归一化**，不许再做任何旋转。
 *
 * ## 与 [SystemSkyFromCruise] 的分工
 *
 * 两个方向的数学都委托给它（那里是星向局部基的唯一实现）；本对象只决定
 * "这一步要不要做"。调用方**不要**再自己判断 `terrainSurfaceRigBodyLabel`。
 */
object HeadingFrameBridge {

    /**
     * 用 [target] 表达同一物理姿态，返回只读快照；不推进飞船，不改模型标定 Δ、速度或位置。
     * R 是「当前姿态参考系 → 舱室」。B 是由到站方向确定的「体固 → 天球」。
     * SKY 时地形用 R·B，BODY 时远景用 R·B⁻¹。换系与转船是两件事，不能只切枚举。
     */
    fun inFrame(state: FlightState, starStageDirection: Vec3, target: AttitudeFrame): FlightState {
        if (state.attitudeFrame == target) return state
        val bodyToSky = SystemSkyFromCruise.localToSkyRotation(starStageDirection)
        val targetToCurrent = if (target == AttitudeFrame.BODY) bodyToSky else bodyToSky.conjugate()
        return state.copy(
            skyRotation = (state.skyRotation * targetToCurrent).normalized(),
            attitudeFrame = target,
        )
    }

    /**
     * 船头（船体系分量）→ **系内局部方向**。
     *
     * @param noseStage 船头在"姿态所表达的那个系"里的单位方向（通常 = `A · (−Z)`）
     * @param starStageDirection 主星在天球上的方向（到站船头）；地形态用不到它
     * @param attitudeInBodyFrame `true` = `A` 已是船体 → 天体固定系（地形态），直接返回；
     *   `false` = `A` 是船体 → 天球（飞行态），走星向局部映射
     * @return 系内局部单位向量；入参退化时返回同一兜底（`Vec3.FORWARD`）
     */
    fun localHeadingOf(
        noseStage: Vec3,
        starStageDirection: Vec3,
        attitudeInBodyFrame: Boolean,
    ): Vec3 =
        if (attitudeInBodyFrame) {
            // 地形态：`A` 就是船体 → 天体固定系，多转任何一层都会把竖直分量转掉（BUG-0375）。
            // 只归一化，保留"零向量兜底"的同一条约定，避免调用方拿到非单位向量去点积。
            noseStage.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        } else {
            SystemSkyFromCruise.localDirectionOf(noseStage, starStageDirection)
        }

    /**
     * **系内局部方向** → 船头所表达的那个系（[localHeadingOf] 的逆）。
     *
     * 画圈 / 解算姿态这类"从局部方向回到窗外方向"的消费者用这一条，
     * 保证与位移判定同一个口径（BUG-0018：两边各算一套必然符号翻）。
     *
     * @param localDirection 系内局部方向（不需要归一化）
     * @param starStageDirection 主星在天球上的方向（到站船头）；地形态用不到它
     * @param attitudeInBodyFrame `true` = 目标系就是天体固定系（地形态），直接返回；
     *   `false` = 目标是天球（飞行态），走星向局部映射
     * @return 与 `A` 同一个系里的单位方向；入参退化时返回 `Vec3.FORWARD`
     */
    fun stageDirectionOfLocal(
        localDirection: Vec3,
        starStageDirection: Vec3,
        attitudeInBodyFrame: Boolean,
    ): Vec3 =
        if (attitudeInBodyFrame) {
            localDirection.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        } else {
            SystemSkyFromCruise.stageDirectionOf(localDirection, starStageDirection)
        }
}
