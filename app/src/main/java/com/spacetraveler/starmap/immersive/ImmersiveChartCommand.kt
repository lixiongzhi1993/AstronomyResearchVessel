package com.spacetraveler.starmap.immersive

import java.util.Locale

/**
 * `chart` 调试指令的**纯解析**（不碰平台、不碰场景）。
 *
 * 为什么只有这一条指令而不是十几条：模拟器没有手柄位姿（KB §3），沉浸星图的
 * 选中 / 展开 / 拖拽 / 挤压只能靠调试通道驱动。做成 `chart <子命令> [参数]`
 * 之后，加一个动作只需要在这里加一条分支，不必在 `DebugCommand` 里再扩一个数据类。
 *
 * 解析结果由宿主 `ImmersiveStarMapHost` 执行；本类只回答"玩家想做什么"。
 */
sealed interface ImmersiveChartCommand {

    /** `chart status`：状态 / 光点清单 / 实体建件读数。 */
    data object Status : ImmersiveChartCommand
    data object Locate : ImmersiveChartCommand

    /** `chart list`：当前层可点选的光点（序号 + id + 名字）。 */
    data object ListDots : ImmersiveChartCommand

    /** `chart select <序号>`：按序号选中当前层的光点。 */
    data class SelectIndex(val index: Int) : ImmersiveChartCommand

    /** `chart select id <id>`：按 id 选中。 */
    data class SelectId(val id: String) : ImmersiveChartCommand

    /** `chart expand`：展开选中的结构。 */
    data object Expand : ImmersiveChartCommand

    /** `chart collapse`：收回当前展开的结构（大 → 小）。 */
    data object Collapse : ImmersiveChartCommand

    /** `chart cancel`：取消选中。 */
    data object Cancel : ImmersiveChartCommand

    /** `chart align`：当前星图对齐到立方体中心的最小展开态。 */
    data object Align : ImmersiveChartCommand

    /** `chart reset`：复位到初始微波背景壳。 */
    data object Reset : ImmersiveChartCommand

    /** `chart pan <x> <y> <z>`：拖动整张星图（米，立方体本地坐标）。 */
    data class Pan(val xM: Float, val yM: Float, val zM: Float) : ImmersiveChartCommand

    /**
     * `chart grabsel <x> <y> <z>`：抓握**选中光圈**拖动（需求第 7 条）。
     *
     * 与拖空处不同：整张星图跟手平移，但光圈被夹在立方体边界内，越界走不动。
     */
    data class GrabSelection(val xM: Float, val yM: Float, val zM: Float) : ImmersiveChartCommand

    /** `chart scale <倍数>`：双手拉伸 / 挤压的等效输入（> 1 放大）。 */
    data class Scale(val factor: Float) : ImmersiveChartCommand

    /** `chart squeeze <米>`：挤压进程长度；到阈值内松手会收缩。 */
    data class Squeeze(val meters: Float) : ImmersiveChartCommand

    /** `chart release`：松开握持（触发挤压 / 回弹判定）。 */
    data object Release : ImmersiveChartCommand

    /** `chart hud <settings|route|search>`：切立方体外 HUD 的页。 */
    data class HudTab(val tab: ImmersiveHudTab) : ImmersiveChartCommand

    /** `chart hud on|off`：强制显隐 HUD（验收时把面板拉出来 / 收回去）。 */
    data class HudToggle(val visible: Boolean) : ImmersiveChartCommand

    /**
     * `chart hud panel on|off`：**只切面板本体**，光标 / 悬停高光 / 命中求交都不动。
     *
     * 与 [HudToggle] 的分工（BUG-0262 §5.1）：`on/off` 把整条 HUD 状态置空或恢复；
     * 判「面板背景透不透」需要 A/B 两侧只差面板本身，所以这条只拨面板实体的可见性。
     * 面板隐藏时 `chart click` 仍能命中（`scene.hud` 不为空）。
     */
    data class HudPanel(val visible: Boolean) : ImmersiveChartCommand

    /**
     * `chart hud blink on|off`：HUD 面板**逐帧翻转**可见性（BUG-0262 的取证口）。
     *
     * 为什么需要：模拟器截图管道在**批次之间**会换机位（KB C93），跨批次 A/B 会混进
     * 整幅差异（实测 80% 以上）。闪烁后同一次连拍里就有相邻的"有面板 / 无面板"两帧，
     * 机位完全相同，差异只剩面板本身。
     */
    data class HudBlink(val enabled: Boolean) : ImmersiveChartCommand

    /**
     * `chart hud dump`：把当前 HUD 贴图落盘成 PNG（`adb pull` 出来看）。
     *
     * 为什么需要：空间层截图抓不到"贴图本身的透明度"——画面上那块面板是
     * 贴图 × 材质 × 场景合成三者的结果，只有把位图单独拿出来，才能回答
     * "空白处到底是不是 alpha=0"。
     */
    data object HudDump : ImmersiveChartCommand

    /**
     * `chart ray <方位> <仰角>`：注入一条指向射线（度）。
     *
     * 模拟器没有手柄位姿（KB C13），HUD 的"指向点 + 点击"只能用注入射线验。
     * 起点取玩家眼位，口径与 `hud ray` 一致：方位 0° = 正前方，仰角正 = 向上。
     *
     * @param azimuthDegrees 方位角（度）
     * @param elevationDegrees 仰角（度）
     */
    data class Ray(val azimuthDegrees: Double, val elevationDegrees: Double) : ImmersiveChartCommand

    /** `chart ray off`：关掉注入射线，恢复真实手柄（模拟器上等于没有指向）。 */
    data object RayOff : ImmersiveChartCommand

    /** `chart click`：点击当前指向点命中的标签页 / 按钮（没有命中时只回一行说明）。 */
    data object Click : ImmersiveChartCommand

    /** `chart wp`：为选中结构创建航点草稿。 */
    data object Waypoint : ImmersiveChartCommand

    /** `chart wp confirm`：确认航点草稿（变绿并进航线）。 */
    data object ConfirmWaypoint : ImmersiveChartCommand

    /** `chart route clear`：清空航线。 */
    data object ClearRoute : ImmersiveChartCommand

    /** `chart route delete`：删除选中的航点。 */
    data object DeleteWaypoint : ImmersiveChartCommand
    data object LocalSystem : ImmersiveChartCommand
    data class RouteSelect(val index: Int) : ImmersiveChartCommand

    /**
     * `chart params ...`：改三个几何参数（需求第 8 条）。
     *
     * 模拟器上平板设置页很难用射线点到，这条指令让"改参数 → 看画面"变成一次请求；
     * 它写的是与设置页**同一条写路径**（`ImmersiveChartSettings`），不另存一份真值。
     *
     * @param cubeEdgeM 立方体边长（米）；`null` = 本次不改
     * @param boundaryRadiusM 展开边界半径（米）；`null` = 本次不改
     * @param squeezeDistanceM 挤压进程长度（米）；`null` = 本次不改
     * @param reset 是否先恢复需求默认值（1.5 m / 21 cm / 10 cm）
     */
    data class Params(
        val cubeEdgeM: Double? = null,
        val boundaryRadiusM: Double? = null,
        val squeezeDistanceM: Double? = null,
        val reset: Boolean = false,
    ) : ImmersiveChartCommand

    /**
     * `chart place <dx> <dy> <dz>`：把星图中心搬到"眼位 + 偏移"（Stage 米）。
     *
     * 模拟器没有相机位姿 API（KB C13），可房间里的家具、床、桌会挡住星图；
     * 换观察位置只能移动内容。这是验收取景的入口，不参与产品逻辑。
     *
     * @param dxM 相对眼位的 X 偏移（米，+X 是玩家右手边）
     * @param dyM 相对眼位的 Y 偏移（米，+Y 向上）
     * @param dzM 相对眼位的 Z 偏移（米，−Z 是玩家正前方）
     */
    data class Place(val dxM: Float, val dyM: Float, val dzM: Float) : ImmersiveChartCommand

    /**
     * `chart probe`：打一行**实体层**诊断（HUD / 光标 / 悬停高光的变换与可见性）。
     *
     * 为什么需要：`chart status` 只能说明"领域层算出了落点"，看不出"那一帧有没有画出来"。
     * 截图在模拟器上受 C20 / C43 影响不可靠时，这条指令能回答"实体在不在、摆在哪、是否可见"。
     */
    data object Probe : ImmersiveChartCommand

    /** `chart find <文本>`：模糊搜索天文结构（与 HUD 搜索页同一条查询路径）。 */
    data class Find(val query: String) : ImmersiveChartCommand

    /** `chart open <行号>`：打开当前搜索结果第 N 行（等价于捏合结果行）。 */
    data class Open(val index: Int) : ImmersiveChartCommand

    /**
     * `chart slider <0..1>`：把缩放滑块按到某个归一化高度（1 = 顶 / 放到最大）。
     *
     * 与 HUD 上点滑块**同一条**写路径；松手用 `chart slider release`（滑块回中、缩放保留）。
     */
    data class Slider(val position: Float) : ImmersiveChartCommand

    /** `chart slider release`：滑块松手归中（不撤回缩放）。 */
    data object SliderRelease : ImmersiveChartCommand

    /** 解析失败 / 未知子命令。 */
    data class Rejected(val reason: String) : ImmersiveChartCommand

    companion object {

        /** 帮助行（`chart` 不带参数时返回）。 */
        const val USAGE: String =
            "chart status|locate|list|select <序号|id <id>>|expand|collapse|cancel|align|reset|" +
                "pan <x> <y> <z>|grabsel <x> <y> <z>|scale <倍数>|squeeze <米>|release|hud <settings|route|search|on|off|panel on|off|dump>|" +
                "ray <方位> <仰角>|ray off|click|" +
                "wp [confirm]|route <local|select <站号>|clear|delete>|params [reset|cube <m>|boundary <m>|squeeze <m>]|" +
                "place <dx> <dy> <dz>|probe|find <文本>|open <行号>|slider <0..1|release>"

        /**
         * 解析一条 `chart` 指令。
         *
         * @param raw `chart` 之后的原始文本（不含 `chart` 本身）
         */
        fun parse(raw: String): ImmersiveChartCommand {
            val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return Rejected(USAGE)
            return when (tokens[0].lowercase(Locale.US)) {
                "status", "状态" -> Status
                "locate", "定位" -> Locate
                "list", "ls", "列表" -> ListDots
                "select", "选" -> parseSelect(tokens.drop(1))
                "expand", "展开" -> Expand
                "collapse", "收回", "缩小" -> Collapse
                "cancel", "取消" -> Cancel
                "align", "对齐" -> Align
                "reset", "重置" -> Reset
                "pan", "drag", "拖" -> parsePan(tokens.drop(1))
                "grabsel", "拖光圈", "抓光圈" -> parseGrabSelection(tokens.drop(1))
                "scale", "缩放" -> parseScale(tokens.drop(1))
                "squeeze", "挤压" -> parseSqueeze(tokens.drop(1))
                "release", "松手" -> Release
                "hud", "屏" -> parseHud(tokens.drop(1))
                "ray", "指" -> parseRay(tokens.drop(1))
                "click", "点" -> Click
                "wp", "waypoint", "航点" -> parseWaypoint(tokens.drop(1))
                "route", "航线" -> parseRoute(tokens.drop(1))
                "params", "参数" -> parseParams(tokens.drop(1))
                "place", "摆位", "move" -> parsePlace(tokens.drop(1))
                "probe", "探针" -> Probe
                "find", "search", "搜索", "查" -> {
                    val query = tokens.drop(1).joinToString(" ").trim()
                    if (query.isEmpty()) Rejected("chart find 需要一个查询串") else Find(query)
                }
                "open", "打开" -> {
                    val index = tokens.getOrNull(1)?.toIntOrNull()
                        ?: return Rejected("chart open 需要一个行号（从 0 起）")
                    Open(index)
                }
                "slider", "滑块" -> parseSlider(tokens.drop(1))
                else -> Rejected("未知子命令「${tokens[0]}」；用法：$USAGE")
            }
        }

        private fun parseSelect(args: List<String>): ImmersiveChartCommand {
            if (args.isEmpty()) return Rejected("chart select 需要序号或 id")
            if (args[0].equals("id", ignoreCase = true)) {
                val id = args.getOrNull(1) ?: return Rejected("chart select id 需要一个 id")
                return SelectId(id)
            }
            val index = args[0].toIntOrNull()
                ?: return Rejected("「${args[0]}」不是序号；用法：chart select <序号> | chart select id <id>")
            return SelectIndex(index)
        }

        private fun parsePan(args: List<String>): ImmersiveChartCommand {
            val parsed = parseDelta(args, "chart pan") ?: return Rejected(
                "chart pan 需要三个数（米）：x y z",
            )
            val (x, y, z) = parsed
            return Pan(x, y, z)
        }

        private fun parseGrabSelection(args: List<String>): ImmersiveChartCommand {
            val parsed = parseDelta(args, "chart grabsel") ?: return Rejected(
                "chart grabsel 需要三个数（米）：x y z",
            )
            val (x, y, z) = parsed
            return GrabSelection(x, y, z)
        }

        /** 三个有限数（米）；格式不对返回 `null`（由调用方给各自的用法提示）。 */
        private fun parseDelta(args: List<String>, usage: String): Triple<Float, Float, Float>? {
            if (args.size < 3) return null
            val x = args[0].toFloatOrNull() ?: return null
            val y = args[1].toFloatOrNull() ?: return null
            val z = args[2].toFloatOrNull() ?: return null
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
            return Triple(x, y, z)
        }

        private fun parseScale(args: List<String>): ImmersiveChartCommand {
            val value = args.firstOrNull()?.toFloatOrNull()
                ?: return Rejected("chart scale 需要一个倍数（> 1 放大，< 1 缩小）")
            if (!value.isFinite() || value <= 0f) return Rejected("倍数必须 > 0")
            return Scale(value)
        }

        private fun parseSqueeze(args: List<String>): ImmersiveChartCommand {
            val value = args.firstOrNull()?.toFloatOrNull()
                ?: return Rejected("chart squeeze 需要一个长度（米）")
            if (!value.isFinite() || value < 0f) return Rejected("挤压进程长度必须 ≥ 0")
            return Squeeze(value)
        }

        private fun parseHud(args: List<String>): ImmersiveChartCommand {
            val token = args.firstOrNull()?.lowercase(Locale.US)
                ?: return Rejected("chart hud 需要 settings / route / on / off / panel on|off / blink on|off / dump")
            if (token == "panel" || token == "面板") {
                return when (args.getOrNull(1)?.lowercase(Locale.US)) {
                    "on", "开" -> HudPanel(true)
                    "off", "关" -> HudPanel(false)
                    else -> Rejected("chart hud panel 需要 on 或 off（只切面板，不动光标）")
                }
            }
            if (token == "blink" || token == "闪烁") {
                return when (args.getOrNull(1)?.lowercase(Locale.US)) {
                    "on", "开" -> HudBlink(true)
                    "off", "关" -> HudBlink(false)
                    else -> Rejected("chart hud blink 需要 on 或 off（逐帧翻转面板，取证用）")
                }
            }
            return when (token) {
                "settings", "设置", "1" -> HudTab(ImmersiveHudTab.SETTINGS)
                "route", "航线", "2" -> HudTab(ImmersiveHudTab.ROUTE)
                "search", "搜索", "3" -> HudTab(ImmersiveHudTab.SEARCH)
                "on", "开" -> HudToggle(true)
                "off", "关" -> HudToggle(false)
                "dump", "落盘", "导出" -> HudDump
                else -> Rejected(
                    "未知 HUD 参数「$token」；用法：chart hud <settings|route|search|on|off|panel on|off|blink on|off|dump>",
                )
            }
        }

        private fun parseRay(args: List<String>): ImmersiveChartCommand {
            val first = args.firstOrNull()?.lowercase(Locale.US)
                ?: return Rejected("chart ray 需要两个角度（方位 仰角，度），或 off")
            if (first == "off" || first == "关") return RayOff
            if (args.size < 2) return Rejected("chart ray 需要两个角度：方位 <度> 仰角 <度>")
            val azimuth = args[0].toDoubleOrNull()
                ?: return Rejected("「${args[0]}」不是数字（方位角，度）")
            val elevation = args[1].toDoubleOrNull()
                ?: return Rejected("「${args[1]}」不是数字（仰角，度）")
            if (!azimuth.isFinite() || !elevation.isFinite()) {
                return Rejected("角度必须是有限数")
            }
            return Ray(azimuthDegrees = azimuth, elevationDegrees = elevation)
        }

        private fun parseWaypoint(args: List<String>): ImmersiveChartCommand {
            val token = args.firstOrNull()?.lowercase(Locale.US) ?: return Waypoint
            return when (token) {
                "confirm", "确定", "ok" -> ConfirmWaypoint
                else -> Rejected("未知航点参数「$token」；用法：chart wp [confirm]")
            }
        }

        private fun parseRoute(args: List<String>): ImmersiveChartCommand {
            val token = args.firstOrNull()?.lowercase(Locale.US)
                ?: return Rejected("chart route 需要 local / select <站号> / clear / delete")
            return when (token) {
                "clear", "清空" -> ClearRoute
                "local" -> LocalSystem
                "select" -> args.getOrNull(1)?.toIntOrNull()?.let { RouteSelect(it - 1) } ?: Rejected("请输入站号")
                "delete", "删除" -> DeleteWaypoint
                else -> Rejected("未知航线参数「$token」；用法：chart route <local|select <站号>|clear|delete>")
            }
        }

        /**
         * `chart params [reset] [cube <m>] [boundary <m>] [squeeze <m>]`。
         *
         * 三个键可以同时出现，顺序无关；没出现的保持当前值。越界由
         * `ImmersiveChartParams.sanitized` 收进来，这里只做"是不是数字"的检查。
         */
        private fun parseParams(args: List<String>): ImmersiveChartCommand {
            if (args.isEmpty()) return Params()
            var cube: Double? = null
            var boundary: Double? = null
            var squeeze: Double? = null
            var reset = false
            var index = 0
            while (index < args.size) {
                val key = args[index].lowercase(Locale.US)
                when (key) {
                    "reset", "默认" -> {
                        reset = true
                        index += 1
                    }
                    "cube", "边长" -> {
                        val raw = args.getOrNull(index + 1)
                            ?: return Rejected("chart params cube 需要一个长度（米）")
                        cube = raw.toDoubleOrNull()
                            ?: return Rejected("「$raw」不是数字")
                        index += 2
                    }
                    "boundary", "边界" -> {
                        val raw = args.getOrNull(index + 1)
                            ?: return Rejected("chart params boundary 需要一个半径（米）")
                        boundary = raw.toDoubleOrNull()
                            ?: return Rejected("「$raw」不是数字")
                        index += 2
                    }
                    "squeeze", "挤压" -> {
                        val raw = args.getOrNull(index + 1)
                            ?: return Rejected("chart params squeeze 需要一个长度（米）")
                        squeeze = raw.toDoubleOrNull()
                            ?: return Rejected("「$raw」不是数字")
                        index += 2
                    }
                    else -> return Rejected("未知参数键「${args[index]}」；用法：chart params [reset|cube <m>|boundary <m>|squeeze <m>]")
                }
            }
            return Params(cubeEdgeM = cube, boundaryRadiusM = boundary, squeezeDistanceM = squeeze, reset = reset)
        }

        /** `chart slider <0..1>` 或 `chart slider release`。 */
        private fun parseSlider(args: List<String>): ImmersiveChartCommand {
            val token = args.firstOrNull()?.lowercase(Locale.US)
                ?: return Rejected("chart slider 需要一个位置（0..1）或 release")
            if (token == "release" || token == "松手") return SliderRelease
            val value = token.toFloatOrNull()
                ?: return Rejected("「$token」不是数字（0..1）")
            if (!value.isFinite()) return Rejected("滑块位置必须是有限数")
            return Slider(value.coerceIn(0f, 1f))
        }

        /** `chart place <dx> <dy> <dz>`：三个有限数，米。 */
        private fun parsePlace(args: List<String>): ImmersiveChartCommand {
            if (args.size < 3) return Rejected("chart place 需要三个偏移（米）：dx dy dz")
            val dx = args[0].toFloatOrNull() ?: return Rejected("「${args[0]}」不是数字")
            val dy = args[1].toFloatOrNull() ?: return Rejected("「${args[1]}」不是数字")
            val dz = args[2].toFloatOrNull() ?: return Rejected("「${args[2]}」不是数字")
            if (!dx.isFinite() || !dy.isFinite() || !dz.isFinite()) return Rejected("偏移必须是有限数")
            return Place(dx, dy, dz)
        }
    }
}
