package com.spacetraveler.musicbox

import com.spacetraveler.musicbox.body.BodySize
import com.spacetraveler.musicbox.body.BodySizeTier

/**
 * 收藏库的持久化编解码（`library.json`，纯函数）。
 *
 * ## 为什么库不存"渲染相关的任何东西"
 *
 * 库只记**身份 + 展示名 + 缩略档位 + 唱片 id**。外观配方在
 * `musicbox/bodies/<fingerprint>.json`（`BodyDescriptorCodec`），两者分开的理由：
 *
 * - 列表页只需要库（几百字节 / 条），不需要为每一行解析一份完整配方；
 * - 配方是不可变的（同一 fingerprint 永远同一份），库是可变频繁的（改名 / 挂唱片）。
 *
 * ## 容错口径
 *
 * 单条解析失败**不拖垮整库**：跳过那一条并在装配层打日志。
 * 这与唱片清单的"整体不可信即拒绝"不同 —— 库是本机自己的缓存，丢一条的代价远小于
 * "因为一条旧的坏记录，所有收藏都消失"。
 */
object CelestialLibraryCodec {

    /** 序列化成 JSON 文本（数组；顺序即 [CelestialLibrary.bodies] 的顺序）。 */
    fun encode(bodies: List<CollectedBody>): String =
        JsonCodec.write(JsonValue.Arr(bodies.map { toJson(it) }))

    /**
     * 从 JSON 文本解析。
     *
     * @return 解析出的收藏体（坏条目被跳过）；整串语法错返回空列表
     */
    fun decode(text: String): List<CollectedBody> = decodeOrNull(text).orEmpty()

    /** 区分空库与损坏的存档，避免自动补入预设时用一颗地球覆盖不可读的原库。 */
    internal fun decodeOrNull(text: String): List<CollectedBody>? =
        (JsonCodec.parse(text) as? JsonValue.Arr)?.items?.mapNotNull { item ->
            (item as? JsonValue.Obj)?.let(::fromJsonOrNull)
        }

    /** 一条收藏体 → JSON。 */
    fun toJson(body: CollectedBody): JsonValue.Obj =
        jsonObject(
            "fingerprint" to body.fingerprint.json(),
            "displayName" to body.displayName.json(),
            "defaultName" to body.defaultName.json(),
            "originSystemId" to body.originSystemId.json(),
            "originBodyLabel" to body.originBodyLabel.json(),
            "bodyClass" to body.bodyClass.json(),
            "radiusKm" to body.radiusKm.json(),
            "seed" to body.seed.json(),
            "seed64" to body.seed.toString().json(),
            "collectedAtMs" to body.collectedAtMs.json(),
            "originAvailable" to body.originAvailable.json(),
            "recordId" to body.recordId?.json(),
            "size" to
                jsonObject(
                    "tier" to body.size.tier.json(),
                    "diameterM" to body.size.diameterM.toDouble().json(),
                    "source" to body.size.source.json(),
                ),
        )

    /** 一条 JSON → 收藏体；必填字段缺失返回 `null`（跳过这一条）。 */
    fun fromJsonOrNull(root: JsonValue.Obj): CollectedBody? {
        val fingerprint = root.string("fingerprint")?.takeIf { it.isNotBlank() } ?: return null
        val radiusKm = root.double("radiusKm") ?: 0.0
        val seed = root.string("seed64")?.toLongOrNull() ?: root.longOf("seed") ?: 0L
        val defaultName = root.string("defaultName")
            ?: root.string("displayName")
            ?: return null
        val displayName = root.string("displayName")?.ifBlank { defaultName } ?: defaultName
        val size = root.obj("size")?.let { sizeFromJson(it) }
            ?: BodySizeTier.estimate(radiusKm = radiusKm, seed = seed)
        return CollectedBody(
            fingerprint = fingerprint,
            displayName = displayName,
            defaultName = defaultName,
            originSystemId = root.string("originSystemId") ?: "",
            originBodyLabel = root.string("originBodyLabel") ?: defaultName,
            bodyClass = root.string("bodyClass") ?: "",
            radiusKm = radiusKm,
            seed = seed,
            collectedAtMs = root.longOf("collectedAtMs") ?: 0L,
            originAvailable = root.boolOf("originAvailable") ?: true,
            recordId = root.string("recordId")?.takeIf { it.isNotBlank() },
            size = size,
        )
    }

    /**
     * 尺寸段解析：越界档位**夹取**而不是丢整条记录。
     *
     * 依据：档位是 0..10 的展示参数，写坏了顶多显示大一号；而丢一条记录会让玩家的收藏消失。
     */
    private fun sizeFromJson(value: JsonValue): BodySize {
        val tier = (value.int("tier") ?: 0).coerceIn(0, BodySizeTier.TIER_COUNT - 1)
        val diameter = value.double("diameterM")?.toFloat() ?: BodySizeTier.diameterMOf(tier)
        val source = value.string("source") ?: BodySizeTier.SOURCE_SEED
        return BodySize(tier = tier, diameterM = diameter, source = source)
    }
}
