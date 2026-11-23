package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.math.phaseBasisOf
import com.spacetraveler.navigation.SurfaceGeo
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * **跨带一致性**：同一 `(天体, 纬度, 经度)` 在 T0 圆面 / T1 球面代理 / T2 曲壳 / T3 地形块
 * 四条路径上求出的天体固定系方向必须同向（点积 ≥ 0.9999）。
 *
 * ## 为什么这组用例必须先红（审查 §3.1 / 缺口 #10）
 *
 * 四条路径对"用哪个系"的判定挂在 `useEarthSkin` 上：地球（真实皮肤）走
 * `SkyToBodyFrame`，**其余天体维持天球系**。于是同一座山 / 同一片大陆：
 *
 * | 档 | 输入方向所在系 | 生产代码 |
 * | --- | --- | --- |
 * | T0 圆面（1.2°–12°） | 程序化天体：**天球系**；地球：天体固定系 | `PortholeSpace.kt:4122-4141` |
 * | T1 球面代理（12°–60°） | 程序化天体：**天球系**；地球：天体固定系 | `PortholeSpace.kt:3573` |
 * | T2 曲壳（60°–85°） | 天体固定系（`SurfaceBandGeometry.outwardDirectionUnit`） | `SurfaceBandAssembly.kt:449-455` |
 * | T3 地形块（≥85°） | 天体固定系（块顶点、锚点） | `PortholeSpace.kt:10948-11071` |
 *
 * 到站船头 `(0,0,-1)` 时两个系差 `(x,y,z) → (−x, y, −z)`（经度 180°）：只在 T0/T1 出现，
 * T2/T3 不出现 —— 跨过 12° / 60° 时同一片地貌会"换一片脸"。
 *
 * ## 改前是红的，现在是绿的
 *
 * 本用例最初用 [bandDirectionBeforeFix] 逐字复刻改前生产代码的判定（`useEarthSkin` 为假
 * ⇒ 不换算）：程序化天体在 T0/T1 与 T2/T3 的方向点积为 **−1.0**（正好对跖，经度 180°），
 * 极区东向在 76.5° 夹角 **126.2°**（2026-11-22 跑出）。
 *
 * 修复后断言不变，被测对象改为生产代码的唯一判定 [SurfaceBandBodyFrame.bodyFrameFor]：
 * 它只按档位回答"要不要换算"，签名里没有天体身份 / 皮肤参数，所以这类分叉无法再写回来。
 */
class SurfaceBandBodyFrameConsistencyTest {

    /** 跨带同向判据：点积下限 `0.9999` ≈ 夹角 0.81°，远小于任何一档的可见误差。 */
    private val crossBandDot = 0.9999

    /** 覆盖三档到站船头：默认值、倾斜、以及"望向天顶"的退化档。 */
    private val starForwards: List<DoubleVec3> =
        listOf(
            DoubleVec3(0.0, 0.0, -1.0),
            DoubleVec3(0.3, 0.1, -0.94).normalized(),
            DoubleVec3(0.0, 1.0, 0.0),
        )

    /** 覆盖赤道 / 中纬 / 高纬 / 近极点的地理点（纬度, 经度）。 */
    private val geographicPoints: List<Pair<Double, Double>> =
        listOf(
            0.0 to 0.0,
            23.0 to 10.0,
            45.0 to 170.0,
            75.0 to 300.0,
            85.0 to 20.0,
            88.5 to 40.0,
            89.9 to 120.0,
            -60.0 to 200.0,
        )

    /**
     * 天体固定系里由 `(纬度, 经度)` 反解的方向（与 [SurfaceGeo] 的同一套口径）：
     * 极轴 `+Y`、本初子午线 `+Z`、东 0 = `+X`。
     *
     * @param latitudeDeg 纬度（度，北正）
     * @param longitudeDeg 经度（度，东经为正）
     */
    private fun bodyDirectionOf(latitudeDeg: Double, longitudeDeg: Double): DoubleVec3 {
        val latitude = Math.toRadians(latitudeDeg)
        val longitude = Math.toRadians(longitudeDeg)
        val eastAtPrimeMeridian = DoubleVec3.cross(SurfaceGeo.POLE_AXIS, SurfaceGeo.PRIME_MERIDIAN).normalized()
        return (eastAtPrimeMeridian * (cos(latitude) * sin(longitude)) +
            SurfaceGeo.POLE_AXIS * sin(latitude) +
            SurfaceGeo.PRIME_MERIDIAN * (cos(latitude) * cos(longitude)))
            .normalized()
    }

    /**
     * 四档各自的"档内方向" → 天体固定系方向。
     *
     * T0 / T1 走生产判定 [SurfaceBandBodyFrame.bodyFrameFor]；T2 / T3 的几何本来就建在
     * 天体固定系里（判定返回 `null`），所以它们的答案就是 [bodyDirectionOf] 本身。
     *
     * @param band 待测的档
     * @param frame 本帧的天球系 → 天体固定系 映射
     * @param skyDirection 该档看到的"天体中心方向"（天球系）
     * @param bodyDirection 期望的天体固定系方向（T2/T3 的输入）
     */
    private fun bandDirection(
        band: SurfaceBand,
        frame: SkyToBodyFrame,
        skyDirection: DoubleVec3,
        bodyDirection: DoubleVec3,
    ): DoubleVec3 {
        val mapping = SurfaceBandBodyFrame.bodyFrameFor(band, frame)
        return mapping?.toBody(skyDirection) ?: bodyDirection
    }

    /**
     * 同一经纬度在四档求出的方向必须同向。
     *
     * T2 / T3 的输入方向**本来就是天体固定系**（几何建在体固系），所以它们的答案就是
     * [bodyDirectionOf] 本身；T0 / T1 必须经同一个映射换算回来。
     */
    @Test
    fun `同一经纬度在四档求出的方向必须同向`() {
        for (forward in starForwards) {
            val frame = SkyToBodyFrame(forward)
            for ((latitude, longitude) in geographicPoints) {
                val bodyDirection = bodyDirectionOf(latitude, longitude)
                val skyDirection = frame.toSky(bodyDirection)
                for (band in listOf(
                    SurfaceBand.T0_IMPOSTOR,
                    SurfaceBand.T1_SPHERE_PROXY,
                    SurfaceBand.T2_SHELL_BAND,
                    SurfaceBand.T3_TERRAIN,
                )) {
                    val direction =
                        bandDirection(band, frame, skyDirection, bodyDirection)
                    val dot = DoubleVec3.dot(direction.normalized(), bodyDirection)
                    assertTrue(
                        "到站船头=${forward.describe(2)} 纬度=$latitude 经度=$longitude " +
                            "${band.name} 与天体固定系不同向（点积=$dot）",
                        dot >= crossBandDot,
                    )
                }
            }
        }
    }

    /**
     * 判定"只看档，不看天体"：T0 / T1 必须返回映射，T2 / T3 / T4 必须返回 `null`。
     *
     * 这条断言是缺口 #10 的结构性锁：改前判定签名里有 `useEarthSkin`，
     * 现在签名里没有天体参数 —— 想再按天体分叉就必须先改这里，用例会当场变红。
     */
    @Test
    fun `体固系判定只看档不看天体`() {
        val frame = SkyToBodyFrame(DoubleVec3(0.0, 0.0, -1.0))
        for (band in listOf(SurfaceBand.T0_IMPOSTOR, SurfaceBand.T1_SPHERE_PROXY)) {
            assertTrue("${band.name} 必须换算到天体固定系", SurfaceBandBodyFrame.bodyFrameFor(band, frame) != null)
        }
        for (band in listOf(SurfaceBand.T2_SHELL_BAND, SurfaceBand.T3_TERRAIN, SurfaceBand.T4_TOUCHDOWN)) {
            assertTrue(
                "${band.name} 的几何已在天体固定系，不能再换算一次",
                SurfaceBandBodyFrame.bodyFrameFor(band, frame) == null,
            )
        }
    }

    /**
     * 极区**东向只有一套答案**：`SurfaceGeo.enuOf`（经纬度读数 / 地形锚点）与
     * `phaseBasisOf`（圆面 UV / 云场切向基）对同一点必须给出同一个东。
     *
     * ## 改前为什么红（审查 §3.1「极区退化三套阈值」）
     *
     * `SurfaceGeo.POLE_GUARD_DOT = 0.9995`（距极点 1.8°）与
     * `PhaseBasis` 的 `POLE_ALIGNMENT_LIMIT = 0.97`（距极点 14.1°）不同值：
     * 纬度 **75.9°–88.2°** 之间，前者用真东 `cross(+Y, d)`，后者已切到 `cross(+X, d)`，
     * 同一片地表在两处读出不同的东 —— 圆面上的纹理朝向与地形锚点的东南北不一致。
     */
    @Test
    fun `极区东向只有一套答案`() {
        val latitudes = doubleArrayOf(0.0, 30.0, 60.0, 75.9, 76.5, 80.0, 85.0, 88.0, 88.5, 89.5, 89.9, 90.0)
        for (latitude in latitudes) {
            val direction = bodyDirectionOf(latitude, 37.0)
            val surfaceEast = SurfaceGeo.enuOf(direction)?.east ?: error("纬度 $latitude 没有 ENU 基")
            val phaseEast = phaseBasisOf(direction).east
            val dot = DoubleVec3.dot(surfaceEast, phaseEast)
            assertTrue(
                "纬度 $latitude：SurfaceGeo 的东与相位基的东不同向（点积=$dot，" +
                    "夹角=${Math.toDegrees(kotlin.math.acos(dot.coerceIn(-1.0, 1.0)))}°）",
                abs(dot) >= crossBandDot,
            )
        }
    }
}
