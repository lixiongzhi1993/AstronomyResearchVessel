package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.adapter.BodyDiscSkin

/**
 * 天空里一个**几何天体**（恒星 / 致密中心天体 / 行星 / 星系）：方向 + 角半径 + 颜色 + 类型。
 *
 * ## 为什么单独一层，而不是直接拿 `Planet` 去画
 *
 * `Planet` 描述的是**物理量**（半径以地球半径计、质量、温度），
 * 而渲染需要的只有三件事：**往哪个方向看、张多大角、什么颜色**。
 * 中间的换算（物理半径 → 角半径、恒星温度 → 颜色）必须能**脱离 SDK 单测**，
 * 所以在这里先落成纯数据，再由 `BodyImpostorMesh` 转成 SDK 的顶点。
 *
 * 与 `DeepSkyMesh` 的分工完全一致（那边是 `DeepSkyObject` → 四边形）。
 *
 * ## 单位约定（改这里之前先读）
 *
 * - [direction]：**天球单位方向**，与 `WarpTarget.direction` 同一个坐标系
 *   （赤道系 → Stage 坐标）。天球旋转由 `navigation/adapter/SkyFlightRig` 统一施加，
 *   本类不做任何姿态运算。
 * - [halfAngleDegrees]：**半角**（度），不是直径。四边形半边长的角。
 * - [red] / [green] / [blue]：**已经乘过亮度**的顶点色（0–1），
 *   与 `StarPointMesh` 同样的约定：强度编码在色值里、alpha 恒为 1，
 *   这样加法混合无论按 `rgb×a` 还是 `rgb` 实现结果都一致。
 *
 * @param direction 天球单位方向（不要求严格归一，使用前会归一化）
 * @param halfAngleDegrees 半角（度）；已包含显示下限，不代表物理张角
 * @param red 顶点色红分量（0–1，已含亮度）
 * @param green 顶点色绿分量（0–1，已含亮度）
 * @param blue 顶点色蓝分量（0–1，含亮度）
 * @param kind 天体类型。**不要再用"是不是恒星"这一个布尔量**：黑洞 / 中子星要画真球，
 *   但它们的表面不是光球（没有米粒、没有黑子、边缘没有日珥），见 [CenterBodySurface]
 * @param label 天体名（HUD / 拾取用）
 * @param sunDirectionStage **从这颗天体指向主星**的天球单位方向；`null` = 不画昼夜相位。
 *   行星是**被照亮**的球，画它必须知道光从哪边来（见 [PlanetPhase]）；
 *   恒星 / 星系自己发光，没有"相位"这一说，所以它们留 `null`。
 *   注意方向是**从天体出发**（不是从眼睛出发）：`SystemSkyFromCruise` 由系内局部坐标
 *   `主星位置 − 天体位置` 算出，两只眼睛看到的是同一份数据。
 *   **模长必须是 1**：`BodyImpostorMesh` 拿它直接做三个点积，模长会等比缩放亮度
 *   （生产方 `SystemSkyFromCruise.localToStage` 负责归一化，见 BUG-0066）。
 */
data class SkyBody(
    val direction: Vec3,
    val halfAngleDegrees: Float,
    val red: Float,
    val green: Float,
    val blue: Float,
    val kind: SkyBodyKind,
    val label: String,
    val sunDirectionStage: Vec3? = null,
    /**
     * 这个光点对应**哪一个可锁定目标**（`WarpTarget.id`）；`null` = 只是装饰光点。
     *
     * ## 为什么要有它
     *
     * 窗外天体与锁定目标表是两份数据，旧约定靠**位置**对齐（"中心在前、行星按半长轴升序"）。
     * 那种约定在只有一个生产者时勉强成立，一旦多出卫星（母行星 + 卫星是两级的），
     * 位置错一格就会把"月球的视方向"配到"木星"这个 id 上 —— 玩家指着月亮锁到木星。
     *
     * 现在由**生产者**自己写 id，`systemBodyTargetsOf` 按 id 取，位置只作兜底。
     * 中心天体写 `centerDesignationOf(systemId)`（恒星级代号），行星 / 卫星写自己的名字 ——
     * 与 `WarpTarget.id` 的生成规则逐字相同。
     */
    val bodyId: String? = null,
    /**
     * 这颗天体在窗外圆面（T0）上用**哪个图集槽**画。
     *
     * 六个槽：`GENERIC`（只有强度，颜色靠顶点色）/ `EARTH`（真实反照率）/ `GAS_GIANT` /
     * `ICE_GIANT` / `DESERT` / `ICE`（后四个是程序化烘进图集的底色 + 条带）。
     * 真实地球用 [BodyDiscSkin.EARTH]；其余**由
     * [com.spacetraveler.universe.BodyDiscSkinRules] 按 `PlanetKind` 与气候带决定** ——
     * 生产者（`SystemSkyFromCruise` / `SystemSkyLayout`）只调那条规则，
     * `BodyImpostorMesh` 只负责把 UV 平移进槽里，装配逻辑完全不区分天体。
     */
    val discSkin: BodyDiscSkin = BodyDiscSkin.GENERIC,
    /**
     * **物理**半角（度，`asin(R/d)`，**不截断**）；`null` = 生产者没留这一份。
     *
     * ## 为什么必须单独记
     *
     * [halfAngleDegrees] 是**显示**半角：它被生产者夹过下限（恒星 0.6° / 行星 0.35°）
     * 又截过 60°（`SystemSkyLayout.MAX_HALF_ANGLE_DEG`）。渲染分级（方案
     * `docs/design/render-target-tiers-and-leg-pacing.md` §4.1 R1）判层级必须用物理值：
     * 拿显示值判，一颗物理 0.01° 的远星会被当成 0.6° 的 `PLATE`，`POINT` / `BLOB`
     * 两档永远选不中，`SHELL` / `WORLD` 又只在截断边缘恰好可达。
     *
     * 判据与探针各用各的：层级用 [effectivePhysicalHalfAngleDegrees]，
     * 摆位 / HUD 用 [halfAngleDegrees]，`RENDER-TARGET` / `TIER-SWITCH` 两个值都打（R17）。
     */
    val physicalHalfAngleDegrees: Float? = null,
) {
    /**
     * 是否是**恒星**（有光球的那一类）。
     *
     * 保留成派生属性而不是字段：调用方读它时想表达的是"按恒星画"，
     * 而"能不能画真球"是另一件事（[SkyBodyKind.isSystemCenter]），两者对黑洞 / 中子星
     * 恰好相反 —— 它们要真球，但不是恒星。
     */
    val isStar: Boolean get() = kind == SkyBodyKind.STAR

    /**
     * 判层级用的**物理**半角（度）。
     *
     * 有 [physicalHalfAngleDegrees] 就用它；老快照 / 生产者没写时退回 [halfAngleDegrees]
     * （宁可把显示值当物理值，也不要因为 `null` 让整颗天体从分级里消失）。
     */
    val effectivePhysicalHalfAngleDegrees: Float
        get() = physicalHalfAngleDegrees ?: halfAngleDegrees

    /** 两个天体是否几乎在同一条视线上（调试 / 去重判断用，单位度）。 */
    fun angularSeparationDegrees(other: SkyBody): Float = angularDistanceDegrees(direction, other.direction)

    /**
     * 这个光点是不是行星 / 卫星表里名叫 [bodyName] 的那一颗。
     *
     * ## 为什么不能只比 [label]（BUG-0117）
     *
     * `label` 是**显示名**：虚拟行星系（生成器产出的那些 `(虚拟)未知…`）里它是
     * `VirtualDesignation.planetNameOf(...)` 的代号，而 `Planet.name` 是
     * `"$systemId $letter"`（例：`debug-planet-ahead-4-0 c`）——**两者不是同一个串**。
     * 只比 `label` 的调用方（T2 曲壳带的天体认领曾这么写）在虚拟系里永远匹配不到行星，
     * 于是曲壳带对整个生成宇宙都不进入，窗外面停在画不动的球面代理上。
     *
     * 身份键由生产者写在 [bodyId]（与 `WarpTarget.id` 同规则）；**有 `bodyId` 时就只认它**，
     * 只有老快照（`bodyId == null`）才退回比 `label`——这正是 `systemBodyTargetsOf`
     * 已经采用的口径（"生产者自己写的那一份"优先，位置 / 名字只作兜底）。
     *
     * @param bodyName 行星 / 卫星的 `name`（生成器或星表给的那一个）
     * @return 同一颗天体时为 `true`
     */
    fun matchesBodyName(bodyName: String): Boolean = bodyId?.equals(bodyName) ?: (label == bodyName)

    /**
     * 这个光点是不是名叫 [name] 的那一颗 —— **显示名与生产者名两种口径都收**。
     *
     * 只给"调用方两头都可能是不同来源"的**只读**路径用（调试读数、调试指令解算）：
     * 圆面的 key 是生产者名（`Planet.name`），调试指令传的是显示名，两边都会找同一个方法。
     * 领域判定（代理认领 / 航线校验 / T2 认领）仍然只许用 [matchesBodyName]：
     * 那里"两种都收"会把显示代号误当成身份键，正是 BUG-0117 / BUG-0180 的老路。
     *
     * @param name 显示名**或**生产者给的天体名
     * @return 任一口径命中时为 `true`
     */
    fun matchesLabelOrBodyName(name: String): Boolean = label == name || matchesBodyName(name)
}

/**
 * 一个 [SkyBody] 的类型。
 *
 * ## 为什么必须区分黑洞 / 中子星
 *
 * 2026-11-02 之前只有一个 `isStar` 布尔量，于是黑洞与中子星被当成"不是恒星的发光点"，
 * 抵达时和其它 impostor 一样画成一张 14° 的纸板。但它们**是行星系的中心天体**
 * （`WarpTargetKind.isSystemCenter`），抵达时必须出现在窗外正前方、而且角径有 14° ——
 * 纸板在 12° 以上边缘永远是直的（`BodyImpostorMesh` 文件头）。
 *
 * 所以类型分成三类信息：**怎么画表面**（[isStar] / 致密天体 / 星系光斑）、
 * **能不能走真球与逼近**（[isSystemCenter]）、**能不能锁定**（由 `WarpTargetKind` 管）。
 *
 * @param label 中文名（日志用）
 */
enum class SkyBodyKind(val label: String) {

    /** 恒星：有光球（米粒 / 黑子 / 临边昏暗 / 日冕 / 日珥）。 */
    STAR("恒星"),

    /** 中子星：高温平滑表面，没有米粒与日珥；热辐射光晕仍在。 */
    NEUTRON_STAR("中子星"),

    /** 黑洞：可见光只有阴影（近黑圆面）+ 吸积盘亮环，没有光球。 */
    BLACK_HOLE("黑洞"),

    /** 白矮星：高温致密表面（约 12 000 K），没有米粒与日珥；热辐射光晕仍在。 */
    WHITE_DWARF("白矮星"),

    /** 行星：小角径圆盘，永远走 impostor。 */
    PLANET("行星"),

    /** 星系 / 星系核球：深空层的光斑，不是球体。 */
    GALAXY("星系"),
    ;

    /**
     * 是否是**行星系中心天体**（恒星 / 中子星 / 黑洞）。
     *
     * 判据：抵达这类系统时，中心天体必须出现在船头正前方，且角径会到 14°
     * （`SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG`）。所以它们**要真球 + 抵达逼近**，
     * 行星与星系都不在这一类里。
     *
     * 与 `WarpTargetKind.isSystemCenter` 同义，但这里判的是"窗外画什么"，
     * 那边判的是"锁定与 HUD 读什么" —— 两层各自需要，不能互相 import。
     */
    val isSystemCenter: Boolean
        get() = this == STAR || this == NEUTRON_STAR || this == BLACK_HOLE || this == WHITE_DWARF
}

/**
 * 行星系中心天体的类型 → 窗外要画的类型。
 *
 * 三个分支一一对应，没有"回落到恒星"的兜底：`SystemCenterKind` 只有这三种，
 * 加了第四种时这里编译不过，比默默画成太阳更安全。
 *
 * @param centerKind 系统生成器给出的中心天体类型
 */
fun centerKindToSkyBodyKind(centerKind: SystemCenterKind): SkyBodyKind =
    when (centerKind) {
        SystemCenterKind.STAR -> SkyBodyKind.STAR
        SystemCenterKind.NEUTRON_STAR -> SkyBodyKind.NEUTRON_STAR
        SystemCenterKind.BLACK_HOLE -> SkyBodyKind.BLACK_HOLE
        SystemCenterKind.WHITE_DWARF -> SkyBodyKind.WHITE_DWARF
    }
