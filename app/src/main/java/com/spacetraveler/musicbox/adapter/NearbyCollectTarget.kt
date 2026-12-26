package com.spacetraveler.musicbox.adapter

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.math.fnv1a64
import com.spacetraveler.musicbox.CollectRules
import com.spacetraveler.musicbox.body.BodyBakeSpec
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyIdentity
import com.spacetraveler.musicbox.body.BodyIdentityCodec
import com.spacetraveler.musicbox.body.BodyModelSpec
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetRings
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.centerDesignationOf

/**
 * 「附近天体」在**本系里**的身份引用。
 *
 * ## 为什么用引用而不是直接存 `Planet` / `Moon`
 *
 * 宿主每帧只挑"离地最低的那一颗"，挑的时候手里只有循环下标与卫星名。
 * 存下引用（而不是对象）让"哪一颗"这件事可比较（`data class` 的等值），
 * 换系 / 换天体时一眼能看出变了没有；真正的对象由 [NearbyCollectTarget.system] 现查，
 * 于是行星系重生成之后也不会拿着一颗已经不在系里的旧对象。
 *
 * 中心天体使用独立的光球或黑洞外观，和行星、卫星共用收藏距离判定。
 */
sealed interface NearbyBodyRef {

    /** 行星系中心天体（发光体或黑洞）。 */
    data object Center : NearbyBodyRef

    /** 绕中心公转的白矮星或中子星。 */
    data class CompanionStar(val index: Int) : NearbyBodyRef

    /**
     * 行星。
     *
     * @param index 在 `PlanetarySystem.planets` 里的下标（与 `applyProximity` 的循环下标同一份）
     */
    data class Planet(val index: Int) : NearbyBodyRef

    /**
     * 卫星。
     *
     * @param name 卫星名（同时是 `WarpTarget.id`，见 `Moon` 的类注释）
     */
    data class Moon(val name: String) : NearbyBodyRef
}

/**
 * 宿主此刻「附近的那颗天体」（设计 §3.1 的输入）。
 *
 * ## 为什么是可变对象而不是 `data class`
 *
 * 宿主**每帧**喂一次。离地高度在飞行中一直在变，把它放进 `data class` 就意味着
 * 每帧一个新对象 + 每帧一次深比较（对象里挂着整个 `PlanetarySystem`），而平板只关心
 * "天体换没换"和"能不能收藏翻边了没有"。所以身份（[ref] / [label]）只读，
 * 读数（[radiusAu] / [altitudeAu]）由 `MusicBoxSystem.updateNearbyBody` 原地覆盖。
 *
 * 写者只有一个：`MusicBoxSystem.updateNearbyBody`（单一所有者，见 `modular-decoupling.mdc`）。
 *
 * @param system 当前所在行星系（查 [ref] 指向的 `Planet` / `Moon` 用）
 * @param ref 天体身份
 * @param label 天体显示名（与航点 / `systemBodyList()` 同一份，档案里的 `originBodyLabel`）
 */
class NearbyCollectTarget(
    val system: PlanetarySystem,
    val ref: NearbyBodyRef,
    val label: String,
) {

    /** 天体最低带半径（AU）；由 `MusicBoxSystem.updateNearbyBody` 每帧刷新。 */
    var radiusAu: Double = 0.0

    /** 离地高度（AU，可为负 = 穿进地形）；由 `MusicBoxSystem.updateNearbyBody` 每帧刷新。 */
    var altitudeAu: Double = Double.POSITIVE_INFINITY

    /** 现在能不能收藏（判据只有 [CollectRules] 一份）。 */
    val collectable: Boolean
        get() = CollectRules.isCollectable(altitudeAu = altitudeAu, radiusAu = radiusAu)
}

/**
 * 把「附近天体」还原成自包含档案（设计 §3.2 / §4）。
 *
 * ## 为什么这层在适配层，不在领域层
 *
 * 档案的四段（身份 / 外观 / 模型 / 烘焙）全是纯数据，但"用哪个半径、哪个种子、哪套外观"
 * 必须问 `universe` / `surface`（`PlanetLanding` / `PlanetAppearanceSource`）。
 * 领域层（`musicbox/body`）不认识生成侧对象，所以映射放在这里 —— 与
 * `MusicBoxPanelAdapter` 把 `PlaybackArbiter` 翻成 UI 行是同一条分工。
 *
 * ## 与 `music demo` 的关系
 *
 * 演示天体（`MusicBoxSystem.addDemoBodies`）走的是固定配方；产品路径必须是**同一颗天体**
 * 在收藏前后看起来一样，所以这里取的是 T1 / T2 / 顶点色共用的那两个来源：
 * 半径与种子来自 `PlanetLanding.bodyScaleOf`，外观来自 `PlanetAppearanceSource.appearanceOf`。
 * 任何一处换成别的口径，玩家收藏到的模型就会和他在窗外看到的不一样。
 */
object NearbyCollectSource {

    /** 千米与米的换算（档案里存千米，天体尺度内部是米）。 */
    private const val METERS_PER_KILOMETER: Double = 1_000.0

    /** 卫星的档案类别（设计 §4.1 的 `bodyClass` 是字符串，容忍旧档出现新类别）。 */
    private const val MOON_BODY_CLASS: String = "MOON"

    /**
     * 由「附近天体」造一份可落盘的档案。
     *
     * @param target 宿主喂来的最近天体
     * @return 档案；`null` = 引用失效或没有有效半径
     */
    fun descriptorOf(target: NearbyCollectTarget): BodyDescriptor? =
        when (val ref = target.ref) {
            NearbyBodyRef.Center -> stellarDescriptor(
                target, centerDesignationOf(target.system.id), target.system.centerKind, target.system.centerMassSolar,
            )
            is NearbyBodyRef.CompanionStar -> target.system.companions.getOrNull(ref.index)?.let {
                stellarDescriptor(target, it.name, it.kind, it.massSolar)
            }
            is NearbyBodyRef.Planet -> {
                val planet = target.system.planets.getOrNull(ref.index)
                if (planet == null) {
                    null
                } else {
                    buildDescriptor(
                        systemId = target.system.id,
                        label = target.label,
                        scale = PlanetLanding.bodyScaleOf(planet),
                        bodyClass = planet.kind.name,
                        landingClass = PlanetLanding.landingClassOf(planet).name,
                        appearanceKind = PlanetLanding.surfaceKindOf(planet),
                        planetName = planet.name,
                    )
                }
            }
            is NearbyBodyRef.Moon -> {
                val moon = target.system.moons.firstOrNull { it.name == ref.name }
                if (moon == null) {
                    null
                } else {
                    buildDescriptor(
                        systemId = target.system.id,
                        label = target.label,
                        scale = PlanetLanding.bodyScaleOf(target.system.id, moon),
                        bodyClass = MOON_BODY_CLASS,
                        landingClass = PlanetLanding.landingClassOf(target.system.id, moon).name,
                        // 卫星一律固体（太阳系里没有气态卫星），与 `PlanetLanding.profileOf` 同口径
                        appearanceKind = PlanetSurfaceKind.ROCKY,
                    )
                }
            }
        }

    private fun stellarDescriptor(
        target: NearbyCollectTarget,
        id: String,
        kind: SystemCenterKind,
        massSolar: Double,
    ): BodyDescriptor? {
        val system = target.system
        val radiusM = PlanetLanding.centerProfileOf(kind, massSolar)?.surfaceRadiusM ?: return null
        val radiusKm = radiusM / METERS_PER_KILOMETER
        // 虚拟星系的显示名会随观察方向变。商店与附近收藏必须指向同一个中心。
        val seed = fnv1a64("star/$id")
        return BodyDescriptor(
            identity = BodyIdentity(
                fingerprint = BodyIdentityCodec.fingerprintOf(system.id, id, radiusKm, seed),
                originSystemId = system.id,
                originBodyLabel = target.label,
                displayName = target.label,
                bodyClass = kind.name,
                landingClass = PlanetLanding.landingClassOfCenter(kind).name,
                radiusKm = radiusKm,
                collectedAtMs = System.currentTimeMillis(),
            ),
            // 兼容 v1 的必填外观字段。光球使用独立采样器，不使用地表色板。
            appearance = PlanetAppearance.of(PlanetPreset.MOON, seed),
            stellarTemperatureK = kind.temperatureK(massSolar),
            rings = null,
            model = BodyModelSpec(),
            bake = BodyBakeSpec(),
        )
    }

    /**
     * 四段档案的公共装配。
     *
     * @param systemId 来源行星系 id（指纹与溯源的第一段）
     * @param label 天体显示名（同时是 `originBodyLabel` 与默认展示名）
     * @param scale 天体尺度（半径 / 种子 / 气候的唯一来源，与 T1 / T2 共用）
     * @param bodyClass 档案里的天体类别字符串（`PlanetKind.name` / `"MOON"`）
     * @param landingClass 档案里的着陆类别字符串（`LandingBodyClass.name`）
     * @param appearanceKind 表面类别（决定色板 / 云量 / 大气）
     */
    private fun buildDescriptor(
        systemId: String,
        label: String,
        scale: BodyScale,
        bodyClass: String,
        landingClass: String,
        appearanceKind: PlanetSurfaceKind,
        planetName: String? = null,
    ): BodyDescriptor {
        val rings = planetName?.let { PlanetRings.ringSystemOf(it, scale.seed) }
        val radiusKm = scale.radiusM / METERS_PER_KILOMETER
        return BodyDescriptor(
            identity =
                BodyIdentity(
                    // 指纹与"同一颗天体重复收藏"共用一条公式（系统 id | 天体名 | 半径 | 种子）
                    fingerprint = BodyIdentityCodec.fingerprintOf(systemId, label, radiusKm, scale.seed),
                    originSystemId = systemId,
                    originBodyLabel = label,
                    // 首次收藏时展示名就用天体名：玩家看一眼就知道这颗是"火星"
                    displayName = label,
                    bodyClass = bodyClass,
                    landingClass = landingClass,
                    radiusKm = radiusKm,
                    collectedAtMs = System.currentTimeMillis(),
                ),
            appearance = PlanetAppearanceSource.appearanceOf(kind = appearanceKind, body = scale),
            assetSeed = scale.seed,
            surfaceStyle = scale.surface?.style,
            // 离线环带与用户外观包在后台定格，未提供图片时沿用程序星环。
            rings = rings,
            model = BodyModelSpec(hasRingMesh = rings != null),
            bake = BodyBakeSpec(),
        )
    }
}
