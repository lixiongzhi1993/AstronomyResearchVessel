package com.spacetraveler.universe

import com.spacetraveler.surface.SkinPixelStore
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkyDetailCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun exactPixelsSurviveWorkspaceReuseAndRestart() {
        val jobs = ArrayDeque<Runnable>()
        fun open() = SkinPixelStore(tmp.root, 8L shl 20, Executor { jobs.add(it) }).apply {
            open("chart:group/1014/g0/s4")
        }
        var store = open()
        val buffers = SkyBakeBuffers()
        var bakes = 0
        fun render(order: GalaxySkyBakeOrder, expected: String): IntArray =
            SkyDetailCache.render(order, 128, 64, buffers, {}) { key, bake ->
                val load = store.obtain(key, order.galaxyId, SkyDetailCache.COUNT, { true }) {
                    bakes++
                    bake()
                }
                if (expected.isNotEmpty()) assertEquals(expected, load.source)
                load.pixels
            }

        val order = GalaxySkyBakeOrder.following("chart:group/1014/g0", 7.56, -.19, 271.75)
        val reference = renderGalaxySkyPixels(
            InteriorSkyRadianceSource.of(order.galaxyId, order.parameters),
            2048, 1024, 128, 64, SkyNebula.seedOf(order.galaxyId),
        )
        assertArrayEquals(reference, render(order, ""))
        buffers.detail.fill(-1)
        buffers.pixels.fill(0)
        assertArrayEquals(reference, render(order, "ram"))
        jobs.removeFirst().run()
        store.trim()
        assertArrayEquals(reference, render(order, "disk"))
        store = open()
        assertArrayEquals(reference, render(order, "disk"))
        assertEquals(1, bakes)
    }

    @Test fun independentStarWeightsKeepEveryBitAndEverySelection() {
        val samples = FloatArray(128 * 64) { (it % 133) / 132f }
        val field = SkyStarPlacement.buildField(samples, 128, 64, galaxyId = "origin")
        val bits = field.snapshot()
        val restored = SkyStarPlacement.restoreField("origin", bits)
        assertArrayEquals(bits, restored.snapshot())
        bits.fill(0)
        for (i in 0..65536) {
            val draw = i / 65536f
            assertEquals(field.cellIndexOf(draw), restored.cellIndexOf(draw))
        }
    }

    @Test fun observerAndRecipeArePartOfKey() {
        fun key(g: String, angle: Double, width: Int) =
            SkyDetailCache.key(GalaxySkyBakeOrder.following(g, 7.56, -.19, angle), width, 64)
        val a = key("a", 0.0, 128)
        assertEquals(a, key("a", 360.0, 128))
        assertNotEquals(a, key("a", 1.0, 128))
        assertNotEquals(a, key("a", 0.0, 256))
        assertNotEquals(a, key("b", 0.0, 128))
    }
}
