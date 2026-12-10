package com.spacetraveler.surface.gpu

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SurfaceWarmupApproachLaw` 的**算术锁**。
 *
 * ## 锁的是什么
 *
 * 这条律的输出直接乘进 `ApproachCorridor` 的指数逼近里，算错不会报错，
 * 只会变成"飞船永远到不了行星"或"减速毫无感觉、预热没藏住"。
 * 三种错误必须被抓住：
 *
 * 1. **反了**：`T` 与剩余时间同向（剩余越久越慢）才对；反了就等于越急越慢；
 * 2. **窗口不闭合**：不钳制时 `T · ln(d₀ / d换带)` 必须**恰好等于**剩余秒数，
 *    差 10% 就会在黑屏前 15 s 露馅；
 * 3. **贴脸时把船钉住**：`ln` 很小时不能给出无限大的 `T`，必须退到上限并让调用方退回 CPU。
 *
 * ## 口径出处
 *
 * 用户 2026-12-10 选 `T_MAX = 80 s`（perf 文档 §14.2：从 4° 半角起 `T=80` 正好藏住 152 s，
 * 起始速度仍在超巡量级内）。
 */
class SurfaceWarmupApproachLawTest {

    /** 地球半径（米）；与 `BodyScale` 里的参照值一致。 */
    private val earthRadiusM = 6_371_000.0

    @Test
    fun `换带距离等于半径除以 sin 半角`() {
        // 27.7° 是房间尺度算出的保角径上限（`PortholeSpace.surfaceShellHandoverDeg()`）。
        val expected = earthRadiusM / sin(SurfaceWarmupApproachLaw.HANDOVER_HALF_ANGLE_DEGREES * PI / 180.0)
        assertEquals(expected, SurfaceWarmupApproachLaw.handoverDistanceM(earthRadiusM), 1.0)
        // 量级自查：约 13 700 km 中心距（地球地面以上 7 300 km），与 perf §14 的读数同档。
        assertTrue(SurfaceWarmupApproachLaw.handoverDistanceM(earthRadiusM) in 13.6e6..13.8e6)
    }

    @Test
    fun `半径非法时换带距离退化为零`() {
        assertEquals(0.0, SurfaceWarmupApproachLaw.handoverDistanceM(0.0), 0.0)
        assertEquals(0.0, SurfaceWarmupApproachLaw.handoverDistanceM(-1.0), 0.0)
        assertEquals(0.0, SurfaceWarmupApproachLaw.handoverDistanceM(Double.NaN), 0.0)
    }

    @Test
    fun `预热已就绪时立刻回到正常时间常数`() {
        // 剩余 0 = 不用藏：这一帧就该按常规 10 s 到站律飞，不能让玩家多等。
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 0.0,
                centerDistanceM = 1.0e8,
                handoverDistanceM = 1.37e7,
            ),
            0.0,
        )
    }

    @Test
    fun `不钳制时 T 乘对数距离恰好等于剩余秒数`() {
        // 这是这条律的定义式：T = t / ln(d₀ / d换带)。
        val ratio = exp(2.0)
        val remaining = 100.0
        val handover = 1.37e7
        val t =
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = remaining,
                centerDistanceM = handover * ratio,
                handoverDistanceM = handover,
            )
        assertEquals(remaining, t * ln(ratio), 1e-6)
    }

    @Test
    fun `剩余越久 T 越大 越慢`() {
        val handover = 1.37e7
        val quick =
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 20.0,
                centerDistanceM = handover * exp(2.0),
                handoverDistanceM = handover,
            )
        val slow =
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 60.0,
                centerDistanceM = handover * exp(2.0),
                handoverDistanceM = handover,
            )
        assertTrue("剩余更久必须更慢，实际 $quick vs $slow", slow > quick)
    }

    @Test
    fun `窗口不够时钳到上限而不是无限大`() {
        // 已经进带（比换带边界还近）：没有对数距离可用，只能按上限慢，并由调用方退 CPU。
        assertEquals(
            80.0,
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 152.0,
                centerDistanceM = 1.0e7,
                handoverDistanceM = 1.37e7,
            ),
            0.0,
        )
    }

    @Test
    fun `152 s 在 80 s 上限处刚好够`() {
        // perf §14.2：从 4° 半角起，d₀/d换带 ≈ e^(152/80) = 6.69，正好落在上限上。
        val ratio = exp(152.0 / 80.0)
        val handover = 1.37e7
        val t =
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 152.0,
                centerDistanceM = handover * ratio,
                handoverDistanceM = handover,
            )
        assertEquals(80.0, t, 1e-6)
    }

    @Test
    fun `T 永不低于基础常数`() {
        // 预热只剩一点点时不能比正常飞得还快 —— 那会把"藏"变成"冲"。
        val t =
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 0.5,
                centerDistanceM = 1.0e9,
                handoverDistanceM = 1.37e7,
            )
        assertEquals(10.0, t, 1e-9)
    }

    @Test
    fun `入参非法时退回基础常数`() {
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = Double.NaN,
                centerDistanceM = 1.0e8,
                handoverDistanceM = 1.37e7,
            ),
            0.0,
        )
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 100.0,
                centerDistanceM = 0.0,
                handoverDistanceM = 1.37e7,
            ),
            0.0,
        )
        // 上限比基础常数还小（配置写错）时不许把基础常数压下来
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 100.0,
                centerDistanceM = 1.0e8,
                handoverDistanceM = 1.37e7,
                baseSeconds = 10.0,
                maxSeconds = 5.0,
            ),
            0.0,
        )
    }

    @Test
    fun `比换带边界更近时给上限`() {
        val handover = 1.37e7
        val t =
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 30.0,
                centerDistanceM = handover * 0.5,
                handoverDistanceM = handover,
            )
        assertEquals(80.0, t, 0.0)
        // 换带距离本身非法（半径读不到）也必须给上限，不能算出 NaN 传进限速器
        assertTrue(
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 30.0,
                centerDistanceM = 1.0e8,
                handoverDistanceM = 0.0,
            ).isFinite(),
        )
    }

    @Test
    fun `T 是有界的 不会因对数极小值爆掉`() {
        val handover = 1.37e7
        // 中心距只比换带边界远一丁点：ln ≈ 1e-9，T 会算到 1e11 量级，必须被上限接住。
        val t =
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 152.0,
                centerDistanceM = handover * (1.0 + 1e-9),
                handoverDistanceM = handover,
            )
        assertEquals(80.0, t, 0.0)
        assertTrue(abs(t) < 1e3)
    }

    // ─── 预热剩余秒数的外推（平台没有进度接口，见 `remainingSeconds` 注释）──────────

    @Test
    fun `剩余秒数等于预估减已过`() {
        assertEquals(100.0, SurfaceWarmupApproachLaw.remainingSeconds(160.0, 60.0), 1e-9)
        // 刚开始那一刻就是整个预估
        assertEquals(160.0, SurfaceWarmupApproachLaw.remainingSeconds(160.0, 0.0), 1e-9)
    }

    @Test
    fun `已过超过预估时剩余归零而不是负数`() {
        // 预估偏小必然发生（换 ROM / 更重的图）。负数传进限速器会被当成"已就绪"，
        // 但显式归零让调用方不必依赖那个副作用。
        assertEquals(0.0, SurfaceWarmupApproachLaw.remainingSeconds(160.0, 161.0), 0.0)
        assertEquals(0.0, SurfaceWarmupApproachLaw.remainingSeconds(160.0, 1.0e9), 0.0)
    }

    @Test
    fun `预估非法时视为无需等待`() {
        assertEquals(0.0, SurfaceWarmupApproachLaw.remainingSeconds(0.0, 10.0), 0.0)
        assertEquals(0.0, SurfaceWarmupApproachLaw.remainingSeconds(-1.0, 10.0), 0.0)
        assertEquals(0.0, SurfaceWarmupApproachLaw.remainingSeconds(Double.NaN, 10.0), 0.0)
        assertEquals(0.0, SurfaceWarmupApproachLaw.remainingSeconds(Double.POSITIVE_INFINITY, 10.0), 0.0)
    }

    @Test
    fun `已过时长非法时返回整个预估`() {
        // 时钟读不到（nanoTime 回绕 / 首次写入前）时按"刚起"处理：宁可多藏几秒，也不要 0 秒放行。
        assertEquals(160.0, SurfaceWarmupApproachLaw.remainingSeconds(160.0, Double.NaN), 0.0)
        assertEquals(160.0, SurfaceWarmupApproachLaw.remainingSeconds(160.0, -5.0), 0.0)
    }

    // ─── 走廊时间常数：把目标几何直接喂进这条律 ──────────────────────────────

    @Test
    fun `走廊常数用自己的半径算换带距`() {
        val handover = SurfaceWarmupApproachLaw.handoverDistanceM(earthRadiusM)
        val distance = handover * exp(2.0)
        val viaCorridor =
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 100.0,
                targetRadiusM = earthRadiusM,
                shipToTargetCenterM = distance,
            )
        val viaLaw =
            SurfaceWarmupApproachLaw.timeConstantSeconds(
                remainingWarmSeconds = 100.0,
                centerDistanceM = distance,
                handoverDistanceM = handover,
            )
        assertEquals(viaLaw, viaCorridor, 1e-9)
    }

    @Test
    fun `半径读不到时走廊常数退回基础常数 不猜`() {
        // 与 `handoverDistanceM(0)=0 ⇒ 上限` 不同：这里面对的是"目标认领失败"，
        // 正确的降级是"照常飞"，不是"按最慢飞 80 s"（那会让玩家无故被拖住）。
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 152.0,
                targetRadiusM = 0.0,
                shipToTargetCenterM = 1.0e8,
            ),
            0.0,
        )
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 152.0,
                targetRadiusM = Double.NaN,
                shipToTargetCenterM = 1.0e8,
            ),
            0.0,
        )
        // 中心距非法同理（船正好在天体中心 / 数据没来）
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 152.0,
                targetRadiusM = earthRadiusM,
                shipToTargetCenterM = 0.0,
            ),
            0.0,
        )
    }

    @Test
    fun `走廊常数在预热已就绪时就是基础常数`() {
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 0.0,
                targetRadiusM = earthRadiusM,
                shipToTargetCenterM = 1.0e8,
            ),
            0.0,
        )
    }

    @Test
    fun `走廊常数在换带边界以内退回基础常数 不把玩家钉住`() {
        // 2026-12-10 模拟器实测：52 km 高度（中心距 6 424 km < 换带距 13 706 km）+ 预热中，
        // 旧实现会给出 T=80 s，亚光速接近几乎停住。已经进带就没有"藏"的余地，
        // 正确的降级是照常飞、窗面退回 CPU 光栅。
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 152.0,
                targetRadiusM = earthRadiusM,
                shipToTargetCenterM = 1.0e7,
            ),
            0.0,
        )
        // 恰好落在边界上同样不减速（边界是"开始由 GPU 窗面画"的位置，不是减速窗口）
        assertEquals(
            10.0,
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 152.0,
                targetRadiusM = earthRadiusM,
                shipToTargetCenterM = SurfaceWarmupApproachLaw.handoverDistanceM(earthRadiusM),
            ),
            0.0,
        )
    }

    @Test
    fun `走廊常数在边界外很远处仍受 80 s 上限约束`() {
        // 刚出边界一点点：ln ≈ 1e-4，不钳制会算到 1e6 秒量级，必须被上限接住。
        val handover = SurfaceWarmupApproachLaw.handoverDistanceM(earthRadiusM)
        assertEquals(
            80.0,
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 152.0,
                targetRadiusM = earthRadiusM,
                shipToTargetCenterM = handover * (1.0 + 1e-4),
            ),
            0.0,
        )
    }

    @Test
    fun `走廊常数在边界外按对数距离现算`() {
        // 边界外 e² 倍（约 1.0×10⁸ m ≈ 10 万 km）：152 s 剩余应给出 152/2 = 76 s，未被上限吃掉。
        val handover = SurfaceWarmupApproachLaw.handoverDistanceM(earthRadiusM)
        assertEquals(
            76.0,
            SurfaceWarmupApproachLaw.corridorTimeConstantSeconds(
                remainingWarmSeconds = 152.0,
                targetRadiusM = earthRadiusM,
                shipToTargetCenterM = handover * exp(2.0),
            ),
            1e-6,
        )
    }
}
