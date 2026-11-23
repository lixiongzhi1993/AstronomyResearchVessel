package com.spacetraveler.math

/**
 * **相位基**：把"天体固定系里哪个方向正对观察者"表达成三个正交轴。
 *
 * ## 为什么要有这个类型（BUG-0149）
 *
 * 同一个"正对观察者的半球"被两处画过：T1 球面代理（`SphereProxy`）与 T0 圆面
 * （`EarthDiscBake`）。旧实现里前者用本类（那时叫 `PhaseBasis`，长在 `SphereProxy` 里），
 * 后者**没有任何观察者入参**，于是两层画的是两个不同的半球 ——
 * 12° 跨带溶解时大洲"换位置"（[BUG-0149]）。
 *
 * 现在两个切向轴只有这一份实现（[phaseBasisOf]），圆面烘焙与四边形朝向都从它取：
 * 少一个入参就少一个自由度，这句话的值钱之处就在这里。
 *
 * ## 三轴的约定
 *
 * - [outward]：天体固定系里"**从球心指向观察者**"的单位方向，等于圆面/相位圆盘的中心。
 * - [east]：切向轴之一，定义为圆面贴图的 **+u**（向右）。
 * - [north]：切向轴之一，定义为圆面贴图的 **−v**（向上，v = 0 在贴图顶行）。
 *
 * 三者构成正交右手系 `(east, north, outward)`（[isValid] 断言的就是它）。
 *
 * ## 为什么不用四元数
 *
 * 领域层不引入平台数学库（`modular-decoupling.mdc`），而"正对方向 + 两个切向"
 * 已经足够描述相位与圆面投影；适配层用 `math/FlightQuat.quatFromBasis`
 * 把它转成旋转，或者直接把三轴喂给变换矩阵。
 *
 * [BUG-0149]: ../../../../../docs/bugs/BUG-0149-t0-earth-disc-hemisphere-fixed.md
 *
 * @param outward 天体固定系里指向观察者的单位方向（圆面中心）
 * @param east 切向轴（单位），与 [outward] 垂直；圆面 +u 方向
 * @param north 切向轴（单位），与 [outward] 垂直；圆面 +v 的反方向（贴图上方）
 */
data class PhaseBasis(
    val outward: DoubleVec3,
    val east: DoubleVec3,
    val north: DoubleVec3,
) {

    /** 三轴是否构成正交右手系 `(east, north, outward)`。 */
    fun isValid(): Boolean = DoubleVec3.isOrthonormalRightHanded(east, north, outward)

    /**
     * 圆面归一化坐标 → 天体固定系方向（正交投影）。
     *
     * 圆面按正交投影画可见半球：`(eastOffset, northOffset)` 是圆面里的归一化偏移
     * （`1` = 物理半径），`towardViewer = √(1 − e² − n²)` 由单位球面反推。
     *
     * @param eastOffset 圆面横向偏移（占圆面半径的比例，`+` = 东）
     * @param northOffset 圆面纵向偏移（占圆面半径的比例，`+` = 北）
     * @param towardViewer 朝向观察者的分量（由调用方按 `√(1 − e² − n²)` 给出）
     * @return 天体固定系方向（不是单位向量之外的额外归一化：按定义它已经是单位向量）
     */
    fun directionAt(eastOffset: Double, northOffset: Double, towardViewer: Double): DoubleVec3 =
        DoubleVec3(
            east.x * eastOffset + north.x * northOffset + outward.x * towardViewer,
            east.y * eastOffset + north.y * northOffset + outward.y * towardViewer,
            east.z * eastOffset + north.z * northOffset + outward.z * towardViewer,
        )

    companion object {

        /**
         * **没有观察者信息时**的天体固定系基准：`+Z` = 本初子午线 × 赤道（非洲 / 欧洲）。
         *
         * 用途只有两个：
         * 1. 图集第一次建（或退化路径）时地球槽画哪半球 —— 与改动前的观感一致，
         *    A/B 对比才有唯一变量；
         * 2. 单测里的"默认视图"，让 `EarthDiscBake.surfaceLinearAt(east, north, skin)`
         *    这种三参重载仍然是"以 0°E / 0°N 为中心"。
         *
         * 生产路径（T0 圆面跟随观察者）**必须**用真实方向，不要用这个常量。
         */
        val DEFAULT_VIEW: PhaseBasis = phaseBasisOf(DoubleVec3(0.0, 0.0, 1.0))
    }
}

/**
 * 由"正对观察者的方向"构造相位基 —— **全项目唯一实现**。
 *
 * 参考轴默认取 `+Y`（北极），所以圆面的"上"永远是北；只有在方向与极点平行到
 * 叉积不可用时才换成 `+X`（判据见 [PoleGuard]，**本文件不写自己的阈值**）。
 * 这条规则必须确定，否则同一个天体在不同帧会绕视线自转（表现为大陆在慢慢转圈）。
 *
 * @param subObserverDirection 天体固定系里指向观察者的方向（不必是单位向量）
 * @return 正交右手系 `(east, north, outward)`
 * @throws IllegalArgumentException 方向是零向量（几何上无定义，调用方应自己兜住）
 */
fun phaseBasisOf(subObserverDirection: DoubleVec3): PhaseBasis {
    val outward = subObserverDirection.normalized()
    require(outward.lengthSquared() > 0.5) {
        "相位方向不能是零向量：${subObserverDirection.describe()}"
    }
    val reference =
        if (PoleGuard.isParallel(outward, DoubleVec3.NORTH_POLE)) {
            DoubleVec3.AXIS_X
        } else {
            DoubleVec3.NORTH_POLE
        }
    val east = DoubleVec3.cross(reference, outward).normalized()
    val north = DoubleVec3.cross(outward, east).normalized()
    return PhaseBasis(outward = outward, east = east, north = north)
}
