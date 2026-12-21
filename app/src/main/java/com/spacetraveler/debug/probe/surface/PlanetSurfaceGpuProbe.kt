package com.spacetraveler.debug.probe.surface

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.surface.adapter.PlanetSurfaceShaderSurface
import com.spacetraveler.surface.gpu.PlanetSurfaceRecipe
import com.spacetraveler.tablet.HmdPoseSource
import com.spacetraveler.tablet.HeadPose
import kotlin.math.abs

/**
 * **GPU 行星表面探针**：把 `planetSurface.glsl` 画出的行星表面摆到眼睛正前方，
 * 用来在模拟器上判"这条路径出图对不对"。
 *
 * ## 它回答的问题
 *
 * 1. 31 个端口（含 13 个 `float3`）在运行期真的写得进去吗（组合根写参数 → 画面变）；
 * 2. 光线基（`quadCenterRel / quadRight / quadUp`）与实际摆位一致吗
 *   （判据：行星圆盘居中、边缘在几何上应该出现的位置）；
 * 3. 高度场与 CPU 同源吗（`debugMode` = 1 的高度灰度与 Kotlin 侧日志对拍）；
 * 4. 画面像不像一颗行星（大陆 / 山脉 / 海洋 / 大气边缘）。
 *
 * ## 三个与既有探针相同的"必须这么写"
 *
 * - **位置取真实头姿**（[HmdPoseSource]），不写死坐标：Stage 原点在玩家脚下，
 *   写死 `y = 0` 会落到地板下、写死 1.6 m 又会被真实卧室的墙挡掉（KB C34 / 06 §4.0.4.1）。
 * - **每帧都调 [attach]**：`SpatialViewContent` 会被重建，实体挂在旧容器上就再也画不出来。
 * - **不用 `ModelComponent.isVisible` 轮播**：反复切之后平台不再恢复绘制（实测）。
 *
 * ## 三个预置（`surface gpu preset <near|far|gas>`）
 *
 * | 预置 | 看什么 | 参数 |
 * | --- | --- | --- |
 * | `near`（默认） | 近地曲壳带：山脉 / 海洋 / 云（T2 的主战场） | 高度 200 km、足迹 96 m、0.12 m 小窗 |
 * | `far` | 整颗行星：圆盘边缘 + 天空 + 光照 | 视距 3R、足迹 9 km、1.30 m 大窗 |
 * | `gas` | 气巨带纹 / 涡旋 / 临边昏暗 | 同 far，外观换成气巨 |
 *
 * ## 这里的观感结论不能当画质验收
 *
 * 预置里的足迹是**写死的常数**（96 m / 9 km），不是从真实窗面几何反算的。
 * 它只保证"落在 GPU 精度门槛之上"，用来判通道与算法；真实窗面的足迹由
 * `SurfaceViewRasterizer` 的像素尺寸决定，那条链路在 `PortholeSpace` 里。
 */
object PlanetSurfaceGpuProbe {

    /** logcat 过滤键：与项目其它日志同一个 tag，便于一次 grep。 */
    private const val TAG = "SpaceTraveler"

    /** 日志前缀（与 `SURFACE-GPU` 区分：那个是适配层自己的建件日志）。 */
    private const val LOG_PREFIX = "SURFACE-GPU-PROBE"

    /** 探针到眼睛的距离（米）。与 `SurfaceShaderProbe` 同一个值：够大能看清、又不贴脸。 */
    private const val QUAD_DISTANCE_M = 1.0f

    /** 探针用的天体种子（固定值：每次启动画同一颗星，截图才能前后对比）。 */
    private const val PROBE_SEED = 20261116L

    /** 探针天体的半径（米）：取地球，便于与 `SurfaceShaderProbe` 的读数对照。 */
    private const val EARTH_RADIUS_M = 6_371_000.0

    /** `near` 预置的眼高（米，相对球面）：200 km 已能看出地曲，又还没出大气层。 */
    private const val NEAR_ALTITUDE_M = 200_000.0

    /** `far` / `gas` 预置的视距（米）：3R 时行星全角约 39°，整颗进得了 1.3 m 大窗。 */
    private const val FAR_EYE_DISTANCE_M = EARTH_RADIUS_M * 3.0

    /**
     * `near` 预置的像素足迹（米）。
     *
     * 推导：T2 窗面实测约 144–320 像素宽；200 km 高度、144 像素宽时一像素覆盖约 96 m
     * 地表。这个数**必须 ≥ [PlanetSurfaceRecipe.GPU_MIN_FOOTPRINT_M]（64 m）**，
     * 否则着色器的 float32 在细频带采样坐标上没有小数位。
     */
    private const val NEAR_FOOTPRINT_M = 96.0

    /** `far` 预置的像素足迹（米）：3R 视距下 240 像素跨 2R，一像素约 9 km。 */
    private const val FAR_FOOTPRINT_M = 9_000.0

    /** 头姿来源（唯一读 `com.pico.spatial.tracking.*` 的地方在 [HmdPoseSource] 内部）。 */
    private val headPoseSource = HmdPoseSource()

    /** 窗面适配层（建件 / 参数 / 摆位都在它里面）；`null` = 还没建或建不出来。 */
    private var surface: PlanetSurfaceShaderSurface? = null

    /** DEM 贴图来源（由 `attach` 传进来）；`null` = 不绑，材质用 `.usda` 里的灰带占位图。 */
    private var demTexture: (() -> com.pico.spatial.core.ecs.resource.TextureResource?)? = null

    /** 真实反照率贴图来源（P2-B4，同理由 `attach` 传进来）；`null` = 不绑。 */
    private var albedoTex: (() -> com.pico.spatial.core.ecs.resource.TextureResource?)? = null

    /** 当前挂着的容器；换了就说明旧实体已经不在画面上，必须重挂。 */
    private var attachedContent: SpatialViewContent? = null

    /** 当前预置。 */
    private var preset = Preset.NEAR

    /** 当前调试档（0 = 正常画面）。 */
    private var debugMode = 0f

    /** 当前是否显示。藏起来只是挪位置，不释放资源。 */
    private var visible = true

    /** 探针的太阳方向（天体坐标系，单位）：抬高约 30°，让受光面与背光面都进画面。 */
    private val sunDirectionBody = DoubleVec3(-0.35, 0.52, -0.78).normalized()

    /** 三个预置：决定视距、足迹与外观。 */
    enum class Preset(val commandName: String) {
        /** 近地曲壳带：200 km 高度、96 m 足迹、0.12 × 0.09 m 小窗。 */
        NEAR("near"),

        /** 整颗行星：3R 视距、9 km 足迹、1.30 × 1.00 m 大窗。 */
        FAR("far"),

        /** 气巨：几何与 [FAR] 相同，外观换成气巨配方。 */
        GAS("gas"),
        ;

        companion object {
            /**
             * 按命令行名解析。
             *
             * @param name 命令行给的预置名（大小写不敏感）
             * @return 命中的预置；未知返回 `null`（由调用方拒掉这条指令）
             */
            fun parse(name: String): Preset? =
                entries.firstOrNull { it.commandName.equals(name, ignoreCase = true) }
        }
    }

    /**
     * 挂上探针（幂等，可反复调用）。
     *
     * 第一次调用建件；之后容器没换就只保证显隐状态，换了容器就把实体迁到新容器上。
     *
     * @param content 场景内容容器（由调用方提供，本对象只持有引用用于判重）
     * @param demTextureProvider DEM 贴图来源（ADR-0024 P2）；`null` = 用 `.usda` 里的灰带占位图
     * @param albedoTextureProvider 真实反照率来源（P2-B4）；`null` = 用 `.usda` 里的灰带占位图
     */
    fun attach(
        content: SpatialViewContent,
        demTextureProvider: (() -> com.pico.spatial.core.ecs.resource.TextureResource?)? = null,
        albedoTextureProvider: (() -> com.pico.spatial.core.ecs.resource.TextureResource?)? = null,
    ) {
        demTexture = demTextureProvider
        albedoTex = albedoTextureProvider
        val eye = currentEyePose()
        val existing = surface
        if (existing == null) {
            createSurface(content, eye)
            return
        }
        attachedContent = content
        existing.rebindContent(content)
        existing.ensureUniverseHosted()
        place(existing, eye)
        existing.setVisible(visible)
        Log.i(TAG, "$LOG_PREFIX: 已挂到新容器（预置 ${preset.commandName}）")
    }

    /**
     * 显隐（`surface gpu` / `surface gpu on|off`）。
     *
     * @param visible `null` = 只回一行状态
     * @return 一行可读的回执
     */
    fun setVisible(visible: Boolean?): String {
        val target = surface
            ?: return "SURFACE-GPU: 探针不存在（需要 DEBUG_PLANET_SURFACE_PROBE = true 重装应用）"
        if (visible == null) {
            return "SURFACE-GPU: 探针在=${this.visible} 预置=${preset.commandName} debug=$debugMode"
        }
        this.visible = visible
        target.setVisible(visible)
        return "SURFACE-GPU: 探针${if (visible) "显示" else "隐藏"}（预置 ${preset.commandName}）"
    }

    /**
     * 改调试档（`surface gpu debug <0-9>`）。
     *
     * @param mode 0 正常 / 1 高度灰度 / 2 法线色 / 3 天空 / 4 纯品红 /
     *   5 参数体检 / 6 太阳方向 / 7 云量 / 8 命中距离 / 9 陆地细节 /
     *   …19 节点图 uv 对拍 / 20 DEM 高程灰度 / 21 DEM 灰度 ×0.5（传输标定）
     * @return 一行可读的回执
     */
    fun setDebugMode(mode: Float): String {
        val target = surface
            ?: return "SURFACE-GPU: 探针不存在（需要 DEBUG_PLANET_SURFACE_PROBE = true 重装应用）"
        debugMode = mode
        val written = target.setDebugMode(mode)
        return "SURFACE-GPU: 调试档 $debugMode（${if (written) "已写" else "写失败"}）"
    }

    /**
     * 换预置（`surface gpu preset <near|far|gas>`）：重建参数并按新几何摆位。
     *
     * @param name 预置名
     * @return 一行可读的回执
     */
    fun setPreset(name: String): String {
        val next = Preset.parse(name) ?: return "SURFACE-GPU: 未知预置「$name」（支持 near / far / gas）"
        preset = next
        val target = surface
            ?: return "SURFACE-GPU: 预置记为 ${next.commandName}（探针还没建，重装应用后生效）"
        val eye = currentEyePose()
        val recipe = recipeOf(next, eye) ?: return "SURFACE-GPU: 预置 ${next.commandName} 的参数构造失败"
        if (!target.apply(recipe)) return "SURFACE-GPU: 预置 ${next.commandName} 的参数没写全"
        place(target, eye)
        return "SURFACE-GPU: 预置 -> ${next.commandName}（足迹 ${recipe.texelGroundM} m，气巨=${recipe.isGasGiant}）"
    }

    /** 停止探针：取消头姿、释放窗面资源（幂等）。 */
    fun stop() {
        surface?.close()
        surface = null
        attachedContent = null
        headPoseSource.stop()
        Log.i(TAG, "$LOG_PREFIX: 已停止")
    }

    /** 第一次建件：失败只记日志（探针不能把场景搞黑）。 */
    private fun createSurface(content: SpatialViewContent, eye: HeadPose) {
        attachedContent = content
        val recipe = recipeOf(preset, eye)
        if (recipe == null) {
            Log.w(TAG, "$LOG_PREFIX: 参数构造失败，探针跳过")
            return
        }
        val created = PlanetSurfaceShaderSurface(
            content,
            universeWorld = null,
            // 模拟器上真机版会冻住渲染线程（KB C73），探针固定走可编译版。
            materialPath = PlanetSurfaceShaderSurface.MATERIAL_PATH_LITE,
                demTextureProvider = demTexture,
                albedoTextureProvider = albedoTex,
            )
        // 必须先记下几何（placeAt 只写字段；实体还不存在时它会跳过变换），再建件：
        // 建件过程末尾要按视线基写 31 个端口，没有中心点就只能放弃（`apply` 返回 false）。
        place(created, eye)
        if (!created.show(recipe)) {
            Log.w(TAG, "$LOG_PREFIX: 材质不可用，探针不建（这次构建里这条路径走不通）")
            created.close()
            return
        }
        surface = created
        created.setDebugMode(debugMode)
        created.setVisible(visible)
        Log.i(TAG, "$LOG_PREFIX: 已建件（预置 ${preset.commandName}，足迹 ${recipe.texelGroundM} m）")
    }

    /**
     * 按预置算一份着色器参数。
     *
     * 天体坐标系取**单位基**（Stage 与天体坐标同向）：探针只判"画得对不对"，
     * 不需要真实自转轴；这样 `debugMode` 里打出的方向读数能直接与 Stage 对照。
     *
     * @param preset 预置
     * @param eye 当前头姿（决定视轴方向）
     * @return 参数；参数非法时返回 `null`
     */
    private fun recipeOf(preset: Preset, eye: HeadPose): PlanetSurfaceRecipe? {
        val appearance = when (preset) {
            Preset.GAS -> PlanetAppearance.of(PlanetPreset.GAS_GIANT, PROBE_SEED)
            else -> PlanetAppearance.of(PlanetPreset.EARTHLIKE, PROBE_SEED)
        }
        val body = BodyScale(
            radiusM = EARTH_RADIUS_M,
            gravityG = 1.0,
            hasAtmosphere = true,
            seed = PROBE_SEED,
        )
        val eyeDistanceM = when (preset) {
            Preset.NEAR -> EARTH_RADIUS_M + NEAR_ALTITUDE_M
            Preset.FAR, Preset.GAS -> FAR_EYE_DISTANCE_M
        }
        val texelGroundM = when (preset) {
            Preset.NEAR -> NEAR_FOOTPRINT_M
            Preset.FAR, Preset.GAS -> FAR_FOOTPRINT_M
        }
        return runCatching {
            PlanetSurfaceRecipe.of(
                appearance = appearance,
                body = body,
                centerDirectionUnit = eye.forward.toDoubleVec3(),
                eyeDistanceM = eyeDistanceM,
                toBodyX = DoubleVec3(1.0, 0.0, 0.0),
                toBodyY = DoubleVec3(0.0, 1.0, 0.0),
                toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
                sunDirectionBody = sunDirectionBody,
                texelGroundM = texelGroundM,
            )
        }.onFailure {
            Log.w(TAG, "$LOG_PREFIX: 参数构造异常 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    /**
     * 把窗面摆到眼前并写参数（尺寸随预置变）。
     *
     * @param target 窗面
     * @param eye 当前头姿
     */
    private fun place(target: PlanetSurfaceShaderSurface, eye: HeadPose) {
        val eyeStage = eye.positionM.toVector3()
        val forward = eye.forward.toVector3().normalize()
        val center = eyeStage + forward * QUAD_DISTANCE_M
        val size = when (preset) {
            Preset.NEAR -> 0.12f to 0.09f
            Preset.FAR, Preset.GAS -> 1.30f to 1.00f
        }
        // 探针的窗面是"假想的一块竖板"：法线朝眼睛，up 取世界上方。
        // 产品路径的窗面位姿由 `WindowViewport` 给出（见 `placeAt` 的注释），
        // 探针这里等价地造一份，保证与产品走同一个摆位契约。
        val normal = Vector3(-forward.x, -forward.y, -forward.z)
        val reference = if (abs(normal.y) < 0.98f) Vector3(0f, 1f, 0f) else Vector3(1f, 0f, 0f)
        val right = cross(normal, reference).normalize()
        val up = cross(right, normal).normalize()
        val viewport =
            WindowViewport(
                centerM = DoubleVec3(center.x.toDouble(), center.y.toDouble(), center.z.toDouble()),
                rightAxis = right.toDoubleVec3(),
                upAxis = up.toDoubleVec3(),
                normalAxis = normal.toDoubleVec3(),
                halfWidthM = size.first / 2.0,
                halfHeightM = size.second / 2.0,
            )
        target.placeAt(viewport = viewport, eyeM = eyeStage)
    }

    /** 叉乘（SDK `Vector3` 的静态绑定形式不确定，这里自己算）。 */
    private fun cross(a: Vector3, b: Vector3): Vector3 =
        Vector3(
            a.y * b.z - a.z * b.y,
            a.z * b.x - a.x * b.z,
            a.x * b.y - a.y * b.x,
        )

    /**
     * 读一次真实头姿；拿不到就退回"站立眼高 + 正前方"的兜底。
     *
     * 模拟器 6.2.1 不提供头显位姿注入（KB C34），这里通常拿到
     * [HmdPoseSource.DEFAULT_HEAD_POSE]；真机上就是真实位姿，代码路径相同。
     *
     * @return 头姿（不会返回 `null`）
     */
    private fun currentEyePose(): HeadPose {
        headPoseSource.start()
        return headPoseSource.current() ?: HmdPoseSource.DEFAULT_HEAD_POSE
    }

}
