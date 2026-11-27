package com.spacetraveler.debug.probe.scene

import com.spacetraveler.math.Vec3
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 场景里一个实体**属于哪一类物体**（调试探针的分类口径）。
 *
 * ## 为什么按"组件"分类，而不是按实体名字
 *
 * 本项目给实体起的名字（`LandingHologram` / `SkyDome` / `CloudPuffs` ……）是**给人读的**，
 * 没有唯一性与命名约定：同一种东西可能在两处用不同名字，也可能有人忘了 `setName`。
 * 组件则一定存在——平台要画一个东西就必须挂对应的组件，所以组件集合是"它到底是什么"
 * 的**唯一事实来源**，名字只在分类后作为细目展示（[SceneObjectBucket.topNames]）。
 *
 * ## 一侧一个类别（不重复计数）
 *
 * 一个实体可能同时挂 `ModelComponent` + `CollisionComponent` + `RigidBodyComponent`。
 * 分类按 [ORDER] 的优先级取**第一个命中的类别**，于是总计数恒等于实体总数，
 * "物理"只统计"只做物理、没有可见网格"的实体——否则同一块地形会在三行里各出现一次，
 * 读者会以为场景里东西比实际多。
 */
enum class SceneObjectKind(val label: String) {
    /** 传送门 / 窗面（`PortalComponent` 一族）：画的是**另一个世界**，不是本场景的网格。 */
    PORTAL("传送门"),

    /** 粒子系统（`ParticleComponent`）：贴地云团、星尘等。 */
    PARTICLE("粒子"),

    /** 高斯泼溅（`GaussianSplattingComponent`）。 */
    GAUSSIAN("高斯泼溅"),

    /** 视频面（`VideoComponent` / `VideoPlayerComponent`）。 */
    VIDEO("视频"),

    /** 灯光（`DirectionalLight` / `PointLight` / `SpotLight`）。 */
    LIGHT("灯光"),

    /** 音频源（`ObjectAudio` / `ChannelAudio` / `AmbientAudio` 一族）。 */
    AUDIO("音频"),

    /** 物理体（`RigidBody` / `Collision` / `Physics*`）：**没有网格**的那些。 */
    PHYSICS("物理"),

    /** 骨骼 / 表情 / 动画库：自身通常不画东西。 */
    ANIMATION("动画"),

    /** 面板挂点（`AttachmentPanelComponent`）：2D 界面挂在空间里的锚。 */
    PANEL("面板挂点"),

    /** 普通可见网格（`ModelComponent`）。 */
    MODEL("网格模型"),

    /** 只有变换（`TransformComponent`）的父节点 / 组织节点。 */
    NODE("空节点"),

    /** 有组件但不属于以上任何一类（新组件、探针不认识的东西）。 */
    OTHER("其它组件"),
}

/**
 * 一个实体的分类采样（纯数据，不含 SDK 类型）。
 *
 * @param name 实体名；平台没设过名字时是空串（展示时写成 `(未命名)`）
 * @param kind 分类结果
 * @param visible 是否可见（`ModelComponent.isVisible`；没有该组件时按 `true` 计——
 *   "没有可见性开关"不等于"看不见"，只有材质 / 网格才是看不出东西的原因）
 * @param positionM 实体变换位置（米，Stage 坐标）；没有 `TransformComponent` 时为 `null`
 */
data class SceneObjectSample(
    val name: String,
    val kind: SceneObjectKind,
    val visible: Boolean,
    val positionM: Vec3?,
)

/**
 * 一类物体的汇总（[SceneObjectInventory.snapshot] 的输出项）。
 *
 * @param kind 类别
 * @param count 该类实体数
 * @param visibleCount 其中可见的数量（口径见 [SceneObjectSample.visible]）
 * @param nearestDistanceM 该类**有位置**的实体里离眼位最近的那个（米）；一个都没有时为 `null`
 * @param azimuthSectorMask 方位角 8 个扇区里被占用的那些（bit 0 = 正前方 … bit 4 = 正后方）
 * @param elevationMinDeg 该类实体相对眼位的最低仰角（度）；没有位置时为 `null`
 * @param elevationMaxDeg 该类实体相对眼位的最高仰角（度）；没有位置时为 `null`
 * @param topNames 数量最多的几个名字（次数降序、同名按字典序），最多 [SceneObjectInventory.TOP_NAME_COUNT] 个
 */
data class SceneObjectBucket(
    val kind: SceneObjectKind,
    val count: Int,
    val visibleCount: Int,
    val nearestDistanceM: Float?,
    val azimuthSectorMask: Int,
    val elevationMinDeg: Float?,
    val elevationMaxDeg: Float?,
    val topNames: List<Pair<String, Int>>,
)

/**
 * 一份场景物体清单（某个瞬间的快照）。
 *
 * @param rootCount 容器根实体数（`SpatialViewContent.getEntities()` 的条数）
 * @param totalCount 递归数到的实体总数（含根）
 * @param eyeM 分类 / 分布用的眼位（米，Stage 坐标）
 * @param buckets 按 [SceneObjectKind] 枚举顺序排列的**非空**类别
 */
data class SceneObjectSnapshot(
    val rootCount: Int,
    val totalCount: Int,
    val eyeM: Vec3,
    val buckets: List<SceneObjectBucket>,
) {
    /** 当前场景里一个实体都没有的类别（打印时列出来，比"什么都不说"更能排除误解）。 */
    val absentKinds: List<SceneObjectKind>
        get() {
            val present = buckets.map { it.kind }.toSet()
            return SceneObjectKind.entries.filter { it !in present }
        }
}

/**
 * 场景物体清单的**纯计算**部分：分类、聚合、成文。
 *
 * 不 import 任何 `com.pico.spatial.*` —— 平台侧只负责把实体读成
 * [SceneObjectSample]（见 `SceneObjectProbe`），分类与措辞在这里，
 * 于是这几条规则可以在 JVM 上被测死（`SceneObjectInventoryTest`）。
 */
object SceneObjectInventory {

    /** 方位角扇区数：8 个 45° 扇。够看出"东西主要在正面还是四周"，又不至于糊成一片。 */
    const val AZIMUTH_SECTORS = 8

    /** 每类最多列几个名字：再多就把一行撑爆，而前 3 个已经足以认出"这是什么"。 */
    const val TOP_NAME_COUNT = 3

    /** 没设名字的实体在读数里的写法（空串看不出"是没名字"还是"探针漏了"）。 */
    const val UNNAMED = "(未命名)"

    /**
     * `PortalComponent` 一族的类名。
     *
     * 用**类名字符串**而不是 `Class` 引用：这样 [classify] 不依赖 SDK 类型，
     * 单测可以直接传 `setOf("PortalComponent")`；平台侧的 `javaClass.simpleName` 与之同形。
     */
    private val PORTAL_COMPONENTS = setOf("PortalComponent", "PortalWorldComponent", "PortalCrossableComponent")

    /** 粒子组件类名。 */
    private val PARTICLE_COMPONENTS = setOf("ParticleComponent")

    /** 高斯泼溅组件类名。 */
    private val GAUSSIAN_COMPONENTS = setOf("GaussianSplattingComponent")

    /** 视频组件类名。 */
    private val VIDEO_COMPONENTS = setOf("VideoComponent", "VideoPlayerComponent")

    /** 三种灯光组件类名。 */
    private val LIGHT_COMPONENTS =
        setOf("DirectionalLightComponent", "PointLightComponent", "SpotLightComponent")

    /** 音频组件类名（含混音组：后者只影响别的音频源，也归这一行）。 */
    private val AUDIO_COMPONENTS =
        setOf(
            "ObjectAudioComponent",
            "ChannelAudioComponent",
            "AmbientAudioComponent",
            "AudioMixerGroupsComponent",
            "AudioResourceLibraryComponent",
        )

    /** 物理组件类名。 */
    private val PHYSICS_COMPONENTS =
        setOf(
            "RigidBodyComponent",
            "CollisionComponent",
            "PhysicsWorldComponent",
            "PhysicsVelocityComponent",
            "PhysicsForceComponent",
        )

    /** 骨骼 / 表情 / 动画资源库组件类名。 */
    private val ANIMATION_COMPONENTS =
        setOf(
            "SkeletonPoseComponent",
            "BlendShapeControllerComponent",
            "AnimationResourceLibraryComponent",
        )

    /** 面板挂点组件类名。 */
    private val PANEL_COMPONENTS = setOf("AttachmentPanelComponent")

    /** 可见网格组件类名。 */
    private val MODEL_COMPONENTS = setOf("ModelComponent")

    /**
     * 分类优先级：**从最特殊到最普通**。
     *
     * 顺序有依据：一个窗面（Portal）通常也挂着 `ModelComponent`（边框），
     * 先判 Portal 才能把它算进"传送门"；粒子和灯光不会挂 `ModelComponent`，
     * 排前面只是为了让规则线性可读。
     */
    private val ORDER: List<Pair<SceneObjectKind, Set<String>>> =
        listOf(
            SceneObjectKind.PORTAL to PORTAL_COMPONENTS,
            SceneObjectKind.PARTICLE to PARTICLE_COMPONENTS,
            SceneObjectKind.GAUSSIAN to GAUSSIAN_COMPONENTS,
            SceneObjectKind.VIDEO to VIDEO_COMPONENTS,
            SceneObjectKind.LIGHT to LIGHT_COMPONENTS,
            SceneObjectKind.AUDIO to AUDIO_COMPONENTS,
            SceneObjectKind.PHYSICS to PHYSICS_COMPONENTS,
            SceneObjectKind.ANIMATION to ANIMATION_COMPONENTS,
            SceneObjectKind.PANEL to PANEL_COMPONENTS,
            SceneObjectKind.MODEL to MODEL_COMPONENTS,
        )

    /**
     * 按组件的**简单类名集合**判一个实体属于哪一类。
     *
     * @param componentNames 该实体挂着的全部组件的 `javaClass.simpleName`
     * @return 命中的第一个类别；只有 `TransformComponent`（或什么都没有）时是 [SceneObjectKind.NODE]，
     *   连变换都没有时是 [SceneObjectKind.OTHER]
     */
    fun classify(componentNames: Set<String>): SceneObjectKind {
        for ((kind, names) in ORDER) {
            if (componentNames.any { it in names }) return kind
        }
        return if (componentNames.isEmpty() || componentNames.all { it == "TransformComponent" }) {
            SceneObjectKind.NODE
        } else {
            SceneObjectKind.OTHER
        }
    }

    /**
     * 把采样聚合成一份快照。
     *
     * @param rootCount 容器根实体数（只用于表头，便于发现"递归漏了"）
     * @param samples 全部实体采样
     * @param eyeM 眼位（米，Stage 坐标）：方位 / 仰角 / 最近距离都以它为中心
     * @return 快照；空类别不出现在 [SceneObjectSnapshot.buckets] 里
     */
    fun snapshot(rootCount: Int, samples: List<SceneObjectSample>, eyeM: Vec3): SceneObjectSnapshot {
        val buckets =
            SceneObjectKind.entries
                .mapNotNull { kind ->
                    val group = samples.filter { it.kind == kind }
                    if (group.isEmpty()) return@mapNotNull null
                    bucketOf(kind, group, eyeM)
                }
        return SceneObjectSnapshot(
            rootCount = rootCount,
            totalCount = samples.size,
            eyeM = eyeM,
            buckets = buckets,
        )
    }

    /**
     * 单类聚合（[snapshot] 的内部步骤，也单独暴露给单测）。
     *
     * @param kind 类别
     * @param group 该类实体的采样（必须非空）
     * @param eyeM 眼位（米，Stage 坐标）
     */
    fun bucketOf(kind: SceneObjectKind, group: List<SceneObjectSample>, eyeM: Vec3): SceneObjectBucket {
        var nearest: Float? = null
        var sectorMask = 0
        var minElevation: Float? = null
        var maxElevation: Float? = null
        for (sample in group) {
            val position = sample.positionM ?: continue
            val dx = position.x - eyeM.x
            val dy = position.y - eyeM.y
            val dz = position.z - eyeM.z
            val horizontal = sqrt((dx * dx + dz * dz).toDouble())
            val distance = sqrt((dx * dx + dy * dy + dz * dz).toDouble()).toFloat()
            if (nearest == null || distance < nearest) nearest = distance
            // 方位：0° = 正前方（Stage −Z），+90° = 右手（Stage +X）。与项目的其它读数同一条约定。
            val azimuthDegrees = Math.toDegrees(atan2(dx.toDouble(), -dz.toDouble())).toFloat()
            val sector = (((azimuthDegrees + 180f) / (360f / AZIMUTH_SECTORS)).toInt())
                .coerceIn(0, AZIMUTH_SECTORS - 1)
            sectorMask = sectorMask or (1 shl sector)
            val elevationDegrees =
                if (horizontal < 1e-6) {
                    // 正上方 / 正下方：水平分量为 0 时 atan2 仍可用，用符号定 ±90°
                    if (dy >= 0f) 90f else -90f
                } else {
                    Math.toDegrees(asin((dy / sqrt((dx * dx + dy * dy + dz * dz).toDouble())).coerceIn(-1.0, 1.0)))
                        .toFloat()
                }
            if (minElevation == null || elevationDegrees < minElevation) minElevation = elevationDegrees
            if (maxElevation == null || elevationDegrees > maxElevation) maxElevation = elevationDegrees
        }
        return SceneObjectBucket(
            kind = kind,
            count = group.size,
            visibleCount = group.count { it.visible },
            nearestDistanceM = nearest,
            azimuthSectorMask = sectorMask,
            elevationMinDeg = minElevation,
            elevationMaxDeg = maxElevation,
            topNames = topNames(group),
        )
    }

    /**
     * 该类里出现次数最多的名字。
     *
     * 排序是**全序**（次数降序，同次数按名字字典序）：探针读数要能拿去做 A/B 对比，
     * 顺序随哈希变化会让两次读数逐字不同、看着像"场景变了"。
     *
     * @param group 同类实体采样
     */
    fun topNames(group: List<SceneObjectSample>): List<Pair<String, Int>> =
        group
            .groupingBy { if (it.name.isBlank()) UNNAMED else it.name }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(TOP_NAME_COUNT)
            .map { it.key to it.value }

    /**
     * 多行读数（`scene objects` 的回执）。
     *
     * 表头给总数与眼位；每行一类：数量 / 可见 / 最近距离 / 方位扇 / 仰角范围 / 名字。
     * 末尾列出**当前场景里一个都没有**的类别 —— 读"天空没有云"这类问题时，
     * 是在"有粒子但看不见"还是"根本没有粒子实体"之间做区分，全靠这一行。
     *
     * @param snapshot 快照
     * @return 可直接回给调试请求的多行文本
     */
    fun describe(snapshot: SceneObjectSnapshot): String = buildString {
        append("SCENE 物体 · 根=").append(snapshot.rootCount)
        append(" 合计=").append(snapshot.totalCount)
        append(" 类=").append(snapshot.buckets.size)
        append(" · 眼位=(")
        append("%.2f, %.2f, %.2f".format(java.util.Locale.US, snapshot.eyeM.x, snapshot.eyeM.y, snapshot.eyeM.z))
        append(")m")
        if (snapshot.buckets.isEmpty()) {
            append("\n  场景里还没有任何实体")
        }
        for (bucket in snapshot.buckets) {
            append("\n  ").append(describeBucket(bucket))
        }
        val absent = snapshot.absentKinds
        if (absent.isNotEmpty()) {
            append("\n  未出现: ").append(absent.joinToString(" / ") { it.label })
        }
    }

    /**
     * 单类的一行读数（[describe] 与周期日志共用同一份措辞）。
     *
     * @param bucket 单类汇总
     */
    fun describeBucket(bucket: SceneObjectBucket): String = buildString {
        append(bucket.kind.label)
        append(" n=").append(bucket.count)
        append(" 可见=").append(bucket.visibleCount)
        append(" 最近=").append(
            bucket.nearestDistanceM?.let { "%.2fm".format(java.util.Locale.US, it) } ?: "无位置",
        )
        append(" 方位=").append(sectorCount(bucket.azimuthSectorMask)).append("/").append(AZIMUTH_SECTORS).append(" 扇")
        val min = bucket.elevationMinDeg
        val max = bucket.elevationMaxDeg
        if (min != null && max != null) {
            append(" 仰角=")
            append("%+.0f°…%+.0f°".format(java.util.Locale.US, min, max))
        }
        if (bucket.topNames.isNotEmpty()) {
            append(" · 名字: ")
            append(bucket.topNames.joinToString(", ") { (name, count) -> "$name×$count" })
        }
    }

    /**
     * 周期日志的一行（`scene objects log on` 每次到期打印的那行）。
     *
     * 与 [describe] 的区别：**一行**、只写每类的数量与可见数，方便长时间抓日志后
     * 直接按时间轴比对"某一类什么时候消失了"。仍然只列已实例化的类别（空类别不打印）。
     *
     * @param snapshot 快照
     * @return 一行文本（不含换行）
     */
    fun logLine(snapshot: SceneObjectSnapshot): String =
        "SCENE-LOG · 根=${snapshot.rootCount} 合计=${snapshot.totalCount} · " +
            snapshot.buckets.joinToString(" | ") { bucket ->
                "${bucket.kind.label} ${bucket.count}/${bucket.visibleCount}" // 数量/可见
            }

    /**
     * 被占用的方位扇区个数。
     *
     * @param mask 扇区位掩码（bit i = 第 i 个扇区有实体）
     */
    fun sectorCount(mask: Int): Int = Integer.bitCount(mask)
}
