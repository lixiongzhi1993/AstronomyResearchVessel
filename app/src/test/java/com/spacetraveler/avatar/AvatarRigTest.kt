package com.spacetraveler.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 形象交付口径的回归锁（`P4-D6f`）。
 *
 * ## 为什么锁在纯对象上
 *
 * 骨名 / 片段名 / 时长原本只在适配层与资产文档里，JVM 单测拿不到；而"缺骨 / 缺片段"
 * 的表现是**静默播错动作**或**形象站着不动**，人眼很难在模拟器上判定。
 * 这里把口径固定住，适配层与上传校验都读同一份。
 *
 * 三条硬判据：
 *
 * 1. 必需骨表是 VRM 写法（交付件就是这套名字），且每根都带 `J_Bip_` 前缀；
 * 2. 片段表覆盖 站 / 走 / 跑 / 跳，名字与交付件一致，时长是实测值；
 * 3. 资产文件真实存在且非空 —— 只改常量不改资产，是"上一版能跑、这一版黑屏"的常见来源。
 */
class AvatarRigTest {

    @Test
    fun `缩放把交付件拉到目标身高`() {
        assertEquals(
            (AvatarRig.TARGET_HEIGHT_M / AvatarRig.MODEL_HEIGHT_M).toFloat(),
            AvatarRig.DISPLAY_SCALE,
            1e-6f,
        )
        // 交付件是 1.0 m，设计身高 1.6 m ⇒ 缩放必须是 1.6，不是 1.0
        assertEquals(1.6f, AvatarRig.DISPLAY_SCALE, 1e-6f)
    }

    @Test
    fun `模型朝向补偿是加 90 度`() {
        // 模型面朝 +X、Stage 正前方 −Z ⇒ 绕 +Y 转 +90°
        assertEquals((Math.PI / 2.0).toFloat(), AvatarRig.MODEL_YAW_RADIANS, 1e-6f)
    }

    @Test
    fun `必需骨表是 VRM 写法且无重复`() {
        val required = AvatarRig.Bones.REQUIRED
        assertEquals(required.size, required.toSet().size)
        for (bone in required) {
            assertTrue("骨名必须是交付件的 VRM 写法：$bone", bone.startsWith("J_Bip_"))
        }
        // 21 根：躯干 4（Hips/Spine/Chest/Neck/Head 中除 UpperChest）+ 肩臂 8 + 腿 8 —— 少一根就是漏写
        assertEquals(21, required.size)
        assertTrue(AvatarRig.Bones.HIPS in required)
        assertTrue(AvatarRig.Bones.HEAD in required)
    }

    @Test
    fun `指骨前缀覆盖五根手指`() {
        assertEquals(5, AvatarRig.Bones.FINGER_PREFIXES.size)
        assertTrue(AvatarRig.Bones.isFinger("J_Bip_L_Thumb1"))
        assertTrue(AvatarRig.Bones.isFinger("J_Bip_R_Little3"))
        assertTrue(!AvatarRig.Bones.isFinger(AvatarRig.Bones.HIPS))
    }

    @Test
    fun `四段动作齐全且名字与交付件一致`() {
        assertEquals(listOf("idle", "walk", "run", "jump"), AvatarRig.CLIPS.map { it.clipName })
        // 设计名给日志与回执用：大小写固定，便于 adb logcat 直接筛
        assertEquals(listOf("Idle", "Walk", "Run", "Jump"), AvatarRig.CLIPS.map { it.designName })
        assertNotNull(AvatarRig.clipOf("walk"))
        assertNull(AvatarRig.clipOf("Walk")) // 片段名是唯一标识，不按大小写宽松匹配
    }

    @Test
    fun `循环与一次性动作的区分`() {
        assertTrue(AvatarRig.WALK.loops)
        assertTrue(AvatarRig.RUN.loops)
        // 待机是长循环但设计上不要求"每圈对齐步频"，所以 loopSeconds 为空 ⇒ 速率 1.0
        assertEquals(1f, AvatarRig.IDLE.playbackRateAtBase, 1e-6f)
        assertNull(AvatarRig.JUMP.loopSeconds)
        assertEquals(1f, AvatarRig.JUMP.playbackRateAtBase, 1e-6f)
    }

    @Test
    fun `资产补偿倍数按交付件时长与目标循环算`() {
        // 走：2.37 s → 1.05 s ≈ 2.257
        assertEquals((2.37 / 1.05).toFloat(), AvatarRig.WALK.playbackRateAtBase, 1e-5f)
        // 跑：1.27 s → 0.75 s ≈ 1.693
        assertEquals((1.27 / 0.75).toFloat(), AvatarRig.RUN.playbackRateAtBase, 1e-5f)
    }

    @Test
    fun `预算常量与设计稿一致`() {
        assertEquals(72, AvatarRig.MAX_JOINTS)
        assertEquals(10_000, AvatarRig.MAX_TRIANGLES)
        assertEquals(1, AvatarRig.MAX_MATERIALS)
        assertEquals(1024, AvatarRig.MAX_TEXTURE_PX)
        assertEquals(0.15f, AvatarRig.CROSSFADE_SECONDS, 1e-6f)
    }

    @Test
    fun `配送的 GLB 部件节点名与 AvatarParts 一致`() {
        // 资产里的节点名是运行时契约：改名不改两边 ⇒ 运行时找不到部件，
        // 表现是"第一人称没有手"或"头没被隐藏"，不会崩也不会报错（最难查的一类）。
        val asset = File("src/main/assets/${AvatarRig.ASSET_PATH.removePrefix("asset://")}")
        assertTrue("形象资产不存在：${asset.absolutePath}", asset.isFile)
        val text = String(asset.readBytes(), Charsets.ISO_8859_1)
        val required =
            listOf(AvatarParts.CORE, AvatarParts.HEAD, AvatarParts.ARMS, AvatarParts.HEAD_PIVOT) +
                AvatarParts.FIRST_PERSON_CHAIN
        for (name in required) {
            assertTrue("资产里找不到部件节点「$name」（脚本与 AvatarParts 必须一起改）", text.contains("\"$name\""))
        }
    }

    @Test
    fun `头锚点比例与交付件实测一致`() {
        // 构建脚本写进 AvatarHeadPivot 的 y = 0.8609 / 交付件高度 1.0；改脚本就必须改这里
        assertEquals(0.861f, AvatarRig.HEAD_ANCHOR_HEIGHT_FRACTION, 1e-3f)
    }

    @Test
    fun `配送的 GLB 在 assets 里且非空`() {
        // `ASSET_PATH` 是 `asset://…` 形式；本地文件按 assets 根拼
        val relative = AvatarRig.ASSET_PATH.removePrefix("asset://")
        val asset = File("src/main/assets/$relative")
        assertTrue("形象资产不存在：${asset.absolutePath}（常量改了但没放文件？）", asset.isFile)
        assertTrue("形象资产为空：${asset.absolutePath}", asset.length() > 0L)
        // 片段表必须能在文件里找到名字（粗检：GLB 的 JSON 块是明文，名字以 ASCII 出现）
        val bytes = asset.readBytes()
        val text = String(bytes, Charsets.ISO_8859_1)
        for (clip in AvatarRig.CLIPS) {
            assertTrue("资产里找不到片段名「${clip.clipName}」", text.contains("\"${clip.clipName}\""))
        }
    }
}
