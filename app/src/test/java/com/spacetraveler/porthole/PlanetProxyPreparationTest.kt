package com.spacetraveler.porthole

import com.spacetraveler.surface.SphereProxyMesh
import com.spacetraveler.math.DoubleVec3
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanetProxyPreparationTest {
    private val sun = DoubleVec3(1.0, 0.0, 0.0)
    private val forward = DoubleVec3(0.0, 0.0, -1.0)
    private fun mesh() = SphereProxyMesh(FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0))

    @Test fun slowOldSampleCannotOverwriteNewKeyOrSurviveSceneReset() {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val complete = CountDownLatch(1)
        val expected = mesh()
        PlanetProxyPreparation<SphereProxyMesh>().use { queue ->
            assertNull(queue.poll("old") {
                started.countDown()
                resume.await(5, TimeUnit.SECONDS)
                mesh()
            })
            assertTrue(started.await(3, TimeUnit.SECONDS))
            assertTrue(queue.isComputing("old"))
            assertNull(queue.poll("old") { error("重复提交") })
            queue.finishFrame()
            assertNull(queue.poll("new") { expected })
            // 串行队列第三项开始时，第二项 Future 已完成。
            assertNull(queue.poll("barrier") {
                complete.countDown()
                mesh()
            })
            queue.finishFrame()
            resume.countDown()
            assertTrue(complete.await(3, TimeUnit.SECONDS))
            assertFalse(queue.isComputing("old"))
            assertSame(expected, queue.poll("new") { error("不应重建") })
            assertNull(queue.poll("old") { mesh() })
            queue.clear()
            assertNull(queue.poll("barrier") { mesh() })
        }
    }

    @Test fun lightingFallbackIsBoundedAndScopedToTheSameSurfaceAndDetail() {
        PlanetProxyPreparation<SphereProxyMesh>().use { queue ->
            queue.remember("mars#4#red", "sun-east")
            assertNull(queue.previous("mars#5#red"))
            assertNull(queue.previous("mars#4#other"))
            assertNull(queue.previous("earth#4#red"))
            assertSame("sun-east", queue.previous("mars#4#red"))
            repeat(4) { queue.remember("other-$it", "sun-west") }
            assertNull(queue.previous("mars#4#red"))
            queue.clear()
            assertNull(queue.previous("other-3"))
        }
    }

    @Test fun offAxisPreparationDoesNotClaimOrRebuildAReadyResult() {
        val expected = mesh()
        val done = CountDownLatch(1)
        PlanetProxyPreparation<SphereProxyMesh>().use { queue ->
            queue.anticipate("Mars#4#sun1", sun, forward) { expected }
            queue.anticipate("other", sun, forward) { error("不能占第二个预取槽") }
            assertFalse(queue.retained("other"))
            queue.poll("barrier") { done.countDown(); mesh() }
            assertTrue(done.await(3, TimeUnit.SECONDS))
            queue.finishFrame()
            repeat(3) {
                queue.anticipate("Mars#4#sun1", sun, forward) { error("重复准备") }
                queue.finishFrame()
            }
            queue.validateFirstUse("Mars#4#sun1", sun, forward)
            assertSame(expected, queue.poll("Mars#4#sun1") { error("应直接领用") })
            queue.anticipate("old", sun, forward) { mesh() }
            queue.finishFrame()
            queue.finishFrame()
            assertFalse(queue.retained("old"))
        }
    }

    @Test fun firstVisibleFrameRejectsEvenSubBucketLightAndFrameDifferences() {
        PlanetProxyPreparation<SphereProxyMesh>().use { queue ->
            queue.anticipate("same", sun, forward) { mesh() }
            queue.validateFirstUse("same", DoubleVec3(1.0, .00001, 0.0), forward)
            assertFalse(queue.retained("same"))
            queue.anticipate("same", sun, forward) { mesh() }
            queue.validateFirstUse("same", sun, DoubleVec3(.00001, 0.0, -1.0))
            assertFalse(queue.retained("same"))
        }
    }
}
