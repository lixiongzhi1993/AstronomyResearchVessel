package com.spacetraveler.tablet

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.spacetraveler.platform.quatFromTo

/**
 * 设置平板：一块贴在玩家右前方的实体板，上面挂平板的 Compose 界面。
 *
 * ## 界面的层级（2026-10-31 起）
 *
 * 主屏（应用图标网格）→ 舷窗概览 → 形状 / 边框 / 保存 / 列表 / 复制。
 * 装配在 [TabletShell]：这里只负责"把面板登记上去"，不认识任何具体页面。
 *
 * ## 挂载方式（实测来自 R2 探针，见 `TabletAttachmentProbe.kt`）
 *
 * 1. 面板内容只能在 `SpatialView` 的 `attachments` 作用域里声明；
 * 2. **必须挂在一个能渲染的模型实体下**：直接把面板实体 `addEntity` 进场景不显示，
 *    要 `backplate.addChild(panelEntity)` 再 `content.addRoomEntity(backplate)`；
 * 3. `attachments` 每次重组都会重新执行，平台按 key 覆盖旧面板 ——
 *    不要自己加"只登记一次"的保护，否则面板会在 1 s 后被销毁且不再重建。
 *
 * ## 位置
 *
 * 右前方 1.10 m、离地 1.25 m、正面朝玩家：抬眼就能读，又不挡住正前方视野
 * （正前方 −Z 处是舷窗，UI 放在那里会互相遮）；见 [TABLET_POSITION_M]。
 */

/** 面板 key：`attachments.entity(key)` 用它认领实体。 */
const val SETTINGS_TABLET_KEY = "PortholeSettingsTablet"

/**
 * 面板逻辑尺寸（dp）。
 *
 * 760 × 520 → 物理 **60.8 × 41.6 cm**（1 dp = 0.8 mm），比例 1.46:1。
 *
 * 为什么宽 760：面板已经贴着视场边缘（右侧只剩约 1.8°），**再宽就会被切掉**；
 * 而 640 dp 时每度只承载 24.4 dp，比 iPad 的 29.8 pt/° 稀 18%。
 * 760 dp 是"右手侧视场还能整块看见"的最宽值，多出来的 120 dp 用来补内容密度
 * （见 `TabletMetrics` 的注释：字号同时降到了 9–19 sp）。
 */
const val SETTINGS_TABLET_WIDTH_DP = 760
const val SETTINGS_TABLET_HEIGHT_DP = 520

/**
 * 在 `attachments` 作用域里登记设置平板。
 *
 * 传 [PortholeEditorHost] 而不是 `state`：`state` 会在房间扫描完成后才出现，
 * 若在登记时就把它的值取出来当参数，面板拿到的永远是那个过期值
 * （实测：面板一直停在"正在扫描房间"，日志里没有第二次组合）。
 * 在**内容 lambda 内部**读 `host.state` 才能让面板自己订阅到状态变化。
 *
 * @param host 编辑器组合根（内部持有 `State<PortholeEditorState?>`）
 */
fun AttachmentPanelBuilder.registerSettingsTablet(host: PortholeEditorHost) {
    AttachmentPanel(
        SETTINGS_TABLET_KEY,
        IntSize(SETTINGS_TABLET_WIDTH_DP, SETTINGS_TABLET_HEIGHT_DP),
        AttachmentPanelComponent.Alignment.CENTER,
    ) {
        // 面板被平台画出来的最小证据（模拟器的空间层不一定进 screencap，见知识库 C20）。
        // 导航日志由 `TabletShell` 自己打：那里才知道"现在在哪一页"。
        LaunchedEffect(Unit) {
            Log.i(TAG_SETTINGS_TABLET, "TABLET: 面板内容已组合")
        }
        // 面板的**物理尺寸**只能在这里问平台：`AttachmentPanel` 的尺寸单位是 dp，
        // 而 dp → 米 的换算由平台通过 `LocalPhysicalLengthConverter` 提供（SDK 未公开系数）。
        // 背板（边框）要贴合屏幕就必须用这个数，写死任何一个系数都是猜。
        val lengthConverter = LocalPhysicalLengthConverter.current
        LaunchedEffect(lengthConverter) {
            if (lengthConverter == null) {
                Log.w(TAG_SETTINGS_TABLET, "TABLET: 没有 PhysicalLengthConverter，量不出屏幕物理尺寸")
                return@LaunchedEffect
            }
            val widthM = lengthConverter.dpToLength(SETTINGS_TABLET_WIDTH_DP.dp, LengthUnit.Meters)
            val heightM = lengthConverter.dpToLength(SETTINGS_TABLET_HEIGHT_DP.dp, LengthUnit.Meters)
            Log.i(
                TAG_SETTINGS_TABLET,
                "TABLET: 屏幕物理尺寸 ${widthM * 100f} x ${heightM * 100f} cm " +
                    "（${SETTINGS_TABLET_WIDTH_DP}x$SETTINGS_TABLET_HEIGHT_DP dp）",
            )
        }
        // 字号档位来自玩家设置（只影响 sp，不改 dp）：面板被平台重建时值也不能丢，
        // 所以读的是宿主上的设置对象，而不是 Compose 的 remember。
        TabletPanelDensity(fontScale = host.textScaleSettings.fontScale) { TabletShell(host) }
    }
}

/**
 * 把面板实体绑到实体板上并加进场景。
 *
 * 返回背板实体（后续要移动平板就搬它），面板实体作为它的子节点。
 *
 * ## 壳体是 GLB，不是盒体（2026-11-08 起）
 *
 * 走 [Entity.loadSuspend] 加载 `assets/tablet/tablet_shell.glb`：银色金属机身 + 0.6 mm 边棱倒角
 * + 背面葡萄徽记。尺寸与这里的 `BACKPLATE_SIZE_M` 逐项一致（都是 0.624 × 0.432 × 0.012 m），
 * 所以**不缩放**模型，直接按真实米数挂上。
 *
 * 模型由调用方**提前**用 [loadTabletShellAsync] 加载好再传进来（见该函数：同步加载实测卡
 * 主线程 971 ms，不可接受）。传 `null` 表示加载失败，这里降级成盒体背板
 * （[createBoxBackplate]）——面板必须挂在一个能渲染的模型实体下才画得出来。
 *
 * @param content 场景内容容器
 * @param panelEntity `attachments.entity(SETTINGS_TABLET_KEY)` 取回的实体；
 *   `null` 说明 key 没对上或调用时序太早
 * @param shell 已加载好的壳体实体；`null` = 加载失败，走盒体降级
 * @return 建成的背板实体；失败返回 null
 */
fun attachSettingsTablet(
    content: SpatialViewContent,
    panelEntity: Entity?,
    shell: Entity?,
): Entity? {
    if (panelEntity == null) {
        Log.w(TAG_SETTINGS_TABLET, "TABLET: 面板实体为空，设置平板没有绑上（key 或时序不对）")
        return null
    }
    val backplate = shell ?: createBoxBackplate() ?: return null
    // GLB 与盒体的**世界尺寸不一样**：平台把 `Entity.load` 出来的 glTF 按约 2 倍渲染
    // （2026-11-08 模拟器实测：同一块 0.624 m 宽的板，盒体与 0.608 m 的 Compose 面板等大，
    // GLB 却是它的 1.95 倍）。所以壳体要缩 [SHELL_GLB_RENDER_SCALE] 才是 0.624 m；
    // 盒体本来就是按真实米数建的，不缩。
    val shellScale = if (shell == null) 1f else SHELL_GLB_RENDER_SCALE
    return runCatching {
            backplate.setName("SettingsTablet")
            backplate.components[TransformComponent::class.java]?.apply {
                setPosition(TABLET_POSITION_M)
                // 朝向：SDK 里 `Vector3.FORWARD` 是 **(0, 0, +1)**（反编译 `Vector3.<clinit>` 确认），
                // 所以 `quatFromTo(FORWARD, TABLET_FACING)` 把壳体的**局部 +Z 转向玩家**。
                // 壳体的正面（金属面 + Compose 面板）也在 +Z —— 实测：放到 −Z 一侧时，
                // 玩家看到的是背面，界面是**镜像**的（文字反着），而且只有绕到板子后面才看得见。
                setQuaternion(quatFromTo(Vector3.FORWARD, TABLET_FACING))
                setScaleVector(Vector3(shellScale, shellScale, shellScale))
            }
            // 面板必须贴在壳体**朝玩家那一侧之外**（局部 +Z）：
            // 放在板心会被 12 mm 厚的机身挡住（表现是"只有一块金属板"），
            // 放到 −Z 一侧则会在板子背面露出一张镜像界面。两种错法都实测踩过。
            //
            // 面板是壳体的子节点，会**继承**壳体的缩放（实测：壳体缩到 0.5 时面板也只剩一半）。
            // 面板的物理尺寸由平台按 1 dp = 0.8 mm 定死（60.8 × 41.6 cm），不能跟着缩，
            // 所以这里乘 [1 / shellScale] 抵消回去，并把局部 z 偏移同样放大，
            // 保证面板在**世界坐标**里仍然浮出正面 1 mm。
            panelEntity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 0f, PANEL_SURFACE_OFFSET_M / shellScale))
                setScaleVector(Vector3(1f / shellScale, 1f / shellScale, 1f / shellScale))
            }
            backplate.addChild(panelEntity)
            logPanelTransform(panelEntity, "挂上时")

            // 让射线能打到平板（面板自己的窗口已经在接管点击，这里只是给它一个可命中的体积）。
            // 传半尺寸：`MeshResource.createBox` 的约定已标定是半尺寸，
            // `ShapeResource.createBox` 未单独标定，但退一步"偏小"只会少命中、不会挡住别的东西。
            // 再乘 [shellScale] 抵消实体的缩放，让命中体在世界坐标里仍是 0.624 × 0.432 × 0.012 m。
            runCatching {
                backplate.components.set(
                    CollisionComponent(
                        collisionShape = listOf(
                            ShapeResource.createBox(BACKPLATE_SIZE_M * 0.5f * shellScale),
                        ),
                        physicsMaterial = PhysicsMaterialResource(),
                    ),
                )
                backplate.components.set(InteractableComponent())
            }

            content.addRoomEntity(backplate)
            Log.i(TAG_SETTINGS_TABLET, "TABLET: 设置平板已挂上 at ${TABLET_POSITION_M}")
            backplate
        }
        .onFailure {
            Log.w(TAG_SETTINGS_TABLET, "TABLET: 设置平板创建失败 -> ${it.message}")
        }
        .getOrNull()
}

/**
 * 异步加载平板壳体 GLB。
 *
 * ## 为什么必须异步（实测：同步加载卡主线程 971 ms）
 *
 * 2026-11-08 第一次接入时用的是**同步**的 `Entity.load`，模拟器 6.1.9 实测
 * `TABLET: 壳体模型已加载（耗时 971.5 ms）`——接近一整秒的主线程停顿，
 * 比"面板挂载时序"那点风险贵得多。平台提供的 `loadSuspend` 会切走再回来，
 * 调用方只要在主线程协程里 await 即可，不必自己管线程（与 `loadShipAnchorModel` 同一条路径）。
 *
 * 代价是**加载完成前面板不能挂**：面板必须挂在可渲染实体下，而壳体就是那个实体。
 * 调用方（`PortholeEditorHost`）因此先加载、后挂载，加载失败才降级成盒体。
 *
 * @return 建好的实体（**尚未**加进场景、**尚未**摆位）；失败返回 null
 */
suspend fun loadTabletShellAsync(): Entity? {
    val startedAtNanos = System.nanoTime()
    return runCatching { Entity.loadSuspend(TABLET_SHELL_ASSET) }
        .onSuccess {
            val costMs = (System.nanoTime() - startedAtNanos) / 1_000_000.0
            Log.i(TAG_SETTINGS_TABLET, "TABLET: 壳体模型已加载（耗时 ${"%.1f".format(costMs)} ms）")
        }
        .onFailure { error ->
            Log.w(
                TAG_SETTINGS_TABLET,
                "TABLET: 壳体模型加载失败，降级为盒体背板 -> ${error.message}",
            )
        }
        .getOrNull()
}

/**
 * 盒体背板（降级路径）。
 *
 * GLB 加载失败时用它兜底：面板**必须**挂在一个能渲染的模型实体下才画得出来，
 * 所以这条路径不能用"什么都不建"来表达失败。
 */
private fun createBoxBackplate(): ModelEntity? =
    runCatching {
            ModelEntity(
                    // `MeshResource.createBox` 的第一参数是**半尺寸**（实测：传全尺寸时，
                    // 背板在画面里是屏幕的 2.1 倍宽，屏占比只剩 ~20%，
                    // 表现就是"平板四周一圈巨大的金属边"）。
                    mesh = MeshResource.createBox(BACKPLATE_SIZE_M * 0.5f, BACKPLATE_CORNER_RADIUS_M),
                    material = createBackplateMaterial(),
                )
        }
        .onFailure { Log.w(TAG_SETTINGS_TABLET, "TABLET: 盒体背板也建不出来 -> ${it.message}") }
        .getOrNull()

/**
 * 打一条面板变换日志：位置 / 缩放 / 朝向。
 *
 * 为什么需要：面板的**物理尺寸**由平台按 dp 换算，SDK 没有公开换算系数。
 * 如果平台用"单位四边形 + scale"表达尺寸，这里的 scale 就是米；
 * 恒为 1 则说明尺寸不在 `TransformComponent` 上（那就只能靠量屏幕反推）。
 */
private fun logPanelTransform(panel: Entity, whenLabel: String) {
    val transform = panel.components[TransformComponent::class.java] ?: return
    Log.i(
        TAG_SETTINGS_TABLET,
        "TABLET: 面板变换（$whenLabel）pos=${transform.position} " +
            "scale=${transform.scaleVector}",
    )
}

/**
 * 背板材质：深灰磨砂金属。
 *
 * PBR 建不出来时降级为 Unlit 深灰 —— 背板**必须**能渲染，因为面板要靠它才画得出来。
 */
private fun createBackplateMaterial(): Material =
    runCatching {
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.12f, 0.13f, 0.16f, 1f))
                setMetallic(0.6f)
                setRoughness(0.5f)
            }
        }
        .getOrElse {
            Log.w(TAG_SETTINGS_TABLET, "TABLET: PBR 背板不可用，降级为 Unlit -> ${it.message}")
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.12f, 0.13f, 0.16f, 1f))
                // 平台默认开映射会把 0.12 的深灰再压暗（实测 12/255 → 2/255，KB C56）
                setApplyToneMapping(false)
            }
        }

private const val TAG_SETTINGS_TABLET = "SpaceTraveler"

/**
 * 平板壳体模型在 APK assets 里的路径。
 *
 * 走 `asset://`（平台支持 `asset` / `file` 两种 scheme，见 `Entity.load(String)` 的分派）。
 * 模型是**程序化生成**的，来源与尺寸依据见 `app/src/main/assets/tablet/SOURCE.md`。
 *
 * ⚠️ 这个 GLB 的包围盒**必须**正好等于 [BACKPLATE_SIZE_M]：它按真实米数出图，
 * 代码里不缩放。改了面板 dp 尺寸或边框宽度就要重新生成模型。
 */
private const val TABLET_SHELL_ASSET = "asset://tablet/tablet_shell.glb"

/**
 * GLB 壳体的补偿缩放：平台把它按 glTF 尺寸的 **约 2 倍**渲染，乘这个系数才回到真实米数。
 *
 * ## 依据（2026-11-08 模拟器实测）
 *
 * | 对象 | 建法 | 屏上宽度 | 换算 |
 * | --- | --- | --- | --- |
 * | 盒体背板 | `MeshResource.createBox(0.312)`（= 0.624 m） | 与 Compose 面板等大 | 0.624 m ✓ |
 * | Compose 面板 | 平台按 1 dp = 0.8 mm 定尺寸 | 895 px | 0.608 m ✓ |
 * | 同一块 GLB | glTF 包围盒 0.624 m | **1780 px** | ≈ 1.22 m ✗ |
 *
 * 盒子与面板互相印证，所以漂的是 `Entity.load` 这条路：同一份 0.624 m 的几何，
 * 加载出来比盒体大 1.95 倍。取 0.5 补偿（实测 0.5 时壳体与面板同为 895 px）。
 *
 * ⚠️ 面板是壳体的子节点，会继承这个缩放 —— 见 `attachSettingsTablet` 里对面板的反向缩放。
 * 换 SDK 版本或换加载路径时要重新量一遍：这个系数是**环境事实**，不是设计值。
 *
 * 未核实的边界：只在本项目这一份 GLB 上量过；`starship/shipfly.glb` 是否同样被放大
 * 还没验（若同样放大，锚点模型的 9.5 cm 实际会是 19 cm）。
 */
private const val SHELL_GLB_RENDER_SCALE = 0.5f

/**
 * 背板尺寸（米，宽 × 高 × 厚）。
 *
 * 由**实测的 dp → 米换算**加一圈边框算出来，不靠猜：
 * - 平台换算：**1 dp = 0.8 mm**（`LocalPhysicalLengthConverter` 量到 640 dp = 51.199997 cm，
 *   2026-10-31，模拟器 6.1.9 日志 `TABLET: 屏幕物理尺寸 51.199997 × 41.6 cm`）；
 * - 现在面板 760 × 520 dp → 屏幕 **60.8 × 41.6 cm**（宽了 120 dp，见 [SETTINGS_TABLET_WIDTH_DP]）；
 * - 边框：每边 8 mm，屏占比 ≈ 96.9%。再窄会看到屏幕边缘的抗锯齿和背板侧边；
 *   再宽就是"黑边显示器"。
 *
 * 这个值同时是**碰撞盒**与**校验基准**：`assets/tablet/tablet_shell.glb` 的包围盒
 * 必须正好是它（`tools/tablet/build_tablet_shell.py` 按同一组常数出图）。
 *
 * ⚠️ 盒体降级路径里传给 `MeshResource.createBox` 时必须乘 0.5（该 API 收半尺寸）。
 *
 * 改面板 dp 尺寸时这几个数必须一起改，否则屏幕会跑出边框或缩在中间。
 */
private val BACKPLATE_SIZE_M =
    Vector3(
        SCREEN_WIDTH_M + 2f * BEZEL_WIDTH_M,
        SCREEN_HEIGHT_M + 2f * BEZEL_WIDTH_M,
        BACKPLATE_THICKNESS_M,
    )

/** 平台的面板换算系数：1 dp = 0.8 mm。由 `LocalPhysicalLengthConverter` 实测得出。 */
private const val DP_TO_METERS = 0.0008f

/**
 * 屏幕物理宽度（米）：760 dp × 0.8 mm/dp = 60.8 cm（见 [BACKPLATE_SIZE_M]）。
 *
 * `internal` 是因为 [TabletPanelSurface] 的命中判定要同一个数：
 * 平台面板的指针让位判据与这里的尺寸必须一起改，不能各写一份。
 */
internal const val SCREEN_WIDTH_M = SETTINGS_TABLET_WIDTH_DP * DP_TO_METERS

/**
 * 屏幕物理高度（米）：520 dp × 0.8 mm/dp = 41.6 cm（实测，见 [BACKPLATE_SIZE_M]）。
 *
 * 可见性同 [SCREEN_WIDTH_M]。
 */
internal const val SCREEN_HEIGHT_M = SETTINGS_TABLET_HEIGHT_DP * DP_TO_METERS

/** 屏幕四周的金属边框宽度（米）：8 mm，窄边框（屏占比 ≈ 96.9%）。 */
private const val BEZEL_WIDTH_M = 0.008f

/** 背板厚度（米）：12 mm。薄于 1 cm 在侧视时会出现"纸片感"。 */
private const val BACKPLATE_THICKNESS_M = 0.012f

/** 背板圆角半径（米）：8 mm，小圆角，看起来像设备边框。 */
private const val BACKPLATE_CORNER_RADIUS_M = 0.008f

/**
 * 面板与背板表面之间的缝隙（米）。
 *
 * 1 mm：刚好躲开深度测试的共面抖动（再小会被背板表面"吃掉"一部分像素、
 * 表现为面板边缘闪烁），又小到看不出来面板是浮着的。
 *
 * **与毫米档的"薄壳让位"无关**：那是行星地表（眼距几十米、量子毫米级）的规则，
 * 由 `MillimeterTier.placementFor` 统一给；这里是 Room 容器内装置（眼距 ≤ 2.5 m、量子 < 1 µm），
 * 数值碰巧相同但深度预算差三个数量级。见 `docs/design/millimeter-tier.md` §4.4。
 */
private const val PANEL_SURFACE_CLEARANCE_M = 0.001f

/**
 * 面板在背板局部坐标里的前向偏移（米）：局部 **+Z**（也就是玩家这一侧）。
 *
 * 机身厚 1.2 cm，正面平面在 z ≈ +0.0059 m（徽记贴片占掉了 0.15 mm，见
 * `tools/tablet/build_tablet_shell.py` 的 `BODY_THICKNESS_M`）；面板若留在板心（z = 0）
 * 就会被机身整个挡住（表现：只有一块金属板）。取 6 mm + 1 mm：刚好浮出正面，又看不出
 * "飘在板子外面"。
 *
 * 符号必须是**正**的。取负会把面板放到板子背面，玩家从正面看不见，
 * 绕到后面看到的还是**镜像**界面（实测踩过）。
 */
private const val PANEL_SURFACE_OFFSET_M = BACKPLATE_THICKNESS_M / 2f + PANEL_SURFACE_CLEARANCE_M

/**
 * 平板刚创建时的位置（米，Stage 坐标：原点在玩家脚下、Y 向上、−Z 为正前方）。
 *
 * **只在"还没拿到头姿"的那一刻生效**（`HmdPoseSource` 首帧之前，或平台不给头姿）。
 * 真正的位置由 `PortholeEditorHost` 在实体挂上后按玩家当前视角重摆
 * （`tabletPoseNearViewer`，见 `tablet/TabletPlacement.kt`），所以这里的数只要
 * 和那条规则的默认值一致，玩家就看不出"先闪一下再跳"。
 *
 * 三个数都跟着 `tabletPoseNearViewer` 的默认参数走：
 * - `−0.75 m`：头前 0.75 m。面板 60.8 cm 宽在这个距离上张角 44°，
 *   模拟器 ±32.5° 的水平视场能整块放下，不用转头就能读全屏；
 * - `1.52 m`：站立眼高 1.6 m 下移 8 cm，略低于视线，抬眼与读屏互不遮挡；
 * - `x = 0`：**正前方居中**。2026-11-01 之前是"右前方 0.30 m"（避让舷窗），
 *   玩家反馈"平板应该出现在当前视角前方"，所以改成居中：召唤出来的东西在眼前，
 *   而不是在余光里。
 */
private val TABLET_POSITION_M = Vector3(0f, 1.52f, -0.75f)

/**
 * "平板 → 玩家"的方向（单位向量，Stage 坐标；只取水平分量，避免板子仰起来）。
 *
 * `quatFromTo(Vector3.FORWARD, TABLET_FACING)` 会把背板的**局部 +Z** 转到这个方向；
 * 面板的正面同样是 +Z，所以正反都对齐——板子的正面（也就是界面）朝向玩家。
 *
 * 正前方居中的摆位下这个向量就是 `+Z`（`Vector3.FORWARD` 本身），
 * 即默认不旋转：`quatFromTo` 走"已经同向"分支，直接给单位四元数。
 *
 * ⚠️ 不要再"凭直觉"把这个向量取反：取反后界面会朝到板子背面，
 * 表现是"必须绕到平板后面才看得见，而且文字是镜像的"（2026-10-31 连续踩过两次）。
 */
private val TABLET_FACING = Vector3(0f, 0f, 1f)
