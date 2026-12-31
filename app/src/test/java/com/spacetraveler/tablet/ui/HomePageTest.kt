package com.spacetraveler.tablet.ui

import com.spacetraveler.windows.GameNativeAccess
import com.spacetraveler.windows.WindowsProgram
import com.spacetraveler.windows.ui.homeShortcuts
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** T-TEST 平板桌面只处理显示与分发，测试不启动程序，不读取玩家文件。 */
class HomePageTest {
    private fun program(i: Int) = WindowsProgram("id$i", "GameNative.exe", 16L, "copy$i", File("demo.exe"))

    @Test fun mixedRowsStayContinuousAndEveryTileIsReachable() {
        for (size in 0..104) {
            val all = List(size) { if (it < 8) "system/$it" else "win/$it" }
            val first = homePage(all, 6, -1)
            assertEquals(0, first.index)
            assertEquals((size - 1).coerceAtLeast(0) / 18, first.last)
            assertEquals(all, (0..first.last).flatMap { homePage(all, 6, it).items })
            assertEquals(all.take(18), first.items)
        }
    }

    @Test fun uninstallCannotLeaveAnEmptyPage() {
        val all = (0..54).toList()
        assertEquals(listOf(54), homePage(all, 6, 3).items)
        assertEquals((36..53).toList(), homePage(all.dropLast(1), 6, 3).items)
        assertEquals((0..7).toList(), homePage(all.take(8), 6, 3).items)
    }

    @Test fun onlyAVerifiedBackendGetsOneSystemTile() {
        for (access in GameNativeAccess.entries) {
            val opened = mutableListOf<Boolean>()
            val tiles = homeShortcuts(emptyList(), access, true, { error("wrong path") }, { opened.add(it) })
            assertEquals(if (access.available) 1 else 0, tiles.size)
            if (!access.available) continue
            assertSame(AppGlyph.GameNative, tiles.single().glyph)
            tiles.single().onClick()
            assertEquals(listOf(access.spatial), opened)
        }
    }

    @Test fun bundledAppIsOneSystemTileEvenBeforeFirstInstall() {
        for (access in GameNativeAccess.entries) {
            val opened = mutableListOf<Boolean>()
            val tile = homeShortcuts(emptyList(), access, true, { error("wrong owner") },
                { opened.add(it) }, bundled = true).single()
            assertEquals("system/GameNative", tile.id)
            assertTrue(tile.enabled)
            tile.onClick()
            assertEquals(listOf(access.spatial), opened)
        }
    }

    @Test fun filesWithTheSameNameCannotShadowSystemAppsOrEachOther() {
        val apps = listOf(program(1), program(2))
        val launched = mutableListOf<WindowsProgram>()
        val tiles = homeShortcuts(apps, GameNativeAccess.BOTH, true, { launched.add(it) }, { error("wrong owner") })
        assertEquals(listOf("system/GameNative", "win/copy1", "win/copy2"), tiles.map { it.id })
        tiles.drop(1).forEach { assertTrue(it.glyph is AppGlyph.Program); it.onClick() }
        assertEquals(apps, launched)
        assertTrue(homeShortcuts(apps, GameNativeAccess.READY, false, {}, {}).none { it.enabled })
    }
}
