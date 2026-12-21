package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3

/**
 * 抓握壳的**可视化图元**：把 [GrabShell] 的凸体近似换成"平台原语能直接画出来"的形状。
 *
 * ## 用途与边界
 *
 * 用于抓握反馈（`grab volume on`）。**不参与任何判定** —— 判定仍走 [GrabShell.gapM]，
 * 这里的图元由同一个壳换算而来，所以"看到的体积"就是"判定的体积"，不是另算一份。
 *
 * 为什么需要它：真机上玩家看到的体积感（半透明块贴不贴住模型）比任何读数都容易判
 * "抓握区是否盖住了模型"。2026-12-09 用户原话：「为所有抓握判定区域增加一个变色滤镜层」。
 *
 * ## 形状口径
 *
 * | 壳 | 图元 | 说明 |
 * | --- | --- | --- |
 * | [GrabShell.Box] | [Box] | 三个轴 + 三个半尺寸，原样搬过来 |
 * | [GrabShell.Sphere] | [Sphere] | 圆心 + 半径 |
 * | [GrabShell.Cylinder] | [Cylinder] | 轴线 + 半高 + 半径 |
 * | [GrabShell.Capsule] | 1 个 [Cylinder] + 2 个 [Sphere] | 圆柱侧面 + 两端半球，**并起来正好是胶囊**（不近似） |
 * | [GrabShell.Compound] | 所有子壳的图元 | 递归展开 |
 *
 * 全部坐标是 **Stage 米**，与 [GrabShell] 同一口径。
 */
sealed interface GrabVolumeShape {

    /**
     * 长方体图元（有朝向）。
     *
     * @param centerM 盒心（Stage 米）
     * @param rightAxis 局部 `+X` 在世界里的方向（单位向量）
     * @param upAxis 局部 `+Y` 在世界里的方向（单位向量）
     * @param forwardAxis 局部 `+Z` 在世界里的方向（单位向量）
     * @param halfExtentsM 三个半尺寸（米）
     */
    data class Box(
        val centerM: Vec3,
        val rightAxis: Vec3,
        val upAxis: Vec3,
        val forwardAxis: Vec3,
        val halfExtentsM: Vec3,
    ) : GrabVolumeShape

    /**
     * 球体图元。
     *
     * @param centerM 球心（Stage 米）
     * @param radiusM 半径（米）
     */
    data class Sphere(val centerM: Vec3, val radiusM: Float) : GrabVolumeShape

    /**
     * 圆柱图元（含两端端盖）。
     *
     * @param centerM 几何中心（Stage 米）
     * @param axisM 轴线方向（单位向量）
     * @param halfLengthM 半高（米）：总高 = 2 × 它
     * @param radiusM 半径（米）
     */
    data class Cylinder(
        val centerM: Vec3,
        val axisM: Vec3,
        val halfLengthM: Float,
        val radiusM: Float,
    ) : GrabVolumeShape
}

/**
 * 一条要画出来的抓握区。颜色取决于当前阶段，解锁后的自锁定部位与即时部位同色。
 *
 * @param partId 部位 id（[GrabCatalog] 的口径；日志与去重都用它）
 * @param charge 蓄力时携带倒计时，已抓住时为空
 * @param shapes 该部位的图元（1–N 个；空表不画）
 * @param opacity 当前不透明度（`0..1`）：`1` = 刚点亮，趋 `0` = 正在淡出
 */
data class GrabVolumeEntry(
    val partId: String,
    val charge: GrabHold.Charge?,
    val shapes: List<GrabVolumeShape>,
    val opacity: Float,
)

/**
 * 把抓握壳展开成可视化图元。
 *
 * 退化（半径 / 半尺寸非正、轴长为零）的子壳直接跳过：画一个零体积的点只会误导观察，
 * 而判定那边对同样的退化返回"判不出"（见 [GrabShell.gapM]），两边口径一致。
 *
 * @return 0–N 个图元（[GrabShell.Compound] 为空时返回空表）
 */
fun GrabShell.volumeShapes(): List<GrabVolumeShape> =
    when (this) {
        is GrabShell.Box ->
            listOf(
                GrabVolumeShape.Box(
                    centerM = centerM,
                    rightAxis = rightAxis,
                    upAxis = upAxis,
                    forwardAxis = forwardAxis,
                    halfExtentsM = halfExtentsM,
                ),
            )

        is GrabShell.Sphere ->
            if (radiusM.isFinite() && radiusM > 0f) {
                listOf(GrabVolumeShape.Sphere(centerM, radiusM))
            } else {
                emptyList()
            }

        is GrabShell.Cylinder ->
            if (radiusM.isFinite() && radiusM > 0f && halfHeightM.isFinite() && halfHeightM > 0f) {
                listOf(GrabVolumeShape.Cylinder(centerM, axisM.normalized(), halfHeightM, radiusM))
            } else {
                emptyList()
            }

        is GrabShell.Capsule -> capsuleShapes(this)

        is GrabShell.Compound -> shells.flatMap { it.volumeShapes() }
    }

/**
 * 胶囊 → 圆柱 + 两端球。
 *
 * 为什么不用"拉长一点的圆柱"顶替：圆柱两头是平面，胶囊两头是半球；
 * 抓握判据在端点附近量的正是半球那一圈，画成平面会让玩家以为"端头外 5 cm 不算"，
 * 而判定其实算。宁可多两个图元，也不让观察结论与判定口径分叉。
 */
private fun capsuleShapes(shell: GrabShell.Capsule): List<GrabVolumeShape> {
    if (!shell.radiusM.isFinite() || shell.radiusM <= 0f) return emptyList()
    val axisVector = shell.bM - shell.aM
    val lengthM = axisVector.length()
    if (lengthM < MIN_CAPSULE_LENGTH_M) {
        // 两端重合 = 没有方向的部件：一个球就够，不是坏数据
        return listOf(GrabVolumeShape.Sphere(shell.aM, shell.radiusM))
    }
    val axis = axisVector * (1f / lengthM)
    val center = shell.aM + axisVector * 0.5f
    return listOf(
        GrabVolumeShape.Cylinder(center, axis, lengthM * 0.5f, shell.radiusM),
        GrabVolumeShape.Sphere(shell.aM, shell.radiusM),
        GrabVolumeShape.Sphere(shell.bM, shell.radiusM),
    )
}

/** 胶囊两端视为同一位置的判据（米）：更短就按球画。 */
private const val MIN_CAPSULE_LENGTH_M: Float = 1e-3f
