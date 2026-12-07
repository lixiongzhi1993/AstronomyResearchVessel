package com.spacetraveler.starmap.immersive

/**
 * 沉浸星图的**立方体外 HUD** 与**选中菜单**的纯模型（需求第 2、6、9、10、11 条）。
 *
 * ## 两块东西不要混
 *
 * | 名字 | 位置 | 谁画 |
 * | --- | --- | --- |
 * | **选中菜单** | 跟着天文结构展开边界圈，在结构旁边 | 3D 贴片（`ImmersiveRig`） |
 * | **立方体外 HUD** | 玩家靠近某个竖直面时，面外近边 5 cm、**水平朝向并朝眼睛那侧倾 30°** | 3D 贴片 + 自光栅化贴图 |
 *
 * 选中菜单是"当前选中结构能做什么"，HUD 是"整张星图的设置与航线"。两者都只是
 * **按钮清单 + 可用性**，真正的动作由组合根执行（`modular-decoupling.mdc`）。
 */
object ImmersiveHud {

    /**
     * 玩家离立方体表面多远以内，HUD 面出现（米）。
     *
     * 1.0 m：一步以内。再远会让面板频繁闪现；再近（0.5 m）玩家手臂已经伸进立方体。
     */
    const val MAX_TRIGGER_DISTANCE_M: Double = 1.0

    /**
     * 玩家贴到面上多近时**收起** HUD（米）。
     *
     * 0.45 m = 面板外缘（0.05 + 0.28·sin30° ≈ 0.19 m）再留 0.26 m：面板 2026-12-04 改成
     * "水平朝向 + 朝眼睛那侧倾 30°"后，它沿面法线只伸出约 19 cm（BUG-0261）。
     * 站在这个距离上玩家其实已经"进星图"了，面板应当让开；退后一步它再出现。
     */
    const val MIN_TRIGGER_DISTANCE_M: Double = 0.45

    /**
     * 玩家投影落在面边缘外多少余量内仍算"在面正前方"（米）。
     *
     * 0.10 m：站在面的转角外一点时面板不跳走，但又不会在背面也出现。
     */
    const val FACE_EDGE_MARGIN_M: Double = 0.10

    /**
     * HUD 面板**靠近立方体的那条边**离面的距离（米）：需求第 9 条"约 5cm"。
     *
     * 注意：面板是倾斜的（见 [TILT_DEGREES]），所以"离面 5 cm"指**最近的那条边**；
     * 面板中心被推得更远，由 `ImmersiveGeometry.hudPoseOnFace` 算出来
     * （5 cm + 半高 × sin30° ≈ 12 cm），否则倾斜后内侧半张会插进立方体里。
     */
    const val FACE_GAP_M: Double = 0.05

    /**
     * HUD 面板相对**面外法线**（水平朝向）的倾角（度），朝玩家眼睛那一侧倾。
     *
     * 30°：面板先水平朝向面外（竖直），再绕该面的右轴朝玩家一侧转 30°，于是面板正面
     * 与玩家视线大约成 30° 以内，不用歪头就能看清。
     *
     * ## 为什么倾角方向要跟着眼睛的上下侧走（BUG-0261）
     *
     * 固定"向上倾 30°"（讲台形）只在玩家眼睛**高于**面板时成立；面板固定在该面的水平
     * 中线上，模拟器实测眼位比中线低 0.19 m，结果面板平面几乎穿过眼睛（差 2.7 cm），
     * 画到屏幕上是一条 78 px 高的缝。方向跟着眼睛走之后，同一机位入射角从 86° 降到 28°。
     * 眼睛恰好在中线上时两种方向等价，切换处不跳变。
     */
    const val TILT_DEGREES: Double = 30.0

    /** HUD 面板宽度（米）：2026-12-04 用户要求缩小到 2/3（0.42 → 0.28）。 */
    const val PANEL_WIDTH_M: Double = 0.28

    /** HUD 面板高度（米）：2/3（0.28 → 0.1867），与 768×512 贴图同宽高比（1.5:1）。 */
    const val PANEL_HEIGHT_M: Double = 0.1866667

    /** 选中菜单里"展开"按钮的宽度（米），供贴片排版。 */
    const val MENU_BUTTON_WIDTH_M: Double = 0.11

    /** 选中菜单里按钮高度（米）。 */
    const val MENU_BUTTON_HEIGHT_M: Double = 0.028

    /** 选中菜单里按钮之间的间距（米）。 */
    const val MENU_BUTTON_GAP_M: Double = 0.006

    /** HUD 的两页标签（需求第 9 条）。 */
    val tabs: List<ImmersiveHudTab> = ImmersiveHudTab.entries

    /**
     * 「删除航点」此刻能不能点（需求第 9 条：默认置灰，选中航点后才可点；
     * 正在跃迁的航点不能删）。
     *
     * @param selectedStopId 航线页当前选中的航点 id；`null` = 没选中
     * @param route 当前航线
     */
    fun canDeleteSelectedStop(selectedStopId: String?, route: ImmersiveRoute): Boolean {
        val id = selectedStopId ?: return false
        val index = route.indexOf(id)
        if (index < 0) return false
        return route.canDelete(index)
    }

    /**
     * 选中航点的信息（屏幕左下角，需求第 9 条）。
     *
     * @param stop 被选中的航点
     * @return 两行：层级名 + 具体坐标；坐标为空时给"—"
     */
    fun waypointInfo(stop: ImmersiveRouteStop): ImmersiveWaypointInfo = ImmersiveWaypointInfo(
        tier = stop.tier,
        name = stop.name,
        coordinatesLabel = stop.coordinatesLabel.ifBlank { "—" },
    )
}

/** HUD 的三页标签（需求第 9、10 条：设定 / 航线 / 搜索）。 */
enum class ImmersiveHudTab(val displayName: String) {

    /** 「星图设置」：平移面板 / 缩放滑块 / 星图对齐 / 重置星图。 */
    SETTINGS("星图设置"),

    /** 「航线编辑」：弓形航线、删除航点、清除航线。 */
    ROUTE("航线编辑"),

    /** 「搜索」：模糊搜索天文结构，点「查看」自动定位并选中（需求第 10 条）。 */
    SEARCH("搜索"),
}

/** HUD 上的动作（设定页 / 航线页 / 搜索页共用）。 */
enum class ImmersiveHudAction(val displayName: String) {

    /** 把当前结构复位到最小展开状态，几何中心与立方体中心重合。 */
    ALIGN_CHART("星图对齐"),

    /** 复位到初始微波背景球在立方体中心对齐的状态。 */
    RESET_CHART("重置星图"),

    /** 立即停止跃迁并清空全部航点。 */
    CLEAR_ROUTE("清除航线"),

    /** 删除选中的航点（正在跃迁的航点不可删）。 */
    DELETE_WAYPOINT("删除航点"),

    /** 平移面板：沿当前 HUD 附着面的"上"方向平移星图。 */
    PAN_UP("上"),

    /** 平移面板：下。 */
    PAN_DOWN("下"),

    /** 平移面板：左。 */
    PAN_LEFT("左"),

    /** 平移面板：右。 */
    PAN_RIGHT("右"),

    /** 缩放滑块：按下 / 拖动时按落点连续缩放（松开后滑块回中，缩放不回退）。 */
    ZOOM_SLIDER("缩放"),

    /** 搜索键盘：删除最后一个字符。 */
    SEARCH_BACKSPACE("退格"),

    /** 搜索键盘：清空查询。 */
    SEARCH_CLEAR("清空"),

    /** 搜索：执行模糊搜索并切到结果列表。 */
    SEARCH_RUN("搜索"),

    /** 搜索：从结果列表回到键盘。 */
    SEARCH_BACK_TO_KEYS("重输"),
}

/**
 * 航点信息（HUD 左下角两行）。
 *
 * @param tier 航点层级
 * @param name 航点名称
 * @param coordinatesLabel 具体坐标
 */
data class ImmersiveWaypointInfo(
    val tier: ImmersiveTier,
    val name: String,
    val coordinatesLabel: String,
) {

    /** 第一行：层级名。 */
    val tierLine: String get() = tier.displayName

    /** 第二行：具体坐标。 */
    val coordinateLine: String get() = coordinatesLabel
}

/**
 * 选中菜单上的一个按钮。
 *
 * @param action 动作
 * @param label 玩家可见文案
 * @param enabled 是否可点（置灰 = false）
 */
data class ImmersiveActionButton(
    val action: ImmersiveAction,
    val label: String,
    val enabled: Boolean,
)

/** 天文结构展开边界菜单上的动作。 */
enum class ImmersiveAction(val displayName: String) {

    /** 展开当前选中的结构。 */
    EXPAND("展开"),

    /** 进入航点草稿（黄色小球），可拖动。 */
    CREATE_WAYPOINT("创建航点"),

    /** 确认当前航点草稿（小球变绿）。 */
    CONFIRM_WAYPOINT("确定航点"),

    /** 取消选中，收起展开边界圈。 */
    CANCEL_SELECTION("取消选中"),
}

/**
 * 选中菜单的**按钮清单**（需求第 2、6、10、11 条）。
 *
 * 规则：
 *
 * | 选中的结构 | 展开 | 创建 / 确定航点 | 取消选中 |
 * | --- | --- | --- | --- |
 * | 微波背景辐射 | 有 | **没有**（需求第 10 条明确排除） | 有 |
 * | 星系团 / 星系 / 行星系 | 有（无详细数据时置灰） | 有 | 有 |
 * | 天体（终点层） | **没有**（没有内部） | 有 | 有 |
 *
 * 已有航点草稿时，"创建航点"变成"确定航点"（同一位置、同一个动作槽）。
 */
object ImmersiveMenu {

    /**
     * 生成当前选中结构的按钮。
     *
     * @param tier 选中结构的层级；`null` = 没有选中（返回空清单）
     * @param canExpand 结构是否可展开（见 [ImmersiveStructure.canExpand]）
     * @param hasWaypointDraft 是否已有一个未确认的航点草稿
     */
    fun buttonsFor(
        tier: ImmersiveTier?,
        canExpand: Boolean,
        hasWaypointDraft: Boolean,
    ): List<ImmersiveActionButton> {
        if (tier == null) return emptyList()
        val buttons = ArrayList<ImmersiveActionButton>(3)
        if (tier.hasInterior) {
            buttons += ImmersiveActionButton(
                action = ImmersiveAction.EXPAND,
                label = ImmersiveAction.EXPAND.displayName,
                enabled = canExpand,
            )
        }
        // 微波背景是唯一没有"创建航点"的层级（需求第 10 条）
        if (tier != ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND) {
            val action = if (hasWaypointDraft) {
                ImmersiveAction.CONFIRM_WAYPOINT
            } else {
                ImmersiveAction.CREATE_WAYPOINT
            }
            buttons += ImmersiveActionButton(
                action = action,
                label = action.displayName,
                enabled = true,
            )
        }
        buttons += ImmersiveActionButton(
            action = ImmersiveAction.CANCEL_SELECTION,
            label = ImmersiveAction.CANCEL_SELECTION.displayName,
            enabled = true,
        )
        return buttons
    }
}
