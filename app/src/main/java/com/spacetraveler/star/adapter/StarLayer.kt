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
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.rotateVector
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.star.StarAnimationCadence
import com.spacetraveler.star.StarApproach
import com.spacetraveler.star.StarCorona
import com.spacetraveler.star.StarLayerLayout
import kotlin.math.cos
import kotlin.math.sin

/**
 * 一颗星在**一扇窗**里的三层实体：光球 + 日冕 + 日珥。
 *
 * ## 为什么单独一个类，而不是继续往 `PortholeSpace` 里塞
 *
 * `PortholeSpace` 已经负责 6 层天球的装配与补建，再往里加"星体的姿态合成 + 动画"
 * 会让它变成第二个组合根。这里把"一颗星怎么摆、怎么动"圈在自己的类里：
 * 删掉星体层时，`PortholeSpace` 只需去掉几行委托（`modular-decoupling.mdc` 的验收标准）。
 *
 * ## 姿态是**合成**的：`R = 天球姿态 × 自转`
 *
 * 天球姿态由飞行层给出（`SkyFlightRig`），自转是本层自己的。两者必须相乘而不是
 * 各自写一遍 —— 先自转再整体转到天球上，星体表面才会"在原地转"而不是"绕着房间转"。
 *
 * ## 动画只动**变换与材质色**
 *
 * KB 06 §7.4.1：`replaceWithMeshModel` 约 11.5 ms / 千顶点，光球 10,242 顶点就是
 * 118 ms —— 逐帧改顶点等于卡死。所以动态感全部来自：
 *
 * | 手段 | 成本 |
 * | --- | --- |
 * | 光球绕视轴自转 | 一次 `setQuaternion` |
 * | 日冕反向慢转 | 一次 `setQuaternion` |
 * | 日珥亮度脉动 | 一次 `setBaseColor` |
 *
 * 没有一项触碰网格。
 */

/**
 * 装配一颗星的三层实体。
 *
 * ## 三层网格都是**单位几何**，尺寸与位置全部由实体变换给出
 *
 * 网格要所有窗共用一份（每 `createWithMeshModel` 约 0.5 s，KB 06 §7.4.1），
 * 而每扇窗的星体张角不同，所以：
 *
 * | 层 | 网格 | 缩放 | 位置 / 朝向 |
 * | --- | --- | --- | --- |
 * | 光球 | 单位球 | `(R, R, R)` | 星球中心；绕天空轴自转 |
 * | 日冕 | 半边长 1 的正方形 | `(R/0.62, R/0.62, 1)` | 中心沿法线朝眼睛挪 2%；**板面垂直于眼睛连线** |
 * | 日珥 | 单位圆上的弧板 | `(R, R, 1)` | 中心沿法线朝眼睛挪 3%；与日冕同一朝向 |
 *
 * ## 位置来自**天球方向**，不是"正前方"（2026-11-02 修正）
 *
 * 旧实现把三层钉在局部 `(0, 0, −d)`。实体自身的位置不受它自己的四元数影响，
 * 所以转向时恒星一直贴在视野正中、只是原地自转。现在位置由
 * `StarLayerLayout.placementOf` 按"天球方向 × 姿态旋转"算出来，
 * 姿态每变一次就重算（[StarLayerEntities.applySkyOrientation]）——
 * 于是转向时恒星会像真实天体一样**滑出舷窗**。
 *
 * @param world 天球根实体（星体挂在它下面；根只做平移，局部坐标轴与 Stage 同向）
 * @param photosphereMesh 单位球网格
 * @param coronaMesh 半边长 1 的日冕公告板网格
 * @param prominenceMesh 单位圆上的日珥弧板网格
 * @param coronaTexture 日冕贴图
 * @param prominenceTexture 日珥贴图
 * @param photosphereColor 光球基色（取自 `SkyBody` 的顶点色）
 * @param glowColor 光晕基色。恒星 / 中子星传 `null` = 由光球色推日冕色（[coronaGlowColor]）；
 *   黑洞传**中性白** —— 盘的颜色已经按黑体谱烘进贴图（`createBlackHoleLensTexture`），
 *   这里再乘一个天体色会把两侧的色温差洗掉
 * @param glowEdgeRatio 光晕贴图里"圆面半径占板半边的比例"，必须与 [coronaTexture] 一致：
 *   恒星 / 中子星的日冕贴图是 [StarCorona.DISC_EDGE_RATIO]，黑洞的透镜贴图是
 *   `BlackHoleGlowPaths.BAKED_EDGE_RATIO`（阴影只占 0.28，盘才装得进板里）
 * @param prominencesVisible 是否画日珥弧。只有恒星有日冕磁环：中子星没有色球、
 *   黑洞没有发光表面，给它们画日珥会变成"会喷火的点"
 * @param approach 抵达逼近的时间线：光球半径 R 与到站距离 d 的唯一真值（见 [StarApproach]）
 * @param starSkyDirection 恒星在**天球坐标**下的方向（单位向量；未经姿态旋转）
 * @param skyRootWorldM 天球球心（米，Stage 坐标，= 窗心）
 * @param eyeWorldM 眼睛位置（米，Stage 坐标）——**挂上那一刻**的位置，之后冻结为"定位眼"
 * @param approachProgress 初始逼近进度（0 = 远点、1 = 到站）
 */
fun attachStarLayer(
    world: Entity,
    photosphereMesh: MeshResource,
    coronaMesh: MeshResource,
    prominenceMesh: MeshResource,
    coronaTexture: TextureResource,
    prominenceTexture: TextureResource,
    photosphereColor: LinearRgb,
    glowColor: LinearRgb? = null,
    glowEdgeRatio: Double = StarCorona.DISC_EDGE_RATIO.toDouble(),
    prominencesVisible: Boolean = true,
    approach: StarApproach,
    starSkyDirection: Vector3,
    skyRootWorldM: Vector3,
    eyeWorldM: Vector3,
    approachProgress: Float = 1f,
): StarLayerEntities {
    val photosphere =
        ModelEntity(mesh = photosphereMesh, material = createPhotosphereMaterial())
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

    val prominenceColor = prominenceGlowColor(photosphereColor)
    val prominenceMaterial =
        createGlowMaterial(GLOW_MATERIAL_INTENSITY).apply {
            setBaseColor(Color4(prominenceColor.red, prominenceColor.green, prominenceColor.blue, 1f))
            setBaseColorTexture(prominenceTexture)
        }
    val prominences =
        ModelEntity(mesh = prominenceMesh, material = prominenceMaterial)
            .apply { setName(STAR_PROMINENCE_NAME) }

    listOf(photosphere, corona, prominences).forEach { world.addChild(it) }
    if (!prominencesVisible) {
        // 不摘实体只关可见性：`detach()` 与 `setVisible()` 都按"三层都在"写的，
        // 少一层会让"换天体时摘不干净"变成一条只在特定类型上出现的路径。
        runCatching {
            prominences.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible =
                false
        }
    }

    return StarLayerEntities(
        parentWorld = world,
        photosphere = photosphere,
        corona = corona,
        prominences = prominences,
        coronaMaterial = coronaMaterial,
        prominenceMaterial = prominenceMaterial,
        coronaColor = coronaColor,
        prominenceColor = prominenceColor,
        starSkyDirection = starSkyDirection,
        skyRootWorldM = skyRootWorldM,
        eyeWorldM = eyeWorldM,
        approach = approach,
        approachProgress = approachProgress,
        glowEdgeRatio = glowEdgeRatio,
        prominencesVisible = prominencesVisible,
    )
}

/**
 * 一颗星的**三层实体与其可变状态**。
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
 * @param parentWorld 天球根实体（`detach` 时从这里摘掉三层）
 * @param photosphere 光球实体（写深度的那一层）
 * @param corona 日冕公告板
 * @param prominences 日珥公告板批
 * @param coronaMaterial 日冕材质（亮度脉动要改它）
 * @param prominenceMaterial 日珥材质（亮度脉动要改它）
 * @param coronaColor 日冕基色（脉动时按它缩放，避免每帧重新推色）
 * @param prominenceColor 日珥基色
 * @param starSkyDirection 恒星在天球坐标下的方向（单位向量）
 * @param skyRootWorldM 天球球心（Stage 坐标）
 * @param eyeWorldM 眼睛位置（Stage 坐标）：**挂上那一刻**的值，定位用，之后不再跟随
 * @param approach 抵达逼近的时间线（光球半径与到站距离的唯一真值）
 * @param approachProgress 初始逼近进度（0 = 远点、1 = 到站）
 * @param glowEdgeRatio 光晕贴图里圆面半径占板半边的比例（与 [attachStarLayer] 的同名参数一致）
 * @param prominencesVisible 这一层是否有日珥。`false`（中子星 / 黑洞）时
 *   [setVisible] 也不会把它打开 —— 否则换天体后"日珥又长回来了"
 */
class StarLayerEntities(
    private val parentWorld: Entity,
    val photosphere: Entity,
    val corona: Entity,
    val prominences: Entity,
    private val coronaMaterial: UnlitMaterial,
    private val prominenceMaterial: UnlitMaterial,
    private val coronaColor: LinearRgb,
    private val prominenceColor: LinearRgb,
    private var starSkyDirection: Vector3,
    private var skyRootWorldM: Vector3,
    private var eyeWorldM: Vector3,
    /** 抵达逼近的时间线：半径与到站距离的唯一真值（日志也要读它）。 */
    val approach: StarApproach,
    approachProgress: Float = 1f,
    private var glowEdgeRatio: Double = StarCorona.DISC_EDGE_RATIO.toDouble(),
    private val prominencesVisible: Boolean = true,
) {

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

    /** 恒星在天球坐标下的方向（单位向量）；姿态旋转后才是它在房间里的方向。 */
    val skyDirection: Vector3 get() = starSkyDirection

    /**
     * 天球球心移动了（天球跟眼：`PortholeSpace.followEye`）。重算三层的位置。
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
     * 套用天球姿态：重算三层的位置与公告板朝向。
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
     * 推进动画：光球自转 + 日冕 / 日珥绕自身法线慢转 + 亮度脉动。**每帧调一次**。
     *
     * ## 每帧被调 ≠ 每帧都写 ECS
     *
     * 自转 / 脉动按 [StarAnimationCadence] 降到 **12 Hz** 才真正提交一次：
     * 逐帧写是每帧 5 次跨进程写，而每帧的实际变化量只有 0.003°/±0.0008，
     * 看不出差别却要付 5 次 Binder（官方经验 `only-submit-materially-changed-ecs-values`）。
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
     * 重算三层的位置 / 缩放 / 公告板朝向。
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
        photosphere.components[TransformComponent::class.java]?.apply {
            setPosition(placement.photosphereCenterM.toVector3())
            // 单位球等比缩放成真实渲染半径（等比 ⇒ 法线不受影响）
            setScaleVector(Vector3(radius, radius, radius))
        }
        val halfSize = placement.coronaHalfSizeM.toFloat()
        corona.components[TransformComponent::class.java]?.apply {
            setPosition(placement.coronaCenterM.toVector3())
            setScaleVector(Vector3(halfSize, halfSize, 1f))
        }
        prominences.components[TransformComponent::class.java]?.apply {
            setPosition(placement.prominenceCenterM.toVector3())
            setScaleVector(Vector3(radius, radius, 1f))
        }
        billboardRotation = quatFromTo(BILLBOARD_LOCAL_NORMAL, placement.billboardNormal.toVector3())
    }

    /**
     * 写三个实体的四元数。
     *
     * - 光球绕**天空轴**自转：表面米粒组织与天空一起转，转向时不会跟着晃；
     * - 日冕 / 日珥绕**自身法线**（= 眼睛连线）转：板面始终正对眼睛，
     *   旋转只发生在板面内，所以任何角度看都是一整圈日冕；
     * - 日冕反向慢转：与光球同步时像一张贴图，反向产生一点视差，读起来像"外层大气"。
     */
    private fun applyRotations(elapsedSeconds: Float?) {
        val seconds = elapsedSeconds ?: 0f
        val sky = skyRotation ?: Quat.identity()
        val photosphereSpin = spinZ(seconds * PHOTOSPHERE_SPIN_DEG_PER_SECOND)
        val coronaSpin = spinZ(seconds * CORONA_SPIN_DEG_PER_SECOND)
        setRotation(photosphere, sky.times(photosphereSpin))
        setRotation(corona, billboardRotation.times(coronaSpin))
        // 日珥锚在光球表面，跟光球同步转（它不该相对表面滑动）
        setRotation(prominences, billboardRotation.times(photosphereSpin))
    }

    /**
     * 亮度脉动。
     *
     * 用两个不同周期（[PROMINENCE_PULSE_SECONDS] / [CORONA_PULSE_SECONDS]）避免
     * "整个星按同一个节拍呼吸"的机械感。
     */
    private fun pulse(elapsedSeconds: Float) {
        val prominenceLevel =
            PROMINENCE_PULSE_BASE + PROMINENCE_PULSE_AMPLITUDE *
                sin(elapsedSeconds * TWO_PI / PROMINENCE_PULSE_SECONDS)
        val coronaLevel =
            CORONA_PULSE_BASE + CORONA_PULSE_AMPLITUDE *
                sin(elapsedSeconds * TWO_PI / CORONA_PULSE_SECONDS)
        prominenceMaterial.setBaseColor(
            Color4(
                (prominenceColor.red * prominenceLevel).coerceIn(0f, 1f),
                (prominenceColor.green * prominenceLevel).coerceIn(0f, 1f),
                (prominenceColor.blue * prominenceLevel).coerceIn(0f, 1f),
                1f,
            ),
        )
        coronaMaterial.setBaseColor(
            Color4(
                (coronaColor.red * coronaLevel).coerceIn(0f, 1f),
                (coronaColor.green * coronaLevel).coerceIn(0f, 1f),
                (coronaColor.blue * coronaLevel).coerceIn(0f, 1f),
                1f,
            ),
        )
    }

    /**
     * 换光晕贴图（黑洞的引力透镜烘焙完成时用）。
     *
     * ## 为什么要连边缘比例一起换
     *
     * 公告板半边长 = `半径 / glowEdgeRatio`：贴图里"圆面"占多少，板子就要放大多少倍
     * （见 `StarLayerLayout.placementOf`）。吸积环是 0.45、透镜贴图是 0.28，
     * 只换贴图不换比例，阴影会缩进球里（或盘子溢出板外被裁掉）。
     * 换完必须 [applyLayout]，否则下一次重算位置之前板子还是旧尺寸。
     *
     * @param texture 新的光晕贴图（调用方持有生命周期）
     * @param edgeRatio 新贴图里圆面半径占板半边的比例
     */
    fun replaceGlowTexture(texture: TextureResource, edgeRatio: Double) {
        if (!(edgeRatio > 0.0) || !edgeRatio.isFinite()) return
        runCatching { coronaMaterial.setBaseColorTexture(texture) }
            .onFailure { return }
        glowEdgeRatio = edgeRatio
        applyLayout()
    }

    /** 设置可见性（离开行星系时隐藏，不释放资源）。 */
    fun setVisible(visible: Boolean) {
        listOf(photosphere, corona).forEach { entity ->
            runCatching {
                entity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = visible
            }
        }
        // 日珥单独处理：中子星 / 黑洞本来就没有这一层，`visible = true` 不能把它打开
        runCatching {
            prominences.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible =
                visible && prominencesVisible
        }
    }

    /**
     * 把实体从场景里摘掉并**销毁**（换星体 / 关闭场景时用）。
     *
     * ## 为什么必须销毁，而不只是 `removeChild`
     *
     * 三层各自带一份**本层私有**的材质（[attachStarLayer] 每次新建，光球 / 日冕 / 日珥各一份）。
     * 平台的引用计数是"实体销毁 → 材质释放 → 材质挂着的贴图释放"，只 `removeChild` 的话
     * 释放时机交给 GC：什么时候收、收不收得掉都不确定。这正是 BUG-0112 偶发的原因 ——
     * 同一份共享网格有时被收、有时不被收。销毁实体让这一步变成确定的。
     *
     * 网格与贴图是**全局资源**（`toGlobal`，见 `PortholeSpace.persistStarResource`），
     * 因此销毁实体不会把它们带走，由 `releaseStarResources` 统一关。
     */
    fun detach() {
        listOf(photosphere, corona, prominences).forEach { entity ->
            runCatching { parentWorld.removeChild(entity) }
            runCatching { entity.destroy() }
        }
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

/** 日珥脉动周期（秒）。7 s 接近人静息呼吸节奏，看起来"在活动"而不像闪烁。 */
private const val PROMINENCE_PULSE_SECONDS = 7f

/** 日珥脉动基准（1 = 基色原亮度）。 */
private const val PROMINENCE_PULSE_BASE = 0.85f

/** 日珥脉动幅度（±）。 */
private const val PROMINENCE_PULSE_AMPLITUDE = 0.25f

/** 日冕脉动周期（秒）。11 s 与日珥错开。 */
private const val CORONA_PULSE_SECONDS = 11f

/** 日冕脉动基准。 */
private const val CORONA_PULSE_BASE = 0.92f

/** 日冕脉动幅度（±）。比日珥小得多：日冕应该"稳"，晃的是日珥。 */
private const val CORONA_PULSE_AMPLITUDE = 0.08f

/** 2π。 */
private const val TWO_PI = (2.0 * Math.PI).toFloat()

/** 材质基色里"亮度"这一路的占位值：实际强度在顶点色/基色的 RGB 里，alpha 恒为 1。 */
private const val GLOW_MATERIAL_INTENSITY = 1f

/** 光球实体名（出现在平台日志里，便于排查"哪一层没画出来"）。 */
private const val STAR_PHOTOSPHERE_NAME = "StarPhotosphere"

/** 日冕实体名。 */
private const val STAR_CORONA_NAME = "StarCorona"

/** 日珥实体名。 */
private const val STAR_PROMINENCE_NAME = "StarProminences"

/**
 * 公告板网格在自身局部坐标里的法线。
 *
 * `starBillboardMesh` 建的是 `z = 0` 平面、法线 `+Z`，所以"让板面正对眼睛"
 * 就是把 `+Z` 转到 `billboardNormal`（星球中心 → 眼睛）。
 */
private val BILLBOARD_LOCAL_NORMAL = Vector3(0f, 0f, 1f)




