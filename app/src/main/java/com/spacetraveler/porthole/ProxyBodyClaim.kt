package com.spacetraveler.porthole

import com.spacetraveler.surface.SurfaceBandSpec
import com.spacetraveler.universe.SkyBody

/**
 * 在窗外天体表里认领"生产者描述的那一颗天体"（`Planet.name` / `Moon.name`）。
 *
 * ## 为什么不能直接比 `SkyBody.label`
 *
 * `SkyBody.label` 是**显示名**：生成行星系里它是 `VirtualDesignation.planetNameOf(...)` 的代号
 * （例：`(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b`），而生产者的 `Planet.name` 是
 * `"$systemId $letter"`（例：`chart:group/1014/g0/s4 b`）。两者只在母星系里恰好相同
 * （BUG-0117 的同一课：T2 曲壳带曾这么写，整片生成宇宙都进不了带）。
 *
 * 这里是这条判据的**第三个**漏掉的消费者（前两个是 T2 认领与接近评估，见 BUG-0178 / BUG-0180）：
 * 只比 `label` 时，生成行星系里的行星**永远升不到 T1 球面代理**，≥ 12° 仍是一张平贴片。
 *
 * 认领口径统一走 [SkyBody.matchesBodyName]：**有 `bodyId` 就只认它**，`bodyId == null`
 * 的老快照才退回比 `label`（与 `systemBodyTargetsOf` 同一条规则）。
 *
 * @param bodies 本帧的窗外天体（`updateCruiseSkyBodies` 摊出来的那份，主星在前）
 * @param producedName 生产者的天体名（`Planet.name` / `Moon.name`）
 * @return 认领到的天体；没有这一颗时 `null`
 */
internal fun proxyBodyClaimOf(bodies: List<SkyBody>, producedName: String): SkyBody? =
    bodies.firstOrNull { it.matchesBodyName(producedName) }

/** 只记录本帧已完成摆位的实体。圆面和星环按生产名建件，球面、遮挡体和淡入按显示名建件。 */
internal class ProxyFrameVisibility {
    private val spheres = HashSet<String>()
    private val discs = HashSet<String>()
    private val rings = HashSet<String>()

    fun showDisc(body: SkyBody) {
        val id = body.bodyId ?: body.label
        discs += id
        rings += id
    }

    fun showSphere(body: SkyBody) {
        spheres += body.label
        rings += body.bodyId ?: body.label
    }

    fun sphereVisible(label: String) = label in spheres
    fun discVisible(id: String) = id in discs
    fun ringVisible(id: String) = id in rings
}

/**
 * 圆面接管的最小半角（度）。
 *
 * 低于这个角径，天体在 2064 px 宽的舷窗里只有**几像素**（1.2° ≈ 30 px），
 * 逐像素着色器与 128 px 级烘焙贴片的差别看不出来，而每颗天体一份材质 / 42 个端口的
 * 代价照付。取 1.2° 覆盖到"能看出圆面轮廓"的那一档（地球 ≈ 高度 3.4 万 km 以内）。
 */
internal const val MIN_DISC_HALF_ANGLE_DEG = 1.2

/** 已完成逐窗注视与停留判定。只有圆面和球面都不可能接管时才省去投影计算。 */
internal fun skipProxyPlacement(halfAngle: Float, requestedSphere: Boolean, preparing: Boolean): Boolean =
    !preparing && !requestedSphere && halfAngle < MIN_DISC_HALF_ANGLE_DEG &&
        halfAngle < SurfaceBandSpec.T0_T1_BOUNDARY_DEG

/**
 * 逐帧位置和半角会变，生产者标识的顺序通常不变。只缓存顺序和下标，
 * 不保留上一帧的天体对象。遇到重复标识时保持 firstOrNull 的首项语义。
 */
internal class ProxyBodyIndex {
    private val order = ArrayList<String>()
    private val positions = HashMap<String, Int>()

    /** 每帧只校验一次，换系、增删、调序或修改标识后才重建。 */
    fun prepare(bodies: List<SkyBody>) {
        if (order.size == bodies.size && order.indices.all { i ->
                order[i] == (bodies[i].bodyId ?: bodies[i].label)
            }) return
        clear()
        for (i in bodies.indices) {
            val key = bodies[i].bodyId ?: bodies[i].label
            order.add(key)
            positions.putIfAbsent(key, i)
        }
    }

    /** 总是读取当前帧的几何属性。 */
    fun find(bodies: List<SkyBody>, key: String): SkyBody? = positions[key]?.let { bodies[it] }

    /** 舞台释放时不再保留生成天体标识。 */
    fun clear() {
        positions.clear()
        order.clear()
    }
}
