package com.spacetraveler.tablet.surface

import android.util.Log
import com.pico.spatial.core.ecs.resource.MeshModel
import com.spacetraveler.atmosphere.GasGiantDescent
import com.spacetraveler.atmosphere.GasGiantSeaSkin
import com.spacetraveler.blackhole.HorizonSurfacePainter
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.porthole.starSeedOf
import com.spacetraveler.star.PhotosphereSurfacePainter
import com.spacetraveler.surface.AtmosphereSky
import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.surface.PlanetSurfaceView
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.SurfaceViewPainter
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainRelief
import com.spacetraveler.surface.adapter.airDomeMeshModel
import com.spacetraveler.surface.adapter.airDomeRadiusM
import com.spacetraveler.surface.adapter.atmosphereDomeMeshModel
import com.spacetraveler.surface.adapter.cloudDomeMeshModel
import com.spacetraveler.surface.adapter.cloudPuffMeshModel
import com.spacetraveler.surface.gpu.PlanetSurfaceShaderRequest
import com.spacetraveler.tablet.SurfaceBandGeometry
import com.spacetraveler.universe.CenterBodySurfaceStyle
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.centerDesignationOf
import com.spacetraveler.celestial.photometry.SunAngularSize
import com.spacetraveler.universe.centerBodySurfaceOf
import com.spacetraveler.universe.adapter.cloudDomeRadiusM
import com.spacetraveler.universe.adapter.skyDomeRadiusM

/**
 * T2 曲壳带 / T3 地面的**几何与外观装配**：从 `PortholeEditorHost` 里整块搬出来的能力。
 *
 * ## 为什么单独一个类
 *
 * 这一组判定原本散在组合根里：谁该进 T2、进 T2 用哪个 painter、光源方向取哪一份、
 * 穹顶模型什么时候重建。它们全部只依赖"本帧的天体表 + 船位 + 行星系"，
 * 却被放在一个 14 k 行的类里，改一个 `asin` 要翻过 HUD 与跃迁的代码。
 *
 * 搬出来之后：
 * - **本类持有**两个穹顶模型的缓存（大气穹顶全局一份，云穹顶按 `(种子, 云量, 落点格)` 一份）；
 * - **组合根只提供**地形途径（[reliefOf] 注入，因为它要读调试开关与资产加载器）；
 * - 删掉本类只需要改组合根里的装配与调用点，别的模块不用动。
 *
 * ## 与 `porthole/PortholeSpace` 的分工
 *
 * 本类只算"这一帧该画什么"，不碰 ECS 实体，也不持 `SpatialViewContent`；
 * 实体/材质的生命周期仍在 `PortholeSpace` 与组合根。
 *
 * @param reliefOf 地形生成途径解析：`(天体显示名, 天体尺度) -> TerrainRelief`。
 *   必须与碰撞侧（`TerrainHeightField` 缓存）走**同一个**途径，否则"画的山"与"撞的山"不是一座。
 *   传整份 [com.spacetraveler.planet.BodyScale] 而不是只有种子与半径：地貌配方按气候档挑、
 *   晶格尺度按半径换算，两者都只在这份对象里。
 */
internal class SurfaceBandAssembly(
    private val reliefOf: (bodyName: String, body: com.spacetraveler.planet.BodyScale) -> TerrainRelief,
) {
    /** 日志 tag：与组合根同一个（`Logcat` 里能按一次会话连续读）。 */
    private val logTag: String = "SpaceTraveler"

    /**
     * 地面天空穹顶的网格模型（切片 H）：**整个会话最多建一次，换天体再建一次**。
     *
     * `MeshResource.createWithMeshModel` 约 0.5 s（KB 06 §7.4），顶点色是仰角与
     * 该天体**逐通道天顶份额**的函数（V3）；份额按气候档变化，所以模型缓存要带上份额：
     * 换天体（份额变了）才重建，昼夜变化仍只改材质基色。
     *
     * ⚠️ 这里的"重建"只重建**模型**（CPU 侧，毫秒级）；GPU 资源由
     * `PortholeSpace.buildSkyDome` 按模型实例判断，模型换了才付那 0.5 s。因此换天体
     * 进 T3 会卡一下 —— 与云穹顶同一档代价，不是每帧的事。
     */
    private var atmosphereDomeModel: MeshModel? = null

    /** [atmosphereDomeModel] 是用哪一组天顶份额烘的（`null` = 还没建）。 */
    private var atmosphereDomeShares: LinearRgb? = null

    /**
     * 地面天空**云穹顶**（底云那一层）：每颗天体一份，会话内复用。
     *
     * 顶点色是「不透明度 + 相对亮度」（`CloudDomeShading` 走 `CloudField` 体积步进），
     * 依赖天体种子、云量与落点，所以不能像天空穹顶那样全局一份 —— 换一颗天体要换一套云。
     */
    private val cloudDomeSlot = MeshBakeSlot(title = "云穹顶")

    /**
     * 地面天空**云团粒子层**（软边的那些片）：与云穹顶同一套缓存键与后台烘焙。
     *
     * 两层的参数完全同源（同一个种子、云量、落点格），所以键可以各自算一遍；
     * 分两个槽是因为缓存时机不同（穹顶会给粒子层留 45%–55% 的 alpha 余量）。
     */
    private val cloudPuffSlot = MeshBakeSlot(title = "云团粒子")

    /**
     * 空气透视层（云前面的那段空气）：按 (种子, 落点格) 缓存。
     *
     * 单独一个槽而不是复用云穹顶的：这一层的参数**不含云量**（消光与云量无关），
     * 复用会让"云量变了就白重建一次 6k 顶点"。
     */
    private val airDomeSlot = MeshBakeSlot(title = "空气透视层")

    /**
     * 一次后台烘焙的交接对象：参数键（主线程写）+ 结果（烘焙线程写）。
     *
     * 结果字段都是 `@Volatile`：烘焙线程先写 `elapsedMs` 再写 `model`（两次 volatile 写有序），
     * 主线程看到 `model != null` 时 `elapsedMs` 一定已经是这次烘焙的值。
     *
     * @param key 缓存键（种子 / 云量 / 落点格）
     * @param build 在烘焙线程上执行的建模函数
     */
    private class BandBake(
        val key: BakeKey,
        val build: () -> MeshModel,
    ) {
        /** 烘焙耗时（毫秒），只用于日志。 */
        @Volatile
        var elapsedMs: Long = 0L

        /** 烘好的网格模型；`null` = 还在算。 */
        @Volatile
        var model: MeshModel? = null
    }

    /**
     * 后台烘焙网格的缓存键。
     *
     * @param seed 天体种子（`BodyScale.seed`）
     * @param coverage 云量（`PlanetAppearance.cloudCoverage`）
     * @param anchorKey 落点格（[cloudDomeAnchorKey] 的产物）
     */
    private data class BakeKey(
        val seed: Long,
        val coverage: Double,
        val anchorKey: Long,
    )

    /**
     * 一个"按 (种子, 云量, 落点格) 缓存 + 后台烘焙"的网格槽。
     *
     * ## 为什么要抽成一个类
     *
     * 云穹顶与云团粒子层的烘焙流程逐字相同（键相同 ⇒ 复用；键变 ⇒ 放弃旧线程、重开一个），
     * 只有"怎么建这个网格"不同。抽成槽之后，两层各自只提供建模函数，流程只有一份 ——
     * 以后再加第三层（例如卷云带）不必再抄一遍这套线程交接。
     *
     * ## 为什么烘焙必须离开主线程
     *
     * 云穹顶每个顶点 5 次密度积分 + 6 次向光积分 = 30 次 `volumeDensity`，12.5k 顶点共约
     * 375k 次：JVM 上 99 ms，**模拟器上实测 2731 ms**（27×，同一条纯 Kotlin 代码）。
     * 同步烘会把主线程冻住近 3 秒，所以先返回 `null`，烘完再来取：
     * 调用方在拿到 `null` 时把该层藏起来（天空照常画，只是这几百毫秒没有云）。
     *
     * 线程只写自己那份 [BandBake]，主线程只读它、并在采用后落到本槽 —— 单一所有者，
     * 没有共享可变状态；线程是 daemon，会话结束不会拖住进程。
     *
     * @param title 日志里的层名（「云穹顶」/「云团粒子」），用于区分两层的烘焙记录
     */
    private inner class MeshBakeSlot(private val title: String) {
        /** 已采用并缓存的模型。 */
        private var cached: MeshModel? = null

        /** 已采用模型对应的键。 */
        private var cachedKey: BakeKey? = null

        /** 正在后台烘焙的那一份（`null` = 没有在算）。 */
        private var pending: BandBake? = null

        /**
         * 取本槽的模型：命中缓存直接给；否则起一次后台烘焙并返回 `null`。
         *
         * @param key 本帧参数键
         * @param describe 写进日志的参数描述（**不要**在烘焙线程里拼字符串）
         * @param build 建模函数（在烘焙线程上跑）
         * @return 建好的模型；烘焙未完成时返回 `null`
         */
        fun ensure(key: BakeKey, describe: String, build: () -> MeshModel): MeshModel? {
            val hit = cached
            if (hit != null && cachedKey == key) return hit
            val running = pending
            if (running != null) {
                if (running.key == key) {
                    val finished = running.model ?: return null
                    pending = null
                    cached = finished
                    cachedKey = key
                    Log.i(
                        logTag,
                        "T3-SKY: $title 已建 $describe 顶点=${finished.positions.size} " +
                            "烘焙=${running.elapsedMs}ms（后台）",
                    )
                    return finished
                }
                // 参数变了：放弃这次烘焙。旧线程只写它自己那份对象，结果会被丢弃
                pending = null
            }
            val bake = BandBake(key = key, build = build)
            pending = bake
            Log.i(logTag, "T3-SKY: $title 开始后台烘焙 $describe")
            Thread(
                {
                    val startedNanos = System.nanoTime()
                    val model = bake.build()
                    bake.elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000
                    // 最后写 model：主线程看到非 null 时 elapsedMs 已经写好
                    bake.model = model
                },
                "CloudBake-${title.takeLast(2)}",
            ).apply {
                isDaemon = true
                // 降一级优先级：烘焙不该和地形流式上传抢核（模拟器只有 2–4 核）
                priority = Thread.MIN_PRIORITY + 1
            }.start()
            return null
        }
    }

    /** 玩家窗面和诊断查询共用。优先匹配稳定标识，仅旧布局缺标识时按显示名查找。 */
    fun targetGeometry(
        bodies: List<SkyBody>,
        target: WarpTarget,
        system: PlanetarySystem,
        live: SystemCruiseState,
    ): SurfaceBandGeometry? {
        val body = bodies.firstOrNull { it.bodyId == target.id }
            ?: bodies.firstOrNull { it.bodyId == null && it.label == target.name }
            ?: return null
        return geometryOf(body, live, system)
    }

    /**
     * 一颗天体在这一帧的**物理**几何（半径 / 距离 / 两个相反方向）。
     *
     * 行星与卫星的中心都取**双精度**（`SystemSkyFromCruise` 的 `...Double` 系列），
     * 不用 `SystemCruiseState.positionAu()` 的 float 投影：0.1 AU 处 float 的 ULP 已是数十米，
     * 而 T3 的离地高度是米级量，走 float 会让 `land 9` 被算成"离地 0.00 m"。
     *
     * @param body 天体，按稳定标识识别行星、卫星、伴星和主星
     * @param live 本帧船位（AU，系内局部）
     * @param system 行星系
     * @return 几何；方向退化、距离非法、或天体身份不匹配时返回 `null`
     */
    fun geometryOf(
        body: SkyBody,
        live: SystemCruiseState,
        system: PlanetarySystem,
    ): SurfaceBandGeometry? {
        val direction = body.direction.toDoubleVec3()
        if (direction.lengthSquared() < 0.5) return null
        // 天球系"眼 → 球心"：T2 着色器与 `sunFacingText` 要的就是它，**不要改成外法线**
        val centerDirection = direction.normalized()
        val shipAu = DoubleVec3(live.xAu, live.yAu, live.zAu)
        val planetIndex = system.planets.indexOfFirst { body.matchesBodyName(it.name) }
        if (planetIndex >= 0) {
            val planet = system.planets[planetIndex]
            // 中心与船位都取**双精度**：T3 的离地高度是"距心 − 半径"，米级量纲
            val center = SystemSkyFromCruise.planetCentersLocalAuDouble(system).getOrNull(planetIndex) ?: return null
            val offset = DoubleVec3(shipAu.x - center.x, shipAu.y - center.y, shipAu.z - center.z)
            val distanceAu = offset.length()
            if (!(distanceAu > 0.0)) return null
            return SurfaceBandGeometry(
                body = body,
                planet = planet,
                moon = null,
                radiusAu = PlanetLanding.surfaceRadiusAuOf(planet),
                distanceAu = distanceAu,
                centerDirection = centerDirection,
                outwardDirectionUnit = offset.normalized(),
            )
        }
        // 卫星：半径取同一条链（`PlanetLanding`），距离取"船 → 卫星中心"
        val moonEntry =
            SystemSkyFromCruise.moonsWithCentersLocalAu(system)
                .firstOrNull { (moon, _) -> body.matchesBodyName(moon.name) }
        if (moonEntry != null) {
            val (moon, center) = moonEntry
            val offset = DoubleVec3(shipAu.x - center.x, shipAu.y - center.y, shipAu.z - center.z)
            val distanceAu = offset.length()
            if (!(distanceAu > 0.0)) return null
            return SurfaceBandGeometry(
                body = body,
                planet = null,
                moon = moon,
                radiusAu = PlanetLanding.surfaceRadiusAuOf(system.id, moon),
                distanceAu = distanceAu,
                centerDirection = centerDirection,
                outwardDirectionUnit = offset.normalized(),
            )
        }
        // 致密伴星也属于 isSystemCenter 类型，只有真正的主星才在原点（BUG-0436）。
        if (!body.kind.isSystemCenter) return null
        val index = system.companions.indexOfFirst { body.matchesBodyName(it.name) }
        val companion = system.companions.getOrNull(index)
        if (companion == null && body.bodyId != null && body.bodyId != centerDesignationOf(system.id)) return null
        val outward = if (companion == null) shipAu else shipAu - SystemSkyFromCruise.companionCenterLocalAuDouble(system, index)
        // 黑洞用视界而非发光区。方向退化按米判断，保留贴近事件视界的有效船位（BUG-0232）。
        val radiusAu =
            PlanetLanding.centerSurfaceRadiusAuOf(
                companion?.kind ?: system.centerKind,
                companion?.massSolar ?: system.centerMassSolar,
            ) ?: ((companion?.radiusSolar ?: system.centerRadiusSolar) * PlanetModel.SUN_RADIUS_IN_AU)
        val distanceAu = outward.length()
        if (!(distanceAu > radiusAu && distanceAu * AstronomicalUnit.METERS_PER_AU > 1.0)) return null
        return SurfaceBandGeometry(
            body = body,
            planet = null,
            moon = null,
            radiusAu = radiusAu,
            distanceAu = distanceAu,
            centerDirection = centerDirection,
            outwardDirectionUnit = outward.normalized(),
        )
    }

    /**
     * 挑出本帧**物理半角最大**的天体，并给出 T2 判据与着色器需要的几何。
     *
     * 用物理半角 `asin(R / d)` 而不是 `SkyBody.halfAngleDegrees`（那是**显示**半角，
     * 被截到 `MAX_HALF_ANGLE_DEG = 60°`）：把"画法上限"当"物理张角"，
     * 一改上限就会变成"永远不进 T2"或"提前进 T2"。
     *
     * 也不先建 painter 再比大小：painter 构造要建高度场，每帧每颗天体建一次就是每帧十几次分配。
     *
     * @param bodies 本帧的天体列表（主星在前）
     * @param live 本帧船位（AU，系内局部）
     * @param system 行星系
     * @return 物理半角最大的天体几何；没有可用天体时返回 `null`
     */
    fun widestGeometryOf(
        bodies: List<SkyBody>,
        live: SystemCruiseState,
        system: PlanetarySystem,
    ): SurfaceBandGeometry? {
        var best: SurfaceBandGeometry? = null
        for (body in bodies) {
            val geometry = geometryOf(body, live, system) ?: continue
            if (best == null || geometry.halfAngleDegrees > best.halfAngleDegrees) best = geometry
        }
        return best
    }

    /**
     * 为 T2 曲壳带准备 **GPU 版参数**（`planetSurface.glsl`）。
     *
     * 与 [painter] **一一对应**：凡是那里造出来的天体，这里都要给一份同源外观
     * （同一个 `PlanetAppearanceSource`）。恒星 / 黑洞返回 `null` —— 它们没有实心地表。
     *
     * @param geometry 本帧该天体的几何
     * @param system 行星系（卫星的视觉档按 `<系统>/moon/<名>` 取）
     * @param starDirection 到站船头（天球系）；用于光源方向换算，缺失时退回常量
     * @return GPU 参数；这一类天体不接 GPU 时返回 `null`（调用方照常走 CPU 光栅）
     */
    fun shaderRequest(
        geometry: SurfaceBandGeometry,
        system: PlanetarySystem,
        starDirection: Vec3?,
        starDistanceAu: Double = 0.0,
    ): PlanetSurfaceShaderRequest? {
        // 主星在该天体处的物理半角（V7，2026-11-28）：片元日盘的圆面半径。
        // 用"船 → 主星"的距离（船就在天体旁边，与天体到主星的距离差 ≤ 几个天体半径，
        // 相对误差 1e-5 量级）；与 T3 交接单的 `starDistanceAu` 是同一个来源。
        val starHalfAngleDeg =
            SunAngularSize.halfAngleDegreesOfAu(
                system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
                starDistanceAu,
            ).toDouble()
        val sunHalfAngleDeg =
            if (starHalfAngleDeg > 0.0) starHalfAngleDeg else SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG.toDouble()
        val planet = geometry.planet
        if (planet != null) {
            val kind = PlanetLanding.surfaceKindOf(planet)
            val profile = PlanetLanding.profileOf(planet)
            val bodyScale = PlanetLanding.bodyScaleOf(planet)
            val axes = bodyAxesOf(starDirection)
            val request =
                PlanetSurfaceView.shaderRequest(
                    kind = kind,
                    body = bodyScale.copy(radiusM = profile.surfaceRadiusM),
                    // 与 CPU 光栅、T1 代理同一份光源方向：否则切档时昼夜相位会跳变
                    sunDirectionBody = sunDirectionOf(geometry, starDirection),
                    // 途径读真实高程时 GPU 路径会被 supportsGpuPath 关掉（着色器里的高度是程序化公式）
                    relief = reliefOf(planet.name, bodyScale),
                    // **必须与 sunDirectionBody 同一个系**：缺这三轴时着色器的眼位天顶
                    // 与太阳差 180° 偏航（BUG-0167 根因 E：天空射线的云被整片判成夜面）
                    toBodyX = axes.first,
                    toBodyY = axes.second,
                    toBodyZ = axes.third,
                    sunHalfAngleDeg = sunHalfAngleDeg,
                )
            return withGasGiantSeaPalette(kind, bodyScale.appearanceSeed, request)
        }
        val moon = geometry.moon
        if (moon != null) {
            val profile = PlanetLanding.profileOf(system.id, moon)
            val bodyScale = PlanetLanding.bodyScaleOf(system.id, moon)
            val axes = bodyAxesOf(starDirection)
            return PlanetSurfaceView.shaderRequest(
                kind = PlanetSurfaceKind.ROCKY,
                body = bodyScale.copy(radiusM = profile.surfaceRadiusM),
                sunDirectionBody = sunDirectionOf(geometry, starDirection),
                // 与碰撞侧 `terrainFieldOf(systemId, moon)` 同一个振幅常量
                terrainBaseAmplitudeM = TerrainHeightField.MOON_BASE_AMPLITUDE_M,
                // 卫星同样走组合根选定的途径（当前只有地球有真实数据，所以实际是程序化）
                relief = reliefOf(moon.name, bodyScale),
                toBodyX = axes.first,
                toBodyY = axes.second,
                toBodyZ = axes.third,
                sunHalfAngleDeg = sunHalfAngleDeg,
            )
        }
        return null
    }

    /**
     * 气巨 / 冰巨的 GPU 色板换成**光谱海配方**（与 CPU 光栅同一份）。
     *
     * ## 为什么必须换
     *
     * 气巨的 T2 外观有两套语义：
     * - **云顶条带**（`PlanetPreset.GAS_GIANT` / `ICE_GIANT` 的色板）：外面看（T0 圆盘）与
     *   T1 球面代理用的是它，那是"从太空看这颗星"的颜色；
     * - **光谱海**（[GasGiantSeaSkin]）：进入大气以后脚下液面 / 头顶云墙的颜色。
     *
     * CPU 光栅（`GasGiantSurfacePainter`）已经只读后者。GPU 窗面如果仍拿条带色板，
     * 「贴地走 CPU、稍高走 GPU」就会换一次色族 —— 同一片地表两种颜色（原则 2 的缺陷）。
     * 所以两者都走 [GasGiantSeaSkin.palette]；条带色板只在 T0 / T1 继续用。
     *
     * @param kind 该天体的表面类别
     * @param seed 天体种子（决定选哪一种光谱色）
     * @param request 已经装配好的请求
     * @return 气巨 / 冰巨换过色板的请求；其余天体原样返回
     */
    private fun withGasGiantSeaPalette(
        kind: PlanetSurfaceKind,
        seed: Long,
        request: PlanetSurfaceShaderRequest,
    ): PlanetSurfaceShaderRequest {
        if (kind != PlanetSurfaceKind.GAS_GIANT && kind != PlanetSurfaceKind.ICE_GIANT) return request
        // 色板本身只由种子决定，但下降剖面（云顶/云底高度）要跟类别走：
        // 冰巨的 1 bar 在 70 km 而不是 85 km，拿错剖面会让 GPU 窗面的白化起止位置与 CPU 差一截。
        val seaPalette = GasGiantSeaSkin.of(seed, GasGiantDescent.forPlanet(kind)).palette
        return request.copy(appearance = request.appearance.copy(palette = seaPalette))
    }

    /**
     * 为 T2 曲壳带选一个地表着色器。
     *
     * | 目标 | 着色器 | 半径 / 眼距 |
     * | --- | --- | --- |
     * | 行星（岩质 / 冰质） | `TerrainSurfacePainter` | `R⊕` 换算成米 |
     * | 行星（气巨 / 冰巨） | `GasGiantSurfacePainter` | 同上（云顶当表面） |
     * | 中心天体（恒星 / 中子星） | `PhotosphereSurfacePainter` | 太阳半径换算成米 |
     * | 中心天体（黑洞） | **不接管** | 吸积盘不是球面，光球画法会得到"发黑光的球" |
     *
     * 半径与眼距一律用**物理**值：T2 的带限门槛是物理尺度（山脉 2.5 km、米粒 1,000 km），
     * 用渲染米会让"离地 5 km"被当成"离地 5 渲染米"。
     *
     * @param geometry 本帧该天体的几何
     * @param system 行星系
     * @param starDirection 到站船头（天球系）；用于光源方向换算，缺失时退回常量
     * @return 着色器；无法表达时返回 null（调用方退回球面代理）
     */
    fun painter(
        geometry: SurfaceBandGeometry,
        system: PlanetarySystem,
        starDirection: Vec3?,
    ): SurfaceViewPainter? {
        val planet = geometry.planet
        if (planet != null) {
            // 表面类别 → 视觉档只有一处映射（`profileOf`）：T2 着色器的半径必须与
            // 逼停 / 刷回用的最低带半径是同一个数 —— 差一层的话地平线与停止位置会对不上。
            val profile = PlanetLanding.profileOf(planet)
            val bodyScale = PlanetLanding.bodyScaleOf(planet)
            val axes = bodyAxesOf(starDirection)
            return PlanetSurfaceView.painter(
                kind = PlanetLanding.surfaceKindOf(planet),
                body = bodyScale.copy(radiusM = profile.surfaceRadiusM),
                // 与 T1 代理同一份光源方向（缺失时退回常量，见 [sunDirectionOf]）
                sunDirectionBody = sunDirectionOf(geometry, starDirection),
                centerDirectionUnit = geometry.centerDirection,
                eyeDistanceM = geometry.distanceAu * AstronomicalUnit.METERS_PER_AU,
                // 与碰撞侧 `terrainFieldOf(planet)` 同一条途径：画的与撞的必须是同一座山
                relief = reliefOf(planet.name, bodyScale),
                // 求交球面抬到**脚下接触面**：盆地里眼会低于平均球面，不抬就会判成
                // "眼在天体内"而整幅跳过（2026-11-26 火星 −2336 m 盆地实测）
                sphereRadiusM = geometry.paintingRadiusM,
                // 与 `sunDirectionBody` 同一个天体固定系（见 [bodyAxesOf]）
                toBodyX = axes.first,
                toBodyY = axes.second,
                toBodyZ = axes.third,
            )
        }
        // 卫星：与岩质行星同一条着色器链（种子来自 `<系统>/moon/<名>`，无大气壳）
        val moon = geometry.moon
        if (moon != null) {
            val profile = PlanetLanding.profileOf(system.id, moon)
            val bodyScale = PlanetLanding.bodyScaleOf(system.id, moon)
            val axes = bodyAxesOf(starDirection)
            return PlanetSurfaceView.painter(
                kind = PlanetSurfaceKind.ROCKY,
                body = bodyScale.copy(radiusM = profile.surfaceRadiusM),
                sunDirectionBody = sunDirectionOf(geometry, starDirection),
                centerDirectionUnit = geometry.centerDirection,
                eyeDistanceM = geometry.distanceAu * AstronomicalUnit.METERS_PER_AU,
                // 与碰撞侧 `terrainFieldOf(systemId, moon)` 同一个振幅常量
                terrainBaseAmplitudeM = TerrainHeightField.MOON_BASE_AMPLITUDE_M,
                relief = reliefOf(moon.name, bodyScale),
                // 同行星那条：卫星也有盆地，求交球面必须落在脚下接触面
                sphereRadiusM = geometry.paintingRadiusM,
                toBodyX = axes.first,
                toBodyY = axes.second,
                toBodyZ = axes.third,
            )
        }
        // 中心天体：恒星 / 中子星 / 白矮星走光球；黑洞走**视界地表**（纯黑地面 + 透镜天穹）
        val temperatureK = system.companions.firstOrNull { geometry.body.matchesBodyName(it.name) }?.temperatureK
            ?: system.centerTemperatureK
        val surface = centerBodySurfaceOf(geometry.body, starSeedOf(geometry.body.label), temperatureK) ?: return null
        if (surface.style == CenterBodySurfaceStyle.ACCRETION_SHADOW) {
            val horizonRadiusM = geometry.radiusAu * AstronomicalUnit.METERS_PER_AU
            return HorizonSurfacePainter(
                radiusM = horizonRadiusM,
                centerDirectionUnit = geometry.centerDirection,
                eyeDistanceM = geometry.distanceAu * AstronomicalUnit.METERS_PER_AU,
            )
        }
        return PhotosphereSurfacePainter(
            appearance = surface.appearance,
            radiusM = geometry.radiusAu * AstronomicalUnit.METERS_PER_AU,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            centerDirectionUnit = geometry.centerDirection,
            eyeDistanceM = geometry.distanceAu * AstronomicalUnit.METERS_PER_AU,
            exposureGain = surfaceExposureGainOf(geometry),
            photosphereGlow = surface.style == CenterBodySurfaceStyle.PHOTOSPHERE,
        )
    }

    /**
     * 中心天体在当前机位下的**表面曝光增益**（与 T1 圆面同一策略）。
     *
     * 视半角 `asin(R / d)`：T2 接管时星体已经很大（≥25°），此处的角径不再经过远场
     * 显示压缩，用几何比即可与 T1 落在同一档。拿不到合法半径 / 距离时返回 1（不压暗），
     * 宁可亮一档也不要把画面乘黑。
     */
    private fun surfaceExposureGainOf(geometry: SurfaceBandGeometry): Float {
        val radiusM = geometry.radiusAu * AstronomicalUnit.METERS_PER_AU
        val distanceM = geometry.distanceAu * AstronomicalUnit.METERS_PER_AU
        if (!(radiusM > 0.0) || !(distanceM > 0.0)) return 1f
        val ratio = (radiusM / distanceM).coerceIn(0.0, 1.0)
        val halfAngleDeg = Math.toDegrees(kotlin.math.asin(ratio)).toFloat()
        return com.spacetraveler.star.StarExposure.surfaceGain(halfAngleDeg)
    }

    /**
     * T2 曲壳带的光源方向（**天体固定系**单位向量）。
     *
     * ## 为什么不能沿用默认常量（BUG-0067 在 T2 上重犯一次）
     *
     * `PlanetSurfaceView.painter` / `shaderRequest` 的 `sunDirectionBody` 默认是
     * `(0,0,1)`：不传它，CPU 光栅与 GPU 着色器就都在按"太阳永远在天体 +Z"着色。
     * 贴地时地表法线随位置转，昼夜相位完全不参与 —— 实测（2026-11-17，`planet 89.9`、
     * 正午）整窗地面近黑，而同一位置的 T1 球面代理是亮的。
     *
     * 三处（impostor / 球面代理 / T2）必须读同一个 `SkyBody.sunDirectionStage`。
     *
     * @param geometry 本帧该天体的几何
     * @param starDirection 到站船头（天球系）；`null` = 还没定到站船头，按天球系直传
     * @return 单位方向；数据缺失（老快照 / 非行星光点）时退回默认常量
     */
    fun sunDirectionOf(geometry: SurfaceBandGeometry, starDirection: Vec3?): DoubleVec3 {
        val stage =
            geometry.body.sunDirectionStage?.toDoubleVec3()
                ?: return PlanetSurfaceView.DEFAULT_SUN_DIRECTION_BODY
        if (stage.lengthSquared() < 0.5) return PlanetSurfaceView.DEFAULT_SUN_DIRECTION_BODY
        // `sunDirectionStage` 的约定是**天球系**（与 `SkyBody.direction` 同一个系），
        // 而 T2 曲壳 / T3 地形的 Lambert 都在**天体固定系**里算。不换算的话
        // 到站船头 `(0,0,-1)` 时太阳经度差 180°：白昼落点会被照成夜面
        // （BUG-0138 §9 记的"同族混用"，2026-11-20 随 BUG-0149 根因 C 一并修掉）。
        val star = starDirection ?: return stage.normalized()
        return bodyFrameOf(star).toBody(stage).normalized()
    }

    /**
     * 天球系 → 天体固定系 的映射（由到站船头决定）。
     *
     * 只做一次旋转，没有状态：调一次约两个叉积 + 三次归一化，可以放在逐帧路径上。
     * 与 `PortholeSpace` 里同名逻辑共用 [SkyToBodyFrame] 这一份实现 ——
     * 两处各写一遍时，"谁少转一次"就会变成"轨道上的大洲与脚下不是同一片"（BUG-0149）。
     *
     * @param starDirection 到站船头（系内局部 +Z 在天球系里的方向）
     */
    fun bodyFrameOf(starDirection: Vec3): SkyToBodyFrame = SkyToBodyFrame(starDirection.toDoubleVec3())

    /**
     * T2 的**天体固定系三轴**（天球系里的方向），缺到站船头时退回单位阵。
     *
     * ## 为什么必须与 [sunDirectionOf] 同源
     *
     * [sunDirectionOf] 用 `bodyFrameOf(star).toBody(stage)` 把太阳换进天体固定系；
     * 着色器 / CPU 光栅再用 `toBodyX/Y/Z` 把**眼位天顶**换进同一个系。
     * 两边各取一次不同的基（一边天体固定系、一边单位阵）就会差一个 180° 偏航 ——
     * 2026-11-27 模拟器实测：太阳在天顶（`光向·视线 = 1.00`）时着色器读到
     * `dot(天顶, 太阳) = −0.885`，T2 天空射线的云被昼夜因子整片判成夜面
     * （`debug 33` 读 `(0, 0, 1)`、`debug 35` 读 `(0, 0.885, 0)`；BUG-0167 根因 E）。
     *
     * @param starDirection 到站船头（天球系）；`null` = 还没定到站船头，退回单位阵
     * @return `(X 轴, Y 轴, Z 轴)`：三轴都在**天球坐标系**里，单位正交
     */
    fun bodyAxesOf(starDirection: Vec3?): Triple<DoubleVec3, DoubleVec3, DoubleVec3> {
        if (starDirection == null) {
            return Triple(DoubleVec3.AXIS_X, DoubleVec3(0.0, 1.0, 0.0), DoubleVec3(0.0, 0.0, 1.0))
        }
        val frame = bodyFrameOf(starDirection)
        return Triple(frame.right, frame.up, frame.forward)
    }

    /**
     * 一行"光向·视线"读数：**太阳高度余弦**，按日面 / 晨昏线 / 夜面分档。
     *
     * ## 符号为什么是 `−sun · centerDir`
     *
     * `sunDirectionStage` 的契约是**天体中心 → 主星**，`centerDirectionUnit` 是**眼 → 天体中心**。
     * 眼所在那点的外法线 = `−centerDirectionUnit`，所以太阳高度余弦 =
     * `sunDirectionStage · (−centerDirectionUnit)`。太阳在天顶时两向量正好相反，**这个负号是必需的**：
     * 去掉它就会白天读成夜面（2026-11-27 晚曾把"真几何下 -0.85"误判成符号错，
     * 实测 `sun phase 90/45/-60` 分别读出 `1.00/0.71/-0.87`，证明读数一直是对的，
     * 锁在 `SurfaceBandSunFacingTest`）。
     *
     * ## 与 `T2TakeoverGate.isNightSide` 的分档不同
     *
     * 这里的分档是给人看的近似：`> 0.5` 日面、`> 0.05` 晨昏线附近、其余夜面。
     * 接管门判"黑帧是不是夜面"用的是更严的 `< −0.20`（`T2TakeoverGate.isNightSide`），
     * **两处不要互相当依据**：本读数只回答"这一点的太阳有多高"。
     *
     * @param geometry 本帧该天体的几何
     * @param painter T2 着色器（提供 `centerDirectionUnit`）
     * @return 形如 `0.62(日面)` 的诊断文本
     */
    fun sunFacingText(geometry: SurfaceBandGeometry, painter: SurfaceViewPainter): String {
        val stage = geometry.body.sunDirectionStage?.toDoubleVec3()
        if (stage == null || stage.lengthSquared() < 0.5) return "缺(退回常量)"
        val dot = -stage.normalized().dot(painter.centerDirectionUnit)
        // 归一化写 `+ 0.0`：正对晨昏线时 `-0.0` 会格式化成 "-0.00"，读数看起来像"负一点点"
        val cosine = if (dot == 0.0) 0.0 else dot
        val phase =
            when {
                cosine > 0.5 -> "日面"
                cosine > 0.05 -> "晨昏线附近"
                else -> "夜面"
            }
        return "${"%.2f".format(cosine)}($phase)"
    }

    /**
     * 地面天空穹顶的网格模型（**份额不变就复用**，换天体才重建）。
     *
     * 半径必须跟着调用方给的天球半径走：穹顶是球，半径只能烘进顶点，
     * 一旦与背景球不同档，要么被不透明的背景球整片盖住（偏大），要么装不进星点层（偏小）。
     *
     * @param skyRadiusM 本档天球半径（米）
     * @param zenithShares 该天体的逐通道天顶份额（`GroundSkyLook.zenithShares`）。
     *   默认三通道相等 = 旧行为（真空档 / 单测）；
     *   产品路径**必须传**，否则火星会拿到地球的深蓝天顶
     * @return 穹顶网格模型
     */
    fun ensureAtmosphereDome(
        skyRadiusM: Float,
        zenithShares: LinearRgb = AtmosphereSky.uniformZenithShares(),
    ): MeshModel {
        val radiusM = skyDomeRadiusM(skyRadiusM)
        val cached = atmosphereDomeModel
        if (cached != null && sameZenithShares(atmosphereDomeShares, zenithShares)) return cached
        return atmosphereDomeMeshModel(radiusM, zenithShares).also {
            atmosphereDomeModel = it
            atmosphereDomeShares = zenithShares
            Log.i(
                logTag,
                "T3-SKY: 地面天空穹顶模型已建 半径=${"%.1f".format(radiusM)}m " +
                    "顶点=${it.positions.size} 天顶份额=(${"%.3f".format(zenithShares.red)}, " +
                    "${"%.3f".format(zenithShares.green)}, ${"%.3f".format(zenithShares.blue)})" +
                    "（天球半径=${skyRadiusM}m）",
            )
        }
    }

    /**
     * 两组天顶份额是否算"同一份"。
     *
     * 阈值取 1e-3（8 位顶点色分不出的量级）：份额来自 `AtmosphereProfile` 的浮点比值，
     * 同一颗天体每次算出来的末位可能差一点，用精确相等会让穹顶**每帧重建**。
     *
     * @param cached 上次烘进模型的那一组（`null` = 还没建）
     * @param requested 本帧请求的份额
     * @return 是否可以复用缓存模型
     */
    private fun sameZenithShares(
        cached: LinearRgb?,
        requested: LinearRgb,
    ): Boolean {
        if (cached == null) return false
        val tolerance = 1e-3f
        return kotlin.math.abs(cached.red - requested.red) <= tolerance &&
            kotlin.math.abs(cached.green - requested.green) <= tolerance &&
            kotlin.math.abs(cached.blue - requested.blue) <= tolerance
    }

    /**
     * 地面天空云穹顶的网格模型（阶段 1.3 模拟器版）：**按 (种子, 云量, 落点格) 缓存，会话内复用**。
     *
     * 顶点色承载「不透明度（alpha） + 相对亮度（RGB）」两个量，由 `CloudDomeShading`
     * 逐顶点走体积步进烘出来；半径取 `天球半径 × CLOUD_DOME_RADIUS_SHARE`（比天空穹顶靠里，
     * 透明层必须后画）。烘焙在后台线程上跑，理由与交接方式见 [MeshBakeSlot.ensure]。
     *
     * @param skyRadiusM 本档天球半径（米）
     * @param seed 天体种子（`BodyScale.seed`）
     * @param coverage 云量（`PlanetAppearance.cloudCoverage`）
     * @param frame 落点当地系（取 `east/north/up` 换基，并用 `anchorAltitudeM` 当眼睛高度）
     * @param deck 该天体的云带高度表（`CloudDeck.of(AtmosphereProfile.of(body))`）。
     *   缓存键里没有它 —— 同一天体的种子是唯一的，换天体必然换种子，所以键已经区分开。
     * @return 云穹顶网格模型；**烘焙还没完成时返回 `null`**（调用方应把云穹顶藏起来）
     */
    fun ensureCloudDome(
        skyRadiusM: Float,
        seed: Long,
        coverage: Double,
        frame: SurfaceFrame,
        deck: CloudDeck = CloudDeck.EARTH,
    ): MeshModel? {
        val radiusM = cloudDomeRadiusM(skyRadiusM)
        val describe =
            "半径=${"%.1f".format(radiusM)}m 种子=$seed 云量=${"%.2f".format(coverage)} " +
                "落点格=${cloudDomeAnchorKey(frame.anchorDirection)}"
        return cloudDomeSlot.ensure(
            key = BakeKey(seed, coverage, cloudDomeAnchorKey(frame.anchorDirection)),
            describe = "$describe",
            build = {
                cloudDomeMeshModel(
                    radiusM = radiusM,
                    seed = seed,
                    coverage = coverage,
                    enu = frame,
                    // 叠上云团粒子层时底图只承担"大面积底云"：0.5 是两层的分摊，
                    // 单体观感见 CloudPuffMesh 的 PUFF_ALPHA_SHARE 注释
                    alphaShare = CLOUD_DOME_BASE_ALPHA_SHARE,
                    deck = deck,
                )
            },
        )
    }

    /**
     * 地面天空**云团粒子层**的网格模型：软边的四边形云片，补上穹顶顶点插值造成的"方块"边。
     *
     * 与 [ensureCloudDome] 同一套缓存键与后台烘焙；壳半径由 [com.spacetraveler.surface.adapter.cloudPuffMeshModel]
     * 从穹顶半径按比例取，所以两层天然对齐。
     *
     * @param skyRadiusM 本档天球半径（米）
     * @param seed 天体种子（与云穹顶同一个）
     * @param coverage 云量（与云穹顶同一个）
     * @param frame 落点当地系（换基用）
     * @param deck 该天体的云带高度表（与云穹顶同一份）
     * @return 云团网格模型；**烘焙还没完成时返回 `null`**（调用方应把粒子层藏起来）
     */
    fun ensureCloudPuffs(
        skyRadiusM: Float,
        seed: Long,
        coverage: Double,
        frame: SurfaceFrame,
        deck: CloudDeck = CloudDeck.EARTH,
    ): MeshModel? {
        val radiusM = cloudDomeRadiusM(skyRadiusM)
        return cloudPuffSlot.ensure(
            key = BakeKey(seed, coverage, cloudDomeAnchorKey(frame.anchorDirection)),
            describe = "半径=${"%.1f".format(radiusM)}m 种子=$seed 云量=${"%.2f".format(coverage)}",
            build = { cloudPuffMeshModel(radiusM, seed, coverage, frame, deck) },
        )
    }

    /**
     * 地面天空**空气透视层**的网格模型：把"眼到云带"那段大气烘成一层天空色薄片。
     *
     * ## 为什么需要它
     *
     * 云穹顶只画云、不画云前面的空气。低仰角视线要穿 100–300 km 的云带，体积步进必定
     * 积到 `α = 1` ⇒ 地平线是一条纯白墙（上一轮只能用 `farBandOpacityCap` 硬压到 0.36）。
     * 这一层用**消光**算出"该有多少空气挡在云前面"，同时把远云的颜色洗向天空色 ——
     * 恒等性质（空白天区逐像素不变）与公式见 [com.spacetraveler.surface.AerialPerspective]。
     *
     * ## 缓存键为什么不含云量
     *
     * α 只由大气剖面、云带高度、眼高与仰角决定，**与云量无关**：云少的时候
     * "云前面的空气"一样多。所以键只有 (种子, 落点格) —— 把云量写进键会让
     * 调云量的调试动作白重建一次网格。
     *
     * ## 眼高也要进键
     *
     * 眼高在 0–60 km 之间变化时，整层的密度起点跟着变（`exp(−h/H)`）。
     * 但眼高在小范围内抖动（起降、走路）不该重建网格，所以**按对数分档**量化：
     * 每档是上一档的 1.35 倍（≈ H/3），档内的密度差 < 30%，看不出来。
     * [AIR_DOME_ALTITUDE_BUCKET] 是每档的比值。
     *
     * @param skyRadiusM 本档天球半径（米）
     * @param seed 天体种子（缓存键；半径与档位一起进键）
     * @param frame 落点当地系（取 `anchorDirection` 当键、`anchorAltitudeM` 当眼高）
     * @param zenithShares 天顶逐通道份额（与天空穹顶同一份；烘进顶点 RGB）
     * @param profile 该天体的大气剖面；`null` ⇒ α 全 0（真空里没有这一层）
     * @param deck 云带高度表（决定"到云有多远"）
     * @return 空气透视层网格；**烘焙还没完成时返回 `null`**（调用方应把这一层藏起来）
     */
    fun ensureAirDome(
        skyRadiusM: Float,
        seed: Long,
        frame: SurfaceFrame,
        zenithShares: LinearRgb,
        profile: AtmosphereProfile?,
        deck: CloudDeck = CloudDeck.EARTH,
    ): MeshModel? {
        val radiusM = airDomeRadiusM(skyRadiusM)
        val altitudeKey = airDomeAltitudeBucket(frame.anchorAltitudeM)
        return airDomeSlot.ensure(
            key = BakeKey(seed, altitudeKey.toDouble(), cloudDomeAnchorKey(frame.anchorDirection)),
            describe =
                "半径=${"%.1f".format(radiusM)}m 种子=$seed 眼高=${"%.0f".format(frame.anchorAltitudeM)}m " +
                    "档=$altitudeKey",
            build = {
                airDomeMeshModel(
                    radiusM = radiusM,
                    eyeAltitudeM = frame.anchorAltitudeM,
                    zenithShares = zenithShares,
                    profile = profile,
                    deck = deck,
                )
            },
        )
    }

    /**
     * 把眼高量化成对数档（每档 [AIR_DOME_ALTITUDE_BUCKET] 倍），用作缓存键的一部分。
     *
     * 为什么不用精确值：起降与走路的眼高每帧都在变，精确入键 ⇒ 每帧重建 6k 顶点。
     * 为什么是对数：大气密度是 `exp(−h/H)`，等**比例**的眼高变化才对应等量的密度变化；
     * 等高度差的档（例如每 1 km）在 60 km 高处会细到看不出、在 0 km 处又粗到能看出跳变。
     *
     * @param altitudeM 眼高（米，相对天体平均半径）
     * @return 档号（每档比值 [AIR_DOME_ALTITUDE_BUCKET]；负值按 0 处理）
     */
    private fun airDomeAltitudeBucket(altitudeM: Double): Int {
        val safe = if (altitudeM.isFinite() && altitudeM > AIR_DOME_ALTITUDE_BUCKET_FLOOR_M) {
            altitudeM
        } else {
            AIR_DOME_ALTITUDE_BUCKET_FLOOR_M
        }
        return Math.floor(Math.log(safe / AIR_DOME_ALTITUDE_BUCKET_FLOOR_M) / Math.log(AIR_DOME_ALTITUDE_BUCKET)).toInt()
    }

    /**
     * 云穹顶缓存键里的**落点格**：把锚点方向量化到约 1.8° 的格子（火星上约 106 km）。
     *
     * 为什么必须量化：穹顶顶点要把 ENU 换到天体坐标系，换基用的就是落点 ENU。
     * 按精确锚点做键的话，飞船每动一点就重建 12k 顶点网格（每帧几十毫秒）；
     * 而格内最多差 1.8° 的换基误差，远小于云斑本身的角尺度，看不出来。
     *
     * @param direction 锚点方向（天体坐标系单位向量）
     * @return 三个量化分量散列成的键
     */
    private fun cloudDomeAnchorKey(direction: DoubleVec3): Long {
        val cellX = Math.round(direction.x * CLOUD_DOME_ANCHOR_CELLS)
        val cellY = Math.round(direction.y * CLOUD_DOME_ANCHOR_CELLS)
        val cellZ = Math.round(direction.z * CLOUD_DOME_ANCHOR_CELLS)
        return (cellX * 73856093L) xor (cellY * 19349663L) xor (cellZ * 83492791L)
    }

    private companion object {
        /**
         * 云穹顶缓存键的量化格数：32 格 ⇒ 每格约 1.8°（火星上约 106 km）。
         *
         * 依据见 [cloudDomeAnchorKey] 的注释：格内换基误差远小于云斑角尺度，
         * 而格数再大就会让"飞船动一点就重建 12k 顶点网格"。
         */
        const val CLOUD_DOME_ANCHOR_CELLS = 32.0

        /**
         * 云穹顶底云层的 alpha 分摊（穹顶 + 云团粒子两层并存时用）。
         *
         * **0.2 的来历（2026-11-22 改，原 0.5）**：底云的轮廓来自 128×96 顶点色的线性插值，
         * 而顶点值本身是"多倍频值噪声的等值面"—— 等值面在格内近似平面，屏幕上就是一长段
         * 直边，用户看到的是"方块拼出来的云"（BUG-0167 §13）。把底图压得越重，那些直边越清楚。
         * 压到 0.2 之后底图只留下"这片天空是阴的"那层灰，轮廓与结构交给粒子层
         * （[com.spacetraveler.surface.adapter.cloudPuffMeshModel] 的软边扇形盘，天生没有直边）。
         *
         * 0.2 不是随手取的：0.2 × (云色 − 天空色) ≈ 0.2 × 0.4 线性 ≈ 0.08，约 20 级 sRGB，
         * 直边还在但已低于人眼对"硬边"的判据（连拍 A/B 的 > 8 级门限仍能测出云的位置）。
         * 再往下（0.1）底图就只剩一层脏灰，阴天的"整片压暗"没了。
         */
        const val CLOUD_DOME_BASE_ALPHA_SHARE = 0.2

        /**
         * 空气透视层缓存键里眼高每档的**比值**：1.35。
         *
         * 为什么要分档：眼高逐帧变化，精确入键会每帧重建 6k 顶点网格。
         * 为什么是 1.35：大气密度是 `exp(−h/H)`，地球 H = 8.5 km；1.35 倍的眼高差
         * 对应密度差 `1 − 1/1.35 ≈ 26%`，而这一层的 α 在地平线本来就封在 0.62、
         * 高仰角只有 0.1 左右 —— 26% 的密度差落在画面上 < 0.03 的 α 差，看不出来。
         */
        const val AIR_DOME_ALTITUDE_BUCKET = 1.35

        /**
         * 空气透视层眼高分档的**最小基准高度**：50 m。
         *
         * 取 50 m 而不是 1 m：贴地走路时眼高在 1.6–1.8 m 之间抖，`log` 在 0 附近会爆；
         * 而 50 m 以下的大气密度差 < 1%，没必要再分档。起降时穿过 50 m 才换第一档。
         */
        const val AIR_DOME_ALTITUDE_BUCKET_FLOOR_M = 50.0
    }
}
