package com.spacetraveler.musicbox.adapter

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.CollectRules
import com.spacetraveler.musicbox.CollectedBody
import com.spacetraveler.musicbox.CelestialLibrary
import com.spacetraveler.musicbox.MusicBoxFeature
import com.spacetraveler.musicbox.MusicBoxInstrument
import com.spacetraveler.musicbox.NearbyBodyText
import com.spacetraveler.musicbox.body.BodyBake
import com.spacetraveler.musicbox.body.BodyBakeSpec
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyIdentity
import com.spacetraveler.musicbox.body.BodyIdentityCodec
import com.spacetraveler.musicbox.body.BodyModelSpec
import com.spacetraveler.musicbox.grab.InstrumentGrab
import com.spacetraveler.musicbox.hologram.HologramGeometry
import com.spacetraveler.musicbox.orbit.CenterFollower
import com.spacetraveler.musicbox.orbit.OrbitKinematics
import com.spacetraveler.musicbox.orbit.OrbitPlane
import com.spacetraveler.musicbox.orbit.OrbitQuantizer
import com.spacetraveler.musicbox.orbit.OrbitSlots
import com.spacetraveler.musicbox.playback.PlaybackArbiter
import com.spacetraveler.musicbox.playback.PlaybackBell
import com.spacetraveler.musicbox.playback.PlaybackEffect
import com.spacetraveler.musicbox.playback.PlaybackSession
import com.spacetraveler.musicbox.record.RecordBuildStage
import com.spacetraveler.musicbox.record.RecordLimits
import com.spacetraveler.musicbox.record.RecordManifest
import com.spacetraveler.musicbox.record.RecordPlaybackMode
import com.spacetraveler.musicbox.record.RecordPlaybackState
import com.spacetraveler.musicbox.track.TrackCandidate
import com.spacetraveler.musicbox.track.TrackImportRules
import com.spacetraveler.settings.MusicBoxSettings
import com.spacetraveler.universe.PlanetarySystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.util.UUID
import kotlin.math.PI
import kotlin.math.pow

/**
 * 天体音乐盒的**装配层**：把纯领域对象、实体、贴图、音频接在一起。
 *
 * ## 它做什么 / 不做什么
 *
 * | 做 | 不做 |
 * | --- | --- |
 * | 召唤 / 收起唱片机的实体 | 轨道几何（`orbit` 包纯函数） |
 * | 在后台烘焙贴图、主线程建贴图 | 播放状态机的计时判定（`playback/PlaybackSession`） |
 * | 每帧推进相位并写进 ECS | 单个实例仲裁（`PlaybackArbiter`） |
 * | 起停音频（声源在球心） | 平板的 Compose 界面（`ui` 包，下一步） |
 *
 * ## 为什么所有入口都先看 [MusicBoxFeature.ENABLED]
 *
 * 宏开关必须"关掉就真的什么都不做"。组合根只调 [create]，它返回 `null` 时
 * 上层连一次方法调用都不会发生；每个公开方法仍再判一次，是为了让调试指令
 * 与将来的 UI 在误接的情况下也只是空操作，而不是建出半个唱片机。
 */
class MusicBoxSystem private constructor(context: Context) {

    /** 应用上下文（只用于缓存目录，不持有 Activity）。 */
    private val appContext: Context = context.applicationContext

    /** 收藏库（内存态，唯一的可变来源；落盘见 [bodyCache]）。 */
    val library: CelestialLibrary = CelestialLibrary()

    /** 单实例仲裁（同一时刻只有一个在响、只有一个放大）。 */
    val arbiter: PlaybackArbiter = PlaybackArbiter()

    /**
     * 天体唱片机当前是否正在播放唱片（只读）。
     *
     * 供**天体背景音乐**做压低判定（需求 2026-12-10 第 5 条）：唱片机一响，
     * 抵达背景音立刻减半并在 30 s 内消失。写者只有 [arbiter]，这里只是转发，
     * 避免音频层为了读一个播放状态而依赖整个唱片机模块。
     */
    val isRecordPlaying: Boolean
        get() = arbiter.playingRecordId != null

    /** 唱片文件读写（生成 / 解包 / 原地改清单）。 */
    private val recordStore: MusicBoxRecordStore = MusicBoxRecordStore(appContext)

    /**
     * 唱片机的配置项（中心乐器）。
     *
     * **唯一写者**：设置页经 `host.musicBoxSystem?.setInstrument(...)` 改它；
     * 本类自己不再留一份 `instrument` 内存字段（两份状态必然漂移）。
     */
    val settings: MusicBoxSettings = MusicBoxSettings(appContext)

    /** 收藏库 / 配方 / 曲目草稿的磁盘适配。 */
    private val bodyCache: MusicBoxBodyCache = MusicBoxBodyCache(appContext)

    /** 本机玩家 id（谱系用；**不含设备号 / 账号 / IP**，每次安装一个随机值）。 */
    private val playerId: String = UUID.randomUUID().toString()

    /** 天体配方缓存（fingerprint → 完整配方；按需从磁盘读）。 */
    private val descriptors = HashMap<String, BodyDescriptor>()

    /** 待打包曲目（fingerprint → 列表；与磁盘草稿同步）。 */
    private val drafts = HashMap<String, MutableList<TrackCandidate>>()

    /**
     * 正在生成唱片的指纹集合（跨线程读写的"生成闸"）。
     *
     * 为什么需要：生成一张 40 MB 音轨的唱片在模拟器上约 67 s（2026-12-08 实测），
     * 这段时间里 `hasRecord` 仍为 false，重复点击会并发写两张唱片、后一张覆盖先一张。
     * 只允许同一颗天体同时有一张在生成；失败 / 成功 / 提前返回都必须放闸（见 `finally`）。
     */
    private val buildsInFlight = mutableSetOf<String>()

    /**
     * 正在生成唱片的天体指纹（`null` = 没有在生成）。
     *
     * 阶段回调来自 IO 线程，必须"投递到主线程、且仍在生成时才写提示行"：
     * 否则最后一段（校验中）可能晚于"已生成"落地，界面永远停在中间态。
     * 只在主线程读写（设置处 / `finally` 清理 / `showBuildStage`）。
     */
    private var buildingFingerprint: String? = null

    /** 每张在轨唱片的播放状态机（recordId → session）。 */
    private val sessions = HashMap<String, PlaybackSession>()

    /** 收藏库是否已从磁盘装载（首次入口懒装，避免构造期做 IO）。 */
    private var libraryLoaded = false

    /** 最近一次生成唱片的结果（平板 app 的提示行）。 */
    var lastBuildMessage: String = ""
        private set

    /** 界面用：每次库 / 唱片 / 播放状态变化 +1（Compose 观察它触发重组）。 */
    var uiVersion: Long = 0L
        private set

    /** 手部捏合上一帧是否按住（边沿判定：一次捏合只抓一次）。 */
    private var handPinchHeld: Boolean = false

    /** 手正捏着哪张唱片的铃铛（`null` = 没在拖）。 */
    private var handBellRecordId: String? = null

    // ---- 平板全息预览（§7.3 / §7.4） ----

    /** 全息装置（懒建：第一次打开预览时创建；**与唱片机是否召唤无关**）。 */
    private var hologram: MusicBoxHologramRig? = null

    /** 全息打开进度 0..1（0 = 收起，1 = 完整 20 cm）。 */
    private var hologramOpenFraction: Float = 0f

    /**
     * 全息球当前绑着的贴图属于哪颗天体（指纹）；`null` = 还没绑。
     *
     * 为什么必须记：全息球只有**一个**实体、材质也只有一份，换一颗天体是"重绑贴图"，
     * 不是换实体。旧实现只看 `hasTexture`（有没有贴图），于是第二颗永远走进"已经绑过"
     * 的早退分支，屏幕上一直显示第一颗的脸（2026-12-08 用户报「切换模型不切换」）。
     */
    private var hologramTextureFingerprint: String? = null

    /** 已经开始预烘的天体（避免重复起预烘协程）。 */
    private val hologramTexturePending = HashSet<String>()

    /**
     * 已烘好、**还没绑上去**的全息贴图（指纹 → 贴图）。
     *
     * 为什么要缓存：`TextureResource.create` 在模拟器上单张 0.8–0.9 s（KB C50），
     * 首次切换要等两三秒，看起来就像"没切换"。预烘好之后切换只是 `setBaseColorTexture`。
     * 所有权约定：贴图一旦 `bindTexture` 交给装置，就从缓存里摘掉（装置负责关旧的），
     * 因此缓存里只放"没被任何实体引用"的贴图，释放时统一 close。
     */
    private val hologramTextureCache = LinkedHashMap<String, TextureResource>()

    /** 是否已经发起过全息贴图预烘（一次就够，列表变化不影响首批）。 */
    private var hologramPrefetchStarted = false

    /** 文字牌贴图是否已经烘过（一次就够，文案固定）。 */
    private var hologramPlateBaked: Boolean = false

    /** 文字牌贴图是否正在烘（防止同一帧重复起协程）。 */
    private var hologramPlateBaking: Boolean = false

    /** 平板屏幕中心（米，Stage 坐标）；`null` = 平板不在场内。 */
    private var tabletScreenCenterM: Vec3? = null

    /** 平板屏幕正面法线（单位向量，指向玩家）。 */
    private var tabletNormalM: Vec3? = null

    /** 平板屏幕上方向（单位向量）；拿不到时退回世界上方向。 */
    private var tabletUpM: Vec3 = Vec3.UP

    /** 音乐盒 app 是否正开着（放回平板要求它开着，需求 §7.4）。 */
    private var musicBoxAppOpen: Boolean = false

    /** 手正抓着全息球（`null` = 没抓）。 */
    private var handHologramGrabbed: Boolean = false

    /** 全息抓握上一帧是否按住握拳（边沿判定：一次握拳只抓一次）。 */
    private var handFistHeld: Boolean = false

    /** 中心乐器的即时抓握（§8.6）：命中 / 跟手 / 1° 旋转 / 1.2 m 夹取全在它里面。 */
    private val instrumentGrab = InstrumentGrab()

    /** 召唤唱片机那一刻的中心位置（米）：中心乐器位移的夹取圆心（§8.6「1.2 m 内」）。 */
    private var summonOriginM: Vec3? = null

    /** 这一抓是否已经把球拖成世界实体（≥ 5 cm）。 */
    private var handHologramDetached: Boolean = false

    /** 被拿在手里 / 已放下的世界实体是谁（指纹）。 */
    private var handHologramFingerprint: String? = null

    init {
        // 库一变形就落盘：改名 / 挂唱片 / 删唱片都只在这里落一次，别处不再各写一份
        library.addListener {
            uiVersion += 1
            bodyCache.saveLibrary(library.bodies())
        }
        // 读音乐权限的结果回到这里（LaunchActivity 转发）：授权成功就立刻扫一次，
        // 玩家点完"允许"能马上看到列表，不用再点一次「添加音乐」。
        MusicAudioAccess.setResultHandler { granted ->
            if (granted) {
                refreshLocalAudio()
            } else {
                uiVersion += 1
                Log.i(TAG, "MUSICBOX: 用户拒绝了读本机音乐的权限")
            }
        }
    }

    /** 协程作用域：跟着这套系统的生命周期走，[dispose] 时整体取消。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var content: SpatialViewContent? = null
    private var rig: MusicBoxTurntableRig? = null
    private var follower: CenterFollower = CenterFollower()

    /** 中心模型当前位置（米，Stage 坐标）。 */
    private var centerM: Vec3 = Vec3.ZERO

    /** 唱片机是否已召唤。 */
    val isSummoned: Boolean get() = rig != null

    /**
     * 标点用的中心乐器位姿：中心（Stage 米）和乐器自己的旋转（局部 → 世界）。
     *
     * 旋转写在 `corePivot` 上，不在整机根上，所以不能只读根实体。
     * 没召唤时 `null`。旋转还没有（刚召唤、手腕数据还没来）时用单位姿态，盒子先轴对齐。
     */
    fun instrumentCalibrationPose(): Pair<Vec3, FlightQuat>? {
        val current = rig ?: return null
        return current.centerStage() to (instrumentGrab.rotation ?: FlightQuat.IDENTITY)
    }

    /**
     * 中心乐器抓握前先减掉的房间平移。`null` = 不平移。
     *
     * 只影响「掌心到乐器中心」这一下，不改变公转 / 自转用的别的手数据。
     */
    var grabHandAdjust: ((Vec3) -> Vec3)? = null

    /** 当前乐器（`piano` / `pipa`）：只读代理到 [settings]，不再另存一份。 */
    val instrument: String get() = settings.instrument

    /** 轨道上的唱片（recordId → 运行态）。 */
    private val orbits = LinkedHashMap<String, OrbitRuntime>()

    /** 一张唱片在轨道上的运行态。 */
    private class OrbitRuntime(
        val recordId: String,
        val displayName: String,
        val descriptor: BodyDescriptor,
        val plane: OrbitPlane,
        /** 松手点到核心的距离（米）：放置后从这里"飞"到目标轨道半径。 */
        val releaseRadiusM: Float,
        /** 缩略直径（米）：由唱片档位决定，1–6 cm（放大态另算 20 cm）。 */
        val thumbnailDiameterM: Float,
        var audioPath: String?,
        var trackTitle: String,
    ) {
        /** 公转相位（弧度）。 */
        var phaseRad: Float = 0f

        /**
         * 自转相位（弧度）：播放时由音频进度驱动（周期 = 曲目时长），
         * 未播放时是慢速视觉自转（让缩略天体看起来"活着"）。
         */
        var spinRad: Float = 0f

        /** 解包出来的音轨（按清单顺序）；空 = 还没有可播的音乐。 */
        var tracks: List<MusicBoxRecordStore.UnpackedTrack> = emptyList()

        /** 当前曲目下标（0 起，指 [tracks]）。 */
        var trackIndex: Int = 0

        /** 播放模式（与唱片清单里的值同步）。 */
        var mode: RecordPlaybackMode = RecordPlaybackMode.DEFAULT

        /** 曲目总时长（毫秒）：自转周期用。 */
        fun trackDurationMs(): Long = tracks.getOrNull(trackIndex)?.durationMs ?: 0L

        /** 放置过渡已经过去的时间（秒）；到 [OrbitKinematics.PLACEMENT_TRANSIT_SECONDS] 后停在轨道上。 */
        var transitElapsedSeconds: Float = 0f

        /** 这一帧的轨道半径（米）：过渡期间从 [releaseRadiusM] 缓入到 [plane] 的半径。 */
        fun radiusNowM(): Float = OrbitKinematics.placementTransitRadiusM(
            startRadiusM = releaseRadiusM,
            targetRadiusM = plane.radiusM,
            elapsedSeconds = transitElapsedSeconds,
        )

        /**
         * 铃铛的**指针方向**（单位向量，世界系）：`null` = 铃铛没放（隐藏）。
         *
         * 需求：「铃铛只随天体公转，不跟随自转」——所以方向在世界系里固定不动，
         * 位置每帧按 `天体球心 + 方向 × 悬挂距离` 重算（见 `advance`）。
         * 北极静止态 = `(0, 1, 0)`；吸附到某条带 = 放上那一刻的球面法线。
         */
        var bellNeedleM: Vec3? = null
    }

    /**
     * 绑定场景容器（组合根在 `bindContent` 时调用一次）。
     *
     * 已经召唤过唱片机时会把实体重建到新容器里 —— 换承载模型（房间 / 世界）时不会掉。
     */
    fun bindContent(content: SpatialViewContent) {
        if (this.content === content) return
        this.content = content
        // 全息实体挂在旧容器里：换容器就整套重来（贴图 / 文字牌重新烘一次）
        hologram?.dispose()
        hologram = null
        hologramOpenFraction = 0f
        hologramPlateBaked = false
        hologramPlateBaking = false
        // 换容器 = 换了一整套实体，贴图随旧实体一起没了：缓存与记账都清空，
        // 否则下一帧"已经是这颗的贴图"会早退，全息球永远没有贴图。
        clearHologramTextureCache()
        if (rig != null) {
            val wasSummoned = true
            dismiss()
            if (wasSummoned) summonAt(centerM)
        }
    }

    // ---- 全息预览（平板眼睛图标） -------------------------------------------

    /**
     * 每帧把平板位姿喂进来（组合根在帧循环里调用一次）。
     *
     * ## 为什么位姿由组合根给，而不是本类去问平板
     *
     * 平板位姿的所有者是 `PortholeEditorHost`；音乐盒只声明"我需要一个屏幕中心 + 法线"。
     * 传入纯 `Vec3` 之后本类不认识平板模块，删掉平板也不影响音乐盒编译
     * （`modular-decoupling.mdc` 的验金石）。
     *
     * @param screenCenterM 屏幕中心（米，Stage 坐标）；`null` = 平板不在场内
     * @param normalM 屏幕正面法线（单位向量，指向玩家）
     * @param upM 屏幕上方向；`null` 时用世界上方向
     * @param appOpen 音乐盒 app 是否正开着（放回判定需要）
     */
    fun feedTabletPose(
        screenCenterM: Vec3?,
        normalM: Vec3?,
        upM: Vec3?,
        appOpen: Boolean,
    ) {
        if (!MusicBoxFeature.ENABLED) return
        val wasAppOpen = musicBoxAppOpen
        musicBoxAppOpen = appOpen
        // 音乐盒 app 一开就预烘全息贴图：等玩家点眼睛时切谁都是缓存命中，
        // 否则第一次切换要等 1–3 s 的烘焙，看起来像"没切换"（2026-12-08）。
        if (appOpen && !wasAppOpen) prefetchHologramTextures()
        tabletScreenCenterM = screenCenterM
        tabletNormalM = normalM
        tabletUpM = upM ?: Vec3.UP
        val current = hologram ?: return
        if (screenCenterM == null || normalM == null) {
            // 平板被搬走 / 收起：全息跟着不画（被拿走的世界实体不受影响）
            current.setVisible(false)
            return
        }
        current.setVisible(true)
        current.setPose(screenCenterM, normalM, tabletUpM)
    }

    /** 全息球球心的世界位置（米）；平板不在场内返回 `null`。 */
    private fun hologramSlotCenterM(): Vec3? {
        val center = tabletScreenCenterM ?: return null
        val normal = tabletNormalM ?: return null
        return HologramGeometry.slotCenterM(center, normal)
    }

    /** 是否有全息在显示（平板眼睛图标为"睁"）。 */
    val isHologramOpen: Boolean get() = arbiter.hologramBodyFingerprint != null

    /**
     * 这张唱片是否已经**在天体唱片机上**（设计 §7.2 的 `IN_PLAYER`）。
     *
     * 判据只有一条：`orbits` 里有它的运行态。**注意两套 id**：`orbits` 的键是
     * `CollectedBody.recordId`（唱片文件 id），而全息 / 列表用的是 `fingerprint`
     * （天体指纹）。两者不是同一个字符串，直接拿指纹查轨道永远查不到
     * （2026-12-08 模拟器实测：全息照常打开，说明这条排除规则当时是空转的）。
     *
     * @param fingerprint 天体指纹（与 `library.body(...)` 同一个键）
     */
    fun isInPlayer(fingerprint: String): Boolean {
        if (orbits.containsKey(fingerprint)) return true
        val recordId = library.body(fingerprint)?.recordId ?: return false
        return orbits.containsKey(recordId)
    }

    /**
     * 打开全息预览（眼睛图标切开 / 列表点击）。
     *
     * 全局唯一：已经开着别人的，旧的立即关闭（眼睛图标回到闭）。
     *
     * @return 一行读数
     */
    fun openHologram(fingerprint: String): String {
        if (!MusicBoxFeature.ENABLED) return "music：功能已禁用"
        ensureLibraryLoaded()
        val body = library.body(fingerprint) ?: return "music：没有这颗天体"
        if (arbiter.takenBodyFingerprint == fingerprint) {
            return "music：${body.displayName} 已被拾取（放回平板后会重新出现）"
        }
        // §7.3 排除规则：同一颗不能同时在两个装置里。音轨已经在轨道上时（IN_PLAYER）
        // 再开全息，会出现"同一颗天体一个在天体唱片机上、一个浮在平板前"的两份实体。
        if (isInPlayer(fingerprint)) {
            return "music：${body.displayName} 在天体唱片机中（先在唱片机上取下来）"
        }
        if (tabletScreenCenterM == null) return "music：平板不在场内（先 tablet show）"
        val replaced = arbiter.claimHologram(fingerprint)
        ensureHologramRig()
        // 第一次打开才从 0 长出来；在已开着的全息里换一颗不重播动画
        if (replaced == null && !isHologramOpenFractionRunning()) hologramOpenFraction = 0f
        refreshHologramTexture(fingerprint)
        prefetchHologramTextures()
        bakeHologramPlateIfNeeded()
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 全息打开 ${body.displayName}${if (replaced != null) "（顶替 ${replaced.take(8)}）" else ""}")
        return if (replaced != null) {
            "music：全息预览切到 ${body.displayName}（同时只允许一个）"
        } else {
            "music：全息预览 ${body.displayName}（屏前 40cm，直径 20cm）"
        }
    }

    /**
     * 关闭全息预览（眼睛图标再点一次）。
     *
     * @param fingerprint 只关这一颗；`null` = 关掉当前那颗
     */
    fun closeHologram(fingerprint: String? = null): String {
        val current = arbiter.hologramBodyFingerprint ?: return "music：当前没有全息预览"
        if (fingerprint != null && fingerprint != current) return "music：全息里不是这颗天体"
        arbiter.releaseHologram(current)
        handHologramGrabbed = false
        handHologramDetached = false
        handHologramFingerprint = null
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 全息关闭 ${current.take(8)}")
        return "music：已收起全息预览"
    }

    /** 全息状态读数（调试 / 取证）。 */
    /**
     * `music pose`：打一行**平板位姿 → 全息槽位**的读数。
     *
     * 为什么需要：验"捏住全息球拖离 5 cm"时，调试手要给到**球心坐标**，而球心 =
     * 屏幕中心 + 法线 × 40 cm，屏幕中心又是平板实体的位置。没有这条读数就只能
     * 靠猜坐标，抓不抓得到全变成运气。读数里直接给出槽位，粘到 `cabin hand` 即可。
     */
    fun poseReadout(): String {
        val center = tabletScreenCenterM
        val normal = tabletNormalM
        if (center == null || normal == null) return "music：平板位姿不在场（先把平板摆到眼前）"
        val slot = HologramGeometry.slotCenterM(center, normal)
        return String.format(
            java.util.Locale.US,
            "music：平板=(%.3f, %.3f, %.3f) 法线=(%.2f, %.2f, %.2f) 槽位=(%.3f, %.3f, %.3f) " +
                "app=%s 全息=%s 已拾取=%s",
            center.x,
            center.y,
            center.z,
            normal.x,
            normal.y,
            normal.z,
            slot.x,
            slot.y,
            slot.z,
            if (musicBoxAppOpen) "开" else "关",
            arbiter.hologramBodyFingerprint?.take(8) ?: "关",
            arbiter.takenBodyFingerprint?.take(8) ?: "无",
        )
    }

    /**
     * 全息装置状态读数（`music hologram`）。
     */
    fun hologramReadout(): String {
        val current = hologram
        val open = arbiter.hologramBodyFingerprint
        val taken = arbiter.takenBodyFingerprint
        return buildString {
            append("music：全息 ")
            append(if (open != null) "开=${open.take(8)}" else "关")
            append(" 进度=${"%.2f".format(hologramOpenFraction)}")
            append(" 平板=").append(if (tabletScreenCenterM != null) "在场" else "不在场")
            append(" app=").append(if (musicBoxAppOpen) "开" else "关")
            append(" 装置=").append(if (current != null) "在" else "未建")
            // 贴图读到"哪一颗的"才算能判"切换有没有生效"：只有"有/无"没法区分
            // "绑了上一颗的脸"（2026-12-08 那个 bug 的形态）。
            append(" 贴图=").append(
                when {
                    current?.hasTexture != true -> "无"
                    hologramTextureFingerprint != null -> hologramTextureFingerprint!!.take(8)
                    else -> "有"
                },
            )
            if (taken != null) append(" 已拾取=").append(taken.take(8))
        }
    }

    /** 全息装置是否已经建出来（第一次打开预览时才建）。 */
    private fun ensureHologramRig() {
        if (hologram != null) return
        val container = content ?: return
        hologram = MusicBoxHologramRig.attach(container)
        // 建出来立刻摆到当前平板位姿，避免第一帧落在原点
        val center = tabletScreenCenterM
        val normal = tabletNormalM
        if (center != null && normal != null) hologram?.setPose(center, normal, tabletUpM)
    }

    /** 打开进度是否正在推进（用于判断"要不要重播动画"）。 */
    private fun isHologramOpenFractionRunning(): Boolean = hologramOpenFraction > 0.001f

    /**
     * 把全息球贴图换成 `fingerprint` 那一颗的。
     *
     * 换一颗天体必须换贴图：全息球只有一份材质，早退条件不能是"已经有贴图"，
     * 只能是"已经是这一颗的贴图"。缓存命中时同一帧就换脸；没命中才起烘焙。
     */
    private fun refreshHologramTexture(fingerprint: String) {
        if (hologram == null) return
        if (hologramTextureFingerprint == fingerprint) return
        // 命中预烘缓存：只做一次 `setBaseColorTexture`（同一帧生效）
        hologramTextureCache.remove(fingerprint)?.let { texture ->
            bindHologramTexture(fingerprint, texture)
            Log.i(TAG, "MUSICBOX: 全息贴图换绑（缓存命中）${fingerprint.take(8)}")
            return
        }
        if (!hologramTexturePending.add(fingerprint)) return
        scope.launch {
            val texture = bakeHologramTexture(fingerprint)
            hologramTexturePending.remove(fingerprint)
            if (texture == null) return@launch
            // 烘焙是一次秒级挂起，这期间可能又切了：绑之前再确认当前全息仍是这一颗，
            // 否则晚到的那张会把别人顶掉（"点得快就一直错一颗"）。
            if (arbiter.hologramBodyFingerprint == fingerprint) {
                bindHologramTexture(fingerprint, texture)
            } else {
                // 没赶上：留在缓存里，下次切回来直接命中
                putHologramTexture(fingerprint, texture)
            }
        }
    }

    /**
     * 预烘所有已收藏天体的全息贴图（切谁都是缓存命中）。
     *
     * 串行烘：`TextureResource.create` 是秒级的重活（KB C50），并发会把模拟器帧率压垮，
     * 反而让"切换"看起来更卡。一次进场烘完全部，之后切换只花一次材质赋值。
     */
    private fun prefetchHologramTextures() {
        if (hologramPrefetchStarted) return
        hologramPrefetchStarted = true
        val fingerprints = bodies().map { it.fingerprint }
        if (fingerprints.isEmpty()) return
        Log.i(TAG, "MUSICBOX: 全息贴图预烘开始（${fingerprints.size} 颗）")
        scope.launch {
            for (fingerprint in fingerprints) {
                if (hologramTextureCache.containsKey(fingerprint) || hologramTextureFingerprint == fingerprint) continue
                if (!hologramTexturePending.add(fingerprint)) continue
                val texture = bakeHologramTexture(fingerprint)
                hologramTexturePending.remove(fingerprint)
                if (texture == null) continue
                if (arbiter.hologramBodyFingerprint == fingerprint) {
                    bindHologramTexture(fingerprint, texture)
                } else {
                    putHologramTexture(fingerprint, texture)
                }
                // 每烘完一张让出一次：长循环里不 yield 会把主线程上的帧循环挤住
                yield()
            }
            Log.i(TAG, "MUSICBOX: 全息贴图预烘完成（缓存 ${hologramTextureCache.size} 张）")
        }
    }

    /**
     * 烘一张全息球反照率贴图（**调用方负责**把返回的贴图交给装置或放进缓存）。
     *
     * @return `null` = 配方读不到 / 贴图创建失败（下一次打开会再试）
     */
    private suspend fun bakeHologramTexture(fingerprint: String): TextureResource? {
        val descriptor = descriptorOf(fingerprint) ?: return null
        val bakeStartNanos = System.nanoTime()
        val pixels = withContext(Dispatchers.Default) {
            BodyBake.bakeAlbedo(descriptor.appearance, 256, 128)
        }
        val bakeMs = (System.nanoTime() - bakeStartNanos) / 1_000_000
        // `TextureResource.create` 在模拟器上单张 0.8–0.9 s（KB C50），不能在主线程做
        val uploadStartNanos = System.nanoTime()
        val texture = withContext(Dispatchers.Default) {
            MusicBoxAssets.createTexture(pixels, 256, 128, "musicbox-holo-$fingerprint")
        }
        val uploadMs = (System.nanoTime() - uploadStartNanos) / 1_000_000
        // 耗时是"切换看起来卡不卡"的唯一判据：光栅（CPU 纯函数）/ 上传（平台贴图），
        // 实测都是秒级（2026-12-08 模拟器：光栅 0.5–4.8 s、上传 0.3–0.7 s），
        // 所以切换要快只能靠缓存命中，不能指望"烘得快"。
        Log.i(TAG, "MUSICBOX: 全息贴图烘焙 ${fingerprint.take(8)} 光栅=${bakeMs}ms 上传=${uploadMs}ms")
        return texture
    }

    /**
     * 把贴图绑上全息球。
     *
     * 装置把**上一张贴图交还**这里（不自己关）：放回缓存，下次切回那颗天体直接命中，
     * 不必重新烘（切换 A→B→A 是最常见的操作）。
     */
    private fun bindHologramTexture(fingerprint: String, texture: TextureResource) {
        val current = hologram ?: run {
            runCatching { texture.close() }
            return
        }
        val previousFingerprint = hologramTextureFingerprint
        val previous = current.bindTexture(texture)
        if (previous != null && previousFingerprint != null && previousFingerprint != fingerprint) {
            putHologramTexture(previousFingerprint, previous)
        } else {
            previous?.let { runCatching { it.close() } }
        }
        hologramTextureFingerprint = fingerprint
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 全息贴图换绑 ${fingerprint.take(8)}")
    }

    /** 放进缓存；同一颗已经有缓存就丢掉新烘的（等价贴图，避免同一键被覆盖后漏关）。 */
    private fun putHologramTexture(fingerprint: String, texture: TextureResource) {
        if (hologramTextureCache.containsKey(fingerprint)) {
            runCatching { texture.close() }
            return
        }
        hologramTextureCache[fingerprint] = texture
        while (hologramTextureCache.size > HOLOGRAM_TEXTURE_CACHE_LIMIT) {
            val oldest = hologramTextureCache.keys.first()
            runCatching { hologramTextureCache.remove(oldest)?.close() }
        }
    }

    /** 关掉缓存里的全部贴图（换场景 / 释放时调用，避免泄漏）。 */
    private fun clearHologramTextureCache() {
        hologramTextureCache.values.forEach { runCatching { it.close() } }
        hologramTextureCache.clear()
        hologramTexturePending.clear()
        hologramTextureFingerprint = null
        hologramPrefetchStarted = false
    }

    /** 文字牌「天体已拾取」只烘一次（文案固定）。 */
    private fun bakeHologramPlateIfNeeded() {
        if (hologramPlateBaked || hologramPlateBaking) return
        val current = hologram ?: return
        // 先占"正在烘"的坑，成功了才落"已烘好"：一次瞬态失败（比如设备忙）不该让
        // 文字牌永远不出现 —— 那正是"拿走了却没有任何提示"最难查的一类。
        hologramPlateBaking = true
        scope.launch {
            val pixels = withContext(Dispatchers.Default) {
                MusicBoxHologramRig.rasterizePlateText(MusicBoxHologramRig.TAKEN_PLATE_TEXT)
            } ?: run {
                hologramPlateBaking = false
                Log.w(TAG, "MUSICBOX: 文字牌栅格化返回空（下次再试）")
                return@launch
            }
            val (width, height) = MusicBoxHologramRig.PLATE_SIZE
            val texture = withContext(Dispatchers.Main.immediate) {
                MusicBoxAssets.createTexture(pixels, width, height, "musicbox-taken-plate")
            } ?: run {
                hologramPlateBaking = false
                Log.w(TAG, "MUSICBOX: 文字牌贴图创建失败（${width}×${height}，下次再试）")
                return@launch
            }
            current.bindPlateTexture(texture)
            hologramPlateBaked = true
            hologramPlateBaking = false
            Log.i(TAG, "MUSICBOX: 文字牌已绑定「${MusicBoxHologramRig.TAKEN_PLATE_TEXT}」")
        }
    }

    /** 全息每帧：推进打开动画、写缩放、按"是否被拿走"切换球 / 文字牌。 */
    private fun advanceHologram(deltaSeconds: Float) {
        val current = hologram ?: return
        val opening = arbiter.hologramBodyFingerprint != null
        if (deltaSeconds > 0f) {
            hologramOpenFraction = HologramGeometry.advanceFraction(hologramOpenFraction, opening, deltaSeconds)
        }
        current.setOpenFraction(hologramOpenFraction)
        val taken = arbiter.takenBodyFingerprint
        // 被拿走时球已经不在了：只剩文字牌（"天体已拾取"）
        current.showPreview(taken == null && hologramOpenFraction > 0.001f)
        current.showPlate(taken != null)
        if (taken == null) current.hideDetached()
    }

    /**
     * 召唤唱片机（调试 `music summon` / hud-4 的旧口径：玩家正前方 1.6 m、高 1.2 m）。
     *
     * @param eyeM 玩家眼位（米，Stage 坐标）
     * @param forward 玩家朝向（单位向量；只用水平分量）
     * @return 一行给调试通道的读数
     */
    fun summon(eyeM: Vec3, forward: Vec3): String {
        if (!MusicBoxFeature.ENABLED) return "music：功能已禁用"
        val horizontal = Vec3(forward.x, 0f, forward.z)
        val direction = if (horizontal.length() < 1e-4f) Vec3.FORWARD else horizontal.normalized()
        val target = Vec3(
            eyeM.x + direction.x * SUMMON_FORWARD_M,
            SUMMON_HEIGHT_M,
            eyeM.z + direction.z * SUMMON_FORWARD_M,
        )
        return summonAt(target)
    }

    /**
     * 在指定点召唤唱片机（商城「取出」：落点由平板帧算，见 `placement/StoreDeployAnchor`）。
     *
     * 已经在场时不重建，只把整机挪到新点并让跟随器重新锚定 —— 与 [summon] 同一口径。
     *
     * @param pointM 整机中心（米，内容空间 / Stage；两者在舱内是同一空间）
     * @return 一行给调用方的读数
     */
    fun summonAt(pointM: Vec3): String {
        if (!MusicBoxFeature.ENABLED) return "music：功能已禁用"
        val container = content ?: return "music：还没有场景容器（bindContent 未调用）"
        val target = pointM
        centerM = target
        summonOriginM = target
        // 重召唤 = 位置被改写，正在进行的乐器抓握要放开（否则下一帧会用旧偏移把整机拽回去）
        instrumentGrab.cancel()
        if (rig != null) {
            follower.reset(target)
            rig?.setCenter(target)
            rig?.setInstrumentRotation(instrumentGrab.rotation)
            return "music：唱片机已在此处（${format(target)}）"
        }
        val created = createTurntable(target, container) ?: return "music：唱片机创建失败（网格不可用）"
        rig = created
        follower.reset(target)
        Log.i(TAG, "MUSICBOX: 召唤 @ ${format(target)} 乐器=$instrument")
        return "music：已召唤 @ ${format(target)}（乐器=$instrument，槽位=12）"
    }

    /**
     * 在指定点**新建**整机实体（已存在的 rig 不走这里，见 [summonAt]）。
     *
     * @param positionM 整机中心（米，内容空间）
     * @param container 场景容器
     * @return 新整机；网格不可用时 `null`
     */
    private fun createTurntable(positionM: Vec3, container: SpatialViewContent? = content): MusicBoxTurntableRig? {
        val scene = container ?: return null
        val created = MusicBoxTurntableRig.attach(scene, positionM) ?: return null
        val assetPath = if (instrument == INSTRUMENT_PIPA) {
            MusicBoxAssets.PIPA_PATH
        } else {
            MusicBoxAssets.PIANO_PATH
        }
        scope.launch {
            created.attachInstrument(assetPath, instrument)
            created.ensureBell()
            created.syncRecords(orbits.keys)
            orbits.values.forEach { runtime -> refreshTexture(runtime) }
            // 库里有唱片的收藏体：召唤后就该在轨道上（不需要玩家再点一次）
            restoreRecordsOnOrbits()
            applyFrame()
        }
        return created
    }

    /** 收起唱片机（停音频、释放全部实体与资源；收藏与唱片文件保留）。 */
    fun dismiss(): String {
        val wasSummoned = rig != null
        stopAll()
        // 抓着乐器时收起：状态机留着"正握着"会让下一次召唤的第一帧把整机挪到旧掌心
        instrumentGrab.cancel()
        rig?.dispose()
        rig = null
        if (!wasSummoned) return "music：唱片机没有召唤"
        Log.i(TAG, "MUSICBOX: 已收起")
        return "music：已收起"
    }

    /**
     * 切换中心乐器（设置项；立即重建）。
     *
     * @return 一行读数
     */
    fun setInstrument(next: String): String {
        val normalized = MusicBoxInstrument.normalize(next)
        if (!settings.setInstrument(normalized)) return "music：乐器已经是 $instrument"
        val current = rig ?: return "music：乐器=$instrument（下次召唤生效）"
        val assetPath = if (normalized == INSTRUMENT_PIPA) MusicBoxAssets.PIPA_PATH else MusicBoxAssets.PIANO_PATH
        scope.launch { current.attachInstrument(assetPath, normalized) }
        return "music：乐器已切到 $instrument"
    }

    /**
     * 造一批**演示天体**并放上轨道。
     *
     * 为什么需要它：模拟器里没有"飞到某颗天体旁边点收藏"这条路径（那要 UI + 拾取），
     * 先用固定配方验证「贴图烘焙 → 轨道公转 → 音轨播放」这条链路。
     * 生产路径的入口是 [collect]，两者最终都落到 [placeOnOrbit]。
     *
     * @return 一行读数
     */
    fun addDemoBodies(): String {
        if (rig == null) return "music：先 summon"
        // 半径取真实天体的量级，让 4 颗演示天体落在**不同尺寸档位**上
        // （地球 3.5 cm / 火星 3.5 cm / 月球 3.0 cm / 木星 4.5 cm），
        // 这样"档位 → 直径"在模拟器里就能看出来，不必只信单测。
        val presets = listOf(
            DemoBody(PlanetPreset.EARTHLIKE, "故乡", 20261208L, 6_371.0),
            DemoBody(PlanetPreset.MARTIAN, "赤砂", 7L, 3_389.5),
            DemoBody(PlanetPreset.MOON, "灰原", 99L, 1_737.4),
            DemoBody(PlanetPreset.GAS_GIANT, "巨渊", 4242L, 69_911.0),
        )
        var started = 0
        presets.forEach { demo ->
            val preset = demo.preset
            val name = demo.name
            val seed = demo.seed
            val radiusKm = demo.radiusKm
            val fingerprint = BodyIdentityCodec.fingerprintOf("demo", "$preset", radiusKm, seed)
            val existing = library.body(fingerprint)
            if (existing != null) {
                if (existing.hasRecord) putRecordOnTurntable(fingerprint)
                return@forEach
            }
            val appearance = PlanetAppearance.of(preset, seed)
            val descriptor = BodyDescriptor(
                identity = BodyIdentity(
                    fingerprint = fingerprint,
                    originSystemId = "demo",
                    originBodyLabel = preset.commandName,
                    displayName = name,
                    bodyClass = if (preset == PlanetPreset.GAS_GIANT) "gas-giant" else "terrestrial",
                    landingClass = if (preset == PlanetPreset.GAS_GIANT) "gas" else "rocky",
                    radiusKm = radiusKm,
                    collectedAtMs = System.currentTimeMillis(),
                ),
                appearance = appearance,
                rings = null,
                model = BodyModelSpec(),
                bake = BodyBakeSpec(),
            )
            // 演示天体走**完整生产链路**：收藏 → 加一首演示音轨 → 生成真唱片 → 上轨。
            // 这样模拟器里验的就是产品路径，而不是一条只需要实体的捷径。
            collect(descriptor, name)
            val audioPath = DemoTrack.ensure(appContext)
            val candidate = audioPath?.let { recordStore.candidateOfPath(it) }
            if (candidate != null) {
                drafts[fingerprint] = mutableListOf(candidate)
                bodyCache.saveDraft(fingerprint, listOf(candidate))
            }
            buildRecord(fingerprint)
            started++
        }
        applyFrame()
        return "music：已开始生成 $started 张演示唱片（生成完成后自动上轨；`music info` 可查）"
    }

    /**
     * 一颗演示天体的配方。
     *
     * @param preset 外观预置
     * @param name 展示名
     * @param seed 外观种子
     * @param radiusKm 真实半径（千米）：尺寸档位就是按它算的
     */
    private data class DemoBody(
        val preset: PlanetPreset,
        val name: String,
        val seed: Long,
        val radiusKm: Double,
    )

    /**
     * 把一颗天体放上轨道。
     *
     * ## 落哪一轨由**距离**决定（2026-12-08 需求）
     *
     * 玩家松手时，取"松手点到核心的距离"最近的**空闲**轨道球面，天体先在该处出现，
     * 然后用 [OrbitKinematics.placementTransitRadiusM] 缓入到那条轨道上（看得见"飞过去"）。
     * 不接收外部指定槽位：那样会出现"松手在 0.9 m 却插到内圈"的错觉。
     *
     * @param release 松手点相对**中心模型**的偏移（米）
     * @return 实际落位槽位；`null` = 没有空位 / 无法定义平面
     */
    fun placeOnOrbit(
        recordId: String,
        displayName: String,
        descriptor: BodyDescriptor,
        release: Vec3,
    ): Int? {
        if (!MusicBoxFeature.ENABLED) return null
        if (orbits.containsKey(recordId)) return null
        val occupied = orbits.values.mapNotNull { OrbitSlots.nearestSlot(it.plane.radiusM) }.toSet()
        val distance = release.length()
        val chosen = OrbitSlots.pickSlot(distance, occupied) ?: return null
        val plane = OrbitQuantizer.solve(
            relativeToCenterM = release,
            velocityMps = Vec3(0f, 0f, 0f),
            slot = chosen,
            stableSeed = recordId.hashCode().toLong() * 31 + descriptor.identity.fingerprint.hashCode(),
        ) ?: return null
        val runtime = OrbitRuntime(
            recordId = recordId,
            displayName = displayName,
            descriptor = descriptor,
            plane = plane,
            releaseRadiusM = distance,
            thumbnailDiameterM = descriptor.size.diameterM,
            audioPath = null,
            trackTitle = "演示音轨",
        )
        // 相位零点 = 松手点在平面内的角度：放上去就停在那里，然后开始公转
        runtime.phaseRad = 0f
        orbits[recordId] = runtime
        // 列表行的眼睛四态里有 `IN_PLAYER`（§7.2）：上轨/下轨必须让平板重读行，
        // 否则"已经在唱片机上"这颗的眼睛图标会一直画成可用。
        uiVersion += 1
        rig?.syncRecords(orbits.keys)
        refreshTexture(runtime)
        // 立刻按档位写一次尺寸，避免"下一帧才变大"的一帧闪小
        applyFrame()
        Log.i(
            TAG,
            "MUSICBOX: 上轨 ${runtime.displayName} slot=$chosen r=${"%.3f".format(plane.radiusM)} " +
                "d=${"%.3f".format(runtime.thumbnailDiameterM)}m tier=${descriptor.size.tier} " +
                "n=(${"%.2f".format(plane.normal.x)},${"%.2f".format(plane.normal.y)},${"%.2f".format(plane.normal.z)})",
        )
        return chosen
    }

    /**
     * 整机显隐（截图 A/B 取证用；不改播放状态）。
     *
     * @param visible `false` = 整机不画（实体与音频都还在）
     */
    fun setVisible(visible: Boolean): String {
        val current = rig ?: return "music：唱片机没有召唤"
        current.setVisible(visible)
        return if (visible) "music：唱片机已显示" else "music：唱片机已隐藏（仅调试）"
    }

    /**
     * 调轨道线的外观（调试后门；产品默认值见 `MusicBoxAssets.createOrbitLineMaterial`）。
     *
     * 存在的理由：产品值 0.32 的 1.2 mm 细线在模拟器截图里几乎拍不到，
     * 验"环的朝向是否与轨迹重合"必须临时加亮一档。
     *
     * @param mode `0..1` 不透明度 / `debug` 洋红全亮 / `normal` 恢复产品值
     */
    fun setOrbitLine(mode: String): String {
        val current = rig ?: return "music：唱片机没有召唤"
        return when (val normalized = mode.trim().lowercase()) {
            "debug" -> {
                current.setOrbitLineDebug(true)
                "music：轨道线=洋红全亮（调试）"
            }
            "normal" -> {
                current.setOrbitLineDebug(false)
                "music：轨道线=灰白 0.42（产品）"
            }
            else -> {
                val opacity = normalized.toFloatOrNull()
                    ?: return "music：rings 需要 0..1 / debug / normal"
                current.setOrbitLineOpacity(opacity)
                "music：轨道线不透明度=${"%.2f".format(opacity.coerceIn(0f, 1f))}"
            }
        }
    }

    /**
     * 轨道环读数（调试后门 `music orbits`）：引擎里的环是否真的落在各自平面上。
     */
    fun orbitReadout(): String {
        val current = rig ?: return "music：唱片机没有召唤"
        return "music：轨道环（平台回读）" + current.describeOrbits() + focusGrabReadout(current)
    }

    /**
     * `music orbits` 末尾补一段「焦点天体 + 铃铛」的世界坐标。
     *
     * 用途：模拟器要验「捏起铃铛 → 拖到纬度带 → 松手开始播放」，而调试手必须给到
     * 铃铛命中球心的**绝对坐标**。没有这段读数就只能拿轨道半径 / 相位手算，
     * 算错一次就变成"明明发了 pinch 却什么都没抓"（本轮实际踩过）。
     */
    private fun focusGrabReadout(current: MusicBoxTurntableRig): String {
        val recordId = arbiter.focusedRecordId ?: return "\n  · 焦点=无（先 music select）"
        val center = current.centerStage()
        val body = current.recordLocalCenter(recordId)
        val bell = current.bellLocalPoint()
        return buildString {
            append("\n  · 焦点=").append(recordId.take(8))
            if (body != null) {
                val world = center + body
                append(
                    String.format(
                        java.util.Locale.US,
                        " 球心=(%.3f, %.3f, %.3f)",
                        world.x,
                        world.y,
                        world.z,
                    ),
                )
            }
            if (bell != null) {
                val world = center + bell
                append(
                    String.format(
                        java.util.Locale.US,
                        " 铃底=(%.3f, %.3f, %.3f) 捏取点=(%.3f, %.3f, %.3f)",
                        world.x,
                        world.y,
                        world.z,
                        world.x,
                        world.y + PlaybackBell.PICK_CENTER_HEIGHT_M,
                        world.z,
                    ),
                )
            } else {
                append(" 铃底=未加载")
            }
            val pole = current.recordPoleDirection(recordId)
            if (pole != null) {
                append(
                    String.format(
                        java.util.Locale.US,
                        " 北极=(%.2f, %.2f, %.2f)",
                        pole.x,
                        pole.y,
                        pole.z,
                    ),
                )
            }
        }
    }

    /**
     * 星球直径读数（调试后门 `music sizes`）：引擎里的实际缩放 vs 记账值。
     *
     * 用来证明「档位 → 直径」真的写进了 ECS，而不是只存在 `music info` 的期望值里。
     */
    fun sizeReadout(): String {
        val current = rig ?: return "music：唱片机没有召唤"
        return "music：唱片直径（平台回读）" + current.describeSizes()
    }

    // ---- 收藏库 / 唱片 / 平板 app -------------------------------------------------

    /**
     * 按名字 / 指纹前缀找一颗收藏体的指纹（调试通道用，避免宿主认识 `CollectedBody`）。
     *
     * @return 指纹；找不到返回 `null`
     */
    fun fingerprintByName(name: String?): String? {
        ensureLibraryLoaded()
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        return library.bodyNamed(key)?.fingerprint
            ?: library.bodies().firstOrNull { it.fingerprint.startsWith(key, ignoreCase = true) }?.fingerprint
    }

    /** 按名字找一张在册唱片的 id。 */
    fun recordIdByName(name: String?): String? {
        ensureLibraryLoaded()
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        return library.bodyNamed(key)?.recordId
            ?: library.bodies().firstOrNull { it.hasRecord && it.recordId!!.startsWith(key, ignoreCase = true) }?.recordId
    }

    /** 读一张收藏体的唱片清单（没有唱片 / 文件坏返回 `null`）。 */
    fun manifestOf(fingerprint: String): RecordManifest? {
        ensureLibraryLoaded()
        val recordId = library.body(fingerprint)?.recordId ?: return null
        return recordStore.manifestOf(recordId)
    }

    /** 唱片文件大小（字节）；没有唱片返回 0。 */
    fun recordBytesOf(fingerprint: String): Long {
        ensureLibraryLoaded()
        val recordId = library.body(fingerprint)?.recordId ?: return 0L
        return recordStore.recordFile(recordId).length()
    }

    /** 按收藏体选中它的唱片（平板眼睛图标 / 列表点击）。 */
    fun selectBody(fingerprint: String): String {
        ensureLibraryLoaded()
        val body = library.body(fingerprint) ?: return "music：没有这颗天体"
        val recordId = body.recordId ?: return "music：${body.displayName} 还没有唱片"
        if (isSummoned) putRecordOnTurntable(fingerprint)
        return select(recordId)
    }

    /** 按前缀（或"唯一一张"）选中唱片。 */
    fun selectByPrefix(prefix: String?): String {
        val recordId = resolveRecordId(prefix) ?: return "music：找不到唱片（${prefix ?: "空"}）"
        return select(recordId)
    }

    /** 按前缀取消选中。 */
    fun deselectByPrefix(prefix: String?): String {
        val recordId = resolveRecordId(prefix) ?: return "music：找不到唱片（${prefix ?: "空"}）"
        return deselect(recordId)
    }

    /** 铃铛放进纬度带（对当前选中唱片）。 */
    fun placeBellOnFocused(bandIndex: Int, seekFraction: Float): String {
        val recordId = arbiter.focusedRecordId ?: return "music：先 select 一张唱片"
        return placeBell(recordId, bandIndex, seekFraction)
    }

    /** 采起当前选中唱片的铃铛。 */
    fun grabBellFocused(): String {
        val recordId = arbiter.focusedRecordId ?: return "music：先 select 一张唱片"
        return grabBell(recordId)
    }

    /** 放下当前选中唱片的铃铛（未放上带）。 */
    fun releaseBellFocused(): String {
        val recordId = arbiter.focusedRecordId ?: return "music：先 select 一张唱片"
        return releaseBell(recordId)
    }

    /** 解析唱片 id（完整 / 前缀 / 只有一张时的省略）。 */
    private fun resolveRecordId(prefix: String?): String? {
        ensureLibraryLoaded()
        val key = prefix?.trim().orEmpty()
        val withRecords = orbits.keys.toList().ifEmpty {
            library.bodies().mapNotNull { it.recordId }
        }
        if (key.isEmpty()) return withRecords.singleOrNull()
        return withRecords.firstOrNull { it.startsWith(key, ignoreCase = true) }
    }

    /** 列表页读数的纯文本版（调试 `music bodies`）。 */
    fun bodiesReadout(): String {
        ensureLibraryLoaded()
        val bodies = library.bodies()
        if (bodies.isEmpty()) return "music：收藏库是空的（先 music demo 或收藏天体）"
        return buildString {
            append("music：收藏库 ").append(bodies.size).append(" 颗")
            bodies.forEach { body ->
                append('\n').append("  · ").append(body.displayName)
                append(" [").append(body.fingerprint.take(8)).append(']')
                append(" tier=").append(body.size.tier)
                append(" ").append(if (body.hasRecord) "唱片=" + body.recordId!!.take(8) else "无唱片")
                append(" 草稿=").append(draftsOf(body.fingerprint).size).append(" 首")
            }
        }
    }

    /**
     * 首次进入时从磁盘装载收藏库（懒装：构造期不做 IO）。
     *
     * 列表顺序按采集时间倒序，与 [CelestialLibrary.bodies] 一致。
     */
    private fun ensureLibraryLoaded() {
        if (libraryLoaded) return
        libraryLoaded = true
        val bodies = bodyCache.loadLibrary()
        if (bodies.isNotEmpty()) library.restore(bodies)
    }

    /** 收藏库内容（平板列表用；**只读快照**）。 */
    fun bodies(): List<CollectedBody> {
        ensureLibraryLoaded()
        return library.bodies()
    }

    /** 读一颗收藏体的完整配方（内存缓存 → 磁盘）。 */
    fun descriptorOf(fingerprint: String): BodyDescriptor? {
        descriptors[fingerprint]?.let { return it }
        val loaded = bodyCache.loadDescriptor(fingerprint) ?: return null
        descriptors[fingerprint] = loaded
        return loaded
    }

    /**
     * 收藏一颗天体（产品入口：玩家在它附近按"收藏"）。
     *
     * 落盘顺序是"配方先写、库后写"：库里有条目就一定能读到配方；
     * 反过来（库先写、配方失败）会留下一条点开就报错的空记录。
     *
     * @return 一行读数
     */
    fun collect(descriptor: BodyDescriptor, displayName: String): String {
        if (!MusicBoxFeature.ENABLED) return "music：功能已禁用"
        ensureLibraryLoaded()
        val identity = descriptor.identity
        val name = displayName.trim().ifEmpty { identity.displayName }
        val body = CollectedBody(
            fingerprint = identity.fingerprint,
            displayName = name,
            defaultName = identity.displayName,
            originSystemId = identity.originSystemId,
            originBodyLabel = identity.originBodyLabel,
            bodyClass = identity.bodyClass,
            radiusKm = identity.radiusKm,
            seed = descriptor.appearance.seed,
            collectedAtMs = System.currentTimeMillis(),
            size = descriptor.size,
        )
        val outcome = library.collect(body)
        if (outcome == CelestialLibrary.CollectOutcome.ADDED) {
            bodyCache.saveDescriptor(descriptor)
            descriptors[identity.fingerprint] = descriptor
            Log.i(TAG, "MUSICBOX: 收藏 ${name} tier=${descriptor.size.tier} d=${descriptor.size.diameterM}")
            return "music：已收藏 $name（tier=${descriptor.size.tier}，直径=${"%.1f".format(descriptor.size.diameterM * 100f)}cm）"
        }
        return "music：$name 已在收藏库"
    }

    // ---- O1 收藏入口：附近天体（设计 §3.1 / 任务 O1）----

    /**
     * 宿主每帧喂来的「本帧离地最低的行星 / 卫星」；`null` = 还没飞进任何行星系。
     *
     * 只保存**身份**（系统 + 引用 + 名字），读数（半径 / 高度）每次原地覆盖 ——
     * 见 [NearbyCollectTarget] 的类注释。
     */
    private var nearbyBody: NearbyCollectTarget? = null

    /**
     * 宿主每帧喂一次「当前最近的天体」（唯一写入口）。
     *
     * ## 为什么不在这里判"够不够近"
     *
     * 判据只有 [com.spacetraveler.musicbox.CollectRules] 一份，宿主只负责按离地高度挑最低的那颗；
     * 本方法只把读数记下来，由 [NearbyCollectTarget.collectable] 现算。
     * 这样"挑候选"与"判可收藏"不会各写一遍阈值。
     *
     * ## 为什么只有翻边时才 +1 版本
     *
     * 平板靠 [uiVersion] 轮询重组（250 ms 一次），一变就重读收藏库（磁盘）。
     * 飞向天体时高度每帧都在变，若每帧 +1 版本，平板就会每 250 ms 读一次盘；
     * 而界面那一行只在「天体换了」或「能不能收藏翻边了」时才需要重画。
     *
     * @param system 当前所在行星系
     * @param ref 天体身份（行星下标 / 卫星名 / 中心）
     * @param label 天体显示名（与航点 / `systemBodyList()` 同一份）
     * @param radiusAu 最低带半径（AU）
     * @param altitudeAu 离地高度（AU，可为负 = 穿进地形）
     */
    fun updateNearbyBody(
        system: PlanetarySystem,
        ref: NearbyBodyRef,
        label: String,
        radiusAu: Double,
        altitudeAu: Double,
    ) {
        if (!MusicBoxFeature.ENABLED) return
        val current = nearbyBody
        val sameBody =
            current != null && current.system.id == system.id && current.ref == ref && current.label == label
        if (sameBody) {
            val wasCollectable = current.collectable
            current.radiusAu = radiusAu
            current.altitudeAu = altitudeAu
            if (wasCollectable != current.collectable) uiVersion += 1
            return
        }
        nearbyBody =
            NearbyCollectTarget(system = system, ref = ref, label = label).also {
                it.radiusAu = radiusAu
                it.altitudeAu = altitudeAu
            }
        uiVersion += 1
    }

    /**
     * 飞出当前行星系（进入虚空）时清掉「附近天体」。
     *
     * 不清的话平板会一直显示上一个系的火星 —— 那是错误的世界状态（原则 2），
     * 而且玩家点「收藏」会收藏到一颗他根本不在旁边的天体。
     */
    fun clearNearbyBody() {
        if (nearbyBody == null) return
        nearbyBody = null
        uiVersion += 1
    }

    /** 当前「附近天体」；`null` = 没有（虚空 / 还没飞进任何行星系）。 */
    fun nearbyBody(): NearbyCollectTarget? = nearbyBody

    /**
     * 「附近天体」一行读数（调试通道用；平板那一行由 `MusicBoxPanelAdapter` 另拼）。
     *
     * 同时打出离地上限：只有把"现在多高 / 上限多高"一起读，才能判断
     * 「横幅没出现」是离得太远，还是宿主根本没喂（O1 的两类失败形态不同）。
     */
    fun nearbyReadout(): String {
        val target = nearbyBody ?: return "music：附近没有天体（虚空或还没飞进行星系）"
        val altitudeKm = target.altitudeAu * AstronomicalUnit.KM_PER_AU
        val limitKm = CollectRules.maxAltitudeAu(target.radiusAu) * AstronomicalUnit.KM_PER_AU
        return "music：附近天体=${target.label} 离地=${NearbyBodyText.altitude(altitudeKm)} " +
            "上限=${NearbyBodyText.altitude(limitKm)} 可收藏=${if (target.collectable) "是" else "否"}"
    }

    /**
     * 收藏「附近天体」（设计 §7.1 左列顶部那一行的按钮）。
     *
     * 与 [collect] 的区别只有一处：档案由 [NearbyCollectSource] 从**当前行星系现算**，
     * 而不是由玩家 / 调试注入。落盘、去重、`MUSICBOX:` 日志全部复用 [collect]。
     *
     * @return 一行读数
     */
    fun collectNearby(): String {
        if (!MusicBoxFeature.ENABLED) return "music：功能已禁用"
        val target = nearbyBody ?: return "music：附近没有可收藏的天体"
        if (!target.collectable) return "music：离 ${target.label} 太远，先飞近一点"
        val descriptor =
            NearbyCollectSource.descriptorOf(target)
                ?: return "music：${target.label} 没有可烘焙的反照率地表，不能收藏"
        return collect(descriptor, target.label)
    }

    /**
     * 改名（铅笔）。空名视为恢复原名。
     *
     * @return 一行读数
     */
    fun rename(fingerprint: String, name: String): String {
        ensureLibraryLoaded()
        val before = library.body(fingerprint) ?: return "music：没有这颗天体"
        val changed = library.rename(fingerprint, name)
        return if (changed) {
            val after = library.body(fingerprint)?.displayName ?: name
            "music：改名 ${before.displayName} → $after"
        } else {
            "music：名字没有变化（${before.displayName}）"
        }
    }

    /** 待打包曲目（平板右侧列表用）。 */
    fun draftsOf(fingerprint: String): List<TrackCandidate> {
        drafts[fingerprint]?.let { return it.toList() }
        val loaded = bodyCache.loadDraft(fingerprint).toMutableList()
        drafts[fingerprint] = loaded
        return loaded.toList()
    }

    /**
     * 加入一首音频（系统文件选择器返回的 URI）。
     *
     * @return 一行读数（成功 / 类型化拒绝原因）
     */
    fun addTrackFromUri(fingerprint: String, uriText: String): String {
        val candidate = recordStore.candidateOf(android.net.Uri.parse(uriText))
            ?: return "music：读不到这首音频（不是音频 / 权限丢失）"
        return addCandidate(fingerprint, candidate)
    }

    // ---- 本机音乐（应用内选歌，见 BUG-0319） ----

    /**
     * 最近一次扫到的本机音乐；`null` = 还没扫过 / 没权限。
     *
     * 为什么缓存在这里：平板是贴图刷新，页面每 250 ms 取一次快照；每次重组都去查
     * `MediaStore` 会把主线程拖住。缓存归 [MusicBoxSystem]（唯一的领域句柄），
     * 面板适配层只做转发，调试通道也能直接读同一份。
     */
    private var cachedLocalAudio: List<LocalAudioEntry>? = null

    /** 当前是本机音乐缓存（没扫过时为空）。 */
    fun localAudio(): List<LocalAudioEntry> = cachedLocalAudio.orEmpty()

    /** 是否持有读本机音乐的权限。 */
    fun audioPermissionGranted(): Boolean = MusicAudioAccess.isGranted(appContext)

    /**
     * 重新扫本机音乐。
     *
     * 没有权限时**不查**（查询会安静返回 0 行，界面上会误报"本机没有音乐"）。
     * 授权成功后由界面侧调一次（`LaunchActivity` 把权限结果转给 [MusicAudioAccess]，
     * 而发起请求需要 Activity，所以请求入口在 `MusicBoxPanelAdapter`）。
     *
     * @return 一行读数（首数 / 没权限）
     */
    fun refreshLocalAudio(): String {
        if (!audioPermissionGranted()) {
            cachedLocalAudio = emptyList()
            uiVersion += 1
            return "music：没有读取本机音乐的权限（先点「允许读取本机音乐」）"
        }
        val entries = LocalAudioLibrary.list(appContext)
        cachedLocalAudio = entries
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 本机音乐扫描 ${entries.size} 首")
        return if (entries.isEmpty()) {
            "music：本机没有找到音乐（把音频放进 Music 目录或下载后再试）"
        } else {
            "music：本机音乐 ${entries.size} 首"
        }
    }

    /** 调试通道用：本机音乐的前几首拼成一行（扫不到就说清是没权限还是真没有）。 */
    fun localAudioReadout(): String {
        if (!audioPermissionGranted()) return "music：本机音乐 0 首（没有读音乐权限）"
        if (cachedLocalAudio == null) refreshLocalAudio()
        val entries = localAudio()
        if (entries.isEmpty()) return "music：本机音乐 0 首（已授权但库里没有音频）"
        val head =
            entries.take(5).joinToString(" | ") { entry ->
                val seconds = entry.durationMs / 1000L
                val clock = if (entry.durationMs > 0L) "%d:%02d".format(seconds / 60L, seconds % 60L) else "--:--"
                "${entry.label}($clock)"
            }
        return "music：本机音乐 ${entries.size} 首 -> $head"
    }

    /**
     * 加入一首音频（设备路径；调试通道用 —— 模拟器没有文件选择器）。
     */
    fun addTrackFromPath(fingerprint: String, path: String): String {
        val candidate = recordStore.candidateOfPath(path)
            ?: return "music：读不到 $path（不存在 / 不是音频）"
        return addCandidate(fingerprint, candidate)
    }

    private fun addCandidate(fingerprint: String, candidate: TrackCandidate): String {
        ensureLibraryLoaded()
        if (library.body(fingerprint) == null) return "music：没有这颗天体"
        val current = draftsOf(fingerprint).toMutableList()
        val rejection = TrackImportRules.rejectAdding(current, candidate)
        if (rejection != null) {
            return "music：不能加入（${reasonText(rejection)}）"
        }
        current += candidate
        drafts[fingerprint] = current
        // 草稿落盘失败（磁盘满 / 目录被删）只该丢掉这一次的持久化，不该把整个 App 打崩：
        // 点击发生在平板 Compose 里，异常逃出去就是进程级闪退（BUG-0319 的复盘教训）。
        runCatching { bodyCache.saveDraft(fingerprint, current) }
            .onFailure { Log.w(TAG, "MUSICBOX: 草稿落盘失败 $fingerprint", it) }
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 加入曲目 ${candidate.label} ${candidate.sizeBytes} 字节")
        return "music：已加入「${candidate.label}」（${current.size}/${RecordLimits.MAX_TRACKS}，共 " +
            "${formatBytes(TrackImportRules.totalBytes(current))}）"
    }

    /** 移除第 [index] 首（0 起）。 */
    fun removeTrack(fingerprint: String, index: Int): String {
        val current = draftsOf(fingerprint).toMutableList()
        if (index !in current.indices) return "music：曲目序号越界（共 ${current.size} 首）"
        val removed = current.removeAt(index)
        drafts[fingerprint] = current
        runCatching { bodyCache.saveDraft(fingerprint, current) }
            .onFailure { Log.w(TAG, "MUSICBOX: 草稿落盘失败 $fingerprint", it) }
        uiVersion += 1
        return "music：已移除「${removed.label}」（剩 ${current.size} 首）"
    }

    /**
     * 生成唱片（后台；返回一行"已开始"）。
     *
     * 完成后会：挂进收藏库（写入 `recordId`）、清掉曲目草稿、若唱片机已召唤则放上轨道。
     * 结果同时写进 [lastBuildMessage]，平板 app 轮询它显示提示。
     */
    fun buildRecord(fingerprint: String): String {
        if (!MusicBoxFeature.ENABLED) return "music：功能已禁用"
        ensureLibraryLoaded()
        val body = library.body(fingerprint) ?: return "music：没有这颗天体"
        if (body.hasRecord) return "music：已有唱片（先删除才能重新生成）"
        // 一张 40 MB 音轨的唱片在模拟器上要写 ~1 分钟（实测 2026-12-08：67 s）。
        // 这段时间里 `hasRecord` 还是 false，再点一次就会并发再写一张 —— 两条协程写同一个
        // 天体、后一张把先一张覆盖掉。这里按天体去重，第二次点击只回一句读数。
        if (fingerprint in buildsInFlight) {
            lastBuildMessage = "生成中…（同一颗天体一次只生成一张，稍等）"
            uiVersion += 1
            return "music：已经在生成中（同一颗天体一次只生成一张）"
        }
        val descriptor = descriptorOf(fingerprint) ?: return "music：缺少天体配方（重新收藏）"
        val tracks = draftsOf(fingerprint)
        val rejection = TrackImportRules.rejectBuilding(tracks)
        if (rejection != null) {
            lastBuildMessage = "生成失败：${reasonText(rejection)}"
            return "music：不能生成（${reasonText(rejection)}）"
        }
        val recordId = MusicBoxRecordStore.newRecordId()
        val startedAtMs = System.currentTimeMillis()
        buildsInFlight += fingerprint
        buildingFingerprint = fingerprint
        lastBuildMessage = "生成中…（${tracks.size} 首，准备中）"
        uiVersion += 1
        // 生成前先留一行现场：失败时能对上"用户点的是哪颗、几首、多大"，
        // 不用再靠猜（本轮排查 BUG-0319 时就是因为没有开始日志，无法判断用户到底点到了没有）。
        Log.i(
            TAG,
            "MUSICBOX: 开始生成唱片 $recordId ${body.displayName} 曲目=${tracks.size} 共=" +
                formatBytes(TrackImportRules.totalBytes(tracks)),
        )
        scope.launch {
            try {
                // 任何未预期的异常都必须在**这一层**收住：这份协程挂在 `Dispatchers.Main`，
                // 逃出去就是进程级闪退（用户看到"整个 App 消失"），而不是一句失败回执。
                val result =
                    runCatching {
                        withContext(Dispatchers.IO) {
                            recordStore.build(
                                recordId = recordId,
                                displayName = body.displayName,
                                descriptor = descriptor,
                                body = body,
                                tracks = tracks,
                                mode = RecordPlaybackMode.DEFAULT,
                                playerId = playerId,
                                playerName = PLAYER_DISPLAY_NAME,
                                onStage = { stage -> showBuildStage(fingerprint, stage) },
                            )
                        }
                    }.getOrElse { error ->
                        Log.e(TAG, "MUSICBOX: 生成唱片抛出异常 $recordId", error)
                        MusicBoxRecordStore.BuildResult.Failed(
                            reason = MusicBoxRecordStore.Reason.UNEXPECTED,
                            detail = error.javaClass.simpleName,
                        )
                    }
                when (result) {
                    is MusicBoxRecordStore.BuildResult.Ok -> {
                        // 落库 / 清草稿 / 上轨也可能失败（IO、存档损坏）。失败只降级成一句回执，
                        // 不让一次磁盘故障把整个空间场景带走。
                        val attachError =
                            runCatching {
                                library.attachRecord(fingerprint, recordId)
                                bodyCache.saveDescriptor(descriptor)
                                bodyCache.clearDraft(fingerprint)
                            }.exceptionOrNull()
                        if (attachError != null) {
                            Log.e(TAG, "MUSICBOX: 唱片已写出但挂库失败 $recordId", attachError)
                            lastBuildMessage =
                                "唱片已生成但挂库失败：${result.file.name}（${attachError.javaClass.simpleName}）"
                            uiVersion += 1
                            return@launch
                        }
                        drafts.remove(fingerprint)
                        val elapsedMs = System.currentTimeMillis() - startedAtMs
                        lastBuildMessage = "唱片已生成：${result.file.name}（${formatBytes(result.file.length())}）"
                        Log.i(TAG, "MUSICBOX: 唱片挂库 $fingerprint -> $recordId")
                        Log.i(TAG, "MUSICBOX: 生成耗时 ${elapsedMs} ms（${formatBytes(result.file.length())}）")
                        if (isSummoned) {
                            runCatching { putRecordOnTurntable(fingerprint) }
                                .onFailure { Log.e(TAG, "MUSICBOX: 唱片上轨失败 $recordId", it) }
                        }
                        uiVersion += 1
                    }
                    is MusicBoxRecordStore.BuildResult.Failed -> {
                        lastBuildMessage = "生成失败：${result.reason} ${result.detail}"
                        Log.w(TAG, "MUSICBOX: 唱片生成失败 -> ${result.reason} ${result.detail}")
                        uiVersion += 1
                    }
                }
            } finally {
                // 无论成功 / 失败 / 提前 return 都要放掉生成闸：漏放一次，
                // 这颗天体就永远显示"生成中"、再也点不动（且只能重启 App 恢复）。
                buildingFingerprint = null
                buildsInFlight -= fingerprint
            }
        }
        return "music：开始生成唱片（$recordId，${tracks.size} 首）"
    }

    /**
     * 把一次生成的阶段回报投到主线程写提示行。
     *
     * 生成跑在 IO 线程，而 [lastBuildMessage] / [uiVersion] 只允许主线程写
     * （Compose 靠 `uiVersion` 重组）。[fingerprint] 已经不在生成中（完成 / 失败 /
     * 被别的天体顶替）就丢弃这条，避免中间态覆盖掉最终结果。
     */
    private fun showBuildStage(fingerprint: String, stage: RecordBuildStage) {
        scope.launch {
            if (buildingFingerprint != fingerprint) return@launch
            lastBuildMessage = stageMessage(stage)
            uiVersion += 1
        }
    }

    /** 阶段 → 用户能看懂的提示行（只给 [showBuildStage] 用）。 */
    private fun stageMessage(stage: RecordBuildStage): String = when (stage) {
        RecordBuildStage.PREPARING -> "生成中…（准备曲目清单）"
        RecordBuildStage.BAKING_ALBEDO -> "生成中…（烘焙星球表面，最慢的一步）"
        RecordBuildStage.BAKING_COVER -> "生成中…（烘焙封面）"
        RecordBuildStage.READING_SOURCE -> "生成中…（读取音轨长度）"
        RecordBuildStage.WRITING -> "生成中…（写入唱片文件）"
        RecordBuildStage.VERIFYING -> "生成中…（校验唱片完整性）"
    }

    /**
     * 删除唱片实体（需求：删除后才能重新生成）。
     *
     * @return 一行读数
     */
    fun deleteRecord(fingerprint: String): String {
        ensureLibraryLoaded()
        val body = library.body(fingerprint) ?: return "music：没有这颗天体"
        val recordId = body.recordId ?: return "music：这颗天体没有唱片"
        val wasPlaying = arbiter.playingRecordId == recordId
        sessions.remove(recordId)?.let { session ->
            applyEffects(recordId, session, session.cancelImmediately(), System.currentTimeMillis())
        }
        orbits.remove(recordId)?.let { runtime ->
            runCatching { rig?.stopAudio(recordId) }
            Log.i(TAG, "MUSICBOX: 下轨 ${runtime.displayName}")
        }
        arbiter.releasePlayback(recordId)
        rig?.syncRecords(orbits.keys)
        val detachError =
            runCatching {
                library.detachRecord(fingerprint)
                recordStore.delete(recordId)
            }.exceptionOrNull()
        if (detachError != null) {
            Log.e(TAG, "MUSICBOX: 删除唱片失败 $recordId", detachError)
            lastBuildMessage = "删除失败：${detachError.javaClass.simpleName}"
            uiVersion += 1
            return "music：删除失败（${detachError.javaClass.simpleName}）"
        }
        lastBuildMessage = "唱片已删除"
        uiVersion += 1
        return "music：已删除 ${body.displayName} 的唱片${if (wasPlaying) "（并停止播放）" else ""}"
    }

    /** 切换播放模式（平板按钮：单曲 → 随机 → 折返）。 */
    fun cyclePlaybackMode(fingerprint: String): String {
        ensureLibraryLoaded()
        val body = library.body(fingerprint) ?: return "music：没有这颗天体"
        val recordId = body.recordId ?: return "music：这颗天体没有唱片"
        val currentRuntime = orbits[recordId]
        val currentMode = currentRuntime?.mode
            ?: recordStore.manifestOf(recordId)?.mode
            ?: RecordPlaybackMode.DEFAULT
        val next = currentMode.next()
        currentRuntime?.mode = next
        sessions[recordId]?.sequencer?.mode = next
        // 清单是模式的权威存储（内容哈希不覆盖清单，所以可以原地改）
        recordStore.updateManifest(recordId) { it.copy(mode = next) }
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 播放模式 $recordId ${currentMode.name} -> ${next.name}")
        return "music：播放模式=${modeText(next)}"
    }

    /** 读一张唱片在文件里的模式（平板列表用）。 */
    fun playbackModeOf(fingerprint: String): RecordPlaybackMode {
        ensureLibraryLoaded()
        val recordId = library.body(fingerprint)?.recordId ?: return RecordPlaybackMode.DEFAULT
        return orbits[recordId]?.mode ?: recordStore.manifestOf(recordId)?.mode ?: RecordPlaybackMode.DEFAULT
    }

    /** 唱片摘要读数（平板与调试通道共用）。 */
    fun recordSummary(fingerprint: String): String {
        ensureLibraryLoaded()
        val body = library.body(fingerprint) ?: return "没有这颗天体"
        val recordId = body.recordId ?: return "${body.displayName}：未生成唱片"
        val manifest = recordStore.manifestOf(recordId)
            ?: return "${body.displayName}：唱片文件读不出来（$recordId）"
        val file = recordStore.recordFile(recordId)
        return buildString {
            append(body.displayName).append("：")
            append("${manifest.trackCount} 首 / ${formatBytes(file.length())}")
            append(" / 模式=").append(modeText(manifest.mode))
            append(" / tier=").append(manifest.bodyFingerprint.take(6))
        }
    }

    /**
     * 选中一张唱片（放大 20 cm + 铃铛到北极，开始 10 秒倒计时）。
     *
     * 需求修订（2026-12-08）：选中新唱片会**立即**取消旧选中（旧唱片马上缩回）。
     */
    fun select(recordId: String, nowMs: Long = System.currentTimeMillis()): String {
        if (!MusicBoxFeature.ENABLED) return "music：功能已禁用"
        ensureLibraryLoaded()
        val runtime = orbits[recordId] ?: return "music：这张唱片不在轨道上"
        val previous = arbiter.claimFocus(recordId)
        if (previous != null && previous != recordId) {
            sessions[previous]?.let { old ->
                applyEffects(previous, old, old.cancelImmediately(), nowMs)
            }
            Log.i(TAG, "MUSICBOX: 选中顶替 $previous -> $recordId")
        }
        val session = sessionOf(runtime)
        session.focus(nowMs)
        applyFrame()
        scope.launch { rig?.ensureBell() }
        rig?.setBellVisible(true)
        rig?.setBandsVisible(false)
        placeBellAtNorth(runtime, session)
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 选中 ${runtime.displayName} tracks=${runtime.tracks.size}")
        return "music：已选中 ${runtime.displayName}（${runtime.tracks.size} 首，10 秒无操作缩回）"
    }

    /** 取消选中（缩回档位尺寸）。 */
    fun deselect(recordId: String, nowMs: Long = System.currentTimeMillis()): String {
        val runtime = orbits[recordId] ?: return "music：这张唱片不在轨道上"
        sessions[recordId]?.let { session ->
            applyEffects(recordId, session, session.cancelImmediately(), nowMs)
        }
        arbiter.releasePlayback(recordId)
        uiVersion += 1
        return "music：已取消选中 ${runtime.displayName}"
    }

    /**
     * 铃铛放进第 [bandIndex] 条纬度带（经度决定起播比例）。
     *
     * @return 一行读数（接受 / 没吸到带 / 那条带没歌）
     */
    fun placeBell(recordId: String, bandIndex: Int, seekFraction: Float): String {
        val runtime = orbits[recordId] ?: return "music：这张唱片不在轨道上"
        val session = sessions[recordId] ?: return "music：先选中这张唱片"
        val result = session.placeBell(System.currentTimeMillis(), bandIndex, seekFraction)
        return when (result) {
            is PlaybackSession.PlacementResult.Accepted -> {
                runtime.trackIndex = result.trackIndex
                runtime.trackTitle = runtime.tracks.getOrNull(result.trackIndex)?.title.orEmpty()
                placeBellOnBand(runtime, bandIndex)
                uiVersion += 1
                "music：铃铛吸附到带 ${bandIndex + 1}，第 ${result.trackIndex + 1} 首，" +
                    "起点 ${(result.seekFraction * 100).toInt()}%，${result.delayMs / 1000} 秒后开始"
            }
            PlaybackSession.PlacementResult.NotOnBand -> {
                session.onBellReleasedWithoutPlacement(System.currentTimeMillis())
                placeBellAtNorth(runtime, session)
                rig?.setBandsVisible(false)
                "music：没吸到纬度带，铃铛回到北极"
            }
            PlaybackSession.PlacementResult.NoTrackOnBand -> {
                session.onBellReleasedWithoutPlacement(System.currentTimeMillis())
                placeBellAtNorth(runtime, session)
                rig?.setBandsVisible(false)
                "music：这条带没有曲目"
            }
        }
    }

    /** 铃铛被捏起（显示十条带、暂停计时）。 */
    fun grabBell(recordId: String): String {
        val runtime = orbits[recordId] ?: return "music：这张唱片不在轨道上"
        val session = sessions[recordId] ?: return "music：先选中这张唱片"
        applyEffects(recordId, session, session.onBellGrabbed(System.currentTimeMillis()), System.currentTimeMillis())
        rig?.setBandsVisible(true)
        uiVersion += 1
        return "music：采到铃铛（${runtime.displayName}，十条带已展开）"
    }

    /** 铃铛被放下但没放上带。 */
    fun releaseBell(recordId: String): String {
        val runtime = orbits[recordId] ?: return "music：这张唱片不在轨道上"
        val session = sessions[recordId] ?: return "music：先选中这张唱片"
        applyEffects(
            recordId,
            session,
            session.onBellReleasedWithoutPlacement(System.currentTimeMillis()),
            System.currentTimeMillis(),
        )
        placeBellAtNorth(runtime, session)
        uiVersion += 1
        return "music：铃铛放回北极"
    }

    /**
     * 每帧喂一次主手：抓全息球 / 抓中心乐器 / 拿铃铛拖到某条纬度带。
     *
     * ## 为什么判定全在这里，不在组合根
     *
     * 组合根只给"掌心世界点 + 手腕姿态 + 两个手势键"这几个输入（手部追踪 / 调试手 /
     * 未来手柄都同一个出口），命中、拖拽、经纬解算、吸附、轨道 / 唱片状态全在本类里做 ——
     * 这样整条链路可以在调试指令 `cabin hand ...` 下复现，也不给两万行的宿主再加判定分支。
     *
     * ## 三条手势各归谁（2026-12-08 统一口径）
     *
     * | 动作 | 手势 | 依据 |
     * | --- | --- | --- |
     * | 全息球抓握 / 脱离 | **握拳** | `celestial-music-box.md` §7.4「握拳 + 与球重叠当帧抓住」 |
     * | 中心乐器抓握 | **握拳** | §8.6「`GrabMode.INSTANT`」+ `grab-interaction.md` §1.3 |
     * | 铃铛「捏取」 | 捏合（握拳同样可拿） | §9.4「捏取命中球」；握拳是为统一抓握键与模拟器可验 |
     *
     * ## 时刻约定
     *
     * 两个手势键都按**上升沿**抓一次（按住不放不会连续抓）；松手那一帧才解算吸附，
     * 因此"拖到带之间松手"就是需求里的"没吸到带 → 铃铛瞬移回北极"。
     *
     * ## 判定顺序
     *
     * 全息球 → 铃铛 → 中心乐器。前两条互不共享状态（全息不需要唱片机被召唤），
     * 而中心乐器的命中球（半径 0.13 m）与铃铛（在天体表面，离核心 ≥ 0.3 m）在几何上不可能重叠。
     *
     * @param palmStageM 掌心位置（米，Stage 坐标）；`null` = 本帧没有手
     * @param fistHeld 本帧是否握拳（抓握键：全息球 / 中心乐器 / 铃铛）
     * @param pinching 本帧是否捏合（铃铛的"捏取"语义）
     * @param handQuat 本帧手腕姿态（局部 → Stage）；`null` = 没有旋转数据（工具只平移）
     * @param nowMs 当前时刻（毫秒）
     * @return 状态变化时给一行读数（平板 / 日志用）；没有变化返回 `null`
     */
    fun feedHand(
        palmStageM: Vec3?,
        fistHeld: Boolean,
        pinching: Boolean,
        handQuat: FlightQuat? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        if (!MusicBoxFeature.ENABLED) return null
        val fistRising = fistHeld && !handFistHeld
        handFistHeld = fistHeld
        val pinchRising = pinching && !handPinchHeld
        handPinchHeld = pinching

        // 全息球先判：它不需要唱片机被召唤，也不与铃铛共享状态。
        // 一只手只有一个握拳键，所以先到先得。
        if (handHologramGrabbed) {
            hologramHandDrag(palmStageM, fistHeld)?.let { return it }
            return null
        }
        if (fistRising) hologramHandGrab(palmStageM)?.let { return it }

        if (!isSummoned) return null
        val currentRig = rig ?: return null
        val focused = arbiter.focusedRecordId

        // 没手 / 没选中：只有"正拖着却被拿走"才需要回北极
        if (palmStageM == null || focused == null) {
            val held = handBellRecordId
            if (held != null && !pinching && !fistHeld) {
                handBellRecordId = null
                return releaseBell(held)
            }
            advanceInstrumentGrab(palmStageM, handQuat, fistHeld)?.let { return it }
            return null
        }

        // 会话可能还没建（焦点在天体上但唱片 / 音轨未就绪）：铃铛那条路走不通时仍要把
        // 中心乐器的抓握推进下去，否则"握着乐器时唱片被切走"会让整机卡在手里。
        val session = sessions[focused]
        if ((pinchRising || fistRising) && handBellRecordId == null) {
            val bellLocal = currentRig.bellLocalPoint()
            if (bellLocal != null) {
                val bellStage = currentRig.centerStage() + bellLocal
                if (bellStage.distanceTo(palmStageM) <= HAND_PICK_RADIUS_M) {
                    handBellRecordId = focused
                    Log.i(TAG, "MUSICBOX: 手捏到铃铛 ${orbits[focused]?.displayName ?: focused}")
                    return grabBell(focused)
                }
            }
        }

        val holding = handBellRecordId
        if (holding != null && holding != focused) {
            // 焦点被别的唱片抢走：这只手不再管旧铃铛（旧唱片已缩回，铃铛已隐藏）
            handBellRecordId = null
            advanceInstrumentGrab(palmStageM, handQuat, fistHeld)?.let { return it }
            return null
        }
        if (holding != null) {
            val bodyLocal = currentRig.recordLocalCenter(focused) ?: return null
            if (pinching || fistHeld) {
                // 跟手：铃底圆心就是掌心；朝向沿"球心 → 掌心"的法线
                currentRig.dragBell(palmStageM, bodyLocal)
                advanceInstrumentGrab(palmStageM, handQuat, fistHeld = false)?.let { return it }
                return null
            }

            // 松手：把掌心换算成天体本地方向，解纬度（吸附哪条带）+ 经度（播放起点）
            handBellRecordId = null
            val runtime = orbits[focused] ?: return releaseBell(focused)
            val localDirection = (palmStageM - currentRig.centerStage() - bodyLocal).normalized()
            if (localDirection.length() < 0.5f) return releaseBell(focused)
            val (latitude, longitude) = PlaybackBell.latitudeLongitudeOf(localDirection)
            val band = PlaybackBell.bandIndexAtLatitude(latitude, session?.trackCount ?: 0)
            if (band == null) {
                Log.i(TAG, "MUSICBOX: 松手没吸到带 lat=${PlaybackBell.roundDegrees(Math.toDegrees(latitude.toDouble()).toFloat())}°")
                return releaseBell(focused)
            }
            val seek = PlaybackBell.seekFraction(longitude)
            Log.i(
                TAG,
                "MUSICBOX: 铃铛吸附 ${runtime.displayName} 带=${band + 1} " +
                    "纬度=${PlaybackBell.roundDegrees(Math.toDegrees(latitude.toDouble()).toFloat())}° 起点=${(seek * 100).toInt()}%",
            )
            return placeBell(focused, band, seek)
        }

        advanceInstrumentGrab(palmStageM, handQuat, fistHeld)?.let { return it }
        return null
    }

    /**
     * 中心乐器的即时抓握推进（§8.6）：命中 / 跟手 / 1° 旋转 / 1.2 m 夹取。
     *
     * 位移直接写进 [centerM] 与整机根实体，**不经过** 1 s 延迟跟随器：
     * 乐器、轨道、天体是同一棵子树（根 → 轨道 → 星球），若只让天体滞后就必须再拆一层
     * 中间节点；而"抓着乐器时乐器自己晚 1 s 才动"是明显的坏手感（玩家会以为没抓住）。
     * 松手那一帧 `follower.reset(centerM)`，延迟跟随从新位置重新起步，不会回弹。
     *
     * @param palmStageM 掌心位置（米）；`null` = 本帧没有手
     * @param handQuat 本帧手腕姿态；`null` = 纯平移
     * @param fistHeld 本帧是否握拳
     * @return 只在"刚抓住 / 刚松开"时给一行读数
     */
    private fun advanceInstrumentGrab(palmStageM: Vec3?, handQuat: FlightQuat?, fistHeld: Boolean): String? {
        val current = rig ?: return null
        val wasHolding = instrumentGrab.isHolding
        val pose = InstrumentGrab.Pose(centerM = current.centerStage(), rotation = instrumentGrab.rotation)
        val step = instrumentGrab.update(
            instrument = pose,
            summonOriginM = summonOriginM,
            handM = palmStageM?.let { raw -> grabHandAdjust?.invoke(raw) ?: raw },
            handQuat = handQuat,
            fistHeld = fistHeld,
        )
        if (step.holding) {
            step.centerM?.let { target ->
                centerM = target
                current.setCenter(target)
            }
            step.rotation?.let { current.setInstrumentRotation(it) }
            if (!step.started) return null
            Log.i(TAG, "MUSICBOX: 抓住中心乐器 @ ${format(centerM)}")
            return "music：抓住中心乐器（跟手移动；松手停在当前位姿）"
        }
        if (!wasHolding) return null
        // 松手：延迟跟随从当前位置重新起步。不 reset 的话它会把整机拽回 1 s 前的位置，
        // 玩家看到的是"一松手就弹回去"。
        follower.reset(centerM)
        Log.i(TAG, "MUSICBOX: 松开中心乐器 @ ${format(centerM)}")
        return "music：中心乐器停在当前位置"
    }

    /**
     * 握拳上升沿：掌心落在全息球抓握球内就抓住它（§7.4「握拳 + 与球重叠当帧抓住」）。
     *
     * @return 抓住时给一行读数；没抓住返回 `null`（交给铃铛 / 中心乐器那两条路继续判）
     */
    private fun hologramHandGrab(palmStageM: Vec3?): String? {
        if (palmStageM == null) return null
        val slot = hologramSlotCenterM() ?: return null
        val open = arbiter.hologramBodyFingerprint ?: return null
        if (palmStageM.distanceTo(slot) > HologramGeometry.PICK_RADIUS_M) return null
        handHologramGrabbed = true
        handHologramDetached = false
        handHologramFingerprint = open
        Log.i(TAG, "MUSICBOX: 手握到全息球 ${open.take(8)}")
        return "music：已抓住全息天体（拖离原位 5cm 变成实体）"
    }

    /**
     * 抓着全息球时每帧：跟手 / 达到 5 cm 脱开 / 松手落在哪。
     *
     * @param fistHeld 本帧是否仍握拳（松拳 = 松手）
     * @return 状态变化时给一行读数；拖拽中的普通帧返回 `null`
     */
    private fun hologramHandDrag(palmStageM: Vec3?, fistHeld: Boolean): String? {
        val fingerprint = handHologramFingerprint
        if (fingerprint == null) {
            handHologramGrabbed = false
            return null
        }
        // 手丢了（追踪丢帧 / 调试手关掉）：按松手处理，别让实体永远挂在"手里"
        if (palmStageM == null) return finishHologramGrab(fingerprint, null)
        if (!fistHeld) return finishHologramGrab(fingerprint, palmStageM)

        val center = tabletScreenCenterM
        val normal = tabletNormalM
        if (!handHologramDetached && center != null && normal != null &&
            HologramGeometry.shouldDetach(palmStageM, center, normal)
        ) {
            handHologramDetached = true
            arbiter.markTaken(fingerprint)
            hologram?.placeDetached(palmStageM)
            hologramOpenFraction = 0f
            bakeHologramPlateIfNeeded()
            uiVersion += 1
            Log.i(TAG, "MUSICBOX: 全息脱离（≥5cm）-> TAKEN ${fingerprint.take(8)}")
            return "music：天体已拾取（松手放下；在音乐盒 app 里放回平板会重新出现）"
        }
        if (handHologramDetached) hologram?.placeDetached(palmStageM)
        return null
    }

    /**
     * 松手：能放回平板就放回，否则留在世界里。
     *
     * @param releaseM 松手时掌心位置（米，Stage 坐标）；`null` = 手丢了（按"没放回"处理）
     */
    private fun finishHologramGrab(fingerprint: String, releaseM: Vec3?): String {
        handHologramGrabbed = false
        val detached = handHologramDetached
        handHologramDetached = false
        handHologramFingerprint = null
        if (!detached) return "music：天体回到全息原位"

        val center = tabletScreenCenterM
        val normal = tabletNormalM
        val canPutBack = releaseM != null && center != null && normal != null &&
            musicBoxAppOpen &&
            HologramGeometry.canPutBack(releaseM, center, normal)
        val current = hologram
        uiVersion += 1
        return if (canPutBack) {
            current?.hideDetached()
            arbiter.clearTaken(fingerprint)
            arbiter.claimHologram(fingerprint)
            hologramOpenFraction = 1f
            Log.i(TAG, "MUSICBOX: 天体放回平板 ${fingerprint.take(8)}")
            "music：天体已放回平板"
        } else {
            if (releaseM != null) current?.placeDetached(releaseM)
            Log.i(TAG, "MUSICBOX: 天体留在世界（未放回）${fingerprint.take(8)}")
            "music：天体已放在这里（回到音乐盒 app 可在平板前放开放回）"
        }
    }

    /** 开始播放（调试快捷入口：等于选中 + 立即从第一首开头播）。 */
    fun play(recordId: String? = null): String {
        ensureLibraryLoaded()
        val target = recordId?.let { orbits[it] }
            ?: orbits.values.firstOrNull { it.tracks.isNotEmpty() }
            ?: orbits.values.firstOrNull()
            ?: return "music：没有可播放的轨道（先 music demo）"
        if (target.tracks.isEmpty()) return "music：${target.displayName} 没有可播放的曲目（先生成唱片）"
        val previous = arbiter.claimPlayback(target.recordId)
        if (previous != null && previous != target.recordId) {
            sessions[previous]?.let { old ->
                applyEffects(previous, old, old.cancelImmediately(), System.currentTimeMillis())
            }
            Log.i(TAG, "MUSICBOX: 仲裁停播 $previous")
        }
        val session = sessionOf(target)
        session.focus(System.currentTimeMillis())
        session.sequencer.jumpTo(target.trackIndex.coerceIn(0, target.tracks.lastIndex))
        target.trackIndex = session.sequencer.currentIndex
        startTrack(target, session.currentTrack.coerceAtLeast(0), 0f)
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 播放 ${target.displayName}")
        return "music：开始播放 ${target.displayName}（${target.trackTitle.ifBlank { "第 ${target.trackIndex + 1} 首" }}）"
    }

    /** 停止播放（保留选中 / 放大态）。 */
    fun stopPlayback(): String {
        val playing = arbiter.playingRecordId ?: return "music：当前没有在播放"
        sessions[playing]?.let { session ->
            applyEffects(playing, session, session.stop(System.currentTimeMillis()), System.currentTimeMillis())
        }
        arbiter.releasePlayback(playing)
        uiVersion += 1
        Log.i(TAG, "MUSICBOX: 停止播放 $playing")
        return "music：已停止 $playing"
    }

    /** 把库里有唱片的收藏体放到轨道上（召唤后调用；已在上面的跳过）。 */
    private fun restoreRecordsOnOrbits() {
        if (!isSummoned) return
        ensureLibraryLoaded()
        library.bodies()
            .filter { it.hasRecord }
            .sortedBy { it.collectedAtMs }
            .forEach { body -> if (!orbits.containsKey(body.recordId)) putRecordOnTurntable(body.fingerprint) }
    }

    /**
     * 把一颗**已有唱片**的收藏体放上轨道（按库里记录的档位与配方）。
     *
     * @return 实际槽位；`null` = 没召唤 / 缺配方 / 没空位
     */
    fun putRecordOnTurntable(fingerprint: String): Int? {
        if (!isSummoned) return null
        ensureLibraryLoaded()
        val body = library.body(fingerprint) ?: return null
        val recordId = body.recordId ?: return null
        if (orbits.containsKey(recordId)) return OrbitSlots.nearestSlot(orbits.getValue(recordId).plane.radiusM)
        val descriptor = descriptorOf(fingerprint) ?: return null
        val slotRadius = OrbitSlots.radiusOf(orbits.size)
        val angle = orbits.size * 1.1
        val release = Vec3(
            (slotRadius * kotlin.math.cos(angle)).toFloat(),
            slotRadius * 0.25f,
            (slotRadius * kotlin.math.sin(angle)).toFloat(),
        )
        val slot = placeOnOrbit(recordId, body.displayName, descriptor, release) ?: return null
        val runtime = orbits[recordId] ?: return slot
        // 模式以清单为准（送来的唱片带着赠送者选好的模式）
        runtime.mode = recordStore.manifestOf(recordId)?.mode ?: RecordPlaybackMode.DEFAULT
        val initial = recordStore.playbackStateOf(recordId)
        runtime.trackIndex = (initial?.trackIndex ?: 0).coerceAtLeast(0)
        hydrateTracks(runtime)
        return slot
    }

    /** 解包音轨并绑定第一首（后台）。 */
    private fun hydrateTracks(runtime: OrbitRuntime) {
        if (runtime.tracks.isNotEmpty()) return
        scope.launch {
            // 解包 / 绑音轨都可能抛（唱片文件被删、解码失败、音频资源冲突）。
            // 这些失败只该让这张唱片静音，不该让整个 Stage 消失。
            val tracks =
                runCatching { withContext(Dispatchers.IO) { recordStore.unpackTracks(runtime.recordId) } }
                    .getOrElse { error ->
                        Log.e(TAG, "MUSICBOX: 解包失败 ${runtime.recordId}", error)
                        emptyList()
                    }
            runtime.tracks = tracks
            if (tracks.isNotEmpty()) {
                runtime.trackIndex = runtime.trackIndex.coerceIn(0, tracks.lastIndex)
                runtime.trackTitle = tracks[runtime.trackIndex].title
                sessions[runtime.recordId]?.updateTrackCount(tracks.size)
                runCatching { attachAudio(runtime.recordId, tracks[runtime.trackIndex].absolutePath) }
                    .onFailure { Log.e(TAG, "MUSICBOX: 音轨绑定失败 ${runtime.recordId}", it) }
                Log.i(TAG, "MUSICBOX: 解包 ${runtime.displayName} ${tracks.size} 首")
            }
            uiVersion += 1
        }
    }

    /** 取（或建）一张唱片的播放状态机。 */
    private fun sessionOf(runtime: OrbitRuntime): PlaybackSession {
        sessions[runtime.recordId]?.let { session ->
            session.sequencer.mode = runtime.mode
            session.updateTrackCount(runtime.tracks.size.coerceAtLeast(1))
            return session
        }
        val created = PlaybackSession(
            recordId = runtime.recordId,
            trackCount = runtime.tracks.size.coerceAtLeast(1),
            mode = runtime.mode,
        )
        sessions[runtime.recordId] = created
        return created
    }

    /** 从第 [trackIndex] 首的 [seekFraction] 开始播（会先加载该曲目的音轨）。 */
    private fun startTrack(runtime: OrbitRuntime, trackIndex: Int, seekFraction: Float) {
        val track = runtime.tracks.getOrNull(trackIndex) ?: return
        runtime.trackIndex = trackIndex
        runtime.trackTitle = track.title
        runtime.audioPath = track.absolutePath
        arbiter.claimPlayback(runtime.recordId)
        scope.launch {
            val currentRig = rig ?: return@launch
            val attached = currentRig.attachAudio(runtime.recordId, track.absolutePath)
            if (!attached) {
                Log.w(TAG, "MUSICBOX: 音轨加载失败 ${track.name}")
                return@launch
            }
            currentRig.startAudio(runtime.recordId, seekFraction)
            uiVersion += 1
        }
    }

    /** 把铃铛放回北极（球面 +Y 方向）。 */
    private fun placeBellAtNorth(runtime: OrbitRuntime, session: PlaybackSession? = null) {
        val radius = runtime.radiusNowM()
        val angle = runtime.plane.phaseRad + runtime.phaseRad
        val bodyLocal = runtime.plane.basisX * (kotlin.math.cos(angle) * radius) +
            runtime.plane.basisY * (kotlin.math.sin(angle) * radius)
        val up = Vec3(0f, 1f, 0f)
        val point = bodyLocal + up * PlaybackBell.restingCenterDistance()
        runtime.bellNeedleM = up
        rig?.placeBell(point, up)
    }

    /**
     * 铃铛吸附到第 [bandIndex] 条带（经度取**当前自转相位**对应的世界方向）。
     *
     * 铃铛不随自转：放上去之后世界位置固定，天体转、刻度走 —— 这就是"唱针"。
     */
    private fun placeBellOnBand(runtime: OrbitRuntime, bandIndex: Int) {
        val radius = runtime.radiusNowM()
        val angle = runtime.plane.phaseRad + runtime.phaseRad
        val bodyLocal = runtime.plane.basisX * (kotlin.math.cos(angle) * radius) +
            runtime.plane.basisY * (kotlin.math.sin(angle) * radius)
        val polar = PlaybackBell.bandPolarAngle(bandIndex)
        val longitude = runtime.spinRad
        val horizontal = kotlin.math.sin(polar)
        val direction = Vec3(
            (horizontal * kotlin.math.cos(longitude)).toFloat(),
            kotlin.math.cos(polar),
            (horizontal * kotlin.math.sin(longitude)).toFloat(),
        )
        val point = bodyLocal + direction * PlaybackBell.restingCenterDistance()
        runtime.bellNeedleM = direction
        rig?.placeBell(point, direction)
    }

    /** 把状态机产出的副作用翻译成实体 / 音频调用。 */
    private fun applyEffects(recordId: String, session: PlaybackSession, effects: List<PlaybackEffect>, nowMs: Long) {
        if (effects.isEmpty()) return
        val runtime = orbits[recordId]
        effects.forEach { effect ->
            when (effect) {
                is PlaybackEffect.StartTrack -> {
                    if (runtime != null) startTrack(runtime, effect.trackIndex, effect.seekFraction)
                }
                is PlaybackEffect.RestartTrack -> {
                    if (runtime != null) startTrack(runtime, effect.trackIndex, 0f)
                }
                PlaybackEffect.StopAudio -> {
                    rig?.pauseAudio(recordId)
                }
                is PlaybackEffect.MoveBell -> {
                    if (runtime != null) placeBellOnBand(runtime, effect.bandIndex)
                }
                PlaybackEffect.BellToNorth -> {
                    if (runtime != null) placeBellAtNorth(runtime)
                }
                PlaybackEffect.HideBands -> {
                    rig?.setBandsVisible(false)
                }
                PlaybackEffect.Shrink -> {
                    sessions.remove(recordId)
                    arbiter.releaseFocus(recordId)
                    runtime?.bellNeedleM = null
                    rig?.setBellVisible(false)
                    rig?.setBandsVisible(false)
                    Log.i(TAG, "MUSICBOX: 缩回 ${runtime?.displayName ?: recordId}")
                }
            }
        }
        uiVersion += 1
    }

    private fun reasonText(reason: TrackImportRules.Reason): String = when (reason) {
        TrackImportRules.Reason.NOT_AUDIO -> "不是音频文件"
        TrackImportRules.Reason.EMPTY_FILE -> "文件是空的"
        TrackImportRules.Reason.FULL -> "已经有 ${RecordLimits.MAX_TRACKS} 首"
        TrackImportRules.Reason.DUPLICATE -> "这首已经加过"
        TrackImportRules.Reason.TOO_LARGE -> "总大小超过 500 MB"
        TrackImportRules.Reason.NO_TRACKS -> "一首都没有"
    }

    private fun modeText(mode: RecordPlaybackMode): String = when (mode) {
        RecordPlaybackMode.SINGLE_LOOP -> "单曲循环"
        RecordPlaybackMode.SHUFFLE -> "随机"
        RecordPlaybackMode.PING_PONG_ALL -> "折返循环"
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun stopAll() {
        orbits.keys.forEach { rig?.stopAudio(it) }
        sessions.clear()
        arbiter.clear()
    }

    /**
     * 每帧推进（由组合根在帧循环里调用）。
     *
     * @param deltaSeconds 帧间隔（秒）
     * @param nowMs 单调毫秒（音频 / 计时用）
     */
    fun advance(deltaSeconds: Float, nowMs: Long) {
        if (!MusicBoxFeature.ENABLED) return
        // 全息预览与唱片机互相独立：没召唤唱片机时平板眼睛也要能动
        advanceHologram(deltaSeconds)
        val currentRig = rig ?: return
        if (deltaSeconds > 0f) {
            // 中心模型的位置由宿主推进（抓握 / 设置摆位）；没有位移时跟随器原地不动。
            // 抓握期间跳过跟随器：它按 1 s 前的历史把整机往回拽，表现为"抓着却不动"
            // （乐器 / 轨道 / 天体是同一棵子树，见 `advanceInstrumentGrab`）。
            if (!instrumentGrab.isHolding) centerM = follower.advance(deltaSeconds, centerM)
            currentRig.setCenter(centerM)
            orbits.values.forEach { runtime ->
                val radius = runtime.radiusNowM()
                val omega = OrbitKinematics.orbitOmegaRadiansPerSecond(radius)
                runtime.phaseRad = wrapRadians(runtime.phaseRad + runtime.directionScale() * omega * deltaSeconds)
                // 自转：正在播 = 由音频进度驱动（周期 = 曲目时长）；否则慢速视觉自转
                val playingId = arbiter.playingRecordId
                val fraction = if (playingId == runtime.recordId) currentRig.playbackFraction(runtime.recordId) else null
                runtime.spinRad = if (fraction != null) {
                    wrapRadians(fraction * TWO_PI)
                } else {
                    wrapRadians(runtime.spinRad + SPIN_RAD_PER_SECOND * deltaSeconds)
                }
                runtime.transitElapsedSeconds += deltaSeconds
            }
            applyFrame()
            trackBellWithBody(currentRig)
        }
        // 播放状态机：10 秒缩回 / 2 秒起播 / 切歌停转 / 曲目结束，全部由 PlaybackSession 判定
        sessions.toList().forEach { (recordId, session) ->
            applyEffects(recordId, session, session.update(nowMs), nowMs)
            val runtime = orbits[recordId] ?: return@forEach
            if (!session.isProducingAudio) return@forEach
            val fraction = currentRig.playbackFraction(recordId) ?: return@forEach
            if (fraction >= TRACK_END_FRACTION) {
                Log.i(TAG, "MUSICBOX: 曲目结束 $recordId（${runtime.trackTitle}）")
                applyEffects(recordId, session, session.onTrackFinished(nowMs), nowMs)
            }
        }
    }

    /**
     * 每帧把铃铛重新摆到「焦点天体球心 + 指针方向 × 悬挂距离」。
     *
     * ## 为什么必须每帧算
     *
     * 需求第 6 条：「铃铛只随天体公转，不跟随自传」。公转是**位置**在变，自转是**朝向**在变，
     * 所以铃铛的位置必须跟着天体走、朝向保持世界系固定。之前只在"选中 / 放带 / 松手"时摆一次，
     * 2026-12-08 模拟器实测：选中 10 s 后铃铛与球心偏离约 15 cm（天体沿轨道飞走了，铃铛留在原地）。
     *
     * ## 手捏住时不接管
     *
     * 拖拽期间位置由手掌决定（[dragBell]）；这里再写一次会把铃铛从手里抢回去。
     */
    private fun trackBellWithBody(currentRig: MusicBoxTurntableRig) {
        if (handBellRecordId != null) return
        val focused = arbiter.focusedRecordId ?: return
        val runtime = orbits[focused] ?: return
        val needle = runtime.bellNeedleM ?: return
        val radius = runtime.radiusNowM()
        val angle = runtime.plane.phaseRad + runtime.phaseRad
        val bodyLocal = runtime.plane.basisX * (kotlin.math.cos(angle) * radius) +
            runtime.plane.basisY * (kotlin.math.sin(angle) * radius)
        val point = bodyLocal + needle * PlaybackBell.restingCenterDistance()
        currentRig.placeBell(point, needle)
    }

    /** 把当前相位写进 ECS。 */
    private fun applyFrame() {
        val currentRig = rig ?: return
        val focused = arbiter.focusedRecordId
        currentRig.applyRecordStates(
            orbits.values.map { runtime ->
                RecordVisualState(
                    recordId = runtime.recordId,
                    plane = runtime.plane,
                    phaseRad = runtime.phaseRad,
                    focused = runtime.recordId == focused,
                    radiusM = runtime.radiusNowM(),
                    thumbnailDiameterM = runtime.thumbnailDiameterM,
                    spinRad = runtime.spinRad,
                )
            },
        )
    }

    /** 后台烘焙贴图 → 主线程建贴图 → 绑定。已绑过的跳过。 */
    private fun refreshTexture(runtime: OrbitRuntime) {
        val currentRig = rig ?: return
        if (currentRig.hasTexture(runtime.recordId)) return
        scope.launch {
            val pixels = withContext(Dispatchers.Default) {
                BodyBake.bakeAlbedo(runtime.descriptor.appearance, 256, 128)
            }
            val texture = withContext(Dispatchers.Main.immediate) {
                MusicBoxAssets.createTexture(pixels, 256, 128, "musicbox-${runtime.recordId}")
            }
            if (texture != null) {
                currentRig.bindTexture(runtime.recordId, texture)
                Log.i(TAG, "MUSICBOX: 贴图已绑定 ${runtime.displayName}")
            }
        }
    }

    private fun attachAudio(recordId: String, absolutePath: String) {
        val runtime = orbits[recordId] ?: return
        val currentRig = rig ?: return
        scope.launch {
            val ok = currentRig.attachAudio(recordId, absolutePath)
            if (ok) {
                orbits[recordId]?.let { /* 记录已加载 */ }
                Log.i(TAG, "MUSICBOX: 音轨已加载 ${runtime.displayName} -> $absolutePath")
            }
        }
    }

    /** 调试读数（一行一条）。 */
    fun info(): String = buildString {
        append("music：summoned=").append(isSummoned)
        append(" instrument=").append(instrument)
        append(" bodies=").append(bodies().size)
        append(" orbits=").append(orbits.size)
        append(" playing=").append(arbiter.playingRecordId ?: "-")
        append(" focus=").append(arbiter.focusedRecordId ?: "-")
        append(" center=").append(format(centerM))
        // 中心乐器的抓握旋转（§8.6）：把姿态作用到局部 +Z 上打出来，
        // 一眼能判"手腕转了 30° → 乐器真的跟着转了 30°"（而不是读四个数自己算）。
        instrumentGrab.rotation?.let { quat ->
            val facing = quat.rotate(Vec3(0f, 0f, 1f))
            append(" pivot=").append(format(facing))
            append(" holding=").append(instrumentGrab.isHolding)
        }
        if (lastBuildMessage.isNotBlank()) append(" last=").append(lastBuildMessage)
        bodies().forEach { body ->
            append('\n').append("  · ").append(body.displayName)
            append(" tier=").append(body.size.tier)
            append("/").append("%.1fcm".format(body.size.diameterM * 100f))
            append(" record=").append(body.recordId?.take(8) ?: "无")
        }
        orbits.values.forEach { runtime ->
            append('\n').append("  ▸ ").append(runtime.displayName)
            append(" slot=").append(OrbitSlots.nearestSlot(runtime.plane.radiusM))
            append(" r=").append("%.2f".format(runtime.plane.radiusM))
            append(" phase=").append("%.1f°".format(Math.toDegrees(runtime.phaseRad.toDouble())))
            append(" dir=").append(if (runtime.directionScale() > 0f) "+" else "-")
            append(" size=tier").append(runtime.descriptor.size.tier)
            append("/").append("%.1fcm".format(runtime.thumbnailDiameterM * 100f))
            append(" tracks=").append(runtime.tracks.size)
            append(" mode=").append(modeText(runtime.mode))
            append(" audio=").append(runtime.audioPath != null)
        }
    }

    /** 释放整套系统（组合根在宿主销毁时调用；幂等）。 */
    fun dispose() {
        if (!MusicBoxFeature.ENABLED) return
        runCatching { stopAll() }
        runCatching { rig?.dispose() }
        rig = null
        runCatching { hologram?.dispose() }
        hologram = null
        // 缓存里的贴图没有实体持有，必须在这里关掉：`dispose` 之后 system 不再被调用
        clearHologramTextureCache()
        orbits.clear()
        scope.cancel()
        Log.i(TAG, "MUSICBOX: 系统已释放")
    }

    private fun OrbitRuntime.directionScale(): Float = plane.directionSign

    private fun wrapRadians(value: Float): Float {
        var result = value % (2f * PI.toFloat())
        if (result < 0f) result += 2f * PI.toFloat()
        return result
    }

    private fun format(position: Vec3): String =
        "(%.2f, %.2f, %.2f)".format(position.x, position.y, position.z)

    companion object {

        /** 钢琴（默认）：口径唯一来源是 [MusicBoxInstrument.PIANO]。 */
        const val INSTRUMENT_PIANO: String = MusicBoxInstrument.PIANO

        /** 琵琶：口径唯一来源是 [MusicBoxInstrument.PIPA]。 */
        const val INSTRUMENT_PIPA: String = MusicBoxInstrument.PIPA

        /** 唱片机召唤在玩家正前方的水平距离（米，需求 1.6 m）。 */
        const val SUMMON_FORWARD_M: Float = 1.6f

        /** 唱片机中心高度（米，需求 1.2 m）。 */
        const val SUMMON_HEIGHT_M: Float = 1.2f

        /** 视觉自转角速度（弧度/秒）：与音乐无关（未播放时用）。 */
        private const val SPIN_RAD_PER_SECOND: Float = 0.35f

        /** 一周（弧度）：自转相位由播放比例 × 2π 得到。 */
        private const val TWO_PI: Float = (2.0 * PI).toFloat()

        /**
         * 全息贴图缓存上限（张）。
         *
         * 256×128 ARGB = 128 KB/张，12 张约 1.5 MB（一辆一体机的显存完全吃得下）；
         * 上限按"收藏库上限"量级取 12，超出关最旧的一张，避免极端情况下无限增长。
         */
        private const val HOLOGRAM_TEXTURE_CACHE_LIMIT = 12

        /** 玩家展示名（谱系里写；本机没有账号体系，固定为"旅行者"）。 */
        private const val PLAYER_DISPLAY_NAME: String = "旅行者"

        /** 音频位置到达这个比例就算曲目结束（留 0.2% 余量避开浮点误差）。 */
        private const val TRACK_END_FRACTION: Float = 0.998f

        /**
         * 手捏铃铛的命中半径（米）。
         *
         * 铃体命中球在 [PlaybackBell.PICK_RADIUS_M] 是 2 cm；这里放宽到 **6 cm**：
         * 组合根这一层只能给掌心（取不到拇指 / 食指中点时退到掌心），
         * 掌心比指尖低 4–6 cm，2 cm 会让"看得见捏住了、判定却说没命中"。
         */
        private const val HAND_PICK_RADIUS_M: Float = 0.06f

        /**
         * 建一套系统。
         *
         * @return `null` = <b>宏开关关闭</b>（上层据此完全不建对象、不接线）
         */
        fun create(context: Context): MusicBoxSystem? {
            if (!MusicBoxFeature.ENABLED) return null
            return MusicBoxSystem(context)
        }

        private const val TAG = "SpaceTraveler"
    }
}

/**
 * 演示音轨：在缓存目录里现成一个正弦波 WAV。
 *
 * 为什么现成：模拟器上没有任何音频资产，"播放链路通不通"必须有一条真实文件来验。
 * 生产路径是唱片容器里的 `tracks/NN.mp3`（解包到缓存后走同一个 `AudioResource.load`），
 * 所以这里验证的是**同一条**加载与播放通道。
 */
object DemoTrack {

    /** WAV 时长（秒）。 */
    private const val DURATION_SECONDS = 6

    /** 采样率（Hz）：8 kHz 就够验"能播、能取到时长"。 */
    private const val SAMPLE_RATE = 8000

    /** 缓存文件名：换内容要换名字，否则旧文件会被复用。 */
    private const val FILE_NAME = "musicbox_demo_tone_v1.wav"

    /**
     * 确保缓存里有一条演示音轨。
     *
     * @return 绝对路径；写失败返回 `null`（唱片机照常显示，只是播不出声）
     */
    fun ensure(context: Context): String? = runCatching {
        val file = File(File(context.cacheDir, "musicbox"), FILE_NAME)
        if (file.isFile && file.length() > 44) return file.absolutePath
        file.parentFile?.mkdirs()
        file.writeBytes(buildWav())
        Log.i(TAG, "MUSICBOX: 演示音轨已生成 ${file.absolutePath}（${file.length()} B）")
        file.absolutePath
    }.onFailure { Log.w(TAG, "MUSICBOX: 演示音轨生成失败 -> ${it.message}") }.getOrNull()

    /** 生成 44 字节头 + PCM16 单声道。 */
    private fun buildWav(): ByteArray {
        val sampleCount = DURATION_SECONDS * SAMPLE_RATE
        val dataBytes = sampleCount * 2
        val out = ByteArray(44 + dataBytes)
        fun u32(offset: Int, value: Int) {
            out[offset] = (value and 0xFF).toByte()
            out[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            out[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            out[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }
        fun u16(offset: Int, value: Int) {
            out[offset] = (value and 0xFF).toByte()
            out[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        }
        "RIFF".toByteArray(Charsets.US_ASCII).copyInto(out, 0)
        u32(4, 36 + dataBytes)
        "WAVE".toByteArray(Charsets.US_ASCII).copyInto(out, 8)
        "fmt ".toByteArray(Charsets.US_ASCII).copyInto(out, 12)
        u32(16, 16)
        u16(20, 1) // PCM
        u16(22, 1) // 单声道
        u32(24, SAMPLE_RATE)
        u32(28, SAMPLE_RATE * 2)
        u16(32, 2)
        u16(34, 16)
        "data".toByteArray(Charsets.US_ASCII).copyInto(out, 36)
        u32(40, dataBytes)
        for (index in 0 until sampleCount) {
            val t = index.toDouble() / SAMPLE_RATE
            // 220 Hz 基频 + 轻微五度：听起来像"一个音在响"，便于人耳确认
            val value = 0.30 * kotlin.math.sin(2.0 * PI * 220.0 * t) +
                0.12 * kotlin.math.sin(2.0 * PI * 330.0 * t)
            val pcm = (value * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767)
            out[44 + index * 2] = (pcm and 0xFF).toByte()
            out[44 + index * 2 + 1] = ((pcm ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private const val TAG = "SpaceTraveler"
}
