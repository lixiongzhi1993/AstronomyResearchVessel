package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import kotlin.math.PI

/**
 * 蜂鸟代理体「小蜂」的全部定值（**唯一来源**）。
 *
 * 设计口径见 [`docs/design/hummingbird-companion.md`]，本文件只是把散落在文档里的数字
 * 收成可引用的常量：改手感只改这里，不要在适配层写魔法数。
 *
 * 坐标系一律 **Stage**：原点在玩家脚下、Y 向上、−Z 为正前方，长度单位米。
 */
object CompanionSpec {

    /**
     * 资产路径（`asset://` 根 = `app/src/main/assets/`）。
     *
     * 2026-12-10 换成机械版 `hummingbird_robot_v1.glb`（18,336 面 / 80 骨 / 6 段，名字与
     * `CompanionClip` 逐字一致）。生物版 v1–v3 留在同目录作回退基准，**不要**在这里都写。
     */
    const val ASSET_PATH: String = "asset://companion/hummingbird_robot_v1.glb"

    /** 停歇横杆道具（已缩放到鸟的尺度：0.052 × 0.065 × 0.197 m，底面 `y=0`）。 */
    const val PERCH_ASSET_PATH: String = "asset://companion/props_perch_v1.glb"

    /** 天星花蜜道具（0.210 × 0.319 × 0.184 m，底面 `y=0`，花瓣 / 花蕊是独立节点）。 */
    const val FLOWER_ASSET_PATH: String = "asset://companion/props_flower_v1.glb"

    /**
     * 横杆顶面在道具局部坐标里的高度（米）。
     *
     * 资产烘焙时底面落在 `y=0`、杆顶在 `y≈0.065`（`tools/asset/extract_companion_props.py`
     * 的实测包围盒）。鸟的根节点在脚底，所以栖停位 = 杆顶 + 0。
     */
    const val PERCH_TOP_LOCAL_M: Float = 0.065f

    /**
     * 花心在花道具局部坐标里的高度（米）。
     *
     * 花瓣包围盒 `y = 0.164–0.319`，取花心约 `0.24`：吸食时鸟的喙要落在这一带
     * （花瓣内部），而不是花托上。
     */
    const val FLOWER_HEAD_LOCAL_M: Float = 0.24f

    /** 花放在眼前多远（米，水平）：1.0 m 在舱内够近、又不挡视线中心。 */
    const val FLOWER_SPAWN_FORWARD_M: Float = 1.0f

    /** 花盆底面中心离平面边缘至少留多少（米）：太靠边会被判成"没放平"。 */
    const val FLOWER_EDGE_MARGIN_M: Float = 0.05f

    /**
     * 栖杆的实物尺寸（米，`x/y/z` = 宽 / 高 / 长）。
     *
     * 0.052 × 0.065 × 0.197 来自 [PERCH_ASSET_PATH] 的实测包围盒（`tools/asset/extract_companion_props.py`
     * 烘焙时底面落在 `y = 0`）。长边沿道具局部 `+Z`，所以玩家把杆转 90° 后，
     * 抓握壳也必须跟着转 —— 见 `CompanionPropShapes.perchShell`。
     *
     * 2026-12-11 之前是 0.148 × 0.186 × 0.562（烘焙缩放 0.5），负责人反馈"横杆太大、
     * 没有对应缩小"：0.562 m 是鸟体长（0.132 m）的 4.3 倍。现在 0.197 m ≈ 1.5 倍体长，
     * 与原展示场景里"杆 / 鸟 = 1.125 / 2.078 单位"的比例同量级。
     */
    val PERCH_SIZE_M: Vec3 = Vec3(0.052f, 0.065f, 0.197f)

    /**
     * 天星花蜜的实物尺寸（米，`x/y/z` = 宽 / 高 / 深）。
     *
     * 0.210 × 0.319 × 0.184 同样是烘焙后的实测包围盒；花盆底面在 `y = 0`。
     */
    val FLOWER_SIZE_M: Vec3 = Vec3(0.210f, 0.319f, 0.184f)

    /**
     * 栖杆落位时离平面边缘至少留多少（米）。
     *
     * 栖杆半长只有 0.098 m，留白取 0.05 m（与花同口径）：足够挡住"杆端悬空 5 cm 外挂
     * 在桌沿"那种看起来会掉的摆法，又不会让小桌面永远放不下（0.10 m 的旧值等于半个杆长）。
     */
    const val PERCH_EDGE_MARGIN_M: Float = 0.05f

    /**
     * 放道具（花 / 栖杆）的面至少要低于眼睛多少米（0.30 m）。
     *
     * 依据：房间扫描只给 FLOOR / CEILING。0.30 m 足够挡住"放到天花板上"，
     * 也仍然允许桌面 / 吧台（一般低于眼睛 0.5–1.0 m）。**手感不对只调这一个常量**。
     */
    const val PLACE_MIN_DROP_BELOW_EYE_M: Float = 0.30f

    /** "花放平整了没有"的高度容差（米）：2 cm 内算贴面（桌面本身有厚度误差）。 */
    const val FLOWER_FLAT_TOLERANCE_M: Float = 0.02f

    /** 吸附时允许的最大水平漂移（米）：超过它说明底面中心本来就在面外。 */
    const val FLOWER_FLAT_MAX_DRIFT_M: Float = 0.05f

    /** 吸食时悬停在花心上方多少（米）：够高，喙向下探才够得着。 */
    const val FLOWER_FEED_HOVER_UP_M: Float = 0.07f

    /** 一次采蜜动画的时长（秒）；播完才结算饥饿与花蜜。 */
    const val FEED_SECONDS: Float = 3.0f

    /** 从发出「来吃饭」到落稳的最长等待（秒）：超时按"够不着"处理（不无限飞）。 */
    const val EAT_TIMEOUT_SECONDS: Float = 12f

    /**
     * 「去花超时」后的重试冷却（秒）：别每一帧都重新起一段飞过去。
     *
     * 只用于 `EAT_FLY` 超时（飞不到花），**不再**用于"花没放平" ——
     * 那条门控已在 2026-12-11 14:0x 的需求修正里取消（鸟总是可以吸花蜜）。
     */
    const val EAT_RETRY_COOLDOWN_SECONDS: Float = 20f

    /** 航点离房间边缘的留白（米）：太贴墙会穿模。 */
    const val ROAM_EDGE_MARGIN_M: Float = 0.35f

    /** 航点离玩家眼睛至少多远（米）：别在脸前打转。 */
    const val ROAM_MIN_EYE_DISTANCE_M: Float = 0.8f

    /** 两次自发巡视之间的间隔（秒，随机区间）。 */
    const val ROAM_INTERVAL_MIN_SECONDS: Float = 25f
    const val ROAM_INTERVAL_MAX_SECONDS: Float = 45f

    /** 巡视航点的悬停高度（米，相对地板）：0.35 m 在玩家胸口附近，不挡视线。 */
    const val WAYPOINT_HOVER_UP_M: Float = 0.35f

    /** 在一个航点停留多久（秒，随机区间；需求写的是 1–5 s 悬停 / 栖停）。 */
    const val WAYPOINT_HOLD_MIN_SECONDS: Float = 1f
    const val WAYPOINT_HOLD_MAX_SECONDS: Float = 5f

    /** 停在横杆上、多少秒后允许被自发巡视叫走（秒）。 */
    const val PERCH_REST_SECONDS: Float = 12f

    /** 起飞 / 降落片段播一次的长度（秒）：片段本身更短，按它切回循环。 */
    const val TAKEOFF_SECONDS: Float = 0.9f
    const val LANDING_SECONDS: Float = 0.9f

    /**
     * 「只叫了名字、没给指令」时**两声**疑惑鸣叫之间的间隔（秒）。
     *
     * 0.30 s 取自日常应答的节奏：太短会糊成一声（素材本身 ~0.2 s），
     * 太长会让玩家以为鸟叫到一半卡住了。两声的总时长必须短于
     * [CompanionBubbleText.SHOW_SECONDS]，否则气泡还没画就该收掉了（虽然这一段不出文本）。
     */
    const val CONFUSED_CHIRP_GAP_SECONDS: Float = 0.30f

    /** 「只叫了名字」时疑惑鸣叫的声数（需求 2026-12-14：叫 2 声表示疑惑）。 */
    const val CONFUSED_CHIRP_COUNT: Int = 2

    /**
     * 资产自带朝向与 Stage 的夹角（弧度）。
     *
     * 交付件的喙朝 **+Z**，而 Stage 的正前方是 **−Z** ⇒ 补 180°。
     * 这个补偿写在这里、写进容器四元数，**不烘进 GLB**（改了就得重跑减面与蒙皮）。
     */
    val MODEL_YAW_OFFSET_RADIANS: Float = PI.toFloat()

    // ---- 头部挂点（气泡 / 鸟鸣声源） ---------------------------------------

    /**
     * 鸟头在鸟根局部里的高度（米）。
     *
     * 交付件底面 `y=0`、整机高约 0.12 m（`docs/design/hummingbird-companion.md` §1 的
     * 包围盒），头在身体前上方 ⇒ 取 0.06 m。
     */
    const val HEAD_UP_M: Float = 0.06f

    /**
     * 鸟头在鸟根局部里的前向偏移（米）：沿喙的方向。
     *
     * 0.045 m ≈ 体长的一半；挂点落在头骨而不是脖子上（喙尖约 0.07 m）。
     */
    const val HEAD_FORWARD_M: Float = 0.045f

    // ---- 背部挂点（振翅嗡嗡声源） -------------------------------------------

    /**
     * 鸟背在鸟根局部里的高度（米）。
     *
     * 需求 2026-12-11 第 d 条"扇翅膀的嗡嗡声音效……放置在蜂鸟背部"。
     * 整机高约 0.12 m、背脊在身体中上部 ⇒ 0.045 m（比头部低 1.5 cm，听感上"从身体出来"）。
     */
    const val BACK_UP_M: Float = 0.045f

    /**
     * 鸟背在鸟根局部里的**后向**偏移（米）：挂在肩胛，不在嗉囊上。
     *
     * 0.02 m ≈ 从鸟身中心往后半个脖子；再往后会落到尾羽，听起来像"尾巴在响"。
     */
    const val BACK_FORWARD_M: Float = -0.02f

    // ---- 悬停点（相对眼睛，米） ---------------------------------------------

    /** 悬停点在眼前的距离：0.55 m —— 13 cm 的鸟在这里占约 13° 视野，不挡中央球（0.95 m）。 */
    const val HOVER_FORWARD_M: Float = 0.55f

    /** 悬停点相对眼高上移量：略高于视线，抬头说话时不至于挡住视线中心。 */
    const val HOVER_UP_M: Float = 0.02f

    /** 悬停点向右偏：避开视野中心，右手持握与中央球都不挡。 */
    const val HOVER_RIGHT_M: Float = 0.12f

    /** 悬停点跟头的滞后（秒，指数平滑的时间常数）。0.25 s 在转头时"跟随但不粘头"。 */
    const val HOVER_LAG_SECONDS: Float = 0.25f

    /** `FOLLOW` 模式的跟头滞后更长：玩家走动时鸟要靠后一点，不贴着脸。 */
    const val FOLLOW_LAG_SECONDS: Float = 0.40f

    /** 待机栖位（`OFF` 模式）：眼前偏下偏右，让玩家不召唤时也能看到它停在半空。 */
    const val PARK_FORWARD_M: Float = 0.62f
    const val PARK_UP_M: Float = -0.14f
    const val PARK_RIGHT_M: Float = 0.34f

    // ---- 运动学（临界阻尼弹簧，纯函数见 [CompanionFlight]） ----------------

    /**
     * 弹簧角频率（rad/s）。6 rad/s 在 0.55 m 距离下约 0.5 s 到位：
     * 再低像"被吸过去"，再高像"瞬移"，都不像一只鸟。
     */
    const val SPRING_OMEGA_RAD_PER_S: Float = 6f

    /** 阻尼比：1.0 = 临界阻尼，不过冲。过冲在 0.55 m 的近距离上等于撞玩家脸。 */
    const val SPRING_DAMPING_RATIO: Float = 1f

    /** 限速（m/s）：舱内 3–4 m 空间够快，又不至于看不清翅膀。 */
    const val MAX_SPEED_MPS: Float = 1.8f

    /** 限加速度（m/s²）：蜂鸟本来就能急停，8 这个量级不晕。 */
    const val MAX_ACCEL_MPS2: Float = 8f

    /** 到位判据的距离（米）与速度（m/s）：两个都满足才算停稳（停稳才切 `Idle`）。 */
    const val ARRIVE_DISTANCE_M: Float = 0.015f
    const val ARRIVE_SPEED_MPS: Float = 0.05f

    /**
     * 玩家头部禁飞球半径（米）。
     *
     * 目标点落进球里就沿球面推出去：鸟可以绕着你的头飞，但不会穿过你的脸
     * （真机上穿脸会同时出现遮挡与视差两种不适）。
     */
    const val HEAD_KEEPOUT_RADIUS_M: Float = 0.30f

    // ---- 朝向 ---------------------------------------------------------------

    /** 转向玩家 / 目标的角速度上限（度/秒）。180°/s 转头一口气约 0.5 s 到位。 */
    const val YAW_RATE_DEG_PER_S: Float = 180f

    // ---- 悬停微动（让"静止"不僵） ------------------------------------------

    /** 上下微动幅值（米）与频率（Hz）。 */
    const val BOB_UP_AMPLITUDE_M: Float = 0.015f
    const val BOB_UP_HZ: Float = 0.12f

    /** 左右微动幅值（米）与频率（Hz）。 */
    const val BOB_RIGHT_AMPLITUDE_M: Float = 0.004f
    const val BOB_RIGHT_HZ: Float = 3.7f

    /** 偏航微动幅值（弧度）与频率（Hz）。0.05 rad ≈ 2.9°。 */
    const val BOB_YAW_AMPLITUDE_RAD: Float = 0.05f
    const val BOB_YAW_HZ: Float = 0.21f

    // ---- 片段 ---------------------------------------------------------------

    /** 换片段的交叉淡入时长（秒）。太长会在振翅 10 Hz 的节奏上糊成两对翅膀。 */
    const val CROSSFADE_SECONDS: Float = 0.18f

    /** 判定"在原地悬停"的速度门槛（m/s）：低于它播悬停片段，高于它播前飞片段。 */
    const val HOVER_SPEED_THRESHOLD_MPS: Float = 0.15f

    // ---- 模式与唤醒 ---------------------------------------------------------

    /**
     * 唤醒 / 收起时的显隐淡入淡出时长（秒）。
     *
     * 0.45 s 的依据：比蜂鸟从 0.62 m 外振翅滑到眼前（约 0.5 s）略短，
     * 所以"淡入完成"与"到位"几乎同时发生 —— 不会出现"已经看得见但还在飘"的半截状态。
     */
    const val FADE_SECONDS: Float = 0.45f

    /**
     * `LEAD`（引导）模式在悬停点之外再往前带多少米。
     *
     * 引导是"它先飞过去、你跟着走"，所以比悬停点更靠前 0.45 m（约 1.0 m 处），
     * 又**不能**超过 1.2 m：再远就贴到舱壁与星图面板上，而且玩家会觉得它跑掉了。
     */
    const val LEAD_EXTRA_FORWARD_M: Float = 0.45f

    /**
     * 收起后多久真正销毁显隐（秒）。
     *
     * 与 [FADE_SECONDS] 之和是"说完再见 → 看不见"的总时长；
     * 收起期间它先淡出、再飞回待机位，**不会**在玩家脸前原地消失。
     */
    const val HIDE_DELAY_SECONDS: Float = 0.6f

    // ---- 玩家手势（落手 / 绕指） -------------------------------------------

    /**
     * 「过来」之后等玩家做手势的最长秒数（秒，需求暂定值 20 s）。
     *
     * 到点还没有有效手势就自己去巡视一圈再回杆 —— 否则玩家叫了一句又不动手，
     * 鸟会一直悬在脸前挡视野。
     */
    const val HAND_SEEK_TIMEOUT_SECONDS: Float = 20f

    /**
     * 停在手上 / 绕着手指飞的时长上限（秒，需求暂定值 20 s）。
     *
     * 从**进入**手势段开始算，不是从手势稳定开始算：需求写的是"停留超过 20 秒"，
     * 而鸟飞过去本身要 0.5–1 s，按稳定后计时会让实际停留明显变长。
     */
    const val HAND_HOLD_SECONDS: Float = 20f

    /**
     * 手势消失多久才算"玩家改变手势了"（秒）。
     *
     * 0.5 s > 分类器单帧抖动（真机手形边缘会掉一两帧），又远短于玩家真的收手的动作；
     * 少了它会因为一帧 NEUTRAL 就把鸟从手上赶走。
     */
    const val HAND_RELEASE_SECONDS: Float = 0.5f
}
