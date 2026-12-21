package com.spacetraveler.companion.adapter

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
import com.spacetraveler.R
import com.spacetraveler.companion.CompanionSound
import com.spacetraveler.companion.CompanionVoice
import com.spacetraveler.math.Vec3
import java.io.File

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_BIRD_SOUND = "SpaceTraveler"

/**
 * 蜂鸟「啾啾」的**空间音源**：两个挂点、六条素材。
 *
 * ## 两个挂点（需求 2026-06-11 第 d 条）
 *
 * | 挂点 | 声音 | 组件 | 位置 |
 * | --- | --- | --- | --- |
 * | 鸟**背部** | 振翅嗡嗡（循环） | [humEmitter] | `HummingbirdRig.backM()` |
 * | 鸟**头部** | 五类鸟鸣（一次性） | [chirpEmitter] | `HummingbirdRig.headM()` |
 *
 * 两个各用一个 `ObjectAudioComponent` 实体（不带任何可见几何），每帧由 [advance] 摆到位。
 * 为什么不共用一颗：两者的音量 / 可闻半径完全不同（背上的嗡嗡小且近，鸟鸣要覆盖整间房），
 * 而 `ObjectAudioComponent` 的音量是**创建时**定的，一个实体分不出两种口径。
 *
 * ## 振翅声的距离门控（2026-12-11 负责人："靠近鸟 1 米内才能开始听到"）
 *
 * 嗡嗡声的衰减**不用平台的 `INVERSE_SQUARED`**（那个曲线无文档、无法断言），改用：
 * `FIXED` 衰减 + 每帧把 [CompanionVoice.wingHumVolume] 写给播放器。
 * 于是"1 m 外听不见"是 `CompanionVoice.wingHumGain` 这一条纯函数的行为，JVM 可测。
 * 音量写到 0 时播放器仍然跑着（不 stop）—— 免得鸟飞进飞出 1 m 时反复起播 / 停播出现咔哒声。
 *
 * ## 为什么走 `AudioResource` 而不是 SoundPool
 *
 * 与 `sound/adapter/ShipSpatialCues` 同一条理由：需求要求"声音从鸟身上出来"，
 * 那就必须走 `ObjectAudioComponent` 的空间化通道。SoundPool 只能平摊到两只扬声器，
 * 起不到"方位随鸟转"的效果。
 *
 * ## 素材从哪来
 *
 * `app/src/main/res/raw/sfx_bird_*.wav` —— **本项目程序化合成**（自研，零第三方许可），
 * 生成脚本 [`tools/asset/make_companion_sounds.py`](../../../../../tools/asset/make_companion_sounds.py)。
 * 载入路径沿用音乐盒 / 地表音效已经跑通的那条：拷到缓存目录 → `AudioResource.load(FROM_STORAGE)`。
 *
 * ## 失败一律降级
 *
 * 容器没就绪、素材拷不出来、平台拒绝播放：只记日志，返回 `false`。
 * 没有声音不能影响飞行与交互（`first-principles.mdc` 原则 1 优先）。
 */
class CompanionAudio private constructor(
    /** 应用上下文；只用来读 `res/raw` 与写缓存目录，不持有 Activity。 */
    private val context: Context,
) : AutoCloseable {

    /** 场景容器；[bindContent] 之前为 `null`（此时所有播放请求直接失败）。 */
    private var content: SpatialViewContent? = null

    /** 振翅声的音源实体（鸟背）。 */
    private var humEmitter: Entity? = null

    /** 鸟鸣的音源实体（鸟头）。 */
    private var chirpEmitter: Entity? = null

    /** 已载入的资源（一条素材只读盘一次）。 */
    private val resources = HashMap<CompanionSound, AudioResource>()

    /** 振翅声的播放器（循环，`null` = 没在响）。 */
    private var humPlayer: AudioPlayerController? = null

    /** 上一帧给振翅声下的指令（只在**翻转**时操作播放器，避免每帧重起）。 */
    private var humRequested = false

    /**
     * 振翅声的目标音量（0..1，含 [CompanionVoice.WING_HUM_VOLUME] 与距离增益）。
     *
     * 初值取满量程：`bird snd birdWingHum` 这类**还没有位姿**的调试通道也要能直接试听，
     * 一旦 [advance] 拿到距离就立刻换成按距离算的值。
     */
    private var humVolume = CompanionVoice.WING_HUM_VOLUME

    /** 已经写给播放器的音量（差值小于 [VOLUME_STEP] 就不重复写，省掉每帧的系统调用）。 */
    private var humVolumeWritten = -1f

    /** 鸟鸣播放器（一次性；新的一条会顶掉旧的）。 */
    private var chirpPlayer: AudioPlayerController? = null

    /** 最近一次真正起播的鸟鸣（读数用）。 */
    private var lastChirp: CompanionSound? = null

    /** 最近一次写进实体的头部位置（米，内容空间）；只用于日志回执。 */
    private var lastHeadM: Vec3? = null

    /** 已关闭（[close] 幂等；关闭后所有入口直接返回）。 */
    private var released = false

    /**
     * 绑定场景容器（`CompanionSystem.bindContent` 调一次）。
     *
     * 换容器（Stage 重建）时旧实体随旧容器失效：这里停播、清引用，
     * 资源本身留着（它们不依赖容器），下一次播放重新建实体。
     *
     * @param content 舱内场景内容容器
     */
    fun bindContent(content: SpatialViewContent) {
        if (released) return
        if (this.content === content) return
        stopHum()
        stopChirp()
        humEmitter = null
        chirpEmitter = null
        this.content = content
    }

    /**
     * 每帧把两个音源摆到鸟身上，并更新振翅声的音量。
     *
     * @param headM 鸟头位置（米，内容空间）；`null` = 本帧未知（保持原位）
     * @param backM 鸟背位置（米，内容空间）；`null` = 本帧未知（保持原位）
     * @param humVolume 本帧振翅声的目标音量（0..1，来自 `CompanionVoice.wingHumVolume`）；
     *   `null` = 本帧没有距离（保持上一帧的值）
     */
    fun advance(headM: Vec3?, backM: Vec3?, humVolume: Float? = null) {
        if (released) return
        reapFinishedChirp()
        lastHeadM = headM ?: lastHeadM
        moveEmitter(humEmitter, backM)
        moveEmitter(chirpEmitter, headM)
        if (humVolume != null) {
            this.humVolume = humVolume.coerceIn(0f, 1f)
            applyHumVolume()
        }
    }

    /**
     * 开 / 关振翅嗡嗡声（只在状态翻转时动播放器）。
     *
     * @param audible `true` = 应该响（鸟在飞），`false` = 应该停（栖停 / 收起）
     * @return `true` = 已经处于所要求的状态
     */
    fun setWingHum(audible: Boolean): Boolean {
        if (released) return false
        if (audible == humRequested) return true
        humRequested = audible
        if (!audible) {
            stopHum()
            Log.i(TAG_BIRD_SOUND, "BIRD-SOUND: 振翅声停")
            return true
        }
        val emitter = ensureEmitter(Kind.HUM) ?: return false
        val resource = resourceOf(CompanionSound.WING_HUM) ?: return false
        return runCatching {
                val controller = emitter.playAudio(resource)
                controller.setLoop(true)
                // 音量在起播前就写好：首帧不能是满量程再滑下来
                controller.setVolume(humVolume)
                humVolumeWritten = humVolume
                controller.play()
                humPlayer = controller
                Log.i(
                    TAG_BIRD_SOUND,
                    "BIRD-SOUND: 振翅声起播（循环，音量=${fmt(humVolume)}，" +
                        "可闻半径=${CompanionVoice.WING_HUM_SILENT_M} m）",
                )
                true
            }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 振翅声起播失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 把目标音量写给正在响的振翅播放器。
     *
     * **音量 0 不停播放器**：鸟飞进 / 飞出 1 m 时反复 stop/play 会听到起播的咔哒声，
     * 而 0 音量在听感上与"没在播"等价。真正的开关只有 [setWingHum]。
     */
    private fun applyHumVolume() {
        val controller = humPlayer ?: return
        if (kotlin.math.abs(humVolume - humVolumeWritten) < VOLUME_STEP) return
        writeHumVolume(controller)
    }

    /** 写一次音量（失败只记日志：声音坏了不能影响飞行）。 */
    private fun writeHumVolume(controller: AudioPlayerController) {
        runCatching {
            controller.setVolume(humVolume)
            humVolumeWritten = humVolume
        }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 振翅声音量写入失败 -> ${it.message}") }
    }

    /**
     * 播一条一次性鸟鸣（新的一条顶掉旧的）。
     *
     * @param cue 要播的鸟鸣（调用方保证不是 [CompanionSound.WING_HUM]）
     * @return `true` = 已经起播
     */
    fun playChirp(cue: CompanionSound): Boolean {
        if (released) return false
        val emitter = ensureEmitter(Kind.CHIRP) ?: return false
        val resource = resourceOf(cue) ?: return false
        stopChirp()
        return runCatching {
                val controller = emitter.playAudio(resource)
                controller.setLoop(false)
                controller.play()
                chirpPlayer = controller
                lastChirp = cue
                Log.i(TAG_BIRD_SOUND, "BIRD-SOUND: 鸟鸣起播 ${cue.key} 头=(${describe(lastHeadM)})")
                true
            }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 鸟鸣起播失败 ${cue.key} -> ${it.message}") }
            .getOrDefault(false)
    }

    /** 一行读数（`bird status` 用）。 */
    /** 独立播放器复用随头移动的实体，鸟鸣结束时不关闭教程。 */
    fun playGuide(file: File, head: Vec3): AudioPlayerController {
        lastHeadM = head
        val emitter = checkNotNull(ensureEmitter(Kind.CHIRP))
        moveEmitter(emitter, head)
        val resource = AudioResource.load(file.name, file.absolutePath, LoadType.FROM_STORAGE)
        guideResource = resource
        val player = emitter.playAudio(resource)
        guidePlayer = player
        player.setLoop(false)
        player.play()
        return player
    }

    private var guidePlayer: AudioPlayerController? = null
    private var guideResource: AudioResource? = null

    fun stopGuide() {
        runCatching { guidePlayer?.stop() }
        runCatching { guidePlayer?.close() }
        runCatching { guideResource?.close() }
        guidePlayer = null
        guideResource = null
    }

    fun statusLine(): String {
        val hum = if (humPlayer != null) "响" else "静"
        val chirp = lastChirp?.key ?: "无"
        return "声音=振翅$hum(${fmt(humVolume)}) 已载入=${resources.size}/${CompanionSound.entries.size} 最近鸟鸣=$chirp"
    }

    /** 释放播放器、资源与两个音源实体（幂等）。 */
    override fun close() {
        if (released) return
        released = true
        stopGuide()
        stopHum()
        stopChirp()
        for ((cue, resource) in resources) {
            runCatching { resource.close() }
                .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 资源释放失败 ${cue.key} -> ${it.message}") }
        }
        resources.clear()
        destroyEmitter(humEmitter)
        destroyEmitter(chirpEmitter)
        humEmitter = null
        chirpEmitter = null
        content = null
        Log.i(TAG_BIRD_SOUND, "BIRD-SOUND: 已释放")
    }

    // ---- 内部：播放器 -------------------------------------------------------

    /** 停掉振翅循环（幂等）。 */
    private fun stopHum() {
        val controller = humPlayer ?: return
        humPlayer = null
        runCatching {
            controller.stop()
            controller.close()
        }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 停振翅声失败 -> ${it.message}") }
    }

    /** 停掉正在播的鸟鸣（幂等）。 */
    private fun stopChirp() {
        val controller = chirpPlayer ?: return
        chirpPlayer = null
        runCatching {
            controller.stop()
            controller.close()
        }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 停鸟鸣失败 -> ${it.message}") }
    }

    /**
     * 收掉**已经播完**的鸟鸣。
     *
     * 平台在非循环音频自然播完时不给回调，不主动收就会一直留着播放器，
     * 读数会永远显示"最近鸟鸣=xxx"而看不出是否真的响过（`ShipSpatialCues` 同一坑）。
     */
    private fun reapFinishedChirp() {
        val controller = chirpPlayer ?: return
        val completed = runCatching { controller.isCompleted() }.getOrDefault(false)
        if (!completed) return
        Log.i(TAG_BIRD_SOUND, "BIRD-SOUND: 鸟鸣播完 ${lastChirp?.key}")
        stopChirp()
    }

    // ---- 内部：实体 ---------------------------------------------------------

    /** 两个音源的用途（决定音量与可闻半径）。 */
    private enum class Kind {
        /** 鸟背的振翅声：音量小、半径近。 */
        HUM,

        /** 鸟头的鸟鸣：原电平、覆盖整间房。 */
        CHIRP,
    }

    /**
     * 取（必要时创建）某个用途的音源实体。
     *
     * @param kind 用途
     * @return 实体；容器未就绪或创建失败时 `null`
     */
    private fun ensureEmitter(kind: Kind): Entity? {
        val existing = if (kind == Kind.HUM) humEmitter else chirpEmitter
        if (existing != null && existing.valid) return existing
        val container = content ?: run {
            Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 场景容器还没就绪，${kind.name} 音源不建")
            return null
        }
        return runCatching {
                val created = Entity()
                created.setName(if (kind == Kind.HUM) ENTITY_HUM else ENTITY_CHIRP)
                created.components[TransformComponent::class.java] = TransformComponent()
                val audio =
                    when (kind) {
                        Kind.HUM ->
                            // 组件音量取满量程：真正的电平由每帧写进播放器的
                            // `CompanionVoice.wingHumVolume` 决定（见类注释"距离门控"）
                            ObjectAudioComponent(
                                volume = 1f,
                                soundRadiusLevel = CompanionVoice.WING_HUM_RADIUS_LEVEL,
                            )
                        Kind.CHIRP ->
                            ObjectAudioComponent(
                                volume = CompanionVoice.CHIRP_VOLUME,
                                soundRadiusLevel = CompanionVoice.CHIRP_RADIUS_LEVEL,
                            )
                    }
                // 衰减口径：鸟鸣取 FIXED（需求"鸟鸣声范围覆盖房间"，只留方位、不随距离变电平）。
                // 振翅声也取 FIXED —— 它的距离感**完全由 `CompanionVoice.wingHumVolume` 给**
                // （1 m 外为 0）。两者都不用 LINEAR：平台这一版没有这个枚举
                // （`.tmp-sdk` 实测只有 FIXED / INVERSE_SQUARED）。
                audio.distanceAttenuationMode = DistanceAttenuationMode.FIXED
                created.components[ObjectAudioComponent::class.java] = audio
                // 建之前就知道在哪：立刻摆过去，避免首帧从原点出声
                val position = if (kind == Kind.HUM) null else lastHeadM
                if (position != null) {
                    created.components[TransformComponent::class.java]?.setPosition(
                        Vector3(position.x, position.y, position.z),
                    )
                }
                container.addRoomEntity(created)
                if (kind == Kind.HUM) humEmitter = created else chirpEmitter = created
                Log.i(TAG_BIRD_SOUND, "BIRD-SOUND: 音源已挂上（${created.getName()}）")
                created
            }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 音源创建失败 ${kind.name} -> ${it.message}") }
            .getOrNull()
    }

    /** 把音源摆到某个位置（实体还没建就什么都不做 —— 建的时候会按缓存位置补一次）。 */
    private fun moveEmitter(emitter: Entity?, positionM: Vec3?) {
        if (emitter == null || positionM == null) return
        if (!emitter.valid) return
        runCatching {
            emitter.components[TransformComponent::class.java]?.setPosition(
                Vector3(positionM.x, positionM.y, positionM.z),
            )
        }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 音源摆位失败 -> ${it.message}") }
    }

    /** 销毁一个音源实体（幂等）。 */
    private fun destroyEmitter(emitter: Entity?) {
        if (emitter == null) return
        runCatching { emitter.destroy() }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 音源实体销毁失败 -> ${it.message}") }
    }

    // ---- 内部：资源 ---------------------------------------------------------

    /**
     * 取（必要时载入）一条素材的资源。
     *
     * @param cue 声音
     * @return 资源；拷文件或载入失败时 `null`
     */
    private fun resourceOf(cue: CompanionSound): AudioResource? {
        resources[cue]?.let { return it }
        val rawId = RAW_IDS[cue] ?: return null
        val file = copyToCache(cue, rawId) ?: return null
        val resource =
            runCatching { AudioResource.load("bird-${cue.key}", file.absolutePath, LoadType.FROM_STORAGE) }
                .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 载入失败 ${cue.key} -> ${it.message}") }
                .getOrNull()
                ?: return null
        resources[cue] = resource
        Log.i(TAG_BIRD_SOUND, "BIRD-SOUND: 素材已载入 ${cue.key}（${file.length()} 字节）")
        return resource
    }

    /**
     * 把 `res/raw` 素材落到缓存目录（**按字节数**幂等，与 `ShipSpatialCues` 同一口径）。
     *
     * 只判"文件存在"会让改了素材之后一直播旧文件（缓存不会自己失效）。
     *
     * @param cue 声音
     * @param rawId `res/raw` 资源 id
     * @return 落盘后的文件；失败时 `null`
     */
    private fun copyToCache(cue: CompanionSound, rawId: Int): File? =
        runCatching {
                val dir = File(context.cacheDir, CACHE_DIR_NAME)
                if (!dir.exists() && !dir.mkdirs()) return@runCatching null
                val target = File(dir, "${cue.key}.wav")
                val raw = context.resources.openRawResource(rawId).use { it.readBytes() }
                if (raw.isEmpty()) return@runCatching null
                if (target.length() == raw.size.toLong()) return@runCatching target
                // 写 .tmp 再改名：进程被杀在写完一半时不会留下"看起来存在但截断"的文件
                val temp = File(dir, "${cue.key}.wav.tmp")
                temp.outputStream().use { it.write(raw) }
                if (!temp.renameTo(target)) {
                    temp.delete()
                    return@runCatching null
                }
                target
            }
            .onFailure { Log.w(TAG_BIRD_SOUND, "BIRD-SOUND: 落盘失败 ${cue.key} -> ${it.message}") }
            .getOrNull()

    /** 音量的日志形态（两位小数，日志里能直接读）。 */
    private fun fmt(value: Float): String = String.format(java.util.Locale.US, "%.2f", value)

    /** 把位置写成日志形态；`null` 写成 `—`（日志里要能直接读）。 */
    private fun describe(position: Vec3?): String =
        if (position == null) {
            "—"
        } else {
            String.format(
                java.util.Locale.US,
                "%.2f, %.2f, %.2f",
                position.x,
                position.y,
                position.z,
            )
        }

    companion object {

        /** 振翅声音源实体名（层级树里能一眼认出）。 */
        private const val ENTITY_HUM = "BirdWingHum"

        /** 鸟鸣音源实体名。 */
        private const val ENTITY_CHIRP = "BirdChirp"

        /** 缓存目录名：`cacheDir/bird-sounds/`（可随时被系统清掉，清了会重新拷）。 */
        private const val CACHE_DIR_NAME = "bird-sounds"

        /**
         * 音量写入门限：差值小于它就跳过 `setVolume`。
         *
         * 0.01 相当于 60 FPS 下每次都要变才写；鸟悬停时音量本来就不变，
         * 不设门限就是每帧一次 IPC。
         */
        private const val VOLUME_STEP = 0.01f

        /**
         * 声音 → `res/raw` 素材（适配层唯一的对照表）。
         *
         * 六条素材全部由 `tools/asset/make_companion_sounds.py` 合成（自研，无第三方许可）。
         * 换了素材只改这里，领域层 `CompanionSound` 不动。
         */
        private val RAW_IDS: Map<CompanionSound, Int> =
            mapOf(
                CompanionSound.WING_HUM to R.raw.sfx_bird_wing_hum,
                CompanionSound.CHIRP_GREETING to R.raw.sfx_bird_chirp_greeting,
                CompanionSound.CHIRP_HAPPY to R.raw.sfx_bird_chirp_happy,
                CompanionSound.CHIRP_BORED to R.raw.sfx_bird_chirp_bored,
                CompanionSound.CHIRP_HUNGRY to R.raw.sfx_bird_chirp_hungry,
                CompanionSound.CHIRP_ANXIOUS to R.raw.sfx_bird_chirp_anxious,
            )

        /**
         * 建一个音频通道（构造不读文件、不建实体）。
         *
         * @param context 应用上下文
         */
        fun create(context: Context): CompanionAudio = CompanionAudio(context)
    }
}
