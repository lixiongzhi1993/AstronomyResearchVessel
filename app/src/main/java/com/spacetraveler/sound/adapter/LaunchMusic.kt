package com.spacetraveler.sound.adapter

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import android.util.Log

/** 启动音乐和地球开场曲共用揭幕时刻。用实时时钟，避免装配慢帧延长淡出。 */
internal fun launchGain(elapsedMs: Long): Float = 1f - (elapsedMs / 10_000f).coerceIn(0f, 1f)

/** 非定位立体声。只准备一首，长时间停在版权页时随机续播另一首。 */
internal class LaunchMusic : AutoCloseable {
    private var player: MediaPlayer? = null
    private var prepared = false
    private var foreground = false
    private var fadeStart: Long? = null

    fun start(assets: AssetManager) {
        runCatching {
            val tracks = assets.list("opening/launch").orEmpty().filter { it.endsWith(".mp3") }
            play(assets, tracks, tracks.random())
        }.onFailure { Log.w("SpaceTraveler", "LAUNCH: 启动音乐加载失败", it) }
    }

    private fun play(assets: AssetManager, tracks: List<String>, track: String) {
        close()
        runCatching {
            val p = MediaPlayer()
            player = p
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            assets.openFd("opening/launch/$track").use { p.setDataSource(it) }
            p.setOnErrorListener { failed, what, extra ->
                Log.w("SpaceTraveler", "LAUNCH: $track 播放失败 $what/$extra")
                if (player === failed) close()
                true
            }
            p.setOnPreparedListener {
                if (player !== it) return@setOnPreparedListener
                prepared = true
                setForeground(foreground)
                Log.i("SpaceTraveler", "LAUNCH: 启动音乐 $track")
            }
            p.setOnCompletionListener {
                if (player !== it) return@setOnCompletionListener
                val next = (tracks - track).randomOrNull()
                if (fadeStart == null && next != null) play(assets, tracks, next) else close()
            }
            p.prepareAsync()
        }.onFailure { fail(it) }
    }

    fun setForeground(visible: Boolean) {
        foreground = visible
        if (!prepared) return
        runCatching {
            if (visible) {
                updateVolume()
                player?.start()
            } else if (player?.isPlaying == true) player?.pause()
        }.onFailure { fail(it) }
    }

    fun fadeOut(now: Long): Boolean {
        if (!prepared) {
            close()
            return false
        }
        fadeStart = now
        return true
    }

    fun updateVolume() {
        val p = player ?: return
        val gain = fadeStart?.let { launchGain(SystemClock.elapsedRealtime() - it) } ?: 1f
        val volume = .55f * gain
        runCatching { p.setVolume(volume, volume) }.onFailure { fail(it) }
        if (gain <= 0f) {
            close()
            Log.i("SpaceTraveler", "LAUNCH: 启动音乐已淡出")
        }
    }

    private fun fail(error: Throwable) {
        Log.w("SpaceTraveler", "LAUNCH: 启动音乐不可用", error)
        close()
    }

    override fun close() {
        prepared = false
        runCatching { player?.release() }
        player = null
    }
}
