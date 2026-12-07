package com.spacetraveler.universe

import android.util.Log
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.TextureBinding

/**
 * 地面天空的**穹顶实体**（切片 H，`t3-terrain-implementation-plan.md` §6.7）。
 *
 * ## 它画的是什么
 *
 * 一个盖满天球的大球，顶点色是"该仰角处相对地平线的亮度份额"
 * （[com.spacetraveler.surface.adapter.atmosphereDomeMeshModel] 烘的），
 * 材质基色是**地平线色**。加法混合下最终画面 = 底色 × 份额：
 *
 * | 仰角 | 看到什么 |
 * | --- | --- |
 * | `≥ 25°`（天顶方向） | 深蓝（份额 0.18） |
 * | `0°`（地平线） | 与地形雾的饱和色**逐分量相等** ⇒ 地面边缘无缝 |
 * | `< 0°`（地平线以下） | 同地平线色 ⇒ 地形没画到的方向是雾，不是星空 |
 *
 * ## 为什么是加法（ADD）而不是半透明
 *
 * 半透明要按距离排序，而天球上的各层距离几乎相同（`SkyLayerDrawStyle` 的文件头记的
 * 就是这类"并列距离谁先画"的坑）。加法**与顺序无关**，且物理上也对：
 * 散射光是**叠**在宇宙背景之上的光，不是"挡住宇宙的膜"。代价是它挡不住星点 ——
 * 由亮度解决：地平线带比星点亮一个数量级以上，星点自然被淹掉。
 *
 * ## 半径
 *
 * 由组合根按"天球半径 × [SKY_DOME_RADIUS_SHARE]"给出，必须**小于**背景球
 * （1.0 R）而大于**场景里所有不透明几何**。加法层不写深度，远近只影响排序是否依赖实现，
 * 取 0.98 R 是"比天球靠内、比一切都靠外"的中庸值。
 *
 * ⚠️ **地表世界（T3 出舱后）不满足"大于一切几何"**：那里地形画到 ≈2 公里，
 * 而舱内那档天球半径只有 10 m（穹顶 9.8 m）⇒ 加法层会通过深度测试压在地面上，
 * 脚下出现一圈约 10 m 的硬边（BUG-0217）。地表侧用 [setRadiusScale] 把这一类几何
 * 整体推到地形之外，**不重建网格**（半径只进顶点，缩放是实体变换）。
 *
 * @param entity 实体（已挂在某扇窗的天球根上，随眼平移、**不随飞行姿态旋转**）
 * @param material 材质（基色 = 地平线色）
 * @param model 建这个网格时用的模型（换半径时用于判断要不要重建）
 */
internal class SkyDome(
    val entity: ModelEntity,
    val material: UnlitMaterial,
    val model: MeshModel,
) {

    /** 当前是否在画（避免给不可见的实体每帧写四元数 / 基色）。 */
    var isVisible: Boolean = false
        private set

    /**
     * 一行调试读数：`surface world` 的末尾追加用（排查"建件成功但零像素"）。
     *
     * 记录 2026-11-28：地表 Stage 的天空穹顶 `天穹=开` 却贡献 0 像素（`dome on/off`
     * 逐点相同）。要区分"实体被剔除 / 缩放没写 / 材质被透明度压掉"三种形态，
     * 只能把实体变换与材质状态打出来 —— 不看这三项就只能靠猜。
     *
     * @return 形如 `vis=开 scale=2.805 pos=(0,1.6,0) 网格顶点=3185` 的读数
     */
    fun describeDebug(): String {
        val transform = entity.components[TransformComponent::class.java]
        val position = transform?.position
        val scale = transform?.scaleVector
        val positionText =
            position?.let { "(${"%.2f".format(it.x)},${"%.2f".format(it.y)},${"%.2f".format(it.z)})" } ?: "—"
        val scaleText = scale?.let { "%.3f".format(it.x) } ?: "—"
        return "vis=${if (isVisible) "开" else "关"} scale=$scaleText pos=$positionText " +
            "顶点=${model.positions.size} 已写缩放=${"%.3f".format(appliedRadiusScale)}"
    }

    private var appliedRed: Float = Float.NaN
    private var appliedGreen: Float = Float.NaN
    private var appliedBlue: Float = Float.NaN

    /** 当前写在实体变换上的半径缩放（1 = 用网格自己烘好的半径）。见 [setRadiusScale]。 */
    private var appliedRadiusScale: Float = 1f

    /** 当前写在材质上的整体不透明度（见 [setOpacity]）。 */
    private var appliedOpacity: Float = 1f

    /**
     * 当前绑在材质上的**云贴图**身份（`System.identityHashCode`；0 = 还没绑过）。
     *
     * 只用来去重：同一张图每帧重复 `setBaseColorTexture` 会往平台写队列里塞重复写入。
     */
    private var appliedTextureIdentity: Int = 0

    /**
     * 设置地平线色（线性光，0–1）。
     *
     * 只在真的变了才写材质：昼夜 / 高度每帧都在变一点点，但同一颗行星同一高度上
     * 这个值稳定，逐帧写 ECS 是白花的主线程时间。
     */
    fun setColor(red: Float, green: Float, blue: Float) {
        if (red == appliedRed && green == appliedGreen && blue == appliedBlue) return
        runCatching {
            material.setBaseColor(Color4(red, green, blue, 1f))
            appliedRed = red
            appliedGreen = green
            appliedBlue = blue
        }
            .onFailure { Log.w(TAG_SKY_DOME, "SKY-DOME: 设置地平线色失败 -> ${it.message}") }
    }

    /**
     * 整体不透明度（0–1）：与顶点 alpha **相乘**之后才进混合。
     *
     * 为什么需要它：空气透视层的顶点 alpha 由**消光**决定，与太阳高度无关，
     * 而它的基色在地平线色上（夜面 = 气辉底光 `NIGHT_SKY_AIRGLOW ≈ 0.2`）。
     * 不加这一档的话，夜里整片天空会被气辉色以 α≈0.6 再叠一遍，
     * 星星与夜空被洗成灰 —— 而夜里本来就没有"被太阳照亮的地平线"可看。
     *
     * 调用方每帧写 `dayFactor`：白昼 1、完全入夜 0，中间是暮光。
     * 只在真的变了才写（与 [setColor] 同一条理由：逐帧写 ECS 是白花的主线程时间）。
     *
     * @param opacity 不透明度（0–1；越界会夹到区间内，非有限值直接忽略）
     */
    fun setOpacity(opacity: Float) {
        if (!opacity.isFinite()) return
        val clamped = opacity.coerceIn(0f, 1f)
        if (clamped == appliedOpacity) return
        runCatching {
            material.setOpacity(clamped)
            appliedOpacity = clamped
        }
            .onFailure { Log.w(TAG_SKY_DOME, "SKY-DOME: 设置不透明度失败 -> ${it.message}") }
    }

    /**
     * 绑一张**云贴图**（贴图云穹顶用；顶点色云穹顶不调用它）。
     *
     * ## 为什么同一张图只绑一次
     *
     * `setBaseColorTexture` 的写入在平台侧是排队执行的（见 `TextureBinding` 的注释），
     * 每帧重绑等于每帧往队列里塞一次写入 —— 主线程看不出代价，渲染线程会被拖慢。
     * 所以按**贴图身份**去重：同一张图只交一次。
     *
     * ## 为什么走 TextureBinding 而不是直接调
     *
     * `bindBaseColor` 会挡住"贴图已关闭还在绑"这一种（`TEXTURE-GUARD`），
     * 并把失败降级成日志 —— 降落 / 起飞反复切场景时这条守卫拦过闪退。
     *
     * @param texture 云位图（A = 不透明度、RGB = 相对亮度）
     * @param site 日志站点短标签
     * @return `true` = 这一帧真的写进了材质（或本来就是这张图）
     */
    fun bindBaseColorTexture(texture: TextureResource, site: String): Boolean {
        val identity = System.identityHashCode(texture)
        if (identity == appliedTextureIdentity) return true
        val bound = TextureBinding.bindBaseColor(material, texture, site)
        if (bound) appliedTextureIdentity = identity
        return bound
    }

    /** 显隐：不可见时也从渲染队列里拿掉（加法层不透明度为 0 也仍会被提交）。 */
    fun setVisible(visible: Boolean) {
        if (visible == isVisible) return
        runCatching {
            entity.components[ModelComponent::class.java]?.isVisible = visible
            isVisible = visible
        }
            .onFailure { Log.w(TAG_SKY_DOME, "SKY-DOME: 设置可见性失败 -> ${it.message}") }
    }

    /**
     * 把这一层按**同一比例**放大 / 缩小（`1` = 用网格自己烘好的半径）。
     *
     * ## 为什么用实体缩放而不是重建网格
     *
     * 半径只烘在顶点里、**顶点数不随半径变**。所以"把球推到更远"这件事等价于一个
     * 均匀缩放，而 `MeshResource.createWithMeshModel` 实测约 0.5 s/次 —— 逐档重建会在
     * 起降过程中卡顿，且会碰 KB C36 那类"大几何"的内存账。缩放只是写一次
     * `TransformComponent.scaleVector`。
     *
     * 角度结构完全不变（球心在眼睛上），所以星点 / 云的**角径与排布看起来一模一样**，
     * 变的只有它与不透明地形之间的深度关系 —— 这正是 BUG-0217 要的那个量。
     *
     * @param scale 缩放倍数（必须为正的有限值；`≤ 0` 或非有限值直接忽略，不要建出零半径球）
     */
    fun setRadiusScale(scale: Float) {
        if (!(scale > 0f) || !scale.isFinite()) return
        if (scale == appliedRadiusScale) return
        val transform = entity.components[TransformComponent::class.java] ?: return
        runCatching { transform.setScaleVector(Vector3(scale, scale, scale)) }
            .onSuccess { appliedRadiusScale = scale }
            .onFailure { Log.w(TAG_SKY_DOME, "SKY-DOME: 写半径缩放失败 -> ${it.message}") }
    }
}

/**
 * 建穹顶实体（**世界级一份**）。
 *
 * @param mesh 共享球网格（半径已 bake 进顶点）
 * @param model 建这个网格用的模型
 * @return 穹顶实体与材质；建失败会抛出（由调用方降级为"没有天空"）
 */
internal fun createSkyDomeEntity(mesh: MeshResource, model: MeshModel): SkyDome {
    val material =
        UnlitMaterial.create(BlendingMode.ADD).apply {
            // 必须显式白色基色：Unlit 默认基色不保证是白色，不是白色时顶点色会被乘成近黑
            // （与 `addStarPoints` 同一条，实测窗内一片全黑）
            setBaseColor(Color4.WHITE)
            // 剔除全关：穹顶从内侧看，而顶点环的绕向取决于生成顺序 —— 关掉剔除就没有
            // "生成顺序变了整片天空消失"的现实风险（一次整屏绘制，代价可忽略）
            setCullingMode(MaterialCullingMode.NONE)
            // 不写深度：不会挡住地形 / 星点；读深度让地形自己遮住地平线以下的部分
            setDepthWrite(false)
            setDepthTest(true)
            // 自发光：走色调映射会把天空压暗，而它就是"天光"本身
            setApplyToneMapping(false)
            setOpacity(1f)
        }
    val entity =
        ModelEntity(mesh = mesh, material = material).apply {
            setName("AtmosphereDome")
            components[ModelComponent::class.java]?.isVisible = false
        }
    // 朝向由调用方每帧写到这个实体上（`showSkyDome` 的 `applyRotation`）
    return SkyDome(entity = entity, material = material, model = model)
}

/**
 * 建**太阳盘**实体（Phase 2.2，世界级一份）。
 *
 * 与 [createSkyDomeEntity] 同一条骨架（加法、不写深度、关色调映射），差别只有一条：
 *
 * **没有贴图**（2026-11-28，BUG-0216）。绑基色贴图会让这个实体**整批不画**（平台行为；
 * 同一现象在云团粒子层上量过一整张 A/B 表，见 `surface/adapter/CloudPuffMesh.kt` 文件头）。
 * 圆面 / 亮边 / 外发光改由 [`createSunDiskMeshModel`] 的顶点色承担 —— 那条网格读的是
 * 同一条 [`bodyImpostorIntensityAt`] 曲线，所以"圆面占四边形的哪一段"仍与 T1 / T2 一致。
 * 历史教训：这里曾用 [`sharedBodyImpostorTexture`]，`SUN-DISK` 读数全对、画面一个像素都没有。
 *
 * 明暗由调用方每帧写材质基色（[SkyDome.setColor]）承担，顶点色只烘"位置 → 强度"，
 * 所以太阳落山不需要重建网格。
 *
 * @param mesh 太阳盘扇面网格（方向已 bake 进顶点，见 `createSunDiskMeshModel`）
 * @param model 建这个网格用的模型（换方向时用于判断要不要重建）
 * @return 太阳盘实体与材质；建失败会抛出（由调用方降级为「没有太阳盘」）
 */
internal fun createSunDiskEntity(mesh: MeshResource, model: MeshModel): SkyDome {
    val material =
        UnlitMaterial.create(BlendingMode.ADD).apply {
            // 白色基色：顶点色已经乘好强度，基色只做「太阳色 × 亮度」的调制
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            // 不写深度：加法层不该挡住地形 / 星点（与穹顶同一条）
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
    val entity =
        ModelEntity(mesh = mesh, material = material).apply {
            setName("SunDisk")
            components[ModelComponent::class.java]?.isVisible = false
        }
    return SkyDome(entity = entity, material = material, model = model)
}

/**
 * 穹顶半径占天球半径的比例。
 *
 * 0.98 的理由：必须**小于**背景球（1.0 R，不透明、写深度）才能被看见；
 * 又必须大于所有地面几何（贴地时最远的块不足 2 km，而天球半径是 40 km 档）。
 * 不取更小（例如 0.92 的闪光壳）是因为闪光壳要盖住**所有**天空层，
 * 而穹顶相反 —— 它要排在星点之外（见 `SkyDome` 文件头的"加法挡不住星点"）。
 */
internal const val SKY_DOME_RADIUS_SHARE = 0.98f

/**
 * **云穹顶**半径占天球半径的比例：0.97（比 [SKY_DOME_RADIUS_SHARE] 再靠里一档）。
 *
 * 为什么必须比天空穹顶靠里：云层是**透明**混合，混合结果与绘制顺序有关
 * （`天空·(1−α) + 云色·α` 要求天空先画）。两个球共面时深度缓冲帮不上忙 ——
 * 两者都 `depthWrite = false`，排序只能靠最近距离。取 0.97 后云穹顶在 40 km 天球上
 * 比天空穹顶近约 400 m，"远 → 近"排序自然把云排在天空之后。
 *
 * 0.97 而不是更小：云穹顶必须仍在**所有**地面几何之外（贴地最远块不足 2 km），
 * 否则远处地形会插到云层前面。
 */
internal const val CLOUD_DOME_RADIUS_SHARE = 0.97f

/**
 * 穹顶半径（米）。
 *
 * @param skyRadiusM 天球半径（米）
 * @return 穹顶半径（米）；`skyRadiusM` 非正时退回 1 m，保证不会建出零半径球
 */
internal fun skyDomeRadiusM(skyRadiusM: Float): Float =
    if (skyRadiusM > 0f && skyRadiusM.isFinite()) skyRadiusM * SKY_DOME_RADIUS_SHARE else 1f

/**
 * 云穹顶半径（米）：`天球半径 × CLOUD_DOME_RADIUS_SHARE`。
 *
 * @param skyRadiusM 天球半径（米）
 * @return 云穹顶半径（米）；`skyRadiusM` 非正时退回 1 m
 */
internal fun cloudDomeRadiusM(skyRadiusM: Float): Float =
    if (skyRadiusM > 0f && skyRadiusM.isFinite()) skyRadiusM * CLOUD_DOME_RADIUS_SHARE else 1f

/**
 * 建**地面天空云穹顶**实体（阶段 1.3 模拟器版，世界级一份）。
 *
 * 与 [createSkyDomeEntity] 是同一条骨架（不写深度、读深度、关色调映射、关剔除），
 * 差别只有混合模式与它承担的含义：
 *
 * | | 天空穹顶 | 云穹顶（本函数） |
 * | --- | --- | --- |
 * | 混合 | `ADD`（散射光叠在宇宙背景上） | `TRANSPARENT`（云挡住天空） |
 * | 顶点色 | 亮度份额（灰度） | **alpha = 不透明度**、RGB = 相对亮度 |
 *
 * 为什么必须透明：加法只能"加光"，云底永远无法比身后的天空暗 ⇒ 云看上去是一层平涂白纱
 * （BUG-0167 §11.4 第一条）。透明通道在星环（`createRingMaterial`）与星图光点上
 * 已经实测可用（`MeshModel` 顶点 alpha 参与混合）。
 *
 * `setBaseColor` 仍是每帧写"云白 × 昼夜因子"；顶点 RGB 只是**相对**亮度，
 * 所以夜里基色归零 ⇒ 云变黑（只压暗星空），白昼基色是云白 ⇒ 云有明暗层次。
 *
 * @param mesh 云穹顶球网格（半径已 bake 进顶点）
 * @param model 建这个网格用的模型
 * @return 实体与材质；建失败会抛出（由调用方降级为"没有云"）
 */
internal fun createCloudDomeEntity(mesh: MeshResource, model: MeshModel): SkyDome =
    createCloudLayerEntity(mesh, model, "CloudDome")

/**
 * 建**云团粒子层**实体（穹顶 + 粒子混合方案的粒子那一半，世界级一份）。
 *
 * ## 与 [createCloudDomeEntity] 的差别只有名字
 *
 * | | 云穹顶 | 云团粒子 |
 * | --- | --- | --- |
 * | 几何 | 整球网格，顶点 alpha 插值出软边 | 几百片扇形椭圆盘，顶点 alpha 从盘心降到边缘 0 |
 * | 软边来源 | 球面网格密度 | 每片自己的径向 alpha 环 |
 * | 材质 | `UnlitMaterial` + `TRANSPARENT` | **完全相同** |
 *
 * 材质必须完全相同：两条云都叠在同一片天空上，参数一旦分叉，"哪一层更亮 / 谁挡住谁"
 * 就会变成两份互不相同的规则。
 *
 * ## 为什么没有贴图参数
 *
 * 2026-11-22 模拟器实测：给这个材质绑 `setBaseColorTexture` 之后**整层一片都不画**
 * （与混合模式、图集内容、贴图来源都无关），详细 A/B 数据见
 * [com.spacetraveler.surface.adapter.cloudPuffMeshModel] 的文件头。软边因此改成几何做。
 *
 * @param mesh 云团扇形网格（壳半径已 bake 进顶点）
 * @param model 建这个网格用的模型
 * @return 实体与材质；建失败会抛出（由调用方降级为"只有底云"）
 */
internal fun createCloudPuffEntity(mesh: MeshResource, model: MeshModel): SkyDome =
    createCloudLayerEntity(mesh, model, "CloudPuff")

/**
 * 云层实体（云穹顶 / 云团粒子共用）的**唯一**材质配置处。
 *
 * 除实体名以外没有任何差异；新增云层时改这里，不要在调用点各写一份材质。
 *
 * @param mesh 云层网格（半径已 bake 进顶点）
 * @param model 建这个网格用的模型
 * @param entityName 实体名（日志 / 调试用）
 * @return 实体与材质；建失败会抛出（由调用方降级为"没有这一层云"）
 */
private fun createCloudLayerEntity(mesh: MeshResource, model: MeshModel, entityName: String): SkyDome {
    val material =
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            // 必须显式白色基色：顶点色会被乘到基色上，基色不是白就很难回推亮度
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            // 不写深度：云层不能挡住地形 / 星点；读深度让地形自己遮住地平线以下的部分。
            // 注意：不写深度意味着**相邻两个云层之间**没有深度排序，只能靠距离排序
            // （粒子壳在穹顶内侧，见 CLOUD_DOME_RADIUS_SHARE）。
            setDepthWrite(false)
            setDepthTest(true)
            // 关色调映射：云色与天空色必须在同一条线性曲线上，否则云会被压暗一档
            setApplyToneMapping(false)
            // 材质级不透明度保持 1：真正的透明度在**顶点 alpha** 里（逐顶点各不相同）
            setOpacity(1f)
        }
    val entity =
        ModelEntity(mesh = mesh, material = material).apply {
            setName(entityName)
            components[ModelComponent::class.java]?.isVisible = false
        }
    return SkyDome(entity = entity, material = material, model = model)
}
private const val TAG_SKY_DOME = "SpaceTraveler"
