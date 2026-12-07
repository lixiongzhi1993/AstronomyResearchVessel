package com.spacetraveler.frame

/**
 * 地表 Stage 一帧内**必须按声明顺序执行**的阶段（审查 R10，2026-12-05）。
 *
 * ## 与舱内那张表的关系
 *
 * 舱内表是 [FrameStage]（35 段，管 `PortholeEditorHost.advanceFlight`）。地表是另一棵 Stage 树
 * （`SurfaceWorldScene.frame` → `SurfaceWorldRig.update` → `terrainRig.update`），阶段完全不同，
 * 所以是独立的一张表；两表共用 [FrameStageEntry] 契约与 [FrameOrder] 检查器。
 *
 * ## 为什么地表也需要这张表
 *
 * `SurfaceWorldRig.update`（约 90 行）里 12 个阶段之间只有行间注释说明顺序，而这里的顺序错误
 * 同样**不会编译失败**，表现为：
 *
 * - 摇杆走排在地形之后 → 对齐那一帧先画旧世界再跳一下（一帧可见错位）；
 * - 形象排在摇杆之前 → 形象位置用上一帧输入，走起来拖影；
 * - 阴影排在形象之前 → 影子比人晚一帧，看着像"影子追不上人"；
 * - 遮罩不最后算 → 摘遮罩那一帧用的是上一帧的 `resident`，天地接口处闪一帧。
 *
 * ## 约定（与 [FrameStage] 相同）
 *
 * - 声明顺序就是唯一合法执行顺序，不另维护列表；
 * - [why] 写**违反之后的后果**；
 * - 锁在 `SurfaceFrameStageOrderTest`：读两处源码锚点文本，按行号验证顺序。
 */
enum class SurfaceFrameStage(
    override val tracingId: String,
    override val titleZh: String,
    override val why: String,
) : FrameStageEntry {

    DEBUG_CLAIM(
        tracingId = "debugClaim",
        titleZh = "调试通道身份",
        why = "必须早于 drainDebugCommands：宿主刚交接过来时，本帧先拿到身份，" +
            "同一帧投递的指令才不会因为“还不是活跃消费者”被回 503 而丢",
    ),
    DEBUG_DRAIN(
        tracingId = "debugDrain",
        titleZh = "调试指令出队",
        why = "必须是帧首第一类工作：指令改的是“这一帧的起始条件”（摆位 / 换档 / 关地形），" +
            "排在推进之后会让指令晚一帧生效",
    ),
    SCENE_LOG_TICK(
        tracingId = "sceneLogTick",
        titleZh = "场景探针周期打印",
        why = "排在指令之后、推进之前：它只读上一帧已落定的状态，若排在推进之后会读到半帧数据，" +
            "取证时同一帧的读数与画面不一致",
    ),
    EYE_ANCHOR(
        tracingId = "eyeAnchor",
        titleZh = "首帧钉锚",
        why = "必须是全部世界工作的前置：锚点定下来之前，Stage 水平坐标无法换算成天体方向，" +
            "飞船摆位与地形锚点都没有意义；晚一帧则首帧地形按未定锚点铺块",
    ),
    LOCOMOTION(
        tracingId = "locomotion",
        titleZh = "摇杆走",
        why = "必须早于地形与天空：对齐会挪锚点，本帧的地形与天空要按新锚点画；" +
            "反过来的话对齐那一帧先画旧世界，下一帧再跳过去（一帧可见错位）",
    ),
    AVATAR_POSE(
        tracingId = "avatarPose",
        titleZh = "形象摆位",
        why = "必须在摇杆之后：形象的位置 / 速度 / 朝向全部来自本帧摇杆输出，" +
            "排在前面会用上一帧输入，走起来像拖影",
    ),
    GROUND_GLOW(
        tracingId = "groundGlow",
        titleZh = "随身光池",
        why = "必须跟在形象之后：光池挂在形象脚下；先摆光池会让第一人称的手电亮在上一帧的位置",
    ),
    TERRAIN(
        tracingId = "terrain",
        titleZh = "地形流式",
        why = "必须在摇杆之后、阴影之前：按本帧视点决定铺哪些块；" +
            "阴影要落在本帧地形上，排在阴影之后会让影子钉在上一帧的地表",
    ),
    SKY(
        tracingId = "sky",
        titleZh = "天空合成",
        why = "必须在地形之后：地平线色要采样本帧地形底色（`groundAlbedoOf`），" +
            "先算天空会把上一帧的地表颜色涂到天边",
    ),
    SHADOWS(
        tracingId = "shadows",
        titleZh = "阴影",
        why = "必须在地形与形象之后：影子要覆盖本帧的地表与人物；" +
            "反了就会出现“影子追不上人”“影子穿进山体”",
    ),
    BEACON(
        tracingId = "beacon",
        titleZh = "信标光柱",
        why = "排在阴影之后：光柱钉在世界里并跟随世界平移，晚于阴影才不会每帧被重写的阴影盖掉",
    ),
    EXTERIOR_DOOR(
        tracingId = "exteriorDoor",
        titleZh = "舱外门分侧",
        why = "内部纪律是“先判观察侧、再写遮罩权重”（R11）；整段要早于遮罩推进，" +
            "否则摘遮罩那一帧门的权重还是上一帧的",
    ),
    SHIP_GEAR(
        tracingId = "shipGear",
        titleZh = "起落架动画",
        why = "决定本帧 `shipSettled`，而 `shipSettled` 参与遮罩判定 ⇒ 必须早于遮罩推进；" +
            "排在后面会让“落稳摘遮罩”晚一帧",
    ),
    CURTAIN(
        tracingId = "curtain",
        titleZh = "遮罩推进",
        why = "必须最后算：它用本帧的 `resident / wanted / shipSettled` 判定，" +
            "提前算会按上一帧结果摘或盖遮罩，天地过渡处闪一帧",
    ),
    FRAME_READOUT(
        tracingId = "frameReadout",
        titleZh = "帧读数日志",
        why = "只读本帧已落定的结果；排在遮罩之后才与 `advanceCurtain` 的输入一致，" +
            "否则日志里的 `curtain` 与下一帧画面不符",
    ),
    SKY_LAYER_PUMP(
        tracingId = "skyLayerPump",
        titleZh = "补挂共用天空层",
        why = "在整帧最后补一次挂载：星空 / 晕圈 / 深空层首次会失败（资源池紧张），" +
            "补挂成功只影响下一帧，所以放到帧尾，不与本帧读数抢顺序",
    ),
    ;

    companion object {
        /** 按 [tracingId] 查阶段；未知 id 返回 `null`（供源码文本比对使用）。 */
        fun ofTracingId(tracingId: String): SurfaceFrameStage? =
            entries.firstOrNull { it.tracingId == tracingId }
    }
}
