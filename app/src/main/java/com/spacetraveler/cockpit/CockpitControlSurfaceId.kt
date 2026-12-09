package com.spacetraveler.cockpit

/**
 * 座舱按钮面板在**空间点击路由**里的稳定 id（领域层，迁移账本与适配层共用）。
 *
 * 单独一个常量而不是内联字符串：架构闸（`SpatialInputRules`）要拿它去源码里找字面量，
 * 两处各写一遍就会漂移。表现层的 `CockpitControlSurface` 只**引用**它 —— 一个 id 只有一处定义。
 */
object CockpitControlSurfaceId {

    /** 速度推杆后方的 3 个速度按钮（速度 Min / 0 / Max）。 */
    const val THROTTLE_BUTTONS: String = "cockpit.throttle.buttons"

    /** 飞行摇杆后方的模式切换按钮。 */
    const val STICK_BUTTON: String = "cockpit.stick.button"

    /**
     * 某块面板对应的路由 id。
     *
     * @param panel 面板
     */
    fun of(panel: CockpitControlLayout.Panel): String =
        when (panel) {
            CockpitControlLayout.Panel.THROTTLE -> THROTTLE_BUTTONS
            CockpitControlLayout.Panel.STICK -> STICK_BUTTON
        }
}
