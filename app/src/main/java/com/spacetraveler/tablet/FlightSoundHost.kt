package com.spacetraveler.tablet

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.sound.BodyMusicDistance
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.sound.SoundAction
import com.spacetraveler.sound.SoundDirector
import com.spacetraveler.sound.SoundFrame
import com.spacetraveler.sound.AudioListeningStage
import com.spacetraveler.sound.ShipCueChannel
import com.spacetraveler.sound.ShipCueRoute
import com.spacetraveler.sound.adapter.CuePlayer
import com.spacetraveler.sound.adapter.StarMusicRig
import com.spacetraveler.sound.adapter.EarthOpeningMusic
import com.spacetraveler.autopilot.SurfacePhase
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * **飞行音频宿主**：组合根唯一接触的音频句柄（需求 2026-12-09 第 1–9 条）。
 *
 * ## 为什么放在 `tablet` 包（而不是 `sound/adapter`）
 *
 * 它是**组合根的一半**：把"帧内读到的飞行状态"翻译成领域判定（`sound/SoundDirector`）
 * 与平台动作（`sound/adapter/` 下的实现）。放在同包有两个实际好处：
 *
 * 1. `PortholeEditorHost` 不需要为它新增 import（`HostBudgetTest` 的 import 预算）；
 * 2. 它与宿主共享"帧内时序"的心智模型（哪一帧哪个状态已经更新），比跨包更不容易错。
 *
 * 删掉音频功能 = 删掉本文件 + 组合根里的两处调用，其它模块不受影响
 * （`modular-decoupling.mdc` 的验金石）。
 *
 * ## 三层分工
 *
 * ```
 * SoundDirector（领域，纯 Kotlin，可 JVM 单测）→ 这一帧该播 / 该停哪几条音效
 * ShipCueRoute（领域，纯 Kotlin）           → 这条音效在舱内走全局、在地表走飞船空间音频
 * CuePlayer（适配，SoundPool）            → 全局音效，双扬声器、无空间衰减
 * StarMusicRig（适配，平台 PCM 流）        → 中央天体的空间音频背景音乐
 * ```
 *
 * 地表那条通道（`sound/adapter/ShipSpatialCues`）**不在本类里**：它由 `content/SurfaceStage`
 * 持有（那时舱内 Stage 已关闭）。本类只按裁决表播"舱内该播的那几条"，
 * 两条通道由 Stage 切换保证不共存。
 *
 * ## 全部失败都降级
 *
 * 音频不是飞行功能的前置条件：`SoundPool` 建不出来、平台拒绝音频流、渲染 OOM，
 * 都只记日志。**任何一条路径都不许抛到帧循环里**。
 *
 * @constructor 私有：统一走 [create]
 */
class FlightSoundHost private constructor(
    private val cues: CuePlayer?,
    private val music: StarMusicRig,
) : AutoCloseable {

    internal val opening = EarthOpeningMusic()

    fun onWarpArrival(systemId: String) {
        if (opening.active) opening.close()
        music.onArrival(systemId)
    }

    private val director = SoundDirector()

    /**
     * 绑定场景容器（组合根在 `bindContent` 时调一次）。
     *
     * @param content 场景内容容器
     */
    fun bindContent(content: SpatialViewContent) {
        runCatching { music.bindContent(content) }
            .onFailure { Log.w(TAG_FLIGHT_SOUND, "SOUND: 背景音乐绑容器失败 -> ${it.message}") }
    }

    /**
     * 抵达前预生成落点行星系的中央天体背景音乐（需求"需要在抵达目的地之前在后台提前生成"）。
     *
     * 组合根在 `preloadArrivalBodies` 里调：那时落点已定、抵达还没发生，
     * 正好是"后台先生成"的窗口（实测装载阶段有数秒）。
     *
     * @param systemId 落点行星系 id
     */
    fun prefetchArrivalMusic(systemId: String) {
        runCatching { music.prefetch(systemId) }
            .onFailure { Log.w(TAG_FLIGHT_SOUND, "SOUND: 背景音乐预生成失败 -> ${it.message}") }
    }

    /**
     * 调试入口：读中央天体背景音乐状态，并可补请求某系的预生成（`sound star [id]`）。
     *
     * @param currentSystemId 当前所在行星系（`null` = 虚空 / 跃迁途中）
     * @param requestedSystemId 要补请求的行星系 id（`null` = 只读）
     * @return 一行状态；`requestedSystemId` 与当前系不同时附一句"已请求预生成"
     */
    fun starMusicLine(currentSystemId: String?, requestedSystemId: String?): String {
        val requested =
            requestedSystemId?.let {
                prefetchArrivalMusic(it)
                it
            }
        val line = music.statusLine(currentSystemId)
        return if (requested != null && requested != currentSystemId) {
            "$line ｜已请求预生成 $requested（渲好后只在抵达该系时起播）"
        } else {
            line
        }
    }

    /**
     * 每帧推进一次。
     *
     * @param nowSeconds 单调时钟（秒）
     * @param phase 地表现场相位（起飞 / 降落判定）
     * @param tier 当前速度档位（升 / 降档判定）
     * @param forwardSpeedKmPerSecond 前进速度（km/s，取绝对值后比较阈值）
     * @param systemId 当前所在行星系；`null` = 虚空 / 跃迁途中
     * @param starDirection 中央天体此刻在天球中的方向；`null` = 本帧未知（音源保持原位）
     * @param musicBoxPlaying 天体唱片机是否正在播放（`true` ⇒ 背景音立刻减半并 30 s 内消失）
     */
    fun advance(
        nowSeconds: Double,
        phase: SurfacePhase,
        tier: ThrottleTier,
        forwardSpeedKmPerSecond: Double,
        systemId: String?,
        eyePositionM: Vec3,
        skyToRoom: FlightQuat,
        starDirection: Vec3?,
        system: PlanetarySystem?,
        ship: SystemCruiseState?,
        musicBoxPlaying: Boolean = false,
        earthDirection: Vec3? = null,
    ) {
        val actions =
            runCatching {
                director.update(
                    SoundFrame(
                        nowSeconds = nowSeconds,
                        surfacePhase = phase,
                        tier = tier,
                        forwardSpeedKmPerSecond = forwardSpeedKmPerSecond,
                        systemId = systemId,
                    ),
                )
            }
                .onFailure { Log.w(TAG_FLIGHT_SOUND, "SOUND: 状态机异常 -> ${it.message}") }
                .getOrDefault(emptyList())
        for (action in actions) {
            when (action) {
                is SoundAction.Play -> {
                    // 舱内只播裁决为 GLOBAL 的音效（`ShipCueRoute`，与地表那条空间音频通道共用一张表）。
                    // 当前八条在舱内全是 GLOBAL，这里判一次是为了让"舱内 / 地表各播什么"只有一个来源：
                    // 将来若把某条改成"舱内也不播"，改裁决表就够，不会出现"表里改了、这里照旧响"。
                    if (ShipCueRoute.channelFor(action.cue, AudioListeningStage.CABIN) == ShipCueChannel.GLOBAL) {
                        cues?.play(action.cue)
                    } else {
                        Log.i(TAG_FLIGHT_SOUND, "SOUND: ${action.cue.key} 在舱内不归全局音效（裁决表），不播")
                    }
                }
                is SoundAction.Stop -> cues?.stop(action.cue)
            }
        }
        if (opening.active) {
            val earthPositionM = earthDirection?.let { opening.emitterPosition(eyePositionM, skyToRoom.rotate(it)) }
            if (earthPositionM == null || ship == null) opening.close()
            else opening.update(earthPositionM, nowSeconds, BodyMusicDistance.earthRadii(ship), musicBoxPlaying)
            return
        }
        val radii = if (system != null && system.id == systemId && ship != null) {
            BodyMusicDistance.centralRadii(ship, system)
        } else Double.POSITIVE_INFINITY
        val starPositionM = starDirection?.let { BodyMusicDistance.emitter(eyePositionM, skyToRoom.rotate(it)) }
        runCatching { music.advance(nowSeconds, systemId, starPositionM, radii, musicBoxPlaying) }
            .onFailure { Log.w(TAG_FLIGHT_SOUND, "SOUND: 背景音乐推进失败 -> ${it.message}") }
    }

    /** 释放全部音频资源（幂等）。 */
    override fun close() {
        opening.close()
        runCatching { cues?.close() }
            .onFailure { Log.w(TAG_FLIGHT_SOUND, "SOUND: 音效释放失败 -> ${it.message}") }
        runCatching { music.close() }
            .onFailure { Log.w(TAG_FLIGHT_SOUND, "SOUND: 背景音乐释放失败 -> ${it.message}") }
    }

    companion object {

        /** 日志标签：与项目其它模块同一串。 */
        private const val TAG_FLIGHT_SOUND = "SpaceTraveler"

        /**
         * 建一个飞行音频宿主。
         *
         * 全局音效与背景音乐各自可独立失败：只有**两者都建不出来**时才返回 `null`，
         * 组合根据此整块降级（此后所有调用点判空即返回）。
         *
         * @param context 应用上下文（取 `res/raw` 素材用）
         * @return 宿主；不可用时 `null`
         */
        fun create(context: Context): FlightSoundHost? {
            val cuePlayer =
                runCatching { CuePlayer.create(context) }
                    .onFailure { Log.w(TAG_FLIGHT_SOUND, "SOUND: 全局音效初始化失败 -> ${it.message}") }
                    .getOrNull()
            Log.i(TAG_FLIGHT_SOUND, "SOUND: 飞行音频初始化 cue=${cuePlayer != null}")
            return FlightSoundHost(cuePlayer, StarMusicRig())
        }
    }
}
