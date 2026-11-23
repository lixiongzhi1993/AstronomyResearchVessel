package com.spacetraveler.starmap

import kotlin.math.exp
import kotlin.math.min

/**
 * 体积雾走哪一版。
 *
 * 模拟器版用透明网格，能在当前模拟器里看。真机版是同一套密度的视线步进，
 * 等着色器资源绑上再切。组合根只读 [StarMapVolumeFog.ACTIVE_PATH]。
 */
enum class StarMapFogPath {

    /** 当前模拟器默认：半透明密度薄片，不加载自定义着色器。 */
    EMULATOR,

    /** 真机：沿视线对密度场积分。资源未绑定时退回 [EMULATOR]。 */
    DEVICE_GPU,
}

/**
 * 一次视线步进的结果，单位和着色器里要写的是同一套数。
 *
 * @param red 累积后的红（0–1）
 * @param green 累积后的绿（0–1）
 * @param blue 累积后的蓝（0–1）
 * @param alpha 覆盖度，不超过 [GpuVolumeFog.MAX_ALPHA]（60% 透明度 = 0.40）
 */
class FogMarchSample(
    val red: Float,
    val green: Float,
    val blue: Float,
    val alpha: Float,
)

/**
 * 体积雾的组合根开关，外加两版的入口。
 *
 * 改 [ACTIVE_PATH] 就换版。着色器没绑上时 [resolvedPath] 仍是模拟器版。
 */
object StarMapVolumeFog {

    /**
     * 现在用哪一版。
     *
     * 保持 [StarMapFogPath.EMULATOR]：真机着色器资源还没有，切过去也会被退回。
     */
    val ACTIVE_PATH: StarMapFogPath = StarMapFogPath.EMULATOR

    /**
     * 实际采用的路径。
     *
     * @param requested 组合根想要的路径
     * @param shaderBound 真机着色器资源是否已经绑上
     */
    fun resolvedPath(requested: StarMapFogPath, shaderBound: Boolean): StarMapFogPath {
        if (requested == StarMapFogPath.DEVICE_GPU && shaderBound) return StarMapFogPath.DEVICE_GPU
        return StarMapFogPath.EMULATOR
    }

    /**
     * 这一帧的密度场。模拟器把它切成薄片；真机着色器未绑上时也走这份格子。
     *
     * @param catalog 星系群表（质量沉积）
     * @param view 当前视角
     * @param volume 统计延续。还没读完时只沉积星系群
     */
    fun field(
        catalog: ChartCatalog,
        view: StarMapView,
        volume: ChartTracerVolume? = null,
    ): DensityVolume {
        // 两版读同一份格子。着色器绑上之后替换的是绘制，不是再叠一层圆斑。
        return StarMapDensityField.build(catalog, view, volume)
    }
}

/**
 * 体积雾覆盖度上限的旧名字。
 *
 * 圆斑路径已经删掉。新的上限在 [StarMapDensityField.MAX_ALPHA]，这里留同名常量，
 * 真机步进仍然对着它封顶。
 */
object CpuVolumeFog {

    /** 覆盖度上限。60% 透明度 = 还剩 0.40 的不透明。 */
    const val MAX_ALPHA: Float = StarMapDensityField.MAX_ALPHA
}

/**
 * 真机版的视线步进。数字和将来的着色器必须一致，所以先在 JVM 里锁住。
 *
 * 密度是星系位置上的高斯核。没有自定义着色器时不画网格，由 [StarMapVolumeFog]
 * 退回模拟器版。
 */
object GpuVolumeFog {

    /** 与模拟器版相同的覆盖度上限。 */
    const val MAX_ALPHA: Float = CpuVolumeFog.MAX_ALPHA

    /** 一颗星系的雾有多宽（Mpc）。350：邻近的几颗会叠成一团，几百 Mpc 外就淡了。 */
    const val KERNEL_SIGMA_MPC: Double = 350.0

    /** 步进段数。着色器里用同一个数，避免两版浓淡对不上。 */
    const val MARCH_STEPS: Int = 24

    /**
     * 沿一条视线积分。
     *
     * @param eyeMpc 眼睛（Mpc）
     * @param directionUnit 单位方向
     * @param galaxiesMpc 星系位置（密度中心）
     * @param marchLengthMpc 积分长度（Mpc）
     * @return 这条线上的颜色和覆盖度
     */
    fun march(
        eyeMpc: ChartVector,
        directionUnit: ChartVector,
        galaxiesMpc: List<ChartVector>,
        marchLengthMpc: Double,
    ): FogMarchSample {
        if (galaxiesMpc.isEmpty() || marchLengthMpc <= 0.0) {
            return FogMarchSample(0f, 0f, 0f, 0f)
        }
        val step = marchLengthMpc / MARCH_STEPS
        val sigma2 = 2.0 * KERNEL_SIGMA_MPC * KERNEL_SIGMA_MPC
        var transmittance = 1.0
        var red = 0.0
        var green = 0.0
        var blue = 0.0
        for (index in 0 until MARCH_STEPS) {
            val distance = (index + 0.5) * step
            val position = eyeMpc + directionUnit * distance
            var density = 0.0
            for (galaxy in galaxiesMpc) {
                val offset = position - galaxy
                density += exp(-offset.lengthSquared() / sigma2)
            }
            val absorb = (1.0 - exp(-density * step / KERNEL_SIGMA_MPC)).coerceIn(0.0, 0.35)
            red += transmittance * (186.0 / 255.0) * absorb
            green += transmittance * (150.0 / 255.0) * absorb
            blue += transmittance * absorb
            transmittance *= 1.0 - absorb
            if (transmittance < 0.02) break
        }
        val alpha = (1.0 - transmittance).coerceIn(0.0, MAX_ALPHA.toDouble())
        return FogMarchSample(red.toFloat(), green.toFloat(), blue.toFloat(), alpha.toFloat())
    }
}

/**
 * 真机着色器还没从 Spatial Editor 导出。
 *
 * [isBound] 为 false 时组合根不调用 [cloud]。绑上之后这里改成加载那份资源，
 * 而不是再画一层模拟器雾。
 */
object GpuVolumeFogShader {

    /**
     * 资源包里的相对路径。`null` = 还没有体积着色器。
     * 有了包再填，不要在这里猜一个文件名。
     */
    val bundlePath: String? = null

    /** 着色器资源是否可加载。 */
    val isBound: Boolean get() = !bundlePath.isNullOrBlank()

    /**
     * 真机版的网格。资源未绑定时是空云，调用方不应在未绑定时走到这里。
     */
    fun cloud(): StarMapCloud = StarMapPointCloud.EMPTY_CLOUD
}
