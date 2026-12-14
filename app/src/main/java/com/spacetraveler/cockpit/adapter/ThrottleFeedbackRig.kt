package com.spacetraveler.cockpit.adapter

import android.content.Context
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.R
import com.spacetraveler.cockpit.CockpitControlDeck
import com.spacetraveler.cockpit.CockpitThrottleMotion
import com.spacetraveler.cockpit.ThrottleFeedback
import com.spacetraveler.cockpit.ThrottleFeedback.Bar
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import java.io.File

/** 两条色带烘焙在同一张底座贴图。用一块可移动的透明薄片只照亮当前色带。 */
internal class ThrottleFeedbackRig(
    private val root: Entity,
    private val model: Entity,
) {
    private var bar: Bar? = null
    private var startedAt = 0.0
    private var mesh: MeshResource? = null
    private var material: UnlitMaterial? = null
    private var strip: TransformComponent? = null
    private var sound: AudioResource? = null
    private var player: AudioPlayerController? = null
    private var emitter: Entity? = null
    private var failed = false

    fun attach(context: Context) {
        runCatching {
            // flight_throttle_v3.glb 顶面宽 178 mm、深 5 mm，中心 z = ±119.5 mm。
            val geometry = MeshResource.createBox(Vector3(0.178f, 0.0003f, 0.005f), 0f)
            mesh = geometry
            val tint = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setDepthWrite(false)
                setApplyToneMapping(false)
                setBaseColor(Color4(0f, 0f, 0f, 0f))
            }
            material = tint
            val lamp = ModelEntity(mesh = geometry, material = tint)
            strip = lamp.components[TransformComponent::class.java]
            model.addChild(lamp)
        }.onFailure { Log.w("SpaceTraveler", "推杆横条挂载失败", it) }
        runCatching {
            val file = File(context.cacheDir, "throttle_detent.wav")
            context.resources.openRawResource(R.raw.throttle_detent).use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            sound = AudioResource.load("throttle_detent", file.absolutePath, LoadType.FROM_STORAGE)
            val source = Entity()
            source.components[TransformComponent::class.java] = TransformComponent()
            source.components[ObjectAudioComponent::class.java] =
                ObjectAudioComponent(volume = 1f, soundRadiusLevel = 0.1f).apply {
                    distanceAttenuationMode = DistanceAttenuationMode.FIXED
                }
            model.addChild(source)
            emitter = source
        }.onFailure { Log.w("SpaceTraveler", "推杆空间音源挂载失败", it) }
    }

    fun update(step: CockpitControlDeck.Step, tier: ThrottleTier, now: Double, eye: Vec3) {
        val next = ThrottleFeedback.bar(step.lever, tier)
        if (next != bar) {
            bar = next
            startedAt = now
            if (next == null) material?.setBaseColor(Color4(0f, 0f, 0f, 0f))
            else strip?.setPosition(Vector3(0f, 0.0484f, if (next == Bar.FRONT) -0.1195f else 0.1195f))
        }
        if (next != null) {
            // 贴图本来就是亮色。同色透明度变化可能看不出来，直接调制亮度。
            val light = ThrottleFeedback.brightness(now - startedAt)
            material?.setBaseColor(
                if (next == Bar.FRONT) Color4(light, 0.055f * light, 0.025f * light, 0.92f)
                else Color4(light, 0.61f * light, 0.035f * light, 0.92f),
            )
        }
        if (!step.shaking) {
            stop()
            failed = false
            return
        }
        if (failed) return
        val resource = sound ?: return
        val source = emitter ?: return
        val transform = root.components[TransformComponent::class.java] ?: return stop()
        val origin = transform.position
        val rotation = transform.quaternion.let { FlightQuat(it.x, it.y, it.z, it.w) }
        // 单件可随手腕旋转。听者和根都在 content 坐标系，声源跟随滑架和抖动。
        val local = Vec3(0f, 0.15f, CockpitThrottleMotion.slideOffsetM(step.lever))
        val point = Vec3(origin.x, origin.y, origin.z) + rotation.rotate(local + step.shakeM)
        val gain = ThrottleFeedback.gain((point - eye).length())
        if (gain <= 0f) return stop()
        runCatching {
            source.components[TransformComponent::class.java]?.setPosition(Vector3(local.x, local.y, local.z))
            val playing = player
            if (playing == null) {
                val controller = source.playAudio(resource)
                player = controller
                controller.setVolume(gain)
                controller.setLoop(true)
                controller.play()
            } else playing.setVolume(gain)
        }.onFailure {
            failed = true
            stop()
            Log.w("SpaceTraveler", "推杆震动音播放失败", it)
        }
    }

    fun stop() {
        val controller = player ?: return
        player = null
        runCatching { controller.stop() }
        runCatching { controller.close() }
    }

    fun close() {
        stop()
        runCatching { sound?.close() }
        runCatching { material?.close() }
        runCatching { mesh?.close() }
    }
}
