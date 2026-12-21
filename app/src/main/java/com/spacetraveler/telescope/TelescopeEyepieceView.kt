package com.spacetraveler.telescope

import java.util.Locale

/**
 * 目镜观察孔的**接近显隐**：玩家眼睛离眼杯越近，孔内的像面越亮；离开就淡出。
 *
 * ## 为什么不是"一进半径就整块出现"
 *
 * 玩家的头会自然晃动。硬开关会在阈值上反复闪（同一形态见 BUG-0235 的迟滞教训），
 * 所以用一段**线性淡入带**：距离 ≤ [FULLY_VISIBLE_M] 全不透明，≥ [FADED_OUT_M] 全透明，
 * 中间按距离线性插值。带内每帧只改材质透明度，不重建网格。
 *
 * ## 距离口径
 *
 * 距离是**眼睛（相机）到眼杯顶中心**的直线距离（米），不是到像面盘的距离。
 * 眼杯顶由 `TelescopeMountRig.eyepieceWorldPositionM()` 按资产拓扑算；
 * 像面盘在孔内更深处，所以眼睛到像面比到眼杯顶大约多 [EYEPIECE_BORE_DEPTH_M]。
 *
 * ## 为什么距离未知时默认可见
 *
 * 模拟器 / 调试截图不一定拿得到 HMD 眼位（`null`）。此时隐藏像面会让"画面到底有没有画"
 * 变得无法取证；默认可见是**取证优先**的降级，不是产品口径。真机上距离永远有值。
 */
object TelescopeEyepieceView {

    /**
     * 全不透明的距离上限（米）：玩家站在望远镜前低头看目镜的距离。
     *
     * 2026-12-02 由 0.38 放宽到 0.75：安装前提是"站位到目镜 ≈ 0.7 m"，
     * 而 0.38 m 意味着**只有把眼睛怼到孔口**才看得到画面 —— 站在正常观测位置
     * （0.6–0.7 m）时像面正好落在淡出带里，孔里一片黑（用户截图 1）。
     * 真实的目镜在 1 m 外也能看到一块发光的视场，所以这里按"站位可见"取值。
     */
    const val FULLY_VISIBLE_M: Double = 0.75

    /**
     * 完全透明的距离下限（米）：再远就看不见孔里的画面。
     *
     * 2026-12-07 由 1.20 m 放宽到 2.20 m（开发人员决定，见
     * `docs/changes/2026-12-07-adaptive-frame-scheduling.md`）：隔一步（约 1.5–2 m）
     * 仍应看得见一块发光视场 —— 真实的目镜在 2 m 外也能看到亮斑。
     * 0.75–2.20 m 之间是 1.45 m 的淡出带，让"走远 → 渐暗"看得出来
     * （硬开关会在阈值上闪，见 BUG-0235 的教训）。
     */
    const val FADED_OUT_M: Double = 2.20

    /**
     * **停止取样**的距离（米）：超过这个距离就不再更新像面内容，改用单色盖板。
     *
     * 与 [FADED_OUT_M] 是两个不同的判据，不要合并：
     * - [FADED_OUT_M] 决定**看不看得见**（透明度）；
     * - 本常量决定**值不值得算**（是否继续采样星表、重建星点网格）。
     *
     * 取 1.20 m：这是原来的淡出下限，也就是"这个距离以外细节本来就看不清"的经验值。
     * 1.20–2.20 m 之间像面仍可见（透明度 0.69→0），但内容已冻结并盖上单色板 ——
     * 那段时间主线程省下的正是 `ST/telescopeView` 的 1.2–1.9 ms。
     */
    const val FREEZE_M: Double = 1.20

    /**
     * "正在看目镜"的判据（米）：眼睛真的贴到孔口，才冻结支架屏刷新。
     *
     * 与 [FADED_OUT_M] 分开：0.75 m 以内画面开始全不透明，但玩家这时看的往往是支架屏
     * （屏和目镜并排），把屏冻结在 0.75 m 会让"全屏画面"停在一个旧帧上。
     */
    const val AT_EYEPIECE_M: Double = 0.28

    /** 目镜像面在孔内的深度（米）：眼杯顶到像面，只用于日志与读数。 */
    const val EYEPIECE_BORE_DEPTH_M: Double = 0.004

    /**
     * 距离 → 不透明度（`0..1`）。
     *
     * @param distanceM 眼睛到眼杯顶的距离（米）；`null` / 非有限 / 负数按"未知"处理
     * @return `1` = 完全可见；`0` = 完全隐藏
     */
    fun opacityForDistance(distanceM: Double?): Double {
        if (distanceM == null || !distanceM.isFinite() || distanceM < 0.0) return 1.0
        if (distanceM <= FULLY_VISIBLE_M) return 1.0
        if (distanceM >= FADED_OUT_M) return 0.0
        val span = FADED_OUT_M - FULLY_VISIBLE_M
        return 1.0 - (distanceM - FULLY_VISIBLE_M) / span
    }

    /**
     * 是否已经进入"眼睛贴在孔口"的范围（用于暂停支架屏缩略图）。
     *
     * 判据是 [AT_EYEPIECE_M]（0.28 m），**不是** [FADED_OUT_M]：
     * 0.28–0.75 m 之间画面已经全不透明，但玩家看的通常是并排的支架屏，
     * 冻结它会让全屏画面停在旧帧上。
     *
     * @param distanceM 眼睛到眼杯顶的距离（米）；`null` 视为不在目镜前
     */
    fun isAtEyepiece(distanceM: Double?): Boolean =
        distanceM != null && distanceM.isFinite() && distanceM >= 0.0 && distanceM < AT_EYEPIECE_M

    /** 一行读数。 */
    fun describe(distanceM: Double?): String =
        if (distanceM == null || !distanceM.isFinite()) {
            "目镜 距离=未知（画面按可见处理）"
        } else {
            String.format(
                Locale.US,
                "目镜 距离=%.3fm 可见度=%.2f%s",
                distanceM,
                opacityForDistance(distanceM),
                if (isAtEyepiece(distanceM)) "（看目镜）" else "",
            )
        }
}
