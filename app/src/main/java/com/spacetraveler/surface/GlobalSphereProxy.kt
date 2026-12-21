package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.planet.BodyScale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 无法加载着色器时，直接用现成的等距圆柱反照率图，不把它当成立方球图集。
 * 经度零点在体固系 +Z，北极为 v=0。接缝复制顶点，保证没有跨整张图插值的三角形。
 * 顶点只带光照，位置和主星方向都在天球系。两档各 3968 / 16128 个三角形。
 */
internal fun globalSphereProxy(
    subdivision: Int,
    body: BodyScale,
    sun: DoubleVec3,
    frame: SkyToBodyFrame,
): SphereProxyMesh {
    require(subdivision in 4..5)
    val rows = 2 shl subdivision
    val columns = 2 * rows
    val stride = columns + 1
    val count = stride * (rows + 1)
    val positions = FloatArray(count * 3)
    val colors = FloatArray(count * 3)
    val uv = FloatArray(count * 2)
    val indices = IntArray((rows - 1) * columns * 6)
    val east = DoubleArray(stride) { sin((it % columns * 2.0 / columns - 1.0) * PI) }
    val forward = DoubleArray(stride) { cos((it % columns * 2.0 / columns - 1.0) * PI) }
    var next = 0
    for (y in 0..rows) {
        val lat = (0.5 - y.toDouble() / rows) * PI
        val radius = if (y == 0 || y == rows) 0.0 else cos(lat)
        val height = sin(lat)
        for (x in 0..columns) {
            val i = y * stride + x
            val n = frame.toSky(DoubleVec3(radius * east[x], height, radius * forward[x]))
            positions[i * 3] = n.x.toFloat()
            positions[i * 3 + 1] = n.y.toFloat()
            positions[i * 3 + 2] = n.z.toFloat()
            val light = SphereProxy.shadeOnlyAt(body, sun, n)
            colors[i * 3] = light.red
            colors[i * 3 + 1] = light.green
            colors[i * 3 + 2] = light.blue
            uv[i * 2] = x.toFloat() / columns
            uv[i * 2 + 1] = y.toFloat() / rows
            if (x == columns || y == rows) continue
            if (y > 0) {
                indices[next++] = i
                indices[next++] = i + stride
                indices[next++] = i + 1
            }
            if (y < rows - 1) {
                indices[next++] = i + 1
                indices[next++] = i + stride
                indices[next++] = i + stride + 1
            }
        }
    }
    return SphereProxyMesh(positions, positions.copyOf(), colors, indices, uv)
}
