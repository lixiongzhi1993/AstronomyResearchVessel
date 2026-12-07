package com.spacetraveler.telescope

/**
 * 与导航系统联动的**单向通知 + 结果反馈**状态机（纯逻辑，零 SDK）。
 *
 * ## 用户口径（2026-12-02 原话）
 *
 * > 望远镜锁定目标时是向导航系统发送锁定目标的信息，如果导航系统判断需要锁定此目标，
 * > 则执行锁定，并将锁定成功信息反馈给望远镜，望远镜准心变绿。同理如果锁定失败，
 * > 或者被导航系统切换了锁定目标，则望远镜准心变黄，望远镜不会跟随导航系统去瞄准新目标。
 *
 * 拆成三条可断言的规则：
 *
 * 1. **颜色只跟回执**：请求发出后准星**不变绿**；只有 [confirmLock] 才绿。
 * 2. **改锁就回黄**：导航的当前目标不再是本机锁的那个 → 准星黄（[observeNavigation]）。
 * 3. **不跟随**：本状态机只有 [TelescopeCrosshairState] 与 id，**没有角度**——
 *    它无法、也不该去改望远镜的指向。
 *
 * ## 为什么单独一个类
 *
 * 这段状态跨"点击 / 导航回执 / 每帧同步"三个入口，混在 rig 里就只能靠读代码验证。
 * 抽成纯函数后，黄↔绿、改锁回黄、重复回执都能在 JVM 里锁住（模拟器验不了回执时序）。
 */
class TelescopeCrosshairLink {

    /** 当前准星状态；默认黄色（未锁定）。 */
    var state: TelescopeCrosshairState = TelescopeCrosshairState.AIMING
        private set

    /** 本机已锁定的目标 id；`null` = 未锁定。 */
    var lockedTargetId: String? = null
        private set

    /** 已锁定目标的显示名（绿准星旁显示它）；`null` = 未锁定。 */
    var lockedLabel: String? = null
        private set

    /** 准星是否已锁定（绿色）。 */
    val isLocked: Boolean get() = state == TelescopeCrosshairState.LOCKED

    /**
     * **导航回执：锁定成功**。只有走到这里才变绿。
     *
     * @param targetId 导航实际锁定的目标 id
     * @param label 目标显示名（可以 `null`，那就只显示准星颜色）
     * @return 状态是否发生变化
     */
    fun confirmLock(targetId: String, label: String?): Boolean {
        if (targetId.isEmpty()) return false
        val changed = state != TelescopeCrosshairState.LOCKED || lockedTargetId != targetId
        state = TelescopeCrosshairState.LOCKED
        lockedTargetId = targetId
        lockedLabel = label
        return changed
    }

    /**
     * **导航回执：没有锁定**（相位不允许 / 目标已失效）。准星保持或回到黄色。
     *
     * @return 是否从绿退回黄
     */
    fun rejectLock(): Boolean = clear()

    /**
     * 手动解除锁定（玩家再点一次准星）。
     *
     * @return 之前是否处于锁定态
     */
    fun release(): Boolean = clear()

    /**
     * **每帧**读导航当前锁定的目标 id（只读，不反向指挥导航）。
     *
     * 导航在别处改锁 / 清锁时，本机必须回黄；望远镜**不跟着**去瞄新目标。
     *
     * @param navigationTargetId 驾驶会话当前锁定的目标 id；`null` = 没有锁定
     * @return 这一帧的对账结果（给日志用，见 [TelescopeNavDrift]）
     */
    fun observeNavigation(navigationTargetId: String?): TelescopeNavDrift {
        if (!isLocked) return TelescopeNavDrift.NOT_LOCKED
        if (navigationTargetId == null) {
            clear()
            return TelescopeNavDrift.NAV_CLEARED
        }
        if (navigationTargetId == lockedTargetId) return TelescopeNavDrift.STILL_LOCKED
        clear()
        return TelescopeNavDrift.NAV_SWITCHED
    }

    /**
     * 准星旁该显示什么名字：锁定时显示**锁定目标**，否则显示正在瞄准的那颗。
     *
     * 锁定后不再跟着"瞄准谁"换名字：绿准星旁的字必须是被锁的那个目标，
     * 否则玩家会把"被瞄准的星"读成"已锁定的目标"（读数类界面最误导的错误）。
     *
     * @param aimedLabel 当前瞄准的光点名字；`null` = 中心区域没有光点
     */
    fun displayLabel(aimedLabel: String?): String? =
        if (isLocked) lockedLabel ?: aimedLabel else aimedLabel

    /** 回到黄色并清掉目标；`true` = 之前是绿的。 */
    private fun clear(): Boolean {
        val wasLocked = isLocked
        state = TelescopeCrosshairState.AIMING
        lockedTargetId = null
        lockedLabel = null
        return wasLocked
    }
}

/** [TelescopeCrosshairLink.observeNavigation] 的对账结果（只用于日志与测试）。 */
enum class TelescopeNavDrift {

    /** 本机没锁定：没什么可对账的。 */
    NOT_LOCKED,

    /** 导航锁的还是同一个目标：保持绿色。 */
    STILL_LOCKED,

    /** 导航清掉了锁定：本机回黄。 */
    NAV_CLEARED,

    /** 导航改锁了别的目标：本机回黄，且**不跟随**。 */
    NAV_SWITCHED,
}
