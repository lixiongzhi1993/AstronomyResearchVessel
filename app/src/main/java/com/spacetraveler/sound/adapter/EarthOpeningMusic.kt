package com.spacetraveler.sound.adapter

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.spacetraveler.math.Vec3
import com.spacetraveler.sound.BodyMusicMix
import com.spacetraveler.platform.toVector3
import kotlinx.coroutines.CancellationException

/** 仅首次开场持有。原版 MP3 由构建任务随游戏打包，声音跟随地心方向。 */
internal class EarthOpeningMusic : AutoCloseable {
    private var resource: AudioResource? = null
    private var player: AudioPlayerController? = null
    private var emitter: Entity? = null
    private var container: SpatialViewContent? = null
    private var pollAt = 0L
    private val mix = BodyMusicMix()
    private var lastGain = 1f
    private var fadeInStart: Long? = null
    private var confirmed = false
    val active get() = player != null

    // BUG-0401：模拟器在 10 m 天球上即使 FIXED 也会静音。只取方位，距离增益由 BodyMusicMix 计算。
    fun emitterPosition(eyeM: Vec3, earthDirection: Vec3): Vec3 = com.spacetraveler.sound.BodyMusicDistance.emitter(eyeM, earthDirection) ?: eyeM

    suspend fun prepare() {
        try {
            resource = AudioResource.load("AgeOfWonder", "asset://opening/age_of_wonder.mp3", LoadType.FROM_ASSETS)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            Log.w("SpaceTraveler", "OPENING: 地球音乐加载失败", failure)
        }
    }

    fun play(content: SpatialViewContent, positionM: Vec3, fadeInStart: Long?) {
        val audio = resource ?: return
        if (active) return
        runCatching {
            val source = Entity()
            source.setName("EarthOpeningMusic")
            source.components.set(TransformComponent().apply { setPosition(positionM.toVector3()) })
            source.components.set(ObjectAudioComponent(volume = .75f).apply {
                distanceAttenuationMode = DistanceAttenuationMode.FIXED
            })
            container = content
            emitter = source
            content.addRoomEntity(source)
            val controller = source.playAudio(audio)
            player = controller
            controller.setLoop(false)
            this.fadeInStart = fadeInStart
            lastGain = if (fadeInStart == null) 1f else 0f
            controller.setVolume(lastGain)
            controller.play()
            pollAt = SystemClock.elapsedRealtime() + 2000
            Log.i("SpaceTraveler", "OPENING: Age of Wonder at $positionM duration=${controller.getDuration()}ms")
        }.onFailure {
            Log.w("SpaceTraveler", "OPENING: 播放失败", it)
            close()
        }
    }

    fun update(positionM: Vec3, nowSeconds: Double, radii: Double, recordPlaying: Boolean) {
        val controller = player ?: return
        val wasDucking = mix.ducking
        val now = SystemClock.elapsedRealtime()
        val source = fadeInStart?.let { 1f - launchGain(now - it) } ?: 1f
        if (source == 1f) fadeInStart = null
        val gain = mix.level(nowSeconds, radii, recordPlaying, source)
        if (!wasDucking && mix.ducking) Log.i("SpaceTraveler", "OPENING: 唱片机接管，立即减半，30s 内消失")
        if (mix.finished) {
            Log.i("SpaceTraveler", "OPENING: 音乐结束 地心距=${radii}R 唱片机接管=${mix.ducking}")
            return close()
        }
        runCatching {
            if (kotlin.math.abs(lastGain - gain) > .001f || gain == 1f && lastGain != gain) {
                controller.setVolume(gain)
                lastGain = gain
            }
            emitter?.components?.get(TransformComponent::class.java)?.setPosition(positionM.toVector3())
            if (now >= pollAt) {
                pollAt = now + 1000
                if (controller.isPlaying()) {
                    if (!confirmed) {
                        confirmed = true
                        Log.i("SpaceTraveler", "OPENING: 播放中 地心距=${radii}R 增益=$gain")
                    }
                } else {
                    Log.i("SpaceTraveler", "OPENING: 原曲已播完")
                    close()
                }
            }
        }.onFailure {
            Log.w("SpaceTraveler", "OPENING: 更新音源失败", it)
            close()
        }
    }

    override fun close() {
        runCatching { player?.stop() }
        runCatching { player?.close() }
        player = null
        runCatching { emitter?.let { container?.removeRoomEntity(it) } }
        emitter = null
        container = null
        runCatching { resource?.close() }
        resource = null
    }
}
