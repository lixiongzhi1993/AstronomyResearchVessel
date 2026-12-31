package com.spacetraveler.porthole

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.StarDustStreak
import com.spacetraveler.platform.perfTrace
import kotlin.math.sqrt

/**
 * 把一批星尘光条烘成一个 mesh（**一次 draw call**）。
 *
 * ## 调用频率：40 Hz（逐粒子方向必须重烘）
 *
 * 每颗粒子的拖尾方向都不同（`v_rel = −(v + ω × p)`），只能烘进顶点。
 * 代价由粒子数控制：`StarDustField` 用 160 颗 × 4 顶点 = **640 顶点**，
 * 一次 `replaceWithMeshModel` 约 6–8 ms（KB §7.4.1 的 ≈11.5 ms/1000 顶点）。
 *
 * **不能**把粒子数拉到 1400：5600 顶点实测 53–64 ms，星尘会"周期性一阵一阵"（BUG-0032）。
 * 那是粒子数选错了，不是"逐粒子方向"这条路错了。
 *
 * ## 四条为什么这么画
 *
 * 1. **光条朝向场心**：四边形法线指向原点（场心 ≈ 飞船锚点 ≈ 玩家），
 *    从房间里任何角度看都是正面。
 * 2. **宽度按距离等比**：宽度 = 距离 × [STREAK_HALF_ANGLE_RAD]，所以远近的光条
 *    在屏幕上的**角宽度一致**（否则近处的会变成一条粗带、远处的细到看不见）。
 *    1 m 量级的光条两端距离差很大，所以两端**各自**算宽度（梯形）。
 * 3. **头亮尾暗**：端部渐变由顶点色承担，横跨宽度由 `sharedStarDustStreakTexture()`
 *    的软边承担 —— 两者合起来才是一个"发光点被拉长"，而不是一根生硬的棍子。
 * 4. **加法混合**：与星点层一致，尘埃之间叠在一起会更亮，不会互相遮挡。
 *
 * @param streaks 光条列表；每一项都会生成 4 顶点 / 2 三角形
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createStarDustMeshModel(streaks: List<StarDustStreak>): MeshModel {
    val positions = ArrayList<Vector3>(streaks.size * 4)
    val normals = ArrayList<Vector3>(streaks.size * 4)
    val colors = ArrayList<Color4>(streaks.size * 4)
    val uvs = ArrayList<Vector2>(streaks.size * 4)

    // 每帧上千个临时对象里最没意义的两类：常量方向的 `Vector3` 与按强度重复的 `Color4`。
    // 强度在一整段飞行里只随杆位变几次，所以这里按"强度变了才重建"缓存（BUG-0065 §17）。
    var cachedIntensity = Float.NaN
    var cachedHeadColor = HEAD_COLOR_FALLBACK
    var cachedTailColor = TAIL_COLOR_FALLBACK

    streaks.forEach { streak ->
        val head = Vector3(streak.head.x, streak.head.y, streak.head.z)
        val tail = Vector3(streak.tail.x, streak.tail.y, streak.tail.z)
        val axis = tail.minusVector(head)
        // 退化线段（头尾重合）不画：三角形面积为零，还会让后面的叉积除零
        if (axis.lengthSquare() < DEGENERATE_SQUARED_M) return@forEach

        val axisUnit = axis.normalizeOrZero()
        if (axisUnit.lengthSquare() < 0.5f) return@forEach

        // 朝向窗心的方向：宽度方向必须与它垂直，否则从正面看拖尾会缩成一条线
        val radial = head.normalizeOrZero()
        val viewDirection = if (radial.lengthSquare() < 0.5f) FALLBACK_VIEW_DIRECTION else radial

        var side = axisUnit.crossWith(viewDirection)
        if (side.lengthSquare() < DEGENERATE_SQUARED_M) {
            // 拖尾正好沿视线方向（正对窗心飞出去）：任取一条垂直轴，保证能画出来
            side = axisUnit.crossWith(Vector3(0f, 1f, 0f))
            if (side.lengthSquare() < DEGENERATE_SQUARED_M) {
                side = axisUnit.crossWith(Vector3(1f, 0f, 0f))
            }
        }
        val sideUnit = side.normalizeOrZero()
        if (sideUnit.lengthSquare() < 0.5f) return@forEach

        // 角宽度恒定：远的拖尾物理上更宽，屏幕上一样粗。
        // 1.2 m 的光条两端到原点距离可能差 20% 以上，所以两端**各自**算宽度（梯形），
        // 否则近端会明显变细，光条读起来像一根被削尖的针。
        val tailHalfWidth =
            (tail.lengthOf() * STREAK_HALF_ANGLE_RAD).coerceAtLeast(MIN_HALF_WIDTH_M)
        val headHalfWidth =
            (head.lengthOf() * STREAK_HALF_ANGLE_RAD).coerceAtLeast(MIN_HALF_WIDTH_M)
        val tailOffset = sideUnit.times(tailHalfWidth)
        val headOffset = sideUnit.times(headHalfWidth)

        positions += tail.plus(tailOffset)
        positions += head.plus(headOffset)
        positions += head.minusVector(headOffset)
        positions += tail.minusVector(tailOffset)

        val normal = viewDirection.times(-1f)
        if (streak.intensity != cachedIntensity) {
            cachedIntensity = streak.intensity
            cachedHeadColor = Color4(streak.intensity, streak.intensity, streak.intensity, 1f)
            val tailBrightness = streak.intensity * TAIL_BRIGHTNESS_RATIO
            cachedTailColor = Color4(tailBrightness, tailBrightness, tailBrightness, 1f)
        }
        val headColor = cachedHeadColor
        val tailColor = cachedTailColor
        // 顶点顺序：0 尾+、1 头+、2 头−、3 尾−
        normals += normal
        normals += normal
        normals += normal
        normals += normal
        colors += tailColor
        colors += headColor
        colors += headColor
        colors += tailColor

        // u 沿拖尾（0 = 尾，1 = 头），v 横跨宽度。贴图沿 u 恒定、沿 v 软边，
        // 所以"头亮尾暗"完全由顶点色决定。
        // 这四个 UV 是**常量**：复用同一批实例，不每帧为每条光条再造 4 个 `Vector2`
        // （572 顶点 = 每帧 572 次分配，是 `ST/starDustModel` 的主要垃圾来源）。
        uvs += STREAK_UV_TAIL_PLUS
        uvs += STREAK_UV_HEAD_PLUS
        uvs += STREAK_UV_HEAD_MINUS
        uvs += STREAK_UV_TAIL_MINUS
    }

    // 索引只取决于"实际画了几条"（退化光条会被跳过），与顶点位置无关 ⇒ 按条数缓存。
    // 条数在整场里几乎不变（每窗恒定 160 条），所以这里通常只算一次。
    return MeshModel(
        positions = positions,
        triangleIndices = starDustIndicesFor(positions.size / VERTICES_PER_STREAK),
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/**
 * 每帧要传的顶点数：**一次都不该改**。
 *
 * 它决定 [starDustIndicesFor] 的缓存键，也决定 §16 里 `Upload` 的平台单价
 * （≈11.5 ms / 1000 顶点）。改了它等于改了星尘的物理密度上限，不是纯性能参数。
 */
private const val VERTICES_PER_STREAK = 4

/** 光条端点正好落在窗心（径向零向量）时的兜底视线方向：朝窗里看。 */
private val FALLBACK_VIEW_DIRECTION = Vector3(0f, 0f, -1f)

/**
 * 强度缓存的两个初值。
 *
 * 第一次循环 `streak.intensity != NaN` 恒成立、必然重建，所以这两个值只是让
 * `cachedHeadColor / cachedTailColor` 有非空初值；取值本身不会被用上。
 */
private val HEAD_COLOR_FALLBACK = Color4(1f, 1f, 1f, 1f)
private val TAIL_COLOR_FALLBACK =
    Color4(TAIL_BRIGHTNESS_RATIO, TAIL_BRIGHTNESS_RATIO, TAIL_BRIGHTNESS_RATIO, 1f)

/** 拖尾四个角的常量 UV（顺序 = 尾+ / 头+ / 头− / 尾−），全局共用一份。 */
private val STREAK_UV_TAIL_PLUS = Vector2(0f, 0f)
private val STREAK_UV_HEAD_PLUS = Vector2(1f, 0f)
private val STREAK_UV_HEAD_MINUS = Vector2(1f, 1f)
private val STREAK_UV_TAIL_MINUS = Vector2(0f, 1f)

/**
 * 按"四边形个数"缓存的三角形索引。
 *
 * ## 为什么可以跨帧复用同一个 `List`
 *
 * 索引只与四边形**个数**有关（每格固定 `0,1,2, 0,2,3` 的偏移），内容一旦算出来就不再变，
 * 所以平台即使持有引用也读不到不同的值。只在 UI 帧线程调用，不需要加锁。
 *
 * 省掉的是每帧 6 × 条数 ≈ 858 次 `Int` 装箱 + `ArrayList` 扩容。
 */
private val starDustIndexCache = HashMap<Int, List<Int>>()

private fun starDustIndicesFor(quadCount: Int): List<Int> =
    starDustIndexCache.getOrPut(quadCount) {
        ArrayList<Int>(quadCount * 6).apply {
            for (quad in 0 until quadCount) {
                val base = quad * VERTICES_PER_STREAK
                add(base)
                add(base + 1)
                add(base + 2)
                add(base)
                add(base + 2)
                add(base + 3)
            }
        }
    }

/**
 * 星尘网格的包围盒：**按这一批光条的实际范围现算**（窗面局部坐标，米）。
 *
 * ## 为什么不能再写死一个常量
 *
 * 包围盒就是渲染侧"这块几何可能出现在哪"的唯一声明，**偏小 = 画面里凭空少一块**。
 * 本项目已经因为写死包围盒撞过两次：
 *
 * 1. BUG-0032 根因 C：体积从"窗前厚片"改成"锚点周围大球"，盒子没跟着改；
 * 2. BUG-0042：视锥改成"眼→孔径张开"之后，斜视时头部被推到 25 m 外，
 *    盒子还停在 `(5.0, 3.4, 5.6)`，**40 条里 40 条在盒外**，窗内一片空白。
 *
 * 两次的形态不同、机制相同。所以这里不再允许外部指定一个"够用的半跨"：
 * 盒子必须由**用来建网格的同一批顶点**算出来，结构上不可能对不上。
 *
 * ## 外扩多少
 *
 * 光条不是零宽三角形：半宽 = 到窗心距离 × [STREAK_HALF_ANGLE_RAD]（另有 1.5 mm 下限）。
 * 默认天球 10 m 时最远光条约 8.5 m，半宽 ≈ 0.023 m；再留 [STAR_DUST_BOUNDS_PADDING_M]
 * 的吸收余量（几何算的是线段轴心，顶点还要再往外扩一圈）。
 *
 * @param streaks 这一帧要烘的光条（窗面局部坐标，米）
 * @return 覆盖全部头 / 尾端点的轴对齐盒；空列表时给 [STAR_DUST_BOUNDS_MIN_HALF_M] 的小盒
 */
fun starDustBoundingBox(streaks: List<StarDustStreak>): BoundingBox {
    if (streaks.isEmpty()) {
        val tiny = STAR_DUST_BOUNDS_MIN_HALF_M
        return BoundingBox(Vector3.ZERO, Vector3(tiny, tiny, tiny))
    }
    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var minZ = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var maxZ = -Float.MAX_VALUE
    fun include(x: Float, y: Float, z: Float) {
        if (x < minX) minX = x
        if (y < minY) minY = y
        if (z < minZ) minZ = z
        if (x > maxX) maxX = x
        if (y > maxY) maxY = y
        if (z > maxZ) maxZ = z
    }
    streaks.forEach { streak ->
        include(streak.head.x, streak.head.y, streak.head.z)
        include(streak.tail.x, streak.tail.y, streak.tail.z)
    }
    val halfX = ((maxX - minX) * 0.5f + STAR_DUST_BOUNDS_PADDING_M).coerceAtLeast(STAR_DUST_BOUNDS_MIN_HALF_M)
    val halfY = ((maxY - minY) * 0.5f + STAR_DUST_BOUNDS_PADDING_M).coerceAtLeast(STAR_DUST_BOUNDS_MIN_HALF_M)
    val halfZ = ((maxZ - minZ) * 0.5f + STAR_DUST_BOUNDS_PADDING_M).coerceAtLeast(STAR_DUST_BOUNDS_MIN_HALF_M)
    return BoundingBox(
        Vector3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f),
        Vector3(halfX, halfY, halfZ),
    )
}

/**
 * 建星尘网格（**每扇窗只建一次**，之后用 [replaceStarDustMesh] 原地换）。
 *
 * @param streaks 初始拖尾列表（窗面局部坐标，米）
 * @param name 网格名（调试用）
 */
fun createStarDustMesh(
    streaks: List<StarDustStreak>,
    name: String = "StarDust",
): MeshResource {
    val model = createStarDustMeshModel(streaks)
    val bounds = starDustBoundingBox(streaks)
    // 排查探针：数据层"40 条"与网格里"多少个三角形"是两件事，退化线段会被静默跳过
    android.util.Log.i(
        "StarDustMesh",
        "STAR-DUST-MESH: 光条=${streaks.size} 顶点=${model.positions.size} " +
            "索引=${model.triangleIndices.size}",
    )
    return MeshResource.createWithMeshModel(model, bounds, name)
}

/**
 * 原地替换星尘顶点（30 Hz 重烘时调，**别重新 `create`**）。
 *
 * 包围盒每次按新顶点现算（理由见 [starDustBoundingBox]）：粒子会随眼位与速度跑到
 * 完全不同的地方，盒子跟着走才叫"声明了实际范围"。
 *
 * @return true = 已替换；false = 失败（调用方保留上一帧的几何即可，画面只是"卡一拍"）
 */
fun replaceStarDustMesh(
    mesh: MeshResource,
    streaks: List<StarDustStreak>,
    bounds: BoundingBox? = null,
): Boolean =
    runCatching {
            // 拆两段：`createStarDustMeshModel` 是纯 Kotlin（640 顶点几毫秒），
            // `replaceWithMeshModel` 才是平台替换。不拆开的话 74 ms 的峰值无法归因
            // （BUG-0065 §16）—— 也分不清"顶点太多"和"包围盒每帧都在变"。
            val model = perfTrace("ST/starDustModel") { createStarDustMeshModel(streaks) }
            val box = bounds ?: perfTrace("ST/starDustBounds") { starDustBoundingBox(streaks) }
            perfTrace("ST/starDustUpload") { mesh.replaceWithMeshModel(model, box) }
        }
        .getOrDefault(false)

/**
 * 让星尘网格的包围盒在连续帧之间**保持稳定**（BUG-0065 §16）。
 *
 * ## 为什么不能每帧按实际光条现算
 *
 * 观测：143 条 / 572 顶点的星尘网格，`replaceWithMeshModel` 实测 **24–74 ms**，
 * 而同一平台对 1536–2304 顶点的轨道线只收 14–21 ms —— 单价差 4–7 倍。
 * 两者唯一的输入差异是**包围盒的稳定性**：轨道线的盒子由固定半径算出、从不变化；
 * 星尘的盒子每帧跟着粒子位置微动，`halfExtent` 一直在 `0.083 → 0.084 → 0.082` 之间跳。
 *
 * ## 稳定化的规则：量化到粗网格，而不是"只放大"
 *
 * 1. 中心各轴 `round(center / GRID) * GRID`；
 * 2. 半跨各轴 `ceil(need / GRID) * GRID`（`need` = 该轴实际范围到量化中心的距离）；
 * 3. 盒子必须包含全部光条 —— 只靠 `ceil` 保证，不做"复用上一帧"。
 *
 * 选"无状态量化"而不是"缓存 + 只放大"，是因为光条**沿视线持续流动**：
 * 只放大会让盒子随航程单调膨胀，几百帧后变成几十米，剔除与剔除包围盒的意义都没了。
 * 量化则是周期性的：粒子在同一个格子内无论怎么动，输出的三个分量完全相同。
 *
 * 代价：盒子比实际范围最多大 [BOUNDS_QUANTUM_M]（半跨）与半格（中心）。0.5 m 在
 * 10 m 天球半径上占 5%，只影响几何剔除的宽严，不影响画面。
 *
 * @param streaks 本帧的光条（窗面局部坐标，米）
 * @return 覆盖全部头 / 尾端点、且分量落在网格上的盒子
 */
fun stableStarDustBounds(streaks: List<StarDustStreak>): BoundingBox {
    if (streaks.isEmpty()) {
        val tiny = STAR_DUST_BOUNDS_MIN_HALF_M
        return BoundingBox(Vector3.ZERO, Vector3(tiny, tiny, tiny))
    }
    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var minZ = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var maxZ = -Float.MAX_VALUE
    fun include(x: Float, y: Float, z: Float) {
        if (x < minX) minX = x
        if (y < minY) minY = y
        if (z < minZ) minZ = z
        if (x > maxX) maxX = x
        if (y > maxY) maxY = y
        if (z > maxZ) maxZ = z
    }
    streaks.forEach { streak ->
        include(streak.head.x, streak.head.y, streak.head.z)
        include(streak.tail.x, streak.tail.y, streak.tail.z)
    }
    val centerX = quantizeCenter((minX + maxX) * 0.5f)
    val centerY = quantizeCenter((minY + maxY) * 0.5f)
    val centerZ = quantizeCenter((minZ + maxZ) * 0.5f)
    // 半跨要包住到量化中心的**两侧**最大距离，再加一点吸收 float 往返的余量
    val halfX = quantizeHalf(reach(minX, maxX, centerX))
    val halfY = quantizeHalf(reach(minY, maxY, centerY))
    val halfZ = quantizeHalf(reach(minZ, maxZ, centerZ))
    return BoundingBox(Vector3(centerX, centerY, centerZ), Vector3(halfX, halfY, halfZ))
}

/**
 * 连续飞行时，粒子反复跨过 0.5 m 的网格边界。只要上次提交的盒子仍完整覆盖
 * 本帧所需的盒子，就可以原地写顶点。任一面多包超过三格时也重装，避免从
 * 整墙窗缩到小窗后一直保留过大的剔除范围。扩展基于本帧需求，不逐帧累加。
 */
internal fun starDustUploadBounds(required: BoundingBox, installed: BoundingBox?): BoundingBox {
    val center = required.center
    val half = required.halfExtent
    if (installed != null) {
        val oldCenter = installed.center
        val oldHalf = installed.halfExtent
        fun covers(delta: Float, extra: Float): Boolean {
            val offset = kotlin.math.abs(delta)
            return extra >= offset && extra + offset <= 3f * BOUNDS_QUANTUM_M
        }
        if (covers(center.x - oldCenter.x, oldHalf.x - half.x) &&
            covers(center.y - oldCenter.y, oldHalf.y - half.y) &&
            covers(center.z - oldCenter.z, oldHalf.z - half.z)
        ) return installed
    }
    return BoundingBox(
        center,
        Vector3(half.x + BOUNDS_QUANTUM_M, half.y + BOUNDS_QUANTUM_M, half.z + BOUNDS_QUANTUM_M),
    )
}

/**
 * 包围盒量化步长（米）。
 *
 * 0.5 m 的选法：星尘网格在 10 m 天球半径上（最远光条约 8.5 m），0.5 m ≈ 5%，
 * 盒子多包一点只影响剔除宽严；而光条最短的半跨也有几米，0.5 m 量化不会把盒子
 * 量化成比光条还小。**调小**会让"稳定"失效（粒子几帧就跨格），**调大**会让盒子
 * 过松、剔除失去意义 —— 别随手改，改了要重测 `ST/starDustUpload`。
 */
private const val BOUNDS_QUANTUM_M = 0.5f

/** 把盒子中心对齐到 [BOUNDS_QUANTUM_M] 网格（就近取整，不会累积偏移）。 */
private fun quantizeCenter(value: Float): Float =
    kotlin.math.round(value / BOUNDS_QUANTUM_M) * BOUNDS_QUANTUM_M

/** 该轴实际范围到量化中心的最远距离。 */
private fun reach(
    minValue: Float,
    maxValue: Float,
    centerValue: Float,
): Float = maxOf(kotlin.math.abs(minValue - centerValue), kotlin.math.abs(maxValue - centerValue))

/**
 * 把半跨向上取整到 [BOUNDS_QUANTUM_M] 网格，并保证不小于最小值（否则退化成点）。
 *
 * 小于等于最小半跨时**直接返回最小值、不进网格**：量化在 0 附近不连续
 * （`0 → 0.5`），单点光条会在两帧之间来回跳 0.5 m。实际星尘半跨是几米、走不到这一支，
 * 但模拟器里"只剩一条光条"的场景能踩到。
 */
private fun quantizeHalf(value: Float): Float {
    if (value <= STAR_DUST_BOUNDS_MIN_HALF_M) return STAR_DUST_BOUNDS_MIN_HALF_M
    return kotlin.math.ceil(value / BOUNDS_QUANTUM_M) * BOUNDS_QUANTUM_M
}

/**
 * 包围盒外扩余量（米）。
 *
 * 0.08：覆盖最远光条的半宽（≈0.023 m）与浮点误差之和仍有余量。
 * 只需要"不缺一块"，多一点只会少剔除一点几何。
 */
private const val STAR_DUST_BOUNDS_PADDING_M = 0.08f

/**
 * 包围盒各轴的最小半跨（米）。
 *
 * 1 cm：极短拖尾（亚光速 1 档只有星点，长度 3 cm）会让某一轴几乎退化，
 * 零厚度的盒子会让剔除与拾取都算出退化结果。这个值只是数值保护。
 */
private const val STAR_DUST_BOUNDS_MIN_HALF_M = 0.01f

/** 拖尾的屏幕角半宽（弧度）。0.0026 ≈ 0.15°，全宽 0.30° ≈ 整墙视场下 7 屏幕像素。 */
private const val STREAK_HALF_ANGLE_RAD = 0.0026f

/**
 * 物理半宽下限（米）。
 *
 * 1.5 mm：让最近处的拖尾仍然有可光栅化的宽度（低于 1 屏幕像素会被漏掉）。
 */
private const val MIN_HALF_WIDTH_M = 0.0015f

/** 尾端亮度相对头端的比例：0.18 让拖尾像"被拉长的光点"，而不是一根均匀的棍子。 */
private const val TAIL_BRIGHTNESS_RATIO = 0.18f

/** 退化判定（米²）：1e-10 ≈ 0.00001 m 的线段长度平方，只有数值噪声会落在这里。 */
private const val DEGENERATE_SQUARED_M = 1e-10f

/** 自带的三维叉乘：SDK `Vector3` 的静态 `cross` 绑定形式不清楚，不用它。 */
private fun Vector3.crossWith(other: Vector3): Vector3 =
    Vector3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )

/** 逐分量相减。`Vector3` 是否绑定 `minus` 不确定，这里自己算，避免依赖未核对的运算符。 */
private fun Vector3.minusVector(other: Vector3): Vector3 = Vector3(x - other.x, y - other.y, z - other.z)

/** 长度平方（少一次开方）。 */
private fun Vector3.lengthSquare(): Float = x * x + y * y + z * z

/** 长度。 */
private fun Vector3.lengthOf(): Float = sqrt(lengthSquare())

/**
 * 单位化；**零向量返回零向量**而不是抛异常。
 *
 * SDK 的 `normalize()` 在零向量上会抛 `IllegalArgumentException`，
 * 而这里"宽度方向算成零"只该导致这一帧少画一根拖尾，不该让渲染循环崩掉。
 */
private fun Vector3.normalizeOrZero(): Vector3 {
    val length = lengthOf()
    return if (length < 1e-6f || !length.isFinite()) Vector3.ZERO else Vector3(x / length, y / length, z / length)
}