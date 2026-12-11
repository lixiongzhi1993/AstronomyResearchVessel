package com.spacetraveler.tablet

import com.pico.spatial.core.math.Vector3
import com.spacetraveler.debug.DEBUG_TIER_DRILL
import com.spacetraveler.debug.DEBUG_WARP_DRILL
import com.spacetraveler.surface.SurfaceProximity

/**
 * 组合根 [PortholeEditorHost] 的**文件级调参常量**（审查 R1 第一步，2026-12-05）。
 *
 * ## 为什么单独成一个文件
 *
 * `PortholeEditorHost.kt` 本轮实测 26 062 行 / 633 条 import / 356 个可变字段 / 507 个函数，
 * 比 2026-11-21 的 14 268 行涨了 73.6%。这 105 个文件级 `val` / `const val`（101 个 `const val` + 4 个 `val`）原本排在
 * 24 564 行的类体**结束之后**，是纯常量表：不读实例状态、不被别处 import，搬动不改变行为。
 *
 * ## 为什么不直接分给各机制
 *
 * 常量本该跟着"用它的那条机制"走（HUD 刷新间隔 → `hud`，停靠滑行 → `warp`），
 * 但那是后续切片。本轮只做**可验证的机械移动**：同包、零 import 变更、零行为变更，
 * 先让组合根降下来。`HostBudgetRules`（`app/src/test/.../architecture/`）把结构规模锁住，
 * 只许再降；下一刀按机制分组迁出时，预算表跟着下调。
 *
 * ## 可见性为什么是 internal
 *
 * 同包不同文件，`private` 失效；改成 `internal` 仍然只有 `tablet` 包（本模块）可见，
 * 没有扩大对外契约，也没有新增跨包依赖。
 */

/**
 * 是否启用"按时间表摆推力杆"的钻取（M2 档位钻取 / M3 跃迁钻取二选一）。
 *
 * 两个开关共用同一套驱动与相同的模拟时间倍速，只有时间表不同，
 * 所以这里合成一个判据，避免每处都写 `A || B` 而漏掉一处。
 */
internal val drillEnabled: Boolean get() = DEBUG_TIER_DRILL || DEBUG_WARP_DRILL

/** 自动演示时间表见 `tablet/flightdemo/FlightDemoScript.kt`。 */

/* * HUD 刷新间隔（纳秒）：10 Hz。再快只会让面板文字抖动，看不出更多信息。
 */
internal const val HUD_REFRESH_INTERVAL_NANOS = 100_000_000L

/**
 * 降落评估的刷新间隔（纳秒）：5 Hz（200 ms）。
 *
 * 一次评估要采 37 个点（每点一次 15 频带 fBm），盘面还要再采同一组 37 个点。
 * 判定量的变化尺度是米级：50 m/s 下 200 ms 走 10 m，远小于足迹直径（6.7 m 的判据带），
 * 10 Hz 与 5 Hz 在玩家眼里没有区别，而主线程成本差一倍。
 */
internal const val LANDING_ASSESS_INTERVAL_NANOS = 200_000_000L

/**
 * 起飞段"地板复查"的上报带宽（米）：终点离地在这个带宽内才写一行。
 *
 * 取 2 m：起飞剖面从 100 m 地板起步，正常爬升 1 s 后（约 1 m/s 起）已经明显高于它；
 * 2 m 内还贴着地板说明这一帧的爬升很小，正是 BUG-0194 要观察的窗口。
 */
internal const val FLOOR_TAKEOFF_PROBE_MARGIN_M: Double = 2.0

/**
 * 地板接触锁存的**释放余量**（米）：脚下离地高于「地板 + 它」才解除"贴到地板"锁存。
 *
 * 取 0.5 m：飞行地板 100 m 时约 0.5%，降落悬停 5 m 时 10%；比地形噪声大一个量级，
 * 又小于任何一次真实起飞第一帧的爬升。**不能取 0**：悬停在恰好地板高度时
 * `离地 − 地板 == 0`，取 0 会让锁存在"恰好等于"的浮点误差上抖动（BUG-0196 形态）。
 */
internal const val FLOOR_CONTACT_RELEASE_MARGIN_M: Double = 0.5

/**
 * 「安全壳刷回」日志的最小间隔（纳秒）：1 s。
 *
 * 无高度场天体（黑洞）的钳位是**逐帧**成立的判据，但它不像地形地板那样有"接触锁存"：
 * 船可能停在壳面上被反复钳位（贴边飞行），所以用时间节流而不是状态锁存。
 * 1 s 与其它 1 Hz 读数（`贴地·接触` / `FLOOR_RESET`）对齐，取证时一行一行对得上。
 */
internal const val SHELL_SNAP_LOG_INTERVAL_NANOS: Long = 1_000_000_000L

/**
 * `贴地·接触` 探针只对"离地小于这个高度"的天体上报（米）。
 *
 * 取 1 000 km：这个探针关心的是**有没有贴地 / 穿模**，1 000 km 之内才是"在它的大气 /
 * 低轨范围内"，再高就只是路过；同时避免把 1 Hz 的上报名额给几十 AU 外的天体占掉
 * （2026-11-25 实测：不设上限时 1 Hz 行全是几十 AU 外的小天体）。
 */
internal const val SURFACE_CONTACT_PROBE_MAX_ALTITUDE_M: Double = 1_000_000.0

/**
 * 地形扫掠采样的最大球面离地高度（米）：1 000 km。
 *
 * `applyProximity` 每帧对系内每一颗天体都跑一次 16 段 `SurfaceContact.minimumAlong`，
 * 但采样的消费者（地板 100 m / 5 m、视界 ≤ 1.15 × 大气层高度、降落候选）全都在近处才成立。
 * 取 1 000 km 与 `SURFACE_CONTACT_PROBE_MAX_ALTITUDE_M` 同量级：
 * 它既不改变任何近天体的判定，又让 99% 的远天体在每帧少做 18 次高度场求值
 * （2026-12-05 实测：系内 15+ 天体的扫掠占 `ST/cruiseProximity` 11–28 ms）。
 * **取大了只是白算，取小了会让远天体的"最低离地"失真**，所以下界不能低于
 * 大气层高度的 10 倍；1 000 km 对最厚的大气（约 90 km）仍有 11 倍余量。
 */
internal const val SURFACE_CONTACT_SWEEP_MAX_ALTITUDE_M: Double = 1_000_000.0

/**
 * 「表面世界拆场」的出带确认时间（秒）。
 *
 * 取 2.0：出带的抖动通常在 1–2 帧内回摆（交接门回差、视距判据卡边界、转头改变窗面
 * 覆盖判据），真机 72 Hz 下 2 s ≈ 144 帧、模拟器 15 fps 下 ≈ 30 帧，足够滤掉全部瞬时回摆；
 * 真正的"离开这个尺度"（跃迁 / 飞出星系 / 在系内飞远）至少是十几秒量级，晚 2 s 拆没有观感差别。
 *
 * **不能取 0**：拆一次要重建 36 块地形（约 18 s 墙钟，见 `BUG-0049` 第 19 次），
 * 卡在边界上反复拆会把落地变成幻灯片。
 *
 * **不能取更长**：留着不拆的代价是"太空里还挂着上一颗天体的地表世界"（BUG-0127），
 * 而用户口径是离开即拆。
 */
internal const val SURFACE_TEARDOWN_DELAY_SECONDS: Double = 2.0

/**
 * `face window` 的有效性校验最多等多少帧（等天球层换到新姿态）。
 *
 * 取 30：真机 72 Hz 下约 0.4 s，模拟器慢帧（0.5–2 fps）下也有十几秒余量。
 * 等不到就说明姿态被别的写入者覆盖了 —— 那时要打"未生效"而不是继续等，
 * 否则取证步骤会以为"对齐成功"（2026-11-23 正是靠这一条才分清读写时序）。
 */
internal const val FACE_CHECK_MAX_WAIT_FRAMES = 30

/**
 * 飞行存档的周期写盘间隔（游戏秒）。
 *
 * 3 s：`SharedPreferences` 写入 + fsync 是一次同步 IO（模拟器上 1–3 ms），
 * 每帧写会在长时间巡航天里白烧主线程；3 s 的丢失窗口对"重启回到上一处"完全够用，
 * 而**层级变化**是单独当场写的（见 `persistFlightIfDue`），跃迁到站不会丢。
 */
internal const val FLIGHT_SAVE_INTERVAL_SECONDS = 3f

/**
 * 停靠状态恢复的最长等待（游戏秒，`P4-D6d-2`）。
 *
 * 恢复要等首帧降落评估把"脚下那颗天体的地形"填上才算成立。正常在 1 帧内就有；
 * 取 2 s（真机 72 Hz ≈ 144 帧、模拟器慢帧也够一整轮地形首块）是给"存档里的位置
 * 恰好解析不到地形"（生成器配方变了 / 天体被删）留的降级窗口 ——
 * 超时就退回飞行模式并记一行，而不是把船永远钉在 5 m 上。
 */
internal const val RESTORE_DOCKED_TIMEOUT_SECONDS = 2f

/**
 * "站在传送门里"判定用的站立眼高（米）。
 *
 * 与 `universe/GalacticAim.playerEyePositionM()` 的 1.6 m 同一个口径（那里是 private 常量）。
 * 用途只有一个：把"眼位 − 眼高"当成脚底高度，与地板比较，判断玩家是不是**站着**在门的位置上。
 * 蹲下 / 坐到桌面上时这个差值会超出 `FLOOR_LEVEL_BAND_M`，那时不算站在门里。
 */
internal const val PORTAL_STANDING_EYE_HEIGHT_M = 1.6f

/**
 * 地形摆位用的**船体接触面**高度（米，Stage 坐标）。
 *
 * 0 = Stage 原点所在的水平面，也就是"船底接触面 / 甲板基准"：`FlightSession` 报的
 * `离地` 从这个面往下量，`TerrainSurfaceRig.placeTerrainRoot` 再把地形放到
 * `接触面 − 离地` 处。**不能改用窗心高度**（`nearestWindowCenterM().y` ≈ 1.86 m，
 * 舷窗开在眼上方）：那等于假设"窗心就是船"，整片地形会被抬高 1.86 m，
 * 于是日志报 `离地=5.00m`、画面上地面只有 3.14 m 远（视差偏快）。
 * 2026-12-02 模拟器实测根变换 y = −3.14 → 改用本常量后 −5.00，与飞行口径一致。
 */
internal const val SHIP_CONTACT_PLANE_Y_M = 0f

/**
 * 气巨 / 冰巨允许出舱的最大眼高（米，相对流体层顶 10 bar）。
 *
 * 50 m 的理由：5 m 是停靠高度（`SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M`），
 * 留 10 倍余量吸收"停靠抖动 / 读数取整"；同时远小于云底（木星约 22.2 km），
 * 所以这个闸**不可能**在云层里放行出舱。超过它 EgressGate 退回 `BLOCKED_TERRAIN`，
 * 提示"这里站不住"——因为云里确实没有面可以站。
 */
internal const val GAS_SEA_EGRESS_MAX_ALTITUDE_M = 50.0

/**
 * 舷窗布置落盘节流（秒）。
 *
 * 1 s：一次移动 / 换墙 / 删除就是一次变更，1 s 能把连续拖动合并成一次写盘；
 * 又短到"刚摆好就退出"几乎不会丢（退出时还有一次补写，见 `dispose()`）。
 * `SharedPreferences.commit()` 是同步 IO，不能按帧写。
 */
internal const val PORTHOLE_SAVE_INTERVAL_SECONDS = 1f

/**
 * 换墙时重心距墙边的最小留白（米）。
 *
 * 5 cm：比房间扫描的厘米级抖动大，避免刚换完墙就被 D10 判成"重心出墙"而自动脱离。
 * 与平板「换墙」按钮共用这一个值。
 */
internal const val PORTHOLE_WALL_ANCHOR_MARGIN_M = 0.05f

/**
 * 写进存档的"系内船位"上限（AU）：1 ly ≈ 63 241 AU。
 *
 * 取 1 ly：任何行星系的可见尺度（含奥尔特云）都在它以内，而"跃迁中途被强制掉档"
 * 会留下 10⁷–10⁹ AU 的伪位移 —— 那种值存下来，恢复后窗外所有天体都在无穷远。
 * 判据在组合根（`writeFlightSave`），这里只给一个可追溯的量级依据。
 */
internal const val FLIGHT_SAVE_MAX_SYSTEM_DISTANCE_AU = 63_241.0

/**
 * 补锁的超时（秒）：星表还没解析到存档里的目标时，最多等这么久。
 *
 * 30 s：实测星表解析 1–3 s，日志里首次"星表就绪"约 2 s；留一个数量级余量，
 * 又不会让"目标 id 已变更 / 星表没装"这种永不可能成立的情况一直挂在待办里。
 */
internal const val FLIGHT_SAVE_LOCK_RETRY_TIMEOUT_SECONDS = 30f

/**
 * 自动接近时"摆平姿态"的时间常数（秒）。
 *
 * 0.4 s：从 40° 倾角恢复到 5° 需要约 1.1 s（`1 - exp(-t/0.4)`），
 * 玩家看得到船体在转、但不会等太久；再快会像"瞬移"，再慢会让 `LEVEL` 段停很久。
 */
internal const val LEVEL_ATTITUDE_TAU_SECONDS = 0.4

/**
 * 自动下降的退化判据（AU）：船位与天体中心距离小于它时不推进。
 *
 * 1e-12 AU ≈ 0.15 mm：远小于任何天体半径，只用来挡住除零；
 * 双精度在 1 AU 处的 ULP ≈ 9 km，所以这里不可能误判"贴地"。
 */
internal const val DEGENERATE_DISTANCE_AU = 1e-12

/**
 * 航线导航的巡航杆位（`0..1`）。
 *
 * 0.95 取的是"本档前进行程接近满推、但不进入越界档"：`ThrottleLever.TRAVEL_ZONE_END = 0.96`，
 * 越过它就等于向飞控请求升档，自动驾驶会一路升到跃迁档去追一颗行星。留 1% 余量。
 */
internal const val AUTOPILOT_CRUISE_LEVER = 0.95f

/**
 * 导航控制器把档位从超巡切到亚光速的距离倍数：`2.0 × 接近壳距`。
 *
 * 理由：壳内每帧都有"强制退超巡"闸门（`SurfaceProximity.shouldForceSublight`），
 * 若控制器在壳内继续请求超巡，两道闸会互相覆盖并每帧刷日志。
 * 2 倍壳距处切亚光速后，以 200 km/s 量级进壳只需几秒，是一段看得见的减速逼近。
 */
internal const val WAYPOINT_SUPERCRUISE_SHELL_MULTIPLE = 2.0

/**
 * 到达判据的接近壳**余量**（比例）：船心距 ≤ `壳距 × (1 + 该值)` 就交接给地表接近。
 *
 * 0.02（地球约 64 km）不是"手感"，是**几何必需**：巡航瞄准的是"落点方向上的壳点"，
 * 船是**穿过**那一点，而不是停在球心距上。转向死区（1.0°）让航迹有一个几十公里的
 * 横向偏差 δ，最近球心距因此比壳面高 `δ² / (2·壳距)` —— 地球 50 km 偏差只有 0.4 km，
 * 但不留任何余量时浮点与死区都可能让它"永远差一点"，船飞过去而不交接。
 * 取 0.02 能吸收 δ 达约 600 km 的偏差，同时只让交接点高出约 64 km（对准段本来就在 200 km 以上）。
 */
internal const val WAYPOINT_ARRIVAL_SHELL_TOLERANCE = 0.02

/**
 * 航线导航读数日志的间隔（纳秒）：1 Hz。
 *
 * 逐帧打会淹没其它日志；1 Hz 足够在模拟器验收时看出"偏差在收敛、距离在缩"。
 */
internal const val WAYPOINT_STEER_LOG_INTERVAL_NANOS = 1_000_000_000L

/**
 * "天体几何暂缺"的容忍时长（秒）：2 s。
 *
 * 依据：现场实测只在**启动后第一帧**缺一次（天体表重建完就有）；2 s 覆盖几十帧，
 * 足以滤掉这种瞬时状态，又不会让真正的"标签根本不存在"一直静默地转。
 * 超过它的缺失按缺陷处理：放弃导航意图、写清等了多久，由航线超时把该航点记成跳过。
 */
internal const val WAYPOINT_GEOMETRY_MISS_GRACE_SECONDS = 2.0

/**
 * 落点对准日志的间隔（纳秒）：1 Hz。
 *
 * 对准可能持续几十秒（上万公里大圆弧），1 Hz 足以看出"剩余米数在收敛、经纬度在爬"；
 * 逐帧打会与导航读数日志一起把 logcat 淹没。
 */
    internal const val WAYPOINT_ALIGN_LOG_INTERVAL_NANOS = 1_000_000_000L

    /**
     * 垂直段剖面探针的采样间隔（纳秒）：1 s。
     *
     * 1 Hz 的理由：`LANDING-ALIGN` 也是 1 Hz，两份日志可以逐行对照；再快会让降落段
     * logcat 被探针刷满（实测下降段约 30 fps，10 Hz 就是每 3 帧一行）。
     */
    internal const val DESCENT_PROFILE_LOG_INTERVAL_NANOS = 1_000_000_000L

    /**
     * 连续几次判定"偏慢 / 不动"才升级成 `告警=是`（BUG-0207）。
     *
     * 2 次 = 至少两秒都慢。取 2 的理由：一帧卡顿（重帧 90–300 ms）会污染单帧比值，
     * 但不会让两秒都偏慢；再大（3 次）会让"慢了一秒就复位"的情况看不见。
     */
    internal const val DESCENT_PROFILE_ALERT_STREAK = 2

    /**
     * 两次采样允许的最大间隔（秒）：超过它就算"换段"，这一帧当首帧。
     *
     * 3 s = 采样间隔的 3 倍。取 3 的理由：这段代码跑在 30 fps 的帧里，正常间隔 ≤1.2 s；
     * 3 s 只可能是停靠 / 摆位 / 长卡帧之后，那时拿旧时间戳算秒速必然误报"不动"。
     */
    internal const val DESCENT_PROFILE_STALE_SECONDS = 3.0

/**
 * 对准爬升的高度上限相对"接近壳高度"的比例：0.9。
 *
 * 接近壳（半角 72.5°）是"已抵达、由地表接近接管"的边界，再往上就退回系内巡航。
 * 留 10% 余量是为了不跨过它 —— 跨过会重新触发导航的到达判定，两个状态机抢同一次接近
 * （见 `PortholeEditorHost.alignCeilingAltitudeM`）。
 */
internal const val ALIGN_CEILING_SHELL_FRACTION = 0.9

/**
 * 导航球目标光点 / 准星坐标采样的间隔（纳秒）：1 Hz。
 *
 * 这条采样要算两次开方 + 两次反余弦；逐帧写会把 logcat 刷满，也不利于事后比对。
 * 1 Hz 足够看出"偏离是在变大、收敛，还是来回抖"。
 */
internal const val NAV_PROBE_LOG_INTERVAL_NANOS = 1_000_000_000L

/**
 * 追踪日志里"虚空星系层"名单最多列几颗。
 *
 * 12 是"能在一屏 logcat 里读完"的上限；富团成员可达几百颗，全列会把一行日志拉成几 KB，
 * 反而不好 grep。数量另有一个 `n=…` 字段，不会漏掉总数。
 */
internal const val TRACE_GALAXY_LIST_LIMIT = 12

/**
 * 停靠构图重建的包络半角步长（度）。
 *
 * 0.25°：4 s 的滑行从 25° 到 30° 只重建 20 次（60 fps 下平均 12 帧一次），
 * 视觉上连续，又不会每帧重建 300 多片的网格（每帧重建 = BUG-0104 的形状）。
 */
internal const val DOCKED_COMPOSITION_STEP_DEG = 0.25f

/**
 * 停靠构图重建的最小间隔（秒）：4 次/秒。
 *
 * 只在滑行结束**之后**生效（滑行本身要 20 次 / 4 s，压冷却会把刹车压成跳变）。
 * 远离速度到跃迁档时，角径每秒能变化上百度；单靠 0.25° 步长会每帧重建一次
 * 400 多片的网格（BUG-0104 的形状）。4 次/秒 = 每次重建最多 40 ms 的 20% 占用，
 * 而那个速度下结构 1 s 内就缩成一个点，重建之间的跳变看不出来。
 */
internal const val DOCKED_COMPOSITION_COOLDOWN_SECONDS = 0.25f

/**
 * HUD 面板内容的重画间隔（纳秒）：4 Hz。
 *
 * 每次重画都要新注册一张 640×288 的贴图，四块各自独立判"内容有没有变"。
 * 60 Hz 重画四块会把显存池打满（KB C30），而 4 Hz 已经比人眼读一屏 4 行的速度快；
 * 姿态跟随是另一条路径，仍然每帧写。
 */
internal const val HUD_PANEL_REDRAW_INTERVAL_NANOS = 250_000_000L

/**
 * hud-3 的"距目标剩余距离"刷新周期（纳秒）。
 *
 * 用户 2026-12-03 明确要求"每秒刷新 1 次"：比面板重画（4 Hz）更低，
 * 是因为距离每帧都在变，跟着重画四位小数只会让读数一直在跳，反而读不出来。
 */
internal const val HUD_TARGET_DISTANCE_REFRESH_NANOS = 1_000_000_000L

/**
 * 中间屏「信息」页最多列几行结构资料。
 *
 * 4：贴图 384 px 高、去掉标签栏后内容区约 300 px，每行约 20 px，4 行正好不挤；
 * 超出的资料在 HUD-2 里仍能看到。
 */
internal const val CONSOLE_INFO_MAX_STRUCTURE_LINES = 4

/** 纳秒 / 毫秒。帧预算判断用它换算（`System.nanoTime` 只给纳秒）。 */
internal const val NANOS_PER_MILLISECOND = 1_000_000L

/** 纳秒 / 秒。`scene objects log` 的间隔换算用（间隔是秒，时钟是纳秒）。 */
internal const val NANOS_PER_SECOND = 1_000_000_000L

/**
 * 逼近演示里白闪峰值的停留时长（演示秒）。
 *
 * 取 0.35 s：真实路径在峰值那一帧换天，硬切被换天盖着；演示不换天，
 * 留 0.35 s 才够 1 fps 的 Stage 至少命中一帧（KB C31），截图能拍到"全白"。
 */
internal const val DEMO_FLASH_HOLD_SECONDS = 0.35

/**
 * 逼近演示里白闪的淡出时长（演示秒）。
 *
 * 取 0.30 s：再短会变成"白 → 黑"的硬切（看起来像崩），再长则整段白得发闷。
 */
internal const val DEMO_FLASH_FADE_SECONDS = 0.30

/** 方向退化判据（米²）：平方长度小于它就不信这条视线，退回正前方。 */
internal const val MINIMUM_DIRECTION_LENGTH_SQUARED = 1e-4f

/**
 * 存档里"方向可用"的判据（单位向量长度）：0.01。
 *
 * 存档的 `heading` / `frameForward` 是 Float 文本，正常值接近 1；
 * 0.01 只用来挡零向量与坏数据（写 0 表示"没记录"，见 [FlightSave] 的字段说明）。
 */
internal const val MINIMUM_DIRECTION_LENGTH = 0.01f

/**
 * 「透镜船头可用」的判据（单位向量平方长度）。
 *
 * 0.5 ≈ 与单位长度差 ±29%：只用来挡 `Vec3.ZERO` 这类完全退化的值，
 * 真正的单位化由 `WarpLens.frameOf` 自己做（它自己会拒零向量）。
 */
internal const val MINIMUM_FORWARD_LENGTH_SQUARED = 0.5f

/**
 * `galaxy sky` 不指定星系时用的演示 id。
 *
 * 与 `galaxy approach` 的演示 id 分开：天图只按 id 派生配方，不依赖场景状态，
 * 所以这里可以用任何合法 id；固定一个便于日志前后对照。
 */
internal const val DEMO_SKY_GALAXY_ID = "galaxy:sky-bake-demo"

/**
 * 启动期单帧"可延后重活"的预算（毫秒）。
 *
 * 冷启动前几帧各有一份一次性开销：建一扇窗 ~1 s、一层深空网格 0.9–2 s、
 * 一扇星尘网格 ~1 s、首次类加载 + JIT 2 s。任何两块叠在同一帧就会逼近
 * WindowManager 的 5 s 输入分发超时（BUG-0049 残余）。
 *
 * 取 1200 ms：比最贵的一块（~2 s 的首次 systemCruise）小，所以它后面那块一定让开；
 * 稳态下这一帧到判断点通常只花了 < 30 ms，永远不会跳过（不影响正常补层）。
 */
internal const val STARTUP_HEAVY_BUDGET_MS = 1200L

/**
 * 程序化天图的盘面倾角 / 滚转（度）。
 *
 * 必须与 `InteriorSkyParameters` 的默认 `poleTiltDegrees = 32` / `poleRollDegrees = 18`
 * **一致**：天图就是按这两个角把银河带画进贴图的，跟随的方位角要绕同一条银极转，
 * 否则带会绕错轴、飞起来往盘外翻。
 */
internal const val PROCEDURAL_SKY_POLE_TILT_DEGREES = 32.0

/** 程序化天图的滚转（度）；见 [PROCEDURAL_SKY_POLE_TILT_DEGREES]。 */
internal const val PROCEDURAL_SKY_POLE_ROLL_DEGREES = 18.0

/**
 * 视线离开四块面板多久自动收起（秒）。
 *
 * 3 s ≈ "低头看油门再抬头"的一次完整来回：比它短的离开不该引起闪动。
 * 四块**全部**超时才收起，只看一块时另外三块不该消失。
 */
internal const val HUD_AUTOCOLLAPSE_SECONDS = 3.0

/**
 * 稳定悬停时多久打一行**眼手协同读数**（秒）。
 *
 * 0.2 s = 5 Hz：M3「悬停跳动 ≤ 1 次/秒」与 M5「注视→高亮 ≤ 100 ms」都要靠它取样，
 * 再稀就看不出单帧抖动，再密（逐帧 90 Hz）会把 22 s 的一轮写成 2000 行。
 */
internal const val HUD_EYE_TRACE_INTERVAL_SECONDS = 0.2

/** 拖动整组方位的死区（度）：小于它的变化不写状态，避免姿态微颤。 */
internal const val HUD_AZIMUTH_DEAD_ZONE_DEGREES = 1.0f

/**
 * hud-4 "宽容点击"窗口（秒）：离开物品行后这段时间内扣扳机仍算点这一行。
 *
 * 0.5 s ≈ 一次手抖 / 眼动落点漂移：再长就会变成"点空白也触发"，玩家无法用"点空"取消。
 */
internal const val HUD_INVENTORY_LATCH_SECONDS = 0.5

/**
 * 抓取期间球能跟到多高的仰角上限（度，正负对称）。
 *
 * 为什么是 70°：球是朝向玩家的四边形，`orthogonalUp(toEye, UP)` 在 ±90°（正上方/正下方）
 * 退化（叉乘为零）；留 20° 余量既能让"把球往上提"看起来跟手，又不会把姿态算成 NaN。
 * 松手后球会自己滑回 −20°，所以这个上限只影响拖动过程中的观感。
 */
internal const val HUD_HUB_DRAG_ELEVATION_LIMIT_DEGREES = 70f

/** 纳秒 → 秒。指向计时用秒，`System.nanoTime()` 给的是纳秒。 */
internal const val NANOS_TO_SECONDS = 1e-9

/** 座舱三件套装配失败后的重试间隔（纳秒）：3 s，避免每帧三次加载失败日志刷屏。 */
internal const val COCKPIT_RETRY_NANOS: Long = 3_000_000_000L

/**
 * 望远镜安装失败后的重试间隔（纳秒）：3 s。
 *
 * 与 [COCKPIT_RETRY_NANOS] 同值同理由。原来**没有**节流：墙不够宽时
 * `advanceTelescope` 每帧重解一次，真机实测刷出 **22 795 行 / 约 4 分钟**
 * （≈90 行/秒，BUG-0312），日志本身就成了掉帧源。
 */
internal const val TELESCOPE_RETRY_NANOS: Long = 3_000_000_000L

/**
 * 房间扫描「无墙态自愈」的第一次自动重扫延迟（纳秒）：6 s。
 *
 * 依据（BUG-0313，2026-12-08 真机 05:04 → 05:11）：启动时网格只扫到一面门扇，
 * 玩家走动之后平面检测能给出 5 面墙，手动重扫一次就恢复。6 s 足够让玩家在开局面
 * 抬一下头 / 走两步，把"这一次扫描只看过门"的窗口让过去；再短（1–2 s）会与
 * 启动期的网格 / 平面初始化抢同一批锚点，扫出来还是同一份残缺结果。
 */
internal const val ROOM_SELF_HEAL_FIRST_DELAY_NANOS: Long = 6_000_000_000L

/**
 * 无墙态自愈的**退避上限**（纳秒）：30 s。
 *
 * 一次扫描最多要 2 s 网格轮询 + 6 s 平面等待，30 s 间隔下占空比 ≤ 27%，
 * 不会因为"这间屋真的没有可装窗的墙"而永久烧电；同时玩家换个房间再走动时
 * 半分钟内一定会有一次新扫描。
 */
internal const val ROOM_SELF_HEAL_MAX_DELAY_NANOS: Long = 30_000_000_000L

/**
 * 无墙态最多自动重扫几次：3 次。
 *
 * 3 次 = 6 s + 12 s + 18 s ≈ 36 s，覆盖"开局没看到墙 → 走两步 → 平面检测就绪"这条
 * 实测会恢复的路径（真机 2026-12-08 约 7 s 就恢复了）。用完仍失败说明这间屋真的
 * 没有能装 1.2×0.8 m 窗的墙面，交给平板上的「重新扫描 / 使用演示房间」两个出口，
 * 不再无限重扫。
 */
internal const val ROOM_SELF_HEAL_MAX_ATTEMPTS: Int = 3

/** 四块面板实体的名字前缀，后面接槽位名（日志里唯一标识）。 */
internal const val HUD_PANEL_ENTITY_PREFIX = "HudPanel-"

/** 中央那颗球（整组旋转把手）的实体名。 */
internal const val HUD_HUB_ENTITY_NAME = "HudHub"

/** 收起态图标的实体名。 */
internal const val HUD_ICON_ENTITY_NAME = "HudIcon"

/** 手柄指向光标的实体名。 */
internal const val HUD_CURSOR_ENTITY_NAME = "HudCursor"

/** 面板外侧"门框"竖线实体名的前缀，后面接槽位名。 */
internal const val HUD_EDGE_LINE_ENTITY_PREFIX = "HudEdgeLine-"

/**
 * 标定物的默认前向距离（米）。
 *
 * 0.8 m 是"一臂略近"的距离：模型长 20 cm 时张角约 14°，能看清机头朝向与双垂尾；
 * 再近会被头动的视差放大成"在脸前晃"，再远就小得看不清姿态。
 * 与四个虚拟面板（1.15 m）错开一个深度，靠近时不会撞在一起。
 */
internal const val NAV_ANCHOR_DEFAULT_FORWARD_M = 0.8f

/**
 * 标定物默认摆在眼高下方多少米。
 *
 * 0.28 m @ 0.8 m 前 → 仰角约 −19°，正好在四面板下缘（约 −20°）之下：
 * 抬头看面板、低头看球，两层信息不会互相遮挡。
 */
internal const val NAV_ANCHOR_DEFAULT_BELOW_EYE_M = 0.28f

/**
 * 距离测试图的朝向下限（米）。
 *
 * 窗心与眼位的距离通常在 3–5 m，比这个小一个数量级就说明视口是坏的（或眼正好在窗心），
 * 那时算出来的方向是噪声，必须退回船头方向而不是把测试图摆到随机方向。
 */
internal const val CHART_MINIMUM_FORWARD_LENGTH_M = 0.1f

/**
 * `target find` / `target lock` 最多列出多少条候选。
 *
 * 10：一张控制台回执能读完的上限。查 `a` 这种单字母会命中几十个目标，
 * 全列出来既读不完也会把 HTTP 响应撑长；真正要锁时应该给更具体的名称或 id。
 */
internal const val MAX_TARGET_MATCHES = 10

/**
 * `target find <中心天体类型>`（黑洞 / 中子星 / 致密 …）最多列多少个恒星系。
 *
 * 与 [MAX_TARGET_MATCHES] 分开：同类型的目标动辄几百个（星图目标表 6 400 个恒星系里
 * 致密中心约占 6%），10 条足够挑一个"最近的"，再长只是噪声。
 */
internal const val MAX_TYPE_MATCHES = 8

/**
 * `surface mm` 不给 `angle` 时用的像素张角（弧度）。
 *
 * 依据：产品窗约 2 m 处、单目约 2064×2208（KB 里记的是 1 mrad/像素量级），
 * 即**一个像素 ≈ 1 mrad**。它只影响"可见特征"那一行（多细的起伏还有 1 px），
 * 不影响深度量子与让位 —— 后两者与像素无关，别把这两件事混着读。
 */
internal const val DEFAULT_MILLIMETER_TIER_ANGLE_RAD = 1.0e-3

/**
 * 薄壳法线让位的硬上限（米），与 [MillimeterTier.MAX_NORMAL_OFFSET_M] 同值。
 *
 * 留一份本地副本只为让"拒绝"那行的文案不必跨模块取常量；
 * 判据本身仍以 `MillimeterTier` 为准（那里有单测锁住），这里只用来决定理由怎么写。
 */
internal const val MILLIMETER_TIER_MAX_NORMAL_OFFSET_M = 0.05

/**
 * 距离测试图设计布局的半幅（度）= 最大偏移 7° + 板半角 2°。
 *
 * 窗孔的视角半幅比它小就按比例收（见 `chartAngularScaleOf`）：
 * 板落到窗框外时，截图上的"没画出来"是假象，不是被测结论。
 */
internal const val CHART_DESIGN_HALF_SPAN_DEGREES = 9.0

/**
 * 深度图卡首次建件的默认距离（米）。
 *
 * 取 **1 km** 而不是最坏的 40 km：1 km 是这一轮四个档位里唯一 "几何 / 浮点 / 深度都不该出问题"
 * 的对照档。连它都判不出 10 m 间隔，说明问题不在精度而在"深度测试 / 写深度根本没开" ——
 * 那 40 km 档的读数就没有意义。四档顺序也按"从安全到最坏"推进。
 */
internal const val DEFAULT_DEPTH_CHART_DISTANCE_M = 1_000f

/**
 * 深度图卡对窗孔短边的**填充率**：0.85。
 *
 * 留 15% 余量：格子的红边要在窗框内留出几个像素的纯色背景，否则判"红边在不在"时
 * 会把窗框当红边。再小则格子退化到几十像素，抗锯齿会把格心染成中间色。
 */
internal const val DEPTH_CHART_FILL_SHARE = 0.85

/**
 * 深度图卡每格半角的下限（度）：0.8。
 *
 * 换算到 2064 像素宽、约 90° 视场上约 18 px 半角 —— 再小格心就只剩十几个像素，
 * "蓝 / 红"会被抗锯齿平均成紫色，读不出结论。
 */
internal const val DEPTH_CHART_MIN_HALF_ANGLE_DEG = 0.8

/**
 * 深度图卡每格半角的上限（度）：6.4。
 *
 * 6.4° × 2 格宽 + 间隙 ≈ 23° 横向半幅，已经接近整墙风挡的短边半角；
 * 再大就会被窗框切掉（切掉的格子读成"没画出来"，是假象）。
 */
internal const val DEPTH_CHART_MAX_HALF_ANGLE_DEG = 6.4

/**
 * `nav aim` 认为"目标点太近、方向没有意义"的距离下限（米）。
 *
 * 1 cm：小于它时 `normalize(目标 − 眼)` 会被房间里的噪声放大成任意方向，
 * 解出来的姿态看起来"随机乱转"，排查时会误判成姿态算错。
 */
internal const val AIM_MIN_DISTANCE_M = 0.01f

/** 方形光效实体名的前缀，后面接槽位名与序号。 */
internal const val HUD_PORTAL_GLOW_ENTITY_PREFIX = "HudPortalGlow-"

/**
 * 眼睛位置采样间隔（纳秒）：历史 10 Hz；2026-11-03 起跟死每帧读，常量仅留兼容。
 *
 * 天球球心只在走过 1 cm 时才写 ECS（`SkyEyeAnchor.SNAP_METERS`），所以采样比帧率低
 * 两个数量级也不会被看出来；而 `latestData` 是一次跨进程调用，每帧读是白付开销。
 */
internal const val EYE_SAMPLE_INTERVAL_NANOS = 100_000_000L

/** 眼位日志前几次逐条打（之后每 [EYE_LOG_EVERY] 次一条，避免走动时刷屏）。 */
internal const val EYE_LOG_VERBOSE_LIMIT = 5

/** 眼位日志的抽样间隔。 */
internal const val EYE_LOG_EVERY = 50

/** 一位 / 两位 / 三位小数格式化见 `TelemetryText.kt`（`round1` / `round2` / `round3`）。 */

/**
 * 星尘状态日志间隔（秒）。
 *
 * 2 s：自动飞行时间表每段只有 2–3 s，这个间隔刚好每段打一行；
 * 再密就只是重复同一组数字。
 */
internal const val STAR_DUST_LOG_INTERVAL_SECONDS = 2f

/**
 * 残转轴取证：船体角速度低于此值（rad/s）视为静止，不打印点积。
 *
 * 与星尘场残余转动归零的量级同档；再小的角速度人眼读不出方向感，
 * 日志写成"静止"比打出一个噪声点积更清楚。
 */
internal const val RESIDUAL_AXIS_OMEGA_EPSILON = 1e-4f

/**
 * 残转轴 / 期望轴模长平方低于此值视为零向量（点积判据不适用）。
 *
 * 1e-12 ≈ 分量 1e-6 的平方，远小于单位轴的浮点误差。
 */
internal const val RESIDUAL_AXIS_LENGTH_SQ_EPSILON = 1e-12f

/**
 * 1 天文单位 = 多少米。
 *
 * 由 `SurfaceProximity.KM_PER_AU`（149,597,870.7 km，IAU 2012 定义值）派生，
 * 不在两处各写一个 1.496e11 —— 一旦两处不同，T2 的纹素地距会悄悄偏 0.1%。
 */
internal const val METERS_PER_AU = SurfaceProximity.KM_PER_AU * 1_000.0

/**
 * `target angle` 的「离地」读数上限（米，离平均球面）。
 *
 * 1 000 km = 1 000 000 m：超过它就不是"贴地"了，报离地只是噪声（百 AU 处是 1.4e13 m）。
 * 同时也是**是否去取地形场**的判据 —— `terrainFieldOf` 会为整颗行星建高度场，
 * 深空里每次 `target angle` 都建一遍不值得。
 */
internal const val NEAR_SURFACE_READOUT_M = 1_000_000.0

/**
 * 平板被"收到视野外"时背板所在的 Stage 坐标（米）。
 *
 * `y = −30 m`：远在房间下方。选"搬远"而不是"缩小 / 摘实体"：
 * - 缩小到 0 会在某些渲染实现里退化成退化矩阵（NaN 法线），不值得试；
 * - 摘实体之后面板什么时候被平台重建不可控（见 [com.spacetraveler.debug.command.DebugCommand.SetTabletVisible]）；
 * - 搬远只改一个 `TransformComponent`，可逆且不影响 Compose 树。
 */
internal val TABLET_PARKED_POSITION_M = Vector3(0f, -30f, 0f)

/**
 * 判定"平板面板某一根正交基轴退化成零向量"的阈值（模长平方，无单位）。
 *
 * 四元数读回 NaN / 零时，`cross` 会给出零向量，再往下除就是 NaN 坐标。
 * 1e-6 远小于任何真实方向的分量平方（单位向量每轴 0..1），只用来挡住退化输入。
 */
internal const val MIN_PANEL_AXIS_LENGTH_SQUARED = 1e-6f

/**
 * 操作面输入日志的间隔（秒）。
 *
 * 0.5 s：拖拽时人眼需要看到"滑到一半 ⇒ 轴值约 0.3"这种中间值，
 * 2 s 太稀会只抓到端点；更密则日志刷屏（`input swipe` 一次只有几帧）。
 */
internal const val INPUT_LOG_INTERVAL_SECONDS = 0.5f

/**
 * 头姿调试日志的间隔（秒）。
 *
 * 1 s：转视角时"forward 是否跟着变"要在一次拖动里就能看出变化，2 s 会漏掉快速转头；
 * 更密没有额外信息（头姿是平滑量，不是逐帧事件）。
 */
internal const val HMD_TRACKING_LOG_INTERVAL_S = 1f

/**
 * 跃迁倒计时日志的间隔（秒）。
 *
 * 1 s：倒计时窗口只有 10 s，1 s 一行正好能数出"10、9、8…"；
 * 0.5 s 会打出 20 行重复信息，2 s 又看不出还剩几秒。
 */
internal const val WARP_COUNTDOWN_LOG_INTERVAL_SECONDS = 1f

/**
 * 边沿触发的阈值：任一轴变化超过这个量就立刻记一行。
 *
 * 0.05 ≈ 满行程的 5%。低于它的是死区边缘的抖动，记下来只会淹没真正的拖拽。
 */
internal const val INPUT_LOG_CHANGE_THRESHOLD = 0.05f

/**
 * 窗外侧导航球的"宇宙世界附加层"：见 `NavPortalDecorator.kt` 的 `navPortalDecorator`。
 */

/**
 * `RealPortholeUniverse` 的实现见 `StarPortholeUniverse.kt`。
 */

/**
 * [DEBUG_APPROACH_DEMO] 的状态机阶段。
 *
 * 顺序固定为"等开场 → 退到远点并停一会 → 走抵近 → 打完读数就停"：
 * 中间那 0.5 s 是为了让"远点的张角确实比到站小"在日志里看得出来，
 * 否则两组数字会挤在同一帧。
 */
internal const val APPROACH_DEMO_WAIT = 0

/** 远点保持阶段。 */
internal const val APPROACH_DEMO_HOLD_FAR = 1

/** 抵近进行中（按间隔打读数）。 */
internal const val APPROACH_DEMO_WATCH = 2

/** 演示结束。 */
internal const val APPROACH_DEMO_DONE = 3

/** 开场多少秒后开始演示：与星空演示错开，避免两批日志混在一起。 */
internal const val APPROACH_DEMO_DELAY_SECONDS = 6f

/** 远点保持多久（秒）：足以让日志里出现一次"距≈286 m、半角≈0.7°"。 */
internal const val APPROACH_DEMO_FAR_HOLD_SECONDS = 0.5f

/**
 * 读数间隔（秒）。
 *
 * 0.2 s：1.4 s 的动画能采到 7 个点，足以判断"距离单调下降、光球局部坐标在动"，
 * 又不会把日志刷成一片。
 */
internal const val APPROACH_DEMO_LOG_INTERVAL_SECONDS = 0.2f

internal const val TAG_EDITOR_HOST = "SpaceTraveler"

/**
 * 起飞退层交接：T2 窗面覆盖度达到这个值才允许收地形。
 *
 * 0.98 而不是 1.0：`CrossBandFade` 的斜坡是逐帧加步长，最后一帧可能停在 0.999x；
 * 0.98 与"肉眼无法分辨"同一档，又不会因为浮点表示永远等不到而拖到超时。
 * 见 `PortholeEditorHost.terrainExitHandoverSinceNanos`。
 */
internal const val TERRAIN_EXIT_COVERAGE = 0.98f

/**
 * 起飞退层交接的最长等待（秒）。
 *
 * 3 s 的依据：CPU 窗面首帧光栅实测 800–919 ms（`showSurfaceView` 注释），
 * 低于 1 m 足迹时还要退回 CPU 128×59 光栅；3 s 给到 3 倍余量。
 * 超过它就说明**窗面根本起不来**（贴图失败 / 无窗 / GPU 材质加载失败）——
 * 那时必须收掉地形，否则会一直停在"旧层背板 + 没有新层"的状态。
 */
internal const val TERRAIN_EXIT_HANDOVER_TIMEOUT_SECONDS = 3.0

/**
 * 大气两层交接（**不是**常量，逻辑在 [com.spacetraveler.surface.AtmosphereLayerFade]）。
 *
 * ## 历史：这里原来是一条硬上限
 *
 * 第一版是 `ATMOSPHERIC_LAYER_MAX_ALTITUDE_M = 100_000.0`：100 km 以上四层大气装饰
 * （天空穹顶 / 云穹顶 / 云团 / 空气透视）一刀切掉。理由成立（它们都是"以眼为球心的加法球"，
 * 100 km 以上再画就是给整个太空刷蓝），但**形式**是硬切：
 *
 * - 下降穿过 100 km 那一帧，窗内从"没有大气的硬边球"跳到"整片蓝"；
 * - 曲壳带入口（地球 985 km / 火星 524 km）到 100 km 这一整段，这颗天体**一点大气都没有** ——
 *   那段恰好是"天体靠近的过程"里最长的一段。
 *
 * 现在换成**连续交叉**：眼心穹顶在 60 → 120 km 淡到 0，同一窗口里体心临边光晕
 * （T3 的 A 层，[com.spacetraveler.surface.adapter.TerrainLimbHaloLayer]）从 0 淡到 1，
 * 两者之和恒为 1 —— 大气不消失，也不加倍，只是从"以眼为心"换成"以天体为心"。
 * 曲线与理由写在 `surface/AtmosphereLayerFade.kt`（那里可单测），本文件不再留阈值常量。
 *
 * 与 `RenderTiers.SURFACE_TIER_MAX_ALTITUDE_M`（40 km）**不是**同一个量：
 * 那条约束的是"贴在 1 m 外的窗面四边形像不像一颗星球"。
 * 两条脱钩见 `docs/design/t3-takeover-altitude-research.md` §8.2。
 */

/**
 * 地形接管等待「整份计划就绪」的**停滞上限**（秒）。
 *
 * 为什么要有它（BUG-0359 / BUG-0350）：首次接管要求 90% 计划块上屏（见
 * `TerrainTakeoverGate.REQUIRED_RESIDENT_RATIO`）。LOD 换级时整份计划会重新生成，
 * `在画` 可能在几秒内回不到门槛 —— 那时球面代理一直被挡在窗外，角径被壳深钳死，
 * 玩家看到"天体不再变大"。6 s 是"生成 + 上传 36 块"的 5 倍余量（实测 36 块约 1.2 s
 * 上传 + 若干后台生成），超过它只可能是计划在打转，必须放行并留下日志。
 */
internal const val TERRAIN_TAKEOVER_STALL_SECONDS = 6.0

/**
 * `SURFACE-LAYERS` 诊断日志的最小间隔（秒）。
 *
 * 1 s：它要能对上"代理 alpha / 地形在画块数 / 大气层开没开"三条曲线的先后关系，
 * 又不能在下降段把 logcat 环形缓冲刷掉（同一段里已有 `T3-DIAG` 每 5 帧一行）。
 */
internal const val SURFACE_LAYERS_LOG_INTERVAL_SECONDS = 1.0

/**
 * 地形途径的**探针点**：`(名字, 纬度°, 经度°)`。
 *
 * 取这三个是因为它们的真实高程差异极大且在真实地球上位置明确：
 * 撒哈拉（23N, 10E）沙丘约 +300 m、太平洋（0, −140）洋底约 −4 000 m、
 * 珠峰（28N, 87E）+8 800 m。程序化地形不可能凑巧复现这三者的关系，
 * 所以这行日志是"真实高程真的接进几何"的取证判据
 * （见 `docs/changes/2026-11-20-terrain-relief-pathway.md` §4）。
 */
internal val TERRAIN_PROBE_POINTS: List<Triple<String, Double, Double>> =
    listOf(
        Triple("撒哈拉", 23.0, 10.0),
        Triple("太平洋", 0.0, -140.0),
        Triple("珠峰", 28.0, 87.0),
    )

/**
 * `[地形颜色]` 探针的采样足迹（米）。
 *
 * 取 10 km，与高程图一个纹素的量级一致（Terrarium 2048 宽 ≈ 19.6 km/纹素，取 10 km 会落到
 * 第一级或第二级 mip）。更小会取到 0.18° 的细节 —— 那是"看一眼某个像素"，不是"这一带什么颜色"；
 * 更大则一片大洲一个色，撒哈拉与太平洋都可能被平均到相邻的色。
 */
internal const val ALBEDO_PROBE_FOOTPRINT_M: Double = 10_000.0

/**
 * 切片 F 组合根开关：T3 地形块的片元着色器材质路径（bundle 内全路径）。
 *
 * `null` = 顶点色路径（`UnlitMaterial`，降级用）；非 `null` = 片元路径
 * （`terrainChunk.glsl`：Lambert + 距离雾 + 色板 + 反照率细节 + 微法线，逐像素现算）。
 * 只在这里切（`gpu-dual-path.mdc`：组合根唯一的开关）。
 *
 * **默认值 = 片元路径**：硬约束 2（R-T3-2）要求地形块的材质是 `ShaderGraphMaterial`，
 * 顶点色 `UnlitMaterial` 只作为"bundle 加载失败 / setParameter 全失败"时的降级保留。
 * 2026-11-17 模拟器出图验证（见 KB 06 §4.0.4.3）。
 */
internal val TERRAIN_CHUNK_SHADER_PATH: String? =
    "TerrainChunkScene/Root/TerrainChunk/TerrainChunkMaterial"

/**
 * 当前生效的**近域分带几何**：见 `SurfaceBandGeometry.kt`。
 */

/**
 * 一帧判档用的头姿采样：见 `ActivityPoseSample.kt`。
 */





// ---------------------------------------------------------------- 沉浸星图摆位

/**
 * 沉浸星图的立方体中心相对**地板**的高度（米）。
 *
 * 1.45 m：2 m 立方体垂直占 0.45–2.45 m。玩家站进去时微波背景壳（默认 r=20 cm）
 * 正好在胸口高度 —— 抬头能看壳顶、低头能看壳底，不必蹲。
 */
internal const val IMMERSIVE_CUBE_CENTER_HEIGHT_M: Float = 1.45f

/**
 * 立方体中心相对玩家当前眼位的**正前方**距离（米）。
 *
 * 1.45 m：立方体近面落在眼前 0.45 m 处 —— 玩家站在面外，看得见整块立方体
 * （0.45–2.45 m），立方体外的 HUD 面板贴在近面外 5 cm，离眼 0.40 m，字读得清；
 * 往前迈一步（0.45 m）就走进星图区域。
 *
 * 为什么不是更近：1.15 m 时近面只在眼前 0.15 m，HUD 会顶到眼睛（见
 * `ImmersiveHud.MIN_TRIGGER_DISTANCE_M` 的注释），而壳又小到只有 8°。
 * 为什么不是更远：超过 1.8 m 就得走两步以上才进得去，验收和日常使用都变慢。
 */
internal const val IMMERSIVE_CUBE_FORWARD_M: Float = 1.45f

/** 眼位可信但地板还没读到时，用"眼高 1.6 m"反推地板（模拟器常见情况）。 */
internal const val IMMERSIVE_EYE_HEIGHT_FALLBACK_M: Float = 1.6f

/**
 * 立方体贴墙时背面与墙面的间隙（米）。
 *
 * 5 cm：与 HUD 面板离面间隙同一档，够避免墙面网格与立方体棱线 z-fighting；
 * 再大会让 2 m 立方体从墙里凸出过多，玩家一步就撞进去。
 */
internal const val IMMERSIVE_CUBE_WALL_GAP_M: Double = 0.05

/**
 * 商城「天体收藏卡」回传键的行星前缀（`planet:<index>`）。
 *
 * 用下标而不是名字：同一行星系里两颗行星重名是生成器的合法输出，名字不是稳定键。
 * 与 `StoreHost.cardBodiesOf` / `StoreHost.collectBody` 成对使用。
 */
internal const val PLANET_KEY_PREFIX: String = "planet:"

/**
 * 商城「天体收藏卡」回传键的卫星前缀（`moon:<name>`）。
 *
 * 卫星名在**本系内**唯一（见 `FlightSession.systemBodyList` 的命名口径），可以用名字当键。
 */
internal const val MOON_KEY_PREFIX: String = "moon:"
