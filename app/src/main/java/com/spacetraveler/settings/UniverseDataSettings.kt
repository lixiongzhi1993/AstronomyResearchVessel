package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * **宇宙数据模式设置**：是否允许用生成的天体把宇宙填满。
 *
 * ## 它到底控制什么
 *
 * | 开关 | 锁定 / 跃迁可达的层级 | 窗外 |
 * | --- | --- | --- |
 * | **开**（默认） | 星表里的群 → 生成星系 → 生成行星系 → 天体，可以一路落到行星系 | 生成物（虚拟命名） |
 * | **关** | 只到"该目标有真实数据的最高层级"：只有星系数据就停在星系旁，只有群数据就停在群旁 | 只有星表基线与统计雾 |
 *
 * 完整规则见 `docs/design/virtual-body-mode.md`；名词见 `docs/glossary.md` §12.2
 * 「虚拟天体开关」「停靠层级」。
 *
 * ## 唯一写者
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板「设置 → 宇宙数据」 | 拨 [setVirtualBodiesEnabled] |
 * | 调试指令（将来） | 也走这里，不另开一套状态 |
 *
 * ## 为什么默认**开**
 *
 * 关掉之后，可观测宇宙里 99.98% 的体积没有可停靠对象（真实群数据只到 2.52 Gly，
 * 见 `docs/changes/2026-11-16-chart-data-authenticity-and-lazy-targets.md`）。
 * 新玩家第一次玩就遇到"锁在光点上什么也看不到"是更糟的默认值。
 *
 * ## 生效时机：只影响**下一段**锁定 / 跃迁
 *
 * 已经停靠的位置不因切换而改变：正在一个生成的行星系里看行星，关掉开关不会把人踢出去。
 * 这条不是偷懒 —— 中途改终点会让 HUD 的"所在层级"与窗外内容对不上，
 * 那种不一致比"开关看起来没立刻生效"更难解释。
 *
 * @param context 用于打开应用私有偏好文件
 */
class UniverseDataSettings(context: Context) {

    /** 偏好文件（与画质 / 导航球 / 分级渲染共用一个，键名互相独立）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /**
     * 是否开启虚拟天体（用生成物填满宇宙）。
     *
     * Compose 可观察：平板设置页读它显示"开 / 关"，组合根在锁定 / 跃迁时读它筛层级。
     */
    var virtualBodiesEnabled: Boolean by
        mutableStateOf(preferences.getBoolean(KEY_VIRTUAL_BODIES, DEFAULT_VIRTUAL_BODIES_ENABLED))
        private set

    /**
     * 打开 / 关闭虚拟天体。
     *
     * @param enabled `true` = 允许生成物进入目标链；`false` = 只用真实数据，停靠层级上延
     * @return 值真的变了返回 `true`（组合根据此打日志）
     */
    fun setVirtualBodiesEnabled(enabled: Boolean): Boolean {
        if (enabled == virtualBodiesEnabled) return false
        virtualBodiesEnabled = enabled
        preferences.edit().putBoolean(KEY_VIRTUAL_BODIES, enabled).apply()
        return true
    }

    /** 状态行用：`开（生成天体可抵达）` / `关（只到有真实数据的层级）`。 */
    fun virtualBodiesLabel(): String =
        if (virtualBodiesEnabled) "开" else "关"

    /**
     * 界面上那一句解释。放在这里而不是 Compose 里，是因为调试日志也要用同一句口径
     * （避免"界面说一套、日志说一套"）。
     */
    fun virtualBodiesExplanation(): String =
        if (virtualBodiesEnabled) {
            "星表里没有数据的层级由种子生成，可以一路落到行星系；生成物一律标为「(虚拟)未知…」。"
        } else {
            "只用真实天文数据：目标只到有真实数据的最高层级（星系团 / 星系 / 行星系），" +
                "不再生成内部结构。已知：星系表里没有距离的天体（如仙女座）因此不可抵达。"
        }

    private companion object {
        /** 与画质 / 导航球 / 分级渲染共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 开关的键。改名会让老玩家的选择失效，不要动。 */
        const val KEY_VIRTUAL_BODIES = "universe.virtual_bodies"
    }
}

/**
 * 「开启虚拟天体」的默认值：**开**。
 *
 * 依据见类注释（关闭后 99.98% 的体积没有可停靠对象）。改这个常量等于改新玩家的第一印象，
 * 必须与 `docs/design/virtual-body-mode.md` §1 一起改。
 */
const val DEFAULT_VIRTUAL_BODIES_ENABLED: Boolean = true
