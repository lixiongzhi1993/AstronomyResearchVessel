package com.spacetraveler.sound.adapter

import com.spacetraveler.platform.addRoomEntity
import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.sound.SoundCue
import java.io.File

/**
 * **地表 Stage 的飞船空间音效**：起降声从飞船位置发出来，而不是从设备双扬声器平摊。
 *
 * ## 为什么地表要另一条通道
 *
 * 开发人员 2026-12-09 口径：同一条起降声**只从一处出来** ——
 * 人在房间驾驶舱时走全局音效（[CuePlayer]），人在天体地表时从飞船位置发空间音频。
 * 这条地表通道是**预留给局域网联机的兜底**：联机时别的玩家站在地表，
 * 听到的起降声应该来自那条船，而不是"贴着耳朵响"。
 *
 * 单机阶段它不会被产品路径触发（玩家要起飞只能先回舱），只在调试通道 `sound ship <cue>`
 * 里验证；触发它的入口留给将来的联机事件源（[play]）。
 *
 * ## 为什么用 `AudioResource` + `playAudio` 而不是 PCM 流
 *
 * 起降声是**素材文件**，平台已经有"资源 → 播放器 → 空间化"的整条链路
 * （音乐盒的唱片用的就是它，已经在本项目跑通过）：
 * 载入一次得到 `AudioResource`，`entity.playAudio(resource)` 拿到控制器，
 * 再 `play()` / `setLoop()`。比自建 PCM 解码 + 拉模式流少一整层时钟与缓冲。
 *
 * ## 声源位置
 *
 * 一个 [ObjectAudioComponent] 实体，每帧被摆到飞船中心（[advance]）。
 * 距离衰减用 [DistanceAttenuationMode.INVERSE_SQUARED] —— "从飞船发出来"这个需求本身就要求
 * 走近变响、走远变轻；半径档位未真机验证，唯一调节点是 [SOUND_RADIUS_LEVEL]。
 *
 * ## 失败一律降级
 *
 * 资源拷不出来、平台载入失败、实体建不出来：只记日志、返回 `false`。
 * 没有地表起降声也不能影响走动与地形（`first-principles.mdc` 原则 1 优先）。
 *
 * @param context 应用上下文；只用来读 `res/raw` 与写缓存目录，不持有 Activity
 * @constructor 由 `SurfaceStage` 在场景构造时建一次（构造本身不读文件、不建实体）
 */
class ShipSpatialCues(private val context: Context) : AutoCloseable {

    /** 场景容器；[bindContent] 之前为 `null`（此时播放请求直接失败）。 */
    private var content: SpatialViewContent? = null

    /** 音源实体（[ObjectAudioComponent] + [TransformComponent]）；容器就绪后建一次。 */
    private var emitter: Entity? = null

    /** 已载入的资源，按音效缓存（一条音效只读盘一次）。 */
    private val resources = HashMap<SoundCue, AudioResource>()

    /** 正在播的控制器；`null` = 没在播。 */
    private var player: AudioPlayerController? = null

    /** 正在播的音效；`null` = 没在播。 */
    private var playingCue: SoundCue? = null

    /** 最近一次写进实体的位置（米，Stage 空间）；只用于调试回执。 */
    private var lastPosition: Vec3? = null

    /** 已关闭（[close] 幂等；关闭后所有入口直接返回）。 */
    private var released = false

    /**
     * 绑定场景容器（`SurfaceStage` 在 `build` 时调一次）。
     *
     * 换容器（Stage 重建）时旧实体随旧容器失效：这里停播、清引用，
     * 资源本身留着（它们不依赖容器），下一次 [play] 重新建实体。
     *
     * @param content 场景内容容器
     */
    fun bindContent(content: SpatialViewContent) {
        if (released) return
        if (this.content === content) return
        stop()
        emitter = null
        this.content = content
    }

    /**
     * 从飞船位置播一条音效（联机事件源的入口）。
     *
     * 同一条音效重入时先停旧的（不留两条叠在一起）；循环音效按 [SoundCue.loop] 起播。
     *
     * @param cue 要播的音效
     * @return `true` = 已经起播；`false` = 容器未就绪 / 资源载入失败 / 平台拒绝
     */
    fun play(cue: SoundCue): Boolean {
        if (released) return false
        val entity = ensureEmitter()
        if (entity == null) {
            Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 没有音源实体（容器未就绪），${cue.key} 不播")
            return false
        }
        val resource = resourceOf(cue) ?: return false
        stop()
        val started =
            runCatching {
                val controller = entity.playAudio(resource)
                controller.setLoop(cue.loop)
                controller.play()
                player = controller
                playingCue = cue
                controller
            }
                .onFailure { Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 起播失败 ${cue.key} -> ${it.message}") }
                .getOrNull()
        if (started == null) return false
        Log.i(
            TAG_SHIP_SOUND,
            "SOUND-SHIP: 起播 ${cue.key} 循环=${cue.loop} 位置=${describe(lastPosition)}",
        )
        return true
    }

    /**
     * 每帧把音源摆到飞船位置。
     *
     * @param shipCenterStageM 飞船中心在 Stage 空间的坐标（米）；`null` = 本帧未知（保持原位）
     */
    fun advance(shipCenterStageM: Vec3?) {
        // 先收掉已经播完的非循环音效：不清就会一直显示"正在播"，读数和日志都会骗人
        reapFinishedPlayback()
        if (released || shipCenterStageM == null) return
        // 先记位置再找实体：实体是首次播放时才建的，建之前也得知道船在哪
        lastPosition = shipCenterStageM
        val entity = emitter ?: return
        if (!entity.valid) return
        runCatching {
            entity.components[TransformComponent::class.java]?.setPosition(
                Vector3(shipCenterStageM.x, shipCenterStageM.y, shipCenterStageM.z),
            )
        }
            .onFailure { Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 音源摆位失败 -> ${it.message}") }
    }

    /**
     * 调试 / 日志用的一行状态。
     *
     * 播放状态取**平台真值**（`isCompleted` / `isPlaying`），不靠本类自己记的标记：
     * 非循环音效播完时平台不会回调，只记标记的话这一行会永远显示"正在播"。
     *
     * @return 形如 `地表飞船音效：实体=有 位置=(1.20, 0.10, -3.40) 已载入=3 状态=正在播 takeoffLoop`
     */
    fun statusLine(): String {
        val position = lastPosition
        return "地表飞船音效：实体=${if (emitter?.valid == true) "有" else "无"} " +
            "位置=${describe(position)} 已载入=${resources.size}/${CueResources.order.size} " +
            "状态=${describePlayback()} 播放器=${if (player != null) "有" else "无"}"
    }

    /**
     * 把播放状态翻成人读的一句话（平台的 `isCompleted` / `isPlaying` 为真值来源）。
     *
     * @return `正在播 landing` / `已播完 landing` / `未播`
     */
    private fun describePlayback(): String {
        val cue = playingCue ?: return "未播"
        val controller = player ?: return "未播（无播放器）"
        val completed = runCatching { controller.isCompleted() }.getOrDefault(true)
        if (completed) return "已播完 ${cue.key}"
        val playing = runCatching { controller.isPlaying() }.getOrDefault(false)
        return if (playing) "正在播 ${cue.key}" else "已起播未出声 ${cue.key}"
    }

    /**
     * 收掉**已经播完**的非循环音效（循环音效只在显式 [stop] 时停）。
     *
     * 为什么必须做：平台在非循环音效自然播完时不给回调，标记不清就会一直显示"正在播"，
     * 于是"这条通道到底放没放过"永远无法从读数判断（2026-12-09 模拟器实测踩到）。
     */
    private fun reapFinishedPlayback() {
        val controller = player ?: return
        val cue = playingCue ?: return
        if (cue.loop) return
        val completed = runCatching { controller.isCompleted() }.getOrDefault(false)
        if (!completed) return
        Log.i(TAG_SHIP_SOUND, "SOUND-SHIP: 播完 ${cue.key}（已收播放器）")
        stop()
    }

    /** 停止当前播放（幂等）。 */
    fun stop() {
        val controller = player ?: return
        player = null
        playingCue = null
        runCatching {
            controller.stop()
            controller.close()
        }
            .onFailure { Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 停播失败 -> ${it.message}") }
    }

    /** 释放播放器、资源与音源实体（幂等）。 */
    override fun close() {
        if (released) return
        released = true
        stop()
        for ((cue, resource) in resources) {
            runCatching { resource.close() }
                .onFailure { Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 资源释放失败 ${cue.key} -> ${it.message}") }
        }
        resources.clear()
        val entity = emitter
        emitter = null
        if (entity != null) {
            runCatching { entity.destroy() }
                .onFailure { Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 音源实体释放失败 -> ${it.message}") }
        }
        content = null
        lastPosition = null
        Log.i(TAG_SHIP_SOUND, "SOUND-SHIP: 已释放（资源与音源实体一起收掉）")
    }

    // ---- 内部：资源 ---------------------------------------------------------

    /**
     * 取（必要时载入）一条音效的资源。
     *
     * 载入是**一次性**成本：把 `res/raw` 里那份素材拷到缓存目录，再交给平台按路径载入。
     * 为什么拷文件而不是直接用 `android.resource://` Uri：音乐盒那条已经跑通的路径是
     * `AudioResource.load(name, 绝对路径, FROM_STORAGE)`，沿用它可以少一个未验证变量。
     *
     * @param cue 音效
     * @return 资源；拷文件或载入失败时 `null`
     */
    private fun resourceOf(cue: SoundCue): AudioResource? {
        resources[cue]?.let { return it }
        val spec = CueResources.of(cue) ?: return null
        val file = copyToCache(cue, spec) ?: return null
        val resource =
            runCatching { AudioResource.load("ship-${cue.key}", file.absolutePath, LoadType.FROM_STORAGE) }
                .onFailure { Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 载入失败 ${cue.key} -> ${it.message}") }
                .getOrNull()
                ?: return null
        resources[cue] = resource
        Log.i(TAG_SHIP_SOUND, "SOUND-SHIP: 素材已载入 ${cue.key} (${file.length()} 字节)")
        return resource
    }

    /**
     * 把 `res/raw` 素材落到缓存目录（**按素材版本**幂等）。
     *
     * 判据是**字节数必须与当前 APK 里那份一致**才复用缓存：只判"文件非空"会让改了素材之后
     * 地表通道一直播旧文件（缓存不会自己失效），而且从日志上看不出来 —— 2026-12-09 改起飞循环
     * 时踩到（缓存里还躺着剪掉前 1 s 之前的 576,078 字节版本）。
     * 同长度不同内容的情况不判（人工替换同长度素材极少，且要判就得每次算摘要）。
     *
     * 写 `.tmp` 再改名：进程被杀在写完一半时不会留下"看起来存在但截断"的文件。
     *
     * @param cue 音效
     * @param spec 该音效的素材登记
     * @return 落盘后的文件；失败时 `null`
     */
    private fun copyToCache(cue: SoundCue, spec: CueResource): File? =
        runCatching {
                val dir = File(context.cacheDir, CACHE_DIR_NAME)
                if (!dir.exists() && !dir.mkdirs()) return@runCatching null
                val target = File(dir, spec.fileNameOf(cue))
                // 素材本体最大约 384 KB（循环 wav），一次读进内存只发生在地表首播该 cue 时
                val raw =
                    context.resources.openRawResource(spec.rawId).use { it.readBytes() }
                if (raw.isEmpty()) return@runCatching null
                if (target.length() == raw.size.toLong()) return@runCatching target
                val oldLength = target.length()
                val existed = target.exists()
                val temp = File(dir, "${spec.fileNameOf(cue)}.tmp")
                temp.outputStream().use { it.write(raw) }
                if (!temp.renameTo(target)) {
                    temp.delete()
                    return@runCatching null
                }
                if (existed) {
                    Log.i(
                        TAG_SHIP_SOUND,
                        "SOUND-SHIP: 缓存素材已更新 ${cue.key}（旧 $oldLength → 新 ${raw.size} 字节）",
                    )
                }
                target
            }
            .onFailure { Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 落盘失败 ${cue.key} -> ${it.message}") }
            .getOrNull()

    /**
     * 建（或复用）音源实体：`ObjectAudioComponent` + `TransformComponent`，不带任何可见几何。
     *
     * @return 实体；容器未就绪或创建失败时 `null`
     */
    private fun ensureEmitter(): Entity? {
        emitter?.let { if (it.valid) return it }
        val container = content ?: return null
        return runCatching {
                val created = Entity()
                created.setName(ENTITY_NAME)
                created.components[TransformComponent::class.java] = TransformComponent()
                created.components[ObjectAudioComponent::class.java] =
                    ObjectAudioComponent(
                        volume = VOLUME,
                        soundRadiusLevel = SOUND_RADIUS_LEVEL,
                    )
                        .apply { distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED }
                container.addRoomEntity(created)
                // 建之前就已经知道船在哪：立刻摆过去，避免首帧从原点出声
                lastPosition?.let { position ->
                    created.components[TransformComponent::class.java]?.setPosition(
                        Vector3(position.x, position.y, position.z),
                    )
                }
                emitter = created
                Log.i(TAG_SHIP_SOUND, "SOUND-SHIP: 音源实体已挂上（$ENTITY_NAME）")
                created
            }
            .onFailure { Log.w(TAG_SHIP_SOUND, "SOUND-SHIP: 音源实体创建失败 -> ${it.message}") }
            .getOrNull()
    }

    /** 把位置写成日志形态；`null` 写成 `—`（不要写 `null`，日志里要能直接读）。 */
    private fun describe(position: Vec3?): String =
        if (position == null) {
            "—"
        } else {
            "(${"%.2f".format(position.x)}, ${"%.2f".format(position.y)}, ${"%.2f".format(position.z)})"
        }

    companion object {

        /** 日志标签：与项目其它模块同一串。 */
        private const val TAG_SHIP_SOUND = "SpaceTraveler"

        /** 音源实体名（层级树里能一眼认出）。 */
        private const val ENTITY_NAME = "ShipCueEmitter"

        /** 缓存目录名：`cacheDir/ship-cues/`（可随时被系统清掉，清了会重新拷）。 */
        private const val CACHE_DIR_NAME = "ship-cues"

        /** 总线音量：素材原电平，不做衰减 —— 远近感由距离衰减负责。 */
        private const val VOLUME = 1.0f

        /**
         * 声源半径档位（0..1，`1` = 平台默认最大可闻半径）。
         *
         * **未真机验证**：模拟器听不出方位。真机上如果觉得"走远两步就听不见"，
         * 调这一个常量即可，不要改素材电平。
         */
        private const val SOUND_RADIUS_LEVEL = 1.0f
    }
}
