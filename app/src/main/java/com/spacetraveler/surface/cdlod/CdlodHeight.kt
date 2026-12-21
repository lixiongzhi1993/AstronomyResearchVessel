package com.spacetraveler.surface.cdlod

import com.spacetraveler.celestial.noise.TcHashU32
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.SurfaceDrawDistance
import com.spacetraveler.surface.SurfaceFrame

/**
 * 同一接触面派生的选级相机与显示比例。飞控、噪声和光照始终用物理米；
 * 只把最终几何放进天空层之前，不能把压缩后的距离拿去选级。
 */
class CdlodView(frame: SurfaceFrame, eyeAboveGroundM: Double) {
    /** 天体固定系，米。把接触面平移到参考球上，否则山顶/盆地停靠仍会按数公里选级。 */
    val cameraBodyM: DoubleVec3 = frame.anchorDirection * (frame.bodyRadiusM + eyeAboveGroundM)

    /** 地平线带余量的覆盖距离（米），与 SurfaceSkyDistance 使用相同的物理输入。 */
    private val reachM = SurfaceDrawDistance.horizonReachM(frame.bodyRadiusM, eyeAboveGroundM)

    /** 相对观察点统一缩放，保角径且在贴地时精确为 1；不改变任何世界位置。 */
    val renderScale = minOf(1.0, DEPTH_SORTING_LIMIT_M / reachM)

    private companion object {
        /** KB 06 §4.0.6：需要深度排序的几何限于 40 km；天空层的覆盖上限不能用作排序预算。 */
        const val DEPTH_SORTING_LIMIT_M = 40_000.0
    }
}

/**
 * CDLOD 顶点着色器的**几何段高度函数 CPU 参考**（Float32 位对位，纯函数，JVM 可测）。
 *
 * ## 它是什么
 *
 * 与 `editor-asset/.../cdlodVertex.glsl` 里的 `cdHashU32` / `cdHash01` / `cdSmooth` /
 * `cdCellNoise` / `cdFbm3` / `cdRidged3` / `cdHeight` **逐式对照**，且用 Kotlin 的
 * `Float`（IEEE 754 单精度）逐位模拟 GPU 的 `float` 运算。改 GLSL 一边必须改这一边
 * （`gpu-dual-path.mdc` 的 JVM 侧）。
 *
 * ## R2 起：单一实现落在 [TcHashU32]
 *
 * R2 之前本对象自己实现了 3 段低频（R1 占位）。R2 起**几何段 12 段（BANDS 0..11，含
 * 山脊 band 2 / 3）的唯一实现**落在 `celestial.noise.TcHashU32`（叶子包，碰撞与渲染参考
 * 共用，避免 `surface ↔ celestial` 循环依赖）；本对象是它的**薄别名**，保留"CDLOD 高度
 * 参考"这个语义名与既有调用方。
 *
 * @see CdlodVertexProject 球面投影的 CPU 参考（与它共用本高度函数）
 * @see TcHashU32 几何段 32 位噪声的唯一实现（碰撞同源，v3 §3.3 / §3.5）
 */
object CdlodHeight {

    /** 几何段 12 段频带表（委托 [TcHashU32.VERTEX_BANDS]）。 */
    val VERTEX_BANDS: List<TcHashU32.VertexBand> get() = TcHashU32.VERTEX_BANDS

    /** 32 位 3-octave fBm 的实测均值（委托 [TcHashU32.FBM3_MEAN]）。 */
    const val FBM3_MEAN: Float = TcHashU32.FBM3_MEAN

    /** 32 位 3-octave fBm 的实测标准差（委托 [TcHashU32.FBM3_SIGMA]）。 */
    const val FBM3_SIGMA: Float = TcHashU32.FBM3_SIGMA

    /** 32 位 3-octave 脊状噪声的实测均值（委托 [TcHashU32.RIDGED3_MEAN]）。 */
    const val RIDGED3_MEAN: Float = TcHashU32.RIDGED3_MEAN

    /** 32 位 3-octave 脊状噪声的实测标准差（委托 [TcHashU32.RIDGED3_SIGMA]）。 */
    const val RIDGED3_SIGMA: Float = TcHashU32.RIDGED3_SIGMA

    /**
     * 单位方向 → 几何段高度（米，零均值 1σ 归一化，**未减海平面**）。
     *
     * 仅对应 `cdHeight` 的全频原始噪声和，不含距离权重、3σ 归一化、DEM 与地貌。
     *
     * @param dx 天体坐标系方向 X 分量（单位向量）
     * @param dy 方向 Y 分量
     * @param dz 方向 Z 分量
     * @param bodySeed24 [TcHashU32.foldBodySeed24] 的 24 位折叠天体种子
     */
    fun vertexHeightM(dx: Float, dy: Float, dz: Float, bodySeed24: Int): Float =
        TcHashU32.vertexHeightM(dx, dy, dz, bodySeed24)
}
