package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.math.Vec3
import com.spacetraveler.predev.sky.render.ImageBuffer
import com.spacetraveler.predev.sky.sky.SkyModel
import com.spacetraveler.predev.sky.sky.SkyParameters
import com.spacetraveler.predev.sky.sky.SkyRenderOptions
import com.spacetraveler.predev.sky.sky.SkyRenderer
import kotlin.math.floor

/**
 * 一片"无限远"的弥散天：烘焙好的立方体贴图，按世界方向采样。
 *
 * ## 它负责什么、不负责什么
 *
 * - **负责**：银河带、尘埃、星云、团内弥漫光、远处成员星系 —— 这些是"分辨不出的光"，
 *   放在无限远不会因为相机移动而错位。
 * - **不负责**：能被分辨的星点。那些由 [StarParticleField] 以真实三维位置画，
 *   否则相机一平移就会露馅（"天是一堵墙"）。
 *
 * 这与父项目的分层一致：底图（贴图）+ 星点（几何/粒子）+ 深空（贴图）三层共用一套坐标。
 *
 * ## 为什么用立方体而不是等距圆柱
 *
 * 每帧要对 100 万像素做方向采样。等距圆柱需要 `atan2` / `asin`，
 * 立方体只需"选主轴 + 两次除法 + 双线性"，在纯 Kotlin 软件渲染里快一个量级。
 */
class BakedCube private constructor(
    val faceSize: Int,
    private val faces: Array<FloatArray>,
    /** 烘焙配方里的深空底色；混合两片天时先减掉它，避免底色被重复相加。 */
    val baseColor: LinearColor,
) {

    /**
     * 按世界方向采样。
     *
     * @param direction 任意非零方向（内部不归一化，只用各分量比值）
     * @return 线性光
     */
    fun sample(direction: Vec3): LinearColor {
        val absX = kotlin.math.abs(direction.x)
        val absY = kotlin.math.abs(direction.y)
        val absZ = kotlin.math.abs(direction.z)
        val faceIndex: Int
        val denominator: Double
        when {
            absX >= absY && absX >= absZ -> {
                faceIndex = if (direction.x >= 0.0) 0 else 1
                denominator = absX
            }
            absY >= absZ -> {
                faceIndex = if (direction.y >= 0.0) 2 else 3
                denominator = absY
            }
            else -> {
                faceIndex = if (direction.z >= 0.0) 4 else 5
                denominator = absZ
            }
        }
        val basis = FACE_BASES[faceIndex]
        val s = direction.dot(basis.right) / denominator
        val t = direction.dot(basis.up) / denominator
        return sampleFace(faceIndex, s, t)
    }

    /** 在某一面上做双线性采样；`s/t ∈ [-1,1]`。 */
    private fun sampleFace(faceIndex: Int, s: Double, t: Double): LinearColor {
        val size = faceSize
        val x = ((s + 1.0) * 0.5 * (size - 1)).coerceIn(0.0, (size - 1).toDouble())
        val y = ((1.0 - t) * 0.5 * (size - 1)).coerceIn(0.0, (size - 1).toDouble())
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val x1 = minOf(x0 + 1, size - 1)
        val y1 = minOf(y0 + 1, size - 1)
        val fx = x - x0
        val fy = y - y0
        val pixels = faces[faceIndex]

        fun channel(channelIndex: Int): Double {
            val c00 = pixels[(y0 * size + x0) * 3 + channelIndex]
            val c10 = pixels[(y0 * size + x1) * 3 + channelIndex]
            val c01 = pixels[(y1 * size + x0) * 3 + channelIndex]
            val c11 = pixels[(y1 * size + x1) * 3 + channelIndex]
            val top = c00 + (c10 - c00) * fx
            val bottom = c01 + (c11 - c01) * fx
            return top + (bottom - top) * fy
        }
        return LinearColor(channel(0), channel(1), channel(2))
    }

    companion object {
        /**
         * 与 [SkyRenderer.CubeFace] 同序的基：`right = faceUp × forward`，`up = forward × right`。
         *
         * 必须与烘焙时的 `directionForFace` 逐位一致，否则采出来的天会旋转 90° / 镜像。
         */
        private val FACE_BASES: List<FaceBasis> = SkyRenderer.CubeFace.entries.map { face ->
            val right = face.faceUp.cross(face.forward).normalized()
            val up = face.forward.cross(right).normalized()
            FaceBasis(forward = face.forward, right = right, up = up)
        }

        /**
         * 烘焙一片天。
         *
         * @param model 天球模型（星点亮度通常设为 0：可分辨星由粒子层负责）
         * @param faceSize 单面边长；256 适合交互，384 适合离线评审
         * @param supersample 每轴超采样数
         */
        fun bake(model: SkyModel, faceSize: Int = 256, supersample: Int = 1): BakedCube {
            require(faceSize >= 16) { "faceSize 太小：$faceSize" }
            val options = SkyRenderOptions(supersample = supersample, starsEnabled = false)
            val faces = Array(SkyRenderer.CubeFace.entries.size) { index ->
                val face = SkyRenderer.CubeFace.entries[index]
                val buffer: ImageBuffer = SkyRenderer.renderSkyCubeFace(model, face, faceSize, options).buffer
                val pixels = FloatArray(faceSize * faceSize * 3)
                for (y in 0 until faceSize) {
                    for (x in 0 until faceSize) {
                        val color = buffer.get(x, y)
                        val pixelIndex = (y * faceSize + x) * 3
                        pixels[pixelIndex] = color.r.toFloat()
                        pixels[pixelIndex + 1] = color.g.toFloat()
                        pixels[pixelIndex + 2] = color.b.toFloat()
                    }
                }
                pixels
            }
            return BakedCube(faceSize, faces, model.parameters.deepSpaceColor)
        }
    }

    /** 一面立方体的三轴基。 */
    private data class FaceBasis(val forward: Vec3, val right: Vec3, val up: Vec3)
}

/** 两片可切换的弥散天：星系内部 / 星系外虚空。 */
enum class SkyEnvironmentKind(val commandName: String) {
    /** 银河系内部：一条亮带 + 尘埃 + 星云。 */
    GALAXY("galaxy"),

    /** 星系外：无带，只有深空底色与远处成员星系。 */
    VOID("void"),
    ;

    companion object {
        /** 按命令行名解析；未知名字抛错。 */
        fun parse(name: String): SkyEnvironmentKind =
            entries.firstOrNull { it.commandName.equals(name, ignoreCase = true) }
                ?: error("未知天球环境 `$name`，可用：${entries.joinToString(", ") { it.commandName }}")
    }
}

/** 两片天的烘焙配方；集中在一处，改参数不用翻两个文件。 */
object SkyEnvironmentBaker {

    /**
     * 按环境生成配方。
     *
     * 星点数一律设为 0：可分辨星由 [StarParticleField] 画。若这里也烘星星，
     * 会出现"贴图里一颗、粒子里一颗"的双重计数，飞近时两套星对不上。
     *
     * 同样地，局部尘埃团与 HII 区也不烘：立方体贴图只有 256–384 面，这些细节
     * 在里面会变成一个"比一个像素还小"的脏点，反而破坏低频的银河带。
     *
     * @param galaxyBrightnessGain 星系贴片层（近邻 / 团成员 / 暗星系）的亮度增益。
     *   交互飞行默认调高到 2.4 以上：贴图里的星系在飞行视角下只占几个像素，
     *   按静态天球调好的面亮度会暗成"看不见的星斑"。
     */
    fun parametersFor(
        kind: SkyEnvironmentKind,
        seed: Long,
        galaxyBrightnessGain: Double = DEFAULT_FLIGHT_GALAXY_GAIN,
    ): SkyParameters = when (kind) {
        SkyEnvironmentKind.GALAXY -> SkyParameters.galaxy(seed).copy(
            starCount = 0,
            localDustCloudCount = 0,
            hiiCount = 0,
            globularCount = 0,
            galaxyBrightnessGain = galaxyBrightnessGain,
            // 让银道面与星场密度模型的 XZ 平面重合：带法线 = +Y。
            poleTiltDegrees = 0.0,
            poleRollDegrees = 0.0,
        )

        SkyEnvironmentKind.VOID -> SkyParameters.cluster(seed xor 0x5DEECE66DL).copy(
            starCount = 0,
            localDustCloudCount = 0,
            hiiCount = 0,
            globularCount = 0,
            clusterGalaxyCount = 420,
            clusterConcentration = 0.35,
            clusterCoreGlowDegrees = 14.0,
            intraClusterGlow = 0.03,
            galaxyBrightnessGain = galaxyBrightnessGain,
        )
    }

    /**
     * 交互 / 离线的缺省星系亮度增益。
     *
     * 3.0 ≈ 静态天球（`--galaxy-gain` 1.0）的 3 倍。2.4 时团成员在飞行画面里
     * 仍然只剩"一撮几乎看不见的灰"（实测：640×360 帧上多数成员拉伸后 < 4 px，
     * 乘 2.4 后显示值不到 0.12），调到 3.0 才认得出"那是个星系"，
     * 同时因为增益只作用于**星系贴片层**（不含银河带），带与深空底色不会被冲白。
     */
    const val DEFAULT_FLIGHT_GALAXY_GAIN: Double = 3.0

    /** 烘焙并返回立方体贴图。 */
    fun bake(
        kind: SkyEnvironmentKind,
        seed: Long,
        faceSize: Int = 256,
        supersample: Int = 1,
        galaxyBrightnessGain: Double = DEFAULT_FLIGHT_GALAXY_GAIN,
    ): BakedCube {
        val parameters = parametersFor(kind, seed, galaxyBrightnessGain)
        return BakedCube.bake(SkyModel(parameters), faceSize, supersample)
    }
}

/**
 * 两片天的合成：`base + 星系分量 × galaxyGain × (1-weight) + 虚空分量 × weight`。
 *
 * 弥散光是低频的，交叉混合不会出现"两张图鬼影"（那是**点状**星表才有的问题）。
 * 但运行时不要把两片不透明天球都挂成半透明实体 —— 排序不可控；
 * 正确做法是像这里一样在同一个 shader / 一次烘焙里混合。
 */
fun blendSky(
    galaxy: BakedCube,
    void: BakedCube,
    direction: Vec3,
    galaxyGain: Double,
    voidWeight: Double,
): LinearColor {
    val clampedGain = galaxyGain.coerceIn(0.0, 1.5)
    val clampedWeight = voidWeight.coerceIn(0.0, 1.0)
    val base = galaxy.baseColor
    val galaxyPart = (galaxy.sample(direction) - base) * (clampedGain * (1.0 - clampedWeight))
    val voidPart = (void.sample(direction) - base) * clampedWeight
    return base + galaxyPart + voidPart
}
