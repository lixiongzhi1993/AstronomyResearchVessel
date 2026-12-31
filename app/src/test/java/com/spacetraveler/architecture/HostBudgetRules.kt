package com.spacetraveler.architecture

/**
 * **组合根 / 巨类的结构规模预算**（审查 R1 / R3，2026-12-05）。
 *
 * ## 为什么要有它
 *
 * 2026-12-05 的审查把 R1 定为 P0：`PortholeEditorHost` 当时 24 767 行 / 496 函数 /
 * 355 个可变字段 / 630 条 import / 33 个一级包，比 2026-11-21 的 14 268 行涨了 73.6%。
 * 审查同时建议"先别拆"（`R2` 的 19 包 SCC 还没解开，此刻拆只会把大文件变成 30 个互相
 * 调用的小文件）。两条结论合起来意味着：**这段时间里它只会上涨，而且涨的时候没人看见**。
 *
 * 实测印证了这一点：审查写完当天，同一个文件又长了 1 295 行（24 767 → 26 062）。
 * 所以先上闸，再拆：任何一次增长都必须是一次**可见的、带理由的**决定，而不是顺手的副作用。
 *
 * ## 量的是"责任面"，不是"文本长度"
 *
 * 只锁四个指标，全是"这个类又多承担了一件事"的证据，注释与换行改变不了它们：
 *
 * | 指标 | 含义 | 涨了说明什么 |
 * | --- | --- | --- |
 * | `importLines` | `import ` 行数 | 又多认识了一组模块（耦合面变宽） |
 * | `packages` | import 里出现的一级包数 | 又多伸进了一个领域（职责变宽） |
 * | `mutableFields` | 带可见性修饰符的 `var` | DI 容器又多了一个可写状态 |
 * | `functions` | `fun` 声明行数 | 又多了一段逻辑住在这里 |
 *
 * **不锁行数**：补一段注释、调一次换行都会让行数变，若把行数当硬闸，作者只会养成
 * "红一次就把数字改大"的习惯 —— 那正是这条闸要防的事。行数仍在失败信息里报出来，
 * 供人工判断"这次是加逻辑还是加注释"。
 *
 * ## 两个方向都会红（棘轮）
 *
 * - **涨**：超出登记值 → 红，要求"把这块搬进新文件"，或**显式**上调预算并写 `reason`。
 * - **跌**：低于登记值 → 红，要求把预算改成实测值（债务表不许过期）。
 *
 * 只许一方向会烂：只防涨，拆完之后数字会一直虚高，下一次涨 300 行就合法了。
 *
 * ## 怎么用
 *
 * 1. 搬完一段就把对应 [Budget.shape] 改成新实测值、更新 `measuredOn` 与 `nextSlice`。
 * 2. 真要加一件事，上调数字时在 `reason` 里写清"加的是什么、为什么不能放进新文件"。
 * 3. 文件改名 / 删除要同步这张表（测试会先判文件是否存在）。
 */
object HostBudgetRules {

    /**
     * 一份源码文件的结构规模，单位都是"条/个"，不含行数口径。
     *
     * @param importLines `import ` 开头的行数
     * @param mutableFields 带 `private` / `internal` / `protected` 的 `var` 声明数
     *   （局部变量不写修饰符，不会被计入）
     * @param functions `fun ` 声明行数（含 `override` / `suspend` / `inline` 等修饰符）
     * @param packages import 里 `com.spacetraveler.<x>` 的不同 `<x>` 个数（项目内一级包）
     */
    data class Shape(
        val importLines: Int,
        val mutableFields: Int,
        val functions: Int,
        val packages: Int,
    )

    /**
     * 一处预算。
     *
     * @param file 相对 `app/src/main/java/com/spacetraveler` 的路径
     * @param shape 当前允许的上限（同时也是下限：拆完必须下调）
     * @param reason 为什么允许它这么大 —— 这条会在失败信息里原样打印
     * @param measuredOn 这组数字的实测日期（写"上次调整"而不是"首次登记"）
     * @param nextSlice 下一刀准备摘哪一块 —— 让预算表本身承担拆分计划
     */
    data class Budget(
        val file: String,
        val shape: Shape,
        val reason: String,
        val measuredOn: String,
        val nextSlice: String,
    )

    /** 全部预算。新增巨类先登记一行，再动手写。 */
    val budgets: List<Budget> =
        listOf(
            Budget(
                file = "tablet/PortholeEditorHost.kt",
                shape = Shape(importLines = 670, mutableFields = 344, functions = 529, packages = 43),
                reason =
                    "2026-12-24 轨道几何移入 OrbitPreparation，组合根减少两条导入。" +
                    "2026-12-20 天图预烘共用请求入口。移除重复白闪排队标记，收紧一个可变字段。" +
                    "2026-12-19 舱内与地表共用 startForSampling，增加一条导入，删掉永久停采的 cabinHandUnavailable 字段。" +
                        "2026-12-18 修复 BUG-0412：+1 可变字段（pendingLockRestoreStop，草稿首站延迟补锁待办）" +
                        "+2 函数（lockRestoredTarget 读档锁定装回会话的共用入口、clearPendingLockRestore 清补锁待办）。" +
                        "它们要读 routeBook.draft / resolveStop、调用 registerChartGroupForLock 并持有组合根里" +
                        "与 pendingLockRestoreId 互斥的待办状态，搬进新类必须把这几份私有状态一起暴露出来；" +
                        "先显式记账，待 FlightSave 恢复路径整体收口时随读档补锁一并搬出。" +
                        "2026-12-18 长按 Home 重置视野接入舷窗重吸附，组合根只多认识 1 个几何入口（+1 导入）；编排走 lambda，不加成员函数。" +
                    "2026-12-18 平板和沉浸星图共享 SkySearchController，移除独立的数字输入状态与回调，收紧 1 个导入、3 个字段和 3 个函数。" +
                    "2026-12-16 航线存档和航点解析归入 RouteBook，距离采样归入 TargetProjection，收紧 3 个字段和 2 个函数。" +
                    "2026-12-16 开场预载与暂停保存共用组合根的模型装配、存档句柄，增加 2 个生命周期入口。移除旧首页控制，减少 1 个导入、1 个字段和 1 个函数。" +
                    "2026-12-15 HUD-4 共用跟手放置，收紧一条导入预算。" +
                    "2026-12-15 抽出演示时钟 ApproachDemoClock，收紧字段和导入预算。" +
                    "R1（P0）：组合根同时承担 8 个角色 —— DI 容器 / 帧调度 / 平台 ECS 适配 / " +
                        "存档迁移 / 手势分派 / 调试通道宿主 / 日志节流 / Stage 生命周期。" +
                        "2026-12-08 +1 import（`telescopeBlockedReason`）：望远镜装不上时由组合根" +
                        "把原因交给 hud-4 页脚，这是「谁在解释装配失败」的职责，领域包不反向依赖 HUD。" +
                        "2026-12-05 已把类体之后的 105 个文件级常量（-820 行）摘进 " +
                        "`PortholeEditorHostTuning.kt`，结构面未动。" +
                        "2026-12-05 晚 +1 import / +4 函数：BUG-0198 的团外深空链路由这四处收口" +
                        "（`chartPositionLyOf` 星图位置单一来源、`resolveRestoredVoidScene` / " +
                        "`applyRestoredVoidScene` 读档还原、`teardownSystemScene` 拆场共用）。" +
                        "它们都是「谁在装配世界层」的职责，搬不进领域包；`teardownSystemScene` 同时" +
                        "让 `showVoidExitOf` 少了 19 行内联状态清理（净 -15 行）。" +
                        "2026-12-05 再 +1 函数：`chartPositionLyOf` 拆成 `(session)` / `(location)` 两版 —— " +
                        "`FlightSession` 构造时只能用接层级的版本（那一刻 session 还没建好），" +
                        "而它要注入的正是这条查询本身（越界前问一次锚点）。" +
                        "2026-12-05 再 +1 函数：`voidAnchorOf` 把「星图位置 + 盘外半径 + 航向兜底」" +
                        "收成一处 —— 母星系的星图坐标就是原点，越界若不补半径就会写成「在银心」；" +
                        "调试越界与团跃迁退出两条入口共用它，避免两份半径口径。" +
                        "2026-12-06 +2 import / +1 字段 / +2 函数：`WarpExteriorLight` 的窗外光线补偿。" +
                        "补偿要在**换档那一帧**写一次深空亮度（`setDeepSkyBrightness` 会重建 2068 个" +
                        "天体的顶点色，不能每帧写），所以必须有一个「上次写过的档位」字段与一个写入函数；" +
                        "它们读的是飞行会话的档位与当前剖面 —— 前者只有组合根拿得到，后者是 `appliedSkyProfile`" +
                        "（同一个类里的私有状态）。领域层放不下，也不该为一次写入开新接口。" +
                        "2026-12-06 +11 import / +9 字段 / +2 函数 / +1 包：舱内交互升级。" +
                        "新包是 `placement`（放置类别 + OBB 体积碰撞），新字段/函数是" +
                        "`egressHatchRig` / `egressPromptRig` / `cabinHandSource` / `cabinFistHeld` / " +
                        "`cabinGestureTracker` 与 `advanceCabinEgress` / `sampleCabinHand`。" +
                        "它们都要读本类的 `content` / `scanToken` / `currentViewerPose` / " +
                        "`requestEgressToSurface`，这些只有组合根拿得到；硬拆成独立类需要把" +
                        "Stage 生命周期与扫描版本一起暴露，反而多一层反向依赖。" +
                        "**这笔债记在下面的 `nextSlice`**：`advanceCabinEgress` 整段随" +
                        "`CabinEgressController` 一起搬出时，这 5 个字段与 2 个函数一并离开本类。" +
                        "2026-12-06 再 +1 函数：把弹窗点击的命中结果收成 `clickedButton` 后，" +
                        "`when` 的两个分支不再各调一次 `prompt.hitTest`（同一次点击两次数值必须一致，" +
                        "分开调会在面板跟随头姿的那一帧判出两个答案）。" +
                        "2026-12-06 +1 字段：`debugCabinWalkForwardM`（`walk <米>` 的调试观察位位移）。" +
                        "模拟器头位挪不动，而圆盖触发判据是「眼睛到盖心 ≤ 0.45 m」，没有它就走不到盖上；" +
                        "它只改 `currentViewerPose()` 的眼位，圆盖距离与弹窗仍走产品判定。" +
                        "2026-12-06 再 +1 函数：把基准眼位抽成 `baseViewerPose()`，`currentViewerPose()` " +
                        "只在它上面叠加调试位移。圆盖**摆位**必须用基准眼位 —— 用带位移的位姿会让" +
                        "「圆盖默认位」随每次调试 walk 越放越远（实测冷启被放到玩家前 2.4 m，" +
                        "怎么走都站不上盖，弹窗永远不出现）；而距离/弹窗判定仍用带位移的位姿，走同一条产品判据。" +
                        "2026-12-06 再 +2 字段：系统默认点击手势（捏合）接进 HUD 点击通道。" +
                        "`cabinPinchHeld` 取捏合的**上升沿**（按住不放不许连点），" +
                        "`pendingHandClick` 把这一下**推后到下一帧帧首**注入 —— 舱内帧序是" +
                        "`出舱弹窗 → 座舱（采样手部）→ 四面板 HUD`，就地注入会被同一帧后跑的 " +
                        "`updateHud` 当成面板点击吃掉（模拟器实测：只有「捏合→注入」，没有「弹窗点击」）。" +
                        "两个都是**帧内时序**状态，只有组合根的帧循环拿得到，搬不进领域层。" +
                        "2026-12-06 +2 import / +2 函数 / +1 包：平板多媒体 app 的**入口**。" +
                        "新包是 `media`；两个函数是 `openMediaScreen()`（平板点图标 → " +
                        "`SpatialNavigator.openWindowContainer(id, tag)`，平台窗口语义只有组合根拿得到" +
                        "导航句柄）与 `mediaControlLine()`（`media` 调试指令的执行体：窗口级动作走导航句柄、" +
                        "播放级动作投给播放页）。领域侧的 `media/MediaDebugPort` 只管动作队列，它**不该**认识" +
                        "`SpatialNavigator`，否则领域层就得 import 平台 SDK（违反 `modular-decoupling`）。" +
                        "**这笔债记在 `nextSlice`**：`mediaControlLine` 与 `openMediaScreen` 可与" +
                        "`FrameContext` 同一刀搬进 `tablet/MediaWindowHost`，届时这 2 个函数一并离开。" +
                        "2026-12-07 +1 import / +1 包：**多媒体浏览器**（网页引擎 + 内置页 + 网络磁盘）的入口。" +
                        "`mediaControlLine` 只多了几条转发（`browser / nav / webplay / pixels / back / hub / home`），" +
                        "执行体全在 `browser/adapter/BrowserDebugHandle`；组合根只多认识一个 `browser` 包。" +
                        "包没有并进 `media`：按 `modular-decoupling` 该按能力切 —— `media` 是播放器（解码 / 投影 / " +
                        "沉浸 Stage），`browser` 是网页与流媒体目录，删掉任意一个另一边都还能编译。" +
                        "import 行没涨更多，是因为浏览器全部实现都在 `browser/` 内部，组合根只借这一个句柄。" +
                        "2026-12-07 再 +8 import / +1 函数 / +1 包：**逐模块性能分析**的落地。" +
                        "新包是 `debug`（此前组合根只在 `launch` 之外借 `debug.command`，本轮首次引入" +
                        "`debug/perf`）；6 条 import 是 `PerfModule` / `PerfModuleSwitches` / `PerfReport` / " +
                        "`SectionMeter` / `FrameBudgetMeter` / `ProcessResourceMonitor`，另 2 条是门闸" +
                        "内联用到的既有类型；+1 函数是 `setPerfModuleLine`。**为什么不能搬走**：模块闸必须" +
                        "嵌在帧循环**原位**（`ST/telescope` 这类切片要求「闸在最外层、切片仍计时」），" +
                        "而 `setPerfModuleLine` 要执行 `hud hide` / `sky cloud off` 这类**视觉指令**，" +
                        "只有组合根手里的导航句柄与命令通道能做。**这笔债记在 `nextSlice`**：" +
                        "`perf report / order / children` 的排版已在 `debug/perf/PerfReport.kt`，" +
                        "剩下的是这张 `when` 表，可随 `FrameContext` 一起搬进 `tablet/PerfConsoleHost`。" +
                        "2026-12-07 自适应调度落地：**import 与可变字段都没涨**（实测 658 / 369，与上一条相同）。" +
                        "组合根与调度器只有四处接触（发布上下文 / 星图节拍 / 超预算读数 / 两条调试指令），" +
                        "已全部收进 `tablet/AdaptiveFrameHost`：它持 `lastStarMapLocation` 这唯一一份记忆，" +
                        "其余转发给进程级 `FrameScheduler`。**为什么不是直调**：直调会带进 3 条 import 与" +
                        "1 个专属于星图的 `var`（本轮原本就是 +4 import / +1 字段，被 `HostBudgetTest` 拦下）；" +
                        "收成句柄后这四条判据可在 JVM 里单测（`AdaptiveFrameHostTest` 锁住「抵达帧必刷且" +
                        "不消耗节拍额度」），组合根只多 1 个 `val` 字段。" +
                        "2026-12-07 再 +1 import / +4 字段 / +3 函数：**程序化天图的后台注册**（帧数据解耦）。" +
                        "import 是 `frame/FrameDataGate`（判据纯函数）；4 个字段是 `proceduralSkyRegistered` / " +
                        "`proceduralSkyRegisteredKey` / `proceduralSkyRegisteredTicket` / `hostReleased`（" +
                        "「后台已建好、等主线程换绑」的那一张属于**本类持有的 GPU 资源**，与 " +
                        "`proceduralSkyTexture` 同生共死，放进别的类就要把「谁负责 close」拆成两处），" +
                        "3 个函数是 `ensureProceduralSkyRegistration` / `discardRegisteredProceduralSky` / " +
                        "`discardPendingProceduralSky`（后两个只被 `FrameDataGate` 的四条判据与 " +
                        "`closeProceduralSkyTexture` 调用，没有独立测试面）。" +
                        "**为什么不搬走**：注册结果的采纳判据是「窗外现在要的是哪一张」，" +
                        "而那个事实就是本类的 `proceduralSkyKey` / `appliedSkyProfile`；搬出去必须把这几个" +
                        "私有状态暴露成接口，比 5 个字段更贵。**这笔债记在 `nextSlice`**：天图层整体摘成 " +
                        "`PortholeSkyStack`（与 `PortholeSpace` 的天空层同一刀）时，这 4 个字段与 3 个函数一并离开。" +
                        "2026-12-07 **HUD 切换按钮 + 剑指手势 + 启动默认值**：实测 664 import / 374 字段 / " +
                        "527 函数 / 39 包。" +
                        "import 涨 5：`HandGestureClassifier` / `SwordSwipeEvent`（舱内手形与剑指事件）、" +
                        "`HudLaunchDefaults`（启动默认显示 + 自动跟随）、`UNIVERSE_STAGE_ID` / " +
                        "`MediaStageTransition`（媒体 Stage 归属修复）；`UNIVERSE_STAGE_ID` 是顶层常量，" +
                        "所以 `一级包` 实测 39。" +
                        "**字段只涨 1（`hudLaunchDefaultsApplied`，一次性闩）**：按钮的三件事（摆位 / 命中 / 贴图）" +
                        "落进 `hud/adapter/HudToggleChipRig`，帧内排帧与「抢点击」落进同包的 " +
                        "`tablet/HudChipController`，舱内剑指状态（时钟 + 判定 + 互斥）落进同包的 " +
                        "`tablet/CabinSwordGesture`；两个新类与组合根同包，**0 条 import、0 个可变字段**。" +
                        "这是按本闸的「涨之前先搬」做的：第一版把它们直接写在组合根里，实测 +7 import / " +
                        "+4 字段 / +3 函数，被 `HostBudgetTest` 拦下后改成句柄。" +
                        "+2 函数：`hudPointerCandidate`（按钮与四屏必须判**同一条**射线，各算一次会在手柄" +
                        "位姿抖动那一帧判出两个答案）与 `toggleHudFromChip`（按钮动作复用 " +
                        "`setHudPanelVisible`，不另写一份显隐真值）。" +
                        "2026-12-07 晚 **-3 import**（664 → 661）：沉浸播放的浮条 / 影院模式 / 调试后门" +
                        "全部落在 `media`、`browser` 两个句柄里，组合根一行 forward 就够；" +
                        "同时清掉四条早已不再使用的 import（`HudSnapshot` / `PlaneFrame` / " +
                        "`RealPortholeUniverse` / `ConsolePanelSpec`）。`media source` 的执行体从本类搬进 " +
                        "`browser/adapter/BrowserDebugHandle`：它调的是同一条 `requestPlayback`，" +
                        "组合根不需要再认识 `BrowserWindowOwner`。" +
                        "2026-12-07 晚 **+1 import / +1 包 / -1 函数**（662 / 526 / 40）：自绘 UI 接入" +
                        "**平台空间输入**（眼追 + 捏合 / 指尖戳 / 鼠标，见 `docs/design/interaction-standard.md`）。" +
                        "新包是 `interaction`（`SpatialSurface` / `SpatialClickRouter` / `ClickKind`），" +
                        "组合根只多借一个 `interaction/adapter/SpatialInputHub` —— 注册 / 悬停分发 / 点击路由" +
                        "全在句柄里，组合根只多一个 `val` 字段（`spatialInput`）与一个只读暴露 `spatialInputHub`，" +
                        "**一个可变字段都没涨**。这是按本闸的「涨之前先搬」做的：第一版把 `hoverAt` / `tapAt` " +
                        "两个函数与 `when (面 id)` 分发表直接写在组合根里（实测 +2 函数 / +2 import），" +
                        "被本闸拦下后抽成句柄 —— 同一份「落在哪块面上就喂给谁」地表 Stage 也在用，" +
                        "抽出去正好消掉两份。函数下降 1 是这一步的净效果（两个转发函数消失，" +
                        "注册点改用 lambda 传悬停入口）。**为什么这里确实需要接线**：舱内出舱弹窗与 " +
                        "HUD 切换按钮都是自绘面，不注册进平台路由，真机纯手势环境下永远收不到点击" +
                        "（2026-12-07 真机实测：系统侧 `pinch = 1` 连续出现，应用侧一次都没收到）。" +
                        "2026-12-07 深夜 **-1 函数**（526 → 525，import 662 / 字段 374 / 包 40 不变）：" +
                        "删除「开启 / 隐藏 HUD」切换按钮（用户需求：手势直接开关 HUD）。" +
                        "按钮的 `HudToggleChipRig` / `HudChipController` / `HudToggleChip` 三份文件整体删除，" +
                        "组合根随之少掉 `toggleHudFromChip`、`hudChip.advance` 的排帧与 status 拼接 ——" +
                        "剑指下滑 / 上滑直接调 `setHudPanelVisible`，不再需要「按钮抢扳机」那一层。" +
                        "数字只降不升，所以没有新的欠账，`nextSlice` 不变。" +
                        "2026-12-07 抓握规范落地 **+1 字段 / +1 函数**（662 / 375 / 526 / 40）：" +
                        "平板本体的**即时抓握**（用户需求：平板本体全部是即时抓握部位，抓握动作是握拳）。" +
                        "字段是本轮同一次改动里的 `cabinHandsFrame`（`private var` 单帧手部缓存，" +
                        "见 `sampleCabinHand`：一帧里座舱与望远镜各要一次手部，不缓存就会把剑指 / 捏合的" +
                        "边沿推进两次）；抓握本身的状态与手-板偏移量全在 `tabletGrab` 里 —— 它是 `val`，" +
                        "不计入可变字段口径。函数是 `advanceTabletGrab()`：它要读本类的 `tabletBackplate` " +
                        "平台实体与 `cabinFistHeld` / `sampleCabinHand()`，还要和 `advanceTabletSlide` 抢" +
                        "同一个 `TransformComponent`（抓住那一帧必须停掉滑动动画），这三样只有组合根拿得到。" +
                        "**这笔债记在 `nextSlice`**：平板整段（滑入动画 + 抓握 + 摆放存盘）可随 " +
                        "`FrameContext` 一起搬进 `tablet/TabletWindowHost`。" +
                        "2026-12-08 舷窗抓握 **+1 函数**（662 / 375 / 527 / 40）：R5.4 玻璃即时沿墙滑 / " +
                        "外边框自锁定取放（用户 2026-12-07）。状态机、命中几何、吸附判据、拖动位姿全部落在 " +
                        "同包的 `tablet/CabinPortholeGrab`（0 条 import、0 个可变字段 —— 它是 `val`），" +
                        "纯几何在 `window/render/PortholeGrabGeometry`（有 JVM 用例）。组合根只多 " +
                        "`advancePortholeGrab()`：它要复用 `sampleCabinHand()` 的单帧缓存与 `cabinFistHeld`，" +
                        "两者都是本类的帧内时序状态；自己再采一次手部会把剑指 / 捏合的边沿推进两次。" +
                        "2026-12-08 望远镜支架抓握 **+1 函数**（662 / 375 / 528 / 40）：R5.3 自锁定 3 s 搬动整台望远镜" +
                        "（用户 2026-12-07）。状态机、命中范围、落墙判定全部落在同包的 `tablet/CabinTelescopeGrab`" +
                        "（0 条 import、0 个可变字段 —— 它是 `val`）与纯函数 `telescope/adapter/TelescopeRelocation`" +
                        "（有 JVM 用例）；组合根只多 `advanceTelescopeGrab()`：它要复用 `sampleCabinHand()` 的" +
                        "单帧缓存与 `cabinFistHeld`，还要在重建挖孔时调本类的 `registerPortholeAperture`。" +
                        "`advanceTelescopeView` 里多一行 `isBusy()` 早退（同一只手不能既给支架充能、又被读成握筒）。" +
                        "2026-12-08 抓握键统一 **-2 字段**（662 / 373 / 528 / 40）：R5.2 把望远镜镜筒 / 支架屏" +
                        "并入**握拳**语义（用户 2026-12-07 抓握规范）。原来只有右手走分类器，左手退回" +
                        "`HandFrame.gripAmount >= 0.5`，而手部追踪里那个量是**捏合强度**（`pinchValue`），" +
                        "于是「左手捏一下」会被读成握拳去握镜筒。修法是把判据按来源收成一处 " +
                        "`interaction/GripKeySemantics`（手部追踪 / 调试注入只认握拳，手柄才读握持强度），" +
                        "每侧的握拳去抖搬进同包 `tablet/CabinFistKeys`（一个 `val` 句柄）。" +
                        "组合根因此少掉 `cabinFistHeld` / `cabinFistLogged` 两个 `var`，也不再多一个" +
                        "「左手握着没」的字段 —— 数字只降不升，`nextSlice` 不变。" +
                        "2026-12-08 家具整件抓握 **+2 import / +1 函数**（664 / 373 / 529 / 40）：" +
                        "R5.6 三维星图白桌 / 传送门门框的 3 s 自锁定搬动（用户 2026-12-07 抓握规范）。" +
                        "状态机在 `tablet/CabinFurnitureGrab`（0 条 import、0 个可变字段 —— 它是 `val`），" +
                        "两件家具各自落在自己的包（`starmap/adapter/StarMapTableGrab` / " +
                        "`portal/adapter/PortalFrameGrab`，实现 `interaction/FurnitureGrabPort`），" +
                        "组合根只多 2 条 import 与 `advanceFurnitureGrab()`：它必须复用 " +
                        "`sampleCabinHand()` 的单帧缓存与 `cabinFistKeys`（自己再采一次会把剑指 / 捏合" +
                        "的边沿推进两次，与 R5.4 / R5.3 同一条理由），落位写盘也要用本类的 `appContext`。" +
                        "2026-12-08 驾驶组件跟手放置 **+1 函数 / +0 import / +0 字段**（664 / 373 / 530 / 40）：" +
                        "R13 让 `COCKPIT_GEAR` 的虚影跟随右手前方 0.20 m、捏合上升沿当帧确认。" +
                        "状态机（捏合边沿 / 够得着 / 手前方向 / 降级读数节流）全在同包 `tablet/CockpitGearFollow`" +
                        "（0 条 import、0 个可变字段 —— 它是 `val` 句柄，且有 JVM 用例），组合根只多 " +
                        "`advanceCockpitGearPlacement()`：它要复用 `sampleCabinHand()` 的单帧缓存、" +
                        "`cabinFistKeys.primaryPinch` 与 `hudPlacementGhost`，还要在确认那一帧调本类的 " +
                        "`confirmHudPlacement()`（退出布置与写盘都在那里）。降级读数由 " +
                        "`CockpitGearFollow.consumeNoteLog()` 给，**没有**新增可写字段。" +
                        "2026-12-08 失败重试节流 **-2 字段 / +0 函数**（664 / 372 / 530 / 40，BUG-0312）：" +
                        "望远镜装不上时每帧重解一次（真机 4 分钟 22 795 行日志），根因是它的失败分支" +
                        "只写「下一帧重试」、没有节流；顺手把三件套已有的 `cockpitNextRetryNanos` 一并收口。" +
                        "两处「下次何时再试」的状态搬进同包 `tablet/InstallRetryGate`（一个可注入时钟的小类，" +
                        "有 JVM 用例 `InstallRetryGateTest`），组合根只多 2 个 `val` 句柄、少 2 个 `var`。" +
                        "2026-12-08 无墙态自愈 **+1 函数 / +0 字段**（665 / 372 / 531 / 40，BUG-0313）：" +
                        "房间扫描只在启动时跑一次，开局只扫到门扇（`DOOR`）时相位定死 `NO_WALL`，" +
                        "组合根不建飞行会话 ⇒ `advanceFlight` 整段不跑 ⇒ HUD 无内容 / 手部采样不启动 / " +
                        "平板抓握判定停摆（玩家看到的正是「平板抓不动 + HUD 唤不出」）。修法两条：" +
                        "① 降级判据从「网格有没有墙」改成「有没有**能承载**的墙」（`RoomScan.hasHostableWall`，" +
                        "在适配层，不进本类）；② 无墙态按退避自动重扫。②的节拍器（退避 / 次数 / 只在 READY 清零）" +
                        "搬进同包 `tablet/RoomScanSelfHeal`（可注入时钟、有 JVM 用例），组合根只多 " +
                        "`tickRoomScanSelfHeal()` —— 它要读本类的 `roomScanStatus` / `usingDemoRoom` 并调 " +
                        "`retryRoomScan()`，且**必须挂在 `UniverseStage` 帧循环**（`flight == null` 时 " +
                        "`advanceFlight` 不跑，正是要自愈的那个状态），所以不能搬进领域层。" +
                        "2026-12-08 锚点模型自锁定抓握 **+1 import**（666 / 372 / 531 / 40，用户 2026-12-08）：" +
                        "锚点模型可见时属于**自锁定**握持（握拳 3 s），**不可见则不可操作**；抓住后跟手平移，" +
                        "并跟手腕转（1° 步进）。状态机与位姿算法全在 `navsphere/NavAnchorHandGrab`" +
                        "（0 条 import、0 个可变字段 —— 它是 `val` 句柄，有 JVM 用例 `NavAnchorHandGrabTest`），" +
                        "组合根只多 `NavAnchorHandGrab` 这一条 import，以及 `updateNavSphere` 里的三行转发" +
                        "（抓住时写回飞行会话姿态 / 松手放回 / 状态行）。为什么不搬进 `NavSphereRig`：" +
                        "写回姿态要动本类的 `flight` 会话与锚点位姿，那是组合根的单一写者；" +
                        "模拟器取证用的 `CabinHandProbe` 与组合根同包，0 条 import、0 个可变字段。" +
                        "2026-12-08 天体音乐播放器 **+1 import / +1 函数 / +1 包**（667 / 372 / 532 / 41，" +
                        "用户 2026-12-08 需求 1–9）：新包 `musicbox`（天体收藏 / 唱片封装 / 唱片机行星系）。" +
                        "import 是 `MusicBoxSystem` 这一条；函数是 `musicBoxLine`（`music` 调试指令的执行体：" +
                        "`summon` / `dismiss` / `demo` / `play` / `stop` / `info` / `orbits` / `rings`）。" +
                        "**为什么只留这两个接触点**：唱片机的全部实体、材质、轨道切片、贴图烘焙都在 " +
                        "`musicbox/adapter/*` 里，组合根只负责「帧循环里 advance 一次」与「调试指令转发一行」，" +
                        "它必须拿到本类的帧节拍与命令通道，那是组合根的单一职责，搬不进领域包。" +
                        "领域侧（`musicbox/body` / `musicbox/orbit`）全部是纯函数且不该 import SDK。" +
                        "**这笔债记在 `nextSlice`**：`musicBoxLine` 可随 `FrameContext` 一起搬进 " +
                        "`tablet/MusicBoxHost`。" +
                        "2026-12-09 **-1 函数 / -4 可变字段**（667 / 372 / 531 / 41，BUG-0307 眼手协同）：" +
                        "眼追 → 悬停射线的合成链（起点选择 R4 / 方向稳定 R5 / 退化边沿与读数节流）" +
                        "整块搬进同包 `tablet/HudGazePipeline.kt` + `tablet/HudEyeTrace`，组合根只留两个 " +
                        "`val` 句柄；同时删掉本类里被它取代的两个私有拼串函数（`buildHudEyeTrace` / " +
                        "`hudEyeTraceKeyOf`）与 8 条只为它们存在的 import。数字下降，不是上调。" +
                        "2026-12-09 **+0 import / +0 函数 / +0 字段**（667 / 372 / 531 / 41，抓握仲裁影子层）：" +
                        "跨模块抓握仲裁的第一版把「6 个模块取候选 + 探针推进」直接写在组合根里" +
                        "（实测 +1 import / +1 函数，被本闸拦下）；收进同包 `tablet/GrabArbitrationHost` 后" +
                        "组合根只剩一个 `val` 与帧循环里一处调用（`ST/grabArbitration`），" +
                        "`GrabOffer` 那条 import 也随之消失 —— 与 `AdaptiveFrameHost` / `SpatialInputHub` 同一种做法。" +
                        "2026-12-09 **+1 函数（531 → 532）**：`deployRecordPlayer`（HUD 物品栏「唱片机」的放出 / 收回）。" +
                        "它要读本类的 `hudDeployedItems`（收回时把物品状态一起清掉）与 `currentViewerPose()`（召唤点用当前眼位，" +
                        "调试 walk 的位移也算在内），这两样都是组合根的单一状态；`MusicBoxSystem.summon(eye, forward)` 只负责摆实体。" +
                        "搬进 `MusicBoxSystem` 就得把物品栏与眼位反向注入领域层 —— 正是 `modular-decoupling` 禁止的方向。" +
                        "**这笔债记在 `nextSlice`**：`deployRecordPlayer` 可随 `FrameContext` 与 `musicBoxLine` 一起搬进 `tablet/MusicBoxHost`。" +
                        "2026-12-09 **+1 import**（667 → 668，导航球逃逸圈贴地口径）：" +
                        "`navSphereSkyRotation` 让导航球上「宇宙方位」的两层（逃逸圈 / 目标光点）" +
                        "与窗外星空层同基。贴地带窗外已换成 `GroundSkyOrientation` 的 `R_ground`，" +
                        "旧代码直接喂飞行姿态 `R`，船上仰时圈心从当地天顶甩到地平线以下 ——" +
                        "用户 2026-12-09 报的「逃逸圈画反了、朝向地面」正是它。" +
                        "判据抽成 `navsphere/NavSphereRenderState.kt` 的纯函数（有 JVM 用例），" +
                        "组合根只多这一条 import 与三行实参；字段 / 函数 / 包都没涨，" +
                        "`ring status` 同时打印新旧两个口径的点积（旧口径那一列就是缺陷形态的量化证据）。" +
                        "2026-12-09 **-2 可变字段 / -1 import**（实测回到 669 / 372 / 532 / 41，逃逸圈两套基的记忆收口）：" +
                        "`lastEscapeRingWorldAxisStage` / `lastNavEscapeRingAxisSky` 两个 `var` 搬进同包 " +
                        "`tablet/EscapeRingAxisMemo`（0 条 import 的 `val` 句柄）；" +
                        "`escapeAxisInSky` 挂到 `NavSphereRenderState` 的伴生对象上，组合根不再为它单开一条 import。 " +
                        "数字只降不升，`nextSlice` 不变。" +
                        "2026-12-09 **+1 import**（668 → 669，任务 O1 收藏入口）：`NearbyBodyRef`。" +
                        "宿主每帧挑「离地最低的行星 / 卫星」并通过 `MusicBoxSystem.updateNearbyBody` 喂给唱片工作室；" +
                        "「够不够近」的判据只有 `musicbox/CollectRules` 一份（宿主不重复写阈值），" +
                        "所以这里只多一个身份类型（引用 = 行星下标 / 卫星名），可变字段 / 函数 / 包都没涨。" +
                        "档案装配（半径 / 种子 / 外观 → `BodyDescriptor`）全在 `musicbox/adapter/NearbyCollectTarget.kt`，" +
                        "组合根既不认识 `PlanetLanding` 也不认识外观配方。" +
                        "2026-12-09 **+1 import / +1 字段 / +1 函数**（实测 670 / 373 / 533 / 41，BUG-0328 §11 追踪空间换算）：" +
                        "import 是 `interaction/adapter/StageToContentFrame`；字段是 `stageFrame`（`private var`）；" +
                        "函数是 `contentControllerPoses()`。**为什么必须住在组合根**：换算锚点是一个挂在" +
                        "`SpatialViewContent` 下的空实体，而容器只有 `bindContent` 拿得到 —— 容器被换掉（Stage 重建）" +
                        "时旧的锚点实体随之失效，所以它必须与 `content` 同生共死，不能是构造期就能定下的 `val`。" +
                        "`contentControllerPoses` 是「手柄位姿进抓握判定前换一次」的唯一入口，它要读同一个 `stageFrame`。" +
                        "换算逻辑本身（锚点、有效性闸、1 s 诊断读数、开关）全在新文件里，组合根只多这三处接触点。" +
                        "2026-12-09 **+2 import**（670 → 672，实体摇杆模型按模式偏折）：" +
                        "`CockpitStickMapping` / `CockpitStickChannels`。用户报「滚转模式只有前后、横移模式杆僵死」，" +
                        "根因是模型只吃 `pitch` / `yaw` 两路 —— 滚转模式偏航恒 0、横移模式两路全 0。" +
                        "修正后模型按**当前模式**读最终飞行轴，而这两个事实（`step.visual.mode` 与 `FlightControl` 的轴值）" +
                        "都只有组合根拿得到：模式来自本类的帧内编排结果，轴值来自本类持有的 `flight` 会话。" +
                        "映射本身是纯函数（`cockpit/CockpitStickMapping`，有 JVM 用例），组合根只多这一次构造调用；" +
                        "可变字段 / 函数 / 包都没涨。**这笔债记在 `nextSlice`**：它与 `advanceCockpit` 整段一起" +
                        "搬进座舱帧宿主时一并离开。" +
                        "2026-12-09 **+1 import**（672 → 673，平板转向轮盘按模式接轴）：" +
                        "`CockpitStickMode`。滚转模式的语义是「转向轮盘保留俯仰、左右轴换成滚转」" +
                        "（用户 2026-12-09 第 1 条原话），而模式的唯一写者在座舱帧内编排" +
                        "（`CockpitControlDeck`），平板界面读不到它 —— 组合根每帧镜像一次" +
                        "（`cockpitStickMode`，与 `telemetry` 同一种公开 `var` + `private set`，不计入可变字段）、" +
                        "界面只读，单写者不变。写同值不触发重组，只有切模式那帧才重建面板。" +
                        "映射本身仍是纯函数（`rotatePadChannels`，有 JVM 用例）。" +
                        "2026-12-09 **+1 import / +0 字段 / +0 函数**（673 → 674，飞行轴来源仲裁）：" +
                        "`FlightAxisSource`。审查 R1/R2 的修法：实体杆、平板轮盘、平板滑条、自动驾驶、调试" +
                        "各持一份意图，按优先级合成；手松开 / 收起驾驶组件时**让出**（而不是写 0）。" +
                        "写入与让出成对，收在同包 `tablet/CockpitStickAxes`（`val` 句柄，不占可变字段；" +
                        "有 JVM 用例）—— 第一版把 `stickAxesHeld` 字段与 `releaseStickAxes` 函数直接写在组合根里，" +
                        "被本闸拦下（+1 import / +1 字段 / +1 函数）后改成句柄。剩下的这条 import 消不掉：" +
                        "组合根自己有 5 处要指名来源（每帧清自动驾驶、调试摆位、`tablet axis` 调试通道、" +
                        "两条姿态指令），都是「谁在编排本帧输入」的职责，领域包拿不到帧节拍。" +
                        "2026-12-10 **+2 import / -3 可变字段 / -1 函数**（实测 672 / 370 / 532 / 41，" +
                        "需求第 1–4 条：抖动与音效同一时间窗）：import 是 `CockpitShakeHost` / `ShakeEvent`；" +
                        "两轮重构把「上一帧相位 / 速度 / pending」这 5 个 `var` 与「事件 → 配方 → `SHAKE:` 日志」" +
                        "的映射全部搬进同包 `tablet/CockpitShakeHost`（纯边沿判定，有 JVM 用例），" +
                        "组合根只留 `val cockpitShake` / `val cockpitShakeHost` 与帧循环里一次 `update` + " +
                        "一次 `applyEvents`。抖动配方与音效判定共用 `isStartStopCrossing` 这一条边沿，" +
                        "所以两边的时间窗不会再各自漂移（这正是用户报的「抖了却没声音」）。" +
                        "2026-12-10 **-2 import**（实测 670 / 370 / 532 / 41，舷窗重铺与后舷窗）：" +
                        "用户 2026-12-10 报「舷窗未贴合墙壁」，并要求默认带前后舷窗" +
                        "（同日晚些时候改口为「前方 + 左右，不要后舷窗」，`installRearWallViewport` 已删除）。默认布置" +
                        "（前墙整墙窗 → 左右侧舷窗 → 调试五向窗）本可以写在组合根的默认分支里，" +
                        "但那是「按房间几何摆几扇窗」的领域决策，不需要帧节拍 / Stage 句柄，所以整段搬进" +
                        "`window/demo/DefaultPortholeLayout.kt`：组合根只多 1 条 import" +
                        "（`installDefaultPortholes`），同时少掉 3 条直接调 `installMarkedWallViewport` / " +
                        "`installFlightViewport` / `installObservationPortholes` 的 import，" +
                        "净 -2；新增的若干函数全部落在新文件里，可变字段 / 包都没涨。" +
                        "2026-12-10 **+6 import / +0 可变字段 / 0 函数**（实测 676 / 370 / 532 / 41，" +
                        "行星表面 GPU 预热方案入库 + 一次恢复事故）：import 全是**此前已在工作树里**的接线 —— " +
                        "`StageToContentFrame`（BUG-0328 §11 追踪空间换算）、`CockpitStickMapping` / " +
                        "`CockpitStickChannels` / `CockpitStickMode`（实体摇杆按模式偏折 + 平板轮盘镜像）、" +
                        "`FlightAxisSource`（飞行轴来源仲裁）、`ShaderCompileLadder`（着色器编译阶梯探针）、" +
                        "`installDefaultPortholes` / `staleAutoWindows`（舷窗重铺，BUG-0279 根因 D）。" +
                        "可变字段**一个没涨**：`stageFrame` 补进了恢复事故丢掉的那一个，同时删掉上一版抖动判定遗留的 " +
                        "`previousForwardSpeedKmPerSecond` / `pendingArrivalShake` / `lastShakenTransition` " +
                        "三个无人引用的 `var`（连同 `isStartStopCrossing` 那条 import）—— 它们已整段搬进 " +
                        "`CockpitShakeHost`。本轮新增的预热判定**没有**在这里加函数：三条判据（行星系内 / 锁星体 / " +
                        "准星 ≤5.2°）与双目标顺序全在 `surface/gpu/SurfaceWarmupTrigger`（纯函数 + JVM 用例），" +
                        "宿主是同包 `SurfaceWarmupHost`（0 import、0 可变字段），组合根只多一个 `val`。" +
                        "这是第二次被本闸拦下后改成句柄（第一次是 `stickAxes`）—— 数字外的手写逻辑一律先问" +
                        "「能不能搬进同包的 `val` 句柄」。" +
                        "2026-12-10 **+1 函数**（实测 676 / 370 / 533 / 41，设计 §6.5 槽位池预热）：" +
                        "`terrainRigOrCreate` 把原本内联在 `advanceTerrainBand` 里的 rig 装配抽出来 —— " +
                        "预热（`ST/terrainPrewarm`，系内巡航第一帧）与贴地带装配（预装配带）必须共用**同一份** rig，" +
                        "两个 rig 等于两套槽位、建两遍。装配要用本类的 `content` / `space.sharedUniverseWorldRoot()` / " +
                        "`DebugSwitches.terrainPath` / `terrainHorizonSource()` / `terrainSurfaceRigBuildScope`，" +
                        "全是组合根的单一状态与生命周期（世界重建时还得重新挂 `terrainRoot`），搬进领域包就要把这些" +
                        "反向暴露成接口。预热的闸门与调用直接写在帧循环里（不另开函数）；建槽逻辑本身落在 " +
                        "`surface/TerrainSlotPlaceholder`（纯函数 + JVM 用例）与 `TerrainSurfaceRig.prewarmSlots()`，" +
                        "可变字段 / import / 包都没涨。" +
                        "2026-12-10 **+3 import / +1 可变字段 / +0 函数**（实测 679 / 371 / 533 / 41，" +
                        "BUG-0355 红移水幕重建：1 维色表 + 预算闸 + 两片交替）：import 是 `DopplerColorTable`" +
                        "（1 维色表）、`FrameBudgetGate`（预算闸）、`kotlin.concurrent.thread`（帧外建表）。" +
                        "可变字段是 `shearCurtainFrontCurrent` / `shearCurtainRearBuilt`（两片交替重建的记忆），" +
                        "同时删掉被闸取代的 `shearCurtainSinceRebuild`，净 +1。" +
                        "**为什么必须在这里**：交替重建与「后片未建则下一帧补齐」都是**帧内时序**判断，" +
                        "只有帧循环拿得到（`advanceRedshiftCurtain` 本来就住在这里）；色表预热要抢在第一次" +
                        "跃迁之前、且不能在主线程付那 30 ms，所以放在本类 `init` 的一个 daemon 线程里。" +
                        "建表算法、闸的判据、半片几何全在领域包（各有 JVM 用例），组合根只多三处接线。" +
                        "2026-12-10 **+0 import / -1 可变字段**（实测 679 / 369 / 533 / 41，" +
                        "两片交替游标收成 `WarpRedshiftCurtain.HalfTurn`）：上一笔把方向写在组合根的两个布尔" +
                        "里，方向写反（后片永不刷新 + 闸门被每帧强制放行，实测重建覆盖 81% 帧）。" +
                        "游标搬进领域对象后，方向与「后片是否补齐」由 `HalfTurn` 一处决定、有 JVM 用例锁" +
                        "（`WarpRedshiftCurtainTest` 的三条 `交替/补齐/复位`），组合根只剩调用。" +
                        "2026-12-11 **+1 import**（实测 680 / 368 / 532 / 41，BUG-0360 大气两层交接）：" +
                        "`AtmosphereLayerFade`。旧实现是在 100 km 上把四层大气装饰一刀切掉（常量已删），" +
                        "下降穿过那条线时窗内从「没有大气的硬边球」跳到「整片蓝」；现在眼心穹顶按曲线" +
                        "淡到 0、体心临边光晕同步淡到 1，两者之和恒为 1。曲线与两端判据是纯函数（有 JVM 用例），" +
                        "但**本帧强度**必须由组合根算：它同时喂给穹顶（`showSkyDome`）、云穹顶、云团、空气透视" +
                        "四个 `show*` 调用，而那四个调用本来就住在这里。领域包拿不到「本帧画哪几层」这件事。" +
                        "2026-12-11 **+1 import（实测 681 / 368 / 532 / 41，载具照明灯）**：`ShipLamp`。" +
                        "贴地夜里地形全黑（用户 2026-12-11 报），灯要按「飞船位置 + 照射方向 + 增益」写进" +
                        "**顶点色**与 GPU 片元路径的同一组参数；三者的唯一来源是飞行会话与 `DebugSwitches`，" +
                        "而两者只有组合根拿得到。灯的光轴 / 半角 / 增益判定在领域包（`surface/ShipLamp`，" +
                        "有 JVM 用例），组合根只多这一条 import 与一次调用。" +
                        "同轮 `terrain edges on|off`（块边界线框带）**没有**新 import：它只多一个 `when` 分支" +
                        "与一个 `DebugSwitches` 读取，重建入口复用 `TerrainSurfaceRig.rebuildAllChunks()`。" +
                        "2026-12-11 **+1 import / +1 函数 / +1 包**（实测 682 / 368 / 533 / 42，" +
                        "宠物蜂鸟 + 商城接线，需求 2026-12-11）：新包是 `companion`（饥饿 / 指令解析 / " +
                        "平面吸附 / 飞行姿态全是纯函数，有 JVM 用例）。import 是 `CompanionSystem`；函数是 " +
                        "`birdLine`（`bird` 调试指令的执行体，与 `musicBoxLine` 同一形态）。" +
                        "**为什么只留这两个接触点**：蜂鸟的实体、GLB 加载、采蜜结算、航点巡视全在 " +
                        "`companion/adapter/CompanionSystem`，组合根只做「帧循环里喂一次眼位 + 推进」" +
                        "与「调试指令转发一行」—— 帧节拍和眼位只有组合根拿得到。商城那一侧走 " +
                        "`tablet/StoreHost` 的既有注入（三个 lambda），**没有**新增字段。" +
                        "**这笔债记在 `nextSlice`**：`birdLine` 与 companion 的 advance 调用可随 " +
                        "`FrameContext` 一起搬进 `tablet/CompanionHost`。" +
                        "2026-12-11 **-1 可变字段 / -0 函数 / -0 import**（实测 682 / 367 / 533 / 42，传送出口换资产）：" +
                        "GLB 的异步加载（作用域 / 正在加载 / 本次停靠已尝试）与抓握端口工厂搬进同包 " +
                        "`tablet/EgressPadHost.kt` —— 这些状态是「一次加载的进行时」，与帧节拍 / Stage " +
                        "生命周期无关，按「涨之前先搬」处理；组合根只多一个 `val`。" +
                        "2026-12-11 **+9 import / +0 字段 / +0 函数 / +1 包**（实测 691 / 367 / 533 / 43，" +
                        "眼追 → 指向射线 + 远景皮肤图集）：9 条 import = `gaze` 3 条（`GazePipeline` / " +
                        "`GazeResult` / `EyeTrackingSource`）+ `hud` 6 条（`HudEyeTrace` / `HudNearestPanel` / " +
                        "`buildHudEyeTraceLine` / `hudEyeTraceKeyOf` / `hudNearestPanel` / `toHudPointer`）；" +
                        "新包只有 `gaze`（`hud` 早就在册）。**为什么必须在这里**：眼追样本要按帧喂进 HUD 的" +
                        "「谁在指」通道，而帧节拍、HUD 显隐与平台 `SpatialViewContent` 的眼追句柄只有组合根" +
                        "拿得到；合成链、稳定器、起点选择全在 `gaze/`（有 JVM 用例），组合根只多两处调用。" +
                        "可变字段没涨：眼追缓存的节流器是 `hud/HudEyeTrace` 的 `val` 句柄。" +
                        "**这笔债记在 `nextSlice`**：眼追这两处接触点可随 `FrameContext` 搬进 `tablet/GazeHost`。" +
                        "2026-12-12 **+2 import / +1 函数**（实测 693 / 367 / 534 / 43，CDLOD 着色器基准探针）：" +
                        "import 是 `debug/probe/surface/CdlodShaderBench` 与 `debug/command/CdlodBenchMode`；函数是 " +
                        "`cdlodShaderBenchLine`（`cdlod` 调试指令执行体，与 `musicBoxLine` / `birdLine` 同一形态）。" +
                        "基准探针本身（烘焙 / 采样 / 计时）全在 `debug/probe/surface/CdlodShaderBench.kt`（纯函数，有 JVM 用例），" +
                        "组合根只做「调试指令转发 + 帧节拍喂参」两件事 —— 帧节拍与命令通道只有组合根拿得到。" +
                        "**这笔债记在 `nextSlice`**：`cdlodShaderBenchLine` 可随 `FrameContext` 一起搬进 `tablet/CdlodHost`。" +
                        "2026-12-12 **+1 import**（实测 694 / 367 / 534 / 43，BUG-0375 复现第 2 次修）：`AttitudeFrame`。" +
                        "姿态口径从「用 `terrainSurfaceRigBodyLabel != null` 反推」改成 `FlightState.attitudeFrame` 显式状态" +
                        "（与 `A` 同一次原子更新），组合根要在 `headingFrame` 判定 / 贴地摆位 / 摆平段 / `surface attitude` " +
                        "四处指名 `AttitudeFrame`。枚举本体与字段都在 `flight` 包（不进本类），组合根只多这一条 import。" +
                        "详见 `docs/bugs/BUG-0375` 复现第 2 次。" +
                        "2026-12-12 **+1 import / +1 可变字段 / +1 函数**（实测 695 / 368 / 535 / 43，" +
                        "v3 单一树 CDLOD 地形 rig 接线 R1-E）：import 是 `surface/cdlod/adapter/CdlodSurfaceRig`；" +
                        "字段是 `cdlodSurfaceRig`（`private var`，与 `terrainSurfaceRig` 同一形态，世界重建时现取" +
                        "`universeWorld` 不重建 rig）；函数是 `advanceCdlodTerrain`（`advanceTerrainBand` 顶部的 " +
                        "`DebugSwitches.cdlodEnabled` 分支走它，与旧 T3 槽位流互斥）。**为什么必须在这里**：" +
                        "它要读 `space`（`setTerrainOwnedBody` / `hideSurfaceView` / `sharedUniverseWorldRoot`）、" +
                        "`flight.skyRotation`、`surfaceBands`（太阳方向）、`terrainSunZenithBody` / " +
                        "`lastSurfaceHandover` / `flowT3Label` 这些组合根的单一状态，还要复用 `terrainFieldOf` / " +
                        "`terrainPlacementViewpointM` / `currentEyePositionM` 三个本类私有入口 —— 与 " +
                        "`advanceTerrainBand` / `terrainRigOrCreate` 是同一条「谁在编排本帧画面」的职责，" +
                        "搬进领域包就要把 Stage 生命周期与窗口归属反向暴露成接口（违反 `modular-decoupling`）。" +
                        "重活（共享网格 / 实例增删 / 材质 uniform）全在 `CdlodSurfaceRig`（`surface/cdlod/adapter/`），" +
                        "节点选择 / morph / 高度场在 `surface/cdlod/` 纯 Kotlin（有 JVM 用例）。" +
                        "**这笔债记在 `nextSlice`**：`advanceCdlodTerrain` + `cdlodSurfaceRig` 可随 " +
                        "`FrameContext` 一起搬进 `tablet/CdlodTerrainHost`。" +
                        "2026-12-13 **+2 可变字段（补登记，R3 大气验收漏同步）**（实测 695 / 370 / 535 / 43，" +
                        "CDLOD 大气读数探针）：`cdlodAtmosphereReadout` 与 `lastCdlodAtmosphereLogNanos`。" +
                        "R3 验收「大气 60→120 km 连续淡入」需要日志判据，而 `TerrainLayerProbe.note` 只服务 " +
                        "v2 瓦片流路径，CDLOD 路径（`advanceCdlodTerrain`）没有等价读数，故每帧在 " +
                        "`advanceCdlodTerrain` 末尾刷新 `cdlodAtmosphereReadout`（`surface cdlod rig status` / " +
                        "`surface gpu status` 读到「大气=穹=X 晕=Y 太阳盘=亮|收」），`lastCdlodAtmosphereLogNanos` " +
                        "是 `CDLOD-ATMOS` 日志的限流时间戳，与读数成对存在。本轮同步 Shape 时发现此前漏登记，补上。" +
                        "2026-12-13 **+1 import / +0 可变字段 / +0 函数**（实测 696 / 370 / 535 / 43，" +
                        "全沉浸取证 `omni on|off`）：import 是 `debug/immersive/OmniCaptureHost`。" +
                        "球形 Portal 穹顶的建 / 拆与状态（`active` / `rig`）全在 `debug/immersive/`" +
                        "（`ImmersiveCaptureRig` / `OmniCaptureHost`），组合根只留一个 `val` 句柄、 " +
                        "`advanceCockpit` 里一处早退（`omniCapture.active`）与指令转发一行。" +
                        "第一版把 `omniCaptureActive` / `omniCaptureRig` 两个 var 与 `setOmniCapture` " +
                        "函数直接写在组合根里（实测 +1 import / +2 字段 / +1 函数），被 `HostBudgetTest` " +
                        "拦下后改成句柄 —— 与 `AdaptiveFrameHost` / `CockpitShakeHost` 同一种做法。" +
                        "房间环境（遮挡体 + HUD 三件套）的收起 / 恢复以回调注入，句柄不反向依赖 `tablet`。" +
                        "2026-12-13 **屏蔽 V2 多阶段地形**（实测 684 / 357 / 530 / 43，全面重构）：" +
                        "V2 多阶段地表（T0 假盘 → T1 球代理 → T2 壳带 → T3 瓦片槽 → T4 地表 Stage）整体废弃，" +
                        "组合根删掉 `TerrainTakeoverLatch` / `TerrainTakeoverWait` 的持有与调用、" +
                        "`advanceTerrainBand` 里的 V2 槽位流装配（`terrainRigOrCreate`）与 7 条旧调试指令" +
                        "（`SetTerrainReliefDepth` / `SetTerrainDetailTextureMix` / `SetTerrainEdgeBand` / " +
                        "`SetTerrainSeamStitch` / `SetTerrainDetailMacroStrength` / `SetShipLampGain` / `SetTerrainPath`）" +
                        "的定义与调用点（`DebugCommand` / `DebugCommandParser` / `SurfaceWorldRig` 空方法一并清理），" +
                        "地表渲染切到 V3 单一树 CDLOD（`advanceCdlodTerrain`）唯一路径。import / 字段 / 函数只降不升，" +
                        "`nextSlice` 不变。" +
                        "2026-12-14 **+2 import / -4 可变字段 / -2 函数**（实测 684 / 356 / 530 / 43，" +
                        "导航球虚拟目标，需求 2）：**没有往上加**，全部搬出去——" +
                        "① 虚拟目标的出现 / 消失日志、`nav status` 末尾读数、P12 探针收进 " +
                        "`navsphere/NavDetourReadout`（带注入的日志 / 追踪回调，JVM 可测），" +
                        "组合根只留一个 `val` 句柄，删掉 `lastNavDetourLabel` / `lastNavDetourWaypoint` " +
                        "两个字段与 `logNavDetourChange` / `navDetourStatusText` 两个函数；" +
                        "② 两处绕行方向合成 `navsphere/NavDetourSources`（出航 / 落点门，优先级在那边一条规则定死），" +
                        "删掉 `departureDetourSkyDirectionUnit` / `waypointDetourSkyDirectionUnit` 两个字段；" +
                        "③ 顺手删掉 V2 遗留的死字段 `lastFlowSurfaceMode` 与两条已无用的 import。" +
                        "第一版把这几样直接写在组合根里（+2 字段 / +2 函数），被 `HostBudgetTest` 拦下后改成句柄 —— " +
                        "与 `AdaptiveFrameHost` / `OmniCaptureHost` 同一种做法。" +
                        "2026-12-15 窗口占位计算移入 WarpSkyHandoff，减一条 import 和一个函数，抵达色层强度在帧内传递。" +
                        "沉浸星图握持判定移到跟踪器，减少两条 import。" +
                        "2026-12-16 删除猜墙恢复依赖。新增 watchRoom 和 sampleCabinLayout 两个生命周期入口，" +
                        "前者连接 Stage 与感知数据，后者取宿主持有的各实体。计时和写盘分别在 RoomMonitor 与 CabinLayoutSession。",
                measuredOn = "2026-12-24",
                nextSlice =
                    "2026-12-24 轨道准备已迁出，下一步合并底图待办与所有权检查。" +
                    "2026-12-23 航段、落点和预览归入 GalaxyFlightTrack。天图预取、注册和换绑可一同迁出组合根。" +
                    "手部数据源的启停和逐帧采样可随 FrameContext 移出组合根。空间标定独立管理，移除回正强制吸墙依赖。后续把航线动作的发布和飞行会话联动继续移入 RouteBook。" +
                    "按 36 个 `advance*` 抽 `FrameContext`（帧内共享参数对象），" +
                        "再把调用序列交给 `frame/FrameStage` 列表（R5 的调用迁移依赖这一步）；" +
                        "同时把 `media` 的两个入口（`openMediaScreen` / `mediaControlLine`）搬进 " +
                        "`tablet/MediaWindowHost`，把 `perf` 的指令 `when` 表搬进 `tablet/PerfConsoleHost`，" +
                        "把 `musicBoxLine` / `deployRecordPlayer` 搬进 `tablet/MusicBoxHost`；" +
                        "`birdLine` 与 companion 的逐帧推进搬进 `tablet/CompanionHost`；" +
                        "`adaptiveFrame` 那 4 处调用可随 `FrameContext` 一起换成「帧内共享参数对象」的一次读取",
            ),
            Budget(
                file = "porthole/PortholeSpace.kt",
                shape = Shape(importLines = 211, mutableFields = 130, functions = 230, packages = 14),
                reason =
                    "2026-12-30 逐窗筛选移入 ProxyWindowGaze，减少一个导入和两个函数。" +
                        "R3（P1）：第二条巨类，窗内宇宙 / 天空层 / 球面代理 / T2 光栅 / 轨道环 / " +
                        "黑洞全在一个类里。本轮只上闸，拆分等 R3 单独一轮。" +
                        "2026-12-10 **+3 import / +1 函数 / 0 可变字段**（实测 214 / 139 / 245 / 14，" +
                        "BUG-0342 圆面图集不阻塞主线程）：import 是 " +
                        "`cachedBodyDiscAtlasOrNull` / `createPlaceholderBodyDiscAtlas` / " +
                        "`primeBodyDiscAtlasAsync`；函数是 `applyPrimedBodyDiscAtlas`。" +
                        "**为什么必须在这里**：图集是**本类持有的贴图句柄**（与 `bodyDiscTexture` 同生共死），" +
                        "后台烘完要落的正是这个字段，验收还要「新图就绪前先挂占位图」——" +
                        "两件事都只有本类拿得到。烘焙本身、占位与缓存判据全在 " +
                        "`universe/adapter/BodyImpostorTexture`，本类只留一次换绑。" +
                        "2026-12-06 +4 import / +3 字段 / +5 函数：程序化星系档的**几何星点层**" +
                        "（`PROCEDURAL_STARS`）。它必须和星点 / 晕圈 / 深空三层走同一条" +
                        "「等权重表 → 建网格 → 挂天球」的分帧路径，而那条路径（`pumpSkyLayers` /" +
                        "`buildSharedLayerMesh` / `attachSkyLayers` / `requestedSharedLayers`）" +
                        "全在本类里；另起一个文件就需要把这条队列暴露成公开接口，代价比这 12 处调用更大。" +
                        "**这笔债记在 `nextSlice` 那条拆分上**：几何星点层随天空层一起搬进 " +
                        "`PortholeSkyStack`，搬完这三个字段与本轮五个函数一并离开本类。" +
                        "2026-12-10 **+0 import / -2 可变字段 / +3 函数**（实测 214 / 137 / 248 / 14，" +
                        "BUG-0355 两片水幕）：两片遮罩从「一份实体 + 共享网格与材质」拆成两个独立实体。" +
                        "字段从 3 个 `var`（`redshiftCurtain` / `redshiftCurtainMaterial` / " +
                        "`redshiftCurtainMesh`）降成 2 个槽位（`redshiftCurtainFront` / `redshiftCurtainRear`）；" +
                        "函数 +3 是 `showRedshiftCurtainHalf` / `hideRedshiftCurtainHalf` / " +
                        "`detachRedshiftCurtainHalf` / `slotOf` 四个，减掉被 `showRedshiftCurtainHalf` 取代的" +
                        "`showRedshiftCurtain`。**为什么必须在这里**：网格 / 材质是**本类持有的 GPU 资源**" +
                        "（与 `bodyDiscTexture` 同一条理由），换网格与释放只能由持有者做；拆片是上载预算的" +
                        "需要（≈11.5 ms / 1000 顶点且只能主线程，KB 06 §7.4.1），几何生成仍在 " +
                        "`warp/WarpRedshiftCurtain.buildHalfGeometry`（纯函数 + JVM 用例）。" +
                        "可变字段下降，不是上调。" +
                        "2026-12-11 **+0 import / 0 可变字段 / +1 函数**（实测 214 / 137 / 249 / 14，" +
                        "T2 光栅下沉后台线程）：新增 `clearSurfaceRenderTasks`。它必须同时清" +
                        "**任务表**与**后台队列**（`surfaceRasterWorker`）—— 四个调用点（换天体 / 换布置 / " +
                        "窗休眠 / 关场景）都要求两者一起清，只清一边会让旧任务的结果贴到新天体上。" +
                        "执行器本身（`SurfaceRasterWorker`：单线程 + 完成队列）已经搬进独立文件，" +
                        "本类只留这一个共用清理入口；若把它拆出去，就得把 `surfaceRenderTasks` 的" +
                        "持有关系暴露给外部，比这 1 行函数贵。" +
                        "2026-12-11 **+1 函数**（实测 214 / 137 / 237 / 14，BUG-0359 分层取证）：" +
                        "新增 `planetProxyLayersOf`。`SURFACE-LAYERS` 必须能回答「窗外空了，是代理被" +
                        "淡出了、还是根本没建」—— 三个事实（`planetProxyFades` 的 alpha、`worldRigs` 的" +
                        "代理实体、ECS `isVisible`）全是本类的私有状态，别处拿不到；它是**只读**诊断，" +
                        "不改任何行为。搬出去就得把淡出表与 rig 表暴露成公开接口，代价远大于 1 个函数。" +
                        "2026-12-11 **+2 import / 0 可变字段 / 0 函数**（实测 216 / 137 / 249 / 14，" +
                        "远景皮肤图集 P1 原型）：`DebugSwitches`（`skin atlas on|off` 的唯一开关）与 " +
                        "`surface/adapter/BodySkinAtlasTextures`（图集 → 平台贴图，按种子 LRU）。**为什么" +
                        "必须在这里**：代理网格的缓存键要带上「图集开关」（否则 `on`/`off` 复用同一份网格，" +
                        "切换看起来没生效 —— 2026-12-11 实测过），而缓存键、建件与材质换绑都住在这个类里；" +
                        "贴图句柄又必须与代理实体同生共死（`clearPlanetSphereProxies` 同步释放）。" +
                        "烘焙与 UV 换算全在 `surface/`（纯函数 + JVM 用例），本类只多两行接线。" +
                        "2026-12-12 **+1 import / +1 函数**（实测 217 / 137 / 238 / 14，" +
                        "问题 2「星辰透出天体」的球面代理 depth-only 遮挡体）：import 是 " +
                        "`surface/adapter/createSphereProxyOccluderMaterial`（OPAQUE + alpha 0 + depthWrite，" +
                        "只写深度不画颜色）；函数是 `ensurePlanetProxyOccluder`（世界级一份、幂等，与 " +
                        "`ensurePlanetProxyEntity` 同球心同半径同网格，位置 / 缩放由 `updatePlanetSphereProxies` " +
                        "每帧写，球对称所以不进 `rotatingEntities`）。**为什么必须在这里**：遮挡体与球面代理共用 " +
                        "本类持有的网格句柄、`rig.skyAnchor` 挂载点与 `planetProxyOccluders` 缓存表，材质 / 实体 " +
                        "也必须随代理一起被 `clearPlanetSphereProxies` 释放 —— 全是本类的私有状态。同轮 " +
                        "`ensurePlanetProxyEntity` 改签名（多传 `skinTexture`）与 " +
                        "`isTerrainActive(): Boolean` → `terrainOwnedBodyOrNull(): String?` 的谓词改写都是净 0，不占增量。",
                measuredOn = "2026-12-31",
                nextSlice =
                    "2026-12-31 视界圈上传状态和圆面日志独立，收紧两个可变字段和两个函数。" +
                    "2026-12-23 银河带和程序星点共用 GalaxyBandPose。2026-12-17 天空建件与透镜帧注册移出宿主，收紧 4 个导入、1 个字段与 1 个函数。" +
                        "下一步将天空层队列和挂载状态迁出 PortholeSpace。",
            ),
        )
}
