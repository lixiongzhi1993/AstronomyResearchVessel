package com.spacetraveler.egress

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.WarpTargetKind
import kotlin.math.abs

/**
 * **舱内 → 地表世界**的参数交接单（纯数据，零 SDK）。
 *
 * ## 为什么交接"对象"而不是"数值配方"
 *
 * 出舱前后必须是**同一座山、同一个太阳**（`docs/design/surface-world.md` §2 的 I1 / I2）。
 * 如果地表侧按 `(天体名, 种子)` 重新构造一遍高度场，两条路径只是**现在**恰好同参 ——
 * 任何一处缓存键、振幅常量、地貌配方改动都会让它们分叉，而症状是"出舱后山形变了"，
 * 极难定位到构造点。
 *
 * 所以这里直接持有舱内正在用的 [TerrainHeightField] 与 [BodyScale] **实例**：
 * 地表侧拿到的就是同一份对象，"画出来不一样"在数据上不可能发生。
 *
 * ## 谁写 / 谁读
 *
 * 只由舱内组合根构造：**T3 贴地带**与**气巨 / 冰巨海面**两条路径都在帧循环里每帧重写
 * （窗口里那片地表每帧都可能换），出舱受理时由 [EgressHandoverLatch] 交给地表 Stage。
 * 因为它在帧循环里构造，构造**不允许抛异常**：退化输入（近零方向、非有限高度）
 * 只能让 [isUsable] 为假，由调用方撤回交接单并记一条 WARN（`docs/design/surface-world.md` C1）。
 *
 * ## 坐标系与单位
 *
 * - [anchorDirection] / [sunDirectionBody]：**天体固定系**单位向量（不是 Stage，也不是 ENU）；
 * - [groundHeightM]：`field.contactHeightM(anchorDirection)` 的结果（米，相对平均球面）；
 * - [skyToStage]：舱内最后一帧的 `skyRotation`（天球系 → Stage 的四元数），
 *   出舱后天空按**同一个**旋转摆，太阳方位才不会跳。
 *
 * @param bodyLabel 天体显示名（只用于日志与回执；逻辑一律走 [body] / [field]）
 * @param hierarchyChainText 出舱那一刻舱内 hud-1 正在显示的四级层级链
 *   （`星系团/星系/行星系/天体`），地表 hud-1 直接照着它写；`null` = 舱内也没有链（按天体名兜底）
 * @param body 天体尺度（含种子 / 半径 / 大气 / 气候档）
 * @param surfaceKind 表面类型（岩质才有 T3 地形；其余只可能来自调试摆位）
 * @param field 舱内正在用的高度场**实例**
 * @param anchorDirection 出舱落点的方向（天体固定系，单位向量；= 地形锚点）
 * @param groundHeightM 落点处的地形接触面高度（米）
 * @param sunDirectionBody 指向主星的方向（天体固定系，单位向量）
 * @param skyToStage 舱内最后一帧的天球 → Stage 旋转
 * @param starTemperatureK 主星有效温度（K）—— 地表太阳平行光的颜色；非有限或 ≤ 0 时用暖白
 * @param starLuminositySolar 主星光度（太阳光度）—— 与 [starDistanceAu] 一起决定地表光的强度
 * @param starDistanceAu 出舱点到主星的距离（AU）—— 行星 / 卫星都用"到中心恒星"的距离
 * @param shipYawRadians 飞船偏航（弧度；本轮恒 0，机头朝 −Z）
 * @param portalGeneration 舱内门的**摆放代数**（R1 配对）：舱内每次重摆 / 重建 +1。
 *   地表侧把它打出来，与舱内 `door status` 的那一份对照 —— 相同才说明"这扇舱外门
 *   确实来自这次舱内配置"，不是上一轮残留。只读、不参与任何几何计算。
 * @param playerCount 本次场景的玩家数（决定点亮几根光柱；单机 1）
 * @param capturedAtNanos 采集时刻（`System.nanoTime()`），用于判断交接是否过期
 */
data class SurfaceHandover(
    val bodyLabel: String,
    /** 出舱那一刻舱内 hud-1 的四级层级链文本；`null` = 舱内当时也没有（地表按天体名兜底）。 */
    val hierarchyChainText: String? = null,
    /**
     * 着陆天体的类型（地表 hud-2 的天体页要按它选底色 / 条带）。
     *
     * 行星与卫星在 [body] 里长得一样（都是半径 + 重力 + 种子），不记这一级，
     * 地表只能猜出"岩石行星"，卫星会被写成行星。
     */
    val bodyKind: WarpTargetKind = WarpTargetKind.PLANET,
    /** 本系行星的细分类型（气巨 / 冰巨要画条带）；卫星与恒星为 `null`。 */
    val planetKind: PlanetKind? = null,
    val body: BodyScale,
    val surfaceKind: PlanetSurfaceKind,
    val field: TerrainHeightField,
    val anchorDirection: DoubleVec3,
    val groundHeightM: Double,
    val sunDirectionBody: DoubleVec3,
    val skyToStage: FlightQuat,
    val starTemperatureK: Double,
    val starLuminositySolar: Double,
    val starDistanceAu: Double,
    val shipYawRadians: Float,
    val portalGeneration: Long = 0L,
    val playerCount: Int,
    val capturedAtNanos: Long,
) {
    /**
     * 这份交接单是否可用（构造时算一次；**不抛异常**）。
     *
     * 为什么不是 `init { require(...) }`：本对象在帧循环里每帧构造（T3 贴地带 / 气巨海面），
     * `require` 抛出的 `IllegalArgumentException` 会直接崩掉进程。天体几何退化
     * （半径 0、球心与眼重合、双精度累积误差得到近零向量）必须表现为"这一次不出舱"，
     * 而不是"应用死掉"。
     *
     * 判据与旧 `require` 一一对应：高度有限、落点方向非退化、太阳方向非退化、玩家数 ≥ 1。
     *
     * 读到 `false` 的调用方必须撤回交接单（`lastSurfaceHandover = null`）并记 WARN，
     * 不能把这份对象交给 [EgressHandoverLatch]。
     */
    val isUsable: Boolean =
        groundHeightM.isFinite() &&
            anchorDirection.length() > MIN_DIRECTION_LENGTH &&
            sunDirectionBody.length() > MIN_DIRECTION_LENGTH &&
            playerCount >= 1

    /** 天体接触面半径（米）。舱内与地表必须同一个数 —— 它来自 [body] 而不是另传一份。 */
    val surfaceRadiusM: Double get() = body.radiusM

    /**
     * 本交接单是否"自洽"：落点高度等于高度场在该方向的取值。
     *
     * 不放进 `init` 的 `require`：舱内的 `groundHeightM` 来自同一次 `contactHeightM` 调用，
     * 但那是**浮点结果**，这里允许 `1e-6 m` 的表示误差。不自洽说明采集点取错了方向，
     * 由调用方打日志并拒绝出舱（`docs/design/surface-world.md` C1）。
     */
    fun isSelfConsistent(): Boolean =
        abs(field.contactHeightM(anchorDirection) - groundHeightM) <= SELF_CONSISTENT_TOLERANCE_M

    /** 交接时刻距 [nowNanos] 的秒数（`nanoTime` 单调时钟，跨 Stage 依然有效）。 */
    fun ageSeconds(nowNanos: Long): Double =
        if (nowNanos <= capturedAtNanos) 0.0 else (nowNanos - capturedAtNanos) / 1_000_000_000.0

    /** 一行日志/回执：把交接的每个量都写出来，便于出舱前后逐项对照。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "天体=%s 层级=%s 类型=%s/%s 半径=%.0fm 种子=%d 大气=%s 气候=%s 表面=%s " +
                "落点方向=(%.6f,%.6f,%.6f) 接触高度=%.3fm 太阳方向=(%.6f,%.6f,%.6f) " +
                "天球旋转=(%.4f,%.4f,%.4f,%.4f) 主星=%.0fK %.3g×太阳 %.5gAU 偏航=%.2f° 玩家=%d 配对代数=%d",
            bodyLabel,
            // 地表 hud-1 第 1 行就照着这一串写：出舱回执里能读到它，才不用去翻舱内日志对时间
            hierarchyChainText ?: "-/-/-/-",
            bodyKind,
            planetKind ?: "-",
            surfaceRadiusM,
            body.seed,
            body.hasAtmosphere,
            body.climate,
            surfaceKind,
            anchorDirection.x,
            anchorDirection.y,
            anchorDirection.z,
            groundHeightM,
            sunDirectionBody.x,
            sunDirectionBody.y,
            sunDirectionBody.z,
            skyToStage.w,
            skyToStage.x,
            skyToStage.y,
            skyToStage.z,
            starTemperatureK,
            starLuminositySolar,
            starDistanceAu,
            Math.toDegrees(shipYawRadians.toDouble()),
            playerCount,
            portalGeneration,
        )

    private companion object {
        /** 方向向量的最小长度：低于它说明采集到了零向量（`normalized()` 会得到 NaN）。 */
        const val MIN_DIRECTION_LENGTH = 0.5

        /** 落点高度与高度场取值的允许误差（米）。 */
        const val SELF_CONSISTENT_TOLERANCE_M = 1e-6
    }
}
