package com.spacetraveler.starmap.adapter

import com.pico.spatial.core.math.Vector3
import com.spacetraveler.starmap.StarMapSandbox

/**
 * 星图桌（Tripo 生成的 GLB）的**尺度与摆位**换算，全部集中在这里。
 *
 * ## 为什么单独一个文件
 *
 * 这张桌子有四层尺度叠在一起，任何一层写错都表现为"桌子比球大/小一圈"或
 * "控制面板悬在半空"，而截图看不出是哪一层错：
 *
 * 1. **模型原始尺度**（GLB 里的米）：y ∈ [−0.500, +0.500]，桌面半径 0.411、
 *    桌面上表面在 y = +0.339（距桌底 0.839）。量测脚本与结论见
 *    `docs/resources/starmap/hologram_table.md`。
 * 2. **平台渲染放大**：`Entity.loadSuspend` 出来的 glTF 实测按约 **2 倍**渲染（BUG-0060），
 *    所以 `TransformComponent` 里的缩放要再乘 [TABLE_MODEL_RENDER_SCALE]。
 * 3. **工程尺度**：桌面半径必须等于 [StarMapSandbox.TABLE_RADIUS_M]（球直径 = 桌面直径）。
 * 4. **落地**：桌子底部要落在地板上，即沙盘根节点的 `−CENTER_HEIGHT_M`。
 *
 * 第 3 层推出"模型米 → 世界米"的倍率 [tableModelWorldScale]，第 2 层再把它换算成
 * 实体缩放的写法 [tableModelTransformScale]。**两者不是同一个数**，混用会让桌子
 * 大一倍或小一半 —— 这是本文件存在的唯一理由。
 */

/** 星图桌 GLB 的 assets 路径（`asset://` 是平台的 assets scheme）。 */
internal const val TABLE_MODEL_ASSET = "asset://starmap/hologram_table_v2.glb"

/**
 * 平台渲染放大系数的倒数。
 *
 * **2026-11-13 复核：GLB 实体的 `TransformComponent.setScaleVector` 正常生效**，
 * 不再需要这张桌子除以 2。复核方法：把本常量设成 0.5 后重装，桌子的桌面明显降到
 * 球的下方（桌面与雷达盘之间空出 0.4 m 的缝），说明缩放确实按比例作用；
 * 而 `BUG-0060` 里"GLB 渲染约 2 倍"是设置平板壳体那一次的现象，不能套到这张桌子上。
 *
 * 保留这个常量是为了留一个"整张桌子再缩放"的旋钮，默认 1.0。
 */
internal const val TABLE_MODEL_RENDER_SCALE = 1.0f

/** 模型原始高度（模型米，GLB 里 y 的跨度）：1.000。 */
internal const val TABLE_MODEL_RAW_HEIGHT_M = 1.0f

/** 模型原始尺度下桌面（雷达屏上表面）距桌底的高度（模型米）：0.841（实测 0.3406 + 0.5）。 */
internal const val TABLE_MODEL_RAW_TOP_M = 0.8406f

/** 模型原始尺度下桌面圆盘半径（模型米）：0.411。 */
internal const val TABLE_MODEL_RAW_TOP_RADIUS_M = 0.411f

/**
 * 模型原始尺度下侧屏（承载虚拟操作界面的那块斜屏）的**面心**，模型坐标系。
 *
 * ⚠️ **2026-11-14 起这张 GLB 已经被切掉了这块屏**（`tools/tripo3d/strip_console.py`
 * 产出 `hologram_table_v2.glb`）。保留这组读数是为了留证：它记录的是**原始 v1** 的量测，
 * 供 `docs/resources` 与换模型时对照。
 *
 * 实测它并不在桌沿，而是立在桌面中圈正上方（桌面半径 0.411、桌面上表面 y = 0.339），
 * 离桌轴只有 0.10 m —— 这就是用户那天说的「小控制屏在桌子正中间」。
 */
internal val TABLE_MODEL_CONSOLE_CENTER = Vector3(-0.028f, 0.430f, -0.096f)

/**
 * 原始 v1 侧屏的法线（模型坐标系，单位向量）：朝玩家（+Z）且上仰约 11.5°。
 *
 * ⚠️ 同样只对**原始 v1** 成立，v2 已不含这块屏；面板姿态改由
 * [StarMapConsoleMount] 的桌沿凸台决定。
 */
internal val TABLE_MODEL_CONSOLE_NORMAL = Vector3(0.12f, 0.20f, 0.97f).normalize()

/**
 * 模型米 → 世界米的倍率（已含"球直径 = 桌面直径"这条设计约束）。
 *
 * 以**桌面半径**对齐而不是以桌子总高对齐：半径对齐能让"球直径 = 桌面直径"在任何
 * 一张新模型上继续成立，总高只是结果。
 */
internal fun tableModelWorldScale(): Float =
    StarMapSandbox.TABLE_RADIUS_M / TABLE_MODEL_RAW_TOP_RADIUS_M

/**
 * 写进 `TransformComponent` 的缩放。
 *
 * = [tableModelWorldScale] × [TABLE_MODEL_RENDER_SCALE]（平台把 GLB 放大 2 倍）。
 */
internal fun tableModelTransformScale(): Float =
    tableModelWorldScale() * TABLE_MODEL_RENDER_SCALE

/**
 * 模型**中心**在沙盘根节点下的 y（米）。
 *
 * GLB 原点在几何中心，所以"桌底落在 −CENTER_HEIGHT_M"要换算成中心高度：
 * `−CENTER_HEIGHT_M + 模型高/2`。
 */
internal fun tableModelCenterY(): Float =
    -StarMapSandbox.CENTER_HEIGHT_M + TABLE_MODEL_RAW_HEIGHT_M * tableModelWorldScale() * 0.5f

/**
 * 雷达屏圆盘的高度（沙盘根节点下，米）。
 *
 * 桌面上表面再抬 [RADAR_FACE_LIFT_M]：与桌面共面会 z-fighting（同一深度两个面互相闪）。
 * 抬得不够（< 1 mm）会被桌面的三角形遮住 —— 2026-11-13 第一版用 0.339 当桌面高度，
 * 实际桌面在 0.3406，圆盘整个埋进了桌子，屏幕上一点绿都看不到。
 */
internal fun radarFaceY(): Float =
    -StarMapSandbox.CENTER_HEIGHT_M +
        TABLE_MODEL_RAW_TOP_M * tableModelWorldScale() +
        RADAR_FACE_LIFT_M

/** 雷达屏圆盘离桌面表层的抬升（米）。4 mm：既不出缝，又不会低一毫米就整块埋进桌子。 */
internal const val RADAR_FACE_LIFT_M = 0.004f

/** 雷达屏圆盘半径（米）：桌面半径的 94%，留一圈白色金属桌沿。 */
internal fun radarFaceRadiusM(): Float = StarMapSandbox.TABLE_RADIUS_M * 0.94f

/** 雷达屏圆盘在沙盘根节点下的位置（米）。 */
internal fun radarFacePosition(): Vector3 = Vector3(0f, radarFaceY(), 0f)

/**
 * 桌面（雷达屏）上表面在沙盘根节点下的 y（米）。
 *
 * 沙盘中心在桌面上方 `球半径 + 悬浮间隙`，所以桌面就在 `−(球半径 + 悬浮间隙)`。
 * 桌沿凸台、面板高度都以它为基准 —— 所有"离桌面多高"的读数都写在这里减，不要各写一份。
 */
internal fun tableTopLocalY(): Float =
    -StarMapSandbox.MODEL_RADIUS_M - StarMapSandbox.HOLOGRAM_FLOAT_GAP_M
