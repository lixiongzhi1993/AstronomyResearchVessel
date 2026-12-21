package com.spacetraveler.cockpit

/**
 * 飞行摇杆的**操作模式**（用户 2026-12-09 需求第 3 条）。
 *
 * 摇杆本体只有两个自由度（前后倒 / 左右倒），三种模式改变的是"这两路输入接到哪个飞行轴"：
 *
 * | 模式 | 前后（回拉 + / 前推 −） | 左右（右推 + / 左推 −） |
 * | --- | --- | --- |
 * | [TURN] 转向 | 抬头 / 低头 | 右转 / 左转 |
 * | [ROLL] 滚转 | 抬头 / 低头 | 右滚 / 左滚 |
 * | [STRAFE] 横移 | 垂直上 / 下（**前推 = 下**） | 水平右 / 左 |
 *
 * 滚转模式里**姿态与滚转可以同时发生**（斜推 = 组合动作）：两个轴是独立的，
 * 不是"二选一"。横移模式不改变船头朝向，只给平移速度。
 *
 * @property labelZh 按钮上显示的中文名（也是日志里的读数）
 */
enum class CockpitStickMode(val labelZh: String) {

    /** 默认：上下左右偏转（俯仰 + 偏航）。 */
    TURN("转向模式"),

    /** 回拉 / 前推 = 抬头 / 低头；左推 / 右推 = 左滚 / 右滚。 */
    ROLL("滚转模式"),

    /** 前推 = 垂直向下、回拉 = 垂直向上；左推 = 水平向左、右推 = 水平向右。 */
    STRAFE("横移模式"),
    ;

    /** 下一次点击切换到的模式（转向 → 滚转 → 横移 → 转向）。 */
    fun next(): CockpitStickMode =
        when (this) {
            TURN -> ROLL
            ROLL -> STRAFE
            STRAFE -> TURN
        }
}

/**
 * 摇杆两路输入 → 飞行五轴**通道**（纯函数，不 import 飞行层）。
 *
 * 组合根按这里的比值写 `FlightAxis`；本类只保证"哪个模式接哪一路、正负号如何"，
 * 于是模式切换可以在 JVM 里逐条断言，不需要构造飞行会话。
 *
 * @param pitch 俯仰通道 `-1..1`（+1 = 抬头）
 * @param yaw 偏航通道 `-1..1`（+1 = 右转）
 * @param roll 滚转通道 `-1..1`（+1 = 右滚）
 * @param strafeRight 水平平移通道 `-1..1`（+1 = 右）
 * @param strafeUp 垂直平移通道 `-1..1`（+1 = 上）
 */
data class CockpitStickChannels(
    val pitch: Float = 0f,
    val yaw: Float = 0f,
    val roll: Float = 0f,
    val strafeRight: Float = 0f,
    val strafeUp: Float = 0f,
)

/**
 * 实体摇杆**模型**的偏折（两个自由度，各自 `-1..1`；`0` = 回正中）。
 *
 * 与 [CockpitStickChannels] 是两个东西：
 *
 * | | 用途 | 谁消费 |
 * | --- | --- | --- |
 * | [CockpitStickChannels] | 接到哪几个**飞行轴** | `FlightControl.setAxis` |
 * | [CockpitStickDeflection] | 杆顶往哪边倒多少 | `CockpitStickMotion.rotationForInputs` |
 *
 * 分开的原因：模式只改变"左右那一路接到哪个飞行轴"，杆本身**永远**是"前后一个轴、
 * 左右一个轴"。直接把 `channels.yaw` 当右左偏折，滚转 / 横移模式里它就是 `0`，
 * 杆会僵在中间（用户 2026-12-09 实测："摇杆转动只有前后方向"、"横移模式摇杆无法使用"）。
 *
 * @param pitch 前后偏折 `-1..1`（`+1` = 回拉 = 杆顶向后倒 = 抬头）
 * @param lateral 左右偏折 `-1..1`（`+1` = 右推 = 杆顶向右倒）
 */
data class CockpitStickDeflection(
    val pitch: Float = 0f,
    val lateral: Float = 0f,
) {
    companion object {
        /** 回正中（松手 / 没有输入）。 */
        val CENTER = CockpitStickDeflection()
    }
}

/** 摇杆输入 → 通道的唯一换算（三种模式各一条分支）。 */
object CockpitStickMapping {

    /**
     * 切模式时新旧映射的**交叉渐变时长**（秒）。
     *
     * 依据：60 Hz 下 15 帧，肉眼能看出"在过渡"而不是"跳了一下"；再长会让玩家觉得按钮迟滞。
     * 只作用于实体杆的两路输入；俯仰在三种模式里都接 `pitch`，混合后不变。
     */
    const val MODE_BLEND_SECONDS: Double = 0.25

    /**
     * 切模式后经过的时间 → 混合比例 `0..1`（**smoothstep**，两端速度 0）。
     *
     * @param elapsedSeconds 距按下面板按钮的秒数（单调时钟）
     * @return `0` = 还是旧映射，`1` = 完全新映射；超出时长后恒为 1
     */
    fun modeBlendAmount(elapsedSeconds: Double): Float {
        if (!elapsedSeconds.isFinite() || elapsedSeconds <= 0.0) return 0f
        val linear = (elapsedSeconds / MODE_BLEND_SECONDS).coerceIn(0.0, 1.0)
        return (linear * linear * (3.0 - 2.0 * linear)).toFloat()
    }

    /**
     * 两套通道按 [amount] 线性混合（纯函数，用于切模式过渡）。
     *
     * 是**加权平均**，不是相加：每条输出都落在两端取值之间，绝不会因为过渡而超过满舵。
     *
     * @param from 旧模式的通道
     * @param to 新模式的通道
     * @param amount `0..1`（`0` = 全旧，`1` = 全新）
     */
    fun blend(from: CockpitStickChannels, to: CockpitStickChannels, amount: Float): CockpitStickChannels {
        val t = amount.coerceIn(0f, 1f)
        fun mix(fromValue: Float, toValue: Float) = fromValue + (toValue - fromValue) * t
        return CockpitStickChannels(
            pitch = mix(from.pitch, to.pitch),
            yaw = mix(from.yaw, to.yaw),
            roll = mix(from.roll, to.roll),
            strafeRight = mix(from.strafeRight, to.strafeRight),
            strafeUp = mix(from.strafeUp, to.strafeUp),
        )
    }

    /**
     * 把摇杆的物理两轴换算成飞行通道。
     *
     * @param mode 当前操作模式
     * @param pitchInput 前后输入 `-1..1`（+1 = 回拉 = 抬头）
     * @param lateralInput 左右输入 `-1..1`（+1 = 右推）
     * @return 五个通道；未接的通道为 0（调用方必须把 0 写回，否则切模式后旧轴会留着）
     */
    fun channels(mode: CockpitStickMode, pitchInput: Float, lateralInput: Float): CockpitStickChannels {
        val pitch = pitchInput.coerceIn(-1f, 1f)
        val lateral = lateralInput.coerceIn(-1f, 1f)
        return when (mode) {
            CockpitStickMode.TURN -> CockpitStickChannels(pitch = pitch, yaw = lateral)
            CockpitStickMode.ROLL -> CockpitStickChannels(pitch = pitch, roll = lateral)
            // 前推（pitchInput = −1）= 垂直向下 ⇒ strafeUp = pitchInput
            CockpitStickMode.STRAFE -> CockpitStickChannels(strafeUp = pitch, strafeRight = lateral)
        }
    }

    /**
     * 平板**转向轮盘**这一帧该写哪几路轴（纯函数）。
     *
     * 用户 2026-12-09 第 1 条原话："这个模式是平板上的转向轮盘保留俯仰方向，
     * 并把左右转向替换成左右翻滚" —— 所以滚转模式不只是实体杆的去向变了，
     * 转向轮盘的左右轴也从偏航换成滚转，两边读数必须同时变。
     *
     * 横移模式**不换**转向轮盘的左右轴：它只把实体杆改接到平移轮盘，
     * 转向轮盘仍是姿态轮盘（用户原话只说滚转模式换左右轴）。
     *
     * @param mode 当前摇杆模式
     * @param pitchInput 轮盘前后 `-1..1`（`+1` = 上 = 抬头）
     * @param lateralInput 轮盘左右 `-1..1`（`+1` = 右）
     * @return 只填本盘负责的通道：俯仰 + （偏航 或 滚转）；其余为 0、调用方不该写它们
     */
    fun rotatePadChannels(
        mode: CockpitStickMode,
        pitchInput: Float,
        lateralInput: Float,
    ): CockpitStickChannels {
        val pitch = pitchInput.coerceIn(-1f, 1f)
        val lateral = lateralInput.coerceIn(-1f, 1f)
        return when (mode) {
            CockpitStickMode.TURN, CockpitStickMode.STRAFE ->
                CockpitStickChannels(pitch = pitch, yaw = lateral)
            CockpitStickMode.ROLL -> CockpitStickChannels(pitch = pitch, roll = lateral)
        }
    }

    /**
     * 摇杆**模型**这一帧该倒向哪边（纯函数，不 import 飞行层）。
     *
     * 判据只有一句：**实体杆永远只有前后 / 左右两个自由度**，模式只改变"左右那一路接到
     * 哪个飞行轴"。所以画面上的横轴要按模式回读对应的那一路通道：
     *
     * | 模式 | 前后（模型） | 左右（模型） |
     * | --- | --- | --- |
     * | [CockpitStickMode.TURN] | `channels.pitch` | `channels.yaw` |
     * | [CockpitStickMode.ROLL] | `channels.pitch` | `channels.roll` |
     * | [CockpitStickMode.STRAFE] | `channels.strafeUp`（横移没有姿态俯仰） | `channels.strafeRight` |
     *
     * 取"通道回读"而不是"手的原始偏折"，是为了让**平板**在控时杆也跟着动
     * （平板转向轮盘与实体摇杆是同一个控制的不同入口）；手在推杆时两者数值相同。
     *
     * @param mode 当前模式
     * @param channels 本帧飞行通道（手推 / 平板改轴之后的值）
     * @param fromMode 切模式过渡里的旧模式；`null` / 与 [mode] 相同 = 不混合
     * @param blendAmount 过渡比例 `0..1`（[modeBlendAmount] 的返回值）
     * @return 两个自由度的偏折；未接的轴为 0
     */
    fun visualDeflection(
        mode: CockpitStickMode,
        channels: CockpitStickChannels,
        fromMode: CockpitStickMode? = null,
        blendAmount: Float = 1f,
    ): CockpitStickDeflection {
        val target = deflectionOf(mode, channels)
        // 切模式时"左右"这一路会从旧轴换到新轴：只混合飞行轴会让杆模在切换那一帧
        // 突然回正再倒回去（`yaw` → `roll` 时新轴从 0 长上来）。所以模型也按同一比例混合。
        if (fromMode == null || fromMode == mode) return target
        val from = deflectionOf(fromMode, channels)
        val t = blendAmount.coerceIn(0f, 1f)
        return CockpitStickDeflection(
            pitch = from.pitch + (target.pitch - from.pitch) * t,
            lateral = from.lateral + (target.lateral - from.lateral) * t,
        )
    }

    /** 单一模式下的偏折（[visualDeflection] 的一半，两种模式各算一次再混合）。 */
    private fun deflectionOf(mode: CockpitStickMode, channels: CockpitStickChannels): CockpitStickDeflection {
        val pitch =
            when (mode) {
                CockpitStickMode.TURN, CockpitStickMode.ROLL -> channels.pitch
                CockpitStickMode.STRAFE -> channels.strafeUp
            }
        val lateral =
            when (mode) {
                CockpitStickMode.TURN -> channels.yaw
                CockpitStickMode.ROLL -> channels.roll
                CockpitStickMode.STRAFE -> channels.strafeRight
            }
        return CockpitStickDeflection(
            pitch = pitch.coerceIn(-1f, 1f),
            lateral = lateral.coerceIn(-1f, 1f),
        )
    }
}
