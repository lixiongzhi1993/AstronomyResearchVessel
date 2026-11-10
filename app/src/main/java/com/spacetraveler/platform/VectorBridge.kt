package com.spacetraveler.platform

import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3

/**
 * 本项目几何类型 `Vec3` 与 SDK `Vector3` 之间的**唯一**换算处。
 *
 * ## 为什么集中在一个文件
 *
 * `modular-decoupling.mdc` 规定 SDK 类型只能在适配层出现：
 *
 * ```
 * 表现层 → 领域层（room / universe，只用 Vec3）→ 适配层（本文件 + 各 renderer，碰 Vector3）
 * ```
 *
 * 领域层算完后交给 ECS / 材质之前，必须在这里转一次。换算逻辑本身只有"逐分量拷贝"，
 * 集中放一处的好处是：以后 SDK 换了类型（或加了单位约定），只需要改这一个文件。
 */

/** SDK 向量 → 本项目向量（单位约定相同：米，Stage 坐标）。 */
fun Vector3.toVec3(): Vec3 = Vec3(x = x, y = y, z = z)

/** 本项目向量 → SDK 向量（单位约定相同：米，Stage 坐标）。 */
fun Vec3.toVector3(): Vector3 = Vector3(x, y, z)

/**
 * SDK 向量 → 双精度向量。
 *
 * 星体摆位按**双精度**算（`StarLayerLayout.placementOf`）：半径 = `tan(半角) × 距离`，
 * 而距离里混着"眼睛到窗心"这种 1e0 量级与"天球半径"这种 1e1 量级的小数，
 * 用单精度在 1000 px 的圆面上能看到一像素级的椭圆。
 */
fun Vector3.toDoubleVec3(): DoubleVec3 = DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble())

/**
 * 单精度向量 → 双精度向量（`Vec3` 是 `Float`）。
 *
 * 空间项目里"米"的量级从 1e0 到 1e7，`Float` 在 1e7 只剩 1 m 分辨率（ADR-0003 §4），
 * 所以只要进入高度 / 张角 / 地形这类计算就立刻升双精度。这里是唯一入口。
 */
fun Vec3.toDoubleVec3(): DoubleVec3 = DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble())

/** 双精度向量 → SDK 向量（最后交给 ECS 时才降精度）。 */
fun DoubleVec3.toVector3(): Vector3 = Vector3(x.toFloat(), y.toFloat(), z.toFloat())

/**
 * 双精度向量 → 本项目单精度向量。
 *
 * 只用于"量级本来就小"的量（窗面轴向、窗心相对偏移，都是米级）。
 * 需要跨 1e7 米量级计算的（星体摆位、地表高度）**不要**用它，那条路必须保持双精度。
 */
fun DoubleVec3.toVec3(): Vec3 = Vec3(x.toFloat(), y.toFloat(), z.toFloat())

