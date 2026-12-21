package com.spacetraveler.companion

import com.spacetraveler.companion.CompanionCommand.Intent

/** 任务名（日志 / 状态行口径）。 */
internal enum class CompanionTask(val designName: String) {
    /** 空闲：等指令 / 等巡视计时。 */
    IDLE("空闲"),
    COME_WAIT("过来等手势"),
    GO_HOLD("注视点停留"),

    /** 「去那边」：飞向注视落点。 */
    GO_THERE("去那边"),

    /** 飞向花。 */
    EAT_FLY("去花"),

    /** 采蜜动画中。 */
    EATING("采蜜"),

    /** 自发巡视：飞向航点。 */
    ROAM_FLY("巡视飞行"),

    /** 到航点后停留。 */
    ROAM_HOLD("巡视停留"),

    /** 飞回栖杆。 */
    PERCH_FLY("回杆"),

    /** 停在杆上。 */
    PERCH_REST("栖杆休息"),

    /** 落在玩家摊开的手掌上（跟随手移动）。 */
    HAND_PERCH("落在手上"),

    /** 绕着食指尖飞。 */
    FINGER_ORBIT("绕指飞行"),
}

/** 续时只写当前阶段时钟，不重发飞行目标、不重新进入动作。 */
internal class CompanionTaskClock {
    var phase = CompanionTask.IDLE
        private set
    var seconds = 0f
        private set
    var quietSeconds = 0f

    private var lostSeconds = 0f
    val interacting get() = phase == CompanionTask.COME_WAIT || phase == CompanionTask.HAND_PERCH ||
        phase == CompanionTask.FINGER_ORBIT
    val handRemaining get() =
        if (interacting) (CompanionSpec.HAND_SEEK_TIMEOUT_SECONDS - seconds).coerceAtLeast(0f) else 0f

    /** 三种手势阶段共用过来的时间。换手势立即响应，丢手只退出当前动作。 */
    fun followHand(kind: CompanionHandKind?, dt: Float): Boolean {
        if (handRemaining <= 0f) return false
        lostSeconds = if (kind == null) lostSeconds + dt else 0f
        phase = when (kind) {
            CompanionHandKind.PALM_UP, CompanionHandKind.BACK_UP -> CompanionTask.HAND_PERCH
            CompanionHandKind.INDEX_POINT -> CompanionTask.FINGER_ORBIT
            null -> if (lostSeconds >= CompanionSpec.HAND_RELEASE_SECONDS) CompanionTask.COME_WAIT else phase
        }
        return true
    }

    fun enter(next: CompanionTask) {
        lostSeconds = 0f
        phase = next
        seconds = 0f
    }

    fun advance(dt: Float) {
        seconds += dt
    }

    fun renew(intent: Intent): Boolean {
        if (intent == Intent.QUIET) {
            if (quietSeconds <= 0f) return false
            quietSeconds = CompanionCommand.QUIET_SECONDS
            return true
        }
        val current = when (phase) {
            CompanionTask.COME_WAIT, CompanionTask.HAND_PERCH, CompanionTask.FINGER_ORBIT -> Intent.COME
            CompanionTask.GO_THERE, CompanionTask.GO_HOLD -> Intent.GO_THERE
            CompanionTask.PERCH_FLY, CompanionTask.PERCH_REST -> Intent.GO_BACK
            CompanionTask.EAT_FLY, CompanionTask.EATING -> Intent.EAT
            CompanionTask.IDLE, CompanionTask.ROAM_FLY, CompanionTask.ROAM_HOLD -> null
        }
        if (intent != current) return false
        // 采蜜动画是实际进食进度，不能因重复口令延后结算。
        if (phase != CompanionTask.EATING) seconds = 0f
        quietSeconds = 0f
        return true
    }
}
