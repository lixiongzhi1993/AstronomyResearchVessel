package com.spacetraveler.warp

import com.spacetraveler.galaxy.GalaxyPointLod
import com.spacetraveler.universe.adapter.distanceForHalfAngle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.tan

/**
 * 逼近六段的时间线锁（`galaxy-model-and-approach.md` §3）。
 *
 * 这些边界是**设计值**：它们决定"模型什么时候出现""白闪什么时候打"。
 * 模拟器帧循环在头姿静止时只有约 1 Hz（KB C31），截图必然错过边界，
 * 所以边界正确性只能靠这里钉住。
 */
class WarpApproachTimelineTest {

    // ---- ① 分段判据 ----

    @Test
    fun `六段的边界落在设计值上`() {
        // 每一段用"边界内 0.01 s"取样，避免正好压在边界上时分档含糊
        assertEquals(WarpApproachStage.STAR_POINT, WarpApproachTimeline.stageOf(9.99))
        assertEquals(WarpApproachStage.STAR_POINT, WarpApproachTimeline.stageOf(6.01))
        assertEquals(WarpApproachStage.GLARE_COVER, WarpApproachTimeline.stageOf(6.0))
        assertEquals(WarpApproachStage.GLARE_COVER, WarpApproachTimeline.stageOf(3.01))
        assertEquals(WarpApproachStage.MODEL_REVEAL, WarpApproachTimeline.stageOf(3.0))
        assertEquals(WarpApproachStage.MODEL_REVEAL, WarpApproachTimeline.stageOf(2.41))
        assertEquals(WarpApproachStage.IN_FACE, WarpApproachTimeline.stageOf(2.4))
        assertEquals(WarpApproachStage.IN_FACE, WarpApproachTimeline.stageOf(0.61))
        assertEquals(WarpApproachStage.STREAK_FLASH, WarpApproachTimeline.stageOf(0.6))
        assertEquals(WarpApproachStage.STREAK_FLASH, WarpApproachTimeline.stageOf(0.06))
        assertEquals(WarpApproachStage.SKY_SWAP, WarpApproachTimeline.stageOf(0.05))
        assertEquals(WarpApproachStage.SKY_SWAP, WarpApproachTimeline.stageOf(0.0))
    }

    @Test
    fun `窗口没开时按满 10 秒处理 不会被读成该换天`() {
        // null → NO_CLOCK，绝不能落到 SKY_SWAP（那会一帧内把天换掉）
        assertEquals(WarpApproachTimeline.NO_CLOCK, WarpApproachTimeline.clampSeconds(null), 0.0)
        assertEquals(WarpApproachStage.STAR_POINT, WarpApproachTimeline.stageOf(null))
        assertEquals(WarpApproachStage.STAR_POINT, WarpApproachTimeline.stageOf(Double.NaN))
        assertEquals(WarpApproachStage.STAR_POINT, WarpApproachTimeline.stageOf(99.0))
        // 负时钟夹到 0：已经到站，就是该换天那一帧
        assertEquals(WarpApproachStage.SKY_SWAP, WarpApproachTimeline.stageOf(-3.0))
    }

    // ---- ② 光斑遮挡 ----

    @Test
    fun `光斑只在遮挡与显形两段存在 且必能盖住模型`() {
        // 光点段不该有光斑（那时只有贴片 / 光点）
        assertEquals(0f, WarpApproachTimeline.visualAt(8.0, modelReady = false).glareIntensity, 1e-6f)
        // 遮挡段满亮度
        assertEquals(1f, WarpApproachTimeline.visualAt(5.0, modelReady = false).glareIntensity, 1e-6f)
        // 显形段亮度单调降到 0
        val atStart = WarpApproachTimeline.visualAt(3.0, modelReady = true).glareIntensity
        val mid = WarpApproachTimeline.visualAt(2.7, modelReady = true).glareIntensity
        val atEnd = WarpApproachTimeline.visualAt(2.4, modelReady = true).glareIntensity
        assertEquals(1f, atStart, 1e-4f)
        assertTrue("显形中途应介于两者之间（实际 $mid）", mid in 0f..1f && mid < atStart && mid > 0f)
        assertTrue("显形结束时应该已经透明（实际 $atEnd）", atEnd < 1e-3f)
        // 放大段之后不再画光斑
        assertEquals(0f, WarpApproachTimeline.visualAt(1.5, modelReady = true).glareHalfAngleDeg, 1e-6f)

        // 光斑半角必须比模型盘面大 GLARE_COVER_RATIO 倍，否则模型会在边缘"长出来"
        val cover = WarpApproachTimeline.halfAngleForDistance(WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M)
        val glareAtReveal = WarpApproachTimeline.visualAt(3.0, modelReady = true).glareHalfAngleDeg
        assertEquals(
            "遮挡半角 = 显形距离下的盘面半角 × 倍率",
            cover * WarpApproachTimeline.GLARE_COVER_RATIO,
            glareAtReveal,
            1e-3f,
        )
    }

    // ---- ③ 模型显形 ----

    @Test
    fun `模型就绪前不出模型 就绪后才在第 ③ 段显形`() {
        // 光点 / 光斑两段：模型不可见（后台在建）
        assertFalse(WarpApproachTimeline.visualAt(8.0, modelReady = true).modelVisible)
        assertFalse(WarpApproachTimeline.visualAt(4.0, modelReady = true).modelVisible)
        // 没建好就走降级：第 ③④⑤ 段也一律不可见（由光斑顶替）
        assertFalse(WarpApproachTimeline.visualAt(2.7, modelReady = false).modelVisible)
        assertFalse(WarpApproachTimeline.visualAt(1.5, modelReady = false).modelVisible)
        // 建好之后：显形、放大、拉线三段可见；换天那一帧必须已经隐藏
        assertTrue(WarpApproachTimeline.visualAt(2.7, modelReady = true).modelVisible)
        assertTrue(WarpApproachTimeline.visualAt(1.5, modelReady = true).modelVisible)
        assertTrue(WarpApproachTimeline.visualAt(0.3, modelReady = true).modelVisible)
        assertFalse("换天时模型必须已经隐藏", WarpApproachTimeline.visualAt(0.0, modelReady = true).modelVisible)
    }

    @Test
    fun `曝光从过曝降到正常`() {
        assertEquals(
            WarpApproachTimeline.REVEAL_EXPOSURE,
            WarpApproachTimeline.visualAt(3.0, modelReady = true).modelExposure,
            1e-4f,
        )
        val mid = WarpApproachTimeline.visualAt(2.7, modelReady = true).modelExposure
        assertTrue("显形中途应介于过曝与正常之间（实际 $mid）", mid < WarpApproachTimeline.REVEAL_EXPOSURE && mid > 1f)
        assertEquals(
            WarpApproachTimeline.NORMAL_EXPOSURE,
            WarpApproachTimeline.visualAt(2.4, modelReady = true).modelExposure,
            1e-4f,
        )
    }

    // ---- ④ 原地放大（2026-12-11 需求变更：不再收缩距离） ----

    @Test
    fun `原地放大 盘面半角必须越过舷窗对角半角`() {
        val reveal = WarpApproachTimeline.visualAt(3.0, modelReady = true)
        assertEquals(WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M, reveal.modelDistanceM, 1e-4f)
        assertEquals("显形那一刻不放大", 1f, reveal.modelScale, 1e-6f)
        assertEquals("显形那一刻没有可填充的余量", 0f, reveal.pointFillFraction, 1e-6f)
        // 显形那一刻大约 18°：一个"在窗里"的星系，而不是一出现就糊满整扇窗
        val revealAngle = WarpApproachTimeline.halfAngleForDistance(reveal.modelDistanceM)
        assertEquals(18f, revealAngle, 1.0f)

        val face = WarpApproachTimeline.visualAt(0.6, modelReady = true)
        assertEquals("放大终态距离必须仍是显形距离", WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M, face.modelDistanceM, 1e-4f)
        assertEquals(WarpApproachTimeline.IN_FACE_SCALE, face.modelScale, 1e-4f)
        assertEquals("放大终态点云必须填满", 1f, face.pointFillFraction, 1e-4f)
        // 名义舷窗（1.2 × 0.8 m，眼距约 0.9 m）对角半角约 39°；放大要明显超过它，边缘才出框
        val faceAngle = WarpApproachTimeline.halfAngleForScale(face.modelScale)
        assertTrue("放大终态半角必须 > 45°（实际 $faceAngle）", faceAngle > 45f)
        // 2026-12-11 第二版上限：终态要"占据 145° 视野"⇒ 半角 72.5°（负责人明确要求）
        assertEquals(72.5f, faceAngle, 0.2f)
        assertEquals("终态全角就是 IN_FACE_FOV_DEGREES", WarpApproachTimeline.IN_FACE_FOV_DEGREES, faceAngle * 2f, 0.4f)
        assertEquals("与 IN_FACE_HALF_ANGLE_DEG 同一口径", WarpApproachTimeline.IN_FACE_HALF_ANGLE_DEG, faceAngle, 1e-3f)
    }

    @Test
    fun `145 度视野的终态倍率必须由半角反推 而不是手写`() {
        // 反推关系：scale = D × tan(θ) / R。任何一处参数改动都必须让倍率跟着变，
        // 手写一个 9.73 会在"显形距离 / 盘半径"改动后悄悄失配。
        val expected =
            (WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M *
                tan(Math.toRadians((WarpApproachTimeline.IN_FACE_FOV_DEGREES / 2f).toDouble())) /
                WarpApproachTimeline.MODEL_DISK_RADIUS_M).toFloat()
        assertEquals(expected, WarpApproachTimeline.IN_FACE_SCALE, 1e-3f)
        // 倍率上限必须容得下它：上限一旦回落，时间线算出来的终态会被 rig 夹掉，
        // 画面就停在"小于 145°"而日志还在报 145°（两处各写一个数时的典型失配）
        assertTrue(
            "原地放大上限 ${GalaxyPointLod.MAX_IN_PLACE_SCALE} × 必须容得下终态 ${WarpApproachTimeline.IN_FACE_SCALE} ×",
            GalaxyPointLod.MAX_IN_PLACE_SCALE >= WarpApproachTimeline.IN_FACE_SCALE,
        )
    }

    @Test
    fun `原地放大段倍率单调增长 距离恒定 填充单调`() {
        var previousScale = 0f
        var previousFill = 0f
        // 从 2.4 s 扫到 0.6 s：倍率与填充都必须一路变大，距离一路不变
        var t = WarpApproachTimeline.REVEAL_END_SECONDS
        while (t > WarpApproachTimeline.FACE_END_SECONDS) {
            val visual = WarpApproachTimeline.visualAt(t, modelReady = true)
            assertTrue("距离必须恒定（t=$t，${visual.modelDistanceM}）", visual.modelDistanceM == WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M)
            assertTrue("倍率应单调增长（t=$t，${visual.modelScale} 不大于 $previousScale）", visual.modelScale >= previousScale - 1e-6f)
            assertTrue("填充应单调增长（t=$t，${visual.pointFillFraction} 小于 $previousFill）", visual.pointFillFraction >= previousFill - 1e-6f)
            previousScale = visual.modelScale
            previousFill = visual.pointFillFraction
            t -= 0.05
        }
        assertEquals(WarpApproachTimeline.IN_FACE_SCALE, previousScale, 0.05f)
        assertEquals(1f, previousFill, 0.01f)
    }

    // ---- ⑤ 向后拉伸 + 拉线闪白 ----

    @Test
    fun `向后拉伸从放大段起步 拉线段继续拉到 8 倍`() {
        // 显形段不拉伸（还是"窗里的一颗"）
        assertEquals(1f, WarpApproachTimeline.visualAt(3.0, modelReady = true).modelStretch, 1e-4f)
        // 放大段**内部**已经拉起向后拉伸（需求 2026-12-11：场景切换靠拉伸 + 红移完成）
        val faceMid = WarpApproachTimeline.visualAt(1.5, modelReady = true).modelStretch
        assertTrue(
            "放大中途必须在拉伸（实际 $faceMid）",
            faceMid > 1f && faceMid < WarpApproachTimeline.IN_FACE_STRETCH,
        )
        assertEquals(
            "放大段终点必须到 IN_FACE_STRETCH（不许跳变）",
            WarpApproachTimeline.IN_FACE_STRETCH,
            WarpApproachTimeline.visualAt(WarpApproachTimeline.FACE_END_SECONDS, modelReady = true).modelStretch,
            1e-4f,
        )
        // 拉线段从 IN_FACE_STRETCH 继续涨到 8，不回到 1（旧版在这里会从 1 重新开始）
        val streakStart = WarpApproachTimeline.visualAt(0.6, modelReady = true).modelStretch
        val mid = WarpApproachTimeline.visualAt(0.3, modelReady = true).modelStretch
        assertEquals("拉线起点必须接上放大段的终值", WarpApproachTimeline.IN_FACE_STRETCH, streakStart, 1e-4f)
        assertTrue("中途应在涨（实际 $mid）", mid > WarpApproachTimeline.IN_FACE_STRETCH && mid < WarpApproachTimeline.STREAK_STRETCH)
        assertEquals(
            WarpApproachTimeline.STREAK_STRETCH,
            WarpApproachTimeline.visualAt(WarpApproachTimeline.FLASH_END_SECONDS, modelReady = true).modelStretch,
            1e-4f,
        )

        // 白光跟着拉线一起抬：从 0 到 1
        assertEquals(0f, WarpApproachTimeline.visualAt(0.6, modelReady = true).flashCover, 1e-4f)
        val flashMid = WarpApproachTimeline.visualAt(0.3, modelReady = true).flashCover
        assertTrue("白闪中途应半遮（实际 $flashMid）", flashMid > 0f && flashMid < 1f)
    }

    // ---- ⑥ 换天 ----

    @Test
    fun `换天只在最后那一小段提一次`() {
        // 前面所有段都不许提交换天，否则天球会被反复重挂
        assertFalse(WarpApproachTimeline.visualAt(9.0, modelReady = true).skySwapDue)
        assertFalse(WarpApproachTimeline.visualAt(4.0, modelReady = true).skySwapDue)
        assertFalse(WarpApproachTimeline.visualAt(2.7, modelReady = true).skySwapDue)
        assertFalse(WarpApproachTimeline.visualAt(1.0, modelReady = true).skySwapDue)
        assertFalse(WarpApproachTimeline.visualAt(0.2, modelReady = true).skySwapDue)
        assertTrue(WarpApproachTimeline.visualAt(0.05, modelReady = true).skySwapDue)
        assertTrue(WarpApproachTimeline.visualAt(0.0, modelReady = true).skySwapDue)
        // 换天那一帧必须满白遮盖 —— 玩家不该看见天球被替换的瞬间
        assertEquals(1f, WarpApproachTimeline.visualAt(0.0, modelReady = true).flashCover, 1e-6f)
    }

    // ---- 换算两向一致 ----

    @Test
    fun `半角与距离互为逆运算`() {
        for (angle in listOf(5f, 18f, 30f, 51f)) {
            val distance = WarpApproachTimeline.distanceForHalfAngle(angle)
            val back = WarpApproachTimeline.halfAngleForDistance(distance)
            assertEquals("角度 $angle 往返应一致", angle, back, 1e-3f)
        }
        // 距离趋近 0 时半角趋近 90°，不能出 NaN / Infinity
        val near = WarpApproachTimeline.halfAngleForDistance(0f)
        assertTrue("零距离应夹到极大半角（实际 $near）", near > 89f && near <= 90f)
        assertEquals(90f, WarpApproachTimeline.halfAngleForDistance(-1f), 1f)
    }

    // ---- ⑦ 表演时长可配（需求 2：5–10 s） ----

    @Test
    fun `六段按比例缩放 五秒与十秒分段顺序一致`() {
        // 5 s 与 10 s 的同一"相对位置"必须落在同一段：需求要的是整体压缩，不是重排
        for (fraction in listOf(0.98, 0.9, 0.75, 0.5, 0.28, 0.2, 0.04)) {
            val atTen = WarpApproachTimeline.stageOf(
                10.0 * (1.0 - fraction) * 0.999,
                durationSeconds = 10.0,
            )
            val atFive = WarpApproachTimeline.stageOf(
                5.0 * (1.0 - fraction) * 0.999,
                durationSeconds = 5.0,
            )
            assertEquals("相对位置 $fraction 处两档时长应落在同一段", atTen, atFive)
        }
    }

    @Test
    fun `短表演里白闪仍排在贴脸之后`() {
        // 5 s 的表演：白闪起点 = 0.6 × 0.5 = 0.3 s，放大结束也在 0.3 s
        val duration = 5.0
        val faceEnd = WarpApproachTimeline.FACE_END_SECONDS / WarpApproachTimeline.WINDOW_SECONDS * duration
        assertEquals(0.3, faceEnd, 1e-6)
        assertEquals(
            WarpApproachStage.IN_FACE,
            WarpApproachTimeline.stageOf(faceEnd + 0.01, duration),
        )
        assertEquals(
            WarpApproachStage.STREAK_FLASH,
            WarpApproachTimeline.stageOf(faceEnd, duration),
        )
        // 时钟没开时按满格处理，绝不能落到 SKY_SWAP
        assertEquals(
            WarpApproachStage.STAR_POINT,
            WarpApproachTimeline.stageOf(null, duration),
        )
        assertEquals(
            duration,
            WarpApproachTimeline.clampSeconds(null, duration),
            1e-9,
        )
    }

    @Test
    fun `非法时长退回十秒`() {
        // 0 / 负数 / NaN 都不能让分段函数除出 NaN 或全落进换天
        for (bad in listOf(0.0, -3.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals(
                WarpApproachTimeline.stageOf(5.0),
                WarpApproachTimeline.stageOf(5.0, bad),
            )
        }
    }

    // ---- ⑧ 段表按"本段会不会换天"分两套（BUG-0159） ----

    @Test
    fun `不换天的到站 显形之后是过站而不是放大与白闪`() {
        // 目标是团航点：窗外天空不变。为换天铺路的"放大 → 拉线 → 白闪"必须整段不播，
        // 否则玩家看到"闪了一下、什么都没变"，与同一次抵达的重播无法区分。
        assertEquals(
            WarpApproachStage.MODEL_REVEAL,
            WarpApproachTimeline.stageOf(2.41, endsWithSkySwap = false),
        )
        for (secondsLeft in listOf(2.4, 1.5, 0.6, 0.05, 0.0)) {
            assertEquals(
                "剩余 $secondsLeft s 应落在过站段",
                WarpApproachStage.PASS_THROUGH,
                WarpApproachTimeline.stageOf(secondsLeft, endsWithSkySwap = false),
            )
        }
        // 前三段与"会换天"那一趟完全一致：光点 / 光斑 / 显形照旧
        assertEquals(WarpApproachStage.STAR_POINT, WarpApproachTimeline.stageOf(9.99, endsWithSkySwap = false))
        assertEquals(WarpApproachStage.GLARE_COVER, WarpApproachTimeline.stageOf(5.0, endsWithSkySwap = false))
        assertEquals(WarpApproachStage.MODEL_REVEAL, WarpApproachTimeline.stageOf(2.5, endsWithSkySwap = false))
    }

    @Test
    fun `过站段不白闪 不换天 不拉线`() {
        for (secondsLeft in listOf(2.4, 1.5, 0.6, 0.3, 0.05, 0.0)) {
            val visual =
                WarpApproachTimeline.visualAt(
                    secondsLeft,
                    modelReady = true,
                    endsWithSkySwap = false,
                )
            assertEquals(WarpApproachStage.PASS_THROUGH, visual.stage)
            assertEquals("过站不得白闪（剩 $secondsLeft s）", 0f, visual.flashCover, 1e-6f)
            assertFalse("过站不得提交换天（剩 $secondsLeft s）", visual.skySwapDue)
            assertEquals(
                "过站必须停在显形距离，只做原地放大（剩 $secondsLeft s）",
                WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M,
                visual.modelDistanceM,
                1e-4f,
            )
            assertEquals("过站不拉线", 1f, visual.modelStretch, 1e-6f)
            assertEquals("过站不该有过曝", WarpApproachTimeline.NORMAL_EXPOSURE, visual.modelExposure, 1e-6f)
            assertTrue("过站时模型要留在窗外", visual.modelVisible)
        }
    }

    @Test
    fun `同一次跃迁里两段抵达的收尾必须不同`() {
        // BUG-0159 的不变式：接连两次抵达，玩家必须能从画面上分辨"这次换了天 / 这次没有"。
        val clusterArrival =
            WarpApproachTimeline.visualAt(0.0, modelReady = true, endsWithSkySwap = false)
        val galaxyArrival =
            WarpApproachTimeline.visualAt(0.0, modelReady = true, endsWithSkySwap = true)
        assertNotEquals("两段收尾不能是同一段", clusterArrival.stage, galaxyArrival.stage)
        assertNotEquals("一段有白闪、一段没有", clusterArrival.flashCover, galaxyArrival.flashCover)
        assertFalse(clusterArrival.skySwapDue)
        assertTrue(galaxyArrival.skySwapDue)
    }

    @Test
    fun `过站段随表演时长按比例缩短`() {
        // 5 s 的表演：显形结束 = 2.4 × 0.5 = 1.2 s，之后全是过站
        assertEquals(
            WarpApproachStage.MODEL_REVEAL,
            WarpApproachTimeline.stageOf(1.21, durationSeconds = 5.0, endsWithSkySwap = false),
        )
        assertEquals(
            WarpApproachStage.PASS_THROUGH,
            WarpApproachTimeline.stageOf(1.19, durationSeconds = 5.0, endsWithSkySwap = false),
        )
        assertEquals(
            WarpApproachStage.PASS_THROUGH,
            WarpApproachTimeline.stageOf(0.0, durationSeconds = 5.0, endsWithSkySwap = false),
        )
    }
}
