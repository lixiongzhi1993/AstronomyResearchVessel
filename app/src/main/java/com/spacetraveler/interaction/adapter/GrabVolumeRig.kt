package com.spacetraveler.interaction.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.interaction.GrabMode
import com.spacetraveler.interaction.GrabVolumeEntry
import com.spacetraveler.interaction.GrabVolumeShape
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 抓握判定区的**半透明体积层**（调试观察用，`grab volume on`）。
 *
 * ## 它画什么
 *
 * 每一帧把 [GrabVolumeEntry] 里的图元画成半透明实心体：即时抓握 = 浅绿 70%，
 * 自锁定抓握 = 浅黄 70%（用户 2026-12-09 指定）。体积**就是**判定用的那份壳
 * （见 `GrabVolumeShape`），所以"看见的部分抓不到 / 空气里反而抓得到"一眼可辨。
 *
 * ## 为什么不每帧建网格
 *
 * 平台 `MeshResource.createBox/createSphere/createCylinder` 是 0.5 s 级的原生创建
 * （KB §7.4），每帧建会把帧率打死。这里只在第一次需要时建**一套单位形状**，
 * 之后所有实例共用网格，每帧只写变换与颜色：
 *
 * | 形状 | 单位网格 | 缩放 |
 * | --- | --- | --- |
 * | 长方体 | `createBox(0.5, 0.5, 0.5)` = 1 m 立方 | `2 × halfExtents` |
 * | 球 | `createSphere(0.5)` = 半径 0.5 m | 均匀 `2 × radius` |
 * | 圆柱 | `createCylinder(1, 0.5)` = 高 1 m、半径 0.5 m，轴沿局部 `+Y` | `(2r, 2·halfLength, 2r)` |
 *
 * 每个实例一份材质（淡出进度各不相同，不能共用底色）。
 *
 * ## 默认关闭
 *
 * 组合根只在 `grab volume on` 之后调用 [render]。关掉时 [render] 立刻收到空表，
 * 所有实例隐藏、不产生任何每帧开销（只遍历已建实例置 `isVisible = false` 一次）。
 */
class GrabVolumeRig private constructor(
    private val content: SpatialViewContent,
    private val unitMeshes: UnitMeshes,
) {

    /** 实例池：按需增长，最多 `MAX_SLOTS` 个（部位数 × 复合壳段数）。 */
    private val slots = ArrayList<Slot>(INITIAL_SLOT_COUNT)

    /** 上一帧画出的实例数（只用来避免重复写 `isVisible`）。 */
    private var paintedSlots: Int = 0

    /**
     * 画一帧。
     *
     * @param entries 本帧要画的抓握区（空表 = 全部隐藏）
     */
    fun render(entries: List<GrabVolumeEntry>) {
        var used = 0
        for (entry in entries) {
            if (entry.opacity <= MIN_VISIBLE_OPACITY) continue
            val tint = tintOf(entry.mode)
            for (shape in entry.shapes) {
                if (used >= MAX_SLOTS) break
                val slot = slotAt(used) ?: continue
                used += 1
                paint(slot, shape, tint, entry.opacity)
            }
        }
        // 上一帧画过、这一帧没用到的一律隐藏（只碰真正变化的那些）
        if (used < paintedSlots) {
            for (index in used until paintedSlots) {
                slots.getOrNull(index)?.setVisible(false)
            }
        }
        paintedSlots = used
    }

    /** 立刻收起整层（关开关 / 场景重建 / 释放时用）。 */
    fun hide() {
        for (slot in slots) slot.setVisible(false)
        paintedSlots = 0
    }

    /** 释放共享网格（`SpatialViewContent` 生命周期结束时调一次）。 */
    fun close() {
        hide()
        slots.clear()
        // 单位网格是进程级全局资源，**不 close**：转全局后常驻到进程结束，
        // 这里关掉会让下一次挂载撞 closed MeshResource（见 `UnitMeshes` 的类注释）。
    }

    /** 已建实例数（日志用）。 */
    val slotCount: Int
        get() = slots.size

    /**
     * 取第 [index] 个实例；不够就新建一个。
     *
     * @return `null` = 平台拒绝建实体（不抛：没有体积层也应该能继续抓握）
     */
    private fun slotAt(index: Int): Slot? {
        while (slots.size <= index) {
            if (slots.size >= MAX_SLOTS) return null
            val slot = newSlot(slots.size) ?: return null
            slots.add(slot)
        }
        return slots[index]
    }

    /** 新建一个实例（实体 + 独立材质）。 */
    private fun newSlot(index: Int): Slot? =
        runCatching {
                val material =
                    UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                        // 双面：从体积外面也要能看见"包到哪"
                        setCullingMode(MaterialCullingMode.NONE)
                        // 不写深度：体积是叠加层，写深度会把后面更近的半透明件咬掉
                        setDepthWrite(false)
                        // 关掉深度测试：抓握壳是「包住模型的皮」，与模型几乎同面/z-fighting，
                        // 开深度测试时模型正面会把整块壳吃掉（2026-12-09 模拟器实测：
                        // 平板壳中心=(0.566,1.570,-0.566) 与板心一致，但半透明块一个像素都不出）。
                        // 关掉之后壳恒在模型之上，既能看见"区域在哪"，也能一眼看出它是否盖住模型。
                        setDepthTest(false)
                        setApplyToneMapping(false)
                        setBaseColor(INSTANT_TINT)
                    }
                val entity =
                    ModelEntity(mesh = unitMeshes.box, material = material).apply {
                        setName("GrabVolume$index")
                    }
                val transform = entity.components[TransformComponent::class.java]
                val model = entity.components[ModelComponent::class.java]
                transform?.setScaleVector(Vector3(0f, 0f, 0f))
                model?.isVisible = false
                content.addEntity(entity)
                Slot(entity, transform, model, material)
            }
            .onFailure { Log.w(TAG, "抓握体积层：建实例失败 -> ${it.message}") }
            .getOrNull()

    /**
     * 把一个图元写进实例：换网格、写变换、写底色。
     *
     * 换网格是"换引用"（`ModelComponent` 改指向共享 `MeshResource`），不重建资源。
     */
    private fun paint(slot: Slot, shape: GrabVolumeShape, tint: Color4, opacity: Float) {
        val mesh =
            when (shape) {
                is GrabVolumeShape.Box -> unitMeshes.box
                is GrabVolumeShape.Sphere -> unitMeshes.sphere
                is GrabVolumeShape.Cylinder -> unitMeshes.cylinder
            }
        slot.setMesh(mesh)
        when (shape) {
            is GrabVolumeShape.Box -> {
                val basis = frameOf(shape.rightAxis, shape.upAxis, shape.forwardAxis)
                slot.setPose(
                    positionM = shape.centerM,
                    rotation = basis,
                    scale =
                        Vector3(
                            (shape.halfExtentsM.x * 2f).coerceAtLeast(MIN_SIZE_M),
                            (shape.halfExtentsM.y * 2f).coerceAtLeast(MIN_SIZE_M),
                            (shape.halfExtentsM.z * 2f).coerceAtLeast(MIN_SIZE_M),
                        ),
                )
            }

            is GrabVolumeShape.Sphere -> {
                val diameter = (shape.radiusM * 2f).coerceAtLeast(MIN_SIZE_M)
                slot.setPose(
                    positionM = shape.centerM,
                    rotation = FlightQuat.IDENTITY,
                    scale = Vector3(diameter, diameter, diameter),
                )
            }

            is GrabVolumeShape.Cylinder -> {
                val diameter = (shape.radiusM * 2f).coerceAtLeast(MIN_SIZE_M)
                // 圆柱网格的轴是局部 +Y：把局部 +Y 转到 shape.axisM，另两轴取任一组正交基
                val basis = cylinderFrameOf(shape.axisM)
                slot.setPose(
                    positionM = shape.centerM,
                    rotation = basis,
                    scale = Vector3(diameter, (shape.halfLengthM * 2f).coerceAtLeast(MIN_SIZE_M), diameter),
                )
            }
        }
        slot.setTint(tint, opacity)
    }

    /** 实例：一个实体 + 它的变换 / 模型组件 + 独立材质。 */
    private class Slot(
        private val entity: ModelEntity,
        private val transform: TransformComponent?,
        private val model: ModelComponent?,
        private val material: UnlitMaterial,
    ) {

        /** 当前指向的网格（判"要不要换"用；避免每帧写同一个引用）。 */
        private var mesh: MeshResource? = null

        /** 当前可见性（避免每帧写 `isVisible`）。 */
        private var visible: Boolean = false

        /** 换网格（同一份网格不重复写）。 */
        fun setMesh(next: MeshResource) {
            if (mesh === next) return
            mesh = next
            runCatching { model?.mesh = next }
        }

        /** 写位置 / 姿态 / 缩放。 */
        fun setPose(positionM: Vec3, rotation: FlightQuat, scale: Vector3) {
            runCatching {
                transform?.setPosition(positionM.toVector3())
                transform?.setQuaternion(Quat(rotation.x, rotation.y, rotation.z, rotation.w))
                transform?.setScaleVector(scale)
            }
            setVisible(true)
        }

        /** 写底色与不透明度。 */
        fun setTint(tint: Color4, opacity: Float) {
            runCatching {
                material.setBaseColor(
                    Color4(tint.red, tint.green, tint.blue, tint.alpha * opacity.coerceIn(0f, 1f)),
                )
            }
            setVisible(true)
        }

        /** 显隐（幂等）。 */
        fun setVisible(next: Boolean) {
            if (visible == next) return
            visible = next
            runCatching { model?.isVisible = next }
        }
    }

    companion object {

        /** 日志标签：与项目其它模块同一串。 */
        private const val TAG = "SpaceTraveler"

        /**
         * 实例上限：当前 14 个部位，复合壳最多 4 段（舷窗外框），留余量取 64。
         *
         * 超过上限只少画几块，不影响抓握本身 —— 宁可不画，不要在帧循环里建原生网格。
         */
        private const val MAX_SLOTS: Int = 64

        /** 初始实例数：常见一屏只有 1–2 个部位被点亮，先建 4 个。 */
        private const val INITIAL_SLOT_COUNT: Int = 4

        /** 低于这个不透明度就不画（淡出末尾的几帧没必要占实例）。 */
        private const val MIN_VISIBLE_OPACITY: Float = 0.01f

        /** 单轴最小尺寸（米）：避免缩放为 0 的退化变换被平台剔除或除零。 */
        private const val MIN_SIZE_M: Float = 1e-3f

        /** 即时抓握：浅绿 70%（用户 2026-12-09 指定）。 */
        val INSTANT_TINT: Color4 = Color4(0.45f, 0.90f, 0.45f, 0.70f)

        /** 自锁定抓握：浅黄 70%（用户 2026-12-09 指定）。 */
        val SELF_LOCKING_TINT: Color4 = Color4(1.00f, 0.92f, 0.45f, 0.70f)

        /** 按语义取底色。 */
        fun tintOf(mode: GrabMode): Color4 =
            when (mode) {
                GrabMode.INSTANT -> INSTANT_TINT
                GrabMode.SELF_LOCKING -> SELF_LOCKING_TINT
            }

        /**
         * 建可视层（只在第一次 `grab volume on` 时调）。
         *
         * @param content 场景内容容器
         * @return 失败返回 `null`（没有可视层也能抓握，只是看不到壳）
         */
        fun attach(content: SpatialViewContent): GrabVolumeRig? =
            runCatching {
                    val meshes = UnitMeshes.shared()
                    Log.i(TAG, "抓握体积层：已挂上（复用进程级单位盒/球/圆柱）")
                    GrabVolumeRig(content, meshes)
                }
                .onFailure { Log.w(TAG, "抓握体积层：创建失败 -> ${it.message}") }
                .getOrNull()
    }
}

/**
 * 三种单位形状的网格（**进程级**共用一份）。
 *
 * ## 为什么必须 toGlobal 且永不 close
 *
 * 同一份 `MeshResource` 会被**多个** `ModelEntity` 引用（每个抓握壳一个实例）。
 * 平台按引用计数管理：不钉成全局资源时，第一个实体被 `ModelEntity` 接管就把这份网格
 * 判成"已关闭"，第二块壳建实体直接抛
 * `You can't construct ModelComponent with a closed MeshResource`
 * （2026-12-09 模拟器实测：满屏这条 warning，`实例=1` 之后再也不增长，第二块壳永远画不出来）。
 * 与 BUG-0112 / BUG-0114 / BUG-0115 同一机制。
 *
 * 因此：建成后立刻 [MeshResource.toGlobal]，之后**任何路径都不要 close** ——
 * 转全局的资源常驻到进程结束，再 close 会让下一次复用它的人撞 closed。
 *
 * ## 为什么是进程级单例
 *
 * 三份原生网格各约 0.5 s 创建（KB §7.4）。做成单例后，关层 / 换场景 / 重新 `grab volume on`
 * 都不再付这笔创建费，也不存在"上一轮关了、这一轮拿着已关闭资源"的窗口。
 */
private class UnitMeshes(
    val box: MeshResource,
    val sphere: MeshResource,
    val cylinder: MeshResource,
) {

    companion object {

        /** 进程级唯一的一份单位网格（首次用到时创建）。 */
        private val instance: UnitMeshes by lazy { create() }

        /** 取共享单位网格；创建失败会让首次 [lazy] 抛，由 [GrabVolumeRig.attach] 兜住。 */
        fun shared(): UnitMeshes = instance

        /**
         * 建三份单位网格，并逐份转全局资源。
         *
         * 任一创建失败就整体失败（缺一份会画出错形状）；转全局失败只记日志 ——
         * 单实例场景下仍能画，只是将来复用时会撞 closed（那时日志里有据可查）。
         */
        private fun create(): UnitMeshes =
            UnitMeshes(
                box = globalize(MeshResource.createBox(Vector3(0.5f, 0.5f, 0.5f), 0f), "单位盒"),
                sphere = globalize(MeshResource.createSphere(0.5f), "单位球"),
                cylinder = globalize(MeshResource.createCylinder(1f, 0.5f), "单位圆柱"),
            )

        /** 把一份单位网格钉成全局资源（允许多个实体共用）。 */
        private fun globalize(mesh: MeshResource, label: String): MeshResource {
            runCatching { mesh.toGlobal() }
                .onFailure { Log.w(TAG_UNIT_MESHES, "抓握体积层：$label 转全局资源失败 -> ${it.message}") }
            return mesh
        }
    }
}

/**
 * 由三个正交轴求四元数（局部 → 世界）。
 *
 * @param xAxis 局部 `+X` 在世界里的方向
 * @param yAxis 局部 `+Y` 在世界里的方向
 * @param zAxis 局部 `+Z` 在世界里的方向
 * @return 单位四元数；轴退化时返回单位阵（宁可画正，不要抛）
 */
private fun frameOf(xAxis: Vec3, yAxis: Vec3, zAxis: Vec3): FlightQuat {
    if (xAxis.lengthSquared() < MIN_AXIS_SQUARED ||
        yAxis.lengthSquared() < MIN_AXIS_SQUARED ||
        zAxis.lengthSquared() < MIN_AXIS_SQUARED
    ) {
        return FlightQuat.IDENTITY
    }
    return FlightQuat.quatFromBasis(xAxis.normalized(), yAxis.normalized(), zAxis.normalized())
}

/**
 * 圆柱的局部 → 世界姿态：**局部 `+Y` 朝 [axisM]**，另两轴任取一组正交基。
 *
 * 圆柱网格（`createCylinder(1, 0.5)`）的轴线是局部 `+Y`，所以只要把 `+Y` 对准轴线，
 * 绕轴线的滚转对圆柱外形没有影响 —— 任取一组正交基即可，不必与任何"正面"对齐。
 *
 * @param axisM 轴线方向（不必单位化）
 * @return 单位四元数；轴线退化时返回单位阵
 */
private fun cylinderFrameOf(axisM: Vec3): FlightQuat {
    if (axisM.lengthSquared() < MIN_AXIS_SQUARED) return FlightQuat.IDENTITY
    val yAxis = axisM.normalized()
    // 选一条与轴线夹角最大的世界轴当辅助，避免叉积退化
    val helper = if (kotlin.math.abs(yAxis.y) < MAX_HELPER_Y) Vec3.UP else Vec3(1f, 0f, 0f)
    val xAxis = Vec3.cross(helper, yAxis).normalized()
    if (xAxis.lengthSquared() < MIN_AXIS_SQUARED) return FlightQuat.IDENTITY
    // 右手系：z = x × y
    val zAxis = Vec3.cross(xAxis, yAxis).normalized()
    return FlightQuat.quatFromBasis(xAxis, yAxis, zAxis)
}

/** 辅助轴与轴线平行到什么程度就换一条：`|y| >= 0.9` 时改用世界 `+X`。 */
private const val MAX_HELPER_Y: Float = 0.9f

/** 单位网格的日志标签（与项目其它模块同一串，便于 `adb logcat -s SpaceTraveler` 一起看）。 */
private const val TAG_UNIT_MESHES: String = "SpaceTraveler"

/** 轴长平方下限：与 `GrabShell` 的退化判据同一量级。 */
private const val MIN_AXIS_SQUARED: Float = 1e-8f

/** 项目坐标类型 → 平台坐标类型（同一份米制 Stage 坐标）。 */
private fun Vec3.toVector3(): Vector3 = Vector3(x, y, z)
