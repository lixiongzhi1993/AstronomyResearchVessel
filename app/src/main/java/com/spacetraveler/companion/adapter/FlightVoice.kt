package com.spacetraveler.companion.adapter

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import com.spacetraveler.R
import com.spacetraveler.companion.FlightAnnouncements
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.warp.WarpTransit

/** 驾驶舱全局播报，独立于宠物显隐和教程。单声道等增益输出，取消时不残留定时任务。 */
class FlightVoice(context: Context) {
    private val events = FlightAnnouncements()
    private val pool = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    ).build()
    private val ready = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private val samples = mutableMapOf<String, Int>()
    private var stream = 0
    private var pending: String? = null

    init {
        pool.setOnLoadCompleteListener { _, sample, status ->
            if (status == 0) ready.add(sample)
            else Log.w("SpaceTraveler", "FLIGHT-VOICE: load error $sample ($status)")
        }
        val resources = mapOf(
            "lock" to R.raw.flight_lock,
            "prepare" to R.raw.flight_prepare,
            "arrival" to R.raw.flight_arrival,
            "slow" to R.raw.flight_slow,
            "digit0" to R.raw.flight_digit0,
            "digit1" to R.raw.flight_digit1,
            "digit2" to R.raw.flight_digit2,
            "digit3" to R.raw.flight_digit3,
            "digit4" to R.raw.flight_digit4,
            "digit5" to R.raw.flight_digit5,
            "digit6" to R.raw.flight_digit6,
            "digit7" to R.raw.flight_digit7,
            "digit8" to R.raw.flight_digit8,
            "digit9" to R.raw.flight_digit9,
            "digit10" to R.raw.flight_digit10,
            "up0" to R.raw.flight_up0,
            "up1" to R.raw.flight_up1,
            "up2" to R.raw.flight_up2,
            "up3" to R.raw.flight_up3,
            "up4" to R.raw.flight_up4,
            "up5" to R.raw.flight_up5,
            "up6" to R.raw.flight_up6,
            "up7" to R.raw.flight_up7,
            "up8" to R.raw.flight_up8,
            "down0" to R.raw.flight_down0,
            "down1" to R.raw.flight_down1,
            "down2" to R.raw.flight_down2,
            "down3" to R.raw.flight_down3,
            "down4" to R.raw.flight_down4,
            "down5" to R.raw.flight_down5,
            "down6" to R.raw.flight_down6,
            "down7" to R.raw.flight_down7,
            "down8" to R.raw.flight_down8,

        )
        for ((key, resource) in resources) samples[key] = pool.load(context, resource, 1)
    }

    fun update(tier: ThrottleTier, warp: WarpTransit, docked: Boolean) {
        val event = events.update(tier, warp, SystemClock.elapsedRealtime(), docked)
        if (event != null) {
            if (stream != 0) pool.stop(stream)
            stream = 0
            pending = event.takeUnless { it == "stop" }
        }
        val key = pending ?: return
        val sample = samples[key] ?: return
        if (sample !in ready) return
        pending = null
        stream = pool.play(sample, 1f, 1f, 1, 0, if (key == "prepare") 1.2f else 1f)
        Log.i("SpaceTraveler", "FLIGHT-VOICE: $key stream=$stream")
    }

    fun release() = pool.release()
}
