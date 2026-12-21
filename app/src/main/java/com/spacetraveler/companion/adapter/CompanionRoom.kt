package com.spacetraveler.companion.adapter

import com.spacetraveler.companion.CompanionAirspace
import com.spacetraveler.companion.CompanionMesh
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.adapter.RoomMesh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 与遮挡体共享只读快照。扫描被撤回或标定变更时，旧任务不能写回。 */
internal class CompanionRoom(private val scope: CoroutineScope, val space: CompanionAirspace) {
    private var source: List<RoomMesh> = emptyList()
    private var job: Job? = null

    fun update(snapshot: List<RoomMesh>, eye: Vec3) {
        if (snapshot === source) return
        job?.cancel()
        source = snapshot
        if (snapshot.isEmpty()) {
            space.mesh = null
            return
        }
        job = scope.launch {
            val grid = withContext(Dispatchers.Default) {
                val result = CompanionMesh(eye)
                for (anchor in snapshot) {
                    ensureActive()
                    val points = anchor.vertices.map(anchor::point)
                    val faces = anchor.indices
                    for (i in faces.indices step 3) {
                        if (i % 768 == 0) ensureActive()
                        result.triangle(points[faces[i]], points[faces[i + 1]], points[faces[i + 2]])
                    }
                }
                result
            }
            if (snapshot === source) space.mesh = grid
        }
    }
}
