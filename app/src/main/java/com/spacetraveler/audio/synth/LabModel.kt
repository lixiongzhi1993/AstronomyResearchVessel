// 实验室的数据模型：声音类型、宏观旋钮、渲染计划。
//
// 这个文件**不依赖任何桌面 API**（AWT / Swing / javax.sound），
// 和 `DockedGrand.kt`、`Mix.kt`、`Dsp.kt` 一起可以原样搬进游戏或 Android 模块。
// 可视化在 `SoundImage.kt`，试听/导出在 `Player.kt`，界面在 `SoundLabView.kt`。
package com.spacetraveler.audio.synth

enum class SoundType(
    val id: String,
    val title: String,
    val subtitle: String,
    val defaultDuration: Double,
    val durationRange: ClosedFloatingPointRange<Double>,
) {
    JUMP_APPROACH(
        id = "jump",
        title = "跃迁出口 · 急刹靠近",
        subtitle = "重---重--重-重 · 电子节拍/轰鸣/气爆/震颤/剪切（一次性音效）",
        defaultDuration = 5.0,
        durationRange = 2.0..30.0,
    ),
    DOCKED_GRAND(
        id = "dock",
        title = "停靠恒星 · 宏大空灵",
        subtitle = "跃迁结束、停靠在恒星旁的背景音乐：无鼓点，可有人声/旋律，seed 决定底色",
        defaultDuration = 72.0,
        durationRange = 30.0..150.0,
    ),
    ;

    companion object {
        fun fromId(id: String): SoundType = entries.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("未知音效类型：$id（可选 ${entries.joinToString { it.id }}）")
    }
}

/** 每个类型共用五个宏观旋钮，含义按类型在 UI 里给出说明。 */
data class LabControls(
    val intensity: Double = 0.62,
    val duration: Double = 5.0,
    val brightness: Double = 0.5,
    val texture: Double = 0.5,
    val space: Double = 0.55,
    val endingSlam: Boolean = true,
    val seamlessLoop: Boolean = false,
) {
    fun clamped(type: SoundType): LabControls = copy(
        intensity = intensity.coerceIn(0.0, 1.0),
        duration = duration.coerceIn(type.durationRange.start, type.durationRange.endInclusive),
        brightness = brightness.coerceIn(0.0, 1.0),
        texture = texture.coerceIn(0.0, 1.0),
        space = space.coerceIn(0.0, 1.0),
    )
}

data class SliderSpec(
    val key: String,
    val label: String,
    val hint: String,
    val min: Double,
    val max: Double,
    val step: Double,
    val default: Double,
    val unit: String = "",
)

/** UI 用的参数表：同时给出默认值，切换类型时直接复用。 */
object LabParams {
    private val dockCommon = listOf(
        SliderSpec("intensity", "体量", "次低音的厚度与整体能量", 0.0, 1.0, 0.01, 0.62),
        SliderSpec("brightness", "明亮", "空气层与光晕层的高频；越低越暗、越沉", 0.0, 1.0, 0.01, 0.5),
        SliderSpec("texture", "气息", "星风呼吸与潮汐渐强的细节", 0.0, 1.0, 0.01, 0.5),
        SliderSpec("space", "空间", "混响长度与声场宽度", 0.0, 1.0, 0.01, 0.55),
    )

    /**
     * 跃迁段**不再和音乐共用**那五个旋钮。
     * 它的参数是"节奏曲线 + 五个音效层的音量"，由 UI 单独排布（见 `JumpPanel`），
     * 这里只保留两者都需要的"时长"。
     */
    fun sliders(type: SoundType): List<SliderSpec> {
        val duration = SliderSpec(
            "duration",
            "时长",
            "生成长度；跃迁段默认 5 s（最少 2 s），停靠铺底建议 60–90 s",
            type.durationRange.start,
            type.durationRange.endInclusive,
            1.0,
            type.defaultDuration,
            " s",
        )
        return when (type) {
            SoundType.JUMP_APPROACH -> listOf(duration)
            SoundType.DOCKED_GRAND -> listOf(dockCommon[0], duration, dockCommon[1], dockCommon[2], dockCommon[3])
        }
    }

    fun defaults(type: SoundType): LabControls = LabControls(
        intensity = 0.62,
        duration = type.defaultDuration,
        brightness = 0.5,
        texture = 0.5,
        space = 0.55,
    )
}

/**
 * 渲染时记录的"计划"数据：进配方，也进测试。
 *
 * 不参与音频，只把"节奏越来越急促""seed 换了底色"这类说法
 * 变成可打印、可断言的数字。
 */
class RenderPlan {
    val recipe = linkedMapOf<String, String>()
    var grooveStartSeconds: Double = 0.0
    var grooveEndSeconds: Double = 0.0
    var densityStart: Double = 0.0
    var densityEnd: Double = 0.0
}
