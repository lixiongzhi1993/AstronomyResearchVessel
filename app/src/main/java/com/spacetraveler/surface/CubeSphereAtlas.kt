package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.PI

/**
 * 立方球**六面图集**的坐标换算（纯函数，不 import 平台 SDK）。
 *
 * ## 为什么需要它（P1 原型，2026-12-11）
 *
 * 现在 T1 球面代理 / S 全球壳 / T3 近层地形是**三条各自算颜色的路径**：
 * 代理与壳走 `SphereProxy.vertexColorAt`（5.6° 一个顶点），近层走 T3 片元着色器
 * （逐纹素）。同一颗天体在两处的底色差异可达 4 个色阶（同机位实测）——
 * 用户看到的是"贴图上的天体"与"脚下的地形"不像同一颗星。
 *
 * P1 的做法：把**天体固定系**的底色烘成一张图集，代理 / 壳只负责用 UV 采样，
 * 顶点色退化成"光照份额"。于是远看（T1/S）与近看（T2/T3）采的是**同一个方向上的
 * 同一个函数**，"从远处看再像回贴图"这件事才有可断言的形态。
 *
 * ## 图集布局（带 1 纹素护边）
 *
 * ```
 * ┌────┬──────────────┬────┬──────────────┬───── 共 6 面 ─────┐
 * │pad │  face 0 256² │pad │  face 1 256² │        ...         │pad│
 * └────┴──────────────┴────┴──────────────┴────────────────────┘
 *  高 = 256 + 2（上下各 1 护边）
 * ```
 *
 * 护边不是装饰：图集是**横向拼接**的，面 0 的右边界紧挨着面 1 的左边界，
 * 而这两条边在球面上并不相邻。双线性过滤会在面边界取到邻面的纹素，
 * 画面上就是 12 条 1 纹素宽的错色接缝。护边填成"该面坐标略微越界"的采样值，
 * 过滤时取到的值就仍然属于本面。
 *
 * ## 坐标约定
 *
 * - `u01 / v01 ∈ [0,1]` 是**面内**归一化坐标，0 对应 [TerrainChunkKey.faceDirection] 的 `-1`；
 * - 面编号与 `TerrainChunkKey` 完全一致（+X, −X, +Y, −Y, +Z, −Z）；
 * - 图集 `v = 0` 是位图**第一行**（与 `android.graphics.Bitmap` 的行序一致）。
 */
object CubeSphereAtlas {

    /** 立方球面数（与 [TerrainChunkKey.FACE_COUNT] 同值；单独列出避免调用方 import 两处）。 */
    const val FACE_COUNT = 6

    /** 每面四周的护边宽度（纹素）。1 纹素足够覆盖双线性过滤的一格。 */
    const val TEXEL_PADDING = 1

    /** 图集行宽（纹素）：`6 × (每面边长 + 两侧护边)`。 */
    fun atlasWidth(faceSize: Int): Int = FACE_COUNT * (faceSize + 2 * TEXEL_PADDING)

    /** 图集行高（纹素）。 */
    fun atlasHeight(faceSize: Int): Int = faceSize + 2 * TEXEL_PADDING

    /**
     * 每个纹素覆盖的角度（弧度，近似）。
     *
     * 立方面张角 90°，所以一格 = `(π/2) / faceSize`。面边缘的立方投影会被拉伸
     * （对角线方向约 1.6 倍），这里只要一个"采样足迹"的量级，不追求局部精确。
     */
    fun texelAngleRad(faceSize: Int): Double = (PI / 2.0) / faceSize

    /**
     * 天体方向 → 立方球面 + **未量化**的面内坐标。
     *
     * 与 [TerrainChunkKey.containing] 用的是同一套逆映射（那边再切成 `2^level` 格）；
     * 这里保留浮点精度，供图集 UV 使用。单测 `CubeSphereAtlasTest` 锁住它与
     * [TerrainChunkKey.faceDirection] 严格互逆。
     *
     * @param direction 天体固定系方向（不必归一化）
     * @return 面编号 0..5 与面内坐标 `u/v ∈ [-1,1]`
     */
    fun faceCoordinatesOf(direction: DoubleVec3): CubeFaceCoordinates {
        val unit = direction.normalized()
        val ax = kotlin.math.abs(unit.x)
        val ay = kotlin.math.abs(unit.y)
        val az = kotlin.math.abs(unit.z)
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
        return CubeFaceCoordinates(face, u, v)
    }

    /**
     * 面内归一化坐标 → 图集 UV。
     *
     * @param face 面编号 0..5
     * @param u01 面内横向进度 0..1（0 = `faceDirection` 的 u = −1）
     * @param v01 面内纵向进度 0..1（0 = `faceDirection` 的 v = −1）
     * @param faceSize 每面边长（纹素）
     * @return `[u, v]` 图集 UV（`v = 0` 是位图第一行）
     */
    fun uvOf(face: Int, u01: Double, v01: Double, faceSize: Int): FloatArray {
        require(face in 0 until FACE_COUNT) { "面编号必须在 0..5，收到 $face" }
        require(faceSize > 0) { "每面边长必须为正，收到 $faceSize" }
        val faceWidth = faceSize + 2 * TEXEL_PADDING
        val u = (face * faceWidth + TEXEL_PADDING + u01 * faceSize) / atlasWidth(faceSize).toDouble()
        val v = (TEXEL_PADDING + v01 * faceSize) / atlasHeight(faceSize).toDouble()
        return floatArrayOf(u.toFloat(), v.toFloat())
    }

    /**
     * 天体方向 → 图集 UV（代理 / 壳的顶点用）。
     *
     * @param direction 天体固定系方向（不必归一化）
     * @param faceSize 每面边长（纹素）
     * @return `[u, v]`
     */
    fun packedUvOf(direction: DoubleVec3, faceSize: Int): FloatArray {
        val coordinates = faceCoordinatesOf(direction)
        return uvOf(
            face = coordinates.face,
            u01 = (coordinates.u + 1.0) * 0.5,
            v01 = (coordinates.v + 1.0) * 0.5,
            faceSize = faceSize,
        )
    }

    /**
     * 图集纹素 → 天体方向（烘焙用）。
     *
     * 允许 `column / row` 越界 1 格：护边要的就是"该面坐标略微越界"的方向，
     * [TerrainChunkKey.faceDirection] 对 ±1 之外的 u/v 仍然给出合法方向
     * （立方面沿自身平面延伸），因此护边与面内内容连续。
     *
     * @param face 面编号 0..5
     * @param column 面内列号，`-1..faceSize`（−1 / faceSize 是护边）
     * @param row 面内行号，`-1..faceSize`
     * @param faceSize 每面边长（纹素）
     */
    fun directionOfTexel(face: Int, column: Int, row: Int, faceSize: Int): DoubleVec3 {
        val u01 = (column + 0.5) / faceSize
        val v01 = (row + 0.5) / faceSize
        return TerrainChunkKey.faceDirection(
            face = face,
            u = u01 * 2.0 - 1.0,
            v = v01 * 2.0 - 1.0,
        )
    }
}

/**
 * 立方球面内坐标（`u / v ∈ [-1,1]`，未量化）。
 *
 * @param face 面编号 0..5
 * @param u 横向坐标，−1 = 该面的 u 下界
 * @param v 纵向坐标，−1 = 该面的 v 下界
 */
data class CubeFaceCoordinates(val face: Int, val u: Double, val v: Double)
