package com.spacetraveler.musicbox.record

import com.spacetraveler.musicbox.body.BodyBakeSpec
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyIdentityCodec
import com.spacetraveler.musicbox.body.BodyRelief
import com.spacetraveler.musicbox.body.BodyRing
import java.nio.ByteBuffer

/** 收藏和唱片共用同一对字节。R8 不经过 Bitmap 的 gamma 或预乘 alpha 转换。 */
class RecordSurface(
    val albedo: ByteArray,
    val height: ByteArray,
    val width: Int,
    val ring: BodyRing? = null,
) {
    init {
        require(height.size == BodyRelief.SIZE)
        require(pngWidth(albedo) == width)
    }

    val albedoHash by lazy { BodyIdentityCodec.sha256Hex(albedo) }

    fun archive(descriptor: BodyDescriptor, cover: ByteArray? = null): BodyDescriptor =
        descriptor.copy(
            rings = ring?.spec,
            ringArgb = ring?.argb,
            model = descriptor.model.copy(
                hasRingMesh = ring != null,
                segments = BodyRelief.WIDTH,
                rings = BodyRelief.HEIGHT,
                albedoEntry = RecordLayout.ALBEDO_ENTRY,
            ),
            bake = BodyBakeSpec(
                albedoWidth = width,
                albedoHeight = width / 2,
                albedoHash = albedoHash,
                heightEntry = RecordLayout.HEIGHT_ENTRY,
                heightWidth = BodyRelief.WIDTH,
                heightHeight = BodyRelief.HEIGHT,
                heightHash = BodyIdentityCodec.sha256Hex(height),
                iconHash = cover?.let(BodyIdentityCodec::sha256Hex).orEmpty(),
            ),
        )

    companion object {
        const val MAX_PNG_BYTES = 3 * 1024 * 1024
        // v1 支持最大 2048×1024，读取时仍按当前显示预算缩小。
        const val MAX_LEGACY_PNG_BYTES = 9 * 1024 * 1024
        const val MAX_DESCRIPTOR_BYTES = 256 * 1024

        /** 解码分配前检查 PNG 签名、IHDR 和 IEND，像素完整性由档案哈希校验。 */
        fun pngWidth(bytes: ByteArray): Int? {
            if (bytes.size !in 57..MAX_LEGACY_PNG_BYTES) return null
            val header = ByteBuffer.wrap(bytes)
            if (header.long != 0x89504e470d0a1a0auL.toLong() || header.int != 13 || header.int != 0x49484452) return null
            if (header.getLong(bytes.size - 8) != 0x49454e44ae426082L) return null
            val width = header.int
            return width.takeIf { it in 512..2048 && header.int == it / 2 }
        }

        fun read(descriptor: BodyDescriptor, load: (String, Int) -> ByteArray?): RecordSurface? {
            val bake = descriptor.bake
            if (descriptor.model.albedoEntry != RecordLayout.ALBEDO_ENTRY ||
                bake.heightEntry != RecordLayout.HEIGHT_ENTRY ||
                bake.heightWidth != BodyRelief.WIDTH || bake.heightHeight != BodyRelief.HEIGHT ||
                (bake.albedoWidth != BodyRelief.FULL_WIDTH && bake.albedoWidth != BodyRelief.PROCEDURAL_WIDTH) ||
                bake.albedoHeight != bake.albedoWidth / 2
            ) return null
            val height = load(bake.heightEntry, BodyRelief.SIZE) ?: return null
            if (height.size != BodyRelief.SIZE || BodyIdentityCodec.sha256Hex(height) != bake.heightHash) return null
            val albedo = load(descriptor.model.albedoEntry, MAX_PNG_BYTES) ?: return null
            if (pngWidth(albedo) != bake.albedoWidth) return null
            return RecordSurface(albedo, height, bake.albedoWidth, BodyRing.fromDescriptor(descriptor)).takeIf { it.albedoHash == bake.albedoHash }
        }
    }
}
