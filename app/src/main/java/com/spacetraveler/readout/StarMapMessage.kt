package com.spacetraveler.readout

/**
 * 星图沙盘面板上那一行**状态 / 提示**（结构化数据，措辞在渲染时按语言取）。
 *
 * ## 为什么要结构化
 *
 * 面板上的这一行以前是 `StarMapControls.notice` / `StarMapSandboxHost.status` 里拼好的中文串。
 * 英文界面要么露出中文，要么得在状态机里再写一份英文判定 —— 两份判定必然漂移
 * （哪一句在什么条件下出现，只该写一次）。所以这里只留"发生了什么"，
 * 具体那句话交给 [ReadoutTexts.starMapMessage]。
 *
 * ## 为什么不放在 `starmap` 包里
 *
 * 它必须能被文案表渲染，而文案表（`readout`）不能反过来依赖 `starmap`（会形成包级循环）。
 * 放在 `readout` 里、由 `starmap` 单向引用，与 `WarpStatus` / `LandingReadout` 同一种分工：
 * 领域层给状态，文案层给句子。
 *
 * ## 单位约定
 *
 * 距离与半径都先被调用方格式化成**带单位的字符串**（`1.2 Gly` / `0.72 AU`），
 * 因为换算与有效位属于尺度层（`StarMapScale`），这里只管把词按语言拼起来。
 * 角度用**度**，位置用 **Mpc**（沙盘的坐标系，见 `StarMapView`）。
 */
sealed interface StarMapMessage {

    /** 星表还在解析（模拟器上约 4 s）。 */
    data object LoadingCatalog : StarMapMessage

    /** 星表资产缺失 / 格式变了：星图不显示。 */
    data object CatalogUnavailable : StarMapMessage

    /**
     * 空闲态：瞄准圈读数 + 锁定状态。
     *
     * @param radiusText 瞄准圈视半径（已带单位，如 `850 Mly`）
     * @param lockedName 已锁定目标的显示名；`null` = 未锁定
     */
    data class AimRing(val radiusText: String, val lockedName: String?) : StarMapMessage

    /**
     * 平移之后的焦点读数。
     *
     * @param xText 焦点 x（已按 `StarMapView.formatMegaparsecs` 格式化）
     * @param yText 焦点 y
     * @param zText 焦点 z
     */
    data class Focus(val xText: String, val yText: String, val zText: String) : StarMapMessage

    /** 座舱拒绝了「解锁」（跃迁非空闲期不能改目标）。 */
    data object CabinRefusedUnlock : StarMapMessage

    /**
     * 座舱拒绝了「锁定」。
     *
     * @param targetName 被拒的目标显示名
     */
    data class CabinRefusedLock(val targetName: String) : StarMapMessage

    /**
     * `starmap place` 的回执：沙盘被搬到某个 Stage 坐标。
     *
     * @param xM Stage x（米）
     * @param yM Stage y（米）
     * @param zM Stage z（米）
     */
    data class MovedTo(val xM: Double, val yM: Double, val zM: Double) : StarMapMessage

    /**
     * `starmap orbit` 的回执：转完之后的朝向。
     *
     * @param yawDegrees 方位角（度）
     * @param pitchDegrees 俯仰角（度）
     */
    data class Orbit(val yawDegrees: Double, val pitchDegrees: Double) : StarMapMessage

    /**
     * 缩放之后的新视半径。
     *
     * @param radiusText 已带单位的视半径
     */
    data class ViewRadius(val radiusText: String) : StarMapMessage

    /** 锁定期间试图缩放（需求：锁定后星图不能放大缩小）。 */
    data class ZoomBlocked(val lockedName: String?) : StarMapMessage

    /** 锁定期间试图平移（2026-11-15 决定）。 */
    data class PanBlocked(val lockedName: String?) : StarMapMessage

    /** 锁定期间试图定位飞船。 */
    data class LocateBlocked(val lockedName: String?) : StarMapMessage

    /** 锁定期间试图复位。 */
    data class ResetBlocked(val lockedName: String?) : StarMapMessage

    /** 已经放到最近，再放大也不动。 */
    data object ZoomAtNearest : StarMapMessage

    /** 已经放到最远（开局视半径）。 */
    data object ZoomAtFarthest : StarMapMessage

    /** 瞄准圈里没有可锁定的东西。 */
    data object NothingToLock : StarMapMessage

    /** 圈里咬住了东西，但它不是可跃迁目标（例如空区）。 */
    data object NoWarpTargetHere : StarMapMessage

    /**
     * 锁定成功。
     *
     * @param targetName 目标显示名
     */
    data class Locked(val targetName: String) : StarMapMessage

    /** 玩家自己解锁。 */
    data object Unlocked : StarMapMessage

    /** 外部（驾驶台 / 飞行会话）解锁后星图跟上的那一句。 */
    data object MirrorUnlocked : StarMapMessage

    /** 「定位飞船」成功。 */
    data object ShipLocated : StarMapMessage

    /** 不知道飞船在哪（当前目标不在星图上）。 */
    data object ShipUnknown : StarMapMessage

    /** 复位成功。 */
    data object ResetDone : StarMapMessage
}
