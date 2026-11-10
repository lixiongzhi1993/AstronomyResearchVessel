package com.spacetraveler.debug.command

import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.ThrottleTier
import com.spacetraveler.hud.HudPointerSource
import com.spacetraveler.settings.GAZE_HALF_ANGLE_MAX_DEG
import com.spacetraveler.settings.GAZE_HALF_ANGLE_MIN_DEG
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.pages.PortholePage
import java.util.Locale

/**
 * 局域网调试指令的**解析结果**。
 *
 * 三态而已：[Accepted] / [Rejected] / [Help]。把"解析失败"做成返回值而不是抛异常，
 * 是因为调用方是网络线程：一次手误不该让服务线程退出，也不该打断正在飞的会话。
 */
sealed interface DebugCommandParseResult {

    /** 解析成功，指令已可入队。 */
    data class Accepted(val command: DebugCommand) : DebugCommandParseResult

    /**
     * 解析失败。
     *
     * @param reason 给人看的原因（中文、带期望取值范围）；会被原样回给请求方
     */
    data class Rejected(val reason: String) : DebugCommandParseResult

    /** 请求的是帮助（空指令也算）。 */
    data object Help : DebugCommandParseResult
}

/**
 * 文本指令 → [DebugCommand] 的唯一解析处。
 *
 * ## 语法
 *
 * 全部是 `动词 + 空格分隔的位置参数`，大小写不敏感。数值一律用小数点（`.`)，
 * 不认千分位与本地化数字 —— 指令是通过 HTTP 手敲/脚本发的，越简单越不容易错。
 *
 * ## 为什么纯函数
 *
 * 网络线程负责"收文本"，本对象负责"懂文本"，组合根负责"改状态"。
 * 拆开之后解析可以逐条单测（不需要模拟器、不需要 SDK），
 * 而排除法调试时最常见的错误恰恰是"指令拼错"而不是"执行失败"。
 */
object DebugCommandParser {

    /**
     * `help` 的回显文本。
     *
     * 同时充当协议文档：`GET /` 返回它，所以不必翻代码就知道能发什么。
     */
    val HELP: String =
        """
        SpaceTraveler 调试指令（仅可调试包；指令下发后在下一帧执行，结果同步回在 HTTP 响应里）
          help                     显示本帮助
          status                   打一行当前状态（档位 / 速度 / 船位 / 干扰 / 锥 / 天体数）
          planet <半角°> [行星下标] 摆到某颗行星近旁（半角是行星的物理半角；缺省取最外侧行星）
          star <距离AU>            摆到中心天体正前方（只挂天体层，不动系内船位）
          nearstar                 摆到主星表面刷回高度（贴星面）
          arrival [主星半角°]      摆到到站位置并进入超巡（默认 14°）
          tier <sublight|super|jump_system|jump_galaxy|jump_cluster>
          lever <0..1>             推力杆位置（本档速度目标）
          turn <偏航°> <俯仰°> [翻滚°]
          face <star|body [下标]|escape>
          panel <hide|show>        收起 / 恢复默认窗口（房间里那张 2D 首页面板，截图取证用）
          tablet [status]          打一行平板状态（层级 / 页面 / 背板可见性）
          tablet <show|hide>       召唤平板到眼前 / 收到视野外（截图取证用）
          tablet <home|flight|porthole|navigation|settings>  模拟点平板上的应用图标
          tablet page <overview|shape|frame|save|list|copy>  舷窗应用内切页
          tablet back              模拟按平板的「返回」
          tablet stop              模拟按驾驶台的「全停」
          tablet axis <yaw|pitch|roll|strafe_h|strafe_v> <-1..1>  模拟推轮盘 / 翻滚条（保持，发 0 归零）
          hud [status]             打一行 HUD 状态（展开态 / 方位 / 注视命中 / 行星行 / 最近内容）
          hud <show|hide>          整块显示 / 隐藏虚拟信息面板（截图取证用）
          hud <expand|collapse>    展开 / 收成中间的 3° 图标（注视或手柄指向图标 0.4 s 也能展开）
          hud toggle               在显示 / 收起 / 隐藏三态间轮换
          hud azimuth <-180..180>  直接设面板方位角（度，0 = 正前方、+90 = 右手边）
          hud elevation <-60..60>  临时改面板仰角（度；产品默认 -8，验证注视链路用）
          hud pointer <auto|gaze|controller>  选"谁在指"（模拟器手柄位姿是死的，验注视用 gaze）
          hud ray <方位°> <仰角°>   注入一条假的手柄射线（调试用；模拟器手柄位姿是静态的）
          hud ray off              关掉注入，回到真实手柄射线
          hud release              松开正在拖动的中央球（抓球会话的产品出口是扳机 / 松开握持）
          nav [status]             打一行导航球状态（半径 / 窗外侧 / 标定物 / 船体三轴 / 逃逸圈）
          nav radius <0.5..6>      设导航球半径（米）
          nav anchor <show|hide>   显示 / 隐藏飞船标定物（隐藏时不可抓）
          nav anchor place [米]    把标定物摆到正前方（默认 0.8 m）
          nav anchor pos <x> <y> <z>  直接设标定物 Stage 坐标（米）
          nav anchor rot <方位°> [俯仰°] [滚转°]  设飞船姿态（标定物 / 准星 / 星空一起转）
          nav anchor <grab|release>   强制抓住 / 松开标定物（模拟器没有握持事件的调试入口）
          nav aim window           把准星对准面积最大舷窗的窗心（透过舷窗取证的摆位步骤）
          nav aim <x> <y> <z>      把准星对准 Stage 世界点（从眼睛看，不是从球心看）
          nav face window          锚点机头对齐面积最大舷窗的窗外法线（正对大窗看星尘）
          nav portal <on|off>      开 / 关导航球的窗外侧镜像（截图 A/B 用）
          porthole side            打一行"每扇窗从哪一侧看 / 现在显示星空还是玻璃"
          porthole side <back|room> [米]  用沿窗面法线偏移的假设眼位试算（默认 0.5 m）
          porthole side <x> <y> <z>       用绝对假设眼位（Stage 米）试算
          porthole force <auto|room|back>  强制窗面按某一侧渲染（调试用：模拟器走不到墙外）
          render tier              打一行活跃度分级读数（阈值 / 强制档 / 每窗档位与夹角）
          render tier force <a|b|c|auto>  强制活跃度档（a=注视区 b=边缘 c=休眠 auto=按头朝向）
          render gaze              打一行注视分区读数（开关 / 半角 / 平滑方向 / 每窗档位）
          render gaze <on|off>     打开 / 关闭注视分区（与平板设置同一条写路径）
          render gaze <半角>       改注视区半角（度，5–30，例如 `render gaze 8`）
          light                    打一行舱内平行光读数（方向 / 强度 / 颜色 / 是否跟随恒星）
          light intensity <0..8|auto>  直接设舱内平行光强度（auto = 按光度 / 距离算）
          light dir <方位°> <仰角°|auto>  把光的方向固定（0 = 正前方、+90 = 右手边；auto = 跟随恒星）
          res [status]             打一份本进程资源读数（CPU 单核/整机 + 热线程 / 内存 PSS·RSS / 帧统计 / GPU）
          res reset                清零资源峰值与帧统计
        """.trimIndent()

    /**
     * 解析一条指令文本。
     *
     * @param text 请求里的原始指令（可带多余空白；空串 = 请求帮助）
     * @return 三种结果之一，**不抛异常**
     */
    fun parse(text: String): DebugCommandParseResult {
        val tokens = text.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return DebugCommandParseResult.Help
        val verb = tokens[0].lowercase(Locale.US)
        val args = tokens.drop(1)
        return when (verb) {
            "help", "?" -> DebugCommandParseResult.Help
            "status", "st" -> DebugCommandParseResult.Accepted(DebugCommand.Status)
            "nearstar", "surface" -> {
                rejectExtraArgs(verb, args) ?: DebugCommandParseResult.Accepted(
                    DebugCommand.PlaceAtCenterBodySurface,
                )
            }
            "planet" -> parsePlanet(args)
            "star" -> parseStar(args)
            "arrival" -> parseArrival(args)
            "tier" -> parseTier(args)
            "lever", "throttle" -> parseLever(args)
            "turn" -> parseTurn(args)
            "face" -> parseFace(args)
            "panel", "window" -> parsePanel(args)
            "tablet", "pad" -> parseTablet(args)
            "hud" -> parseHud(args)
            "nav" -> parseNav(args)
            "porthole", "port" -> parsePorthole(args)
            "render" -> parseRender(args)
            "light" -> parseLight(args)
            "res", "resource", "resources", "perf" -> parseResource(args)
            else -> DebugCommandParseResult.Rejected("未知指令「$verb」，发 help 看支持的指令")
        }
    }

    /**
     * `light` / `light status` / `light intensity <0..8|auto>` / `light dir <方位°> <仰角°|auto>`：
     * 舱内那盏"中央恒星"平行光的读数与临时覆盖。
     *
     * 无参数等价于 `light status`（与 `hud` / `tablet` / `nav` 的约定一致）。
     * 强度上限 8 是"明显过曝"以上再没有信息量；超过它多半是把两个单位搞混了，直接拒。
     *
     * @param args `light` 之后的参数
     */
    private fun parseLight(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.LightStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("light status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.LightStatus)
            }
            "intensity", "brightness", "i" -> {
                val text = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "light intensity 需要强度（0–$MAX_LIGHT_INTENSITY）或 auto，例如 `light intensity 1.2`",
                    )
                if (rest.size > 1) return DebugCommandParseResult.Rejected("light intensity 只接受一个值")
                if (text == "auto" || text == "自动") {
                    return DebugCommandParseResult.Accepted(
                        DebugCommand.SetSystemLightIntensity(intensity = null),
                    )
                }
                val intensity = text.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("light intensity 的值必须是数字或 auto（当前「$text」）")
                if (!intensity.isFinite() || intensity < 0f || intensity > MAX_LIGHT_INTENSITY) {
                    return DebugCommandParseResult.Rejected(
                        "light intensity 必须在 0–$MAX_LIGHT_INTENSITY（当前 $intensity）",
                    )
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetSystemLightIntensity(intensity))
            }
            "dir", "direction", "from" -> {
                val first = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "light dir 需要方位角与仰角（度），例如 `light dir 0 0`；或 `light dir auto`",
                    )
                if (first == "auto" || first == "自动") {
                    if (rest.size > 1) return DebugCommandParseResult.Rejected("light dir auto 不接受参数")
                    return DebugCommandParseResult.Accepted(
                        DebugCommand.SetSystemLightDirection(azimuthDegrees = null, elevationDegrees = null),
                    )
                }
                if (rest.size != 2) {
                    return DebugCommandParseResult.Rejected(
                        "light dir 需要两个角度：方位° 与 仰角°，例如 `light dir 0 0`（光从正前方照来）",
                    )
                }
                val azimuth = first.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("light dir 的方位必须是数字（当前「$first」）")
                val elevation =
                    rest[1].toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("light dir 的仰角必须是数字（当前「${rest[1]}」）")
                DebugCommandParseResult.Accepted(
                    DebugCommand.SetSystemLightDirection(
                        azimuthDegrees = azimuth,
                        elevationDegrees = elevation,
                    ),
                )
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 light 子指令「$action」（支持 status / intensity <0..$MAX_LIGHT_INTENSITY|auto> / " +
                    "dir <方位°> <仰角°|auto>）",
            )
        }
    }

    /**
     * `res` / `res status` / `res reset`：本进程资源读数的查询与清零。
     *
     * 无参数等价于 `res status`（与 `hud` / `tablet` / `nav` / `light` 的约定一致：
     * 敲一条查读数比记一个后缀更常用）。只认 `status` 与 `reset` 两个词，
     * 不猜默认动作 —— 发错一个字应该看到 `error:`，而不是悄悄清掉刚累积的峰值。
     *
     * @param args `res` 之后的参数
     */
    private fun parseResource(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.ResourceStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st", "show" -> {
                rejectExtraArgs("res status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ResourceStatus)
            }
            "reset", "clear" -> {
                rejectExtraArgs("res reset", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ResetResourcePeaks)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 res 子指令「$action」（支持 status / reset）",
            )
        }
    }

    /**
     * `render tier` / `render tier force <a|b|c|auto>` / `render gaze ...`：
     * 活跃度分级的读数、强制档，以及注视分区开关与半角。
     *
     * 强制档是**调试手段**：模拟器里窗的位置由房间扫描决定，未必落在 69° 之外，
     * 强制 C 档才能把"关 Portal + 换玻璃 + 停星尘重烘 + 停跟眼"这条路径跑一遍。
     * `render gaze` 同理：模拟器头位挪不动（KB C34），只能靠强制档 / 改半角取证。
     *
     * @param args `render` 之后的参数
     */
    private fun parseRender(args: List<String>): DebugCommandParseResult {
        val first = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "render 需要子指令：`render tier` / `render tier force <a|b|c|auto>` / " +
                    "`render gaze` / `render gaze on|off` / `render gaze <半角>`",
            )
        if (first == "gaze") return parseRenderGaze(args)
        if (first == "trust") return parseRenderTrust(args)
        if (first != "tier") {
            return DebugCommandParseResult.Rejected(
                "不认识的 render 子指令「$first」（支持 `tier`、`gaze` 与 `trust`）",
            )
        }
        if (args.size == 1) return DebugCommandParseResult.Accepted(DebugCommand.RenderTierStatus)
        val second = args[1].lowercase(Locale.US)
        if (second != "force") {
            return DebugCommandParseResult.Rejected("不认识的 render tier 子指令「$second」（只支持 `force`）")
        }
        if (args.size > 3) return DebugCommandParseResult.Rejected("render tier force 只接受一个档位")
        val name = args.getOrNull(2)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("render tier force 需要 a / b / c / auto")
        val tier =
            when (name) {
                "a", "gaze", "注视" -> WindowActivityTier.GAZE
                "b", "peripheral", "边缘" -> WindowActivityTier.PERIPHERAL
                "c", "dormant", "休眠" -> WindowActivityTier.DORMANT
                "auto", "自动" -> null
                else ->
                    return DebugCommandParseResult.Rejected(
                        "render tier force 只接受 a / b / c / auto（收到「$name」）",
                    )
            }
        return DebugCommandParseResult.Accepted(DebugCommand.ForceWindowActivityTier(tier))
    }

    /**
     * `render gaze` / `render gaze on|off` / `render gaze <半角>`：注视分区的读数与设置。
     *
     * 半角接受 `15`（度）这样的裸数字；也接受 `on` / `off` 当开关。
     * 非法值直接拒绝并说明范围，不悄悄钳制 —— 钳制会让人以为"指令生效了但画面没变"。
     *
     * @param args `render` 之后的参数（`args[0]` 一定是 `gaze`）
     */
    private fun parseRenderGaze(args: List<String>): DebugCommandParseResult {
        val value = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.RenderGazeStatus)
        if (value == "on" || value == "开") {
            return DebugCommandParseResult.Accepted(DebugCommand.SetGazePartition(true))
        }
        if (value == "off" || value == "关") {
            return DebugCommandParseResult.Accepted(DebugCommand.SetGazePartition(false))
        }
        val degrees = value.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "render gaze 只接受 on / off / 半角（度），收到「$value」",
            )
        if (!degrees.isFinite() ||
            degrees < GAZE_HALF_ANGLE_MIN_DEG ||
            degrees > GAZE_HALF_ANGLE_MAX_DEG
        ) {
            return DebugCommandParseResult.Rejected(
                "render gaze 半角必须在 ${GAZE_HALF_ANGLE_MIN_DEG}–${GAZE_HALF_ANGLE_MAX_DEG}° 之间" +
                    "（当前 $degrees）",
            )
        }
        return DebugCommandParseResult.Accepted(DebugCommand.SetGazeHalfAngle(degrees))
    }

    /**
     * `render trust drop|ok`：注入一次"眼位不可信"（**调试用**）。
     *
     * 只有 `drop` / `ok` 两个值，不给"持续 N 秒"：单帧注入正好复现真机上最坏的
     * 「偶发单帧丢失」，而长时间不可信属于设备故障，模拟器也造不出现场。
     * 非法值直接拒绝，不猜。
     *
     * @param args `render` 之后的参数（`args[0]` 一定是 `trust`）
     */
    private fun parseRenderTrust(args: List<String>): DebugCommandParseResult {
        val value = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "render trust 需要 drop（下一帧眼位按不可信）/ ok（取消），例如 `render trust drop`",
            )
        if (args.size > 2) return DebugCommandParseResult.Rejected("render trust 只接受一个参数")
        return when (value) {
            "drop", "丢", "不可信" -> DebugCommandParseResult.Accepted(DebugCommand.DropEyeTrustSample)
            "ok", "正常", "可信" -> DebugCommandParseResult.Accepted(DebugCommand.ClearEyeTrustDrop)
            else ->
                DebugCommandParseResult.Rejected(
                    "render trust 只接受 drop / ok（收到「$value」）",
                )
        }
    }

    private fun parsePlanet(args: List<String>): DebugCommandParseResult {
        val halfAngle = args.getOrNull(0)?.toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "planet 需要半角（度），例如 `planet 80`；`planet 80 2` 指定第 2 颗行星",
            )
        if (halfAngle <= 0.0 || halfAngle > MAX_HALF_ANGLE_DEG) {
            return DebugCommandParseResult.Rejected(
                "planet 半角必须在 (0, $MAX_HALF_ANGLE_DEG] 度之间（当前 $halfAngle）",
            )
        }
        val indexText = args.getOrNull(1)
        val index =
            if (indexText == null) {
                null
            } else {
                indexText.toIntOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "行星下标必须是整数（当前「$indexText」）",
                    )
            }
        if (index != null && index < 0) {
            return DebugCommandParseResult.Rejected("行星下标不能为负（当前 $index）")
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.PlaceNearPlanet(halfAngleDegrees = halfAngle, planetIndex = index),
        )
    }

    private fun parseStar(args: List<String>): DebugCommandParseResult {
        val distance = args.getOrNull(0)?.toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "star 需要距离（AU），例如 `star 0.0103`",
            )
        if (!distance.isFinite() || distance <= 0.0) {
            return DebugCommandParseResult.Rejected("star 距离必须为正数（当前 $distance）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.PlaceNearCenterBody(distance))
    }

    private fun parseArrival(args: List<String>): DebugCommandParseResult {
        val halfAngle =
            if (args.isEmpty()) {
                DEFAULT_ARRIVAL_HALF_ANGLE_DEG
            } else {
                args[0].toDoubleOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "arrival 的半角必须是数字（当前「${args[0]}」）",
                    )
            }
        if (halfAngle <= 0.0 || halfAngle > MAX_HALF_ANGLE_DEG) {
            return DebugCommandParseResult.Rejected(
                "arrival 半角必须在 (0, $MAX_HALF_ANGLE_DEG] 度之间（当前 $halfAngle）",
            )
        }
        return DebugCommandParseResult.Accepted(DebugCommand.PlaceAtArrival(halfAngle))
    }

    private fun parseTier(args: List<String>): DebugCommandParseResult {
        val name = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "tier 需要档位名：sublight / super / jump_system / jump_galaxy / jump_cluster",
            )
        val tier =
            when (name) {
                "sublight", "sub" -> ThrottleTier.SUBLIGHT
                "super", "supercruise", "sc" -> ThrottleTier.SUPERCRUISE
                "jump_system", "system", "jumpsystem" -> ThrottleTier.JUMP_SYSTEM
                "jump_galaxy", "galaxy", "jumpgalaxy" -> ThrottleTier.JUMP_GALAXY
                "jump_cluster", "cluster", "jumpcluster" -> ThrottleTier.JUMP_CLUSTER
                else -> return DebugCommandParseResult.Rejected("不认识的档位「$name」")
            }
        return DebugCommandParseResult.Accepted(DebugCommand.SetTier(tier))
    }

    private fun parseLever(args: List<String>): DebugCommandParseResult {
        val position = args.getOrNull(0)?.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("lever 需要 0..1 的杆位，例如 `lever 0.5`")
        if (position < 0f || position > 1f) {
            return DebugCommandParseResult.Rejected("lever 杆位必须在 0..1（当前 $position）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.SetThrottleLever(position))
    }

    private fun parseTurn(args: List<String>): DebugCommandParseResult {
        val yaw = args.getOrNull(0)?.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "turn 需要偏航与俯仰（度），例如 `turn 30 0`",
            )
        val pitch = args.getOrNull(1)?.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("turn 缺少俯仰（度），例如 `turn 30 0`")
        val roll = args.getOrNull(2)?.toFloatOrNull() ?: 0f
        if (Math.abs(yaw) > MAX_TURN_DEGREES || Math.abs(pitch) > MAX_TURN_DEGREES ||
            Math.abs(roll) > MAX_TURN_DEGREES
        ) {
            return DebugCommandParseResult.Rejected("turn 单轴不能超过 ±$MAX_TURN_DEGREES°")
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.Turn(yawDegrees = yaw, pitchDegrees = pitch, rollDegrees = roll),
        )
    }

    private fun parseFace(args: List<String>): DebugCommandParseResult {
        val name = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("face 需要目标：star / body [下标] / escape")
        return when (name) {
            "star", "center", "sun" -> DebugCommandParseResult.Accepted(
                DebugCommand.Face(FaceTarget.CENTER_BODY),
            )
            "escape", "outward", "away" -> DebugCommandParseResult.Accepted(
                DebugCommand.Face(FaceTarget.ESCAPE_AXIS),
            )
            "body", "planet" -> {
                val indexText = args.getOrNull(1)
                val index =
                    if (indexText == null) {
                        null
                    } else {
                        indexText.toIntOrNull()
                            ?: return DebugCommandParseResult.Rejected(
                                "face body 的下标必须是整数（当前「$indexText」）",
                            )
                    }
                if (index != null && index < 0) {
                    return DebugCommandParseResult.Rejected("face body 下标不能为负（当前 $index）")
                }
                DebugCommandParseResult.Accepted(DebugCommand.Face(FaceTarget.BODY, index))
            }
            else -> DebugCommandParseResult.Rejected("不认识的对准目标「$name」")
        }
    }

    /**
     * `panel hide|show`：默认窗口（2D 首页）的收起 / 恢复。
     *
     * 只认这两个值：没有"半开"这种状态，猜一个默认动作（例如把 `panel` 当成 hide）
     * 会让脚本一失手就把面板收走，却看不出是自己发错了。
     */
    private fun parsePanel(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("panel 需要动作：hide / show")
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected("panel 只接受一个动作（当前多了「${args.drop(1).joinToString(" ")}」）")
        }
        return when (action) {
            "hide", "close", "off" -> DebugCommandParseResult.Accepted(
                DebugCommand.SetHomePanelVisible(visible = false),
            )
            "show", "open", "on" -> DebugCommandParseResult.Accepted(
                DebugCommand.SetHomePanelVisible(visible = true),
            )
            else -> DebugCommandParseResult.Rejected("不认识的 panel 动作「$action」（只支持 hide / show）")
        }
    }

    /**
     * `tablet ...`：平板（Stage 里那块面板）的可见性与控制模拟。
     *
     * 语法与 `help` 里那张表一一对应。无参数等价于 `tablet status` ——
     * 敲一条指令查状态比记一个 `status` 后缀更常用。
     */
    private fun parseTablet(args: List<String>): DebugCommandParseResult {
        val sub = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.TabletStatus)
        val rest = args.drop(1)
        return when (sub) {
            "status", "st" -> {
                rejectExtraArgs("tablet status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TabletStatus)
            }
            "show", "on", "summon" -> {
                rejectExtraArgs("tablet show", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetTabletVisible(visible = true))
            }
            "hide", "off" -> {
                rejectExtraArgs("tablet hide", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetTabletVisible(visible = false))
            }
            "back" -> {
                rejectExtraArgs("tablet back", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TabletBack)
            }
            "stop", "halt" -> {
                rejectExtraArgs("tablet stop", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TabletStop)
            }
            "home", "flight", "porthole", "navigation", "nav", "settings" -> {
                rejectExtraArgs("tablet $sub", rest)
                    ?: DebugCommandParseResult.Accepted(
                        DebugCommand.OpenTabletApp(
                            when (sub) {
                                "home" -> TabletAppTarget.HOME
                                "flight" -> TabletAppTarget.FLIGHT
                                "porthole" -> TabletAppTarget.PORTHOLE
                                "navigation", "nav" -> TabletAppTarget.NAVIGATION
                                else -> TabletAppTarget.SETTINGS
                            },
                        ),
                    )
            }
            "page" -> parseTabletPage(rest)
            "axis" -> parseTabletAxis(rest)
            else -> DebugCommandParseResult.Rejected(
                "不认识的 tablet 子指令「$sub」（支持 status / show / hide / home / flight / " +
                    "porthole / navigation / settings / page / back / stop / axis）",
            )
        }
    }

    /**
     * `hud [show|hide|expand|collapse|toggle|azimuth|status]`：虚拟信息面板。
     *
     * 无参数等价于 `hud status`，与 `tablet` 的约定一致：敲一条查状态
     * 比记一个后缀更常用，而"发了没生效"是调试里最常见的一类误判。
     *
     * 只认列出来的词：不猜默认动作（例如把 `hud` 当成 hide），
     * 免得脚本一失手就把面板收走，却看不出是自己发错了。
     */
    private fun parseHud(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.HudStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("hud status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.HudStatus)
            }
            "show", "on", "open" -> {
                rejectExtraArgs("hud show", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetHudVisible(visible = true))
            }
            "hide", "off", "close" -> {
                rejectExtraArgs("hud hide", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetHudVisible(visible = false))
            }
            "toggle", "flip" -> {
                rejectExtraArgs("hud toggle", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.HudToggle)
            }
            "expand", "pin" -> {
                rejectExtraArgs("hud expand", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetHudExpanded(expanded = true))
            }
            "collapse", "fold" -> {
                rejectExtraArgs("hud collapse", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetHudExpanded(expanded = false))
            }
            "azimuth", "az" -> parseHudAngle(rest, "azimuth", "0 = 正前方，+90 = 右手边") {
                DebugCommand.SetHudAzimuth(degrees = it)
            }
            "elevation", "el" -> parseHudAngle(rest, "elevation", "正 = 抬高面板，产品默认 −8") {
                DebugCommand.SetHudElevation(degrees = it)
            }
            "pointer", "src", "input" -> {
                val name = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "hud pointer 需要来源：auto / gaze / controller",
                    )
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("hud pointer 只接受一个来源名")
                }
                val source =
                    when (name) {
                        "auto" -> HudPointerSource.AUTO
                        "gaze", "head", "eye" -> HudPointerSource.GAZE
                        "controller", "ctrl", "hand" -> HudPointerSource.CONTROLLER
                        else -> return DebugCommandParseResult.Rejected(
                            "不认识的指向来源「$name」（支持 auto / gaze / controller）",
                        )
                    }
                DebugCommandParseResult.Accepted(DebugCommand.SetHudPointerSource(source))
            }
            "ray", "inject" -> parseHudRay(rest)
            "release", "letgo", "ungrab" -> {
                rejectExtraArgs("hud release", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ReleaseHudGrab)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 hud 子指令「$action」" +
                    "（支持 show / hide / expand / collapse / toggle / azimuth <度> / elevation <度> / " +
                    "pointer <auto|gaze|controller> / ray <方位°> <仰角°> / ray off / release / status）",
            )
        }
    }

    /**
     * `nav [status|radius|anchor ...]`：导航球（第三层虚拟数据）。
     *
     * 无参数等价于 `nav status`（与 `hud` / `tablet` 一致：敲一条查状态比记后缀常用）。
     *
     * ## 为什么标定物的移动 / 旋转必须走指令
     *
     * 无真机期间玩家不会去抓那个模型，而"球心是否真的跟着模型 / 球面朝向是否真的跟着
     * 船头"是本层唯一要验的两件事。指令把这两件事拆成可复现的单步：
     * `nav anchor pos` 只挪球心，`nav anchor rot` 只改姿态。
     *
     * @param args 子指令之后的参数
     */
    private fun parseNav(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.NavStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("nav status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.NavStatus)
            }
            "radius", "r" -> {
                val radius = rest.getOrNull(0)?.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        // 范围与 `NavSphereSpec.MIN_RADIUS_M..MAX_RADIUS_M` 一致；钳位由设置对象做，
                        // 所以这里只要求"是个数"（不在这里拒，避免出现两套说法）
                        "nav radius 需要半径（米），例如 `nav radius 2.5`（有效范围 0.5–6.0）",
                    )
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav radius 只接受一个数值（米）")
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetNavSphereRadius(radius))
            }
            "anchor", "ship" -> parseNavAnchor(rest)
            "aim" -> parseNavAim(rest)
            "face" -> parseNavFace(rest)
            "target", "goal" -> parseNavTarget(rest)
            "portal", "window" -> {
                val flag = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("nav portal 需要 on / off")
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav portal 只接受一个参数（on / off）")
                }
                when (flag) {
                    "on", "show", "true" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavPortalMirror(enabled = true))
                    "off", "hide", "false" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavPortalMirror(enabled = false))
                    else -> DebugCommandParseResult.Rejected("nav portal 只接受 on / off（收到「$flag」）")
                }
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 nav 子指令「$action」（支持 status / radius <米> / " +
                    "anchor show|hide|place [米]|pos <x> <y> <z>|rot <方位°> <俯仰°> <滚转°>|grab|release / " +
                    "target visible <度>|preview on|off / " +
                    "aim window|<x> <y> <z> / face window / portal on|off）",
            )
        }
    }

    /**
     * `nav target ...`：目标标记（指向箭头 / 光点 / 可见范围预览圆）的调试入口。
     *
     * ## 为什么可见范围需要一条指令
     *
     * 它本来是平板设置里的滑块。但模拟器上"按住滑块"与"截图"是两条通道：
     * 拖拽时的手势状态在手指抬起的那一刻就没了，截到的永远是松手之后（预览圆已隐藏）。
     * 所以把"设半角"与"开预览"拆成两条指令，各自可单独取证。
     *
     * @param args `target` 之后的参数
     */
    private fun parseNavTarget(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "nav target 需要子指令：`nav target visible <度>` / `nav target preview on|off`",
            )
        val rest = args.drop(1)
        return when (action) {
            "visible", "range", "b" -> {
                val degrees = rest.getOrNull(0)?.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "nav target visible 需要半角（度），例如 `nav target visible 30`" +
                            "（有效范围 5.2–60，自动吸附到 0.5° 的整数倍）",
                    )
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav target visible 只接受一个数值（度）")
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetNavTargetVisibleRange(degrees))
            }
            "preview" -> {
                val flag = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("nav target preview 需要 on / off")
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav target preview 只接受一个参数（on / off）")
                }
                when (flag) {
                    "on", "show", "true" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavTargetPreview(active = true))
                    "off", "hide", "false" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavTargetPreview(active = false))
                    else -> DebugCommandParseResult.Rejected("nav target preview 只接受 on / off（收到「$flag」）")
                }
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 nav target 子指令「$action」（支持 visible <度> / preview on|off）",
            )
        }
    }

    /**
     * `nav face window`：锚点机头对齐面积最大舷窗的窗外法线。
     *
     * @param args `face` 之后的参数
     */
    private fun parseNavFace(args: List<String>): DebugCommandParseResult {
        if (args.isEmpty()) {
            return DebugCommandParseResult.Rejected("nav face 需要目标：`nav face window`")
        }
        val first = args[0].lowercase(Locale.US)
        if (first != "window" && first != "porthole" && first != "窗") {
            return DebugCommandParseResult.Rejected("nav face 目前只支持 `nav face window`")
        }
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected("nav face window 不接受额外参数")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.FaceNavAnchorAtLargestWindow)
    }

    /**
     * `porthole side`：打一行"每扇窗从哪一侧看、当前显示窗面还是背面玻璃"。
     *
     * 为什么需要这条：从背面看舷窗应该是透明玻璃（不是黑片），而"站在房间外"这件事
     * 只能人走过去验；走过去之后用这条指令确认**判定与切换真的发生了**，
     * 不用猜"看到的黑是不是玻璃"。
     *
     * @param args `porthole` 之后的参数
     */
    private fun parsePorthole(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US) ?: "side"
        return when (action) {
            "side", "st", "status" -> parsePortholeSide(args.drop(1))
            "force" -> parsePortholeForce(args.drop(1))
            else -> DebugCommandParseResult.Rejected(
                "不认识的 porthole 子指令「$action」（支持 `porthole side …` / `porthole force …`）",
            )
        }
    }

    /**
     * `porthole force <auto|room|back>`：强制窗面按某一侧渲染（调试用）。
     *
     * @param rest `force` 之后的参数
     */
    private fun parsePortholeForce(rest: List<String>): DebugCommandParseResult {
        val name = rest.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("porthole force 需要 auto / room / back")
        if (rest.size > 1) return DebugCommandParseResult.Rejected("porthole force 只接受一个值")
        val fromRoom =
            when (name) {
                "auto", "on" -> null
                "room", "front", "portal" -> true
                "back", "glass", "outside" -> false
                else -> return DebugCommandParseResult.Rejected("porthole force 只接受 auto / room / back（收到「$name」）")
            }
        return DebugCommandParseResult.Accepted(DebugCommand.ForcePortholeSide(fromRoom))
    }

    /**
     * `porthole side` / `porthole side <back|room> [米]` / `porthole side <x> <y> <z>`。
     *
     * 前两种是"沿窗面法线偏移"的假设眼位（不改任何状态、只回答"若眼睛在那里会看到哪一侧"），
     * 第三种是绝对坐标。用途见 [DebugCommand.PortholeSideProbe]：模拟器头位不可移动（KB C34）。
     *
     * @param rest `side` 之后的参数
     */
    private fun parsePortholeSide(rest: List<String>): DebugCommandParseResult {
        if (rest.isEmpty()) {
            return DebugCommandParseResult.Accepted(DebugCommand.PortholeSideStatus)
        }
        val first = rest[0].lowercase(Locale.US)
        if (first == "back" || first == "outside" || first == "room" || first == "inside") {
            if (rest.size > 2) {
                return DebugCommandParseResult.Rejected("porthole side $first 只接受一个可选距离（米）")
            }
            val standoffM =
                rest.getOrNull(1)?.toFloatOrNull()
                    ?: if (rest.size == 2) {
                        return DebugCommandParseResult.Rejected("距离必须是数字（当前「${rest[1]}」）")
                    } else {
                        PORTHOLE_PROBE_STANDOFF_M
                    }
            // 法线正方向 = 房间内侧；"从背面看"就是负偏移
            val offsetM = if (first == "back" || first == "outside") -standoffM else standoffM
            return DebugCommandParseResult.Accepted(DebugCommand.PortholeSideProbe(offsetM))
        }
        if (rest.size != 3) {
            return DebugCommandParseResult.Rejected(
                "porthole side 不带参数=读当前视线侧；" +
                    "`porthole side back [米]` / `room [米]` = 沿法线试算；或给三个坐标（Stage 米）",
            )
        }
        val xyz =
            rest.map { text ->
                text.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("坐标必须是数字（当前「$text」）")
            }
        return DebugCommandParseResult.Accepted(
            DebugCommand.PortholeSideProbeAt(xM = xyz[0], yM = xyz[1], zM = xyz[2]),
        )
    }

    /**
     * `nav aim window` / `nav aim <x> <y> <z>`：把准星对准世界点或窗心。
     *
     * 为什么要有这条：验证"球面线条透过舷窗可见"必须让准星**真的落在窗口里**，
     * 而准星在球面上、眼睛不在球心 —— 手算姿态角差几度就够把它推出窗框。
     * 指令直接解出"眼睛看到准星落在目标方向上"的姿态，把摆位这一步变成一次注入。
     *
     * @param args `aim` 之后的参数
     */
    private fun parseNavAim(args: List<String>): DebugCommandParseResult {
        if (args.isEmpty()) {
            return DebugCommandParseResult.Rejected(
                "nav aim 需要目标：`nav aim window` 或 `nav aim <x> <y> <z>`（Stage 米）",
            )
        }
        val first = args[0].lowercase(Locale.US)
        if (first == "window" || first == "porthole" || first == "窗") {
            if (args.size > 1) {
                return DebugCommandParseResult.Rejected("nav aim window 不接受额外参数")
            }
            return DebugCommandParseResult.Accepted(DebugCommand.AimNavReticleAtWindow)
        }
        if (args.size != 3) {
            return DebugCommandParseResult.Rejected(
                "nav aim 需要三个坐标（米）：`nav aim 0 1.4 -3.5`，或 `nav aim window`",
            )
        }
        val xyz =
            args.map { text ->
                text.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("坐标必须是数字（当前「$text」）")
            }
        return DebugCommandParseResult.Accepted(
            DebugCommand.AimNavReticleAtPoint(xM = xyz[0], yM = xyz[1], zM = xyz[2]),
        )
    }

    /**
     * `nav anchor ...`：飞船标定物（球心）的调试操作。
     *
     * `grab` / `release` 是调试专用的抓握入口：模拟器不派发握持事件（KB C37），
     * 没有它就无法验证 6DoF 拖动链路。
     *
     * @param args `anchor` 之后的参数
     */
    private fun parseNavAnchor(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "nav anchor 需要子指令：show / hide / place / pos / rot / grab / release",
            )
        val rest = args.drop(1)
        return when (action) {
            "show", "on" -> {
                rejectExtraArgs("nav anchor show", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetNavAnchorVisible(visible = true))
            }
            "hide", "off" -> {
                rejectExtraArgs("nav anchor hide", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetNavAnchorVisible(visible = false))
            }
            "place", "front" -> {
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav anchor place 只接受一个前向距离（米）")
                }
                val forward = rest.getOrNull(0)?.let { text ->
                    text.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("前向距离必须是数字（米，当前「$text」）")
                }
                DebugCommandParseResult.Accepted(DebugCommand.PlaceNavAnchor(forwardM = forward))
            }
            "pos", "position" -> {
                if (rest.size != 3) {
                    return DebugCommandParseResult.Rejected(
                        "nav anchor pos 需要三个坐标（米），例如 `nav anchor pos 0 1.3 -1.2`",
                    )
                }
                val xyz =
                    rest.map { text ->
                        text.toFloatOrNull()
                            ?: return DebugCommandParseResult.Rejected("坐标必须是数字（当前「$text」）")
                    }
                DebugCommandParseResult.Accepted(
                    DebugCommand.SetNavAnchorPosition(xM = xyz[0], yM = xyz[1], zM = xyz[2]),
                )
            }
            "rot", "rotate", "attitude" -> {
                if (rest.isEmpty() || rest.size > 3) {
                    return DebugCommandParseResult.Rejected(
                        "nav anchor rot 需要 1–3 个角度（度）：方位 [俯仰] [滚转]，" +
                            "例如 `nav anchor rot 30 0 0`",
                    )
                }
                val angles =
                    rest.map { text ->
                        text.toFloatOrNull()
                            ?: return DebugCommandParseResult.Rejected("角度必须是数字（当前「$text」）")
                    }
                DebugCommandParseResult.Accepted(
                    DebugCommand.SetNavAnchorRotation(
                        azimuthDegrees = angles[0],
                        pitchDegrees = angles.getOrElse(1) { 0f },
                        rollDegrees = angles.getOrElse(2) { 0f },
                    ),
                )
            }
            "grab" -> {
                rejectExtraArgs("nav anchor grab", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.GrabNavAnchor)
            }
            "release", "letgo", "ungrab" -> {
                rejectExtraArgs("nav anchor release", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ReleaseNavAnchor)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 nav anchor 子指令「$action」" +
                    "（支持 show / hide / place [米] / pos <x> <y> <z> / rot <方位°> [俯仰°] [滚转°] / " +
                    "grab / release）",
            )
        }
    }

    /**
     * `hud ray <方位°> <仰角°>` / `hud ray off`：注入一条假的手柄射线（**调试用**）。
     *
     * 只在模拟器上有意义（真机的手柄本来就能动，KB C37）：它验的是"指向 → 命中 → 展开 / 锁定"
     * 这条链路的**后半段**，把"模拟器手柄位姿是死的"这个平台限制挡在输入层之外。
     *
     * @param args 子指令之后的参数
     */
    private fun parseHudRay(args: List<String>): DebugCommandParseResult {
        val first = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "hud ray 需要方位与仰角（度），例如 `hud ray 0 -20`；或 `hud ray off` 关掉",
            )
        if (first == "off" || first == "clear" || first == "none") {
            if (args.size > 1) return DebugCommandParseResult.Rejected("hud ray off 不接受参数")
            return DebugCommandParseResult.Accepted(
                DebugCommand.SetHudRay(azimuthDegrees = null, elevationDegrees = null),
            )
        }
        if (args.size != 2) {
            return DebugCommandParseResult.Rejected(
                "hud ray 需要两个角度：方位° 与 仰角°，例如 `hud ray 0 -20`",
            )
        }
        val azimuth = first.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("hud ray 的方位必须是数字（当前「$first」）")
        val elevation = args[1].toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("hud ray 的仰角必须是数字（当前「${args[1]}」）")
        return DebugCommandParseResult.Accepted(
            DebugCommand.SetHudRay(azimuthDegrees = azimuth, elevationDegrees = elevation),
        )
    }

    /**
     * 解析 `hud <子指令> <度>`（方位角与仰角共用）。
     *
     * 角度**不在这里钳位**：钳位规则只能有一处（`HudPanelSpec.*`），
     * 解析层再拒一次就会出现两套说法（"指令被拒" vs "指令生效了但值被改了"）。
     * 所以这里只要求"是个数"。
     *
     * @param rest 子指令之后的参数
     * @param name 子指令名（用于拼拒绝原因）
     * @param hint 单位与方向的提示（拼进拒绝原因）
     * @param build 把角度变成指令
     */
    private fun parseHudAngle(
        rest: List<String>,
        name: String,
        hint: String,
        build: (Float) -> DebugCommand,
    ): DebugCommandParseResult {
        if (rest.size > 1) {
            return DebugCommandParseResult.Rejected("hud $name 只接受一个角度（度），例如 `hud $name -40`")
        }
        val degrees =
            rest.getOrNull(0)?.toFloatOrNull()
                ?: return DebugCommandParseResult.Rejected(
                    "hud $name 需要一个角度（度），例如 `hud $name 25`；$hint",
                )
        return DebugCommandParseResult.Accepted(build(degrees))
    }

    private fun parseTabletPage(args: List<String>): DebugCommandParseResult {
        val name = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "tablet page 需要页面：overview / shape / frame / save / list / copy",
            )
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected("tablet page 只接受一个页面名")
        }
        val page =
            when (name) {
                "overview", "home" -> PortholePage.OVERVIEW
                "shape", "size" -> PortholePage.SHAPE
                "frame", "border" -> PortholePage.FRAME
                "save", "merge" -> PortholePage.SAVE
                "list", "all" -> PortholePage.LIST
                "copy", "clone" -> PortholePage.COPY
                else -> return DebugCommandParseResult.Rejected("不认识的舷窗页面「$name」")
            }
        return DebugCommandParseResult.Accepted(DebugCommand.ShowTabletPage(page))
    }

    private fun parseTabletAxis(args: List<String>): DebugCommandParseResult {
        val name = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "tablet axis 需要轴名：yaw / pitch / roll / strafe_h / strafe_v",
            )
        val value = args.getOrNull(1)?.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "tablet axis 需要 -1..1 的数值，例如 `tablet axis yaw 0.4`",
            )
        if (value < -1f || value > 1f) {
            return DebugCommandParseResult.Rejected("tablet axis 的数值必须在 -1..1（当前 $value）")
        }
        val axis =
            when (name) {
                "yaw", "turn" -> FlightAxis.YAW
                "pitch" -> FlightAxis.PITCH
                "roll" -> FlightAxis.ROLL
                "strafe_h", "strafe", "horizontal" -> FlightAxis.STRAFE_HORIZONTAL
                "strafe_v", "vertical", "lift" -> FlightAxis.STRAFE_VERTICAL
                else -> return DebugCommandParseResult.Rejected(
                    "不认识的轴「$name」（支持 yaw / pitch / roll / strafe_h / strafe_v）",
                )
            }
        return DebugCommandParseResult.Accepted(DebugCommand.TabletAxis(axis, value))
    }

    /**
     * 不接受参数的动词：多给一个词就是拼错了，直接报错而不是默默忽略。
     *
     * @return 有错时返回 [DebugCommandParseResult.Rejected]，没错返回 `null`
     */
    private fun rejectExtraArgs(
        verb: String,
        args: List<String>,
    ): DebugCommandParseResult.Rejected? =
        if (args.isEmpty()) {
            null
        } else {
            DebugCommandParseResult.Rejected("$verb 不接受参数（当前多了「${args.joinToString(" ")}」）")
        }

    /** 半角上限：90° 时 `d = R / sinθ` 退化成"船在天体球心"，没有意义。 */
    private const val MAX_HALF_ANGLE_DEG = 89.9

    /** `arrival` 的默认半角：与产品到站约定一致（`SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG`）。 */
    private const val DEFAULT_ARRIVAL_HALF_ANGLE_DEG = 14.0

    /** 单轴转向上限（度）：超过半圈等价于反方向转，只会让人误判符号对不对。 */
    private const val MAX_TURN_DEGREES = 180f

    /**
     * `light intensity` 的上限（引擎的**物理级**光度单位）。
     *
     * 单位不是 0–1 的"相对亮度"：官方《动态光照》示例给红色立方体打光用的是
     * `DirectionalLightComponent(Color4.WHITE, 2000f)`。实测（2026-11-08）在 1.2 这个量级
     * 下开启 / 关闭平行光，整帧逐像素差 0.005 —— 也就是**完全不可见**。
     * 上限取 200000：约等于"1 AU 阳光的 100 倍"，再大只会把画面打成纯白，
     * 超限直接拒，不悄悄钳制。
     */
    private const val MAX_LIGHT_INTENSITY = 200_000f

    /**
     * `porthole side back|room` 的默认试算距离（米）。
     *
     * 0.5 m：比墙厚（房间扫描的墙通常 10–20 cm）大一倍以上，保证试算点确实在另一侧；
     * 又比房间进深（3–4 m）小得多，不会跑到"另一间房"的语境里。
     */
    private const val PORTHOLE_PROBE_STANDOFF_M = 0.5f

    private val WHITESPACE = Regex("\\s+")
}
