package com.spacetraveler.windows.adapter

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import com.spacetraveler.hud.HudWindowList
import com.spacetraveler.interaction.PadFrame
import com.spacetraveler.windows.MinimizedWindows
import com.spacetraveler.windows.SpatialPad
import com.spacetraveler.windows.WindowGamepad
import android.util.Log
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.windows.ExeIndex
import com.spacetraveler.windows.GameNativeAccess
import com.spacetraveler.windows.GameNativeVisit
import com.spacetraveler.windows.ProgramException
import com.spacetraveler.windows.ProgramIssue
import com.spacetraveler.windows.RunningProgram
import com.spacetraveler.windows.WindowsLibrary
import com.spacetraveler.windows.WindowsPreset
import com.spacetraveler.windows.WindowsProgram
import com.spacetraveler.windows.WindowsSessions
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ProgramTask { INDEX, DOWNLOAD, INSTALL, REMOVE, OPEN }

/** Cross-window callbacks carry a random launch token. Never put a path or an executable in the system Bundle. */
internal object DesktopWindows {
    const val ID = "LocalWin32"
    const val KEY = "runId"
    private val owners = mutableMapOf<String, WindowsDesktop>()

    fun claim(token: String, owner: WindowsDesktop) { owners[token] = owner }
    fun release(token: String) { owners.remove(token) }
    fun owner(token: String) = owners[token]
}

/** One owner per cabin. All changes to window ownership and Compose state run on the main thread. */
internal class WindowsDesktop(
    private val context: Context,
    private val navigator: () -> SpatialNavigator?,
    private val saveBeforeExternal: () -> Unit,
    onMinimizedChange: (HudWindowList, Boolean) -> Unit,
    private val pauseCabin: () -> (() -> Unit),
) {
    private val library = WindowsLibrary(File(context.noBackupFilesDir, "windows-apps-v1"))
    private val sessions = WindowsSessions(pauseCabin)
    private val scope = MainScope()
    // One WebView can outlive a change of the system window's LifecycleOwner.
    private class Binding(val view: Any, val send: (SpatialPad) -> Unit) {
        var pendingHide: kotlinx.coroutines.Job? = null
    }
    private val attached = mutableMapOf<String, Binding>()
    private val ready = mutableSetOf<String>()
    private val minimized = MinimizedWindows(onMinimizedChange)
    private var pairedToken = ""
    val minimizedCount get() = minimized.size
    private var disposed = false
    private var generation = 0

    var appsTab by mutableStateOf(false)
    var browsing by mutableStateOf(false)

    var installed by mutableStateOf(emptyList<WindowsProgram>())
        private set
    var running by mutableStateOf(emptyList<RunningProgram>())
        private set
    var task by mutableStateOf<ProgramTask?>(null)
        private set
    var problem by mutableStateOf<ProgramIssue?>(null)
        private set
    var justInstalled by mutableStateOf<WindowsProgram?>(null)
        private set
    private val visit = GameNativeVisit()
    private val bundled = HeadsetInstaller.payload(context)
    val includesGameNative get() = bundled != null
    var gameNativeAccess by mutableStateOf(GameNativeAccess.ABSENT)
        private set
    var gameNativeActive by mutableStateOf(false)
        private set
    private var channel: GameNativeChannel? = null
    var spatialActive by mutableStateOf(false)
        private set
    private val pad = WindowGamepad()
    val gamepadMode get() = pad.enabled
    val menuAvailable get() = active && pad.target != null && (!spatialActive || channel?.supportsMenu == true)

    private fun deliver(token: String, sample: SpatialPad) {
        if (token != pairedToken) attached[token]?.send?.invoke(sample)
    }

    fun sendGamepad(pads: PadFrame) {
        if (!active) return
        pad.sample(pads, SystemClock.uptimeMillis(), ::deliver)
        if (spatialActive && pairedToken !in minimized) channel?.frame(pads)
    }

    fun menuPressed(downTime: Long) {
        if (!menuAvailable || !pad.menu(downTime, SystemClock.uptimeMillis())) return
        if (spatialActive) channel?.requestMode(!pad.enabled)
        else pad.mode(!pad.enabled, ::deliver)
    }

    /** T-TEST 查看输入归属，不向日志输出程序、路径或玩家操作。 */
    fun padStatus() = pad.status()

    fun windowFocus(token: String, key: Any, gained: Boolean) {
        if (attached[token]?.view !== key || token !in ready) return
        if (gained && token !in minimized) pad.focus(token, ::deliver)
        else if (pad.target == token) pad.focus(null, ::deliver)
    }

    /** Native window visibility is independent of focus. A keyboard or sibling can take focus. */
    fun windowVisibility(token: String, key: Any, shown: Boolean) {
        val binding = attached[token]?.takeIf { it.view === key } ?: return
        val program = running.find { it.token == token }?.program ?: return
        binding.pendingHide?.cancel()
        binding.pendingHide = null
        if (shown) {
            minimized.remove(token)
        } else {
            if (pad.target == token) pad.focus(null, ::deliver)
            // Close and composition replacement also send STOP. Don't wake HUD for a departing window.
            binding.pendingHide = scope.launch {
                delay(150)
                if (attached[token] === binding) minimized.hide(token, program.title)
            }
        }
    }

    fun minimize(token: String): Boolean {
        val window = running.firstOrNull { it.token == token } ?: return false
        val success = runCatching { navigator()?.minimizeWindowContainer(DesktopWindows.ID, token) == true }
            .getOrDefault(false)
        if (success && window in running) {
            if (pad.target == token) pad.focus(null, ::deliver)
            minimized.hide(token, window.program.title)
        }
        return success
    }

    private fun libraryVisibility(shown: Boolean) {
        if (!spatialActive || disposed) return
        if (shown) {
            minimized.remove(pairedToken)
            pad.focus(pairedToken, ::deliver)
        } else {
            if (pad.target == pairedToken) pad.focus(null, ::deliver)
            minimized.hide(pairedToken, "GameNative")
        }
    }

    fun turnWindowPage(delta: Int) = minimized.turn(delta)

    fun restoreMinimized(token: String) {
        if (disposed || token !in minimized) return
        if (token == pairedToken && spatialActive) {
            // Keep the button until the same peer confirms ON_START. A refused request remains retryable.
            runCatching { GameNativeBridge.restoreSpatial(context) }
                .onFailure { problem = ProgramIssue.WINDOW }
        } else {
            running.firstOrNull { it.token == token }?.let { restoreLocal(it) }
        }
    }

    private fun restoreLocal(window: RunningProgram) {
        clearMessage()
        val token = window.token
        val restored = runCatching { navigator()?.restoreWindowContainer(DesktopWindows.ID, token) == true }
            .getOrDefault(false)
        if (restored) {
            attached[token]?.pendingHide?.cancel()
            minimized.remove(token)
            if (token in ready) pad.focus(token, ::deliver)
        } else if (token in minimized) problem = ProgramIssue.WINDOW
    }

    private fun externalEnded() {
        minimized.remove(pairedToken)
        channel = null
        spatialActive = false
        if (pad.target == pairedToken) pad.focus(null, ::deliver)
        visit.finish()
        gameNativeActive = false
    }

    private val stopPackageWatch = GameNativeBridge.watchPackage(context) { access ->
        if (!disposed) {
            gameNativeAccess = access
            if (visit.active && !(if (spatialActive) access.spatial else access.official)) {
                channel?.end() ?: externalEnded()
            }
        }
    }
    val active get() = sessions.active || gameNativeActive
    val showingDesktop get() = running.isNotEmpty() || gameNativeActive

    /** Only an explicit tap on the built-in tile can begin installation. */
    fun openSystemGameNative(spatial: Boolean) {
        if (spatialActive && pairedToken in minimized) return restoreMinimized(pairedToken)
        val pins = bundled
        if (pins == null) return openGameNative(spatial = spatial)
        if (disposed || active || task != null) return
        gameNativeAccess = GameNativeBridge.access(context)
        if (gameNativeAccess.spatial && runCatching {
                !HeadsetInstaller.needsUpdate(context.packageManager, pins)
            }.getOrDefault(false)) return openGameNative(spatial = true)
        saveBeforeExternal()
        clearMessage()
        task = ProgramTask.INSTALL
        scope.launch {
            val installed = try {
                HeadsetInstaller.install(context, pins)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                problem = (error as? ProgramException)?.issue ?: ProgramIssue.UNAVAILABLE
                Log.w(TAG, "WINDOWS: installation interrupted ${error.javaClass.simpleName}")
                false
            } finally {
                task = null
            }
            if (installed && !disposed && !active) {
                gameNativeAccess = GameNativeBridge.access(context)
                openGameNative(spatial = true)
            }
        }
    }

    fun allowSource() {
        if (bundled != null && problem == ProgramIssue.INSTALL_SOURCE) {
            runCatching { HeadsetInstaller.openSourceSettings(context) }
                .onFailure { problem = ProgramIssue.UNAVAILABLE }
        }
    }

    /** 外部窗口可能导致 Stage 或进程回收，所以在内存暂存前也调用正常的存档路径。 */
    fun openGameNative(steamId: Int? = null, spatial: Boolean = false) {
        if (disposed || task != null || active) {
            problem = ProgramIssue.BUSY
            return
        }
        clearMessage()
        try {
            gameNativeAccess = GameNativeBridge.access(context)
            if (spatial && (!gameNativeAccess.spatial || steamId != null) || !spatial && !gameNativeAccess.official) {
                throw ProgramException(ProgramIssue.UNAVAILABLE)
            }
            saveBeforeExternal()
            visit.begin(pauseCabin, paired = spatial) {
                gameNativeActive = true
                spatialActive = spatial
                if (spatial) {
                    pairedToken = java.util.UUID.randomUUID().toString()
                    channel = GameNativeBridge.launchSpatial(context, ::externalEnded, ::menuPressed, ::libraryVisibility) { mode ->
                        if (spatialActive) pad.mode(mode, ::deliver)
                    }
                    pad.focus(pairedToken, ::deliver)
                } else {
                    GameNativeBridge.launch(context, steamId)
                }
            }
            Log.i(TAG, "WINDOWS: GameNative handoff game=${steamId != null} psp=$spatial")
        } catch (failure: Exception) {
            spatialActive = false
            gameNativeActive = visit.active
            problem = (failure as? ProgramException)?.issue ?: ProgramIssue.WINDOW
            Log.w(TAG, "WINDOWS: GameNative unavailable ${failure.javaClass.simpleName}")
        }
    }

    /** 只从用户的显式点击打开固定的上游发布页，安装仍由系统处理。 */
    fun gameNativeRelease() {
        if (disposed || active) return
        runCatching { GameNativeBridge.openRelease(context) }.onFailure { problem = ProgramIssue.UNAVAILABLE }
    }

    fun stagePaused() = visit.paused()

    /** 当飞船重新到达前台时刷新外部安装状态并且仅恢复一次。 */
    fun stageResumed() {
        if (disposed) return
        visit.resumed()
        gameNativeActive = visit.active
        gameNativeAccess = GameNativeBridge.access(context)
    }

    init {
        gameNativeAccess = GameNativeBridge.access(context)
        work(ProgramTask.INDEX, { Unit })
    }

    /** Serialize import, uninstall and launch verification. None of these operations blocks the frame loop. */
    private fun <T> work(kind: ProgramTask, operation: () -> T, success: (T) -> Unit = {}) {
        if (disposed || task != null) return
        task = kind
        problem = null
        justInstalled = null
        val started = generation
        scope.launch {
            try {
                val (result, list) = withContext(Dispatchers.IO) {
                    val result = operation()
                    result to library.list()
                }
                installed = list
                if (kind != ProgramTask.OPEN || generation == started) success(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                problem = (failure as? ProgramException)?.issue ?: when {
                    failure is SecurityException -> ProgramIssue.ACCESS
                    kind == ProgramTask.OPEN -> ProgramIssue.WINDOW
                    else -> ProgramIssue.STORAGE
                }
                Log.w(TAG, "WINDOWS: $kind failed $problem (${failure.javaClass.simpleName})")
            } finally {
                task = null
            }
        }
    }

    fun clearMessage() {
        problem = null
        justInstalled = null
    }

    fun install(preset: WindowsPreset, offline: Boolean) {
        work(if (offline) ProgramTask.INSTALL else ProgramTask.DOWNLOAD, {
            if (offline) context.assets.open("windows/${preset.archiveName}").use { library.installPreset(preset, it) }
            else library.fetch(preset)
        }) { installed(it, if (offline) "offline" else "publisher") }
    }

    fun importFile(index: ExeIndex, file: File) {
        work(ProgramTask.INSTALL, { library.installLocal(index, file) }) { installed(it, "import") }
    }

    private fun installed(program: WindowsProgram, from: String) {
        justInstalled = program
        Log.i(TAG, "WINDOWS: installed source=$from id=${program.id.take(12)} bytes=${program.size}")
    }

    fun remove(program: WindowsProgram) {
        if (sessions.byProgram(program.id) != null) {
            problem = ProgramIssue.BUSY
            return
        }
        work(ProgramTask.REMOVE, { library.uninstall(program) }) {
            runCatching { WebStorage.getInstance().deleteOrigin(guestOrigin(program)) }
            Log.i(TAG, "WINDOWS: uninstalled id=${program.id.take(12)}")
        }
    }

    fun open(program: WindowsProgram) {
        val nav = navigator()
        if (nav == null || disposed || gameNativeActive) {
            problem = ProgramIssue.UNAVAILABLE
            return
        }
        sessions.byProgram(program.id)?.let { return restoreLocal(it) }
        work(ProgramTask.OPEN, { library.verified(program) }) { verified ->
            sessions.open(verified) { window ->
                val token = window.token
                DesktopWindows.claim(token, this)
                running = sessions.all
                try {
                    nav.openWindowContainer(DesktopWindows.ID, token, Bundle().apply {
                        putString(DesktopWindows.KEY, token)
                    })
                } catch (failure: Exception) {
                    DesktopWindows.release(token)
                    running = running.filterNot { it.token == token }
                    throw failure
                }
                Log.i(TAG, "WINDOWS: opening id=${program.id.take(12)} count=${running.size}")
                // Opening an unrecognised or refused container can fail without an exception.
                scope.launch {
                    delay(30_000)
                    if (token !in ready) finish(token, ProgramIssue.TIMEOUT)
                }
            }
        }
    }

    fun attached(token: String, viewKey: Any, send: (SpatialPad) -> Unit) {
        if (running.none { it.token == token }) return
        if (attached[token]?.view !== viewKey) {
            if (pad.target == token) pad.focus(null, ::deliver)
            ready.remove(token)
        }
        attached[token]?.pendingHide?.cancel()
        attached[token] = Binding(viewKey, send)
    }

    /** A replacement composition can attach before its predecessor is disposed. */
    fun detached(token: String, viewKey: Any) {
        val binding = attached[token]?.takeIf { it.view === viewKey } ?: return
        if (pad.target == token) pad.focus(null, ::deliver)
        binding.pendingHide?.cancel()
        scope.launch {
            delay(500)
            if (attached[token] === binding) finish(token, closeWindow = false)
        }
    }

    fun signal(token: String, viewKey: Any, state: String) {
        if (attached[token]?.view !== viewKey) return
        when (state) {
            "win32/ready" -> if (ready.add(token)) {
                if (token !in minimized && (pad.target == null || running.lastOrNull()?.token == token)) {
                    pad.focus(token, ::deliver)
                }
                Log.i(TAG, "WINDOWS: guest ready count=${ready.size}")
            }
            "win32/minimize" -> minimize(token)
            "win32/closed" -> finish(token)
            "win32/failed", "win32/incompatible" -> finish(token, ProgramIssue.INCOMPATIBLE)
        }
    }

    /** Guest exit, system close, renderer failure, HUD exit and Stage destruction converge here. */
    fun finish(token: String, issue: ProgramIssue? = null, closeWindow: Boolean = true) {
        if (running.none { it.token == token }) return
        if (pad.target == token) pad.focus(null, ::deliver)
        minimized.remove(token)
        DesktopWindows.release(token)
        attached.remove(token)?.pendingHide?.cancel()
        ready.remove(token)
        running = running.filterNot { it.token == token }
        if (issue != null || problem == ProgramIssue.BUSY) problem = issue
        if (closeWindow) runCatching { navigator()?.closeWindowContainer(DesktopWindows.ID, token) }
        sessions.ended(token)
        Log.i(TAG, "WINDOWS: closed reason=${issue ?: "normal"} count=${running.size}")
    }

    fun exitAll() {
        generation++
        channel?.close()
        externalEnded()
        sessions.all.forEach { finish(it.token) }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        stopPackageWatch()
        exitAll()
        scope.cancel()
    }

    private companion object {
        const val TAG = "SpaceTraveler"
    }
}
