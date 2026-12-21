package com.spacetraveler.interaction

/**
 * 一件可抓握物体上的**一个抓握部位**。
 *
 * 同一个物体可以有两个部位、两种语义：飞行摇杆的**杆**是即时抓握（驱动姿态），
 * **底座**是自锁定抓握（搬整件）。所以标识必须是"部位"，不是"物体"。
 *
 * @param id 稳定标识（日志 / 调试指令 / 状态机都用它）。物体级部位沿用旧 id
 *   （`throttle` / `joystick` / `console`），免得既有调试通道与遮挡判定改口径
 * @param label 中文名（日志与人读）
 * @param ownerId 所属整件（自锁定抓握移动的是这个整件；即时抓握不移动它）
 * @param mode 抓握语义（用户 2026-12-07 定的两种）
 * @param grabArea 可抓握部位的人读说明（"杆" / "底座" / "外边框"）
 */
data class GrabPart(
    val id: String,
    val label: String,
    val ownerId: String,
    val mode: GrabMode,
    val grabArea: String,
)

/**
 * 全项目抓握清单（**唯一**数据源，用户 2026-12-07 补充需求）。
 *
 * 交互层只按 [id] 找部位，不自己判断"这是不是摇杆"：加一个部位 = 这里加一行 +
 * 在对应 rig 上登记抓握点，状态机与适配层不用改。
 *
 * | 物体 | 部位 | 语义 | 备注 |
 * | --- | --- | --- | --- |
 * | 飞行摇杆 | 杆 `joystick.lever` | 即时 | 四向偏转驱动飞行姿态，松手回中 |
 * | 飞行摇杆 | 底座 `joystick` | 自锁定 | 整件平移 + 旋转 |
 * | 速度推杆 | 推杆 `throttle.lever` | 即时 | 只能前后移动，松手停在当前杆位 |
 * | 速度推杆 | 底座 `throttle` | 自锁定 | 与摇杆底座同一套 |
 * | 中央仪表台 | 整体 `console` | 自锁定 | 单网格，没有可分解部件 |
 * | 望远镜 | 镜筒（含目镜）`telescope.tube` | 即时 | 握筒改指向 |
 * | 望远镜 | 支架显示屏 `telescope.screen` | 即时 | 握屏调屏幕姿态 |
 * | 望远镜 | 支架 `telescope.stand` | 自锁定 | 整架搬动 |
 * | 多边形舷窗 | 玻璃 `porthole.glass` | 即时 | 仅吸附状态，沿当前墙平移 |
 * | 多边形舷窗 | 外边框 `porthole` | 自锁定 | 取下来自由搬动 + 旋转，松手 20 cm / 20° 内自动吸附 |
 * | 平板电脑 | 本体 `tablet` | 即时 | 全部可抓，跟手移动 |
 * | 三维星图 | 下方白桌 `starmap` | 自锁定 | 抓桌不抓球 |
 * | 传送门 | 门框 `portal` | 自锁定 | 抓框不抓门面 |
 * | 传送出口 | 地面台子 `teleport.pad` | 自锁定 | 抓台面；松手落到地面水平放置（2026-12-11） |
 * | 锚点模型 | 机身 `nav.anchor` | 自锁定 | 抓握重标定飞船姿态；隐藏时不可操作 |
 * | 栖杆 | 横杆 `perch` | 自锁定 | 搬动鸟的休息位（需求 2026-12-11 §c-5） |
 * | 天星花蜜 | 花盆 `nectar` | 即时 | 搬动花；只改位置（姿态恒平放），松手吸附到水平面（需求 2026-12-11 §8、2026-12-11 14:0x 修正） |
 */
object GrabCatalog {

    /**
     * 自锁定抓握的确认时长（秒）。
     *
     * 3 s 来自用户 2026-12-07 原话"持续 3 秒"：短了会把"扶着底座"读成"要搬走"，
     * 长了玩家会怀疑没抓到。这个数是**唯一**来源，调试指令也只读它。
     */
    const val SELF_LOCK_SECONDS: Double = 3.0

    /** 即时抓握的确认时长（秒）：0 = 当帧抓住。 */
    const val INSTANT_SECONDS: Double = 0.0

    // ---- 座舱三件套 ------------------------------------------------------

    /** 飞行摇杆**杆**：即时抓握，四向偏转驱动姿态。 */
    val joystickLever =
        GrabPart("joystick.lever", "飞行摇杆摇杆", "joystick", GrabMode.INSTANT, "杆")

    /** 飞行摇杆**底座**：自锁定抓握，整件平移 / 旋转。 */
    val joystick =
        GrabPart("joystick", "飞行摇杆", "joystick", GrabMode.SELF_LOCKING, "底座")

    /** 速度推杆**推杆**：即时抓握，只前后移动。 */
    val throttleLever =
        GrabPart("throttle.lever", "速度推杆推杆", "throttle", GrabMode.INSTANT, "推杆")

    /** 速度推杆**底座**：自锁定抓握，与摇杆底座同一套。 */
    val throttle =
        GrabPart("throttle", "速度推杆", "throttle", GrabMode.SELF_LOCKING, "底座")

    /** 中央仪表台：自锁定抓握，整体只有一个部位。 */
    val console =
        GrabPart("console", "中央仪表台", "console", GrabMode.SELF_LOCKING, "整体")

    // ---- 望远镜 ----------------------------------------------------------

    /** 望远镜镜筒（含目镜）：即时抓握，握筒改指向。 */
    val telescopeTube =
        GrabPart("telescope.tube", "望远镜镜筒", "telescope", GrabMode.INSTANT, "镜筒（含目镜）")

    /** 望远镜支架显示屏：即时抓握，握屏调屏幕姿态。 */
    val telescopeScreen =
        GrabPart("telescope.screen", "望远镜支架显示屏", "telescope", GrabMode.INSTANT, "支架显示屏")

    /** 望远镜支架：自锁定抓握，整架搬动。 */
    val telescopeStand =
        GrabPart("telescope.stand", "望远镜支架", "telescope", GrabMode.SELF_LOCKING, "支架")

    // ---- 舱内其它装置 ----------------------------------------------------

    /**
     * 多边形舷窗**玻璃**：即时抓握，只能沿当前那面墙平移（用户 2026-12-07）。
     *
     * 与 [porthole]（外边框）分开的理由：玻璃是 Portal 窗面，能做的只有"在墙上挪一挪"；
     * 把窗从墙上取下来是另一件后果不可逆的事，必须走自锁定的 3 s 确认。
     */
    val portholeGlass =
        GrabPart("porthole.glass", "舷窗玻璃", "porthole", GrabMode.INSTANT, "玻璃（仅吸附状态）")

    /** 多边形舷窗：自锁定抓握，只抓外边框（窗面是 Portal，抓它等于抓一块屏幕）。 */
    val porthole =
        GrabPart("porthole", "舷窗", "porthole", GrabMode.SELF_LOCKING, "外边框")

    /** 平板电脑：本体任意位置都是即时抓握。 */
    val tablet =
        GrabPart("tablet", "平板电脑", "tablet", GrabMode.INSTANT, "本体")

    /**
     * 天体唱片机中心乐器：即时抓握（设计 §8.6）。
     *
     * 玩家 HUD-4 已经用它换下天文望远镜。望远镜的三个部位仍留在 [all] 里，
     * 调试安装路径还要抓镜筒 / 屏 / 支架；玩家标点名单见 [calibrationOptions]，那里不含望远镜。
     */
    val musicBox =
        GrabPart("musicbox", "天体唱片机", "musicbox", GrabMode.INSTANT, "中心乐器")

    /** 三维星图：抓下方白桌（球体没有"手位"）。 */
    val starMap =
        GrabPart("starmap", "三维星图", "starmap", GrabMode.SELF_LOCKING, "下方白桌")

    /** 传送门：抓门框。 */
    val portal =
        GrabPart("portal", "传送门", "portal", GrabMode.SELF_LOCKING, "门框")

    /**
     * 地面传送出口（2026-12-11）：自锁定抓握，抓台面。
     *
     * 与立式门框 [portal] 分开：两者不是同一件东西，共用一个部位 id 会让
     * `GrabHold` 把"先摸门框、再摸台子"当成同一部位继续 3 s 计时。
     */
    val teleportPad =
        GrabPart("teleport.pad", "传送出口", "teleport", GrabMode.SELF_LOCKING, "台面")

    /**
     * 锚点模型：自锁定抓握（用户 2026-12-08 补充）。
     *
     * 它是**飞船位姿的替身模型**（不是飞船本体）：抓住转 = 重新标定船体姿态，
     * 抓住平移 = 只改标定位置。隐藏时不可操作（`NavAnchorHandGrab` 内判）。
     */
    val navAnchor =
        GrabPart("nav.anchor", "锚点模型", "nav.anchor", GrabMode.SELF_LOCKING, "机身")

    // ---- 宠物蜂鸟的两件道具（需求 2026-12-11 第 5、8 条） --------------------

    /**
     * 栖杆：自锁定抓握，整根搬动（需求第 5 条原话"玩家可以自锁定抓握放置到合适的位置"）。
     *
     * 为什么不做即时抓握：栖杆是鸟的**唯一休息位**，搬动会立刻改变鸟之后每一段飞行的落点；
     * 站着扶一下杆就把它挪走，玩家会以为鸟"乱跑"。
     */
    val perch =
        GrabPart("perch", "栖杆", "perch", GrabMode.SELF_LOCKING, "横杆")

    /**
     * 天星花蜜：**即时**抓握，整盆搬动（需求 2026-12-11 §8"玩家可以抓握到平面 mesh 放好"）。
     *
     * 为什么是即时而不是自锁定（用户 2026-12-11 14:0x 修正）：花是**高频摆位**的东西 ——
     * 想让鸟来吃，玩家会反复挪几十厘米找位置；每挪一次都要握拳 3 s 会让人放弃摆位。
     * 花被挪错的代价也小：鸟飞到花上方就能吃，不存在"搬错整件装置"那种不可逆后果。
     * 与它同组的是平板本体、摇杆杆身这类"抓着就用"的部位。
     */
    val nectar =
        GrabPart("nectar", "天星花蜜", "nectar", GrabMode.INSTANT, "花盆")

    /** 全部部位（顺序固定：同一帧多个候选时按这个顺序取第一个）。 */
    val all: List<GrabPart> =
        listOf(
            joystickLever,
            joystick,
            throttleLever,
            throttle,
            console,
            telescopeTube,
            telescopeScreen,
            telescopeStand,
            portholeGlass,
            porthole,
            tablet,
            musicBox,
            starMap,
            portal,
            teleportPad,
            navAnchor,
            perch,
            nectar,
        )

    /**
     * 玩家标点名单：物体 × 抓握类型。
     *
     * 天文望远镜已从玩家界面拿掉，三个部位不进这份名单。
     * 腾出来的位置是天体唱片机的即时抓握（中心乐器）。
     * 调试侧的望远镜抓握仍走 [all]，不从这里删。
     */
    fun calibrationOptions(): List<GrabPart> =
        all.filter { !it.id.startsWith("telescope") }

    /**
     * 按部位 id 查；未知 id 返回 `null`（调用方按"没有目标"处理，不要抛）。
     *
     * @param id 部位 id（见 [all]）
     */
    fun find(id: String): GrabPart? = all.firstOrNull { it.id == id }

    /**
     * 该语义需要的确认时长（秒）。
     *
     * @param mode 抓握语义
     * @return 即时 `0`；自锁定 [SELF_LOCK_SECONDS]
     */
    fun holdSecondsOf(mode: GrabMode): Double =
        when (mode) {
            GrabMode.INSTANT -> INSTANT_SECONDS
            GrabMode.SELF_LOCKING -> SELF_LOCK_SECONDS
        }
}
