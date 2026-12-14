package com.spacetraveler.tablet

import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.cockpit.adapter.CockpitFixtureGrab
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.interaction.GrabVolumeEntry
import com.spacetraveler.interaction.GrabVolumeShape
import com.spacetraveler.interaction.adapter.GrabVolumeRig
import com.spacetraveler.interaction.volumeShapes
import com.spacetraveler.navsphere.NavAnchorHandGrab
import com.spacetraveler.telescope.adapter.TelescopeAssemblyRig
import com.spacetraveler.musicbox.adapter.MusicBoxSystem
import java.util.Locale

/** 只画已生效的抓握。接触、蓄力、刚松开的部位都没有图元。 */
class GrabVolumeHost {
    private var rig: GrabVolumeRig? = null
    private val entries = ArrayList<GrabVolumeEntry>(4)
    var enabled: Boolean = true
        private set

    fun setEnabled(on: Boolean): String {
        enabled = on
        if (!on) reset()
        return if (on) "抓握光晕已开启（即时绿色，自锁黄色）" else "抓握光晕已关闭"
    }

    private fun add(partId: String, shells: List<GrabShell>) {
        val mode = GrabCatalog.find(partId)?.mode ?: return
        if (shells.isNotEmpty()) entries.add(GrabVolumeEntry(partId, mode, shells.flatMap { it.volumeShapes() }, 1f))
    }

    private fun add(partId: String, shell: GrabShell?) {
        if (shell != null) add(partId, listOf(shell))
    }

    internal fun advance(content: SpatialViewContent?, frame: CabinGrabFrame): Unit = with(frame) {
        if (!enabled || content == null) return@with
        entries.clear()
        cockpit?.forEachHeldPart(::add)
        furniture.heldPartId()?.let { add(it, furniture.calibrationShell(it)) }
        porthole.heldPartId()?.let { add(it, porthole.heldShell()) }
        add(GrabCatalog.telescopeStand.id, telescope.heldShell())
        add(GrabCatalog.telescopeScreen.id, optics?.heldScreenShell())
        add(GrabCatalog.telescopeTube.id, optics?.heldTubeShell())
        add(GrabCatalog.musicBox.id, music?.heldInstrumentShell())
        tablet.activePartId()?.let { add(it, tablet.debugShells(it)) }
        if (navAnchor.grabbed) add(GrabCatalog.navAnchor.id, navAnchor.debugShells(GrabCatalog.navAnchor.id))
        if (entries.isNotEmpty() && rig == null) rig = GrabVolumeRig.attach(content)
        rig?.render(entries)
    }

    fun statusLine(): String {
        val head = "抓握体积层=${if (enabled) "开" else "关"} 显示=${entries.size} 个部位 实例=${rig?.slotCount ?: 0}"
        return head + entries.joinToString("；") { entry ->
            " ${entry.partId} ${entry.shapes.firstOrNull()?.let(::describeShape).orEmpty()}"
        }
    }

    fun reset() {
        entries.clear()
        rig?.hide()
    }

    fun close() {
        entries.clear()
        rig?.close()
        rig = null
    }

    private fun describeShape(shape: GrabVolumeShape): String =
        when (shape) {
            is GrabVolumeShape.Box ->
                String.format(
                    Locale.US,
                    "盒 心=(%.3f, %.3f, %.3f) 半=(%.3f, %.3f, %.3f)",
                    shape.centerM.x,
                    shape.centerM.y,
                    shape.centerM.z,
                    shape.halfExtentsM.x,
                    shape.halfExtentsM.y,
                    shape.halfExtentsM.z,
                )

            is GrabVolumeShape.Sphere ->
                String.format(
                    Locale.US,
                    "球 心=(%.3f, %.3f, %.3f) 半径=%.3f",
                    shape.centerM.x,
                    shape.centerM.y,
                    shape.centerM.z,
                    shape.radiusM,
                )

            is GrabVolumeShape.Cylinder ->
                String.format(
                    Locale.US,
                    "柱 心=(%.3f, %.3f, %.3f) 半高=%.3f 半径=%.3f",
                    shape.centerM.x,
                    shape.centerM.y,
                    shape.centerM.z,
                    shape.halfLengthM,
                    shape.radiusM,
                )
        }
}

/** 两条帧路径共用同一组模型引用，抓握状态在仲裁和绘制时读取。 */
internal class CabinGrabFrame(
    val cockpit: CockpitFixtureGrab?,
    val furniture: CabinFurnitureGrab,
    val porthole: CabinPortholeGrab,
    val telescope: CabinTelescopeGrab,
    val tablet: TabletGrab,
    val navAnchor: NavAnchorHandGrab,
    val optics: TelescopeAssemblyRig?,
    val music: MusicBoxSystem?,
) {
    fun arbitrate(host: GrabArbitrationHost, deltaSeconds: Float) =
        host.advance(deltaSeconds, cockpit, furniture, porthole, telescope, tablet, navAnchor)

    fun render(host: GrabVolumeHost, content: SpatialViewContent?) = host.advance(content, this)
}
