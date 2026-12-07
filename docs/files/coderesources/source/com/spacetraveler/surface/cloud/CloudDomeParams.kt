package com.spacetraveler.surface.cloud

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.Vec3

/**
 * 一份**可以直接写进 GPU 云穹顶着色器**的参数（SURF-13 / C1）。
 *
 * ## 为什么要单独一个数据类
 *
 * 着色器有 10 个 Input 端口，写错一位（顺序 / 单位 / 坐标系）不会报错，只会画出
 * 一片错的天空 —— 这类错误只有拿截图 A/B 才看得出来。把它收成一个**纯数据**、
 * 由纯函数算出来，就能在 JVM 上锁住"某个太阳高度 / 某个眼高 → 某组参数"，
 * 不必每次装包才发现端口喂反了（`scratch` 里那类"上方向写成 y"的坑）。
 *
 * ## 坐标与单位（三套，逐条对上 `cloudDome.glsl` 的形参）
 *
 * | 字段 | 坐标系 | 单位 |
 * | --- | --- | --- |
 * | [sunDirectionLocal] | 穹顶 object 空间 = **ENU**（+X 东、+Y 北、+Z 天顶） | 无量纲（单位向量） |
 * | [noiseOrigin] | 同一条 ENU 系，**水平分量是"锚点起算的米数"**，z 是海拔 | 米 |
 * | [eyeAltitudeM] | 相对天体平均球面 | 米 |
 * | [inverseTwoScale] | `1 / (2 · (R + 眼高))` | 1/米 |
 *
 * ## 为什么 `noiseOrigin` 不直接用天体坐标
 *
 * 天体坐标是 6.4e6 米量级，转成 float32 之后在 1.8 km 噪声格上的分辨率约 0.7 m；
 * 更要紧的是**每颗天体都会从同一组数值开始**（出生点都是 0），云图会长得一模一样。
 * 所以这里用"锚点起算的米数 + 每颗天体的种子偏移"：数值小（精度足）、连续（走路时
 * 云不动）、且每颗行星的云图不同。
 *
 * 全部字段 `isFinite`，越界在 [of] 里夹住 —— 着色器里出现 NaN 的表现是整片天空消失，
 * 而不是一行报错。
 *
 * @property sunDirectionLocal 太阳方向（ENU 单位向量；退化输入回退到天顶）
 * @property sunLight 太阳散射色（线性光；已乘昼夜因子，夜里是 (0,0,0)）
 * @property ambientLight 环境散射色（线性光；取地平线色的一档，云底用）
 * @property noiseOrigin 程序化噪声的世界锚点（米；ENU，z = 海拔）
 * @property eyeEastM 眼睛相对**锚点**的东向位移（米）—— 走路时云必须留在世界上，
 *   所以这个值必须随世界平移变化，不能恒为"眼睛在 Stage 里的绝对坐标"
 * @property eyeNorthM 眼睛相对锚点的北向位移（米），口径同 [eyeEastM]
 * @property eyeAltitudeM 眼高（米，相对平均球面）
 * @property inverseTwoScale 曲率系数 `1/(2(R+h))`（1/米）
 * @property coverage 云量（0–1）
 * @property timeSec 演化时间（秒，只管云的漂移与形变）
 * @property densityGain 密度倍率（1 = 原值；调试用，0 = 全空）
 * @property debugMode 调试档：0 正常 / 1 品红 / 2 密度灰度 / 3 透射率灰度 / 4 相函数灰度
 */
data class CloudDomeParams(
    val sunDirectionLocal: Vec3,
    val sunLight: Vec3,
    val ambientLight: Vec3,
    val noiseOrigin: Vec3,
    val eyeEastM: Float,
    val eyeNorthM: Float,
    val eyeAltitudeM: Float,
    val inverseTwoScale: Float,
    val coverage: Float,
    val timeSec: Float,
    val densityGain: Float,
    val debugMode: Float,
) {

    /** 这一帧云层是否有东西可画：云量 > 0 且太阳散射色不是全黑（夜里只剩环境色也画）。 */
    val hasLight: Boolean
        get() = sunLight.lengthSquared() > 0f || ambientLight.lengthSquared() > 0f

    /** 一行读数：调试日志用，逐项写出写进端口的数值。 */
    fun describe(): String =
        "太阳=(${"%.3f".format(sunDirectionLocal.x)}, ${"%.3f".format(sunDirectionLocal.y)}, " +
            "${"%.3f".format(sunDirectionLocal.z)}) " +
            "日照色=(${"%.3f".format(sunLight.x)}, ${"%.3f".format(sunLight.y)}, ${"%.3f".format(sunLight.z)}) " +
            "眼高=${"%.1f".format(eyeAltitudeM)}m 云量=${"%.2f".format(coverage)} " +
            "时间=${"%.1f".format(timeSec)}s 调试=${"%.0f".format(debugMode)}"

    companion object {

        /** 调试档：正常出图。 */
        const val DEBUG_NORMAL = 0f

        /**
         * 调试档：整片纯品红（0/1 出图判据）。
         *
         * 只要这份 GLSL 真的进了 bundle 并参与绘制，这块品红就会盖住屏幕上半球；
         * 看不到它说明"材质没加载 / 没绑定 / 实体没挂进世界"，与"云算得不对"能分开。
         */
        const val DEBUG_MAGENTA = 1f

        /**
         * 环境光占地平线色的份额：真实天光约为地平线亮度的 0.5–0.7（取中间值）。
         */
        const val AMBIENT_SHARE_OF_SKY = 0.55f

        /**
         * 云底天光的**去饱和比例**（0 = 原样天空色，1 = 完全按亮度拉成中性灰）。
         *
         * ## 为什么必须去饱和（2026-11-29 开云 / 关云 A/B 实测）
         *
         * 地平线天空色在线性光下是 `(0.59, 0.69, 0.84)`：蓝通道比红通道高 42%。
         * 云核（受光面）被 `CD_CLOUD_CORE_SUN` 的太阳份额压成中性白，但**云边与薄云**
         * 几乎只有天光，于是整片云的读数被拉向蓝色：实测云像素中位 `(217, 223, 239)`，
         * 蓝 − 红 = +14 级，`sky_cloud_acceptance.py` 的"云是中性色（≤ 8）"不合格。
         *
         * 物理上云的阴影确实是偏蓝的天光，但比例远小于"整片云只剩天光"那一档：
         * 厚云内部还有大量多次散射的太阳光。这里把天光本身的色相收掉 0.70
         * （2026-11-29 从 0.45 抬上来：0.45 时实测云像素蓝 − 红仍有 **+12 级**，判据 ≤ 8），
         * 保留 30% 的蓝（阴影不发灰），同时把蓝 − 红的源头压到判据以内。
         *
         * 去饱和**保持 Rec.709 亮度不变**（三个通道同权重向亮度插值），所以
         * "云比天空亮一档"的亮度标定不需要重做；`CloudDomeParamsTest` 锁住这一条。
         */
        const val AMBIENT_DESATURATION = 0.70f

        /** 眼高下限（米）：低于 0 说明输入退化了，夹到 0（不是负数海拔）。 */
        private const val MIN_EYE_ALTITUDE_M = 0f

        /** 天体半径下限（米）：再小就是小行星，曲率公式会退化成平面（仍然可用）。 */
        private const val MIN_BODY_RADIUS_M = 1.0

        /**
         * 由本帧的天空状态算出写进着色器的那一组数（**纯函数**，可 JVM 单测）。
         *
         * @param sunDirectionEnu 太阳在锚点 ENU 里的单位方向（与太阳圆盘 / 平行光同一个量）
         * @param daylight 昼夜因子（0 = 完全入夜，1 = 满日照；`SurfaceSunLightModel.daylightShare`）
         * @param starRed / starGreen / starBlue 主星光色（峰值归一化到 1）
         * @param skyColor 地平线色（线性光）：既做环境光，也决定夜里云有多暗
         * @param eyeEnuEastM 眼睛相对锚点的东向偏移（米）
         * @param eyeEnuNorthM 眼睛相对锚点的北向偏移（米）
         * @param eyeAltitudeM 眼高（米，相对平均球面）
         * @param planetRadiusM 天体半径（米）
         * @param coverage 云量（0–1）
         * @param timeSec 演化时间（秒）
         * @param seed 天体种子：只用来给噪声一个**每颗行星不同**的偏移
         * @param debugMode 调试档（见本类常量）
         * @return 一份全部有限、可直接写端口的参数
         */
        fun of(
            sunDirectionEnu: Vec3,
            daylight: Float,
            starRed: Float,
            starGreen: Float,
            starBlue: Float,
            skyColor: LinearRgb,
            eyeEnuEastM: Float,
            eyeEnuNorthM: Float,
            eyeAltitudeM: Double,
            planetRadiusM: Double,
            coverage: Double,
            timeSec: Double,
            seed: Long,
            debugMode: Float = DEBUG_NORMAL,
        ): CloudDomeParams {
            val day = finiteOrZero(daylight).coerceIn(0f, 1f)
            val sun = sanitizeDirection(sunDirectionEnu)
            val sunLight =
                Vec3(
                    finiteOrZero(starRed).coerceIn(0f, 1f) * day,
                    finiteOrZero(starGreen).coerceIn(0f, 1f) * day,
                    finiteOrZero(starBlue).coerceIn(0f, 1f) * day,
                )
            // 云底天光 = 地平线色 × 份额，再按 [AMBIENT_DESATURATION] 向自身亮度收色相：
            // 三个通道同权重插值到 Rec.709 亮度，所以**亮度逐值不变**，只削蓝 − 红差。
            val skyRed = finiteOrZero(skyColor.red).coerceAtLeast(0f)
            val skyGreen = finiteOrZero(skyColor.green).coerceAtLeast(0f)
            val skyBlue = finiteOrZero(skyColor.blue).coerceAtLeast(0f)
            val skyLuminance = 0.2126f * skyRed + 0.7152f * skyGreen + 0.0722f * skyBlue
            val desaturate = AMBIENT_DESATURATION
            val ambient =
                Vec3(
                    (skyRed + (skyLuminance - skyRed) * desaturate) * AMBIENT_SHARE_OF_SKY,
                    (skyGreen + (skyLuminance - skyGreen) * desaturate) * AMBIENT_SHARE_OF_SKY,
                    (skyBlue + (skyLuminance - skyBlue) * desaturate) * AMBIENT_SHARE_OF_SKY,
                )
            val altitude =
                finiteOrZero(eyeAltitudeM.toFloat()).coerceAtLeast(MIN_EYE_ALTITUDE_M)
            val radius =
                if (planetRadiusM.isFinite()) planetRadiusM.coerceAtLeast(MIN_BODY_RADIUS_M) else MIN_BODY_RADIUS_M
            val seedOffset = seedOffsetOf(seed)
            return CloudDomeParams(
                sunDirectionLocal = sun,
                sunLight = sunLight,
                ambientLight = ambient,
                noiseOrigin =
                    Vec3(
                        finiteOrZero(eyeEnuEastM) + seedOffset.x,
                        finiteOrZero(eyeEnuNorthM) + seedOffset.y,
                        altitude,
                    ),
                eyeEastM = finiteOrZero(eyeEnuEastM),
                eyeNorthM = finiteOrZero(eyeEnuNorthM),
                eyeAltitudeM = altitude,
                inverseTwoScale = (1.0 / (2.0 * (radius + altitude))).toFloat(),
                coverage = finiteOrZero(coverage.toFloat()).coerceIn(0f, 1f),
                timeSec = finiteOrZero(timeSec.toFloat()).coerceAtLeast(0f),
                densityGain = 1f,
                debugMode = finiteOrZero(debugMode),
            )
        }

        /**
         * 由种子得到噪声偏移（米）。
         *
         * 取 0–6.8 km（略大于 6.4 km 的天气图格）：足够让两颗行星的天气图完全去相关，
         * 又不会把 float32 推到 1e6 量级（那会让 210 m 的细节格丢精度）。
         *
         * @param seed 天体种子
         * @return 水平偏移（米；z 恒为 0）
         */
        fun seedOffsetOf(seed: Long): Vec3 {
            // 先做一轮雪崩混合（splitmix64 的乘子 + 异或右移）：直接用原始种子的位切片时，
            // 相邻种子（如 7 与 8）会落进同一片 0xFFF 位段，两颗行星的云图完全重合。
            val mixed = (seed * -0x61c8864680b583ebL).let { it xor (it ushr 31) }
            val east = ((mixed ushr 8) and 0xFFF).toFloat() * 1.7f
            val north = ((mixed ushr 24) and 0xFFF).toFloat() * 1.7f
            return Vec3(east, north, 0f)
        }

        /** 方向退化（零向量 / NaN）时回退到天顶：宁可云在头顶，也不要 NaN 让整片天空消失。 */
        private fun sanitizeDirection(direction: Vec3): Vec3 {
            if (!direction.x.isFinite() || !direction.y.isFinite() || !direction.z.isFinite()) {
                return Vec3(0f, 0f, 1f)
            }
            if (direction.lengthSquared() < 1e-6f) return Vec3(0f, 0f, 1f)
            return direction.normalized()
        }

        private fun finiteOrZero(value: Float): Float = if (value.isFinite()) value else 0f
    }
}
