package com.spacetraveler.debug

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.debug.command.DebugCommand.SurfaceWorldLayer
import com.spacetraveler.surface.TerrainPath

/**
 * **全部调试开关的唯一入口**。
 *
 * 分成两类，但都在本文件里：
 *
 * 1. **运行时开关**（[DebugSwitches] 的 `var`）：玩家/调试者当场可改，例如星空穹顶不透明度；
 * 2. **编译期开关**（本文件的文件级 `const val`）：改完要重编译，用于"这段演示代码要不要存在"。
 *
 * ## 为什么必须集中在一个文件
 *
 * 2026-10-31 审查发现：曾有 10 个编译期开关散落在 8 个文件里，其中三个
 * （多舷窗测试布置、悬浮玻璃对照窗、星空对准银心）是 `true` 进了产品构建。
 * 集中之后"哪些东西只为调试存在"只要读这一个文件，上线前也只需检查这一个文件。
 *
 * 新增调试开关时**只往本文件加**，不要再在业务文件里声明 `DEBUG_*`。
 */

/**
 * 运行时调试开关。**只影响调试观感，不参与产品逻辑**。
 *
 * 单独放在一个文件里，是为了让"哪些变量只是为了调试"一目了然 —— 上线前搜这个文件即可。
 */
object DebugSwitches {

    /**
     * 星空穹顶的不透明度，0 = 关，1 = 全不透明（此时用 `OPAQUE` 渲染，零混合开销）。
     *
     * 为什么需要它：平台的沉浸度滑块只在 `StageStyle.Progressive` 下生效，
     * 而且**只能由用户拖**（写入入口 `StageImmersionManagerImpl` 是 `internal`，
     * 实测见 ADR-0004 §4.4）。这个滑块是**我们自己的**兜底通道，
     * 让"把房间盖住看星空"这件事在 `Mixed` 下也能验证。
     */
    var skyDomeOpacity: Float by mutableFloatStateOf(0f)

    /** 指针事件只打前几条日志，避免每帧刷屏。 */
    var pointerEventLogCount: Int = 0

    /**
     * 地形**载体路径**（`terrain path ring|tiled`，`SURF-12`）。
     *
     * 只在地形 rig **构造**时读：两条路径的槽位数不同（环带 36 / 瓦片流 64），
     * 换路径要重建整片地形（新的 `TerrainSurfaceRig` + 64 个槽位）。所以改它之后
     * 必须让 rig 重建一次，不是"下一帧就换"。
     *
     * 默认瓦片流（2026-11-28 切）：与环带的同机位 A/B 是"平均差 4.08 级、差异集中在
     * 2 km 以外"，瓦片流覆盖 7.82 km、环带只到 1.95 km（远景山脊只有瓦片流画得出）。
     * 现场若瓦片流出问题，`terrain path ring` 一条指令即可回落。
     */
    var terrainPath: TerrainPath = TerrainPath.TILED

    /**
     * 地表**云层实现**（`cloud gpu on|off`，`SURF-13`）：`true` = GPU 片元体积步进。
     *
     * 与 [terrainPath] 不同，这一条**下一帧就生效**：两份云都是世界级一份的实体，
     * 切换只改"画哪一份 + 另一份藏起来"，不重建任何网格。
     *
     * **默认 CPU（`false`，2026-12-10 切回）**。2026-11-28 曾默认 GPU，当时的理由是同机位 A/B 里
     * CPU 版"一堵平的浅蓝天 + 没有层次的云"。真机逐层归因实测推翻了那个取舍的性价比：
     * 合成天空（天空 + 体积云同一个全屏片元）**其他六层全关仍值 22–55 ms**，
     * 切到 CPU 天空立刻回到 **11.1 ms**（= 90 Hz 全部预算），而 `cloud off` 只置覆盖度、
     * 帧时一点不变 —— 贵的是载体不是云量。代价是天空退回各向同性渐变、体积云消失；
     * 替代方案（解析散射天空 + 预烘视差贴图云壳）见
     * [`docs/design/sky-visual-alternatives-research.md`](../../../../docs/design/sky-visual-alternatives-research.md)
     * 与 [`docs/design/parallax-texture-cloud-plan.md`](../../../../docs/design/parallax-texture-cloud-plan.md)。
     * 需要体积云取证时 `cloud gpu on` 现场切回，不必重编译。
     */
    var cloudGpu: Boolean = false

    /**
     * GPU 云的调试档（`cloud debug <n>`）：0 正常 / 1 纯品红 / 2 密度灰度 /
     * 3 透射率灰度 / 4 相函数灰度。CPU 路径忽略它。
     */
    var cloudGpuDebugMode: Float = 0f

    /**
     * GPU 云的**云量覆盖**（`cloud coverage <0..1>` / `cloud coverage off`，2026-11-28）。
     *
     * `null` = 用行星自己的云量（产品路径）。给了值就顶替它，用来在**同一次安装、
     * 同一个机位**下扫"云量 → 云面积 / 云像素亮度"，不必反复重编译着色器。
     *
     * 为什么必须有这个口子：云面积对着色器里的覆盖度窗口极其敏感（窗口 0.50 → 云 36%，
     * 0.52 → 44%，0.55 → 59%，0.60 → 86%），而每次改常量都要清 Spatial Editor 的
     * 材质缓存 + 重打包（≈ 70 s）才能验证一次。标定时只动这一个数就能扫完整条曲线。
     *
     * **调试专用**：不得被产品路径复用（产品云量来自 `PlanetAppearance.cloudCoverage`）。
     */
    var cloudCoverageOverride: Float? = null

    /**
     * GPU 云的**演化时间冻结**开关（`cloud freeze on|off` / `cloud freeze <秒>`）。
     *
     * ## 为什么需要它（2026-11-28 实测）
     *
     * 云场随风漂移（`weatherPos += timeSec · (0.003, 0, 0.0011)`，约 19 m/s，
     * 6.4 km 天气格 ≈ 5 分钟走完一格）。同一构建、同一机位间隔几分钟拍的"开云 / 关云"
     * 两张图，云的中位亮度从 234 掉到 190、面积从 54% 涨到 57%、白色云核从 37% 掉到 7% ——
     * 期间**没有任何参数变化**，只是另一片云被吹进了 0–25° 的视场。
     *
     * 于是"云面积 / 云核亮度"这类判据在漂移下根本不可比（`BUG-0220` 的同一类问题）。
     * 冻结演化之后，开云 / 关云、改前 / 改后的两组图看的是**同一片云**，
     * 差异只来自被改的那个参数。
     *
     * @property cloudEvolutionFrozen true = 冻结（`timeSec` 取 [cloudEvolutionFrozenSec]，
     *   为 null 时取"刚打开开关那一帧"的值）
     * @property cloudEvolutionFrozenSec 显式指定的演化时刻（秒）；null = 打开时锁存当前值
     */
    var cloudEvolutionFrozen: Boolean = false
    var cloudEvolutionFrozenSec: Float? = null

    /**
     * 地形近景视差（R1）的**深度倍率**（`surface relief <倍率>`，2026-11-29）。
     *
     * 0 = 位移与自阴影都早退（基准帧），1 = `terrainChunk.glsl` 里的 `TC_RELIEF_DEPTH_M`。
     *
     * ## 为什么必须是运行期量
     *
     * 要证明"视差本身起了作用"，除它以外的一切都得相同 —— 同一个机位、同一个种子、
     * 同一个太阳相位。而本项目改编译期常量就要重打 bundle + 重装，摆位会重跑：
     * 2026-11-29 实测**同一构建**连拍两张，近景带均值 175.8 / 189.1、天空 212 / 210，
     * 机位与帧状态都没能复现（`BUG-0220` 的同一类问题）。跨构建的 A/B 差值因此不可比。
     *
     * 写入口：[`TerrainMeshPool.setReliefDepthScale`]（只重写一个端口，不重建网格）。
     * **调试专用**：产品路径写 1.0，不得把别的行为挂在这条开关上。
     */
    var terrainReliefDepthScale: Float = 1f

    /**
     * 照片细节贴图（T4）的混合权重（`surface texture <0–1>`，2026-11-29）。
     *
     * 0 = 这一层完全不存在（`terrainChunk.glsl` 里的 `texWeight` 恒 0，乘法项是 `mix(1, ·, 0)`
     * ⇒ 逐位等于加这一层之前的帧）；1 = 贴图按 `TC_TEX_ALBEDO_STRENGTH` 全额调制。
     *
     * 与 [terrainReliefDepthScale] 同一条纪律：只在**同一机位**上扫，跨构建的 A/B 不可比
     * （BUG-0220）。写入口是 [`TerrainMeshPool.setDetailTextureMix`]，只改一个端口。
     */
    var terrainDetailTextureMix: Float = 1f

    /**
     * 照片细节贴图**宏观层**的强度（`surface macro <0–1>`，2026-11-29）。
     *
     * 0 = 只剩细节层（与加宏观层之前的帧逐位相同）；产品值是 0.55
     * （`GroundDetailTextures.MACRO_STRENGTH`，由 JVM 结构锁保证两处一致）。
     * 宏观层解决的是"3 m 网格在 30 m 外的重复感"，与 [terrainDetailTextureMix]
     * （近处像不像土）是两件事，所以必须能单独扫。
     */
    var terrainMacroStrength: Float = 0.55f

    /**
     * 调试边界带开关（`terrain edges on|off`，2026-12-11）。
     *
     * 开着时每块地形沿四条边叠一条洋红窄带（[TerrainChunkMeshBuilder] 的 `debugEdgeBand`），
     * 用来**把画面里的长直边与四叉树块边界对上**：先确认"看到的那条台阶确实是块边界"，
     * 再去判断缝合有没有生效（`docs/design/continuous-terrain-research.md` §3 C4）。
     * 产品配置必须为 `false`：它每块多 384 个顶点，且会画出一条不存在的地形特征。
     */
    var terrainEdgeBand: Boolean = false

    /**
     * 地形**跨级边界缝合**开关（`terrain seam on|off`，2026-12-11）。
     *
     * 产品恒为 `true`：细块边界顶点投影到粗邻居的 24 段弦上，共享边水密
     * （`TerrainSeamStitch`，实测逐点落差 0.000000 m）。
     *
     * 置 `false` 只用于取证 A/B：退回"细块按自己采样点画"，同一对邻居会出现
     * 最高约 30.92 m 的竖向落差 + 5% 块边长的裙边幕墙 —— 也就是 BUG-0361
     * 现场截图的形态。改动要 `rebuildAllChunks()` 才生效（缝合烘在顶点里）。
     */
    var terrainSeamStitch: Boolean = true

    /**
     * 载具照明灯增益（`surface lamp <0–1.5>`，2026-12-11）。
     *
     * 0 = 关灯（片元里 `tcShipLampAt` 早退，与加这盏灯之前的画面逐位相同）；
     * 产品值是 [com.spacetraveler.surface.ShipLamp.DEFAULT_GAIN]（0.45，由 JVM 结构锁保证两处一致）。
     *
     * ## 为什么需要一个运行期量
     *
     * 灯只影响**夜面近场**，白天与高空都看不出来；要判"这盏灯的亮度对不对，只能在
     * **同一机位**上扫：落地一次要 30 s 以上，跨构建 A/B 会连机位一起换掉（BUG-0220）。
     * 写入口是 `TerrainSurfaceRig.setShipLampGain`（只重写两个端口，不重建网格）。
     */
    var shipLampGain: Float = 0.45f

    /**
     * 地表 Stage 图层的**出舱预设**（`surface world <层> <on|off>` 在舱内 Stage 下发时写这里）。
     *
     * ## 为什么需要它（2026-12-10 实测）
     *
     * `surface world <层> off` 原来只在地表 Stage 里生效，而地表 Stage 建立约 1 s 内发指令会回
     * 「不属于飞行类」（分流竞态）。于是「出舱前就把某一层关掉」这件事做不到 ——
     * 而这正是 [BUG-0344](../../../../docs/bugs/BUG-0344-egress-gpu-no-retire.md) 的定位手段：
     * 崩溃发生在「装饰层首次建件 + 首帧提交」那段，出舱后再关已经晚了（3 次复现里 1 次根本没来得及）。
     *
     * 有了预设，A/B 变成：舱内 `surface world cloud off` → `egress` → 冷进程首次出舱时该层就没开。
     *
     * ## 归属与写法
     *
     * 单一写入方 = 调试指令；读取方 = [`SurfaceWorldRig`] 的构造（只读一次，与 `terrainPath` 同一条纪律）。
     * 缺省（没写过的层）= 可见，所以不带预设时行为与以前逐位相同。
     */
    private val surfaceLayerPreset: MutableMap<SurfaceWorldLayer, Boolean> =
        java.util.EnumMap(SurfaceWorldLayer::class.java)

    /** 读某层的出舱预设；没设过 = `true`（可见）。 */
    fun surfaceLayerPresetOf(layer: SurfaceWorldLayer): Boolean = surfaceLayerPreset[layer] ?: true

    /** 写某层的出舱预设（下一次出舱装配时生效）。 */
    fun setSurfaceLayerPreset(layer: SurfaceWorldLayer, visible: Boolean) {
        surfaceLayerPreset[layer] = visible
    }

    /**
     * 预设的一行读数：只列**被改过**的层（全默认时回「全默认」）。
     *
     * 只列改过的层是为了让回执能直接看出"这次 A/B 到底动了什么"，
     * 而不是每次都要读八个 `=true`。
     */
    fun describeSurfaceLayerPreset(): String {
        if (surfaceLayerPreset.isEmpty()) return "全默认（各层可见）"
        return surfaceLayerPreset.entries.joinToString(" ") {
            "${it.key.name.lowercase(java.util.Locale.US)}=${if (it.value) "on" else "off"}"
        }
    }
}

// ────────────────────────── 编译期开关（默认全 false） ──────────────────────────
//
// 每个开关都写清"打开后会改变什么"与"验证完要做什么"。
// 默认值一律 false：产品构建里不应该有任何演示内容或诊断开销。

/**
 * 房间扫描完成后，在**天顶 / 地面 / 左墙 / 右墙 / 后墙**各装一扇尺寸适中的观察舷窗。
 *
 * 与 [DEBUG_MULTI_PORTHOLE_LAYOUT] 的区别：
 *
 * - 本开关装的是**正式布置**（五向观察窗，半径 0.26–0.30 m），且**不含**前墙 ——
 *   前墙归整墙风挡（`installFlightViewport`）负责；
 * - 那个开关装的是**取证布置**（六向 + 不同形状对比），只在需要一次看全形状时才打开。
 *
 * 打开后每局都会在墙上多出 5 扇窗：这是 2026-11-05 负责人要求的验收布置
 * （要实测星尘在六个朝向的局部坐标里是否都对）。
 *
 * ⚠️ **默认 `false`**（2026-11-14 由审查 P1 改回）：这 5 扇窗是**调试布置**，不是产品内容 ——
 * 每扇窗各带一整套天空层（星空球 / 星点 / 晕圈 / 星尘 / 深空 / 天体 impostor / 轨道环），
 * 是 KB C38 记过的 ANR 场景规模；留在产品包里既费 GPU，又让任何截图都要先扣掉 5 扇假窗。
 * 需要取证时临时改回 `true` 重装，**验完必须改回 false**（`DebugScenePlacementSwitchesTest` 会拦住）。
 */
const val DEBUG_OBSERVATION_PORTHOLES = false

/**
 * 房间扫描完成后自动摆出多舷窗测试布置（6 扇正多边形 / 圆形 / 椭圆，分布在前墙与侧墙）。
 *
 * 打开后**直接改注册表**，不属于玩家可见的产品流程；每局都会在墙上多出 6 扇窗。
 * 用途：一次看全"多舷窗 + 多承载面 + 不同形状"的渲染结果。验证完必须置回 `false`。
 */
const val DEBUG_MULTI_PORTHOLE_LAYOUT = false

/**
 * 在多舷窗布置之外，再摆一扇"悬浮 = 只有玻璃、看不见星空"的对照窗。
 *
 * 依赖 [DEBUG_MULTI_PORTHOLE_LAYOUT]：后者关闭时本开关无效果。
 * 用途：验证「贴墙才有星空、离墙只是玻璃」这条产品规则。验证完置回 `false`。
 */
const val DEBUG_FLOATING_GLASS_SAMPLE = false

/**
 * 类地行星的球面代理（T1）是否使用**真实地球皮肤**（`assets/earth/` 的反照率 + 高程）。
 *
 * ## 为什么要有这个开关
 *
 * 关掉 = 退回程序化色板（旧行为）。它同时是**A/B 取证的唯一手段**：
 * 同一机位、同一角度拍两张（开 / 关），逐像素求差才能证明"真实皮肤真的进了画面"，
 * 而不是被别的层盖住了。缺少它时只能凭"看起来不一样"下结论，那不是验证。
 *
 * 关掉后 `EarthSkinLoader` 根本不会被调用，8 MB 的像素数组也不会分配 ——
 * 所以它也能当"低配机器 / 内存告急"时的降级开关。
 */
const val DEBUG_EARTH_REAL_SKIN = true

/**
 * 地形**生成途径**（`surface/TerrainRelief.kt`）：哪颗天体用哪条途径长地形。
 *
 * ## 为什么要有它
 *
 * 负责人 2026-11-20：「不是把天体地形生成全部推倒重来，而是增加一条根据天体表面贴图
 * 做地形生成的新增途径，后续需要多条生成途径效果做交叉对比，甚至混合使用。」
 * 这条开关就是那个"新增途径"的入口：它是**唯一**决定"用哪条途径"的地方，
 * 关掉即回到抽取前的程序化行为（逐位不变）。
 *
 * ## 取值
 *
 * | 值 | 行为 |
 * | --- | --- |
 * | `procedural` | 15 段自仿射频带（旧行为，默认） |
 * | `earth-dem` | **真实地球**用 DEM 当基座 + 程序化补 < 30 km 细节；其余天体仍程序化 |
 * | `blend:60:40` | 前两个按 6:4 混合（"混合使用"的入口，用来调观感） |
 *
 * 只有 `EarthIdentity.isEarth` 为真的天体才走真实数据：否则十颗行星会全长成同一片非洲，
 * 那是比"色板不同"更严重的一致性问题（见 `EarthSkinSuitability` 的类注释）。
 *
 * ## 已经知道的边界
 *
 * - **T2 着色器不参与**：`planetSurface.glsl` 里的高度是程序化公式，
 *   途径读真实高程时 GPU 路径会被 `PlanetSurfaceRecipe.supportsGpuPath` 自动关掉，
 *   退回 CPU 光栅。放开要等 ADR-0023 的 E1/E2（着色器采样真实贴图）。
 * - **海平面会变**：DEM 的零高程就是海平面（色板位置 0.5），程序化用的是 0.46。
 *   这是刻意的，不覆盖的话沿海平原会整片判成海洋。
 * - **底色跟着途径走，但 T3 片元着色器那一路没接**：T2 与 T3 顶点色已经取真实反照率
 *   （`TerrainRelief.albedoInto`），`terrainChunk.glsl` 的 `ShaderGraphMaterial` 图里没有
 *   贴图端口，所以 87 m 以下（T3 接管）底色仍来自程序化色板。补法要一次 bundle 回合，
 *   见 [`docs/changes/2026-11-20-terrain-relief-pigment.md`](../../../docs/changes/2026-11-20-terrain-relief-pigment.md) §5。
 * - **振幅会变大**：真实高程要装下珠峰与马里亚纳，振幅从 6 km 提到 11.5 km
 *   （仍受 `0.004 R` 上限约束，地球约 25 km，通过）。
 *
 * ## 验证记录（2026-11-20）
 *
 * `earth-dem` 已在模拟器验过：地球走 `earth-dem`（振幅 11 500 m / 海平面 0.5 / 真实高程），
 * 其余 14 颗仍程序化；三点采样与 Python 独立采样同一份高程图对得上
 * （详见 [`docs/changes/2026-11-20-terrain-relief-pathway.md`](../../../docs/changes/2026-11-20-terrain-relief-pathway.md) §4）。
 *
 * 验完已置回 `procedural`（见下一段为何又临时置回 `earth-dem`）：真实数据路径每采样多两次
 * 噪声求和 + 一次双线性高程采样。
 * **2026-11-20 晚更正（ADR-0024 P3）**：原文这里写"还会把地球的 T2 段从 GPU 着色器退回
 * CPU 光栅（`usesRealElevation` 会关掉 GPU 路径）"—— 该排除已删除，`earth-dem` 现在
 * 照常走 GPU（`PlanetSurfaceShaderSurface` 绑 DEM 高程贴图），不再退回 CPU 平涂。
 * **运行时切换**已经可用：发调试指令 `relief procedural|earth-dem|blend:60:40`
 * （见 [`docs/changes/2026-11-20-terrain-relief-runtime-switch.md`](../../../docs/changes/2026-11-20-terrain-relief-runtime-switch.md)）。
 * 本常量只是**初值**，`PortholeEditorHost.activeTerrainReliefId` 从它起步。
 *
 * 2026-11-20：为验证 T3 片元的真实反照率途径（`usesVertexAlbedo`）临时置回 `earth-dem` ——
 * 没有它，87 m 以下的片元底色仍来自程序化色板，这条端口在画面上看不见。
 * 是否保留为产品默认值待定：P3 之后代价只剩"每采样多两次噪声求和 + 一次双线性高程采样"，
 * 不再退回 CPU 光栅。
 */
const val DEBUG_TERRAIN_RELIEF = "earth-dem"

/**
 * [DEBUG_TERRAIN_RELIEF] 只对这些天体名生效（当前只有真实地球有数据）。
 *
 * 单独列一个常量而不是在业务里写 `if (name == "地球")`：加第二颗真实天体时改这里。
 */
val DEBUG_TERRAIN_RELIEF_BODIES: Set<String> = setOf("地球")

/**
 * 是否给**程序化**地形叠一层地貌（Gap #19：陨石坑 / 峡谷 / 火山 / 沙丘）。
 *
 * ## 为什么要一个开关
 *
 * 地貌会改变 `procedural` 途径的数值，是"画出来的山"与"撞停用的山"同时变化。
 * 做 A/B 观感对比（开 / 关同一机位连拍）时需要一个**单变量**开关；
 * 关掉即回到 2026-11-23 之前的行为（逐位不变），排查"地形突然变样"时也先关它。
 *
 * ## 它不影响哪一类天体
 *
 * 只包在 `procedural` 途径上：`earth-dem` / `blend` 原样返回。
 * 真实高程是观测事实，叠一层按种子挖的坑等于伪造数据（见 `LandformTerrainRelief`）。
 *
 * 配方按气候档挑（`Landforms.of`）：无大气 → 陨石坑 + 火山；干旱 → 坑 + 峡谷 + 沙丘；
 * 温带 → 峡谷 + 沙丘；浓云 → 不加。所以同一个开关在月球与地球上的效果不同，这是设计。
 */
const val DEBUG_TERRAIN_LANDFORMS: Boolean = true

/**
 * 调试贴地（`land` 指令）的落点：**纬度 / 经度（度）**。
 *
 * ## 为什么可调
 *
 * 落点决定验什么：
 *
 * | 站点 | 经纬度 | 验什么 |
 * | --- | --- | --- |
 * | 太平洋深海盆地 | 0°N 180°E | 盆地（地形高 −4.4 km）与海面分支；BUG-0150 的原始现场 |
 * | 撒哈拉 | 23°N 10°E | **真实反照率的陆地色**：外太空看到的沙色 / 落地还是沙色 |
 * | 喜马拉雅 | 28°N 87°E | 高海拔雪线 + 真实高程的极值 |
 *
 * 只影响调试摆位（`land` 指令），不影响任何产品航线 —— 产品里船位由飞行推进。
 *
 * 坐标与 `EarthSkin.directionOfLatitudeLongitudeDeg` 同一约定（`+Z` 本初子午线、经度向东）。
 */
const val DEBUG_LAND_LATITUDE_DEG = 23.0

/** 调试贴地的经度（度，−180..180）；见 [DEBUG_LAND_LATITUDE_DEG] 的站点表。 */
const val DEBUG_LAND_LONGITUDE_DEG = 10.0

/**
 * 建窗时把星空转到"银道面横穿窗内视野"。
 *
 * 打开后星空朝向**不再是真实天空**（而是对准银心、银纬 −3°）。
 * 用途只有判断银河带参数（`GALAXY_MAX_ALPHA` 一类）。验证完必须置回 `false`。
 *
 * ⚠️ 2026-11-01 起飞行已经接管天球朝向（`navigation/adapter/SkyFlightRig`），
 * 这个开关不再决定最终朝向 —— 飞行会把整片天球按姿态重转一遍。
 * 想验证银河带，请把 `defaultCelestialAlignment()` 的银纬改到 −3°（现在就是）。
 */
const val DEBUG_AIM_GALAXY_CENTER = false

/**
 * 驾驶台自动演示：按时间表依次执行右转 / 抬头 / 右翻 / 左转 / 前进 / 左移 / 全停。
 *
 * 为什么需要它：模拟器的空间面板收不到可靠的指针事件（KB C13），
 * "按住按钮 → 窗外星空转"这条链路没法用鼠标验。打开后由帧循环直接驱动
 * `FlightControl`，日志前缀 `FLIGHT-AUTOPILOT`，每段 2–3 s，全程约 15 s。
 * 验证完置回 `false`。
 */
const val DEBUG_FLIGHT_AUTOPILOT = false

/**
 * 档位钻取（M2 验收）：按时间表直接摆**推力杆**，跑一遍五档升降。
 *
 * 为什么不是"用鼠标拖杆"：模拟器的空间面板收不到可靠的指针事件（KB C13），
 * 拖拽只能人工点按；而档位状态机是确定性逻辑，用时间表驱动同一套 `FlightControl`
 * 就能验证"杆位 → 升 / 降档"整条链路。日志前缀 `FLIGHT-TIER`。
 *
 * 时间表：越界档停留（逐档升到最高）→ 一把拉到底（逐帧降回亚光速）→ 亚光速行程中段。
 * 全程约 26 s。验证完置回 `false`。
 */
const val DEBUG_TIER_DRILL = false

/**
 * 跃迁钻取（M3 验收）：长押越界档跑完整条跃迁链路，最后一把拉到底。
 *
 * 为什么需要它：M3 的链路（2° 锁定 → 0.6 s 对齐 → 3 s 充能 → 逐档跃迁 → 10 s 倒计时 →
 * 抵达 / 取消）跨约 25 s 模拟时间，而模拟器面板拖不动滑杆（KB C13）。
 * 用时间表驱动同一套 `FlightControl`，日志前缀 `WARP-`。
 *
 * 时间表：0–120 s 长押越界档（够跑到最近的星系团并逐层深入），120 s 起一把拉到底
 * （验"拉回油门 = 退出跃迁 → 落超巡 → 再降亚光速"）。验证完置回 `false`。
 */
const val DEBUG_WARP_DRILL = false

/**
 * 房间扫描完成后自动叠两扇虚拟窗并"图形确定"。
 *
 * 为什么需要它：模拟器的空间面板收不到可靠的指针事件（KB C13），
 * 没有点击也能验证"编辑状态 → 场景实体"这条链路。验证完置回 `false`。
 */
const val DEBUG_PORTHOLE_EDIT_DEMO = false

/**
 * 房间扫描完成后自动把平板界面走一遍（主屏 → 应用 → 五个子页 → 逐级返回）。
 *
 * 只驱动导航状态机并打日志，不产生任何点击。用途与 [DEBUG_PORTHOLE_EDIT_DEMO] 相同。
 * 验证完置回 `false`。
 */
const val DEBUG_TABLET_UI_TOUR = false

/**
 * 房间扫完后直接把平板停在驾驶台页面。
 *
 * 为什么需要它：驾驶台现在是两个轮盘 + 两根滑块，验证方式是在模拟器窗口里手动拖拽
 * （`adb input swipe` 打不到空间面板，KB C13）。要拖拽就得先让面板停在这一页，
 * 而"点图标"本身也要鼠标点两次、还可能点空。打开后省掉这两步。
 * **产品构建里为 false。**
 */
const val DEBUG_TABLET_START_IN_FLIGHT = false

/**
 * 开局把船头直接对准最近的一个星系团目标。
 *
 * 为什么需要它：模拟器的空间面板只能靠 `adb input tap` 点到按钮，转不动轮盘（KB C13），
 * 所以"转船头 → 目标进 2° 锥 → 自动锁定"这条链路靠自己转纯属碰运气。
 * 打开后船头指向最近的真实星表锚点，配合 [DEBUG_WARP_DRILL] 就能一次跑完
 * 锁定 → 对齐 → 充能 → 跃迁（日志前缀 `WARP-AIM` 与 `WARP-`）。
 * **产品构建里必须为 false。**
 */
const val DEBUG_WARP_AIM_TARGET = false

/**
 * 开局把飞船直接摆在**一颗主序星的正前方**（船头对准该星，距离
 * [DEBUG_STAR_VIEW_DISTANCE_AU]），并把该行星系的天体层挂到窗外。
 *
 * ## 为什么需要它
 *
 * 产品的天体层只在**跃迁抵达**之后才出现（`PortholeEditorHost.preloadArrivalBodies` /
 * `showArrivalOf`），开局窗外只有星空与深空。而 S2/S4 的验收判据是
 * "靠近天体时它长到 60° 且边缘是圆的""切边在地平线附近消失"——
 * 要看这些就必须先有一扇窗外挂着恒星，且船头正对它。
 * 走真实跃迁链路要先把船头转进 2° 锥、充能 3 s、逐档跃迁再等 10 s 倒计时，
 * 而且落点由目标表决定、不可指定 —— 用来反复看同一个观感太贵。
 *
 * ## 落地方式
 *
 * 姿态取**单位四元数**（船头 = 天球 +前），天体方向取 [Vec3.FORWARD]，
 * 于是 `skyRotation = P · A⁻¹` 把该方向原样送到窗外正中。
 * 同时写 `arrivedSystem` / `arrivedBodies`，让场景重建后还能重新挂上（否则一进编辑器就没了）。
 *
 * **产品构建里必须为 false**：它伪造了一个"已抵达"的面板状态。
 *
 * ## 2026-11-02 已置回 false
 *
 * 它同时会**覆盖开局的真实天空朝向**（`PortholeEditorHost` 用它把姿态强制成单位四元数），
 * 所以留在 `true` 时，玩家开局看到的星空方向是假的。
 * 需要再看天体层观感时再临时打开；验收完立即置回 —— 这条在
 * `docs/handover/handoff-2026-11-02.md` §5「不要做」里。
 */
const val DEBUG_START_IN_FRONT_OF_STAR = false

/**
 * 开局把飞船摆在**一个致密中心天体（黑洞 / 中子星）的正前方**，并把该行星系的天体挂到窗外。
 *
 * ## 为什么需要它
 *
 * 2026-11-02 之前 `PortholeSpace` 只会把**恒星**画成真球（`lead.isStar`），黑洞与中子星
 * 抵达时是一张 14° 的 impostor 纸板，而且没有任何"扑面"动画。改成按
 * `SkyBodyKind.isSystemCenter` 判断之后，这两类天体走同一套球 + 逼近，
 * 表面换成"近黑阴影 + 吸积盘亮环" / "平滑高温面"。
 *
 * 这条观感**只能在这个入口看**：真实链路要抽到一个致密中心系统（生成器占 6%）、
 * 再飞跃迁 + 10 s 倒计时，而且落点不可指定。模拟器截不到空间层（KB C20），
 * 能自动验的是日志：`PORTHOLE-SPACE: 中心天体球已装上 … 类型=黑洞 … 表面=吸积盘阴影`。
 *
 * ## 距离、姿态与船位
 *
 * 姿态取**单位四元数**、天体方向取 [Vec3.FORWARD]（与 [DEBUG_START_IN_FRONT_OF_STAR] 同一套约定）。
 * 观测距离按 `SystemSkyLayout.arrivalDistanceAu` 反算。
 *
 * **2026-11-26 起这个距离按"结构包络"算，不再是 14° 本体全角**：中子星有 48 R 的两极射流，
 * 到站时射流尖端落在 ±30°、本体只剩 ≈0.69° 半角（详见 `CompactStructure` 与
 * `docs/design/universe-visuals.md` §6.20）。沿用旧的"本体占 14°"口径会把整扇窗糊成一块蓝面。
 *
 * **本入口会把飞船真的搬进该系统**（`installDebugCenterBodyAhead(moveShip = true)`）。
 * 只挂天体层而不写船位时，下一帧 `updateCruiseSkyBodies` 会按旧系统的船位重算并把刚挂上的
 * 中心天体顶掉 —— 表现为日志 `射流=false 本体=38.62°`（画的是旧系统那颗主序星）。
 * 船位取亚光速并当场归零：到站距对中子星是 48R/tan30° ≈ 83 R（这颗星约 986 km），
 * 超巡一帧就是几十公里。
 *
 * **产品构建里必须为 false**：与 [DEBUG_START_IN_FRONT_OF_STAR] 同理，它伪造"已抵达"状态。
 */
const val DEBUG_START_IN_FRONT_OF_COMPACT = false

/**
 * [DEBUG_START_IN_FRONT_OF_COMPACT] 的系统 id 前缀。
 *
 * 从这个前缀往后找第一个**致密中心**（黑洞 / 中子星）系统。
 * 与恒星入口用不同前缀：两边的搜索结果不应互相影响（同一个种子序列下
 * "第 0 个是主序星"与"第 0 个是黑洞"不能同时成立）。
 */
const val DEBUG_COMPACT_SYSTEM_ID_PREFIX = "debug-compact-ahead"

/**
 * 开局把飞船摆在**某个行星的近旁**，并以**超巡档**起步（阶段 V 的验收入口）。
 *
 * ## 为什么需要它
 *
 * 阶段 V 要验的三件事（`landing-next-implementation-plan.md` §1）都需要"飞船正在飞向一颗行星"：
 * ① `SURFACE-GATE` 强制退出超巡；② 越界时表面刷回；③ 行星越过 12° 升格成球面代理。
 * 而真实链路要先把推力杆拖进超巡档、再把船头转进 8° 锥 —— 模拟器的空间面板
 * **收不到注入的拖拽**（KB C13 / §3.1），只能靠宿主鼠标人工操作，无法反复跑。
 *
 * ## 它伪造什么、不伪造什么
 *
 * - 伪造：`systemCruise` 的起始船位、所在的层级（`WarpLocation.systemId`）、档位（超巡）。
 * - **不伪造**：`advanceSystemCruise` 之后的每一步都是产品代码 —— 引力井限速、
 *   表面钳制、`SURFACE-GATE`、行星代理升格全都走真实分支。
 *
 * 日志前缀 `EDITOR-HOST: [调试行星近旁]`，随后每帧由既有的 `SURFACE-GATE` /
 * `PORTHOLE-SPACE: 行星球面代理` 两行给出判据。
 *
 * **产品构建里必须为 false**：它伪造了一个"已抵达并在超巡"的状态。
 */
const val DEBUG_START_NEAR_PLANET = false

/**
 * [DEBUG_START_NEAR_PLANET] 的起始半角（度）。
 *
 * **75°**：落在两处判据的同一侧，一次摆位同时验两条：
 * - 远高于 `SurfaceBandSpec.T0_T1_BOUNDARY_DEG = 12°` → 行星必须升格成球面代理；
 * - 高于 `SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG = 72.5°`（145° 全视野的一半）
 *   → 第一帧就该打出 `SURFACE-GATE: 受到天体干扰，强制退出超巡`。
 *
 * 2026-11-03 之前这里写的是 14°：当时退出判据是"离表面 ≤ 亚光速上限 × 100 s"，
 * 14° 恰好落在 30 万 km 以内。判据换成角径之后 14° 离门槛很远，摆位必须跟着改，
 * 否则这个调试入口再也验不到退出分支。
 *
 * 想要看**穿模刷回**分支（`shouldSnapToSurface`），把它临时调到 `89.5°`
 * （地级行星那时离表面约 50 km，小于 100 km 的间隙地板），验完改回 75°。
 */
const val DEBUG_PLANET_VIEW_HALF_ANGLE_DEG = 75.0

/**
 * 开局把飞船摆在**主星表面刷回高度的正前方**，以超巡档起步。
 *
 * ## 它验的是哪条代码路径
 *
 * 这是"摄像机进入恒星内部"的最严重一帧：`SURFACE-GATE` 把船刷回 `R + clearance`
 * （太阳级恒星约 696 km 高，物理半角 ≈ 87.5°），中心天体走
 * `CelestialDepthCompression.placementOf` → `StarLayerLayout`（**眼睛锚定**）。
 *
 * 为什么必须单独一个入口：[DEBUG_START_IN_FRONT_OF_STAR] 只把天体挂到窗外，
 * 不写系内船位，所以 `advanceSystemCruise` 整段跳过、走的是 StarApproach 的
 * "到站 14°"摆位 —— 永远到不了 87°，也就永远复现不了这个缺陷。
 *
 * 判据看日志：`PORTHOLE-SPACE: 中心天体球已装上` 之后跟一行 `星体摆位`，
 *   正确 = `眼净空 ≥ 眼到窗距 + 0.35 m`（房间在球外，看得到球的前表面）
 *   错误 = `眼净空 ≈ 0.35 m`（球把整个房间包住，看到的是内表面）
 *
 * **产品构建里必须为 false**：它伪造"已抵达 + 已贴到星面"的状态。
 */
const val DEBUG_START_NEAR_STAR = false

/**
 * [DEBUG_START_IN_FRONT_OF_STAR] 的观测距离（AU）。
 *
 * 取 **0.0103 AU**（2026-11-02 起）：太阳级恒星（0.94 R☉ ≈ 0.00437 AU）在该距离上
 * 的物理半角是 `asin(0.00437 / 0.0103) ≈ 25.1°`，即**全角 50°**。
 *
 * 为什么是 50°：整墙舷窗的角范围约 80° × 46°（`atan(3.15/3.73)`），50° 已占窗宽
 * 六成、窗高满格 —— 这是负责人 2026-11-02 明确要求的"至少占据一半视野"。
 *
 * 这个距离上光球必须用**低模球**（`SPHERE_STAR_MIN_HALF_ANGLE_DEG = 12°` 以上），
 * 四边形 impostor 在这里会露成一块纸板。所以这个开关同时是"星体球 + 日冕"的验收入口。
 *
 * 安全边界：0.0103 AU ≈ 2.4 R☉，仍在星面之外；再近（< 0.0044 AU）会进到恒星内部。
 */
const val DEBUG_STAR_VIEW_DISTANCE_AU = 0.0103

/**
 * [DEBUG_START_IN_FRONT_OF_STAR] 的系统 id 前缀。
 *
 * 会从这个前缀往后找第一个**主序星**系统（中心天体若抽到黑洞 / 中子星，
 * 窗外就是黑点或蓝白点，看不出"恒星前方"该有的观感）。
 */
const val DEBUG_STAR_SYSTEM_ID_PREFIX = "debug-star-ahead"

/**
 * 空间感知能力探针总开关（平面 / 网格 / 手柄 / Portal 材质四项）。
 *
 * 打开后每次进 Stage 都会启动追踪管理器并轮询最长 15 s，只为往日志里打一行汇总。
 * **产品构建里必须为 false**：这些探针不参与任何产品逻辑，只会白耗电与拖慢启动。
 */
const val DEBUG_SENSE_PROBES = false

/** 平板挂载能力探针（R2）：验证 `AttachmentPanel` 能否挂到自定义 mesh 的 Stage 实体上。 */
const val DEBUG_TABLET_ATTACHMENT_PROBE = false

/**
 * 星尘层状态日志：每 2 s 打一行"活动度 / 拖尾长度 / 亮度 / 回收数 / 换网格次数"。
 *
 * 为什么需要它：星尘的**观感**只能靠眼睛判（模拟器截不到空间层，KB C20），
 * 但"速度越快拖尾越长、出现时间越短"这条要求是可以量化验证的 ——
 * 打开 [DEBUG_FLIGHT_AUTOPILOT] 跑一遍时间表，看长度是否随油门升降即可。
 * 真机调参（拖尾多长才像在飞）也用它。**产品构建里为 false**。
 */
const val DEBUG_STAR_DUST_LOG = false

/**
 * 星尘材质红色探针（**临时排查用，产品构建必须为 false**）。
 *
 * 为 true 时：星尘材质基色固定纯红、不加软边贴图、不写深度且**跳过每帧亮度写入**。
 * 用途：把"数据层有 40 条"与"画面上真的画出来了"分开 —— 红色不做加法就不可能与星空混淆，
 * 一旦画面上出现红条，说明网格、实体、位姿、Portal 这条链路是通的，问题只在亮度 / 混合；
 * 仍然看不见则说明几何根本没被提交到这一扇窗的 Portal（BUG-0056 就是靠它判出来的：
 * 裁剪=开时整帧红像素 0，关掉后 35,716）。
 * 判据要数**整帧**红像素，不要写死一个像素框 —— 窗在屏幕上的位置随摆位变化。
 */
const val DEBUG_STAR_DUST_RED_PROBE = false

/**
 * 控件输入日志：每 0.5 s 打一行"两个轮盘的轴值 / 翻滚 / 推力杆位置 / 由它算出的前后输入"。
 *
 * 为什么需要它：M1 重做了整个操作面（两个轮盘 + 两根滑块），而模拟器的空间面板只能靠
 * `adb shell input swipe` 注入拖拽 —— 日志是唯一能证明"滑到哪个位置 ⇒ 哪个轴值"的手段。
 * 只读输入、不产生任何行为。**验证完必须置回 `false`**。
 */
const val DEBUG_FLIGHT_INPUT_LOG = false

/**
 * 空间渲染资源池探针（R5）：测 `TextureResource.close()` / `MeshResource.close()`
 * 是否真的归还 `com.pico.spatial.runtime` 的内存池（KB C30 的成因核实）。
 *
 * 见 [`universe/ResourcePoolProbe.kt`](../java/com/spacetraveler/universe/ResourcePoolProbe.kt)。
 * **跑完必须冷启动模拟器**（探针本身会吃掉几十 MB 池子余量）。验证完置回 `false`。
 */
const val DEBUG_RESOURCE_POOL_PROBE = false

/** Portal 非凸多面能力探针（R1）：验证 Portal 能否挂在自定义轮廓的 mesh 上。 */
const val DEBUG_PORTAL_SHAPE_PROBE = false

// 已删除（2026-12-02，S8 收口）：
// `DEBUG_PORTAL_PASSTHROUGH_PROBE`（G1 门控）与 `DEBUG_PORTAL_PROMOTION_PROBE`（G3 门控）
// 连同两个探针文件一起清退。结论与数字在
// `docs/knowledge-base/pico-emulator/06-api-surface.md` §7.2.1 / §7.2.2；
// 要复测按那两节的探针表重新取证，不要再把一次性探针留进产品树。


/**
 * S3 故障注入：让 `openStage` **恒返回 `NotAllowed`**（模拟"平台在收尾期一直拒绝"）。
 *
 * 用途只有一个：验证穿行锁的失败分支（[BUG-0236](../../../../docs/bugs/BUG-0236-traversal-lock-no-failure-branch.md)）。
 * 判据是"注入后 3 s 内出现 `穿行锁已复位` / `穿行锁超时复位`，且能再次走进门"。
 *
 * - `openStage` 连试 3 次×250 ms 都失败 ⇒ 走**快路径**（`onSettled(false)`）；
 *   若把本开关与"回调丢失"一起模拟，则由 `advance` 的 **3 s 超时**兜底。
 * - **产品构建里必须为 `false`**，它会拦掉一切 Stage 切换，连正常出舱都进不去。
 *
 * 单独打开它**验不到"能再次走进门"**：`requestSurface` 是先 `closeStage()` 再 `openStage()`，
 * 关 Stage 成功而开失败时舱内 Stage 已经没了，门也跟着销毁。要复现 BUG-0236 那个
 * "Stage 还在、门却永远锁死"的形态，必须配 [DEBUG_FAIL_STAGE_CLOSE]。
 */
const val DEBUG_FAIL_STAGE_OPEN = false

/**
 * S3 故障注入：让 `closeStage()` **不真关、并返回失败**（配合 [DEBUG_FAIL_STAGE_OPEN] 用）。
 *
 * 两者一起打开 = "切换半途失败、舱内 Stage 仍然活着" —— 这才是 BUG-0236 的原始形态
 * （Stage 还在，门停在 PENDING，玩家对着门走却再也出不去）。只有这个形态能验
 * "锁复位之后**还能再走一次**"。
 *
 * **不加**这一条时，关 Stage 是成功的，失败后回到 2D 首页面板、门随 Stage 一起销毁 ——
 * 那种情况验的是"降级到首页"，不是"门解锁"。
 *
 * **产品构建里必须为 `false`**。
 */
const val DEBUG_FAIL_STAGE_CLOSE = false

/**
 * S3 故障注入：把 Stage 切换的**结果回调丢掉**（模拟"回调永远不会到"）。
 *
 * 用来验 `CabinPortalRig.advance` 里的 **3 s 超时**慢路径：只有它能在回调丢失时解锁。
 * 必须配 [DEBUG_FAIL_STAGE_OPEN] + [DEBUG_FAIL_STAGE_CLOSE]（否则 Stage 已销毁，
 * 超时 tick 没有机会跑）。
 *
 * **产品构建里必须为 `false`**。
 */
const val DEBUG_DROP_STAGE_SETTLED = false

/**
 * P4 取证用：把舱外门**绕 Y 轴多转 180°**（`A2` 面朝出舱点）。
 *
 * 模拟器上眼睛移不动（KB C89），而 `A2` 侧判据是"从背面看不到透传、看到自己这侧的地表"。
 * 转 180° 让同一双眼睛落在 `A2` 侧，一次截图就能判完 —— 这是**调试后门**，
 * 不得进产品路径（`first-principles.mdc` §四）。
 */
    const val DEBUG_PAIRED_PORTAL_DOOR_FLIP = false

/**
 * 舱内**直立矩形门**是否参与产品路径。
 *
 * 2026-12-06 用户决定："去掉直立矩形传送门，退化到地面放置的圆形出舱传送盖"。
 * 于是门退出产品：hud-4 不再有「传送门」一行，`advanceCabinDoor` 也不再建门
 * （出舱走地面圆盖 + 中央 HUD 弹窗，回舱走地表光束 + 中央弹窗）。
 *
 * 为什么保留而不删：舷窗成对 Portal（P4 取证）与门共用同一套配对 / 穿越 / 光幕机制，
 * 删门要连那套取证工具一起重做，属于另一轮的结构性清理。
 * 打开它 = 回到 2026-12-05 的产品态（停靠后按墙面摆门、可穿行）。
 *
 * **产品构建里必须为 `false`**。
 */
const val DEBUG_CABIN_DOOR = false

/**
 * ADR-0017 探针 A：**两块 Portal 共用同一个世界**（决定后续能否把 6 个世界合成 1 个）。
 *
 * 见 [`universe/PortalWorldShareProbe.kt`](../java/com/spacetraveler/universe/PortalWorldShareProbe.kt)。
 * 通过判据：两个窗面各出各的清屏色 + 世界里的白色标记可见。**产品构建里必须为 false**。
 */
const val DEBUG_PORTAL_SHARE_WORLD_PROBE = false

/**
 * ADR-0017 探针 B：**多岛窗面**（一块窗面网格里两个互不相连的方块）。
 *
 * 决定 P1 退路（每面墙一个 Portal + 该墙所有舷窗并集轮廓）是否可行。
 * 判据：两块都出图、中间缝隙不出图。**产品构建里必须为 false**。
 */
const val DEBUG_PORTAL_DISJOINT_MASK_PROBE = false

/**
 * 背景切换（闪光遮挡）演示：开局 [SKY_SWAP_DEMO_DELAY_SECONDS] 秒后**自动发起一次切换**。
 *
 * ## 为什么需要它
 *
 * 换背景的真实入口是「设置里的画质切换」，而模拟器的空间面板收不到可靠的指针事件
 * （KB C13），点不到那个选项；闪光壳只在切换的 0.3 s 内可见，空间层截图也抓不到（KB C20）。
 * 于是这条链路在模拟器上**没有任何自动验证手段** —— 只能由帧循环自己发起一次。
 *
 * 演示动作本身是"把当前贴图再指一次"（不换内容）：目的不是看画面变化，
 * 而是让日志走完 `背景切换开始 → 背景切换已执行`，并证明
 * ① 闪光壳建得出来（`背景闪光壳已装上`）、② 切换后窗内照常渲染、③ 壳能自己降回透明。
 *
 * **产品构建里为 false。**
 */
const val DEBUG_SKY_BACKDROP_DEMO = false

/**
 * 虚空档演示：开局把**最近的那个星系团**当作"所在团"，强制切到虚空档（纯黑底 +
 * 团成员星系 + 深空层增亮）。
 *
 * ## 为什么需要它
 *
 * 虚空档的真实入口是"跃迁途中把油门拉回来"（空中退出），而模拟器的空间面板拖不动滑杆
 * （KB C13），这条链路没法自动跑。验收对象却是**画面内容**（"跳出星系后看到这个团的
 * 其他星系，而不是一片黑"），与"怎么到达那里"无关 —— 所以直接把那一档摆出来。
 *
 * ## 它伪造什么、不伪造什么
 *
 * 只看窗外：不改 `WarpLocation`、不改飞行状态、不改面板文字（层级链仍是真实所在）。
 * 日志前缀 `VOID-SKY`，含每个成员星系与团中心方向的角距（度）与半角（度）。
 *
 * **产品构建里必须为 false。**
 */
const val DEBUG_VOID_SKY_DEMO = false

/**
 * 程序化档演示：开局挑**第一个不是银河系的星系**，强制切到程序化档（现场烘一张天图）。
 *
 * ## 为什么需要它
 *
 * 程序化档的真实入口是"跃迁进另一个星系的行星系"，要求先锁定星系内目标、
 * 充能 3 s、再飞完跃迁 —— 模拟器没有可自动化的输入链路（KB C13），
 * 而这一档要验收的恰恰是**画面内容**（有没有一条带、核球、尘埃，亮暗是否对得上 Leinert 锚点），
 * 与"怎么到达"无关。
 *
 * ## 它伪造什么、不伪造什么
 *
 * 只看窗外：不改 `WarpLocation`、不改飞行状态、不改面板文字。
 * 日志前缀 `GALAXY-SKY`，含烘焙耗时、缓存状态、绑定成功与否。
 *
 * **产品构建里必须为 false。**
 */
const val DEBUG_PROCEDURAL_SKY_DEMO = false

/**
 * 抵达逼近（阶段 E）演示：开局先让窗外那颗调试恒星**退到起点**，0.5 s 后再走一遍
 * 真实的抵近动画，并每 0.2 s 打一行 `APPROACH-DEMO` 读数。
 *
 * ## 为什么需要它
 *
 * 真实入口是"跃迁抵达后退出跃迁的那 1.4 s"，要先锁定目标、充能 3 s、飞完跃迁 ——
 * 模拟器没有可自动化的输入链路（KB C13）。而阶段 E 要判断的是
 * **"距离真的变了、光球实体真的被挪了"**，与"怎么到达那里"无关，
 * 所以直接把那条时间线摆出来跑一遍。
 *
 * ## 前提
 *
 * 必须同时打开 [DEBUG_START_IN_FRONT_OF_STAR]，否则窗外没有恒星层可动（演示会自己打一行
 * "没有星体层"后停下）。
 *
 * **产品构建里必须为 false。**
 */
const val DEBUG_APPROACH_DEMO = false

/** 编辑期反复重建 `MeshResource` 的开销与释放探针（R3）。 */
const val DEBUG_MESH_REBUILD_PROBE = false

/**
 * S0 探针 A/B：地形网格的**资源预算**（`debug/probe/surface/TerrainMeshBudgetProbe.kt`）。
 *
 * 打开后每次进 Stage 会依次量：
 * 625 / 5,329 / 37,249 顶点规模的 `createWithMeshModel` 与 `replaceWithMeshModel` 耗时，
 * 以及"一次建 8 个环网格"的总耗时。日志前缀 `S0-MESH`。
 *
 * **它决定两件事**：① 地形能不能"每环一个网格、块进出时整环重写"；
 * ② 8 个环是能在下降过程摊掉，还是必须提前预热。
 * 全程只建资源、跑完立刻 `close()`，但仍会短时占用 SPR 池（ADR-0009），
 * 跑完建议冷启动一次模拟器。验证完置回 `false`。
 */
const val DEBUG_TERRAIN_BUDGET_PROBE = false

/**
 * P2 探针：星系 3D 模型（底盘面 + 6 k 星点，单 mesh 单图集）建出来摆到眼前。
 *
 * 打开后进 Stage 时会在后台线程烘一张 256² 底盘、采一份 6 k 点云，然后建**一件**
 * 混合几何（`MeshResource.createWithMeshModel`，实测 0.5–1.0 s）摆在眼睛正前方 5 m 处。
 * 日志前缀 `GALAXY-MODEL-PROBE`，建件读数前缀 `WARP-APPROACH`。
 *
 * **它决定三件事**：① 一个 mesh 混"盘面 + 星点"平台接不接受；
 * ② 加法混合 + 不写深度能不能把星点叠在盘面上；③ 点云投影与烘进底盘的倾角是否重合
 * （判据：星点必须落在底盘亮带上，浮在盘外就说明两条推导没对上）。
 *
 * **产品构建里必须为 false**：建件会掉帧，它还占着 6 k 星点的显存。
 *
 * 2026-11-16：P2 验收已完成（ADU 见 ADR-0022 §2.2 步骤 1），默认改回 false。
 * 需要重跑底盘取证时临时改 true，并按 `docs/changes/2026-11-16-galaxy-disk-add-blending.md`
 * 的探针摆位（`PROBE_EYE_HEIGHT_COMPENSATION_M`）判读。
 */
const val DEBUG_GALAXY_MODEL_PROBE = false

/**
 * S0 探针 C/D：把窗外天球的**背景壳半径**从产品的 10 m 放大到这个值（米），0 = 不放大。
 *
 * ## 为什么这条必须实测
 *
 * 平台**没有 `CameraComponent`**，拿不到 Portal 相机的近 / 远平面（`universe-visuals.md` §1.1）。
 * 而"真实天体大小"方案要求地形画在远处，背景壳必须跟着放大到
 * 1.5 × 远壳视距 = 60 km（`design/landing-and-terrain.md` §8.2）。
 * 如果远平面小于 60 km，窗外会**整片变黑**——那时甲方案不成立，只能退回
 * "保持小壳 + 背景球不写深度、最先画"（§8.1 乙）。这条没有别的判定方式。
 *
 * ## 判据（日志 → 截图）
 *
 * | 现象 | 结论 |
 * | --- | --- |
 * | `图层=3/3` 且窗外仍有银河带 + 星点 | 远平面 ≥ 60 km，甲方案可行 |
 * | 日志全对、窗外全黑 | 远平面不足（甲不成立） |
 * | 银河带在、星点没有 | 某个几何层没建出来，查 `PORTHOLE-SPACE` 的失败日志 |
 *
 * 实测值取 [DEBUG_SKY_RADIUS_M]，日志前缀 `EDITOR-HOST: [S0]` 与 `PORTHOLE-SPACE`。
 * **产品构建里必须是 0f**（0 表示用 `PORTHOLE_SKY_RADIUS_M` 的 10 m）。
 *
 * 2026-11-17 临时改为 1000f：T3 真几何第一档（`t3-terrain-implementation-plan.md` §8 步 3）
 * 要把壳扩到 1 km 才能让贴地地形块（真实米制）落在壳内；1 km 已由 KB C71 复测可用。
 * 验证完几何链路后按 §8 步 6 再扩到 40 km 档。
 *
 * **2026-11-17 夜间：D 完整档按 §8 步 6 扩到 40 km**（当时的 `GROUND_DRAW_CEILING_M`）。
 * 判据见 `changes/2026-11-17-sky-shell-40km.md`：太空段星空三层照常、
 * 贴地地形块落在壳内、PSS 增量可接受。回退只需把本值改回 1000f。
 *
 * 注意本值**不跟** `GROUND_DRAW_CEILING_M` 走：后者 2026-11-30 已抬到 100 km，
 * 而天球壳半径只需覆盖"窗内星点/银河带要落多远处"，两者判据不同。
 */
const val DEBUG_SKY_RADIUS_M = 1000f

/**
 * S0 探针 C 的**判定通道**：把窗内 Portal 的清屏色改成纯洋红（`SOLID_COLOR`）。
 *
 * ## 为什么需要它
 *
 * 平台不暴露相机，远平面只能靠"窗内还画不画得出东西"反推。
 * 但模拟器的空间层不是每帧都进截图（KB C20），"看到黑"既可能是黑帧也可能是被裁光。
 * 把清屏色换成洋红之后两种情况在像素上彻底分开：
 *
 * | 连拍里洋红像素 | 结论 |
 * | --- | --- |
 * | > 0（出现窗区一块洋红） | 背景球**被远平面裁掉** → 60 km 壳不成立 |
 * | = 0，而星空帧有内容 | 背景球正常渲染 → 远平面 ≥ 60 km |
 *
 * 与 [DEBUG_SKY_RADIUS_M] 配套使用：单开本开关、半径仍是 10 m 时应看到**一点洋红都没有**，
 * 那是这条判据的正对照。验证完必须置回 `false`（洋红会盖住真实画面）。
 */
const val DEBUG_PORTAL_BACKGROUND_PROBE = false

/** 渲染层探针（R4）：边框带 / 窗面 / 轮廓线 / 控制点，以及原地换形状。 */
const val DEBUG_PORTHOLE_RENDER_PROBE = false

/**
 * 头姿调试日志：每 1 s 打一行 `HMD-TRACK: pos=... forward=...`。
 *
 * 为什么需要它：`HMDTrackingProvider` 在模拟器里位置恒为零（KB C34），但**旋转是否跟着
 * 模拟器视角动**没测过。这条日志用来判定"把物体摆到玩家眼前"能不能在模拟器里验收：
 * 打开后在模拟器窗口里拖动鼠标转视角，看 `forward` 是否变化。
 * 只读头姿、不产生任何行为。**产品构建里为 false。**
 */
const val DEBUG_HMD_TRACKING_LOG = false

/**
 * 平板指针事件诊断（排查"触摸拖拽经常没反应"）。
 *
 * 打开后，`tablet/PointerProbe.kt` 会在**四层**各挂一个只读探针
 * （面板根 → 滚动列 → 轮盘 / 滑块），每个手势只打 2–3 行：
 * `PTR[标签] 按下 / 越过slop / 结束`。用来分辨三种现象相同的故障：
 *
 * | 缺哪一行 | 结论 |
 * | --- | --- |
 * | 连「面板根 按下」都没有 | 平台没把事件送进 Compose（KB C13 / §3.1） |
 * | 有「按下」，没有「越过slop」 | 起拖门槛（`touchSlop`）被面板像素密度放大了 |
 * | 有「越过slop」，`FLIGHT-INPUT` 轴值不动 | 我们自己的轴值计算有问题 |
 *
 * 探针**不消费任何事件**，不改变被测行为；每行还带 `slop=…px(≈…mm)`，
 * 其中的毫米数是面板上的物理位移（1 px = 0.8 mm）。
 *
 * ⚠️ **2026-11-01 已验收并置回 false**：起拖门槛从平台的 64 px（51.2 mm）换成
 * `PanelDrag.PANEL_DRAG_THRESHOLD_PX`（4 px = 3.2 mm），轮盘 / 滑块 / 滚动全部改为
 * 自写手势（`tablet/PanelDrag.kt`）。根因证据见该文件的类注释。
 */
const val DEBUG_TABLET_POINTER_LOG = false

/**
 * GPU 行星表面探针（`debug/probe/surface/PlanetSurfaceGpuProbe.kt`）。
 *
 * 打开后每次进 Stage 会在眼睛正前方摆一块**着色器现画的行星表面**（31 个端口全喂真参数），
 * 用来判"这条路径出图对不对"：圆盘位置、海洋 / 大气 / 气巨带纹、配色与光照。
 *
 * ## 它用的是哪一版着色器（2026-11-16 实测）
 *
 * **模拟器可编译版**（`planetSurfaceLite.glsl`，材质 `MATERIAL_PATH_LITE`）。
 * 真机版（`planetSurface.glsl`）在模拟器上**一挂上就冻住渲染线程**：
 * `RenderWatchdog` 的 `lastRenderTime` 停在挂上那一帧不再前进，30 s 后平台连同 systemui
 * 一起重启（KB C73）。真机版只能在真机上验，而且它的高度场与碰撞同源，不能换。
 *
 * ## 用法
 *
 * 打开后重装，然后用调试指令切换：
 * - `surface gpu` / `surface gpu on|off`：状态 / 显隐；
 * - `surface gpu preset near|far|gas`：近地曲壳带 / 整颗行星 / 气巨；
 * - `surface gpu debug 0..26`：0 正常、1 高度灰度、2 法线色、3 天空、4 纯品红、
 *   5 参数体检、6 太阳方向、7 云量、8 命中距离、9 陆地细节体检（细节倍率 / 坡度岩石 / 临边大气）、
 *   14 常量色管线、15 视线方向、16 眼→球心方向、17 窗心方向、18 贴图连线阶段（P0）、19 节点图 uv 对拍（P1）、
 *   20 DEM 高程灰度 / 21 DEM 灰度 ×0.5 / 22 整幅 DEM 预览（P2，ADR-0024）、
 *   26 逐片元参数 `fragPos`（BUG-0154 取证：R = x+0.5、G = y+0.5）。
 *
 * 日志前缀 `SURFACE-GPU-PROBE`。**产品构建里必须为 false**。
 *
 * 2026-11-17 已复位为 `false`：验收做完后它一直开着，模拟器上眼睛正前方会留一块
 * 着色器现画的地表四边形（截图里那块"天空 + 地平线 + 地形"的板）。
 * 需要再验时改成 true 重装即可，**不要让它进交接时的默认状态**。
 *
 * 2026-11-23 又发现它被留在 `true`（P2 DEM 标定那轮忘了复位），玩家侧表现是
 * "悬空的一块深绿地表格子、中间一团蓝（海）"——见 BUG-0181。再次复位为 `false`。
 *
 * 2026-11-29 第三次置 `true`：定位 BUG-0154（30 km 窗内是谁在画）。
 * 读数：品红 18.96% 全帧（GPU 窗面在画）、`debug 17` 命中 80.7%、`debug 0` 暖沙 (206,189,166)
 * vs `debug 3` 天空 (132,167,190) ⇒ **30 km 画的是地表**，原症状不复现（见 BUG-0154 §11.3）。
 * 取证完已复位 `false` 并重装。
 */
const val DEBUG_PLANET_SURFACE_PROBE = false

/**
 * DEM 贴图**传递函数标定**：把 DEM 换成一条 256 级灰阶斜坡（临时取证用，产品构建必须为 false）。
 *
 * ## 它解决什么
 *
 * P3 要把 `probeDemColor.r` 反解成米，前提是知道「源图灰度 g → 着色器里的 r」这条映射。
 * 只靠真实高程图看不出来：那张图里"哪块该是多少灰"要靠对拍，误差与地形混在一起。
 * 换成斜坡之后，`debug 22` 的每一列就是一个已知 g ⇒ 一张截图即可读出整条曲线。
 *
 * ## 怎么做
 *
 * 打开后 [EarthDemTexture] 不解码 `height_2048.png`，而是生成 256×256 的水平斜坡
 * （第 x 列灰度 = x，所有行相同）。配 `surface gpu debug 22` 截图，
 * 采样每个纹素列的中心，得到 `g → 屏幕亮度`；再用 `debug 21`（`r * 0.5`）判
 * 「减半发生在材质空间还是屏幕空间」，从而确定屏幕亮度 → r 的编码方向。
 *
 * 判据与结论见 ADR-0024 §13。**标定完成后必须置回 `false`**，否则舷窗拿到的是假高程。
 *
 * 2026-11-22 标定已完成（见 BUG-0154 §10.8）：`debug 20` 读数 135/255 = u 0.528，
 * 与 `land 100 2 23 10` 的经度 10°E（(10+180)/360 = 0.528）逐位吻合 ⇒ 置回 `false`。
 */
const val DEBUG_DEM_RAMP = false



/*
 * 2026-12-05：`DEBUG_IMMERSIVE_STAR_MAP` 已删除。
 * 星图模式改为读玩家设置（`ImmersiveChartSettings.mode`），组合根在装配时判定一次。
 * 理由见 BUG-0281 与 `docs/design/immersive-star-map.md` §12。
 */
