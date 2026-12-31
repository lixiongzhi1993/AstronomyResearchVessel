package com.spacetraveler.tablet

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.spacetraveler.cockpit.CockpitLayout
import com.spacetraveler.cockpit.adapter.CockpitAssemblyRig
import com.spacetraveler.math.Vec3
import com.spacetraveler.companion.adapter.CompanionSystem
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.adapter.StageToContentFrame
import com.spacetraveler.musicbox.adapter.MusicBoxSystem
import com.spacetraveler.placement.CabinItem
import com.spacetraveler.placement.CabinPose
import com.spacetraveler.placement.CabinPoseArchive
import com.spacetraveler.placement.CabinPoseCodec
import com.spacetraveler.platform.CabinLayoutStore
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.starmap.adapter.StarMapSandboxHost
import com.spacetraveler.starmap.immersive.adapter.ImmersiveStarMapHost

/** One save per object, including all three independently movable cockpit roots.
 * Never interpret the old absolute Stage coordinates as headset offsets. */
internal class CabinLayoutSession(context: Context, private val deployed: MutableSet<HudInventoryItem>) {
    companion object {
        private const val PREFERENCES_NAME = "cabin_head_poses_v1"

        fun clearSavedLayout(context: Context) {
            // 旧平板位姿仍用作 tabletVisible 的缺省值，两代存档必须一起清。
            CabinLayoutStore.clear(context)
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        }
    }

    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private var pinned = false
    private var recallHead: CabinPose? = null
    private val archive: CabinPoseArchive = CabinPoseArchive(CabinItem.entries.mapNotNull { item ->
        val raw = runCatching { preferences.getString(item.name, null) }.getOrNull()
        CabinPoseCodec.decode(item, raw)?.let { item to it }
    }.toMap()) { item, poses ->
        save(item, poses)
        Log.i("SpaceTraveler", "CABIN-SAVE: $item deployed=${poses.isNotEmpty()}")
    }
    val restored get() = archive.restored
    private var nextSampleMs = 0L
    private var lastHead: CabinPose? = null
    private var launchHead: CabinPose? = null
    private var playerRestoreFailed = false

    init {
        // 旧版只记录平板位姿，有有效位置的旧档沿用已放出状态。
        if (preferences.getBoolean("tabletVisible", CabinLayoutStore.loadTablet(context) != null)) {
            deployed.add(HudInventoryItem.TABLET)
        }
        for ((item, row) in listOf(
            CabinItem.GEAR to HudInventoryItem.COCKPIT_GEAR,
            CabinItem.CHART to HudInventoryItem.STAR_MAP,
        )) {
            if (archive.deployed(item, row in deployed)) deployed.add(row) else deployed.remove(row)
        }
    }

    private fun save(item: CabinItem, poses: List<CabinPose>) {
        val encoded = CabinPoseCodec.encode(poses)
        val edit = preferences.edit().putString(item.name, encoded)
        if (item == CabinItem.GEAR) {
            archive.gearReference()?.let { edit.putString("gearOffsets", CabinPoseCodec.encode(it)) }
        } else {
            val current = archive.current(item)
            if (pinned && current != null) edit.putString("room_${item.name}", CabinPoseCodec.encode(current))
            else edit.remove("room_${item.name}")
        }
        edit.apply()
    }

    private fun restoreFixed(item: CabinItem, origin: CabinPose): CabinPose? {
        val legacy = archive.restore(item, origin)?.single() ?: return null
        if (!pinned) return legacy
        val key = "room_${item.name}"
        CabinPoseCodec.decode(item, preferences.getString(key, null))?.singleOrNull()?.let { return it }
        preferences.edit().putString(key, CabinPoseCodec.encode(listOf(legacy))).apply()
        return legacy
    }

    fun recallGear(head: CabinPose, cockpit: CockpitAssemblyRig?) {
        recallHead = head
        if (cockpit == null) return
        val roots = listOf(GrabCatalog.console, GrabCatalog.throttle, GrabCatalog.joystick)
            .mapNotNull { cockpit.grabFixture(it.id) }
        if (roots.size != 3) return
        val saved = CabinPoseCodec.decode(CabinItem.GEAR, preferences.getString("gearOffsets", null))
        val poses = archive.recalledGear(head, saved?.takeIf { it.size == 3 })
        if (poses != null) {
            poses.zip(roots).forEach { (pose, root) ->
                root.placeAt(pose.point.toVector3())
                root.setQuat(pose.rotation)
            }
            if (preferences.getString("GEAR", null) == "off") {
                preferences.edit().putString("GEAR", CabinPoseCodec.encode(checkNotNull(archive.gearReference()))).apply()
            }
        } else {
            val forward = head.rotation.rotate(Vec3.FORWARD)
            val yaw = kotlin.math.atan2(-forward.x, -forward.z)
            val center = head.point + head.rotation.rotate(Vec3(0f, -.38f, -.62f))
            cockpit.moveGearTo(CockpitLayout.gearCenterForBox(center, yaw), yaw)
        }
        recallHead = null
    }

    fun sample(
        frame: StageToContentFrame?,
        source: HmdPoseSource?,
        cockpit: CockpitAssemblyRig?,
        chart: StarMapSandboxHost,
        immersive: ImmersiveStarMapHost?,
        box: MusicBoxSystem?,
        bird: CompanionSystem?,
        flush: Boolean,
        anchored: Boolean,
    ) {
        pinned = anchored
        val now = SystemClock.elapsedRealtime()
        if (frame == null || (flush && lastHead == null) || (!flush && now < nextSampleMs)) return
        nextSampleMs = now + 200L
        val visible = HudInventoryItem.TABLET in deployed
        if (preferences.getBoolean("tabletVisible", !visible) != visible) {
            preferences.edit().putBoolean("tabletVisible", visible).apply()
        }
        val measured = source?.current()?.takeUnless { source.lastReadUsedFallbackPosition }
        val head = if (measured != null) {
            CabinPose(frame.toContent(measured.positionM), frame.toContentRotation(measured.rotation).normalized())
                .also { lastHead = it }
        } else if (flush) lastHead ?: return else return

        // 各模型异步就绪。始终用同一帧头显还原整套布局，加载期间转头不会拆散相对位置。
        val origin = launchHead ?: head.also { launchHead = it }
        fun observe(item: CabinItem, poses: List<CabinPose>) = archive.observe(item, poses, head, now, flush)
        if (HudInventoryItem.COCKPIT_GEAR !in deployed) {
            observe(CabinItem.GEAR, emptyList())
        } else if (cockpit != null) {
            recallHead?.let { recallGear(it, cockpit) }
            val roots = listOf(GrabCatalog.console, GrabCatalog.throttle, GrabCatalog.joystick)
                .mapNotNull { cockpit.grabFixture(it.id) }
            if (roots.size == 3) {
                archive.restore(CabinItem.GEAR, origin)?.zip(roots)?.forEach { (pose, root) ->
                    root.placeAt(pose.point.toVector3())
                    root.setQuat(pose.rotation)
                }
                val poses = roots.mapNotNull { root ->
                    val point = root.positionM() ?: return@mapNotNull null
                    CabinPose(point.toVec3(), root.rootQuat()?.normalized() ?: return@mapNotNull null)
                }
                if (poses.size == 3) observe(CabinItem.GEAR, poses)
            }
        }
        if (HudInventoryItem.STAR_MAP !in deployed) {
            observe(CabinItem.CHART, emptyList())
        } else {
            restoreFixed(CabinItem.CHART, origin)?.let {
                if (immersive != null) immersive.restorePlacement(it.point, it.rotation)
                else chart.restorePlacement(it.point, it.rotation)
            }
            val pose = if (immersive != null) immersive.placement.let { CabinPose(it.centerM, it.rotation) }
                else CabinPose(chart.placedAnchorStageM().toVec3(), chart.placementRotation)
            observe(CabinItem.CHART, listOf(pose))
        }
        if (box != null) {
            restoreFixed(CabinItem.PLAYER, origin)?.let {
                box.summonAt(it.point, it.rotation, restoring = true)
                playerRestoreFailed = !box.isSummoned
            }
            val pose = box.instrumentCalibrationPose()?.let { CabinPose(it.first, it.second) }
            if (pose != null) deployed.add(HudInventoryItem.RECORD_PLAYER)
            else deployed.remove(HudInventoryItem.RECORD_PLAYER)
            if (pose != null) playerRestoreFailed = false
            if (!playerRestoreFailed) observe(CabinItem.PLAYER, listOfNotNull(pose))
        }
        if (bird != null) {
            restoreFixed(CabinItem.PERCH, origin)?.let { bird.summon(it.point, it.rotation) }
            // The perch asset loads asynchronously. A missing rig during load is not a stow.
            if (!bird.summoned) observe(CabinItem.PERCH, emptyList())
            else bird.perchBaseM()?.let {
                observe(CabinItem.PERCH, listOf(CabinPose(it, bird.perchRotation())))
            }
        }
    }
}
