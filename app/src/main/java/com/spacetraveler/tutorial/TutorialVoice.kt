package com.spacetraveler.tutorial

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.spacetraveler.companion.adapter.CompanionAudio
import com.spacetraveler.math.Vec3
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 字幕与录音共用发布清单。仅在缓存或空间音频不可用时按录音时长静默推进。 */
internal class TutorialVoice(context: Context, content: SpatialViewContent) : AutoCloseable {
    private data class Clip(val text: String, val duration: Float, val file: File?)
    private val audio = CompanionAudio.create(context).apply { bindContent(content) }
    private var clips = emptyMap<Cue, Clip>()
    private var player: AudioPlayerController? = null
    private var elapsed = 0f
    private var duration = 0f
    private var playing: Cue? = null
    var text = ""
        private set

    suspend fun prepare(context: Context) {
        clips = withContext(Dispatchers.IO) {
            val script = JSONObject(context.assets.open("tutorial/script.json").bufferedReader().use { it.readText() })
            Cue.entries.associateWith { cue ->
                val entry = script.getJSONObject(cue.key)
                val file = runCatching {
                    val target = File(context.cacheDir, "tutorial_" + cue.key + ".wav")
                    context.assets.open("tutorial/" + cue.key + ".wav").use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    }
                    target
                }.onFailure { Log.w("SpaceTraveler", "TUTORIAL: 缓存失败 $cue", it) }.getOrNull()
                Clip(entry.getString("text"), entry.getInt("ms") / 1000f, file)
            }
        }
    }

    fun update(cue: Cue, head: Vec3, dt: Float): Boolean {
        if (cue != playing) {
            stop()
            val clip = clips.getValue(cue)
            text = clip.text
            duration = clip.duration
            elapsed = 0f
            playing = cue
            player = clip.file?.let {
                runCatching { audio.playGuide(it, head) }
                    .onFailure { Log.w("SpaceTraveler", "TUTORIAL: 转为字幕 $cue", it) }.getOrNull()
            }
            Log.i("SpaceTraveler", "TUTORIAL: $cue audio=${player != null}")
        }
        elapsed += dt
        audio.advance(head, null)
        val current = player
        if (current == null) return elapsed >= duration
        if (elapsed < .25f) return false
        if (elapsed < duration + 2f && !runCatching { current.isCompleted() }.getOrDefault(false)) return false
        audio.stopGuide()
        player = null
        elapsed = duration
        return true
    }

    fun stop() {
        audio.stopGuide()
        player = null
        playing = null
    }

    override fun close() = audio.close()
}
