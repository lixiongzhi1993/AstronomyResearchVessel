package com.spacetraveler.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 地表 Stage 帧阶段的**回归锁**（审查 R10，2026-12-05）。
 *
 * ## 为什么读源码而不是运行时打点
 *
 * 地表每帧已经在跑地形流式与天空合成，再插 16 个 `perfTrace` 切片会实打实地花帧时间，
 * 而顺序契约本身是**结构事实**：源码里这些调用的先后就是唯一真相。所以这里直接读两处源码：
 *
 * 1. `SurfaceStage.kt` 的 `SurfaceWorldScene.frame`：调试通道 → 出队 → 探针 → …→ 补挂天空层；
 * 2. `SurfaceWorldRig.kt` 的 `update`：钉锚 → 摇杆 → 形象 → 光池 → 地形 → 天空 → 阴影 →
 *    信标 → 舱外门 → 起落架 → 遮罩 → 读数。
 *
 * 谁挪了其中任何一行，这条就红，且断言消息直接给出"哪两段反了、违反了什么约束"。
 */
class SurfaceFrameStageOrderTest {

    /** 模块工作目录 = `app`。 */
    private val stageSource = File("src/main/java/com/spacetraveler/content/SurfaceStage.kt")
    private val rigSource = File("src/main/java/com/spacetraveler/content/SurfaceWorldRig.kt")

    /**
     * 阶段 → 它在源码里的锚点（第一处出现的行号）。
     *
     * 锚点必须**唯一且只出现在该函数体内**：用"整行包含"匹配，避免被注释或别的同名调用骗到。
     * 改函数名 / 改调用形态都要同步这张表 —— 这也是本测试的价值：它逼人回来看一眼顺序。
     */
    private data class Anchor(
        val stage: SurfaceFrameStage,
        val file: File,
        val functionSignature: String,
        val needle: String,
    )

    private val anchors: List<Anchor> =
        listOf(
            Anchor(SurfaceFrameStage.DEBUG_CLAIM, stageSource, "fun frame(", "claimDebugChannel()"),
            Anchor(SurfaceFrameStage.DEBUG_DRAIN, stageSource, "fun frame(", "drainDebugCommands()"),
            Anchor(SurfaceFrameStage.SCENE_LOG_TICK, stageSource, "fun frame(", "tickSceneObjectLog()"),
            Anchor(SurfaceFrameStage.EYE_ANCHOR, rigSource, "fun update(", "originStageM = origin"),
            Anchor(
                SurfaceFrameStage.LOCOMOTION,
                rigSource,
                "fun update(",
                "advanceLocomotion(headForward, deltaSeconds, lastGestureEvidence.gesture)",
            ),
            Anchor(SurfaceFrameStage.AVATAR_POSE, rigSource, "fun update(", "applyAvatarPose(it, deltaSeconds, eye)"),
            Anchor(SurfaceFrameStage.GROUND_GLOW, rigSource, "fun update(", "tickGroundGlow(it)"),
            Anchor(SurfaceFrameStage.TERRAIN, rigSource, "fun update(", "terrainRig?.update("),
            Anchor(SurfaceFrameStage.SKY, rigSource, "fun update(", "applySky(handover, eye)"),
            Anchor(SurfaceFrameStage.SHADOWS, rigSource, "fun update(", "tickShadows()"),
            Anchor(SurfaceFrameStage.BEACON, rigSource, "fun update(", "applyBeacon(eye, originStageM)"),
            Anchor(SurfaceFrameStage.EXTERIOR_DOOR, rigSource, "fun update(", "tickExteriorDoor(it)"),
            Anchor(SurfaceFrameStage.SHIP_GEAR, rigSource, "fun update(", "shipRig?.update(deltaSeconds.toFloat())"),
            Anchor(SurfaceFrameStage.CURTAIN, rigSource, "fun update(", "advanceCurtain(nowNanos, ready)"),
            Anchor(SurfaceFrameStage.FRAME_READOUT, rigSource, "fun update(", "logFrameReadoutOnce("),
            Anchor(SurfaceFrameStage.SKY_LAYER_PUMP, stageSource, "fun frame(", "space?.pumpSkyLayers()"),
        )

    /**
     * 取某个函数体的行号区间 `[start, end)`。
     *
     * 边界判定：从签名所在行起，到下一个缩进 4 空的 `fun` 定义为止。
     * 不做花括号配平 —— 函数体里有字符串、注释和 lambda 含 `{}`，配平会算错。
     */
    private fun bodyRange(file: File, functionSignature: String): IntRange {
        assertTrue("找不到源码：${file.absolutePath}", file.isFile)
        val lines = file.readLines()
        val start = lines.indexOfFirst { it.trimStart().startsWith(functionSignature) }
        assertTrue("${file.name} 里找不到 `$functionSignature`（改名了？请同步本测试）", start >= 0)
        val nextFunction = Regex("""^    (private |internal |public )?fun """)
        val end = (start + 1 until lines.size).firstOrNull { nextFunction.containsMatchIn(lines[it]) }
            ?: lines.size
        return start until end
    }

    /** 锚点在函数体内的行号；`-1` = 没找到。 */
    private fun lineOf(anchor: Anchor): Int {
        val body = bodyRange(anchor.file, anchor.functionSignature)
        return body.firstOrNull { index -> anchor.file.readLines()[index].contains(anchor.needle) } ?: -1
    }

    @Test
    fun `表的覆盖与锚点表一一对应`() {
        val covered = anchors.map { it.stage }
        assertEquals(
            "SurfaceFrameStage 里有阶段没有锚点（顺序就没被锁）：${SurfaceFrameStage.entries.filter { it !in covered }}",
            SurfaceFrameStage.entries.toList(),
            covered,
        )
    }

    @Test
    fun `每个阶段都写了 titleZh 与违反后果`() {
        val blank = SurfaceFrameStage.entries.filter { it.why.isBlank() || it.titleZh.isBlank() }
        assertTrue("这些阶段没写 why / titleZh：${blank.map { it.tracingId }}", blank.isEmpty())
    }

    @Test
    fun `tracingId 不重复`() {
        val ids = SurfaceFrameStage.entries.map { it.tracingId }
        assertEquals("tracingId 有重复：${ids.groupBy { it }.filter { it.value.size > 1 }}", ids.size, ids.toSet().size)
    }

    @Test
    fun `每个锚点都能在对应函数体里找到且只找到一次`() {
        val problems = anchors.mapNotNull { anchor ->
            val body = bodyRange(anchor.file, anchor.functionSignature)
            val hits = body.count { index -> anchor.file.readLines()[index].contains(anchor.needle) }
            when (hits) {
                1 -> null
                0 -> "`${anchor.stage.tracingId}` 的锚点 `${anchor.needle}` 在 ${anchor.file.name} 里找不到"
                else -> "`${anchor.stage.tracingId}` 的锚点 `${anchor.needle}` 在 ${anchor.file.name} 里出现 $hits 次（不唯一，锁不住顺序）"
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `源码里两处帧阶段的出现顺序与声明顺序一致`() {
        // 同一文件内的先后必须递增；跨文件（外→内→外）各段内部递增，段与段之间由声明的分组保证
        data class Found(val stage: SurfaceFrameStage, val file: String, val line: Int)

        val found = anchors.map { Found(it.stage, it.file.name, lineOf(it)) }.filter { it.line >= 0 }
        assertEquals("有锚点抽不到，先跑 `每个锚点都能找到` 那条", anchors.size, found.size)

        var fileRun = ""
        var previousLine = -1
        val violations = ArrayList<String>()
        for (item in found) {
            if (item.file != fileRun) {
                fileRun = item.file
                previousLine = item.line
                continue
            }
            if (item.line <= previousLine) {
                violations += "`${item.stage.tracingId}`（${item.file}:${item.line}）排在了上一段之前"
            }
            previousLine = item.line
        }
        assertTrue("地表帧阶段源码顺序被改动：\n" + violations.joinToString("\n"), violations.isEmpty())

        // 同时锁住"声明顺序 == 锚点表顺序"，避免只改一处而测试仍绿
        assertEquals(
            "锚点表顺序与 SurfaceFrameStage 声明顺序脱节",
            SurfaceFrameStage.entries.toList(),
            anchors.map { it.stage },
        )
    }

    @Test
    fun `通用检查器能检出地表表的倒序`() {
        val violation = FrameOrder.firstViolation(
            listOf(SurfaceFrameStage.CURTAIN, SurfaceFrameStage.TERRAIN),
        )
        assertEquals(SurfaceFrameStage.CURTAIN, violation?.before)
        assertEquals(SurfaceFrameStage.TERRAIN, violation?.after)
        assertTrue("违规消息要能直接贴进日志", violation.toString().contains("terrain"))
        assertNull("一段不算违规", FrameOrder.firstViolation(listOf(SurfaceFrameStage.CURTAIN)))
    }
}
