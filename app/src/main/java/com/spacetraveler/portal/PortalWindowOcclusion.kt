package com.spacetraveler.portal

import com.spacetraveler.math.smoothstep
import java.util.Locale

/**
 * `d_far`（遮罩开始起作用的距离）从哪来。
 *
 * 三种几何来源都可能拿不到，最后才落 [FALLBACK]。**来源必须进日志**：
 * 真机上"模糊得太早 / 太晚"只有靠这一栏才能归因（方案 §7.5.1 的第三条硬约束）。
 */
enum class RoomDepthSource(
    /** 日志 / UI 上的中文名。 */
    val label: String,
) {
    /** `sense` 空间**网格**（最贴真实房间形状）。 */
    GRID("网格"),

    /** `sense` 空间**平面**（网格不可用时退一档）。 */
    PLANE("平面"),

    /** 房间包围盒（两者都不可用时退一档）。 */
    BOUNDS("包围盒"),

    /** 全都没有：用 [PortalWindowOcclusion.D_FAR_FALLBACK_M]，必须显式记日志。 */
    FALLBACK("兜底"),
}

/**
 * 一帧用的遮罩配置：`d_far` + 它的来源 + 用来算 `d_far` 的房间深度（米）。
 *
 * @param dFarM 洞开始变遮的距离（米）；`d ≤ dFarM` 时洞全开
 * @param source `dFarM` 的几何来源
 * @param roomDepthM 参与计算的房间深度（米，眼沿门面法线到最近房间边界）；
 *   为 `null` 表示没拿到几何（`source` 必为 [RoomDepthSource.FALLBACK]）
 */
data class MaskSpec(
    val dFarM: Double,
    val source: RoomDepthSource,
    val roomDepthM: Double?,
)

/**
 * 舱外门遮罩的 `w(d)`（方案 §7.5，需求 R11）。
 *
 * ```
 * w(d) = 0                                d ≤ d_far          // 全开：洞内是真实房间
 *      = smoothstep(d_far, d_far + fade, d)                  // 过渡（fade = 0 时是阶跃）
 *      = 1                                d ≥ d_far + fade   // 全遮：只剩磨砂板
 * ```
 *
 * ## 为什么 `d_far` 是"房间深度 × k"，不是手感常数
 *
 * 洞里的东西是**真实房间**（距离 `w_room`），门外的东西是**虚拟地表**（距离 `d`）。
 * 只有两者距离可比时，"透过洞看到房间"才读得出是对的；距离差太多时视差与尺度都对不上，
 * 这时候必须改成"磨砂板"（画一块虚拟的、模糊的舱内），而不是继续露一个对不上的房间。
 * 所以 `d_far` 由房间几何决定 —— 换机器 / 换房间要跟着变，写死一个数就是换个房间就失真。
 *
 * ## 为什么 `fade = 0`
 *
 * `SETTLE` 是一次性世界平移（≤ 8 m）：平滑过渡会让"远处的门还清晰"多持续 `fade` 秒，
 * 而那一刻门已经被搬走了（§7.5 表格）。所以跨过 `d_far` 的那一帧**必须**与平移同帧生效。
 * `fade` 保留成参数只是为了将来"必须淡入"时改一处。
 *
 * 纯函数、零 SDK、零状态：JVM 直接钉住（`PortalWindowOcclusionTest`）。
 */
object PortalWindowOcclusion {

    /**
     * `d_far` 与房间深度的比例（`d_far = clamp(k · w_room, MIN, MAX)`）。
     *
     * `1.0`：先按"门离玩家与房间边界差不多远"起步。真机要按"开始读不通"的距离 `d_bad`
     * 反推 `k ≈ d_bad / w_room`（方案 §7.5.1），模拟器量到的是合成房间，不能用来定 k。
     */
    const val K_D_FAR_PER_ROOM: Double = 1.0

    /**
     * `d_far` 下限（米）：`1.6`。
     *
     * 净开口中心高 `1.0795 m` 再加 `0.5 m` —— 小于它的话，玩家还没走到门口洞就该是全开的，
     * 遮罩会在门口"追着人变模糊"，看起来像坏了。
     */
    const val D_FAR_MIN_M: Double = 1.6

    /**
     * `d_far` 上限（米）：`8.0`。
     *
     * 再远净开口的张角 < 13.6°，洞里已经读不出内容，遮与不遮没有画面差别，
     * 继续放大只会让"接近时遮挡"拖到很不自然的距离。
     */
    const val D_FAR_MAX_M: Double = 8.0

    /**
     * 拿不到任何房间几何时的兜底 `d_far`（米）：`2.40`。
     *
     * 取 `D_FAR_MIN_M` 与"人走两步的距离"之间：既不会在门口就遮，也不会等到很远。
     * **必须显式降级**（写日志），不许静默 —— 静默失败会让"遮罩早了"变成无法归因的观感问题。
     */
    const val D_FAR_FALLBACK_M: Double = 2.40

    /**
     * 过渡宽度（米）：`0` = 阶跃（硬切）。
     *
     * 见类注释：`SETTLE` 的一次性平移不允许被淡入拖长。改这个值之前先读 §7.5 的硬约束。
     */
    const val FADE_M: Double = 0.0

    /**
     * 由房间深度算本帧的 `d_far`。
     *
     * @param roomDepthM 眼沿门面法线到最近房间边界的水平距离（米）；`null` / 非正数 /
     *   非有限值一律落到兜底
     * @param source 该读数的几何来源（调用方知道自己是从网格还是平面拿到的）
     * @return 夹在 `[D_FAR_MIN_M, D_FAR_MAX_M]` 内的 `d_far` 与来源
     */
    fun dFarFor(roomDepthM: Double?, source: RoomDepthSource): MaskSpec {
        val usable = roomDepthM != null && roomDepthM.isFinite() && roomDepthM > 0.0
        if (!usable) {
            return MaskSpec(dFarM = D_FAR_FALLBACK_M, source = RoomDepthSource.FALLBACK, roomDepthM = null)
        }
        val raw = K_D_FAR_PER_ROOM * roomDepthM!!.toDouble()
        val clamped = raw.coerceIn(D_FAR_MIN_M, D_FAR_MAX_M)
        return MaskSpec(dFarM = clamped, source = source, roomDepthM = roomDepthM)
    }

    /**
     * 本帧的遮罩权重。
     *
     * @param distanceM 眼到门框中心的水平距离（米）
     * @param spec 本帧的 `d_far`（见 [dFarFor]）
     * @param fadeM 过渡宽度（米），默认 [FADE_M]；`<= 0` 表示阶跃
     * @return `0` = 洞全开（露透传）/ `1` = 全遮（只剩磨砂板）
     */
    fun weightAt(distanceM: Double, spec: MaskSpec, fadeM: Double = FADE_M): Float {
        // 非有限距离：当作"就在门口"，宁可全开也不要突然全遮 ——
        // 全遮是可见的突变，全开只是没遮住，后者更像"还没算好"而不是"坏了"
        if (!distanceM.isFinite()) return 0f
        val d = distanceM.coerceAtLeast(0.0)
        if (d <= spec.dFarM) return 0f
        val fade = fadeM
        if (!fade.isFinite() || fade <= 0.0) return 1f
        val t = ((d - spec.dFarM) / fade).coerceIn(0.0, 1.0)
        // smoothstep：3t² − 2t³（一阶导数在两端为 0，与"硬切"在端点处衔接最自然）
        val smooth = t * t * (3.0 - 2.0 * t)
        return smooth.toFloat().coerceIn(0f, 1f)
    }

    /**
     * 一行日志用的人话（`遮罩 d_far=… 来源=… w_room=…`）。
     *
     * 格式固定成这一种：验收要 grep 这一串，改格式等于改判据。
     *
     * @param spec 本帧配置
     */
    fun describe(spec: MaskSpec): String {
        val roomText =
            spec.roomDepthM?.let { String.format(Locale.ROOT, " w_room=%.3fm", it) } ?: " w_room=n/a"
        return String.format(
            Locale.ROOT,
            "遮罩 d_far=%.3fm 来源=%s%s",
            spec.dFarM,
            spec.source.label,
            roomText,
        )
    }
}
