package com.spacetraveler.celestial.photometry

import com.spacetraveler.math.AngularSize
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * **太阳（主星）的角径**：三带（T1 巡航 / T2 曲面 / T3 地面）唯一的角径来源。
 *
 * ## 为什么必须集中在一处（V7，2026-11-28）
 *
 * BUG-0168：太阳的**方向**只有一份（`sunDirectionBody`），**角径**却有三套 ——
 * 巡航光斑 0.843°、T2 片元日盘 1.404°–2.562°、T3 地面太阳盘 0.267°。
 * 三套数各自都有"当时看着还行"的理由，但没有一条契约要求它们连续，
 * 于是 87 m 那一帧太阳直径缩 3–10 倍、淡入期还能同时看到两个大小不同的太阳。
 *
 * 现在口径只有一句：**画真实角径 `asin(R/d)`**，三带都读本对象给出的同一个数。
 * 允许的偏差只有"显示下限"那一条：当物理角径小到舷窗上不足几个像素时，
 * 才抬到 [DISPLAY_FLOOR_HALF_ANGLE_DEG]（否则远距恒星在这一平台上会随机闪，
 * 因为一个亚像素的四边形走的是采样抖动，不是亮度）。
 *
 * ## 单位与坐标
 *
 * 本对象**不含坐标系**：只吃"半径 / 距离"两个长度（同一单位即可）与光度 / 温度。
 * 方向、坐标系、相位全部由调用方决定（T1 天球系 / T2 天体固定系 / T3 当地 ENU）。
 *
 * ## 谁在读
 *
 * | 带 | 消费者 | 用法 |
 * | --- | --- | --- |
 * | T1 巡航 | `SystemSkyLayout.displayHalfAngleDegrees` | 主星圆面（impostor）的**圆面**半角 |
 * | T1 巡航 | `StarGlareModel.glareOfBody` | 眩光半角 = 同一个数（只调亮度） |
 * | T2 曲面 | `planetSurface*.glsl` 的 `sunHalfAngleDeg` 端口 | 片元日盘的**圆面**半角 |
 * | T3 地面 | `PortholeSpace.showSunDisk` | 地面太阳盘的**圆面**半角 |
 *
 * 四条都把"半角"理解为**圆面半径**（不是四边形半径）：impostor 的四边形还要再乘
 * `BODY_HALO_SCALE`（2.6），多出来的部分留给外发光裙（见 `BodyImpostorTexture`）。
 *
 * ## 为什么在 `celestial.photometry` 而不是 `universe`（2026-12-05）
 *
 * `surface` 的日盘 / 片元日盘 / 地表平行光都要读它。它留在 `universe` 时，
 * `surface` 只能反向 import `universe` —— 这正是 ADR-0025 记录的环回潮。
 * 它是纯天文几何（只吃半径 / 距离 / 光度 / 温度），唯一正确的归属是
 * `celestial.photometry`（只依赖 `math`），`universe` 与 `surface` 都向下依赖它。
 */
object SunAngularSize {

    /**
     * **显示**半角下限（度）：0.15°，全角 0.3°。
     *
     * ## 为什么从 0.6° 降到 0.15°（V7）
     *
     * 0.6° 是"远看恒星也要是个盘"的年代留下的：那时巡航默认观测距离是 1.4 × 最外侧半长轴
     * （5 AU 量级），太阳物理半角只有 0.05°，不抬就只剩一个亚像素的点。
     * 但这条下限**不只在远距生效**：跃迁落点到 1 AU 附近时物理半角 0.267° 仍然小于 0.6°，
     * 于是 1 AU 的太阳被画成 1.2° 全角（物理的 2.25 倍），与 T3 的 0.53° 对不上，
     * 换带时直径缩 2.25 倍（BUG-0168 的一半来源）。
     *
     * 0.15°（全角 0.3°，整墙舷窗约 4.5 px）只负责压住"亚像素抖动"：
     * 太阳物理半角 ≥ 0.15° ⇔ 距离 ≤ `R☉ / sin 0.15°` ≈ 1.78 AU，
     * 也就是**近景与贴地全部按物理角径画**，只有比火星更远的位置才吃这条下限。
     * 因此这条下限不再与 T2 / T3 的物理角径冲突：它生效的距离段里物理角径本来就不可分辨。
     */
    const val DISPLAY_FLOOR_HALF_ANGLE_DEG = 0.15f

    /**
     * 太阳在 **1 AU** 处的物理半角（度）：0.26644°（全角 0.533°）。
     *
     * 推导：`asin(0.00465047)` —— 半径比取 `PlanetModel.SUN_RADIUS_IN_AU`
     * （= 0.00465047 AU，即 695 631 km；教科书上的 0.533° 用 696 000 km，
     * 两者差 0.05%，本对象一律以项目自己的半径为唯一来源）。
     * 这个常量只作**兜底默认值**（USB / 调试探针 / 单测），产品路径一律按天体实际距离现算。
     */
    const val HALF_ANGLE_AT_ONE_AU_DEG = 0.26644f

    /**
     * 由半径比求半角（度）：`asin(radius / distance)`，比小于 1 时夹到 1（90°）。
     *
     * 用 `asin` 而不是小角近似 `R/d`：贴脸（T1 内圈 1:1 代理）时 `R/d` 会超过 1，
     * `asin` 至少会被夹住给出定义域内的值，而不是 NaN 或"负角径"。
     *
     * 2026-12-05 起公式只有一份：委托 [AngularSize.degreesOfRatio]（审查 R12 的收口）。
     * 本函数保留是因为调用点把它当"Float 度的便捷入口"，且它被
     * `lighting` / `surface` 直接引用 —— 数值路径不变（都是 `asin` + `toFloat`）。
     *
     * @param radiusOverDistance 半径 / 距离（无量纲）；非有限或 ≤ 0 时返回 0
     * @return 半角（度），范围 `[0, 90]`
     */
    fun halfAngleDegreesOfRatio(radiusOverDistance: Double): Float =
        AngularSize.degreesOfRatio(radiusOverDistance).toFloat()

    /**
     * 由半径与距离求物理半角（度）。
     *
     * @param radiusM 主星半径（米）
     * @param distanceM 观测距离（米，从**天体表面/眼睛**到主星中心）
     * @return 半角（度）；任一入参非有限或非正时返回 0
     */
    fun halfAngleDegrees(radiusM: Double, distanceM: Double): Float {
        if (radiusM <= 0.0 || distanceM <= 0.0) return 0f
        return halfAngleDegreesOfRatio(radiusM / distanceM)
    }

    /**
     * 由天文学单位求物理半角（度）：T1 / T2 的几何本来就是 AU 量纲，走这一条省一次换算。
     *
     * @param radiusAu 主星半径（AU）
     * @param distanceAu 观测距离（AU）
     * @return 半角（度）；任一入参非有限或非正时返回 0
     */
    fun halfAngleDegreesOfAu(radiusAu: Double, distanceAu: Double): Float {
        if (radiusAu <= 0.0 || distanceAu <= 0.0) return 0f
        return halfAngleDegreesOfRatio(radiusAu / distanceAu)
    }

    /**
     * 由**光度 + 有效温度**反推主星半径（太阳半径）。
     *
     * 为什么需要：T3 的交接单（`SurfaceHandover`）只带光度与温度、不带半径，
     * 而地面太阳盘要画真实角径。三者由 Stefan–Boltzmann 定律唯一绑定：
     *
     * ```
     * L = 4πR²σT⁴  ⇒  R/R☉ = √(L/L☉) / (T/T☉)²      T☉ = 5 772 K
     * ```
     *
     * 这条换算与 `PlanetModel` / `SystemCenter` 的半径来源**不是**两个数据源：
     * 生成侧本来就是"先定半径与温度、再算光度"，所以反解回来逐位一致（±1e-6）。
     *
     * @param luminositySolar 主星光度（太阳光度）；非有限或 ≤ 0 时返回 0
     * @param temperatureK 主星有效温度（K）；非有限或 ≤ 0 时返回 0
     * @return 半径（太阳半径）
     */
    fun radiusSolarOfLuminosity(luminositySolar: Double, temperatureK: Double): Double {
        if (!luminositySolar.isFinite() || luminositySolar <= 0.0) return 0.0
        if (!temperatureK.isFinite() || temperatureK <= 0.0) return 0.0
        // 基准温度复用定标常数（`StellarConstants.SUN_TEMPERATURE_K` = 5772 K）：
        // 生成器本来就是 `Teff = 5772 · (L/L☉)^0.25 · (R/R☉)^−0.5`，两边必须是同一份逆运算，
        // 否则 T3 反解出来的半径与星体层用的半径会差 0.2%（太阳就够差出半个像素）。
        val relativeTemperature = temperatureK / StellarConstants.SUN_TEMPERATURE_K
        return sqrt(luminositySolar) / relativeTemperature.pow(2.0)
    }
}
