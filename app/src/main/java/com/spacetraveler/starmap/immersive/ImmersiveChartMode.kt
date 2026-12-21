package com.spacetraveler.starmap.immersive

/**
 * 三维星图的**承载方式**：新沉浸式立方体星图，或旧的桌面沙盘星图（兜底）。
 *
 * 需求原话："原来的 3 维星图同样保留留作兜底"。所以两种实现都必须在，
 * 由玩家设置 / 组合根选一个 —— 不在渲染循环里写 `if`。
 *
 * | 模式 | 使用方式 | 交互 |
 * | --- | --- | --- |
 * | [IMMERSIVE] | 玩家走进立方体区域 | 平移 + 缩放，无旋转 |
 * | [TABLETOP] | 桌面沙盘 | 旧星图的注视 / 手势 / 准星 |
 *
 * @param displayName 玩家可见名（平板设置页的读数）
 */
enum class ImmersiveChartMode(val displayName: String) {

    /** 新的沉浸式立方体星图（默认）。 */
    IMMERSIVE("沉浸式"),

    /** 旧的桌面沙盘星图：新星图不可用 / 玩家显式选择时兜底。 */
    TABLETOP("桌面沙盘"),
    ;

    /** 兜底模式：新星图资源缺失或初始化失败时切到它。 */
    val fallback: ImmersiveChartMode get() = TABLETOP

    companion object {

        /** 默认模式：先上新星图，失败由组合根 [fallback]。 */
        val DEFAULT: ImmersiveChartMode = IMMERSIVE

        /**
         * 从持久化字符串还原；认不出 / 没存过时取 [DEFAULT]。
         *
         * @param stored 偏好文件里的名字
         */
        fun fromStoredName(stored: String?): ImmersiveChartMode =
            entries.firstOrNull { it.name == stored } ?: DEFAULT
    }
}
