package com.spacetraveler.surface.cloud

/**
 * GPU 云穹顶着色器（`cloudDome.glsl`）的**步进预算**在 Kotlin 侧的唯一副本。
 *
 * 为什么要有这一份：`T3-CLOUD` 读数行要把"这一帧用了多少步"打进日志，而步数只写在 GLSL 里。
 * 如果日志自己写死 `8+2`，改着色器时必然忘改日志（2026-11-28 就是这样漂的：着色器已改成
 * 16/12/4，日志还印 `步=8+2`）。这里集中一份，日志读它，并由
 * `CloudDomeShaderParityTest.步进预算必须与着色器常量同值` 逐项比对 GLSL 文本 ——
 * 两边不一致时单测红，不会静默漂。
 *
 * 取值依据见 `docs/design/tellux-visual-alignment.md` §2.2 / §2.2.1：
 * 16/12/4 是按"横带消除"的判据定的，真机帧预算未验证，降档顺序写在该节。
 */
object CloudDomeGpuSteps {

    /** 低云主步进（650 m 层 ⇒ 约 40.6 m/步）。是"像不像体积云"的主体，最后才降。 */
    const val LOW: Int = 16

    /** 中云主步进（1200 m 层 ⇒ 约 100 m/步）。真机不够时**先降这一档**（12 → 8）。 */
    const val MID: Int = 12

    /** 高云主步进（500 m 层 ⇒ 约 125 m/步）。第二降档位（4 → 2）。 */
    const val HIGH: Int = 4

    /** 向阳光学厚度的每样本步数（tellux low 档同值）。 */
    const val LIGHT: Int = 2

    /**
     * 日志用读法：`16+12+4`。
     *
     * 不带"总步数"之类的派生量：`T3-CLOUD` 一行是给人对账用的，
     * 粘成 `32` 之后就没法判断是哪一层被改过。
     */
    val readout: String get() = "$LOW+$MID+$HIGH"
}
