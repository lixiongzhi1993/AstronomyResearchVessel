package com.spacetraveler.platform

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class ResourceSubmissionsTest {
    @Test fun interruptedWaiterCannotBlockFollowingRegistration() {
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(3)
        try {
            val active = workers.submit { ResourceSubmissions.upload {
                started.countDown()
                release.await(3, TimeUnit.SECONDS)
            } }
            assertTrue(started.await(3, TimeUnit.SECONDS))
            val entered = java.util.concurrent.CountDownLatch(1)
            val blocked = workers.submit {
                entered.countDown()
                ResourceSubmissions.upload { fail("cancelled") }
            }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            assertTrue(blocked.cancel(true))
            val next = workers.submit<Int> { ResourceSubmissions.upload { 42 } }
            release.countDown()
            active.get(3, TimeUnit.SECONDS)
            assertEquals(42, next.get(3, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            workers.shutdownNow()
        }
    }

    @Test fun independentWorkersSerializeAndReleaseAfterFailure() {
        val running = AtomicInteger()
        val peak = AtomicInteger()
        val workers = Executors.newFixedThreadPool(4)
        try {
            val requests = List(4) { i ->
                workers.submit<Int> {
                    ResourceSubmissions.upload {
                        peak.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                        Thread.sleep(10)
                        running.decrementAndGet()
                        if (i == 1) error("SDK")
                        i
                    }
                }
            }
            requests.forEachIndexed { i, result ->
                val value = runCatching { result.get(3, TimeUnit.SECONDS) }
                if (i == 1) assertTrue(value.exceptionOrNull()?.cause is IllegalStateException)
                else assertEquals(i, value.getOrThrow())
            }
            assertEquals(1, peak.get())
        } finally {
            workers.shutdownNow()
        }
    }
}
