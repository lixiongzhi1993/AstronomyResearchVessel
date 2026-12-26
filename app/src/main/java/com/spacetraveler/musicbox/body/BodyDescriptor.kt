package com.spacetraveler.musicbox.body

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.planet.SurfaceStyle
import com.spacetraveler.celestial.ring.RingSystemSpec
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.musicbox.CollectRules
import java.security.MessageDigest
import java.util.Locale

/**
 * 天体唱片里那份**自包含档案**的内存形态。
 *
 * ## 为什么需要"自包含"
 *
 * 负责人 2026-12-08 补充：唱片要能在玩家之间互相赠送（将来做局域网联机）。
 * 赠予场景下接收方可能**根本没飞到过**这颗天体、甚至本机宇宙里没有这个行星系。
 * 所以唱片不能只存"天体 id + 请你去本机重算"，而要存
 * **已解算的外观参数 + 已烘焙的像素**，接收方零前置条件也能显示同一颗天体。
 *
 * ## 五段结构
 *
 * | 段 | 作用 | 变了会怎样 |
 * | --- | --- | --- |
 * | [identity] | 身份与溯源 | 决定"这是不是同一颗"（去重与合并） |
 * | [appearance] | 完整外观配方 | 可按配方重烘焙（[BodyBakeSpec.recipeVersion] 相同时） |
 * | [rings] | 星环 | 环带几何与可选的颜色、透明度采样 |
 * | [model] | 模型描述 | 未知 `type` 降级为贴图球 |
 * | [bake] | 烘焙产物与版本 | 版本不同 ⇒ 只读内嵌贴图，不动配方 |
 * | [size] | 缩略尺寸档位 | 只影响唱片机里的缩略直径（[BodySizeTier]） |
 *
 * @param identity 身份 / 溯源 / 展示名
 * @param appearance 外观配方（与 `PlanetAppearanceSource` 输出的同一类型）
 * @param rings 星环；`null` = 无环
 * @param model 模型描述（网格怎么生成）
 * @param bake 烘焙产物尺寸与内容哈希
 * @param size 缩略尺寸档位（1–6 cm，见 [BodySizeTier]）；默认按 [identity]
 *   里的半径现算，于是"老档案没有 size 段"与"新档案写死了 size"得到同一个结果
 */
data class BodyDescriptor(
    val identity: BodyIdentity,
    val appearance: PlanetAppearance,
    val rings: RingSystemSpec?,
    val model: BodyModelSpec,
    val bake: BodyBakeSpec,
    val size: BodySize = BodySizeTier.estimate(
        radiusKm = identity.radiusKm,
        seed = BodySizeTier.seedOf(identity.fingerprint),
    ),
    /** 中心天体由光球配方生成，沿用 appearance.seed 作为旧版可读的种子。 */
    val stellarTemperatureK: Double? = null,
    /** 星环径向 × 周向 ARGB 采样，随 body.json 一起赠送。 */
    val ringArgb: String? = null,
    /** 旧版高清图、外观包与星环文件键。旧档缺省时与程序纹理种子相同。 */
    val assetSeed: Long = appearance.seed,
    /** v2 程序包只能与原分型匹配。 */
    val surfaceStyle: SurfaceStyle? = null,
) {
    val canMakeRecord: Boolean get() = CollectRules.canMakeRecord(identity.bodyClass)
}

/**
 * 身份段：它是什么、从哪来。
 *
 * @param fingerprint 稳定摘要（见 [fingerprintOf]）；去重与合并的唯一依据
 * @param originSystemId 来源行星系 id（仅溯源，本机可能没有）
 * @param originBodyLabel 来源天体在那个系里的显示名
 * @param displayName 展示名（玩家可改，唱片生成时定格）
 * @param bodyClass 天体类别（字符串，容忍旧档出现新类别）
 * @param landingClass 着陆类别（岩质 / 气巨 / 恒星 / 黑洞……）
 * @param radiusKm 天体半径（千米），只用于展示与量级判据
 * @param collectedAtMs 采集时刻（epoch ms）
 */
data class BodyIdentity(
    val fingerprint: String,
    val originSystemId: String,
    val originBodyLabel: String,
    val displayName: String,
    val bodyClass: String,
    val landingClass: String,
    val radiusKm: Double,
    val collectedAtMs: Long,
)

/**
 * 模型段：网格怎么生成。
 *
 * 现在只实现 [TYPE_UV_SPHERE]（UV 贴图球）。`"glb"` 是**预留**的扩展点：
 * 将来某类天体需要专门建模时，把 GLB 二进制塞进容器，代码只加一个分支。
 *
 * @param type 模型类型（见 [TYPE_UV_SPHERE]）
 * @param schemaVersion 该类型的参数版本
 * @param radiusM 目标半径（米）：唱片机里放大后就是 0.10
 * @param segments 经度分段数
 * @param rings 纬度分段数
 * @param poleAxis 极轴朝向（`"+Y"` = 本地 Y 向上，与烘焙贴图一致）
 * @param uvMapping UV 约定（`"equirectangular"` = 等距柱状）
 * @param albedoEntry 贴图在容器里的 entry 名
 * @param hasRingMesh 是否带环网格（本轮恒为 `false`）
 */
data class BodyModelSpec(
    val type: String = TYPE_UV_SPHERE,
    val schemaVersion: Int = 1,
    val radiusM: Double = 0.10,
    val segments: Int = 64,
    val rings: Int = 32,
    val poleAxis: String = "+Y",
    val uvMapping: String = "equirectangular",
    val albedoEntry: String = "albedo.png",
    val hasRingMesh: Boolean = false,
) {
    companion object {
        /** 程序化 UV 贴图球（当前唯一实现）。 */
        const val TYPE_UV_SPHERE: String = "proceduralUvSphere"
    }
}

/**
 * 烘焙段：产物尺寸与版本。
 *
 * [recipeVersion] 是代码里的常量：`PlanetSurfaceShader` / 云层 / 色板公式任一改动必须 +1。
 * 接收方版本相同 → 可按配方重烘焙更高分辨率；不同 → **只读内嵌贴图**，不动配方。
 *
 * @param recipeVersion 烘焙配方版本（v2 增加 R8 视差高度图）
 * @param albedoWidth 贴图宽（像素）
 * @param albedoHeight 贴图高（像素）
 * @param albedoHash 贴图内容 SHA-256（十六进制）
 * @param iconWidth 图标边长（像素）
 * @param iconHash 图标内容 SHA-256（十六进制）
 */
data class BodyBakeSpec(
    val recipeVersion: Int = RECIPE_VERSION,
    val albedoWidth: Int = 1024,
    val albedoHeight: Int = 512,
    val albedoHash: String = "",
    val iconWidth: Int = 512,
    val iconHash: String = "",
    val heightEntry: String = "",
    val heightWidth: Int = 0,
    val heightHeight: Int = 0,
    val heightHash: String = "",
) {
    companion object {
        /**
         * 当前烘焙配方版本。
         *
         * **改这三个就不许只改这里**：`PlanetSurfaceShader`（表面配色）、`CloudField`
         * （云层阈值）、`PlanetAppearance.of(...)`（预置色板）。改了却不 +1，
         * 老唱片会按新公式重烘焙，同一颗天体在不同版本里长得不一样。
         */
        const val RECIPE_VERSION: Int = 2
    }
}

/**
 * 天体身份摘要与磁盘目录名。
 *
 * ## 为什么摘要里放"系统 id + 天体名 + 半径 + 种子"
 *
 * 这四元组在项目里已经唯一确定"哪一颗天体"：显示名来自 `VirtualDesignation`
 * （带 `-b` 后缀区分同名生成物），半径来自 `PlanetLanding.surfaceRadiusAuOf`，
 * 种子来自 `BodyScale.seed`。放进摘要后：
 * - 同一颗天体重复收藏 → 同一摘要 → 库内去重；
 * - 赠予的唱片落到"本机已收藏的同一颗"上 → 合并而不是新建；
 * - 两个不同玩家对同一颗天体各生成一张唱片 → 摘要相同、`recordId` 不同（正确）。
 */
object BodyIdentityCodec {

    /**
     * 算身份摘要。
     *
     * @param systemId 行星系 id（`PlanetarySystem.id`）
     * @param bodyLabel 天体显示名（航点 / `systemBodyList()` 同一份）
     * @param radiusKm 天体半径（千米）：用 `%.3f` 固定精度，避免 `Float`/`Double` 尾数漂移
     * @param seed 外观种子
     * @return 64 位小写十六进制 SHA-256
     */
    fun fingerprintOf(systemId: String, bodyLabel: String, radiusKm: Double, seed: Long): String {
        val text = "$systemId|$bodyLabel|" + String.format(Locale.US, "%.3f", radiusKm) + "|$seed"
        return sha256Hex(text.toByteArray(Charsets.UTF_8))
    }

    /**
     * 磁盘目录名（也是"收藏体 id"）。
     *
     * 取摘要前 16 个十六进制字符：撞库概率可忽略（2^64），且全是 `[0-9a-f]`，
     * 不会产生大小写不敏感文件系统上的冲突，也不需要任何转义。
     */
    fun bodyIdOf(fingerprint: String): String = fingerprint.take(16)

    /**
     * 算任意字节的 SHA-256（十六进制小写）。贴图 / 图标 / payload 哈希共用这一个。
     */
    fun sha256Hex(bytes: ByteArray): String =
        hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    /**
     * 字节 → 十六进制小写。
     *
     * 单独暴露是为了"已经算好的摘要"不再被二次哈希：`sha256Hex` 输入的是**原文**，
     * 而流式计算拿到的是**摘要本身**（见 `RecordImportGuard.contentHashOf`）。
     */
    fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    private const val HEX = "0123456789abcdef"
}

/**
 * 为什么 [BodyDescriptor] **不存光照方向**。
 *
 * 唱片里的贴图是纯反照率（无光照），模型在唱片机里用无光照材质渲染，
 * 所以"当初采集时太阳在哪"与模型无关；图标是静止 2D 图，用固定的展示光照即可。
 * 这条注释是为了免得下一次有人以为"漏存了光照"而补上一个永远不会被读取的字段。
 */

/** 星环极轴的默认值（与 `RingSystemSpec` 一致，供解码时的兜底使用）。 */
internal val RING_DEFAULT_POLE: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0)
