package com.spacetraveler.musicbox.body

import com.spacetraveler.celestial.appearance.AtmosphereSpec
import com.spacetraveler.celestial.appearance.LightSpec
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.planet.SurfaceStyle
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.celestial.appearance.SurfaceKind
import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.ring.RingArc
import com.spacetraveler.celestial.ring.RingBand
import com.spacetraveler.celestial.ring.RingSystemSpec
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.musicbox.JsonCodec
import com.spacetraveler.musicbox.JsonValue
import com.spacetraveler.musicbox.json
import com.spacetraveler.musicbox.jsonArray
import com.spacetraveler.musicbox.jsonArrayOfDoubles
import com.spacetraveler.musicbox.jsonObject

/**
 * `body.json` 的编解码：内存 [BodyDescriptor] ↔ JSON 文本。
 *
 * ## 两条纪律
 *
 * 1. **颜色存 0–1 线性值**，不存 sRGB 整数 —— 避免二次转换漂移；
 *    编码走 [LinearColor] 的三个 `Double`，解码原样读回，不做任何 gamma。
 * 2. **任何一处不可信都整体返回 `null`**，绝不"尽力拼一个"：
 *    外来唱片的档案可能被手改过，半可信的档案会让渲染层拿到 NaN 或非法色值。
 *    调用方（`RecordImportGuard`）把 `null` 翻成类型化拒绝原因。
 *
 * ## 未知字段
 *
 * 解码**忽略**未知字段（向前兼容：新版本写的档案能被老版本读出已知部分）。
 * 未知的 `model.type` 不在这里拒绝，而是由渲染层降级为贴图球（见设计 §4.3）。
 */
object BodyDescriptorCodec {

    /**
     * 解码时使用的固定光照。
     *
     * 档案里**不存**光照方向（原因见 [BodyDescriptor] 的注释）。这里用与
     * `PlanetAppearance.of(...)` 完全相同的数值，于是"预置生成的配方 → 编码 → 解码"
     * 得到与原件逐字段相等的结果，测试可以直接用 `assertEquals`。
     */
    val ARCHIVE_LIGHT: LightSpec =
        LightSpec(
            direction = DoubleVec3(0.55, 0.38, 0.74),
            intensity = 1.35,
            ambient = 0.045,
        )

    /** 档案格式版本（与唱片容器版本独立演进）。 */
    const val FORMAT_VERSION: Int = 1

    /** 序列化成 JSON 文本（压缩形式）。 */
    fun encode(descriptor: BodyDescriptor): String = JsonCodec.write(toJson(descriptor))

    /**
     * 从 JSON 文本解析。
     *
     * @param text `body.json` 的内容
     * @return 解析结果；语法错 / 必填缺失 / 数值非法（NaN / 越界）都返回 `null`
     */
    fun decode(text: String): BodyDescriptor? {
        val root = JsonCodec.parseObject(text) ?: return null
        return runCatching { fromJson(root) }.getOrNull()
    }

    /** 内存形态 → JSON 树。 */
    fun toJson(descriptor: BodyDescriptor): JsonValue.Obj {
        val identity = descriptor.identity
        val appearance = descriptor.appearance
        val bake = descriptor.bake
        val model = descriptor.model
        return jsonObject(
            "formatVersion" to FORMAT_VERSION.json(),
            "identity" to
                jsonObject(
                    "fingerprint" to identity.fingerprint.json(),
                    "originSystemId" to identity.originSystemId.json(),
                    "originBodyLabel" to identity.originBodyLabel.json(),
                    "displayName" to identity.displayName.json(),
                    "bodyClass" to identity.bodyClass.json(),
                    "landingClass" to identity.landingClass.json(),
                    "radiusKm" to identity.radiusKm.json(),
                    "collectedAtMs" to identity.collectedAtMs.json(),
                ),
            "appearance" to appearanceToJson(appearance),
            "stellarTemperatureK" to descriptor.stellarTemperatureK?.json(),
            "ringArgb" to descriptor.ringArgb?.json(),
            "surfaceStyle" to descriptor.surfaceStyle?.name?.json(),
            "assetSeed64" to descriptor.assetSeed.takeIf { it != appearance.seed }?.toString()?.json(),
            // 无环时**整段省略**：省 200+ 字节，且"缺 rings"就是"没有环"（设计 §4.3）
            "rings" to descriptor.rings?.let { ringsToJson(it) },
            "model" to
                jsonObject(
                    "type" to model.type.json(),
                    "schemaVersion" to model.schemaVersion.json(),
                    "radiusM" to model.radiusM.json(),
                    "segments" to model.segments.json(),
                    "rings" to model.rings.json(),
                    "poleAxis" to model.poleAxis.json(),
                    "uvMapping" to model.uvMapping.json(),
                    "albedoEntry" to model.albedoEntry.json(),
                    "hasRingMesh" to model.hasRingMesh.json(),
                ),
            "bake" to
                jsonObject(
                    "recipeVersion" to bake.recipeVersion.json(),
                    "albedoWidth" to bake.albedoWidth.json(),
                    "albedoHeight" to bake.albedoHeight.json(),
                    "albedoHash" to bake.albedoHash.json(),
                    "iconWidth" to bake.iconWidth.json(),
                    "iconHash" to bake.iconHash.json(),
                    "heightEntry" to bake.heightEntry.json(),
                    "heightWidth" to bake.heightWidth.json(),
                    "heightHeight" to bake.heightHeight.json(),
                    "heightHash" to bake.heightHash.json(),
                ),
            // 档位（1–6 cm）随唱片一起走：赠予给别人时对方看到的缩略大小是同一档。
            // 只存档位与依据，直径由档位派生（两处都存必然漂移）。
            "size" to
                jsonObject(
                    "tier" to descriptor.size.tier.json(),
                    "source" to descriptor.size.source.json(),
                ),
        )
    }

    /** JSON 树 → 内存形态；任一必填缺失 / 非法都抛异常，由 [decode] 统一翻成 `null`。 */
    fun fromJson(root: JsonValue.Obj): BodyDescriptor {
        val identityJson = root.objOrEmpty("identity")
        val identity =
            BodyIdentity(
                fingerprint = identityJson.string("fingerprint") ?: error("缺少身份摘要"),
                originSystemId = identityJson.string("originSystemId") ?: "",
                originBodyLabel = identityJson.string("originBodyLabel") ?: "",
                displayName = identityJson.string("displayName") ?: "",
                bodyClass = identityJson.string("bodyClass") ?: "PLANET",
                landingClass = identityJson.string("landingClass") ?: "ROCKY_SURFACE",
                radiusKm = identityJson.double("radiusKm") ?: error("缺少半径"),
                collectedAtMs = identityJson.longOf("collectedAtMs") ?: 0L,
            )
        require(identity.fingerprint.isNotBlank()) { "身份摘要为空" }
        require(identity.radiusKm > 0.0 && identity.radiusKm.isFinite()) { "半径非法" }

        val appearance = appearanceFromJson(root.objOrEmpty("appearance"))
        // 缺 rings 段 = 没有环（等价于无环，不是错误）
        val rings = root.obj("rings")?.let { ringsFromJson(it as? JsonValue.Obj ?: error("rings 必须是对象")) }
        if (rings != null) {
            require(rings.outerRadius.isFinite() && rings.pole.lengthSquared() > 1e-9)
        }
        val model = modelFromJson(root.objOrEmpty("model"))
        val bake = bakeFromJson(root.objOrEmpty("bake"))
        // 缺 size 段（旧版本档案）= 按半径现算，与"新建天体"同一个函数，不另写兜底
        val size = root.obj("size")?.let { sizeFromJson(it as? JsonValue.Obj ?: error("size 必须是对象")) }
            ?: BodySizeTier.estimate(
                radiusKm = identity.radiusKm,
                seed = BodySizeTier.seedOf(identity.fingerprint),
            )
        return BodyDescriptor(
            identity = identity,
            appearance = appearance,
            rings = rings,
            model = model,
            bake = bake,
            size = size,
            stellarTemperatureK = root.double("stellarTemperatureK"),
            surfaceStyle = root.string("surfaceStyle")?.let { SurfaceStyle.valueOf(it) },
            assetSeed = root.string("assetSeed64")?.toLong() ?: appearance.seed,
            ringArgb = root.string("ringArgb")?.also { require(rings != null && BodyRing.validMap(it)) },
        )
    }

    // ---- 外观 ----

    /**
     * 外观 → JSON 树。
     *
     * `internal` 而不是 `private`：贴图缓存的键
     * （[BodyBakeKey.albedo] / [BodyBakeKey.icon]）也要用**同一份**序列化，
     * 否则两处字段表迟早漂移。它仍然不对外暴露——`body.json` 的读者只用 [encode]。
     */
    internal fun appearanceToJson(appearance: PlanetAppearance): JsonValue.Obj =
        jsonObject(
            "preset" to appearance.preset.name.json(),
            "seed" to appearance.seed.json(),
            "seed64" to appearance.seed.toString().json(),
            "kind" to appearance.kind.name.json(),
            "palette" to jsonArray(appearance.palette.map { it.toJson() }),
            "seaLevel" to appearance.seaLevel.json(),
            "continentScale" to appearance.continentScale.json(),
            "continentWarp" to appearance.continentWarp.json(),
            "ridgeStrength" to appearance.ridgeStrength.json(),
            "bandFrequency" to appearance.bandFrequency.json(),
            "bandTurbulence" to appearance.bandTurbulence.json(),
            "stormStrength" to appearance.stormStrength.json(),
            "cloudCoverage" to appearance.cloudCoverage.json(),
            "cloudScale" to appearance.cloudScale.json(),
            "cloudColor" to appearance.cloudColor.toJson(),
            "subsurface" to appearance.subsurface.json(),
            "atmosphere" to
                jsonObject(
                    "color" to appearance.atmosphere.color.toJson(),
                    "strength" to appearance.atmosphere.strength.json(),
                    "rimPower" to appearance.atmosphere.rimPower.json(),
                ),
        )

    private fun appearanceFromJson(json: JsonValue.Obj): PlanetAppearance {
        val presetName = json.string("preset") ?: error("缺少预置名")
        val preset =
            PlanetPreset.entries.firstOrNull { it.name == presetName }
                ?: error("未知预置 $presetName")
        val kindName = json.string("kind") ?: error("缺少表面类型")
        val kind = SurfaceKind.entries.firstOrNull { it.name == kindName } ?: error("未知表面类型 $kindName")
        val palette = (json.obj("palette")?.items() ?: error("缺少色板")).map { it.requireColor() }
        val atmosphere = json.objOrEmpty("atmosphere")
        return PlanetAppearance(
            preset = preset,
            seed = json.string("seed64")?.toLongOrNull() ?: json.longOf("seed") ?: 0L,
            kind = kind,
            palette = palette,
            seaLevel = json.double("seaLevel") ?: 0.0,
            continentScale = json.double("continentScale") ?: 1.0,
            continentWarp = json.double("continentWarp") ?: 0.0,
            ridgeStrength = json.double("ridgeStrength") ?: 0.0,
            bandFrequency = json.double("bandFrequency") ?: 0.0,
            bandTurbulence = json.double("bandTurbulence") ?: 0.0,
            stormStrength = json.double("stormStrength") ?: 0.0,
            cloudCoverage = json.double("cloudCoverage") ?: 0.0,
            cloudScale = json.double("cloudScale") ?: 1.0,
            cloudColor = json.obj("cloudColor")?.requireColor() ?: LinearColor(0.92, 0.95, 1.0),
            subsurface = json.double("subsurface") ?: 0.0,
            atmosphere =
                AtmosphereSpec(
                    color = atmosphere.obj("color")?.requireColor() ?: LinearColor(0.0, 0.0, 0.0),
                    strength = atmosphere.double("strength") ?: 0.0,
                    rimPower = atmosphere.double("rimPower") ?: 1.0,
                ),
            // 档案不存光照（见 BodyDescriptor 注释）：一律用固定值，保证跨机器同貌
            light = ARCHIVE_LIGHT,
        )
    }

    // ---- 星环 ----

    private fun ringsToJson(rings: RingSystemSpec): JsonValue.Obj =
        jsonObject(
            "pole" to rings.pole.toJson(),
            "seed" to rings.seed.json(),
            "seed64" to rings.seed.toString().json(),
            "bands" to
                jsonArray(
                    rings.bands.map { band ->
                        jsonObject(
                            "innerRadius" to band.innerRadius.json(),
                            "outerRadius" to band.outerRadius.json(),
                            "thickness" to band.thickness.json(),
                            "color" to band.color.toJson(),
                            "opacity" to band.opacity.json(),
                            "dustDensity" to band.dustDensity.json(),
                            "particleDensity" to band.particleDensity.json(),
                            "asteroidDensity" to band.asteroidDensity.json(),
                            "asteroidRadius" to band.asteroidRadius.json(),
                            "asteroidCell" to band.asteroidCell.json(),
                            "albedo" to band.albedo.json(),
                            "radialDetail" to band.radialDetail.json(),
                            "sectors" to
                                jsonArray(
                                    band.sectors.map { arc ->
                                        jsonObject(
                                            "startDegrees" to arc.startDegrees.json(),
                                            "spanDegrees" to arc.spanDegrees.json(),
                                        )
                                    },
                                ),
                            "seed" to band.seed.json(),
                            "seed64" to band.seed.toString().json(),
                            "label" to band.label.json(),
                        )
                    },
                ),
        )

    private fun ringsFromJson(json: JsonValue.Obj): RingSystemSpec {
        val bands =
            (json.obj("bands")?.items() ?: error("星环缺少 bands")).map { item ->
                val band = item as? JsonValue.Obj ?: error("环带必须是对象")
                val sectors =
                    (band.obj("sectors")?.items() ?: emptyList()).map { arcItem ->
                        val arc = arcItem as? JsonValue.Obj ?: error("扇形必须是对象")
                        RingArc(
                            startDegrees = arc.double("startDegrees") ?: 0.0,
                            spanDegrees = arc.double("spanDegrees") ?: 360.0,
                        )
                    }
                RingBand(
                    innerRadius = band.double("innerRadius") ?: error("环带缺内缘"),
                    outerRadius = band.double("outerRadius") ?: error("环带缺外缘"),
                    thickness = band.double("thickness") ?: error("环带缺厚度"),
                    color = band.obj("color")?.requireColor() ?: LinearColor(0.8, 0.8, 0.8),
                    opacity = band.double("opacity") ?: 0.85,
                    dustDensity = band.double("dustDensity") ?: 1.0,
                    particleDensity = band.double("particleDensity") ?: 1.0,
                    asteroidDensity = band.double("asteroidDensity") ?: 1.0,
                    asteroidRadius = band.double("asteroidRadius") ?: 0.0025,
                    asteroidCell = band.double("asteroidCell") ?: 0.035,
                    albedo = band.double("albedo") ?: 0.62,
                    radialDetail = band.double("radialDetail") ?: 1.0,
                    sectors = sectors.ifEmpty { listOf(RingArc(0.0, 360.0)) },
                    seed = band.string("seed64")?.toLongOrNull() ?: band.longOf("seed") ?: 0L,
                    label = band.string("label") ?: "",
                )
            }
        return RingSystemSpec(
            bands = bands,
            pole = json.obj("pole")?.let { requireVec3(it) } ?: RING_DEFAULT_POLE,
            seed = json.string("seed64")?.toLongOrNull() ?: json.longOf("seed") ?: 0L,
        )
    }

    // ---- 模型 / 烘焙 ----

    private fun modelFromJson(json: JsonValue.Obj): BodyModelSpec =
        BodyModelSpec(
            type = json.string("type") ?: BodyModelSpec.TYPE_UV_SPHERE,
            schemaVersion = json.int("schemaVersion") ?: 1,
            radiusM = json.double("radiusM") ?: 0.10,
            segments = json.int("segments") ?: 64,
            rings = json.int("rings") ?: 32,
            poleAxis = json.string("poleAxis") ?: "+Y",
            uvMapping = json.string("uvMapping") ?: "equirectangular",
            albedoEntry = json.string("albedoEntry") ?: "albedo.png",
            hasRingMesh = json.boolOf("hasRingMesh") ?: false,
        )

    private fun bakeFromJson(json: JsonValue.Obj): BodyBakeSpec =
        BodyBakeSpec(
            recipeVersion = json.int("recipeVersion") ?: 0,
            albedoWidth = json.int("albedoWidth") ?: 1024,
            albedoHeight = json.int("albedoHeight") ?: 512,
            albedoHash = json.string("albedoHash") ?: "",
            iconWidth = json.int("iconWidth") ?: 512,
            iconHash = json.string("iconHash") ?: "",
            heightEntry = json.string("heightEntry") ?: "",
            heightWidth = json.int("heightWidth") ?: 0,
            heightHeight = json.int("heightHeight") ?: 0,
            heightHash = json.string("heightHash") ?: "",
        )

    /**
     * `size` 段解码。
     *
     * 档位越界**只夹取、不拒绝整份档案**：档位只决定缩略直径，最坏是大小不对；
     * 而整份拒绝会让玩家"看不清一张能放的唱片"。缺 `tier` 才是最坏情况 ——
     * 那时按半径现算（与新建天体同一条路径）。
     */
    private fun sizeFromJson(json: JsonValue.Obj): BodySize {
        val tier = json.int("tier") ?: return BodySize(
            tier = 0,
            diameterM = BodySizeTier.diameterMOf(0),
            source = BodySizeTier.SOURCE_SEED,
        )
        val clamped = tier.coerceIn(0, BodySizeTier.TIER_COUNT - 1)
        return BodySize(
            tier = clamped,
            diameterM = BodySizeTier.diameterMOf(clamped),
            source = json.string("source") ?: BodySizeTier.SOURCE_RADIUS_KM,
        )
    }

    // ---- 颜色 / 向量 ----

    private fun LinearColor.toJson(): JsonValue.Arr = listOf(r, g, b).jsonArrayOfDoubles()

    private fun JsonValue.requireColor(): LinearColor {
        val doubles = doubles() ?: error("颜色必须是 3 个数字")
        require(doubles.size == 3) { "颜色必须是 3 个分量（实际 ${doubles.size}）" }
        doubles.forEach { require(it.isFinite() && it in 0.0..1.0) { "颜色分量越界：$it" } }
        return LinearColor(doubles[0], doubles[1], doubles[2])
    }

    private fun DoubleVec3.toJson(): JsonValue.Arr = listOf(x, y, z).jsonArrayOfDoubles()

    private fun requireVec3(value: JsonValue): DoubleVec3 {
        val doubles = value.doubles() ?: error("向量必须是 3 个数字")
        require(doubles.size == 3) { "向量必须是 3 个分量" }
        doubles.forEach { require(it.isFinite()) { "向量分量必须是有限值" } }
        return DoubleVec3(doubles[0], doubles[1], doubles[2])
    }
}
