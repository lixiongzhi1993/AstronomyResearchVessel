package com.spacetraveler.avatar.gesture

import com.spacetraveler.avatar.HandSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * [HandGestureClassifier] + [HandGestureSynthesis]：合成关节 → 分类回同一个手势。
 *
 * 这是"手势语义"的唯一回归锁：阈值若被调坏，合成手会先失败，而不是等到真机上
 * 抓不住东西才发现。
 */
class HandGestureClassifierTest {

    private fun recognized(gesture: HandGesture): HandGestureEvidence =
        HandGestureClassifier.classify(HandGestureSynthesis.frame(gesture))

    @Test
    fun `合成张掌被判为张掌`() {
        assertEquals(HandGesture.OPEN_PALM, recognized(HandGesture.OPEN_PALM).gesture)
    }

    @Test
    fun `合成握拳被判为握拳`() {
        val evidence = recognized(HandGesture.FIST)
        assertEquals(HandGesture.FIST, evidence.gesture)
        assertEquals(FingerPose.CURLED, evidence.indexPose)
        assertEquals(FingerPose.CURLED, evidence.littlePose)
    }

    @Test
    fun `合手枪指向被判为指向且食指尖朝前`() {
        val evidence = recognized(HandGesture.GUN_AIM)
        assertEquals(HandGesture.GUN_AIM, evidence.gesture)
        assertEquals(FingerPose.EXTENDED, evidence.indexPose)
        assertEquals(FingerPose.EXTENDED, evidence.thumbPose)
        val direction = evidence.indexDirection
        assertNotNull(direction)
        // 合成手的手指朝向局部 −Z；Stage 坐标下 −Z 是正前方
        assertTrue("食指应指向 −Z，实际 ${direction!!.describe()}", direction.z < -0.9f)
    }

    @Test
    fun `合手枪确认被判为确认且拇指并拢`() {
        val evidence = recognized(HandGesture.GUN_CONFIRM)
        assertEquals(HandGesture.GUN_CONFIRM, evidence.gesture)
        assertEquals(FingerPose.EXTENDED, evidence.indexPose)
        assertEquals(FingerPose.CURLED, evidence.thumbPose)
        assertTrue(
            "拇指尖应贴近食指根部，实际比例 ${evidence.thumbToIndexBaseRatio}",
            evidence.thumbToIndexBaseRatio < 0.45f,
        )
    }

    // ---- 捏合判据：真机数值（BUG-0302，2026-12-08） ---------------------------

    @Test
    fun `真机掌宽下拇指食指接触必须判为捏合`() {
        // 真机实测：掌宽 0.041 m（尺度被夹到下限 0.040 m），系统侧报 pinch=1
        assertTrue(
            "接触（8 mm）必须判为捏合",
            HandGestureClassifier.isPinch(tipToTipM = 0.008f, palmWidthM = 0.041f, handScaleM = 0.040f),
        )
        assertTrue(
            "略松开的捏合（18 mm）也要判出，否则拿捏按钮永远点不动",
            HandGestureClassifier.isPinch(tipToTipM = 0.018f, palmWidthM = 0.041f, handScaleM = 0.040f),
        )
    }

    @Test
    fun `比划一下的距离不算捏合`() {
        // 25 mm 以上是"手指靠近"，不是捏：否则聊天时的自然手势会乱点
        assertFalse(
            HandGestureClassifier.isPinch(tipToTipM = 0.025f, palmWidthM = 0.041f, handScaleM = 0.040f),
        )
        assertFalse(
            "剑指 / 手枪的指间距在这个量级",
            HandGestureClassifier.isPinch(tipToTipM = 0.060f, palmWidthM = 0.041f, handScaleM = 0.040f),
        )
    }

    @Test
    fun `掌宽异常大时绝对上限兜底`() {
        // 掌宽 0.15 m（关节错位 / 两只手混在一起）：相对判据会虚低，靠绝对上限挡住
        assertFalse(
            "4 cm 的指间距不能因为掌宽大就成了捏合",
            HandGestureClassifier.isPinch(tipToTipM = 0.040f, palmWidthM = 0.150f, handScaleM = 0.100f),
        )
    }

    @Test
    fun `掌宽不可用时退回手尺度而不是判死`() {
        assertTrue(
            "掌宽缺失时用尺度兜底：8 mm / 40 mm 仍远小于阈值",
            HandGestureClassifier.isPinch(tipToTipM = 0.008f, palmWidthM = null, handScaleM = 0.040f),
        )
        assertFalse(
            "两者都退化时判不出，不要用 0 冒充分母",
            HandGestureClassifier.isPinch(tipToTipM = 0.008f, palmWidthM = 0.0f, handScaleM = 0.001f),
        )
    }

    @Test
    fun `捏合比值按掌宽归一化而不是手尺度`() {
        // 这条是 BUG-0302 的核心：分母必须是掌宽。用尺度当分母时同一只手会胖 2.5 倍
        val byPalm = HandGestureClassifier.pinchRatioOf(tipToTipM = 0.010f, palmWidthM = 0.041f, handScaleM = 0.040f)
        assertEquals(0.010f / 0.041f, byPalm, 1e-5f)
        val byScale = HandGestureClassifier.pinchRatioOf(tipToTipM = 0.010f, palmWidthM = null, handScaleM = 0.040f)
        assertEquals(0.010f / 0.040f, byScale, 1e-5f)
    }

    @Test
    fun `合成捏合手势仍被判为捏合`() {
        val evidence = recognized(HandGesture.PINCH)
        assertEquals(HandGesture.PINCH, evidence.gesture)
        assertTrue(
            "拇指尖与食指尖应对上，实际比例 ${evidence.thumbToIndexTipRatio}",
            evidence.thumbToIndexTipRatio < 0.32f,
        )
    }

    @Test
    fun `左手镜像后仍被判为同一手势`() {
        val frame = HandGestureSynthesis.frame(HandGesture.GUN_AIM, side = HandSide.LEFT)
        assertEquals(HandGesture.GUN_AIM, HandGestureClassifier.classify(frame).gesture)
    }

    @Test
    fun `手柄帧没有手指关节时不给手势`() {
        val controllerFrame =
            com.spacetraveler.avatar.HandFrame(
                side = HandSide.RIGHT,
                joints =
                    mapOf(
                        com.spacetraveler.avatar.HandJointKind.WRIST to
                            com.spacetraveler.avatar.HandJointPose(
                                positionM = com.spacetraveler.math.Vec3(0f, 1f, 0f),
                                rotation = com.spacetraveler.math.FlightQuat.IDENTITY,
                            ),
                    ),
                source = com.spacetraveler.avatar.HandSource.CONTROLLER,
            )
        assertEquals(HandGesture.NONE, HandGestureClassifier.classify(controllerFrame).gesture)
    }

    @Test
    fun `空帧不给手势`() {
        assertEquals(HandGesture.NONE, HandGestureClassifier.classify(null).gesture)
    }

    @Test
    fun `尺度落在人类手掌范围内`() {
        for (gesture in HandGesture.entries) {
            val evidence = recognized(gesture)
            assertTrue("${gesture.name} 尺度=${evidence.scaleM}", evidence.scaleM in 0.04f..0.18f)
        }
    }

    @Test
    fun `捏合与手枪确认不会互相误判`() {
        val pinch = recognized(HandGesture.PINCH)
        val confirm = recognized(HandGesture.GUN_CONFIRM)
        assertTrue(
            "捏合的距离比例应明显小于确认：${pinch.thumbToIndexTipRatio} vs ${confirm.thumbToIndexTipRatio}",
            abs(pinch.thumbToIndexTipRatio - confirm.thumbToIndexTipRatio) > 0.25f,
        )
    }

    // ---- 剑指（2026-12-07 手势规范） -----------------------------------------

    @Test
    fun `合成剑指被判为剑指`() {
        val evidence = recognized(HandGesture.SWORD)
        assertEquals(HandGesture.SWORD, evidence.gesture)
        assertTrue("几何判据也应成立：${evidence.describe()}", evidence.isSword)
        assertEquals(FingerPose.EXTENDED, evidence.indexPose)
        assertEquals(FingerPose.EXTENDED, evidence.middlePose)
        assertEquals(FingerPose.CURLED, evidence.ringPose)
        assertEquals(FingerPose.CURLED, evidence.littlePose)
    }

    @Test
    fun `剑指伸直与并拢用掌宽归一化`() {
        val evidence = recognized(HandGesture.SWORD)
        // 规范 §二：伸直 > SWORD_EXTENDED_MIN_WRIST_RATIO（2026-12-08 起 2.60）、并拢 < 0.75
        assertTrue(
            "食指伸直比 ${evidence.indexWristRatio}",
            evidence.indexWristRatio > HandGestureClassifier.SWORD_EXTENDED_MIN_WRIST_RATIO,
        )
        assertTrue(
            "中指伸直比 ${evidence.middleWristRatio}",
            evidence.middleWristRatio > HandGestureClassifier.SWORD_EXTENDED_MIN_WRIST_RATIO,
        )
        assertTrue("并拢比 ${evidence.indexMiddleSeparationRatio}", evidence.indexMiddleSeparationRatio < 0.75f)
        assertTrue("掌宽应可信：${evidence.palmWidthM}", evidence.palmWidthM >= 0.02f)
    }

    @Test
    fun `剑指不能只靠指尖到手腕距离判出`() {
        val evidence = recognized(HandGesture.SWORD)
        // 这就是 playbook 说的坑：真人/合成手的蜷指比值会 > 1.55，单一判据判不出剑指。
        // 本测试锁住"必须由折指判据兜底"这条：若有人删掉折指那条「或」，这里会失败。
        assertTrue(
            "本例的蜷指比值应落在 1.55 以上（证明单一阈值不可行）：${evidence.ringWristRatio}",
            evidence.ringWristRatio > 1.55f,
        )
        assertTrue(
            "折指判据必须成立：${evidence.ringFoldRatio}",
            evidence.ringFoldRatio > 0.35f,
        )
        assertTrue(
            "折指判据必须成立（小指）：${evidence.littleFoldRatio}",
            evidence.littleFoldRatio > 0.35f,
        )
    }

    @Test
    fun `剑指不被捏合或手枪抢走优先级`() {
        val sword = recognized(HandGesture.SWORD)
        assertEquals("剑指必须优先于手枪 / 握拳", HandGesture.SWORD, sword.gesture)
        assertTrue("剑指不是捏合", sword.thumbToIndexTipRatio > 0.32f)
    }

    @Test
    fun `剑指诊断读数包含全部原始比值`() {
        val line = recognized(HandGesture.SWORD).describe()
        for (key in listOf("剑指=", "掌宽=", "伸直=", "并拢=", "折指=", "捏合=")) {
            assertTrue("诊断读数缺 $key：$line", line.contains(key))
        }
    }

    // ---- 真机量级的握拳（2026-12-08，BUG-0305） -------------------------------

    /**
     * 按**真机量级**摆出来的一只手（掌宽 0.041 m，取自 2026-12-08 真机日志 `掌宽=0.041m`）。
     *
     * 坐标系用掌心局部系（食指侧朝 `+X`、指尖朝 `−Z`），单位米。只摆到"能判出姿态"的精度，
     * 目的不是复刻真实骨架，而是**锁住 BUG-0305 的失败形态**：真人握拳时指尖卷进掌心，
     * 但它到手腕的距离仍有 ≈0.09 m，除以 4 cm 的掌宽就是 2.2 倍 —— 只靠腕距比值必然误判。
     *
     * @param extended 哪几根手指伸直（`"index"` / `"middle"` / `"ring"` / `"little"`）
     */
    private fun realHand(extended: Set<String>): com.spacetraveler.avatar.HandFrame {
        val positions = mutableMapOf<com.spacetraveler.avatar.HandJointKind, com.spacetraveler.math.Vec3>()
        fun put(kind: com.spacetraveler.avatar.HandJointKind, x: Float, y: Float, z: Float) {
            positions[kind] = com.spacetraveler.math.Vec3(x, y, z)
        }
        put(com.spacetraveler.avatar.HandJointKind.PALM, 0f, 0f, 0f)
        // 腕在掌心后方 6 cm：真机 `dist(蜷指指尖, 腕) ≈ 0.09 m` 就是由这个长度贡献的
        put(com.spacetraveler.avatar.HandJointKind.WRIST, 0f, 0f, 0.060f)
        // 拇指：与真机日志一致 —— 握拳时拇指仍被判 EXTENDED（到食指根部 0.70 手尺度、夹角 29°）
        put(com.spacetraveler.avatar.HandJointKind.THUMB_METACARPAL, 0.035f, 0f, -0.015f)
        put(com.spacetraveler.avatar.HandJointKind.THUMB_PROXIMAL, 0.050f, 0.005f, -0.040f)
        put(com.spacetraveler.avatar.HandJointKind.THUMB_DISTAL, 0.060f, 0.015f, -0.050f)
        put(com.spacetraveler.avatar.HandJointKind.THUMB_TIP, 0.065f, 0.020f, -0.055f)

        val xs = mapOf("index" to 0.0205f, "middle" to 0.007f, "ring" to -0.007f, "little" to -0.0205f)
        for ((name, x) in xs) {
            put(metaOf(name), x, 0f, -0.045f)
            val proximal = prefixOf(name, "PROXIMAL")
            val intermediate = prefixOf(name, "INTERMEDIATE")
            val distal = prefixOf(name, "DISTAL")
            val tip = prefixOf(name, "TIP")
            when {
                name in extended -> {
                    put(proximal, x, 0f, -0.075f)
                    put(intermediate, x, 0f, -0.105f)
                    put(distal, x, 0f, -0.129f)
                    put(tip, x, 0f, -0.143f)
                }
                // 无名指 / 小指卷得更深（真机握拳就是这个形态），折指判据靠这个差值成立
                name == "ring" || name == "little" -> {
                    put(proximal, x, 0f, -0.075f)
                    put(intermediate, x, 0.020f, -0.050f)
                    put(distal, x, 0.024f, -0.024f)
                    put(tip, x, 0.010f, -0.020f)
                }
                else -> {
                    put(proximal, x, 0f, -0.075f)
                    put(intermediate, x, 0.022f, -0.052f)
                    put(distal, x, 0.030f, -0.028f)
                    put(tip, x, 0.026f, -0.034f)
                }
            }
        }
        return com.spacetraveler.avatar.HandFrame(
            side = HandSide.RIGHT,
            joints =
                positions.mapValues { (_, position) ->
                    com.spacetraveler.avatar.HandJointPose(
                        positionM = position,
                        rotation = com.spacetraveler.math.FlightQuat.IDENTITY,
                    )
                },
            source = com.spacetraveler.avatar.HandSource.HAND_TRACKING,
        )
    }

    /** 一根手指的掌骨关节名。 */
    private fun metaOf(finger: String): com.spacetraveler.avatar.HandJointKind =
        when (finger) {
            "index" -> com.spacetraveler.avatar.HandJointKind.INDEX_METACARPAL
            "middle" -> com.spacetraveler.avatar.HandJointKind.MIDDLE_METACARPAL
            "ring" -> com.spacetraveler.avatar.HandJointKind.RING_METACARPAL
            else -> com.spacetraveler.avatar.HandJointKind.LITTLE_METACARPAL
        }

    /** 一根手指的第 n 个指节关节名。 */
    private fun prefixOf(finger: String, bone: String): com.spacetraveler.avatar.HandJointKind {
        val prefix =
            when (finger) {
                "index" -> "INDEX_"
                "middle" -> "MIDDLE_"
                "ring" -> "RING_"
                else -> "LITTLE_"
            }
        return com.spacetraveler.avatar.HandJointKind.valueOf(prefix + bone)
    }

    @Test
    fun `真机量级的握拳被判为握拳而不是剑指`() {
        val evidence = HandGestureClassifier.classify(realHand(extended = emptySet()))
        // 这一帧就是 2026-12-08 真机日志里的形态：四指全蜷 + 拇指伸开、掌宽 4.1 cm。
        // 修复前它满足剑指全部四条（腕距 2.43 > 1.85），于是 `gestureOf` 先判剑指，
        // 握拳永远不成立 —— 抓握键 17 次全灭。
        assertEquals("真机握拳必须判握拳：${evidence.describe()}", HandGesture.FIST, evidence.gesture)
        assertFalse("握拳不能被判成剑指：${evidence.describe()}", evidence.isSword)
        assertEquals(FingerPose.CURLED, evidence.indexPose)
        assertEquals(FingerPose.CURLED, evidence.littlePose)
        // 实测掌宽必须落在这个量级（证明测试帧没跑偏成"大手"）
        assertTrue("掌宽=${evidence.palmWidthM}", evidence.palmWidthM in 0.035f..0.045f)
        // 旧判据的读数仍要 > 1.85：它正是误判的根源，留作诊断可追溯
        assertTrue("腕距比=${evidence.indexWristRatio}", evidence.indexWristRatio > 1.85f)
    }

    @Test
    fun `真机量级的剑指仍然是剑指`() {
        val evidence =
            HandGestureClassifier.classify(realHand(extended = setOf("index", "middle")))
        assertEquals("真机剑指必须判剑指：${evidence.describe()}", HandGesture.SWORD, evidence.gesture)
        assertTrue("几何判据应成立：${evidence.describe()}", evidence.isSword)
        assertEquals(FingerPose.EXTENDED, evidence.indexPose)
        assertEquals(FingerPose.EXTENDED, evidence.middlePose)
    }

    @Test
    fun `握拳不依赖拇指状态`() {
        // 同一只握拳手，把拇指也不算成"伸开"之外的任何状态，结论都不许变。
        // 2026-12-08 前的实现要求 `thumbPose != EXTENDED`，而真机握拳的拇指恰恰是 EXTENDED。
        val evidence = HandGestureClassifier.classify(realHand(extended = emptySet()))
        assertEquals(FingerPose.EXTENDED, evidence.thumbPose)
        assertEquals(HandGesture.FIST, evidence.gesture)
    }
}
