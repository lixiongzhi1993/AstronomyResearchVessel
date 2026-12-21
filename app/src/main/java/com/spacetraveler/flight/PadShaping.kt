package com.spacetraveler.flight

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 轮盘（虚拟摇杆）的一帧位移。**以盘面半径为单位**，不是像素。
 *
 * 用归一化坐标而不是像素，是因为同一个控件要在不同面板尺寸 / 不同 DPI 下表现一致：
 * 像素值换一下设备就变味，归一化之后"推到边上"永远就是 1。
 *
 * @param x 右为正，范围 `-1..1`
 * @param y **上为正**（与屏幕坐标相反，屏幕 y 向下），范围 `-1..1`
 */
data class PadDeflection(val x: Float, val y: Float) {

    /** 合位移（`0..1`）；正常输入不会超过 1，除非绕过了夹紧。 */
    val radius: Float get() = sqrt(x * x + y * y)

    companion object {
        /** 正中间（无输入）。 */
        val CENTER = PadDeflection(0f, 0f)
    }
}

/**
 * 轮盘的**手感整形**：死区 → 径向曲线 → 方向保持。
 *
 * ## 为什么整形单独成一层
 *
 * "轮盘距离中心的距离对应速度"这句话里藏着两个可调参数（死区多大、曲线多陡），
 * 而 Compose 层拿到的是像素、要做的是除法。把整形抽成纯函数之后：
 * 手感可以在 JVM 单测里用固定值复现，调参不用改界面代码。
 *
 * ## 只有径向曲线，没有轴向曲线
 *
 * 若对 x、y **分别**施加曲线，斜向推到底的合位移会小于 1（对角变"软"），
 * 表现为"往右上推比往正右推慢"。所以曲线只作用于**模长**，方向原样保留：
 * 推到底的任意方向都恰好是满速。
 */
object PadShaping {

    /**
     * 中心死区半径（占盘面半径的比例）。
     *
     * 0.12 的来源：触摸 / 射线抖动在归一化坐标上通常给出 0.03–0.08 的噪声。
     * 死区必须大于噪声上限，否则松手时飞船会持续缓慢自转（最难受的一种故障）。
     * 调到 0.05 会开始"抖"，调到 0.25 会让手感发空。
     */
    const val DEAD_ZONE_RADIUS = 0.12f

    /**
     * 输出曲线指数。
     *
     * 线性映射时小行程几乎没反应、大行程又太猛（转向想做 5°/s 的微调根本做不到）。
     * 1.6 次方让**微调段变宽**，同时满行程仍然给满：0.5 行程 → 约 0.33 倍，
     * 0.25 行程 → 约 0.13 倍。
     */
    const val RESPONSE_EXPONENT = 1.6f

    /**
     * 松手回中时间（秒）。
     *
     * 0.12 s：立刻回中会让画面"顿一下"（姿态从转动直接冻结），
     * 太慢又会有"松手了还在转"的粘滞感。这个值只在界面层用，写在这里是为了有依据。
     */
    const val SPRING_RETURN_SECONDS = 0.12f

    /**
     * 把原始位移整形为可直接当输入用的位移。
     *
     * 处理顺序：夹紧到单位圆 → 死区内归零 → 死区外重映射到 `0..1` → 施加指数曲线。
     * **方向完全不变**（按原模长等比缩放），所以"往哪推"不会被整形改变。
     *
     * @param raw 原始位移（半径可能超过 1，会被夹紧到圆内）
     * @return 整形后的位移，半径 `0..1`；落在死区内时返回 [PadDeflection.CENTER]
     */
    fun shape(raw: PadDeflection): PadDeflection {
        val radius = raw.radius
        if (radius <= DEAD_ZONE_RADIUS) return PadDeflection.CENTER
        // 超出盘面的部分按边界算（推到盘外不应该继续加速）
        val clampedRadius = radius.coerceAtMost(1f)
        if (abs(raw.x) < 1e-6f && abs(raw.y) < 1e-6f) return PadDeflection.CENTER
        val normalized = (clampedRadius - DEAD_ZONE_RADIUS) / (1f - DEAD_ZONE_RADIUS)
        val curved = normalized.toDouble().pow(RESPONSE_EXPONENT).toFloat()
        val scale = curved / radius
        return PadDeflection(raw.x * scale, raw.y * scale)
    }

    /**
     * 行程比例（`0..1`）：整形后位移的模长，用来显示"推了多少"或做进度条。
     *
     * @param shaped 已经过 [shape] 的位移
     */
    fun travelFraction(shaped: PadDeflection): Float = shaped.radius.coerceIn(0f, 1f)
}

/** `Float.pow` 的本地包装：只为让公式读起来像公式。 */
private fun Double.pow(exponent: Float): Double = Math.pow(this, exponent.toDouble())
