package com.spacetraveler.cockpit.adapter

import android.util.Log
import com.spacetraveler.cockpit.CockpitGrabHold
import com.spacetraveler.cockpit.aimedAtGrabPoint
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVector3
import java.util.Locale

/**
 * **锚定抓握**（用户 2026-12-03 的第 2 类）在座舱三件套上的适配层。
 *
 * ## 为什么不是"抓到就把物体挂到手关节上"
 *
 * 这三件都是**家具**，不是可随手摆弄的小道具：抓起来只改它们的**位置**，
 * 姿态始终由装配根决定（推杆/摇杆的底座必须保持水平，倾斜会让关节轴歪掉）。
 * 所以这里只写 `TransformComponent.setPosition`，不碰旋转。
 *
 * ## 拿到之后为什么会重新锁定
 *
 * `CockpitGrabHold` 在松手那一帧回到 `IDLE`，下一次必须重新长按满 3 s。
 * 这条规则由状态机保证，本类**不额外记"已解锁"标志**（两处真相必然漂移）。
 *
 * ## 模拟器限制（必须知道）
 *
 * 平台在模拟器上不派发握持事件（KB C37），`gripHeld` 恒 `false`，手位姿是静态占位。
 * 所以产品路径在模拟器上**永远不会**抓起来 —— 调试指令 `cockpit grab <id>` / `cockpit move`
 * 是唯一的取证入口（走同一个 `CockpitGrabHold`，只是跳过计时）。
 */
class CockpitFixtureGrab(private val rig: CockpitAssemblyRig) {

    /** 3 秒长按与锁定语义（纯逻辑，可单测）。 */
    private val hold = CockpitGrabHold()

    /** 当前被抓住的件；`null` = 没抓。 */
    private var grabbed: GrabFixture? = null

    /** 抓起来那一瞬间"手 → 根实体"的位移（米）：移动时保持这个相对关系，物体不会突然跳一下。 */
    private var handOffsetM: Vec3 = Vec3.ZERO

    /** 上一帧指到的件（日志节流用）。 */
    private var lastAimedId: String? = null

    /**
     * 调试抓住（`cockpit grab`）：跳过 3 s 计时后**冻结**产品路径的自动更新。
     *
     * 不冻结的话，下一帧 `update(aimed=null, gripHeld=false)` 会把状态机打回 `IDLE`，
     * 刚抓起的件立刻被放下 —— 模拟器没有握持事件（KB C37），必须在调试通道里保持住。
     */
    private var debugHeld: Boolean = false

    /**
     * 调试瞄准：把"本帧指到的件"钉在指定 id 上（`null` = 用真实射线）。
     *
     * 只为模拟器取证存在（手柄位姿是静态占位，假射线打不到抓握点，KB C37）。
     * 它**只替换瞄准结果**：握拳 / 长按 / 放下 / 抓握点半径等判据仍走产品路径。
     */
    private var debugAimedId: String? = null

    /**
     * 三件套是否被 hud-4 收起。
     *
     * 收起时**不接受抓握**：东西已经看不见，还能把它抓在手上（或长按 3 s 突然"抓住空气"）
     * 是比不能抓更难解释的形态。`false` 恢复时不重放旧瞄准，避免一帧内被抓起来。
     */
    private var stowed: Boolean = false

    /**
     * 跟随 hud-4 的开 / 关。
     *
     * 收起时顺手松手：正在抓的件留在原地（位置由装配根决定，不会飞走），
     * 状态机回到 `IDLE`，恢复放出后要重新长按 3 s。
     *
     * @param stowed `true` = 已收起（不接受抓握）
     */
    fun setStowed(stowed: Boolean) {
        if (this.stowed == stowed) return
        this.stowed = stowed
        if (stowed) {
            debugHeld = false
            hold.release()
            grabbed = null
            lastAimedId = null
        }
    }

    /**
     * 每帧推进抓握。
     *
     * @param pointer 手柄射线（`null` = 没有输入源）；命中判据是射线到抓握点的距离
     * @param handPositionM 手的位置（米，Stage 坐标）；`null` = 没有手位姿（模拟器）
     * @param gripHeld 握持键是否按住（调用方负责先与 `gripSignalSeen()` 与过）
     * @param nowSeconds 单调时钟（秒）
     * @param instantGrab 握拳抓握：`true` = 跳过 3 s 计时直接抓起（用户 2026-12-06 需求 1）
     */
    fun update(
        pointer: HudPointer?,
        handPositionM: Vec3?,
        gripHeld: Boolean,
        nowSeconds: Double,
        instantGrab: Boolean = false,
    ) {
        if (debugHeld) return
        if (stowed) return
        val aimed = debugAimedId?.let { rig.grabFixture(it) } ?: aimedFixture(pointer)
        // 握拳是"明确的抓握意图"，不再要求长按：直接进 GRABBED。
        // 松拳后 `gripHeld=false` 走同一段放下逻辑（物体留在原地并重新锁定）。
        if (instantGrab && grabbed == null && aimed != null) hold.forceGrab(aimed.id)
        val state = hold.update(aimed?.id, gripHeld || instantGrab, nowSeconds)
        if (aimed?.id != lastAimedId) {
            lastAimedId = aimed?.id
            if (aimed != null) {
                Log.i(TAG_COCKPIT_GRAB, "COCKPIT-GRAB: 指到 ${aimed.id}（长按 3 s 抓起）")
            }
        }
        when (state.phase) {
            CockpitGrabHold.Phase.GRABBED -> {
                if (grabbed == null) {
                    grabbed = aimed
                    handOffsetM =
                        if (handPositionM != null && aimed != null) {
                            val position = aimed.positionM()
                            if (position == null) {
                                Vec3.ZERO
                            } else {
                                Vec3(position.x - handPositionM.x, position.y - handPositionM.y, position.z - handPositionM.z)
                            }
                        } else {
                            Vec3.ZERO
                        }
                    Log.i(TAG_COCKPIT_GRAB, "COCKPIT-GRAB: 抓起 ${state.targetId}（进度=${state.progress}）")
                }
                val fixture = grabbed
                if (fixture != null && handPositionM != null) {
                    fixture.placeAt(
                        Vec3(
                            handPositionM.x + handOffsetM.x,
                            handPositionM.y + handOffsetM.y,
                            handPositionM.z + handOffsetM.z,
                        ).toVector3(),
                    )
                }
            }
            CockpitGrabHold.Phase.IDLE,
            CockpitGrabHold.Phase.CHARGING,
            -> {
                if (grabbed != null) {
                    // 放下：物体留在原地并**重新锁定**，下一次要再长按 3 s
                    Log.i(TAG_COCKPIT_GRAB, "COCKPIT-GRAB: 放下 ${grabbed?.id}（已重新锁定）")
                    grabbed = null
                }
            }
        }
    }

    /** 一行读数（`cockpit status` 追加）。 */
    fun describe(): String {
        val state = hold.state()
        val grabbedId = grabbed?.id ?: state.targetId ?: "—"
        return "抓握=${state.phase.name} 目标=$grabbedId 进度=${
            String.format(Locale.US, "%.0f%%", state.progress * 100f)
        }"
    }

    /**
     * 调试：直接抓起一件（跳过 3 s 计时，走同一个状态机）。
     *
     * @param id `throttle` / `joystick` / `console`
     */
    fun debugGrab(id: String): String {
        val fixture =
            rig.grabFixture(id)
                ?: return "COCKPIT-GRAB: 没有可抓握件「$id」（可用：${
                    rig.grabFixtures().joinToString("/") { it.id }
                }）"
        val position = fixture.positionM() ?: return "COCKPIT-GRAB: $id 根实体没有变换，抓不动"
        grabbed = fixture
        handOffsetM = Vec3.ZERO
        hold.forceGrab(id)
        debugHeld = true
        return String.format(
            Locale.US,
            "COCKPIT-GRAB: 抓起 $id 于 (%.3f, %.3f, %.3f)（调试后门，跳过 3 s）",
            position.x,
            position.y,
            position.z,
        )
    }

    /**
     * 调试：把手挪到某个位置（米，Stage 坐标的**增量**），物体跟着走。
     *
     * 走的是与真实抓握同一条"根实体位置 = 手位置 + 偏移"的路径，不是直接摆位。
     */
    fun debugMove(deltaM: Vec3): String {
        val fixture = grabbed ?: return "COCKPIT-GRAB: 没有抓住任何件（先 cockpit grab <id>）"
        fixture.moveBy(deltaM.toVector3())
        val position = fixture.positionM() ?: return "COCKPIT-GRAB: ${fixture.id} 根实体没有变换"
        return String.format(
            Locale.US,
            "COCKPIT-GRAB: ${fixture.id} → (%.3f, %.3f, %.3f)",
            position.x,
            position.y,
            position.z,
        )
    }

    /** 调试：松手（物体留在原地并重新锁定）。 */
    fun debugRelease(): String {
        val id = grabbed?.id ?: "—"
        debugHeld = false
        hold.release()
        grabbed = null
        return "COCKPIT-GRAB: 松手 $id（物体留在原地，已重新锁定）"
    }

    /**
     * 调试：把抓握瞄准钉在一件家具上（`null` = 回到真实射线）。
     *
     * 模拟器的假射线打不到抓握点（KB C37），没有这条入口就无法验证
     * 「握拳 = 瞬时抓起」这条产品路径。
     *
     * @param id 件名；`null` 表示取消调试瞄准
     * @return 人读回执（未知件名返回拒绝说明）
     */
    fun debugAim(id: String?): String {
        if (id == null) {
            debugAimedId = null
            return "COCKPIT-GRAB: 调试瞄准已取消（回到真实射线）"
        }
        val fixture =
            rig.grabFixture(id)
                ?: return "COCKPIT-GRAB: 没有可抓握件「$id」（可用：${
                    rig.grabFixtures().joinToString("/") { it.id }
                }）"
        debugAimedId = fixture.id
        return "COCKPIT-GRAB: 调试瞄准 = ${fixture.id}（握拳即抓；`cockpit aim off` 取消）"
    }

    /** 当前抓在手上的件 id（`null` = 没抓）；遮挡判定用它给"手上的件"开豁免。 */
    fun grabbedId(): String? = grabbed?.id

    /** 释放装配时清掉抓握状态（不写场景）。 */
    fun close() {
        debugHeld = false
        hold.release()
        grabbed = null
    }

    /** 本帧指到的那一件：取**离射线最近**的抓握点（多件同框时不会抓错）。 */
    private fun aimedFixture(pointer: HudPointer?): GrabFixture? {
        if (pointer == null) return null
        val origin = pointer.originM.toDoubleVec3()
        val direction = pointer.direction.toDoubleVec3()
        var best: GrabFixture? = null
        var bestAlong = Double.MAX_VALUE
        for (fixture in rig.grabFixtures()) {
            val anchor = fixture.anchorM()?.toDoubleVec3() ?: continue
            if (!aimedAtGrabPoint(origin, direction, anchor, fixture.radiusM.toDouble(), MAX_DISTANCE_M)) continue
            val along = DoubleVec3.dot(anchor - origin, direction.normalized())
            if (along < bestAlong) {
                bestAlong = along
                best = fixture
            }
        }
        return best
    }

    private companion object {
        /** 抓握最远距离（米）：站立时手臂加探身约 1.2 m，再远就不是"伸手可及"。 */
        const val MAX_DISTANCE_M = 1.2
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_COCKPIT_GRAB = "SpaceTraveler"
