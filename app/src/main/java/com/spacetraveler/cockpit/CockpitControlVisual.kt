package com.spacetraveler.cockpit

/**
 * 座舱按钮面本帧的**视觉状态**（纯数据，零 Android / 零绘制）。
 *
 * 放在领域包而不是光栅化文件里：状态由 [CockpitControlDeck] 每帧产出，
 * 领域层若反向 import 适配层（`cockpit.adapter`）就把依赖方向拧反了
 * （`modular-decoupling.mdc` §一）。
 *
 * 贴图只在它变化时重画：一次 768×224 的 Canvas + 一次 `TextureResource.create`
 * 在模拟器上约 0.8 s（KB C50），按帧重画会直接拖死帧循环。
 *
 * @param hovered 本帧被指着的按钮；`null` = 没指着
 * @param pressed 本帧按下反馈里的按钮；`null` = 没有按下反馈
 * @param enabled 本档可用按钮；不在集合里的画成低对比置灰
 * @param mode 摇杆当前模式（只影响模式按钮上的文案）
 */
data class CockpitControlVisual(
    val hovered: CockpitControlLayout.Button? = null,
    val pressed: CockpitControlLayout.Button? = null,
    val enabled: Set<CockpitControlLayout.Button> = emptySet(),
    val mode: CockpitStickMode = CockpitStickMode.TURN,
)
