package com.spacetraveler.surface

import com.spacetraveler.celestial.ring.RingSampler
import com.spacetraveler.celestial.ring.RingSystemSpec
import com.spacetraveler.math.DoubleVec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * T1 带的**星环代理**网格（扁平环面，行星半径单位）。
 *
 * ## 为什么是"烘进顶点的扁平环"，而不是逐像素体积积分
 *
 * `celestial/ring/RingOptics.shade` 是**逐像素 CPU 体积积分**，那是子项目离屏出图
 * 的路径，一体机跑不动（见 ADR-0021 §2「父项目的渲染通道是 SDK 材质」）。
 * 本类按 ADR-0021 阶段 D 的口径「星环按 `ring/RingOptics` 的**分布模型**上几何」：
 * 把 `RingSampler` 的径向剖面（环纹 / 团块 / 边缘淡出）与 `sunLight`（受光 + 行星影）
 * **烘进环面顶点的 RGBA**，配透明 `UnlitMaterial` 一次画出来。与 `SphereProxy` 同一个
 * 「CPU 烘顶点色 → SDK 材质」通路（`gpu-dual-path.mdc` 模拟器版默认）。
 *
 * ## 单位与朝向
 *
 * 网格在**行星半径单位**里建（行星半径 = 1），与 `SphereProxy` 的单位球同源：
 * 集成时和球面代理放在同一位置、乘同一个 `radiusM` 缩放，环就正好套在行星赤道面。
 * 环面法线 = `RingSystemSpec.pole`（默认 `(0,1,0)`），与球面代理的纬向带轴一致，
 * 所以"环的朝向"与"条带的纬度轴"天然对齐（首版不做自转轴倾角，见未决问题）。
 *
 * ## 首版的取舍
 *
 * - **单面**：环面法线 +pole 一侧可见；飞船默认从黄道面稍上方接近，看的是 +pole 面。
 *   双面（背面也画）留到需要"从环下穿过去"时再补。
 * - **不叠加距离雾**：与球面代理同理，雾由外层背景 / 收边负责。
 *
 * @param positions 环面顶点位置（行星半径单位），每顶点 3 分量
 * @param normals 环面法线（= 环轴，恒定），每顶点 3 分量
 * @param colors 顶点色（线性 RGBA），每顶点 4 分量；alpha = 该顶点的环覆盖率（0–1）
 * @param indices 三角形索引（CCW 为 +pole 正面）
 */
class RingProxyMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val colors: FloatArray,
    val indices: IntArray,
    val uv: FloatArray? = null,
) {
    /** 顶点数。 */
    val vertexCount: Int get() = positions.size / 3

    /** 三角形数。 */
    val triangleCount: Int get() = indices.size / 3

    /** 一行说明，用于日志与预算核对。 */
    fun describe(): String = "星环代理 · 顶点 $vertexCount · 三角形 $triangleCount"
}

/**
 * T1 星环代理的生成器。
 *
 * 细分不随距离换档（环是静态几何，一次建好整会话复用，见 [RingProxy.RADIAL_SEGMENTS] 的
 * 注释）：径向 64 段足够表达土星环的卡西尼缝与环纹（环纹最短周期约 0.042 R，64 段在
 * 1.1 R 宽的环上每段约 0.017 R，约 2.5 样本/周期）；角向 96 段在 60° 张角下每段 3.75°，
 * 与球面代理 L4 的 4.3° 顶点间距同量级。
 */
object RingProxy {

    /** 径向段数（内缘到外缘均分）。环纹是径向变化的，这一维决定环纹能不能被看见。 */
    const val RADIAL_SEGMENTS = 64

    /** 角向段数（一整圈均分）。决定环的圆滑度。 */
    const val ANGULAR_SEGMENTS = 96

    /**
     * 构建星环代理网格。
     *
     * @param system 星环系统（半径是行星半径倍数，来自 `celestial/ring`）
     * @param sunDirection 指向主星的方向（单位向量，环面坐标系）；[DoubleVec3.ZERO] 退化为环境光
     * @return 扁平环面网格，顶点色已含「径向剖面 × 环带不透明度 × 反照率 × 受光」
     */
    fun textured(u: DoubleVec3, v: DoubleVec3, inner: Double, outer: Double): RingProxyMesh {
        val count = 256
        val n = (count + 1) * 2
        val pos = FloatArray(3 * n)
        val normals = FloatArray(3 * n)
        val uv = FloatArray(2 * n)
        val pole = u.cross(v).normalized()
        for (j in 0..count) {
            val angle = 2 * Math.PI * j / count
            val dir = u * kotlin.math.cos(angle) + v * kotlin.math.sin(angle)
            for (k in 0..1) {
                val idx = 2*j + k
                val p = dir * if (k == 0) inner else outer
                pos[3*idx] = p.x.toFloat()
                pos[3*idx+1] = p.y.toFloat()
                pos[3*idx+2] = p.z.toFloat()
                normals[3*idx] = pole.x.toFloat()
                normals[3*idx+1] = pole.y.toFloat()
                normals[3*idx+2] = pole.z.toFloat()
                uv[2*idx] = k.toFloat()
                uv[2*idx+1] = j.toFloat()/count
            }
        }
        val order = intArrayOf(0,1,2,2,1,3)
        return RingProxyMesh(pos, normals, FloatArray(n*4) { 1f },
            IntArray(count*6) { 2*(it/6)+order[it%6] }, uv)
    }

    fun build(system: RingSystemSpec, sunDirection: DoubleVec3): RingProxyMesh {
        val sampler = RingSampler(system)
        val axis = sampler.axis

        // 环面内的一对正交基（与 `RingSampler` 的约定一致：axis 接近 +Y 时用 +X/+Z）。
        // `sampler.density` 只需要"点在环面上、半径正确"，对整圈环（Saturn/Uranus 都是整圈）
        // 它不关心我选哪对基；选 +X/+Z 纯粹是为了让顶点绕向可控、可断言。
        val reference = if (abs(axis.y) < 0.9) DoubleVec3(0.0, 1.0, 0.0) else DoubleVec3(1.0, 0.0, 0.0)
        var basisA = (reference - axis * reference.dot(axis)).normalized()
        if (basisA.lengthSquared() < 1e-9) basisA = DoubleVec3(1.0, 0.0, 0.0)
        val basisB = axis.cross(basisA).normalized()

        val inner = system.innerRadius
        val outer = system.outerRadius
        val vertexCount = (RADIAL_SEGMENTS + 1) * ANGULAR_SEGMENTS

        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val colors = FloatArray(vertexCount * 4)
        val indices = IntArray(RADIAL_SEGMENTS * ANGULAR_SEGMENTS * 6)

        var v = 0
        for (radial in 0..RADIAL_SEGMENTS) {
            val radius = inner + (outer - inner) * radial / RADIAL_SEGMENTS
            for (angular in 0 until ANGULAR_SEGMENTS) {
                val theta = 2.0 * PI * angular / ANGULAR_SEGMENTS
                val point = basisA * (radius * cos(theta)) + basisB * (radius * sin(theta))
                val base = v * 3
                positions[base] = point.x.toFloat()
                positions[base + 1] = point.y.toFloat()
                positions[base + 2] = point.z.toFloat()
                normals[base] = axis.x.toFloat()
                normals[base + 1] = axis.y.toFloat()
                normals[base + 2] = axis.z.toFloat()

                val color = vertexColorAt(sampler, system, point, sunDirection)
                val colorBase = v * 4
                colors[colorBase] = color[0]
                colors[colorBase + 1] = color[1]
                colors[colorBase + 2] = color[2]
                colors[colorBase + 3] = color[3]
                v++
            }
        }

        // 四角网格 → 两个三角形；绕向让 +pole 一侧为正面（CCW）。
        var t = 0
        for (radial in 0 until RADIAL_SEGMENTS) {
            for (angular in 0 until ANGULAR_SEGMENTS) {
                val nextAngular = (angular + 1) % ANGULAR_SEGMENTS
                val a = radial * ANGULAR_SEGMENTS + angular
                val b = radial * ANGULAR_SEGMENTS + nextAngular
                val c = (radial + 1) * ANGULAR_SEGMENTS + nextAngular
                val d = (radial + 1) * ANGULAR_SEGMENTS + angular
                indices[t++] = a
                indices[t++] = b
                indices[t++] = c
                indices[t++] = a
                indices[t++] = c
                indices[t++] = d
            }
        }

        return RingProxyMesh(positions = positions, normals = normals, colors = colors, indices = indices)
    }

    /**
     * 单个环面顶点的 RGBA（线性色 + 覆盖率），供 [build] 与单测使用。
     *
     * 覆盖多条环带重叠时**按不透明度加权叠加**：色相是各环带的加权平均，
     * alpha 是总覆盖率（封顶 1）。这样一条光线穿过环带看到的是"多段尘层叠起来"，
     * 而不是只取最近那条环带（后者会在卡西尼缝附近出现硬切）。
     *
     * @return `[r, g, b, a]`，线性色；`a` ∈ [0, 1]
     */
    fun vertexColorAt(
        sampler: RingSampler,
        system: RingSystemSpec,
        point: DoubleVec3,
        sunDirection: DoubleVec3,
    ): FloatArray {
        var weightSum = 0.0
        var alphaSum = 0.0
        var r = 0.0
        var g = 0.0
        var b = 0.0
        for (bandIndex in system.bands.indices) {
            val band = system.bands[bandIndex]
            // `density` 在 h=0 处 = 径向剖面（环纹 × 团块 × 边缘淡出），不含 dustDensity。
            val density = sampler.density(bandIndex, point)
            if (density <= 0.0) continue
            val light = sampler.sunLight(point, sunDirection)
            val weight = density * band.opacity
            weightSum += weight
            alphaSum += weight
            // 表面色 = 环带基色 × 反照率 × 受光（与 `RingOptics` 的尘埃发光同源）。
            r += band.color.r * band.albedo * light * weight
            g += band.color.g * band.albedo * light * weight
            b += band.color.b * band.albedo * light * weight
        }
        if (weightSum > 1e-9) {
            r /= weightSum
            g /= weightSum
            b /= weightSum
        } else {
            r = 0.0
            g = 0.0
            b = 0.0
        }
        return floatArrayOf(
            r.toFloat(),
            g.toFloat(),
            b.toFloat(),
            alphaSum.coerceIn(0.0, 1.0).toFloat(),
        )
    }
}
