package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3

/**
 * 一件**整件搬动的家具**的适配口（用户 2026-12-07 R5.6：3 s 自锁定抓握，整件跟手）。
 *
 * ## 为什么需要这个接口
 *
 * 星图白桌与传送门框搬的是**整块装置**，但它们各自住在不同的模块里
 * （`starmap` 的沙盘根 / `portal` 的门 rig）。抓握状态机（3 s 计时、同一部位才继续计时、
 * 松手即锁定）只能写一份，所以把"搬一件东西"收敛成这个接口：
 *
 * | 谁实现 | 搬的是什么 | 提交后写什么 |
 * | --- | --- | --- |
 * | `StarMapTableGrab` | 星图白桌（沙盘 + 控制台） | 沙盘锚点 + `CabinLayoutStore` |
 * | `PortalFrameGrab` | 传送门整扇（门框 + 门内窗面） | 门位姿（`CabinPortalRig.place`） |
 * | `PerchGrabPort` | 蜂鸟栖杆整根 | 栖杆底座 + 偏航（吸附到水平面） |
 * | `NectarGrabPort` | 天星花蜜整盆 | 花盆底面（吸附到水平面；不接受偏航，姿态恒平放） |
 *
 * 状态机在 [com.spacetraveler.tablet.CabinFurnitureGrab] 里，**不认识**任何一件具体家具。
 *
 * ## 拖动预览与提交必须分开
 *
 * 60 Hz 拖动期间只许写实体变换（[previewOffset]）：星图桌一旦每帧都走
 * `setAnchorOverride`，控制台背板 / 支臂也跟着搬，帧率与面板都会抖；门一旦每帧都重摆，
 * 采样历史清空 + 窗内宇宙重连，画面会闪。数据与写盘只在松手那一帧（[commit]）。
 *
 * ## 线程
 *
 * 只在帧循环里调用（与其它抓握一致）。
 */
interface FurnitureGrabPort {

    /**
     * 部位 id（`GrabCatalog` 的 id）：`starmap` / `portal`。
     *
     * 状态机用它做"同一部位才继续计时"，所以必须与 [GrabCatalog] 里的一致。
     */
    val partId: String

    /**
     * 本帧能不能抓：`false` = 家具还不存在 / 已被收起 / 正在被别人移动。
     *
     * 不可抓时状态机**直接跳过**这件家具（不能拿一个假锚点去判重叠，
     * 那会让"站在原点"被读成"扶着家具"）。
     */
    val available: Boolean

    /**
     * 抓握点（米，**内容空间**）：判"手有没有贴上去"与"往哪跟手"都用它。
     *
     * 手部帧在进入抓握判定前已由 `StageToContentFrame` 换算成内容空间（BUG-0328 §11），
     * 所以这里必须给内容空间坐标 —— 与实体变换同系，不要再换第二次。
     *
     * 星图桌是桌心，传送门是门框几何中心（离地 [anchorY]）。不可抓时没有意义。
     */
    val anchorM: Vec3

    /**
     * 抓握区半径（米）：以 [anchorM] 为球心，手球（半径 0.055 m）与它相交即算"贴住"。
     *
     * 取值来自各自的实物尺寸（桌半径 / 门框半宽），不要在这里统一成一个"通用手感"数值。
     *
     * 形状明显不是圆的装置（门框 / 桌面）应覆写 [shell] 用长方体，别把实物塞进球里。
     */
    val radiusM: Float

    /**
     * 本帧参与判定的**凸体近似**（缺省 = 以 [anchorM] 为心、[radiusM] 为半径的球）。
     *
     * 为什么给默认实现：多数家具件确实是"围着一个点的一团"（圆桌、门框外沿），
     * 用球就够；只有细长 / 扁平的件才需要长方体。默认实现让新增家具不必写形状代码
     * （`modular-decoupling.mdc`：可选能力用"接口 + 默认降级"）。
     *
     * @return 本帧的壳；`null` = 现在不可判定（家具没了 / 位姿不存在）
     */
    val shell: GrabShell?
        get() = if (available) GrabShell.Sphere(anchorM, radiusM) else null

    /**
     * 这件东西**要不要跟手腕一起转**（缺省 `true`）。
     *
     * `false` = 这件物体的姿态由别的规则决定，抓握只改位置。现行唯一一例是天星花蜜：
     * 花必须**永远平放**，否则鸟的吸食动作会歪（用户 2026-12-11 14:0x 明确要求），
     * 所以手腕怎么转，[previewOffset] 收到的偏航都必须是 0。
     *
     * 为什么把这条写进接口而不是让端口自己"偷偷忽略"：忽略掉之后
     * [com.spacetraveler.tablet.CabinFurnitureGrab] 的读数仍会显示"偏航=90°"，
     * 日志与实物对不上 —— 下次查"为什么花转了"会白查一轮。
     */
    val acceptsYaw: Boolean
        get() = true

    /**
     * 开始这一次拖动：捕获起始位姿。
     *
     * @return `false` = 现在其实搬不动（家具刚被拆 / 位姿还不存在），状态机会立刻松手
     */
    fun beginDrag(): Boolean

    /**
     * 拖动预览：把家具挪到"起始位姿 + 位移（+ 偏航）"。
     *
     * **只写实体变换**，不写数据、不写盘、不重建内容。
     *
     * @param deltaM 相对抓起那一刻的位移（米，内容空间）
     * @param yawRadians 相对抓起那一刻的偏航（弧度，绕 +Y，右手定则）
     */
    fun previewOffset(deltaM: Vec3, yawRadians: Float)

    /** 放弃这次拖动：家具**写回起始位姿**（没有提交过，所以不需要还原数据）。 */
    fun clearPreview()

    /**
     * 松手落位：把家具搬到"起始位姿 + 位移（+ 偏航）"并落盘。
     *
     * @return 是否真的提交了（`false` = 没有起点 / 家具已不在，调用方只记日志）
     */
    fun commit(deltaM: Vec3, yawRadians: Float): Boolean
}
