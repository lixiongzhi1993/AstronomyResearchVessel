package com.spacetraveler.windows

import org.junit.Assert.*
import org.junit.Test

class GameNativeLinkTest {
    @Test fun steamIdsOnlyContainDecimalDigitsAndFitTheUpstreamSignedInt() {
        assertEquals(1234, steamAppId("1234"))
        assertEquals(1, steamAppId("0001"))
        assertEquals(Int.MAX_VALUE, steamAppId("2147483647"))
        for (invalid in listOf("", "0", "00", "1/2", " 12", "١", "1\n", "2147483648", "test.exe",
                "-1", "+1", "steam://run/123", "123 --flag", "00000000001")) {
            assertNull(invalid, steamAppId(invalid))
        }
    }

    @Test fun stageMustActuallyLeaveBeforeResumeCanEndAnExternalVisit() {
        val visit = GameNativeVisit()
        val calls = mutableListOf<String>()
        visit.begin({ calls.add("pause"); { calls.add("restore"); Unit } }) { calls.add("launch") }
        visit.resumed()
        assertTrue(visit.active)
        assertEquals(listOf("pause", "launch"), calls)
        visit.paused()
        visit.paused()
        visit.resumed()
        visit.resumed()
        visit.finish()
        assertFalse(visit.active)
        assertEquals(listOf("pause", "launch", "restore"), calls)
    }

    @Test fun pairedWindowKeepsItsSnapshotOnMultiResumeThenRestoresOnce() {
        val visit = GameNativeVisit()
        var restores = 0
        visit.begin({ { restores++ } }, paired = true) {}
        repeat(3) {
            visit.paused()
            visit.resumed()
        }
        assertTrue(visit.active)
        assertEquals(0, restores)
        visit.finish()
        visit.finish()
        visit.resumed()
        assertEquals(1, restores)
        visit.begin({ { restores++ } }) {}
        visit.paused()
        visit.resumed()
        assertEquals(2, restores)
    }

    @Test fun noUnverifiedPackageReceivesLaunchOrNumericIds() {
        assertEquals(GameNativeAccess.ABSENT, GameNativeAccess.resolve(false, false, false))
        assertEquals(GameNativeAccess.UNVERIFIED, GameNativeAccess.resolve(false, false, true))
        for (official in listOf(true, false)) for (spatial in listOf(true, false)) {
            val check = GameNativeAccess.resolve(official, spatial, true)
            assertEquals(official, check.official)
            assertEquals(spatial, check.spatial)
            assertEquals(official || spatial, check.available)
        }
    }

    @Test fun launchFailureRollsBackWithoutLeavingAnOpenSession() {
        val visit = GameNativeVisit()
        var restores = 0
        val failure = runCatching {
            visit.begin({ { restores++ } }) { throw IllegalStateException("unavailable") }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertFalse(visit.active)
        visit.finish()
        assertEquals(1, restores)
    }

    @Test fun duplicateStartAndLateLifecycleDoNotChangeTheNextSession() {
        val visit = GameNativeVisit()
        var starts = 0
        var restores = 0
        fun start() = visit.begin({ { restores++ } }) { starts++ }
        start()
        assertTrue(runCatching { start() }.exceptionOrNull() is ProgramException)
        visit.paused()
        visit.finish()
        start()
        visit.resumed()
        assertTrue(visit.active)
        assertEquals(1, restores)
        visit.finish()
        assertEquals(2, starts)
        assertEquals(2, restores)
    }
}
