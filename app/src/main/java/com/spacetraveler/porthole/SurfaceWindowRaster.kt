package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.Entity
import com.spacetraveler.surface.SurfaceViewRasterizer
import com.spacetraveler.surface.adapter.SurfaceWindowMaterialSlot
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.WindowViewport

/**
 * 一扇窗的 T2 曲壳带实体与它的贴图槽。
 *
 * 贴图槽负责"换新图 → 关旧图"的顺序与失败降级（见 `SurfaceWindowMaterialSlot`），
 * 本类只持有它，避免在 [PortholeSpace] 里再写一遍贴图所有权逻辑。
 */
internal class SurfaceWindowEntry(
    /** 窗面四边形实体（挂在宇宙世界根下，不随天球姿态旋转）。 */
    val entity: Entity,
    /** 材质与当前贴图（每帧 / 每两帧换一次）。 */
    val slot: SurfaceWindowMaterialSlot,
) {
    /**
     * 这扇窗是否有一张贴图**正在后台建**（主线程读写，后台线程不碰）。
     *
     * 慢帧设备上 `TextureResource.create` 要 800 ms 以上；不设这道闸的话，
     * 每帧都会再提交一张，几秒后积压十几张，绑定时画面会"突然跳回好几秒前的地表"。
     */
    var uploadInFlight: Boolean = false

    /**
     * 上一次**真的写进实体变换**的窗面位姿；`null` = 还没写过。
     *
     * 建 rig 那一刻的 viewport 只是窗的初始形状。玩家随后用平板把窗拉大 / 缩小、
     * 或布置流程在启动后重排整墙窗时，四边形必须跟着变，否则它会停在旧尺寸上，
     * 表现就是"窗内边缘露出一圈星空"或"地表溢出画到墙上"（见 [applySurfaceWindowTransform]）。
     * 用整份位姿做判据（而不是只比宽高）：拖动 / 换墙也会改中心与朝向。
     */
    var appliedViewport: WindowViewport? = null

    /**
     * 上一张图所用的输入签名（"内容没变就不重画"判据，ADR-0017 §6.5.1 / BUG-0349）。
     *
     * 存在**逐窗**的 entry 上而不是 [PortholeSpace] 的成员里：签名的生命周期就是这块窗面
     * （换天体 / 重新挂窗时一起丢），而且 `PortholeSpace` 已是被预算表盯住的巨类
     * （`HostBudgetRules`：只许降不许升）。
     *
     * 只有画面不随时间变化的天体才写它（气巨 / 冰巨的云带、恒星的光球随时刻演变）。
     */
    var lastRasterInputs: SurfaceRasterInputs? = null

    /**
     * 上一次建光栅化任务时的图像宽度（纹素）；0 = 还没建过。
     *
     * 只用来识别"装配期降档 / 恢复"这个沿：变档时打一行日志，并把在途任务按新尺寸重建
     * （旧任务的缓冲拼不出当前档位的图）。
     */
    var lastRasterWidthPx: Int = 0

    /** 这块窗面因"输入未变"整扇跳过的累计次数（读数用，口径见 [PortholeSpace.surfaceRasterStatsOf]）。 */
    var unchangedSkipCount: Long = 0L
}

/**
 * 一扇窗**在途**的光栅化任务：一张图由 [SurfaceRasterWorker] 一次画完。
 *
 * ## 为什么不直接把几何存在 [SurfaceViewRasterizer.SliceJob] 里
 *
 * `SliceJob` 只管"画"，不关心这扇窗的贴图槽与 id。任务类把三者绑在一起，
 * 让 `PortholeSpace` 的提交循环只写一行 `rasterWorker.submit(task)`，
 * 不需要在回调里重新找 entry / 重新算宽高。
 *
 * ## [entry] 为什么是可变的
 *
 * 窗面四边形可能被重建（换天体、换材质、贴图失败降级），重建后是新实例。
 * 主线程每帧用最新实例覆盖它，避免把图画进一个已经不在场景里的实体。
 *
 * ## 线程
 *
 * [submitted] / [entry] 只由主线程读写；[cancelled] 由主线程置位、后台线程读取，
 * 所以它必须是 `@Volatile`（不置位的任务会白算完一张 135 ms 的图）。
 *
 * @param windowId 舷窗 id（写回"上次光栅化时刻"与"上次帧号"的键）
 * @param entry 窗面四边形与贴图槽（完成时才往里上传）
 * @param widthPx 这张图的宽（纹素）；与 [heightPx] 一起判定能否复用
 * @param heightPx 这张图的高（纹素）
 * @param job 光栅化本体（几何在构造时冻结）
 */
internal class SurfaceRenderTask(
    val windowId: Long,
    var entry: SurfaceWindowEntry,
    val widthPx: Int,
    val heightPx: Int,
    val job: SurfaceViewRasterizer.SliceJob,
) {
    /**
     * 是否已经交给 [SurfaceRasterWorker]（主线程读写）。
     *
     * 候选窗每帧都会重新排进 `pending`（因为"上次光栅化时刻"要等**完成**才写回），
     * 没有这个标记就会每帧重复提交同一个任务，把后台队列撑成长队。
     */
    var submitted: Boolean = false

    /**
     * 是否已被取消（主线程置位、后台线程读）。
     *
     * 三个来源：窗休眠 / 换天体（整表清空）/ 换尺寸（尺寸变了旧缓冲拼不出正确图）。
     * 后台线程在每块之间读它，最多再算一块（6 ms）就退出。
     */
    @Volatile var cancelled: Boolean = false
}

/**
 * 一扇窗在本帧的曲壳带**候选**：判定已经过了（[PortholeSpace.showSurfaceView] 阶段 A），
 * 但还没决定"这一帧轮不轮得到它画"（阶段 B 的帧预算）。
 *
 * ## 为什么要把候选与绘制拆开
 *
 * 3 扇窗同时到点时，一帧要付 3 份光栅化（实测 567–1008 ms，BUG-0065）。
 * 拆开之后，判据只负责"该不该画"，帧预算负责"这一帧画得动几扇"，
 * 被延后的窗下一帧按"最久未刷新优先"补上 —— 画面只会晚半秒到一帧，不会卡死。
 *
 * @param windowId 舷窗 id（写回"上次光栅化时刻"的键）
 * @param peripheral 是否外周窗（B 档；排序时让注视窗优先）
 * @param entry 窗面四边形实体与贴图槽（阶段 B 要往里 `upload`）
 * @param viewport 窗面位姿（阶段 B 才换到天球坐标，所以这里存 Stage 版本）
 * @param hasTexture 是否已经有一张可显示的图（决定排序优先级）
 * @param lastNanos 上一次真的光栅化这一扇的时刻（纳秒，`null` = 从没画过）
 * @param inputs 这一轮光栅化输入的量化签名（`null` = 画面随时间变化，不参与"内容未变"判据）；
 *   任务真正建起来时写回 `lastRasterInputByWindow`，下一帧才可能判"未变"
 */
internal class PendingSurfaceRaster(
    val windowId: Long,
    val peripheral: Boolean,
    val entry: SurfaceWindowEntry,
    val viewport: WindowViewport,
    val hasTexture: Boolean,
    val lastNanos: Long?,
    val inputs: SurfaceRasterInputs?,
)

/**
 * T2 窗面图像的基础宽度（纹素）。
 *
 * 128：144 宽时单帧光栅化 30.9 ms（离线预览实测，144×108，JVM 服务端 JIT），
 * 128×59 约 15–20 ms。分辨率再往下压（96）会让地平线出现明显锯齿。
 *
 * 成本不再靠"每 2 帧抽一帧"摊平 —— 那个做法的实际刷新率随帧率漂移
 * （模拟器 ~12 次/s、真机 72 Hz 时 36 次/s，等于把帧预算全吃掉），
 * 现在按 [SURFACE_VIEW_MIN_INTERVAL_MS] 的**时间间隔**节流。
 */
internal const val SURFACE_VIEW_BASE_WIDTH_PX = 128

/** 窗面图像的宽度范围（纹素），按窗的宽高比反算高度时夹在这里。 */
internal const val SURFACE_VIEW_MIN_HEIGHT_PX = 48
internal const val SURFACE_VIEW_MAX_HEIGHT_PX = 160

/** 图像宽度的下限（纹素）：半分辨率装配档也不低于 64（96 会让地平线出现明显锯齿）。 */
internal const val SURFACE_VIEW_MIN_WIDTH_PX = 64

/**
 * 两次窗面重烘之间的**最小时间间隔**（毫秒）。
 *
 * ## 为什么按时间而不是按帧号（2026-11-03 改）
 *
 * 原实现是"每 2 帧刷一次"。光栅化的成本是**每帧定额**（128×59 约 15–20 ms），
 * 所以每 2 帧刷一次在 72 Hz 下等于 36 次/s × 20 ms = 每帧 10 ms —— 直接把
 * 13.9 ms 的帧预算吃掉大半；同一份代码在模拟器（~24 fps）上只有 12 次/s，
 * 两个环境的行为差 3 倍，而日志里看不出差别。
 *
 * ## 为什么是 200 ms
 *
 * - 5 次/s 的刷新率：T2 带里飞船每帧只移动米级、贴图内容是"缓慢放大的地表"，
 *   5 Hz 完全看不出卡顿；
 * - 单次 20 ms ⇒ 摊到每秒 100 ms，占一个核 10%，留出余量给真机（更慢）与其它层。
 *
 * 想更顺滑就往下调，但要同时接受"每次刷新都在主线程上占一帧"这件事：
 * 40 ms 以下会开始掉帧。
 */
internal const val SURFACE_VIEW_MIN_INTERVAL_MS = 200L

/** [SURFACE_VIEW_MIN_INTERVAL_MS] 的纳秒形式（`System.nanoTime()` 直接比较用）。 */
internal const val SURFACE_VIEW_MIN_INTERVAL_NANOS = SURFACE_VIEW_MIN_INTERVAL_MS * 1_000_000L

/**
 * **外周窗（B 档）**曲壳带窗面图像的最短刷新间隔（毫秒）。
 *
 * 400 ms = 全质量档的一半。依据：曲壳带是"缓慢放大的地表"，5 Hz 已经看不出卡顿；
 * 外周窗既不在注视中心、又只占视野边上一块，2.5 Hz 的放大速度差异察觉不到，
 * 却能把一次 15–20 ms 的主线程光栅化省掉一半（6 扇窗全在外周时 90–120 ms/次 → 45–60 ms/次）。
 *
 * 不要调到 1 s 以上：进 T2 带 / 转头扫过外周窗时，会看到地表"一格一格地"追赶（B 档的 10 Hz
 * 星尘降频是同一个道理，但地表变化更慢、更难察觉，所以这里比星尘还能再慢一倍）。
 */
internal const val SURFACE_VIEW_PERIPHERAL_INTERVAL_MS = 400L

/** [SURFACE_VIEW_PERIPHERAL_INTERVAL_MS] 的纳秒形式。 */
internal const val SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS =
    SURFACE_VIEW_PERIPHERAL_INTERVAL_MS * 1_000_000L

/**
 * 外周窗曲壳带的**隔帧下限**：两次光栅化之间至少隔 2 帧（= 最多每两帧画一次）。
 *
 * ## 为什么时间下限还不够
 *
 * 时间节流只在**帧率高于阈值**时有效。2026-11-07 在模拟器 T2 带实测：6 扇窗曲壳带
 * 一帧要 ≈1.2 s，远大于 400 ms —— 于是每帧都满足时间判据，外周窗一次也省不下。
 * 反过来，真机 72 Hz（14 ms/帧）时 400 ms 是 28 帧，隔帧判据早就满足，时间判据才是主导。
 *
 * 两条判据**并联**（都要满足）才能让"外周窗比注视窗少画"在慢帧与快帧设备上都成立：
 *
 * | 设备 | 主导判据 | 实际刷新 |
 * | --- | --- | --- |
 * | 真机 72 Hz | 400 ms | 2.5 Hz |
 * | 模拟器 T2 带（≈0.8 Hz） | 隔 2 帧 | 0.4 Hz |
 */
internal const val SURFACE_VIEW_PERIPHERAL_FRAME_GAP = 2L

/**
 * 一帧里留给曲壳带**光栅化 + 上传**的时间预算（纳秒）。
 *
 * ## 为什么需要帧预算（2026-11-10，BUG-0065）
 *
 * [SURFACE_VIEW_MIN_INTERVAL_MS] / [SURFACE_VIEW_PERIPHERAL_FRAME_GAP] 只回答"该不该画"。
 * 3 扇窗同时到点时它们会一起通过判据，于是一帧付 3 份光栅化 —— 模拟器实测 567–1008 ms，
 * 帧率塌到 0.8 Hz，而帧率一塌，下一帧的时间判据又全部满足（正反馈）。
 *
 * 帧预算回答的是另一个问题：**这一帧画得动几扇**。超预算的窗延后到下一帧，
 * 按"最久未刷新优先"补上（见 `PendingSurfaceRaster` 的排序）。
 *
 * ## 为什么是 6 ms（2026-12-11 改，原来是 25 ms）
 *
 * 旧值 25 ms 是按"真机 72 Hz 整帧 13.9 ms、允许独占两帧"定的。真机实测
 * （[`perf/2026-12-11-real-device-near-body-frame-budget.md`](../../../../../../docs/perf/2026-12-11-real-device-near-body-frame-budget.md)）：
 * PICO Space Pro 的显示模式是 4160×2176 @ **90 Hz**（vsync 11.1 ms），
 * 于是 25 ms 预算是 **2.25 个整帧**，一帧就把后续两帧一起吃掉 —— 800 m 处
 * 帧间隔 p95 33.3 ms、`t2Raster` 单次 22.9 ms（p95 25.6）正好对上这个常量。
 *
 * 设计侧早有同一结论：`docs/design/frame-scheduling.md` §12 列明
 * "90 Hz 才是真机预算（11.1 ms），`SURFACE_VIEW_FRAME_BUDGET_NANOS`（25 ms）同理要重标"。
 * 取 **6 ms ≈ 11.1 ms 的一半**：曲壳带只是窗外若干层里的一层，把它压在半帧以内，
 * 剩下的半帧留给动力学 / 天体 / 天空 / 平台 present。72 Hz 设备上 6 ms 同样在半帧以内
 * （13.9 / 2 = 7.0 ms），所以一个常量对两种刷新率都成立。
 *
 * 代价是**一幅图的完成时间变长**（64 px 窗面在 800 m 处约 3 ms/行 ⇒ 6 ms 只推 2 行，
 * 整幅 ≈ 22 帧 ≈ 0.25 s）。这与 T2 本来的 200 ms 抽帧同量级，
 * 而"每帧多摊 19 ms"换来的卡顿是玩家直接能看见的 —— 按 `first-principles.mdc` 原则 2
 * （连续、不硬切）这里选"图旧一点但帧率稳"。
 *
 * 第一扇**永远会画**（不看预算）：一扇都不画时窗面会停在旧图，而"该画却总被延后"
 * 在日志里与"判据没通过"长得一模一样，排查成本远高于多花一帧。
 */
internal const val SURFACE_VIEW_FRAME_BUDGET_NANOS = 6_000_000L

/** 一扇窗在这一轮刷新里的曲壳带决策（ADR-0017 §6.5 的 A / B / C 三档落点 + 内容判据）。 */
internal enum class SurfaceRasterDecision {
    /** 本帧要光栅化并上传一张新图。 */
    DRAW,

    /** 非外周窗、未到 [SURFACE_VIEW_MIN_INTERVAL_MS]：常规抽帧（不算降档收益）。 */
    THROTTLE_CADENCE,

    /** 外周窗（B 档）：时间与隔帧两条判据没同时满足（算 B 档收益）。 */
    THROTTLE_PERIPHERAL,

    /** 休眠窗（C 档）：Portal 已关、窗面是玻璃，这一轮整扇省掉（算 C 档收益）。 */
    SKIP_DORMANT,

    /**
     * 输入与上一张图**完全相同**：这一帧重算必然得到逐像素相同的图，整扇省掉
     * （ADR-0017 §6.5.1「几何未变 ⇒ 整扇跳过」，BUG-0349）。
     */
    SKIP_UNCHANGED,
}

/**
 * 一次 T2 窗面光栅化的**全部输入**的量化签名。
 *
 * ## 为什么需要它（BUG-0349）
 *
 * 时间判据（`elapsed >= 200 ms`）在低帧率下恒成立：冷进程进 T3 实测 770 ms/帧，
 * 于是每帧都把全部窗重新光栅化（约 500 ms/帧），帧率更低 ⇒ 判据下次更容易成立。
 * 而静止悬停时这些重算得到的图**逐像素相同** —— 纯浪费。
 *
 * ## 为什么用 [LongArray] 而不是一堆具名 `Double`
 *
 * 判据是"完全相同"而不是"近似"，所以每一维必须先**量化**再比较（浮点抖动会让
 * 永不相等）。量化之后 `contentEquals` 是唯一需要的操作，字段名只出现在
 * [surfaceRasterInputsOf] 的注释里，不再参与判等。
 *
 * ## 槽位顺序（[surfaceRasterInputsOf] 必须与这里一致）
 *
 * | 槽 | 内容 | 量化 |
 * | --- | --- | --- |
 * | 0–2 | 眼位（Stage，米） | ×1000 → 毫米 |
 * | 3–5 | 窗面中心（Stage，米） | ×1000 → 毫米 |
 * | 6–8 | 窗面右轴 | ×1e6 |
 * | 9–11 | 窗面上轴 | ×1e6 |
 * | 12–13 | 窗面半宽 / 半高（米） | ×1000 → 毫米 |
 * | 14–17 | 天球姿态四元数 | ×1e6 |
 * | 18–20 | 眼→天体中心单位方向（天球系） | ×1e6 |
 * | 21–22 | 眼到球心距离 / 天体半径（米） | ×1000 → 毫米 |
 *
 * 天体身份不进签名：换天体时调用方会整体清空这张表（`surfaceTextureBodyLabel` 同一条路径）。
 *
 * @param quantized 量化后的输入向量（长度固定 23）
 */
internal class SurfaceRasterInputs(private val quantized: LongArray) {
    override fun equals(other: Any?): Boolean =
        other is SurfaceRasterInputs && quantized.contentEquals(other.quantized)

    override fun hashCode(): Int = quantized.contentHashCode()
}

/** 1 毫米对应的整数刻度（眼位 / 半径 / 窗面尺寸的量化单位）。 */
private const val QUANT_MILLIMETER = 1000.0

/** 单位方向 / 四元数的量化刻度（1e-6 ≈ 0.06 mm 在 6371 km 尺度上的角分辨率余量）。 */
private const val QUANT_UNIT = 1e6

/**
 * 把一帧的窗面光栅化输入压成 [SurfaceRasterInputs]。
 *
 * 槽位顺序见 [SurfaceRasterInputs] 的表格，两处必须同时改。
 *
 * @param eyeStageM 眼睛在 Stage 的位置（米）—— 光栅化时会被换到天球系
 * @param viewport 窗面位姿（Stage）
 * @param skyToStage 天球 → Stage 的姿态（窗面位姿换到天球系要用它）
 * @param centerDirectionUnit 眼 → 天体中心单位方向（**天球系**）
 * @param eyeDistanceM 眼到球心距离（米，与 painter 同一次读数的渲染米）
 * @param radiusM 天体半径（米，渲染米）
 */
internal fun surfaceRasterInputsOf(
    eyeStageM: DoubleVec3,
    viewport: WindowViewport,
    skyToStage: FlightQuat,
    centerDirectionUnit: DoubleVec3,
    eyeDistanceM: Double,
    radiusM: Double,
): SurfaceRasterInputs {
    fun mm(value: Double): Long = Math.round(value * QUANT_MILLIMETER)
    fun unit(value: Double): Long = Math.round(value * QUANT_UNIT)
    return SurfaceRasterInputs(
        longArrayOf(
            mm(eyeStageM.x), mm(eyeStageM.y), mm(eyeStageM.z),
            mm(viewport.centerM.x), mm(viewport.centerM.y), mm(viewport.centerM.z),
            unit(viewport.rightAxis.x), unit(viewport.rightAxis.y), unit(viewport.rightAxis.z),
            unit(viewport.upAxis.x), unit(viewport.upAxis.y), unit(viewport.upAxis.z),
            mm(viewport.halfWidthM), mm(viewport.halfHeightM),
            unit(skyToStage.x.toDouble()), unit(skyToStage.y.toDouble()),
            unit(skyToStage.z.toDouble()), unit(skyToStage.w.toDouble()),
            unit(centerDirectionUnit.x), unit(centerDirectionUnit.y), unit(centerDirectionUnit.z),
            mm(eyeDistanceM), mm(radiusM),
        ),
    )
}

/**
 * 窗面图像的像素宽度：装配期降到 [SURFACE_VIEW_BASE_WIDTH_PX] 的一半。
 *
 * 依据见 `landing-and-terrain.md` §6.5.1 约束 2：进 T3 的过渡期 T2 只是"顶住画面"，
 * 清晰度不是判据、帧预算才是（等效像素数 1/4）。接管完成后的首帧必须回到全宽度，
 * 由调用方在 `setSurfaceRasterLowDetail(false)` 之后自然发生。
 *
 * @param lowDetail 是否处于装配期（`true` = 半分辨率）
 * @return 图像宽度（纹素）
 */
internal fun surfaceRasterWidthPx(lowDetail: Boolean): Int =
    if (lowDetail) {
        (SURFACE_VIEW_BASE_WIDTH_PX / 2).coerceAtLeast(SURFACE_VIEW_MIN_WIDTH_PX)
    } else {
        SURFACE_VIEW_BASE_WIDTH_PX
    }

/**
 * 按窗的宽高比反算图像高度（纹素），上下限随 [widthPx] 同比例缩放。
 *
 * 直接沿用 128 px 时的固定上下限（48–160）会破坏宽高比：半分辨率下 0.46 的宽高比
 * 算出来是 29 行，被 48 的下限一夹，图就被纵向拉伸 —— 地平线会变形。
 *
 * @param halfWidthM 窗面半宽（米）
 * @param halfHeightM 窗面半高（米）
 * @param widthPx 图像宽度（纹素）
 * @return 图像高度（纹素）
 */
internal fun surfaceRasterHeightPx(halfWidthM: Double, halfHeightM: Double, widthPx: Int): Int {
    if (halfWidthM <= 0.0) return SURFACE_VIEW_MIN_HEIGHT_PX
    val scale = widthPx.toDouble() / SURFACE_VIEW_BASE_WIDTH_PX.toDouble()
    val minHeight = (SURFACE_VIEW_MIN_HEIGHT_PX * scale).toInt().coerceAtLeast(1)
    val maxHeight = (SURFACE_VIEW_MAX_HEIGHT_PX * scale).toInt().coerceAtLeast(minHeight)
    return (widthPx * (halfHeightM / halfWidthM)).toInt().coerceIn(minHeight, maxHeight)
}

/**
 * 判定一扇窗这一轮要不要重烘曲壳带窗面。
 *
 * ## 为什么抽成纯函数
 *
 * 「休眠档到底省了什么」只能在设备上数主线程毫秒，但**"省不省"这件事本身必须能被单测钉住**。
 * 旧实现把判据写在 `showSurfaceView` 的循环里，只认 `rig.peripheral`、不认 `rig.dormant`：
 * 一扇 Portal 已关的休眠窗照样每 200 ms 花 15–20 ms 光栅化一张没人看的图
 * （6 扇窗全休眠时占满一个核，BUG-0052）。判据抽出来之后，加档位的人必须在这里加分支。
 *
 * ## 判定顺序（顺序本身是语义）
 *
 * 1. **休眠优先**：放在 `hasTexture` 之前 —— 休眠窗不存在"首帧必须有图"的理由；
 * 2. **没贴图必画**：时间判据对一个还没有图的窗没有意义（否则窗面是空的）；
 * 3. **输入没变就不画**：有图且输入的量化签名与上一张相同 ⇒ 重算必然得到同一张图
 *    （ADR-0017 §6.5.1，BUG-0349：低帧率下时间判据恒成立，这条是唯一能止住浪费的闸）；
 * 4. **外周窗双判据并联**：时间与隔帧要同时满足，理由见 [SURFACE_VIEW_PERIPHERAL_FRAME_GAP]；
 * 5. **注视窗按最小间隔**：常规 5 Hz 抽帧。
 *
 * @param dormant 该窗是否休眠（C 档，Portal 已关）
 * @param peripheral 该窗是否外周（B 档，在注视区外、视锥内）
 * @param hasTexture 该窗是否已经有一张可复用的窗面图
 * @param elapsedNanos 距该窗上次光栅化的纳秒数；从没画过传 [Long.MAX_VALUE]（**不要**传 `Long.MIN_VALUE`：`now - MIN_VALUE` 会溢出成负数）
 * @param framesSinceLastRaster 距该窗上次光栅化的帧数；从未画过传 [Long.MAX_VALUE]
 * @param inputUnchanged 本帧光栅化输入与上一张图是否**完全相同**（只在画面不随时间变化的天体上传 `true`）
 */
internal fun surfaceRasterDecision(
    dormant: Boolean,
    peripheral: Boolean,
    hasTexture: Boolean,
    elapsedNanos: Long,
    framesSinceLastRaster: Long,
    inputUnchanged: Boolean = false,
): SurfaceRasterDecision =
    when {
        dormant -> SurfaceRasterDecision.SKIP_DORMANT
        !hasTexture -> SurfaceRasterDecision.DRAW
        inputUnchanged -> SurfaceRasterDecision.SKIP_UNCHANGED
        peripheral &&
            (elapsedNanos < SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS ||
                framesSinceLastRaster < SURFACE_VIEW_PERIPHERAL_FRAME_GAP) ->
            SurfaceRasterDecision.THROTTLE_PERIPHERAL
        !peripheral && elapsedNanos < SURFACE_VIEW_MIN_INTERVAL_NANOS ->
            SurfaceRasterDecision.THROTTLE_CADENCE
        else -> SurfaceRasterDecision.DRAW
    }
