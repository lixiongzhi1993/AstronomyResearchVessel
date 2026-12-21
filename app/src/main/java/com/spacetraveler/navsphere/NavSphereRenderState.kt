package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 一帧导航球要画成什么样（**只含渲染需要的东西**，不含"谁写它"）。
 *
 * 组合根每帧把飞行状态、设置、干扰圈算成这个对象，两个渲染端照着写 ECS：
 *
 * | 渲染端 | 在哪 | 谁看得见 |
 * | --- | --- | --- |
 * | 房间侧 | Stage 场景（`adapter/NavSphereRig`） | 半径落在房间里的那部分，直接看见 |
 * | 窗外侧 | 每扇舷窗的 Portal 世界（`adapter/NavSpherePortalLayer`） | 半径超出房间的那部分，只能透过舷窗看见 |
 *
 * 放在领域层（不在 `adapter/`）是因为**两端共用同一份数据**：一旦各存一份，
 * 房间里的准星与窗外的准星就会对不上（姿态/半径/圈的轴各写一套是最典型的漂移来源）。
 *
 * ## 一场两旋（ADR-0015 §4.3）
 *
 * 球面上的东西分两类，**不要用同一个旋转**：
 *
 * | 元素 | 绑定谁 | 用哪个 |
 * | --- | --- | --- |
 * | 准星、锚点模型（飞船自身位姿） | 飞船 / 锚点模型 | [modelAttitude]（`Δ`） |
 * | 逃逸圈（宇宙方位） | 宇宙方位 | [skyRotation]（`R`） |
 *
 * 圈用 `Δ` 会跟着船转（"往哪逃"就不成立了）；准星用 `R` 会让模型在房间里乱拧。
 * 旧的单一 `attitude` 让两者只能选一个，于是圈漏乘了天球旋转（BUG-0034）。
 *
 * ## 贴地带：`R` 不是飞行姿态（2026-12-09）
 *
 * 贴地（T2 曲壳带 / T3 地形）时，窗外星空层被 `GroundSkyOrientation` 整体换成
 * `R_ground`（天球 → Stage 的**当地地平线基**）。导航球上那两个"宇宙方位"层
 * （逃逸圈 / 目标光点）必须与窗外同基，否则会被飞行姿态多转一次：
 * 船上仰 65° 时圈心会从当地天顶甩到地平线附近，看起来就是"圈画反了、朝向地面"。
 * 取值统一走 [navSphereSkyRotation] —— 不要在调用点自己写 `?:`。
 *
 * **但"同基"只到这一步为止**：窗外那条线画在哪，是靠"喂预补偿过的顶点"实现的，
 * 不是靠把整个导航球换成 `R_ground`。目标光点的**层旋转**必须留在飞行基
 * （见 [targetSkyRotation]），否则贴地带会出现"船头对准目标、光点偏出 19°"
 * （2026-12-14 需求 1，模拟器稳定复现）。判据：**准星与光点必须同基**，
 * 而准星跟的是 `Δ`（`Δ = R_flight·A`），所以光点也只能落在 `R_flight·d` 上。
 *
 * @property centerM 球心（米，Stage）：= 飞船锚点模型的位置
 * @property modelAttitude 模型姿态 `Δ`（船体 → 房间）：准星与锚点模型用
 * @property skyRotation 天球旋转 `R`（天球 → 房间）：逃逸圈用（圈轴在天球坐标里）
 * @property targetSkyRotation 目标光点层的旋转（天球 → 房间）：**必须是飞行基 `R_flight`**，
 *   不能用贴地覆盖 `R_ground`（2026-12-14 需求 1）。默认跟随 [skyRotation]，
 *   只有"贴地覆盖已生效"时才需要显式分开。
 * @property radiusM 球半径（米），会被 [NavSphereSpec.clampRadius] 钳制
 * @property anchorVisible 是否显示锚点模型（设置项；隐藏时也不能抓）
 * @property linesVisible 是否画球面线条（准星 / 逃逸圈）；`hud hide` 或整层隐藏时 `false`
 * @property escapeAxisUniverseDirection 逃逸圈轴（**天球坐标**）；`null` = 不在干扰范围，不画圈
 * @property escapeHalfAngleDegrees 逃逸圈半角（度）
 * @property escapeAligned 船头是否已经落进圈内（决定圈的颜色）
 * @property targetMarkers 本帧要画光点的目标（天球方向 + 距离）；空 = 不画光点
 *   —— 方向是**物理天球方向**（与 `WarpTarget.direction` 同基），摆放由 [targetSkyRotation] 负责。
 * @property targetBadges 本帧要画的指向箭头（已按权重分档、已剔除可见区内的目标）
 * @property targetVisibleHalfAngleDegrees 目标可见范围（半角，度）；只用于预览圆与状态行
 * @property targetVisiblePreviewActive 是否正在拖"目标可见范围"滑块（拖时画出预览圆）
 * @property targetReadout 准星右侧的锁定读数（简名 / 距离）；`null` = 没有锁定，整块字不画
 * @property warpHint 准星下方的跃迁提示（`跃迁准备` / `跃迁升级 x 秒`）；`null` = 整块隐藏
 */
data class NavSphereRenderState(
    val centerM: Vec3,
    val modelAttitude: FlightQuat,
    val skyRotation: FlightQuat,
    /**
     * 目标光点层的旋转（天球 → 房间）。
     *
     * ## 为什么它与 [skyRotation] 可以不同（2026-12-14 需求 1）
     *
     * 用户原话：「行星系下飞船准星朝向目标天体飞行时，目标光点不在准星环中间」。
     * 模拟器实测（地球贴地 100 m、锁定火星后 `face body 4`，`target angle` 读 夹角=0.00°）：
     * `球心夹角=19.16°`、`眼位夹角=15.73°` —— 船头指得正，光点却明显偏出准星洞口。
     *
     * 机制：准星跟 `Δ`，而 `Δ = R_flight · A`（`ADR-0015` 的不变式 `R = Δ·A⁻¹`）。
     * 光点画在 `R · d_sky` 上，于是"船头对准目标（`d_sky = A·(−Z)`）时点落在准星里"
     * **只在 `R = R_flight` 时成立**。贴地带 [skyRotation] 被换成 `R_ground`
     * （窗外星空要跟地平线走），两条判据随即差出 `R_ground⁻¹·R_flight` 的转角。
     *
     * 逃逸圈那条用的是"喂预补偿过的轴"（[escapeAxisInSky]），结果同样是世界方向；
     * 目标光点这里换成"整层用一个单独的旋转"，少一层预补偿、少一处能写错的地方。
     */
    val targetSkyRotation: FlightQuat = skyRotation,
    val radiusM: Float,
    val anchorVisible: Boolean,
    val linesVisible: Boolean,
    val escapeAxisUniverseDirection: Vec3?,
    val escapeHalfAngleDegrees: Float,
    val escapeAligned: Boolean,
    val targetMarkers: List<NavTargetMarker> = emptyList(),
    /**
     * 本帧的**虚拟目标**（绕行途中的"先飞这里"）；`null` = 没有绕行，不画。
     *
     * 与 [targetMarkers] 同基：顶点直接进光点层那份网格（虚线圆环 + 到真目标的虚线），
     * 层旋转同样是 [targetSkyRotation]。来源见 [NavDetourWaypoint]。
     */
    val detourWaypoint: NavDetourWaypoint? = null,
    val targetBadges: List<NavTargetBadge> = emptyList(),
    val targetVisibleHalfAngleDegrees: Float = NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES,
    val targetVisiblePreviewActive: Boolean = false,
    val targetReadout: NavTargetReadout? = null,
    val warpHint: NavWarpHint? = null,
) {
    companion object {
        /**
         * 逃逸圈的**顶点轴向**：把一个 Stage（世界）方向换成导航球天球层的坐标。
         *
         * ## 契约（BUG-0145 第 3 次复现的结构性修法）
         *
         * 逃逸圈在项目里有**两根**，它们必须落在**同一个世界方向**上：
         *
         * | 圈 | 顶点坐标 | 谁转到 Stage |
         * | --- | --- | --- |
         * | 窗外那条（`PortholeSpace.showEscapeRing`） | Stage 方向 | 已经转好（BUG-0145 §4） |
         * | 导航球那条（[escapeAxisUniverseDirection]） | 天球方向 | 实体乘 [skyRotation] |
         *
         * 于是导航球这条只能喂 `skyRotation⁻¹ · stageAxis`。喂 Stage 方向 = 少转一次
         * （圈被甩到地平线一侧）；喂"飞行姿态基的天球方向" = 多转/错基一次（圈翻到脚下）。
         * 两种错都出现过，所以这里收成一个纯函数，由 JVM 锁钉住"两根圈同向"。
         *
         * ## 为什么挂在伴生对象上（而不是文件级函数）
         *
         * 调用点（组合根）本来就要 import 本类，挂在这里可以让"圈轴只在渲染态这一个
         * 类型下定义"这件事在调用点可见，也少一条只为它存在的顶层 import ——
         * 组合根的结构规模是有预算闸的（`HostBudgetRules`），一个纯函数不值得占一条。
         *
         * ## 退化处理
         *
         * `stageAxis` 为零 / 非有限，或结果长度过小（四元数坏掉）时返回 [Vec3.FORWARD]：
         * 圈画在一个确定的方向上，而不是掷一个 NaN 给 SDK。
         *
         * @param stageAxis 逃逸圈在世界（Stage）里的轴向，**背离天体**（不必单位化）
         * @param skyRotation 导航球这一帧的天球旋转（天球 → Stage），取自 [navSphereSkyRotation]
         * @return 天球坐标下的轴向（单位向量）
         */
        fun escapeAxisInSky(stageAxis: Vec3, skyRotation: FlightQuat): Vec3 {
            val axis = stageAxis.normalized()
            if (axis.lengthSquared() < 0.5f || !axis.x.isFinite() || !axis.y.isFinite() || !axis.z.isFinite()) {
                return Vec3.FORWARD
            }
            val rotated = skyRotation.conjugate().rotate(axis).normalized()
            return if (rotated.lengthSquared() > 0.5f) rotated else Vec3.FORWARD
        }
    }
}

/**
 * 导航球各层这一帧各自画不画（纯数据，可在 JVM 里断言）。
 *
 * @property reticle 准星：跟 [NavSphereRenderState.linesVisible]
 * @property anchorModel 锚点模型：**只看 [NavSphereRenderState.anchorVisible]**
 * @property escapeRing 逃逸圈：线条可见 **且** 有圈轴才画
 * @property targetArrows 目标指向箭头：线条可见 **且** 至少有一支箭头
 * @property targetDots 目标光点：线条可见 **且** 至少有一个目标
 * @property targetVisiblePreview 可见范围预览圆：线条可见 **且** 正在拖滑块
 * @property targetReadout 锁定读数：线条可见 **且** 有锁定目标（`hud hide` 一起收）
 * @property warpHint 准星下方提示：线条可见 **且** 这一帧有提示内容
 */
data class NavSphereLayerVisibility(
    val reticle: Boolean,
    val anchorModel: Boolean,
    val escapeRing: Boolean,
    val targetArrows: Boolean = false,
    val targetDots: Boolean = false,
    val targetVisiblePreview: Boolean = false,
    val targetReadout: Boolean = false,
    val warpHint: Boolean = false,
)

/**
 * 由渲染态算出三层可见性。**两端渲染器都走这里**，不要各自再写一份 `&&`。
 *
 * ## 为什么必须抽成纯函数（BUG-0025）
 *
 * 锚点模型是**房间里的实体**（位姿刚性绑定飞船本体，但它不是本体本身），不是叠加层：`hud hide` 的用途是"拍一张干净的
 * 场景图"，把它和球面线条一起收掉，正好拍不成。这条区别曾经写在注释里、也写在
 * `design/nav-sphere.md` §10 的降级表里，但门控代码仍然写着
 * `linesVisible && anchorVisible` —— 注释对、代码错，且埋在两处 SDK 调用里没法测。
 * 现在把门控收到一个纯函数：
 * `linesVisible = false, anchorVisible = true` ⇒ `anchorModel = true`。
 *
 * @param state 本帧渲染态；`null`（整层不画）时各层全 `false`
 */
fun navSphereLayerVisibility(state: NavSphereRenderState?): NavSphereLayerVisibility {    if (state == null) {
        return NavSphereLayerVisibility(
            reticle = false,
            anchorModel = false,
            escapeRing = false,
            targetArrows = false,
            targetDots = false,
            targetVisiblePreview = false,
            targetReadout = false,
            warpHint = false,
        )
    }
    return NavSphereLayerVisibility(
        reticle = state.linesVisible,
        // 与 linesVisible 解耦：隐藏球面线条不该把锚点模型（飞船位姿的替身）一起藏掉
        anchorModel = state.anchorVisible,
        escapeRing = state.linesVisible && state.escapeAxisUniverseDirection != null,
        targetArrows = state.linesVisible && state.targetBadges.isNotEmpty(),
        targetDots = state.linesVisible && state.targetMarkers.isNotEmpty(),
        targetVisiblePreview = state.linesVisible && state.targetVisiblePreviewActive,
        // 读数与目标光点同一道门：`hud hide` 的用途是拍干净的场景图，字也是叠加层
        targetReadout = state.linesVisible && state.targetReadout != null,
        // 与读数同一道门：不能只藏球面线条而留下准星下方那块字
        warpHint = state.linesVisible && state.warpHint != null,
    )
}

/**
 * 球面线条这一帧到底画不画。**输入只有一个**：显式覆盖值。
 *
 * ## 为什么不再吃 `hudPanelHidden`（2026-12-08 结构性修复）
 *
 * 用户原话：「导航球的准星似乎也被算进玩家 hud 了，会被手势隐藏，玩家 hud 仅那 4 块 hud 显示屏」。
 *
 * BUG-0162（2026-11-21）已把这道门抽成纯函数，但当时的修法只是**加了一个 override**，
 * 默认值仍是 `!hudPanelHidden` —— 也就是"四屏与球面装饰层共用一道门"这件事**没拆掉**，
 * 只是给录像脚本开了一扇后门。于是产品路径（剑指上滑隐藏四屏）必然把准星 / 逃逸圈 /
 * 目标箭头 / 读数一起收掉：这是同一根因的第二次出现。
 *
 * 现在的口径：**四屏显隐只管四块面板**；球面装饰层默认常显，只有显式 `nav lines off`
 * 才收。要"干净场景"就是两条指令（`hud hide` + `nav lines off`），而不是一个布尔带两个后果。
 *
 * ## 与锚点模型同一条原则
 *
 * 锚点模型早就与 `linesVisible` 解耦（见 [navSphereLayerVisibility] 的注释）：
 * 它是房间里的实体，不是叠加层。准星 / 圈 / 标记 / 读数是叠加层，但它们属于**导航球**，
 * 不属于**玩家 HUD 面板组** —— 两个东西归两个开关。
 *
 * @param override `true` / `false` = 显式开 / 关；`null` = 默认开
 * @return 是否画准星 / 逃逸圈 / 目标标记 / 读数
 */
fun navSphereLinesVisible(override: Boolean?): Boolean = override ?: true

/**
 * 线条开关的**人读文本**：`nav status` 的读数与 `nav lines …` 的确认行共用一份。
 *
 * 两处各写一份时出现了 `跟随HUD` / `跟随 HUD` 的差异（2026-11-21 实测），
 * 录像脚本按文本判断状态就会漏匹配，所以收成一个纯函数。
 *
 * @param override `true` / `false` = 显式开关；`null` = 默认（常显）
 * @return 形如 `开（强制）` / `关（强制）` / `开（默认）`
 */
fun navLinesModeText(override: Boolean?): String =
    when (override) {
        true -> "开（强制）"
        false -> "关（强制）"
        null -> "开（默认）"
    }

/**
 * 导航球「宇宙方位」层（逃逸圈 / 目标光点）这一帧该用哪个天球旋转。
 *
 * ## 为什么需要它（2026-12-09 用户报"逃逸圈画反了、朝向地面"）
 *
 * 导航球上只有两片刻的方向跟着**宇宙**走：逃逸圈与目标光点。它们的顶点都是
 * **天球坐标**，画进房间时乘一个旋转 [NavSphereRenderState.skyRotation]。
 *
 * 飞行域里那个旋转就是飞行姿态 `R`；但**贴地带**（T2 曲壳带 / T3 地形）窗外星空层
 * 已经被 `GroundSkyOrientation` 整体换成 `R_ground`（当地地平线基，为了让星星相对
 * 地平线不动）。此时若还乘飞行姿态：
 *
 * - 船上仰时 `R` 与 `R_ground` 差出整个俯仰角，圈心从当地天顶甩到地平线甚至地面以下；
 * - 现象就是"圈翻到脚下 / 画反了"，而 `ring status`（窗外那条圈）读数却完全正常 ——
 *   两条圈读的是两套基，这正是 BUG-0145 的形态在这次换到了导航球上。
 *
 * 判据不是"哪个四元数非空"，而是**窗外星空层用的是哪一个**：贴地覆盖存在时它优先，
 * 与 [com.spacetraveler.porthole.PortholeSpace.appliedSkyRotation] 的取值一致。
 *
 * @param flightRotation 飞行姿态给出的天球旋转 `R`（天球 → Stage，不含贴地覆盖）
 * @param groundOverride 贴地覆盖 `R_ground`；`null` = 没有覆盖（飞行域）
 * @return 与窗外星空层同一个旋转
 */
fun navSphereSkyRotation(
    flightRotation: FlightQuat,
    groundOverride: FlightQuat?,
): FlightQuat = groundOverride ?: flightRotation
