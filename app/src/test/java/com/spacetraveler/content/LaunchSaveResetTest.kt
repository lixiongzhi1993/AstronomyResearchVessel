package com.spacetraveler.content

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.spacetraveler.flight.FlightSave
import com.spacetraveler.flight.FlightSaveStore
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.platform.CabinLayoutStore
import com.spacetraveler.tablet.CabinLayoutSession
import com.spacetraveler.universe.BodyAddress
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.window.session.PortholeSnapshot
import com.spacetraveler.window.session.PortholeStore
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class LaunchSaveResetTest {
    @Test fun everyResetClearsLayoutBeforeConstructionAndAllowsNewSaves() {
        val context = MemoryContext()
        val ship = FlightSave(
            BodyAddress(systemId = SolarSystem.ID), UniversalPosition.ORIGIN,
            SolarSystemOpening.cruise.positionAuDouble(), Vec3.FORWARD, Vec3.UP, Vec3.FORWARD, null,
        )
        val flight = FlightSaveStore(context)
        val windows = PortholeStore(context)
        val tablet = CabinLayoutStore.DevicePose(Vec3(0f, 1f, -1f), Vec3.FORWARD)
        fun deployed() = mutableSetOf<HudInventoryItem>().also { CabinLayoutSession(context, it) }
        context.file("spacetraveler_settings")["store_state_v1"] = "owned"
        context.file("route_plan")["route.plan"] = "draft"

        repeat(2) { index ->
            val snapshot = PortholeSnapshot(emptyList(), nextId = 2L + index)
            assertTrue(flight.seenTutorials().isEmpty())
            flight.rememberTutorial("hud.gesture")
            flight.saveTutorialChoice(false)
            flight.rememberTutorial("record.player")
            assertTrue(flight.write(ship))
            assertEquals(setOf("hud.gesture", "record.player"), FlightSaveStore(context).seenTutorials())
            assertTrue(!FlightSaveStore(context).startWithTutorial())
            assertTrue(windows.write(snapshot))
            CabinLayoutStore.saveTablet(context, tablet)
            context.file("cabin_head_poses_v1")["CHART"] = "0,0,-1,0,0,0,1"
            context.file("musicbox_orbits_v1")["record"] = "orbit"

            // 正常重建时仍能读到本局新档，包括已删空舷窗的编号和旧版平板位姿。
            assertEquals(ship, FlightSaveStore(context).read())
            assertEquals(snapshot, PortholeStore(context).read())
            assertEquals(setOf(HudInventoryItem.TABLET, HudInventoryItem.STAR_MAP), deployed())
            context.file("cabin_head_poses_v1")["tabletVisible"] = true

            resetLaunchSaves(context)

            assertNull(flight.read())
            assertTrue(flight.seenTutorials().isEmpty())
            assertTrue(flight.startWithTutorial())
            assertNull(windows.read())
            assertNull(CabinLayoutStore.loadTablet(context))
            assertTrue(deployed().isEmpty())
            assertTrue(context.file("musicbox_orbits_v1").isEmpty())
            assertEquals("owned", context.file("spacetraveler_settings")["store_state_v1"])
            assertEquals("draft", context.file("route_plan")["route.plan"])
        }
    }

    /** 只模拟偏好的内存读写，实际调用各存档的编解码、清理和舱内恢复逻辑。 */
    private class MemoryContext : ContextWrapper(null) {
        private val files = mutableMapOf<String, MutableMap<String, Any>>()
        fun file(name: String) = files.getOrPut(name) { mutableMapOf() }
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val data = file(name)
            return Proxy.newProxyInstance(
                javaClass.classLoader, arrayOf(SharedPreferences::class.java, SharedPreferences.Editor::class.java),
            ) { proxy, method, args ->
                when (method.name) {
                    "edit" -> proxy
                    "contains" -> data.containsKey(args[0])
                    "getString", "getStringSet", "getBoolean", "getInt", "getFloat" -> data[args[0]] ?: args[1]
                    "putString", "putStringSet", "putBoolean", "putInt", "putFloat" -> proxy.also { data[args[0] as String] = args[1] }
                    "remove" -> proxy.also { data.remove(args[0]) }
                    "clear" -> proxy.also { data.clear() }
                    "commit" -> true
                    "apply" -> null
                    else -> error("Unexpected preference method ${method.name}")
                }
            } as SharedPreferences
        }
    }
}
