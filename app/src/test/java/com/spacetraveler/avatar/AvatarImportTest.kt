package com.spacetraveler.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * `AvatarImport` 的上传契约回归锁（`P4-D6g`）。
 *
 * 逐条对着 `design/avatar-and-locomotion.md` §4.2 的表：每类拒绝至少一例，
 * 外加"多原因同时命中"与"警告不升级成拒绝"两条结构性用例。
 */
class AvatarImportTest {

    /** 一份能通过的最小清单（1.70 m、VRM 骨名、6 000 面、1 材质、1024²、T-pose、声明 +Z）。 */
    private fun validManifest(): AvatarManifest =
        AvatarManifest(
            format = AvatarFileFormat.GLB,
            skinnedMeshCount = 1,
            boneNames = AvatarRig.Bones.REQUIRED + listOf("J_Bip_L_Index1", "J_Bip_R_Index1"),
            triangleCount = 6_000,
            materialCount = 1,
            textureMaxPixel = 1024,
            heightM = 1.70,
            facing = AvatarFacing.POSITIVE_Z,
            restPose = AvatarRestPose.T_POSE,
            zeroLengthBoneCount = 0,
            hipsAboveLegs = true,
            rollConsistent = true,
            maxVertexWeights = 4,
            animationClipNames = listOf("idle", "walk", "run", "jump"),
        )

    @Test
    fun `合法清单通过并算出缩放`() {
        val verdict = AvatarImport.validate(validManifest())

        assertTrue(verdict.messages.joinToString("；"), verdict.accepted)
        assertTrue(verdict.rejections.isEmpty())
        // 1.60 / 1.70 ≈ 0.941：上传件按真实身高来，运行时缩到项目目标身高。
        assertTrue(abs(verdict.displayScale - (1.6f / 1.7f)) < 1e-4f)
        assertEquals(AvatarFacing.POSITIVE_Z, verdict.facing)
    }

    @Test
    fun `交付件本身 1 米高会被身高区间拒绝`() {
        // 自家资产是缩放前的 1.00 m（运行时乘 DISPLAY_SCALE），不走上传通道；
        // 上传通道要求真实米制，这条锁住这个不对称，避免以后误把两边混成一条。
        val verdict = AvatarImport.validate(validManifest().copy(heightM = AvatarRig.MODEL_HEIGHT_M))

        assertFalse(verdict.accepted)
        assertTrue(verdict.rejections.any { it.reason == AvatarRejectReason.HEIGHT_OUT_OF_RANGE })
        // 骨名齐全，所以只该有身高这一条。
        assertEquals(1, verdict.rejections.size)
    }

    @Test
    fun `Mixamo 写法与 mixamorig 前缀都换算成 VRM 骨名`() {
        val mixamoBones =
            listOf(
                "mixamorig:Hips",
                "mixamorig:Spine",
                "mixamorig:Spine1",
                "mixamorig:Spine2",
                "mixamorig:Neck",
                "mixamorig:Head",
                "mixamorig:LeftShoulder",
                "mixamorig:LeftArm",
                "mixamorig:LeftForeArm",
                "mixamorig:LeftHand",
                "mixamorig:RightShoulder",
                "mixamorig:RightArm",
                "mixamorig:RightForeArm",
                "mixamorig:RightHand",
                "mixamorig:LeftUpLeg",
                "mixamorig:LeftLeg",
                "mixamorig:LeftFoot",
                "mixamorig:LeftToeBase",
                "mixamorig:RightUpLeg",
                "mixamorig:RightLeg",
                "mixamorig:RightFoot",
                "mixamorig:RightToeBase",
            )
        val verdict = AvatarImport.validate(validManifest().copy(boneNames = mixamoBones))

        // Mixamo 的 spine/Spine1/Spine2 三节对应本项目的 Spine/Chest/UpperChest，
        // 22 根换算后应正好覆盖 21 根必需骨（含 UpperChest，它是可选项）。
        assertTrue(verdict.messages.joinToString("；"), verdict.accepted)
        assertTrue(verdict.resolvedBoneNames.contains("J_Bip_C_Hips"))
        assertTrue(verdict.resolvedBoneNames.contains("J_Bip_L_UpperArm"))
        assertTrue(verdict.warnings.any { it.reason == AvatarWarningReason.BONE_ALIASES_APPLIED })
    }

    @Test
    fun `缺必需骨时按契约口径报出名字`() {
        val bones = AvatarRig.Bones.REQUIRED - setOf("J_Bip_R_Hand", "J_Bip_L_Foot")
        val verdict = AvatarImport.validate(validManifest().copy(boneNames = bones))

        val missing = verdict.rejections.first { it.reason == AvatarRejectReason.MISSING_BONES }
        assertTrue(missing.detail.orEmpty(), missing.detail.orEmpty().contains("J_Bip_R_Hand"))
        assertTrue(missing.detail.orEmpty(), missing.detail.orEmpty().contains("J_Bip_L_Foot"))
    }

    @Test
    fun `多原因同时命中时一次给全`() {
        val verdict =
            AvatarImport.validate(
                validManifest().copy(
                    format = AvatarFileFormat.OTHER,
                    triangleCount = 15_000,
                    materialCount = 3,
                    textureMaxPixel = 2048,
                    heightM = 2.10,
                    zeroLengthBoneCount = 2,
                ),
            )

        val reasons = verdict.rejections.map { it.reason }.toSet()
        assertTrue(reasons.contains(AvatarRejectReason.NOT_GLB))
        assertTrue(reasons.contains(AvatarRejectReason.TOO_MANY_TRIANGLES))
        assertTrue(reasons.contains(AvatarRejectReason.TOO_MANY_MATERIALS))
        assertTrue(reasons.contains(AvatarRejectReason.TEXTURE_TOO_LARGE))
        assertTrue(reasons.contains(AvatarRejectReason.HEIGHT_OUT_OF_RANGE))
        assertTrue(reasons.contains(AvatarRejectReason.ZERO_LENGTH_BONE))
        // 每条拒绝都要有可读文案，不能是空串。
        assertTrue(verdict.messages.all { it.isNotBlank() })
    }

    @Test
    fun `朝向未声明按正X处理并给警告`() {
        val verdict = AvatarImport.validate(validManifest().copy(facing = null))

        assertTrue(verdict.accepted)
        assertEquals(AvatarFacing.POSITIVE_X, verdict.facing)
        assertTrue(verdict.warnings.any { it.reason == AvatarWarningReason.FACING_NOT_DECLARED })
        // Tripo 口径：+X 面朝 → 绕 Y 转 +90° 才对齐 Stage 的 −Z。
        assertEquals((PI / 2.0).toFloat(), AvatarImport.modelYawRadiansOf(AvatarFacing.POSITIVE_X), 1e-6f)
        assertEquals(0f, AvatarImport.modelYawRadiansOf(AvatarFacing.POSITIVE_Z), 1e-6f)
    }

    @Test
    fun `缺片段只警告不拒绝`() {
        val verdict = AvatarImport.validate(validManifest().copy(animationClipNames = listOf("idle")))

        assertTrue(verdict.accepted)
        val missing = verdict.warnings.first { it.reason == AvatarWarningReason.MISSING_CLIPS }
        assertTrue(missing.detail.orEmpty(), missing.detail.orEmpty().contains("walk"))
        assertTrue(missing.detail.orEmpty(), missing.detail.orEmpty().contains("run"))
    }

    @Test
    fun `片段名大小写不符按不认识处理`() {
        val verdict =
            AvatarImport.validate(
                validManifest().copy(animationClipNames = listOf("idle", "walk", "run", "Walk")),
            )

        assertTrue(verdict.accepted)
        val unknown = verdict.warnings.first { it.reason == AvatarWarningReason.UNKNOWN_CLIPS }
        assertEquals("Walk", unknown.detail)
    }

    @Test
    fun `骨骼拓扑三条各自独立成原因`() {
        val verdict =
            AvatarImport.validate(
                validManifest().copy(
                    zeroLengthBoneCount = 1,
                    hipsAboveLegs = false,
                    rollConsistent = false,
                ),
            )

        val reasons = verdict.rejections.map { it.reason }.toSet()
        assertTrue(reasons.contains(AvatarRejectReason.ZERO_LENGTH_BONE))
        assertTrue(reasons.contains(AvatarRejectReason.HIPS_NOT_ABOVE_LEGS))
        assertTrue(reasons.contains(AvatarRejectReason.BONE_ROLL_INCONSISTENT))
    }

    @Test
    fun `关节数超上限被拒`() {
        val extraBones = (0 until AvatarRig.MAX_JOINTS).map { "J_Extra_$it" }
        val verdict =
            AvatarImport.validate(
                validManifest().copy(boneNames = AvatarRig.Bones.REQUIRED + extraBones),
            )

        assertTrue(
            verdict.rejections.any { it.reason == AvatarRejectReason.TOO_MANY_JOINTS },
        )
    }

    @Test
    fun `两个材质可过但给警告三个材质被拒`() {
        val two = AvatarImport.validate(validManifest().copy(materialCount = 2))
        assertTrue(two.accepted)
        assertTrue(two.warnings.any { it.reason == AvatarWarningReason.TWO_MATERIALS })

        val three = AvatarImport.validate(validManifest().copy(materialCount = 3))
        assertFalse(three.accepted)
        assertTrue(three.rejections.any { it.reason == AvatarRejectReason.TOO_MANY_MATERIALS })
    }

    @Test
    fun `贴图尺寸未知与未内嵌分别拒绝`() {
        val unknown = AvatarImport.validate(validManifest().copy(textureMaxPixel = 0))
        assertTrue(unknown.rejections.any { it.reason == AvatarRejectReason.TEXTURE_SIZE_UNKNOWN })

        val external = AvatarImport.validate(validManifest().copy(texturesEmbedded = false))
        assertTrue(external.rejections.any { it.reason == AvatarRejectReason.TEXTURE_NOT_EMBEDDED })
    }

    @Test
    fun `单顶点受五根骨影响被拒`() {
        val verdict = AvatarImport.validate(validManifest().copy(maxVertexWeights = 5))

        assertFalse(verdict.accepted)
        assertTrue(verdict.rejections.any { it.reason == AvatarRejectReason.TOO_MANY_VERTEX_WEIGHTS })
    }

    @Test
    fun `身高无法测量时拒绝且缩放退回一`() {
        val verdict = AvatarImport.validate(validManifest().copy(heightM = Double.NaN))

        assertFalse(verdict.accepted)
        val rejection = verdict.rejections.first { it.reason == AvatarRejectReason.HEIGHT_OUT_OF_RANGE }
        assertEquals("无法测量", rejection.detail)
        assertEquals(1f, verdict.displayScale, 1e-6f)
    }

    @Test
    fun `重复与空骨名去重`() {
        val verdict =
            AvatarImport.validate(
                validManifest().copy(boneNames = AvatarRig.Bones.REQUIRED + AvatarRig.Bones.REQUIRED + listOf("  ")),
            )

        assertEquals(verdict.resolvedBoneNames.distinct(), verdict.resolvedBoneNames)
        assertEquals(AvatarRig.Bones.REQUIRED.size, verdict.resolvedBoneNames.size)
    }
}
