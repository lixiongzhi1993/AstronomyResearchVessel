package com.spacetraveler.companion

import java.util.Locale

/**
 * 蜂鸟的行为模式（**行为，不是位置**）。
 *
 * 与工具面 `set_bird_mode` 的参数一一对应（`docs/design/hummingbird-companion.md` §5 / §7.1）。
 * 模式只决定"往哪飞"，位置一律由 [CompanionFlight] 逐帧积分出来 ——
 * 没有任何一个模式允许直接写坐标（第一性原理 §四）。
 */
enum class CompanionMode(
    /** 调试指令与日志里用的名字（小写，唯一口径）。 */
    val wireName: String,
    /** 中文名（日志与回执用）。 */
    val designName: String,
) {
    /** 悬停在眼前 0.55 m（跟随头位，滞后 0.25 s）。唤醒后的默认态。 */
    HOVER("hover", "悬停"),

    /** 同悬停点，但跟头更慢：玩家走动时鸟不贴脸。 */
    FOLLOW("follow", "跟随"),

    /** 飞向指定锚点，到位后栖停（`fly_to` 的默认语义）。 */
    LEAD("lead", "引导"),

    /** 栖停在指定锚点上方 0.10 m，不再跟随玩家。 */
    PERCH("perch", "栖停"),

    /** 不召唤：飞回眼前的待机位并停在那里。 */
    OFF("off", "待机"),
    ;

    companion object {
        /**
         * 解析调试 / 工具面传来的模式名。
         *
         * 接受中文设计名与英文 `wireName`；去空格、小写。
         *
         * @return 解析出来的模式；不认识返回 `null`（调用方负责报"不支持的模式"）
         */
        fun parse(text: String): CompanionMode? {
            val key = text.trim().lowercase(Locale.US)
            return entries.firstOrNull { it.wireName == key || it.designName == key }
        }
    }
}
