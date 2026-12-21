package com.spacetraveler.platform

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.spacetraveler.room.RoomPose
import java.util.WeakHashMap

/** Main thread only. Only the cabin SpatialView opts in. Never edit a platform-owned parent. */
internal class RoomWorldRoot private constructor(content: SpatialViewContent) {
    val entity = Entity().apply { setName("RoomWorldRoot") }
    var contentFromRoom = RoomPose.Identity
        private set

    init { content.addEntity(entity) }

    fun place(pose: RoomPose) {
        val transform = checkNotNull(entity.components[TransformComponent::class.java])
        val q = pose.q
        transform.setQuaternion(Quat(q.x, q.y, q.z, q.w))
        transform.setPosition(pose.p.toVector3())
        contentFromRoom = pose
    }

    companion object {
        private val rooms = WeakHashMap<SpatialViewContent, RoomWorldRoot>()
        fun install(content: SpatialViewContent) = rooms.getOrPut(content) { RoomWorldRoot(content) }
        fun of(content: SpatialViewContent) = rooms[content]
    }
}

/** New entities inherit the latest absolute calibration, including late asynchronous assets. */
internal fun SpatialViewContent.addRoomEntity(entity: Entity) {
    val room = RoomWorldRoot.of(this)
    if (room == null) addEntity(entity) else check(room.entity.addChild(entity))
}

internal fun SpatialViewContent.removeRoomEntity(entity: Entity) {
    val room = RoomWorldRoot.of(this)
    if (room == null) removeEntity(entity) else room.entity.removeChild(entity)
}
