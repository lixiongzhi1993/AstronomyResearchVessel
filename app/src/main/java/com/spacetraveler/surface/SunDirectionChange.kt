package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3

/**
 * 判定"太阳方向这一帧到底变了没有"。
 *
 * ## 为什么需要一条判据（BUG-0169）
 *
 * 太阳方向是**外部光照场**：它只进 uniform，不改变地形几何。所以"变了"必须能就地生效，
 * "没变"必须一个字都不写。判错了两个方向都有代价：
 *
 * - 判成"每帧都变了" → 每帧重写 36 个槽位的 `setParameter`，白烧主线程；
 * - 判成"没变"而实际变了 → 画面按旧太阳着色（2026-11-17 实测：`sun phase` 后整窗地面零响应）。
 *
 * ## 为什么不能直接比浮点相等
 *
 * `sunDirectionOf` 每帧由天体几何与恒星方向重算，浮点末位会抖。精确相等会让一条静止的太阳
 * 每帧都判成"变了"。这里用点积阈值（[SAME_DIRECTION_DOT]）表达"夹角小到看不出来"，
 * 而不是"两个 double 恰好一样"。
 *
 * 纯函数、不依赖平台 SDK，可在 JVM 单测里锁住边界。
 */
object SunDirectionChange {

    /**
     * 判定"方向没变"的点积下限：`0.9999999` ≈ 夹角 **0.026°**。
     *
     * 为什么是 0.026°：太阳盘角径约 0.53°，光照在 0.026° 内的变化远低于一个像素的亮度差；
     * 再收紧（如 1 - 1e-12）会把 double 末位抖动重新判成"变了"，等于没用。
     */
    const val SAME_DIRECTION_DOT: Double = 0.9999999

    /**
     * 两个方向是否"视为同一个太阳方向"。
     *
     * 任一输入退化（长度 < 1e-9）时返回 `false`：退化值不是"同一个方向"，
     * 调用方应把它当成"没有可用太阳"另行处理，而不是静默沿用旧方向。
     *
     * @param previous 上一帧的方向（天体坐标，长度不要求为 1）
     * @param next 本帧的方向（天体坐标，长度不要求为 1）
     * @return `true` = 夹角小于阈值，可视为没变
     */
    fun isSame(previous: DoubleVec3, next: DoubleVec3): Boolean {
        if (previous.length() < 1e-9 || next.length() < 1e-9) return false
        return DoubleVec3.dot(previous.normalized(), next.normalized()) >= SAME_DIRECTION_DOT
    }
}
