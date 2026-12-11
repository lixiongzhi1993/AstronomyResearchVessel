package com.spacetraveler.frame

/**
 * 一帧内**必须按声明顺序执行**的阶段（审查 R5，2026-12-05）。
 *
 * ## 为什么需要这张表
 *
 * `PortholeEditorHost.advanceFlight` 里 35 个阶段是**平铺的调用**，它们之间的先后关系只写在
 * 行间的中文注释里（“必须排在…之前”）。顺序错了编译不会失败，单测也不会红 —— 只会画面错，
 * 而且往往表现为“晚一帧”这种极难归因的形态（到站晚一帧、换完档才震、抓握键被 HUD 抢走）。
 *
 * 这张表把那些注释变成**可断言的数据**：`FrameStageOrder` 提供顺序检查器，
 * `FrameStageOrderTest` 直接读 `PortholeEditorHost` 源码里的 `perfTrace(“ST/…”)` 切片顺序，
 * 与这里的声明逐项比对 —— 谁挪了位置，构建期就红。
 *
 * ## 约定
 *
 * - [tracingId] 必须与源码里 `perfTrace(“ST/<tracingId>”)` 的 `<tracingId>` 逐字相同；
 *   枚举的**声明顺序就是唯一合法执行顺序**（不另外维护一份列表，避免两处漂移）。
 * - 阶段是**条件执行**的（很多被 `if (deltaSeconds > 0f)` / `flight ?: return` 包着），
 *   所以检查器只要求“实际跑到的阶段在表里的排名单调不减”，不要求每帧都跑满。
 * - [why] 写**违反之后的后果**，不写“这一步做什么”。这条注释是后续重构唯一的判据来源。
 */
enum class FrameStage(
    override val tracingId: String,
    override val titleZh: String,
    override val why: String,
) : FrameStageEntry {
    PORTHOLE_BUILD(
        tracingId = "portholeBuild",
        titleZh = "分帧建窗",
        why = "必须排在活跃度判档之前：新建的窗本帧就能被判档，否则会先关一帧再开；" +
            "与天空层互斥（启动期错峰），两个重活同帧会逼近 WindowManager 的 5 s 输入分发超时",
    ),
    SKY_LAYERS(
        tracingId = "skyLayers",
        titleZh = "分帧补共用天空层",
        why = "排在建窗之后：先让窗出现（缺层的窗也有银河带）；与建窗互斥，且受本帧启动预算约束",
    ),
    WINDOW_CULL(
        tracingId = "windowCull",
        titleZh = "活跃度判档",
        why = "必须排在 followEye 之前：先把窗判成休眠，本帧就不写天球跟眼；" +
            "反过来的话被休眠的窗先跟一次眼，省下的 ECS 写又白花回去",
    ),
    WORLD_CONTENT_TIER(
        tracingId = "worldContentTier",
        titleZh = "世界级内容档",
        why = "必须在判档之后：它要的是同一帧刚判出来的注视区 / 外周窗数量",
    ),
    FOLLOW_EYE(
        tracingId = "followEye",
        titleZh = "天球跟眼",
        why = "必须排在所有飞行逻辑之前，且不能因为“还没进入飞行”就跳过：" +
            "球心一旦落后于眼睛，窗外就可能是球的外表面（几何错误，不只是观感）",
    ),
    CABIN_EGRESS(
        tracingId = "cabinEgress",
        titleZh = "地面圆形出舱盖",
        why = "先于飞行推进：回舱第一帧就要能看到地面圆盖；" +
            "弹窗判定必须与圆盖同帧，否则站上去会晚一帧才出提示",
    ),
    TELESCOPE(
        tracingId = "telescope",
        titleZh = "望远镜装配",
        why = "自身幂等，等房间面 / 共享宇宙 / GLB 三个后到条件；位置只要求早于像面阶段",
    ),
    TELESCOPE_GRAB(
        tracingId = "telescopeGrab",
        titleZh = "望远镜支架抓握",
        why = "必须排在 telescopeView 之前：先让支架看见本帧的手，再由像面阶段判" +
            "“正在确认 / 拖动”并让出握持键——反过来的话 3 s 蓄力期间管子会同时被拧，松手落点与手上动作不一致",
    ),
    FURNITURE_GRAB(
        tracingId = "furnitureGrab",
        titleZh = "家具整件抓握",
        why = "夹在 telescopeGrab 与 telescopeView 之间：星图白桌 / 传送门框是 3 s 自锁定的" +
            "整件搬动，只送手部数据、不写同帧的即时抓握；排在 starMap 之前，让拖动预览" +
            "在星图自己写锚点之前落定（反过来会被星图每帧的写回盖掉）",
    ),
    TELESCOPE_VIEW(
        tracingId = "telescopeView",
        titleZh = "望远镜像面",
        why = "紧跟装配：本帧刚建好就立刻出画面，否则会黑一帧",
    ),
    COCKPIT(
        tracingId = "cockpit",
        titleZh = "座舱操作三件套",
        why = "放在 `flight ?: return` 之前：还没进入飞行时也要把杆位 / 摇杆 / 托盘摆出来",
    ),
    MUSIC_BOX(
        tracingId = "musicBox",
        titleZh = "天体唱片机每帧推进",
        why = "必须紧跟在平板位姿喂入之后：全息球球心 = 屏幕中心 + 法线 × 40 cm，" +
            "晚一帧就会用上一帧的平板位姿；排在 skyBackdrop / 飞行推进之前，" +
            "让唱片机子树在本帧其它 ECS 写入之前落定",
    ),
    COMPANION(
        tracingId = "companion",
        titleZh = "宠物蜂鸟每帧推进",
        why = "紧跟 musicBox：两者都是「舱内常驻物件」的逐帧推进，都必须排在飞行会话之前" +
            "（停在舱里没进飞行时蜂鸟也要吃饭 / 巡视才能被看见）；彼此不共用实体，" +
            "放在唱片机之后只是保持「先平板 → 再舱内生物」的阅读顺序",
    ),
    SKY_BACKDROP(
        tracingId = "skyBackdrop",
        titleZh = "背景切换闪光壳",
        why = "不能因为“还没进入飞行”就跳过：画质切换可能发生在飞行会话建好之前，" +
            "跳过会让壳卡在盖满状态",
    ),
    PORTHOLE_FACE_SIDE(
        tracingId = "portholeFaceSide",
        titleZh = "舷窗背面判侧",
        why = "必须在飞行会话存在之前就开始跑（BUG-0024 的直接原因之一）：" +
            "没抵达 / 没进入飞行时玩家的头照样会绕过贴墙舷窗的背面",
    ),
    ADVANCE_SESSION(
        tracingId = "advanceSession",
        titleZh = "飞行状态推进",
        why = "必须在外部姿态所有权设定之后；本帧后续所有读 state 的阶段都依赖它已更新",
    ),
    TERRAIN_PREWARM(
        tracingId = "terrainPrewarm",
        titleZh = "地形槽位预热",
        why = "必须排在 advanceSession 之后：它按本帧刚更新的「档位 / 所在星系」决定建不建，" +
            "排在前面会在跳进跃迁档那一帧仍去建槽 —— 而那一刻表面世界正要被拆场，" +
            "建好的槽位到站就被扔掉（白付平台侧首次建件成本）；" +
            "与 preloadBodies 之间没有状态依赖（两者只读同一份 session），放在它前面是因为" +
            "槽位建件走时间闸门、越早开始越早建满：槽位满之前落地航段每帧都还要付建件预算",
    ),
    PRELOAD_BODIES(
        tracingId = "preloadBodies",
        titleZh = "抵达前预加载",
        why = "必须在 handleWarpExit 之前：同一帧要“先装天体、再处理抵达”，" +
            "反过来的话第一次抵达会因为门没开而被推迟一帧",
    ),
    HANDLE_WARP_EXIT(
        tracingId = "handleWarpExit",
        titleZh = "抵达行星系",
        why = "必须在遥测之前：本帧的“已抵达”小节要读到刚生成的系统",
    ),
    SOUND(
        tracingId = "sound",
        titleZh = "飞行音效状态机",
        why = "必须排在 handleWarpExit 之后：抵达那一帧档位与所在星系刚更新，" +
            "到站急停与中央天体背景音乐都要读新值，否则会晚一帧；" +
            "又必须排在 galaxyBoundary 之前，离别判定写层级后音效不该再读旧系",
    ),
    GALAXY_BOUNDARY(
        tracingId = "galaxyBoundary",
        titleZh = "星系边界判定",
        why = "排在离别之前：同一帧里“判到飞出盘外 → 清层级 → 触发离别”要按这个次序发生",
    ),
    GALAXY_DEPARTURE(
        tracingId = "galaxyDeparture",
        titleZh = "星系离别",
        why = "必须排在 handleWarpExit 之后：那一帧窗外已经切成虚空档，离别模型才有黑底可站",
    ),
    SYSTEM_CRUISE(
        tracingId = "systemCruise",
        titleZh = "系内超巡",
        why = "排在抵达处理与尺度定标之后、遥测之前：本帧的“本档上限”要读新值",
    ),
    WARP_SKY_HANDOFF(
        tracingId = "warpSkyHandoff",
        titleZh = "跃迁天空交接",
        why = "必须在抵达处理之后、pending 换底之前：窗口开的那一帧先标好 applied 剖面",
    ),
    STRUCTURE_DOCK(
        tracingId = "structureDock",
        titleZh = "停靠演出",
        why = "必须排在交接之后：交接在“窗口关了”时会 clearVisible()，" +
            "停靠保持要在同一帧重新摆好，否则模型每帧被隐藏一次（表现为闪）",
    ),
    SKY_FOLLOW(
        tracingId = "skyFollow",
        titleZh = "天球跟随",
        why = "排在交接之后：交接可能刚把剖面切成程序化档，跟随要在同一帧就能接手",
    ),
    WARP_SHEAR(
        tracingId = "warpShear",
        titleZh = "疾驰档光束",
        why = "排在跟随之后：疾驰档一进来就要把跟随停掉，晚一帧就会多排一张没用的烘焙",
    ),
    PROCEDURAL_SKY(
        tracingId = "proceduralSky",
        titleZh = "程序化天预烘",
        why = "每帧都试：目标一旦锁定就知道要去哪个星系，不必等到抵达才开始烘",
    ),
    APPROACH_DEMO(
        tracingId = "approachDemo",
        titleZh = "抵近演示",
        why = "仅调试开关；位置在程序化天之后，不与产品路径共享状态",
    ),
    UPDATE_SHAKE(
        tracingId = "updateShake",
        titleZh = "座舱抖动",
        why = "顺序不能反：先判本帧事件再推进波形，否则抖动会晚一帧，看起来像“换完档才震”",
    ),
    SKY_ORIENTATION(
        tracingId = "skyOrientation",
        titleZh = "天球朝向写 ECS",
        why = "必须用本帧的抖动偏移，所以排在 updateShake 之后",
    ),
    STAR_ANIMATION(
        tracingId = "starAnimation",
        titleZh = "恒星自转与日珥",
        why = "必须是独立入口：skyRig.apply 在姿态没变时会提前返回，" +
            "挂在它下面会导致“站着不动时恒星是一张静止的图”",
    ),
    STAR_DUST_BAKE(
        tracingId = "starDustBake",
        titleZh = "星尘烘焙",
        why = "每帧最多重烘一扇窗；启动期这一帧已超预算就整段让路，脏窗队列留到下一帧",
    ),
    STAR_DUST_FIELD(
        tracingId = "starDustField",
        titleZh = "星尘场计算",
        why = "必须在换网格之前：takeBake 先出网格数据，swap 才有东西可换",
    ),
    STAR_DUST_SWAP(
        tracingId = "starDustSwap",
        titleZh = "星尘换网格",
        why = "必须早于取残余：takeBake / streaksOf 会把该窗残余计时清零，" +
            "先取残余会在烘完那一帧多叠一次（整层跳 0.9 m / 5.7°，看起来一顿一顿）",
    ),
    RENDER_TIERS(
        tracingId = "renderTiers",
        titleZh = "渲染分级",
        why = "必须排在抵达 / 系内超巡之后：它要读本帧刚更新完的天体表；" +
            "输出只影响下一帧的建件选择，所以排在遥测之前即可",
    ),
    STAR_MAP(
        tracingId = "starMap",
        titleZh = "全息星图",
        why = "必须排在抵达 / 超巡之后：抵达那一帧 location 才刚更新，排前面标记会晚一帧落到新星系",
    ),
    UPDATE_NAV_SPHERE(
        tracingId = "updateNavSphere",
        titleZh = "导航球",
        why = "排在 HUD 之前：它先处理标定物抓握，抓握期间 HUD 必须让出握持键（同一颗键不能同时拖两颗球）",
    ),
    UPDATE_HUD(
        tracingId = "updateHud",
        titleZh = "HUD 读数",
        why = "排在抓握之后（读数不能抢握持键）、存档之前（不占人眼可见的更新路径）",
    ),
    GRAB_ARBITRATION(
        tracingId = "grabArbitration",
        titleZh = "抓握仲裁影子观测",
        why = "必须排在 updateHud / 导航球 / 家具抓握全部推进之后：这层读的是" +
            "“本帧谁在蓄力 / 手里拿着什么”，早一帧就会把一次正常抓握记成两次换手；" +
            "又必须排在 flightSave 之前，它是只读统计，不许拖慢写盘时序",
    ),
    GRAB_VOLUME(
        tracingId = "grabVolume",
        titleZh = "抓握判定区体积层",
        why = "必须排在抓握仲裁之后：它读的是各模块本帧判定时缓存的同一份壳，" +
            "早一帧会拿上一帧的几何画；且只在 `grab volume on` 时才有实际开销，" +
            "排在存档之前不会改变任何产品状态的时序",
    ),
    FLIGHT_SAVE(
        tracingId = "flightSave",
        titleZh = "飞行存档",
        why = "必须排在抵达处理之后（那一帧层级才是新层级），且排在 HUD 之后",
    ),
    PORTHOLE_SAVE(
        tracingId = "portholeSave",
        titleZh = "舷窗布置落盘",
        why = "排在飞行存档之后：两者都是低优先级 IO，但布置变更更稀疏，先保证飞行存档的时序",
    ),
    ;

    companion object {
        /** 按 [tracingId] 查阶段；未知 id 返回 `null`（供源码文本比对使用）。 */
        fun ofTracingId(tracingId: String): FrameStage? = entries.firstOrNull { it.tracingId == tracingId }
    }
}
