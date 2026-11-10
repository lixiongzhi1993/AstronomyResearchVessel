package com.spacetraveler.debug.command

import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.ThrottleTier
import com.spacetraveler.hud.HudPointerSource
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.pages.PortholePage
import java.util.Locale

/**
 * 一条可以在**运行时**下发的调试指令。
 *
 * ## 为什么需要它
 *
 * `debug/DebugSwitches.kt` 里的开关是编译期常量：改一次要重编 + 重装（本项目完整构建
 * 分钟级），而「摆位 → 看一眼 → 调参数再看一眼」这类验证每轮都要改好几个数值，
 * 于是验证被构建时间卡死。本指令由局域网调试通道（[DebugCommandServer]）下发，
 * 在**帧循环里**执行，不改包、不重启。
 *
 * ## 为什么指令是纯数据
 *
 * 本文件与 [DebugCommandParser] 不 import `android.*`、不 import PICO SDK，
 * 所以解析逻辑可以在 JVM 单测里逐条锁住。执行放在组合根 `PortholeEditorHost` ——
 * 只有它知道船位、档位与场景，别的模块没有写这些状态的资格（单一写者）。
 */
sealed interface DebugCommand {

    /**
     * 把飞船摆到**某颗行星近旁**，船头对着它。
     *
     * @param halfAngleDegrees 期望的**物理**半角（度）：船位由 `d = R / sinθ` 反解，
     *   所以这个数就是"行星在窗外有多大"。取 (0, 89.9]。
     * @param planetIndex 行星下标；`null` = 自动挑半长轴最大（最外侧）那颗
     */
    data class PlaceNearPlanet(
        val halfAngleDegrees: Double,
        val planetIndex: Int? = null,
    ) : DebugCommand

    /**
     * 把飞船摆到**中心天体正前方** [distanceAu] 处（到站视角：星球在窗中央）。
     *
     * @param distanceAu 观测距离（AU）：决定中心天体的物理张角
     */
    data class PlaceNearCenterBody(val distanceAu: Double) : DebugCommand

    /** 把飞船摆到**主星表面刷回高度**的正前方（复现"贴着脸看恒星"那一帧）。 */
    data object PlaceAtCenterBodySurface : DebugCommand

    /**
     * 把飞船摆到**到站位置**：主星在 +Z、距离按"主星半角 = [halfAngleDegrees]"反解。
     *
     * 与 [PlaceNearCenterBody] 的区别：这条会**写系内船位并进入超巡**，
     * 所以轨道弧、逃逸圈、行星球面代理全部按产品分支刷新；前者只挂天体层。
     *
     * @param halfAngleDegrees 到站时主星的显示半角（度）；产品到站值是 14°
     */
    data class PlaceAtArrival(val halfAngleDegrees: Double) : DebugCommand

    /**
     * 直接换档。
     *
     * 注意：档位状态机的真值仍在 `FlightSession`，这里走的是它的公开入口
     * （与 `SURFACE-GATE` 强制降档同一条），不会绕过"降档归零速度"等既有规则。
     */
    data class SetTier(val tier: ThrottleTier) : DebugCommand

    /**
     * 设置推力杆位置（`0..1`，本档速度目标）。
     *
     * 不用 `setThrottle`：那是油门**倍率**，与杆位是两个不同的量
     * （见 `FlightControl.setThrottleLever` 的注释）。调试要的是"杆推到哪"。
     */
    data class SetThrottleLever(val position: Float) : DebugCommand

    /**
     * 相对当前**天球**姿态转一个角度（船体局部轴）。
     *
     * 与飞行输入同一条数学路径（`A * fromLocalEuler(...)`），
     * 所以"正偏航 = 右转"的符号与操纵一致。
     *
     * 写的是 `A`（⇒ 只改 `R`，`Δ` 不动）：模型在房间里不转、窗外星空扫过去。
     * 这正是"转身看逃逸圈是否进圈"那条验收要走的路径（ADR-0015 §4.6）。
     *
     * @param yawDegrees 偏航（度），正 = 右转
     * @param pitchDegrees 俯仰（度），正 = 抬头
     * @param rollDegrees 翻滚（度），正 = 右翻滚
     */
    data class Turn(
        val yawDegrees: Float,
        val pitchDegrees: Float,
        val rollDegrees: Float = 0f,
    ) : DebugCommand

    /**
     * 把船头**绝对**对准某个已在窗外的东西。
     *
     * @param target 对准什么（见 [FaceTarget]）
     * @param bodyIndex 仅 [FaceTarget.BODY] 用：`arrivedBodies` 里的下标
     *   （0 = 中心天体，1 起是行星）；`null` = 第一颗行星
     */
    data class Face(
        val target: FaceTarget,
        val bodyIndex: Int? = null,
    ) : DebugCommand

    /** 打一行当前状态（档位 / 速度 / 船位 / 干扰 / 逃逸锥 / 天体数），不改任何东西。 */
    data object Status : DebugCommand

    /**
     * 收起 / 恢复**默认窗口容器**（房间里那张 2D 首页面板）。
     *
     * 截图取证时它是最大的干扰：面板悬在玩家正前方约 1.5 m，会把 Stage 的窗内观感挡掉
     * （KB 06 §7.2 同一现象）。所以给它一个运行期开关，不必为了拍一张干净的场景图重装包。
     */
    data class SetHomePanelVisible(val visible: Boolean) : DebugCommand

    /**
     * 收起 / 召唤**Stage 里的模拟平板**。
     *
     * 收起 = 把背板（含它下面挂着的 Compose 面板）搬到视野外的空处；
     * 不销毁实体 —— 面板一旦被摘掉，平台的 `attachments` 按 key 重建时机很难预测，
     * 而调试要的是"随时能收能放"。
     */
    data class SetTabletVisible(val visible: Boolean) : DebugCommand

    /** 模拟点平板主屏上的应用图标（或回主屏）。 */
    data class OpenTabletApp(val app: TabletAppTarget) : DebugCommand

    /**
     * 模拟在舷窗应用里切页。
     *
     * 与真实点击走同一个入口（[TabletShellState.showPortholePage]），
     * 所以"不在舷窗应用里时会忽略"这条规则也一起生效。
     */
    data class ShowTabletPage(val page: PortholePage) : DebugCommand

    /** 模拟按平板导航栏的「返回」（应用子页 → 概览 → 主屏）。 */
    data object TabletBack : DebugCommand

    /** 模拟按驾驶台上的红色「全停」（与点击同一条 `FlightControl.press(STOP)`）。 */
    data object TabletStop : DebugCommand

    /**
     * 模拟推平板上的轮盘 / 翻滚条（与界面同一条 `FlightControl.setAxis`）。
     *
     * @param axis 轴（见 [FlightAxis]）
     * @param value `-1..1`；超出会被夹紧
     */
    data class TabletAxis(val axis: FlightAxis, val value: Float) : DebugCommand

    /** 打一行平板状态（层级 / 页面 / 背板是否可见）。 */
    data object TabletStatus : DebugCommand

    /**
     * 整块显示 / 隐藏**虚拟信息面板**（HUD）。
     *
     * `show` 一律回到**展开态**并让出隐藏位；`hide` 是"整块不画"，
     * 用于拍干净的场景图。玩家日常用不到它 —— 日常是 [SetHudExpanded]（收成图标）。
     *
     * @param visible `true` = 展开并显示
     */
    data class SetHudVisible(val visible: Boolean) : DebugCommand

    /**
     * 展开 / 收起（只剩中间那个 3° 图标）。
     *
     * 收起态图标可以**注视图标 0.4 s 重新展开**，这条指令是不靠头动也能验证那条链路的入口。
     *
     * @param expanded `true` = 展开
     */
    data class SetHudExpanded(val expanded: Boolean) : DebugCommand

    /**
     * 直接设面板方位角（度，Stage 绝对方位：0 = 正前方、+90 = 右手边）。
     *
     * 与"注视野方位滑块"写的是同一个状态，所以这条指令可以用来验证滑块拖动的结果
     * （模拟器没有注视通道，KB C13）。
     *
     * @param degrees 方位角，钳到 ±180°
     */
    data class SetHudAzimuth(val degrees: Float) : DebugCommand

    /**
     * 临时改面板**仰角**（度，正 = 抬高面板）。
     *
     * ## 为什么产品固定 −8° 还要一条指令
     *
     * 模拟器给的头姿是水平直视，−8° 的仰角让水平视线从面板上边缘之上掠过
     * （实测差 4 cm）。注视链路（行命中 / 停留锁定 / 图标展开）就一条都验不到。
     * 这条指令把面板临时抬到水平视线能打中的位置，验完 `hud elevation -8` 复原。
     * **不持久**：重启应用回到 [com.spacetraveler.hud.HudPanelSpec.ELEVATION_DEGREES]。
     *
     * @param degrees 仰角（度），钳到 ±60°
     */
    data class SetHudElevation(val degrees: Float) : DebugCommand

    /** 翻转面板可见性（展开 ⇄ 收起为图标 ⇄ 整块隐藏，三态轮换）。 */
    data object HudToggle : DebugCommand

    /**
     * 选"谁在指"：自动 / 只认注视 / 只认手柄。
     *
     * 为什么需要：模拟器会给右手柄一个**静态占位位姿**（2026-11-04 实测），
     * 自动模式下手柄射线永远压过注视，注视链路（行星行停留、图标展开、抓球）在模拟器上
     * 就验不到了。`hud pointer gaze` 把射线挡掉，让注视回到默认通道。
     *
     * @param source 来源（见 [com.spacetraveler.hud.HudPointerSource]）
     */
    data class SetHudPointerSource(val source: HudPointerSource) : DebugCommand

    /**
     * 注入一条**假的手柄射线**（`hud ray <方位°> <仰角°>` / `hud ray off`，**调试用**）。
     *
     * ## 为什么需要
     *
     * 模拟器的右手柄是**静态占位位姿**（KB C37）：射线方位固定 ≈ +38°、仰角 −11.5°，
     * 鼠标 / 键盘都改不动它。于是"指着某个面板 / 图标"这件事在模拟器上**没法用手做**，
     * 收起态的图标（方位 0°、仰角 −20°）就永远指不到 —— 验不了"指向图标展开"。
     *
     * 这条指令让帧循环用一条任意方向的射线**替代**手柄射线（注视判定不受影响，
     * 输入与命中本来就拆开了）。它只改"谁在指"，不改命中逻辑，所以验的是真链路。
     *
     * @param azimuthDegrees 方位角（度，0 = Stage 正前方、+90 = 右手边）；`null` = 关掉注入
     * @param elevationDegrees 仰角（度，正 = 上）；[azimuthDegrees] 为 `null` 时忽略
     */
    data class SetHudRay(
        val azimuthDegrees: Float?,
        val elevationDegrees: Float?,
    ) : DebugCommand

    /**
     * 松开正在被拖动的中央球（`hud release`）。
     *
     * ## 为什么需要一条显式的调试出口
     *
     * 抓球是一条"会话"（抓住 → 拖动 → 放开），而放开的**产品手势**是扳机 / 松开握持。
     * 模拟器不给握持事件、扳机也没接注入通道，所以没有这条指令时，
     * 模拟器上被抓球粘住就只能发 `hud azimuth` 这种"副作用刚好会复位"的指令
     * （BUG-0022 的现场）。
     *
     * @see com.spacetraveler.hud.HudDeckHubGrab
     */
    data object ReleaseHudGrab : DebugCommand

    /** 打一行 HUD 状态（展开态 / 方位 / 注视命中 / 行星行 / 箭头数 / 最近一次内容）。 */
    data object HudStatus : DebugCommand

    /**
     * 设"目标可见范围"（`nav target visible <度>`，**半角**）。
     *
     * 与平板设置页写的是同一个状态（[com.spacetraveler.settings.NavSphereSettings]），
     * 所以这条指令验的是"可见区变大之后箭头真的消失了"这条链路，而不是另一份配置。
     *
     * @param halfAngleDegrees 目标可见半角（度），由设置对象吸附并钳制到 5.2–60
     */
    data class SetNavTargetVisibleRange(val halfAngleDegrees: Float) : DebugCommand

    /**
     * 开 / 关可见范围预览圆（`nav target preview on|off`）。
     *
     * 预览圆本来只在平板拖滑块时显示；模拟器上没法"按住滑块再看球面"
     * （截图与触摸是两条通道），所以给一个显式开关，让这条圆可以被单独截图取证。
     *
     * @param active `true` = 显示预览圆
     */
    data class SetNavTargetPreview(val active: Boolean) : DebugCommand

    /**
     * 设导航球半径（`nav radius <米>`）。
     *
     * 与平板设置页写的是同一个状态（[com.spacetraveler.settings.NavSphereSettings]），
     * 所以这条指令验的就是"改半径之后线看起来一样粗"这条链路，而不是另一份配置。
     *
     * @param radiusM 目标半径（米），由设置对象钳制到 0.5–6 m
     */
    data class SetNavSphereRadius(val radiusM: Float) : DebugCommand

    /**
     * 开 / 关导航球的**窗外侧镜像**（`nav portal <on|off>`）。
     *
     * ## 为什么需要这条
     *
     * "球面线条透过舷窗能看见"这件事**只能靠 A/B 判定**：房间侧的线条在墙外也会画
     * （真实墙皮不参与深度遮挡），所以截图里出现一条黄线并不能说明窗外侧生效了。
     * 关掉镜像再拍一张，两次的差异才是窗外侧那一份的贡献。
     *
     * @param enabled `true` = 允许在每扇舷窗的 Portal 世界里画同一颗球
     */
    data class SetNavPortalMirror(val enabled: Boolean) : DebugCommand

    /**
     * 显示 / 隐藏飞船标定物（`nav anchor show|hide`）。
     *
     * 隐藏时**同时不可抓**（负责人要求："只有显示状态下才能抓握"）——
     * 这条在组合根的抓握判据里落地，不在渲染层。
     *
     * @param visible `true` = 显示
     */
    data class SetNavAnchorVisible(val visible: Boolean) : DebugCommand

    /**
     * 把标定物摆到玩家正前方（`nav anchor place [前向米]`）。
     *
     * 摆位只改**位置**，不改姿态（姿态恒等于飞船姿态）。高度由默认摆位规则给出
     * （眼高下方 0.28 m），这样无需真机也能验"球心在模型上"。
     *
     * @param forwardM 前向距离（米）；`null` = 默认 0.8 m
     */
    data class PlaceNavAnchor(val forwardM: Float?) : DebugCommand

    /**
     * 直接设标定物的 Stage 坐标（`nav anchor pos <x> <y> <z>`）。
     *
     * 用于精确复现某个位置（例如"把它挪到侧面 1.5 m 看球面线条是否仍然朝船头"）。
     *
     * @param xM Stage `+X`（米，右）
     * @param yM Stage `+Y`（米，上）
     * @param zM Stage `+Z`（米，后；正前方是 −Z）
     */
    data class SetNavAnchorPosition(val xM: Float, val yM: Float, val zM: Float) : DebugCommand

    /**
     * 设**模型（标定物）在房间里**的姿态（`nav anchor rot <方位°> <俯仰°> <滚转°>`）。
     *
     * 三个角度就是 `nav status` 里报的 `模型Δ=` 那三个（方位 0 = 房间正前方、+90 = 右手边；
     * 俯仰正 = 抬头；滚转与飞行域的 roll 同号）。
     *
     * 2026-11-04（ADR-0015）起写的是 **`Δ`**（`FlightSession.setModelAttitude`）：
     * 模型与导航球准星会转，**窗外星空不动** —— 它是"抓握标定"的等价操作。
     * 想转船头看窗外，用 `turn`（写 `R`）。
     */
    data class SetNavAnchorRotation(
        val azimuthDegrees: Float,
        val pitchDegrees: Float,
        val rollDegrees: Float,
    ) : DebugCommand

    /**
     * 强制开始拖动标定物（`nav anchor grab`，**调试用**）。
     *
     * 模拟器的右手柄是静态占位位姿、也不派发握持事件（KB C37），没有这条入口
     * 就永远验不到 6DoF 拖动。抓到之后可用 `hud ray <方位> <仰角>` 注入新指向，
     * 逐步验证"换指向 → 模型跟着平移 + 旋转"。
     */
    data object GrabNavAnchor : DebugCommand

    /** 结束拖动并写回姿态（`nav anchor release`）；同时清掉调试握持覆盖。 */
    data object ReleaseNavAnchor : DebugCommand

    /**
     * 把准星对准一个 Stage 世界点（`nav aim <x> <y> <z>`）。
     *
     * ## 为什么需要这条
     *
     * "球面线条透过舷窗能看见"要靠 **A/B 截图**判定，而 A/B 的前提是准星**正好落在窗口里**。
     * 手算姿态角既慢又不准（准星在球面上，眼睛不在球心，差一个锚点偏移就有几度误差），
     * 所以这里直接解"让眼睛看到准星落在目标点方向上"的那条姿态。
     *
     * 解的是 `anchor + R·f` 与 `eye→target` 共线：
     * `f = (t·ŵ − (anchor − eye)) / R`，`t` 取二次方程的大根（球面远侧交点）。
     *
     * @param xM 目标点 Stage `+X`（米，右）
     * @param yM 目标点 Stage `+Y`（米，上）
     * @param zM 目标点 Stage `+Z`（米，后；正前方是 −Z）
     */
    data class AimNavReticleAtPoint(val xM: Float, val yM: Float, val zM: Float) : DebugCommand

    /**
     * 把准星对准**面积最大**舷窗的窗心（`nav aim window`）。
     *
     * 窗心取自 `PortholeScene.viewportSnapshot()`，与窗内画面用的是同一个视口，
     * 所以"对准窗心"就等于"准星出现在窗口正中"。多窗时取半宽×半高最大的那扇
     * （整墙风挡），避免 Map 插入序里的"第一扇"其实是观察小窗。
     */
    data object AimNavReticleAtWindow : DebugCommand

    /**
     * 把锚点模型船头对齐**面积最大**舷窗的窗外法线（`nav face window`）。
     *
     * 与 [AimNavReticleAtWindow] 不同：那里解的是"眼睛看准星落在窗心"；
     * 这里写的是 `Δ = facing(−normal)`，机头垂直穿出玻璃 —— 正对大舷窗看星尘用。
     * `模型偏离窗口` 仍是相对房间 −Z 的夹角，正对斜墙时可以非零，属正常。
     */
    data object FaceNavAnchorAtLargestWindow : DebugCommand

    /** 打一行导航球状态（半径 / 模型可见性 / 标定位置 / 船体三轴 / 逃逸圈 / 抓握）。 */
    data object NavStatus : DebugCommand

    /**
     * 打一行"舷窗从哪一侧看"（`porthole side`）。
     *
     * 真实贴墙舷窗在房间侧显示 Portal 星空、在背面显示透明玻璃；这条读数把
     * "判定成哪一侧 / 现在显示的是哪块面"变成可核对的文本，不必靠截图猜。
     */
    data object PortholeSideStatus : DebugCommand

    /**
     * 假设眼睛在**窗心沿法线偏移**某距离处，问每扇窗会判成哪一侧
     * （`porthole side back [米]` / `porthole side room [米]`）。
     *
     * 为什么需要它：模拟器的头位恒定在 `(0, 1.65, 0)` 且拖鼠标不改位置（KB C34），
     * 所以"走到墙外"这件事在模拟器上**做不到**。这条指令把假设眼位喂给与运行时
     * **同一个**判据函数（`viewedFromRoomSide`，含消抖），用真实窗面位姿算结论，
     * 于是"站到背面会不会换成玻璃"仍然可验，只是验的是判定而不是像素。
     *
     * 用"沿法线偏移"而不是绝对坐标：窗心在哪由房间扫描决定，每次都不一样，
     * 绝对坐标没法预置，偏移量可以。
     *
     * @param normalOffsetM 沿窗面法线的偏移（米）：**正 = 往房间里**，负 = 往房间外
     */
    data class PortholeSideProbe(val normalOffsetM: Float) : DebugCommand

    /**
     * 假设眼睛在某个绝对点，问每扇窗会判成哪一侧（`porthole side <x> <y> <z>`）。
     *
     * 给"我知道自己想去哪儿"的场合用（例如按 `porthole side` 读数里的窗心坐标手算一个点）。
     *
     * @param xM 假设眼位 Stage `+X`（米，右）
     * @param yM 假设眼位 Stage `+Y`（米，上）
     * @param zM 假设眼位 Stage `+Z`（米，后；正前方是 −Z）
     */
    data class PortholeSideProbeAt(val xM: Float, val yM: Float, val zM: Float) : DebugCommand

    /**
     * 强制所有舷窗按某一侧渲染（`porthole force <auto|room|back>`，**调试用**）。
     *
     * 模拟器的头位挪不动（KB C34），"走到墙外"这条分支在模拟器上永远走不到；
     * 这条指令直接跑那条分支（关 Portal + 窗面换玻璃材质），用日志与回读确认
     * "不再是黑片、Portal 已关闭、窗面换成了玻璃"。**它不能替代真机从墙外看进房间的验收。**
     *
     * @param fromRoom `true` = 一律按房间侧（Portal 星空）；`false` = 一律按背面（透明玻璃）；
     *   `null` = 恢复按眼位自动判定
     */
    data class ForcePortholeSide(val fromRoom: Boolean?) : DebugCommand

    /**
     * 打一行「活跃度分级」读数（`render tier status`）。
     *
     * 读数包含：判为活跃的夹角上限（半 FOV + R + 立体余量）、当前是强制档还是自动、
     * 每扇窗的档位与夹角。模拟器头位能拖鼠标改朝向（KB C34），所以转过头就能看到
     * C 档切换 —— 这是验证「视锥 + R 度外停渲染」**判定**的最直接手段。
     */
    data object RenderTierStatus : DebugCommand

    /**
     * 强制所有窗按某一档渲染（`render tier force <a|b|c|auto>`，**调试用**）。
     *
     * 为什么需要它：模拟器里窗的位置是房间扫描决定的，未必正好落在 69° 之外；
     * 强制 C 档让「关 Portal + 换玻璃 + 停星尘重烘 + 停跟眼」这条路径
     * 在模拟器上也能被真正跑一遍。它验的是**代码路径与读数**，
     * 不能替代真机上「转过头看不出跳变」的观感验收。
     *
     * @param tier 目标档位；`null` = 恢复按头朝向自动判
     */
    data class ForceWindowActivityTier(val tier: WindowActivityTier?) : DebugCommand

    /**
     * 让**下一帧**的眼位按"不可信"上报（`render trust drop`，**调试用**），或取消该设置
     * （`render trust ok`）。
     *
     * 为什么需要它：眼位不可信在模拟器上**造不出来** —— 模拟器的头姿一直有效，
     * 所以"单帧毛刺 → 分级停用 → 防抖恢复"这条路径只能靠人工注入。
     * 只作用于下一帧，正好复现真机上最坏的那种"偶发单帧丢失"：
     * 若防抖写反（恢复也立即生效），分级会在两帧内停用再启用，
     * 每次恢复都会重烘 6 份星尘；读数里能直接看到 `眼位=恢复防抖中` 这一段。
     *
     * 它验的是**代码路径与读数**，不能替代真机上"毛刺不引起可见闪动"的观感验收。
     */
    data object DropEyeTrustSample : DebugCommand

    /** 取消 [DropEyeTrustSample] 留下的单帧标记（`render trust ok`）。 */
    data object ClearEyeTrustDrop : DebugCommand

    /**
     * 打一行注视分区读数（`render gaze`）。
     *
     * 读数包含：注视分区开关 / 半角 / 是否拿到眼动数据 / **平滑后**的注视方向 /
     * 每扇窗的档位与夹角。方向与夹角同时给出来，才能分清"档位不对"是方向错还是阈值错。
     */
    data object RenderGazeStatus : DebugCommand

    /**
     * 打开 / 关闭注视分区（`render gaze on|off`，**调试用**）。
     *
     * 走的是平板设置的同一条写路径（`FoveationSettings`），不是旁路开关 ——
     * 这样"调试能改、界面不能改"这类两套状态的问题不会出现。
     *
     * @param enabled `true` = 按注视方向分 A/B 档
     */
    data class SetGazePartition(val enabled: Boolean) : DebugCommand

    /**
     * 改注视区半角（`render gaze <半角>`，**调试用**）。
     *
     * 半角 = 全角的一半（P/2）。改小 → B 档范围变大（更容易看到降档效果）；
     * 改大 → 接近"不做注视分区"。`FoveationSettings` 会吸附到 0.5° 网格并钳制。
     *
     * @param degrees 目标半角（度）
     */
    data class SetGazeHalfAngle(val degrees: Float) : DebugCommand

    /** 打一行舱内平行光读数（方向 / 强度 / 颜色 / 是否跟随恒星）。 */
    data object LightStatus : DebugCommand

    /**
     * 直接设舱内平行光的强度（`light intensity <0..200000>` / `light intensity auto`）。
     *
     * ## 为什么需要它
     *
     * 产品值来自 `SystemLightModel.intensityOf`（光度 / 距离），而"这盏灯到底多亮才像
     * 星光"只能靠看截图定。模拟器上每调一次都要重编重装的话，标定要花掉一小时；
     * 这条指令把标定变成"发一条、拍一张"。
     *
     * 单位是引擎的**物理级光度**，不是 0–1 的相对亮度（官方示例用 2000f 打光，
     * 本项目 1 AU 的产品值也是 3000）—— 详见 `SystemLightModel.MAX_INTENSITY` 的注释。
     *
     * @param intensity 强度（引擎光度单位）；`null` = 回到按光度 / 距离自动算
     */
    data class SetSystemLightIntensity(val intensity: Float?) : DebugCommand

    /**
     * 把平行光的方向固定到某个天球方向（`light dir <方位°> <仰角°>`），或恢复跟随恒星。
     *
     * 两个用途：
     * 1. 标定 `DirectionalLightComponent` 的**方向轴向**（局部 +Z 还是 −Z 是照射方向）：
     *    用 `light dir 0 0` 与 `light dir 180 0` 两张截图看窗框哪一侧变亮；
     * 2. 拍"有侧光"的舱内截图，验证 PBR 窗框/玻璃在真实光照下的观感。
     *
     * @param azimuthDegrees 方位角（度，0 = Stage 正前方、+90 = 右手边）；`null` = 跟随恒星
     * @param elevationDegrees 仰角（度，正 = 上）；[azimuthDegrees] 为 `null` 时忽略
     */
    data class SetSystemLightDirection(
        val azimuthDegrees: Float?,
        val elevationDegrees: Float?,
    ) : DebugCommand

    /**
     * 打一份**本进程资源读数**（`res`）。
     *
     * 为什么需要它：模拟器上 `dumpsys gfxinfo` 对空间应用是 0 帧 + 4950 ms（KB C43），
     * 宿主机侧只能拿到整机数字、分不清是不是应用吃的。这条读数来自应用内每秒一次的
     * `/proc` + `Debug.MemoryInfo` 采样，口径见 `debug/perf/ProcessResourceMonitor`：
     * CPU（单核 / 整机 + 热线程）、内存（PSS / RSS / 图形）、帧统计、GPU（有厂商节点时）。
     */
    data object ResourceStatus : DebugCommand

    /** 清空资源监视器的峰值与帧统计（`res reset`），从零开始统计一段新的负载。 */
    data object ResetResourcePeaks : DebugCommand
}

/**
 * 平板上能被"点"到的应用入口。
 *
 * 单独定义而不是直接复用 `TabletRoute`：那是界面层的状态对象，
 * 调试指令是纯数据（不 import Compose），两边各自演进、在组合根里映射一次。
 */
enum class TabletAppTarget {

    /** 主屏（应用图标网格）。 */
    HOME,

    /** 驾驶台（档位 / 推力杆 / 轮盘 / 全停）。 */
    FLIGHT,

    /** 导航（本系天体列表，点一行锁定）。 */
    NAVIGATION,

    /** 舷窗编辑应用。 */
    PORTHOLE,

    /** 系统设置（星空画质）。 */
    SETTINGS,
}

/**
 * [DebugCommand.Face] 可以对准的目标。
 *
 * 三个目标都换成"天球方向"之后再构造 `A`：`A·(−Z) = 该方向` ⇒ 目标落在**天球**正前方
 * （姿态 `aligning(FORWARD, 天球方向)`）。
 *
 * 注意它不等于"目标落在窗外正中"：窗内画面由 `R` 决定，`R·c = Δ·(−Z)`（ADR-0015 §2.5）。
 * 只有 `Δ = I` 时两者重合；抓握转过模型之后，"对准"与"落在窗心"就差一个 `Δ`。
 */
enum class FaceTarget {

    /** 本系中心天体（到站时的船头方向）。 */
    CENTER_BODY,

    /** 窗外天体列表里的一颗（0 = 中心天体，1 起是行星）。 */
    BODY,

    /** 逃逸锥轴：背离最近天体的方向。干扰范围外没有锥，退化为"背对主星"。 */
    ESCAPE_AXIS,
}

/**
 * 日志用的一行描述。
 *
 * 单独写而不依赖 `toString()`：`data class` 的默认输出带包名与全限定类名，
 * 日志里读不出来；指令又是按文本下发的，回显成同一种写法最省事。
 *
 * 数值一律 `Locale.US`：日志要能被脚本 grep（`%.2f` 在部分区域设置下会输出逗号小数点）。
 */
fun DebugCommand.describe(): String =
    when (this) {
        is DebugCommand.PlaceNearPlanet ->
            String.format(Locale.US, "planet 半角=%.2f° 行星球=%s", halfAngleDegrees, planetIndex)
        is DebugCommand.PlaceNearCenterBody ->
            String.format(Locale.US, "star 距离=%.5fAU", distanceAu)
        DebugCommand.PlaceAtCenterBodySurface -> "nearstar"
        is DebugCommand.PlaceAtArrival ->
            String.format(Locale.US, "arrival 主星半角=%.2f°", halfAngleDegrees)
        is DebugCommand.SetTier -> "tier ${tier.name}"
        is DebugCommand.SetThrottleLever ->
            String.format(Locale.US, "lever %.2f", position)
        is DebugCommand.Turn ->
            String.format(
                Locale.US,
                "turn 偏航=%.1f° 俯仰=%.1f° 翻滚=%.1f°",
                yawDegrees,
                pitchDegrees,
                rollDegrees,
            )
        is DebugCommand.Face -> "face ${target.name} 下标=$bodyIndex"
        DebugCommand.Status -> "status"
        is DebugCommand.SetHomePanelVisible -> "panel ${if (visible) "show" else "hide"}"
        is DebugCommand.SetTabletVisible -> "tablet ${if (visible) "show" else "hide"}"
        is DebugCommand.OpenTabletApp -> "tablet ${app.name.lowercase(Locale.US)}"
        is DebugCommand.ShowTabletPage ->
            "tablet page ${page.name.lowercase(Locale.US)}（${page.title}）"
        DebugCommand.TabletBack -> "tablet back"
        DebugCommand.TabletStop -> "tablet stop"
        is DebugCommand.TabletAxis ->
            String.format(Locale.US, "tablet axis ${axis.name}=%.2f", value)
        DebugCommand.TabletStatus -> "tablet status"
        is DebugCommand.SetHudVisible -> "hud ${if (visible) "show" else "hide"}"
        is DebugCommand.SetHudExpanded -> "hud ${if (expanded) "expand" else "collapse"}"
        is DebugCommand.SetHudAzimuth ->
            String.format(Locale.US, "hud azimuth %.0f", degrees)
        is DebugCommand.SetHudElevation ->
            String.format(Locale.US, "hud elevation %.0f", degrees)
        DebugCommand.HudToggle -> "hud toggle"
        is DebugCommand.SetHudPointerSource -> "hud pointer ${source.name.lowercase(Locale.US)}"
        is DebugCommand.SetHudRay ->
            if (azimuthDegrees == null) {
                "hud ray off"
            } else {
                String.format(
                    Locale.US,
                    "hud ray 方位=%.0f° 仰角=%.0f°",
                    azimuthDegrees,
                    elevationDegrees ?: 0f,
                )
            }
        DebugCommand.HudStatus -> "hud status"
        DebugCommand.ReleaseHudGrab -> "hud release"
        DebugCommand.NavStatus -> "nav status"
        is DebugCommand.SetNavSphereRadius ->
            String.format(Locale.US, "nav radius %.2fm", radiusM)
        is DebugCommand.SetNavTargetVisibleRange ->
            String.format(Locale.US, "nav target visible %.1f°", halfAngleDegrees)
        is DebugCommand.SetNavTargetPreview -> "nav target preview ${if (active) "on" else "off"}"
        is DebugCommand.SetNavPortalMirror -> "nav portal ${if (enabled) "on" else "off"}"
        is DebugCommand.SetNavAnchorVisible -> "nav anchor ${if (visible) "show" else "hide"}"
        is DebugCommand.PlaceNavAnchor ->
            String.format(Locale.US, "nav anchor place 前向=%s", forwardM?.let { "%.2fm".format(Locale.US, it) } ?: "默认")
        is DebugCommand.SetNavAnchorPosition ->
            String.format(Locale.US, "nav anchor pos (%.2f, %.2f, %.2f)", xM, yM, zM)
        is DebugCommand.SetNavAnchorRotation ->
            String.format(
                Locale.US,
                "nav anchor rot 方位=%.1f° 俯仰=%.1f° 滚转=%.1f°",
                azimuthDegrees,
                pitchDegrees,
                rollDegrees,
            )
        DebugCommand.GrabNavAnchor -> "nav anchor grab"
        DebugCommand.ReleaseNavAnchor -> "nav anchor release"
        is DebugCommand.AimNavReticleAtPoint ->
            String.format(Locale.US, "nav aim (%.2f, %.2f, %.2f)", xM, yM, zM)
        DebugCommand.AimNavReticleAtWindow -> "nav aim window"
        DebugCommand.FaceNavAnchorAtLargestWindow -> "nav face window"
        DebugCommand.PortholeSideStatus -> "porthole side"
        is DebugCommand.PortholeSideProbe ->
            "porthole side 沿法线 ${"%.2f".format(normalOffsetM)} m（正=房间内，负=房间外）"
        is DebugCommand.PortholeSideProbeAt ->
            String.format(Locale.US, "porthole side (%.2f, %.2f, %.2f)", xM, yM, zM)
        is DebugCommand.ForcePortholeSide ->
            "porthole force ${when (fromRoom) { true -> "room"; false -> "back"; null -> "auto" }}"
        DebugCommand.RenderTierStatus -> "render tier"
        is DebugCommand.ForceWindowActivityTier ->
            "render tier force ${tier?.name ?: "auto"}"
        DebugCommand.DropEyeTrustSample -> "render trust drop"
        DebugCommand.ClearEyeTrustDrop -> "render trust ok"
        DebugCommand.RenderGazeStatus -> "render gaze"
        is DebugCommand.SetGazePartition -> "render gaze ${if (enabled) "on" else "off"}"
        is DebugCommand.SetGazeHalfAngle -> String.format(Locale.US, "render gaze %.1f°", degrees)
        DebugCommand.LightStatus -> "light status"
        is DebugCommand.SetSystemLightIntensity ->
            intensity?.let { String.format(Locale.US, "light intensity %.2f", it) } ?: "light intensity auto"
        is DebugCommand.SetSystemLightDirection ->
            if (azimuthDegrees == null) {
                "light dir auto"
            } else {
                String.format(
                    Locale.US,
                    "light dir 方位=%.0f° 仰角=%.0f°",
                    azimuthDegrees,
                    elevationDegrees ?: 0f,
                )
            }
        DebugCommand.ResourceStatus -> "res"
        DebugCommand.ResetResourcePeaks -> "res reset"
    }
