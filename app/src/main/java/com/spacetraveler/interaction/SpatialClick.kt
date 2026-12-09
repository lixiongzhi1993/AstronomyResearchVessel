package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3

/**
 * 一次空间点击的**输入种类**（纯 Kotlin 镜像，不带任何 SDK 类型）。
 *
 * ## 为什么要一份自己的枚举
 *
 * 平台的 `InteractionKind` 是 SDK 类型，而路由、命中、按钮反馈都在领域层，
 * `modular-decoupling.mdc` 不许领域层 import `com.pico.spatial.*`。
 * 所以适配层把 `InteractionKind` 翻成这个枚举再往下传，领域层只认它。
 *
 * 值域与平台一一对应，**不新增平台没有的种类**：多一个就会有人照着它写业务，
 * 而真机上永远不会出现那个值。
 */
enum class ClickKind {
    /** 眼手协同：注视目标 + 捏合（OS 6 默认交互）。 */
    GAZE_PINCH,

    /** 近场直接捏合：手靠近物体后捏合。 */
    DIRECT_PINCH,

    /** 指尖戳：食指点在表面上。 */
    POKE,

    /** 手柄射线 + 扳机。 */
    RAY_PINCH,

    /** 鼠标等指针设备。 */
    POINTER,

    /** 平台没识别出交互方式（模拟器鼠标 2D 触摸就是它，KB 06 §4.1）。 */
    UNKNOWN,
}

/**
 * 一次点击的**来源通道**（只用于诊断，不参与命中判定）。
 *
 * 同一次"点一下"可能由三条路送来：平台手势、手柄射线、调试注入。
 * 记下来是为了在日志里能回答"这一下到底是手捏的还是手柄扣的"。
 */
enum class ClickSource {
    /** 平台空间手势流（`detectSpatialTapGesture` / `detectSpatialPointerEvent`）。 */
    PLATFORM,

    /** 手柄射线 / 旧的手部关节分类（本项目自建链路）。 */
    RAY,

    /** 调试通道注入（`hud tap` 一类指令）。 */
    DEBUG,
}

/**
 * 一次空间点击。
 *
 * ## 为什么只有"点"没有"射线"
 *
 * 平台的 `SpatialTapValue.position` 已经给到**表面上的三维落点**：注视落点、
 * 指尖接触点、手柄射线与碰撞体的交点都由平台算好了。所以领域层不需要再复算
 * "从眼/手出发的射线与平面求交"——那正是本项目此前"看着按钮却点不中"的根因之一
 * （射线未归一化、姿态晚一帧、两套几何各写一遍）。
 *
 * 需要的只有：**这个点落在哪块面上、面内的哪个格子**。
 *
 * @param pointM 落点（Stage 坐标，米）。必须是平台或射线给出的**世界落点**，
 *   不能是"面板中心"这类占位值 —— 占位值会让多按钮条永远只命中中间那一格。
 * @param kind 平台识别出的交互方式
 * @param source 从哪条通道送来（诊断用）
 */
data class SpatialClick(
    val pointM: Vec3,
    val kind: ClickKind,
    val source: ClickSource,
    /**
     * 平台命中的**实体名**（`SpatialTapValue.targetEntity?.getName()`），`null` = 平台没给目标。
     *
     * ## 为什么必须带出来（BUG-0307 H8）
     *
     * 把一行拆成独立小四边形之后，平台会直接告诉我们"点在哪个实体上"——
     * 这比"用 uv 反推第几行"少一道几何推算，也就少一类"低了一格"的误差。
     * 之前的实现把它丢掉了（`targetEntity` 只进日志），只有 uv 一条路可走。
     *
     * 空值语义：模拟器的鼠标输入恒为 `null`（KB 06 §4.1），产品路径必须能退化成
     * "按 uv 反推"，**不能**把 `null` 当"点空白"。
     */
    val targetEntityName: String? = null,

    /**
     * 这次点击**进入应用**的时刻（`System.currentTimeMillis()`，毫秒；`0` = 调用方没填）。
     *
     * 只用于诊断：M6「捏合→动作」= 动作执行时刻 − 本字段。平台不告诉我们手势发生时刻，
     * 所以这一条量的是"我们内部从收到到执行"的延迟，必须与"平台侧识别耗时"分开读。
     */
    val receivedAtMs: Long = 0L,
)

/**
 * 一块**可被空间点击认领的面**。
 *
 * ## 实现方的义务（三条，缺一即不算接入）
 *
 * 1. `contains` 与 `consume` 必须**共用同一套几何**（同一个姿态、同一组容差常量）；
 *    分别算两遍必然漂移成"看得见点不中"。
 * 2. `contains` 必须能回答"这个点是不是落在我这块面的厚度带内"：
 *    只判平面内矩形会让**面板后面的东西**被前面的面板抢走（点穿）。
 * 3. `consume` 只在真的处理了才返回 `true`；点了自己但没处理（比如点在按钮缝隙）
 *    返回 `false`，让路由继续往下问，或者由调用方当成"点空白"。
 *
 * 线程：只在帧循环（渲染线程）上调用。
 */
interface SpatialSurface {

    /**
     * 这块面的稳定标识（日志 / 调试通道 / 架构闸共用）。
     *
     * 必须与 [InteractiveSurfaceCatalog] 里登记的名字一致 —— 闸会逐条比对。
     */
    val surfaceId: String

    /** 这个落点是否落在本面上（含容差与厚度带）。 */
    fun contains(pointM: Vec3): Boolean

    /**
     * 认领一次点击。
     *
     * @return `true` = 这一下由本面处理（动作已执行）；`false` = 没处理
     */
    fun consume(pointM: Vec3): Boolean

    /**
     * 认领一次点击（**带完整点击**：需要 `targetEntityName` 的面覆写这一个）。
     *
     * 默认实现退化成只吃落点：绝大多数面（弹窗、播放条、平板）只需要"落在哪"，
     * 只有拆了行实体的面（HUD 四屏）才多一个"平台直接给了哪个实体"的信息。
     * 这样加这一天不需要改任何既有面的实现（`modular-decoupling.mdc`：新增可选能力给默认实现）。
     *
     * @param click 归一化后的点击（落点 + 源 + 平台目标实体）
     * @return `true` = 这一下由本面处理
     */
    fun consume(click: SpatialClick): Boolean = consume(click.pointM)
}
