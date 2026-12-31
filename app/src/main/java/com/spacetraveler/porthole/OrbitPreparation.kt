package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemOrbitRings
import com.spacetraveler.platform.PendingResource
import com.spacetraveler.universe.AsteroidBelts
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.adapter.OrbitRingBuffer
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import com.spacetraveler.universe.adapter.orbitRingBoundingBox
import java.util.concurrent.Executors

/** 空间线程只保存一个最新位置。投影线程只读取不可变星系模型和飞行快照。 */
internal class OrbitPreparation {
    private data class View(
        val system: PlanetarySystem, val cruise: SystemCruiseState, val direction: Vec3, val lock: String?,
    )

    private var current: View? = null
    private var latest: View? = null
    private val job = PendingResource<Unit, List<OrbitRingPath>>(worker) {}

    fun offer(system: PlanetarySystem, cruise: SystemCruiseState, direction: Vec3, lock: String?) {
        if (current?.let { it.system !== system || it.lock != lock } == true) reset()
        latest = View(system, cruise, direction, lock)
    }

    fun poll(): List<OrbitRingPath>? {
        val output = job.take(Unit)
        if (output != null) {
            if (output.isFailure) {
                if (latest == null) latest = current
                android.util.Log.w("SpaceTraveler", "ORBIT: 投影失败，保留原网格", output.exceptionOrNull())
            }
            current = null
        }
        val next = latest
        if (current == null && next != null) {
            latest = null
            current = next
            job.request(Unit) {
                android.os.Trace.beginSection("ST/cruiseOrbitPaths")
                try {
                    val paths = SystemOrbitRings.pathsOf(next.system, next.cruise, next.direction, next.lock) +
                        SystemOrbitRings.moonPathsOf(next.system, next.cruise, next.direction, next.lock)
                    val belt = AsteroidBelts.beltOf(next.system.id)
                    if (belt == null) paths else paths + SystemOrbitRings.beltPathsOf(belt, next.cruise, next.direction)
                } finally {
                    android.os.Trace.endSection()
                }
            }
        }
        return output?.getOrNull()
    }

    fun reset() {
        job.clear()
        current = null
        latest = null
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor { Thread(it, "ST-OrbitPaths").apply { isDaemon = true } }
    }
}

/** 每组各用一份几何缓冲，两个轮换网格各自保存已上传的索引，禁止交叉复用索引状态。 */
internal class OrbitMeshWriter(private val meshName: String, private val streamName: String = meshName) {
    constructor(group: Int) : this("OrbitRings$group", "Orbit$group")

    private val buffer = OrbitRingBuffer()
    private val streams = LinkedHashMap<MeshResource, DynamicSkyMesh>()

    fun build(paths: List<OrbitRingPath>, radius: Float, back: MeshResource?): MeshResource {
        val bounds = orbitRingBoundingBox(radius)
        if (back == null) {
            return MeshResource.createWithMeshModel(createOrbitRingMeshModel(paths, radius), bounds, meshName)
        }
        val stream = streams.getOrPut(back) { DynamicSkyMesh(back, streamName) }
        if (streams.size > 2) streams.remove(streams.keys.first())
        buffer.build(paths, radius)
        check(stream.replaceOrbit(buffer, bounds) { createOrbitRingMeshModel(paths, radius) })
        return back
    }
}
