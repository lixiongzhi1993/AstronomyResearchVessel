package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.SeededNoise
import com.spacetraveler.planet.BodyScale
import kotlin.math.PI

/**
 * 一块地形的**稳定地址**：立方球六面 + 四叉树级别 + 面内格子坐标（`landing-and-terrain.md` §5.1）。
 *
 * ## 为什么是立方球而不是经纬网格
 *
 * 经纬网格在极点挤成一团（经线收敛），格子在极点退化成三角形，接缝明显；
 * 立方球是六个平面的球面投影，格子大小在面上基本均匀，只有 12 个"角点"处略有畸变。
 *
 * ## 为什么地址必须稳定
 *
 * "同一块永远同一键"是流式调度（S5）的前提：卸载后重新加载必须**算出同一份顶点**
 * ——否则飞船绕一圈回来，地形会变样。地址只由 `(天体种子, 面, 级别, 格 x, 格 y)` 决定，
 * 不包含任何"当前镜头"信息。
 *
 * ## 级别与块边长
 *
 * 一个立方体面张角 90°（π/2 弧度），所以第 [level] 级的块边长是
 * `半径 × (π/2) / 2^level`。地球（R = 6,371 km）下 L21 ≈ 4.8 m、L19 ≈ 19 m、
 * L15 ≈ 305 m、L11 ≈ 4.9 km，与 §5.3 的级别表一致。
 *
 * @param bodySeed 天体种子（来自 [BodyScale.seed]）。**跨会话不变**
 * @param face 立方球面编号 0..5（+X, −X, +Y, −Y, +Z, −Z）
 * @param level 四叉树级别 0..[MAX_LEVEL]，0 = 整个面
 * @param x 面内格子列号，范围 `0 until 2^level`
 * @param y 面内格子行号，范围 `0 until 2^level`
 */
data class TerrainChunkKey(
    val bodySeed: Long,
    val face: Int,
    val level: Int,
    val x: Int,
    val y: Int,
) {
    init {
        require(face in 0 until FACE_COUNT) { "面编号必须在 0..5，收到 $face" }
        require(level in 0..MAX_LEVEL) { "级别必须在 0..$MAX_LEVEL，收到 $level" }
        val size = gridSize
        require(x in 0 until size) { "格 x 必须在 0 until $size，收到 $x" }
        require(y in 0 until size) { "格 y 必须在 0 until $size，收到 $y" }
    }

    /** 本级别下面内的格子数（每轴）。级别 23 时为 8,388,608。 */
    val gridSize: Int get() = 1 shl level

    /** 块边长（米）。见类注释的级别表。 */
    fun chunkEdgeM(radiusM: Double): Double =
        radiusM * (PI / 2.0) / gridSize.toDouble()

    /**
     * 块**中心**方向（单位向量，天体坐标系）。
     *
     * 母节点/子节点都用它做锚点（§4.2 "锚点重定"）：块内顶点是相对它算的局部坐标，
     * 这样 20 km 尺度的块内坐标仍是单精度友好的（§4.1）。
     */
    fun centerDirection(): DoubleVec3 = directionAt(uFraction = 0.5, vFraction = 0.5)

    /**
     * 块内归一化坐标 → 天体方向（单位向量）。
     *
     * 相邻块的**共享边界**给同一组 `uFraction` / `vFraction` 时得到同一方向，
     * 因此采样同一高度函数必得同一高度 —— 这就是"同级相邻块天然重合、不需要对齐逻辑"（§5.4）。
     *
     * @param uFraction 块内横向进度，0..1
     * @param vFraction 块内纵向进度，0..1
     */
    fun directionAt(uFraction: Double, vFraction: Double): DoubleVec3 {
        val size = gridSize.toDouble()
        // 面内坐标映射到 [-1, 1]：整面是 2 个单位宽
        val faceU = ((x + uFraction) / size) * 2.0 - 1.0
        val faceV = ((y + vFraction) / size) * 2.0 - 1.0
        return faceDirection(face, faceU, faceV)
    }

    /**
     * 本块的派生种子。
     *
     * **高度场不用它** —— 高度是方向的纯函数（§5.1），否则不同 LOD 的相邻块对不上。
     * 它只留给"块内散点"这类**允许随块变化**的东西（后续 S5 的石头/取样点）。
     */
    fun chunkSeed(): Long = SeededNoise.mix(addressHash())

    /**
     * 种子路径，例如 `terrain/-4213041532/f2/l15/9001:12033`。
     *
     * 只用于日志与排查（"这块地形长这样"要能复现）。不要拿字符串哈希当种子 ——
     * 字符串哈希在不同 JVM 上可能被随机化，`chunkSeed()` 用的是整数组合。
     */
    fun path(): String = "terrain/$bodySeed/f$face/l$level/$x:$y"

    /** 四个子块（下一级），顺序为 `(0,0) (1,0) (0,1) (1,1)`。级别已到 [MAX_LEVEL] 时返回空列表。 */
    fun children(): List<TerrainChunkKey> {
        if (level >= MAX_LEVEL) return emptyList()
        val baseX = x * 2
        val baseY = y * 2
        return listOf(
            copy(level = level + 1, x = baseX, y = baseY),
            copy(level = level + 1, x = baseX + 1, y = baseY),
            copy(level = level + 1, x = baseX, y = baseY + 1),
            copy(level = level + 1, x = baseX + 1, y = baseY + 1),
        )
    }

    /** 父块；级别 0 时返回 `null`（整面没有父）。 */
    fun parent(): TerrainChunkKey? {
        if (level == 0) return null
        return copy(level = level - 1, x = x / 2, y = y / 2)
    }

    /** 整数地址的混淆值；保证"不同地址不同种子"的碰撞概率可忽略。 */
    private fun addressHash(): Long {
        var hash = bodySeed
        hash = hash xor (face.toLong() * 0x2545F4914F6CDD1DuL.toLong())
        hash = hash xor (level.toLong() * 0x9E3779B97F4A7C15uL.toLong())
        hash = hash xor (x.toLong() * 0xC2B2AE3D27D4EB4FuL.toLong())
        hash = hash xor (y.toLong() * 0x165667B19E3779F9uL.toLong())
        return hash
    }

    companion object {

        /** 立方球面数。 */
        const val FACE_COUNT = 6

        /**
         * 最高级别。
         *
         * 23 是取舍而不是极限：地球半径下 L23 的块边长 = 10,007 km / 8,388,608 ≈ **1.2 m**，
         * 已经细到"离地 5 m 时脚下 1 m 一个顶点"，再细只会让块数与三角形数失控
         * （§5.3：同屏上限 72 块 ≈ 4.5 万顶点）。
         */
        const val MAX_LEVEL = 23

        /**
         * 面内归一化坐标 `(u, v) ∈ [-1,1]²` → 天体方向（单位向量）。
         *
         * 六条映射是立方体展开的标准写法；**相邻面在共享边给出同一方向**
         * （例如 face 0 的 u=+1 与 face 5 的 u=−1 都给 (1, v, −1)），
         * 所以跨面接缝高度天然连续，只需要裙边处理法向差异（§5.4）。
         */
        fun faceDirection(face: Int, u: Double, v: Double): DoubleVec3 {
            val raw =
                when (face) {
                    0 -> DoubleVec3(1.0, v, -u)
                    1 -> DoubleVec3(-1.0, v, u)
                    2 -> DoubleVec3(u, 1.0, -v)
                    3 -> DoubleVec3(u, -1.0, v)
                    4 -> DoubleVec3(u, v, 1.0)
                    5 -> DoubleVec3(-u, v, -1.0)
                    else -> throw IllegalArgumentException("面编号必须在 0..5，收到 $face")
                }
            return raw.normalized()
        }

        /**
         * 某个方向落在第 [level] 级的哪一块 —— [faceDirection] 的逆映射。
         *
         * 流式调度每帧都要问一次"脚下那块是哪块"，所以这条必须与 [faceDirection]
         * **严格互逆**（单测 `TerrainChunkPlanTest` 锁住：块中心方向 → 同一块）。
         *
         * 做法：先按最大分量定面，再把方向按"该面法向分量"归一化成面内坐标
         * `(u, v) ∈ [-1,1]`，最后切成 `2^level` 份取整。边界处的浮点误差最坏会把
         * 点判进相邻块，这**不是缺陷**：相邻块共享边高度连续（§5.4），只是多画一块。
         *
         * @param bodySeed 天体种子（块地址的一部分）
         * @param direction 天体坐标方向（不必归一化，内部会归一化）
         * @param level 四叉树级别 0..[MAX_LEVEL]
         * @return 包含该方向的块
         */
        fun containing(bodySeed: Long, direction: DoubleVec3, level: Int): TerrainChunkKey {
            require(level in 0..MAX_LEVEL) { "级别必须在 0..$MAX_LEVEL，收到 $level" }
            val unit = direction.normalized()
            val ax = kotlin.math.abs(unit.x)
            val ay = kotlin.math.abs(unit.y)
            val az = kotlin.math.abs(unit.z)
            // 面与面内坐标：六条逆映射逐条对着 faceDirection 反解
            val face: Int
            val u: Double
            val v: Double
            when {
                ax >= ay && ax >= az -> if (unit.x > 0.0) {
                    face = 0
                    u = -unit.z / unit.x
                    v = unit.y / unit.x
                } else {
                    face = 1
                    u = unit.z / -unit.x
                    v = unit.y / -unit.x
                }
                ay >= ax && ay >= az -> if (unit.y > 0.0) {
                    face = 2
                    u = unit.x / unit.y
                    v = -unit.z / unit.y
                } else {
                    face = 3
                    u = -unit.x / unit.y
                    v = -unit.z / unit.y
                }
                else -> if (unit.z > 0.0) {
                    face = 4
                    u = unit.x / unit.z
                    v = unit.y / unit.z
                } else {
                    face = 5
                    u = unit.x / unit.z
                    v = -unit.y / unit.z
                }
            }
            val size = 1 shl level
            val gridX = ((u + 1.0) * 0.5 * size).toInt().coerceIn(0, size - 1)
            val gridY = ((v + 1.0) * 0.5 * size).toInt().coerceIn(0, size - 1)
            return TerrainChunkKey(bodySeed = bodySeed, face = face, level = level, x = gridX, y = gridY)
        }
    }
}

