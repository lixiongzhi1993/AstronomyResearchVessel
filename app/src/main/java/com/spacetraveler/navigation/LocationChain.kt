package com.spacetraveler.navigation

import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.centerDesignationOf
import com.spacetraveler.warp.WarpLocation

/**
 * 驾驶台顶部那条"我在哪"的**四级链条**：星系团 / 星系 / 行星系 / 星体。
 *
 * ## 为什么要四级，而不是原来那句 `星系内 / 团内虚空`
 *
 * 那个字符串只说"我在哪一层"，丢掉了**名字**：玩家在团内虚空与在某个星系里
 * 看到的是同一句"团内虚空"，没法用它判断自己刚跃迁进了哪个星系。
 * 负责人 2026-11-01 明确要求按 `星系团/星系/行星系/星体` 的格式显示，
 * 缺哪一层就把那一层写成 `-`。
 *
 * ## 缺层是最常见的情况，不是异常
 *
 * 跃迁是**逐层深入**的（[WarpLocation] 的三层 id），所以：
 *
 * | 飞船在哪 | 显示 |
 * | --- | --- |
 * | 行星系旁 | `团 / 星系 / 行星系 / 中心天体` |
 * | 星系内虚空 | `团 / 星系 / - / -` |
 * | 团内虚空 | `团 / - / - / -` |
 * | 团外深空 | `- / - / - / -` |
 *
 * 用 `-` 而不是留空或写"未知"：留空会让 HUD 看起来像排版错位，
 * 而 `-` 是航海仪器上表示"这一格没有值"的既有写法。
 *
 * @param clusterName 所在星系团的名字；`null` = 不在任何星系团内
 * @param galaxyName 所在星系的名字；`null` = 不在任何星系内
 * @param planetarySystemName 所在行星系的名字；`null` = 不在任何行星系旁
 * @param bodyName 所在**星体**的名字（恒星 / 行星 / 其他星体）；`null` = 不在任何天体旁
 */
data class LocationChain(
    val clusterName: String? = null,
    val galaxyName: String? = null,
    val planetarySystemName: String? = null,
    val bodyName: String? = null,
) {

    /**
     * 界面与日志用的单行文本，例如 `Abell 3560 / Abell 3560 G1 / Abell 3560 G1-S3 / Abell 3560 G1-S3 A`。
     *
     * 分隔符两侧留空格（` / `）而不是紧凑的 `/`：项目里的天体名本身带空格
     * （`Abell 3560 G1-S3`），紧凑分隔会让玩家分不清哪一段是层级、哪一段是名字的一部分。
     */
    val readout: String
        get() =
            listOf(clusterName, galaxyName, planetarySystemName, bodyName)
                .joinToString(LEVEL_SEPARATOR) { it ?: MISSING_LEVEL }

    /** 四级是否都有值（日志与测试用，不参与显示）。 */
    val isComplete: Boolean
        get() = clusterName != null && galaxyName != null && planetarySystemName != null && bodyName != null

    companion object {

        /** 缺少某一级时的占位符。 */
        const val MISSING_LEVEL = "-"

        /** 层级之间的分隔符。见 [readout] 的注释。 */
        const val LEVEL_SEPARATOR = " / "

        /** 什么都不知道时的空链条（四级全是 `-`）。 */
        val UNKNOWN = LocationChain()
    }
}

/**
 * 由"所在层级 + id→名字表 + 已抵达的行星系"拼出四级链条。
 *
 * ## 第 4 级（星体）是谁
 *
 * 现在唯一能进入"星体层级"的方式是跃迁落点：**任何层级**的退出都会停在某个行星系
 * **中心天体**旁（速度太高，结构中心跳不出去，见 `WarpLanding` 的类注释）。
 * 所以"在行星系内"⇒"在中心天体的引力范围内"，第 4 级就是那个中心天体的显示名
 * （[centerDesignationOf]）。中心天体可以是恒星、中子星或黑洞 —— 名字本身不带类型
 * （见 [centerDesignationOf] 的注释），类型由面板上的类型标签给出。
 *
 * 行星与卫星要等**系统内的真实位移模型**落地之后才可能出现：那时飞船会有到各天体的
 * 距离，第 4 级改成"距离落在谁的引力球里"，只换本函数内部的判定，
 * 调用方（组合根）不用改。
 *
 * ## 为什么名字从外面传进来
 *
 * `WarpLocation` 只存 id（它属于飞行域，不认识名字表）。
 * 传 `nameOf` 而不是传 `WarpTargeting`，本函数就与检索器解耦、可以单测。
 *
 * @param location 飞船所在层级（三个 id）
 * @param nameOf id → 显示名；查不到时返回 `null`（那一级显示 `-`）
 * @param arrivedSystem 已抵达的行星系（用来确认"确实在中心天体旁"）；为 `null` 时仍按 id 给出名字
 * @return 四级链条；没有任何一层时返回 [LocationChain.UNKNOWN]
 */
fun locationChainOf(
    location: WarpLocation,
    nameOf: (String) -> String?,
    arrivedSystem: PlanetarySystem? = null,
): LocationChain {
    val systemId = location.systemId
    return LocationChain(
        clusterName = location.clusterId?.let(nameOf),
        galaxyName = location.galaxyId?.let(nameOf),
        // 行星系这一级：先信 id 表；表里查不到但已经生成了系统时，用系统自己的 id 兜底
        planetarySystemName = systemId?.let(nameOf) ?: arrivedSystem?.id,
        bodyName = systemId?.let { centerDesignationOf(it) },
    )
}
