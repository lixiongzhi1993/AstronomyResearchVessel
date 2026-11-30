package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 建块耗时的**回归闸门**（不是行为锁）。
 *
 * ## 为什么需要这条
 *
 * 2026-11-30 模拟器 `T3-BUILD` 实测单块 **1.7–3.3 s**，一度被当成"算法太贵"。
 * 同一个 `TerrainChunkMeshBuilder.build`（721 顶点、含裙边、程序化频带）在宿主 JVM 上是
 * **7.8 ms** —— 差 100–200 倍。差的不是算法，是模拟器把 ARM 代码翻译成 x86 执行
 * （见 `docs/knowledge-base/pico-emulator/05-observed-limits.md` 的 C9x 条）。
 *
 * 所以这里**不拿模拟器数字定预算**，只在宿主 JVM 上守一条宽松上限：
 * 真正的算法回归（例如有人把每顶点 5 次高度采样变成 50 次）会立刻把它顶爆；
 * 而机器快慢、GC 抖动、模拟器翻译都在这条线之内。
 *
 * ## 上限为什么是 80 ms
 *
 * 实测均值 7.8 ms、最坏 9.2 ms。80 ms 是 **10 倍余量**：既能容忍 CI 上的慢机器，
 * 又能在退化到"每顶点 20 次噪声采样"这个量级时失败。真正的产品预算（真机）
 * 必须另测，不能引用这里的数（`research-before-decide.mdc`）。
 */
class ChunkBuildBudgetTest {

    /** 单块建件耗时的宽松上限（毫秒）。见类注释。 */
    private val budgetMs = 80.0

    @Test
    fun `一块 721 顶点的地形网格在宿主 JVM 上不超过预算`() {
        val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 71L)
        val field = TerrainHeightField.forBody(earth)
        val sun = DoubleVec3(0.6, 0.5, -0.62).normalized()

        fun key(index: Int) =
            TerrainChunkKey(bodySeed = earth.seed, face = 0, level = 15, x = 19272 + index, y = 23447)

        // 预热：不做预热时第一批样本含 JIT 编译时间（实测首块 25–40 ms）。
        repeat(3) { index -> TerrainChunkMeshBuilder.build(key(index), field, earth, sun, skirt = true) }

        val samples =
            (0 until 8).map { index ->
                val start = System.nanoTime()
                TerrainChunkMeshBuilder.build(key(index), field, earth, sun, skirt = true)
                (System.nanoTime() - start) / 1_000_000.0
            }
        val mean = samples.average()
        val worst = samples.max()

        // 落盘一份读数：交接文档与性能账要引用具体数字，不能只写"测过"。
        File("../.tmp-session").mkdirs()
        File("../.tmp-session/chunk-build-timing.txt").writeText(
            buildString {
                appendLine("宿主 JVM 建块耗时（毫秒，含裙边 721 顶点）")
                samples.forEachIndexed { index, millis ->
                    appendLine("  第 ${index + 1} 块 = ${"%.1f".format(millis)} ms")
                }
                appendLine("均值 = ${"%.1f".format(mean)} ms  最坏 = ${"%.1f".format(worst)} ms  预算 = $budgetMs ms")
            },
            Charsets.UTF_8,
        )

        assertTrue(
            "单块建件均值 ${"%.1f".format(mean)} ms 超出 ${budgetMs}ms 预算：先查 heightM / 法线差分的采样倍数",
            mean <= budgetMs,
        )
    }
}
