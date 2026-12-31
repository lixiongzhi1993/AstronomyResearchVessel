package com.spacetraveler.content

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.spacetraveler.EXTRA_OPEN_STAGE
import com.spacetraveler.EXTRA_OPEN_SURFACE_STAGE
import com.spacetraveler.EXTRA_SURFACE_STAGE_MIXED
import com.spacetraveler.debug.DEBUG_FORCE_FIRST_LAUNCH
import com.spacetraveler.flight.FlightSaveStore
import com.spacetraveler.hud.HudLaunchDefaults
import com.spacetraveler.platform.DiagnosticsGate
import com.spacetraveler.surface.SmoothLanding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 仅默认 Stage 进入开场。三个自动化入口仍只对调试包开放。 */
@Composable
fun HomePage() {
    val context = LocalContext.current
    val diagnostics = remember(context) { DiagnosticsGate.isEnabled(context) }
    val intent = remember(context) {
        if (diagnostics) {
            generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>().firstOrNull()?.intent
        } else null
    }
    fun requested(key: String) = intent?.getBooleanExtra(key, false) == true
    if (SmoothLanding.GENERATE_WORLD &&
        (requested(EXTRA_SURFACE_STAGE_MIXED) || requested(EXTRA_OPEN_SURFACE_STAGE))) {
        val navigator = com.pico.spatial.ui.platform.containers.LocalSpatialNavigator.current
        LaunchedEffect(navigator) {
            EgressStageTransition.requestSurface(
                navigator, "调试直达", fullProbe = !requested(EXTRA_SURFACE_STAGE_MIXED),
            )
        }
        return
    }
    // 舱内布局在构造编辑器时已经读取。必须在创建 UniverseStage 之前完成清理。
    // 出舱回舱走独立的 UniverseStage 入口，不经过这里。
    if (DEBUG_FORCE_FIRST_LAUNCH && diagnostics) {
        var resetDone by rememberSaveable { mutableStateOf(false) }
        if (!resetDone) {
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) { resetLaunchSaves(context.applicationContext) }
                resetDone = true
            }
            return
        }
    }
    val opening = remember {
        com.spacetraveler.tutorial.TutorialRun.begin()
        if (requested(EXTRA_OPEN_STAGE)) {
            HudLaunchDefaults.requestOnGameStart()
            null
        } else {
            val store = FlightSaveStore(context)
            LaunchScene(store.startWithTutorial(), store::saveTutorialChoice)
        }
    }
    // 仅调试包的自动化回放使用相同按钮回调。
    if (opening != null && requested("com.spacetraveler.extra.TEST_INTRO")) {
        LaunchedEffect(opening) {
            while (!opening.timeline.canEnter) kotlinx.coroutines.delay(100)
            kotlinx.coroutines.delay(3500)
            if (requested("com.spacetraveler.extra.TEST_CREDITS")) {
                opening.credits()
                kotlinx.coroutines.delay(12000)
            }
            opening.enter()
        }
    }
    UniverseStage(opening)
}
