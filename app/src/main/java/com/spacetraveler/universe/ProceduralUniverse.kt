package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 语义宇宙的**骨架**：用真实星表锚点 + 确定性程序化生成，把三层层级铺出来。
 *
 * ## 为什么只拿星系团当真实锚点
 *
 * 包里 2068 个深空天体里，**只有 Abell 星系团带距离**（由红移按哈勃定律估算）。
 * 星系（OpenNGC）有方向没有距离，恒星（HYG）连距离都没进二进制。
 * 拿"没距离的天体"当跃迁目标是假的 —— 倒计时算不出来，等于把缺陷藏进 UI。
 *
 * 所以分工是：
 *
 * | 层级 | 来源 | 档位 |
 * | --- | --- | --- |
 * | 星系团 | **真实**：Abell 方向 + 红移距离 | `真机/模拟器已验证`（星表本身） |
 * | 星系 | **程序化**：在真实团的方向周围散开，距离取团的 ±2% | `未验证`（生成，不是观测） |
 * | 恒星系 | **程序化**：[PlanetarySystemGenerator] 按 id 决定主星与行星 | `未验证`（生成） |
 *
 * 这条边界必须写清楚，不许在 UI 里把"生成的星系"说成"观测到的星系"。
 *
 * ## 为什么分层展开而不是一次性铺满
 *
 * 265 个团 × 6 个星系 × 5 个恒星系 = 7950 个目标，如果每次进场景都全建一遍，
 * 光对象分配就是几万个。这里是**懒展开**：先只建团（265 个），
 * 玩家锁定某个团之后才展开它的成员。当前 `expand` 一次性建全量（约 9 千个），
 * 但接口按"按需"设计，后续换成真正的懒加载时调用方不用改。
 *
 * ## 随机性从哪来
 *
 * 全部来自 `FnV(id)`，**没有全局随机**。所以"同一个团第 3 个星系"在任何设备、
 * 任何启动顺序下都是同一个方向、同一个距离、同一个行星系。
 */
object ProceduralUniverse {

    /** 每个星系团生成多少个成员星系。6 个足够让"团内捕获"有多种选择。 */
    const val GALAXIES_PER_CLUSTER = 6

    /** 每个星系生成多少个恒星系。5 个是 M3 的演示量，真正的行星系普查在下个里程碑。 */
    const val SYSTEMS_PER_GALAXY = 5

    /**
     * 成员星系相对星系团中心的角半径（度）。
     *
     * 0.8° 是**玩法值不是观测值**：Abell 半径（1.5 h⁻¹ Mpc）在 z≈0.1 处约 1.2°，
     * 但把它照搬会让成员星系散到 2° 捕获锥之外，"锁定星系团 → 看见它的成员"
     * 这条交互就断掉了。所以取一个能让成员落在锥内的值。
     */
    const val CLUSTER_MEMBER_ANGULAR_RADIUS_DEG = 0.8f

    /** 恒星系相对所属星系中心的角半径（度）。0.06° ≈ 中心到边缘约 3.6 角分。 */
    const val GALAXY_MEMBER_ANGULAR_RADIUS_DEG = 0.06f

    /** 成员距离相对团距离的浮动上限（±2%）。真实团成员有视向速度弥散，取个量级即可。 */
    const val MEMBER_DISTANCE_SPREAD = 0.02

    /**
     * 从深空星表里挑出**带距离的星系团**，作为真实锚点。
     *
     * @param catalog 深空星表；`null` 时返回空列表（调用方降级为"没有跃迁目标"）
     * @return 星系团目标，按距离从近到远排序（近的先被提示，符合直觉）
     */
    fun clusterTargets(catalog: DeepSkyCatalog?): List<WarpTarget> {
        val objects = catalog?.objects ?: return emptyList()
        return objects
            .asSequence()
            .filter { it.type == DeepSkyType.GALAXY_CLUSTER }
            // 没距离的团不能当跃迁目标：倒计时与落点都算不出来
            .filter { (it.distanceLightYears ?: 0f) > 0f }
            .map { object_ ->
                WarpTarget(
                    id = clusterIdOf(object_.name),
                    name = object_.name,
                    kind = WarpTargetKind.GALAXY_CLUSTER,
                    direction = celestialUnitDirection(object_.rightAscensionHours, object_.declinationDegrees),
                    distanceLightYears = object_.distanceLightYears!!.toDouble(),
                )
            }
            .sortedBy { it.distanceLightYears }
            .toList()
    }

    /**
     * 展开一个星系团：生成它的成员星系。
     *
     * @param cluster 星系团目标（必须是 [WarpTargetKind.GALAXY_CLUSTER]）
     * @return 成员星系（`parentId` 指向 [cluster]）
     */
    fun galaxiesOf(cluster: WarpTarget): List<WarpTarget> {
        if (cluster.kind != WarpTargetKind.GALAXY_CLUSTER) return emptyList()
        return List(GALAXIES_PER_CLUSTER) { index ->
            val random = SplitMix64(fnv1a64("${cluster.id}/g$index"))
            val direction = offsetDirection(cluster.direction, CLUSTER_MEMBER_ANGULAR_RADIUS_DEG, random)
            val distance =
                cluster.distanceLightYears * (1.0 + (random.nextDouble() * 2.0 - 1.0) * MEMBER_DISTANCE_SPREAD)
            WarpTarget(
                id = "${cluster.id}-G${index + 1}",
                // 成员星系是生成物：深空星表只给"这里有个团"，没有成员表。
                name = VirtualDesignation.galaxy(direction, "${cluster.id}-G${index + 1}"),
                kind = WarpTargetKind.GALAXY,
                direction = direction,
                distanceLightYears = distance.coerceAtLeast(1.0),
                parentId = cluster.id,
            )
        }
    }

    /**
     * 展开一个星系：生成它的恒星系。
     *
     * ## 为什么上限可变（`count`）
     *
     * 望远镜要在最小视场里把星系成员逐个点选，64 个才够（施工图 §5.6.1）；
     * 而跃迁目标表只需要 [SYSTEMS_PER_GALAXY] 个。两者必须共用**同一套生成图**，
     * 否则"望远镜里看到的那颗"与"锁得到的那颗"会是两个目标（同 BUG-0057 形态）。
     *
     * **追加式扩容**：`count` 只决定列表长度，前 N 项逐字段不变 ——
     * 下标 `index` 直接从 0 开始拼进种子 `"${galaxy.id}/s$index"`，
     * 不依赖总数、不做均匀化、不重排。所以调大 `count` 不会让已有成员换脸，
     * 也不需要动 [PROCEDURAL_RECIPE_VERSION]（判据见该常量的注释）。
     *
     * @param galaxy 星系目标（必须是 [WarpTargetKind.GALAXY]）
     * @param count 生成几个成员；默认 [SYSTEMS_PER_GALAXY]（跃迁目标表的规模）。
     *   `≤ 0` 时返回空表（调用方传错不该抛异常，只该什么都拿不到）
     * @return 恒星系（`parentId` 指向 [galaxy]）
     */
    fun systemsOf(galaxy: WarpTarget, count: Int = SYSTEMS_PER_GALAXY): List<WarpTarget> {
        if (galaxy.kind != WarpTargetKind.GALAXY) return emptyList()
        if (count <= 0) return emptyList()
        return List(count) { index ->
            val random = SplitMix64(fnv1a64("${galaxy.id}/s$index"))
            val direction = offsetDirection(galaxy.direction, GALAXY_MEMBER_ANGULAR_RADIUS_DEG, random)
            val distance =
                galaxy.distanceLightYears * (1.0 + (random.nextDouble() * 2.0 - 1.0) * MEMBER_DISTANCE_SPREAD)
            WarpTarget(
                id = "${galaxy.id}-S${index + 1}",
                name = VirtualDesignation.system(direction, "${galaxy.id}-S${index + 1}"),
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = direction,
                distanceLightYears = distance.coerceAtLeast(1.0),
                parentId = galaxy.id,
            )
        }
    }

    /**
     * 全量展开成"所有可跃迁目标"的平铺列表（星系团 + 星系 + 恒星系）。
     *
     * 目标检索要的是**平铺列表**：捕获锥内可能有任何层级的目标，
     * 分三层分别检索会让"最近"这个判据无法跨层比较。
     *
     * @param clusters [clusterTargets] 的结果
     * @param virtualBodies `false` = 关闭「开启虚拟天体」：只保留团本身，不生成成员星系与行星系
     *   （真实数据模式，见 `docs/design/virtual-body-mode.md` §1）
     * @return 约 265 × (1 + 6 + 30) ≈ 9 千个目标；`virtualBodies = false` 时 = 团的数量
     */
    fun expand(clusters: List<WarpTarget>, virtualBodies: Boolean = true): List<WarpTarget> {
        if (!virtualBodies) return clusters
        val result = ArrayList<WarpTarget>(clusters.size * (1 + GALAXIES_PER_CLUSTER * (1 + SYSTEMS_PER_GALAXY)))
        clusters.forEach { cluster ->
            result += cluster
            galaxiesOf(cluster).forEach { galaxy ->
                result += galaxy
                result += systemsOf(galaxy)
            }
        }
        return result
    }

    /**
     * 由系统 id 取它的行星系（确定性）。
     *
     * 落点需要知道"到了那儿有什么"：主星类型与行星数量决定 HUD 的一行说明。
     * 这里不缓存 —— 生成一个系统只有几次乘法，缓存反而要管失效。
     *
     * **来源由注册表决定**（[PlanetarySystemSources]）：真实数据来源优先
     * （太阳系手写观测值），程序化来源兜底。本函数只说"给我这个 id 的系统"，
     * 不再自己判断"是不是样本系统"，也不再直连生成器 ——
     * 换算法 / 加来源只改注册表，落点、预加载、调试摆位三个入口都不用动。
     *
     * @param systemId 恒星系目标 id
     * @param seed 平行宇宙种子（默认 0；真实数据来源忽略它）
     */
    fun planetarySystemOf(systemId: String, seed: Long = 0L): PlanetarySystem =
        PlanetarySystemSources.systemOf(systemId, seed)

    /**
     * 由跃迁目标取它的行星系。
     *
     * 星系团与星系**没有**行星系（它们是更高层级的目标），返回 `null` 而不是
     * 一份"假的空系统" —— 调用方据此隐藏"天体列表"面板，与"这个恒星系没有行星"
     * 区分开（后者不会发生：行星数下限是 1）。
     *
     * @param target 跃迁目标
     * @param seed 平行宇宙种子（默认 0，与 [planetarySystemOf] 的 id 版本一致）
     * @return 行星系；目标不是恒星系时返回 `null`
     */
    fun planetarySystemOf(target: WarpTarget, seed: Long = 0L): PlanetarySystem? =
        if (target.kind == WarpTargetKind.PLANETARY_SYSTEM) {
            planetarySystemOf(target.id, seed)
        } else {
            null
        }

    /**
     * 系统里"看得见的东西"：主星在前，行星按半长轴升序在后。
     *
     * M4 只做**数据链**：这份列表的用途是 HUD / 目标列表 / 将来的 impostor 渲染。
     * 单位统一成"地球单位"（半径 R⊕、质量 M⊕），这样恒星与行星能放进同一张表；
     * 换算常数见 [PlanetModel.SUN_RADIUS_IN_EARTH_RADII] 与
     * [PlanetModel.SUN_MASS_IN_EARTH_MASSES]。
     *
     * @param system 行星系
     * @param direction 该系统在天球上的方向（虚拟名字的坐标段取自它；
     *   与 `WarpTarget.direction` 同源，否则同一颗行星在列表与窗外会差一段坐标）
     * @return 天体列表（至少 1 项：主星）
     */
    fun bodiesOf(system: PlanetarySystem, direction: Vec3): List<BodySummary> {
        val star =
            BodySummary(
                name = VirtualDesignation.centerNameOf(system, direction),
                kindLabel = system.centerLabel,
                radiusEarth = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_EARTH_RADII,
                massEarth = system.centerMassSolar * PlanetModel.SUN_MASS_IN_EARTH_MASSES,
                // 中心天体没有"平衡温度"：它自己就是热源。这里填有效温度，含义是"表面温度量级"
                // （黑洞填的是吸积盘亮温，见 `SystemCenterKind.temperatureK`）
                equilibriumTemperatureK = system.centerTemperatureK,
                semiMajorAxisAu = null,
            )
        val planets =
            system.planets.mapIndexed { index, planet ->
                BodySummary(
                    name = VirtualDesignation.planetNameOf(system, planet, index, direction),
                    kindLabel = planet.kind.label,
                    radiusEarth = planet.radiusEarth,
                    massEarth = planet.massEarth,
                    equilibriumTemperatureK = planet.equilibriumTemperatureK,
                    semiMajorAxisAu = planet.semiMajorAxisAu,
                )
            }
        return listOf(star) + planets
    }

    /**
     * 在 [center] 周围的一个圆锥内取一个方向。
     *
     * ## 为什么用切平面偏移而不是球面均匀采样
     *
     * 角半径只有 0.06°–0.8°，球面采样的三角函数误差会把偏移量淹掉。
     * 小角度下"切平面偏移再归一化"与真实球面的差异小于 1e-5 rad，
     * 而且不需要反三角函数，天然可复算。
     *
     * @param center 中心方向（会被归一化）
     * @param radiusDegrees 圆锥半角（度）
     * @param random 已播种的随机源（按 3 次调用消耗，顺序不能改）
     */
    private fun offsetDirection(center: Vec3, radiusDegrees: Float, random: SplitMix64): Vec3 {
        val unit = center.normalized()
        if (unit.lengthSquared() < 0.5f) return Vec3.FORWARD
        // 取一个与 unit 不平行的参考轴：|y| 接近 1 时改用 +X，否则叉积会退化
        val reference = if (abs(unit.y) < 0.9f) Vec3.UP else Vec3(1f, 0f, 0f)
        val tangentA = Vec3.cross(reference, unit).normalized()
        val tangentB = Vec3.cross(unit, tangentA).normalized()

        // 面积均匀：半径取 sqrt(rand) 而不是 rand，否则目标会挤在圆心
        val radius = radiusDegrees * kotlin.math.sqrt(random.nextDouble())
        val angle = random.nextDouble() * 2.0 * Math.PI
        val radians = Math.toRadians(radius.toDouble())
        val offset =
            tangentA * (cos(angle) * radians).toFloat() + tangentB * (sin(angle) * radians).toFloat()
        return (unit + offset).normalized()
    }

    /**
     * 星系团的稳定 id：`cluster:Abell 1656`。
     *
     * 用名字而不是下标：星表重新生成后条目顺序会变，下标会让"已探索的团"变成另一个。
     */
    private fun clusterIdOf(name: String): String = "cluster:$name"
}

/**
 * "一个看得见的天体"的扁平视图：主星或行星，单位统一成地球单位。
 *
 * ## 为什么不再多一层继承
 *
 * 恒星与行星的字段重叠到只剩"名字 + 几个数"。真要做成 sealed class，
 * 调用方每次都要 `when (body)` 分两支，而两支做的事完全一样（显示一行、算屏幕半径）。
 * 所以这里就是**一个扁平数据类**，靠 [semiMajorAxisAu] 是否为 `null` 区分主星。
 *
 * ## 单位约定（全部是"地球单位"，不是 SI）
 *
 * | 字段 | 单位 | 备注 |
 * | --- | --- | --- |
 * | `radiusEarth` | R⊕ | 恒星已由 R☉ × 109.2 折算 |
 * | `massEarth` | M⊕ | 恒星已由 M☉ × 332 946 折算 |
 * | `equilibriumTemperatureK` | K | 主星填的是**有效温度**（它自己就是热源） |
 * | `semiMajorAxisAu` | AU | 主星为 `null` |
 *
 * @param name 显示名（`<系统 id> A` / `<系统 id> b`）
 * @param kindLabel 类型标签（`G 型黄星` / `岩石行星`），直接给 HUD 用，不再要求调用方翻译枚举
 * @param radiusEarth 半径（地球半径）
 * @param massEarth 质量（地球质量）
 * @param equilibriumTemperatureK 平衡温度（行星）或有效温度（恒星），单位 K
 * @param semiMajorAxisAu 轨道半长轴（AU）；主星为 `null`
 */
data class BodySummary(
    val name: String,
    val kindLabel: String,
    val radiusEarth: Double,
    val massEarth: Double,
    val equilibriumTemperatureK: Double,
    val semiMajorAxisAu: Double?,
)
