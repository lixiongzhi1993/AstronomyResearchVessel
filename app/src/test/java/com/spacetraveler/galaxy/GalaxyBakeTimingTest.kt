package com.spacetraveler.galaxy

import com.spacetraveler.universe.DeepSkyGalaxyRecipe
import com.spacetraveler.universe.TILE_SPIRAL_BASE
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 量**烘焙耗时随边长的增长**，给 `docs/design/galaxy-model-and-approach.md` §7 R3 与
 * §6 P1 的"单张 512² ≤ 400 ms"提供实测数字。
 *
 * 它**不是单测**：环境变量 `GALAXY_BAKE_TIMING` 未设置时直接跳过（与
 * `DeepSkyAtlasPreviewTest` 同一约定）。原因是它量的是本机性能，
 * 在 CI / 别人的机器上只会给出无法比较的数字，还会拖慢每次构建。
 *
 * ```
 * $env:GALAXY_BAKE_TIMING="1"
 * .\gradlew.bat :app:testDebugUnitTest --tests "*GalaxyBakeTimingTest*"
 * ```
 *
 * 读数怎么看：
 *
 * - 耗时 ≈ **渲染边长² × 步进次数**（`GalaxySceneRenderer` 的弥散光层），
 *   而渲染边长 = 目标边长 × 超采样倍数、步进次数 = `renderSize / 2`（夹 24–96），
 *   所以"边长翻倍"大约 8 倍耗时（4 倍像素 × 2 倍步进）。
 * - 设备侧（ART）通常比 JVM 慢 3–5 倍（KB 06 §7.4），这是 P1 决定"离线烘 + 入库资产"的理由。
 */
class GalaxyBakeTimingTest {

    @Test
    fun `各边长烘焙耗时`() {
        if (System.getenv("GALAXY_BAKE_TIMING") == null) return
        val recipe = requireNotNull(DeepSkyGalaxyRecipe.tileRecipeOf(TILE_SPIRAL_BASE + 4))
        // 大尺寸先跑：JIT 在第一次调用时预热，第二次读到的才是稳态
        for (size in listOf(512, 256, 128, 64, 32)) {
            for (supersample in listOf(1, 2)) {
                if (size * supersample < 32) continue
                GalaxyBake.impostor(recipe, sizePixels = size, supersample = supersample)
                val result = GalaxyBake.impostor(recipe, sizePixels = size, supersample = supersample)
                assertEquals("尺寸不该被超采样改变", size, result.plate.widthPx)
                println(
                    "GALAXY-BAKE-TIMING: ${size}px × 超采样 ${supersample}" +
                        "（渲染 ${size * supersample}²）→ ${result.millis} ms" +
                        " 星点=${result.render.spriteCount}",
                )
            }
        }
    }
}
