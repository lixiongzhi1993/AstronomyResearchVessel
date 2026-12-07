package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PrimitiveSphereTopology
import com.pico.spatial.core.ecs.resource.SphereOption
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.spacetraveler.universe.SKY_ADDITIVE_DRAW_STYLE

/**
 * 背景切换用的**闪光壳**：一层盖满整个窗外视野的加法球壳。
 *
 * ## 为什么是「球壳」而不是设计稿写的「窗面四边形」
 *
 * `sky-backdrop-and-approach.md` §1.3 写的是"一块贴在窗面平面上的四边形（略大于窗面）"。
 * 那个做法的前提是**知道窗面的形状、尺寸与朝向**；而本类住在 [`PortholeSpace`] 里，
 * 只拿得到窗心坐标，拿不到窗框几何（它归 `window/render` 的 `PortholeVisual` 管）。
 *
 * 换成球壳之后有两条额外好处：
 * 1. **与窗无关**：球壳中心在眼睛上、半径小于星空球，任何形状的窗、任何视角都被盖住；
 * 2. **不需要朝向**：球是对称的，不用每帧跟着头姿重算四元数（四边形必须跟，否则歪头就露边）。
 *
 * 代价是它同时盖住**窗内的一切**（星尘也在内）。这正是需要的：换背景时窗内**什么都不该看见**。
 *
 * ## 为什么一定是加法
 *
 * - 加法层永远排在不透明层之后 ⇒ 必然盖住银河带（不依赖排序，见 [SkyLayerDrawStyle]）；
 * - ADD 与顺序无关 ⇒ 与星点 / 星尘 / 天体同队列也不会排错；
 * - 不写深度 ⇒ 不会挡住任何东西（揭开后窗外立刻恢复）。
 *
 * ## 为什么半径比所有天空层都小（0.92 R）
 *
 * 严格说这不是"可见性"要求：星空层与星尘层全都 `depthWrite = false`，谁也挡不住谁，
 * 加法层无论远近都会被画上去。取 0.92 是为了**不依赖这一条**：
 *
 * - 比星点球（0.995 R）、深空球（0.992 R）、天体球（0.985 R）都近 ⇒ 若将来有人给某一层
 *   打开深度写，球壳也仍然在它前面，闪光不会被"局部吃掉"；
 * - 与星空球（1.0 R）留出 0.8 m 的间隔 ⇒ 不会出现"两个球面距离相等、排序由实现决定"
 *   那种只在某些启动顺序下才复现的问题（`SkyLayerDrawStyle` 文件头记的就是这类坑）。
 *
 * @param entity 球壳实体（已挂在某扇窗的天球根上）
 * @param material 该实体的材质（不透明度写在它上面，所以**每扇窗一份**）
 */
internal class SkyBackdropCover(
    val entity: ModelEntity,
    val material: UnlitMaterial,
) {

    /** 当前是否可见（避免把 0 不透明度的壳留在渲染队列里）。 */
    var isVisible: Boolean = false
        private set

    /**
     * 设置基色（加法壳：基色就是"加哪一个颜色的光"）。
     *
     * 背景切换用纯白（加法白 = 过曝一闪）；跃迁疾驰档用红移色（加法偏色 = 色层）。
     * 只在颜色真的变了才写材质 —— 色层每帧都在，写一次就够。
     *
     * @param red / green / blue 分量 `0..1`
     */
    fun setColor(red: Float, green: Float, blue: Float) {
        if (red == appliedRed && green == appliedGreen && blue == appliedBlue) return
        runCatching {
            material.setBaseColor(Color4(red, green, blue, 1f))
            appliedRed = red
            appliedGreen = green
            appliedBlue = blue
        }
            .onFailure {
                Log.w(TAG_SKY_COVER, "SKY-COVER: 设置基色失败 -> ${it.message}")
            }
    }

    private var appliedRed: Float = 1f
    private var appliedGreen: Float = 1f
    private var appliedBlue: Float = 1f

    /**
     * 设置不透明度。
     *
     * 0 时把实体设成不可见：加法层即使 opacity=0 也仍会被提交，
     * 一次额外的整屏半透明绘制在模拟器上是实打实的开销（本类只在切换的 0.3 s 内可见）。
     *
     * @param opacity 0–1；超出范围会被夹住
     */
    fun setOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0f, 1f)
        runCatching {
            material.setOpacity(clamped)
            val visible = clamped > COVER_VISIBLE_EPSILON
            if (visible != isVisible) {
                entity.components[ModelComponent::class.java]?.isVisible = visible
                isVisible = visible
            }
        }
            .onFailure {
                // 可见性 / 不透明度只影响观感，不该让换背景失败（与 `setEntityVisible` 同一条纪律）
                Log.w(TAG_SKY_COVER, "SKY-COVER: 设置不透明度失败 -> ${it.message}")
            }
    }
}

/**
 * 建一层闪光壳的**共享球网格**（所有窗共用一份）。
 *
 * 与 [`PortholeSpace`] 里星点 / 深空网格同一条纪律：几何在世界原点、半径固定，
 * 各窗只差实体位置，所以一份就够。`createSphere` 用 LATLON 拓扑，
 * 与星空球一致（不需要自建内翻网格，`FRONT` 剔除即可看到内壁）。
 *
 * @param radiusM 球半径（米），由 [skyCoverRadiusM] 给出
 * @return 球网格；建失败会抛出（调用方 `runCatching` 后降级为"没有闪光壳"）
 */
internal fun createSkyCoverMesh(radiusM: Float): MeshResource =
    MeshResource.createSphere(SphereOption(radiusM).setTopology(PrimitiveSphereTopology.LATLON))

/**
 * 建一个闪光壳实体（**每扇窗一个**，材质不能共用：不透明度是材质上的属性）。
 *
 * @param mesh 共享球网格（见 [createSkyCoverMesh]）
 * @return 球壳实体与它的材质；建失败会抛出（由调用方降级）
 */
internal fun createSkyCoverEntity(mesh: MeshResource): SkyBackdropCover {
    val material =
        // 混合方式写字面量而不读 [SKY_ADDITIVE_DRAW_STYLE]：那一份策略是"星点 / 晕圈 / 深空 /
        // 星尘"四层的，闪光壳的**唯一可选值**就是加法（不透明会把窗内一切盖成白板），
        // 所以这里不引入"读一个值再翻译"的分支，少一个能配错的地方。
        UnlitMaterial.create(BlendingMode.ADD).apply {
            // 白色基色 = 加法就是"加一份纯白"，不透明度直接读成过曝强度
            setBaseColor(Color4.WHITE)
            // 剔除正面 = 只画背面 = 从球内看见内壁（与 `createStarfieldMaterial` 同一条）
            setCullingMode(MaterialCullingMode.FRONT)
            setDepthWrite(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
            setDepthTest(true)
            // 自发光：走色调映射会被压暗，闪光就不"过曝"了
            setApplyToneMapping(false)
            setOpacity(0f)
        }
    val entity =
        ModelEntity(mesh = mesh, material = material).apply {
            setName("SkyBackdropCover")
            components[ModelComponent::class.java]?.isVisible = false
        }
    return SkyBackdropCover(entity = entity, material = material)
}

/**
 * 闪光壳半径占星空球半径的比例。
 *
 * 0.92 的理由（见 [SkyBackdropCover] 的文件头）：让它比**所有**天空层都靠内
 * （星点 0.995、深空 0.992、天体 0.985），并与 1.0 的星空球留出 0.8 m 余量
 * （10 m 半径时）—— 于是"谁挡住谁"与"距离并列时谁先画"两个问题都不存在。
 */
internal const val SKY_COVER_RADIUS_SHARE = 0.92f

/**
 * 球壳半径（米）。
 *
 * @param skyRadiusM 星空球半径（米）
 * @return 球壳半径（米）；`skyRadiusM` 非正时退回 1 m，保证不会建出零半径球
 */
internal fun skyCoverRadiusM(skyRadiusM: Float): Float =
    if (skyRadiusM > 0f && skyRadiusM.isFinite()) skyRadiusM * SKY_COVER_RADIUS_SHARE else 1f

/**
 * 不透明度小于这个值就当"不可见"。
 *
 * 0.002 ≈ 1/255 的 8 位量化步长：再小在画面上就是纯黑（加法加 0），
 * 提交它只是白花一次整屏绘制。
 */
private const val COVER_VISIBLE_EPSILON = 0.002f

private const val TAG_SKY_COVER = "SpaceTraveler"
