package com.spacetraveler.galaxy

import com.spacetraveler.math.LinearColor

/**
 * **从星系内部看出去**时，天空模型需要的参数（与星系配方分开）。
 *
 * ## 为什么要分成两份参数
 *
 * [GalaxyParameters] 描述的是"这颗星系长什么样"（盘半径、旋臂、核球、尘埃总量）；
 * 这一份描述的是"**观察者站在里面哪一点、怎么积分**"（半径、高度、步数、对比曲线）。
 * 同一颗星系，从太阳位置看和从盘边缘看是两片不同的天；把它们混在一份参数里，
 * 光点 / 贴片 / 模型就得带上一堆与它们无关的观察者字段。
 *
 * ## 单位
 *
 * - 长度：kpc；角度：度
 * - [deepSpaceColor] 是线性光（不含显示映射），不是 sRGB
 *
 * ## 来源
 *
 * 字段取自子项目 `pre_dev_sky_lab` 的 `sky/SkyParameters.kt` 中"内部视角"用到的那一截
 * （自研）。移植日期 2026-11-15；团模式与星点 / 星云 / 星系贴片那几层的参数还没搬，
 * 等那几层移植时再加，不提前留空字段。
 *
 * @param observerRadiusKpc 观察者到星系中心的距离；默认 8.15 = 太阳到银心
 * @param observerHeightKpc 观察者离盘面的高度（kpc，正值朝北银极）
 * @param observerAzimuthDegrees 观察者在盘内的方位角：等价于把整颗星系的旋臂转一个相位
 * @param poleTiltDegrees 银道面法线相对天球 +Y 的倾角（见 [GalacticFrame]）
 * @param poleRollDegrees 绕天球 +Y 的滚转，决定银河带在天空里的走向
 * @param marchSteps 一条视线积分的步数（24–1024）；越多越快出细纹、越慢
 * @param diffuseGain 弥散光总增益（形状之外唯一的整体缩放）
 * @param bandContrastGamma 带的对比曲线：>1 压暗翅膀、保留亮脊
 * @param minimumTransmission 尘埃透射率下限，防止暗隙变成纯黑
 * @param deepSpaceColor 深空底色（相机自己的背景，不被前景尘埃吸收）
 */
class InteriorSkyParameters(
    val observerRadiusKpc: Double = DEFAULT_OBSERVER_RADIUS_KPC,
    val observerHeightKpc: Double = 0.0,
    val observerAzimuthDegrees: Double = 0.0,
    val poleTiltDegrees: Double = 32.0,
    val poleRollDegrees: Double = 18.0,
    val marchSteps: Int = 192,
    val diffuseGain: Double = 1.0,
    val bandContrastGamma: Double = 1.45,
    val minimumTransmission: Double = 0.10,
    val deepSpaceColor: LinearColor = LinearColor(0.0016, 0.0022, 0.0045),
) {
    init {
        require(observerRadiusKpc > 0.0) { "观察者半径必须为正（现在是 $observerRadiusKpc kpc）" }
        require(marchSteps in 24..1024) { "marchSteps 必须在 24–1024（现在是 $marchSteps）" }
        require(diffuseGain >= 0.0) { "diffuseGain 不能为负" }
        require(bandContrastGamma in 0.2..3.0) { "bandContrastGamma 必须在 0.2–3.0" }
        require(minimumTransmission in 0.0..1.0) { "minimumTransmission 必须在 0–1" }
    }

    companion object {
        /**
         * 太阳到银心的距离（kpc）。
         *
         * 8.15 kpc 是子项目的取值（GRAVITY 2019 的 8.178 ± 0.026 取整到两位），
         * 直接决定"银河带占天空多少"；改动它等于换了一个观察点，不是调美术。
         */
        const val DEFAULT_OBSERVER_RADIUS_KPC: Double = 8.15

        /** 出图用的步数：**设备侧实测** 192 步要 91.8 s（模拟器，256×128 包络），只能降。 */
        const val BAKE_MARCH_STEPS: Int = 64

        /**
         * 出图用的参数预设。
         *
         * 2026-11-15 模拟器实测：默认 192 步 × 256×128 包络 = **91.8 s**（后台线程，
         * 不卡帧但远超设计给天图的预算；旧自研模型同尺寸是 0.3–2 s）。
         * 步数与包络都线性影响成本，取 64 步 + 128×64 包络 ≈ 1/16 成本，
         * 逐像素抖动仍在（不会出现同心环），放大到 1024×512 后肉眼看不出差别。
         */
        fun forBake(): InteriorSkyParameters = InteriorSkyParameters(marchSteps = BAKE_MARCH_STEPS)
    }
}
