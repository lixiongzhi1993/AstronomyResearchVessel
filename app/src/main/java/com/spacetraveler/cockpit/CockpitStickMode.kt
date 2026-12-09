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

/** 摇杆输入 → 通道的唯一换算（三种模式各一条分支）。 */
object CockpitStickMapping {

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
}
