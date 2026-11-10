package com.spacetraveler.debug

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * **全部调试开关的唯一入口**。
 *
 * 分成两类，但都在本文件里：
 *
 * 1. **运行时开关**（[DebugSwitches] 的 `var`）：玩家/调试者当场可改，例如星空穹顶不透明度；
 * 2. **编译期开关**（本文件的文件级 `const val`）：改完要重编译，用于"这段演示代码要不要存在"。
 *
 * ## 为什么必须集中在一个文件
 *
 * 2026-10-31 审查发现：曾有 10 个编译期开关散落在 8 个文件里，其中三个
 * （多舷窗测试布置、悬浮玻璃对照窗、星空对准银心）是 `true` 进了产品构建。
 * 集中之后"哪些东西只为调试存在"只要读这一个文件，上线前也只需检查这一个文件。
 *
 * 新增调试开关时**只往本文件加**，不要再在业务文件里声明 `DEBUG_*`。
 */

/**
 * 运行时调试开关。**只影响调试观感，不参与产品逻辑**。
 *
 * 单独放在一个文件里，是为了让"哪些变量只是为了调试"一目了然 —— 上线前搜这个文件即可。
 */
object DebugSwitches {

    /**
     * 星空穹顶的不透明度，0 = 关，1 = 全不透明（此时用 `OPAQUE` 渲染，零混合开销）。
     *
     * 为什么需要它：平台的沉浸度滑块只在 `StageStyle.Progressive` 下生效，
     * 而且**只能由用户拖**（写入入口 `StageImmersionManagerImpl` 是 `internal`，
     * 实测见 ADR-0004 §4.4）。这个滑块是**我们自己的**兜底通道，
     * 让"把房间盖住看星空"这件事在 `Mixed` 下也能验证。
     */
    var skyDomeOpacity: Float by mutableFloatStateOf(0f)

    /** 指针事件只打前几条日志，避免每帧刷屏。 */
    var pointerEventLogCount: Int = 0
}

// ────────────────────────── 编译期开关（默认全 false） ──────────────────────────
//
// 每个开关都写清"打开后会改变什么"与"验证完要做什么"。
// 默认值一律 false：产品构建里不应该有任何演示内容或诊断开销。

/**
 * 房间扫描完成后，在**天顶 / 地面 / 左墙 / 右墙 / 后墙**各装一扇尺寸适中的观察舷窗。
 *
 * 与 [DEBUG_MULTI_PORTHOLE_LAYOUT] 的区别：
 *
 * - 本开关装的是**正式布置**（五向观察窗，半径 0.26–0.30 m），且**不含**前墙 ——
 *   前墙归整墙风挡（`installFlightViewport`）负责；
 * - 那个开关装的是**取证布置**（六向 + 不同形状对比），只在需要一次看全形状时才打开。
 *
 * 打开后每局都会在墙上多出 5 扇窗：这是 2026-11-05 负责人要求的验收布置
 * （要实测星尘在六个朝向的局部坐标里是否都对）。**验收完置回 `false`**。
 */
const val DEBUG_OBSERVATION_PORTHOLES = true

/**
 * 房间扫描完成后自动摆出多舷窗测试布置（6 扇正多边形 / 圆形 / 椭圆，分布在前墙与侧墙）。
 *
 * 打开后**直接改注册表**，不属于玩家可见的产品流程；每局都会在墙上多出 6 扇窗。
 * 用途：一次看全"多舷窗 + 多承载面 + 不同形状"的渲染结果。验证完必须置回 `false`。
 */
const val DEBUG_MULTI_PORTHOLE_LAYOUT = false

/**
 * 在多舷窗布置之外，再摆一扇"悬浮 = 只有玻璃、看不见星空"的对照窗。
 *
 * 依赖 [DEBUG_MULTI_PORTHOLE_LAYOUT]：后者关闭时本开关无效果。
 * 用途：验证「贴墙才有星空、离墙只是玻璃」这条产品规则。验证完置回 `false`。
 */
const val DEBUG_FLOATING_GLASS_SAMPLE = false

/**
 * 建窗时把星空转到"银道面横穿窗内视野"。
 *
 * 打开后星空朝向**不再是真实天空**（而是对准银心、银纬 −3°）。
 * 用途只有判断银河带参数（`GALAXY_MAX_ALPHA` 一类）。验证完必须置回 `false`。
 *
 * ⚠️ 2026-11-01 起飞行已经接管天球朝向（`navigation/SkyFlightRig`），
 * 这个开关不再决定最终朝向 —— 飞行会把整片天球按姿态重转一遍。
 * 想验证银河带，请把 `defaultCelestialAlignment()` 的银纬改到 −3°（现在就是）。
 */
const val DEBUG_AIM_GALAXY_CENTER = false

/**
 * 驾驶台自动演示：按时间表依次执行右转 / 抬头 / 右翻 / 左转 / 前进 / 左移 / 全停。
 *
 * 为什么需要它：模拟器的空间面板收不到可靠的指针事件（KB C13），
 * "按住按钮 → 窗外星空转"这条链路没法用鼠标验。打开后由帧循环直接驱动
 * `FlightControl`，日志前缀 `FLIGHT-AUTOPILOT`，每段 2–3 s，全程约 15 s。
 * 验证完置回 `false`。
 */
const val DEBUG_FLIGHT_AUTOPILOT = false

/**
 * 档位钻取（M2 验收）：按时间表直接摆**推力杆**，跑一遍五档升降。
 *
 * 为什么不是"用鼠标拖杆"：模拟器的空间面板收不到可靠的指针事件（KB C13），
 * 拖拽只能人工点按；而档位状态机是确定性逻辑，用时间表驱动同一套 `FlightControl`
 * 就能验证"杆位 → 升 / 降档"整条链路。日志前缀 `FLIGHT-TIER`。
 *
 * 时间表：越界档停留（逐档升到最高）→ 一把拉到底（逐帧降回亚光速）→ 亚光速行程中段。
 * 全程约 26 s。验证完置回 `false`。
 */
const val DEBUG_TIER_DRILL = false

/**
 * 跃迁钻取（M3 验收）：长押越界档跑完整条跃迁链路，最后一把拉到底。
 *
 * 为什么需要它：M3 的链路（2° 锁定 → 0.6 s 对齐 → 3 s 充能 → 逐档跃迁 → 10 s 倒计时 →
 * 抵达 / 取消）跨约 25 s 模拟时间，而模拟器面板拖不动滑杆（KB C13）。
 * 用时间表驱动同一套 `FlightControl`，日志前缀 `WARP-`。
 *
 * 时间表：0–120 s 长押越界档（够跑到最近的星系团并逐层深入），120 s 起一把拉到底
 * （验"拉回油门 = 退出跃迁 → 落超巡 → 再降亚光速"）。验证完置回 `false`。
 */
const val DEBUG_WARP_DRILL = false

/**
 * 房间扫描完成后自动叠两扇虚拟窗并"图形确定"。
 *
 * 为什么需要它：模拟器的空间面板收不到可靠的指针事件（KB C13），
 * 没有点击也能验证"编辑状态 → 场景实体"这条链路。验证完置回 `false`。
 */
const val DEBUG_PORTHOLE_EDIT_DEMO = false

/**
 * 房间扫描完成后自动把平板界面走一遍（主屏 → 应用 → 五个子页 → 逐级返回）。
 *
 * 只驱动导航状态机并打日志，不产生任何点击。用途与 [DEBUG_PORTHOLE_EDIT_DEMO] 相同。
 * 验证完置回 `false`。
 */
const val DEBUG_TABLET_UI_TOUR = false

/**
 * 房间扫完后直接把平板停在驾驶台页面。
 *
 * 为什么需要它：驾驶台现在是两个轮盘 + 两根滑块，验证方式是在模拟器窗口里手动拖拽
 * （`adb input swipe` 打不到空间面板，KB C13）。要拖拽就得先让面板停在这一页，
 * 而"点图标"本身也要鼠标点两次、还可能点空。打开后省掉这两步。
 * **产品构建里为 false。**
 */
const val DEBUG_TABLET_START_IN_FLIGHT = false

/**
 * 开局把船头直接对准最近的一个星系团目标。
 *
 * 为什么需要它：模拟器的空间面板只能靠 `adb input tap` 点到按钮，转不动轮盘（KB C13），
 * 所以"转船头 → 目标进 2° 锥 → 自动锁定"这条链路靠自己转纯属碰运气。
 * 打开后船头指向最近的真实星表锚点，配合 [DEBUG_WARP_DRILL] 就能一次跑完
 * 锁定 → 对齐 → 充能 → 跃迁（日志前缀 `WARP-AIM` 与 `WARP-`）。
 * **产品构建里必须为 false。**
 */
const val DEBUG_WARP_AIM_TARGET = false

/**
 * 开局把飞船直接摆在**一颗主序星的正前方**（船头对准该星，距离
 * [DEBUG_STAR_VIEW_DISTANCE_AU]），并把该行星系的天体层挂到窗外。
 *
 * ## 为什么需要它
 *
 * 产品的天体层只在**跃迁抵达**之后才出现（`PortholeEditorHost.preloadArrivalBodies` /
 * `showArrivalOf`），开局窗外只有星空与深空。而 S2/S4 的验收判据是
 * "靠近天体时它长到 60° 且边缘是圆的""切边在地平线附近消失"——
 * 要看这些就必须先有一扇窗外挂着恒星，且船头正对它。
 * 走真实跃迁链路要先把船头转进 2° 锥、充能 3 s、逐档跃迁再等 10 s 倒计时，
 * 而且落点由目标表决定、不可指定 —— 用来反复看同一个观感太贵。
 *
 * ## 落地方式
 *
 * 姿态取**单位四元数**（船头 = 天球 +前），天体方向取 [Vec3.FORWARD]，
 * 于是 `skyRotation = P · A⁻¹` 把该方向原样送到窗外正中。
 * 同时写 `arrivedSystem` / `arrivedBodies`，让场景重建后还能重新挂上（否则一进编辑器就没了）。
 *
 * **产品构建里必须为 false**：它伪造了一个"已抵达"的面板状态。
 *
 * ## 2026-11-02 已置回 false
 *
 * 它同时会**覆盖开局的真实天空朝向**（`PortholeEditorHost` 用它把姿态强制成单位四元数），
 * 所以留在 `true` 时，玩家开局看到的星空方向是假的。
 * 需要再看天体层观感时再临时打开；验收完立即置回 —— 这条在
 * `docs/handover/handoff-2026-11-02.md` §5「不要做」里。
 */
const val DEBUG_START_IN_FRONT_OF_STAR = false

/**
 * 开局把飞船摆在**一个致密中心天体（黑洞 / 中子星）的正前方**，并把该行星系的天体挂到窗外。
 *
 * ## 为什么需要它
 *
 * 2026-11-02 之前 `PortholeSpace` 只会把**恒星**画成真球（`lead.isStar`），黑洞与中子星
 * 抵达时是一张 14° 的 impostor 纸板，而且没有任何"扑面"动画。改成按
 * `SkyBodyKind.isSystemCenter` 判断之后，这两类天体走同一套球 + 逼近，
 * 表面换成"近黑阴影 + 吸积盘亮环" / "平滑高温面"。
 *
 * 这条观感**只能在这个入口看**：真实链路要抽到一个致密中心系统（生成器占 6%）、
 * 再飞跃迁 + 10 s 倒计时，而且落点不可指定。模拟器截不到空间层（KB C20），
 * 能自动验的是日志：`PORTHOLE-SPACE: 中心天体球已装上 … 类型=黑洞 … 表面=吸积盘阴影`。
 *
 * ## 距离与姿态
 *
 * 姿态取**单位四元数**、天体方向取 [Vec3.FORWARD]（与 [DEBUG_START_IN_FRONT_OF_STAR] 同一套约定）。
 * 观测距离按 `SystemSkyLayout.arrivalDistanceAu` 反算（目标半角 14°）——
 * 中子星半径只有 12 km，用"恒星兜底距离"会让它在窗外小到看不见。
 *
 * **产品构建里必须为 false**：与 [DEBUG_START_IN_FRONT_OF_STAR] 同理，它伪造"已抵达"状态。
 */
const val DEBUG_START_IN_FRONT_OF_COMPACT = false

/**
 * [DEBUG_START_IN_FRONT_OF_COMPACT] 的系统 id 前缀。
 *
 * 从这个前缀往后找第一个**致密中心**（黑洞 / 中子星）系统。
 * 与恒星入口用不同前缀：两边的搜索结果不应互相影响（同一个种子序列下
 * "第 0 个是主序星"与"第 0 个是黑洞"不能同时成立）。
 */
const val DEBUG_COMPACT_SYSTEM_ID_PREFIX = "debug-compact-ahead"

/**
 * 开局把飞船摆在**某个行星的近旁**，并以**超巡档**起步（阶段 V 的验收入口）。
 *
 * ## 为什么需要它
 *
 * 阶段 V 要验的三件事（`landing-next-implementation-plan.md` §1）都需要"飞船正在飞向一颗行星"：
 * ① `SURFACE-GATE` 强制退出超巡；② 越界时表面刷回；③ 行星越过 12° 升格成球面代理。
 * 而真实链路要先把推力杆拖进超巡档、再把船头转进 8° 锥 —— 模拟器的空间面板
 * **收不到注入的拖拽**（KB C13 / §3.1），只能靠宿主鼠标人工操作，无法反复跑。
 *
 * ## 它伪造什么、不伪造什么
 *
 * - 伪造：`systemCruise` 的起始船位、所在的层级（`WarpLocation.systemId`）、档位（超巡）。
 * - **不伪造**：`advanceSystemCruise` 之后的每一步都是产品代码 —— 引力井限速、
 *   表面钳制、`SURFACE-GATE`、行星代理升格全都走真实分支。
 *
 * 日志前缀 `EDITOR-HOST: [调试行星近旁]`，随后每帧由既有的 `SURFACE-GATE` /
 * `PORTHOLE-SPACE: 行星球面代理` 两行给出判据。
 *
 * **产品构建里必须为 false**：它伪造了一个"已抵达并在超巡"的状态。
 */
const val DEBUG_START_NEAR_PLANET = false

/**
 * [DEBUG_START_NEAR_PLANET] 的起始半角（度）。
 *
 * **75°**：落在两处判据的同一侧，一次摆位同时验两条：
 * - 远高于 `SurfaceBandSpec.T0_T1_BOUNDARY_DEG = 12°` → 行星必须升格成球面代理；
 * - 高于 `SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG = 72.5°`（145° 全视野的一半）
 *   → 第一帧就该打出 `SURFACE-GATE: 受到天体干扰，强制退出超巡`。
 *
 * 2026-11-03 之前这里写的是 14°：当时退出判据是"离表面 ≤ 亚光速上限 × 100 s"，
 * 14° 恰好落在 30 万 km 以内。判据换成角径之后 14° 离门槛很远，摆位必须跟着改，
 * 否则这个调试入口再也验不到退出分支。
 *
 * 想要看**穿模刷回**分支（`shouldSnapToSurface`），把它临时调到 `89.5°`
 * （地级行星那时离表面约 50 km，小于 100 km 的间隙地板），验完改回 75°。
 */
const val DEBUG_PLANET_VIEW_HALF_ANGLE_DEG = 75.0

/**
 * [DEBUG_START_NEAR_PLANET] 的系统 id 前缀。
 *
 * 与恒星 / 致密中心两个入口分开：三条链路各自从自己的种子序列里挑系统，
 * 互不影响（同一个前缀下"第一个有行星的系统"和"第一个主序星系统"不必是同一个）。
 */
const val DEBUG_PLANET_SYSTEM_ID_PREFIX = "debug-planet-ahead-4"

/**
 * 开局把飞船摆在**主星表面刷回高度的正前方**，以超巡档起步。
 *
 * ## 它验的是哪条代码路径
 *
 * 这是"摄像机进入恒星内部"的最严重一帧：`SURFACE-GATE` 把船刷回 `R + clearance`
 * （太阳级恒星约 696 km 高，物理半角 ≈ 87.5°），中心天体走
 * `CelestialDepthCompression.placementOf` → `StarLayerLayout`（**眼睛锚定**）。
 *
 * 为什么必须单独一个入口：[DEBUG_START_IN_FRONT_OF_STAR] 只把天体挂到窗外，
 * 不写系内船位，所以 `advanceSystemCruise` 整段跳过、走的是 StarApproach 的
 * "到站 14°"摆位 —— 永远到不了 87°，也就永远复现不了这个缺陷。
 *
 * 判据看日志：`PORTHOLE-SPACE: 中心天体球已装上` 之后跟一行 `星体摆位`，
 *   正确 = `眼净空 ≥ 眼到窗距 + 0.35 m`（房间在球外，看得到球的前表面）
 *   错误 = `眼净空 ≈ 0.35 m`（球把整个房间包住，看到的是内表面）
 *
 * **产品构建里必须为 false**：它伪造"已抵达 + 已贴到星面"的状态。
 */
const val DEBUG_START_NEAR_STAR = false

/**
 * [DEBUG_START_IN_FRONT_OF_STAR] 的观测距离（AU）。
 *
 * 取 **0.0103 AU**（2026-11-02 起）：太阳级恒星（0.94 R☉ ≈ 0.00437 AU）在该距离上
 * 的物理半角是 `asin(0.00437 / 0.0103) ≈ 25.1°`，即**全角 50°**。
 *
 * 为什么是 50°：整墙舷窗的角范围约 80° × 46°（`atan(3.15/3.73)`），50° 已占窗宽
 * 六成、窗高满格 —— 这是负责人 2026-11-02 明确要求的"至少占据一半视野"。
 *
 * 这个距离上光球必须用**低模球**（`SPHERE_STAR_MIN_HALF_ANGLE_DEG = 12°` 以上），
 * 四边形 impostor 在这里会露成一块纸板。所以这个开关同时是"星体球 + 日冕"的验收入口。
 *
 * 安全边界：0.0103 AU ≈ 2.4 R☉，仍在星面之外；再近（< 0.0044 AU）会进到恒星内部。
 */
const val DEBUG_STAR_VIEW_DISTANCE_AU = 0.0103

/**
 * [DEBUG_START_IN_FRONT_OF_STAR] 的系统 id 前缀。
 *
 * 会从这个前缀往后找第一个**主序星**系统（中心天体若抽到黑洞 / 中子星，
 * 窗外就是黑点或蓝白点，看不出"恒星前方"该有的观感）。
 */
const val DEBUG_STAR_SYSTEM_ID_PREFIX = "debug-star-ahead"

/**
 * 空间感知能力探针总开关（平面 / 网格 / 手柄 / Portal 材质四项）。
 *
 * 打开后每次进 Stage 都会启动追踪管理器并轮询最长 15 s，只为往日志里打一行汇总。
 * **产品构建里必须为 false**：这些探针不参与任何产品逻辑，只会白耗电与拖慢启动。
 */
const val DEBUG_SENSE_PROBES = false

/** 平板挂载能力探针（R2）：验证 `AttachmentPanel` 能否挂到自定义 mesh 的 Stage 实体上。 */
const val DEBUG_TABLET_ATTACHMENT_PROBE = false

/**
 * 星尘层状态日志：每 2 s 打一行"活动度 / 拖尾长度 / 亮度 / 回收数 / 换网格次数"。
 *
 * 为什么需要它：星尘的**观感**只能靠眼睛判（模拟器截不到空间层，KB C20），
 * 但"速度越快拖尾越长、出现时间越短"这条要求是可以量化验证的 ——
 * 打开 [DEBUG_FLIGHT_AUTOPILOT] 跑一遍时间表，看长度是否随油门升降即可。
 * 真机调参（拖尾多长才像在飞）也用它。**产品构建里为 false**。
 */
const val DEBUG_STAR_DUST_LOG = false

/**
 * 星尘材质红色探针（**临时排查用，产品构建必须为 false**）。
 *
 * 为 true 时：星尘材质基色固定纯红、不加软边贴图、不写深度且**跳过每帧亮度写入**。
 * 用途：把"数据层有 40 条"与"画面上真的画出来了"分开 —— 红色不做加法就不可能与星空混淆，
 * 一旦画面上出现红条，说明网格、实体、位姿、Portal 这条链路是通的，问题只在亮度 / 混合；
 * 仍然看不见则说明几何根本没被提交到这一扇窗的 Portal（BUG-0056 就是靠它判出来的：
 * 裁剪=开时整帧红像素 0，关掉后 35,716）。
 * 判据要数**整帧**红像素，不要写死一个像素框 —— 窗在屏幕上的位置随摆位变化。
 */
const val DEBUG_STAR_DUST_RED_PROBE = false

/**
 * 控件输入日志：每 0.5 s 打一行"两个轮盘的轴值 / 翻滚 / 推力杆位置 / 由它算出的前后输入"。
 *
 * 为什么需要它：M1 重做了整个操作面（两个轮盘 + 两根滑块），而模拟器的空间面板只能靠
 * `adb shell input swipe` 注入拖拽 —— 日志是唯一能证明"滑到哪个位置 ⇒ 哪个轴值"的手段。
 * 只读输入、不产生任何行为。**验证完必须置回 `false`**。
 */
const val DEBUG_FLIGHT_INPUT_LOG = false

/**
 * 空间渲染资源池探针（R5）：测 `TextureResource.close()` / `MeshResource.close()`
 * 是否真的归还 `com.pico.spatial.runtime` 的内存池（KB C30 的成因核实）。
 *
 * 见 [`universe/ResourcePoolProbe.kt`](../java/com/spacetraveler/universe/ResourcePoolProbe.kt)。
 * **跑完必须冷启动模拟器**（探针本身会吃掉几十 MB 池子余量）。验证完置回 `false`。
 */
const val DEBUG_RESOURCE_POOL_PROBE = false

/** Portal 非凸多面能力探针（R1）：验证 Portal 能否挂在自定义轮廓的 mesh 上。 */
const val DEBUG_PORTAL_SHAPE_PROBE = false

/**
 * ADR-0017 探针 A：**两块 Portal 共用同一个世界**（决定后续能否把 6 个世界合成 1 个）。
 *
 * 见 [`universe/PortalWorldShareProbe.kt`](../java/com/spacetraveler/universe/PortalWorldShareProbe.kt)。
 * 通过判据：两个窗面各出各的清屏色 + 世界里的白色标记可见。**产品构建里必须为 false**。
 */
const val DEBUG_PORTAL_SHARE_WORLD_PROBE = false

/**
 * ADR-0017 探针 B：**多岛窗面**（一块窗面网格里两个互不相连的方块）。
 *
 * 决定 P1 退路（每面墙一个 Portal + 该墙所有舷窗并集轮廓）是否可行。
 * 判据：两块都出图、中间缝隙不出图。**产品构建里必须为 false**。
 */
const val DEBUG_PORTAL_DISJOINT_MASK_PROBE = false

/**
 * 背景切换（闪光遮挡）演示：开局 [SKY_SWAP_DEMO_DELAY_SECONDS] 秒后**自动发起一次切换**。
 *
 * ## 为什么需要它
 *
 * 换背景的真实入口是「设置里的画质切换」，而模拟器的空间面板收不到可靠的指针事件
 * （KB C13），点不到那个选项；闪光壳只在切换的 0.3 s 内可见，空间层截图也抓不到（KB C20）。
 * 于是这条链路在模拟器上**没有任何自动验证手段** —— 只能由帧循环自己发起一次。
 *
 * 演示动作本身是"把当前贴图再指一次"（不换内容）：目的不是看画面变化，
 * 而是让日志走完 `背景切换开始 → 背景切换已执行`，并证明
 * ① 闪光壳建得出来（`背景闪光壳已装上`）、② 切换后窗内照常渲染、③ 壳能自己降回透明。
 *
 * **产品构建里为 false。**
 */
const val DEBUG_SKY_BACKDROP_DEMO = false

/**
 * 虚空档演示：开局把**最近的那个星系团**当作"所在团"，强制切到虚空档（纯黑底 +
 * 团成员星系 + 深空层增亮）。
 *
 * ## 为什么需要它
 *
 * 虚空档的真实入口是"跃迁途中把油门拉回来"（空中退出），而模拟器的空间面板拖不动滑杆
 * （KB C13），这条链路没法自动跑。验收对象却是**画面内容**（"跳出星系后看到这个团的
 * 其他星系，而不是一片黑"），与"怎么到达那里"无关 —— 所以直接把那一档摆出来。
 *
 * ## 它伪造什么、不伪造什么
 *
 * 只看窗外：不改 `WarpLocation`、不改飞行状态、不改面板文字（层级链仍是真实所在）。
 * 日志前缀 `VOID-SKY`，含每个成员星系与团中心方向的角距（度）与半角（度）。
 *
 * **产品构建里必须为 false。**
 */
const val DEBUG_VOID_SKY_DEMO = false

/**
 * 程序化档演示：开局挑**第一个不是银河系的星系**，强制切到程序化档（现场烘一张天图）。
 *
 * ## 为什么需要它
 *
 * 程序化档的真实入口是"跃迁进另一个星系的行星系"，要求先锁定星系内目标、
 * 充能 3 s、再飞完跃迁 —— 模拟器没有可自动化的输入链路（KB C13），
 * 而这一档要验收的恰恰是**画面内容**（有没有一条带、核球、尘埃，亮暗是否对得上 Leinert 锚点），
 * 与"怎么到达"无关。
 *
 * ## 它伪造什么、不伪造什么
 *
 * 只看窗外：不改 `WarpLocation`、不改飞行状态、不改面板文字。
 * 日志前缀 `GALAXY-SKY`，含烘焙耗时、缓存状态、绑定成功与否。
 *
 * **产品构建里必须为 false。**
 */
const val DEBUG_PROCEDURAL_SKY_DEMO = false

/**
 * 抵达逼近（阶段 E）演示：开局先让窗外那颗调试恒星**退到起点**，0.5 s 后再走一遍
 * 真实的抵近动画，并每 0.2 s 打一行 `APPROACH-DEMO` 读数。
 *
 * ## 为什么需要它
 *
 * 真实入口是"跃迁抵达后退出跃迁的那 1.4 s"，要先锁定目标、充能 3 s、飞完跃迁 ——
 * 模拟器没有可自动化的输入链路（KB C13）。而阶段 E 要判断的是
 * **"距离真的变了、光球实体真的被挪了"**，与"怎么到达那里"无关，
 * 所以直接把那条时间线摆出来跑一遍。
 *
 * ## 前提
 *
 * 必须同时打开 [DEBUG_START_IN_FRONT_OF_STAR]，否则窗外没有恒星层可动（演示会自己打一行
 * "没有星体层"后停下）。
 *
 * **产品构建里必须为 false。**
 */
const val DEBUG_APPROACH_DEMO = false

/** 编辑期反复重建 `MeshResource` 的开销与释放探针（R3）。 */
const val DEBUG_MESH_REBUILD_PROBE = false

/**
 * S0 探针 A/B：地形网格的**资源预算**（`surface/probe/TerrainMeshBudgetProbe.kt`）。
 *
 * 打开后每次进 Stage 会依次量：
 * 625 / 5,329 / 37,249 顶点规模的 `createWithMeshModel` 与 `replaceWithMeshModel` 耗时，
 * 以及"一次建 8 个环网格"的总耗时。日志前缀 `S0-MESH`。
 *
 * **它决定两件事**：① 地形能不能"每环一个网格、块进出时整环重写"；
 * ② 8 个环是能在下降过程摊掉，还是必须提前预热。
 * 全程只建资源、跑完立刻 `close()`，但仍会短时占用 SPR 池（ADR-0009），
 * 跑完建议冷启动一次模拟器。验证完置回 `false`。
 */
const val DEBUG_TERRAIN_BUDGET_PROBE = false

/**
 * S0 探针 C/D：把窗外天球的**背景壳半径**从产品的 10 m 放大到这个值（米），0 = 不放大。
 *
 * ## 为什么这条必须实测
 *
 * 平台**没有 `CameraComponent`**，拿不到 Portal 相机的近 / 远平面（`universe-visuals.md` §1.1）。
 * 而"真实天体大小"方案要求地形画在远处，背景壳必须跟着放大到
 * 1.5 × 远壳视距 = 60 km（`design/landing-and-terrain.md` §8.2）。
 * 如果远平面小于 60 km，窗外会**整片变黑**——那时甲方案不成立，只能退回
 * "保持小壳 + 背景球不写深度、最先画"（§8.1 乙）。这条没有别的判定方式。
 *
 * ## 判据（日志 → 截图）
 *
 * | 现象 | 结论 |
 * | --- | --- |
 * | `图层=3/3` 且窗外仍有银河带 + 星点 | 远平面 ≥ 60 km，甲方案可行 |
 * | 日志全对、窗外全黑 | 远平面不足（甲不成立） |
 * | 银河带在、星点没有 | 某个几何层没建出来，查 `PORTHOLE-SPACE` 的失败日志 |
 *
 * 实测值取 [DEBUG_SKY_RADIUS_M]，日志前缀 `EDITOR-HOST: [S0]` 与 `PORTHOLE-SPACE`。
 * **产品构建里必须是 0f**（0 表示用 `PORTHOLE_SKY_RADIUS_M` 的 10 m）。
 */
const val DEBUG_SKY_RADIUS_M = 0f

/**
 * S0 探针 C 的**判定通道**：把窗内 Portal 的清屏色改成纯洋红（`SOLID_COLOR`）。
 *
 * ## 为什么需要它
 *
 * 平台不暴露相机，远平面只能靠"窗内还画不画得出东西"反推。
 * 但模拟器的空间层不是每帧都进截图（KB C20），"看到黑"既可能是黑帧也可能是被裁光。
 * 把清屏色换成洋红之后两种情况在像素上彻底分开：
 *
 * | 连拍里洋红像素 | 结论 |
 * | --- | --- |
 * | > 0（出现窗区一块洋红） | 背景球**被远平面裁掉** → 60 km 壳不成立 |
 * | = 0，而星空帧有内容 | 背景球正常渲染 → 远平面 ≥ 60 km |
 *
 * 与 [DEBUG_SKY_RADIUS_M] 配套使用：单开本开关、半径仍是 10 m 时应看到**一点洋红都没有**，
 * 那是这条判据的正对照。验证完必须置回 `false`（洋红会盖住真实画面）。
 */
const val DEBUG_PORTAL_BACKGROUND_PROBE = false

/** 渲染层探针（R4）：边框带 / 窗面 / 轮廓线 / 控制点，以及原地换形状。 */
const val DEBUG_PORTHOLE_RENDER_PROBE = false

/**
 * 头姿调试日志：每 1 s 打一行 `HMD-TRACK: pos=... forward=...`。
 *
 * 为什么需要它：`HMDTrackingProvider` 在模拟器里位置恒为零（KB C34），但**旋转是否跟着
 * 模拟器视角动**没测过。这条日志用来判定"把物体摆到玩家眼前"能不能在模拟器里验收：
 * 打开后在模拟器窗口里拖动鼠标转视角，看 `forward` 是否变化。
 * 只读头姿、不产生任何行为。**产品构建里为 false。**
 */
const val DEBUG_HMD_TRACKING_LOG = false

/**
 * 平板指针事件诊断（排查"触摸拖拽经常没反应"）。
 *
 * 打开后，`tablet/PointerProbe.kt` 会在**四层**各挂一个只读探针
 * （面板根 → 滚动列 → 轮盘 / 滑块），每个手势只打 2–3 行：
 * `PTR[标签] 按下 / 越过slop / 结束`。用来分辨三种现象相同的故障：
 *
 * | 缺哪一行 | 结论 |
 * | --- | --- |
 * | 连「面板根 按下」都没有 | 平台没把事件送进 Compose（KB C13 / §3.1） |
 * | 有「按下」，没有「越过slop」 | 起拖门槛（`touchSlop`）被面板像素密度放大了 |
 * | 有「越过slop」，`FLIGHT-INPUT` 轴值不动 | 我们自己的轴值计算有问题 |
 *
 * 探针**不消费任何事件**，不改变被测行为；每行还带 `slop=…px(≈…mm)`，
 * 其中的毫米数是面板上的物理位移（1 px = 0.8 mm）。
 *
 * ⚠️ **2026-11-01 已验收并置回 false**：起拖门槛从平台的 64 px（51.2 mm）换成
 * `PanelDrag.PANEL_DRAG_THRESHOLD_PX`（4 px = 3.2 mm），轮盘 / 滑块 / 滚动全部改为
 * 自写手势（`tablet/PanelDrag.kt`）。根因证据见该文件的类注释。
 */
const val DEBUG_TABLET_POINTER_LOG = false
