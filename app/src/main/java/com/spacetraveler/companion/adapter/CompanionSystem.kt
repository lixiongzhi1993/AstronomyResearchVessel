package com.spacetraveler.companion.adapter

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.companion.FlowerPlacement
import com.spacetraveler.companion.CompanionTask as Task
import com.spacetraveler.companion.CompanionTaskClock
import com.spacetraveler.companion.CompanionAirspace
import com.spacetraveler.companion.CompanionEscort
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.adapter.RoomMesh
import com.spacetraveler.companion.CompanionClip
import com.spacetraveler.companion.CompanionBubbleText
import com.spacetraveler.companion.CompanionCommand
import com.spacetraveler.companion.CompanionFrame
import com.spacetraveler.companion.CompanionHandGesture
import com.spacetraveler.companion.CompanionHandTarget
import com.spacetraveler.companion.CompanionHunger
import com.spacetraveler.companion.CompanionMode
import com.spacetraveler.companion.CompanionOutcome
import com.spacetraveler.companion.CompanionPilot
import com.spacetraveler.companion.CompanionRoam
import com.spacetraveler.companion.CompanionSound
import com.spacetraveler.companion.CompanionSpeechEvent
import com.spacetraveler.companion.CompanionSpeechInput
import com.spacetraveler.companion.CompanionSpeechPolicy
import com.spacetraveler.companion.CompanionSpec
import com.spacetraveler.companion.CompanionUtterance
import com.spacetraveler.companion.CompanionVoice
import com.spacetraveler.companion.StarNectar
import com.spacetraveler.interaction.FurnitureGrabPort
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.placement.StoreDeployLayout
import com.spacetraveler.placement.StoreDeploySlot
import com.spacetraveler.placement.TabletDeployFrame
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.HorizontalSurface
import com.spacetraveler.platform.RenderReserve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import android.media.MediaPlayer
import com.spacetraveler.companion.CompanionGuide
import com.spacetraveler.companion.ObjectQuestion
import com.spacetraveler.companion.AstronomyCard
import com.spacetraveler.companion.SkyQuestion
import java.io.File
import kotlin.math.abs
import java.util.Locale

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_BIRD = "SpaceTraveler"

/**
 * 「智能宠物-飞轮蜂鸟」啾啾的**世界接线**（脚本驱动，需求 2026-12-11）。
 *
 * ## 分层
 *
 * | 层 | 文件 | 职责 |
 * | --- | --- | --- |
 * | 规则 | `companion/CompanionHunger` / `CompanionCommand` / `CompanionRoam` / `CompanionPilot` | 纯函数，JVM 全测 |
 * | 实体 | `companion/adapter/HummingbirdRig` / `StarNectarRig` / `PerchRig` | 只写 ECS |
 * | 编排 | **本文件** | 把命令、饥饿、航点与实体串成一条时间线 |
 *
 * 本类是**唯一写者**：`CompanionPilot` 持有位姿，本类持有"当前在做什么"，
 * 其余模块只读 [statusLine] / [message]。
 *
 * ## 坐标空间（重要）
 *
 * 入参 `eyeM` / `forward` 与房间水平面都必须是**内容空间**（实体所在的空间）。
 * 换算只在组合根做一次（`StageToContentFrame`），本类内部一律不换 ——
 * 这与 `coordinate-space.mdc` 的"三问定一次换算"同口径。
 *
 * ## 本轮已做 / 未做（不要当成"全做了"）
 *
 * | 需求 | 状态 |
 * | --- | --- |
 * | 饥饿值 100 / −3 每分钟 / 分档 | ✅ 纯函数 + 每帧衰减 |
 * | 指令「过来 / 去那边 / 来吃饭 / 安静」 | ✅ 文本解析 + 行为分支（去那边按注视落点） |
 * | 航点自发巡视 + 栖杆休息 | ✅ 分段变高度，房间网格绕行，星图桌和舱门栖停 |
 * | 天星花蜜：生成 / 吃 / 抽干只剩茎 | ✅ 200 点花蜜，吃完隐藏花瓣 + 花蕊 |
 * | 花 / 栖杆的召唤落点 | ✅ 浮空落在平板旁边、与平板同高（`placement/StoreDeployAnchor`）；无平板帧时才吸附水平面 |
 * | 玩家手势（手背 / 掌心 / 食指） | ✅ 「过来」后 20 s 窗口内落手 / 绕指（`companion/CompanionHand.kt`） |
 * | 叫声 / 振翅音效 | ✅ 程序化合成的六条素材（`tools/asset/make_companion_sounds.py`），两个空间音源：振翅挂鸟背、鸟鸣挂鸟头 |
 * | 气泡文本 | ✅ 只说**鸟自己的一句话**（`companion/CompanionUtterance`），每条必配一条鸟鸣；不回显玩家指令 |
 * | AI 通道 | ❌ 下一阶段（ADR-0032） |
 * | STT 语音输入 | ✅ 两条通道可切：默认 PICO PPS（`PpsSpeechInput`），备选系统 `SpeechRecognizer`（`SystemSpeechInput`；该机 Qualcomm 服务实测必失败）；`bird mic engine pps/system` 切换 |
 * | 栖杆玩家抓放 | 自锁抓握，松手保留预览位姿 |
 *
 * @param surfacesProvider 当前房间水平面（内容空间）；组合根每帧给最新一份
 */
class CompanionSystem private constructor(
    /** 应用上下文：只给 [CompanionAudio] 读 `res/raw` 与写缓存目录用（不持有 Activity）。 */
    private val context: Context,
    private val petName: () -> String,
    private val surfacesProvider: () -> List<HorizontalSurface>,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val room = CompanionRoom(scope, CompanionAirspace())
    private val pilot = CompanionPilot(CompanionMode.OFF).apply { airspace = room.space }
    private var fixtureSeconds = 0f
    private var lastRoamPoint: Vec3? = null
    private var roamLeg = 0
    private var visitingFixture = false
    private var lastFixture: Vec3? = null

    internal fun observeRoom(
        scan: RoomScan?, meshes: List<RoomMesh>, table: FurnitureGrabPort, door: FurnitureGrabPort,
        tablet: () -> GrabShell.Box?,
    ) {
        val space = room.space
        space.room = scan
        room.update(meshes, eyeM)
        if (fixtureSeconds <= 0f) {
            space.fixtures = listOfNotNull(table.shell, door.shell, tablet())
            fixtureSeconds = .12f
        }
    }

    private var content: SpatialViewContent? = null
    private var bird: HummingbirdRig? = null
    private val flowerPlacement = FlowerPlacement()
    private var nectar: StarNectarRig? = null
    private var perch: PerchRig? = null

    /** 两件道具的抓握端口（首次 [propGrabPorts] 时建；随本对象同生共死）。 */
    private var propPorts: List<FurnitureGrabPort>? = null

    // 预热对象不参与指令、抓握、饥饿或动画，召唤成功后才转为在场对象。
    private var standbyBird: HummingbirdRig? = null
    private var standbyPerch: PerchRig? = null
    private val releaseStandby = RenderReserve.onTrim {
        standbyBird?.dispose()
        standbyBird = null
        standbyPerch?.dispose()
        standbyPerch = null
        if (!birdRequested) {
            bird?.dispose()
            bird = null
        }
    }
    private var birdLoading = false
    private var perchLoading = false
    private var birdRequested = false

    /** 饥饿值（唯一写者是本类）。 */
    private var hungerState = CompanionHunger()

    /** 当前这朵花的剩余花蜜；没有花时也是"满的"，但 [nectar] 为 `null` 表示不存在。 */
    private var nectarState = StarNectar()

    /** 最后一次 `advance` 的观察者位姿（内容空间）；[say] 与"没有平板帧"时的兜底要用。 */
    private var eyeM: Vec3 = Vec3.ZERO
    private var forward: Vec3 = Vec3.FORWARD

    /**
     * 平板摆放帧的提供者（组合根在装配后注入，见 [bindTabletFrame]）。
     *
     * 默认 `{ null }`：花 / 栖杆退回"眼位 + 吸附水平面"的旧口径。产品路径不依赖这个默认值 ——
     * 商城就在平板上，走到这里时平板背板一定在。
     */
    private var tabletFrameProvider: () -> TabletDeployFrame? = { null }

    /** 当前任务（时间线的唯一状态）。 */
    private val clock = CompanionTaskClock()
    private val task get() = clock.phase

    /** 当前任务已进行的秒数（等待 / 播采蜜动画）。 */
    private val taskSeconds get() = clock.seconds

    /** 自发巡视的倒计时（秒）。 */
    private var roamCountdown = CompanionSpec.ROAM_INTERVAL_MAX_SECONDS

    /** 航点序号（种子的一部分，确定）。 */
    private var roamIndex = 0

    /** 巡视种子（召唤时刻）；同一次召唤内航点序列固定。 */
    private var roamSeed = 0L

    /** 「来吃饭」重试冷却（秒）。 */
    private var eatCooldown = 0f

    /** 静音剩余秒数（「安静」的 60 分钟）。 */
    private var quietSeconds by clock::quietSeconds

    /** 本次召唤后是否已经"落过杆"（避免空闲时每帧重新起飞）。 */
    private var perchedSinceSummon = false

    /** 最近一条要显示给玩家的气泡文本（`null` = 没有）。 */
    var message: String? = null
        private set

    /** 气泡剩余显示秒数（`message != null` 时 > 0；到 0 自动关，需求「超过 10 秒关闭」）。 */
    private var messageSeconds = 0f

    /** 文本气泡实体（嘴替）。`null` = 还没 bindContent 或建失败（不显示，不影响其它行为）。 */
    private var bubble: CompanionBubble? = null

    /**
     * 声音通道（振翅 + 鸟鸣；两个空间音源挂在鸟身）。
     *
     * 构造时只建对象：`res/raw` 的读取、音源实体的创建都推迟到第一次真正要响的时候，
     * 所以"没召唤蜂鸟"的房间一点音频成本都没有。
     */
    private val voice: CompanionAudio = CompanionAudio.create(context)

    /**
     * **语音输入**（默认 PICO PPS；可切到系统 `RecognitionService`）。
     *
     * 场景绑定后可询问教程，动作另按在场状态过滤。
     * [dispose] → [CompanionSpeechInput.stop]。调试可用 `bird mic on|off` 单独控制，
     * 通道用 `bird mic engine pps|system` 切换（默认 PPS 的依据见 [SpeechEngineSwitch] 的类注释）。
     *
     * 最终文本走 [say] —— 与 `bird say` 同一条解析器，所以"真机听得懂、模拟器里调不出来"
     * 这件事不会再出现（两条来源都在同一张词表上）。
     */
    private val speech = SpeechEngineSwitch(context, ::onSpeechEvent)

    /** 最近一条局部识别文本（同一句会重复上报，只在变化时打日志）。 */
    private var lastPartialSpeech: String = ""

    /**
     * 距上一次鸟鸣的秒数（限频用；[CompanionVoice.ambientChirp] 按饥饿分档给它不同的门槛）。
     *
     * 初值取得比任何门槛都大：召唤后第一帧就该能叫一声，而不是等满 60 s。
     */
    private var chirpClock = CompanionVoice.HAPPY_CHIRP_GAP_SECONDS

    /** 本帧可用的玩家手势（内容空间）；由组合根每帧喂进来，`null` = 这一帧没有有效手势。 */
    private var handTarget: CompanionHandTarget? = null

    private val handWaitSeconds get() = clock.handRemaining
    private val escort = CompanionEscort()
    private var orbitRadians = 0f

    /**
     * 「只叫了名字、没给指令」后还要补叫几声（需求 2026-12-14：两声表示疑惑）。
     *
     * 不在 [say] 里连调两次 `chirp`：两个音源共享同一条播放通道，同帧连发会糊成一声。
     * 所以第一声当帧响、第二声由 [advance] 按 [CompanionSpec.CONFUSED_CHIRP_GAP_SECONDS] 补。
     */
    private var confusedChirpsRemaining = 0

    /** 下一声疑惑鸣叫的倒计时（秒）；`<= 0` 且 [confusedChirpsRemaining] > 0 时补一声。 */
    private var confusedChirpDelaySeconds = 0f

    /** 最近一次摆位的鸟身位置（米，内容空间）；只用于 `bird status` 读数与日志。 */
    private var birdPosition: Vec3 = Vec3.ZERO

    /**
     * 说一句话：**先叫一声，再画气泡**（`message` 的唯一写入口，别处不许直接赋值）。
     *
     * 口径（负责人 2026-12-11 15:2x）：**有文本必有鸟叫声**，且文本必须是鸟自己的话
     * （[CompanionUtterance] 已按类型保证"每条都带一条鸟鸣"）。
     * 所以这里不提供"只给文本"的重载 —— 想说话就必须指定一种叫法。
     *
     * 静音期（「安静」之后）直接返回：不能叫的时候也不给文本，
     * 否则屏幕上有一句话、耳朵里没声音，玩家会以为音量坏了。
     *
     * @param utterance 鸟说的那一句（文本 + 伴音）
     */
    private fun speak(utterance: CompanionUtterance) {
        if (quietSeconds > 0f) {
            Log.i(TAG_BIRD, "BIRD: 静音期内不说话（跳过 ${utterance.name}）")
            return
        }
        chirp(utterance.sound)
        message = utterance.text
        messageSeconds = CompanionBubbleText.SHOW_SECONDS
        bubble?.show(utterance.text)
        Log.i(
            TAG_BIRD,
            "BIRD: 气泡 → ${utterance.text}（伴 ${utterance.sound.key}，" +
                "${CompanionBubbleText.SHOW_SECONDS.toInt()} s）",
        )
    }

    /** 立刻清掉气泡（任务切换时用）。 */
    private fun clearMessage() {
        message = null
        messageSeconds = 0f
        bubble?.hide()
        Log.i(TAG_BIRD, "BIRD: 气泡关闭（任务切换）")
    }

    /**
     * 叫一声（事件型鸟鸣的唯一入口）。
     *
     * 「安静」期内一律不叫（需求 §c："60 分钟无其他指令则不发出鸟鸣声"）；
     * 叫成功会重置 [chirpClock]，所以紧跟一个事件之后不会马上又来一次定时鸟鸣。
     *
     * @param sound 要叫的声音（`WING_HUM` 会被忽略：它不是鸟鸣）
     */
    private fun chirp(sound: CompanionSound) {
        if (quietSeconds > 0f) {
            Log.i(TAG_BIRD, "BIRD: 静音期内跳过鸟鸣 ${sound.key}")
            return
        }
        if (sound == CompanionSound.WING_HUM) return
        chirpClock = 0f
        voice.playChirp(sound)
    }

    /**
     * 开始"只叫了名字"的疑惑回应：第一声立即响，其余按间隔补。
     *
     * 为什么分帧：同一条音源通道同帧连发两次只会听到一声（后一次覆盖前一次），
     * 而需求要的是玩家**数得清的两声**。
     */
    private fun startConfusedChirps() {
        confusedChirpsRemaining = CompanionSpec.CONFUSED_CHIRP_COUNT
        confusedChirpDelaySeconds = 0f
        // 立刻叫第一声；剩下的交给 [advanceConfusedChirps]
        advanceConfusedChirps(0f)
    }

    /**
     * 补"疑惑鸣叫"的剩余声数。
     *
     * @param dtSeconds 帧间隔（秒）；0 = 立刻补一声
     */
    private fun advanceConfusedChirps(dtSeconds: Float) {
        if (confusedChirpsRemaining <= 0) return
        confusedChirpDelaySeconds -= dtSeconds
        if (confusedChirpDelaySeconds > 0f) return
        chirp(CompanionSound.CHIRP_BORED)
        confusedChirpsRemaining--
        confusedChirpDelaySeconds = CompanionSpec.CONFUSED_CHIRP_GAP_SECONDS
    }

    /** 蜂鸟是否在场（已召唤且实体在）。 */
    val visible: Boolean get() = bird?.visible == true

    /** 是否已经被召唤（实体可能还在异步加载）。 */
    val summoned: Boolean get() = birdRequested
    internal val visibleHeadM: Vec3? get() = bird?.takeIf { birdRequested }?.headM()

    /** 场景里是否有放好的花（实体在）。 */
    val flowerPlaced: Boolean get() = nectar != null

    /** 当前任务名（调试读数）。 */
    val taskName: String get() = task.designName

    /**
     * 绑定平板摆放帧的提供者（组合根在平板背板挂上之后注入一次）。
     *
     * 商城召唤的花 / 栖杆要落在平板旁边、与平板同高（2026-12-11 负责人口径），
     * 而"平板现在在哪、朝哪"只有组合根读得到（实体变换），所以按 lambda 注入。
     *
     * @param provider 返回当前平板帧；读不到时返回 `null`
     */
    fun bindTabletFrame(provider: () -> TabletDeployFrame?) {
        tabletFrameProvider = provider
    }

    /**
     * 绑定舱内场景容器（组合根在 `bindContent` 里调；换容器会重新挂实体）。
     *
     * @param content 新的场景容器
     */
    fun bindContent(content: SpatialViewContent) {
        val perchBase = perchBaseM()
        val rotation = perchRotation()
        val changed = this.content !== content
        if (changed) {
            cancelGuide()
            releaseStandby()
            bird?.dispose()
            bird = null
            perch?.dispose()
            perch = null
            birdLoading = false
            perchLoading = false
        }
        if (this.content == null && micEnabled) speech.start()
        this.content = content
        // 气泡与鸟同一个容器：容器换了要重建（旧实体已随旧容器销毁）
        bubble?.close()
        bubble = CompanionBubble.create(content)
        // 声音的两个音源实体也属于容器：换容器时重挂（素材资源保留，不重新读盘）
        voice.bindContent(content)
        // 容器换了：如果当前还有没到时的气泡，在新实体上重新画一次
        message?.let { bubble?.show(it) }
        if (birdRequested) ensureBird()
        // 花与栖杆是"已经在世界里"的物件：容器换了要按同一位置重建
        if (changed) {
            val flowerBase = nectar?.baseM ?: flowerPlacement.pendingBaseM
            flowerPlacement.clear()
            nectar?.dispose()
            nectar = null
            if (flowerBase != null) rebuildFlower(flowerBase, content)
        }
        if (changed && perchBase != null) rebuildPerch(perchBase, rotation)
    }

    /**
     * 召唤（商城「取出」）：鸟出场，休息支架落在平板旁边第 [StoreDeploySlot.PERCH] 格。
     *
     * @param perchAnchorM 栖杆底座中心（米，内容空间）；`null` = 按平板帧算，
     *   读不到平板帧时退回"眼前偏左、吸附低于眼睛的水平面"的旧口径
     * @return 结果（`ok=false` 时世界未变，商城应回滚持有状态）
     */
    fun summon(perchAnchorM: Vec3? = null, perchRotation: FlightQuat = FlightQuat.IDENTITY): CompanionOutcome {
        if (!birdRequested) cancelGuide()
        birdRequested = true
        if (content == null) return CompanionOutcome.failure("bird：场景容器还没就绪（等下一次同步）")
        ensureBird()
        pilot.request(CompanionMode.HOVER)
        perchedSinceSummon = false
        roamSeed = System.nanoTime()
        roamCountdown = CompanionSpec.ROAM_INTERVAL_MAX_SECONDS
        // 休息支架：已经在场就不搬（玩家自己抓放过的位置优先），没有才摆到平板旁边
        clock.enter(Task.IDLE)
        if (perch == null) {
            val anchor =
                perchAnchorM
                    ?: tabletFrameProvider()?.let { StoreDeployLayout.anchorOf(it, StoreDeploySlot.PERCH) }
            if (anchor != null) rebuildPerch(anchor, perchRotation) else placeDefaultPerch()
        }
        chirp(CompanionSound.CHIRP_GREETING)
        Log.i(TAG_BIRD, "BIRD: 召唤（饥饿=${hungerState.readout()}，栖杆=${perch != null}）")
        return CompanionOutcome.success("bird：已召唤（饥饿 ${hungerState.readout()}）")
    }

    /**
     * 收起（商城「收起」）。
     *
     * @return 结果（收起总是成功：实体不在时也是"已经收起了"）
     */
    fun dismiss(): CompanionOutcome {
        birdRequested = false
        room.update(emptyList(), eyeM)
        room.space.fixtures = emptyList()
        fixtureSeconds = 0f
        clearPerch()
        pilot.request(CompanionMode.OFF)
        pilot.clearDestination()
        clock.enter(Task.IDLE)
        escort.reset()
        bird?.setVisible(false)
        bubble?.hide()
        clearMessage()
        // 收起后不留一个"空中还在嗡嗡"的音源
        voice.setWingHum(false)
        confusedChirpsRemaining = 0
        cancelGuide()
        Log.i(TAG_BIRD, "BIRD: 已收起（饥饿=${hungerState.readout()}）")
        return CompanionOutcome.success("bird：已收起")
    }

    /**
     * 使用一朵「天星花蜜」（商城「使用」）：**浮空落在平板旁边第 [StoreDeploySlot.FLOWER] 格**。
     *
     * 旧的立刻销毁（同一时刻只有一朵）。
     *
     * ## 为什么是"浮空 + 平板旁边"（2026-12-11 负责人修正）
     *
     * 旧实现把花吸附到"眼前 1 m 内低于眼睛的最近水平面"：玩家正看着平板时，
     * 那朵花落在 `y = 0.39 m` 的地板上，屏幕写着"已放到眼前的平面上"，画面里却什么都没有
     * （负责人原话：「天星花蜜从商城取用的时候，没有出现在平板附近」）。
     *
     * 现在落点由 [tabletFrameProvider] 给出的平板帧算（[StoreDeployLayout.anchorOf]）：
     * 与平板同高、横向落在屏幕右手边外沿，底面恒水平。**不吸附任何房间平面** ——
     * 采食早已不要求花放平（设计 §14.2），浮空的花鸟照样飞到上方悬停采蜜。
     *
     * @param anchorM 落点（花盆底面中心，米，内容空间）；由组合根按平板帧算好
     * @return 结果（`ok=false` 时没有放花，商城不该扣数量）
     */
    fun useFlower(anchorM: Vec3): CompanionOutcome {
        val container = content ?: return CompanionOutcome.failure("nectar：场景容器还没就绪")
        return spawnFlower(anchorM, container, source = "平板旁")
    }

    /**
     * 使用一朵「天星花蜜」（调试 `bird flower`）：优先按平板帧放，没有平板时退回旧口径。
     *
     * 产品路径（商城）走 [useFlower] 的显式落点重载 —— 调试入口不能比产品路径更宽松，
     * 这里只是"组合根没注入平板帧"时的兜底（例如平板背板还没挂上）。
     *
     * @return 结果（`ok=false` 时没有放花）
     */
    fun useFlower(): CompanionOutcome {
        val frame = tabletFrameProvider()
        if (frame != null) {
            return useFlower(StoreDeployLayout.anchorOf(frame, StoreDeploySlot.FLOWER))
        }
        val container = content ?: return CompanionOutcome.failure("nectar：场景容器还没就绪")
        val surfaces = placeableSurfaces()
        val horizontal = Vec3(forward.x, 0f, forward.z)
        val direction = if (horizontal.lengthSquared() < 1e-6f) Vec3.FORWARD else horizontal.normalized()
        val wanted = eyeM + direction * CompanionSpec.FLOWER_SPAWN_FORWARD_M
        val snapped =
            CompanionRoam.snapBelowEye(
                wanted,
                eyeM,
                surfaces,
                CompanionSpec.FLOWER_EDGE_MARGIN_M,
            )
                ?: return CompanionOutcome.failure(
                    "nectar：没有平板帧，且眼前 ${CompanionSpec.FLOWER_SPAWN_FORWARD_M} m 内没有低于眼睛的可放花平面",
                )
        return spawnFlower(snapped, container, source = "眼位兜底（吸附水平面）")
    }

    /**
     * 真正的生成：销毁旧花 → 建新的 → 记日志。
     *
     * @param baseM 花盆底面中心（米，内容空间）
     * @param container 场景容器
     * @param source 日志里的来源标签（"平板旁" / "眼位兜底"），用来区分两条路径
     */
    private fun spawnFlower(baseM: Vec3, container: SpatialViewContent, source: String): CompanionOutcome {
        nectar?.dispose()
        nectar = null
        nectarState = StarNectar()
        rebuildFlower(baseM, container)
        Log.i(TAG_BIRD, "BIRD: 天星花蜜已取出 @ (${fmt(baseM)}) 来源=$source 浮空=是，旧花已销毁")
        return CompanionOutcome.success("nectar：已取出（花蜜 ${nectarState.readout()}）")
    }

    /**
     * 销毁当前这朵花（调试 / 收起用）。
     *
     * @return 一行读数
     */
    fun clearFlower(): String {
        if (nectar == null && flowerPlacement.pendingBaseM == null) return "nectar：当前没有花"
        flowerPlacement.clear()
        nectar?.dispose()
        nectar = null
        nectarState = StarNectar()
        return "nectar：已销毁"
    }

    // ---- 两件道具的抓放（栖杆 / 花，需求 2026-12-11 第 5、8 条） -------------
    //
    // 抓握状态机与 3 s 计时全在 `tablet/CabinFurnitureGrab`；本类只提供三件事：
    // ① 读当前位姿（给抓握判定与壳用）；② 拖动期间只写实体变换（预览）；③ 松手时提交位姿。
    // 单一写者仍是本类 —— 宿主的眼位、房间水平面、鸟的任务状态都只有这里拿得到。

    /** 栖杆底座（内容空间米）；`null` = 还没有栖杆。 */
    fun perchBaseM(): Vec3? = perch?.baseM ?: pendingPerch?.first

    /** 栖杆偏航（弧度，绕 +Y）；没有栖杆时为 `0`。 */
    fun perchRotation(): FlightQuat = perch?.rotation ?: pendingPerch?.second ?: FlightQuat.IDENTITY

    /** 花盆底面中心（内容空间米）；`null` = 场景里没有花。 */
    fun nectarBaseM(): Vec3? = nectar?.baseM

    /**
     * 拖动预览：把栖杆挪到 [baseM]（**不吸附、不结算**）。
     *
     * 拖动期间只许写实体变换：60 Hz 都走一次吸附会让杆在桌沿来回跳，玩家看到"杆在抖"。
     *
     * @param baseM 杆底座中心（内容空间米）
     * @param rotation 杆在内容空间中的朝向
     */
    fun previewPerch(baseM: Vec3, rotation: FlightQuat) {
        perch?.moveTo(baseM, rotation)
    }

    /**
     * 拖动预览：把花挪到 [baseM]（**不吸附**；松手那一帧才吸附）。
     *
     * @param baseM 花盆底面中心（内容空间米）
     */
    fun previewNectar(baseM: Vec3) {
        nectar?.moveTo(baseM)
    }

    /** 自锁抓握松手时直接提交预览位姿。花盆的贴面规则独立处理。 */
    fun placePerch(baseM: Vec3, rotation: FlightQuat): Boolean {
        val rig = perch ?: return false
        rig.moveTo(baseM, rotation)
        Log.i(TAG_BIRD, "BIRD: 栖杆落位 ${fmt(baseM)}")
        if (bird != null && (task == Task.IDLE || task == Task.PERCH_FLY || task == Task.PERCH_REST)) {
            perchedSinceSummon = true
            startPerchFlight()
            Log.i(TAG_BIRD, "BIRD: 栖杆挪位 → 重新飞向新栖位 ${fmt(rig.perchPointM())}")
        }
        return true
    }

    /**
     * 花落位：先吸附到低于眼睛的水平面，再按吸附结果记一行读数。
     *
     * 需求第 8 条："放置时自动将底部吸附到水平 mesh 上"。
     * 吸附失败（玩家把花停在半空 / 桌面之外）**不拒绝放置**：花留在玩家放下的位置，
     * 记 `放平=否` 供取证。**它不再是采食门控**（2026-12-11 14:0x 需求修正：
     * 取消「花姿态不对就吃不到」，鸟总是可以来吸花蜜）。
     *
     * 姿态：本方法只调 [StarNectarRig.moveTo]（只写位置），花的朝向永远保持平放。
     *
     * @param baseM 玩家放下的花盆底面中心（内容空间米）
     * @return `true` = 花真的挪了位置
     */
    fun placeNectar(baseM: Vec3): Boolean {
        val rig = nectar ?: return false
        val surfaces = placeableSurfaces()
        val snapped =
            CompanionRoam.snapBelowEye(baseM, eyeM, surfaces, CompanionSpec.FLOWER_EDGE_MARGIN_M)
        val landing = snapped ?: baseM
        rig.moveTo(landing)
        val flat = CompanionRoam.isFlatOnSurface(rig.baseM, surfaces)
        Log.i(
            TAG_BIRD,
            "BIRD: 花落位 ${fmt(landing)} 吸附=${if (snapped != null) "是" else "否"} 放平=$flat" +
                "（姿态恒平放；放平与否不影响采食）",
        )
        // 鸟正在飞过去 / 正在吃这朵花：花被搬走，这一段就没有意义了，退回眼前悬停
        if (task == Task.EAT_FLY || task == Task.EATING) {
            cancelTask()
            pilot.request(CompanionMode.HOVER)
            speak(CompanionUtterance.FLOWER_MOVED)
            Log.i(TAG_BIRD, "BIRD: 采蜜途中花被挪位，退回悬停")
        }
        return true
    }

    /**
     * 两件道具的抓握端口（栖杆 / 花），由组合根登记进 `CabinFurnitureGrab`。
     *
     * 为什么由本类提供而不是组合根自己 new：端口要读的全部状态（位姿、吸附面、眼位、
     * 鸟的任务）都是本类的私有字段，暴露成接口比在本类里返回端口更贵
     * （`modular-decoupling.mdc`：组合根最多只加一次调用）。
     *
     * @return 端口表（顺序 = `GrabCatalog` 的登记序；**不是**选中优先级 ——
     *   同一帧多件重叠时由 `GrabPartPriority` 决定，即时部位优先）
     */
    fun propGrabPorts(): List<FurnitureGrabPort> =
        propPorts ?: listOf(PerchGrabPort(this), NectarGrabPort(this)).also { propPorts = it }

    /**
     * 玩家说了一句话（STT 最终文本 / 调试文本注入）。
     *
     * @param text 原文（可带「啾啾，过来」这类前缀与标点）
     * @return 一行读数（调试回执；**不是**气泡内容 —— 气泡只说鸟自己的话，见 `CompanionUtterance`）
     */
    fun say(text: String): String {
        val started = System.nanoTime()
        val request = CompanionCommand.route(text, birdRequested, bird != null, petName())
        Log.d(TAG_BIRD, "BIRD: route=${request.javaClass.simpleName} us=${(System.nanoTime() - started) / 1000}")
        val parsed = when (request) {
            CompanionCommand.Request.Ignore -> return "bird：未呼叫"
            CompanionCommand.Request.Inactive -> return "bird：收起中，忽略动作"
            CompanionCommand.Request.NameOnly -> {
                cancelGuide()
                startConfusedChirps()
                return "bird：只叫了名字，没有指令（疑惑鸣叫 ${CompanionSpec.CONFUSED_CHIRP_COUNT} 声）"
            }
            is CompanionCommand.Request.Question -> return requestGuide(request.body, text.trimEnd().lastOrNull() in listOf('？', '?'))
            is CompanionCommand.Request.Action -> request.parsed
        }
        if (clock.renew(parsed.intent)) {
            Log.i(TAG_BIRD, "BIRD: 重复指令=${parsed.intent.designName} 保持=${task.designName}")
            return "bird：${parsed.intent.designName}（继续当前动作）"
        }
        cancelGuide()
        // 任何有效命令都打断静音（需求：直到被新命令打断）
        quietSeconds = 0f
        when (parsed.intent) {
            CompanionCommand.Intent.COME -> {
                if (bird == null) return "bird：还没召唤"
                perchedSinceSummon = true
                clock.enter(Task.COME_WAIT)
                orbitRadians = 0f
                // 需求：伴飞、落手、绕指共用 20 秒
                escort.reset()
                speak(CompanionUtterance.COME)
                Log.i(TAG_BIRD, "BIRD: 指令=过来")
                return "bird：过来（身边伴飞，等手势 ${CompanionSpec.HAND_SEEK_TIMEOUT_SECONDS.toInt()} s）"
            }
            CompanionCommand.Intent.GO_THERE -> {
                if (bird == null) return "bird：还没召唤"
                val surfaces = placeableSurfaces()
                val target =
                    CompanionRoam.gazeOnSurface(
                        eyeM = eyeM,
                        forward = forward,
                        surfaces = surfaces,
                        marginM = 0.2f,
                    )
                        ?: run {
                            speak(CompanionUtterance.NO_LANDING)
                            return "bird：视线上没有可落的水平面（平视 / 抬头时没有落点）"
                        }
                clock.enter(Task.GO_THERE)
                perchedSinceSummon = true
                pilot.flyTo(target, landing = true, lookAtM = eyeM)
                speak(CompanionUtterance.GO_THERE)
                Log.i(TAG_BIRD, "BIRD: 指令=去那边 → (${fmt(target)})")
                return "bird：去那边 → (${fmt(target)})"
            }
            CompanionCommand.Intent.EAT -> return startEating(manual = true)
            CompanionCommand.Intent.GO_BACK -> {
                if (bird == null) return "bird：还没召唤"
                val rig = perch
                if (rig == null) {
                    // 没有支架就不空飞（同「没看到花」的口径）：说明原因，等玩家取出栖杆。
                    speak(CompanionUtterance.NO_PERCH)
                    Log.i(TAG_BIRD, "BIRD: 指令=回去，但场景里没有休息支架")
                    return "bird：回去 —— 没有休息支架（先在商城取出栖杆）"
                }
                perchedSinceSummon = true
                startPerchFlight()
                speak(CompanionUtterance.GO_BACK)
                Log.i(TAG_BIRD, "BIRD: 指令=回去 → 休息支架(${fmt(rig.baseM)})")
                return "bird：回去（飞回休息支架）"
            }
            CompanionCommand.Intent.QUIET -> {
                // 先说完这一句（含那一声叫），再进静音期 —— 反过来的话 `speak` 会拦掉它，
                // 玩家点「安静」就什么反馈都没有了。
                speak(CompanionUtterance.QUIET_ACK)
                quietSeconds = CompanionCommand.QUIET_SECONDS
                Log.i(TAG_BIRD, "BIRD: 指令=安静（${CompanionCommand.QUIET_SECONDS.toInt()} s）")
                return "bird：安静 ${(CompanionCommand.QUIET_SECONDS / 60f).toInt()} 分钟"
            }
        }
    }

    private var micEnabled = true
    private var guideJob: Job? = null
    private var guideSpeaking = false
    private val guide = scope.async(Dispatchers.Default) {
        context.assets.open("guide/answers.txt").bufferedReader().use { CompanionGuide(it.readLines()) }
    }

    private val cards = scope.async(Dispatchers.IO) {
        context.assets.open("guide/astronomy.json").bufferedReader().use { AstronomyWindow.read(it.readText()) }
    }
    private var cardNavigator: com.pico.spatial.ui.platform.containers.SpatialNavigator? = null
    private var lockedName: () -> Pair<String, String>? = { null }

    private var skyReading: (SkyQuestion) -> SkyQuestion.Result? = { null }

    fun bindAstronomy(
        navigator: com.pico.spatial.ui.platform.containers.SpatialNavigator,
        target: () -> Pair<String, String>?,
        reading: (SkyQuestion) -> SkyQuestion.Result?,
    ) {
        skyReading = reading
        cardNavigator = navigator
        lockedName = target
    }

    private var lookAtObject: () -> String? = { null }
    private var explain: (CompanionGuide.Answer) -> Boolean = { false }
    private var interruptLesson: () -> Unit = {}

    internal fun bindLessons(
        focus: () -> String?, show: (CompanionGuide.Answer) -> Boolean, interrupt: () -> Unit,
    ) {
        lookAtObject = focus
        explain = show
        interruptLesson = interrupt
    }

    internal val answering get() = guideJob?.isActive == true

    private fun cancelGuide() {
        interruptLesson()
        guideJob?.cancel()
        guideJob = null
        guideSpeaking = false
    }

    /** 座舱课程与问答复用音源及静音规则，有面板时不再叠加气泡。 */
    internal suspend fun speakLesson(id: String, requested: Boolean): Boolean {
        return try {
            playGuideClip(if (requested) "guide" else "tutorial", id, null)
        } finally {
            guideSpeaking = false
        }
    }

    private suspend fun playGuideClip(directory: String, id: String, caption: String?): Boolean {
        val file = withContext(Dispatchers.IO) {
            val target = File(context.cacheDir, "${directory}-$id.wav")
            // 同一问题连续到达时，已取消的后台拷贝不能覆盖正在播放的文件。
            val tmp = File.createTempFile("guide", ".wav", context.cacheDir)
            try {
                context.assets.open("$directory/$id.wav").use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                }
                check(tmp.renameTo(target))
            } finally {
                tmp.delete()
            }
            target
        }
        val head = bird?.takeIf { birdRequested }?.headM()
        if (head != null && quietSeconds > 0f) return false
        guideSpeaking = true
        Log.i(TAG_BIRD, "BIRD-GUIDE: ${id} route=${if (head == null) "global" else "head"}")
        withTimeout(12_000) {
            if (head == null) {
                val player = MediaPlayer()
                try {
                    player.setDataSource(file.absolutePath)
                    player.setVolume(1f, 1f)
                    val done = kotlinx.coroutines.CompletableDeferred<Unit>()
                    player.setOnCompletionListener { done.complete(Unit) }
                    player.setOnErrorListener { _, what, extra ->
                        done.completeExceptionally(IllegalStateException("MediaPlayer $what/$extra"))
                        true
                    }
                    player.setOnPreparedListener {
                        if (done.isActive) runCatching { it.start() }.onFailure(done::completeExceptionally)
                    }
                    player.prepareAsync()
                    try { done.await() } finally { done.cancel() }
                } finally {
                    player.release()
                }
            } else {
                if (caption != null) {
                    message = caption
                    messageSeconds = CompanionBubbleText.SHOW_SECONDS
                    bubble?.show(caption)
                }
                try {
                    val player = voice.playGuide(file, head)
                    do { delay(80) } while (!player.isCompleted())
                } finally {
                    voice.stopGuide()
                }
            }
        }
        Log.i(TAG_BIRD, "BIRD-GUIDE: 播完 ${id}")
        return true
    }

    /** 预录台词不包含唤醒词。新呼叫可打断上一条播报。 */
    private fun requestGuide(body: String, explicitQuestion: Boolean): String {
        if (body.isBlank()) return "bird：未处理"
        cancelGuide()
        // 在发问帧取样。等候索引或读盘时，眼睛可能已经移开。
        val focus = if (ObjectQuestion.matches(body)) runCatching(lookAtObject)
            .onFailure { Log.w(TAG_BIRD, "BIRD: 视线对象查询失败", it) }.getOrNull() else null
        guideJob = scope.launch {
            var pendingCard: AstronomyCard? = null
            try {
                val target = lockedName()
                val library = guide.await()
                val started = System.nanoTime()
                val objectAnswer = ObjectQuestion.answerId(body, focus, target != null)
                val question = if (objectAnswer == null) SkyQuestion.parse(body) else null
                val reading = question?.let(skyReading)
                val daily = library.conversation(body)
                val topic = when {
                    objectAnswer != null -> null
                    question != null -> reading?.name
                    daily != null -> null
                    else -> AstronomyCard.subject(body, target?.first)
                }
                val classifyNs = System.nanoTime() - started
                val card = withContext(Dispatchers.IO) {
                    if (topic.isNullOrBlank()) return@withContext null
                    fun local(name: String) = LocalAstronomy.lookup(context, name)
                    val exact = local(topic) ?: cards.await().firstOrNull { topic in it.names }
                    if (reading != null) {
                        val info = exact ?: local(reading.kind) ?: cards.await().firstOrNull { reading.kind in it.names }
                        val hierarchy = reading.hierarchy.takeIf { it.isNotBlank() && it != reading.name }
                        if (exact != null) {
                            return@withContext if (reading.clip == "chatlocation" && hierarchy != null)
                                exact.copy(body = "$hierarchy\n\n" + exact.body) else exact
                        }
                        val intro = listOfNotNull(hierarchy, info?.body).joinToString("\n\n")
                        return@withContext info?.copy(names = listOf(reading.name), kind = reading.kind, body = intro)
                            ?: AstronomyCard(listOf(reading.name), reading.kind, intro, "", "", "", "星表")
                    }
                    exact
                        ?: target?.takeIf { AstronomyCard.subject(body, null) == null }?.let { (name, kind) ->
                            val type = local(kind) ?: cards.await().firstOrNull { kind in it.names }
                            type?.copy(names = listOf(name), kind = kind)
                        }
                }
                if (card != null && question == null) {
                    AstronomyWindow.show(card, checkNotNull(cardNavigator))
                    return@launch
                }
                pendingCard = card
                val selected = withContext(Dispatchers.Default) {
                    val lookupStart = System.nanoTime()
                    val result = if (objectAnswer != null) library.byId(objectAnswer)
                    else if (question != null) library.byId(reading?.clip ?: "chatnotarget")
                    else daily ?: library.afterConversationMiss(body, target != null, explicitQuestion)
                    Log.d(TAG_BIRD, "BIRD: answer=${result?.id} sky=${question?.mode} us=${(classifyNs + System.nanoTime() - lookupStart) / 1000}")
                    result
                } ?: return@launch
                val answer = library.personalize(selected, petName())
                if (!answer.id.startsWith("chat") && answer.id != "astronomy" && explain(answer)) return@launch
                playGuideClip("guide", answer.id, answer.text)
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                Log.w(TAG_BIRD, "BIRD-GUIDE: 播放超时")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG_BIRD, "BIRD-GUIDE: 回答失败", e)
            } finally {
                if (guideJob === coroutineContext[Job]) guideSpeaking = false
                val navigator = cardNavigator
                if (isActive && pendingCard != null && navigator != null) {
                    runCatching { AstronomyWindow.show(pendingCard, navigator) }
                        .onFailure { Log.w(TAG_BIRD, "BIRD-CARD: 打开失败", it) }
                }
            }
        }
        return "bird：已提交教程检索"
    }

    /**
     * 语音事件（主线程）：只有最终文本驱动行为。
     *
     * | 事件 | 处理 |
     * | --- | --- |
     * | 就绪 | 只打日志（含实际生效的识别服务） |
     * | 局部 | 只在文本变化时打一行（**不**喂解析器：半句话解析不出命令） |
     * | 最终 | 走 [say]（与 `bird say` 同一条解析器），把回执写进日志 |
     * | 失败 | 只打日志；降级行为由 `SystemSpeechInput` 自己负责（重开 / 停麦） |
     *
     * @param event 识别器上报的事件（主线程）
     */
    private fun onSpeechEvent(event: CompanionSpeechEvent) {
        if (!micEnabled) return
        when (event) {
            is CompanionSpeechEvent.Ready ->
                Log.i(TAG_BIRD, "BIRD-STT: 就绪（服务=${event.provider}）")
            is CompanionSpeechEvent.Partial -> {
                if (event.text == lastPartialSpeech) return
                lastPartialSpeech = event.text
                Log.i(TAG_BIRD, "BIRD-STT: 局部「${event.text}」")
            }
            is CompanionSpeechEvent.Final -> {
                Log.i(TAG_BIRD, "BIRD-STT: 最终「${event.text}」")
                // 回调已在主线程（`SystemSpeechInput` 保证），`say` 会改实体与飞行目标，
                // 所以这里不另起线程；回执写日志供真机取证。
                val outcome = say(event.text)
                Log.i(TAG_BIRD, "BIRD-STT: 解析 → $outcome")
            }
            is CompanionSpeechEvent.Failure ->
                Log.w(TAG_BIRD, "BIRD-STT: 失败 ${event.code} — ${event.message}")
        }
    }

    /**
     * 调试指令（`bird <动作>`）的唯一执行体。
     *
     * 动作：`summon` / `off` / `status` / `say <文本>` / `flower` / `flower off` /
     * `perch` / `hunger <值>` / `snd <键>` / `bloom [on|off]` / `mic [on|off|engine <通道>]`。
     *
     * @param argument 动作与参数（小写空格分隔）
     * @return 一行读数
     */
    fun debug(argument: String): String {
        val parts = argument.trim().split(Regex("\\s+"), limit = 2)
        val action = parts.getOrNull(0)?.lowercase(Locale.US).orEmpty()
        val rest = parts.getOrNull(1)?.trim().orEmpty()
        return when (action) {
            "", "status" -> statusLine()
            "summon" -> summon().line
            "off" -> dismiss().line
            "say" -> if (rest.isEmpty()) "bird：say 后面要跟一句话" else say(rest)
            "mic" ->
                when {
                    rest.isBlank() -> speech.statusLine()
                    rest.equals("status", ignoreCase = true) -> speech.statusLine()
                    rest.equals("on", ignoreCase = true) -> {
                        micEnabled = true
                        speech.start()
                        "bird：麦克风已开（${speech.statusLine()}）"
                    }
                    rest.equals("off", ignoreCase = true) -> {
                        micEnabled = false
                        speech.stop()
                        "bird：麦克风已关"
                    }
                    rest.startsWith("engine", ignoreCase = true) -> {
                        // `bird mic engine pps|system`：切换 STT 通道（选择只在 SpeechEngineSwitch 里）
                        val key = rest.removePrefix("engine").trim().removePrefix("=").trim()
                        if (key.isEmpty()) {
                            "bird：mic engine 后面要跟通道（${SpeechEngine.entries.joinToString("/") { it.key }}）"
                        } else {
                            if (SpeechEngine.byKey(key) != null) micEnabled = true
                            "bird：${speech.select(key)}"
                        }
                    }
                    else -> "bird：mic 只接受 on / off / engine <通道>（裸发读状态）"
                }
            "flower" ->
                if (rest == "off") {
                    clearFlower()
                } else {
                    useFlower().line
                }
            "perch" -> perch?.let { "bird：栖位 (${fmt(it.perchPointM())})" } ?: "bird：还没有栖杆"
            "bloom" -> {
                // 调试后门：只为截图 A/B（花瓣 / 花蕊是否真的不画了）。**不动花蜜量**，
                // 所以"抽干"仍由 `finishEating` 决定，这里只能改外观。
                // `on` 只恢复组件读数：模拟器上平台不重绘（见 `StarNectarRig.setBlooming`）。
                if (flowerPlacement.pendingBaseM != null) return "bird：天星花蜜加载中"
                val rig = nectar ?: return "bird：场景里没有天星花蜜"
                when (rest) {
                    "" -> "bird：花的状态=${bloomText(rig)}"
                    "on", "off" -> {
                        rig.setBlooming(rest == "on")
                        "bird：花的状态=${bloomText(rig)}（调试后门：不改花蜜量；on 只恢复读数）"
                    }
                    else -> "bird：bloom 只接受 on / off（裸发读状态）"
                }
            }
            "snd" -> {
                // 调试：直接放一条声音，用来验"素材能载入 / 音源能起播"（模拟器听不见也能看日志）
                val cue = CompanionSound.byKey(rest)
                if (cue == null) {
                    "bird：snd 需要声音键（${CompanionSound.entries.joinToString("/") { it.key }}）"
                } else if (cue.loop) {
                    val on = voice.setWingHum(true)
                    "bird：振翅声=${if (on) "已起播" else "起播失败（看日志）"}"
                } else {
                    val on = voice.playChirp(cue)
                    "bird：${cue.key}=${if (on) "已起播" else "起播失败（看日志）"}"
                }
            }
            "hunger" -> {
                val value = rest.toFloatOrNull()
                if (value == null) {
                    "bird：hunger 需要 0–100 的数值"
                } else {
                    hungerState = CompanionHunger(value)
                    "bird：饥饿值已设为 ${hungerState.readout()}"
                }
            }
            else -> "bird：不认识的动作为「$action」（可用 summon/off/status/say/flower/perch/hunger/snd）"
        }
    }

    /**
     * 推进一帧。
     *
     * @param dtSeconds 帧间隔（秒）；≤ 0 时只刷新缓存不推进（暂停帧）
     * @param eyeM 玩家眼睛（米，内容空间）
     * @param forward 视线前向（内容空间，不必归一）
     * @param hands 本帧手部采样（**内容空间**，右优先、左退回）；空 = 这一帧没有手。
     *   手势语义（落手 / 绕指）由本类自己判：手指阈值只有分类器一处口径，
     *   组合根不必再认识 `CompanionHandTarget`（`HostBudgetTest` 的 import 预算）。
     */
    fun advance(
        dtSeconds: Float,
        eyeM: Vec3,
        forward: Vec3,
        hands: List<HandFrame> = emptyList(),
    ) {
        this.eyeM = eyeM
        room.space.eye = eyeM
        fixtureSeconds -= dtSeconds
        this.forward = if (forward.lengthSquared() < 1e-6f) Vec3.FORWARD else forward.normalized()
        // 右优先、左退回：与舱内其它抓握同一条"主手"口径（`CabinFistKeys.grabHand`）
        handTarget =
            CompanionHandGesture.classify(hands.firstOrNull { it.side == HandSide.RIGHT })
                ?: CompanionHandGesture.classify(hands.firstOrNull { it.side == HandSide.LEFT })
        if (dtSeconds <= 0f) return
        hungerState = hungerState.decay(dtSeconds)
        if (quietSeconds > 0f) quietSeconds = (quietSeconds - dtSeconds).coerceAtLeast(0f)
        if (messageSeconds > 0f) {
            messageSeconds = (messageSeconds - dtSeconds).coerceAtLeast(0f)
            if (messageSeconds <= 0f) message = null
        }
        if (eatCooldown > 0f) eatCooldown = (eatCooldown - dtSeconds).coerceAtLeast(0f)
        advanceConfusedChirps(dtSeconds)

        val rig = bird ?: run {
            bubble?.hide()
            return
        }
        if (!birdRequested) {
            rig.setVisible(false)
            bubble?.hide()
            return
        }
        val frame = pilot.advance(dtSeconds, this.eyeM, this.forward)
        birdPosition = frame.positionM
        rig.place(frame.positionM, frame.yawRadians)
        rig.setVisible(frame.visible)
        // 气泡跟着鸟头走：鸟不在（收起 / 掉出视野）就不画
        val headM = rig.headM()
        bubble?.advance(
            headM = headM,
            eyeM = this.eyeM,
            visible = frame.visible && message != null,
        )
        clock.advance(dtSeconds)
        advanceTask(frame, dtSeconds)
        // 采蜜动画必须盖住片段选择：位姿仍在推进，但姿态是"吸食"
        val clip = if (task == Task.EATING) CompanionClip.FEEDING else frame.clip
        val rate = if (task == Task.EATING) 1f else frame.clipRate
        rig.play(clip, rate)
        advanceVoice(dtSeconds, frame, clip, rig)
    }

    /**
     * 每帧的声音：两个音源摆位 + 振翅声开关 + 定时鸟鸣。
     *
     * 三条口径（依据见 `companion/CompanionVoice.kt` 的类注释）：
     * 1. **振翅声**只在扇翅膀时响（收翅待机 / 收起 / 掉出视野时停），「安静」不影响它；
     *    音量按**耳到鸟背的距离**给：1 m 外为 0（`CompanionVoice.wingHumVolume`）；
     * 2. **定时鸟鸣**只在"闲着"的时候发（空闲 / 栖杆休息 / 巡视停留），飞向目标途中不叫 ——
     *    否则"去那边"的半路上一直在啾，听着像没听懂指令；
     * 3. 鸟不可见时一律不叫（收起 / 淡出中）。
     *
     * 注意：**没召唤蜂鸟时这里不碰振翅声**。产品路径不会在没召唤时起播它，
     * 而调试通道 `bird snd birdWingHum` 需要它留在响的状态才验得了（否则下一帧就被关掉）。
     *
     * @param dtSeconds 帧间隔（秒）
     * @param frame 本帧位姿（判"可见"用）
     * @param clip 本帧实际播的片段（收翅待机 ⇒ 停振翅声）
     * @param rig 鸟实体（取头部 / 背部挂点）
     */
    private fun advanceVoice(
        dtSeconds: Float,
        frame: CompanionFrame,
        clip: CompanionClip,
        rig: HummingbirdRig,
    ) {
        val backM = rig.backM()
        voice.advance(
            headM = rig.headM(),
            backM = backM,
            // 距离门控：耳到鸟背。1 m 外 `wingHumVolume` 返回 0（需求 2026-12-11 第 3 条）
            humVolume = CompanionVoice.wingHumVolume((backM - this.eyeM).length()),
        )
        voice.setWingHum(CompanionVoice.wingHumAudible(frame.visible && clip != CompanionClip.PERCHED))
        chirpClock += dtSeconds
        if (!frame.visible || guideSpeaking) return
        val calm = task == Task.IDLE || task == Task.PERCH_REST || task == Task.ROAM_HOLD
        if (!calm) return
        CompanionVoice.ambientChirp(
            tier = hungerState.tier,
            secondsSinceLastChirp = chirpClock,
            quiet = quietSeconds > 0f,
        )?.let { chirp(it) }
    }

    /** 一行状态（`bird status` / 日志用）。 */
    fun statusLine(): String {
        val flower =
            nectar?.let { rig ->
                val flat = CompanionRoam.isFlatOnSurface(rig.baseM, placeableSurfaces())
                "花@(${fmt(rig.baseM)} 平放=${if (flat) "是" else "否"} 状态=${bloomText(rig)}) " +
                    "花蜜=${nectarState.readout()}"
            } ?: if (flowerPlacement.pendingBaseM == null) "无花" else "花加载中"
        return "bird：在场=${visible} 位置=(${fmt(birdPosition)}) 任务=${task.designName} " +
            "饥饿=${hungerState.readout()} 静音剩=${quietSeconds.toInt()}s $flower 栖杆=${perch != null} " +
            "网格=${room.space.mesh != null} 船内栖点=${room.space.landingSites().size} 手势=${handTarget?.kind?.name ?: "无"}" +
            (if (handWaitSeconds > 0f) "（等手势剩 ${handWaitSeconds.toInt()}s）" else "") +
            " ${voice.statusLine()} ${speech.statusLine()}"
    }

    /** 花的外观状态（`bird status` 与调试回执用）。 */
    private fun bloomText(rig: StarNectarRig): String =
        if (rig.blooming) "盛开" else "凋谢（只剩茎与花托）"

    /** 释放全部实体与协程（宿主关闭时调；幂等）。 */
    val flightVoice = FlightVoice(context)

    fun dispose() {
        flightVoice.release()
        micEnabled = false
        cancelGuide()
        speech.stop()
        voice.close()
        bubble?.close()
        bubble = null
        bird?.dispose()
        bird = null
        flowerPlacement.clear()
        nectar?.dispose()
        nectar = null
        clearPerch()
        releaseStandby()
        content = null
        scope.cancel()
    }

    // ---- 时间线 -------------------------------------------------------------

    /**
     * 任务推进：到位切下一段、采蜜到点结算、自发巡视。
     *
     * 所有"下一段"都在这里决定，别处不许改 [task]（单一写者）。
     */
    private fun advanceTask(frame: CompanionFrame, dtSeconds: Float) {
        when (task) {
            Task.COME_WAIT, Task.HAND_PERCH, Task.FINGER_ORBIT -> advanceInteraction(dtSeconds)
            Task.GO_THERE -> if (frame.settled) beginHold(3f) else if (taskSeconds > 10f) startRoam()
            Task.EAT_FLY -> when {
                frame.settled -> {
                    clock.enter(Task.EATING)
                    Log.i(TAG_BIRD, "BIRD: 已落到花上，开始采蜜")
                }
                taskSeconds > CompanionSpec.EAT_TIMEOUT_SECONDS -> {
                    speak(CompanionUtterance.EAT_UNREACHABLE)
                    eatCooldown = CompanionSpec.EAT_RETRY_COOLDOWN_SECONDS
                    cancelTask()
                    pilot.request(CompanionMode.HOVER)
                    Log.w(TAG_BIRD, "BIRD: 去花超时（${CompanionSpec.EAT_TIMEOUT_SECONDS}s），回眼前悬停")
                }
            }
            Task.EATING -> if (taskSeconds >= CompanionSpec.FEED_SECONDS) finishEating()
            Task.ROAM_FLY, Task.ROAM_HOLD -> {
                // 用起飞时选定的落点复查支撑面，玩家走动不会拖着桌沿落点跑。
                val chosen = lastRoamPoint ?: birdPosition
                val moved = visitingFixture && room.space.landingSites(chosen).none { it.distanceTo(chosen) < .03f }
                when {
                    moved || task == Task.ROAM_FLY && taskSeconds > 9f -> finishRoam()
                    task == Task.ROAM_FLY && frame.settled -> beginHold(holdSecondsFor(roamIndex))
                    task == Task.ROAM_HOLD && taskSeconds >= currentHoldSeconds ->
                        if (roamLeg < 3 && !visitingFixture) flyNextLeg() else finishRoam()
                }
            }
            Task.GO_HOLD -> if (taskSeconds >= currentHoldSeconds) finishRoam()
            Task.PERCH_FLY -> if (frame.settled) {
                clock.enter(Task.PERCH_REST)
                clearMessage()
            } else if (taskSeconds >= 10f) {
                // 被新家具挡住时允许下一轮巡视重新选路。
                cancelTask()
                pilot.clearDestination()
            }
            Task.PERCH_REST -> if (taskSeconds >= CompanionSpec.PERCH_REST_SECONDS) {
                roamCountdown = CompanionSpec.ROAM_INTERVAL_MIN_SECONDS +
                    (holdSecondsFor(roamIndex) * 3f)
                clock.enter(Task.IDLE)
            }
            Task.IDLE -> advanceIdle(dtSeconds)
        }
    }

    /** 空闲时的决策：先找吃的，再巡视；栖杆休息由"巡视 / 吃完"收尾触发。 */
    private fun advanceIdle(dtSeconds: Float) {
        if (bird == null || !birdRequested) return
        // 召唤后的第一件事：落到横杆上（默认休息位）。栖杆是异步加载的，所以每帧试。
        if (!perchedSinceSummon && perch != null) {
            perchedSinceSummon = true
            startPerchFlight()
            return
        }
        if (roamCountdown > 0f) roamCountdown -= dtSeconds
        if (hungerState.seeksFood && eatCooldown <= 0f && nectarState.feedable && nectar != null) {
            startEating(manual = false)
            return
        }
        if (roamCountdown <= 0f) startRoam()
    }

    private fun advanceInteraction(dt: Float) {
        val target = handTarget
        val previous = task
        if (!clock.followHand(target?.kind, dt)) {
            startRoam()
            return
        }
        when (task) {
            Task.COME_WAIT -> {
                if (previous != task) escort.reset()
                val point = escort.next(dt, eyeM, forward)
                pilot.flyTo(point, landing = false, lookAtM = eyeM)
            }
            Task.HAND_PERCH -> if (target != null) {
                pilot.flyTo(CompanionHandGesture.landPointM(target.pointM), landing = true, lookAtM = eyeM)
            }
            Task.FINGER_ORBIT -> if (target != null) {
                orbitRadians += CompanionHandGesture.FINGER_ORBIT_RATE_RAD_PER_S * dt
                pilot.flyTo(CompanionHandGesture.orbitPointM(target.pointM, orbitRadians), false, target.pointM)
            }
            else -> Unit
        }
    }

    private fun startEating(manual: Boolean): String {
        val rig = nectar ?: run {
            speak(CompanionUtterance.NO_FLOWER)
            return "bird：场景里没有天星花蜜"
        }
        if (nectarState.depleted) {
            speak(CompanionUtterance.FLOWER_EMPTY)
            return "bird：这朵花的花蜜已经抽干"
        }
        // 2026-12-11 14:0x 需求修正：**取消**「花没放平就吃不到」这条门控。
        // 花的姿态由抓放规则保证（只改位置、恒平放，见 `FurnitureGrabPort.acceptsYaw`），
        // 采食点又是"花头上方"（跟着花走），所以只要花存在、还有蜜，鸟就应该能吃。
        if (bird == null) return "bird：还没召唤"
        if (manual) perchedSinceSummon = true
        clock.enter(Task.EAT_FLY)
        val head = rig.headM()
        pilot.flyTo(
            head + Vec3.UP * CompanionSpec.FLOWER_FEED_HOVER_UP_M,
            landing = true,
            lookAtM = head,
        )
        // 看见花蜜（玩家喊的 / 饿了自己找的同一句）：鸟自己的话 + 一声"馋"的叫。
        // 旧实现在玩家路径上回显指令原文「来吃饭」，负责人 2026-12-11 指出那是错位的。
        speak(CompanionUtterance.EAT_FOUND)
        Log.i(TAG_BIRD, "BIRD: 去花 (${fmt(head)}) 触发=${if (manual) "玩家" else "饥饿"}")
        return "bird：去花上采蜜"
    }

    /** 采蜜结算：补饥饿、扣花蜜、抽干则凋谢。 */
    private fun finishEating() {
        val rig = nectar
        val needed = CompanionHunger.MAX - hungerState.value
        val taken = nectarState.take(needed)
        hungerState = hungerState.feed(taken.given).hunger
        nectarState = taken.nectar
        if (nectarState.depleted) {
            // 抽干：只剩茎与花托（花瓣 / 花蕊两个节点关掉可见性，见 `StarNectarRig.setBlooming`）
            rig?.setBlooming(false)
        }
        // 吃完说一句 + 叫一声轻快的（需求 §e 里最自然的一个事件）
        speak(CompanionUtterance.EAT_DONE)
        eatCooldown = CompanionSpec.EAT_RETRY_COOLDOWN_SECONDS
        Log.i(
            TAG_BIRD,
            "BIRD: 采蜜完成 吃掉=${taken.given.round1()} 饥饿=${hungerState.readout()} " +
                "花蜜剩=${nectarState.readout()}",
        )
        clock.enter(Task.IDLE)
        pilot.clearDestination()
        if (perch != null) startPerchFlight() else pilot.request(CompanionMode.HOVER)
    }

    /** 每次巡视尝试两个空中航点，最后找船内物体栖停。每次尝试均推进序号。 */
    private fun startRoam() {
        roamLeg = 0
        flyNextLeg()
    }

    private fun flyNextLeg() {
        roamLeg++
        roamIndex++
        val space = room.space
        val sites = space.landingSites()
        val landing = if (roamLeg < 3) null else sites
            .sortedBy { it == lastFixture }
            .firstOrNull { it.distanceTo(eyeM) > .45f && space.via(birdPosition, it) != null }
        val point = landing ?: CompanionRoam.flightPoint(roamSeed, roamIndex, birdPosition, lastRoamPoint, space)
            ?: return finishRoam()
        visitingFixture = landing != null
        if (landing != null) lastFixture = landing
        lastRoamPoint = point
        clock.enter(Task.ROAM_FLY)
        pilot.flyTo(point, landing = visitingFixture, lookAtM = if (visitingFixture) eyeM else point + (point - birdPosition))
        Log.i(TAG_BIRD, "BIRD: 巡视航点 #$roamIndex (${fmt(point)}) 栖停=$visitingFixture 网格=${space.mesh != null}")
    }

    private fun finishRoam() {
        roamCountdown = CompanionSpec.ROAM_INTERVAL_MIN_SECONDS
        if (perch != null) startPerchFlight() else {
            cancelTask()
            pilot.clearDestination()
        }
    }

    private fun startPerchFlight() {
        val rig = perch ?: return
        clock.enter(Task.PERCH_FLY)
        pilot.flyTo(rig.perchPointM(), landing = true, lookAtM = eyeM)
    }

    /** 到一个临时航点后的停留段。 */
    private fun beginHold(seconds: Float) {
        clock.enter(if (task == Task.GO_THERE) Task.GO_HOLD else Task.ROAM_HOLD)
        currentHoldSeconds = seconds
    }

    /** 第 [index] 个航点停留多久（种子确定，1–5 s）。 */
    private fun holdSecondsFor(index: Int): Float {
        val span = CompanionSpec.WAYPOINT_HOLD_MAX_SECONDS - CompanionSpec.WAYPOINT_HOLD_MIN_SECONDS
        val unit = abs(index * 2654435761L % 1000L) / 1000f
        return CompanionSpec.WAYPOINT_HOLD_MIN_SECONDS + span * unit
    }

    /** 终止当前任务（不关实体）。 */
    private fun cancelTask() {
        clock.enter(Task.IDLE)
    }

    // ---- 实体装配 -----------------------------------------------------------

    /** 舱室可用后给首屏高清图留出时间。用户提前召唤时直接走正常路径，不等待预热。 */
    internal fun prewarm() {
        val scene = content ?: return
        scope.launch {
            delay(8_000L)
            if (content !== scene || !RenderReserve.enabled || birdRequested || bird != null) return@launch
            ensureBird()
        }
    }

    private fun ensureBird() {
        val container = content ?: return
        if (bird != null || birdLoading) return
        if (standbyBird != null) {
            if (birdRequested) {
                bird = standbyBird
                standbyBird = null
                Log.i(TAG_BIRD, "BIRD: 复用预热模型")
            }
            return
        }
        birdLoading = true
        scope.launch {
            val rig = HummingbirdRig.load(container)
            if (!isActive || container !== content) {
                rig?.dispose()
                return@launch
            }
            birdLoading = false
            when {
                rig == null -> Log.w(TAG_BIRD, "BIRD: 蜂鸟加载失败")
                birdRequested -> bird = rig
                RenderReserve.enabled -> {
                    standbyBird = rig
                    Log.i(TAG_BIRD, "BIRD: 预热就绪")
                    // 栖杆与蜂鸟串行，避免两次模型上传占用同一帧。
                    delay(2_000L)
                    if (standbyBird === rig && RenderReserve.enabled) ensurePerch()
                }
                else -> rig.dispose()
            }
        }
    }

    /** 在指定吸附点重建花实体。 */
    private fun rebuildFlower(baseM: Vec3, scene: SpatialViewContent) {
        val request = flowerPlacement.place(baseM) ?: return
        scope.launch {
            val rig = StarNectarRig.load(scene, baseM) { flowerPlacement.target(request) }
            if (!flowerPlacement.finish(request)) {
                rig?.dispose()
                return@launch
            }
            nectar = rig
            if (rig == null) Log.w(TAG_BIRD, "BIRD: 花实体加载失败")
            else if (nectarState.depleted) rig.setBlooming(false)
        }
    }

    /** 加载期间只保留最新位置。收起即撤销目标，迟到的横杆只允许进入隐藏备用区。 */
    private var pendingPerch: Pair<Vec3, FlightQuat>? = null

    private fun clearPerch() {
        pendingPerch = null
        perch?.let {
            if (RenderReserve.enabled) {
                it.setVisible(false)
                standbyPerch = it
            } else it.dispose()
        }
        perch = null
    }

    private fun rebuildPerch(baseM: Vec3, rotation: FlightQuat = perchRotation()) {
        pendingPerch = baseM to rotation
        ensurePerch()
    }

    private fun ensurePerch() {
        val scene = content ?: return
        if (perchLoading || perch != null) return
        val ready = standbyPerch
        if (ready != null) {
            val pose = pendingPerch ?: return
            ready.moveTo(pose.first, pose.second)
            ready.setVisible(true)
            perch = ready
            standbyPerch = null
            pendingPerch = null
            return
        }
        perchLoading = true
        scope.launch {
            val rig = PerchRig.load(scene, Vec3.ZERO, visible = false)
            if (!isActive || scene !== content) {
                rig?.dispose()
                return@launch
            }
            perchLoading = false
            when {
                rig == null -> {
                    pendingPerch = null
                    Log.w(TAG_BIRD, "BIRD: 栖杆实体加载失败")
                }
                pendingPerch != null || RenderReserve.enabled -> {
                    standbyPerch = rig
                    if (pendingPerch != null) ensurePerch()
                }
                else -> rig.dispose()
            }
        }
    }

    private fun placeDefaultPerch() {
        val surfaces = placeableSurfaces()
        val horizontal = Vec3(forward.x, 0f, forward.z)
        val direction = if (horizontal.lengthSquared() < 1e-6f) Vec3.FORWARD else horizontal.normalized()
        val right = Vec3.cross(direction, Vec3.UP).normalized()
        val wanted = eyeM + direction * 0.7f - right * 0.55f
        // 先按留白吸附；地板不大时留白会让整块面"放不下"，退一步不留白再试一次
        val base =
            CompanionRoam.snapBelowEye(wanted, eyeM, surfaces, marginM = 0.2f)
                ?: CompanionRoam.snapBelowEye(wanted, eyeM, surfaces, marginM = 0f)
                ?: wanted - Vec3.UP * .35f
        rebuildPerch(base)
        Log.i(TAG_BIRD, "BIRD: 默认栖杆 @ (${fmt(base)})")
    }

    /**
     * 可以放东西的水平面：**天花板不算**。
     *
     * 房间扫描只给 FLOOR / CEILING 两种（`HorizontalKind`），而"把花放天花板上"
     * 在 2026-12-11 模拟器实测里真的发生过：眼位 + 1 m 的点离天花板更近，
     * `snapToNearestSurface` 就把它吸到了 3.69 m 高的天花板上。
     */
    private fun placeableSurfaces(): List<HorizontalSurface> =
        surfacesProvider().filter { it.kind != HorizontalKind.CEILING }

    /** [beginHold] 决定的停留时长（秒）：ROAM_HOLD 段按它判定结束。 */
    private var currentHoldSeconds: Float = 3f

    companion object {

        /**
         * 建一个宠物系统（不加载任何实体、不读任何音频素材；等 [bindContent] + [summon]）。
         *
         * @param context 应用上下文（声音通道读 `res/raw` 用；不持有 Activity）
         * @param surfacesProvider 房间水平面（内容空间）
         */
        fun create(
            context: Context,
            petName: () -> String,
            surfacesProvider: () -> List<HorizontalSurface>,
        ): CompanionSystem = CompanionSystem(context, petName, surfacesProvider)
    }
}

/** 坐标读数（日志用）。 */
private fun fmt(point: Vec3): String =
    String.format(Locale.US, "%.2f, %.2f, %.2f", point.x, point.y, point.z)

/** 一位小数（采蜜量读数）。 */
private fun Float.round1(): String = String.format(Locale.US, "%.1f", this)
