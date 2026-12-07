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
                shape = Shape(importLines = 658, mutableFields = 369, functions = 522, packages = 38),
                reason =
                    "R1（P0）：组合根同时承担 8 个角色 —— DI 容器 / 帧调度 / 平台 ECS 适配 / " +
                        "存档迁移 / 手势分派 / 调试通道宿主 / 日志节流 / Stage 生命周期。" +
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
                        "剩下的是这张 `when` 表，可随 `FrameContext` 一起搬进 `tablet/PerfConsoleHost`。",
                measuredOn = "2026-12-07",
                nextSlice =
                    "按 36 个 `advance*` 抽 `FrameContext`（帧内共享参数对象），" +
                        "再把调用序列交给 `frame/FrameStage` 列表（R5 的调用迁移依赖这一步）；" +
                        "同时把 `media` 的两个入口（`openMediaScreen` / `mediaControlLine`）搬进 " +
                        "`tablet/MediaWindowHost`，把 `perf` 的指令 `when` 表搬进 `tablet/PerfConsoleHost`",
            ),
            Budget(
                file = "porthole/PortholeSpace.kt",
                shape = Shape(importLines = 211, mutableFields = 139, functions = 244, packages = 14),
                reason =
                    "R3（P1）：第二条巨类，窗内宇宙 / 天空层 / 球面代理 / T2 光栅 / 轨道环 / " +
                        "黑洞全在一个类里。本轮只上闸，拆分等 R3 单独一轮。" +
                        "2026-12-06 +4 import / +3 字段 / +5 函数：程序化星系档的**几何星点层**" +
                        "（`PROCEDURAL_STARS`）。它必须和星点 / 晕圈 / 深空三层走同一条" +
                        "「等权重表 → 建网格 → 挂天球」的分帧路径，而那条路径（`pumpSkyLayers` /" +
                        "`buildSharedLayerMesh` / `attachSkyLayers` / `requestedSharedLayers`）" +
                        "全在本类里；另起一个文件就需要把这条队列暴露成公开接口，代价比这 12 处调用更大。" +
                        "**这笔债记在 `nextSlice` 那条拆分上**：几何星点层随天空层一起搬进 " +
                        "`PortholeSkyStack`，搬完这三个字段与本轮五个函数一并离开本类。",
                measuredOn = "2026-12-06",
                nextSlice =
                    "先把天空层（`SkyLayers` / `SkyDome` 的调度与状态）摘成 `PortholeSkyStack`；" +
                        "2026-12-06 新增的 `proceduralStar*` 三个字段与 `pumpProceduralStars` 等" +
                        "五个函数随之迁出；import 216 → 211 是清掉 6 个未使用 import 后回填的实测值",
            ),
        )
}
