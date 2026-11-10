package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3

/**
 * 一颗星尘的**一段光条**，坐标是 **Stage 轴向、相对窗心**（米）。
 *
 * 父空间约定与 Portal 世界根一致：原点在窗心、轴向与 Stage 相同。
 * P1 起不再烘在窗面局部；实体只需叠残余刚体运动，不必再乘窗面旋转。
 *
 * ## 为什么放在领域层
 *
 * 它是模型层的输出契约（`StarDustField.bakeForWindow` 的返回值），渲染层只是消费者。
 * 定义在这里，`navigation` 就不必反向依赖 `universe`（`modular-decoupling.mdc` 的依赖方向）。
 *
 * ## 方向为什么逐颗不同
 *
 * `v_rel(p) = −(v + ω × p)` 是位置的函数，所以**没有任何一个整层朝向能表达它**。
 * 几何必须按帧重烘（40 Hz），渲染层只叠两次重烘之间的残余刚体运动。
 *
 * @param tail 光条尾端（相对运动的上游，旧位置）
 * @param head 光条头端（相对运动的下游，当前位置）
 * @param intensity 亮度 0–1。能量守恒下长拖尾会更暗；整体亮度另由材质基色承担
 */
data class StarDustStreak(
    val tail: Vec3,
    val head: Vec3,
    val intensity: Float,
)
