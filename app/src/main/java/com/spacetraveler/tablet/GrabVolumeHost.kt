package com.spacetraveler.tablet

import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.cockpit.adapter.CockpitFixtureGrab
import com.spacetraveler.hud.adapter.GrabUnlockHint
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.interaction.GrabVolumeEntry
import com.spacetraveler.interaction.GrabVolumeShape
import com.spacetraveler.interaction.adapter.GrabVolumeRig
import com.spacetraveler.interaction.volumeShapes
import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.adapter.MusicBoxSystem
import com.spacetraveler.navsphere.NavAnchorHandGrab
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.telescope.adapter.TelescopeAssemblyRig
import java.util.Locale
import java.util.concurrent.Executor

/** 只画实际蓄力或已抓住的部位。单纯接触、松开和取消均不留光晕。 */
class GrabVolumeHost(private val executor: Executor) {
    private var rig: GrabVolumeRig? = null
    private var warmingStarted = false
    private val hint = GrabUnlockHint(executor)
    private val entries = ArrayList<GrabVolumeEntry>(4)
    var enabled: Boolean = true
        private set

    fun setEnabled(on: Boolean): String {
        enabled = on
        if (!on) reset()
        return if (on) "抓握光晕已开启（解锁中黄色，抓住绿色）" else "抓握光晕已关闭"
    }

    private fun add(partId: String, shells: List<GrabShell>, charge: GrabHold.Charge? = null) {
        if (shells.isNotEmpty()) entries.add(GrabVolumeEntry(partId, charge, shells.flatMap { it.volumeShapes() }, 1f))
    }

    private fun add(partId: String, shell: GrabShell?, charge: GrabHold.Charge? = null) {
        if (shell != null) add(partId, listOf(shell), charge)
    }

    internal fun advance(content: SpatialViewContent?, frame: CabinGrabFrame): Unit = with(frame) {
        if (!enabled || content == null) return@with
        if (!warmingStarted) {
            warmingStarted = true
            executor.execute { GrabVolumeRig.prewarm() }
        }
        entries.clear()
        cockpit?.forEachActivePart(::add)
        furniture.activePartId()?.let { add(it, furniture.calibrationShell(it), furniture.charge) }
        porthole.activePartId()?.let { add(it, porthole.activeShell(), porthole.charge) }
        telescope.activePartId()?.let { add(it, telescope.activeShell(), telescope.charge) }
        add(GrabCatalog.telescopeScreen.id, optics?.heldScreenShell())
        add(GrabCatalog.telescopeTube.id, optics?.heldTubeShell())
        add(GrabCatalog.musicBox.id, music?.heldInstrumentShell())
        tablet.activePartId()?.let { add(it, tablet.debugShells(it)) }
        navAnchor.activePartId()?.let { add(it, navAnchor.debugShells(it), navAnchor.charge) }
        if (entries.isNotEmpty() && rig == null) rig = GrabVolumeRig.attach(content)
        rig?.render(entries)
        hint.render(content, entries.firstNotNullOfOrNull { it.charge }, eyeM, texts)
    }

    fun statusLine(): String {
        val head = "抓握体积层=${if (enabled) "开" else "关"} 显示=${entries.size} 个部位 实例=${rig?.slotCount ?: 0}"
        return head + entries.joinToString("；") { entry ->
            val phase = entry.charge?.let { "黄色 ${ReadoutTexts.Chinese.grabUnlock(it.secondsLeft)}" } ?: "绿色"
            " ${entry.partId} $phase ${entry.shapes.firstOrNull()?.let(::describeShape).orEmpty()}"
        }
    }

    fun reset() {
        entries.clear()
        rig?.hide()
        hint.hide()
    }

    fun close() {
        entries.clear()
        hint.close()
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
    val eyeM: Vec3,
    val texts: ReadoutTexts,
) {
    fun arbitrate(host: GrabArbitrationHost, deltaSeconds: Float) =
        host.advance(deltaSeconds, cockpit, furniture, porthole, telescope, tablet, navAnchor)

    fun render(host: GrabVolumeHost, content: SpatialViewContent?) = host.advance(content, this)
}
