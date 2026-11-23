package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 地表接近用到的两段**纯几何**（JVM 可测）：船体倾角、扫描段的水平漂移方向。
 *
 * 单独抽出来的理由：这两件事都容易写成"在宿主里就地拼一行向量运算"，
 * 一旦哪次把 `east` 的参考轴写错，表现是"扫描时船往天空里漂"或"倾角永远 0"
 * —— 都是只能在模拟器里人眼发现的错误。放成纯函数就能直接断言。
 */
object SurfaceGeometry {

    /** 判零阈值（方向向量长度平方）。 */
    private const val DEGENERATE_EPSILON = 1e-12

    /** 极点判据：`|北极 × 径向|²` 小于它时换 +X 作参考轴（与 `LandingSite` 同一条经验值）。 */
    private const val POLE_EPSILON = 1e-12

    /**
     * 船体倾角：船体"上"方向与当地天顶的夹角（度）。
     *
     * 两向量必须**在同一坐标系**里：本项目里船体姿态 `A`（船体 → 天球）作用在 `+Y` 上得到的
     * 就是"船头朝上的方向"，而摆平的目标 `leveledShipAttitude(up)` 满足 `A·(+Y) = up`，
     * 所以两者直接点积就是倾角（见 `GroundSkyOrientation.leveledShipAttitude` 的推导）。
     *
     * @param shipUpUnit 船体上方向（与 `upUnit` 同坐标系，不必单位化）
     * @param upUnit 当地天顶（单位方向）
     * @return `[0, 180]` 度；任一输入退化时返回 0（视为已摆平，避免把流程卡死在摆平段）
     */
    fun tiltDegrees(shipUpUnit: DoubleVec3, upUnit: DoubleVec3): Double {
        if (shipUpUnit.lengthSquared() < DEGENERATE_EPSILON) return 0.0
        if (upUnit.lengthSquared() < DEGENERATE_EPSILON) return 0.0
        val a = shipUpUnit.normalized()
        val b = upUnit.normalized()
        val dot = (a.x * b.x + a.y * b.y + a.z * b.z).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(dot))
    }

    /**
     * 扫描段的漂移方向：从 [upUnit] 出发，沿当地**东向**走过 [offsetM] 米后的方向。
     *
     * ## 东向怎么取
     *
     * 与 `LandingSite.TangentFrame` 完全同一套：`east = normalize(北极 × 径向)`，
     * 极点附近（`|北 × 径向|` 退化）换 `+X` 作参考轴。两处取不同的东向会让
     * "全息盘上的坡向"与"扫描漂移方向"整体错开 —— 玩家看到船往盘的侧面滑。
     *
     * @param upUnit 当前径向（不必单位化；退化时原样返回）
     * @param offsetM 沿东向走过的距离（米；0 = 不动）
     * @param radiusM 天体半径（米，> 0；否则按不动处理）
     * @return 偏移后的**单位**方向；输入退化时返回 `null`
     */
    fun driftEast(upUnit: DoubleVec3, offsetM: Double, radiusM: Double): DoubleVec3? {
        val up = upUnit.normalized()
        if (up.lengthSquared() < DEGENERATE_EPSILON) return null
        if (!offsetM.isFinite() || offsetM == 0.0 || !(radiusM > 0.0)) return up
        var eastX = up.z
        var eastY = 0.0
        var eastZ = -up.x
        var lengthSquared = eastX * eastX + eastZ * eastZ
        if (lengthSquared < POLE_EPSILON) {
            // 北极 × 径向 退化：换 +X 作参考轴（与 `LandingSite.TangentFrame.of` 一致）
            eastX = 0.0
            eastY = -up.z
            eastZ = up.y
            lengthSquared = eastY * eastY + eastZ * eastZ
        }
        val length = max(sqrt(lengthSquared), DEGENERATE_EPSILON)
        // 角偏移取 `米 ÷ 半径`：3.3 m 的足迹在地球上是 5e-7 弧度，与 atan 的差 < 1e-9。
        val angleRad = offsetM / radiusM
        return DoubleVec3(
            up.x + eastX / length * angleRad,
            up.y + eastY / length * angleRad,
            up.z + eastZ / length * angleRad,
        ).normalized()
    }
}
