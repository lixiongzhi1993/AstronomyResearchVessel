package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** 单位体积里的雾片与微光。微光只参加绘制，永远不写入结构表或拾取列表。 */
internal data class ImmersiveParticle(
    val center: Vec3,
    val radius: Float,
    val color: ImmersiveFogColor,
    val opacity: Float,
    val spin: Float = 0f,
)

/** 一个实体一份缓存。只在换结构时采样，眼位、平移、缩放与淡入淡出都不重新抽样。 */
internal class ImmersiveField {
    private var source: ImmersiveSceneFog? = null
    var disk: ImmersiveDisk? = null
        private set
    var clouds: List<ImmersiveParticle> = emptyList()
        private set
    var stars: List<ImmersiveParticle> = emptyList()
        private set

    fun prepare(fog: ImmersiveSceneFog) {
        val old = source
        if (old != null && old.seed == fog.seed && old.shape == fog.shape && old.axis == fog.axis &&
            old.palette == fog.palette && old.flatten == fog.flatten && old.fitInside == fog.fitInside
        ) return
        source = fog
        val spiral = if (fog.shape == ImmersiveFogShape.DISK && fog.flatten == GALAXY_DISK_FLATTEN) {
            ImmersiveDisk(fog.seed)
        } else null
        disk = spiral
        val rng = Random(fog.seed)
        val axis = fog.axis.normalized().takeIf { it.lengthSquared() > 0f } ?: Vec3.UP
        val u = Vec3.cross(if (abs(axis.y) > 0.9f) Vec3.RIGHT else Vec3.UP, axis).normalized()
        val v = Vec3.cross(axis, u)
        val strands = Array(7) { rng.direction() }
        val count = when (fog.shape) {
            ImmersiveFogShape.SPHERE -> 24
            ImmersiveFogShape.DISK -> 44
            else -> 56
        }
        clouds = List(count) { index ->
            val t = rng.nextFloat()
            val point = when (fog.shape) {
                ImmersiveFogShape.SPHERE -> rng.direction() * (0.12f + t * 0.45f)
                ImmersiveFogShape.CUBE -> rng.direction() * sqrt(t) * 0.85f
                ImmersiveFogShape.DISK -> {
                    val r = sqrt(t) * 0.9f
                    val height = (rng.nextFloat() - 0.5f) * fog.flatten
                    if (spiral != null) spiral.point(index % 2, r.toDouble(), (rng.nextFloat() - 0.5) * 0.54, height.toDouble())
                    else {
                        val angle = rng.nextFloat() * 6.283185f
                        (u * cos(angle) + v * sin(angle)) * r + axis * height
                    }
                }
                ImmersiveFogShape.FILAMENT -> {
                    // 每条丝共享主轴，沿程轻微弯曲，避免七条直线汇成过亮的中心。
                    val k = index % strands.size
                    val r = (index / strands.size + 1.2f + 0.5f * t) / 9.6f
                    val bend = strands[(k + 1) % strands.size] * (0.18f * sin(r * 5f + k))
                    strands[k] * r + bend + rng.direction() * 0.045f
                }
            }
            val distance = point.length().coerceIn(0f, 1f)
            val wide = index % 3 == 0
            val size = (if (wide) 0.31f else 0.16f) * (0.8f + 0.4f * rng.nextFloat())
            // 选中雾连同四角收进光圈，过渡时和实体一起缩放。
            val fit = if (fog.fitInside) minOf(1f, 0.97f / (point.length() + size * 1.415f)) else 1f
            val tint = if (spiral != null) {
                if (distance < 0.22f) GOLD else if (index % 5 == 0) ROSE else ICE
            } else fog.palette.inner.lerp(fog.palette.outer, distance * 0.80f)
                .lerp(if (index % 4 == 0) ROSE else ICE, if (wide) 0.30f else 0.17f)
            val opacity = fog.palette.density * (if (wide) 0.19f else 0.54f) * (1f - 0.5f * distance)
            ImmersiveParticle(point * fit, size * fit, tint, opacity, rng.nextFloat() * 6.283185f)
        }
        // 一部分微光沿着雾丝聚集，一部分占据更大纵深。预览和初始壳有独立图元。
        val budget = when {
            fog.fitInside || fog.shape == ImmersiveFogShape.SPHERE -> 0
            fog.shape == ImmersiveFogShape.DISK && fog.flatten <= ECLIPTIC_FLATTEN -> 96
            else -> STAR_BUDGET
        }
        stars = List(budget) { index ->
            val point = if (index % 3 == 0) {
                rng.direction() * sqrt(rng.nextFloat()) * 0.98f
            } else {
                val cloud = clouds[index % count]
                cloud.center + rng.direction() * (cloud.radius * rng.nextFloat() * 0.8f)
            }
            val energy = rng.nextFloat().let { it * it * it }
            val tint = when (rng.nextInt(8)) {
                0 -> GOLD
                1, 2 -> ICE
                else -> PEARL
            }
            ImmersiveParticle(point, 0.007f + energy * 0.014f, tint, 0.35f + sqrt(energy) * 0.65f)
        }
    }

    private fun Random.direction(): Vec3 {
        val y = nextFloat() * 2f - 1f
        val angle = nextFloat() * 6.283185f
        val r = sqrt(1f - y * y)
        return Vec3(r * cos(angle), y, r * sin(angle))
    }

    companion object {
        const val STAR_BUDGET = 384
        private val ICE = ImmersiveFogColor(0.34f, 0.68f, 1f)
        private val ROSE = ImmersiveFogColor(0.97f, 0.37f, 0.56f)
        private val GOLD = ImmersiveFogColor(1f, 0.72f, 0.40f)
        private val PEARL = ImmersiveFogColor(0.80f, 0.89f, 1f)
    }
}

/** 同一批面片共用的几何判据。所有输入都在立方体坐标中，单位为米。 */
internal class ImmersiveFieldView(
    val eye: Vec3,
    val offset: Vec3,
    val scale: Float,
    val half: Float,
    /** 收进单位球内的选中雾，缩放不会改变各片的相对半径。 */
    val fitted: Boolean = false,
    /** 与面片顶点同一坐标系的局部空洞。 */
    val cut: ImmersiveCell? = null,
    val focus: ImmersiveFocus? = null,
) {
    val localEye = (eye - offset) / scale

    /** 靠近六面时收细，眼睛穿过雾片时渐隐，限制贴脸的透明像素开销。 */
    fun radius(center: Vec3, requested: Float): Float {
        val p = center * scale + offset
        val margin = half - max(abs(p.x), max(abs(p.y), abs(p.z)))
        if (margin <= 0f) return 0f
        // 圆形贴图在任一轴上的投影至多为半径。近裁剪面前不允许雾片占满双眼。
        val clearance = focus?.clearance(p) ?: Float.POSITIVE_INFINITY
        if (clearance <= 0f) return 0f
        val nearLimit = ((p - eye).length() - 0.045f).coerceAtLeast(0f) * 0.55f
        return minOf(requested, minOf(margin, clearance, nearLimit) / scale)
    }

    /** 根节点每帧连续变换。仅视差或可见范围变化到足以影响面片时才重新投影。 */
    fun needsProjection(previous: ImmersiveFieldView?): Boolean {
        if (previous == null || half != previous.half || fitted != previous.fitted || cut != previous.cut) return true
        if (fitted && contains(1f) && previous.contains(1f)) {
            // 远处的同心展开仅靠变换。由视角与视半径控制近场视差，不按每 4.5% 重传一次。
            val distance = localEye.length()
            val oldDistance = previous.localEye.length()
            if (distance > 1.5f && oldDistance > 1.5f) {
                return abs(1f / distance - 1f / oldDistance) > 0.15f ||
                    Vec3.dot(localEye, previous.localEye) < 0.997f * distance * oldDistance
            }
        }
        return abs(scale / previous.scale - 1f) >= 0.045f ||
            offset.distanceTo(previous.offset) >= 0.025f ||
            eye.distanceTo(previous.eye) >= 0.055f
    }

    fun contains(radius: Float): Boolean = maxOf(abs(offset.x), abs(offset.y), abs(offset.z)) + radius * scale <= half
}
