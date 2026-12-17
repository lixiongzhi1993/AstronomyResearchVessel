package com.spacetraveler.universe.adapter

import com.spacetraveler.math.StructureApproachGeometry
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.galaxy.GalaxyCloud
import com.spacetraveler.galaxy.GalaxyDiskProperties
import com.spacetraveler.galaxy.GalaxyPlate

/**
 * 星系贴脸模型的**两版合一**：星点那一半恒走 CPU，底盘那一半可走 CPU 或着色器。
 *
 * ## 为什么需要这一层
 *
 * 底盘搬 GPU 之后（ADR-0022 §2.1），一件模型变成**两个实体**：
 *
 * | 部件 | 材质 | 谁建 |
 * | --- | --- | --- |
 * | 星点（6 k 个带三维位置的四边形） | `UnlitMaterial` + PSF 图集 | [GalaxyModelRig] |
 * | 底盘（一块四边形，逐像素现画） | `ShaderGraphMaterial`（`Custom Function`） | [GalaxyDiskShader] |
 *
 * 一个 mesh 只能挂一个材质，所以必须拆；拆了之后"摆位 / 曝光 / 拉线 / 可见性"
 * 就有两处要同步 —— 那是最容易漂的地方。这一层把两处收成一处：
 * 调用方（逼近 / 离别）仍然只看见"一件模型"。
 *
 * ## 斜切点只有一个
 *
 * 走不走着色器由构造参数 [useShaderDisk] 决定，值来自组合根
 * （`PortholeEditorHost` 只算一次，见 [`GalaxyDiskShader.isAvailable`]）。
 * 任何调用点都不许再判断一次。
 *
 * ## 失败时的行为
 *
 * 着色器底盘参数缺失 / 建不出来时：**退回 CPU 贴片**（盘面可以糙，但不能没有）；
 * 连贴片也没有时才只剩星点，并在日志里写明"盘面缺失"。不抛异常、不画空场景。
 * 真正的兜底发生在组合根（可用性探测失败就直接走 CPU 烘贴片那一路）。
 *
 * **换装（2026-11-25，BUG-0200）**：旧实现"星点照画、盘面静默消失"，因为
 * `WarpApproachRig.prepare` 那一路烘了贴片（`diskProperties == null`）却按着色器路建件。
 * 现在建件前先判"参数齐不齐"，不齐就改用贴片；而调用点也已改成统一的 `bake(...)`。
 */
class GalaxyModelView(
    content: SpatialViewContent,
    universeWorld: (() -> Entity?)? = null,
    /** `true` = 底盘走着色器；`false` = 底盘走 CPU 烘的 32² 贴片。只在组合根定一次。 */
    private val useShaderDisk: Boolean,
    private val approach: Boolean = false,
) {

    /** 星点（CPU，两版共用）。 */
    private val stars = GalaxyModelRig(content, universeWorld, approach)

    /** 底盘（着色器版；`null` = 走 CPU 贴片）。 */
    private val disk: GalaxyDiskShader? =
        if (useShaderDisk) GalaxyDiskShader(content, universeWorld) else null

    /** 最近一次摆位，用来给"后建出来的底盘"补上位置（建件顺序不保证）。 */
    private var lastCenterM: Vector3? = null

    /** 最近一次朝向（从盘心指向观察者）。 */
    private var lastTowardViewerM: Vector3? = null

    /** 最近一次可见性（底盘可能比星点晚建）。 */
    private var lastVisible = true

    /** 最近一次曝光倍率（同上）。 */
    private var lastExposure = 1f

    /** 最近一次原地放大倍率（同上，2026-12-11 起替代"收缩距离"）。 */
    private var lastScale = 1f
    private var diskWorldScale = 1f

    /** 最近一次沿视线拉伸倍率（同上）。 */
    private var lastStretch = 1f

    /** 是否已经建好（星点建成即算；底盘缺失时 `diskMissing` 会为 `true`）。 */
    val isBuilt: Boolean get() = stars.isBuilt

    /** 盘面是否缺失（着色器版建件失败）。只用于日志与自检，调用方不需要分支。 */
    val diskMissing: Boolean get() = disk != null && !disk.isBuilt

    /** 是否走在着色器底盘这条路（自检 / 日志用）。 */
    val usesShaderDisk: Boolean get() = disk != null

    /** 模型是否挂在共享宇宙世界下（以星点那一侧为准：两者同生同灭）。 */
    val hostedInUniverseWorld: Boolean get() = stars.hostedInUniverseWorld

    /**
     * 建出整件模型（**覆盖**之前那一件）。
     *
     * @param cloud 点云（星点位置与颜色）——[starLayers] 为空时只用这一份
     * @param plate 底盘贴片（**只有 CPU 路用**；着色器路传 `null`）
     * @param diskProperties 着色器参数（**只有着色器路用**；CPU 路传 `null`）
     * @param diskRadiusM 盘半径的渲染尺寸（米）
     * @param axisRatio 短轴 / 长轴（两条路都必须是这个值）
     * @param starLayers 从亮到暗的多层点云（原地放大时逐层填充）。
     *   非空时**覆盖** [cloud]；空 = 不分层（只有 [cloud] 那一层）
     * @return 建件报告；星点建不出来返回 `null`（调用方退回上一档表现）
     */
    fun show(
        cloud: GalaxyCloud,
        plate: GalaxyPlate?,
        diskProperties: GalaxyDiskProperties?,
        diskRadiusM: Float,
        axisRatio: Double,
        starLayers: List<GalaxyCloud> = emptyList(),
        lensStrength: Float = 0f,
    ): GalaxyModelBuildReport? {
        val shader = disk
        // 着色器路只有"参数齐备"才成立。参数缺失时旧实现"星点照画、盘面静默消失"
        // （BUG-0200 实测：跃迁到银河时天图已烘焙完成 ⇒ 走到这里 `diskProperties == null`，
        // 整块盘面不见了）。现在**退回 CPU 贴片**：盘面可以糙，但不能没有。
        val shaderUsable = shader != null && diskProperties != null
        if (shader != null && diskProperties == null) {
            Log.w(
                TAG,
                "GALAXY-MODEL: 着色器底盘路缺少参数，回退 CPU 贴片路" +
                    if (plate == null) "（贴片也没给，盘面只能缺失）" else "",
            )
        }
        val layers = if (starLayers.isEmpty()) listOf(cloud) else starLayers
        val report =
            if (shaderUsable) {
                stars.showLayered(
                    clouds = layers,
                    lensStrength = lensStrength,
                    plate = null,
                    diskRadiusM = diskRadiusM,
                    axisRatio = axisRatio,
                    includeDiskPlate = false,
                )
            } else {
                if (plate == null) {
                    Log.w(TAG, "GALAXY-MODEL: 两条底盘路都缺料（无贴片 / 无参数），模型不建")
                    return null
                }
                stars.showLayered(
                    clouds = layers,
                    lensStrength = lensStrength,
                    plate = plate,
                    diskRadiusM = diskRadiusM,
                    axisRatio = axisRatio,
                    includeDiskPlate = true,
                )
            } ?: return null

        if (shaderUsable) {
            if (!shader.show(diskProperties, diskRadiusM, lensStrength)) {
                Log.w(TAG, "GALAXY-MODEL: 着色器底盘建件失败，本件只有星点")
            } else {
                // 补上此前记下的变换状态：建件顺序里底盘可能刚建出来
                lastCenterM?.let { center -> shader.placeAt(center, lastTowardViewerM ?: Vector3.ZERO) }
                shader.setExposure(diskExposure())
                shader.setScale(lastScale)
                shader.setStretch(lastStretch)
                shader.setVisible(lastVisible)
            }
        }
        return report
    }

    /**
     * 建出**星系团**的整件模型（团体积里的一群成员星系，每层一个实体）。
     *
     * ## 与 [show] 的分工（2026-12-11 需求变更）
     *
     * [show] 是"一颗星系"：一块底盘 + 6 k 星点。团不能再走这条路 ——
     * 负责人 2026-12-11 的原话是「应该为星系团整体放大，生成更多星系小贴图，
     * 而不是其中一个星系贴图在放大」。团的几何由
     * `createClusterApproachMeshModel` 从 `GalaxyClusterApproachLayout` 烘出来，
     * 贴图用**深空形态图集**（旋涡 / 棒旋 / 椭圆 / 柔边雾格都在里面）。
     *
     * 所以这里把**底盘那一半收掉**：着色器盘画的是一颗星系的盘面，
     * 摆在团心里就是一块"假星系"压在团心光上。
     *
     * @param models 从亮到暗的各层网格（每层已含顶点色与 UV）
     * @param sharedTexture 深空形态图集（**进程级共用**，本类不释放）
     * @param atlasWidthPx 图集宽（像素）
     * @param atlasHeightPx 图集高（像素）
     * @param spriteCount 各层贴片总数（建件读数用）
     * @param clusterRadiusM 团的渲染半径（米）：只用于包围盒与读数
     * @return 建件报告；失败返回 `null`（调用方退回光斑放大）
     */
    fun showCluster(
        models: List<MeshModel>,
        sharedTexture: TextureResource,
        atlasWidthPx: Int,
        atlasHeightPx: Int,
        spriteCount: Int,
        clusterRadiusM: Float,
    ): GalaxyModelBuildReport? {
        disk?.close()
        return stars.showPrebuiltLayers(
            models = models,
            sharedTexture = sharedTexture,
            atlasWidthPx = atlasWidthPx,
            atlasHeightPx = atlasHeightPx,
            spriteCount = spriteCount,
            boundingRadiusM = clusterRadiusM,
        )
    }

    /**
     * 把模型摆到 Stage 某点，并让它正对观察者。
     *
     * @param centerM 盘心（Stage 坐标，米）
     * @param towardViewerM 从盘心指向观察者的方向（不必归一化）
     */
    fun placeAt(centerM: Vector3, towardViewerM: Vector3, skyRadiusM: Float? = null) {
        lastCenterM = centerM
        lastTowardViewerM = towardViewerM
        diskWorldScale = if (skyRadiusM != null) skyRadiusM / StructureApproachGeometry.REFERENCE_DISTANCE_M else 1f
        stars.placeAt(centerM, towardViewerM, skyRadiusM)
        // **只对已建好的底盘摆位**：没建出来时它没有 `TransformComponent`，旧实现每帧
        // 打一条"实体没有变换组件，摆位被跳过"（BUG-0200 实测 65 行）。
        disk?.takeIf { it.isBuilt }?.placeAt(centerM, towardViewerM)
    }

    /** 设置曝光倍率（逼近第 ③ 段的过曝回落）。 */
    fun setExposure(exposure: Float) {
        if (lastExposure == exposure && approach) return
        lastExposure = exposure
        stars.setExposure(exposure)
        disk?.takeIf { it.isBuilt }?.setExposure(diskExposure())
    }

    // 盘面覆盖视野后给逐层显出的星核留出动态范围。离别与实验室曝光不受影响。
    private fun diskExposure(): Float {
        return if (approach) approachDiskExposure(lastExposure, lastScale) else lastExposure
    }

    /**
     * 设置**原地放大**倍率（逼近第 ④ 段）。
     *
     * 星点与着色器底盘必须同一个倍率：底盘是"盘半径 = 1 × 实体缩放"，
     * 两边不同步就会看到星点云浮在盘面外面（ADR-0022 的同一条纪律）。
     *
     * @param scale 均匀放大倍率（`1` = 建件尺寸）
     */
    fun setScale(scale: Float) {
        val changed = lastScale != scale
        lastScale = scale
        stars.setScale(scale)
        disk?.takeIf { it.isBuilt }?.let {
            it.setScale(scale, diskWorldScale)
            if (approach && changed) it.setExposure(diskExposure())
        }
    }

    /**
     * 设置点云**填充进度**（`0..1`）：逐层淡入更暗的星点（见 [GalaxyModelRig.setPointFill]）。
     *
     * 着色器底盘没有"层"，无需转发。
     *
     * @param fraction 填充进度
     */
    fun setPointFill(fraction: Float) {
        stars.setPointFill(fraction)
    }

    /** 设置沿视线方向的拉伸倍率（逼近第 ⑤ 段的拉线）。 */
    fun setStretch(stretch: Float) {
        lastStretch = stretch
        stars.setStretch(stretch)
        disk?.takeIf { it.isBuilt }?.setStretch(stretch)
    }

    /** 显示 / 隐藏（不释放资源）。 */
    fun setVisible(visible: Boolean) {
        lastVisible = visible
        stars.setVisible(visible)
        disk?.takeIf { it.isBuilt }?.setVisible(visible)
    }

    /** 迁到当前的共享宇宙世界根下（幂等，每帧可调）。 */
    fun ensureUniverseHosted() {
        stars.ensureUniverseHosted()
        disk?.takeIf { it.isBuilt }?.ensureUniverseHosted()
    }

    /**
     * 运行期改**底盘**的混合方式（调试探针用；产品路径不改它）。
     *
     * @param mode `add` / `opaque` / `alpha`
     * @return `false` = 没有底盘（走着色器才有的那一条）或不认得这个模式
     */
    fun setDiskBlending(mode: String): Boolean = disk?.setBlendingMode(mode) ?: false

    /**
     * 运行期改**底盘**的 `debugMode` 端口（调试探针用）。
     *
     * @param debugMode 0 正常 / 1 亮度灰度 / 2 只有星点 / 3 半径分档
     * @return `false` = 没有底盘
     */
    fun setDiskDebugMode(debugMode: Float): Boolean = disk?.setDebugMode(debugMode) ?: false

    /** 释放整件资源（幂等）。 */
    fun close() {
        stars.close()
        disk?.close()
        lastCenterM = null
        lastTowardViewerM = null
    }

    private companion object {
        /** 与全局一致的日志标签。 */
        const val TAG = "SpaceTraveler"
    }
}


/** 只压低着色器底盘。显形结束约 0.26，满幅约 0.08，星核保留原曝光。 */
internal fun approachDiskExposure(exposure: Float, scale: Float): Float =
    exposure * 0.26f / kotlin.math.sqrt(scale.coerceAtLeast(1f))
