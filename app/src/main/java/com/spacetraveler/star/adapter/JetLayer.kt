package com.spacetraveler.star.adapter

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.compact.CompactStructure
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.rotateVector
import kotlin.math.sqrt

/**
 * 中子星的**两极射流层**：两个加法混合的网格实体（细亮的脊柱 + 六条柔软的羽丝）。
 *
 * ## 为什么单独一层、不塞进 `StarLayerEntities` 的两个实体
 *
 * 光球与日冕都是**正对眼睛的公告板**（法线 = 眼睛连线），射流是**有确定朝向的 3D 几何**
 * （沿磁轴）。两者的旋转来源不同：前者由视轴决定，后者由磁轴决定 —— 混在一个实体里
 * 会让"转头时射流跟着板面转"。
 *
 * ## 亮度不用 `isVisible`
 *
 * `ModelComponent.isVisible` 反复切换后存在"不再恢复绘制"的平台坑（KB 06 §5，
 * `AvatarGroundGlow` 有记录）。射流是加法混合，把基色写成 0 就等于不可见，
 * 而且随时能恢复 —— 所以 [setLevel] 只改材质基色。
 *
 * ## 两层的分工（2026-12-06 第七轮，照参照图重做）
 *
 * | 实体 | 网格 | 材质基色 | 读感 |
 * | --- | --- | --- | --- |
 * | 脊柱 | [com.spacetraveler.star.buildJetMesh] | `coreColor × level` | 一根白热、几乎笔直的针 |
 * | 羽 | [com.spacetraveler.star.buildJetPlumeMesh] | `coreColor × 0.18 × level` | 外面缠绕、末端化开的丝 |
 *
 * 两层**共用同一个 `level`**：贴脸淡出 / 离开系统隐藏都是整层一起，
 * 不允许出现"针没了但丝还在"的残影。
 *
 * ## 单位
 *
 * 网格以**星体半径**为单位，所以这里只需按光球渲染半径整体缩放；射流长度、
 * 羽的外扩随星体半径一起变（2026-12-06 起 144 倍长度、脊柱恒粗、羽末端 5.2 倍轴环）。
 *
 * @param parentWorld 天球根实体（与光球同一个父）：位置与光球在同一个坐标系
 */
class JetEntities(
    private val parentWorld: Entity,
    /** 射流脊柱（细亮管）实体。 */
    private val core: Entity,
    /** 射流羽（六条细丝的合并网格）实体。 */
    private val sheath: Entity,
    /** 脊柱的材质：每帧按亮度写基色。 */
    private val coreMaterial: UnlitMaterial,
    /** 羽的材质：同上，但基色更低。 */
    private val sheathMaterial: UnlitMaterial,
    /** 脊柱的基色（线性 RGB）；羽取同一色相的低亮度。 */
    private val coreColor: LinearRgb,
    /** 磁轴在**天球坐标**下的方向（单位向量）；Stage 方向每帧由天球姿态旋转得到。 */
    private var axisSky: Vector3,
) {

    /** 当前亮度系数（0–1）：由 `CompactStructure.jetLevel` 写入。 */
    private var level: Float = 0f

    /** 最近一次写入的光球半径（米）：日志 / 调试用，不参与渲染。 */
    var lastRadiusM: Double = 0.0
        private set

    /** 最近一次写入的射流轴向长度（米）：= 光球半径 × [CompactStructure.JET_OUTER_RADII]。 */
    var lastLengthM: Double = 0.0
        private set

    /**
     * 改磁轴（换系统 / 重摆天体时）。
     *
     * @param axis 新的磁轴方向（天球坐标，不必归一；退化值时保留旧轴）
     */
    fun setAxis(axis: Vector3) {
        val length = sqrt(axis.x * axis.x + axis.y * axis.y + axis.z * axis.z)
        if (!(length > 1e-6) || !length.isFinite()) return
        axisSky = Vector3(axis.x / length, axis.y / length, axis.z / length)
    }

    /**
     * 写位置 / 缩放 / 朝向。
     *
     * @param centerM 光球中心（天球根局部坐标，米）—— 与光球圆盘同一位置，
     *   否则射流根部会与本体分开
     * @param bodyRadiusM 光球渲染半径（米）：网格以星体半径为单位，直接当缩放
     * @param skyRotation 天球姿态；`null` = 天球坐标即 Stage 坐标
     */
    fun applyPlacement(centerM: DoubleVec3, bodyRadiusM: Double, skyRotation: Quat?) {
        val radius = bodyRadiusM.toFloat()
        if (!(radius > 0f) || !radius.isFinite() || !(bodyRadiusM > 0.0)) return
        lastRadiusM = bodyRadiusM
        lastLengthM = bodyRadiusM * CompactStructure.JET_OUTER_RADII
        val axisStage = if (skyRotation != null) rotateVector(skyRotation, axisSky) else axisSky
        val rotation = quatFromTo(JET_LOCAL_AXIS, axisStage)
        val center = Vector3(centerM.x.toFloat(), centerM.y.toFloat(), centerM.z.toFloat())
        val scale = Vector3(radius, radius, radius)
        listOf(core, sheath).forEach { entity ->
            entity.components[TransformComponent::class.java]?.apply {
                setPosition(center)
                setScaleVector(scale)
                setQuaternion(rotation)
            }
        }
    }

    /**
     * 写亮度。
     *
     * @param level 0 = 看不见（基色写成 0），1 = 满亮度
     */
    fun setLevel(level: Float) {
        val clamped = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
        if (clamped == this.level) return
        this.level = clamped
        coreMaterial.setBaseColor(
            Color4(
                coreColor.red * clamped,
                coreColor.green * clamped,
                coreColor.blue * clamped,
                1f,
            ),
        )
        val sheathRed = coreColor.red * SHEATH_COLOR_SHARE
        val sheathGreen = coreColor.green * SHEATH_COLOR_SHARE
        val sheathBlue = coreColor.blue * SHEATH_COLOR_SHARE
        sheathMaterial.setBaseColor(
            Color4(sheathRed * clamped, sheathGreen * clamped, sheathBlue * clamped, 1f),
        )
    }

    /** 当前亮度（日志 / 调试用）。 */
    fun currentLevel(): Float = level

    /**
     * 设置可见性（离开行星系时隐藏，不释放资源）。
     *
     * 与 [setLevel] 的分工：这里切的是实体可见性，用于"整个星体层都不在画面里"
     * （离开系统 / 切到别的天体）的场合；贴脸时把射流淡掉仍走 [setLevel]。
     *
     * @param visible `false` = 两层射流都不画
     */
    fun setVisible(visible: Boolean) {
        listOf(core, sheath).forEach { entity ->
            runCatching {
                entity.components[ModelComponent::class.java]?.isVisible = visible
            }
        }
    }

    /** 从父实体上摘掉并销毁两个实体（换系统时）。 */
    fun detach() {
        listOf(core, sheath).forEach { entity ->
            runCatching { parentWorld.removeChild(entity) }
            runCatching { entity.destroy() }
        }
    }

    companion object {

        /** 网格的局部轴向：`JetMesh` 沿 +Y 建。 */
        private val JET_LOCAL_AXIS: Vector3 = Vector3(0f, 1f, 0f)

        /**
         * 羽相对脊柱的亮度比例：0.18。
         *
         * 参照图里丝的面亮度只有脊柱的 1/4 左右（峰值 31–56 vs 242–249）。
         * 加法混合**只能加光**，所以"附近更暗"在这个管线里唯一能做到的形式就是：
         * **不要把周围点亮**。0.18 × 0.92 ≈ 0.17 的基色（约 16 级），两条丝重叠时
         * 约 0.34 —— 仍明显低于脊柱的饱和白，读成"半透明的丝"。
         *
         * **0.22 → 0.18**：丝从 1 条锥面变成 6 条细管后，同一条视线上经常叠 2–3 条，
         * 总加光反而比原来那层锥面更多；压到 0.18 才保住"脊柱最亮"的层次。
         * 再低（≤0.12）丝会消失，只剩下秃秃一根针。
         *
         * 迁移注：分支快照里这个常量残留了 0.34（那是"两条丝重叠后"的结果值，
         * 不是单条丝的基色比例）。这里按上面同一段推导取 0.18；
         * 观感需在模拟器上复核，若丝偏暗再往上调，一次只动这一个数。
         */
        private const val SHEATH_COLOR_SHARE = 0.18f

        /**
         * 建两层射流实体。
         *
         * 失败（网格被平台拒绝等）时返回 `null`，调用方保持"没有射流"的画面 ——
         * 不能因为射流建不出来就连本体也不画。
         *
         * @param world 天球根实体（与光球同一个父）—— 位置与光球在同一个坐标系
         * @param coreMesh 脊柱网格：以星体半径为单位，沿 +Y
         * @param sheathMesh 羽网格：同上，六条绕轴细丝的合并网格
         * @param axisSky 磁轴（天球坐标，单位向量）
         * @param coreColor 脊柱的基色（线性 RGB）
         * @return 射流层；网格建不出来时 `null`
         */
        fun attach(
            world: Entity,
            coreMesh: MeshResource,
            sheathMesh: MeshResource,
            axisSky: Vector3,
            coreColor: LinearRgb,
        ): JetEntities? =
            runCatching {
                val coreMaterial = createGlowMaterial(0f)
                val sheathMaterial = createGlowMaterial(0f)
                val core = ModelEntity(mesh = coreMesh, material = coreMaterial)
                    .apply { setName(JET_CORE_NAME) }
                val sheath = ModelEntity(mesh = sheathMesh, material = sheathMaterial)
                    .apply { setName(JET_SHEATH_NAME) }
                world.addChild(core)
                world.addChild(sheath)
                JetEntities(world, core, sheath, coreMaterial, sheathMaterial, coreColor, axisSky)
                    .apply { setLevel(0f) }
            }.getOrNull()
    }
}

/** 射流脊柱的实体名（出现在平台日志里）。 */
const val JET_CORE_NAME: String = "UniverseJetSpine"

/** 射流羽的实体名。 */
const val JET_SHEATH_NAME: String = "UniverseJetPlume"
