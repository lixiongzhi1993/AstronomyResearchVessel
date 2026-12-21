package com.spacetraveler.starmap

import kotlin.math.abs

/**
 * 一份光点网格对应的**内容签名**：这份顶点是按哪一份取景、哪一版示踪算出来的。
 *
 * 为什么要单独抽出类型：光点层有两个出口（[com.spacetraveler.starmap.adapter.StarMapRig]
 * 里的"创建"与"替换"），旧实现只在"替换"那一侧记账，于是
 *
 * 1. 创建失败（开局视半径下光点全被像素下限筛掉）时没有任何标记，
 *    `dotsMesh == null` 被当成"不用重建"⇒ 光点层永不出现（BUG-0210）；
 * 2. 替换算出来是空云时同样不记账 ⇒ 每个上传闸门都白跑一次后台生成。
 *
 * 两个出口写同一份签名，判据就只有一处 [starMapNeedsRebuild]。
 *
 * @param zoom 放大倍数（[StarMapScale.mapZoom]）；与位置一起决定顶点坐标
 * @param focusMpc 建这份顶点时的焦点（Mpc）
 * @param level 层级（可观测宇宙 / 星系 / 行星系）
 * @param galaxyPgc 星系层锁定的宿主星系；其余层为 `null`
 * @param showsWholeSystem 这一帧画的是整颗行星系（恒星 + 轨道）而不是光点云
 * @param fillRevision 示踪（类星体 / 统计延续）版本号；补齐类星体后必须重建
 */
data class StarMapRebuildSignature(
    val zoom: Double,
    val focusMpc: ChartVector,
    val level: StarMapLevel,
    val galaxyPgc: Int?,
    val showsWholeSystem: Boolean,
    val fillRevision: Int,
)

/**
 * 放大倍数相对漂移多少算"内容变了"。
 *
 * 5%：沙盘半径 0.34 m ⇒ 光点位移约 17 mm，远大于 1 px（≈ 0.5 mm），看得见；
 * 再小就会在联动的一帧里反复记账。
 */
internal const val DOTS_REBUILD_ZOOM_TOLERANCE: Double = 0.05

/**
 * 焦点漂移多少算"内容变了"，单位是**当前视半径的比例**。
 *
 * 12%：整张沙盘直径只容得下 2 个视半径，漂 12% 已经是肉眼可见的错位。
 */
internal const val DOTS_REBUILD_FOCUS_TOLERANCE: Double = 0.12

/**
 * 从取景与示踪版本算出内容签名（纯函数，可在 JVM 里测）。
 *
 * @param catalog 星表；只用来读"瞄准圈咬住了哪颗星系"
 * @param view 取景快照
 * @param fillRevision 示踪版本号
 */
fun starMapSignature(
    catalog: ChartCatalog,
    view: StarMapView,
    fillRevision: Int,
): StarMapRebuildSignature {
    val lock = StarMapLockReader.read(catalog, view)
    return StarMapRebuildSignature(
        zoom = StarMapScale.mapZoom(view),
        focusMpc = view.focusMpc,
        level = view.level,
        galaxyPgc = lock.galaxyPgc ?: lock.clusterPgc,
        showsWholeSystem = StarMapScale.showsWholeSystem(catalog, view.focusMpc, view.viewRadiusMpc),
        fillRevision = fillRevision,
    )
}

/**
 * 已有网格的签名 [built] 与当前取景 [current] 是否已经"内容不同"到需要重建。
 *
 * 纯函数：只比较签名，不读平台对象。`built == null`（还没建过任何网格）视为需要重建 ——
 * 这正是"开局空云 ⇒ 实体没建"之后**必须能补建**的那条判据（BUG-0210）。
 *
 * @param built 现有网格的签名；`null` = 还没有网格
 * @param current 当前取景的签名
 * @param viewRadiusMpc 当前视半径（Mpc）；焦点容差按它取比例
 */
fun starMapNeedsRebuild(
    built: StarMapRebuildSignature?,
    current: StarMapRebuildSignature,
    viewRadiusMpc: Double,
): Boolean {
    if (built == null) return true
    val zoomDrift = if (built.zoom > 0.0) abs(current.zoom / built.zoom - 1.0) else 1.0
    if (zoomDrift > DOTS_REBUILD_ZOOM_TOLERANCE) return true
    val focusDrift = (current.focusMpc - built.focusMpc).length()
    if (focusDrift > viewRadiusMpc * DOTS_REBUILD_FOCUS_TOLERANCE) return true
    return current.level != built.level ||
        current.galaxyPgc != built.galaxyPgc ||
        current.showsWholeSystem != built.showsWholeSystem ||
        current.fillRevision != built.fillRevision
}
