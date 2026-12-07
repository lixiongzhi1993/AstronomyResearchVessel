package com.spacetraveler.surface

import com.spacetraveler.math.Vec3

/**
 * 地形摆位用的**视点**（米，Stage 坐标）—— 两个坐标分量各有自己的来源。
 *
 * ## 为什么不是一个点
 *
 * `TerrainSurfaceRig.placeTerrainRoot` 的公式是
 * `地形根位置 = 视点 + 指向球心 × 离地高度`，也就是说**视点的高度就是"船"的高度**。
 * 但窗外世界拿不到"船"，只能拿到两个候选点：
 *
 * | 候选 | 水平分量 | 竖直分量 | 能不能当"船" |
 * | --- | --- | --- | --- |
 * | 舷窗窗心 | ✅ Portal 只画窗平面之外的内容，按眼睛摆会把地形摆进房间 | ❌ 比船体高 1.86 m | 否 |
 * | 眼睛 | ❌ 眼睛在房间侧，离窗平面 1.8 m | ❌ 比船体高 1.05 m | 否 |
 * | **船体接触面** | — | ✅ `离地` 就是从这个面往下量 | 只有竖直 |
 *
 * 所以取**窗心的水平 + 接触面的竖直**：水平决定"哪一块地形居中"（Portal 裁切口径），
 * 竖直决定"地面画在多低"（飞行口径）。用窗心的 y 会让整片地形抬高
 * `窗心高度 − 接触面高度`，日志却仍然报正确的 `离地` —— 见
 * [BUG-0238](../../../../../../../docs/bugs/BUG-0238-terrain-datum-uses-window-center.md)。
 *
 * ## 单位与坐标系
 *
 * - 入参与返回都是**米、Stage 坐标**（原点在玩家脚下、Y 向上、−Z 为正前方）。
 * - [contactPlaneY] 是船体接触面在该坐标系里的高度（当前恒为 `0`，见调用处的常量）。
 *
 * @param windowCenterM 最近舷窗的窗心（米）；`null` = 这一帧没有任何舷窗
 * @param eyePositionM 眼睛位置（米）；只在 [windowCenterM] 为 `null` 时提供水平分量
 * @param contactPlaneY 船体接触面高度（米，Stage 坐标）
 * @return 摆位视点：水平来自窗心（没有窗时来自眼睛），竖直恒为 [contactPlaneY]
 */
fun terrainPlacementViewpointM(
    windowCenterM: Vec3?,
    eyePositionM: Vec3,
    contactPlaneY: Float,
): Vec3 {
    val horizontalSourceM = windowCenterM ?: eyePositionM
    return Vec3(horizontalSourceM.x, contactPlaneY, horizontalSourceM.z)
}
