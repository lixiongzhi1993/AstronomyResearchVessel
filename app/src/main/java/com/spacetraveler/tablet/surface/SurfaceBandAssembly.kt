package com.spacetraveler.tablet.surface

import android.util.Log
import com.pico.spatial.core.ecs.resource.MeshModel
import com.spacetraveler.atmosphere.GasGiantSeaSkin
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.porthole.starSeedOf
import com.spacetraveler.star.PhotosphereSurfacePainter
import com.spacetraveler.surface.PlanetSurfaceView
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.SurfaceViewPainter
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainRelief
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
import com.spacetraveler.universe.centerBodySurfaceOf
import com.spacetraveler.universe.cloudDomeRadiusM
import com.spacetraveler.universe.skyDomeRadiusM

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
     * 地面天空穹顶的网格模型（切片 H）：**整个会话只建一次**。
     *
     * `MeshResource.createWithMeshModel` 约 0.5 s（KB 06 §7.4），顶点色只是仰角的函数，
     * 与天体 / 昼夜都无关，所以模型可以复用；昼夜变化只改材质基色
     * （`PortholeSpace.showSkyDome` 的 `red/green/blue`）。
     */
    private var atmosphereDomeModel: MeshModel? = null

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

    /**
     * 一颗天体在这一帧的**物理**几何（半径 / 距离 / 两个相反方向）。
     *
     * 行星与卫星的中心都取**双精度**（`SystemSkyFromCruise` 的 `...Double` 系列），
     * 不用 `SystemCruiseState.positionAu()` 的 float 投影：0.1 AU 处 float 的 ULP 已是数十米，
     * 而 T3 的离地高度是米级量，走 float 会让 `land 9` 被算成"离地 0.00 m"。
     *
     * @param body 天体（`SkyBody.label` 与行星名一致；不在行星表里就按中心天体处理）
     * @param live 本帧船位（AU，系内局部）
     * @param system 行星系
     * @return 几何；方向退化、距离非法、或既不是行星 / 卫星也不是系中心时返回 `null`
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
        // 中心天体：半径取行星系那条唯一真值（与 painter 用同一个数）
        //
        // 走到这里必须真的是系中心：行星 / 卫星两条认领都失败的天体（身份键缺失的旧快照、
        // 或星系 / 星云这类装饰光点）**不能**按中心天体算几何 —— 那会用恒星的半径配
        // "船 → 主星" 的距离，算出一个小到进不了带、又不是 0 的角径，把错误藏进画面里
        // （BUG-0117 的另一半：宁可退回球面代理，也不要一个假几何）。
        if (!body.kind.isSystemCenter) return null
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        val distanceAu = live.distanceToStarAu()
        if (!(distanceAu > radiusAu)) return null
        // 系中心在局部系原点：外法线就是船位本身的方向（同样走双精度）
        val outward = DoubleVec3(shipAu.x, shipAu.y, shipAu.z)
        if (outward.lengthSquared() < 0.5) return null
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
    ): PlanetSurfaceShaderRequest? {
        val planet = geometry.planet
        if (planet != null) {
            val kind = PlanetLanding.surfaceKindOf(planet)
            val profile = PlanetLanding.profileOf(planet)
            val bodyScale = PlanetLanding.bodyScaleOf(planet)
            val request =
                PlanetSurfaceView.shaderRequest(
                    kind = kind,
                    body = bodyScale.copy(radiusM = profile.surfaceRadiusM),
                    // 与 CPU 光栅、T1 代理同一份光源方向：否则切档时昼夜相位会跳变
                    sunDirectionBody = sunDirectionOf(geometry, starDirection),
                    // 途径读真实高程时 GPU 路径会被 supportsGpuPath 关掉（着色器里的高度是程序化公式）
                    relief = reliefOf(planet.name, bodyScale),
                )
            return withGasGiantSeaPalette(kind, bodyScale.seed, request)
        }
        val moon = geometry.moon
        if (moon != null) {
            val profile = PlanetLanding.profileOf(system.id, moon)
            val bodyScale = PlanetLanding.bodyScaleOf(system.id, moon)
            return PlanetSurfaceView.shaderRequest(
                kind = PlanetSurfaceKind.ROCKY,
                body = bodyScale.copy(radiusM = profile.surfaceRadiusM),
                sunDirectionBody = sunDirectionOf(geometry, starDirection),
                // 与碰撞侧 `terrainFieldOf(systemId, moon)` 同一个振幅常量
                terrainBaseAmplitudeM = TerrainHeightField.MOON_BASE_AMPLITUDE_M,
                // 卫星同样走组合根选定的途径（当前只有地球有真实数据，所以实际是程序化）
                    relief = reliefOf(moon.name, bodyScale),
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
        val seaPalette = GasGiantSeaSkin.of(seed).palette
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
            )
        }
        // 卫星：与岩质行星同一条着色器链（种子来自 `<系统>/moon/<名>`，无大气壳）
        val moon = geometry.moon
        if (moon != null) {
            val profile = PlanetLanding.profileOf(system.id, moon)
            val bodyScale = PlanetLanding.bodyScaleOf(system.id, moon)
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
            )
        }
        // 中心天体：只有恒星 / 中子星有可表达的球面；黑洞的"表面"是吸积盘
        val surface = centerBodySurfaceOf(geometry.body, starSeedOf(geometry.body.label)) ?: return null
        if (surface.style == CenterBodySurfaceStyle.ACCRETION_SHADOW) return null
        return PhotosphereSurfacePainter(
            appearance = surface.appearance,
            radiusM = geometry.radiusAu * AstronomicalUnit.METERS_PER_AU,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            centerDirectionUnit = geometry.centerDirection,
            eyeDistanceM = geometry.distanceAu * AstronomicalUnit.METERS_PER_AU,
        )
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
     * 一行"光向·视线"读数：太阳方向与视线方向夹角的余弦，按日面 / 晨昏线 / 夜面分档。
     *
     * @param geometry 本帧该天体的几何
     * @param painter T2 着色器（提供 `centerDirectionUnit`）
     * @return 形如 `0.62(日面)` 的诊断文本
     */
    fun sunFacingText(geometry: SurfaceBandGeometry, painter: SurfaceViewPainter): String {
        val stage = geometry.body.sunDirectionStage?.toDoubleVec3()
        if (stage == null || stage.lengthSquared() < 0.5) return "缺(退回常量)"
        val cosine = -stage.normalized().dot(painter.centerDirectionUnit)
        val phase =
            when {
                cosine > 0.5 -> "日面"
                cosine > 0.05 -> "晨昏线附近"
                else -> "夜面"
            }
        return "${"%.2f".format(cosine)}($phase)"
    }

    /**
     * 地面天空穹顶的网格模型（**整个会话只建一次**，惰性）。
     *
     * 半径必须跟着调用方给的天球半径走：穹顶是球，半径只能烘进顶点，
     * 一旦与背景球不同档，要么被不透明的背景球整片盖住（偏大），要么装不进星点层（偏小）。
     *
     * @param skyRadiusM 本档天球半径（米）
     * @return 穹顶网格模型
     */
    fun ensureAtmosphereDome(skyRadiusM: Float): MeshModel =
        atmosphereDomeModel
            ?: atmosphereDomeMeshModel(skyDomeRadiusM(skyRadiusM)).also {
                atmosphereDomeModel = it
                Log.i(
                    logTag,
                    "T3-SKY: 地面天空穹顶模型已建 半径=${"%.1f".format(skyDomeRadiusM(skyRadiusM))}m " +
                        "顶点=${it.positions.size}（天球半径=${skyRadiusM}m）",
                )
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
     * @return 云穹顶网格模型；**烘焙还没完成时返回 `null`**（调用方应把云穹顶藏起来）
     */
    fun ensureCloudDome(
        skyRadiusM: Float,
        seed: Long,
        coverage: Double,
        frame: SurfaceFrame,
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
     * @return 云团网格模型；**烘焙还没完成时返回 `null`**（调用方应把粒子层藏起来）
     */
    fun ensureCloudPuffs(
        skyRadiusM: Float,
        seed: Long,
        coverage: Double,
        frame: SurfaceFrame,
    ): MeshModel? {
        val radiusM = cloudDomeRadiusM(skyRadiusM)
        return cloudPuffSlot.ensure(
            key = BakeKey(seed, coverage, cloudDomeAnchorKey(frame.anchorDirection)),
            describe = "半径=${"%.1f".format(radiusM)}m 种子=$seed 云量=${"%.2f".format(coverage)}",
            build = { cloudPuffMeshModel(radiusM, seed, coverage, frame) },
        )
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
    }
}
