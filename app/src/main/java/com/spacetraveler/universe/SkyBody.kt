package com.spacetraveler.universe

import com.spacetraveler.math.Vec3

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
 *   （赤道系 → Stage 坐标）。天球旋转由 `navigation/SkyFlightRig` 统一施加，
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
) {
    /**
     * 是否是**恒星**（有光球的那一类）。
     *
     * 保留成派生属性而不是字段：调用方读它时想表达的是"按恒星画"，
     * 而"能不能画真球"是另一件事（[SkyBodyKind.isSystemCenter]），两者对黑洞 / 中子星
     * 恰好相反 —— 它们要真球，但不是恒星。
     */
    val isStar: Boolean get() = kind == SkyBodyKind.STAR

    /** 两个天体是否几乎在同一条视线上（调试 / 去重判断用，单位度）。 */
    fun angularSeparationDegrees(other: SkyBody): Float = angularDistanceDegrees(direction, other.direction)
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
        get() = this == STAR || this == NEUTRON_STAR || this == BLACK_HOLE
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
    }
