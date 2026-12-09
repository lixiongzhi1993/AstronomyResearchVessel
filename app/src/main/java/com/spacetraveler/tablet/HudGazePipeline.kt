package com.spacetraveler.tablet

import com.spacetraveler.hud.GAZE_JUMP_THRESHOLD_DEGREES
import com.spacetraveler.hud.GazeOriginSource
import com.spacetraveler.hud.GazeStabilizer
import com.spacetraveler.hud.HudDeckHit
import com.spacetraveler.hud.HudDeckVisiblePanel
import com.spacetraveler.hud.HudInventoryLayout
import com.spacetraveler.hud.HudInventoryPage
import com.spacetraveler.hud.HudPanelContent
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.StabilizedGaze
import com.spacetraveler.hud.gazeAngleDegrees
import com.spacetraveler.hud.gazeOriginChoice

/**
 * 眼追 → 悬停射线的**整条合成链**（稳定器 + 起点选择 + 退化边沿）。
 *
 * ## 为什么单独一个类（`HostBudgetTest` 的"涨之前先搬"）
 *
 * 组合根已经是 2.6 万行、372 个可变字段的巨类，加一条链路就涨一个字段是不允许的。
 * 这条链路自己的状态只有两样（滤波窗口 / 上次是否退化），与 HUD 的其它状态**没有交集**，
 * 正好整块搬出来；组合根只多一个 `val` 句柄、0 个可变字段。
 *
 * ## 口径（BUG-0307 R4 / R5）
 *
 * | 问题 | 做法 |
 * | --- | --- |
 * | 起点与 HUD 眼位不同源 | 交给 `gazeOriginChoice`：同源用真眼位，不同源用 HUD 眼位 |
 * | 方向逐样本跳 20°–31° | 交给 `GazeStabilizer`：中值滤波 + 跳变需两次同向确认 |
 * | 数据持续不稳 | 连续跳变 ⇒ 退回头朝向，并给出一行**只在边沿**输出的日志 |
 *
 * 它**只喂悬停**（展开 / 高亮 / 光标）。点击落点仍只认平台 `SpatialTapValue`
 * （见 `interaction-standard.md` §2.4.2 与 BUG-0307 E1）。
 *
 * 线程：只在帧循环里调。
 */
class HudGazePipeline {

    /** 方向稳定器（见 [GazeStabilizer]）。 */
    private val stabilizer = GazeStabilizer()

    /** 上一帧是否处于"退回头朝向"（只在边沿给日志，避免逐帧刷屏）。 */
    private var degradedLast = false

    /**
     * 本次清空以来**眼追方向与头朝向的最大夹角**（度）。
     *
     * 它是"平台到底给没给真正的眼动"的唯一自证量（2026-12-09 真机实测）：
     * 真人只要用眼球扫一眼旁边，眼头夹角就会到 5°–30°；如果整轮一直是 0.0°，
     * 说明 `EyeTrackingProvider.eyePose` 的旋转**就是头姿态的复制**，此时"眼手协同"
     * 实际是"头手协同"，任何眼追参数调优都不会有效果。
     */
    private var maxEyeHeadDegrees = 0f

    /** [maxEyeHeadDegrees] 的样本数（只统计有眼追数据的帧）。 */
    private var eyeHeadSamples = 0

    /**
     * 推进一帧。
     *
     * @param eyeGaze 本帧眼追样本；`null` = 没授权 / 不支持 / 位姿不可用
     * @param viewer 本帧观察者位姿（HUD 摆位用的那一份）
     * @return 本帧的悬停射线 + 读数所需的全部中间量
     */
    fun advance(eyeGaze: EyeGazeRay?, viewer: HudViewerPose): HudGazeInput {
        if (eyeGaze != null) {
            val eyeHead = gazeAngleDegrees(eyeGaze.direction, viewer.forward)
            if (eyeHead.isFinite()) {
                eyeHeadSamples += 1
                if (eyeHead > maxEyeHeadDegrees) maxEyeHeadDegrees = eyeHead
            }
        }
        val stabilized =
            eyeGaze?.let { stabilizer.push(it.direction, viewer.forward, it.timestampMs) }
        val origin = gazeOriginChoice(viewer.eyeM, eyeGaze?.originM)
        val pointer =
            if (stabilized != null) {
                // 退化时方向是头朝向，起点也必须回到 HUD 眼位：
                // "头朝向 + 眼球位置"又是一套混合源，会把 3–7 cm 的眼球偏移带进判定。
                val originM = if (stabilized.degraded) viewer.eyeM else origin.originM
                HudPointer(originM = originM, direction = stabilized.direction)
            } else {
                HudPointer(originM = viewer.eyeM, direction = viewer.forward)
            }
        val edgeMessage =
            if (stabilized != null && stabilized.degraded != degradedLast) {
                degradedLast = stabilized.degraded
                if (stabilized.degraded) {
                    "HUD 眼追退化：连续 ${stabilized.jumpStreak} 次跳变" +
                        "（> ${"%.0f".format(GAZE_JUMP_THRESHOLD_DEGREES)}°）" +
                        "→ 悬停改用头朝向 · 样本率=${"%.1f".format(stabilized.sampleRateHz)}Hz"
                } else {
                    "HUD 眼追恢复：连续稳定样本已够 → 悬停回到滤波后的眼追方向" +
                        " · 样本率=${"%.1f".format(stabilized.sampleRateHz)}Hz"
                }
            } else {
                null
            }
        return HudGazeInput(
            pointer = pointer,
            hasEyeData = eyeGaze != null,
            stabilized = stabilized,
            originSource = origin.source,
            originDeltaM = origin.deltaM,
            eyeTimestampMs = eyeGaze?.timestampMs ?: 0L,
            edgeMessage = edgeMessage,
        )
    }

    /** 清空（HUD 整块隐藏 / 眼追重连时调，避免旧样本把高亮拽回隐藏前的位置）。 */
    fun reset() {
        stabilizer.reset()
        degradedLast = false
        maxEyeHeadDegrees = 0f
        eyeHeadSamples = 0
    }

    /**
     * 一行稳定器自检（`hud status` 的「眼追稳定=」段）。
     *
     * 判读口径：`跳变` 是"被压掉的单帧尖峰"数，`退化` 为「是」表示当前悬停用的是头朝向
     * 而不是眼追方向 —— 出现这种情况时高亮跟着头走是**预期**（E8），不是算法不准。
     */
    fun statusLine(): String =
        "样本=${stabilizer.sampleCount} 跳变=${stabilizer.jumpCount}" +
            " 退化=${if (stabilizer.isDegraded) "是" else "否"}" +
            " 率=${"%.1f".format(stabilizer.sampleRateHz)}Hz" +
            " 眼头最大=" +
            if (eyeHeadSamples > 0) {
                "%.1f".format(maxEyeHeadDegrees) + "°（$eyeHeadSamples 帧）"
            } else {
                "—（无眼追帧）"
            }
}

/**
 * 一帧的注视合成结果（读数与断言都要它，避免组合根再存几个临时字段）。
 *
 * @param pointer 本帧用于悬停的射线
 * @param hasEyeData 本帧有没有可用眼追样本（`false` = 退回头朝向）
 * @param stabilized 稳定器输出；`false` 时 `null`
 * @param originSource 起点取自哪一边
 * @param originDeltaM 眼追原点与 HUD 眼位的距离（米）
 * @param eyeTimestampMs 平台样本时间戳（毫秒，用来算样本龄）
 * @param edgeMessage 非空 = 这一帧要打一行"退化 / 恢复"日志
 */
data class HudGazeInput(
    val pointer: HudPointer,
    val hasEyeData: Boolean,
    val stabilized: StabilizedGaze?,
    val originSource: GazeOriginSource,
    val originDeltaM: Float,
    val eyeTimestampMs: Long,
    val edgeMessage: String?,
)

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
 * @param pointerFromController 本帧用的是不是手柄射线
 */
fun buildHudEyeTraceLine(
    viewer: HudViewerPose,
    gaze: HudGazeInput,
    hover: HudDeckHit?,
    contents: Map<HudPanelSlot, HudPanelContent>,
    nearest: HudNearestPanel?,
    visiblePanelCount: Int,
    pointerFromController: Boolean,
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
            append("无数据（退回头朝向）")
        } else {
            append("起点=")
            append(gaze.pointer.originM.describe())
            append(" 方向=")
            append(gaze.pointer.direction.describe())
            append(" 样本龄=")
            val ageMs = System.currentTimeMillis() - gaze.eyeTimestampMs
            append(if (gaze.eyeTimestampMs > 0L && ageMs in 0L..10_000L) "${ageMs}ms" else "—")
        }
        append(" | 稳定 ")
        val stabilized = gaze.stabilized
        if (stabilized == null) {
            append("—")
        } else {
            append("滤波=")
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
                "%.2f".format(gazeAngleDegrees(gaze.pointer.direction, viewer.forward)) + "°"
            } else {
                "—"
            },
        )
        append(" | 指向=")
        append(if (pointerFromController) "手柄" else "注视")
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
