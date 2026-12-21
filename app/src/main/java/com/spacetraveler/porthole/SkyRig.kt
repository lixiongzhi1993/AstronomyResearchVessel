package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.Entity
import com.spacetraveler.math.FlightQuat
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.ModelComponent
import com.spacetraveler.universe.adapter.ORBIT_RING_GROUP_COUNT
import com.spacetraveler.surface.gpu.PlanetSurfaceRecipe
import com.spacetraveler.surface.adapter.PlanetSurfaceShaderSurface
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.spacetraveler.universe.adapter.SkyBackdropCover
import com.spacetraveler.universe.adapter.SkyDome
import com.spacetraveler.star.adapter.StarLayerEntities
import com.spacetraveler.star.StarLayerLayout
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.window.activity.WorldContentTier

/**
 * 一扇窗的天球装配。
 *
 * @param world 世界根实体（固定不动；星尘挂在它下面）
 * @param skyAnchor 天球根实体（[followEye] 只平移它；所有"天"挂在它下面）
 * @param sphere 银河带球（贴图热切换改它的材质）
 * @param sphereMaterial 球体材质（保留引用，避免每次换贴图再强转一次）
 * @param rotatingEntities 需要跟着飞行姿态旋转的全部层
 * @param windowCenterM 窗心（米，Stage 坐标）：世界根所在的位置，恒定
 * @param anchorWorldM 天球球心的**当前**世界位置（米，Stage 坐标）。跟眼之后
 *   它跟着眼睛走，不再是窗心；星体的渲染半径要按"眼睛到球心 + 天球半径"算，
 *   见 `StarLayerLayout` 的文件头
 */
/**
 * 地表世界"虚拟窗"的 rig id。
 *
 * 地表没有窗，但天空层（星点 / 银河带 / 穹顶）要挂在一棵天球根下。复用 [SkyRig] 时给它
 * 一个**负数** id：真实窗 id 由注册表从 1 起分配，两者永不重叠，误删 / 误唤醒都不可能。
 */
internal const val SURFACE_WINDOW_ID = -1L

internal class SkyRig(
    /** 这扇窗的记录 id（共享世界下用它区分"哪扇窗在休眠 / 哪个视口"）。 */
    val windowId: Long,
    /** 世界级装配；共享世界模式下所有窗指向**同一个**实例。 */
    val worldState: SharedUniverseWorld,
    /**
     * 窗心（Stage 坐标，米）。
     *
     * 世界根在 Stage 原点（[SharedUniverseWorld.originM]），世界局部坐标 = Stage 坐标，
     * 所以它只用于"星尘 / 曲壳带四边形"这类逐窗几何的基准，不再是世界根的位置。
     */
    val windowCenterM: Vec3,

    /**
     * 窗面位姿（Stage 坐标，米）；`null` = 这扇窗不参与 T2 曲壳带。
     *
     * 建窗时由 `PortholeScene` 按记录的轮廓与墙面坐标系算出；玩家改形状 / 缩放后
     * 由 [updateUniverseViewport] 刷成新值（**不是**建窗后就永久冻结）。
     * 窗被搬到另一面墙时仍是重建整棵实体树。
     */
    var viewport: WindowViewport? = null,
) {
    /*
     * 世界级字段全部**代理**到 [worldState]（ADR-0017 §10 / Phase 3）：
     * 一套星空只允许挂一次，否则 6 扇窗会各自建一份同位置实体（重复 draw + 亮度翻倍）。
     * 逐窗字段（viewport / dormant / dust / surface）留在这里，它们才是"每扇窗各一份"。
     */

    /** 世界根实体（固定不动；星尘挂在它下面）。 */
    val world: Entity get() = worldState.world

    /** 天球根实体（[followEye] 只平移它；所有"天"挂在它下面）。 */
    val skyAnchor: Entity get() = worldState.skyAnchor

    /** 银河带球（贴图热切换改它的材质）。 */
    val sphere: Entity get() = worldState.sphere

    /** 球体材质（保留引用，避免每次换贴图再强转一次）。 */
    val sphereMaterial: UnlitMaterial get() = worldState.sphereMaterial

    /** 需要跟着飞行姿态旋转的全部层（**世界级**，所有窗共用一份）。 */
    val rotatingEntities: MutableList<Entity> get() = worldState.rotatingEntities

    /** 天球球心的当前世界位置（Stage 坐标）；[followEye] 会改它。 */
    var anchorWorldM: Vec3
        get() = worldState.anchorWorldM
        set(value) {
            worldState.anchorWorldM = value
        }

    /**
     * 本扇窗是否处于**休眠档**（视锥 + R 度之外，见 `ADR-0017`）。
     *
     * 休眠时：不写天球跟眼（[followEye] 跳过它）、不摆星尘实体（[placeStarDust] 跳过它）。
     * 唤醒那一帧会自然补上：`anchorWorldM` 停在旧位置 ⇒ `needsMove` 为真 ⇒ 一次 snap 到当前眼位。
     *
     * 由 `PortholeScene.cullInactiveWindows` 判、组合根通过 [setDormantWindows] 写进来。
     */
    var dormant: Boolean = false

    /**
     * 本扇窗是否处于**外周档**（B 档：注视区外、视锥 + R 度内，见 `ADR-0017`）。
     *
     * 外周窗照常渲染（Portal 开着、天球照常跟眼），只在星尘重烘上降频
     * （`StarDustRig` 把间隔从 40 Hz 上限放宽到 10 Hz）。
     * 由 `PortholeScene.cullInactiveWindows` 判、组合根通过 [setPeripheralWindows] 写进来。
     */
    var peripheral: Boolean = false
    /** 星点层；`null` = 还没建出来（等待补建）。**世界级**：一套星空只挂一次。 */
    var starPoints: Entity?
        get() = worldState.starPoints
        set(value) {
            worldState.starPoints = value
        }

    /** 亮星晕圈层（世界级）。 */
    var starHalos: Entity?
        get() = worldState.starHalos
        set(value) {
            worldState.starHalos = value
        }

    /**
     * 程序化星点层（世界级）。
     *
     * 程序化档的星点原来只烘在天图贴图里，2048 宽的纹素在舷窗里约 4–5 屏幕像素，
     * 一颗"1 纹素亮"的星被放成 9 px 的软方块（负责人反馈"像素太低、有方格"）。
     * 这一层用几何四边形画同一批星，角尺寸恒为 1–3 屏幕像素，与贴图分辨率无关。
     * `null` = 当前剖面不需要它（母星系 / 虚空 / 疾驰档），或还没建出来。
     */
    var proceduralStarPoints: Entity?
        get() = worldState.proceduralStarPoints
        set(value) {
            worldState.proceduralStarPoints = value
        }

    /**
     * 轻量档星点层（世界级，[WorldContentTier.LIGHT] 用）。
     *
     * 与 [starPoints] 同一个世界的两块网格，可见性成对切；引用存在
     * [SharedUniverseWorld] 上，世界一拆就一起消失（BUG-0050）。
     * 各窗走同一个 getter：多窗共享世界时 `any { it.lightStarPoints != null }` 即"已就绪"。
     */
    var lightStarPoints: Entity?
        get() = worldState.lightStarPoints
        set(value) {
            worldState.lightStarPoints = value
        }

    /** 深空天体层（世界级）。 */
    var deepSky: Entity?
        get() = worldState.deepSky
        set(value) {
            worldState.deepSky = value
        }

    /**
     * 星尘实体（每扇窗 1 个）。
     *
     * 只有一个：粒子位置已经烘在几何里（含出界重生），不需要"相差一个周期的两个副本"
     * 那种相位回绕技巧。`null` = 还没建出来。
     */
    var dust: Entity? = null

    /**
     * 这扇窗的星尘网格。每扇窗一份，因为几何烘在**该窗的局部坐标**里（见 [updateStarDust]）。
     * `null` = 还没建出来（第一次真正飞起来时才建）。
     */
    var dustStream: DynamicSkyMesh? = null
    var dustMesh: MeshResource? = null

    /** 系统天体层（主星 + 行星 impostor，世界级）；`null` = 还没建出来。 */
    var bodies: Entity?
        get() = worldState.bodies
        set(value) {
            worldState.bodies = value
        }

    /** 跃迁退出窗口信标（世界级）；`null` = 未挂。 */
    var beacon: Entity?
        get() = worldState.beacon
        set(value) {
            worldState.beacon = value
        }

    /** 第 [groupIndex] 组轨道投影环（世界级）；`null` = 该组未挂。 */
    fun orbitGroup(groupIndex: Int): Entity? = worldState.orbitGroups[groupIndex]

    /** 记下第 [groupIndex] 组轨道投影环实体。 */
    fun setOrbitGroup(groupIndex: Int, entity: Entity?) {
        worldState.orbitGroups[groupIndex] = entity
    }

    /** 干扰范围逃逸虚线圈（世界级）；`null` = 未挂。 */
    var escape: Entity?
        get() = worldState.escape
        set(value) {
            worldState.escape = value
        }

    /** 天体世界视界线（世界级）；`null` = 未挂。 */
    var horizon: Entity?
        get() = worldState.horizon
        set(value) {
            worldState.horizon = value
        }

    /** 中央恒星的眩光光斑（世界级）；`null` = 未挂。 */
    var glare: StarGlareLayer?
        get() = worldState.glare
        set(value) {
            worldState.glare = value
        }

    /** 虚空档的团成员星系层（世界级）；`null` = 还没建出来（或从没进过虚空档）。 */
    var voidGalaxies: Entity?
        get() = worldState.voidGalaxies
        set(value) {
            worldState.voidGalaxies = value
        }

    /** 星体三层（光球 / 日冕 / 日珥，世界级）；`null` = 这一层没装（角径还小，用 impostor 就够）。 */
    var star: StarLayerEntities?
        get() = worldState.star
        set(value) {
            worldState.star = value
        }

    /**
     * T2 曲壳带的窗面四边形；`null` = 还没进过曲壳带（网格建失败也会留空重试）。
     *
     * 它挂在**世界根**（不是天球根）上：图像按 Stage 位姿逐纹素算出来，
     * 跟着天球姿态转会立刻与窗外天体错位。
     */
    var surface: SurfaceWindowEntry? = null

    /**
     * 这一扇窗的 **GPU 版 T2 窗面**（`planetSurface.glsl` 现画）；`null` = 还没建过。
     *
     * 与 [surface]（CPU 光栅 + 贴图）互斥使用：同一帧只有一条在画，另一条保持隐藏。
     * 判据见 [PlanetSurfaceRecipe.supportsGpuPath]（足迹 ≥ 64 m 且眼睛在球外）。
     */
    var shaderSurface: PlanetSurfaceShaderSurface? = null

    /** 行星 T1 球面代理实体：label → Entity（**世界级**）。 */
    val planetProxies: HashMap<String, Entity> get() = worldState.planetProxies

    /** 行星球面代理的 depth-only 遮挡体：label → Entity（世界级）。 */
    val planetProxyOccluders: HashMap<String, Entity> get() = worldState.planetProxyOccluders

    /** 各行星代理当前使用的细分级别（换档时重建实体，世界级）。 */
    val planetProxySubdivisions: HashMap<String, Int>
        get() = worldState.planetProxySubdivisions

    /**
     * 各行星代理的**材质**（label → 材质，世界级）。
     *
     * 为什么不从实体上现取：平台侧取材质要走 `ModelComponent.materials` 这条反射式的
     * 路径（`PortholeSurface.setMaterial` 的注释里记着它可能抛异常），而跨带淡化
     * **每帧**都要写一次 `setOpacity` —— 每帧反射一次不值得。建实体时留一份引用即可。
     */
    val planetProxyMaterials: HashMap<String, UnlitMaterial>
        get() = worldState.planetProxyMaterials

    /** 行星星环代理实体：label → Entity（世界级，阶段 2.4）。 */
    val planetRings: HashMap<String, Entity> get() = worldState.planetRings

    /**
     * 天球圆面：label → GPU 面片（世界级一份，ADR-0026 Phase B）。
     *
     * 与球面代理同一个 label 键、同一套坐标（**世界根**下的 Stage 系）：圆面按"眼 → 天体"
     * 方向摆位，因此**不能**挂进 `rotatingEntities`（跟着天球姿态转会与窗外天体错位，
     * 与 T2 四边形同一个理由）。
     */
    val planetDiscs: HashMap<String, PlanetSurfaceShaderSurface> get() = worldState.planetDiscs

    /**
     * 背景切换闪光壳；`null` = 没建出来（资源池拒绝）。
     *
     * 它挂在**天球根**上、不参与旋转（球是对称的），所以不进 `rotatingEntities`。
     * 建窗时由 [attachSkyCover] 赋值。
     */
    var cover: SkyBackdropCover?
        get() = worldState.cover
        set(value) {
            worldState.cover = value
        }
}

/**
 * 一个**宇宙世界**的世界级装配（ADR-0017 §10 / Phase 3：全场景一个世界）。
 *
 * ## 为什么要把这些字段搬到这里
 *
 * 一个 Portal 世界在场景里只能有一份内容：6 扇窗的 `PortalComponent` 都指向它，
 * 各自用**自己的相机**看同一套东西。所以"天球 / 星点 / 天体 / 轨道"这些由
 * 全局飞行状态决定、跟窗无关的内容，必须**只挂一次**。
 *
 * 逐窗的东西（星尘、T2 曲壳带四边形、视口）不在这里 —— 它们在 [SkyRig] 上。
 *
 * ## 坐标
 *
 * 世界根摆在 **Stage 原点**（[originM] = 零向量），于是世界局部坐标 = Stage 坐标，
 * 旧实现里"减去窗心"的偏移在共享世界下自然退化为零偏移。
 * 这样逐窗几何（星尘按窗心烘、曲壳带四边形按 Stage 位姿摆）不需要改烘法。
 *
 * @property world 世界根实体（持 `PortalWorldComponent`）
 * @property skyAnchor 天球根实体（[followEye] 平移它）
 * @property sphere 银河带球
 * @property sphereMaterial 球体材质
 * @property rotatingEntities 随飞行姿态旋转的全部层
 * @property originM 世界根在 Stage 里的位置（米）；共享世界固定在原点
 */
internal class SharedUniverseWorld(
    val world: Entity,
    val skyAnchor: Entity,
    val sphere: Entity,
    val sphereMaterial: UnlitMaterial,
    val rotatingEntities: MutableList<Entity>,
    val originM: Vec3 = Vec3.ZERO,
    /**
     * 这个世界是否**没有舷窗**（地表 Stage 专用）。
     *
     * `true` 时世界根不持 `PortalWorldComponent`（内容直接进画面），
     * 且 [PortholeSpace.worldFullyDormant] 对它恒返回 `false` ——
     * 没有窗就没有"全部窗都休眠"这回事，天球必须每帧跟眼。
     */
    val apertureless: Boolean = false,
) {
    /** 天球球心的当前世界位置（Stage 坐标，米）。 */
    var anchorWorldM: Vec3 = Vec3.ZERO

    /** 星点 / 晕圈 / 深空三层（世界级，各一份）。 */
    var starPoints: Entity? = null
    var starHalos: Entity? = null
    var deepSky: Entity? = null

    /**
     * **程序化星点层**（世界级一份；程序化档用，见 `createProceduralStarPointMesh`）。
     *
     * 与 [starPoints] 的区别只是"星从哪来"：HYG 星表 vs 该星系自己的程序化星点
     * （同一份种子、同一张银道权重表）。两者由剖面**互斥**使用
     * （`SkyProfile.usesStarCatalog` / `usesProceduralBackdrop`），不会同框。
     */
    var proceduralStarPoints: Entity? = null

    /**
     * 轻量档星点实体（4.0 等上限，[WorldContentTier.LIGHT] 用）。
     *
     * ## 为什么必须挂在这个世界上，而不是挂在 [PortholeSpace] 上
     *
     * 它和 [starPoints] 是同一个世界的两块网格，可见性是**成对**切的：
     * 全量可见 ⇔ 轻量不可见。若把引用留在 [PortholeSpace] 上，
     * 而世界被拆掉（窗全删 → `removeUniverseWorld`）后引用还在，
     * 下一次降档会对着一个**已销毁的实体** `setEntityVisible` ——
     * 静默失败，且日志照旧打印"星点=限额"，窗外从此没有星点（BUG-0050）。
     * 挂在世界上 ⇒ 世界没了引用跟着没，重建后自然重挂。
     */
    var lightStarPoints: Entity? = null

    /** 天体 / 导航类世界级图层（各一份）。 */
    var bodies: Entity? = null
    var beacon: Entity? = null
    /** 各组轨道投影环（世界级）；元素 `null` = 该组网格还没建出来。 */
    var orbitGroups: Array<Entity?> = arrayOfNulls(ORBIT_RING_GROUP_COUNT)
    var escape: Entity? = null
    /** 天体世界视界线（世界级）；各窗共用一份网格，各自挂一个实体。 */
    var horizon: Entity? = null
    var glare: StarGlareLayer? = null
    var voidGalaxies: Entity? = null
    var star: StarLayerEntities? = null

    /** 背景切换闪光壳。 */
    var cover: SkyBackdropCover? = null

    /** 地面天空穹顶（切片 H，世界级一份；`null` = 还没建）。 */
    var dome: SkyDome? = null

    /** 地面天空云穹顶（阶段 1.3 模拟器版，世界级一份；`null` = 还没建）。 */
    var cloudDome: SkyDome? = null

    /**
     * 地面天空**云团粒子层**（穹顶 + 粒子混合方案的粒子那一半，世界级一份；`null` = 还没建）。
     *
     * 与 [cloudDome] 分开一份：底云是整球网格，粒子是几百片软边四边形 + 一张图集贴图，
     * 两者的网格 / 材质生命周期不同（粒子还额外持一张 `TextureResource`）。
     */
    var cloudPuffs: SkyDome? = null

    /**
     * 地面天空**空气透视层**（世界级一份；`null` = 还没建）。
     *
     * 单独一层而不是烘进云穹顶：顶点 alpha 由"眼到云带"的消光决定、与太阳高度无关，
     * 颜色则每帧取地平线色 ⇒ 昼夜 / 暮光 / 阴天都不用重建网格。
     * 半径必须比云穹顶与云团粒子层都靠内（`AIR_DOME_RADIUS_SHARE = 0.25`），
     * 这样"远 → 近"排序会把它画在所有云之后。
     */
    var airDome: SkyDome? = null

    /** 地面天空太阳盘（Phase 2.2，世界级一份；`null` = 还没建）。 */
    var sunDisk: SkyDome? = null

    /** 行星球面代理：label → 实体（世界级）。 */
    val planetProxies: HashMap<String, Entity> = HashMap()

    /**
     * 行星球面代理的 **depth-only 遮挡体**：label → 实体（世界级）。
     *
     * 每个内球是对应 [planetProxies] 外球的父节点，统一移动和缩放，只有外球自转。
     * 共用内缩的 L3 网格，材质为 `OPAQUE + alpha 0 + depthWrite`，把天体
     * 盘锥内的星点用深度测试剔除（问题 2「天体透出背景星辰」的修复，见
     * `docs/design/universe-visuals.md` §6.5.1 方案 A）。
     */
    val planetProxyOccluders: HashMap<String, Entity> = HashMap()

    /** 各行星代理当前细分级别（世界级）。 */
    val planetProxySubdivisions: HashMap<String, Int> = HashMap()

    /**
     * 行星球面代理的材质：label → `UnlitMaterial`（世界级）。
     *
     * 与 [planetProxies] 同生同灭：建实体时放进来，摘实体时移除（材质随实体一起丢弃，
     * 平台侧不需要单独 `close` —— `UnlitMaterial.create` 的产物归 ECS 实体持有）。
     * 跨带淡化每帧通过它写 `setOpacity`。
     */
    val planetProxyMaterials: HashMap<String, UnlitMaterial> = HashMap()

    /** 行星星环代理实体：label → 实体（世界级，阶段 2.4）。 */
    val planetRings: HashMap<String, Entity> = HashMap()

    /**
     * 天球圆面：label → 逐像素地表面片（世界级一份，ADR-0026 Phase B）。
     *
     * 与 [planetProxies] 同生同灭（世界拆掉一起关）；但它**不随天球姿态旋转** ——
     * 参数按 Stage 位姿算，转了就与窗外天体错位。
     */
    val planetDiscs: HashMap<String, PlanetSurfaceShaderSurface> = HashMap()

    /**
     * 还引用这个世界的窗数。
     *
     * 删窗时先减到 0 才真正拆世界：多扇窗共享同一个世界根，
     * "第一个窗删了就拆"会把还活着的窗的星空一起带走。
     */
    var openWindowCount: Int = 0
}
