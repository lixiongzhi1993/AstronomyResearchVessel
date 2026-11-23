package com.spacetraveler.surface

/**
 * 地形自阴影的**地平线图**（horizon map）：烘焙、编码与查询，全部是纯函数。
 *
 * ## 它解决什么
 *
 * 地形要自己挡太阳就得知道"朝太阳方向看出去，有没有更高的地形"。逐个像素去扫地形
 * 是不可能的（每像素 16 步 × 4.5 M 像素），所以把最贵的那一步——**求最大仰角**——
 * 挪到 CPU 上、每 512 m 位移才做一次，结果存成一张图让片元查两次。
 *
 * 算法来源：**Horizon Mapping**（Nelson Max, 1988），公开文献，就地实现
 * （见 `algorithm-provenance.mdc` 第 1 档）。单条扫描线的求解用**上凸包单调栈**，
 * 与"逐纹素暴力扫全部远端"在算法上等价——这条等价性由 `HorizonMapTest` 直接锁住。
 *
 * ## 为什么存"仰角"而不是"高度"
 *
 * | | 存高度 | 存仰角（本实现） |
 * | --- | --- | --- |
 * | 8 bit 精度 | 6 km 振幅下 23 m（远处约 1.3°） | 0.353°/级 |
 * | 双线性插值 | 要拆高低字节，两字节各自插值会在**进位处**出 ~1 m 条带 | 仰角场本身连续，硬件双线性即可 |
 * | 片元成本 | 沿太阳方位扫 16 步 | 取 2 次 + 插值 + 比较 |
 *
 * 设计与验收判据见 [`docs/design/terrain-horizon-shadow.md`]（§2 格式 / §7 判据）。
 *
 * ## 坐标系与量纲（踩错一次要查一天）
 *
 * - 栅格是**当地切平面**：列方向 `+x` = 东，行方向 `+y` = 北，原点在图中点。
 * - 高度 `heightsM` 单位**米**，是相对同一基准（海平面）的高程，**不是**半径。
 * - 仰角单位**度**，范围 `[0, 90]`；0 表示"没有遮挡"，这同时是"贴图取不到"的语义。
 * - 曲线（地球曲率）**不计**：4 km 半跨下落差 `L²/(2R)` = 1.26 m，比一个纹素（8 m）小一个量级。
 */
object HorizonMap {

    /** 栅格边长（纹素数）。512 × 8 m = 4096 m 正好等于 [SPAN_M]。 */
    const val RESOLUTION = 512

    /** 覆盖**半径**（米）。取 2048 而不是 1948：要覆盖地形绘制半径（1.5 × 最外环块边）并留 100 m 余量。 */
    const val HALF_SPAN_M = 2048.0

    /** 全跨（米）= 8192？不，= 2 × [HALF_SPAN_M] = 4096。 */
    const val SPAN_M = 2.0 * HALF_SPAN_M

    /**
     * 一个纹素覆盖的地表边长（米）= [SPAN_M] / [RESOLUTION] = 8.0。
     *
     * 由跨度除出来而不是另写一个 8.0：改分辨率时自动跟随，`HorizonMapTest` 还锁了"必须整除"。
     */
    const val CELL_M = SPAN_M / RESOLUTION

    /** 方位数。8 = 4 轴 + 4 对角，恰好每条扫描线都能用一个整数步进走完（见 [bake]）。 */
    const val AZIMUTH_COUNT = 8

    /** 每两个相邻方位的夹角（度）。 */
    const val AZIMUTH_STEP_DEG = 360.0 / AZIMUTH_COUNT

    /** 仰角编码上限（度）。地形不能低于自己，所以仰角恒 ≥ 0；90 是竖直墙的上限。 */
    const val MAX_ELEVATION_DEG = 90.0

    /** 一张贴图装 3 个方位（R/G/B）。**不装 alpha**，原因见 [packArgb]。 */
    const val AZIMUTHS_PER_TEXTURE = 3

    /** 贴图张数 = ⌈8 / 3⌉ = 3（第三张只用 R/G，B 填 0）。 */
    const val TEXTURE_COUNT =
        (AZIMUTH_COUNT + AZIMUTHS_PER_TEXTURE - 1) / AZIMUTHS_PER_TEXTURE

    /**
     * 玩家水平位移超过它才重烘（米）。
     *
     * 取全跨的 1/8 = 512 m：位移这么大时边缘的地形已经换了 1/8 个视距，
     * 旧图里"挡住太阳的山"可能已经走到脚下，阴影会明显对不上。
     */
    const val REGRID_DISPLACEMENT_M = SPAN_M / 8.0

    /**
     * 阴影项的软边半宽（度）。
     *
     * 太阳角半径约 0.27°，加一级量化 0.353°、再加一次双线性平滑，1.0° 是
     * "看不出硬边、也不糊掉山影"的下限。调大只会让山影变模糊，不会更正确。
     */
    const val SOFT_EDGE_DEG = 1.0

    /**
     * 八个方位的单位方向（切平面 2D，`x` = 东、`y` = 北），顺序 = 方位 0/45/…/315。
     *
     * 放在这里当"唯一真源"：烘焙的下标顺序与着色器取通道的顺序必须一致，
     * 两边都按这个数组解释，错一个方位就会得到镜像的阴影。
     */
    private val AZIMUTH_OFFSETS: Array<IntArray> =
        arrayOf(
            intArrayOf(1, 0), // 0°   东
            intArrayOf(1, 1), // 45°  东北
            intArrayOf(0, 1), // 90°  北
            intArrayOf(-1, 1), // 135° 西北
            intArrayOf(-1, 0), // 180° 西
            intArrayOf(-1, -1), // 225° 西南
            intArrayOf(0, -1), // 270° 南
            intArrayOf(1, -1), // 315° 东南
        )

    /**
     * 烘焙一张地平线图。
     *
     * @param heightsM 高程栅格，长度必须是 `resolution × resolution`，行优先（`index = y × resolution + x`），
     *   单位米，相对海平面
     * @param resolution 边长（纹素数）；测试用小值，产品用 [RESOLUTION]
     * @param cellM 一个纹素的边长（米）；测试用 1.0 便于手算
     * @param seaFloorM 高程下限（米）。海面是平的，不制造高于 0° 的仰角；
     *   传 `-Infinity` 表示不钳制。传 `SurfaceTerrain.seaLevelMeters` 即为产品行为
     * @return `resolution × resolution × 8` 字节，**方位优先**（`az × n² + texel`），
     *   每字节 = 该纹素朝该方位看出去的最大仰角（[encodeElevationDeg] 的编码）
     */
    fun bake(
        heightsM: FloatArray,
        resolution: Int = RESOLUTION,
        cellM: Double = CELL_M,
        seaFloorM: Float = Float.NEGATIVE_INFINITY,
    ): ByteArray {
        require(resolution >= 2) { "分辨率至少 2，收到 $resolution" }
        require(heightsM.size == resolution * resolution) {
            "高程栅格长度 ${heightsM.size} ≠ $resolution × $resolution"
        }
        val out = ByteArray(resolution * resolution * AZIMUTH_COUNT)
        // 每条扫描线的遍历缓冲 + 单调栈，逐线复用（避免 4096 次小数组分配）
        val line = IntArray(resolution)
        val stackSlot = IntArray(resolution)
        val stackHeight = FloatArray(resolution)
        val azimuthStride = resolution * resolution

        for (azimuth in 0 until AZIMUTH_COUNT) {
            val offset = AZIMUTH_OFFSETS[azimuth]
            // 对角扫描的步长是轴扫描的 √2 倍，用同一个"距离"量纲才不会把山算矮
            val stepM = if (offset[0] != 0 && offset[1] != 0) cellM * SQRT_2 else cellM
            val outOffset = azimuth * azimuthStride
            forEachScanline(resolution, offset[0], offset[1], line) { count ->
                processScanline(
                    lineTexels = line,
                    count = count,
                    stepM = stepM,
                    heightsM = heightsM,
                    seaFloorM = seaFloorM,
                    out = out,
                    outOffset = outOffset,
                    stackSlot = stackSlot,
                    stackHeight = stackHeight,
                )
            }
        }
        return out
    }

    /**
     * 一条扫描线：从**远端**向**近端**走，维护上凸包并记录每个纹素的最大仰角。
     *
     * ## 为什么一个循环同时完成"查询"和"维护凸包"
     *
     * 设 `p` = 当前点（比栈里所有点都近），栈顶是最近的一个凸包顶点。
     * - 查询要满足的：`slope(p, 栈顶) > slope(p, 次顶)`，否则栈顶取不到最大仰角，弹掉。
     * - 凸包要满足的：边斜率从远到近**单调递减**，否则次顶不在凸包上，弹掉。
     *
     * 这两个条件在三点坐标上是同一个不等式（中间点在弦的上方/下方），所以一次 `while`
     * 弹完就同时得到"栈顶 = 最大仰角所在点"和"栈仍是上凸包"。整条线每个点最多进出栈各一次
     * ⇒ **O(N)**，不是 O(N²)。
     *
     * @param lineTexels 扫描线上的纹素下标，**远端在前**
     * @param count 本条线的点数
     * @param stepM 相邻两点的地表距离（米）
     */
    private fun processScanline(
        lineTexels: IntArray,
        count: Int,
        stepM: Double,
        heightsM: FloatArray,
        seaFloorM: Float,
        out: ByteArray,
        outOffset: Int,
        stackSlot: IntArray,
        stackHeight: FloatArray,
    ) {
        var size = 0
        for (slot in 0 until count) {
            val texel = lineTexels[slot]
            val raw = heightsM[texel]
            val height = if (raw < seaFloorM) seaFloorM else raw

            while (size >= 2) {
                val nearSlot = stackSlot[size - 1]
                val nearHeight = stackHeight[size - 1]
                val farSlot = stackSlot[size - 2]
                val farHeight = stackHeight[size - 2]
                // 比较斜率时 stepM 是公因子，可以约掉（只比 Δh / Δ距离），省两次除法。
                // 距离必须写成 (slot − 栈里位置)：slot 朝**近端**递增，写成反的会让分母变负，
                // 不等式整体翻转 —— 弹栈条件反过来，等于"保留被挡住的点、丢掉最远的山"。
                val slopeNear = (nearHeight - height) / (slot - nearSlot).toFloat()
                val slopeFar = (farHeight - height) / (slot - farSlot).toFloat()
                if (slopeNear <= slopeFar) size-- else break
            }

            if (size == 0) {
                out[outOffset + texel] = 0
            } else {
                val bestSlot = stackSlot[size - 1]
                val bestHeight = stackHeight[size - 1]
                // 距离取正值：slot 朝近端递增，栈里都是更远的点 ⇒ slot − bestSlot > 0
                val distanceM = (slot - bestSlot) * stepM
                val elevationDeg =
                    Math.toDegrees(kotlin.math.atan2((bestHeight - height).toDouble(), distanceM)).toFloat()
                out[outOffset + texel] = encodeElevationDeg(elevationDeg)
            }

            stackSlot[size] = slot
            stackHeight[size] = height
            size++
        }
    }

    /**
     * 按方位把栅格切成扫描线，并以"远端在前"的顺序写进 [line]。
     *
     * 八条对角线/轴线里，只有"两个分量都非零或都为零"这几种能做到整数步进；
     * 8 个方位恰好都满足（这正是选 8 而不是 16 的原因）。
     *
     * @param dx/x 方向分量（-1 / 0 / +1）
     * @param dy/y 方向分量（-1 / 0 / +1）
     * @param line 输出缓冲，长度 ≥ `resolution`；回调里的 `count` 才是本线有效长度
     */
    private inline fun forEachScanline(
        resolution: Int,
        dx: Int,
        dy: Int,
        line: IntArray,
        action: (count: Int) -> Unit,
    ) {
        val last = resolution - 1
        when {
            // 轴扫描：整行或整列
            dy == 0 -> {
                // 方向 +x 时远端在 x = last；方向 −x 时远端在 x = 0
                for (y in 0 until resolution) {
                    for (slot in 0 until resolution) {
                        val x = if (dx > 0) last - slot else slot
                        line[slot] = y * resolution + x
                    }
                    action(resolution)
                }
            }
            dx == 0 -> {
                for (x in 0 until resolution) {
                    for (slot in 0 until resolution) {
                        val y = if (dy > 0) last - slot else slot
                        line[slot] = y * resolution + x
                    }
                    action(resolution)
                }
            }
            // 对角：dx == dy 时线为 x − y = c（c ∈ [−last, last]）；
            // dx != dy 时线为 x + y = c（c ∈ [0, 2·last]）——范围搞错会让整片纹素漏扫、字节恒 0
            else -> {
                val sameSign = dx == dy
                val cMin = if (sameSign) -last else 0
                val cMax = if (sameSign) last else 2 * last
                for (c in cMin..cMax) {
                    // 求出该线上 x 的合法区间
                    var xMin = 0
                    var xMax = last
                    if (sameSign) {
                        // y = x − c，要求 0 ≤ x − c ≤ last
                        xMin = maxOf(0, c)
                        xMax = minOf(last, c + last)
                    } else {
                        // y = c − x，要求 0 ≤ c − x ≤ last
                        xMin = maxOf(0, c - last)
                        xMax = minOf(last, c)
                    }
                    if (xMin > xMax) continue
                    val count = xMax - xMin + 1
                    // 远端：沿 +d 走得最远的那一端
                    val farAtMaxX = dx > 0
                    for (slot in 0 until count) {
                        val x = if (farAtMaxX) xMax - slot else xMin + slot
                        val y = if (sameSign) x - c else c - x
                        line[slot] = y * resolution + x
                    }
                    action(count)
                }
            }
        }
    }

    /**
     * 仰角 → 字节。
     *
     * `byte = round(clamp(deg, 0, 90) / 90 × 255)`。**0 必须是"无遮挡"**：
     * 空贴图取样得到 0 ⇒ 仰角 0° ⇒ 阴影项恒 1 ⇒ 与没有这个功能时像素级一致。
     * 把 0 编码成"全遮挡"会让"贴图绑不上"变成全黑地面。
     *
     * @param elevationDeg 仰角（度），允许超出范围（会被钳制）
     * @return 0..255
     */
    fun encodeElevationDeg(elevationDeg: Float): Byte {
        if (!(elevationDeg > 0f)) return 0 // 含 NaN
        val normalized = (elevationDeg / MAX_ELEVATION_DEG.toFloat()).coerceAtMost(1f)
        return Math.round(normalized * 255f).toByte()
    }

    /**
     * 字节 → 仰角（度）。
     *
     * @param encoded 0..255
     * @return `[0, 90]` 度
     */
    fun decodeElevationDeg(encoded: Int): Float =
        (encoded and 0xFF) / 255f * MAX_ELEVATION_DEG.toFloat()

    /**
     * 查一个纹素在某个太阳方位下的仰角：**先插角、后比较**。
     *
     * 顺序不能反。若先算两边各自的 0/1 阴影再插值，会得到半透明阴影边——
     * 那不是软边，是两条 45° 折线的接缝。
     *
     * @param channels [bake] 的返回值（方位优先布局）
     * @param resolution 栅格边长
     * @param texelIndex 纹素下标（`y × resolution + x`），必须 `0 ≤ idx < resolution²`
     * @param azimuthDeg 太阳方位（度，可任意实数，内部归一化）
     * @return 插值后的地平线仰角（度）
     */
    fun interpolateAzimuthDeg(
        channels: ByteArray,
        resolution: Int,
        texelIndex: Int,
        azimuthDeg: Float,
    ): Float {
        val stride = resolution * resolution
        val normalized = ((azimuthDeg % 360f) + 360f) % 360f
        val position = normalized / AZIMUTH_STEP_DEG.toFloat()
        val base = kotlin.math.floor(position).toInt()
        val lower = ((base % AZIMUTH_COUNT) + AZIMUTH_COUNT) % AZIMUTH_COUNT
        val upper = (lower + 1) % AZIMUTH_COUNT
        val fraction = position - base
        val low = decodeElevationDeg(channels[lower * stride + texelIndex].toInt())
        val high = decodeElevationDeg(channels[upper * stride + texelIndex].toInt())
        return low + (high - low) * fraction
    }

    /**
     * 阴影项：太阳仰角相对地平线仰角的位置，软边用 `smoothstep`。
     *
     * 结果只乘**直射项**，不乘环境光：山影里不是全黑（还有天光与散射），
     * 乘环境光会变成"夜里更黑"，那是错的。
     *
     * @param sunElevationDeg 太阳仰角（度，负值表示在地平线下）
     * @param horizonDeg 该纹素该方位的遮挡仰角（度）
     * @param softDeg 软边半宽（度），默认 [SOFT_EDGE_DEG]
     * @return 1 = 完全照到，0 = 完全挡住
     */
    fun shadowTerm(
        sunElevationDeg: Float,
        horizonDeg: Float,
        softDeg: Float = SOFT_EDGE_DEG.toFloat(),
    ): Float {
        require(softDeg > 0f) { "软边必须为正，收到 $softDeg" }
        val delta = sunElevationDeg - horizonDeg
        val t = ((delta + softDeg) / (2f * softDeg)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * 地表水平坐标 → 纹素下标。
     *
     * 与着色器同一套映射（`u = east / SPAN + 0.5`），两边必须逐位一致，否则
     * "CPU 烘的图"与"GPU 查的位置"会整体错位半张图。
     *
     * @param eastM 相对图中心的东向偏移（米）
     * @param northM 相对图中心的北向偏移（米）
     * @param resolution 栅格边长
     * @return 纹素下标；落在图外返回 `-1`
     */
    fun texelIndex(eastM: Double, northM: Double, resolution: Int = RESOLUTION): Int {
        val x = kotlin.math.floor(eastM / SPAN_M * resolution + resolution * 0.5).toInt()
        val y = kotlin.math.floor(northM / SPAN_M * resolution + resolution * 0.5).toInt()
        if (x < 0 || x >= resolution || y < 0 || y >= resolution) return -1
        return y * resolution + x
    }

    /**
     * 把方位优先的字节流打包成一台贴图的 RGB 像素（**alpha 恒为 255**）。
     *
     * 贴图 `t` 装方位 `3t .. 3t+2`，依次进 R / G / B；第三张的 B 装不下方位 8，填 0。
     *
     * ## 为什么不用 alpha 通道装第 4 个方位
     *
     * `Bitmap.Config.ARGB_8888` 的内存是**预乘**的：alpha = a 时存的是 `rgb × a/255`。
     * 而贴图上传走的是位图内存（或 `getPixels` 的反预乘，alpha = 0 时除零），
     * 两条路都会把"数据"当成不透明度揉掉——alpha = 0 的纹素 RGB 直接归 0。
     * 这不是精度损失，是**整张图静默变成 0**，而且只在"刚好用 alpha 装数据"时出现。
     * 所以这里把 alpha 恒写 255，代价是多一张贴图、多一次取样。
     *
     * @param channels [bake] 的返回值
     * @param resolution 栅格边长
     * @param textureIndex `0 ..` [TEXTURE_COUNT]`- 1`
     * @return 长度 `resolution²` 的不透明 ARGB
     */
    fun packArgb(channels: ByteArray, resolution: Int, textureIndex: Int): IntArray {
        require(textureIndex in 0 until TEXTURE_COUNT) { "贴图下标 $textureIndex 越界" }
        val stride = resolution * resolution
        val firstAzimuth = textureIndex * AZIMUTHS_PER_TEXTURE
        val pixels = IntArray(stride)
        for (i in 0 until stride) {
            val red = azimuthChannel(channels, firstAzimuth, stride, i)
            val green = azimuthChannel(channels, firstAzimuth + 1, stride, i)
            val blue = azimuthChannel(channels, firstAzimuth + 2, stride, i)
            pixels[i] = OPAQUE_ALPHA or (red shl 16) or (green shl 8) or blue
        }
        return pixels
    }

    /** 取某个方位的字节；方位超出 8 个时返回 0（第三张贴图的空槽）。 */
    private fun azimuthChannel(channels: ByteArray, azimuth: Int, stride: Int, texel: Int): Int =
        if (azimuth >= AZIMUTH_COUNT) 0 else channels[azimuth * stride + texel].toInt() and 0xFF


    /** `√2`：对角扫描的步长系数（对角相邻两纹素的地表距离是边长的 √2 倍）。 */
    private const val SQRT_2 = 1.4142135623730951

    /** 不透明度恒为 255：数据只走 RGB，理由见 [packArgb] 的说明。 */
    private const val OPAQUE_ALPHA = 0xFF shl 24
}
