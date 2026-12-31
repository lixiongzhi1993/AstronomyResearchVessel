package com.spacetraveler.debug.command

import com.spacetraveler.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** BUG-0453. Check generated build flags in each variant and every consumer boundary. */
class DiagnosticBuildBoundaryTest {
    private fun source(path: String) = File("src/main/java/com/spacetraveler/$path.kt").readText()

    @Test
    fun diagnosticsRequireAnExplicitDevelopmentBuild() {
        val expected = BuildConfig.BUILD_TYPE in setOf("debug", "perf")
        assertEquals(expected, BuildConfig.ENABLE_DIAGNOSTICS)
        if (!expected) {
            val before = DebugCommandChannel.describe()
            assertFalse(DebugCommandChannel.claim(DebugCommandInbox(), port = 0))
            assertEquals(before, DebugCommandChannel.describe())
        }
    }

    @Test
    fun disableBeforeOwnershipOrSocketCreation() {
        fun checkOrdering(path: String, firstEffect: String) {
            val text = source(path)
            val guard = text.indexOf("if (!BuildConfig.ENABLE_DIAGNOSTICS) return false")
            assertTrue(path, guard >= 0 && text.indexOf(firstEffect) > guard)
        }
        checkOrdering("platform/DiagnosticsGate", "context.applicationInfo.flags")
        checkOrdering("debug/command/DebugCommandChannel", "ownership.claim(inbox)")
        checkOrdering("debug/command/DebugCommandServer", "ServerSocket()")
    }

    @Test
    fun aMinimizedPlayerCannotReclaimTheChannelAfterStop() {
        val window = source("media/adapter/MediaScreenPage")
        val stage = source("media/adapter/MediaImmersivePage")
        assertFalse(window.contains("DebugCommandChannel.claim("))
        assertFalse(window.contains("DebugCommandInbox("))
        assertTrue(window.contains("MediaDebugPort.drain()"))
        val permission = stage.indexOf("DiagnosticsGate.isEnabled(context)")
        val claim = stage.indexOf("DebugCommandChannel.claim(debugInbox)")
        val buildGate = stage.indexOf("if (BuildConfig.ENABLE_DIAGNOSTICS && debugInbox != null)")
        assertTrue(permission >= 0 && buildGate > permission && claim > buildGate)
        assertTrue(window.contains("if (BuildConfig.ENABLE_DIAGNOSTICS && diagnostics"))
        assertTrue(stage.indexOf("debugInbox.drain()") > claim)
        assertTrue(stage.indexOf("DebugCommandChannel.release(debugInbox)") > claim)
    }
}
