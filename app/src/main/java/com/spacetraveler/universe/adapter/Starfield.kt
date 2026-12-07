package com.spacetraveler.universe.adapter

import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PrimitiveSphereTopology
import com.pico.spatial.core.ecs.resource.SphereOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.universe.STAR_MAP_HEIGHT_PX
import com.spacetraveler.universe.STAR_MAP_WIDTH_PX
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.createStarMapFromCatalog

/**
 * 星空球的构造参数。
 *
 * @param radiusM 球半径（米）。玩家站在这颗球**内部**看它的内壁
 * @param hint 仅用于日志 / 调试的可读说明，不参与计算
 */
data class StarfieldSpec(
    val radiusM: Float = DEFAULT_SKY_RADIUS_M,
    val hint: String = "catalog",
)

/**
 * 默认球半径（米）。
 *
 * **不能随便放大**：玩家站在球心，球面上每一点离相机都正好等于半径。
 * 一旦半径超过相机的远裁剪面，整颗球会被整体裁掉（不是"远处被裁"，是**全看不见**）。
 * 房间尺度的取景半径在 1–2 m 量级，6 m 既保证站在房间任何角落都在球内，
 * 也留了远裁剪面的余量。要放大必须先实测远裁剪面（见 V9）。
 */
const val DEFAULT_SKY_RADIUS_M: Float = 6f

/**
 * 建一颗**内壁贴星空**的球。
 *
 * 关键点（每一条都踩过坑，见 ADR-0004）：
 *
 * 1. **不需要自建内翻网格**：`MeshResource.createSphere` 生成的是外向球，
 *    用 `MaterialCullingMode.FRONT`（剔除正面）就能看到内壁。
 * 2. **不需要 `.bundle`**：`UnlitMaterial` + `TextureResource.create(Bitmap)` 全代码可控。
 * 3. **混合模式决定它是"浮在房间里"还是"背景"**：
 *    - `TRANSPARENT`：房间仍然可见，星星像浮在空中。**必须**配合背景全透明的贴图，
 *      否则会把玩家关进黑球（ADR-0004 §4.1）。
 *    - `OPAQUE`：贴图的透明区渲染成黑色 → 得到「黑天 + 星点」的夜空，
 *      用于**房间已经不可见**的场合（沉浸度高、或 `StageStyle.Full`）。
 *      不透明比半透明便宜得多，**没有混合开销**（实测差异见 `universe-visuals.md` §6.2）。
 * 4. **不写深度**（`depthWrite = false`）：星空球永远在最远处，不该挡住舱内任何东西；
 *    但**保留深度测试**，这样离得近的实体（操作台、球体探针）仍然画在星星前面。
 * 5. **不参与色调映射**：星点是自发光，走 tonemap 会被压暗。
 *
 * @param blending 见上面第 3 条。默认半透明（房间可见的常态）
 * @param center 球心位置（米，Stage 坐标：原点在玩家脚下，Y 向上，Z 指向身后）。
 *   **注意**：这里给的是"球心在空间里的固定位置"，不是"跟着头走"。
 *   玩家在房间内移动会产生视差 —— 这正是待验的 V9，见 `universe-visuals.md` §6。
 * @param mesh 已经建好的球面网格（多扇窗共用一份时传入）；`null` = 自己建一份新的。
 *   **传进来的网格所有权仍在调用方**：本函数不关闭它。
 */
fun createStarfieldEntity(
    texture: TextureResource,
    spec: StarfieldSpec = StarfieldSpec(),
    blending: BlendingMode = BlendingMode.TRANSPARENT,
    center: Vector3 = Vector3(0f, 0f, 0f),
    material: UnlitMaterial = createStarfieldMaterial(texture, blending),
    mesh: MeshResource? = null,
): ModelEntity {
    // 球面网格是单扇窗最贵的一次原生创建（冷启动约 0.5 s，KB §7.4）。
    // 半径与拓扑在同一个场景里恒定，所以多扇窗可以**共用同一份** `MeshResource`
    // （实体各自持有自己的 Transform，`orbitRingMesh` / `coverMesh` 已是同一模式）。
    val sphere =
        mesh
            ?: MeshResource.createSphere(
                SphereOption(spec.radiusM).setTopology(PrimitiveSphereTopology.LATLON)
            )

    return ModelEntity(mesh = sphere, material = material).apply {
        setName("Starfield")
        components[TransformComponent::class.java]?.setPosition(center)
    }
}

/**
 * 单独给出材质，给"需要**运行期**改混合模式 / 不透明度"的调用方用
 * （`UnlitMaterial.setBlendingMode` / `setOpacity` 都是公开的）。
 *
 * 典型用法：调试用的星空穹顶 —— 半透明时看得见房间，拖到 100% 换成 `OPAQUE`，
 * 此时没有混合开销（见本文件顶部第 3 条）。
 */
fun createStarfieldMaterial(
    texture: TextureResource,
    blending: BlendingMode = BlendingMode.TRANSPARENT,
): UnlitMaterial =
    UnlitMaterial.create(blending).apply {
        // 唯一入口：贴图已在拆场时被关掉就**不绑**（此刻只留下原色，不崩进程）
        TextureBinding.bindBaseColor(this, texture, site = "星空穹顶材质")
        // 剔除正面 = 只画背面 = 从球内看见内壁
        setCullingMode(MaterialCullingMode.FRONT)
        setDepthWrite(false)
        setDepthTest(true)
        setApplyToneMapping(false)
        setOpacity(1f)
    }

/**
 * 只生成贴图，不建实体 —— 给「同一个星空要喂给多个 PortalWorld」的场合用。
 *
 * 多次调用 `TextureResource.create` 会重复占显存，所以调用方要**缓存**同一个
 * `TextureResource` 实例，不要每帧重建。
 *
 * @param catalog 真实星表；`null` 时用程序化降级星空（不是一片黑，但分布不真实）
 * @param includeStars 是否把星点烘进贴图。舷窗场景传 `false`，星点由几何 mesh 画
 * @param dumpToFile 非空时把生成的星图另存为 PNG（模拟器截图全黑，调试靠它）
 */
fun createStarMapTexture(
    catalog: StarCatalog?,
    widthPx: Int = STAR_MAP_WIDTH_PX,
    heightPx: Int = STAR_MAP_HEIGHT_PX,
    includeStars: Boolean = true,
    dumpToFile: java.io.File? = null,
): TextureResource {
    val bitmap =
        createStarMapFromCatalog(
            catalog = catalog,
            widthPx = widthPx,
            heightPx = heightPx,
            includeStars = includeStars,
            dumpToFile = dumpToFile,
        )
    // 不 recycle：贴图上传时机由 SDK 决定，提前回收 Bitmap 有概率上传到已释放的像素
    return TextureResource.create(bitmap)
}
