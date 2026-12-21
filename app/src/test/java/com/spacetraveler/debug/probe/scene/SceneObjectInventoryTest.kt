package com.spacetraveler.debug.probe.scene

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 场景物体探针的**分类与聚合锁**。
 *
 * ## 为什么这些规则必须钉死
 *
 * 探针的结论是"场景里到底有没有这一类物体"。分类写错一位，读数就会把
 * **有**说成**没有**（例如把挂着 `ModelComponent` 的窗面算成"网格模型"，
 * 于是"传送门 0 个"而窗其实在画另一个世界），排查方向当场跑偏。
 *
 * 聚合的三个数（最近距离 / 方位扇 / 仰角范围）也有方向约定：方位 0° = Stage 正前方（−Z）、
 * +90° = 右手（+X）。这三条是本项目所有读数的公共口径，锁住它们，
 * 探针给出的"在左边 / 在身后"才与玩家看到的一致。
 */
class SceneObjectInventoryTest {

    /** 眼位固定在世界原点：所有期望值都以它为原点手算，测的是**相对量**。 */
    private val eye = Vec3(0f, 0f, 0f)

    @Test
    fun `Portal 优先于 Model 分类`() {
        assertEquals(
            SceneObjectKind.PORTAL,
            SceneObjectInventory.classify(setOf("ModelComponent", "PortalComponent", "TransformComponent")),
        )
    }

    @Test
    fun `粒子与灯光各归一类`() {
        assertEquals(
            SceneObjectKind.PARTICLE,
            SceneObjectInventory.classify(setOf("TransformComponent", "ParticleComponent")),
        )
        assertEquals(
            SceneObjectKind.LIGHT,
            SceneObjectInventory.classify(setOf("TransformComponent", "SpotLightComponent")),
        )
    }

    @Test
    fun `只有变换的实体是空节点_不认识的组件是其它`() {
        assertEquals(SceneObjectKind.NODE, SceneObjectInventory.classify(setOf("TransformComponent")))
        assertEquals(SceneObjectKind.NODE, SceneObjectInventory.classify(emptySet()))
        assertEquals(SceneObjectKind.OTHER, SceneObjectInventory.classify(setOf("SortAsUIElementComponent")))
    }

    @Test
    fun `全局最前与最右的方位扇区编号`() {
        // 正前方 = Stage −Z ⇒ 方位 0° ⇒ 第 (0+180)/45 = 4 扇（掩码 bit4）
        val front = SceneObjectInventory.bucketOf(
            SceneObjectKind.MODEL,
            listOf(SceneObjectSample("front", SceneObjectKind.MODEL, true, Vec3(0f, 0f, -2f))),
            eye,
        )
        assertEquals(1 shl 4, front.azimuthSectorMask)
        assertEquals(2f, front.nearestDistanceM!!, 1e-4f)

        // 右手 = Stage +X ⇒ 方位 +90° ⇒ 第 (90+180)/45 = 6 扇
        val right = SceneObjectInventory.bucketOf(
            SceneObjectKind.MODEL,
            listOf(SceneObjectSample("right", SceneObjectKind.MODEL, true, Vec3(2f, 0f, 0f))),
            eye,
        )
        assertEquals(1 shl 6, right.azimuthSectorMask)
    }

    @Test
    fun `仰角范围按眼位上下来算`() {
        val bucket = SceneObjectInventory.bucketOf(
            SceneObjectKind.MODEL,
            listOf(
                SceneObjectSample("up", SceneObjectKind.MODEL, true, Vec3(0f, 3f, 0f)),
                SceneObjectSample("down", SceneObjectKind.MODEL, true, Vec3(0f, -3f, 0f)),
            ),
            eye,
        )
        assertEquals(-90f, bucket.elevationMinDeg!!, 1e-3f)
        assertEquals(90f, bucket.elevationMaxDeg!!, 1e-3f)
    }

    @Test
    fun `没有位置的实体不参与距离与方位统计`() {
        val bucket = SceneObjectInventory.bucketOf(
            SceneObjectKind.MODEL,
            listOf(SceneObjectSample("no-transform", SceneObjectKind.MODEL, true, null)),
            eye,
        )
        assertNull(bucket.nearestDistanceM)
        assertNull(bucket.elevationMinDeg)
        assertEquals(0, bucket.azimuthSectorMask)
        assertEquals(1, bucket.count)
    }

    @Test
    fun `名字统计按次数降序_同次数按字典序`() {
        val group = listOf(
            SceneObjectSample("b", SceneObjectKind.MODEL, true, null),
            SceneObjectSample("a", SceneObjectKind.MODEL, true, null),
            SceneObjectSample("a", SceneObjectKind.MODEL, true, null),
            SceneObjectSample("", SceneObjectKind.MODEL, true, null),
        )
        val names = SceneObjectInventory.topNames(group)
        assertEquals(listOf("a" to 2, SceneObjectInventory.UNNAMED to 1, "b" to 1), names)
    }

    @Test
    fun `空类别不进快照_只出现在未出现清单里`() {
        val samples =
            listOf(
                SceneObjectSample("dome", SceneObjectKind.MODEL, true, Vec3(0f, 1f, -1f)),
                SceneObjectSample("clouds", SceneObjectKind.PARTICLE, false, Vec3(0f, 1f, -1f)),
            )
        val snapshot = SceneObjectInventory.snapshot(rootCount = 1, samples = samples, eyeM = eye)
        assertEquals(2, snapshot.buckets.size)
        // 顺序跟随枚举定义（PARTICLE 在 MODEL 之前），而不是"谁先被数到"
        assertEquals(listOf(SceneObjectKind.PARTICLE, SceneObjectKind.MODEL), snapshot.buckets.map { it.kind })
        assertTrue(SceneObjectKind.VIDEO in snapshot.absentKinds)
        assertTrue(SceneObjectKind.PARTICLE !in snapshot.absentKinds)
    }

    @Test
    fun `周期日志只列已实例化的类别`() {
        val snapshot =
            SceneObjectInventory.snapshot(
                rootCount = 3,
                samples =
                    listOf(
                        SceneObjectSample("dome", SceneObjectKind.MODEL, true, null),
                        SceneObjectSample("clouds", SceneObjectKind.PARTICLE, false, null),
                    ),
                eyeM = eye,
            )
        val line = SceneObjectInventory.logLine(snapshot)
        assertTrue(line.startsWith("SCENE-LOG"))
        assertTrue(line.contains("网格模型 1/1"))
        assertTrue(line.contains("粒子 1/0"))
        // 没有实例化的类别一个字都不打：这是"天空有没有云"最省事的判据
        assertTrue(!line.contains("灯光"))
        assertTrue(!line.contains("音频"))
    }

    @Test
    fun `可见计数按 ModelComponent 的可见性`() {
        val snapshot =
            SceneObjectInventory.snapshot(
                rootCount = 1,
                samples =
                    listOf(
                        SceneObjectSample("a", SceneObjectKind.MODEL, true, null),
                        SceneObjectSample("b", SceneObjectKind.MODEL, false, null),
                    ),
                eyeM = eye,
            )
        val bucket = snapshot.buckets.single()
        assertEquals(2, bucket.count)
        assertEquals(1, bucket.visibleCount)
    }
}
