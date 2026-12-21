package com.spacetraveler.window.probe

import java.util.Locale

/**
 * 窗口内 **3D 内容面**（`SpatialView` 里的实体）与**窗口自身表面**是否共面的探针。
 *
 * ## 它要回答的问题
 *
 * 窗口里的 3D 面板按官方 FAQ 用 `depth(0.dp)` + `alignDepth(DepthBack)` 钉到窗口**背面**。
 * 钉得太准（z 恰好等于背面）就会与窗面**共面**：两个面到眼睛的距离只差一点点，
 * 逐像素轮流赢——屏幕上就是「紫白 / 黑白栅格」，而且**转头时栅格会移**，
 * 因为像素的胜负由视线角度决定。
 *
 * 官方 FAQ 的兜底写法给出了这条判据的原文（`docs/pico-cli-corpus` 内可查）：
 *
 * > Key: Use `-globalPosition.z` to reset the Entity to the z layer where the back of the window
 * > is located; **Adding `0.01f` is to avoid z-fighting caused by perfect alignment.**
 *
 * 也就是说：局部 **+z 朝观察者**（原文写 `globalPosition.z > 0` 表示"在窗口背面之前"），
 * 让开 1 cm 就不会再与窗面抢像素。
 *
 * ## 探针怎么用
 *
 * | 指令 | 作用 |
 * | --- | --- |
 * | `media probe` | 读一行/多行读数：注册了几个面、各自多大、偏置多少、是否有重复层 |
 * | `media probe z0` | 把偏置设成 0（**复现**共面栅格） |
 * | `media probe z10` | 把偏置设成 10 mm（默认值，推开共面） |
 *
 * A/B 判据很硬：偏置 0 时栅格出现、偏置非 0 时消失 ⇒ 共面 z-fighting 成立。
 * 若两种偏置下画面完全一样，说明栅格不是共面造成的，去查纹理 / 合成链路。
 *
 * ## 为什么不碰平台类型
 *
 * 本对象只存**数字**与一个"把偏置应用下去"的回调，不 import `com.pico.spatial.*`：
 * 这样偏置的判定逻辑可以在 JVM 上单测（见 `WindowLayerDepthProbeTest`），
 * 也符合 `modular-decoupling.mdc`（领域不依赖 SDK）。
 *
 * 线程：只在主线程读写（`SpatialView` / Compose / 调试指令都在主线程）。
 */
object WindowLayerDepthProbe {

    /**
     * 默认向观察者方向推开的距离（米）。
     *
     * **10 mm 直接取官方 FAQ 的值**（`-globalPosition.z + 0.01f`，原文说明是
     * "to avoid z-fighting caused by perfect alignment"）。理由：
     * - 大于深度量化：平面窗口深度固定 640 dp ≈ 0.32 m，1 cm 是窗深的 3%，
     *   肉眼看不出"面板浮起来"，也远大于任何深度精度；
     * - 小于窗口边界：早先有人把面推到窗外 1 m，被窗口体积裁掉、只剩磨砂底板
     *   （`MediaScreenRig` 的注释记着这条）。1 cm 与那个量级差 100 倍，不会触发。
     */
    const val DEFAULT_BIAS_M = 0.01f

    /** 允许的偏置上限（米）。留出余量的同时不让面板真的浮出窗口。 */
    const val MAX_BIAS_M = 0.02f

    /** 一个已注册的 3D 面的**结构化读数**（纯数据，便于日志与单测）。 */
    data class Facts(
        /** 面的名字（实体名 / 会话标签），用来在读数里区分是网页还是视频面。 */
        val name: String,
        /** 类别：`网页` / `视频` / 其它。 */
        val kind: String,
        /** 物理宽（米）。 */
        val widthM: Float,
        /** 物理高（米）。 */
        val heightM: Float,
        /** 纹理像素宽。 */
        val textureWidthPx: Int,
        /** 纹理像素高。 */
        val textureHeightPx: Int,
    )

    /** 一个已注册的 3D 面：读数 + 怎么把偏置应用下去。 */
    private class Layer(
        val kind: String,
        val facts: () -> Facts,
        val applyBias: (Float) -> Unit,
        /** 最近一次应用下去的偏置（米）；只用于读数，不参与判定。 */
        var appliedBiasM: Float,
    )

    /** 已注册的面（按注册顺序；同一 key 重复注册视为"重挂"而不是新层）。 */
    private val layers = LinkedHashMap<String, Layer>()

    /** 当前偏置（米）；0 = 共面（用来复现栅格）。 */
    private var overrideM: Float? = null
    val biasM: Float get() = overrideM ?: DEFAULT_BIAS_M

    fun biasFor(defaultM: Float): Float = overrideM ?: defaultM

    /**
     * 注册一个 3D 面。
     *
     * 重复注册同一个 key 只更新回调（窗口重挂时 `SpatialView` 会重建实体），
     * 这样读数里的"层数"不会因为重建而虚高。
     *
     * @param key 唯一键（用实体名）
     * @param kind 类别（`网页` / `视频`）
     * @param facts 读当前尺寸
     * @param applyBias 把偏置（米）应用到实体上的回调
     */
    fun register(
        key: String,
        kind: String,
        facts: () -> Facts,
        initialBiasM: Float = biasM,
        applyBias: (Float) -> Unit,
    ) {
        layers[key] = Layer(kind, facts, applyBias, initialBiasM)
        runCatching { applyBias(initialBiasM) }
    }

    /** 注销（实体销毁 / 窗口关闭）。 */
    fun unregister(key: String) {
        layers.remove(key)
    }

    /** 清空并恢复默认偏置（只给单测用；产品路径不要调）。 */
    fun reset() {
        layers.clear()
        overrideM = null
    }

    /**
     * 设置偏置并立刻应用到所有已注册的面。
     *
     * @param meters 偏置（米）；会夹到 `0..MAX_BIAS_M`
     * @return 给人看的一行回执
     */
    fun setBiasM(meters: Float): String {
        val clamped = meters.coerceIn(0f, MAX_BIAS_M)
        overrideM = clamped
        layers.values.forEach { layer ->
            layer.appliedBiasM = clamped
            runCatching { layer.applyBias(clamped) }
        }
        return "window probe：偏置=${millimeters(clamped)} mm（${verdict(clamped)}）"
    }

    /**
     * 读一份完整读数（多行）。
     *
     * 三种异常直接写在读数里，省得再开一轮取证：
     * 1. `偏置=0` → 共面，栅格风险；
     * 2. 同类面出现多个 → 场景里叠了两块（重复 attach）；
     * 3. 物理尺寸算出来 0 → 尺寸没量到，面板会按 1×1 建。
     */
    fun describe(): String {
        if (layers.isEmpty()) {
            return "window probe：没有注册任何 3D 面（窗口没开，或还在等场景句柄）"
        }
        val builder = StringBuilder()
        builder.append("window probe：层数=${layers.size} 偏置=${millimeters(biasM)} mm")
        builder.append(" → ${verdict(biasM)}")
        layers.forEach { (key, layer) ->
            val facts =
                runCatching { layer.facts() }.getOrElse {
                    Facts(key, layer.kind, 0f, 0f, 0, 0)
                }
            builder.append("\n  · ${facts.kind}[$key] ")
            builder.append("物理=${format(facts.widthM)}x${format(facts.heightM)}m ")
            builder.append("纹理=${facts.textureWidthPx}x${facts.textureHeightPx}px ")
            builder.append("偏置=${millimeters(layer.appliedBiasM)}mm")
            if (facts.widthM <= 0f || facts.heightM <= 0f) {
                builder.append(" ⚠尺寸为 0（还没量到）")
            }
        }
        val duplicates = layers.values.groupBy { it.kind }.filterValues { it.size > 1 }.keys
        if (duplicates.isNotEmpty()) {
            builder.append("\n  ⚠同类面出现多个：${duplicates.joinToString("/")}（疑似重复 attach）")
        }
        return builder.toString()
    }

    /**
     * 调试指令入口（`media probe` / `media probe z<毫米>`）。
     *
     * @param argument `null` / `status` = 读读数；`z0` / `0` / `6mm` = 设偏置
     * @return 一行或多行回执；参数不认识时以"失败："开头
     */
    fun command(argument: String?): String {
        val raw = argument?.trim().orEmpty().lowercase(Locale.US)
        if (raw.isEmpty() || raw == "status" || raw == "状态") return describe()
        val numeric = raw.removePrefix("z").removeSuffix("mm").removeSuffix("毫米").trim()
        val millimeters = numeric.toFloatOrNull()
            ?: return "失败：probe 只接受 z<毫米> 或空（收到「$argument」）"
        return setBiasM(millimeters / 1000f)
    }

    /** 偏置的判据一句话（读数与日志共用，避免两处说法漂移）。 */
    fun verdict(biasM: Float): String =
        if (biasM <= 0f) "共面，可能出栅格（z-fighting）" else "已推开，不应再与窗面抢像素"

    /** 米 → 毫米，保留一位小数（读数用）。 */
    private fun millimeters(meters: Float): String =
        String.format(Locale.US, "%.1f", meters * 1000f)

    /** 尺寸保留三位小数（米）。 */
    private fun format(meters: Float): String = String.format(Locale.US, "%.3f", meters)
}
