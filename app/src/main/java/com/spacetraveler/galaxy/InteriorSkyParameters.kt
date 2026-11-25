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
    /**
     * 内景天图里尘埃不透明度的压缩系数（1 = 物理值）。
     *
     * 为什么不是 1：尘埃用 `exp(-|y − 中面|/h)` 的解析薄片铺满盘面，`h` 只有 75 pc，
     * 观察者又落在中面上，于是 `b = 0` 的视线可以整条躺在薄片里走 16 kpc，
     * 累积 `A_V ≈ 2.5 mag`（未加波纹时 8.9）——把银河带正中间刻成一条 360° 的暗槽。
     * 真实银河的暗带是**团块化的、偏轴的**，不会在中心线上等宽地连续一条（大裂隙也
     * 只覆盖部分银经、并且偏离几何中线）。外景视角的尘埃**不受这个系数影响**（见
     * [GalaxyParameters.dustTauPerKpc]），因为从外面看穿过薄片的路径只有 0.2 kpc，
     * 暗纹正好落在"看得见"的量级。
     *
     * 所以这是**显示层的取舍**，不是物理量：内景保留一点斑驳的暗纹，但不许它压住中心线。
     * 与 [bandContrastGamma] 同类——那个也是"按眼睛适应性定的曲线"，不是观测常数。
     */
    val dustOpacityScale: Double = INTERIOR_DUST_OPACITY_SCALE,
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
        require(dustOpacityScale in 0.0..1.0) { "dustOpacityScale 必须在 0–1（现在是 $dustOpacityScale）" }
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
         * 内景尘埃不透明度的默认压缩系数（见 [InteriorSkyParameters.dustOpacityScale]）。
         *
         * 0.10 是 2026-11-24 按中心线剖面定的：不压缩时 `l = 0°` 的 `b = 0` 只剩峰值的 0.28
         * （加波纹后 0.51），压到 0.20 是 0.85，压到 0.10 是 0.93 —— 中心线回到峰值一侧，
         * 仍留有 0.8 mag 的斑驳暗纹（`A_V` 取自 [InteriorSkyRadianceSample.extinctionAv]）。
         * 这是**显示取舍**，不是观测常数；换星系配方时跟着重看一遍即可。
         */
        const val INTERIOR_DUST_OPACITY_SCALE: Double = 0.10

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
