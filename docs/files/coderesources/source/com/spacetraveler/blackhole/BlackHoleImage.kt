package com.spacetraveler.blackhole

import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * **黑洞贴图**的逐像素成像：观察者眼睛 → 像平面 → 零测地线 → 盘面辐射。
 *
 * 这一层是"模拟器版"与"真机 GPU 版"**共用的算法定义**：
 * 贴图烘焙（[com.spacetraveler.blackhole.adapter.createBlackHoleLensTexture]）与
 * 将来 asset bundle 里的片元着色器必须逐句对应这里，否则两条通道的画面会漂。
 *
 * ## 像平面怎么定
 *
 * 观察者在盘面坐标系里位于 `r_obs·(sin i, 0, cos i)`（`i` 是从**极轴**量的倾角，
 * `i = 90°` 是侧视、`0°` 是正对盘面）。每个像素对应一个**碰撞参数** `b`：
 *
 * ```
 * b = (像素归一化半径 / SHADOW_RATIO_IN_IMAGE) × b_crit
 * ```
 *
 * 于是"阴影边缘"恰好落在贴图归一化半径 [SHADOW_RATIO_IN_IMAGE] 上 ——
 * 光球实体（球面，半径 = 阴影半径）的轮廓与贴图里的黑洞边界由此**天然对齐**，
 * 不需要任何布局参数参与。
 *
 * ## 为什么像平面是正交投影（而不是透视）
 *
 * 屏幕坐标到碰撞参数是 `b = D·tanθ`。对 `D = 60 R_s` 的黑洞，`θ` 最大约 7°，
 * `tanθ` 与 `θ` 差 0.5% 以下，正交与透视的差别远小于贴图分辨率；
 * 而正交省掉了每个像素一次 `atan/asin`。
 *
 * ## 为什么观察者距离是常数
 *
 * 真正会随距离变的只有"视差"（盘的前后结构在像平面上的投影偏移），
 * 量级是 `r_disk / D`。面板贴在舷窗上时飞船离黑洞有几倍到几十倍 `R_s`，
 * 取 `D = 60 R_s` 的标准视角是一个明确的取舍：**贴图不随距离变化**，
 * 距离由公告板缩放表达。这是 `gpu-dual-path.mdc` 允许的"画面近似"，
 * 但它有一个可验证的代价：距离近到 `~10 R_s` 时盘比真实略小。
 */
object BlackHoleImage {

    /**
     * 阴影半径在贴图里的归一化半径：0.28。
     *
     * 板半边长 = 1，所以贴图能表达的碰撞参数上限是 `b_crit / 0.28 ≈ 9.28 R_s`，
     * 恰好把 [AccretionDiskLight.OUTER_RADIUS_RS]（8.5 R_s）包住、又留一圈黑边。
     * 这个值必须同时喂给 `StarLayerLayout`（板半边长 = 阴影半径 / 本值），
     * 否则盘会与光球轮廓错位。
     */
    const val SHADOW_RATIO_IN_IMAGE = 0.28

    /** 烘焙时代入的观察者距离（史瓦西半径的倍数）：60。理由见文件头。 */
    const val OBSERVER_RADIUS_RS = 60.0

    /**
     * 色调映射的曝光（无量纲）：0.95。
     *
     * 线性亮度 `x` 先乘曝光、再走 `x/(1+x)` 软膝、最后做 sRGB 编码（γ 2.2）。
     *
     * 历史：0.55 配的是 24 000 K 白盘；1.10 配的是 8000 K 中性白盘（盘面均值 93）。
     * 2026-11-26 吸积盘改为**暗金**（[AccretionDiskLight.DISPLAY_PEAK_TEMPERATURE_K]
     * = 3400 K）后，负责人要求"暗"，所以曝光比 1.10 低一档：盘环带均值落在 75–90、
     * 峰值通道基本不过 230，金/琥珀的色相因此不会被软膝压成米白。
     *
     * 不要低于 0.7：阴影外第一圈的次级像会掉到 8 位色深以下（看起来"光子环断了"）。
     */
    const val DEFAULT_EXPOSURE = 0.95

    /** 一次烘焙的像平面基（不可变，可被多个像素复用）。 */
    class Camera(
        /** 视线相对盘面极轴的倾角（度，0 = 正对盘面，90 = 侧视）。 */
        val inclinationDegrees: Double,
        /** 观察者距离（史瓦西半径的倍数）。 */
        observerRadiusRs: Double = OBSERVER_RADIUS_RS,
    ) {
        /** 观察者位置（几何坐标，单位向量 × 半径）。 */
        val observerX: Double
        val observerY: Double
        val observerZ: Double

        /** 从观察者指向黑洞的单位向量（屏幕法线）。 */
        val viewX: Double
        val viewY: Double
        val viewZ: Double

        /** 屏幕右方向（单位向量，盘面投影的长轴方向）。 */
        val rightX: Double
        val rightY: Double
        val rightZ: Double

        /** 屏幕上方向（单位向量，盘面法向在屏幕上的投影朝上）。 */
        val upX: Double
        val upY: Double
        val upZ: Double

        init {
            val inclination = Math.toRadians(inclinationDegrees)
            val sinI = sin(inclination)
            val cosI = cos(inclination)
            observerX = observerRadiusRs * sinI
            observerY = 0.0
            observerZ = observerRadiusRs * cosI
            viewX = -sinI
            viewY = 0.0
            viewZ = -cosI
            // right = 盘面法向(0,0,1) × view
            var rx = 0.0 * viewZ - 1.0 * viewY
            var ry = 1.0 * viewX - 0.0 * viewZ
            var rz = 0.0 * viewY - 0.0 * viewX
            var length = sqrt(rx * rx + ry * ry + rz * rz)
            if (length <= 1e-9) {
                // 正对极轴时 right 退化成零向量：随便取一个正交方向，避免 NaN
                rx = 1.0
                ry = 0.0
                rz = 0.0
                length = 1.0
            }
            rightX = rx / length
            rightY = ry / length
            rightZ = rz / length
            // up = view × right，然后翻到"盘面法向在屏幕上方"的那一侧
            var ux = viewY * rightZ - viewZ * rightY
            var uy = viewZ * rightX - viewX * rightZ
            var uz = viewX * rightY - viewY * rightX
            if (uz < 0.0) {
                ux = -ux
                uy = -uy
                uz = -uz
            }
            upX = ux
            upY = uy
            upZ = uz
        }
    }

    /**
     * 只做**零测地线追踪**，不做着色：结果写进 [path]，返回"是否打中盘面"。
     *
     * ## 为什么把追踪与着色拆开
     *
     * 光线路径**与时间无关**：盘面花纹在动，光线怎么弯不变。所以动画帧不必重跑 RK4：
     * 追踪一次（[com.spacetraveler.blackhole.BlackHoleLensPixels.bakeGeometry]），
     * 之后每帧只按存下来的 `(半径, 多普勒余弦, 方位角)` 重新着色（几十毫秒）。
     * 512² 重跑一次 ODE 在模拟器上要 5.6 s，6 帧就是 34 s —— 拆开之后只付一次。
     *
     * @param normalizedX 像平面横坐标：-1 = 贴图左边，+1 = 右边
     * @param normalizedY 像平面纵坐标：-1 = 贴图下边，+1 = 上边
     * @param camera 像平面基（倾角 / 距离）
     * @param path 复用的积分结果实例（本函数会先 `reset`）
     * @return `true` = 打中盘面（`path.hitRadiusRs > 0`）
     */
    fun traceAt(
        normalizedX: Double,
        normalizedY: Double,
        camera: Camera,
        path: SchwarzschildLens.RayPath,
    ): Boolean {
        path.reset()
        val scale = SchwarzschildLens.CRITICAL_IMPACT_PARAMETER_RS / SHADOW_RATIO_IN_IMAGE
        val offsetX = (camera.rightX * normalizedX + camera.upX * normalizedY) * scale
        val offsetY = (camera.rightY * normalizedX + camera.upY * normalizedY) * scale
        val offsetZ = (camera.rightZ * normalizedX + camera.upZ * normalizedY) * scale
        val impact = sqrt(offsetX * offsetX + offsetY * offsetY + offsetZ * offsetZ)
        if (impact <= 1e-9) {
            // 正中心：b = 0，全部落入视界
            return false
        }
        val sinAlpha = (impact / OBSERVER_RADIUS_RS).coerceAtMost(1.0)
        val cosAlpha = sqrt(1.0 - sinAlpha * sinAlpha)
        // 光线方向 = 视线方向转 α，α 由碰撞参数给出（sin α = b / r_obs）
        val directionX = camera.viewX * cosAlpha + offsetX / impact * sinAlpha
        val directionY = camera.viewY * cosAlpha + offsetY / impact * sinAlpha
        val directionZ = camera.viewZ * cosAlpha + offsetZ / impact * sinAlpha

        // 光线平面的基：e1 = 外向径向，e2 = 平面内与前进方向同侧的切向
        val e1Length = sqrt(
            camera.observerX * camera.observerX +
                camera.observerY * camera.observerY +
                camera.observerZ * camera.observerZ,
        )
        val e1x = camera.observerX / e1Length
        val e1y = camera.observerY / e1Length
        val e1z = camera.observerZ / e1Length
        val radialDot = directionX * e1x + directionY * e1y + directionZ * e1z
        var e2x = directionX - e1x * radialDot
        var e2y = directionY - e1y * radialDot
        var e2z = directionZ - e1z * radialDot
        val e2Length = sqrt(e2x * e2x + e2y * e2y + e2z * e2z)
        if (e2Length <= 1e-12) {
            // 径向光线（正对黑洞中心）：没有切向基，落视界
            return false
        }
        e2x /= e2Length
        e2y /= e2Length
        e2z /= e2Length

        SchwarzschildLens.traceRay(
            observerRadiusRs = OBSERVER_RADIUS_RS,
            e1x = e1x,
            e1y = e1y,
            e1z = e1z,
            e2x = e2x,
            e2y = e2y,
            e2z = e2z,
            normalX = DISK_NORMAL_X,
            normalY = DISK_NORMAL_Y,
            normalZ = DISK_NORMAL_Z,
            impactParameterRs = impact,
            path = path,
            // 盘外提前退出：只影响"没打中盘"的光线能省多少步，不改命中判定。
            // 8.5 R_s 之外出射的光线不可能再回到盘上（半径单调增），见 traceRay 的说明。
            diskOuterRadiusRs = AccretionDiskLight.OUTER_RADIUS_RS,
        )
        return path.hitRadiusRs > 0.0
    }

    /**
     * 烘焙一个像素：把归一化像平面坐标换算成碰撞参数，追踪光线并按命中结果写 [out]。
     *
     * @param normalizedX 像平面横坐标：-1 = 贴图左边，+1 = 右边
     * @param normalizedY 像平面纵坐标：-1 = 贴图下边，+1 = 上边
     * @param camera 像平面基（倾角 / 距离）
     * @param seed 盘面湍流种子
     * @param path 复用的积分结果实例
     * @param out 复用的 HDR 输出（未命中盘面的像素写 0）
     */
    fun radianceAt(
        normalizedX: Double,
        normalizedY: Double,
        camera: Camera,
        seed: Long,
        path: SchwarzschildLens.RayPath,
        out: HdrRgb,
    ) {
        out.clear()
        if (!traceAt(normalizedX, normalizedY, camera, path)) return
        AccretionDiskLight.radiance(
            radiusRs = path.hitRadiusRs,
            orbitalCosine = path.hitOrbitalCosine,
            azimuthRadians = path.hitAzimuthRadians,
            seed = seed,
            out = out,
        )
    }

    /**
     * 线性的单通道亮度 → 0..255 的显示值（含曝光、软膝、sRGB 编码）。
     *
     * `x → x·e/(1 + x·e) → (·)^{1/2.2}`：软膝让阴影边缘的暗结构不被 8 位色深吃掉，
     * 又不会像纯钳位那样把盘面糊成一块白。
     *
     * @param linear 线性亮度（≥ 0）
     * @param exposure 曝光倍率（典型 [DEFAULT_EXPOSURE]）
     * @return 0..255
     */
    fun toDisplayByte(linear: Double, exposure: Double): Int {
        if (!(linear > 0.0)) return 0
        val scaled = linear * exposure
        val toned = scaled / (1.0 + scaled)
        val encoded = toned.pow(1.0 / 2.2)
        return (encoded * 255.0 + 0.5).toInt().coerceIn(0, 255)
    }

    /** 盘面法向（几何坐标 = 贴图自身的坐标系）：永远是 +Z。 */
    private const val DISK_NORMAL_X = 0.0
    private const val DISK_NORMAL_Y = 0.0
    private const val DISK_NORMAL_Z = 1.0
}
