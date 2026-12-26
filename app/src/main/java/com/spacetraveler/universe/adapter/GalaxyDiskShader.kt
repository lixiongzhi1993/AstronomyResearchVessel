package com.spacetraveler.universe.adapter

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.galaxy.GalaxyDiskProperties
import com.spacetraveler.galaxy.GalaxyPointLod
import com.spacetraveler.platform.quatFromTo
import java.util.Locale

/**
 * 星系**底盘**的着色器版本：一块四边形 + `ShaderGraphMaterial`，盘面逐像素现画。
 *
 * ## 它替代了什么
 *
 * 原来底盘是 `GalaxyBake.impostor` 在 CPU 上烘出来的 32² 贴片（设备实测 1.3 s，
 * 且 32² 是唯一塞得进 3 s 光斑窗口的档，KB C67）。现在盘面分辨率等于窗面像素数，
 * **烘焙不再发生**。
 *
 * ## 为什么星点不在这里
 *
 * 星点是 6 k 个带三维位置的四边形（有视差），仍由 [GalaxyModelRig.showStarsOnly]
 * 建。一个 mesh 只能挂一个材质，所以底盘与星点是**两个实体**，
 * 由 [GalaxyModelView] 一起摆位（ADR-0022 §2.1 写了三条理由）。
 *
 * ## 与 CPU 版的共同契约
 *
 * 位置（`placeAt`）、曝光（`setExposure`）、拉线（`setStretch`）、可见性（`setVisible`）
 * 的语义与 [GalaxyModelRig] 完全一致 —— 两者可以互换，调用方不需要分支。
 *
 * ## 线程
 *
 * 全部方法只在主线程调用（要碰 ECS）。材质加载是同步的（bundle 已被缓存时是毫秒级）。
 */
class GalaxyDiskShader(
    private val content: SpatialViewContent,
    /** 共享宇宙世界（舷窗 Portal 的那棵树）；`null` = 世界还没建（见 [GalaxyModelRig]）。 */
    private val universeWorld: (() -> Entity?)? = null,
) {

    /** 单位四边形网格（object 空间 ±0.5，见 [createGalaxyDiskQuadMeshModel]）。 */
    private var mesh: MeshResource? = null

    /** 盘面材质（`Custom Function` 现画；参数逐个由 [applyProperties] 写入）。 */
    private var material: ShaderGraphMaterial? = null

    /** 场景里的那一个实体。 */
    private var entity: Entity? = null

    /** 实体当前挂在哪个世界根下（`null` = 挂在房间 content 上）。 */
    private var hostedWorld: Entity? = null

    /** 盘半径（米）：实体缩放 = 2 × 它（着色器按「盘半径 = 1」工作）。 */
    private var diskRadiusM = 1f

    /** 当前曝光倍率（参数 `CustomFunction_Default_14`）。 */
    private var exposure = 1f

    /** 当前拉线倍率（沿视线方向 +Z 拉伸，见 [GalaxyModelRig.setStretch]）。 */
    private var stretch = 1f

    /**
     * 当前原地放大倍率（2026-12-11 起：逼近不再收缩距离，只放大模型）。
     *
     * 与星点那一侧同一套语义，见 [GalaxyModelRig.setScale]。
     */
    private var modelScale = 1f

    /** 当前可见性（只在 [setVisible] 里改；**不要**每帧切，见 KB 的 `isVisible` 坑）。 */
    private var visible = true

    /** 是否已经建好（建好之后 [show] 才会跳过重建）。 */
    val isBuilt: Boolean get() = entity != null

    /** 模型是否挂在共享宇宙世界下（`false` = 还在房间 content 上，窗外看不见）。 */
    val hostedInUniverseWorld: Boolean get() = hostedWorld != null

    /**
     * 建出底盘并挂进场景（**覆盖**之前那一块）。
     *
     * @param properties 着色器参数（纯数据，见 `galaxyDiskPropertiesOf`）
     * @param diskRadiusM 盘半径的渲染尺寸（米）
     * @return 是否建成；失败返回 `false`（调用方退回 CPU 底盘，不许画成空场景）
     */
    fun show(properties: GalaxyDiskProperties, diskRadiusM: Float, lensStrength: Float = 0f): Boolean {
        val startedAtNanos = System.nanoTime()
        close()
        this.diskRadiusM = diskRadiusM

        val builtMesh = runCatching {
            MeshResource.createWithMeshModel(
                createGalaxyDiskQuadMeshModel(),
                galaxyDiskQuadBoundingBox(),
                ENTITY_NAME,
            )
        }.onFailure {
            Log.w(TAG, "GALAXY-DISK: 网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: return false
        mesh = builtMesh

        val builtMaterial = loadMaterial() ?: run {
            Log.w(TAG, "GALAXY-DISK: 材质不可用，底盘退回 CPU 烘贴片")
            close()
            return false
        }
        material = builtMaterial
        // 混合方式用 **ADD**：盘面是一块自发光的玻璃板，`色 0` 的区域必须"什么都不加"，
        // 房间才透得出来（与星点同一约定）。
        //
        // ## 2026-11-16 更正：ADD 一直是能用的，
        // 当初"ADD 一个像素都不出"的结论是**包围盒 bug 的假象**
        //
        // 早先测到 `BlendingMode.ADD` 下盘面零像素（A/B 逐像素差 0.155/255），
        // 于是改成 `TRANSPARENT` + 常量不透明度，并把"ADD 不可用"写进了注释。
        // 真正的根因是 `galaxyDiskQuadBoundingBox()` 写成了 `[0, +0.85]³`（几何是 ±0.5）：
        // 盒子中心偏到 +0.425 之后，`inputs:space = "object"` 的 `fragPos` 整体带偏移，
        // 盘算出来几乎全黑 —— 黑 + ADD = 什么都不加，看起来就像"ADD 不生效"。
        // 盒子改成对称后，同一份材质 ADD 立刻正常：整幅画面均值回到房间水平
        // （103.01 → 105.59），盘面实测椭圆轴比 **0.458**（配方 0.45）。
        //
        // `TRANSPARENT` 才是真正不能用的那个：平台读不到着色器的逐像素 alpha
        // （`.usda` 里 `inputs:opacity` 只能给常量），整块四边形按不透明画，
        // 盘外的黑就成了一块盖住房间的黑板（实测整幅均值 40.24）。
        builtMaterial.setBlendingMode(BlendingMode.ADD)
        // 盘面是叠光层，四边形的透明区域也不得遮掉红移水幕和星点。
        builtMaterial.setDepthWrite(false)
        // 双面：盘面是"一块发光的面"，从侧面看也不能消失（与 CPU 版同一约定）
        builtMaterial.setCullingMode(MaterialCullingMode.NONE)

        val builtEntity = runCatching {
            ModelEntity(mesh = builtMesh, material = builtMaterial).apply { setName(ENTITY_NAME) }
        }.onFailure {
            Log.w(TAG, "GALAXY-DISK: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() ?: run {
            close()
            return false
        }
        entity = builtEntity

        val world = universeWorld?.invoke()
        if (world != null) {
            world.addChild(builtEntity)
            hostedWorld = world
        } else {
            content.addRoomEntity(builtEntity)
            hostedWorld = null
        }
        applyTransform()
        setVisible(visible)
        if (!applyProperties(properties, lensStrength)) {
            Log.w(TAG, "GALAXY-DISK: 参数没有全部写入（画面可能不对，但通道是通的）")
        }
        val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
        Log.i(
            TAG,
            "GALAXY-DISK: 着色器底盘建件 ${millis} ms（盘半径 ${diskRadiusM} m，" +
                "轴比 ${properties.axisRatio}，臂 ${properties.armCount}，种子相位 ${properties.seedOffset}）",
        )
        return true
    }

    /**
     * 换一份参数（同一个目标重新逼近时用；不重建网格与实体）。
     *
     * @return 是否全部写入
     */
    fun updateProperties(properties: GalaxyDiskProperties): Boolean = applyProperties(properties)

    /**
     * 运行期改混合方式（**只给调试探针用**，产品路径固定 [BlendingMode.ADD]）。
     *
     * ## 为什么需要它
     *
     * 2026-11-16 首次上机时底盘**一点都没画出来**（A/B 逐像素差 0.155/255），
     * 而同一套 `Custom Function` 通道在 `SurfaceShaderProbe` 里用 `OPAQUE` 是出图的。
     * 于是把"混合方式"单独拨一档，就能把"材质 / 着色器算错了"与"混合把颜色乘没了"分开，
     * 不必每试一档重装一次包。
     *
     * @param mode `add` / `opaque` / `alpha`（`alpha` = `TRANSPARENT`，走 alpha 混合）
     * @return 是否认得这个模式并写入成功
     */
    fun setBlendingMode(mode: String): Boolean {
        val material = material ?: return false
        val blending = when (mode.lowercase(Locale.US)) {
            "add" -> BlendingMode.ADD
            "opaque" -> BlendingMode.OPAQUE
            "alpha", "transparent" -> BlendingMode.TRANSPARENT
            else -> return false
        }
        val written = runCatching { material.setBlendingMode(blending) }
            .onFailure { Log.w(TAG, "GALAXY-DISK: 改混合失败 -> ${it.message}") }
            .isSuccess
        Log.i(TAG, "GALAXY-DISK: 混合 -> $blending（${if (written) "已写" else "写失败"}）")
        return written
    }

    /**
     * 运行期改 `debugMode` 端口（0 正常 / 1 亮度灰度 / 2 只有星点 / 3 半径分档 /
     * 4 纯品红 / 5 本地坐标分档 / 6 纯绿 / 7 参数体检 / 8 半径体检 /
     * 9 坐标×2 读数 / 10 三轴绝对读数）。
     *
     * 用途同上：灰度档能把"画面是黑"归因到颜色计算，而不是混合与摆位。
     *
     * @param debugMode 档位（超范围按 0–10 夹住）
     * @return 是否写入成功
     */
    fun setDebugMode(debugMode: Float): Boolean {
        val material = material ?: return false
        val value = debugMode.coerceIn(0f, DEBUG_MODE_MAX)
        val written = runCatching { material.setParameter(PARAMETER_DEBUG, value) }
            .onFailure { Log.w(TAG, "GALAXY-DISK: 写 debugMode 失败 -> ${it.message}") }
            .isSuccess
        Log.i(TAG, "GALAXY-DISK: debugMode -> $value（${if (written) "已写" else "写失败"}）")
        return written
    }

    /**
     * 把底盘摆到 Stage 某点，并让它正对观察者。
     *
     * 与 [GalaxyModelRig.placeAt] 同一套：四边形的 +Z 转到"指向观察者"。
     *
     * @param centerM 盘心（Stage 坐标，米）
     * @param towardViewerM 从盘心指向观察者的方向（不必归一化）
     */
    fun placeAt(centerM: Vector3, towardViewerM: Vector3) {
        val transform = entity?.components?.get(TransformComponent::class.java)
        if (transform == null) {
            Log.w(TAG, "GALAXY-DISK: 实体没有变换组件，摆位被跳过（底盘会停在原点）")
            return
        }
        transform.setPosition(centerM)
        if (towardViewerM.length() < MINIMUM_DIRECTION_LENGTH) return
        runCatching { transform.setQuaternion(quatFromTo(Vector3.FORWARD, towardViewerM.normalize())) }
            .onFailure { Log.w(TAG, "GALAXY-DISK: 设置朝向失败 -> ${it.message}") }
    }

    /** 设置曝光倍率（与 [GalaxyModelRig.setExposure] 同义：底盘整体乘一个系数）。 */
    fun setExposure(exposure: Float) {
        this.exposure = exposure.coerceIn(0f, MAX_EXPOSURE)
        applyExposure()
    }

    /**
     * 设置沿**视线方向**的拉伸倍率（逼近第 ⑤ 段"拉出直线光束"）。
     *
     * 盘面是 z = 0 的一张平面，沿 z 拉伸看不出变化；这里仍然写进缩放，
     * 是为了让"两个实体共用一套变换"这条约定成立（星点那侧要靠它拉成亮条）。
     */
    fun setStretch(stretch: Float) {
        this.stretch = stretch.coerceIn(1f, MAX_STRETCH)
        applyTransform()
    }

    /**
     * 设置**原地放大**倍率（逼近第 ④ 段；与星点那一侧同一个量）。
     *
     * 底盘四边形的缩放 = `2 × 盘半径 × 倍率`，因为着色器按"盘半径 = 1"工作
     * （见 [createGalaxyDiskQuadMeshModel]）。
     *
     * @param scale 均匀放大倍率（`1` = 建件尺寸）
     */
    fun setScale(scale: Float, worldScale: Float = 1f) {
        this.modelScale = scale.coerceIn(MIN_SCALE, MAX_SCALE) * worldScale
        applyTransform()
    }

    /** 显示 / 隐藏（不释放资源）。 */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        val model = entity?.components?.get(ModelComponent::class.java) ?: return
        model.isVisible = visible
    }

    /**
     * 迁到**当前**的共享宇宙世界根下（幂等；世界重建后必须调）。
     *
     * 与 [GalaxyModelRig.ensureUniverseHosted] 同一件事：世界在换房间 / 重扫时会被重建，
     * 旧根下的实体不再进渲染树。
     */
    fun ensureUniverseHosted() {
        val entity = entity ?: return
        val world = universeWorld?.invoke()
        if (world === hostedWorld) return
        val previous = hostedWorld
        if (previous != null) {
            runCatching { previous.removeChild(entity) }
                .onFailure { Log.w(TAG, "GALAXY-DISK: 从旧宇宙世界摘除失败 -> ${it.message}") }
        } else {
            runCatching { content.removeRoomEntity(entity) }
                .onFailure { Log.w(TAG, "GALAXY-DISK: 从房间摘除失败 -> ${it.message}") }
        }
        if (world == null) {
            content.addRoomEntity(entity)
            hostedWorld = null
            return
        }
        world.addChild(entity)
        hostedWorld = world
    }

    /** 释放整件资源（幂等；先摘实体再关网格 / 材质）。 */
    fun close() {
        entity?.let { current ->
            val world = hostedWorld
            if (world != null) {
                runCatching { world.removeChild(current) }
                    .onFailure { Log.w(TAG, "GALAXY-DISK: 从宇宙世界摘除实体失败 -> ${it.message}") }
            } else {
                runCatching { content.removeRoomEntity(current) }
                    .onFailure { Log.w(TAG, "GALAXY-DISK: 摘除实体失败 -> ${it.message}") }
            }
        }
        entity = null
        hostedWorld = null
        mesh?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "GALAXY-DISK: 释放网格失败 -> ${it.message}") }
        }
        mesh = null
        material?.let { current ->
            runCatching { current.close() }
                .onFailure { Log.w(TAG, "GALAXY-DISK: 释放材质失败 -> ${it.message}") }
        }
        material = null
    }

    /** 把缩放与朝向写回实体（盘半径 = 2 × 半边 × 放大倍率；`stretch` 只作用在 z 上）。 */
    private fun applyTransform() {
        val transform = entity?.components?.get(TransformComponent::class.java) ?: return
        val diameter = diskRadiusM * 2f * modelScale
        runCatching { transform.setScaleVector(Vector3(diameter, diameter, stretch)) }
            .onFailure { Log.w(TAG, "GALAXY-DISK: 设置缩放失败 -> ${it.message}") }
    }

    /** 曝光写进参数（着色器最后一行乘它）。 */
    private fun applyExposure() {
        val material = material ?: return
        runCatching { material.setParameter(PARAMETER_EXPOSURE, exposure) }
            .onFailure { Log.w(TAG, "GALAXY-DISK: 写曝光失败 -> ${it.message}") }
    }

    /**
     * 逐个端口写参数，并读回校验一个（其余端口同一通道）。
     *
     * 端口顺序必须与 `galaxyDisk.glsl` 的形参顺序一致（`.usda` 里的
     * `inputs:Default_N`）；写错一位不会报错，只会画出一张错的盘。
     *
     * @return 是否全部写入且读回一致
     */
    private fun applyProperties(properties: GalaxyDiskProperties, lensStrength: Float = 0f): Boolean {
        val material = material ?: return false
        val values = listOf(
            PARAMETER_AXIS_RATIO to properties.axisRatio,
            PARAMETER_DISK_SCALE to properties.diskScaleNorm,
            PARAMETER_BULGE to properties.bulgeNorm,
            PARAMETER_BAR_LENGTH to properties.barLengthNorm,
            PARAMETER_BAR_WIDTH to properties.barWidthNorm,
            PARAMETER_BAR_ANGLE to properties.barAngleDeg,
            PARAMETER_ARM_COUNT to properties.armCount,
            PARAMETER_ARM_PITCH to properties.armPitchDeg,
            PARAMETER_ARM_START to properties.armStartNorm,
            PARAMETER_ARM_WIDTH to properties.armWidthNorm,
            PARAMETER_ARM_BOOST to properties.armBoost,
            PARAMETER_DUST to properties.dustStrength,
            PARAMETER_SEED to properties.seedOffset,
            PARAMETER_EXPOSURE to exposure,
            PARAMETER_DEBUG to 0f,
            "CustomFunction_Default_16" to lensStrength,
        )
        var allWritten = true
        for ((name, value) in values) {
            runCatching { material.setParameter(name, value) }.onFailure {
                allWritten = false
                Log.w(TAG, "GALAXY-DISK: setParameter($name, $value) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        // 读回：`setParameter` 名字写错时可能静默忽略，不抛异常（KB 06 §4.0.4.1）。
        // 必须用带 Class 的重载，无参版本会抛 `Unsupported parameter type: Object`。
        val readBack = runCatching {
            material.getParameter(PARAMETER_AXIS_RATIO, Float::class.javaObjectType) as? Float
        }.getOrNull()
        if (readBack != null && readBack != properties.axisRatio) {
            Log.w(TAG, "GALAXY-DISK: 参数回读不一致 轴比写入 ${properties.axisRatio} 读出 $readBack")
            allWritten = false
        }
        return allWritten
    }

    /** 从资产包加载盘面材质；失败返回 `null` 并记日志。 */
    private fun loadMaterial(): ShaderGraphMaterial? {
        val bundle = bundle() ?: return null
        return runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, MATERIAL_PATH) }
            .onFailure {
                Log.w(
                    TAG,
                    "GALAXY-DISK: loadFromAssetBundle($MATERIAL_PATH) 失败 -> " +
                        "${it.javaClass.simpleName}: ${it.message}",
                )
            }
            .getOrNull()
    }

    companion object {

        /** 与全局一致的日志标签。 */
        private const val TAG = "SpaceTraveler"

        /** 实体名（从实体列表里一眼认出来）。 */
        private const val ENTITY_NAME = "GalaxyDiskShader"

        /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
        private const val BUNDLE_URL = "asset://editor-asset.bundle"

        /** bundle 内全路径（叶子名不行，KB 06 §4.0.3）。 */
        // 2026-11-16 诊断：临时指向已验证能出图的 TerrainProbeScene 材质（验"四边形本身画不画"）。
        private const val MATERIAL_PATH = "Scenes/GalaxyDiskScene/Root/GalaxyDisk/GalaxyDiskMaterial"

        /** 端口 → 材质参数名（顺序与 GLSL 形参一致）。 */
        private const val PARAMETER_AXIS_RATIO = "CustomFunction_Default_1"
        private const val PARAMETER_DISK_SCALE = "CustomFunction_Default_2"
        private const val PARAMETER_BULGE = "CustomFunction_Default_3"
        private const val PARAMETER_BAR_LENGTH = "CustomFunction_Default_4"
        private const val PARAMETER_BAR_WIDTH = "CustomFunction_Default_5"
        private const val PARAMETER_BAR_ANGLE = "CustomFunction_Default_6"
        private const val PARAMETER_ARM_COUNT = "CustomFunction_Default_7"
        private const val PARAMETER_ARM_PITCH = "CustomFunction_Default_8"
        private const val PARAMETER_ARM_START = "CustomFunction_Default_9"
        private const val PARAMETER_ARM_WIDTH = "CustomFunction_Default_10"
        private const val PARAMETER_ARM_BOOST = "CustomFunction_Default_11"
        private const val PARAMETER_DUST = "CustomFunction_Default_12"
        private const val PARAMETER_SEED = "CustomFunction_Default_13"
        private const val PARAMETER_EXPOSURE = "CustomFunction_Default_14"
        private const val PARAMETER_DEBUG = "CustomFunction_Default_15"

        /**
         * `debugMode` 上限。必须与 `galaxyDisk.glsl` 里最高的一档一致
         * （当前最高是 10 = 三轴绝对读数）；写超上限会被夹住，表现为"切档没反应"。
         */
        private const val DEBUG_MODE_MAX = 10f

        /** 曝光上限（与 `GalaxyModelRig.MAX_EXPOSURE` 同值：再高整盘变白饼）。 */
        private const val MAX_EXPOSURE = 3f

        /** 拉线上限（与 `GalaxyModelRig.MAX_STRETCH` 同值）。 */
        private const val MAX_STRETCH = 12f

        /** 放大上限（与 `GalaxyModelRig.MAX_SCALE` 同值：两侧必须同一个上限）。 */
        private const val MAX_SCALE = GalaxyPointLod.MAX_IN_PLACE_SCALE

        /** 放大下限（与 `GalaxyModelRig.MIN_SCALE` 同值）。 */
        private const val MIN_SCALE = 0.001f

        /** 方向退化下限（米）。 */
        private const val MINIMUM_DIRECTION_LENGTH = 1e-4f

        /** 资产包缓存：本进程只 `AssetBundle.load` 一次（每次 load 都要读盘）。 */
        @Volatile private var cachedBundle: AssetBundle? = null

        /** 取资产包（懒加载 + 进程内缓存）；拿不到返回 `null`。 */
        private fun bundle(): AssetBundle? {
            cachedBundle?.let { return it }
            val loaded = runCatching { AssetBundle.load(BUNDLE_URL) }
                .onFailure {
                    Log.w(TAG, "GALAXY-DISK: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull() ?: return null
            cachedBundle = loaded
            return loaded
        }

        /**
         * 组合根用：这一次运行能不能走着色器底盘。
         *
         * 判据是"材质真的能加载"（不是"bundle 里有这个文件"）——
         * 材质加载会完整解析节点图，失败形态与运行时一致。
         *
         * @return 能走返回 `true`；否则 `false`（并已记日志，组合根据此退回 CPU 烘贴片）
         */
        fun isAvailable(): Boolean {
            val bundle = bundle() ?: return false
            return runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, MATERIAL_PATH) }
                .onFailure {
                    Log.w(
                        TAG,
                        "GALAXY-DISK: 着色器底盘不可用（$MATERIAL_PATH）-> " +
                            "${it.javaClass.simpleName}: ${it.message}",
                    )
                }
                .getOrNull() != null
        }
    }
}

