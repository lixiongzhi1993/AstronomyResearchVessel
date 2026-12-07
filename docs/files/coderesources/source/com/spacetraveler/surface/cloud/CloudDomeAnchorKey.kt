package com.spacetraveler.surface.cloud

import com.spacetraveler.math.DoubleVec3

/**
 * 云缓存键里的**落点格**：把锚点方向量化到约 1.8° 的格子（火星上约 106 km）。
 *
 * ## 为什么必须量化
 *
 * 云的形状固定在**天体坐标系**里（种子 → 云场）。贴地时要把当地 ENU 的方向换到天体坐标系，
 * 用的就是落点 ENU。按精确锚点做键的话，飞船每动一点就重建一次云（贴图版是 768×193 个像素的
 * 体积步进）；而格内最多差 1.8° 的换基误差，远小于云斑本身的角尺度，看不出来。
 *
 * ## 为什么这个函数在两处都要用
 *
 * 顶点色云穹顶与贴图云穹顶是同一片云的两种画法，缓存键必须**逐位一致**：
 * 两边各写一份量化就会在"切换实现时偶然命中 / 偶然不命中"，表现为云突然换一片。
 *
 * @param direction 锚点方向（天体坐标系单位向量）
 * @return 三个量化分量散列成的键
 */
internal fun cloudDomeAnchorKeyOf(direction: DoubleVec3): Long {
    val cellX = Math.round(direction.x * CLOUD_DOME_ANCHOR_CELLS)
    val cellY = Math.round(direction.y * CLOUD_DOME_ANCHOR_CELLS)
    val cellZ = Math.round(direction.z * CLOUD_DOME_ANCHOR_CELLS)
    return (cellX * 73856093L) xor (cellY * 19349663L) xor (cellZ * 83492791L)
}

/**
 * 量化格数：32 格 ⇒ 每格约 1.8°（火星上约 106 km）。
 *
 * 依据见 [cloudDomeAnchorKeyOf] 的注释：格内换基误差远小于云斑角尺度，
 * 而格数再大就会让"飞船动一点就重建一次云"。
 */
private const val CLOUD_DOME_ANCHOR_CELLS = 32.0
