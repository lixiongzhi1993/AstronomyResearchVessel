package com.spacetraveler.hud

import com.spacetraveler.gaze.GazeResult
import com.spacetraveler.gaze.gazeAngleDegrees

/**
 * 眼手协同读数的**节流器**（H1）。
 *
 * 三个输出时机：悬停目标变化、稳定悬停每 [intervalSeconds] 一次、这一帧有平台点击
 * （由调用方拼平台字段后自行输出，并调 [markPublished]）。节流状态只有两个数，
 * 放进组合根就是两个 `var`，所以整块留在这里。
 *
 * @param intervalSeconds 稳定悬停时的最小输出间隔（秒）
 */
class HudEyeTrace(
    private val intervalSeconds: Double,
    /**
     * **什么都没指着**时的输出间隔（秒）。
     *
     * 比悬停间隔长 5 倍：没有命中时本帧也没有新信息，逐帧打只会把 logcat 冲爆；
     * 但**不能不打** —— BUG-0307 的第一现场就是"看着面板却命中=无"，日志沉默等于没有证据。
     * 2026-12-09 真机实测：首版只在"命中变化 / 有命中"时输出，结果 `hud status` 显示
     * 面板 0/4 展开、命中=无，整轮没有一行 HUD-EYE 可读。
     */
    private val heartbeatIntervalSeconds: Double = 1.0,
) {

    /** 上一次输出时的"悬停指纹"；`""` = 还没输出过。 */
    private var publishedKey: String = ""

    /** 上一次输出的时刻（秒，单调时钟）。 */
    private var publishedAtSeconds: Double = 0.0

    /**
     * 判断这一帧要不要输出，并在需要时返回要打的行。
     *
     * @param nowSeconds 单调时钟（秒）
     * @param key 本帧悬停指纹（见 [hudEyeTraceKeyOf]）
     * @param hasHover 本帧是否指着某块面板 / 球（`false` 时只在指纹变化的那一刻输出）
     * @param core 已经拼好的主体读数
     * @return 要写进 logcat 的行；`null` = 这一帧不打
     */
    fun publish(nowSeconds: Double, key: String, hasHover: Boolean, core: String): String? {
        val interval = if (hasHover) intervalSeconds else heartbeatIntervalSeconds
        val due = nowSeconds - publishedAtSeconds >= interval
        val changed = key != publishedKey
        if (!changed && !due) return null
        publishedKey = key
        publishedAtSeconds = nowSeconds
        return core
    }

    /** 记下"这一行已经输出过"（平台点击那种调用方自己拼的行用它推进节流）。 */
    fun markPublished(nowSeconds: Double, key: String) {
        publishedKey = key
        publishedAtSeconds = nowSeconds
    }

    /** 清空（HUD 隐藏 / 切场景）：下一次显示的第一帧必定输出一行。 */
    fun reset() {
        publishedKey = ""
        publishedAtSeconds = 0.0
    }
}

/**
 * 本帧**眼手协同读数**（H1 的统一一行，纯拼串）。
 *
 * 一行要能同时回答四个问题（`docs/design/hand-eye-interaction-lessons.md` §2.2 L1–L3）：
 *
 * 1. 眼睛看的是哪一格？（`屏 / 行 / uv`，来自本项目自算的悬停射线）
 * 2. 这条射线从哪来、稳不稳？（眼追原点 / 原始方向 / 滤波方向 / 跳变 / 退化 / 样本率 / 样本龄）
 * 3. 与 HUD 摆位是不是同一个原点？（HUD 眼位 / 起点差 / 取源）
 * 4. 头朝向是什么？（A/B 与"是不是退化成头朝向"的对照）
 *
 * @param viewer 本帧观察者位姿（HUD 摆位用的那一份）
 * @param gaze 注视合成结果
 * @param hover 本帧悬停命中
 * @param contents 本帧四屏内容（用来把落点换成 hud-4 的格号）
 * @param nearest 本帧离指向最近的面板与夹角（`null` = 四屏全收起，没有可命中几何）
 * @param visiblePanelCount 本帧**画出来**的面板数（0–4）：0 = 这一帧命中几何为空
 * @param origin 本帧实际选中的射线来源
 */
fun buildHudEyeTraceLine(
    viewer: HudViewerPose,
    gaze: GazeResult,
    hover: HudDeckHit?,
    contents: Map<HudPanelSlot, HudPanelContent>,
    nearest: HudNearestPanel?,
    visiblePanelCount: Int,
    origin: HudRayOrigin,
): String =
    buildString {
        val panel = hover as? HudDeckHit.Panel
        val page = panel?.let { contents[it.slot]?.page }
        append("HUD-EYE 屏=")
        append(panel?.slot?.hudId ?: "—")
        append(" 行=")
        append(
            if (panel != null && page is HudInventoryPage) {
                HudInventoryLayout.cellAt(panel.point, page.entries.size)
                    ?.let { "${it + 1}/${page.entries.size}" }
                    ?: "—"
            } else {
                "—"
            },
        )
        append(" uv=")
        append(panel?.let { "(${"%.2f".format(it.point.u)},${"%.2f".format(it.point.v)})" } ?: "—")
        // 最近屏夹角：命中=无 时靠它区分「射线没打到屏」与「打到了但行判错」
        append(" 最近屏=")
        append(nearest?.let { "${it.slot.hudId} ${"%.1f".format(it.degrees)}°" } ?: "无几何")
        // 本帧有几块屏真的画出来了：0 = 命中几何为空（不是"没看准"）
        append(" 画=")
        append(visiblePanelCount)
        append("/4")
        append(" | 眼追 ")
        if (!gaze.hasEyeData) {
            append("无数据")
        } else {
            append("起点=")
            append(gaze.originM.describe())
            append(" 方向=")
            append(gaze.direction.describe())
            append(" 样本龄=")
            val ageMs = System.currentTimeMillis() - gaze.eyeTimestampMs
            append(if (gaze.eyeTimestampMs > 0L && ageMs in 0L..10_000L) "${ageMs}ms" else "—")
        }
        append(" | 稳定 ")
        val stabilized = gaze.stabilized
        if (stabilized == null) {
            append("—")
        } else {
            append("原始=").append(stabilized.rawDirection.describe())
            append(" 滤波=")
            append(stabilized.filteredDirection.describe())
            append(" 压掉=")
            append("%.1f".format(stabilized.rawToFilteredDegrees))
            append("° 跳变=")
            append(if (stabilized.jump) "是(${stabilized.jumpStreak})" else "否")
            append(" 退化=")
            append(if (stabilized.degraded) "是" else "否")
            append(" 样本率=")
            append("%.1f".format(stabilized.sampleRateHz))
            append("Hz")
        }
        append(" | 起点 HUD眼位=")
        append(viewer.eyeM.describe())
        append(" 差=")
        append("%.3f".format(gaze.originDeltaM))
        append("m 取=")
        append(gaze.originSource.name)
        append(" | 头向=")
        append(viewer.forward.describe())
        append(" 眼头夹角=")
        append(
            if (gaze.hasEyeData) {
                "%.2f".format(gazeAngleDegrees(gaze.direction, viewer.forward)) + "°"
            } else {
                "—"
            },
        )
        append(" | 指向=")
        append(origin.label)
    }

/**
 * 悬停指纹：屏 + hud-4 的格号。变化 = 玩家真的看向别处了（H1 的"立刻打一行"判据）。
 *
 * @param hover 本帧悬停命中
 * @param contents 本帧四屏内容
 */
fun hudEyeTraceKeyOf(
    hover: HudDeckHit?,
    contents: Map<HudPanelSlot, HudPanelContent>,
): String =
    when (hover) {
        is HudDeckHit.Panel -> {
            val page = contents[hover.slot]?.page
            val cell =
                if (page is HudInventoryPage) {
                    HudInventoryLayout.cellAt(hover.point, page.entries.size)?.toString()
                } else {
                    null
                }
            "${hover.slot.name}/${cell ?: "-"}"
        }
        HudDeckHit.Hub -> "HUB"
        null -> "NONE"
    }

/**
 * 一帧里**离指向最近**的那块面板（诊断用，纯计算、不改状态）。
 *
 * 存在的理由：BUG-0307 第一现场是"看着面板，`命中=无`"。只报命中结果时，读的人分不清是
 * ①射线根本没打到屏（夹角大 / 屏收起了），还是 ②打到了但行判错。夹角 < 屏的半角
 * （`HudDeckSpec.PANEL_HIT_...`）却仍然无命中，就只能是 ②或屏宽度为 0。
 *
 * @param pointer 本帧指向射线
 * @param panels 本帧实际可见的面板（缺项视为这一帧不参与命中）
 * @return `null` = 这一帧一块面板都没有可命中几何（全部完全收起）
 */
fun hudNearestPanel(
    pointer: HudPointer,
    panels: Map<HudPanelSlot, HudDeckVisiblePanel>,
): HudNearestPanel? {
    var best: HudNearestPanel? = null
    for (slot in HudPanelSlot.entries) {
        val panel = panels[slot] ?: continue
        if (!(panel.widthM > 0f) || !(panel.heightM > 0f)) continue
        val toCenter = panel.visibleCenterM - pointer.originM
        if (toCenter.lengthSquared() <= 0f) continue
        val degrees = gazeAngleDegrees(pointer.direction, toCenter)
        if (best == null || degrees < best.degrees) best = HudNearestPanel(slot, degrees)
    }
    return best
}

/**
 * 最近的一块面板与夹角（度）—— 见 [hudNearestPanel]。
 *
 * @param slot 哪一屏
 * @param degrees 射线与「射线起点 → 该屏可见中心」的夹角
 */
data class HudNearestPanel(val slot: HudPanelSlot, val degrees: Float)
