package com.spacetraveler.math

/**
 * **可变**三维向量：热循环里"函数要返回三个 double"时的复用载体。
 *
 * 用途只有一个：`TerrainHeightField.normalAtInto` 这类需要输出三个分量的采样函数。
 * 其余场合直接用三个 `Double` 局部变量，不要为了"统一"到处建这个对象 ——
 * 它本身也是一次分配，热循环里只能每个调用方建一次、反复复用。
 *
 * 坐标与单位跟随使用方（本项目里是天体坐标系、单位向量）。
 */
class MutableVec3(
    /** X 分量 */
    var x: Double = 0.0,
    /** Y 分量 */
    var y: Double = 0.0,
    /** Z 分量 */
    var z: Double = 0.0,
) {

    /** 逐分量赋值。 */
    fun set(x: Double, y: Double, z: Double) {
        this.x = x
        this.y = y
        this.z = z
    }

    /** 点积（`this · (otherX, otherY, otherZ)`）。 */
    fun dot(otherX: Double, otherY: Double, otherZ: Double): Double =
        x * otherX + y * otherY + z * otherZ
}
