package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.FlightQuat

/**
 * 飞船速度（**船体局部**分解，单位 km/s）。
 *
 * 分三个分量而不是一个世界速度，是因为：
 * - 前后是主推力，平移是辅助推进器，两者的响应与上限不同；
 * - 船体转向后速度应"跟着船头走"（街机手感），局部表示天然做到这一点，
 *   若存世界速度则每次转向都要重新投影。
 *
 * ## 为什么分量用 `Double`（2026-11-01 修正）
 *
 * 速度跨 25 个数量级：亚光速 3×10³ km/s，星系团跃迁 3.4×10²⁰ km/s。
 * `docs/design/throttle-tiers-and-warp.md` 的 M2 验收项本来就写着
 * 「速度跨 4 个数量级的积分精度（用 `Double` 存语义速度）」，这里补上。
 *
 * 精度对比（`current + step` 是否还能表示）：
 *
 * | 量级 | `Float` ULP | `Double` ULP |
 * | --- | --- | --- |
 * | 1.2×10²⁰ km/s | 8.8×10¹² | 16384 |
 *
 * `Double` 把可表示余量放大 `5.4×10⁸` 倍，但它**不是"速度降不下来"的根因**：
 * 亚光速档每帧的减速步长约 115 km/s，`Double` 在这个量级**同样吞掉**。
 * 根因是档位错配，修法见 `FlightSession.rescaleSpeedToTier`。
 *
 * 注意：[magnitude] 仍返回 `Float` 只是为了显示层与既有调用方，
 * **参与积分的分量本身必须是 `Double`**，不要为了"类型统一"改回去。
 *
 * @param forwardKmPerSecond 沿船头方向，正值 = 前进
 * @param strafeRightKmPerSecond 沿船体右方，正值 = 右
 * @param strafeUpKmPerSecond 沿船体上方，正值 = 上
 */
data class FlightVelocity(
    val forwardKmPerSecond: Double = 0.0,
    val strafeRightKmPerSecond: Double = 0.0,
    val strafeUpKmPerSecond: Double = 0.0,
) {

    /**
     * 合速度（km/s）。
     *
     * 平方和在 `Double` 里算：跃迁档的速度到 1e20 km/s 量级，
     * `Float` 的平方在 1.8e19 就开始溢出 —— 直接平方会得到 `Infinity`，
     * HUD 上表现为"— Mly/s"（数字消失，看起来像没数据）。
     *
     * 返回值类型仍是 `Float`（显示层只需要两位有效数字），
     * 但**内部计算全程 `Double`**。
     */
    fun magnitude(): Float {
        val forward = forwardKmPerSecond
        val right = strafeRightKmPerSecond
        val up = strafeUpKmPerSecond
        return kotlin.math.sqrt(forward * forward + right * right + up * up).toFloat()
    }

    companion object {
        /** 静止。 */
        val ZERO = FlightVelocity()
    }
}

/**
 * 姿态 `A`（[FlightState.shipAttitude]）的口径：`A` 是"船体 → 天球"还是"船体 → 天体固定系"。
 *
 * ## 为什么是显式状态而不是从承载模型反推（BUG-0375 复现第 2 次）
 *
 * 同一个 `A` 字段被两种口径写过（BUG-0148 §10.4）：飞行态里是"船体 → 天球"（`R = Δ·A⁻¹`，
 * 星空按 `R` 摆），贴地态里是"船体 → 天体固定系"（地形 / 穹顶 / 太阳盘按 `R = A⁻¹` 直接摆）。
 * 之前用"T3 地形 rig 在画"（`terrainSurfaceRigBodyLabel != null`）当代理判据，但全程分级加载
 * （2026-12-11 晚）让 T3 在曲壳带边界（60° 半角，约 970 km 高空）就接管，而 `A` 要到降落摆平段
 * 才由 `levelShipTowardLocalHorizon` 写成天体固定系 —— 中间这段（超巡接近）代理判据失效，
 * 接近走廊把对天体的 `closingCosine` 算成负值（+0.964 → −0.054），船满速穿过地球。
 * 所以口径必须是"最后一次写 `A` 的入口"留下的显式状态，与 `A` 在同一次 [withShipAttitude] 里
 * 原子更新，任何"从 `terrainSurfaceRigBodyLabel` 反推"的写法都会再次漏掉同一段。
 */
enum class AttitudeFrame {
    /** 船体 → 天球（飞行态）："船头"消费者要过 `SystemSkyFromCruise.localDirectionOf` 才回到系内局部。 */
    SKY,

    /** 船体 → 天体固定系（贴地态）：`A` 本身就在系内局部系里，再套任何旋转都会把竖直分量转掉。 */
    BODY,
}

/**
 * 某一时刻的完整飞行状态（不可变）。
 *
 * **单一所有者**：只有 [FlightSession] 会产出新实例；渲染 / HUD / 平板只读。
 *
 * ## 两份姿态、一份导出（ADR-0015）
 *
 * | 记号 | 字段 | 含义 | 谁写 |
 * | --- | --- | --- | --- |
 * | `Δ` | [modelAttitude] | 船体 → 舱室（Stage）。飞船（= 锚点模型）在房间里的位姿 | **只有**抓握标定（[withModelAttitude]） |
 * | `R` | [skyRotation] | 天球 → 舱室。整片天球在 Stage 里的朝向 | **只有**飞行 / 对准（[withShipAttitude]） |
 * | `A` | [shipAttitude]（只读） | 船体 → 天球。瞄准 / 跃迁 / 速度换算 | 不允许直接写：`A = R⁻¹ · Δ` |
 *
 * 为什么拆成两份：一个四元数只有 3 个自由度，而"船在天球里的姿态""船相对舱室的标定"
 * "天球相对舱室的朝向"合起来是 6 个。塞进一个字段时，抓握标定（只该改 `Δ`）会把
 * 轮盘累积的航向一起覆写掉（BUG-0035），导航球的圈也不得不用 `I` 当天球朝向（BUG-0034）。
 * 代数与迁移方案见 `docs/architecture/ADR-0015-delta-sky-rotation-split.md`。
 *
 * @param modelAttitude `Δ`：船体 → 舱室。默认单位阵 = 模型水平正放、船头朝 Stage −Z
 * @param skyRotation `R`：天球 → 舱室。默认单位阵 = 天球零位与舱室对齐
 * @param velocity 速度（船体局部分解，km/s）
 * @param positionMeters 累计位移（**天球坐标**，米；不是房间坐标）。星空在无穷远，
 *   这个量只用于 HUD 显示与将来的"到达某个天体"判定，不参与星空渲染
 * @param throttle 当前生效油门 0..1（HUD 用）
 * @param yawRateRadPerSecond 响应整形后**实际生效**的偏航角速度（+ = 左转）。
 *   HUD 显示与调试用；不是输入
 * @param pitchRateRadPerSecond 实际生效的俯仰角速度（+ = 抬头）
 * @param rollRateRadPerSecond 实际生效的翻滚角速度（+ = 右翻滚的反向，见 [FlightDynamics.step]）
 */
data class FlightState(
    val modelAttitude: FlightQuat = FlightQuat.IDENTITY,
    val skyRotation: FlightQuat = FlightQuat.IDENTITY,
    val velocity: FlightVelocity = FlightVelocity.ZERO,
    val positionMeters: Vec3 = Vec3.ZERO,
    val throttle: Float = 0f,
    val yawRateRadPerSecond: Float = 0f,
    val pitchRateRadPerSecond: Float = 0f,
    val rollRateRadPerSecond: Float = 0f,
    val attitudeFrame: AttitudeFrame = AttitudeFrame.SKY,
) {

    /**
     * `A`：船体 → 天球。**只读导出** `R⁻¹ · Δ`（ADR-0015 §2.2）。
     *
     * 每次读取都重算：存成字段就一定会有人给它赋值，等于把"3 个自由度当 6 个用"的
     * 老问题带回来。`normalized()` 用来吸收长时间积分后的浮点漂移。
     */
    val shipAttitude: FlightQuat
        get() = (skyRotation.conjugate() * modelAttitude).normalized()

    /** 船头在**天球**里的方向 = `A · (−Z)`。目标锁定 / 跃迁对准 / HUD「船头」用它。 */
    fun headingDirection(): Vec3 = shipAttitude.rotate(Vec3.FORWARD)

    /**
     * 船头在**房间**里的方向 = `Δ · (−Z)`。导航球准星 / 锚点模型 / 星尘用它。
     *
     * 与 [headingDirection] 的区别就是 `R`：转向时 `A` 变、`Δ` 不变，
     * 所以模型在房间里不跟着拧（BUG-0033），而窗外星空扫过去。
     */
    fun headingInRoom(): Vec3 = modelAttitude.rotate(Vec3.FORWARD)

    /** 船体上方（天球坐标，单位向量）。 */
    fun upDirection(): Vec3 = shipAttitude.rotate(Vec3.UP)

    /** 船体右方（天球坐标，单位向量）。 */
    fun rightDirection(): Vec3 = shipAttitude.rotate(Vec3(1f, 0f, 0f))

    /** 世界坐标系下的速度向量（km/s）。 */
    /**
     * 世界坐标系下的速度向量（km/s）。
     *
     * 结果落到 `Vec3` 的 `Float` 分量上：位移只给 HUD 里程与"到目标多近"用，
     * 在跃迁档（1e20 km/s）下这个量本来就没有可信的物理意义（一帧跨过一个星系团），
     * 所以这里**允许有精度损失**，不要为了精度把整个 `Vec3` 改成 `Double`
     * —— 那会波及全部姿态与渲染代码，收益为零。
     */
    fun worldVelocityKmPerSecond(): Vec3 =
        rightDirection() * velocity.strafeRightKmPerSecond.toFloat() +
            upDirection() * velocity.strafeUpKmPerSecond.toFloat() +
            headingDirection() * velocity.forwardKmPerSecond.toFloat()

    /**
     * **船体坐标系**下的速度向量（km/s）。
     *
     * 分量换算：船体 `+X` 右 = 右平移，`+Y` 上 = 上平移，`−Z` 前 = 前进
     * （所以前进分量要取负，否则星尘会朝反方向掠过）。
     *
     * 天空在无穷远，纯平移时星星不该动；但**近处星尘**要按这个向量流动，
     * 见 `navigation/StarDustField`。
     */
    fun velocityInBodyKmPerSecond(): Vec3 =
        Vec3(
            velocity.strafeRightKmPerSecond.toFloat(),
            velocity.strafeUpKmPerSecond.toFloat(),
            (-velocity.forwardKmPerSecond).toFloat(),
        )

    /**
     * **船体坐标系**下的角速度向量（rad/s）：绕 `+X` 俯仰、`+Y` 偏航、`+Z` 滚转。
     *
     * 轴序与 [FlightQuat.fromLocalEuler] 一致（`R = Ry·Rx·Rz`），符号也沿用
     * [FlightDynamics.step] 里整形后的实际生效值，不要自己再翻一次。
     */
    fun angularVelocityInBody(): Vec3 =
        Vec3(pitchRateRadPerSecond, yawRateRadPerSecond, rollRateRadPerSecond)

    /**
     * 保持 `Δ` 不动、把飞船摆到某个**天球**姿态：`R := Δ · A⁻¹`（ADR-0015 §3.1）。
     *
     * 这是 `R` 的唯一写入路径（推杆转向 / 跃迁对准 / `turn` / `face` 都走它）。
     * 之所以写成"给 A、算 R"，是因为飞行手感（角速度斜坡、对准进度）本来就定义在 `A` 上，
     * 换一种写法要重造一遍动力学。
     *
     * @param attitude 目标姿态 `A`，内部会归一化
     * @param frame `attitude` 的口径（[AttitudeFrame]）：贴地带写入"天体固定系姿态"时传 [AttitudeFrame.BODY]，
     *   其余（跃迁对准 / 转向 / 存档恢复）保持默认 [AttitudeFrame.SKY]。口径与 `A` 同一次原子更新，
     *   任何"从承载模型反推口径"的写法都会漏掉"超巡接近（T3 已接管但 `A` 仍是天球）"这段
     *   （见 [AttitudeFrame] 的说明）。
     */
    fun withShipAttitude(attitude: FlightQuat, frame: AttitudeFrame = AttitudeFrame.SKY): FlightState =
        copy(
            skyRotation = (modelAttitude * attitude.normalized().conjugate()).normalized(),
            attitudeFrame = frame,
        )

    /**
     * 只改 `Δ`（抓握标定）：`R` 原样保留，`A = R⁻¹Δ` 自动跟着变（ADR-0015 §3.1）。
     *
     * 这条路径**只允许**由抓握拖动 / `nav anchor rot` 调用。用它去"转向"会让窗外星空
     * 一动不动，玩家看到的是模型在舱里自己拧。
     *
     * @param attitude 新的船体 → 舱室姿态 `Δ`，内部会归一化
     */
    fun withModelAttitude(attitude: FlightQuat): FlightState =
        copy(modelAttitude = attitude.normalized())
}
