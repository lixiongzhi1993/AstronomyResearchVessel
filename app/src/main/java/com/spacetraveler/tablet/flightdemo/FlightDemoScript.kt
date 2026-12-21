package com.spacetraveler.tablet.flightdemo

import com.spacetraveler.flight.FlightOperation

/**
 * 组合根的**演示脚本**：自动演示 / 档位钻取 / 跃迁钻取三张时间表与它们的段类型。
 *
 * ## 为什么从 `PortholeEditorHost` 搬出来
 *
 * 这三张表只有"时刻 → 一个操作"的数据，不读宿主任何状态（宿主每帧按
 * `elapsedSeconds` 查表，然后调 `session.setOperation` / `setThrottleLever`）。
 * 留在 15 k 行的组合根里，它们既不可单测，也让人误以为演示脚本与飞行语义耦合。
 * 现在这里只依赖 `flight` 的 `FlightOperation`，宿主按名字引用。
 *
 * ## 时间是**模拟时间**
 *
 * 钻取会把模拟时间按 [TIER_DRILL_TIME_SCALE] 倍速推进；时间表里写的秒数都是模拟秒，
 * 不是墙上时间。改倍速必须与 [TIER_DRILL_STEPS] / [TIER_DRILL_STEP_SECONDS] 一起改，
 * 否则"该降档的时刻杆已经动了，但速度还没爬满"，看起来像状态机偶发失灵。
 */

/**
 * 自动演示的时间表：每一项表示"从第 [fromSeconds] 秒起按住 [operation]"。
 *
 * 顺序刻意安排成"先看转向、再看平移"：
 * 转向时星空整体扫过舷窗，是最容易从截图上判读的变化；
 * 平移只改 HUD 读数（星空在无穷远），放在后面验证"读数在动"。
 */
internal val AUTOPILOT_TIMELINE =
    listOf(
        AutopilotSegment(0f, FlightOperation.YAW_RIGHT),
        AutopilotSegment(3f, FlightOperation.PITCH_UP),
        AutopilotSegment(5f, FlightOperation.ROLL_RIGHT),
        AutopilotSegment(7f, FlightOperation.YAW_LEFT),
        AutopilotSegment(9f, FlightOperation.FORWARD),
        AutopilotSegment(12f, FlightOperation.STRAFE_LEFT),
        AutopilotSegment(14f, FlightOperation.STOP),
    )

/**
 * 自动演示里的一段。
 *
 * @param fromSeconds 起始时间（秒，含）
 * @param operation 这一段按住的操作；[FlightOperation.STOP] 表示清空输入
 */
internal class AutopilotSegment(val fromSeconds: Float, val operation: FlightOperation)

/**
 * 档位钻取的时间表：`fromSeconds` 起把推力杆摆到 `leverPosition`。
 *
 * 时长是按"一阶响应 3.5 个时间常数（≈2 s）才到 97% 本档上限"算的，
 * 每段都留够余量，保证升档条件真的能被满足（不然会看成"推到底也不升档"）。
 *
 * | 时刻 | 杆位 | 期望 |
 * | --- | --- | --- |
 * | 0 s | 0.99（越界档） | 亚光速 → 超巡 → 三档跃迁，逐档升到最高 |
 * | 12 s | 0.02（降档区） | 逐帧一路降回亚光速 |
 * | 16 s | 0.40（亚光速行程） | 稳定在小半档，不应再升降 |
 * | 20 s | 0.99（再次越界） | 再升一次，验证升档可重复 |
 *
 * 时间是**模拟时间**（钻取会把模拟时间按 [TIER_DRILL_TIME_SCALE] 倍速推进）。
 */
internal val TIER_DRILL_TIMELINE =
    listOf(
        TierDrillSegment(0f, 0.99f, "越界档：逐档升"),
        TierDrillSegment(12f, 0.02f, "降档区：逐档降"),
        TierDrillSegment(16f, 0.40f, "亚光速行程中段"),
        TierDrillSegment(20f, 0.99f, "再次越界"),
    )

/**
 * 跃迁钻取的时间表（M3 验收）。
 *
 * | 时刻 | 杆位 | 期望 |
 * | --- | --- | --- |
 * | 0 s | 0.99（越界档） | 亚光速 → 超巡 → 充能 → 恒星际 → 星区 → 星系内 → …（逐档升，跃迁中不重复充能） |
 * | 120 s | 0.02（降档区） | 拉回杆位：退出跃迁 → 落超巡 → 再逐档降到亚光速 |
 *
 * 120 s 不是随手定的：跃迁档现在是 8 段距离阶梯（`ThrottleTier` 的 KDoc），
 * 空视野里推满杆会一路升到「星系团」量级（最高 699 kly/s）并很快飞出母星系盘，
 * 留足余量才能看到"抵达 → 落超巡 → 在新层级重新锁定"。
 */
internal val WARP_DRILL_TIMELINE =
    listOf(
        TierDrillSegment(0f, 0.99f, "越界档长押：锁定 → 充能 → 跃迁 → 逐层深入"),
        TierDrillSegment(120f, 0.02f, "拉回杆位：退出跃迁并降档"),
    )

/**
 * 档位钻取的一段。
 *
 * @param fromSeconds 起始时间（秒，含）
 * @param leverPosition 这一段要摆到的推力杆位置 `0..1`
 * @param intentZh 这一段想验什么（只进日志，便于回看）
 */
internal class TierDrillSegment(
    val fromSeconds: Float,
    val leverPosition: Float,
    val intentZh: String,
)

/**
 * 档位钻取每帧切多少个子步（每个子步 [TIER_DRILL_STEP_SECONDS]）。
 *
 * 30 × 0.1 s = 3 s 模拟时间/帧：模拟器约 1 fps 时相当于 3 倍速，
 * 四档升完约 8 s 模拟时间 ≈ 9 帧。再大就会让日志密集到看不清。
 */
internal const val TIER_DRILL_STEPS = 30

/** 档位钻取的子步长度（秒）。取 `FlightDynamics.MAX_STEP_SECONDS` 的上限，积分最稳。 */
internal const val TIER_DRILL_STEP_SECONDS = 0.1f

/**
 * 档位钻取的时间放大倍数。
 *
 * 必须等于"每帧实际推进的模拟时间"，否则时间表（按秒写）与物理（按子步走）会错位：
 * 表现是"该降档的时刻杆已经动了，但速度还没爬满"，看起来像状态机偶发失灵。
 */
internal const val TIER_DRILL_TIME_SCALE = TIER_DRILL_STEPS * TIER_DRILL_STEP_SECONDS
