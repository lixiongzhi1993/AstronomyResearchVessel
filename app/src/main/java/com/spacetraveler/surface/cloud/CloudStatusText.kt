package com.spacetraveler.surface.cloud

/**
 * `cloud status` 里「为什么现在看不见云」的两项原始读数：图层开关 + 云量来源。
 *
 * ## 为什么需要这个纯函数（BUG-0226，2026-11-29）
 *
 * 有效云量在渲染侧是 `图层可见 && 有大气 ? (覆盖 ?? 行星云量) : 0`，于是
 * **三种完全不同的原因都显示成 `云量=0.00`**：① 取证开关 `surface world cloud off` 残留；
 * ② `cloud coverage 0`；③ 天体没有大气。现场看到"云层全部消失"时，这种折合会把人引向
 * "着色器坏了"，而真正的原因在另一条命令里（且 `cloud coverage off` 不会恢复图层）。
 *
 * 把这两个输入各自印出来之后，"三种原因长一样"这件事就变成了可断言的：
 * `CloudStatusTextTest` 锁住"三种情况必须产生三个不同的字串"。
 */
object CloudStatusText {

    /**
     * 图层开关的读数（`图层=…`）。
     *
     * 关着时**必须**把恢复指令写进读数 —— 读数是现场唯一的线索来源，
     * 只印 `off` 等于让人自己去试三条命令。
     *
     * @param layerVisible 当前云图层是否可见；`null` = 地表世界还没装配，读不到
     * @return 形如 `图层=on` / `图层=off（`surface world cloud on` 恢复）` / `图层=未知`
     */
    fun layer(layerVisible: Boolean?): String =
        when (layerVisible) {
            null -> "图层=未知"
            true -> "图层=on"
            false -> "图层=off（`surface world cloud on` 恢复）"
        }

    /**
     * 云量来源的读数（`覆盖=…`）。
     *
     * 这里只说**来源**，不说结果：结果是 `云` 那份合成值，两张一起读才能分辨"覆盖被设成 0"
     * 与"图层关了"。
     *
     * @param coverageOverride 调试覆盖值（`cloud coverage`）；`null` = 用行星自己的云量
     * @return 形如 `覆盖=行星` / `覆盖=0.30`
     */
    fun coverage(coverageOverride: Float?): String =
        coverageOverride?.let { "覆盖=${"%.2f".format(it)}" } ?: "覆盖=行星"

    /**
     * 一行完整的两项读数，供 `cloud status` 拼接。
     *
     * @param layerVisible 图层可见性（`null` = 读不到）
     * @param coverageOverride 调试覆盖值（`null` = 行星云量）
     * @return 形如 `图层=on 覆盖=行星`
     */
    fun describe(layerVisible: Boolean?, coverageOverride: Float?): String =
        "${layer(layerVisible)} ${coverage(coverageOverride)}"
}
