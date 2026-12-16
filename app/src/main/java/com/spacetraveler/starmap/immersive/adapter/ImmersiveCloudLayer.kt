package com.spacetraveler.starmap.immersive.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.immersive.ImmersiveFieldView

/** 每层最多持有一个实体。同一批粒子移动时只写变换，跨过投影阈值才替换网格。 */
internal class ImmersiveCloudLayer(
    private val name: String,
    private val root: Entity,
    private val createMaterial: () -> UnlitMaterial,
    private val onBuild: (String, Long) -> Unit,
) {
    var entity: ModelEntity? = null
        private set
    var uploads: Int = 0
        private set
    private var mesh: MeshResource? = null
    private var material: UnlitMaterial? = null
    private var particles: List<*>? = null
    private var extra: List<*>? = null
    private var projection: ImmersiveFieldView? = null
    private var hasGeometry = false
    private var lastCenter: Vec3? = null
    private var lastScale = 0f
    private var lastOpacity = -1f

    fun hide() {
        entity?.components?.get(ModelComponent::class.java)?.let { if (it.isVisible) it.isVisible = false }
    }

    fun update(
        data: List<*>,
        view: ImmersiveFieldView,
        center: Vec3 = Vec3.ZERO,
        opacity: Float = 1f,
        additional: List<*>? = null,
        fixedRadius: Float? = null,
        coarseClip: Boolean = false,
        build: () -> MeshModel?,
    ) {
        if (data.isEmpty() && additional.isNullOrEmpty()) return hide()
        val changed = data != particles || additional != extra
        val old = projection
        // 固定几何没有视差重投影。整批在盒内时只写根变换，局部越界时精确更新裁剪。
        val reproject = if (fixedRadius == null) view.needsProjection(old) else if (coarseClip) {
            old == null || old.cut != view.cut || old.half != view.half ||
                kotlin.math.abs(view.scale / old.scale - 1f) >= 0.045f || old.offset.distanceTo(view.offset) >= 0.025f
        } else {
            old == null || old.cut != view.cut || (view.half != old.half || view.offset != old.offset || view.scale != old.scale) &&
                !(view.contains(fixedRadius) && old.contains(fixedRadius))
        }
        val focusChanged = view.focus?.changed(old?.focus) ?: (old?.focus != null)
        if (changed || reproject || focusChanged) {
            val startedAt = System.nanoTime()
            val model = build()
            if (model != null) {
                // 以裁剪盒在批次空间的包围盒覆盖全部可见点，避免二次扫描顶点。
                val extent = fixedRadius ?: (view.half * 1.42f / view.scale)
                val origin = if (fixedRadius != null) Vector3.ZERO else (-view.offset / view.scale).toVector3()
                val bounds = BoundingBox(origin, Vector3(extent, extent, extent))
                val current = mesh
                if (current == null) {
                    val mat = createMaterial()
                    val resource = MeshResource.createWithMeshModel(model, bounds, name)
                    val created = ModelEntity(mesh = resource, material = mat).apply { setName(this@ImmersiveCloudLayer.name) }
                    root.addChild(created)
                    mesh = resource
                    material = mat
                    entity = created
                } else {
                    current.replaceWithMeshModel(model, bounds)
                }
                uploads++
            }
            particles = data
            extra = additional
            hasGeometry = model != null
            projection = view
            if (changed) onBuild(name, startedAt)
        }
        if (!hasGeometry) return hide()
        val model = entity ?: return
        if (center != lastCenter || view.scale != lastScale) {
            model.components[TransformComponent::class.java]?.apply {
                if (center != lastCenter) setPosition(center.toVector3())
                if (view.scale != lastScale) setScaleVector(Vector3(view.scale, view.scale, view.scale))
            }
            lastCenter = center
            lastScale = view.scale
        }
        if (lastOpacity != opacity) {
            material?.setOpacity(opacity.coerceIn(0f, 1f))
            lastOpacity = opacity
        }
        model.components[ModelComponent::class.java]?.let { if (!it.isVisible) it.isVisible = true }
    }
}
