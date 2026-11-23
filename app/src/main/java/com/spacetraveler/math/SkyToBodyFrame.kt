package com.spacetraveler.math

/**
 * **天球系 ↔ 天体固定系**的正交映射。
 *
 * ## 为什么必须有这个类型（BUG-0149 根因 C）
 *
 * 同一个"地球表面的一点"在三档里要被画出来：
 *
 * | 档 | 谁在画 | 用哪个系的坐标去查皮肤 |
 * | --- | --- | --- |
 * | T0 | `EarthDiscBake`（圆面贴图） | **必须**是 [toBody] 之后的坐标 |
 * | T1 | `SphereProxy`（顶点色） | 同上 |
 * | T2 / T3 | `SurfaceBandGeometry` / 地形块 | 已经是天体固定系（BUG-0138 修的就是这一层） |
 *
 * 天球系（`SkyBody.direction` 的系）与天体固定系的差别**不只是一个符号**：
 * 系内局部坐标按 `localToStage(v) = right·v.x + up·v.y + forward·v.z` 摊到天球上，
 * `forward = starStageDirection`（到站船头）、`right = cross(+Y, forward)`、`up = cross(forward, right)`。
 * 到站船头取 `(0,0,-1)` 时它就是 `(x,y,z) → (−x, y, −z)` —— 经度整整差 **180°**。
 *
 * 2026-11-20 实测（BUG-0149）：`land 50000000 2 23 10` 把船摆在撒哈拉（23°N / 10°E）上空，
 * `surface where` 读 `纬度=+23.0000° 经度=10.0000°`，而同一帧圆面烘的"中心"是
 * `(−0.16, 0.39, −0.91)` = **23°N / 170°W**（太平洋中部）。船在撒哈拉上空，圆面画的是夏威夷西边。
 *
 * ## 约定
 *
 * - 输入 / 输出都是**方向**（单位向量）；本类只做旋转，不缩放。
 * - [toBody] 与 [toSky] 互为逆（同一个基，两个方向转置）。
 * - 三轴 `(right, up, forward)` 构成正交右手系，见 [isValid]。
 *
 * @param starStageDirection 系内局部 `+Z` 在天球系里的方向（到站船头）；零向量退化为 [Vec3.FORWARD] 的方向
 */
class SkyToBodyFrame(starStageDirection: DoubleVec3) {

    /**
     * 基的 forward 轴（局部 `+Z` 在天球系里的方向，单位）。
     *
     * 零向量时退化为 `(0, 0, −1)`：与 `SystemSkyFromCruise` 的 `Vec3.FORWARD` 兜底同一个值，
     * 保证"没有到站方向"时两处不会得到不同的基。
     */
    val forward: DoubleVec3 =
        starStageDirection.normalized().let {
            if (it.lengthSquared() < 0.5) DoubleVec3(0.0, 0.0, -1.0) else it
        }

    /**
     * 基的 right 轴（局部 `+X` 在天球系里的方向，单位）。
     *
     * `cross(+Y, forward)`：到站船头取 `(0,0,-1)` 时得到 `(−1, 0, 0)`（天球系的 +X 在局部是 −X）。
     * 与 forward 平行到叉积不可用时（判据 [PoleGuard]，**不另写阈值**）改用 `cross(+X, forward)`。
     */
    val right: DoubleVec3 =
        if (PoleGuard.isParallel(forward, DoubleVec3.NORTH_POLE)) {
            DoubleVec3.cross(DoubleVec3.AXIS_X, forward).normalized()
        } else {
            DoubleVec3.cross(DoubleVec3.NORTH_POLE, forward).normalized()
        }

    /** 基的 up 轴（局部 `+Y` 在天球系里的方向，单位）。`cross(forward, right)`。 */
    val up: DoubleVec3 = DoubleVec3.cross(forward, right).normalized()

    /** 三轴是否构成正交右手系（单测与运行期断言用；退化输入时为 `false`）。 */
    fun isValid(): Boolean = DoubleVec3.isOrthonormalRightHanded(right, up, forward)

    /**
     * 天球系方向 → 天体固定系方向（**皮肤 / 地形 / 经纬度用的就是这一套**）。
     *
     * 实现是"把天球向量投影到三个基轴上"：`(v·right, v·up, v·forward)`。
     * 不做归一化 —— 输入是单位向量时输出就是单位向量（旋转保长）。
     *
     * @param skyDirection 天球系方向（不必单位长度）
     */
    fun toBody(skyDirection: DoubleVec3): DoubleVec3 =
        DoubleVec3(
            DoubleVec3.dot(skyDirection, right),
            DoubleVec3.dot(skyDirection, up),
            DoubleVec3.dot(skyDirection, forward),
        )

    /**
     * 天体固定系方向 → 天球系方向（[toBody] 的逆）。
     *
     * @param bodyDirection 天体固定系方向（不必单位长度）
     */
    fun toSky(bodyDirection: DoubleVec3): DoubleVec3 =
        right * bodyDirection.x + up * bodyDirection.y + forward * bodyDirection.z

    /**
     * 把一个**天球系**里的相位基映射成天体固定系里的相位基（逐轴 [toBody]）。
     *
     * ## 为什么不能只映射 outward 再用 `phaseBasisOf`
     *
     * `phaseBasisOf` 会按 `+Y` 重新选参考轴，等于**重算滚转角**。而圆面四边形在屏幕上的
     * u / v 是按天球系的 `phaseBasisOf(−direction)` 摆的（`BodyImpostorMesh.discBasisOf`）：
     * 只映射 outward 的话，两张图的大洲位置一致、**朝向差一个滚转**，跨带时看起来"地球在转"。
     * 逐轴映射能保证 `east / north` 与四边形的 u / v 严格对应。
     *
     * 三轴各自是单位向量且两两正交，映射是旋转 ⇒ 结果仍然是正交右手系（[PhaseBasis.isValid]）。
     *
     * @param skyBasis 天球系里的相位基（通常由 `phaseBasisOf(指向观察者的天球方向)` 得到）
     */
    fun basisToBody(skyBasis: PhaseBasis): PhaseBasis =
        PhaseBasis(
            outward = toBody(skyBasis.outward).normalized(),
            east = toBody(skyBasis.east).normalized(),
            north = toBody(skyBasis.north).normalized(),
        )
}
