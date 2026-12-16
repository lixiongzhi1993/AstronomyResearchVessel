package com.spacetraveler.window.render

import android.util.Log
import android.graphics.Bitmap
import com.pico.spatial.core.ecs.resource.TextureResource
import kotlin.math.sin
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle

/**
 * 虚拟舷窗窗面的提示色。
 *
 * 颜色是**语义**而不是装饰：玩家不看文字也能知道现在这扇窗是什么状态。
 * - [EDITING]：青，可以继续改；
 * - [CONFIRMED]：黄，"图形确定了"，可以融合保存；
 * - [INVALID]：红，刚才那个动作被拒绝了（不连通、重心出墙等）。
 */
enum class FillTone {
    EDITING,
    CONFIRMED,
    INVALID,
}

/**
 * 舷窗渲染用的材质工厂。
 *
 * 只在这里决定色值与材质参数，模型层（`window/model`）不持有任何 ARGB：
 * 换配色只改这一个文件。
 *
 * 所有 PBR 材质都配了自发光兜底：Stage 里可能没有环境光，PBR 反照率不会自己变亮，
 * 窗框会渲染成接近纯黑而"消失"。给一点点自发光能在无光环境保住轮廓，有光时看不出来。
 */
object FrameMaterialPalette {

    /** 边框颜色 → 基色 RGB（线性空间近似值，够用即可，不做色彩管理）。 */
    private fun baseColorOf(color: FrameColor, selected: Boolean): Color4 {
        // 在不透明边框底色上预合成 60% 琥珀色，避免共面透明层闪烁。
        fun tint(r: Float, g: Float, b: Float, alpha: Float) =
            if (selected) Color4(.4f * r + .6f, .4f * g + .27f, .4f * b + .012f, alpha)
            else Color4(r, g, b, alpha)
        return when (color) {
            FrameColor.RED -> tint(0.55f, 0.12f, 0.12f, 1f)
            FrameColor.BLACK -> tint(0.09f, 0.10f, 0.11f, 1f)
            FrameColor.BLUE -> tint(0.13f, 0.24f, 0.50f, 1f)
            FrameColor.WHITE -> tint(0.82f, 0.84f, 0.86f, 1f)
            FrameColor.GOLD -> tint(1f,.71f,.23f,1f)
            FrameColor.SILVER -> tint(.90f,.93f,.97f,1f)
            FrameColor.WALNUT -> tint(.24f,.085f,.035f,1f)
            FrameColor.OAK -> tint(.59f,.31f,.12f,1f)
            FrameColor.CERAMIC -> tint(.96f,.92f,.80f,1f)
            FrameColor.COPPER -> tint(.94f,.43f,.24f,1f)
        }
    }

    /**
     * 真实/预览用的边框材质：磨砂金属。
     *
     * ## 剔除模式为什么是 `BACK`（2026-11-02 改）
     *
     * 官方经验 `imported-opaque-usd-materials-may-disable-back-face-culling` 的 zh-CN 原文：
     * > 部分 USD 资产导入后会自动关闭剔除……`NONE` 不会剔除背向观察者的面，
     * > 使原本可以提前排除的几何继续进入后续渲染处理。**视觉一致会掩盖这项额外成本。**
     *
     * 窗框是 `PortholeSolid.buildPortholeSolid` 挤出的**闭合壳体**：
     * 前环面（法线 `+Z`）、后环面（法线 `−Z`）、外壁（法线朝外）、内壁（法线朝窗洞里），
     * 四面闭合且法线一致朝外 —— 所以背向观察者的面**永远不可见**，剔除安全。
     *
     * 以前用 `NONE` 是抄了"薄片必须双面"的写法，但窗框不是薄片。
     *
     * ## 想回滚时改这里
     *
     * 只改这一个常量即可（PBR 与 Unlit 降级两条路径共用它）。
     * 若发现某个视角能"看进窗框内部"，说明环面法线有缺口 —— 改回 `NONE` 并记录原因。
     *
     * @param style 当前粗细 × 颜色（粗细不改材质，只有颜色影响这里）
     */
    fun frameMaterial(style: PortholeStyle, grain: TextureResource? = null, selected: Boolean = false): Material =
        runCatching {
                PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(baseColorOf(style.color, selected))
                    // 金属 0.9 / 粗糙 0.35：像磨砂金属，能映出房间亮处又不像镜子
                    if (grain != null) setBaseColorTexture(grain)
                    val (metal, roughness) = when (style.color) {
                        FrameColor.GOLD -> 1f to .22f
                        FrameColor.SILVER -> 1f to .16f
                        FrameColor.COPPER -> .95f to .35f
                        FrameColor.WALNUT -> 0f to .52f
                        FrameColor.OAK -> 0f to .68f
                        FrameColor.CERAMIC -> 0f to .12f
                        else -> FRAME_METALLIC to FRAME_ROUGHNESS
                    }
                    setMetallic(metal)
                    setRoughness(roughness)
                    setEmissiveColor(
                        if (selected) Color4(.42f, .16f, .005f, 1f) else Color4(FRAME_EMISSIVE, FRAME_EMISSIVE, FRAME_EMISSIVE, 1f),
                    )
                    setCullingMode(FRAME_CULLING_MODE)
                }
            }
            .getOrElse {
                Log.w(TAG_PORTHOLE_RENDER, "PORTHOLE-RENDER: PBR 边框不可用，降级为 Unlit -> ${it.message}")
                UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(baseColorOf(style.color, selected))
                    setCullingMode(FRAME_CULLING_MODE)
                    // 与 PBR 主干、以及窗内星空保持一致：平台默认开映射，会把设色压暗（KB C56）
                    setApplyToneMapping(false)
                }
            }

    /**
     * 虚拟舷窗窗面的半透明填充。
     *
     * 用 Unlit 而不是 PBR：这里要的是一个**稳定的颜色**，用来读状态；
     * PBR 在无光环境会变黑，状态颜色就读不出来了。
     */
    fun woodGrain(): TextureResource {
        val size = 256
        val pixels = IntArray(size * size) { i ->
            val x = (i % size) / size.toDouble()
            val y = (i / size) / size.toDouble()
            val rings = 258 * y + 7 * sin(5 * x + 8 * y) + 2 * sin(18 * x + 13 * y)
            val tone = (210 + 23 * sin(rings) + 14 * sin(rings * 3.1) + 7 * sin(1093 * y + 8 * x)).toInt()
            android.graphics.Color.rgb(tone, tone, tone)
        }
        val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        return try {
            TextureResource.create(bitmap).apply { toGlobal() }
        } finally {
            bitmap.recycle()
        }
    }

    fun fillMaterial(tone: FillTone): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(colorOf(tone))
            setOpacity(FILL_OPACITY)
            // 窗面是薄片，两面都要能看见，否则从背后看是空的
            setCullingMode(MaterialCullingMode.NONE)
            // 半透明层不写深度，否则会挡住窗内的星空
            setDepthWrite(false)
            setApplyToneMapping(false)
        }

    /** 轮廓细线材质：不透明亮线，任何状态下都清晰。 */
    fun outlineMaterial(tone: FillTone): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(colorOf(tone))
            setCullingMode(MaterialCullingMode.NONE)
            setApplyToneMapping(false)
        }

    /**
     * 真实舷窗**不贴墙**时的窗面材质：透明玻璃。
     *
     * ## 为什么必须是"能看见一点"的玻璃
     *
     * 需求是"不贴墙时只是透明玻璃，看不见外面星空" —— 如果做成完全透明，
     * 玩家会看到窗框中间是个洞，读不出"这里有一块玻璃"。所以留
     * [DETACHED_GLASS_OPACITY] 的淡淡白雾 + 一点自发光：
     *
     * - **自发光兜底**：Stage 里可能没有环境光/IBL，纯 PBR 在那种环境下渲染成接近零，
     *   玻璃会彻底消失（窗框材质已踩过这个坑，见 `createFrameMaterial`）。
     *   给 [DETACHED_GLASS_EMISSIVE] 就能保证任何光照下都有一层可见的薄雾。
     * - **低粗糙度**：有光照时会照出房间亮处的高光，看起来是抛光玻璃而不是磨砂贴纸。
     *
     * `depthWrite = false` 是关键：玻璃是薄片，写深度会把"本该透出来的房间"遮成黑块。
     *
     * PBR 建不出来时降级为 Unlit 半透明片 —— 观感差一点，但"玻璃"这个语义仍然成立。
     */
    fun detachedGlassMaterial(): Material =
        runCatching {
                PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4(GLASS_TINT_R, GLASS_TINT_G, GLASS_TINT_B, 1f))
                    setMetallic(0f) // 玻璃是非金属
                    setRoughness(GLASS_ROUGHNESS)
                    setOpacity(DETACHED_GLASS_OPACITY)
                    setEmissiveColor(
                        Color4(DETACHED_GLASS_EMISSIVE, DETACHED_GLASS_EMISSIVE, DETACHED_GLASS_EMISSIVE, 1f),
                    )
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                }
            }
            .getOrElse {
                Log.w(
                    TAG_PORTHOLE_RENDER,
                    "PORTHOLE-RENDER: PBR 玻璃不可用，降级为 Unlit -> ${it.message}",
                )
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4(GLASS_TINT_R, GLASS_TINT_G, GLASS_TINT_B, 1f))
                    setOpacity(DETACHED_GLASS_OPACITY)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setApplyToneMapping(false)
                }
            }

    /** 控制点小球材质：高对比橙色，与窗框任何颜色都不撞。 */
    fun handleMaterial(): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(HANDLE_R, HANDLE_G, HANDLE_B, 1f))
            setApplyToneMapping(false)
        }

    /**
     * 状态 → 提示色。
     *
     * `REAL` 永远不会走填充路径（真实舷窗是 Portal，不是半透明片），
     * 万一被传进来按"青"处理，不抛异常。
     */
    fun toneOf(state: PortholeState): FillTone =
        when (state) {
            PortholeState.EDITING -> FillTone.EDITING
            PortholeState.CONFIRMED -> FillTone.CONFIRMED
            PortholeState.REAL -> FillTone.EDITING
        }

    /** 提示色 → 具体颜色。 */
    fun colorOf(tone: FillTone): Color4 =
        when (tone) {
            FillTone.EDITING -> Color4(TONE_CYAN_R, TONE_CYAN_G, TONE_CYAN_B, 1f)
            FillTone.CONFIRMED -> Color4(TONE_AMBER_R, TONE_AMBER_G, TONE_AMBER_B, 1f)
            FillTone.INVALID -> Color4(TONE_RED_R, TONE_RED_G, TONE_RED_B, 1f)
        }
}

/** 边框金属度：0.9 接近金属，但保留一点漫反射，避免全黑。 */
private const val FRAME_METALLIC = 0.9f

/**
 * 窗框的剔除模式。
 *
 * `BACK`：窗框是闭合壳体（见 [FrameMaterialPalette.frameMaterial] 的说明），背面永远不可见。
 * 回滚用：改成 `MaterialCullingMode.NONE`。
 */
private val FRAME_CULLING_MODE: MaterialCullingMode = MaterialCullingMode.BACK

/** 边框粗糙度：0.35 是磨砂金属，再低会像镜子、再高会看不到反光。 */
private const val FRAME_ROUGHNESS = 0.35f

/** 自发光强度：0.04 在无光环境刚好保住轮廓，有光时几乎不可见。 */
internal const val FRAME_EMISSIVE = 0.04f

/** 虚拟窗面填充的透明度：0.35 足够看清背景，又不会盖掉几何关系。 */
private const val FILL_OPACITY = 0.35f

/** 编辑中提示色（青）。 */
private const val TONE_CYAN_R = 0.16f
private const val TONE_CYAN_G = 0.86f
private const val TONE_CYAN_B = 0.90f

/** 已确定提示色（琥珀/黄）。 */
private const val TONE_AMBER_R = 0.98f
private const val TONE_AMBER_G = 0.76f
private const val TONE_AMBER_B = 0.18f

/** 非法提示色（红）。 */
private const val TONE_RED_R = 0.95f
private const val TONE_RED_G = 0.22f
private const val TONE_RED_B = 0.20f

/** 控制点颜色（亮橙）。 */
private const val HANDLE_R = 1.0f
private const val HANDLE_G = 0.52f
private const val HANDLE_B = 0.10f

/** 离墙玻璃的基色（sRGB 线性分量）：略偏冷的白，贴近真实玻璃的色偏。 */
private const val GLASS_TINT_R = 0.86f
private const val GLASS_TINT_G = 0.92f
private const val GLASS_TINT_B = 1.0f

/**
 * 离墙玻璃的不透明度（0..1）。
 *
 * 0.12：足以看出"这里有一层玻璃"，又不至于把身后的房间遮成灰片。
 * 再往下（<0.05）在透视环境里几乎看不见；往上（>0.25）会像毛玻璃，反而更像屏幕。
 */
private const val DETACHED_GLASS_OPACITY = 0.12f

/**
 * 离墙玻璃的自发光兜底强度（0..1）。
 *
 * 0.05：无环境光的 Stage 里给窗面一层极淡的雾，保证玻璃不被渲染成完全透明。
 * 有正常光照时这点自发光看不出来（与窗框的 0.04 同一思路）。
 */
private const val DETACHED_GLASS_EMISSIVE = 0.05f

/**
 * 玻璃粗糙度。
 *
 * 0.05 接近抛光玻璃；调到 0.3 以上高光散成一片，玻璃会像磨砂塑料。
 */
private const val GLASS_ROUGHNESS = 0.05f
