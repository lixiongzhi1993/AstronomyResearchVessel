package com.spacetraveler.lab

import android.content.Context
import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.startup.Initializer
import java.util.concurrent.atomic.AtomicLong

/** 仅 -PmediaLab=true 的 Perf。观察待呈现视频帧 PTS，不以播放器回显的 seek 目标冒充画面。 */
@UnstableApi
class MediaSeekProbe : Initializer<Unit> {
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()

    override fun create(context: Context) {
        val main = Handler(Looper.getMainLooper())
        main.postDelayed({ Probe(context.applicationContext, main).start() }, 25_000)
    }
}

@UnstableApi
private class Probe(private val context: Context, private val main: Handler) : Player.Listener {
    private val firstUs = AtomicLong(-1)
    private val targets = longArrayOf(4200, 6000, 7200, 4200, 6000, 7200)
    private var index = -1
    private var started = 0L
    private var reader: ImageReader? = null
    private var player: ExoPlayer? = null
    private val timeout = Runnable { finish("timeout") }

    fun start() {
        main.postDelayed(timeout, 40_000)
        runCatching {
            val output = ImageReader.newInstance(1920, 1080, ImageFormat.PRIVATE, 3)
            reader = output
            output.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, main)
            val exo = ExoPlayer.Builder(context).build()
            player = exo
            exo.addListener(this)
            exo.volume = 0f
            exo.setVideoSurface(output.surface)
            exo.setVideoFrameMetadataListener { timeUs, _, _, _ -> firstUs.compareAndSet(-1, timeUs) }
            exo.setMediaItem(MediaItem.fromUri("asset:///media/sample_2d.mp4"))
            exo.prepare()
        }.onFailure { finish("init $it") }
    }

    override fun onPlayerError(error: PlaybackException) = finish("error $error ${error.cause}")

    // 先从离开 0 的位置发起每次定位。若一直停在首帧，回到同一关键帧可能不再触发首帧回调。
    private var received = false
    private var waiting = false
    private var waitMs = -1L

    override fun onRenderedFirstFrame() {
        val exo = player ?: return
        if (waiting) waitMs = SystemClock.elapsedRealtime() - started
        if (received) return
        received = true
        Log.i("MediaLab", "prepared duration=${exo.duration} video=${exo.videoFormat}")
        main.postDelayed({ next(exo) }, 500)
    }

    private fun next(exo: ExoPlayer) {
        if (player !== exo) return
        index++
        if (index >= targets.size) return finish("done")
        exo.setSeekParameters(SeekParameters.EXACT)
        exo.seekTo(1500)
        main.postDelayed({
            if (player !== exo) return@postDelayed
            exo.setSeekParameters(if (index < 3) SeekParameters.PREVIOUS_SYNC else SeekParameters.EXACT)
            val origin = exo.currentPosition
            firstUs.set(-1)
            started = SystemClock.elapsedRealtime()
            waitMs = -1L
            waiting = true
            exo.seekTo(targets[index])
            main.postDelayed({
                if (player === exo) {
                    waiting = false
                    val mode = if (index < 3) "PREVIOUS_SYNC" else "EXACT"
                    Log.i("MediaLab", "$mode originMs=$origin targetMs=${targets[index]} " +
                        "firstUs=${firstUs.get()} renderWaitMs=$waitMs positionMs=${exo.currentPosition}")
                    next(exo)
                }
            }, 2500)
        }, 2000)
    }

    private fun finish(reason: String) {
        main.removeCallbacks(timeout)
        val previous = player
        player = null
        previous?.removeListener(this)
        previous?.release()
        reader?.close()
        reader = null
        Log.i("MediaLab", reason)
    }
}
