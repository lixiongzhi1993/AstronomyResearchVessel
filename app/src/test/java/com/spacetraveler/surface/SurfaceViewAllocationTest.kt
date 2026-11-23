package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.star.PhotosphereSurfacePainter
import com.spacetraveler.star.StarAppearance
import java.lang.reflect.Method
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2 光栅化的**每帧临时分配**上限（字节）。
 *
 * ## 为什么这条要写成断言
 *
 * 2026-11-03 在模拟器上实测：进入曲壳带之后 `logcat` 出现每 ~200 ms 一次
 * `Background concurrent mark compact GC freed 12MB`（进入之前是 1.8 s 一次）。
 * 光栅器每帧新分配十几个 MB 的临时对象，真机（72 Hz、帧预算 13.9 ms）会变成
 * GC 抖动 —— 这不是"模拟器性能不可信"能解释的：**分配字节数是确定量**，
 * 与帧率无关，能跨环境比较。
 *
 * ## 为什么用 `ThreadMXBean.getThreadAllocatedBytes`
 *
 * 它统计的是 JVM 堆上真实分配的字节数，不受 JIT / 时钟 / 负载影响，因此这条断言
 * 在任何机器上都给出同一个结论（`research-before-decide.mdc`：能实测的不估）。
 * 需要 `com.sun.management.ThreadMXBean`；在 JDK 8+ 的单元测试进程里可用，
 * 拿不到时测试直接失败而不是静默跳过（跳过等于这条守卫不存在）。
 */
class SurfaceViewAllocationTest {

    private val viewport =
        WindowViewport(
            centerM = DoubleVec3(0.0, 0.0, -0.5),
            rightAxis = DoubleVec3(1.0, 0.0, 0.0),
            upAxis = DoubleVec3(0.0, 1.0, 0.0),
            normalAxis = DoubleVec3(0.0, 0.0, 1.0),
            halfWidthM = 0.15,
            halfHeightM = 0.1139,
        )

    private val toCenter = DoubleVec3(0.0, 0.0, -1.0)
    private val sunDirection = DoubleVec3(0.45, 0.35, 0.82).normalized()
    private val bodyX = DoubleVec3(1.0, 0.0, 0.0)
    private val bodyY = DoubleVec3(0.0, 1.0, 0.0)
    private val bodyZ = DoubleVec3(0.0, 0.0, 1.0)

    /**
     * 每帧分配预算（字节）。
     *
     * 取 **64 KB**：一帧 128×59 ≈ 7,552 个纹素，摊下来约 8 B/纹素 —— 只够几个标量局部变量，
     * 不够每纹素建一个 `DoubleVec3`（40 B）。若哪天有人重新在热循环里建向量对象，
     * 这个数会立刻涨到 MB 级并被拦下。
     */
    private val allocationBudgetBytes = 64L * 1024L

    /** 岩质地表：最常见的一类，也是分配最多的（高度场 + 法线 + 生物群系色）。 */
    @Test
    fun `岩质地表每帧分配在预算内`() {
        val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)
        val field = TerrainHeightField.forBody(earth)
        val painter =
            TerrainSurfacePainter(
                body = earth,
                field = field,
                toBodyX = bodyX,
                toBodyY = bodyY,
                toBodyZ = bodyZ,
                sunDirectionBody = sunDirection,
                centerDirectionUnit = toCenter,
                eyeDistanceM = earth.radiusM + 30_000.0,
            )
        assertAllocation(painter, "岩质地表")
    }

    /** 气巨：多层云带 fBm，带限每层都要算权重。 */
    @Test
    fun `气巨每帧分配在预算内`() {
        val gasGiant = BodyScale.fromRadiusEarth(11.0, 2.5, hasAtmosphere = true, seed = 20_260_203L)
        val painter =
            GasGiantSurfacePainter(
                body = gasGiant,
                                toBodyX = bodyX,
                toBodyY = bodyY,
                toBodyZ = bodyZ,
                sunDirectionBody = sunDirection,
                centerDirectionUnit = toCenter,
                eyeDistanceM = gasGiant.radiusM + 200_000.0,
            )
        assertAllocation(painter, "气巨")
    }

    /** 光球：逐纹素临边昏暗 + 米粒噪声。 */
    @Test
    fun `光球每帧分配在预算内`() {
        val sun = BodyScale.fromRadiusEarth(109.2, 28.0, hasAtmosphere = false, seed = 7_301L)
        val painter =
            PhotosphereSurfacePainter(
                appearance = StarAppearance(baseColor = LinearRgb(1f, 0.86f, 0.62f), seed = 4_242L),
                radiusM = sun.radiusM,
                toBodyX = bodyX,
                toBodyY = bodyY,
                toBodyZ = bodyZ,
                centerDirectionUnit = toCenter,
                eyeDistanceM = sun.radiusM + 2_000_000.0,
            )
        assertAllocation(painter, "光球")
    }

    /**
     * 拿一个"本次线程已分配字节数"的读取器；拿不到返回 `null`。
     *
     * ## 为什么要反射
     *
     * 单元测试的编译类路径是 Android 的 mockable `android.jar`，里面**没有**
     * `java.lang.management`（编译器会报 Unresolved reference），但测试**运行**在真 JVM 上，
     * 类其实都在。所以编译期走反射、运行期取到真实现。
     *
     * @return 读取器；`getThreadAllocatedBytes` 不可用时返回 `null`
     */
    private fun allocateCounterOrNull(): AllocationCounter? =
        runCatching {
            val factory = Class.forName("java.lang.management.ManagementFactory")
            val bean = factory.getMethod("getThreadMXBean").invoke(null) ?: return null
            // 必须在**公开接口** `com.sun.management.ThreadMXBean` 上取方法：
            // 实现类（`com.sun.management.internal.HotSpotThreadImpl`）所在包不导出，
            // 直接反射 invoke 会抛 IllegalAccessException（实测）。
            val interfaceType = Class.forName("com.sun.management.ThreadMXBean")
            val method = interfaceType.getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
            enableAllocationCounting(interfaceType, bean)
            AllocationCounter { threadId -> (method.invoke(bean, threadId) as Long) }
        }.getOrNull()

    /** 打开"统计每线程分配字节"；旧 JVM 上可能没有这个开关，打不开就当作已开。 */
    private fun enableAllocationCounting(interfaceType: Class<*>, bean: Any) {
        runCatching {
            val enabled = interfaceType.getMethod("isThreadAllocatedMemoryEnabled").invoke(bean) as Boolean
            if (!enabled) {
                interfaceType
                    .getMethod("setThreadAllocatedMemoryEnabled", Boolean::class.javaPrimitiveType)
                    .invoke(bean, true)
            }
        }
    }

    /** 线程分配字节数的读取器（`fun interface` 让 lambda 直接当当实现）。 */
    private fun interface AllocationCounter {
        /** @param threadId JVM 线程 id */
        fun allocatedBytes(threadId: Long): Long
    }

    /**
     * 量一次光栅化分配了多少字节。
     *
     * @param painter 被测着色器
     * @param bodyName 断言消息里的天体名
     */
    private fun assertAllocation(painter: SurfaceViewPainter, bodyName: String) {
        // 预热：噪声表、JIT、类加载都算在第一次里，不能算进每帧分配
        repeat(3) { SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, 128, 59) }

        val bean = allocateCounterOrNull()
            ?: throw AssertionError("拿不到 ThreadMXBean.getThreadAllocatedBytes：这条守卫不能静默跳过")
        val threadId = Thread.currentThread().id
        val before = bean.allocatedBytes(threadId)
        val rounds = 5
        repeat(rounds) { SurfaceViewRasterizer.render(DoubleVec3.ZERO, viewport, painter, 128, 59) }
        val after = bean.allocatedBytes(threadId)
        val perFrame = (after - before) / rounds
        println("[T2-ALLOC] $bodyName 每帧分配 $perFrame B（预算 $allocationBudgetBytes B）")
        assertTrue(
            "$bodyName 每帧分配 $perFrame B 超过预算 $allocationBudgetBytes B —— 热循环里在新建对象",
            perFrame in 0..allocationBudgetBytes,
        )
    }
}
