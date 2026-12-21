package com.spacetraveler.porthole

import com.spacetraveler.universe.BODY_SOLID_DRAW_STYLE
import com.spacetraveler.universe.adapter.BodyDiscSkin
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.CrossBandFade
import com.spacetraveler.skin.EarthSkin
import com.spacetraveler.planet.LandingVisualProfile
import android.util.Log
import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.universe.SKY_ADDITIVE_DRAW_STYLE
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyLayerDrawStyle
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.Vec3
import com.spacetraveler.warp.WarpRedshiftCurtain
import com.spacetraveler.surface.adapter.createSphereProxyResource
import com.spacetraveler.universe.adapter.sharedBodyDiscTexture
import com.spacetraveler.universe.adapter.sharedBodyImpostorTexture

/**
 * 行星球面代理网格缓存条目（跨窗共用 GPU 资源）。
 *
 * @param subdivision icosphere 细分级别（4 粗 / 5 细）
 * @param mesh [createSphereProxyResource] 产物
 * @param skinTexture P1 皮肤图集；`null` = 顶点色自带底色（旧路径）
 */
internal data class PlanetProxyMeshCache(
    val subdivision: Int,
    val mesh: MeshResource,
    val skinTexture: TextureResource? = null,
)

/**
 * 一颗行星球面代理的**跨带淡化状态**。
 *
 * 为什么把"斜坡"和"上次写进材质的 alpha"放一起：两者必须成对维护 ——
 * 只留斜坡就会每帧都写一次平台材质（IPC 成本），只留 alpha 就没有斜坡。
 *
 * @property fade 透明度斜坡（纯逻辑，见 [com.spacetraveler.surface.CrossBandFade]）
 * @property writtenAlpha 上一次真正写进材质的 alpha；`-1` = 还没写过（强制下一帧写）
 */
internal class ProxyFadeState {
    val fade = CrossBandFade()
    var writtenAlpha: Float = -1f
    /** 上一次打日志时斜坡的目标值（1 / 0）；用于"只在换向时打一行"，不每帧刷屏。 */
    var announcedTarget: Float = -1f
    /** 这一次斜坡是否已经打过"到达目标"的日志（每次换向重置）。 */
    var announcedSettled: Boolean = false
}

/**
 * 写材质的 alpha 阈值：1/255。
 *
 * 8 位色深分不出更小的差，而每次 `setOpacity` 都是一次平台写入 ——
 * 不设这个阈值，60 Hz 下每颗天体每秒白写 60 次。
 */
internal const val FADE_WRITE_EPSILON = 1f / 255f

/**
 * 天体层的"用哪套混合 + 哪张贴图"，由 `PortholeSpace.bodyLayerPresentation` 解析一次。
 *
 * @param style 绘制策略（正常是 [BODY_SOLID_DRAW_STYLE]；贴图建不出来时退化回 [SKY_ADDITIVE_DRAW_STYLE]）
 * @param texture 对应的贴图（实体圆面图集 / 加法圆面）
 */
internal data class BodyLayerPresentation(val style: SkyLayerDrawStyle, val texture: TextureResource)

/**
 * 解析天体层要用的策略与贴图，贴图创建失败时退化回加法圆面。
 *
 * 为什么要有这条退化路径：实体圆面贴图带真 alpha，而"几乎全透明的位图会被
 * `TextureResource.create` 拒绝（`INVALID_CONTENT`）"是实测过的坑
 * （见 `StarGlareTexture.kt`、KB C30）。这张图圆心有一块**完全 opaque** 的区域
 * （实体圆面半径占贴片半宽 `DISC_EDGE_RATIO ≈ 0.385`，核心占贴片面积约 9%），
 * 正常不会被拒；但天体层整层消失的代价太大（玩家会以为"前面没有天体"），
 * 所以宁可退化成半透明的旧观感，也不让实体建不出来。
 *
 * ## 地球皮肤在这里、且只在这里接进 T0
 *
 * `earthSkin` 是 `by lazy` 的（`DEBUG_EARTH_REAL_SKIN=false` 时返回 `null`、连 8 MB 资产都不读），
 * 而图集**只在第一次取用时烘焙一次**（理由见 `sharedBodyDiscTexture`）——
 * 所以这一行是"地球圆面到底有没有真实大洲"的唯一开关：
 * 皮肤在 ⇒ 图集右槽是真反照率，地球天体（`BodyDiscSkin.EARTH`）自动显示大洲；
 * 皮肤不在 ⇒ 右槽与左槽像素相同，观感回到改动前。
 *
 * @return 策略与贴图；**不会抛异常**
 */
internal fun resolveBodyLayerPresentation(earthSkin: EarthSkin?): BodyLayerPresentation =
    runCatching { BodyLayerPresentation(BODY_SOLID_DRAW_STYLE, sharedBodyDiscTexture(earthSkin)) }
        .getOrElse {
            Log.w(
                TAG_PORTHOLE_SPACE,
                "PORTHOLE-SPACE: 实体圆面贴图创建失败，天体层退化回加法圆面 -> ${it.message}",
            )
            BodyLayerPresentation(SKY_ADDITIVE_DRAW_STYLE, sharedBodyImpostorTexture())
        }

/**
 * 闪光壳不透明度的最小写入步长。
 *
 * 0.01：上升 / 下降沿本就在每帧变（0.12 s / 0.18 s 内 7–11 帧），不需要拦；
 * 要省的是「盖满等资产」那一段 —— 最长 1.5 s 里几十帧的不透明度都是 1.0，
 * 逐帧写材质纯属白花。1% 的变化在加法混合下不到 1 个 8 位灰阶，看不出来。
 */
internal const val COVER_OPACITY_STEP = 0.01f

/**
 * 深空亮度倍数的**变化阈值**。
 *
 * 0.01：剖面只有 1.0 与 1.6 两个值，差 0.6 远大于它；阈值只用来吃掉
 * "同一个值被重复请求"这种情况，避免每次进 / 出虚空都重建一遍 2068 个天体的顶点色。
 */
internal const val BRIGHTNESS_SCALE_STEP = 0.01f

/** 判"流向为零"的平方阈值：低于它按静止处理（静止时流向没有意义）。 */
internal const val FLOW_EPSILON = 1e-8f

/** 写星尘材质基色的最小变化量：加法混合下人眼分辨不出更小的差，而每次写都有 IPC 成本。 */
internal const val DUST_INTENSITY_STEP = 0.01f

/**
 * 写目的地占位**亮度**（材质基色）的最小变化量。
 *
 * 0.01：加法混合下 1% 的亮度差读不出来，而每次 `setBaseColor` 是一次跨进程写。
 * 与 [DUST_INTENSITY_STEP] 同源（同一张"亮度放基色"的做法）。
 */
internal const val IMPOSTOR_BRIGHTNESS_STEP = 0.01f

/**
 * 写目的地占位**半边**（实体缩放）的最小相对变化量。
 *
 * 0.005：光斑段半角从 0.5° 涨到 20.8°，逐帧相对变化约 2%–5%（远大于它），
 * 只要"角径几乎没动"的稳态帧不写。取更小会把稳态也变成逐帧写。
 */
internal const val IMPOSTOR_SCALE_STEP_RATIO = 0.005f

/** 目的地占位方向退化的判据（与团成员层一致）。 */
internal const val IMPOSTOR_MINIMUM_DIRECTION_LENGTH_SQUARED = 0.5f

/** 目的地占位实体名（调试读数 / 场景树里认得出）。 */
internal const val IMPOSTOR_ENTITY_NAME = "WarpApproachImpostor"

/** 红移 / 蓝移遮罩**前片**（蓝移）实体名（调试读数 / 场景树里认得出）。 */
internal const val REDSHIFT_CURTAIN_ENTITY_NAME = "WarpRedshiftCurtainFront"

/**
 * 红移 / 蓝移遮罩**后片**（红移）实体名。
 *
 * 两片是独立实体：上载按顶点线性计费且只能主线程（KB 06 §7.4.1），
 * 首建或回退时每帧只换一片，见 `PortholeSpace.showRedshiftCurtainHalf`。
 */
internal const val REDSHIFT_CURTAIN_REAR_ENTITY_NAME = "WarpRedshiftCurtainRear"

/** 图层建失败前几次逐条打日志（超过后按 [LAYER_FAILURE_SUMMARY_EVERY] 抽样）。 */
internal const val LAYER_FAILURE_VERBOSE_LIMIT = 3

/**
 * 一颗可走球面代理的天体（行星或卫星）在**本帧**的全部派生量。
 *
 * ## 为什么把派生量在这里就摊平
 *
 * 代理链只需要这五样，但行星与卫星的**取值路径不同**（卫星要用 `<系统>/moon/<名>`
 * 这条种子路径，而且恒无大气）。若把 `Planet` / `Moon` 直接传进代理函数，
 * 函数里就得写 `if (planet != null) … else …`，每加一类天体都会长出第三条分支。
 *
 * @property label 生产者给的天体名（`Planet.name` / `Moon.name`）。**它与 `SkyBody.label`
 *   不是同一个串**：生成行星系里 `SkyBody.label` 是显示代号（`…-b`），这里保留原始名，
 *   认领时走 `SkyBody.matchesBodyName`（有 `bodyId` 只认它，见 BUG-0117 / BUG-0180）。
 * @property centerAu 系内局部坐标的中心（AU，Float 精度足够：摆位误差 ≈ 1 像素）
 * @property radiusAu 最低带半径（AU，与逼停 / 刷回 / T2 地平线同一个数）
 * @property profile 降落视觉档（决定位移地形还是条带壳）
 * @property body 天体尺度（半径已对齐 `profile.surfaceRadiusM`，种子 / 大气从这里来）
 * @property surfaceKind 表面类别（条带壳时决定气巨暖色还是冰巨青蓝色板）
 */
internal class ProxyBodySource(
    val label: String,
    val centerAu: Vec3,
    val radiusAu: Double,
    val profile: LandingVisualProfile,
    val body: BodyScale,
    val surfaceKind: PlanetSurfaceKind,
)
