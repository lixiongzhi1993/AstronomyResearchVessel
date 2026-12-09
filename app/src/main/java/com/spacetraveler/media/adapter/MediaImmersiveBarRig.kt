package com.spacetraveler.media.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.interaction.MediaBarSurfaceId
import com.spacetraveler.interaction.SpatialSurface
import com.spacetraveler.media.MediaBarAction
import com.spacetraveler.media.MediaBarContent
import com.spacetraveler.media.MediaBarHit
import com.spacetraveler.media.MediaBarPose
import com.spacetraveler.media.MediaBarRasterizer
import com.spacetraveler.media.MediaBarSpec
import com.spacetraveler.media.MediaBarState
import com.spacetraveler.media.MediaProjection
import com.spacetraveler.media.MediaSessionSnapshot
import com.spacetraveler.media.mediaBarContains
import com.spacetraveler.media.mediaBarHit
import com.spacetraveler.media.mediaBarPointAtUv
import com.spacetraveler.media.mediaBarPointContains
import com.spacetraveler.media.mediaBarPointHit
import com.spacetraveler.media.mediaBarPose
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 沉浸播放控制条的场景实体 + 交互（点击召唤 / 命中 / 悬停 / 按下 / 自动收起）。
 *
 * ## 它解决什么
 *
 * 早先的控制条在**窗口里**，进 180° / 360° 之后玩家必须扭头去找那块窗口，
 * 等于"沉浸时没有控制"（`MediaImmersivePage` 旧注释自己写着"要扭头回去点"）。
 * 现在控制条挂在沉浸 Stage 里、跟着头的水平朝向走：点在任意处唤出，再点收起。
 *
 * ## 交互（`interactive-affordance.mdc` 四要素）
 *
 * | 要素 | 实现 |
 * | --- | --- |
 * | 命中范围 | [mediaBarHit]，与贴图绘制共用 `MediaBarSpec.buttons` 同一组矩形 |
 * | 悬停反馈 | 悬停那格提亮 + 琥珀描边（贴图键含 hovered） |
 * | 按下反馈 | 按下那格整块琥珀（`pressed` 保持到本帧结束，动作当帧就执行） |
 * | 单一事件 | 只认 `consumeTriggerClick()` 的上升沿；按住不放不连发 |
 *
 * ## 谁吃这一下点击
 *
 * [update] 返回 [MediaBarOutcome.consumedClick]：点在控制条面内（含按钮缝隙）就为 `true`，
 * 调用方据此不再把这一下点击当成"点空白 → 收起"。
 *
 * 线程：只在渲染线程调用；贴图光栅化在自建单线程执行器上跑（KB C50）。
 */
class MediaImmersiveBarRig(
    private val onTogglePlay: () -> Unit,
    private val onSeekBySeconds: (Int) -> Unit,
    private val onSeekFraction: (Float) -> Unit,
    private val onCycleVolume: () -> Unit,
    private val onCycleProjection: () -> Unit,
    private val onExit: () -> Unit,
) : SpatialSurface {

    /**
     * 路由里的稳定 id（与 [InteractiveSurfaceCatalog] 登记的一致）。
     *
     * 架构闸会拿这个字面量去本模块目录里找，所以不要在别处再写一遍字符串。
     */
    override val surfaceId: String = MediaBarSurfaceId.IMMERSIVE_BAR

    /** 显隐状态机（纯逻辑，可 JVM 测）。 */
    private val state = MediaBarState(MediaBarSpec.AUTO_HIDE_SECONDS)

    /** 贴图光栅化器（与窗口控制条同口径配色）。 */
    private val rasterizer = MediaBarRasterizer()

    /** 场景实体；`null` = 还没建 / 建不出来（播放照常，只是没有控制条）。 */
    private var bar: MediaBarEntity? = null

    /** 已上传贴图对应的内容键；相同就不重传。 */
    private var uploadedKey: MediaBarContent? = null

    /** 本帧悬停 / 按下的按钮（贴图与命中读数共用）。 */
    private var hovered: MediaBarAction? = null
    private var pressed: MediaBarAction? = null

    /**
     * 平台落点给出的悬停按钮（`detectSpatialPointerEvent` 的落点，见 `spatialHoverInput`）。
     *
     * 平台只在**手移动时**派发指针事件，手停下来就没有事件流了，所以这里带一个
     * 存活时间：超过 [PLATFORM_HOVER_TIMEOUT_SECONDS] 没被刷新就自动熄灭，
     * 否则按钮会一直亮着（看起来像卡死）。
     */
    private var platformHovered: MediaBarAction? = null
    private var platformHoverRemainingSeconds: Float = 0f

    /**
     * 按下反馈的剩余高亮时长（秒）。
     *
     * 点击那一帧动作**立刻**执行，只有高亮多留一会儿：一帧（16 ms）的填充人眼看不见
     * （`interactive-affordance.mdc` §一 第 3 条）。
     */
    private var pressedRemainingSeconds: Float = 0f

    /** 最近一帧的姿态（平台点击的落点要靠它投影，不能现算一份）。 */
    private var lastPose: MediaBarPose? = null

    /** 最近一帧的播放快照（[consume] 里执行动作时的回执要用）。 */
    private var lastSnapshot: MediaSessionSnapshot? = null

    /** 最近一次命中读数（`media bar` 调试用）。 */
    private var lastHit: String = "—"

    /** 累计自动收起次数（诊断）。 */
    val autoHideCount: Int get() = state.autoHideCount

    /** 贴图上传执行器；随 [release] 关闭。 */
    private val textureExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "MediaBarTexture").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        }

    /**
     * 建控制条（幂等）。
     *
     * @param content 沉浸 Stage 的场景容器
     * @return 是否建起来了
     */
    fun attach(content: SpatialViewContent): Boolean {
        if (bar != null) return true
        val created =
            MediaBarEntity.create(
                content = content,
                name = ENTITY_NAME,
                widthM = MediaBarSpec.WIDTH_M,
                heightM = MediaBarSpec.HEIGHT_M,
            ) ?: return false
        created.setVisible(false)
        bar = created
        return true
    }

    /** 进沉浸时先亮一下，给"这里能点出控制条"一个可见入口。 */
    fun showWelcome() {
        state.showWelcome()
        Log.i(TAG, "MEDIA-BAR: 进沉浸，控制条先亮 ${MediaBarSpec.FIRST_SHOW_SECONDS}s（可点击收起）")
    }

    /** 显式召唤 / 收起（调试通道用）。 */
    fun setVisible(visible: Boolean): String {
        if (visible) state.summon() else state.dismiss()
        return "media bar：${if (visible) "显示" else "收起"}"
    }

    /**
     * 本帧射线是否落在控制条上（不改任何状态）。
     *
     * 用途：调用方在 [update] 之前决定"这一下点击归谁"；与 [update] 内部同一份纯函数。
     */
    fun hitTest(eyeM: com.spacetraveler.math.Vec3, forward: com.spacetraveler.math.Vec3, rayOriginM: com.spacetraveler.math.Vec3, rayDirection: com.spacetraveler.math.Vec3): Boolean =
        state.visible && mediaBarContains(mediaBarPose(eyeM, forward), rayOriginM, rayDirection)

    /**
     * 每帧推进：摆位、命中、悬停 / 按下、点击派发、贴图、自动收起。
     *
     * @param eyeM 眼位（米）
     * @param forward 视线方向（不必归一化）
     * @param pointerOriginM 手柄射线起点；`null` = 没有输入
     * @param pointerDirectionM 手柄射线方向
     * @param triggerClicked 本帧是否有一次扳机 / 捏合点击（上升沿，已被别的消费者认领的不要传）
     * @param snapshot 播放快照（阶段 / 进度 / 音量 / 投影）
     * @param deltaSeconds 距上一帧的秒数
     * @return 本帧结果（是否消费了点击、是否切换了显隐、动作回执）
     */
    fun update(
        eyeM: com.spacetraveler.math.Vec3,
        forward: com.spacetraveler.math.Vec3,
        pointerOriginM: com.spacetraveler.math.Vec3?,
        pointerDirectionM: com.spacetraveler.math.Vec3?,
        triggerClicked: Boolean,
        snapshot: MediaSessionSnapshot,
        deltaSeconds: Float,
    ): MediaBarOutcome {
        val entity = bar ?: return MediaBarOutcome.NONE
        val pose = mediaBarPose(eyeM, forward)
        // 平台落点的投影必须复用**将要写进实体**的这一份姿态（同一对参数算出来的），
        // 否则会出现"平台按上一帧命中、我们按这一帧投影"的错位
        lastPose = pose
        lastSnapshot = snapshot
        val hit =
            if (pointerOriginM != null && pointerDirectionM != null) {
                mediaBarHit(pose, pointerOriginM, pointerDirectionM)
            } else {
                null
            }
        val onBar =
            state.visible && pointerOriginM != null && pointerDirectionM != null &&
                mediaBarContains(pose, pointerOriginM, pointerDirectionM)

        var reply: String? = null
        var consumedClick = false
        var changedVisibility = false
        // 按下 / 平台悬停都有存活时间：点击是瞬时事件，一帧的填充人眼看不见；
        // 而"手停下来就不再派发指针事件"，不给超时按钮会一直亮着
        if (pressedRemainingSeconds > 0f) {
            pressedRemainingSeconds = (pressedRemainingSeconds - deltaSeconds).coerceAtLeast(0f)
        }
        if (pressedRemainingSeconds <= 0f) pressed = null
        if (platformHoverRemainingSeconds > 0f) {
            platformHoverRemainingSeconds = (platformHoverRemainingSeconds - deltaSeconds).coerceAtLeast(0f)
        }
        if (platformHoverRemainingSeconds <= 0f) platformHovered = null
        hovered = if (state.visible) hit?.action ?: platformHovered else null

        if (state.visible) {
            if (triggerClicked) {
                if (hit != null) {
                    consumedClick = true
                    reply = perform(hit, snapshot)
                    state.keepAlive()
                    lastHit = describeHit(hit)
                    Log.i(TAG, "MEDIA-BAR: 点击 ${hit.action}（${describeHit(hit)}）→ $reply")
                } else if (!onBar) {
                    // 点空白：收起。这一下**不**再交给场景（沉浸里没有别的东西可点）
                    consumedClick = true
                    state.dismiss()
                    changedVisibility = true
                    reply = "media bar：点击空白 → 收起"
                }
            }
        } else if (triggerClicked) {
            // 收起态下点任意处 = 召唤；不消费，让调用方也能看到这次点击（例如以后接别的面板）
            state.summon()
            changedVisibility = true
            reply = "media bar：召唤"
            Log.i(TAG, "MEDIA-BAR: 点击召唤（${lastHit}）")
        }

        val playing = snapshot.isPlaying
        if (state.tick(deltaSeconds, onBar, draggingTrack = false, playing = playing)) {
            changedVisibility = true
            Log.i(TAG, "MEDIA-BAR: 播放中 ${"%.0f".format(MediaBarSpec.AUTO_HIDE_SECONDS)}s 无交互 → 自动收起")
        }

        entity.setVisible(state.visible)
        if (state.visible) {
            entity.applyPose(pose)
            val content = contentOf(snapshot)
            if (uploadedKey != content && entity.uploadAsync({ rasterizer.render(content) }, textureExecutor)) {
                uploadedKey = content
            }
            entity.pumpPendingUpload()
        }
        return MediaBarOutcome(
            consumedClick = consumedClick,
            changedVisibility = changedVisibility,
            reply = reply,
        )
    }

    // ---------------------------------------------------------------------
    // SpatialSurface：平台落点（眼手 / 捏合 / 指尖戳）走这三条
    // ---------------------------------------------------------------------

    /**
     * 落点是否落在控制条这块面上（含按钮缝隙与容差）。
     *
     * 收起的控制条**不认任何点**：平台上它的碰撞体已被摘掉（`setSurfaceInteractive`），
     * 这里再挡一次，防止"刚收起的那一帧"被自己的残影吃掉点击。
     */
    override fun contains(pointM: com.spacetraveler.math.Vec3): Boolean {
        if (!state.visible) return false
        val pose = lastPose ?: return false
        return mediaBarPointContains(pose, pointM)
    }

    /**
     * 认领一次平台点击。
     *
     * @return `true` = 这一下落在控制条上并被处理（含"点在缝隙里 → 收起"）；
     *   `false` = 落在面外，调用方应继续往下路由
     */
    override fun consume(pointM: com.spacetraveler.math.Vec3): Boolean {
        val pose = lastPose ?: return false
        if (!state.visible) return false
        if (!mediaBarPointContains(pose, pointM)) return false
        val hit = mediaBarPointHit(pose, pointM)
        val snapshot = lastSnapshot
        if (hit == null) {
            // 落在条上但在按钮缝隙 / 边距里：收起，并且**认领**（不能让点击穿透到画面）
            state.dismiss()
            lastHit = "条内空白"
            Log.i(TAG, "MEDIA-BAR: 平台点击落在条内空白 → 收起")
            return true
        }
        if (snapshot == null) {
            // 还没有过一帧（刚建出来）：只亮一下，不执行动作，免得读到默认快照做错事
            press(hit.action)
            Log.i(TAG, "MEDIA-BAR: 平台点击 ${hit.action}（还没有播放快照，只做反馈）")
            return true
        }
        val reply = perform(hit, snapshot)
        state.keepAlive()
        lastHit = describeHit(hit)
        Log.i(TAG, "MEDIA-BAR: 平台点击 ${hit.action}（${describeHit(hit)}）→ ${reply ?: "—"}")
        return true
    }

    /**
     * 平台指针落点 → 悬停高亮（`spatialHoverInput` 每来一次指针事件调一次）。
     *
     * 只改"画成什么样"，不改显隐、不执行动作：悬停就执行会让玩家扫一眼就误触。
     */
    fun hoverAt(pointM: com.spacetraveler.math.Vec3) {
        if (!state.visible) return
        val pose = lastPose ?: return
        platformHovered = mediaBarPointHit(pose, pointM)?.action
        platformHoverRemainingSeconds = PLATFORM_HOVER_TIMEOUT_SECONDS
    }

    /**
     * 记录一次按下反馈（高亮保持 [PRESSED_HOLD_SECONDS] 秒）。
     *
     * 动作本身在点击那一帧执行，这里只负责"玩家看得见自己按下去了"。
     */
    private fun press(action: MediaBarAction) {
        pressed = action
        pressedRemainingSeconds = PRESSED_HOLD_SECONDS
    }

    /**
     * 面内归一化落点 → 世界落点（米）。调试注入"点第 u 格"用。
     *
     * 走的是与平台点击**同一个** [mediaBarPointHit]，所以注入验到的就是产品链路。
     *
     * @return `null` = 还没有过一帧姿态（控制条没摆位）
     */
    fun pointAtUv(u: Float, v: Float): com.spacetraveler.math.Vec3? {
        val pose = lastPose ?: return null
        return mediaBarPointAtUv(pose, u, v)
    }

    /** 一行诊断读数。 */
    fun statusLine(snapshot: MediaSessionSnapshot): String =
        "MEDIA-BAR · ${state.statusLine()} 命中=$lastHit " +
            "贴图=${bar?.textureSize ?: "无"} ${bar?.describe() ?: "无实体"} " +
            "播放=${if (snapshot.isPlaying) "是" else "否"}"

    /** 释放（幂等）。 */
    fun release() {
        runCatching { bar?.close() }
        bar = null
        uploadedKey = null
        runCatching { textureExecutor.shutdownNow() }
        Log.i(TAG, "MEDIA-BAR: 已释放")
    }

    /** 执行一个动作，返回给日志 / 调试通道的回执。 */
    private fun perform(hit: MediaBarHit, snapshot: MediaSessionSnapshot): String {
        // 先记按下反馈，再执行：动作可能立刻改快照（切换播放），回执里要读旧快照
        press(hit.action)
        return when (hit.action) {
            MediaBarAction.PLAY_PAUSE -> {
                onTogglePlay()
                if (snapshot.isPlaying) "暂停" else "播放"
            }
            MediaBarAction.SEEK_BACK -> {
                onSeekBySeconds(-SEEK_STEP_SECONDS)
                "后退 ${SEEK_STEP_SECONDS}s"
            }
            MediaBarAction.SEEK_FORWARD -> {
                onSeekBySeconds(SEEK_STEP_SECONDS)
                "前进 ${SEEK_STEP_SECONDS}s"
            }
            MediaBarAction.SEEK_TRACK -> {
                onSeekFraction(hit.fraction)
                "跳转 ${"%.0f".format(hit.fraction * 100f)}%"
            }
            MediaBarAction.VOLUME -> {
                onCycleVolume()
                "音量 → ${snapshot.volumePercent}%（再点切换）"
            }
            MediaBarAction.PROJECTION -> {
                onCycleProjection()
                "投影 → ${snapshot.projection.next().logName}"
            }
            MediaBarAction.EXIT -> {
                onExit()
                "退出沉浸"
            }
        }
    }

    /** 命中读数的可读形式（日志里能直接看出"点到哪一格的哪个位置"）。 */
    private fun describeHit(hit: MediaBarHit): String =
        if (hit.action == MediaBarAction.SEEK_TRACK) {
            "${hit.action}@${"%.0f".format(hit.fraction * 100f)}%"
        } else {
            hit.action.name
        }

    /** 把快照折成贴图内容（同时是去重键：相等就不重传）。 */
    private fun contentOf(snapshot: MediaSessionSnapshot): MediaBarContent {
        // 进度按 2% 分档、时间文字按 5 s 分档：每帧重传 1024×178 会把渲染池吃满（KB C30/C50）
        val fraction =
            (snapshot.positionFraction.coerceIn(0f, 1f) * PROGRESS_BUCKETS).toInt() / PROGRESS_BUCKETS.toFloat()
        val positionBucketMs = (snapshot.positionMs / CLOCK_BUCKET_MS) * CLOCK_BUCKET_MS
        return MediaBarContent(
            playing = snapshot.isPlaying,
            positionFraction = fraction,
            clockText = rasterizer.clockText(positionBucketMs, snapshot.durationMs),
            volumePercent = snapshot.volumePercent,
            projectionLabel = rasterizer.projectionLabel(snapshot.projection),
            hovered = hovered,
            pressed = pressed,
            durationMs = snapshot.durationMs,
        )
    }

    /** 本帧结果。 */
    data class MediaBarOutcome(
        /** 这一下点击是否被控制条消费（含"点空白收起"）。 */
        val consumedClick: Boolean,
        /** 本帧显隐是否变化。 */
        val changedVisibility: Boolean,
        /** 动作 / 显隐回执（写日志或调试通道）。 */
        val reply: String?,
    ) {
        companion object {
            /** 没有实体的空结果。 */
            val NONE = MediaBarOutcome(consumedClick = false, changedVisibility = false, reply = null)
        }
    }

    private companion object {
        /** 实体名（`scene objects` 里区分用）。 */
        const val ENTITY_NAME = "MediaBar-Immersive"

        /** 快进 / 快退步长（秒）：短视频 10 s 足够，长片按住可多点几次。 */
        const val SEEK_STEP_SECONDS = 10

        /** 进度分档数：50 档 = 2%。 */
        const val PROGRESS_BUCKETS = 50f

        /** 时间文字分档（毫秒）：5 s。 */
        const val CLOCK_BUCKET_MS = 5_000L

        /**
         * 按下高亮的保持时长（秒）。
         *
         * 0.12 s ≈ 7 帧：一帧（16 ms）的填充人眼看不见，再长会让"连点两下"看起来像卡住。
         * 与 `EgressPromptAffordance.PRESSED_HOLD_SECONDS` 同一口径。
         */
        const val PRESSED_HOLD_SECONDS = 0.12f

        /**
         * 平台悬停的存活时间（秒）。
         *
         * 平台只在手移动时派发指针事件，手停下来就没有事件可刷新；
         * 0.5 s 没刷新就熄灭，避免按钮一直亮着被当成卡死。
         */
        const val PLATFORM_HOVER_TIMEOUT_SECONDS = 0.5f

        /** 日志标签：与项目其它模块同一串。 */
        const val TAG = "SpaceTraveler"
    }
}
