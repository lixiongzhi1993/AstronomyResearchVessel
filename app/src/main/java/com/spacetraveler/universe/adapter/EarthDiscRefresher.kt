package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.PhaseBasis
import com.spacetraveler.platform.RenderReserve
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.skin.EarthSkin
import java.util.concurrent.Executor
import kotlin.math.cos

/**
 * 地球圆面（T0）**按观察者重烘**的调度器（BUG-0149 方案 A）。
 *
 * ## 它解决什么
 *
 * 圆面贴图是"正交投影的真实反照率"：它把**正对观察者的那半球**烘进一张 256×256 的图。
 * 一旦烘死，观察者换到地球另一侧时仍然显示原来那半球 —— `planet 8 2` 永远画非洲、
 * `planet 40 2`（T1 球面代理）画当下真正面对的那半球，12° 跨带溶解时大洲"挪位置"。
 *
 * 所以这里做一件很窄的事：**观察方向变了超过一档就重烘一次圆面槽**，烘完再把
 * 每个窗的天体材质换绑到新图集。它不碰几何（几何由 `BodyImpostorMesh` 自己按
 * `phaseBasisOf` 算，见那里的注释）。
 *
 * ## 为什么必须异步
 *
 * 模拟器实测（2026-11-20，`圆面图集: 建图耗时` 那行）：整张 512×256 图集
 * `通用槽=335 ms`、`上传=158 ms`。重烘地球槽时通用槽走像素缓存（几乎为零），
 * 于是**填充约 150 ms + 上传约 158 ms**。放在主线程就是一次两三百毫秒的卡顿。
 * 所以填充与 `TextureResource.create` 都在
 * [EarthDiscRefresher] 的后台线程上做完，主线程只做一次 `setBaseColorTexture` 换绑。
 *
 * ## 触发时机
 *
 * 方向相差超过 [EarthDiscRefreshPolicy.REBAKE_MIN_ANGLE_DEG]（默认 10°）才重烘：
 * 10° 的半球位移在 12° 圆面上约等于把圆面平移了 1/5 个直径，
 * 大洲一定会"跳一下"；但朝这个方向再细就没有意义（烘一次要 300 ms）。
 * 烘焙期间来的新请求合并成一次（只保留最后一个方向），避免积压。
 *
 * ## 失败与销毁
 *
 * - `TextureResource.create` 失败：保留旧图（画面停在上一档），2 s 内不重试，避免刷日志；
 * - [dispose] 之后到达的结果直接关闭，不再碰已销毁的实体（与 `PortholeSpace.disposed` 同一约定）。
 *
 * @param skin 真实地球皮肤
 * @param staticSlots 除地球槽外所有槽的像素（[staticDiscSlotPixels]）。**传函数而不是数组**：
 *   首次取用要现算四张行星圆面（真机 5020 ms），只能落在本类的后台线程上；传一份已算好的数组
 *   等于要求调用方在主线程先付这笔钱（BUG-0342 的 ANR 就是这么来的）
 * @param executor 后台烘焙线程（必须是**单线程**：贴图按提交顺序生效）
 * @param postToMain 把结果回投到主线程（`Handler(Looper.getMainLooper())::post`）
 * @param onTextureReady 主线程尝试换绑，返回 true 后才更新当前图与历史。贴图所有权留在调度器内。
 * @param minAngleDeg 重烘角阈值（度），默认 [EarthDiscRefreshPolicy.REBAKE_MIN_ANGLE_DEG]
 */
internal class EarthDiscRefresher(
    private val skin: EarthSkin,
    private val staticSlots: () -> IntArray,
    private val executor: Executor,
    private val postToMain: (Runnable) -> Unit,
    private val onTextureReady: (TextureResource) -> Boolean,
    private val minAngleDeg: Double = EarthDiscRefreshPolicy.REBAKE_MIN_ANGLE_DEG,
) {

    /**
     * 上一次**真正烘进贴图**的观察基；初值 = 图集首建用的 [PhaseBasis.DEFAULT_VIEW]。
     *
     * 存整份基而不是只存方向：圆面贴图的 u / v 由基的 `east / north` 决定，
     * 只比 outward 会漏掉"方向没变、滚转变了"这一档（`SkyToBodyFrame.basisToBody` 的注释）。
     */
    private var appliedView: PhaseBasis = PhaseBasis.DEFAULT_VIEW

    /**
     * 上一次**真正烘进贴图**的云层输入；`null` = 那张图没有云。
     *
     * 与 [appliedView] 分开记：云层不随观察者变，但"图集首建时还没有云数据"这一档
     * （`ProxyBodies` 先建、之后才拿到行星系）必须能触发一次重烘 —— 否则会一直停在
     * "没有云的圆面"上，正是 BUG-0156 复现 #4 的"远看地球完全没有云"。
     */
    private var appliedCloud: DiscCloudInput? = null

    // 12 张 1536×256 RGBA8 历史图约 18 MiB，不含驱动开销。回收不影响当前图。
    private val history = DiscAtlasHistory<TextureResource> { TextureBinding.retire(it, "地球圆面历史图") }
    private val clearHistory = RenderReserve.onTrim(history::clear)
    var current: TextureResource? = null
        private set

    /** 是否有一张图正在后台烘（主线程读写，后台线程不碰）。 */
    private var inFlight: Boolean = false

    /** 烘焙期间收到的最后一个观察基；`null` = 没有排队的请求。 */
    private var pendingView: PhaseBasis? = null

    /** 烘焙期间收到的最后一个云层输入（与 [pendingView] 一起排队）。 */
    private var pendingCloud: DiscCloudInput? = null

    /** 已经销毁：后台结果回来时直接关掉贴图，不再回调。 */
    @Volatile private var disposed: Boolean = false

    /** 失败后到这个时刻之前不再重试（`System.nanoTime()`）；0 = 允许重试。 */
    private var retryAllowedNanos: Long = 0L

    /** 是否已经打过一次失败日志（同一类失败只打一行）。 */
    private var failureLogged: Boolean = false

    /** 累计重烘次数（只用于日志读数）。 */
    var bakeCount: Int = 0
        private set

    /**
     * 请求把圆面重烘成"正对 [view] 的那半球"，并叠上 [cloud] 这一层云。
     *
     * 不满足阈值、已有烘焙在跑、或已销毁时直接返回；**不会**阻塞调用方。
     *
     * ## 两个独立的触发条件
     *
     * | 条件 | 为什么要烘 |
     * | --- | --- |
     * | 观察方向偏离 ≥ [minAngleDeg] | 半球换了，大洲会"挪位置"（BUG-0149） |
     * | [cloud] 与上一张图不同 | 图集首建时还没有云数据，不重烘就永远没有云（BUG-0156 #4） |
     *
     * 云层比较的是**整个 [DiscCloudInput]**（种子 + 云量）：换系统 / 云量随天气变
     * 都会让这一张图过期。
     *
     * @param view 天体固定系里的观察基（生产侧由天球方向经 `SkyToBodyFrame.basisToBody` 得到）
     * @param cloud 云层输入；`null` = 这张图不画云
     */
    fun request(view: PhaseBasis, cloud: DiscCloudInput? = null) {
        if (disposed) return
        if (inFlight) {
            // 合并：烘焙期间每帧都可能来一个方向，只保留最新的那个
            pendingView = view
            pendingCloud = cloud
            return
        }
        if (System.nanoTime() < retryAllowedNanos) return
        val angleChanged = EarthDiscRefreshPolicy.shouldRebake(appliedView.outward, view.outward, minAngleDeg)
        if (!angleChanged && cloud == appliedCloud) return
        val hit = history.take(view, cloud)
        if (hit != null) {
            if (hit.texture.valid && applyAtlas(hit.texture, hit.view, hit.cloud)) {
                Log.i(TAG_EARTH_DISC, "PORTHOLE-SPACE: 地球圆面复用 免烘焙和上传 累计重烘=$bakeCount")
                return
            }
            TextureBinding.retire(hit.texture, "地球圆面复用失败")
        }
        submit(view, cloud)
    }

    /** 先换绑再移交旧图，任何失败都保留当前图及其观察基。 */
    private fun applyAtlas(texture: TextureResource, view: PhaseBasis, cloud: DiscCloudInput?): Boolean {
        val bound = runCatching { onTextureReady(texture) }
            .onFailure { Log.w(TAG_EARTH_DISC, "PORTHOLE-SPACE: 地球圆面换绑失败", it) }
            .getOrDefault(false)
        if (!bound) return false
        current?.let { old ->
            if (RenderReserve.enabled && old.valid) history.keep(old, appliedView, appliedCloud)
            else TextureBinding.retire(old, "地球圆面换下")
        }
        current = texture
        appliedView = view
        appliedCloud = cloud
        val queuedView = pendingView
        val queuedCloud = pendingCloud
        pendingView = null
        pendingCloud = null
        // 排队的请求如果已经偏离新图，立刻接着烘（例如快速绕行时）
        if (queuedView != null && !disposed) request(queuedView, queuedCloud)
        return true
    }

    /** 停止接受新请求；正在跑的那次回来时会被丢弃并关闭贴图。 */
    fun dispose() {
        disposed = true
        clearHistory()
        TextureBinding.retire(current, "地球圆面拆场")
        current = null
        pendingView = null
        pendingCloud = null
    }

    /** 提交一次后台烘焙。 */
    private fun submit(view: PhaseBasis, cloud: DiscCloudInput?) {
        inFlight = true
        executor.execute {
            // `runCatching` 收所有 Throwable：平台在显存池紧张时抛的是运行时异常，
            // 烘焙线程上漏出去会让整个 executor 静默死掉（之后再也不重烘）
            val result =
                runCatching {
                    createBodyDiscAtlas(
                        earthSkin = skin,
                        // 整份基原样传下去：east / north 决定贴图朝向，不能被重新推导
                        earthView = view,
                        // 现场取：首次烘焙时静态槽还没算过，这笔钱只能花在本后台线程上
                        staticSlotPixels = staticSlots(),
                        earthCloud = cloud,
                    )
                }
            postToMain { finish(result.getOrNull(), view, cloud, result.exceptionOrNull()) }
        }
    }

    /**
     * 后台结果回到主线程后的收尾。
     *
     * @param texture 新图集；`null` = 烘焙失败
     * @param view 这次烘的观察基
     * @param cloud 这次烘的云层输入
     * @param error 失败原因；`null` = 成功
     */
    private fun finish(
        texture: TextureResource?,
        view: PhaseBasis,
        cloud: DiscCloudInput?,
        error: Throwable?,
    ) {
        inFlight = false
        if (disposed) {
            texture?.let { runCatching { it.close() } }
            return
        }
        if (texture == null) {
            retryAllowedNanos = System.nanoTime() + FAILURE_COOLDOWN_NANOS
            if (!failureLogged) {
                failureLogged = true
                Log.w(TAG_EARTH_DISC, "PORTHOLE-SPACE: 地球圆面重烘失败（保留上一档）-> ${error?.message}")
            }
            return
        }
        failureLogged = false
        bakeCount++
        // 多扇窗共享同一贴图。只有成功转全局的图才能跨材质、跨实体复用。
        val retained = runCatching { texture.toGlobal() }
            .onFailure { Log.w(TAG_EARTH_DISC, "PORTHOLE-SPACE: 地球圆面保留失败", it) }.isSuccess
        if (!retained || !applyAtlas(texture, view, cloud)) {
            TextureBinding.retire(texture, "地球圆面换绑失败")
            retryAllowedNanos = System.nanoTime() + FAILURE_COOLDOWN_NANOS
            return
        }
        Log.i(TAG_EARTH_DISC, "PORTHOLE-SPACE: 地球圆面重烘生效 中心=${view.outward} 累计=$bakeCount")
        if (cloud != lastBakedCloud) {
            Log.i(
                TAG_EARTH_DISC,
                "PORTHOLE-SPACE: 地球圆面云层 " +
                    (cloud?.let { "云量=${"%.2f".format(it.coverage)} 种子=${it.seed}" } ?: "无（不画云）"),
            )
            lastBakedCloud = cloud
        }
    }

    /**
     * 最近一次烘进贴图的云层；`null` = 那张图没有云。
     *
     * 只用于"云层变了吗"的日志（每换一次打一行）。与 [appliedCloud] 的分工：
     * [appliedCloud] 由 `noteApplied` 在换绑成功后写、决定"要不要再烘"；
     * 这个在烘焙结果回到主线程时写、只描述"最近烘出来的是什么"。
     */
    private var lastBakedCloud: DiscCloudInput? = null

    companion object {
        /** 失败后的冷却（纳秒，2 s）：一次烘焙约 300 ms，没有理由比它更频繁地重试。 */
        const val FAILURE_COOLDOWN_NANOS: Long = 2_000_000_000L
    }
}

/**
 * 重烘时机判据（**纯函数**，JVM 可测）。
 *
 * 与 [EarthDiscRefresher] 分开的理由：阈值是"观感取舍"，而调度器的线程 / 生命周期
 * 逻辑很难在单测里表达。把判据抽出来之后，"10° 才重烘、9° 不重烘"能被直接断言。
 */
internal object EarthDiscRefreshPolicy {

    /**
     * 重烘角阈值（度）：**10°**。
     *
     * 为什么是 10°：12° 圆面上，观察方向偏 10° 等于"圆面中心的地理位置挪了 10° 弧长"，
     * 约 1 100 km —— 大洲轮廓的位移在 256 纹素（约 23 km/纹素）上超过 40 个纹素，看得见；
     * 而 10° 以下的位移只有一两个纹素级的错位，重烘一次 300 ms 不值得。
     * 为什么不是更大：15° 时偏移已经接近圆面半径的一半，跨带溶解时会明显"换个半球"。
     */
    const val REBAKE_MIN_ANGLE_DEG: Double = 10.0

    /** 阈值对应的点积下限（`cos(阈值)`）；预存一份，避免每帧算 `cos`。 */
    private val MIN_DOT: Double = cos(Math.toRadians(REBAKE_MIN_ANGLE_DEG))

    /**
     * 是否该按 [requestedOutward] 重烘。
     *
     * @param appliedOutward 当前贴图对应的观察方向（`null` = 从未烘过）
     * @param requestedOutward 本帧真正需要的观察方向（不要求单位长度）
     * @param minAngleDeg 角阈值（度）
     * @return `true` = 需要重烘
     */
    fun shouldRebake(
        appliedOutward: DoubleVec3?,
        requestedOutward: DoubleVec3,
        minAngleDeg: Double = REBAKE_MIN_ANGLE_DEG,
    ): Boolean {
        val requested = requestedOutward.normalized()
        // 退化方向（零向量）不重烘：那说明本帧没有可信的观察方向，烘出来也是噪声
        if (requested.lengthSquared() < 0.5) return false
        if (appliedOutward == null) return true
        val applied = appliedOutward.normalized()
        if (applied.lengthSquared() < 0.5) return true
        val threshold = if (minAngleDeg == REBAKE_MIN_ANGLE_DEG) MIN_DOT else cos(Math.toRadians(minAngleDeg))
        return DoubleVec3.dot(applied, requested) < threshold
    }
}

/** 本文件日志标签：与 `PortholeSpace` 同一个，便于按标签抓整轮的窗外交代。 */
private const val TAG_EARTH_DISC = "SpaceTraveler"
