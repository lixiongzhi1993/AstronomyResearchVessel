package com.spacetraveler.content

import android.content.Context
import android.util.Log
import com.spacetraveler.flight.FlightSaveStore
import com.spacetraveler.musicbox.adapter.MusicBoxSystem
import com.spacetraveler.tablet.CabinLayoutSession
import com.spacetraveler.window.session.PortholeStore

/** 只重置本局飞行和空间布置，保留用户设置、航线、收藏和唱片文件。 */
internal fun resetLaunchSaves(context: Context) {
    PortholeStore(context).clear()
    CabinLayoutSession.clearSavedLayout(context)
    MusicBoxSystem.clearSavedOrbits(context)
    FlightSaveStore(context).clear()
    Log.i("SpaceTraveler", "LAUNCH: DEBUG_FORCE_FIRST_LAUNCH 已重置飞行存档和舱内布局")
}
