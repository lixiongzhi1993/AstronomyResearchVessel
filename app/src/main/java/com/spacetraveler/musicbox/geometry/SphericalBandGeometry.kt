package com.spacetraveler.musicbox.geometry

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * **球面带**（spherical band / zone）的顶点与三角形数据（纯函数，可 JVM 测）。
 *
 * ## 为什么需要它（2026-12-11 用户报「曲名带嵌进天体内看不到」）
 *
 * 旧的十条 HUD 带用 [UnitSphereGeometry] 的兄弟 `unitRingMesh`：一个**水平平面圆环**
 * （法线 `+Y`），摆到 `y = R·cos(polar)`、半径 `R·sin(polar)`。这在赤道附近成立，
 * 但球面在极角 `polar` 处的切平面法线是 `(sin polar, cos polar, 0)`，与 `+Y` 差一个
 * `polar` 角 —— 环越靠极区，斜交越严重：
 *
 * - 纬 5.74°（polar 84.3°）：近似水平，勉强贴合；
 * - 纬 64.16°（polar 25.8°）：环面与球面几乎垂直，**半个带宽直接切进球体内部**，
 *   外侧那一半又翘到空中。文字贴图在环的内侧，于是"看不见曲名"。
 *
 * 正确几何就是球面上的一圈**带**：两个相邻纬度之间的球面片段。它天然与球面相切，
 * 不可能嵌进球体。带只做一圈（沿经线 1 段），因为 2 cm 弧宽在 10 cm 球上只有 11.5°。
 *
 * ## 坐标与 UV（与 [UnitSphereGeometry] 同一约定）
 *
 * - 半径 1、`+Y` 为北极；`u = 经度 / 2π`（0 → 2π 对应 0 → 1），`v` 沿带从北到南 0 → 1；
 * - **UV 的朝向是"给外面的人读"的**（2026-12-12 用户报「曲名文字倒过来了」）：
 *   - `v`：**北缘 = 1、南缘 = 0**，与 [UnitSphereGeometry] 一致（位图第 0 行是文本顶部，
 *     平台把它绑在 `v = 1`）。旧实现写成北缘 `v = 0`，整段文字上下镜像；
 *   - `u`：**随经度递减**（`u_uv = 1 − 经度/2π`）。站在球外看经度 0 处的带，
 *     屏幕右方是 `−Z`，而经度增大朝 `+Z`；不反向就会左右镜像。
 *     两者一起错 = 整段文字转了 180°（用户看到的"倒过来"）。
 * - **位置**乘 [SURFACE_LIFT]（略高于球面，避免与球体表面 z-fighting 或共面闪烁）；
 * - **法线**取单位球面方向本身（外扩不改变法线）。
 *
 * @param surfaceLift 表面抬升系数（单位球半径的倍数）；`1.0` = 与球面共面
 */
object SphericalBandGeometryFactory {

    /**
     * 默认表面抬升：`1.004`。
     *
     * 0.10 m 半径上 = 0.4 mm。取值依据：低于人眼可见的浮起（0.4 mm ≈ 0.23° 视角），
     * 又足够避开 16 位深度缓冲在 0.5–2 m 视距下的共面抖动（实测同球面共面时
     * 会出现条纹状闪烁，抬 1 mm 内即可消失）。
     */
    const val SURFACE_LIFT: Float = 1.004f

    /** 顶点已乘 SURFACE_LIFT，按目标半径反算实体缩放，避免叠加抬升。 */
    fun scaleForRadius(radiusM: Float): Float = radiusM / SURFACE_LIFT

    /** 一整圈（弧度）。 */
    private const val TWO_PI: Float = (2.0 * PI).toFloat()

    /**
     * 圆弧的最小扫角（弧度）：约 0.23°。
     *
     * 进度填色在 `progress ≈ 0` 时不能生成零面积网格（平台建网格会失败），
     * 也不能看不见地"跳"过第一帧 —— 给一个极小的非零弧，材质本身就几乎透明。
     */
    private const val MIN_ARC_RAD: Float = 0.004f

    /**
     * 生成一圈球面带。
     *
     * @param polarCenterRad 带中心的极角（弧度，从**北极**算起，`0..π`）
     * @param widthRad 带的角宽（弧度）：沿经线方向，总宽（两侧各半）
     * @param segments 经度分段（≥ 3；48 段在 10 cm 球上每段 7.5°，字不会看出折线）
     * @param surfaceLift 表面抬升系数（见 [SURFACE_LIFT]）
     * @return 与 [UnitSphereGeometry] 同结构的数据（索引已按"逆时针朝外"排好）
     */
    fun create(
        polarCenterRad: Float,
        widthRad: Float,
        segments: Int,
        surfaceLift: Float = SURFACE_LIFT,
    ): UnitSphereGeometry = build(polarCenterRad, widthRad, 0f, TWO_PI, segments, surfaceLift)

    /**
     * 生成**一段**球面带（圆弧）：进度填色用（2026-12-12 需求 4/5）。
     *
     * 与 [create] 同一份顶点 / 绕序 / 抬升，只是经度从 [startLongitudeRad] 起只铺 [sweepRad]。
     * 段数由调用方按弧长给（填色每次重建都会换网格，段数与扫过的角度成正比即可）。
     *
     * @param startLongitudeRad 弧的起始经度（弧度，`0..2π`，随进度移动）
     * @param sweepRad 扫过的角度（弧度，`0..2π`）；`≤ 0` 时返回退化为零顶点的空几何会
     *   让平台建网格失败，所以调用方必须先判"有没有进度"
     * @return 与 [UnitSphereGeometry] 同结构的数据
     */
    fun createArc(
        polarCenterRad: Float,
        widthRad: Float,
        startLongitudeRad: Float,
        sweepRad: Float,
        segments: Int,
        surfaceLift: Float = SURFACE_LIFT,
    ): UnitSphereGeometry =
        build(
            polarCenterRad = polarCenterRad,
            widthRad = widthRad,
            startLongitudeRad = startLongitudeRad,
            sweepRad = sweepRad.coerceIn(MIN_ARC_RAD, TWO_PI),
            segments = segments.coerceAtLeast(2),
            surfaceLift = surfaceLift,
        )

    /**
     * 顶点 / 索引的唯一生成处（整圈与圆弧共用）。
     *
     * @param startLongitudeRad 弧的起始经度（弧度）
     * @param sweepRad 扫过的角度（弧度）
     */
    private fun build(
        polarCenterRad: Float,
        widthRad: Float,
        startLongitudeRad: Float,
        sweepRad: Float,
        segments: Int,
        surfaceLift: Float,
    ): UnitSphereGeometry {
        require(segments >= 2) { "segments 至少要 2（当前 $segments）" }
        require(widthRad > 0f) { "带宽必须为正（当前 $widthRad）" }

        val half = widthRad * 0.5f
        val top = (polarCenterRad - half).coerceIn(0f, PI.toFloat())
        val bottom = (polarCenterRad + half).coerceIn(0f, PI.toFloat())

        val stride = segments + 1
        val vertexCount = stride * 2
        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val uvs = FloatArray(vertexCount * 2)

        var vertex = 0
        for (ring in 0..1) {
            val polar = if (ring == 0) top else bottom
            val sinPolar = sin(polar)
            val cosPolar = cos(polar)
            // v: 北缘 = 1、南缘 = 0（位图第 0 行 = 文本顶部，平台绑在 v=1）。
            // 旧实现是北缘 0 / 南缘 1，整段曲名上下镜像（2026-12-12 真机）。
            val v = if (ring == 0) 1f else 0f
            for (segment in 0..segments) {
                val t = segment.toFloat() / segments
                // 经度沿弧展开：整圈时 t 走满 0..2π，圆弧时只走 sweep
                val longitude = startLongitudeRad + t * sweepRad
                val nx = sinPolar * cos(longitude)
                val ny = cosPolar
                val nz = sinPolar * sin(longitude)
                val base = vertex * 3
                positions[base] = nx * surfaceLift
                positions[base + 1] = ny * surfaceLift
                positions[base + 2] = nz * surfaceLift
                normals[base] = nx
                normals[base + 1] = ny
                normals[base + 2] = nz
                val uvBase = vertex * 2
                // u 随经度递减：站在球外看，经度增大朝屏幕左侧（见类注释）
                uvs[uvBase] = 1f - t
                uvs[uvBase + 1] = v
                vertex++
            }
        }

        val indices = IntArray(segments * 6)
        var cursor = 0
        for (segment in 0 until segments) {
            val a = segment
            val b = a + stride
            // 与 UnitSphereGeometry 同一绕序（逆时针朝外）
            indices[cursor++] = a
            indices[cursor++] = a + 1
            indices[cursor++] = b
            indices[cursor++] = a + 1
            indices[cursor++] = b + 1
            indices[cursor++] = b
        }
        return UnitSphereGeometry(positions, normals, uvs, indices)
    }
}
