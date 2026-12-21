package com.spacetraveler.universe

/**
 * 图集里每一格**该是什么颜色**：把"形状"与"配色"接到同一份规则上。
 *
 * ## 为什么色度要进贴图（而不是继续用顶点色）
 *
 * 一个四边形只有 4 个顶点，顶点色只能表达**整块一个颜色**。而星系要的是
 * "核球偏红、旋臂偏蓝、HII 结偏粉"——这是**格内逐像素**的差异，
 * 只有在烘贴图时逐像素写入才可能实现（顶点色做不到）。
 *
 * 于是把颜色分成两半：
 *
 * | 谁 | 承担什么 | 在哪 |
 * | --- | --- | --- |
 * | 贴图像素 | 色度（[deepSkyTileChroma]）× 强度 | [DeepSkyAtlas] 逐像素烘 |
 * | 顶点色 | 只承担亮度（星等 / `SurfBr`） | `DeepSkyMesh` / `VoidGalaxyMesh` |
 *
 * 两者相乘仍是"色度 × 亮度"，与旧的"顶点色带 tint"语义一致，
 * 只是色度从"每天体一个常数"变成"每个像素各算一遍"。
 *
 * ## 哪些格烘色、哪些格不烘
 *
 * | 格 | 配色来源 | 是否烘进贴图 |
 * | --- | --- | --- |
 * | 0–25 星系（椭圆 / 旋涡 / 棒旋 / 透鏡 / 不规则） | [GalaxySpectrum]：核球老星族 + 旋臂年轻星族 + HII 结 | ✅ |
 * | 26 弥散辉光 | 由天体类型决定（暗星云 / 形态未知的星系共用这一格） | ❌ 灰阶，颜色走顶点色 |
 * | 27 星团颗粒 | 由类型决定（球状星团偏黄、疏散星团偏蓝，共用这一格） | ❌ 同上 |
 * | 28 行星状星云壳层 | [NebulaSpectrum] 的行星状星云谱线 | ✅ |
 * | 29 HII 团块 | [NebulaSpectrum] 的电离氢区谱线 | ✅ |
 * | 30 超新星遗迹壳层 | [NebulaSpectrum] 的遗迹谱线 | ✅ |
 * | 31 反射星云晕 | [NebulaSpectrum] 的照明星连续谱 | ✅ |
 *
 * 26 / 27 不烘色是**故意的**：这两格被多个类型共用（球状与疏散星团、暗星云与形态未知的星系），
 * 烘一个颜色进去就等于给它们编了一个共同的颜色，比"沿用类型 tint"更错。
 *
 * ## 约定
 *
 * 返回值是**显示编码的 sRGB**（与顶点色、`GalaxySpectrum`、`NebulaSpectrum` 同一空间），
 * 最亮通道 = 1（只表色度）。烘贴图时乘 0–1 的强度，再转成 0–255 的字节。
 */

/**
 * 某格在某坐标处的**色度**。
 *
 * @param tileIndex 图集格号（`deepSkyTileOf` / `tileOfGalaxyMorphology` 的输出）
 * @param nx 格内横坐标 `−1..1`
 * @param ny 格内纵坐标 `−1..1`
 * @return 显示编码 sRGB（最亮通道 = 1）；该格不烘色时返回 `null`
 */
internal fun deepSkyTileChroma(tileIndex: Int, nx: Float, ny: Float): Triple<Float, Float, Float>? {
    when {
        tileIndex < TILE_ELLIPTICAL_BASE -> return null
        tileIndex <= TILE_IRREGULAR -> {
            val structure = deepSkyGalaxyStructure(tileIndex, nx, ny) ?: return null
            return GalaxySpectrum.colorOf(structure)
        }
        tileIndex == TILE_PLANETARY_RING -> return NebulaSpectrum.displayColorOf(DeepSkyType.PLANETARY_NEBULA)
        tileIndex == TILE_HII_PATCHES -> return NebulaSpectrum.displayColorOf(DeepSkyType.HII_REGION)
        tileIndex == TILE_SUPERNOVA_SHELL -> return NebulaSpectrum.displayColorOf(DeepSkyType.SUPERNOVA_REMNANT)
        tileIndex == TILE_REFLECTION_HAZE -> return NebulaSpectrum.displayColorOf(DeepSkyType.REFLECTION_NEBULA)
        else -> return null
    }
}

/**
 * 该格的色度是否已经烘进贴图。
 *
 * 顶点色的分工靠它决定：**烘了色的格顶点色只给亮度**（白的 × 亮度），
 * 没烘的格仍由顶点色带色度。两者搞反的症状很直白：
 * 星系会被再乘一遍类型 tint（旋臂的蓝被星系的蓝再压一次，变成灰青）。
 *
 * @param tileIndex 图集格号
 * @return 已烘色返回 `true`
 */
internal fun isDeepSkyTileColorBaked(tileIndex: Int): Boolean =
    tileIndex in TILE_ELLIPTICAL_BASE..TILE_IRREGULAR ||
        tileIndex == TILE_PLANETARY_RING ||
        tileIndex == TILE_HII_PATCHES ||
        tileIndex == TILE_SUPERNOVA_SHELL ||
        tileIndex == TILE_REFLECTION_HAZE
