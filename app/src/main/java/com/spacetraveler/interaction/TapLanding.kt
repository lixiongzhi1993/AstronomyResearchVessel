package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/**
 * 一块**可点面板**的几何（纯值，米）。
 *
 * 与绘制共用同一份：中心、正面朝向、上方向、宽高全部来自"这一帧真的画出来"的面板姿态，
 * 不要重新推一遍（两份真值源必然漂移成"看得见点不中"，BUG-0020 / BUG-0300）。
 *
 * @param centerM 面板中心（Stage 坐标，米）
 * @param toEye 正面朝向（指向观察者，不必归一化）
 * @param upAxis 面板上方向（不必归一化，与 [toEye] 不平行）
 * @param widthM 面板宽（米，> 0）
 * @param heightM 面板高（米，> 0）
 */
data class TapPanelPlane(
    val centerM: Vec3,
    val toEye: Vec3,
    val upAxis: Vec3,
    val widthM: Float,
    val heightM: Float,
)

/**
 * 落点解析用的是**哪一条依据**。
 *
 * 这个枚举是 BUG-0307 的取证口径：同一帧里"平台给的行实体"与"落点反推的行"是否一致，
 * 直接决定"看着第 N 行点到第 N+1 行"是几何问题还是落点问题。
 */
enum class TapLandingBasis {

    /** 平台 `SpatialTapValue.targetEntity` 直接给了行实体（H8 行拆实体之后的主路径）。 */
    TARGET_ENTITY,

    /** 平台没给到行实体，用三维落点投到面板上反推（兜底）。 */
    PANEL_POINT,

    /** 两条都不可用（落点在面板外 / 没有面板几何）。 */
    NONE,
}

/**
 * 一次点击落在面板上的解析结果。
 *
 * @param u 面板内横向归一化位置 0..1（无面板几何时为 `NaN`）
 * @param v 面板内纵向归一化位置 0..1，上→下（无面板几何时为 `NaN`）
 * @param rowIndex 命中的行下标（0 起，从最上面一行数）；解析不出行时 `null`
 * @param basis 行下标是从哪条依据来的
 */
data class TapLanding(
    val u: Float,
    val v: Float,
    val rowIndex: Int?,
    val basis: TapLandingBasis,
) {
    /** 落点是否落在面板矩形内（含厚度带）。 */
    val onPanel: Boolean get() = basis != TapLandingBasis.NONE || u.isFinite()

    /** 一行读数（日志 / 调试回执用）。 */
    fun describe(): String =
        "uv=(${"%.2f".format(u)},${"%.2f".format(v)}) 行=${rowIndex?.let { (it + 1).toString() } ?: "—"}" +
            " 依据=${basis.name}"
}

/**
 * 面板命中的厚度半带（米，局部）。
 *
 * 平台给的是碰撞盒表面上的点，而碰撞盒厚度由 `attachInteractableSurface` 决定；
 * 0.05 m 覆盖"落在正面 / 背面 / 边缘"三种情况，又不会穿过 1 m 外的另一块面板。
 */
const val TAP_PANEL_DEPTH_TOLERANCE_M: Float = 0.05f

/**
 * **落点 → 行**的唯一解析入口（纯函数，零 SDK，JVM 可测）。
 *
 * ## 为什么必须"targetEntity 优先"
 *
 * 平台的捏合激活半径**不读我们配的 collider**（KB 06 §4.7 官方原文），所以
 * "平台说点中了"与"落点在面板的哪个像素"是两件事。眼追有系统性偏差时，
 * `position` 反推出来的行会整体偏低一格（BUG-0307 真机现象）。
 * 把每一行拆成独立实体之后，平台会直接告诉我们"点到了哪一行"——
 * 那条依据不受落点偏差影响，所以**有就优先用**，`uv` 反推退化为兜底。
 *
 * ## 两条依据不一致时怎么办
 *
 * 这条函数**不替调用方裁决**：它把 [TapLanding.basis] 与 [TapLanding.rowIndex] 一起返回，
 * 调用方（或调试读数）负责比对"targetEntity 行"与"uv 反推行"。
 * 在这里偷偷二选一，会让"到底哪条错了"永远查不出来。
 *
 * @param targetEntityRow 平台 `targetEntity` 对应的行下标（适配层按实体 id 查表得到）；
 *   `null` = 平台没给到行实体
 * @param pointM 平台落点（Stage 坐标，米）
 * @param panel 面板几何；`null` = 这块面板这一帧没画出来（不可点）
 * @param rowOfV 由纵向归一化位置查行下标；`null` = 这块面不分行
 * @return 解析结果；两条依据都不可用时 `rowIndex=null`、`basis=[TapLandingBasis.NONE]`
 */
fun tapLandingResolve(
    targetEntityRow: Int?,
    pointM: Vec3?,
    panel: TapPanelPlane?,
    rowOfV: ((Float) -> Int?)? = null,
): TapLanding {
    val uv = if (pointM != null && panel != null) panelUvOf(panel, pointM) else null
    val rowFromPoint = uv?.let { rowOfV?.invoke(it.v) }
    // 平台给的行实体优先：它不经过落点几何，天然不受眼追偏差影响
    val row = targetEntityRow ?: rowFromPoint
    val basis = when {
        targetEntityRow != null -> TapLandingBasis.TARGET_ENTITY
        uv != null -> TapLandingBasis.PANEL_POINT
        else -> TapLandingBasis.NONE
    }
    return TapLanding(
        u = uv?.u ?: Float.NaN,
        v = uv?.v ?: Float.NaN,
        rowIndex = row,
        basis = basis,
    )
}

/**
 * 三维落点 → 面板内归一化坐标（纯函数）。
 *
 * 与 `SurfaceProjection.projectOnSurface` 同一套约定（`u` 左→右、`v` 上→下），
 * 区别是这里只需要一个"这一帧画出来的面板姿态"，不关心面板来自 HUD / 平板 / 播放条。
 *
 * @param panel 面板几何
 * @param pointM 落点（Stage 坐标，米）
 * @return 面板内归一化坐标；落在矩形外或厚度带外时 `null`
 */
fun panelUvOf(panel: TapPanelPlane, pointM: Vec3): SurfacePoint? {
    if (!(panel.widthM > 0f) || !(panel.heightM > 0f)) return null
    val toEye = panel.toEye.normalized()
    if (toEye == Vec3.ZERO) return null
    val up = panel.upAxis.normalized()
    if (up == Vec3.ZERO) return null
    val offset = pointM - panel.centerM
    val depth = Vec3.dot(offset, toEye)
    if (abs(depth) > TAP_PANEL_DEPTH_TOLERANCE_M) return null
    val right = Vec3.cross(up, toEye).normalized()
    if (right == Vec3.ZERO) return null
    val alongRight = Vec3.dot(offset, right)
    val alongUp = Vec3.dot(offset, up)
    val halfWidth = panel.widthM * 0.5f
    val halfHeight = panel.heightM * 0.5f
    if (abs(alongRight) > halfWidth || abs(alongUp) > halfHeight) return null
    return SurfacePoint(
        u = (alongRight / panel.widthM + 0.5f).coerceIn(0f, 1f),
        v = (0.5f - alongUp / panel.heightM).coerceIn(0f, 1f),
    )
}
