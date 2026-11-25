package com.spacetraveler.avatar

import kotlin.math.PI

/**
 * 玩家上传的自定义形象：**契约与校验**（`P4-D6g`，只做判定，不做导入）。
 *
 * ## 为什么只有一个纯函数
 *
 * 上传是唯一一处**外部不可信输入**进入形象管线的入口。把它做成纯函数（[AvatarImport.validate]）
 * 有三个直接好处：
 *
 * 1. 能在 JVM 上穷举拒绝分支（超预算 / 缺骨 / 轴向 / 拓扑各一例），不需要模拟器；
 * 2. 拒绝时**一次给全**所有原因（不是只报第一条），玩家改一轮就能过；
 * 3. 解析 GLB 的适配层只负责"量数"，判定全在这里 —— 换解析库不改契约。
 *
 * ## 能力边界（`design/avatar-and-locomotion.md` §4.3）
 *
 * 不做 Unity Humanoid 映射、不做通用重定向、不做 VRM 运行时扩展、不做多套动作与换装。
 * 只认**固定骨名 + 固定拓扑**：名字对不上就拒绝，不猜、不自动补齐。
 *
 * ## 纯函数的输入从哪来
 *
 * [AvatarManifest] 由适配层从 GLB 里量出来（骨名、面数、材质、贴图边长、包围盒、蒙皮网格数……）。
 * 本文件不解析字节流，也不 import SDK。
 */
enum class AvatarFileFormat {
    /** `.glb` 单文件（贴图内嵌）。 */
    GLB,

    /** 其它一切（FBX / `.blend` / 压缩包 / 未知）：一律拒绝。 */
    OTHER,
}

/** 蒙皮网格的绑定姿态。 */
enum class AvatarRestPose {
    /** T-pose：双臂水平。 */
    T_POSE,

    /** A-pose：手臂下垂（≤ 45°）。 */
    A_POSE,

    /** 其它（自然站姿 / 手臂过头 / 坐姿）：无法与默认动作对齐，拒绝。 */
    OTHER,
}

/**
 * 模型本地"面朝"哪根轴。
 *
 * 运行时的偏航补偿由它决定（[AvatarImport.modelYawRadiansOf]）：Tripo 产物面朝本地 **+X**，
 * 而 Stage 约定 **−Z 为正前方**。
 */
enum class AvatarFacing {
    /** 面朝本地 +X（Tripo 惯例，未声明时的默认）。 */
    POSITIVE_X,

    /** 面朝本地 +Z（多数 DCC 导出的人形）。 */
    POSITIVE_Z,
}

/**
 * 上传模型的可量测清单（纯数据）。
 *
 * 每一项都必须是**适配层能直接量出来**的数，不允许"猜"：
 * 量不出来的项请用 `null` / `0` / `false` 表达，由 [AvatarImport.validate] 决定是拒绝还是警告。
 *
 * @param format 文件格式；只收 [AvatarFileFormat.GLB]
 * @param skinnedMeshCount 带蒙皮的网格数量（1 = 单人形；2 = 头身分开）
 * @param boneNames GLB 里全部关节名（未换算，允许 Mixamo 写法）
 * @param triangleCount 全部网格的三角面总数
 * @param materialCount 材质槽数量
 * @param textureMaxPixel 最大的贴图边长（像素）；`0` = 没有尺寸信息
 * @param heightM 包围盒高度（米，脚底到头顶）
 * @param facing 模型本地朝向；`null` = 元数据未声明
 * @param restPose 绑定姿态
 * @param zeroLengthBoneCount 长度为零的骨数量（0 = 健康）
 * @param hipsAboveLegs `Hips` 是否在大腿之上（父子链方向正确）
 * @param rollConsistent 同一 IK 链上所有骨的 roll 是否一致
 * @param maxVertexWeights 单个顶点最多受几根骨影响
 * @param animationClipNames GLB 里自带的动画片段名（可以一个都没有）
 * @param texturesEmbedded 贴图是否内嵌在 GLB 里
 */
data class AvatarManifest(
    val format: AvatarFileFormat,
    val skinnedMeshCount: Int,
    val boneNames: List<String>,
    val triangleCount: Int,
    val materialCount: Int,
    val textureMaxPixel: Int,
    val heightM: Double,
    val facing: AvatarFacing?,
    val restPose: AvatarRestPose,
    val zeroLengthBoneCount: Int,
    val hipsAboveLegs: Boolean,
    val rollConsistent: Boolean,
    val maxVertexWeights: Int,
    val animationClipNames: List<String> = emptyList(),
    val texturesEmbedded: Boolean = true,
)

/**
 * 拒绝原因（一类一条，同一类只报一次）。
 *
 * 文案口径与 `design/avatar-and-locomotion.md` §4.2 的表一致：玩家看到的是"哪一条不满足"，
 * 不是异常栈。[detail] 用来补具体数值（缺失骨名 / 实际面数 / 实际身高）。
 */
enum class AvatarRejectReason(internal val text: String) {
    /** 不是 GLB 单文件。 */
    NOT_GLB("只支持 .glb 单文件"),

    /** 蒙皮网格不是 1（或头身拆分的 2）个。 */
    WRONG_SKINNED_MESH_COUNT("模型必须是单人形蒙皮"),

    /** 21 根必需骨没有全部命中（换算别名之后）。 */
    MISSING_BONES("缺少必需骨骼"),

    /** 绑定姿态不是 T-pose / A-pose。 */
    WRONG_REST_POSE("请用 T-pose 或 A-pose 导出"),

    /** 身高超出 1.45–1.85 m。 */
    HEIGHT_OUT_OF_RANGE("身高超出 1.45–1.85 m"),

    /** 存在零长度骨。 */
    ZERO_LENGTH_BONE("骨骼拓扑异常：存在零长度骨"),

    /** `Hips` 不在大腿之上。 */
    HIPS_NOT_ABOVE_LEGS("骨骼拓扑异常：髋位置"),

    /** 同一 IK 链的 roll 不一致。 */
    BONE_ROLL_INCONSISTENT("骨骼拓扑异常：同一链上 roll 不一致"),

    /** 关节数超过 [AvatarRig.MAX_JOINTS]。 */
    TOO_MANY_JOINTS("关节数超过上限"),

    /** 三角面超过 [AvatarRig.MAX_TRIANGLES]。 */
    TOO_MANY_TRIANGLES("面数超过上限"),

    /** 材质槽超过 2 个。 */
    TOO_MANY_MATERIALS("材质槽超过 2 个"),

    /** 单顶点受超过 4 根骨影响。 */
    TOO_MANY_VERTEX_WEIGHTS("单个顶点受超过 4 根骨影响"),

    /** 贴图边长超过 [AvatarRig.MAX_TEXTURE_PX]。 */
    TEXTURE_TOO_LARGE("贴图大于 1024×1024"),

    /** 没有贴图尺寸信息（多半是贴图没内嵌）。 */
    TEXTURE_SIZE_UNKNOWN("贴图尺寸未知：请把贴图内嵌进 .glb"),

    /** 贴图是外部文件引用。 */
    TEXTURE_NOT_EMBEDDED("贴图必须内嵌进 .glb"),
}

/**
 * 一条拒绝：[reason] 是类别，[detail] 是可选的实测值（例如 `"1.92 m"`）。
 *
 * 两者分开是为了 UI：类别决定给哪条修复建议，detail 只补充"你的是多少"。
 */
data class AvatarRejection(
    val reason: AvatarRejectReason,
    val detail: String? = null,
) {
    /** 可直接给玩家看的一句话（有 detail 时拼在冒号后）。 */
    val message: String
        get() = if (detail.isNullOrBlank()) reason.text else "${reason.text}：$detail"
}

/**
 * 警告原因：**不影响导入**，但玩家应该知道"某些东西没生效"。
 *
 * 与拒绝分两个通道（`core-experience.md` §0.2：没有失败状态，但必须有失败提示）；
 * 警告不许静默吞掉，也不许升级成拒绝。
 */
enum class AvatarWarningReason(internal val text: String) {
    /** 朝向未声明，按 +X 处理。 */
    FACING_NOT_DECLARED("朝向未声明，按 +X 处理"),

    /** 2 个材质（可用，但多一次 draw call）。 */
    TWO_MATERIALS("使用了 2 个材质，会多一次 draw call"),

    /** 缺少部分动作片段，缺失的回落到默认动作。 */
    MISSING_CLIPS("缺少动作片段，已用默认动作代替"),

    /** 片段名不在契约表里（大小写或拼写不符），忽略。 */
    UNKNOWN_CLIPS("有不认识的片段名，已忽略"),

    /** 骨名按别名换算过（Mixamo 写法等）。 */
    BONE_ALIASES_APPLIED("骨骼已按别名换算"),

    /** 面数超过 Good 档目标（仍在上限内）。 */
    TRIANGLES_ABOVE_TARGET("面数接近上限"),
}

/** 一条警告：[detail] 补具体值（缺失片段名 / 换了哪几根骨）。 */
data class AvatarWarning(
    val reason: AvatarWarningReason,
    val detail: String? = null,
) {
    /** 可直接给玩家看的一句话。 */
    val message: String
        get() = if (detail.isNullOrBlank()) reason.text else "${reason.text}：$detail"
}

/**
 * 一次校验的完整结论。
 *
 * @param rejections 全部拒绝原因（空 = 通过）；**顺序固定**按检查顺序，便于截图对比
 * @param warnings 全部警告（不影响通过）
 * @param resolvedBoneNames 别名换算后的骨名（去重、保序）
 * @param facing 实际采用的朝向（未声明时按 [AvatarFacing.POSITIVE_X]）
 * @param heightM 实测身高（米）；通过时用于算 [displayScale]
 * @param displayScale 运行时整机缩放 = 1.60 m / 实测身高（身高无效时给 1.0）
 */
data class AvatarImportVerdict(
    val rejections: List<AvatarRejection>,
    val warnings: List<AvatarWarning>,
    val resolvedBoneNames: List<String>,
    val facing: AvatarFacing,
    val heightM: Double,
    val displayScale: Float,
) {
    /** 是否通过（没有拒绝原因）。 */
    val accepted: Boolean get() = rejections.isEmpty()

    /** 一并给玩家看的全部句子（拒绝 → 警告，顺序稳定）。 */
    val messages: List<String>
        get() = rejections.map { it.message } + warnings.map { it.message }
}

/**
 * 形象上传的校验契约（纯函数，JVM 可测，零 SDK）。
 *
 * 检查顺序 = 玩家最容易理解、也最容易修的在前：格式 → 蒙皮 → 骨架 → 姿态 → 尺度 → 预算。
 */
object AvatarImport {

    /** 身高下限（米）：1.45 m 是成人偏矮的极限，再矮动作幅度会与默认片段对不上。 */
    const val MIN_HEIGHT_M: Double = 1.45

    /** 身高上限（米）：1.85 m；上限与出舱口净空 2.2 m 同源（头顶要留余量）。 */
    const val MAX_HEIGHT_M: Double = 1.85

    /** 材质槽上限：设计稿说"1 个（可 2 个以内，超过拒绝）"，所以上限是 2。 */
    const val MAX_MATERIALS_ALLOWED: Int = 2

    /** 单顶点权重上限：与 `design/avatar-and-locomotion.md` §3.3 一致。 */
    const val MAX_VERTEX_WEIGHTS: Int = 4

    /** 蒙皮网格上限：1 = 单网格；2 = 头身分开（为第一人称隐头留的口子）。 */
    const val MAX_SKINNED_MESHES: Int = 2

    /** 可接受的片段名（严格小写）：4 段已交付 + 3 段手势（未交付，先收名字）。 */
    val ACCEPTED_CLIP_NAMES: Set<String> =
        setOf(
            "idle",
            "walk",
            "run",
            "jump",
            "gesture_open",
            "gesture_grip",
            "gesture_point",
        )

    /**
     * 动作片段缺失时回落的顺序：走 / 跑缺失回落 `idle`，`idle` 缺失就只能靠引擎默认姿态。
     * 这里的集合用于警告文案"缺少 X"。
     */
    val REQUIRED_CLIP_NAMES: Set<String> = setOf("idle", "walk", "run")

    /**
     * 校验一份上传清单。
     *
     * @param manifest 适配层量出来的清单
     * @return 全部拒绝原因 + 全部警告 + 换算后的骨名与缩放
     */
    fun validate(manifest: AvatarManifest): AvatarImportVerdict {
        val rejections = ArrayList<AvatarRejection>()
        val warnings = ArrayList<AvatarWarning>()

        if (manifest.format != AvatarFileFormat.GLB) {
            rejections += AvatarRejection(AvatarRejectReason.NOT_GLB, manifest.format.name.lowercase())
        }
        if (manifest.skinnedMeshCount !in 1..MAX_SKINNED_MESHES) {
            rejections += AvatarRejection(AvatarRejectReason.WRONG_SKINNED_MESH_COUNT, "${manifest.skinnedMeshCount} 个")
        }

        val (resolvedBones, aliasedNames) = resolveBones(manifest.boneNames)
        if (aliasedNames.isNotEmpty()) {
            warnings += AvatarWarning(AvatarWarningReason.BONE_ALIASES_APPLIED, aliasedNames.joinToString("、"))
        }

        val missing = AvatarRig.Bones.REQUIRED.filterNot { it in resolvedBones }
        if (missing.isNotEmpty()) {
            // 报**契约口径**的名字（VRM），这样玩家能直接对照 §3.1 的表去找。
            rejections += AvatarRejection(AvatarRejectReason.MISSING_BONES, missing.joinToString("、"))
        }

        if (manifest.restPose == AvatarRestPose.OTHER) {
            rejections += AvatarRejection(AvatarRejectReason.WRONG_REST_POSE)
        }

        if (!manifest.heightM.isFinite() || manifest.heightM < MIN_HEIGHT_M || manifest.heightM > MAX_HEIGHT_M) {
            val shown =
                if (manifest.heightM.isFinite()) "%.2f m".format(manifest.heightM) else "无法测量"
            rejections += AvatarRejection(AvatarRejectReason.HEIGHT_OUT_OF_RANGE, shown)
        }

        if (manifest.zeroLengthBoneCount > 0) {
            rejections += AvatarRejection(AvatarRejectReason.ZERO_LENGTH_BONE, "${manifest.zeroLengthBoneCount} 根")
        }
        if (!manifest.hipsAboveLegs) {
            rejections += AvatarRejection(AvatarRejectReason.HIPS_NOT_ABOVE_LEGS)
        }
        if (!manifest.rollConsistent) {
            rejections += AvatarRejection(AvatarRejectReason.BONE_ROLL_INCONSISTENT)
        }

        val jointCount = resolvedBones.size
        if (jointCount > AvatarRig.MAX_JOINTS) {
            rejections += AvatarRejection(AvatarRejectReason.TOO_MANY_JOINTS, "$jointCount > ${AvatarRig.MAX_JOINTS}")
        }

        if (manifest.triangleCount > AvatarRig.MAX_TRIANGLES) {
            rejections += AvatarRejection(
                AvatarRejectReason.TOO_MANY_TRIANGLES,
                "%,d > %,d".format(manifest.triangleCount, AvatarRig.MAX_TRIANGLES),
            )
        } else if (manifest.triangleCount > TRIANGLES_WARN_THRESHOLD) {
            warnings += AvatarWarning(AvatarWarningReason.TRIANGLES_ABOVE_TARGET, "%,d 面".format(manifest.triangleCount))
        }

        if (manifest.materialCount > MAX_MATERIALS_ALLOWED) {
            rejections += AvatarRejection(AvatarRejectReason.TOO_MANY_MATERIALS, "${manifest.materialCount} 个")
        } else if (manifest.materialCount > AvatarRig.MAX_MATERIALS) {
            warnings += AvatarWarning(AvatarWarningReason.TWO_MATERIALS, "${manifest.materialCount} 个")
        }

        if (manifest.maxVertexWeights > MAX_VERTEX_WEIGHTS) {
            rejections += AvatarRejection(
                AvatarRejectReason.TOO_MANY_VERTEX_WEIGHTS,
                "${manifest.maxVertexWeights} 根",
            )
        }

        if (!manifest.texturesEmbedded) {
            rejections += AvatarRejection(AvatarRejectReason.TEXTURE_NOT_EMBEDDED)
        }
        if (manifest.textureMaxPixel <= 0) {
            rejections += AvatarRejection(AvatarRejectReason.TEXTURE_SIZE_UNKNOWN)
        } else if (manifest.textureMaxPixel > AvatarRig.MAX_TEXTURE_PX) {
            rejections += AvatarRejection(
                AvatarRejectReason.TEXTURE_TOO_LARGE,
                "${manifest.textureMaxPixel}×${manifest.textureMaxPixel}",
            )
        }

        val clipNames = manifest.animationClipNames.toSet()
        val unknownClips = clipNames - ACCEPTED_CLIP_NAMES
        if (unknownClips.isNotEmpty()) {
            warnings += AvatarWarning(AvatarWarningReason.UNKNOWN_CLIPS, unknownClips.sorted().joinToString("、"))
        }
        val missingClips = REQUIRED_CLIP_NAMES - clipNames
        if (missingClips.isNotEmpty()) {
            warnings += AvatarWarning(
                AvatarWarningReason.MISSING_CLIPS,
                missingClips.sorted().joinToString("、"),
            )
        }

        val facing = manifest.facing ?: AvatarFacing.POSITIVE_X
        if (manifest.facing == null) {
            warnings += AvatarWarning(AvatarWarningReason.FACING_NOT_DECLARED)
        }

        val scale =
            if (manifest.heightM.isFinite() && manifest.heightM > 0.0) {
                (AvatarRig.TARGET_HEIGHT_M / manifest.heightM).toFloat()
            } else {
                1f
            }

        return AvatarImportVerdict(
            rejections = rejections,
            warnings = warnings,
            resolvedBoneNames = resolvedBones,
            facing = facing,
            heightM = manifest.heightM,
            displayScale = scale,
        )
    }

    /**
     * 模型的偏航补偿（弧度，绕 +Y）：把"面朝本地某轴"转到 Stage 的 −Z。
     *
     * @param facing 实际采用的朝向
     * @return +X 面朝 → +90°（Tripo 口径）；+Z 面朝 → 0°
     */
    fun modelYawRadiansOf(facing: AvatarFacing): Float =
        when (facing) {
            AvatarFacing.POSITIVE_X -> (PI / 2.0).toFloat()
            AvatarFacing.POSITIVE_Z -> 0f
        }

    /** 面数超这个值就给"接近上限"的警告：与 VRChat 移动端 Good 档 10 000 的 3/4 对齐。 */
    private const val TRIANGLES_WARN_THRESHOLD: Int = 7_500

    /**
     * 骨名换算 + 去重。
     *
     * 先剥掉 Mixamo 的导出前缀（`mixamorig:`），再查别名表；两条都没有就原样保留
     * （未知骨不拒绝 —— 裙摆 / 头发 / 配件允许存在，只受关节总数上限约束）。
     *
     * @return 第一项 = 换算后的骨名（保序去重）；第二项 = 被换算过的原名（给警告文案）
     */
    private fun resolveBones(rawNames: List<String>): Pair<List<String>, List<String>> {
        val resolved = LinkedHashSet<String>()
        val aliased = ArrayList<String>()
        for (raw in rawNames) {
            val trimmed = stripMixamoPrefix(raw.trim())
            if (trimmed.isEmpty()) continue
            val canonical = AvatarRig.Bones.BONE_ALIASES[trimmed]
            if (canonical != null) {
                aliased += trimmed
                resolved += canonical
            } else {
                resolved += trimmed
            }
        }
        return resolved.toList() to aliased
    }

    /** 剥掉 Mixamo 的骨名前缀；没有前缀时原样返回。 */
    private fun stripMixamoPrefix(name: String): String {
        val prefix = AvatarRig.Bones.BONE_NAME_PREFIXES.firstOrNull { name.startsWith(it) } ?: return name
        return name.removePrefix(prefix)
    }
}
