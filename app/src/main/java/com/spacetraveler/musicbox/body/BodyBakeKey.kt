package com.spacetraveler.musicbox.body

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.musicbox.JsonCodec
import java.security.MessageDigest

/**
 * 反照率 / 封面贴图的**缓存键**（纯函数，JVM 可测）。
 *
 * ## 为什么键里必须有这些
 *
 * | 参与项 | 为什么 | 少了会怎样 |
 * | --- | --- | --- |
 * | 外观配方（`appearance`） | 像素由它逐纹素算出 | 换一颗天体复用上一颗的脸 |
 * | `recipeVersion` | 着色公式 / 色板改动时手工 +1 | 改了公式却继续吃旧图 |
 * | 尺寸 | 1024×512 与 512×512 不是同一张图 | 拿反照率当封面，比例拉伸 |
 * | `CACHE_FORMAT_VERSION` | 本文件的键口径变了 | 旧文件名与新语义撞车 |
 *
 * ## 外观怎么序列化：复用档案编码器，不手抄字段表
 *
 * [BodyDescriptorCodec.appearanceToJson] 是 `body.json` 的**权威**外观编码：它刻意
 * 不含光照（档案统一用固定光），而反照率正是"无光照"的产物，两者口径一致。
 * 如果这里另写一份字段列表，以后外观新增字段时一定会漏。
 *
 * ## 不参与键的东西
 *
 * - 天体的身份 / 名字 / 收藏时间：同一套配方换个名字不该重烘；
 * - 光照方向：`bakeAlbedo` 不用它，`bakeIcon` 用固定常量（见 [BodyBake.DEFAULT_ICON_SUN]）。
 */
object BodyBakeKey {

    /**
     * 键口径版本。
     *
     * 改动哈希输入（例如换成另一种序列化）时 +1，让旧缓存文件自然失效。
     */
    const val CACHE_FORMAT_VERSION: Int = 1

    /**
     * 等距柱状反照率贴图的缓存键。
     *
     * @param appearance 外观配方
     * @param recipeVersion 配方版本（改动着色公式时 +1，见 [BodyBakeSpec.RECIPE_VERSION]）
     * @param width 贴图宽（像素）
     * @param height 贴图高（像素）
     * @return 64 位小写十六进制 SHA-256
     */
    fun albedo(
        appearance: PlanetAppearance,
        recipeVersion: Int,
        width: Int,
        height: Int,
    ): String = digest("albedo", appearance, recipeVersion, width, height)

    /**
     * 圆面封面图的缓存键。
     *
     * @param appearance 外观配方
     * @param recipeVersion 配方版本
     * @param size 封面边长（像素）
     * @param albedoHash 收藏快照的 SHA-256，同一配方可来自不同的离线全球图
     * @return 64 位小写十六进制 SHA-256
     */
    fun icon(
        appearance: PlanetAppearance,
        recipeVersion: Int,
        size: Int,
        albedoHash: String = "",
        ring: BodyRing? = null,
    ): String {
        val source = if (ring == null) albedoHash else
            "$albedoHash|ring=${ring.spec.innerRadius},${ring.spec.outerRadius},${ring.argb}"
        return digest("icon", appearance, recipeVersion, size, size, source)
    }

    private fun digest(
        kind: String,
        appearance: PlanetAppearance,
        recipeVersion: Int,
        width: Int,
        height: Int,
        albedoHash: String = "",
    ): String {
        // `JsonCodec.write` 对同一棵树逐字节稳定（见 `JsonValue` 文件头），
        // 所以"同配方 → 同键"不依赖对象哈希或 map 遍历顺序。
        val canonical =
            buildString {
                append("cacheFormat=").append(CACHE_FORMAT_VERSION)
                append("|kind=").append(kind)
                append("|recipe=").append(recipeVersion)
                append("|width=").append(width)
                append("|height=").append(height)
                if (albedoHash.isNotEmpty()) append("|albedo=").append(albedoHash)
                append("|appearance=")
                append(JsonCodec.write(BodyDescriptorCodec.appearanceToJson(appearance)))
            }
        return sha256Hex(canonical)
    }

    /** SHA-256 → 小写十六进制。只用于文件名，不承担任何安全职责。 */
    private fun sha256Hex(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(bytes.size * 2)
        bytes.forEach { byte ->
            val value = byte.toInt() and 0xFF
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    private const val HEX = "0123456789abcdef"
}
