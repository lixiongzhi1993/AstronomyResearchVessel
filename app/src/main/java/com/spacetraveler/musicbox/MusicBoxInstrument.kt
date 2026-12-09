package com.spacetraveler.musicbox

/**
 * 天体唱片机的**中心乐器**（配置项，不是宏开关）。
 *
 * ## 为什么单独一个文件
 *
 * 同一个取值有三个读者：偏好设置（[com.spacetraveler.settings.MusicBoxSettings]）、
 * 装配层（`MusicBoxSystem` 决定挂哪份 GLB）、调试指令回执。三处各写一次
 * `if (name == "pipa")` 就会出现"设置页说琵琶、实际挂的是钢琴"这类漂移，
 * 所以归一化只留这里一份。
 *
 * ## 取值口径
 *
 * 只认 `piano` / `pipa` 两个值；其它任何输入（大小写、前后空格、旧版本写坏的值）
 * **一律回落到钢琴**。不做"未知值保留原样"——那会让渲染层拿到一个没有资产路径的名字。
 */
object MusicBoxInstrument {

    /** 钢琴（默认，`MusicBoxAssets.PIANO_PATH`）。 */
    const val PIANO: String = "piano"

    /** 琵琶（`MusicBoxAssets.PIPA_PATH`）。 */
    const val PIPA: String = "pipa"

    /**
     * 归一化一个外部输入。
     *
     * @param raw 偏好里读出的值 / 调试指令里写的值；`null` 视为未设置
     * @return [PIANO] 或 [PIPA]，永不返回其它字符串
     */
    fun normalize(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.equals(PIPA, ignoreCase = true)) PIPA else PIANO
    }
}
