package com.spacetraveler.content

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.spacetraveler.EXTRA_OPEN_STAGE
import com.spacetraveler.EXTRA_OPEN_SURFACE_STAGE
import com.spacetraveler.EXTRA_SURFACE_STAGE_MIXED
import com.spacetraveler.hud.HudLaunchDefaults
import com.spacetraveler.platform.DiagnosticsGate
import com.spacetraveler.surface.SmoothLanding

/** 仅默认 Stage 进入开场。三个自动化入口仍只对调试包开放。 */
@Composable
fun HomePage() {
    val context = LocalContext.current
    val intent = remember(context) {
        if (DiagnosticsGate.isEnabled(context)) {
            generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>().firstOrNull()?.intent
        } else null
    }
    fun requested(key: String) = intent?.getBooleanExtra(key, false) == true
    if (SmoothLanding.GENERATE_WORLD &&
        (requested(EXTRA_SURFACE_STAGE_MIXED) || requested(EXTRA_OPEN_SURFACE_STAGE))) {
        val navigator = com.pico.spatial.ui.platform.containers.LocalSpatialNavigator.current
        androidx.compose.runtime.LaunchedEffect(navigator) {
            EgressStageTransition.requestSurface(
                navigator, "调试直达", fullProbe = !requested(EXTRA_SURFACE_STAGE_MIXED),
            )
        }
        return
    }
    val opening = remember {
        if (requested(EXTRA_OPEN_STAGE)) {
            HudLaunchDefaults.requestOnGameStart()
            null
        } else LaunchScene()
    }
    // 仅调试包的自动化回放使用相同按钮回调。
    if (opening != null && requested("com.spacetraveler.extra.TEST_INTRO")) {
        androidx.compose.runtime.LaunchedEffect(opening) {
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
