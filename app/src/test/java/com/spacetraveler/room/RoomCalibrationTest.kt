package com.spacetraveler.room

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.placement.CabinItem
import com.spacetraveler.placement.CabinPose
import com.spacetraveler.placement.CabinPoseArchive
import com.spacetraveler.room.occlusion.PortholeAperture
import org.junit.Assert.*
import org.junit.Test

class RoomCalibrationTest {
    @Test fun recoverySkipsOnlyUnrelatedGeometry() {
        fun candidate(vararg labels: String) = RoomReferenceSet.couldBeStructural(labels.toList()) { it }
        assertFalse(candidate())
        assertFalse(candidate("TABLE", "SOFA", "UNKNOWN"))
        for (label in listOf("WALL", "FLOOR", "CEILING")) {
            assertTrue(candidate(label))
            assertTrue(candidate("TABLE", "TABLE", label))
        }
    }

    private fun pose(x: Float, y: Float, z: Float, yaw: Float, pitch: Float = 0f, roll: Float = 0f) =
        RoomPose(Vec3(x,y,z), FlightQuat.fromLocalEuler(yaw.rad(), pitch.rad(), roll.rad()))
    private fun Float.rad() = this * (Math.PI / 180.0).toFloat()
    private val reference = pose(.6f,1.4f,-1.7f,-43f,7f,-2f)
    private val stage = pose(1.2f,-.17f,-.82f,67f,4f,-3f)
    private val content = pose(.04f,.02f,-.256f,-15f,2f)
    private val window = pose(1f,1.5f,-3f,20f)
    private fun close(a: RoomPose, b: RoomPose) = assertTrue("$a != $b", a.near(b,.0001f,.05f))

    private fun RoomCalibration.commit(
        root: RoomPose, physical: RoomPose, force: Boolean = false, source: String = "world",
    ): Boolean {
        request(0, force)
        assertFalse(confirm(epoch, 250, root, source, physical))
        assertFalse(confirm(epoch, 350, root, source, physical))
        assertTrue(confirm(epoch, 450, root, source, physical))
        return finish(root)
    }

    @Test fun walkingAndTurningTogetherNeverRecallOrInterruptAnActiveCheck() {
        val state = RoomCalibration()
        assertFalse(state.commit(content, RoomPose.Identity))
        val epoch = state.epoch
        var time = 0L
        repeat(100) { i ->
            // Simultaneous translation and yaw, including gaps close to the old 150 ms limit.
            time += if (i % 2 == 0) 145_000_000L else 16_000_000L
            val head = pose((i % 8) * .24f, 1.65f, -.02f * i, 32f * i)
            state.observeHead(head.p, head.q.rotate(Vec3.FORWARD), time)
            assertFalse(state.pending)
            assertFalse(state.recall)
            assertEquals(epoch, state.epoch)
            assertFalse(state.stageChanged(RoomPose.Identity))
        }
        state.request(0)
        val ticket = state.epoch
        assertFalse(state.confirm(ticket, 250, content, "world", RoomPose.Identity))
        state.observeHead(Vec3.ZERO, Vec3.RIGHT, time + 50_000_000L)
        assertFalse(state.confirm(ticket, 350, content, "world", RoomPose.Identity))
        assertTrue(state.confirm(ticket, 450, content, "world", RoomPose.Identity))
        assertFalse(state.finish(content))
    }

    @Test fun contentOffsetAndOrdinaryRelocalizationDoNotBringControlsToTheHead() {
        val state = RoomCalibration()
        assertFalse(state.commit(content * stage, stage))
        assertFalse(state.commit(stage, stage))
        val correction = pose(.06f, .01f, 0f, 3f) * stage
        assertTrue(state.stageChanged(correction))
        assertFalse(state.commit(correction, correction))
        close(correction, state.applied)
        assertFalse(state.commit(correction, correction, source = "mesh"))
        assertTrue(state.commit(correction, correction, force = true))
        assertFalse(state.commit(correction, correction))
    }

    @Test fun confirmedRebaseRecallsOnceEvenIfSdkCompensatesTheContentRoot() {
        for (source in listOf("world", "mesh")) {
            val state = RoomCalibration()
            assertFalse(state.commit(content, RoomPose.Identity, source = source))
            for (change in listOf(pose(.8f, 0f, 0f, 0f), pose(.8f, 0f, 0f, 65f))) {
                val root = roomRootPose(content * change.inverse(), change * reference, reference)
                close(content, root)
                assertTrue(state.commit(root, change, source = source))
                assertFalse(state.commit(root, change, source = source))
            }
        }
    }

    @Test fun transientReferenceOutlierAndFailedCalibrationLeaveNoDeferredRecall() {
        val state = RoomCalibration()
        assertFalse(state.commit(content, RoomPose.Identity))
        state.request(0)
        val ticket = state.epoch
        assertFalse(state.confirm(ticket, 250, content, "world", stage))
        assertFalse(state.confirm(ticket, 350, content, "world", RoomPose.Identity))
        assertFalse(state.confirm(ticket, 450, content, "world", RoomPose.Identity))
        assertTrue(state.confirm(ticket, 550, content, "world", RoomPose.Identity))
        assertFalse(state.finish(content))
        state.request(1000, true)
        assertTrue(state.expired(6000))
        assertFalse(state.finish())
        assertFalse(state.commit(content, RoomPose.Identity))
    }

    @Test fun persistentStructuralReferencesAreBoundToOwnerAndRejectAmbiguousRecovery() {
        val owner = java.util.UUID.randomUUID()
        val refs = (1..4).map { RoomReference(java.util.UUID.randomUUID(), "WALL", it.toLong(), pose(it.toFloat(),0f,1f,25f)) }
        val encoded = RoomReferenceSet.encode(owner, refs)
        val saved = RoomReferenceSet.decode(owner, encoded)
        assertTrue(RoomReferenceSet.decode(java.util.UUID.randomUUID(), encoded).isEmpty())
        assertTrue(RoomReferenceSet.decode(owner, encoded + ",bad").isEmpty())
        val live = refs.map { it.copy(pose = stage * it.pose) }
        close(stage, RoomReferenceSet.locate(saved, live, false)!!.pose)
        assertNull(RoomReferenceSet.locate(saved, live.take(2) + refs.takeLast(2), false))
        val newIds = live.map { it.copy(id = java.util.UUID.randomUUID()) }
        assertNull(RoomReferenceSet.locate(saved, newIds, false))
        close(stage, RoomReferenceSet.locate(saved, newIds, true)!!.pose)
        assertNull(RoomReferenceSet.locate(saved, newIds.map { it.copy(geometry = 1L) }, true))
    }

    @Test fun emulatorRebootNeedsAllThreeDistinctStructuralMeshes() {
        val saved = listOf("WALL", "FLOOR", "CEILING").mapIndexed { i, name ->
            RoomReference(java.util.UUID.randomUUID(), name, i.toLong(), pose(0f, i.toFloat(), 2f, 30f))
        }
        val live = saved.map { it.copy(id = java.util.UUID.randomUUID(), pose = stage * it.pose) }
        close(stage, RoomReferenceSet.locate(saved, live, true)!!.pose)
        assertNull(RoomReferenceSet.locate(saved, live, false))
        assertNull(RoomReferenceSet.locate(saved, live.take(2), true))
        assertNull(RoomReferenceSet.locate(saved, live.take(2) + live.last().copy(geometry = 50), true))
        assertNull(RoomReferenceSet.locate(saved, live.take(2) + saved.last(), true))
        assertNull(RoomReferenceSet.locate(saved, live + saved.first(), true))
    }

    @Test fun absoluteRootAndInverseKeepLocalLayoutThroughOneHundredResets() {
        val transforms = listOf(stage, pose(1.2f,.15f,-.8f,0f), RoomPose.Identity) +
            listOf(30f,90f,180f,-90f,181f,-181f,360f).map { pose(0f,0f,0f,it) }
        val points = listOf(window, reference, pose(-.4f,0f,2f,20f), pose(2f,1f,.9f,-10f))
        val state = RoomCalibration()
        for (change in transforms) {
            val current = change * reference
            val root = roomRootPose(content, current, reference)
            repeat(100) {
                state.request(0)
                assertFalse(state.confirm(state.epoch,250,root,"world"))
                assertFalse(state.confirm(state.epoch,350,root,"world"))
                assertTrue(state.confirm(state.epoch,450,root,"world"))
                state.finish(root)
                close(content * change, state.applied)
                for (item in points) {
                    close(change * item, content.inverse() * state.applied * item)
                    close(item, state.applied.inverse() * content * change * item)
                }
            }
        }
    }

    @Test fun movedPlayerAndHandRaySeeSameApertureAndRegeneratedGeometry() {
        val root = roomRootPose(content, stage * reference, reference)
        val roomFromStage = root.inverse() * content
        val player = pose(2f,1.65f,0f,90f)
        close(player, roomFromStage * (stage * player))
        val hand = window.point(Vec3(0f,0f,.8f))
        val ray = (window.p - hand).normalized()
        val origin = roomFromStage.point(stage.point(hand))
        val direction = roomFromStage.q.rotate(stage.q.rotate(ray))
        assertTrue((origin + direction * .8f).distanceTo(window.p) <= .0001f)
        val normal = window.q.rotate(-Vec3.FORWARD)
        val opening = PortholeAperture.circle(window.p, normal, .4f)
        val rebuilt = roomFromStage * (stage * window)
        val a = rebuilt.point(Vec3(-.15f,-.1f,0f))
        val b = rebuilt.point(Vec3(.15f,-.1f,0f))
        val c = rebuilt.point(Vec3(0f,.2f,0f))
        assertTrue(opening.shouldCarveTriangle(a,b,c))
        assertFalse(opening.shouldCarveTriangle(a+Vec3.UP,b+Vec3.UP,c+Vec3.UP))
        assertEquals(0f, roomFromStage.point(stage.point(Vec3.RIGHT)).y, .0001f)
    }

    @Test fun sdkOffsetChangeAloneDoesNotRebaseTheRoomTwice() {
        val first = roomRootPose(content, stage * reference, reference)
        val sdkAlreadyCorrected = stage.inverse()
        val next = roomRootPose(sdkAlreadyCorrected, stage * reference, reference)
        close(RoomPose.Identity, next)
        close(first.inverse() * content, next.inverse() * sdkAlreadyCorrected)
        close(window, next.inverse() * sdkAlreadyCorrected * stage * window)
    }

    @Test fun staleResponsesTimeoutAndInvalidSamplesPreserveLastGoodMapping() {
        val state = RoomCalibration()
        state.finish(stage)
        state.request(0,true)
        val stale = state.epoch
        state.request(150)
        assertTrue(state.recall)
        assertFalse(state.confirm(stale,500,reference,"world"))
        assertFalse(state.confirm(state.epoch,500,reference,"world"))
        assertFalse(state.confirm(state.epoch,600,null,"world"))
        assertFalse(state.confirm(state.epoch,700,reference,"world"))
        assertFalse(state.confirm(state.epoch,800,reference,"mesh"))
        assertFalse(state.confirm(state.epoch,900,reference,"mesh"))
        assertTrue(state.expired(5000))
        assertFalse(state.confirm(state.epoch,5100,reference,"mesh"))
        state.finish()
        close(stage,state.applied)
        assertFalse(state.pending)
        assertNull(RoomPose.checked(Vec3.ZERO, FlightQuat.IDENTITY, false))
        assertNotNull(RoomPose.checked(Vec3.ZERO, FlightQuat.IDENTITY, true))
        assertNull(RoomPose.checked(Vec3(Float.NaN,0f,0f), FlightQuat.IDENTITY))
        assertNull(RoomPose.checked(Vec3.ZERO, FlightQuat(0f,0f,0f,Float.POSITIVE_INFINITY)))
        assertNull(RoomPose.checked(Vec3.ZERO, FlightQuat(0f,0f,0f,0f)))
    }

    @Test fun noiseAntipodalQuaternionsAndUnstableTracking() {
        val state = RoomCalibration()
        val noise = pose(.002f,0f,0f,.1f)
        assertFalse(state.meaningful(noise))
        assertTrue(state.meaningful(pose(.004f,0f,0f,.2f)))
        assertFalse(state.drift(pose(.004f,0f,0f,.2f)))
        assertTrue(state.drift(pose(.026f,0f,0f,0f)))
        val minus = stage.q.run { stage.copy(q = FlightQuat(-x,-y,-z,-w)) }
        close(stage,minus)
        state.request(0)
        assertFalse(state.confirm(state.epoch,220,stage,"world"))
        assertFalse(state.confirm(state.epoch,250,stage,"world"))
        assertFalse(state.confirm(state.epoch,350,reference,"world"))
        assertFalse(state.confirm(state.epoch,450,stage,"world"))
        assertFalse(state.confirm(state.epoch,550,minus,"world"))
        assertTrue(state.confirm(state.epoch,650,stage,"world"))
    }

    @Test fun meshMajorityRejectsSplitRoomsAndSingleFurniture() {
        val refs = listOf(window, reference, content)
        val majority = refs.map { (stage * it) * it.inverse() }
        val vote = meshConsensus(majority + window)!!
        close(stage,vote.pose)
        assertEquals(3,vote.accepted)
        assertEquals(4,vote.matched)
        assertNull(meshConsensus(listOf(stage, stage, reference, reference)))
        assertNull(meshConsensus(listOf(stage)))
        assertNull(meshConsensus(emptyList()))
    }

    @Test fun stowBeforeAutosaveRetainsLatestAdjustmentAcrossRestart() {
        val old = List(3) { CabinPose(reference.p, reference.q) }
        val edited = listOf(content, reference, stage).map { CabinPose(it.p, it.q) }
        val head = CabinPose(window.p, window.q)
        val archive = CabinPoseArchive(mapOf(CabinItem.GEAR to old)) { _, _ -> }
        archive.observe(CabinItem.GEAR, archive.restore(CabinItem.GEAR, head)!!, head, 0)
        archive.observe(CabinItem.GEAR, edited.map { it.restoredAt(head) }, head, 100)
        archive.observe(CabinItem.GEAR, emptyList(), head, 200)
        val restarted = CabinPoseArchive(mapOf(CabinItem.GEAR to emptyList())) { _, _ -> }
        val recalled = restarted.recalledGear(head, archive.gearReference())!!
        recalled.forEachIndexed { i, pose -> assertTrue(edited[i].unchanged(pose.relativeTo(head))) }
    }

    @Test fun controlsRecallAllThreeOffsetsEvenAfterStowWithoutTouchingFixedItems() {
        fun RoomPose.cabin() = CabinPose(p,q)
        val offsets = listOf(content, reference, window).map { it.cabin() }
        val initial = mapOf(CabinItem.GEAR to offsets, CabinItem.CHART to listOf(window.cabin()))
        val writes = mutableListOf<CabinItem>()
        val archive = CabinPoseArchive(initial) { item, _ -> writes.add(item) }
        archive.observe(CabinItem.GEAR, emptyList(),reference.cabin(),0)
        writes.clear()
        repeat(100) {
            val player = pose(2f,1.65f,0f,90f+it).cabin()
            val recalled = archive.recalledGear(player, null)!!
            assertEquals(3,recalled.size)
            recalled.forEachIndexed { i, item -> assertTrue(offsets[i].unchanged(item.relativeTo(player))) }
            archive.observe(CabinItem.GEAR,recalled,player,it*20000L,true)
        }
        assertTrue(writes.isEmpty())
        assertTrue(archive.restore(CabinItem.CHART, RoomPose.Identity.cabin())!!.single().unchanged(window.cabin()))
    }
}
