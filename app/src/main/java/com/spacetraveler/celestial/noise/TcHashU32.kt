package com.spacetraveler.celestial.noise

/**
 * 32 位整数哈希 + 三线性值噪声 + 3-octave fBm / 脊状噪声（**Float32 位对位**，纯函数，JVM 可测）。
 *
 * ## 它是什么（v3 §3.3 的「CPU/GPU 位对位硬约束」的 CPU 侧实现）
 *
 * v3 单树 CDLOD 的顶点着色器用 32 位 `tcHashU32`（`cdlodVertex.glsl` 的同一个混洗
 * 常数表）算**全部 12 段几何频带（0–11）**的高度。碰撞（`SurfaceTerrain`）必须对同一
 * 方向算出**同一**高度，否则"看到的山"与"撞到的山"差几十米（玩家陷地）。本对象是那段
 * GLSL 的 Kotlin `Float` 逐位镜像，放在 `celestial.noise`（叶子包）而不是 `surface.cdlod`，
 * 是为了让 `celestial.terrain`（碰撞）与 `surface.cdlod`（渲染参考）**都**能引用它而
 * 不形成 `surface ↔ celestial` 循环依赖（`modular-decoupling.mdc`）。
 *
 * ## 为什么必须 32 位 + `& 0xFFFFFF` 掩码（不是 64 位 `ValueNoise3`）
 *
 * 1. 64 位 `uvec2` 模拟在 Adreno 上挂死（BUG-0343），32 位 `tcHashU32` 是唯一"编得过
 *    也跑得动"的形态。
 * 2. `& 0xFFFFFF` 掩码把哈希值压到低 24 位：float32 尾数正好 24 位，`x / 2^24` 在
 *    Float32 与 Float64 里都精确，除法不引入额外量化 —— 这是"CPU 与 GPU 位对位"的核心。
 * 3. **禁止 `fract(sin(...))` 哈希**：`sin` 是超越函数，Float64/Float32 输入舍入差会被
 *    `sin` 放大成完全不同的哈希值（高度差几十米）。
 *
 * ## 12 段几何频带（2026-12-12 起，取代「低频烘焙」）
 *
 * v3 §8 D1 原方案 A（低频 0–2 烘焙进 512² 立方球高度图）被实测**否决**：512² 图集对
 * band 2（360 km，含 45 km 八度）的 bilinear 重建误差均值 83 m / RMS 118 m / 峰值 1 123 m，
 * 远超 30 cm 同源预算（`CdlodAtlasErrorProbeTest` 40 000 点实测）。烘焙无法表达
 * band 2 的 45 km 八度（512² 纹素 ~19.5–39 km，奈奎斯特 ~39 km，脊状平方又把频率翻倍）。
 * 所以 D1 收敛到 **C（全顶点算）**：band 0–11 全部在顶点着色器现算（12 段 36 octave），
 * 与碰撞逐位同源；band 12–14（≤0.42 m）仍是纯视觉高频，不参与几何。烘焙相关的
 * `CubeSphereAtlas` / `CdlodLowFreqAtlas` 路径整体废弃。
 *
 * ## 频带种子（每颗天体不同的大陆）
 *
 * 全部 12 段几何频带的种子都由**天体种子**派生：[foldBodySeed24] 把 64 位 `Long` 折叠成
 * 24 位（Float32 尾数可无损承载），[bandSeed32] 再按频带下标派生 32 位种子。CPU 与 GPU
 * 用**同一个** `bandSeed32`（Kotlin `Int` 与 GLSL `uint` 位对位），保证"轨道上看到的"与
 * "地面站着的"是同一颗星，也保证换天体时大陆轮廓跟着变。
 *
 * ## 与 `ValueNoise3` 的差别
 *
 * | | `ValueNoise3` | `TcHashU32` |
 * | --- | --- | --- |
 * | 精度 | 64 位 Long + Double | 32 位 Int + Float |
 * | fBm 结构 | 每 octave 加 `octave*17.13` 偏移 | 无偏移，`seed+i` 打散 |
 * | 用途 | T2 壳外观 / 颜色噪声 / 高频 12–14 | CDLOD 顶点（0–11 段）+ 碰撞同源 |
 *
 * 两者**不是同一份噪声的两版**：换哈希 = 换山的形状。R2 起**几何段 0–11** 全部迁到本对象
 * （32 位哈希 + 3 octave）；高频 12–14 走 64 位 `ValueNoise3` 纯视觉（贴地片元微法线）。
 *
 * ## 归一化口径（与 `SurfaceTerrain.signedNoise` 同源）
 *
 * 振幅是 1σ：fBm 段 `(fbm3 − FBM3_MEAN) / FBM3_SIGMA`，脊状段
 * `(ridged3 − RIDGED3_MEAN) / RIDGED3_SIGMA`。四个常数是 32 位 3-octave 噪声的**实测**
 * 均值/标准差（20 万样本），不是 `SurfaceTerrain` 里 64 位多 octave 的 0.5 / 0.125 / 0.175。
 */
object TcHashU32 {

    /**
     * 一段**几何频带**的静态表（波长、振幅、频率、是否脊状）。
     *
     * 频率 = 地球半径 / 波长（`EARTH_RADIUS_METERS = 6_371_000 m`），Float32 字面量与
     * `cdlodVertex.glsl` 的 `cdHeight` 逐位一致。种子**不在表里**：运行时由天体种子派生
     * （[bandSeed32]），这样每颗天体的大陆 / 山脉 / 丘陵都不同。逐项对应
     * `SurfaceTerrain.BANDS[0..11]`。
     */
    data class VertexBand(
        val wavelengthM: Float,
        val amplitudeM: Float,
        val frequency: Float,
        val ridged: Boolean = false,
    )

    /** 几何段 12 段频带表（单一权威；`SurfaceTerrain.BANDS` 索引 0..11 的 32 位版本）。 */
    val VERTEX_BANDS: List<VertexBand> = listOf(
        // band 0（2,800 km，3 000 m）：大陆与洋盆。频率 6 371 000 / 2 800 000 = 2.2753572。
        VertexBand(2_800_000f, 3_000f, 2.2753572f),
        // band 1（900 km，1 600 m）：大区起伏。频率 6 371 000 / 900 000 = 7.0788889。
        VertexBand(900_000f, 1_600f, 7.0788889f),
        // band 2（360 km，1 600 m，脊状）：山脉带。频率 6 371 000 / 360 000 = 17.697222。
        VertexBand(360_000f, 1_600f, 17.697222f, ridged = true),
        // band 3（95 km，1 100 m，脊状）：山脊。频率 6 371 000 / 95 000 = 67.063156。
        VertexBand(95_000f, 1_100f, 67.063156f, ridged = true),
        // band 4（26 km，550 m）：丘陵。频率 6 371 000 / 26 000 = 245.03847。
        VertexBand(26_000f, 550f, 245.03847f),
        // band 5（6 km，200 m）：谷地与台地。频率 6 371 000 / 6 000 = 1061.8334。
        VertexBand(6_000f, 200f, 1061.8334f),
        // bands 6–11（1.4 km → 1.8 m）：坡面 → 土埂。
        VertexBand(1_400f, 60.0f, 4_550.71f),
        VertexBand(340f, 20.0f, 18_738.24f),
        VertexBand(85f, 5.5f, 74_952.94f),
        VertexBand(21f, 1.4f, 303_380.95f),
        VertexBand(5.5f, 0.35f, 1_158_363.64f),
        VertexBand(1.8f, 0.060f, 3_539_444.44f),
    )

    /** 32 位 3-octave fBm 的实测均值（20 万样本）。 */
    const val FBM3_MEAN = 0.43717607f

    /** 32 位 3-octave fBm 的实测标准差（20 万样本）。 */
    const val FBM3_SIGMA = 0.11469925f

    /** 32 位 3-octave 脊状噪声（ridge²）的实测均值（20 万样本）。 */
    const val RIDGED3_MEAN = 0.43616120f

    /** 32 位 3-octave 脊状噪声（ridge²）的实测标准差（20 万样本）。 */
    const val RIDGED3_SIGMA = 0.15880185f

    /** 一段频带的 octave 数（GLSL 里是字面量 3）。 */
    private const val OCTAVES_PER_BAND = 3

    /**
     * 把 64 位天体种子折叠成 24 位（`& 0xFFFFFF`，Float32 尾数可无损承载）。
     *
     * 只在 **CPU 侧**算一次（碰撞与渲染各自拿同一 `body.seed` 调本函数，得到同一值），
     * 结果喂给着色器 uniform；**不需要**与 GLSL 逐位对齐（对齐的是 [bandSeed32]）。
     * XOR 折叠把高低 32 位并到一起，让低位种子差异也散布到 24 位里。
     *
     * @param bodySeed 天体种子（`SurfaceTerrain.seed` / `BodyScale.seed`，跨会话不变）
     */
    fun foldBodySeed24(bodySeed: Long): Int {
        var h = bodySeed xor (bodySeed ushr 32)
        h = h xor (h ushr 16)
        h = h xor (h ushr 8)
        h = h xor (h ushr 4)
        return (h and 0xFFFFFF).toInt()
    }

    /**
     * 由 24 位天体种子 + 频带下标派生该频带的 32 位种子（与 `cdlodVertex.glsl` 的
     * `cdBandSeed` **逐位一致**：Kotlin `Int` 与 GLSL `uint` 位模式相同，乘加回绕、
     * 逻辑右移、按位异或三者都不关心符号）。
     *
     * @param bodySeed24 [foldBodySeed24] 的 24 位折叠种子
     * @param bandIndex 频带下标（0..11，`VERTEX_BANDS` 的位置）
     */
    fun bandSeed32(bodySeed24: Int, bandIndex: Int): Int {
        var h = bodySeed24 xor (bandIndex * 0x9E3779B1.toInt())
        h = h xor (h ushr 16)
        h = h * 0x85EBCA6B.toInt()
        h = h xor (h ushr 13)
        return h
    }

    /**
     * 单位方向 → 几何段高度（米，零均值 1σ 归一化，**未减海平面**）。
     *
     * `Σ_b amplitude_b * signed(band, dir)`，逐位同 `cdlodVertex.glsl` 的 `cdHeight`。
     *
     * @param dx 天体坐标系方向 X 分量（单位向量）
     * @param dy 方向 Y 分量
     * @param dz 方向 Z 分量
     * @param bodySeed24 [foldBodySeed24] 的 24 位折叠种子（决定这颗天体的大陆轮廓）
     */
    fun vertexHeightM(dx: Float, dy: Float, dz: Float, bodySeed24: Int): Float {
        var sum = 0.0f
        for ((index, band) in VERTEX_BANDS.withIndex()) {
            sum += band.amplitudeM * signedVertexNoise(band, bandSeed32(bodySeed24, index), dx, dy, dz)
        }
        return sum
    }

    /**
     * 单段几何频带的零均值 1σ 带符号噪声：脊状段走 [signedRidged3]，其余走 [signedNoise]。
     *
     * 暴露给 `SurfaceTerrain` 逐带加权（碰撞 / 画色路径按足迹 `bandWeight` 淡入淡出
     * 每一段几何频带，与 64 位高频共用同一套 LOD 规则）。
     *
     * @param band 几何频带（含 `ridged` 标记）
     * @param seed 该频带的 32 位种子（由 [bandSeed32] 派生）
     * @param dx 天体坐标系方向 X 分量（单位向量，Float32 与 GPU 位对位）
     * @param dy 方向 Y 分量
     * @param dz 方向 Z 分量
     */
    fun signedVertexNoise(band: VertexBand, seed: Int, dx: Float, dy: Float, dz: Float): Float =
        if (band.ridged) signedRidged3(dx, dy, dz, band.frequency, seed)
        else signedNoise(dx, dy, dz, band.frequency, seed)

    /** 单段频带的零均值 1σ 带符号 fBm：`(fbm3 − FBM3_MEAN) / FBM3_SIGMA`。 */
    fun signedNoise(dx: Float, dy: Float, dz: Float, frequency: Float, seed: Int): Float =
        (fbm3(dx, dy, dz, frequency, seed) - FBM3_MEAN) / FBM3_SIGMA

    /** 单段频带的零均值 1σ 带符号脊状噪声：`(ridged3 − RIDGED3_MEAN) / RIDGED3_SIGMA`。 */
    fun signedRidged3(dx: Float, dy: Float, dz: Float, frequency: Float, seed: Int): Float =
        (ridged3(dx, dy, dz, frequency, seed) - RIDGED3_MEAN) / RIDGED3_SIGMA

    /** 单段频带 3 octave fBm（与 `cdlodVertex.glsl` 的 `cdFbm3` 逐位一致）。 */
    private fun fbm3(dx: Float, dy: Float, dz: Float, frequency: Float, seed: Int): Float {
        var sum = 0.0f
        var amp = 0.5f
        var f = frequency
        for (i in 0 until OCTAVES_PER_BAND) {
            val qx = dx * f
            val qy = dy * f
            val qz = dz * f
            val cellX = floorInt(qx)
            val cellY = floorInt(qy)
            val cellZ = floorInt(qz)
            sum += amp * cellNoise(cellX, cellY, cellZ, qx - floorF(qx), qy - floorF(qy), qz - floorF(qz), seed + i)
            f *= 2.0f
            amp *= 0.5f
        }
        return sum
    }

    /**
     * 单段频带 3 octave 脊状噪声（与 `cdlodVertex.glsl` 的 `cdRidged3` 逐位一致）。
     *
     * 脊状 = 把值噪声按 `1 − |2n − 1|` 折成山脊、再平方（与 64 位 `ValueNoise3.ridged`
     * 同一个公式，只是 32 位哈希 + 3 octave + 无 octave 偏移）。
     */
    private fun ridged3(dx: Float, dy: Float, dz: Float, frequency: Float, seed: Int): Float {
        var sum = 0.0f
        var amp = 0.5f
        var f = frequency
        for (i in 0 until OCTAVES_PER_BAND) {
            val qx = dx * f
            val qy = dy * f
            val qz = dz * f
            val cellX = floorInt(qx)
            val cellY = floorInt(qy)
            val cellZ = floorInt(qz)
            val n = cellNoise(cellX, cellY, cellZ, qx - floorF(qx), qy - floorF(qy), qz - floorF(qz), seed + i)
            val ridge = 1.0f - kotlin.math.abs(2.0f * n - 1.0f)
            sum += amp * ridge * ridge
            f *= 2.0f
            amp *= 0.5f
        }
        return sum
    }

    /** 单格 3D 值噪声（与 `cdlodVertex.glsl` 的 `cdCellNoise` 逐位一致）。 */
    private fun cellNoise(
        cellX: Int,
        cellY: Int,
        cellZ: Int,
        fx: Float,
        fy: Float,
        fz: Float,
        seed: Int,
    ): Float {
        val sx = smooth(fx)
        val sy = smooth(fy)
        val sz = smooth(fz)
        val c000 = hash01(cellX, cellY, cellZ, seed)
        val c100 = hash01(cellX + 1, cellY, cellZ, seed)
        val c010 = hash01(cellX, cellY + 1, cellZ, seed)
        val c110 = hash01(cellX + 1, cellY + 1, cellZ, seed)
        val c001 = hash01(cellX, cellY, cellZ + 1, seed)
        val c101 = hash01(cellX + 1, cellY, cellZ + 1, seed)
        val c011 = hash01(cellX, cellY + 1, cellZ + 1, seed)
        val c111 = hash01(cellX + 1, cellY + 1, cellZ + 1, seed)
        val x00 = mix(c000, c100, sx)
        val x10 = mix(c010, c110, sx)
        val x01 = mix(c001, c101, sx)
        val x11 = mix(c011, c111, sx)
        return mix(mix(x00, x10, sy), mix(x01, x11, sy), sz)
    }

    /** 5 阶 Hermite 平滑（与 `cdlodVertex.glsl` 的 `cdSmooth` 逐位一致）。 */
    private fun smooth(t: Float): Float = t * t * t * (t * (t * 6.0f - 15.0f) + 10.0f)

    /** 线性插值（与 GLSL `mix` 逐位一致）。 */
    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** 整数格 → [0,1) 哈希（与 `cdlodVertex.glsl` 的 `cdHash01` 逐位一致）。 */
    private fun hash01(cellX: Int, cellY: Int, cellZ: Int, seed: Int): Float =
        (hashU32(cellX, cellY, cellZ, seed) and 0xFFFFFF) / 16777216.0f

    /**
     * 32 位整数哈希（与 `cdlodVertex.glsl` 的 `cdHashU32` / `terrainChunk.glsl` 的
     * `tcHashU32` 逐位一致）。
     *
     * Kotlin `Int` 有符号、GLSL `uint` 无符号，但**位模式相同**：乘法溢出回绕、`ushr`
     * 逻辑右移、`xor` / `and` 按位，三者都不关心符号。
     */
    fun hashU32(cellX: Int, cellY: Int, cellZ: Int, seed: Int): Int {
        var h = seed
        h = h xor (cellX * 0x9E3779B1.toInt())
        h = h xor (cellY * 0x85EBCA77.toInt())
        h = h xor (cellZ * 0xC2B2AE3D.toInt())
        h = h xor (h ushr 15)
        h = h * 0x2C1B3C6D.toInt()
        h = h xor (h ushr 12)
        h = h * 0x297A2D39.toInt()
        h = h xor (h ushr 15)
        return h
    }

    /** GLSL `floor(q)`（向下取整）转 Int（与 `ivec3(floor(q))` 一致）。 */
    private fun floorInt(value: Float): Int = floorF(value).toInt()

    /** GLSL `floor(q)` 的 Float 版本。 */
    private fun floorF(value: Float): Float = kotlin.math.floor(value)
}
