package com.spacetraveler.skin

/**
 * 「哪一颗天体是真实地球」的**唯一**判据。
 *
 * ## 为什么必须集中成一个对象
 *
 * 真实地球数据只有一份。项目里至少三处要问"这颗是不是地球"：
 *
 * | 用处 | 位置 |
 * | --- | --- |
 * | 地面 / 球面代理用真实反照率 | `surface/EarthSkinSurfacePainter.EarthSkinSuitability` |
 * | 窗外圆面（T0）烘真实大洲 | `universe/BodyImpostorMesh` → `BodyDiscSkin.EARTH` |
 * | 未来 T2 / T3 的 GPU 皮肤 | 待做（`ADR-0023` E1/E2） |
 *
 * 三处各写一个字面量 `"地球"` 的话，改资产口径时必然有一处漏掉 ——
 * 漏掉的那一处就会退化成"某颗行星显示别的地貌"，而症状（"颜色不对"）极难定位。
 *
 * ## 为什么判名字而不是 id
 *
 * 上游拿到的是显示名（`VirtualDesignation.planetNameOf` 对真实系统保留原名）。
 * 真实系统的行星 id 与名字在 `SolarSystem` 里是同一份数据（`PlanetSeed("地球", …)`），
 * 而窗外 impostor 那条链上只有 `SkyBody.label` / `SkyBody.bodyId`。
 * 等天体生成侧给出"有真实数据的行星"身份字段（`ADR-0023` §8 待办），这里改成按 id 匹配，
 * 资产目录同步改成按 id 命名 —— **改这一处就够**。
 */
object EarthIdentity {

    /**
     * 真实地球在**所有**天体表里的名字。
     *
     * 取中文正式名而不是 "earth"：`SolarSystem.kt` 的 `PlanetSeed`、`WarpTarget`、
     * 舷窗 `label` 三处用的都是这一个串（`Grep "地球"` 可核对）。
     */
    const val EARTH_BODY_NAME = "地球"

    /**
     * 这个名字是不是真实地球。
     *
     * @param name 天体名（行星 `Planet.name` / `SkyBody.label` / 代理 `label`）
     * @return `true` = 这一份真实数据就是它的
     */
    fun isEarth(name: String?): Boolean = name == EARTH_BODY_NAME
}
