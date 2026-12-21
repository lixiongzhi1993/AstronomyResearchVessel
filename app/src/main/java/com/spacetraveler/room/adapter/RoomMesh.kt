package com.spacetraveler.room.adapter

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.mesh.MeshAnchor
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.room.RoomPose
import com.spacetraveler.room.RoomReferenceSet
import java.util.UUID

/** Owned local geometry plus one absolute R_from_mesh. Never retain the SDK's mutable anchor. */
internal class RoomMesh(
    val anchorUUID: UUID,
    val pose: RoomPose,
    val scale: Vector3,
    val vertices: List<Vector3>,
    val indices: List<Int>,
    val semantics: List<SemanticLabelType>,
) {
    val position = pose.p.toVector3()
    val quaternion = pose.q.run { Quat(x, y, z, w) }

    fun point(v: Vector3) = pose.point(
        com.spacetraveler.math.Vec3(v.x * scale.x, v.y * scale.y, v.z * scale.z)
    )
}

internal fun MeshAnchor.snapshot(roomFromStage: RoomPose, structuralOnly: Boolean = false): RoomMesh? {
    val labels = semantics.orEmpty().toList()
    if (structuralOnly && !RoomReferenceSet.couldBeStructural(labels) { it.name }) return null
    val t = transform ?: return null
    val p = t.position ?: return null
    val q = t.quaternion ?: return null
    val stage = RoomPose.checked(p.toVec3(), FlightQuat(q.x, q.y, q.z, q.w)) ?: return null
    val scale = t.scale ?: Vector3.ONE
    if (!scale.toVec3().lengthSquared().isFinite() || minOf(scale.x, scale.y, scale.z) <= 0f) return null
    val points = vertices?.map { v ->
        if (!v.toVec3().lengthSquared().isFinite()) return null
        Vector3(v.x, v.y, v.z)
    } ?: return null
    val faces = indices?.toList() ?: return null
    if (faces.isEmpty() || faces.size % 3 != 0 || faces.any { it !in points.indices }) return null
    return RoomMesh(anchorUUID, roomFromStage * stage, Vector3(scale.x, scale.y, scale.z),
        points, faces, labels)
}
