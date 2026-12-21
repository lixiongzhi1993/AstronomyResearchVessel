package com.spacetraveler.room

import com.spacetraveler.math.Vec3

/**
 * 墙面上一块**真实有网格**的矩形补丁（米），坐标相对所在 [WallPlane] 的中心。
 *
 * 由网格三角形推出：扫描出的"墙"是一个矩形包围盒，里面可能夹着门洞、走廊、
 * 甚至根本不存在的空隙。装窗前用这些补丁做覆盖率校验，才能保证窗真的压在墙皮上。
 */
data class WallPatch(
    /** 补丁在墙面坐标系里的左边界（米，相对墙心，沿 `right`）。 */
    val minU: Float,
    /** 右边界（米）。 */
    val maxU: Float,
    /** 下边界（米，相对墙心，沿 `surfaceUp`）。 */
    val minV: Float,
    /** 上边界（米）。 */
    val maxV: Float,
) {
    /** 点 `(u, v)` 是否落在补丁内（[margin] 为外扩容差，米）。 */
    fun contains(u: Float, v: Float, margin: Float = 0f): Boolean =
        u >= minU - margin && u <= maxU + margin && v >= minV - margin && v <= maxV + margin
}

/**
 * 一面墙。
 *
 * 字段直接对着「舷窗要装到墙上」这件事需要的信息：
 *
 * - [center] + [normal]：窗心沿法线推到墙面上，法线与窗面朝向对齐
 * - [halfWidth] / [halfHeight]：判断窗放不放得下（舷窗 1.2 × 0.8 m）
 *
 * 坐标系与 `sense` 的平面检测一致：**Stage 坐标**，原点在玩家初始位置脚下，
 * Y 向上，−Z 是玩家正前方（右手系）。AR 里 Y 向上、Z 朝身后，两者一致。
 *
 * 位置类型是本项目的 [Vec3]（纯 Kotlin），不是 SDK 的 `Vector3` —— 见
 * `platform/VectorBridge.kt` 的说明。
 */
data class WallPlane(
    /** 墙面中心点（米，世界坐标）。 */
    val center: Vec3,
    /** 墙面朝向房间内侧的单位法线。 */
    val normal: Vec3,
    /** 该墙沿 [right] 方向的半宽（米）。 */
    val halfWidth: Float,
    /** 该墙沿竖直方向的半高（米）。 */
    val halfHeight: Float,
    /** 语义标签，对齐 `sense` 的 `SemanticLabelType.WALL`。 */
    val semantics: String = "WALL",
    /**
     * 真实网格覆盖的补丁（坐标相对 [center]）。
     *
     * 平面检测来源没有网格，留空（此时覆盖率视为 1）。
     */
    val patches: List<WallPatch> = emptyList(),
    /** 位于真实三角形上的支撑点，含原始顶点。与 center 处在同一空间，保留各点深度。 */
    val supportPoints: List<Vec3> = emptyList(),
) {
    /** 墙面沿水平方向的单位向量（右手系，与 [normal] 垂直，y 分量恒为 0）。 */
    val right: Vec3
        get() = Vec3.cross(Vec3.UP, normal).normalized()

    /**
     * 墙面内的"向上"轴（垂直于 [normal]、落在墙面内）。
     *
     * 不能直接用 [Vec3.UP]：斜墙的法线带 y 分量时，`UP` 不在墙面内，
     * 沿它平移会离开墙面（12 cm 级的偏心）。竖直面时它就等于 `UP`。
     */
    val surfaceUp: Vec3
        get() = Vec3.cross(normal, right).normalized()

    /** 窗心离地高度内是否放得下（舷窗高 0.8 m，中心 1.35 m）。 */
    fun canHost(windowWidth: Float, windowHeight: Float, sillHeight: Float): Boolean {
        val top = center.y + halfHeight
        val bottom = center.y - halfHeight
        return top >= sillHeight + windowHeight && bottom <= sillHeight &&
            halfWidth * 2f >= windowWidth
    }

    /** 点 [point] 在墙面内的水平参数（米，沿 [right]，相对 [center]）。 */
    fun surfaceU(point: Vec3): Float = Vec3.dot(point.minus(center), right)

    /** 点 [point] 在墙面内的竖直参数（米，沿 [surfaceUp]，相对 [center]）。 */
    fun surfaceV(point: Vec3): Float = Vec3.dot(point.minus(center), surfaceUp)

    /** 把水平参数夹进墙面的实际宽度（`±halfWidth`，再留出 [insetU] 内缩量）。 */
    fun clampU(u: Float, insetU: Float = 0f): Float {
        val maxU = (halfWidth - insetU).coerceAtLeast(0f)
        return u.coerceIn(-maxU, maxU)
    }

    /**
     * 墙面上的一个点：水平参数 [u]（米）+ 世界高度 [height]（米）。
     *
     * 用 [right] / [surfaceUp] 在墙面内定位，所以结果一定在墙面上（含斜墙）。
     */
    fun pointAtSurface(u: Float, height: Float): Vec3 {
        // right 的 y 分量为 0，所以世界高度只由 surfaceUp 决定
        val v = (height - center.y) / surfaceUp.y.coerceAtLeast(MIN_SURFACE_UP_Y)
        return center.plus(right.times(u)).plus(surfaceUp.times(v))
    }

    /**
     * 把墙面上的一个点夹进**这面墙的实际矩形范围**内（米，Stage 坐标）。
     *
     * 用途：舷窗要"吸附"到玩家面前的那面墙上，窗心必须落在这面墙真的存在的范围内 ——
     * 直接取 [center] 的话，一面 13.8 m 长的墙上窗会跑到 6 m 以外；
     * 只投影到无限平面的话，窗又可能落到墙矩形之外的空气里。
     *
     * @param point 参考点（通常是玩家位置）；先投影到墙面平面，再沿 [right] 夹到宽度内，
     *   沿 [surfaceUp] 夹到上下沿内
     * @param insetU 沿 [right] 方向的内缩量（米），保证整个窗框都在墙内
     * @param insetV 竖直方向的内缩量（米）
     */
    fun clampIntoSurface(point: Vec3, insetU: Float = 0f, insetV: Float = 0f): Vec3 {
        val u = clampU(surfaceU(point), insetU)
        val maxV = (halfHeight - insetV).coerceAtLeast(0f)
        val v = surfaceV(point).coerceIn(-maxV, maxV)
        return center.plus(right.times(u)).plus(surfaceUp.times(v))
    }

    /**
     * 窗心高度（米，Stage 坐标）：优先用 `窗台高 + 窗高/2`，放不下时在墙面竖直范围内居中。
     *
     * 模拟器扫出来的墙可能从 y=0.55 才开始（比如被踢脚线/家具打断），
     * 硬套 1.35 m 会让窗框下沿悬空在墙面之外。
     */
    fun clampedWindowCenterY(windowHeight: Float, sillHeight: Float): Float {
        val bottom = center.y - halfHeight
        val top = center.y + halfHeight
        val halfWindow = windowHeight / 2f
        val preferred = sillHeight + halfWindow
        val lowest = bottom + halfWindow
        val highest = top - halfWindow
        if (lowest > highest) return center.y // 墙面比窗还矮（canHost 已排除，防御性返回）
        return preferred.coerceIn(lowest, highest)
    }

    /**
     * 世界高度 [height]（米）处的竖直参数（米，相对 [center]）。
     *
     * 覆盖率校验需要"窗心在墙面坐标系里的 v"，而调用方只知道窗心离地多高。
     */
    fun surfaceVAtHeight(height: Float): Float = surfaceV(pointAtSurface(0f, height))

    /**
     * 点 [point] 到这面墙**矩形范围内**的最近距离（米）。
     *
     * 与"到无限平面的距离"不同：长墙的中心可能很远，但墙面延伸到玩家身边。
     * 选墙时用这个距离才是"玩家离哪面墙最近"。
     */
    fun distanceToSurface(point: Vec3): Float = point.distanceTo(clampIntoSurface(point))

    /**
     * 窗框（宽 [windowWidth]、高 [windowHeight]、中心 [windowCenter]）是否完整落在墙内。
     *
     * `true` 意味着四个角都在墙面上，舷窗不会有一半悬在墙外 —— 吸附测试的判据。
     */
    fun containsWindow(windowCenter: Vec3, windowWidth: Float, windowHeight: Float): Boolean =
        kotlin.math.abs(surfaceU(windowCenter)) + windowWidth / 2f <= halfWidth + AXIS_EPSILON_M &&
            kotlin.math.abs(surfaceV(windowCenter)) + windowHeight / 2f <=
            halfHeight + AXIS_EPSILON_M

    /**
     * 窗框矩形被真实网格覆盖的比例（0..1）。
     *
     * 在窗框范围内撒 [COVERAGE_SAMPLES_U] × [COVERAGE_SAMPLES_V] 个采样点，
     * 统计落在 [patches] 里的比例。`patches` 为空（平面检测来源）时返回 1 ——
     * 平面检测给出的是一整块平面，没有"空洞"的概念。
     *
     * 这是"吸附成功"的硬判据：包在墙的矩形里不等于墙皮真的在那儿。
     *
     * @param centerU 窗心水平参数（米，相对 [center]）
     * @param centerV 窗心竖直参数（米，相对 [center]）
     * @param halfU 窗半宽（米）
     * @param halfV 窗半高（米）
     */
    fun windowCoverage(centerU: Float, centerV: Float, halfU: Float, halfV: Float): Float {
        if (patches.isEmpty()) return 1f
        var covered = 0
        for (i in 0 until COVERAGE_SAMPLES_U) {
            val u = centerU - halfU + halfU * 2f * (i + 0.5f) / COVERAGE_SAMPLES_U
            for (j in 0 until COVERAGE_SAMPLES_V) {
                val v = centerV - halfV + halfV * 2f * (j + 0.5f) / COVERAGE_SAMPLES_V
                if (patches.any { it.contains(u, v, PATCH_CONTAINS_MARGIN_M) }) covered++
            }
        }
        return covered.toFloat() / (COVERAGE_SAMPLES_U * COVERAGE_SAMPLES_V)
    }

    /**
     * 在 [desiredU] 附近找一个**网格覆盖率最高**的窗心水平位置。
     *
     * 只把窗夹进墙的矩形还不算吸附：长墙的包围盒里常夹着门洞、走廊空档，
     * 窗心正好落在那里时会"浮在空气里"。这里以 ±[COVERAGE_SEARCH_RADIUS_M] 为搜索范围、
     * [COVERAGE_SEARCH_STEP_M] 为步长找覆盖最好的位置，覆盖率相同则优先离 [desiredU] 近的
     * （玩家正对面更自然）。
     *
     * @return `窗心 u（米） to 覆盖率（0..1）`
     */
    fun bestWindowU(
        desiredU: Float,
        halfU: Float,
        centerV: Float,
        halfV: Float,
        searchRadiusM: Float = COVERAGE_SEARCH_RADIUS_M,
    ): Pair<Float, Float> {
        val limit = (halfWidth - halfU).coerceAtLeast(0f)
        if (patches.isEmpty()) return desiredU.coerceIn(-limit, limit) to 1f

        val start = desiredU.coerceIn(-limit, limit)
        var bestU = start
        var bestCoverage = windowCoverage(start, centerV, halfU, halfV)

        var shift = COVERAGE_SEARCH_STEP_M
        while (shift <= searchRadiusM + AXIS_EPSILON_M) {
            for (sign in floatArrayOf(-1f, 1f)) {
                val candidate = (start + sign * shift).coerceIn(-limit, limit)
                val coverage = windowCoverage(candidate, centerV, halfU, halfV)
                if (coverage > bestCoverage + COVERAGE_IMPROVE_EPSILON) {
                    bestU = candidate
                    bestCoverage = coverage
                }
            }
            shift += COVERAGE_SEARCH_STEP_M
        }
        return bestU to bestCoverage
    }
}

/** 矩形包含判定的浮点容差（米）：窗心正好压边时不应算失败。 */
private const val AXIS_EPSILON_M = 1e-3f

/**
 * [WallPlane.surfaceUp] 的 y 分量下限。
 *
 * 竖直墙的 `surfaceUp.y ≈ 1`；即使法线 y 分量为 0.3（判据上限），也还有 0.95。
 * 这个下限只用来防零除，正常数据永远走不到。
 */
private const val MIN_SURFACE_UP_Y = 0.5f

/** 覆盖率采样网格：5 列 × 3 行。再密收益很小（补丁本身是厘米级三角面拼出来的）。 */
private const val COVERAGE_SAMPLES_U = 5
private const val COVERAGE_SAMPLES_V = 3

/** 判断采样点是否落在补丁内时的外扩容差（米）：补丁之间本来就留缝。 */
private const val PATCH_CONTAINS_MARGIN_M = 0.03f

/** 找高覆盖位置的搜索半径与步长（米）。 */
private const val COVERAGE_SEARCH_RADIUS_M = 1.0f
private const val COVERAGE_SEARCH_STEP_M = 0.05f

/** 覆盖率认定为"更好"的最小提升量：避免在等值位置之间来回跳。 */
private const val COVERAGE_IMPROVE_EPSILON = 1e-4f

/**
 * 一份「房间扫描数据」。
 *
 * 真实来源是 `com.pico.spatial.sense` 的平面检测（见 `room/RoomScanSources.kt`），
 * 但**模拟器返回 0 个平面**（ADR-0004 §4.5），所以开发期必须先有一份假数据，
 * 否则「舷窗贴到墙上」这条需求在模拟器上完全无法验证。
 *
 * 数据本身是纯 Kotlin（[WallPlane] / [HorizontalSurface] 都只用 [Vec3]），
 * 所以选墙、夹点、覆盖率这些算法都能用 JVM 单测钉住，不随 SDK 版本一起变。
 */
data class RoomScan(
    /** 数据来源标识，用于日志区分真假扫描。 */
    val source: String,
    /** 全部墙面（已做过共面碎片合并，见 [merged]）。 */
    val walls: List<WallPlane>,
    /**
     * 水平承载面（地板 / 天花板）。网格扫描每个种类最多给一块，取玩家所在那间屋的。
     *
     * 单独一张表而不是塞进 [walls]：`WallPlane` 的 `right = UP × normal` 对水平面是零向量，
     * 强行复用会让平面坐标整套失效（见 [HorizontalSurface] 的注释）。
     */
    val horizontalSurfaces: List<HorizontalSurface> = emptyList(),
) {
    /** 已有房间基准尚未找回。只有这个临时占位状态需要等，拒绝授权或确实无墙时仍按原路进入。 */
    val waitingForReference: Boolean get() = source == "none://reference-unavailable"

    /** 取指定种类的水平承载面；房间没有扫到（或这台设备不给）时为 null。 */
    fun horizontalSurface(kind: HorizontalKind): HorizontalSurface? =
        horizontalSurfaces.firstOrNull { it.kind == kind }

    /**
     * 把整份扫描的点与方向换到另一个坐标系（**纯函数**，JVM 可测）。
     *
     * ## 换算 center、normal 和实测支撑点，局部 patches 保持不变
     *
     * `WallPlane.right` / `surfaceUp` 与 `HorizontalSurface.normal` / `rightAxis` / `upAxis`
     * 都是**派生量**：前者由 `normal` 做叉乘得到，后者由 `kind` 直接给定。
     * 所以换掉 `normal`（墙）与 `center` 之后，这些轴自动落到目标空间。
     * `WallPatch` 是"相对 center 的平面内 UV 区间"，与坐标系无关，原样保留。
     *
     * `HorizontalSurface` 没有可换的法线（它的法线由 `kind` 定死），所以只换 center；
     * 这是正确的，只要两个坐标系之间没有**倾斜**（实测 `R` 为单位阵，见
     * `docs/review/2026-12-09-coordinate-space-audit.md` §1）。若将来出现倾斜，
     * 这里需要改成"按旋转矩阵重建 `kind`"，不能只换点。
     *
     * ## 为什么需要它
     *
     * `sense` 把平面 / 网格报在 **Stage 坐标**里，而挂窗、摆座舱、算遮挡的实体都在
     * `SpatialView` **内容空间**里，两者差一个房间向量 `T`（真机实测 `|T| = 25.6 cm`）。
     * 在**入口处换一次**，下游（选墙 / 装窗 / 挖孔 / 遮挡 / 座舱高度）全部自动同域，
     * 不必在每个消费者里各换一次（那样换房间时会漏掉一两处）。
     *
     * @param mapPoint 点换算（原空间 → 目标空间，米）
     * @param mapDirection 方向换算（只转不平移）；不倾斜的场合可传同一个恒等实现
     * @return 换过坐标的一份扫描
     */
    fun transformedPoints(mapPoint: (Vec3) -> Vec3, mapDirection: (Vec3) -> Vec3): RoomScan =
        copy(
            walls =
                walls.map { wall ->
                    wall.copy(
                        center = mapPoint(wall.center),
                        normal = mapDirection(wall.normal).normalized(),
                        supportPoints = wall.supportPoints.map(mapPoint),
                    )
                },
            horizontalSurfaces =
                horizontalSurfaces.map { surface -> surface.copy(center = mapPoint(surface.center)) },
        )

    /** 墙面积（平方米），用于在距离相近时优先选大墙（窗框不容易压到墙角）。 */
    fun area(wall: WallPlane): Float = wall.halfWidth * 2f * wall.halfHeight * 2f

    /**
     * 挑出最适合装舷窗的墙：**离玩家最近、且放得下的那面墙**。
     *
     * ## 为什么选"最近"而不是"最大"
     *
     * 第一版按面积选，实测选到一面 13.8 m 长、窗心距玩家 6.5 m 的墙 ——
     * 模拟器的场景是一大片开放空间（地板 15 × 11 m），远处大墙的**中心**离玩家很远，
     * 窗装上去既看不见、也判断不了是不是真的贴在墙上。
     *
     * 离得近的墙才能用眼睛验收"窗框边缘是否压在墙皮上"。
     *
     * ## 距离用"到墙矩形"而不是"到无限平面"
     *
     * 长墙的平面可能从玩家身旁 1.7 m 掠过，但墙面实体在 6 m 外（见 ADR-0005 §5）。
     * 用矩形距离才等于"人走过去有多远"。
     *
     * ## 半空间过滤
     *
     * 玩家背后的墙不参与（正前方半空间内优先）：舷窗应该在玩家视野里，
     * 否则每次都要转头找它。背后没有别的墙时才退回"最近的墙"。
     *
     * ## 准入过滤（缺口 #32）
     *
     * 候选来自 [hostWalls]：门 / 窗语义与倾角超过 45° 的坡面**不参与**选墙
     * （判据在 `room/HostSurfaceRules.kt`，不在这里再写一份）。
     *
     * @param viewerPosition 玩家位置（米，Stage 坐标，原点 = 玩家脚下）
     * @param viewForward 玩家朝向（单位向量，Stage 坐标）。默认 −Z，与 Stage 约定一致
     */
    fun bestWall(
        windowWidth: Float,
        windowHeight: Float,
        sillHeight: Float,
        viewerPosition: Vec3 = Vec3.ZERO,
        viewForward: Vec3 = Vec3(0f, 0f, -1f),
    ): WallPlane? {
        val candidates = hostWalls().filter { it.canHost(windowWidth, windowHeight, sillHeight) }
        if (candidates.isEmpty()) return null

        val inFront =
            candidates.filter { wall ->
                val toWall = wall.clampIntoSurface(viewerPosition).minus(viewerPosition)
                val flatToWall = Vec3(toWall.x, 0f, toWall.z)
                // 视为"在正前方"的判据：水平距离很小（墙就在脚下/贴脸）也算
                flatToWall.length() < FRONT_HALF_SPACE_MIN_DISTANCE_M ||
                    Vec3.dot(flatToWall.normalized(), viewForward.normalized()) > 0f
            }
        val pool = inFront.ifEmpty { candidates }

        // 网格覆盖不足的墙不参与：包在包围盒里但实际是门洞/空档的"假墙"会把窗吸到空气里
        val hostable =
            pool.filter { wall ->
                val halfU = windowWidth / 2f
                val limit = (wall.halfWidth - halfU).coerceAtLeast(0f)
                val u = wall.surfaceU(viewerPosition).coerceIn(-limit, limit)
                val centerV = wall.surfaceVAtHeight(wall.clampedWindowCenterY(windowHeight, sillHeight))
                wall.windowCoverage(u, centerV, halfU, windowHeight / 2f) >= MIN_HOST_COVERAGE
            }
        val finalPool = hostable.ifEmpty { pool }

        // 主判据是"离视野中心多偏"，次判据是距离：
        // 场景是整套房，离玩家最近的墙常在侧后方（实测 70°+），窗装上去就看不见；
        // 先挑朝向最正的墙，再在其中挑最近的，才符合"装到玩家面前那面墙"的语义。
        return finalPool.minWithOrNull(
            compareBy<WallPlane> {
                (facingAngleDegrees(it, viewerPosition, viewForward) / FACING_BUCKET_DEG).toInt()
            }.thenBy { it.distanceToSurface(viewerPosition) }
                // 距离相同（同一堵墙被切成两块）时选大的那面，窗框更不容易压到碎片边界
                .thenByDescending { area(it) }
        )
    }

    /**
     * 船头墙：**面积最大、且朝向玩家**的那面墙（正前方 ±[NOSE_WALL_MAX_FACING_DEG] 内优先）。
     *
     * ## 为什么与 [bestWall] 分开
     *
     * [bestWall] 服务的是"一扇 1.2 × 0.8 m 的小舷窗"：要选离玩家最近的墙，
     * 才能用眼睛验收窗框有没有压在墙皮上（见它的注释）。
     *
     * 船头要的是**一整面墙当风挡**，判据反过来：窗越宽，飞行时窗外的天区越大、
     * 空间感越强。实测模拟器场景里，最近那面墙只有 1.37 × 3.05 m，
     * 最大的那面有 6.05 × 3.21 m —— 宽度差 4.4 倍，做风挡完全是两种观感。
     *
     * ## 过滤条件
     *
     * 1. 墙高 ≥ [minHeightM]：比人眼高还矮的墙当不了风挡；
     * 2. 墙法线朝向玩家（`normal · (玩家 − 墙心) > 0`）：否则从背面看到的是一张空皮；
     * 3. 与玩家视野中心的水平夹角 ≤ [NOSE_WALL_MAX_FACING_DEG]：船头应该在前方，
     *    不能定在玩家背后。都不满足时退回第 1 步的候选集。
     *
     * 候选同样先过 [hostWalls]（门 / 窗 / 坡面不当风挡）。
     *
     * @param viewerPosition 玩家位置（米，Stage 坐标，原点 = 玩家脚下）
     * @param viewForward 玩家朝向（单位向量，Stage 坐标）
     * @param minHeightM 墙高下限（米）
     * @return 船头墙；没有可承载的墙时 null
     */
    fun noseWall(
        viewerPosition: Vec3 = Vec3.ZERO,
        viewForward: Vec3 = Vec3(0f, 0f, -1f),
        minHeightM: Float = MIN_NOSE_WALL_HEIGHT_M,
    ): WallPlane? {
        val tallEnough = hostWalls().filter { it.halfHeight * 2f >= minHeightM }
        if (tallEnough.isEmpty()) return null

        val facingViewer =
            tallEnough.filter {
                Vec3.dot(it.normal.normalized(), it.center.minus(viewerPosition)) < 0f
            }
        val pool = facingViewer.ifEmpty { tallEnough }

        val ahead =
            pool.filter { facingAngleDegrees(it, viewerPosition, viewForward) <= NOSE_WALL_MAX_FACING_DEG }
        return ahead.ifEmpty { pool }.maxByOrNull { area(it) }
    }

    /**
     * 墙面离玩家视野中心的水平夹角（度，0 = 正前方）。
     *
     * 用**墙面离玩家最近的点**算方向，而不是墙心：长墙的墙心可能在侧后方，
     * 但玩家脚边就有一段墙在正前方。
     */
    fun facingAngleDegrees(wall: WallPlane, viewerPosition: Vec3, viewForward: Vec3): Float {
        val toWall = wall.clampIntoSurface(viewerPosition).minus(viewerPosition)
        val flatToWall = Vec3(toWall.x, 0f, toWall.z)
        if (flatToWall.length() < FRONT_HALF_SPACE_MIN_DISTANCE_M) return 0f
        val cosine =
            Vec3.dot(flatToWall.normalized(), viewForward.normalized()).coerceIn(-1f, 1f)
        // acos 是 Double 版本：转一下再转回 Float，避免精度问题（角度只需要 0.1°）
        return Math.toDegrees(kotlin.math.acos(cosine.toDouble())).toFloat()
    }

    /**
     * 伴生对象在这里只是为了给适配层的 `fromSense` / `horizontalSurfacesFromPlanes`
     * 一个扩展接收者。
     *
     * 不写它的话 `RoomScan.Companion.fromSense` 编译期会报 `Unresolved reference 'Companion'`。
     */
    companion object
}

/**
 * 把**共面碎片**合并成整面墙。
 *
 * ## 为什么必须合并
 *
 * `sense` 给出的不是一个房间四面墙，而是**一堆碎片**：实测模拟器 57 个平面里
 * 18 个 `VERTICAL/WALL`，最大一块只有 2.13 × 1.69 m，而且悬在 y ≈ 2.08 —— 单独拿一块
 * 装不下 1.2 × 0.8 m 的舷窗（要求墙从 ≤0.95 m 一直延伸到 ≥1.75 m），
 * 结果 `bestWall` 返回 null，窗只好退成悬浮的。
 *
 * 真机也一样：扫描出的墙面会被家具、门框、视角打断成多块。
 * **不合并就永远装不上窗**，这是方案能不能成立的关键一步，不是优化。
 *
 * ## 合并规则
 *
 * 两个碎片算"同一面墙"需要同时满足：
 *
 * 1. 法线几乎同向：`dot > [NORMAL_DOT_EPSILON]`（约 8° 以内）；
 * 2. 到原点的平面距离接近：`|d₁ − d₂| < [PLANE_DISTANCE_TOLERANCE_M]`。
 *
 * 满足后把两块在平面内投影到 `(u = UP × n, v = UP)` 上，取并集包围盒。
 * 用包围盒而不是多边形并集：舷窗只需判断"1.2 × 0.8 m 放不放得下"，
 * 包围盒会略微高估可用面积，但不会因为凹陷多边形算出奇怪的窗位。
 *
 * 纯几何运算，不写日志：日志由调用它的适配层打（模型层要能在 JVM 单测里直接跑）。
 */
fun RoomScan.merged(): RoomScan {
    if (walls.isEmpty()) return this

    val groups = mutableListOf<MutableList<WallPlane>>()

    for (wall in walls) {
        val target =
            groups.firstOrNull { group ->
                val ref = group.first()
                val samePlane =
                    Vec3.dot(ref.normal, wall.normal) > NORMAL_DOT_EPSILON &&
                        kotlin.math.abs(
                            Vec3.dot(ref.normal, ref.center) - Vec3.dot(wall.normal, wall.center)
                        ) < PLANE_DISTANCE_TOLERANCE_M
                // 同一平面上**不相邻**的碎片不能合并：
                // 一整排墙沿一条直线延伸 13 m 时，中间可能隔着门洞、走廊或另一个房间。
                // 只按平面合并会把它们连成一面 13 m 的假墙，房间尺寸也被撑大。
                samePlane && ((ref.rejection() == null) == (wall.rejection() == null)) &&
                    group.isAdjacentTo(wall, ref.normal)
            }
        if (target != null) target += wall else groups += mutableListOf(wall)
    }

    val merged =
        groups.map { group ->
            val normal = group.first().normal.normalized()
            val right = Vec3.cross(Vec3.UP, normal).normalized()
            val surfaceUp = Vec3.cross(normal, right).normalized()
            // 平面方程 n·p = d，同组内 d 视为相同，取均值避免浮点抖动
            val d = group.map { Vec3.dot(normal, it.center) }.average().toFloat()

            var uMin = Float.MAX_VALUE
            var uMax = -Float.MAX_VALUE
            var vMin = Float.MAX_VALUE
            var vMax = -Float.MAX_VALUE
            group.forEach { w ->
                val u = Vec3.dot(right, w.center)
                val v = Vec3.dot(surfaceUp, w.center)
                uMin = minOf(uMin, u - w.halfWidth)
                uMax = maxOf(uMax, u + w.halfWidth)
                vMin = minOf(vMin, v - w.halfHeight)
                vMax = maxOf(vMax, v + w.halfHeight)
            }

            val center =
                normal.times(d)
                    .plus(right.times((uMin + uMax) / 2f))
                    .plus(surfaceUp.times((vMin + vMax) / 2f))

            val mergedU = (uMin + uMax) / 2f
            val mergedV = (vMin + vMax) / 2f

            WallPlane(
                center = center,
                normal = normal,
                halfWidth = (uMax - uMin) / 2f,
                halfHeight = (vMax - vMin) / 2f,
                // 合并后的语义取**面积最大的那块碎片**的语义（缺口 #32）：
                // 门窗与合格墙面在分组阶段已分开，不混用支撑点。
                semantics =
                    group.maxByOrNull { it.halfWidth * it.halfHeight }?.semantics
                        ?: group.first().semantics,
                supportPoints = group.flatMap { it.supportPoints },
                // 补丁从各自的墙坐标系搬到合并后的坐标系：同组的 right/surfaceUp 相同，
                // 只差一个平移量（各墙中心 vs 合并中心）
                patches =
                    group.flatMap { w ->
                        val wallU = Vec3.dot(right, w.center)
                        val wallV = Vec3.dot(surfaceUp, w.center)
                        w.patches.map { patch ->
                            WallPatch(
                                minU = wallU + patch.minU - mergedU,
                                maxU = wallU + patch.maxU - mergedU,
                                minV = wallV + patch.minV - mergedV,
                                maxV = wallV + patch.maxV - mergedV,
                            )
                        }
                    },
            )
        }

    return copy(walls = merged)
}

/**
 * 一组碎片里是否已经有和 [candidate] **投影区间相邻**的碎片。
 *
 * 判据是"u 区间有重叠（或间隙 < [MERGE_GAP_TOLERANCE_M]）且 v 区间也一样"。
 * 用矩形相交的放宽版本：允许 0.5 m 间隙，是因为真实墙面常被家具、门框打断成几块，
 * 但不会被打断到隔着一个房间。
 */
private fun List<WallPlane>.isAdjacentTo(candidate: WallPlane, normal: Vec3): Boolean {
    val right = Vec3.cross(Vec3.UP, normal).normalized()
    val candidateU = Vec3.dot(right, candidate.center)

    return any { existing ->
        val existingU = Vec3.dot(right, existing.center)
        val uGap =
            maxOf(
                existingU - existing.halfWidth - (candidateU + candidate.halfWidth),
                candidateU - candidate.halfWidth - (existingU + existing.halfWidth),
            )
        val vGap =
            maxOf(
                (existing.center.y - existing.halfHeight) -
                    (candidate.center.y + candidate.halfHeight),
                (candidate.center.y - candidate.halfHeight) -
                    (existing.center.y + existing.halfHeight),
            )
        uGap <= MERGE_GAP_TOLERANCE_M && vGap <= MERGE_GAP_TOLERANCE_M
    }
}

/** 判定"同一面墙"的法线阈值：`dot > 0.99` ≈ 8° 以内。 */
private const val NORMAL_DOT_EPSILON = 0.99f

/** 判定"同一面墙"的平面距离容差（米）。家具/门框造成的碎片一般差不了这么远。 */
private const val PLANE_DISTANCE_TOLERANCE_M = 0.2f

/** 选墙时"也算在正前方"的水平距离阈值（米）：墙贴到脚下时方向没有意义。 */
private const val FRONT_HALF_SPACE_MIN_DISTANCE_M = 0.6f

/**
 * 朝向比较的量化粒度（度）。
 *
 * 5°：同一面墙的不同碎片、或两面几乎对称的墙会被算成同一档，再由距离决定；
 * 不量化的话两个几乎相同的角度会因为浮点抖动随机胜出，窗位每次启动都不一样。
 */
private const val FACING_BUCKET_DEG = 5f

/**
 * 船头墙（整墙风挡）要求的最低墙高（米）。
 *
 * 1.8 m：人眼高 1.6 m，再留 20 cm 让风挡上下沿都在视野之外；
 * 比这矮的墙装上整墙窗会变成"一条缝"，不如不装。
 */
private const val MIN_NOSE_WALL_HEIGHT_M = 1.8f

/**
 * 船头墙允许偏离玩家视野中心的水平夹角（度）。
 *
 * 75°：留给"最大那面墙在斜前方"的真实房间（实测模拟器里是 51°）；
 * 再放宽就会把侧墙甚至背后的墙选成船头，一转头才发现舷窗在身后。
 */
private const val NOSE_WALL_MAX_FACING_DEG = 75f

/**
 * 一面墙要能被选为"宿主"的最低网格覆盖率。
 *
 * 0.5 意味着窗框至少一半面积压在真实墙皮上；再低就是"贴着空气装窗"。
 * 达不到时退回纯距离排序（否则真机上墙少时会一个都选不出来）。
 */
private const val MIN_HOST_COVERAGE = 0.5f

/** 合并碎片时允许的投影间隙（米）：墙角 / 家具打断留下的缝不能被当成"另一面墙"。 */
private const val MERGE_GAP_TOLERANCE_M = 0.5f

/** 供调试打印用：一面墙的一行摘要（位置、法线、尺寸）。 */
fun WallPlane.describe(): String =
    "wall@${center.x.round2()},${center.y.round2()},${center.z.round2()} " +
        "n=${normal.normalized().describe()} " +
        "${semantics} ${(halfWidth * 2f).round2()}x${(halfHeight * 2f).round2()} m"

/** 供调试打印用：一块水平承载面的一行摘要（尺寸是面内宽 × 面内高）。 */
fun HorizontalSurface.describe(): String =
    "${kind.name.lowercase()}@${center.x.round2()},${center.y.round2()},${center.z.round2()} " +
        "n=${normal.describe()} $semantics " +
        "${(halfWidth * 2f).round2()}x${(halfHeight * 2f).round2()} m"

/** 日志保留两位小数。 */
private fun Float.round2(): String = String.format("%.2f", this)
