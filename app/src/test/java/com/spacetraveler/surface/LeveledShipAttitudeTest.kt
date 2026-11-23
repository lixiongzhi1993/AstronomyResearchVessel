package com.spacetraveler.surface

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.skin.EarthSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 贴地摆位姿态的回归锁（BUG-0148 第 2 次复现）。
 *
 * ## 锁的是什么
 *
 * 地形块与星空都按 `R = Δ·A⁻¹` 摆（`TerrainSurfaceRig.placeTerrainRoot`），
 * 所以"当地天顶在 Stage 里朝哪儿"= `R·upBody = A⁻¹·upBody`。
 * 地面必须在脚下 ⇒ `R·upBody` 必须等于 Stage `+Y`。
 *
 * ## 为什么必须写成用例
 *
 * 2026-11-20 把 `aligning(+Y → 天顶)` 改成了 `aligning(天顶 → +Y)`（正好取逆），
 * 于是 `R·天顶 = A⁻¹·天顶` 不再是 `+Y`：赤道落点（天顶 ⊥ Y）恰好落到 `−Y`（整幕翻转，
 * 地面在眼睛上方），中纬度落点落到 `cos2θ` 附近（θ = 天顶与 Y 的夹角，23°N 时 y ≈ −0.69，
 * 地面被甩到侧上方）。两个方向的代码只差参数顺序，人眼读代码看不出来 ——
 * 只能靠这个断言（`R·天顶 = +Y`）拦。判据与 S 无关：**不看姿态本身，只看它产出的世界朝向**。
 */
class LeveledShipAttitudeTest {

    private val earthRadiusM = 6_371_000.0

    /** 四个落点：赤道本初子午线、赤道 180°E（太平洋）、北半球陆地、西经高纬。 */
    private val landingPoints =
        listOf(
            "本初子午线 0N/0E" to EarthSkin.directionOfLatitudeLongitudeDeg(0.0, 0.0),
            "太平洋 0N/180E" to EarthSkin.directionOfLatitudeLongitudeDeg(0.0, 180.0),
            "撒哈拉 23N/10E" to EarthSkin.directionOfLatitudeLongitudeDeg(23.0, 10.0),
            "北美 40N/100W" to EarthSkin.directionOfLatitudeLongitudeDeg(40.0, -100.0),
        )

    @Test
    fun `摆平姿态必须把当地天顶送到 Stage 正上方`() {
        for ((name, upBody) in landingPoints) {
            val attitude = GroundSkyOrientation.leveledShipAttitude(upBody)
            // 模型标定 Δ 为单位阵时 R = A⁻¹（FlightState.withShipAttitude）
            val skyToStage = attitude.conjugate()
            val groundNormalInStage = skyToStage.rotate(upBody.toVec3())
            assertEquals("$name 地法线的 Stage −Y（地面被翻到头顶）", 0f, groundNormalInStage.x, 1e-5f)
            assertEquals("$name 地法线的 Stage −Y（地面被翻到头顶）", 1f, groundNormalInStage.y, 1e-5f)
            assertEquals("$name 地法线的 Stage −Y（地面被翻到头顶）", 0f, groundNormalInStage.z, 1e-5f)
        }
    }

    @Test
    fun `取逆的旧写法必须被判失败_防止改回去`() {
        // 这条不是"要求旧写法错"，而是把 2026-11-20 踩到的形状写成可执行的反例：
        // `aligning(天顶 → +Y)` 是正确写法的逆，地法线落在 Stage −Y。
        for ((name, upBody) in landingPoints) {
            val inverted =
                FlightQuat.aligning(
                    from = upBody.toVec3(),
                    to = Vec3.UP,
                )
            val groundNormalInStage = inverted.conjugate().rotate(upBody.toVec3())
            assertTrue("$name 取逆后仍被送到 +Y，说明本用例的判据失效", groundNormalInStage.y < 0.5f)
        }
    }

    @Test
    fun `赤道落点的天顶与锚向必须同向_不能差 180 度`() {
        // 顺带锁住 `EarthSkin.directionOfLatitudeLongitudeDeg` 到 SurfaceFrame.up 的一致性：
        // 摆位姿态用的是子点方向，SurfaceFrame 的 up 也必须就是它，二者不能有符号差。
        val upBody = EarthSkin.directionOfLatitudeLongitudeDeg(0.0, 180.0)
        val frame = SurfaceFrame(anchorDirection = upBody, bodyRadiusM = earthRadiusM, anchorAltitudeM = 0.0)
        assertEquals(1.0, DoubleVec3.dot(frame.up, upBody), 1e-9)
    }

    /** 双精度方向 → 单精度（用例内部用，避免依赖 navigation 包的内建扩展）。 */
    private fun DoubleVec3.toVec3(): Vec3 = Vec3(x.toFloat(), y.toFloat(), z.toFloat())
}
