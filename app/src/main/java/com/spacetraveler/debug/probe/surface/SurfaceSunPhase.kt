package com.spacetraveler.debug.probe.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 贴地取证的**太阳相位覆盖**：把主星方向相对**当地天顶**的仰角换成一个给定值，
 * 方位角（绕天顶的那一圈）保持不变。
 *
 * ## 为什么需要它
 *
 * 贴地落点上的太阳可能在夜面（旧默认落点实测 `太阳·地法线 = −0.24`，见 BUG-0123 §16.3）。
 * 于是 Lambert 直射项 `max(0, n·l)` 恒为 0，地面只剩一层均匀环境光 —— 无论反照率细节
 * 做多强，画面上都读不出地形起伏。没有日面机位就无法评估贴地观感。
 *
 * ## 为什么改"方向"而不是"落点"
 *
 * 落点由船位决定，把船沿球面转过去会一并改变船体姿态与窗朝向
 * （2026-11-17 实测：`窗外·上` 从 0.023 变成 0.809 —— 窗口朝天，画面里只剩天空）。
 * 太阳方向则是一个**纯数据字段** `SkyBody.sunDirectionStage`，天空穹顶、大气地平线色、
 * 舱内平行光、地形 Lambert 全部读它，所以改这一处，四者天然一致。
 *
 * ## 天顶必须由调用方给（2026-11-20 缺陷修正）
 *
 * 本对象原来把天顶写死成 `(0,0,−1)`，那只在"落点 = 天体局部 −Z"时成立。
 * `land <高度> [下标] [纬度] [经度]` 支持任意经纬度之后，`sun phase 30` 仍然把太阳
 * 抬到 `−Z` 那个假天顶上方：撒哈拉（23°N 10°E）实测 `太阳·地法线 = −0.31`
 * （要求 +0.50）⇒ 白昼机位变夜面，贴地取证整窗发黑、看起来像"真实反照率没生效"。
 * 现在天顶由 [overrideSunElevation] 的 `zenithBody` 传入（组合根用子点方向），
 * 缺省仍是 `(0,0,−1)`，旧落点的读数逐位不变。
 *
 * ## 边界与退化
 *
 * - `phaseDegrees == null`：原样返回（同一个实例，零分配）。
 * - 主星几乎正在天顶 / 天底（垂直于天顶的分量 < 1e-4）：方位角无意义，
 *   兜底取"与天顶正交、分量最小轴"的那条垂线（[orthogonalTo]）。
 * - 只改 `sunDirectionStage`，不改 `direction`（天体在天空中的**画的位置**）——
 *   这是取证开关，不是产品行为；星盘位置与本函数无关。
 */
object SurfaceSunPhase {

    /**
     * `sun phase` 覆盖仰角时用哪个天顶：**T3 实际锚点**优先，缺省退回调试摆位给的点。
     *
     * ## 为什么需要这条优先级（BUG-0150 复发，2026-11-24）
     *
     * 上一轮把天顶参数交给了**调试摆位路径**（`land` / `planet` 里写 `landingSunZenithBody`）。
     * 但冷启时"停靠态恢复"不走那条路径 —— 船直接回到 5 m 停靠位，天顶仍是初值 `(0,0,−1)`。
     * 实测 `sun phase 45` 得到 `太阳平行光 … 仰角=−48.9°`（要求 +45°），
     * 于是"把太阳抬到日面"这个取证开关在冷启场景下完全反了。
     *
     * 真值只有一个：T3 真正拿去建地形的那条锚向（`frame.anchorDirection`）。
     * 它存在时就该赢；不存在（还没贴地）才退回摆位点，保持旧行为。
     *
     * @param t3AnchorBody T3 当前锚点的子点方向（天体固定系）；`null` = 本帧没有 T3
     * @param placementZenithBody 调试摆位路径写入的天顶（天体固定系）
     * @return 用于覆盖仰角的天顶（天体固定系）
     */
    fun zenithOf(t3AnchorBody: DoubleVec3?, placementZenithBody: DoubleVec3): DoubleVec3 =
        t3AnchorBody ?: placementZenithBody

    /**
     * **旧落点**的当地天顶在**天体坐标**里的方向 = `(0,0,−1)`。
     *
     * 为什么是 −Z 而不是 Stage 的 +Y：`T3-DIAG` 的 `太阳·地法线` 是
     * `AtmosphereSky.sunUp(sunDirectionBody, frame.up)`，而旧落点贴地帧 `锚向=(0.000, 0.000, -1.000)`、
     * `上Stage` 与 `太阳·地法线` 一起证明"这个点积的 up 在**天体坐标**里就是 −Z"
     * （2026-11-17 实测：改成 +Y 后读数从 −0.24 只走到 −0.17，正好等于 −Z 轴上的分量）。
     * 改这里必须贴地读一次 `太阳·地法线` 复核：`sun phase 45` 应得 ≈ +0.71。
     *
     * 任意经纬度落点必须传自己的子点方向，不要复用本常量（见文件头）。
     */
    private val UP_AXIS: Vec3 = Vec3(0f, 0f, -1f)

    /**
     * 把 [bodies] 的主星方向仰角改成 [phaseDegrees]（度；`+90` = 正午直射，`0` = 晨昏线）。
     *
     * @param bodies 一帧的天体表（第 0 项是主星，其余是行星 / 卫星）
     * @param phaseDegrees 期望的当地太阳高度角；`null` = 不覆盖
     * @param zenithBody **当地天顶**（与 `sunDirectionStage` 同一坐标系，单位方向）。
     *   非单位向量会先归一化；零向量 / 非有限值退回 [UP_AXIS]。缺省值是旧落点的天顶。
     * @return 新表（[phaseDegrees] 为 `null` 时是**同一个**实例）
     */
    fun overrideSunElevation(
        bodies: List<SkyBody>,
        phaseDegrees: Double?,
        zenithBody: Vec3 = UP_AXIS,
    ): List<SkyBody> {
        if (phaseDegrees == null) return bodies
        val zenith = normalizedOr(zenithBody, UP_AXIS)
        val upComponent = sin(Math.toRadians(phaseDegrees)).toFloat().coerceIn(-1f, 1f)
        val horizontalScale = sqrt((1f - upComponent * upComponent).coerceAtLeast(0f))
        return bodies.map { body ->
            val sun = body.sunDirectionStage ?: return@map body
            // 水平分量 = 去掉天顶轴后的部分（天顶不一定是坐标轴，所以必须投影而不是置零一个分量）；
            // 它的方向就是原方位角。
            val horizontal = sun - zenith * Vec3.dot(sun, zenith)
            val horizontalLength = horizontal.length()
            val azimuth =
                if (horizontalLength < 1e-4f) {
                    orthogonalTo(zenith)
                } else {
                    horizontal * (1f / horizontalLength)
                }
            val replaced = azimuth * horizontalScale + zenith * upComponent
            body.copy(sunDirectionStage = replaced)
        }
    }

    /**
     * 与 [direction] 正交的一条单位向量（[direction] 必须已归一化）。
     *
     * 取三个坐标轴里与 `direction` 夹角最大的那根做投影扣除：结果必非零且正交，
     * 与旧的"写死 (1,0,0)"在天顶 = −Z 时给出同一个答案（逐位一致）。
     */
    private fun orthogonalTo(direction: Vec3): Vec3 {
        val axis =
            when {
                abs(direction.x) <= abs(direction.y) && abs(direction.x) <= abs(direction.z) -> Vec3(1f, 0f, 0f)
                abs(direction.y) <= abs(direction.z) -> Vec3(0f, 1f, 0f)
                else -> Vec3(0f, 0f, 1f)
            }
        return normalizedOr(axis - direction * Vec3.dot(axis, direction), Vec3(1f, 0f, 0f))
    }

    /**
     * 归一化；非有限 / 退化（模长 < 1e-6）时退回 [fallback]。
     *
     * 为什么要兜底：天顶由调试指令的经纬度算出来，输入可能是 NaN（解析层的范围检查之外
     * 还有浮点误差），静默产出零向量会让整张天体的太阳方向变成 `(0,0,0)`，
     * 天空 / 地形同时变黑且没有任何日志。
     */
    private fun normalizedOr(vector: Vec3, fallback: Vec3): Vec3 {
        val length = vector.length()
        if (!length.isFinite() || length < 1e-6f) return fallback
        return vector * (1f / length)
    }
}
