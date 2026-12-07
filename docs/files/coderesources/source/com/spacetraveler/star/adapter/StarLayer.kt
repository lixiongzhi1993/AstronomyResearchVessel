package com.spacetraveler.star.adapter

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.rotateVector
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.star.StarAnimationCadence
import com.spacetraveler.star.StarApproach
import com.spacetraveler.star.StarCorona
import com.spacetraveler.star.StarLayerLayout
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 一颗星在**一扇窗**里的两层实体：光球圆盘 + 日冕。
 *
 * ## 2026-11-26：从三层变两层（去掉日珥弧）
 *
 * 旧的"3 条抛物线弧"在 25° 圆面上读作三条白色钩子（负责人：低质量日冕），
 * 已整层删除（`docs/bugs/BUG-0202`）。同时光球从 L6 球体换成**圆面贴图公告板**
 * （见 `StarSurfaceDisc` 的文件头）：65 个顶点取代 40,962 个，细节从"顶点级"
 * 提升到"纹素级"。
 *
 * ## 为什么单独一个类，而不是继续往 `PortholeSpace` 里塞
 *
 * `PortholeSpace` 已经负责 6 层天球的装配与补建，再往里加"星体的姿态合成 + 动画"
 * 会让它变成第二个组合根。这里把"一颗星怎么摆、怎么动"圈在自己的类里：
 * 删掉星体层时，`PortholeSpace` 只需去掉几行委托（`modular-decoupling.mdc` 的验收标准）。
 *
 * ## 姿态是**合成**的：`R = 天球姿态 × 公告板朝向 × 自转`
 *
 * 天球姿态由飞行层给出（`SkyFlightRig`），公告板朝向由"星球中心 → 眼睛"给出，
 * 自转是本层自己的。三者必须相乘而不是各自写一遍 —— 先自转再整体转到天球上，
 * 星体表面才会"在原地转"而不是"绕着房间转"。
 *
 * ## 动画只动**变换与材质色**
 *
 * KB 06 §7.4.1：`replaceWithMeshModel` 约 11.5 ms / 千顶点。所以动态感全部来自：
 *
 * | 手段 | 成本 |
 * | --- | --- |
 * | 光球圆盘绕视轴自转（圆面贴图跟着转） | 一次 `setQuaternion` |
 * | 日冕反向慢转 | 一次 `setQuaternion` |
 * | 日冕亮度脉动 | 一次 `setBaseColor` |
 *
 * 没有一项触碰网格。
 *
 * ## 光球自转为什么是"转圆面"而不是"转球"
 *
 * 圆面贴图是"沿视轴看过去的样子"，而自转轴就是视轴（恒星自转轴朝向玩家这一侧）。
 * 沿视轴旋转一张正交投影的圆面，与"球体绕视轴旋转"在数学上是同一件事
 * （只差 25° 视场的透视误差，圆面边缘 1 px 量级，看不出来）。
 */

/**
 * 装配一颗星的两层实体。
 *
 * ## 两层网格都是**单位几何**，尺寸与位置全部由实体变换给出
 *
 * 网格要所有窗共用一份（每 `createWithMeshModel` 约 0.5 s，KB 06 §7.4.1），
 * 而每扇窗的星体张角不同，所以：
 *
 * | 层 | 网格 | 缩放 | 位置 / 朝向 |
 * | --- | --- | --- | --- |
 * | 光球 | 单位圆盘（半径 1） | `(R, R, 1)` | 星球中心；绕天空轴与视轴自转 |
 * | 日冕 | 半边长 1 的正方形 | `(R/0.58 × 透视修正 × 0.994, 同左, 1)` | 中心沿法线朝眼睛挪 2%；**板面垂直于眼睛连线** |
 *
 * 日冕的缩放不能只写 `R/0.58`：板子被朝眼睛挪了 2%（比光球近 2%），投影后会被放大，
 * 贴图里"圆面以内强度为 0"的内缘就会落到光球轮廓**外面** —— 那是一条黑边。
 * 修正与 0.6% 的内缘压入都在 `StarLayerLayout.coronaHalfSizeM`（有单测）。
 *
 * ## 位置来自**天球方向**，不是"正前方"（2026-11-02 修正）
 *
 * 旧实现把各层钉在局部 `(0, 0, −d)`。实体自身的位置不受它自己的四元数影响，
 * 所以转向时恒星一直贴在视野正中、只是原地自转。现在位置由
 * `StarLayerLayout.placementOf` 按"天球方向 × 姿态旋转"算出来，
 * 姿态每变一次就重算（[StarLayerEntities.applySkyOrientation]）——
 * 于是转向时恒星会像真实天体一样**滑出舷窗**。
 *
 * @param world 天球根实体（星体挂在它下面；根只做平移，局部坐标轴与 Stage 同向）
 * @param discMesh 单位圆盘网格（半径 1、法线 +Z）
 * @param coronaMesh 半边长 1 的日冕公告板网格
 * @param coronaTexture 日冕贴图
 * @param surfaceTexture 圆面贴图（基色 / 临边昏暗 / 米粒 / 黑子全在里面）。
 *   `null` = 纯色圆盘（贴图烘焙失败时的降级路径，颜色取 [photosphereColor]）
 * @param photosphereColor 光球基色（取自 `SkyBody` 的顶点色）；只在没有贴图时使用
 * @param glowColor 光晕基色。恒星 / 中子星传 `null` = 由光球色推日冕色（[coronaGlowColor]）；
 *   黑洞传**中性白** —— 盘的颜色已经按黑体谱烘进贴图（`createBlackHoleLensTexture`），
 *   这里再乘一个天体色会把两侧的色温差洗掉
 * @param glowEdgeRatio 光晕贴图里"圆面半径占板半边的比例"，必须与 [coronaTexture] 一致：
 *   恒星 / 中子星的日冕贴图是 [StarCorona.DISC_EDGE_RATIO]，黑洞的透镜贴图是
 *   `BlackHoleGlowPaths.BAKED_EDGE_RATIO`（阴影只占 0.28，盘才装得进板里）
 * @param approach 抵达逼近的时间线：光球半径 R 与到站距离 d 的唯一真值（见 [StarApproach]）
 * @param starSkyDirection 恒星在**天球坐标**下的方向（单位向量；未经姿态旋转）
 * @param skyRootWorldM 天球球心（米，Stage 坐标，= 窗心）
 * @param eyeWorldM 眼睛位置（米，Stage 坐标）——**挂上那一刻**的位置，之后冻结为"定位眼"
 * @param approachProgress 初始逼近进度（0 = 远点、1 = 到站）
 * @param glowCrossfade 是否再建一层**同位置的光晕公告板**（黑洞的吸积盘流转用）。
 *   两层各自持一份材质与贴图，按 [StarLayerEntities.setGlowCrossfade] 的权重做加法叠加；
 *   权重和恒为 1，所以叠出来的亮度和单层完全一致，只有花纹在交叉淡化中"流"起来。
 *   恒星 / 中子星传 `false`：多一层就是多一次 draw call，而它们的日冕本来不需要。
 */
fun attachStarLayer(
    world: Entity,
    discMesh: MeshResource,
    coronaMesh: MeshResource,
    coronaTexture: TextureResource,
    surfaceTexture: TextureResource?,
    photosphereColor: LinearRgb,
    glowColor: LinearRgb? = null,
    glowEdgeRatio: Double = StarCorona.DISC_EDGE_RATIO.toDouble(),
    approach: StarApproach,
    starSkyDirection: Vector3,
    skyRootWorldM: Vector3,
    eyeWorldM: Vector3,
    approachProgress: Float = 1f,
    glowCrossfade: Boolean = false,
    limbTexture: TextureResource? = null,
    limbColor: LinearRgb? = null,
    jetCoreMesh: MeshResource? = null,
    jetSheathMesh: MeshResource? = null,
    jetAxisSky: Vector3? = null,
    jetColor: LinearRgb? = null,
): StarLayerEntities {
    // 贴图里**已经含基色**（`starSurfaceArgbPixels` 烘的就是"基色 × 临边昏暗 × 米粒"），
    // 所以有贴图时材质基色必须是**白**，只负责原样画出来。
    //
    // 2026-12-06 修：这里原来传的是 `photosphereColor`，于是基色被乘了两次 ——
    // 中子星实测 T1 圆面 `(69,87,140)`，而同一个基色在 T2 上是 `(160,170,196)`，
    // 接管那一帧整块亮 1.8 倍。T1 的贴图论与 `createPhotosphereMaterial` 的 KDoc
    // 早就写了"基色显式设成白色"，只是调用点没照做。
    val photosphereTint = if (surfaceTexture != null) LinearRgb(1f, 1f, 1f) else photosphereColor
    val photosphereMaterial = createPhotosphereMaterial(surfaceTexture, photosphereTint)
    val photosphere =
        ModelEntity(
            mesh = discMesh,
            material = photosphereMaterial,
        )
            .apply { setName(STAR_PHOTOSPHERE_NAME) }

    val coronaColor = glowColor ?: coronaGlowColor(photosphereColor)
    val coronaMaterial =
        createGlowMaterial(GLOW_MATERIAL_INTENSITY).apply {
            setBaseColor(Color4(coronaColor.red, coronaColor.green, coronaColor.blue, 1f))
            setBaseColorTexture(coronaTexture)
        }
    val corona =
        ModelEntity(mesh = coronaMesh, material = coronaMaterial)
            .apply { setName(STAR_CORONA_NAME) }

    // 第二层光晕：只在黑洞用（吸积盘流转）。起点权重 0 = 完全透明，
    // 所以即便动画还没开始，它也只是"一张黑图叠在加法混合里"，不改变画面。
    var coronaBack: Entity? = null
    var coronaBackMaterial: UnlitMaterial? = null
    if (glowCrossfade) {
        coronaBackMaterial =
            createGlowMaterial(GLOW_MATERIAL_INTENSITY).apply {
                setBaseColor(Color4(0f, 0f, 0f, 1f))
                setBaseColorTexture(coronaTexture)
            }
        coronaBack =
            ModelEntity(mesh = coronaMesh, material = coronaBackMaterial)
                .apply { setName(STAR_CORONA_BACK_NAME) }
    }

    // 圆面外结构（日珥 / 针状体）：与日冕同一块公告板几何、同一套摆放，
    // 单独的贴图与材质。没有贴图（致密残骸 / 无对流恒星）就不建这一层。
    val limbMaterial =
        if (limbTexture != null && limbColor != null) {
            createLimbGlowMaterial(limbTexture, limbColor)
        } else {
            null
        }
    val limb =
        limbMaterial?.let { material ->
            ModelEntity(mesh = coronaMesh, material = material)
                .apply { setName(STAR_LIMB_NAME) }
        }

    listOfNotNull(photosphere, corona, coronaBack, limb).forEach { world.addChild(it) }

    // 射流只在"有网格 + 有轴 + 有颜色"时建：三者缺一就保持"没有这一层"，
    // 不能因为射流建不出来而影响本体（本体是抵达时唯一必须看得见的东西）。
    val jets =
        if (jetCoreMesh != null && jetSheathMesh != null && jetAxisSky != null && jetColor != null) {
            JetEntities.attach(world, jetCoreMesh, jetSheathMesh, jetAxisSky, jetColor)
        } else {
            null
        }

    return StarLayerEntities(
        parentWorld = world,
        photosphere = photosphere,
        photosphereMaterial = photosphereMaterial,
        photosphereColor = photosphereTint,
        corona = corona,
        coronaMaterial = coronaMaterial,
        coronaColor = coronaColor,
        starSkyDirection = starSkyDirection,
        skyRootWorldM = skyRootWorldM,
        eyeWorldM = eyeWorldM,
        approach = approach,
        approachProgress = approachProgress,
        glowEdgeRatio = glowEdgeRatio,
        coronaBack = coronaBack,
        coronaBackMaterial = coronaBackMaterial,
        limb = limb,
        limbMaterial = limbMaterial,
        limbColor = limbColor,
        jets = jets,
    )
}

/**
 * 一颗星的**两层实体与其可变状态**。
 *
 * 由 [attachStarLayer] 产出；`PortholeSpace` 只持有引用并转发姿态 / 动画。
 *
 * ## 谁决定位置与朝向
 *
 * | 因素 | 影响 | 何时重算 |
 * | --- | --- | --- |
 * | 天球姿态（飞行姿态的逆） | 星球中心在房间里的方向 | 每次 [applySkyOrientation] |
 * | 眼睛位置（**实时**） | 公告板法线（板面垂直于眼睛连线） | 每帧比对，变了才重算 |
 * | 逼近进度（抵达） | 星球中心到眼睛的距离（半径不变） | 每次 [setApproachProgress] |
 * | 巡航压缩位姿 | 距离 **与** 半径同改（角径保真） | 每次 [setRenderPlacement] |
 * | 自转 / 脉动 | 只改四元数与材质色 | 每帧（不触碰位置与缩放） |
 *
 * 位置与缩放的重算只是十几次浮点运算 + 几个 `setPosition`，比"每帧重建网格"便宜四个数量级。
 *
 * ## "定位眼"与"实时眼"必须分开（2026-11-02，阶段 E）
 *
 * 天球根实体是**跟着眼睛平移**的（阶段 A），所以局部坐标 `dir × d` 会让天体一直跟着头走 ——
 * 那是"无限远"的行为，也是"贴纸在放气"的来源。抵达逼近要的是**视差**：天体钉在世界上，
 * 玩家走动时它的角位置才平移。所以位置用挂上那一刻的眼睛（`anchorEyeWorldM`），
 * 公告板朝向仍用实时眼睛（板面必须正对玩家，否则日冕被看扁）。
 *
 * @param parentWorld 天球根实体（`detach` 时从这里摘掉两层）
 * @param photosphere 光球圆盘实体（写深度的那一层）
 * @param photosphereMaterial 光球材质（换贴图时要写它；后台烘焙完成后由
 *   [replaceSurfaceTexture] 换成 512² 成品）
 * @param photosphereColor 光球材质的**基色**：有贴图时是白（贴图里已含天体基色），
 *   没有贴图时是天体基色。曝光增益乘在它上面（见 [setSurfaceExposure]），
 *   所以必须记住这个原值，不能每次从材质读回被乘过的值
 * @param corona 日冕公告板
 * @param coronaMaterial 日冕材质（亮度脉动要改它）
 * @param coronaColor 日冕基色（脉动时按它缩放，避免每帧重新推色）
 * @param starSkyDirection 恒星在天球坐标下的方向（单位向量）
 * @param skyRootWorldM 天球球心（Stage 坐标）
 * @param eyeWorldM 眼睛位置（Stage 坐标）：**挂上那一刻**的值，定位用，之后不再跟随
 * @param approach 抵达逼近的时间线（光球半径与到站距离的唯一真值）
 * @param approachProgress 初始逼近进度（0 = 远点、1 = 到站）
 * @param glowEdgeRatio 光晕贴图里圆面半径占板半边的比例（与 [attachStarLayer] 的同名参数一致）
 * @param coronaBack 第二层光晕公告板（黑洞吸积盘流转用）；`null` = 只有一层
 * @param coronaBackMaterial 第二层的材质（交叉淡化时与第一层配权重一起写基色）
 */
class StarLayerEntities(
    private val parentWorld: Entity,
    val photosphere: Entity,
    private val photosphereMaterial: UnlitMaterial,
    private val photosphereColor: LinearRgb,
    val corona: Entity,
    private val coronaMaterial: UnlitMaterial,
    private val coronaColor: LinearRgb,
    private var starSkyDirection: Vector3,
    private var skyRootWorldM: Vector3,
    private var eyeWorldM: Vector3,
    /** 抵达逼近的时间线：半径与到站距离的唯一真值（日志也要读它）。 */
    val approach: StarApproach,
    approachProgress: Float = 1f,
    private var glowEdgeRatio: Double = StarCorona.DISC_EDGE_RATIO.toDouble(),
    private val coronaBack: Entity? = null,
    private val coronaBackMaterial: UnlitMaterial? = null,
    /** 圆面外结构层（日珥 / 针状体）；`null` = 没有这一层（致密残骸 / 无对流恒星）。 */
    private val limb: Entity? = null,
    private val limbMaterial: UnlitMaterial? = null,
    /** 日珥发光色（原色，曝光增益乘在它上面；见 [pulse]）。 */
    private val limbColor: LinearRgb? = null,
    /** 中子星两极射流层；`null` = 这个天体没有射流（恒星 / 白矮星 / 黑洞）。 */
    private val jets: JetEntities? = null,
) {
    /** 这一层是否开了双层光晕（黑洞）。`false` 时交叉淡化相关的写入全部短路。 */
    val hasGlowCrossfade: Boolean get() = coronaBack != null && coronaBackMaterial != null

    /**
     * 两层光晕的**显示权重**（前层, 后层），和恒为 1。
     *
     * 为什么权重和恒为 1：两层是**加法**混合，`w + (1−w) = 1` 保证交叉淡化的中点
     * 亮度与单层完全一致 —— 否则每次换帧都会看到一次"忽明忽暗"的呼吸。
     */
    private var frontGlowWeight: Float = 1f

    /**
     * 表面曝光增益（视觉自适应，见 `StarExposure`）：乘在光球与日冕的基色上。
     *
     * 1 = 远看满亮度；越小 = 离得越近（恒星占的视野越大，眼睛把增益压得越低）。
     * 由 [setSurfaceExposure] 写入，只影响材质基色，**不改半径 / 距离**。
     */
    private var surfaceGain: Float = 1f

    /** 后层当前挂着的贴图（换帧时只换它，前层不动），供调用方比对避免重复写。 */
    var backGlowTexture: TextureResource? = null
        private set

    /** 最近一次套用的天球姿态；`null` = 还没套过（按"天球坐标 = Stage 坐标"兜底）。 */
    private var skyRotation: Quat? = null

    /**
     * 超巡径向压缩覆盖：非 null 时 [applyLayout] 用这对 `(距离, 半径)`，
     * 不再读 [approach] 时间线（见 [CelestialDepthCompression]）。
     */
    private var cruiseDistanceM: Double? = null

    /** 与 [cruiseDistanceM] 配对的渲染半径（米）；仅超巡覆盖时有值。 */
    private var cruiseRadiusM: Double? = null
    /**
     * 定位用的眼睛位置（Stage 坐标）：**创建时冻结**，玩家走动不改它。
     *
     * 冻结它 = 天体钉在世界上 ⇒ 走动时角位置平移（视差）；跟着改 = 天体永远贴在视野里
     * （无限远的贴纸）。两者的区别只在"人动"时才看得出来，所以单靠截图验不了。
     */
    private val anchorEyeWorldM: Vector3 = eyeWorldM

    /** 当前逼近进度：0 = 远点，1 = 到站。距离由 [approach] 按它算。 */
    var approachProgress: Float = approachProgress.coerceIn(0f, 1f)
        private set

    /**
     * 最近一次算出的公告板朝向（把网格局部 `+Z` 转到"星球中心 → 眼睛"）。
     *
     * 自转/脉动只改四元数，所以必须缓存这一份：每帧重新求"朝向眼睛"要多算两次
     * 归一化，而它一帧内其实不变。
     */
    private var billboardRotation: Quat = Quat.identity()

    /** 场景累计秒数；`null` 表示还没开始动（只套姿态、不自转）。 */
    private var elapsedSeconds: Float? = null

    /**
     * 上一次**写 ECS** 时的场景秒数（自转 / 脉动的节流基准）。
     *
     * 与 [elapsedSeconds] 分开：后者每帧都更新，用于"眼睛移动时重算位置"这类必须实时的逻辑；
     * 本字段只记"真正提交给引擎"的时刻，见 [StarAnimationCadence]。
     */
    private var lastWrittenAnimationSeconds: Float? = null

    /** 最近一次布局的接缝读数（`star seam` 直接返回它；空 = 还没布局过）。 */
    private var lastSeamReport: String = "尚未布局"

    /** `star seam` 的一行读数：光球轮廓与日冕内缘的视半径比较（见 [seamReportOf]）。 */
    fun seamReportLine(): String = lastSeamReport

    /** 恒星在天球坐标下的方向（单位向量）；姿态旋转后才是它在房间里的方向。 */
    val skyDirection: Vector3 get() = starSkyDirection

    /**
     * 天球球心移动了（天球跟眼：`PortholeSpace.followEye`）。重算两层的位置。
     *
     * ## 为什么必须通知本层
     *
     * 星体的局部坐标是"世界位置 − 天球球心"。球心跟着眼睛平移之后，如果本层还按
     * 旧球心算，恒星就会**跟着球心一起平移** —— 表现是"走到哪，那颗星都黏在你视线里"，
     * 而真实的天体应该在天球上纹丝不动。
     *
     * ## 设计距离不变
     *
     * 眼睛到星球的距离由 [approach] 按逼近进度给出，移动球心**不改**它：
     * 位置仍按 `定位眼 + 方向 × 距离` 算，所以张角与视差行为都不变，
     * 球心只影响"局部坐标从哪量起"。
     *
     * @param newSkyRootWorldM 新的天球球心（米，Stage 坐标）
     */
    fun moveSkyRoot(newSkyRootWorldM: Vector3) {
        if (newSkyRootWorldM.x == skyRootWorldM.x &&
            newSkyRootWorldM.y == skyRootWorldM.y &&
            newSkyRootWorldM.z == skyRootWorldM.z
        ) {
            return
        }
        skyRootWorldM = newSkyRootWorldM
        applyLayout()
    }

    /**
     * 套用天球姿态：重算两层的位置与公告板朝向。
     *
     * @param rotation 天球旋转（天球坐标 → Stage 坐标）
     * @param eye 眼睛位置（米，Stage 坐标）；不传则沿用上次的值
     */
    fun applySkyOrientation(rotation: Quat, eye: Vector3 = eyeWorldM) {
        skyRotation = rotation
        eyeWorldM = eye
        applyLayout()
        applyRotations(elapsedSeconds)
        // 刚写过一次四元数：把节流基准也推到这里，避免同一帧内再补一次重复写入
        lastWrittenAnimationSeconds = elapsedSeconds
    }

    /**
     * 推进动画：光球自转 + 日冕反向慢转 + 亮度脉动。**每帧调一次**。
     *
     * ## 每帧被调 ≠ 每帧都写 ECS
     *
     * 自转 / 脉动按 [StarAnimationCadence] 降到 **12 Hz** 才真正提交一次：
     * 逐帧写是每帧 3 次跨进程写，而每帧的实际变化量只有 0.003°/±0.0008，
     * 看不出差别却要付 3 次 Binder（官方经验 `only-submit-materially-changed-ecs-values`）。
     *
     * 动画**速度**不受影响：角度一律按真实 [elapsedSeconds] 算，只是更新频率低。
     *
     * 眼睛位置变化仍**立即**重算（不节流）：公告板要一直正对玩家，否则日冕会被看扁。
     * 注意位置用的是**冻结的定位眼**（[anchorEyeWorldM]），所以走动只改朝向、不改角位置 ——
     * 角位置按真实视差自己移动，那正是"天体钉在世界上"的证据。
     *
     * @param elapsedSeconds 场景累计秒数（单调递增，调用方持有）
     * @param eye 眼睛位置（米，Stage 坐标）；玩家走动时公告板要跟着重新对准
     */
    fun updateAnimation(elapsedSeconds: Float, eye: Vector3 = eyeWorldM) {
        this.elapsedSeconds = elapsedSeconds
        // 逐分量比较：SDK 的 `Vector3` 不保证 `equals` 有数值语义
        if (eye.x != eyeWorldM.x || eye.y != eyeWorldM.y || eye.z != eyeWorldM.z) {
            eyeWorldM = eye
            applyLayout()
        }
        if (!StarAnimationCadence.shouldWrite(lastWrittenAnimationSeconds, elapsedSeconds)) return
        lastWrittenAnimationSeconds = elapsedSeconds
        applyRotations(elapsedSeconds)
        pulse(elapsedSeconds)
    }

    /**
     * 设置抵达逼近的进度：**只改距离，不改半径**（见 [StarApproach]）。
     *
     * 会清掉超巡压缩覆盖，避免抵达动画与巡航位姿抢同一套 Transform。
     *
     * @param progress 0 = 远点、1 = 到站；越界会被夹住
     */
    fun setApproachProgress(progress: Float) {
        if (!progress.isFinite()) return
        val next = progress.coerceIn(0f, 1f)
        cruiseDistanceM = null
        cruiseRadiusM = null
        if (next == approachProgress) {
            applyLayout()
            return
        }
        approachProgress = next
        applyLayout()
    }

    /**
     * 超巡每帧位姿：距离与半径一起写（角径保真），**不重建网格**。
     *
     * @param distanceM 眼睛到天体中心的渲染距离（米，> 0）
     * @param radiusM 光球渲染半径（米，> 0）
     * @param skyDirection 天球方向（单位向量）；船绕飞时主星方向会变
     */
    fun setRenderPlacement(distanceM: Double, radiusM: Double, skyDirection: Vector3 = starSkyDirection) {
        if (!(distanceM > 0.0) || !distanceM.isFinite()) return
        if (!(radiusM > 0.0) || !radiusM.isFinite()) return
        cruiseDistanceM = distanceM
        cruiseRadiusM = radiusM
        starSkyDirection = skyDirection
        // 巡航视为已到站：避免抵达进度 < 1 时组合根误挡积分
        approachProgress = 1f
        applyLayout()
    }

    /** 当前眼睛到天体中心的距离（米）：超巡覆盖优先，否则由逼近进度换算。 */
    fun currentDistanceM(): Double =
        cruiseDistanceM ?: approach.distanceAt(approachProgress.toDouble())

    /** 当前光球渲染半径（米）：超巡覆盖优先。 */
    fun currentRadiusM(): Double = cruiseRadiusM ?: approach.radiusM

    /**
     * 重算两层的位置 / 缩放 / 公告板朝向。
     *
     * 算法全部在 `StarLayerLayout.placementOf`（纯函数，可单测），这里只负责把结果
     * 写进 ECS。**注意**：天球根实体只做平移，所以"相对窗心的位移"可以直接当局部坐标。
     */
    private fun applyLayout() {
        val rotation = skyRotation ?: Quat.identity()
        // 天球方向 × 天球姿态 = 恒星在 Stage 坐标里的方向（转向时它会变，恒星因此滑出舷窗）
        val stageDirection = rotateVector(rotation, starSkyDirection)
        val distanceM = cruiseDistanceM ?: approach.distanceAt(approachProgress.toDouble())
        val radiusM = cruiseRadiusM ?: approach.radiusM
        val placement =
            StarLayerLayout.placementOf(
                starStageDirection = stageDirection.toDoubleVec3(),
                starDistanceM = distanceM,
                photosphereRadiusM = radiusM,
                skyRootWorldM = skyRootWorldM.toDoubleVec3(),
                eyeWorldM = eyeWorldM.toDoubleVec3(),
                // 定位眼冻结在挂上那一刻：天体钉在世界上，走动才有视差（阶段 E）
                positionEyeWorldM = anchorEyeWorldM.toDoubleVec3(),
                glowEdgeRatio = glowEdgeRatio,
            )
        val radius = placement.photosphereRadiusM.toFloat()
        // 光球是**正对眼睛的圆盘**：Z 不缩放（厚度没有意义，板面法线由四元数给）
        photosphere.components[TransformComponent::class.java]?.apply {
            setPosition(placement.photosphereCenterM.toVector3())
            setScaleVector(Vector3(radius, radius, 1f))
        }
        val halfSize = placement.coronaHalfSizeM.toFloat()
        corona.components[TransformComponent::class.java]?.apply {
            setPosition(placement.coronaCenterM.toVector3())
            setScaleVector(Vector3(halfSize, halfSize, 1f))
        }
        // 第二层光晕与第一层**逐位同位置、同尺寸**：错开就是两个错位的盘（BUG 级画面）
        coronaBack?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(placement.coronaCenterM.toVector3())
            setScaleVector(Vector3(halfSize, halfSize, 1f))
        }
        // 日珥层与日冕**同尺寸、同法线**（贴图的内缘就是光球轮廓），
        // 只再朝眼睛挪一点点：两层都是加法、都不写深度，共面时会出现逐帧闪点。
        limb?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(
                (placement.coronaCenterM +
                    placement.billboardNormal * (placement.photosphereRadiusM * LIMB_FORWARD_SHARE))
                    .toVector3(),
            )
            setScaleVector(Vector3(halfSize, halfSize, 1f))
        }
        billboardRotation = quatFromTo(BILLBOARD_LOCAL_NORMAL, placement.billboardNormal.toVector3())
        // 射流与光球**同一个中心、同一个星体半径缩放**：网格以星体半径为单位，
        // 射流长度 = 半径 × 48，所以远近变化时射流与本体永远同比例。
        jets?.applyPlacement(placement.photosphereCenterM, placement.photosphereRadiusM, rotation)
        lastSeamReport = seamReportOf(placement)
    }

    /**
     * 最近一次布局的**接缝读数**（`star seam` 调试指令用；纯字符串，不改任何状态）。
     *
     * 这一行回答三个问题，全部是"光球轮廓 vs 日冕内缘"的**视半径**比较：
     *
     * 1. 内缘压进轮廓多少（正数 = 压进去 = 有重叠；负数 = 落到外面 = 一定有黑边）；
     * 2. 折成弧分是多少（换算成屏幕像素要看窗宽，日志里给弧分是因为它与分辨率无关）；
     * 3. 当前的圆面 / 板半径与眼睛距离 —— 出问题时要能算出"是不是板没跟上距离"。
     *
     * @param placement 刚写进 ECS 的那一份布局
     * @return 一行读数；退化输入（半径或距离非正）返回"不可用"
     */
    private fun seamReportOf(placement: StarLayerLayout.StarPlacement): String {
        val radiusM = placement.photosphereRadiusM
        val normal = placement.billboardNormal
        val depthM = DoubleVec3.dot(placement.coronaCenterM - placement.photosphereCenterM, normal)
        if (!(radiusM > 0.0) || !(depthM > 0.0)) return "不可用（半径/深度退化）"
        // 眼睛到板心的距离：板心比光球中心离眼睛近 depthM
        val boardDistanceM = currentDistanceM() - depthM
        if (!(boardDistanceM > 0.0)) return "不可用（板贴到眼睛上）"
        val limbAngle = atan2(radiusM, currentDistanceM())
        val innerEdgeAngle = atan2(placement.coronaHalfSizeM * glowEdgeRatio, boardDistanceM)
        val overlapAngle = limbAngle - innerEdgeAngle
        val overlapRatio = 1.0 - (innerEdgeAngle / limbAngle)
        return String.format(
            Locale.US,
            "圆面=%.3f m 眼距=%.3f m 板半边=%.3f m 板深=%.3f m 轮廓=%.3f° 内缘=%.3f° " +
                "重叠=%.3f°(%.2f%%, %.1f 弧分) 判定=%s",
            radiusM,
            currentDistanceM(),
            placement.coronaHalfSizeM,
            depthM,
            Math.toDegrees(limbAngle),
            Math.toDegrees(innerEdgeAngle),
            Math.toDegrees(overlapAngle),
            overlapRatio * 100.0,
            Math.toDegrees(overlapAngle) * 60.0,
            if (overlapRatio > 0.0) "有重叠" else "**内缘落到轮廓外 = 黑边**",
        )
    }

    /**
     * 写两个实体的四元数。
     *
     * - 光球绕**视轴**（= 公告板法线）自转：圆面贴图跟着转，"表面在转"而不改变轮廓；
     * - 日冕绕**自身法线**（= 眼睛连线）反向慢转：板面始终正对眼睛，
     *   旋转只发生在板面内，所以任何角度看都是一整圈日冕；与光球反向产生一点视差，
     *   读起来像"外层大气"。
     */
    private fun applyRotations(elapsedSeconds: Float?) {
        val seconds = elapsedSeconds ?: 0f
        val photosphereSpin = spinZ(seconds * PHOTOSPHERE_SPIN_DEG_PER_SECOND)
        val coronaSpin = spinZ(seconds * CORONA_SPIN_DEG_PER_SECOND)
        setRotation(photosphere, billboardRotation.times(photosphereSpin))
        setRotation(corona, billboardRotation.times(coronaSpin))
        coronaBack?.let { setRotation(it, billboardRotation.times(coronaSpin)) }
        // 日珥与光球**同速同向**：它属于恒星表面（磁结构），不能跟着日冕反向慢转
        limb?.let { setRotation(it, billboardRotation.times(photosphereSpin)) }
    }

    /**
     * 亮度脉动（两层光晕按交叉淡化权重分别写基色）。
     *
     * 日冕用 [CORONA_PULSE_SECONDS] 一个慢周期：日冕应该"稳"，晃的是它自己的条纹。
     * 双层光晕（黑洞）时：前层权重 `w`、后层 `1−w`。加法混合下总亮度
     * = `coronaColor × level × (w + 1 − w)` = 与单层完全一致，所以换帧不会闪。
     */
    private fun pulse(elapsedSeconds: Float) {
        // 日珥跟着曝光走、**不跟着日冕脉动**：脉动是"外层大气在呼吸"，
        // 日珥是贴在表面上的磁结构，忽明忽暗反而像闪烁的坏点。
        val limbMaterialRef = limbMaterial
        val limbColorRef = limbColor
        if (limbMaterialRef != null && limbColorRef != null) {
            runCatching {
                limbMaterialRef.setBaseColor(
                    Color4(
                        (limbColorRef.red * surfaceGain).coerceIn(0f, 1f),
                        (limbColorRef.green * surfaceGain).coerceIn(0f, 1f),
                        (limbColorRef.blue * surfaceGain).coerceIn(0f, 1f),
                        1f,
                    ),
                )
            }
        }
        val coronaLevel =
            (CORONA_PULSE_BASE + CORONA_PULSE_AMPLITUDE *
                sin(elapsedSeconds * TWO_PI / CORONA_PULSE_SECONDS)) * surfaceGain
        val backMaterial = coronaBackMaterial
        if (backMaterial == null) {
            coronaMaterial.setBaseColor(
                Color4(
                    (coronaColor.red * coronaLevel).coerceIn(0f, 1f),
                    (coronaColor.green * coronaLevel).coerceIn(0f, 1f),
                    (coronaColor.blue * coronaLevel).coerceIn(0f, 1f),
                    1f,
                ),
            )
            return
        }
        val front = frontGlowWeight.coerceIn(0f, 1f)
        val back = 1f - front
        coronaMaterial.setBaseColor(
            Color4(
                (coronaColor.red * coronaLevel * front).coerceIn(0f, 1f),
                (coronaColor.green * coronaLevel * front).coerceIn(0f, 1f),
                (coronaColor.blue * coronaLevel * front).coerceIn(0f, 1f),
                1f,
            ),
        )
        backMaterial.setBaseColor(
            Color4(
                (coronaColor.red * coronaLevel * back).coerceIn(0f, 1f),
                (coronaColor.green * coronaLevel * back).coerceIn(0f, 1f),
                (coronaColor.blue * coronaLevel * back).coerceIn(0f, 1f),
                1f,
            ),
        )
    }

    /**
     * 设置双层光晕的**交叉淡化位置**（0 = 只显示后层，1 = 只显示前层）。
     *
     * 真正的 ECS 写入发生在下一次 [pulse]（12 Hz），所以每帧调用也只付两次
     * 跨进程写 —— 与自转 / 脉动同一套节流策略。
     *
     * @param weight 前层权重（0..1）；越界会被夹住。没有双层时调用无副作用
     */
    fun setGlowCrossfade(weight: Float) {
        if (!hasGlowCrossfade) return
        if (!weight.isFinite()) return
        frontGlowWeight = weight.coerceIn(0f, 1f)
    }

    /**
     * 换光晕贴图（黑洞的引力透镜烘焙完成时用）。
     *
     * ## 为什么要连边缘比例一起换
     *
     * 公告板半边长 = `半径 / glowEdgeRatio`：贴图里"圆面"占多少，板子就要放大多少倍
     * （见 `StarLayerLayout.placementOf`）。吸积环是 0.58、透镜贴图是 0.28，
     * 只换贴图不换比例，阴影会缩进球里（或盘子溢出板外被裁掉）。
     * 换完必须 [applyLayout]，否则下一次重算位置之前板子还是旧尺寸。
     *
     * @param texture 新的光晕贴图（调用方持有生命周期）
     * @param edgeRatio 新贴图里圆面半径占板半边的比例
     * @param back `true` = 换到**第二层**（双层光晕的后层）。前层不动，
     *   这正是交叉淡化换帧的成本来源：换帧只写一次材质，不会同时改两层的贴图
     */
    fun replaceGlowTexture(texture: TextureResource, edgeRatio: Double, back: Boolean = false) {
        if (!(edgeRatio > 0.0) || !edgeRatio.isFinite()) return
        val target = if (back) coronaBackMaterial else coronaMaterial
        if (target == null) return
        runCatching { target.setBaseColorTexture(texture) }
            .onFailure { return }
        if (back) backGlowTexture = texture
        if (edgeRatio == glowEdgeRatio) return
        glowEdgeRatio = edgeRatio
        applyLayout()
    }

    /**
     * 换光球圆面贴图（后台烘焙完成时用）。
     *
     * ## 为什么要单独一个入口
     *
     * 圆面贴图已经搬出主线程（[StarSurfaceBakeJob]）：实体先挂 96² 占位，512² 成品
     * 在后台就绪后由帧线程写进材质。**只换贴图，不重建实体** —— 重建一次
     * `MeshResource.createWithMeshModel` 约 0.5–1.0 s，而这里只是一次 `setBaseColorTexture`。
     *
     * 旧贴图的释放**不在这里**：它是全场景共用的全局资源，由 `PortholeSpace` 统一记账
     * （两个窗口共用一个材质对象之外的贴图时，谁先换完就关会留下悬空句柄）。
     *
     * @param texture 新的圆面贴图（调用方持有生命周期）
     */
    fun replaceSurfaceTexture(texture: TextureResource) {
        runCatching { photosphereMaterial.setBaseColorTexture(texture) }
    }

    /**
     * 换圆面外结构贴图（后台烘焙完成时用）。
     *
     * 与 [replaceSurfaceTexture] 同一条路径：只写材质，不重建实体。
     * 这一层在挂星时就已经存在（占位 96²），所以不存在"贴图到了但没有实体"的情况。
     *
     * @param texture 新贴图（调用方持有生命周期）
     */
    fun replaceLimbTexture(texture: TextureResource) {
        runCatching { limbMaterial?.setBaseColorTexture(texture) }
    }

    /**
     * 设置**表面曝光增益**（视觉光照自适应，见 [com.spacetraveler.star.StarExposure]）。
     *
     * ## 为什么只写基色
     *
     * 光球圆面贴图已经烘进了米粒 / 黑子 / 临边昏暗，它们都是**乘法**的细节：
     * 基色乘 0.55，圆面整体变暗但对比度不变（这是要的）。改成压 alpha 或换贴图都会
     * 走进"每个距离一套贴图"的坑，而且抖动明显。
     *
     * ## 节流
     *
     * 只在增益变化超过 [SURFACE_EXPOSURE_WRITE_STEP]（0.01）时才写一次材质；
     * 逼近过程中每帧都在变，但真正提交约几十次，与日冕脉动同一量级的成本。
     * 日冕基色在下一次 [pulse]（12 Hz）时一并乘上新增益。
     *
     * @param gain 增益（1 = 远看满亮度，见 [com.spacetraveler.star.StarExposure.surfaceGain]）；越界会夹到 0..1
     */
    fun setSurfaceExposure(gain: Float) {
        if (!gain.isFinite()) return
        val next = gain.coerceIn(0f, 1f)
        if (kotlin.math.abs(next - surfaceGain) < SURFACE_EXPOSURE_WRITE_STEP) return
        surfaceGain = next
        // 立即写光球：它是画面主体，滞后 83 ms（等下一次脉动）在逼近末尾看得出来
        runCatching {
            photosphereMaterial.setBaseColor(
                Color4(
                    (photosphereColor.red * surfaceGain).coerceIn(0f, 1f),
                    (photosphereColor.green * surfaceGain).coerceIn(0f, 1f),
                    (photosphereColor.blue * surfaceGain).coerceIn(0f, 1f),
                    1f,
                ),
            )
        }
    }

    /**
     * 设置可见性（离开行星系时隐藏，不释放资源）。 */
    fun setVisible(visible: Boolean) {
        jets?.setVisible(visible)
        setSurfaceVisible(visible)
    }

    /**
     * 只显隐**表面几层**（光球圆面 + 日冕 + 日冕背层 + 临边光晕），**射流保持原状**。
     *
     * ## 为什么需要它（2026-12-06，负责人口径「近域也要看得见射流根部」）
     *
     * T2 曲壳带接管中心天体时，窗面已经逐纹素画出光球；星层的光球和日冕是**眼睛锚定**
     * 的真几何、画在窗面之前，留着就会盖住窗面 —— 所以它们必须收起。
     * 但射流是同一层的另一条网格：一概 `setVisible(false)` 会把**射流根部**一起收掉，
     * 于是贴到 59° 时射流整条消失，正是"近景看不到根部"的直接原因。
     *
     * 收起表面后，射流贴地的那一段会被 T2 窗面的不透明纹素自然遮住
     * （未命中地表的纹素 `alpha = 0`，见 `SurfaceViewRasterizer`），
     * 露在地平线以上的根部照常绘制 —— 这比"再画一层叠加光柱"少一套几何。
     *
     * @param visible `true` = 放下表面层；`false` = 只留射流
     */
    fun setSurfaceVisible(visible: Boolean) {
        listOfNotNull(photosphere, corona, coronaBack, limb).forEach { entity ->
            runCatching {
                entity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = visible
            }
        }
    }

    /**
     * 把实体从场景里摘掉并**销毁**（换星体 / 关闭场景时用）。
     *
     * ## 为什么必须销毁，而不只是 `removeChild`
     *
     * 两层各自带一份**本层私有**的材质（[attachStarLayer] 每次新建，光球 / 日冕各一份）。
     * 平台的引用计数是"实体销毁 → 材质释放 → 材质挂着的贴图释放"，只 `removeChild` 的话
     * 释放时机交给 GC：什么时候收、收不收得掉都不确定。这正是 BUG-0112 偶发的原因 ——
     * 同一份共享网格有时被收、有时不被收。销毁实体让这一步变成确定的。
     *
     * 网格与贴图是**全局资源**（`toGlobal`，见 `PortholeSpace.persistStarResource`），
     * 因此销毁实体不会把它们带走，由 `releaseStarResources` 统一关。
     */
    fun detach() {
        jets?.detach()
        listOfNotNull(photosphere, corona, coronaBack, limb).forEach { entity ->
            runCatching { parentWorld.removeChild(entity) }
            runCatching { entity.destroy() }
        }
    }

    /**
     * 写射流亮度（0 = 熄灭）。
     *
     * 为什么由调用方给"亮度"而不是"结构半角"：这个类不该知道构图口径
     * （`CompactStructure.jetLevel` 在领域层算），它只负责写材质。
     *
     * @param level 亮度系数（0–1）；没有射流层时是空操作
     */
    fun setJetLevel(level: Float) {
        jets?.setLevel(level)
    }

    /** 当前射流亮度（调试指令 `star jets` 用）。 */
    fun jetLevel(): Float = jets?.currentLevel() ?: 0f

    /**
     * 射流读数：长度（米）与当前亮度，供调试指令与日志核对
     * "射流是不是跟着星体半径一起缩放了"。
     */
    fun describeJets(): String {
        val layer = jets ?: return "无射流层"
        return "长度=${"%.2f".format(Locale.US, layer.lastLengthM)} m " +
            "星体半径=${"%.3f".format(Locale.US, layer.lastRadiusM)} m " +
            "亮度=${"%.2f".format(Locale.US, layer.currentLevel())}"
    }

    private fun setRotation(entity: Entity, rotation: Quat) {
        entity.components[TransformComponent::class.java]?.setQuaternion(rotation)
    }
}

/**
 * 绕局部 +Z 轴转 [angleDegrees] 的四元数。
 *
 * 为什么不调用 SDK 的 `Quat(axis, angle)`：那个构造器在 Kotlin 元数据里是 `internal`
 * （见 `platform/QuatMath.kt` 的说明），只能用四分量构造器自己写。
 *
 * @param angleDegrees 旋转角（度）
 */
private fun spinZ(angleDegrees: Float): Quat {
    val halfRadians = Math.toRadians(angleDegrees.toDouble()) * 0.5
    return Quat(0f, 0f, sin(halfRadians).toFloat(), cos(halfRadians).toFloat())
}

/** 光球自转角速度（度/秒）。0.25°/s = 每分钟 15°，看得见"在转"但不晃眼。 */
private const val PHOTOSPHERE_SPIN_DEG_PER_SECOND = 0.25f

/** 日冕自转角速度（度/秒）。取负号：与光球反向，产生一点视差。 */
private const val CORONA_SPIN_DEG_PER_SECOND = -0.06f

/** 日冕脉动周期（秒）。11 s：一种很慢的呼吸，不抢米粒的注意力。 */
private const val CORONA_PULSE_SECONDS = 11f

/** 日冕脉动基准。 */
private const val CORONA_PULSE_BASE = 0.92f

/** 日冕脉动幅度（±）。日冕应该"稳"，所以只有 8%。 */
private const val CORONA_PULSE_AMPLITUDE = 0.08f

/** 2π。 */
private const val TWO_PI = (2.0 * Math.PI).toFloat()

/** 材质基色里"亮度"这一路的占位值：实际强度在顶点色/基色的 RGB 里，alpha 恒为 1。 */
private const val GLOW_MATERIAL_INTENSITY = 1f

/** 曝光增益变化多少才值得写一次材质基色（0.01 ≈ 1% 亮度，肉眼看不出阶跃）。 */
private const val SURFACE_EXPOSURE_WRITE_STEP = 0.01f

/** 光球实体名（出现在平台日志里，便于排查"哪一层没画出来"）。 */
private const val STAR_PHOTOSPHERE_NAME = "StarPhotosphere"

/** 日冕实体名。 */
private const val STAR_CORONA_NAME = "StarCorona"

/** 第二层日冕（黑洞吸积盘交叉淡化）实体名。 */
private const val STAR_CORONA_BACK_NAME = "StarCoronaBack"

/** 圆面外结构（日珥 / 针状体）实体名。 */
private const val STAR_LIMB_NAME = "StarLimbStructures"

/**
 * 日珥板相对日冕板再朝眼睛挪的比例（光球半径为单位）。
 *
 * 0.4%：两层都是加法、都不写深度，几何上完全共面时 z 比较会在等值附近抖动，
 * 表现为边缘随机闪点。日冕已经挪了 2%，日珥再挪 0.4% 就足以分开，
 * 又不会在 25° 圆面上产生可分辨的视差（约 0.01°）。
 */
private const val LIMB_FORWARD_SHARE = 0.004

/**
 * 公告板网格在自身局部坐标里的法线。
 *
 * `starBillboardMesh` 建的是 `z = 0` 平面、法线 `+Z`，所以"让板面正对眼睛"
 * 就是把 `+Z` 转到 `billboardNormal`（星球中心 → 眼睛）。
 */
private val BILLBOARD_LOCAL_NORMAL = Vector3(0f, 0f, 1f)
