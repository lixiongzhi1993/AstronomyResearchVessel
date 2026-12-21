package com.spacetraveler.egress

import com.spacetraveler.landing.ShipLandingGear

/**
 * 飞船在**地表世界**里的放置姿态（纯数据，不碰 SDK）。
 *
 * @param originHeightM 飞船原点在 Stage 里的 Y（米）：由"最低接地点贴地形接触面"算出
 * @param yawRadians 绕 +Y 的偏航（弧度）；本轮固定 0（机头朝 −Z），联机 / 斜坡姿态另议
 * @param pitchRadians 俯仰（弧度）；本轮固定 0（不做三点姿态拟合）
 * @param rollRadians 滚转（弧度）；本轮固定 0
 */
data class ShipPose(
    val originHeightM: Double,
    val yawRadians: Float,
    val pitchRadians: Float,
    val rollRadians: Float,
)

/**
 * 把"地形接触面高度"换算成飞船的放置姿态。
 *
 * ## 与驾驶舱 5 m 的关系：**没有关系**
 *
 * 驾驶舱地面离地 5.0 m 是 `SurfaceContact.LANDING_HOVER_ALTITUDE_M`（降落悬停 / T4 分带），
 * 它描述的是"房间这间异空间舱室"的高度；飞船外形按起落架**真实接地**站到地表。
 * 这两个量**永不相减**：
 *
 * | 错误写法 | 为什么错 |
 * | --- | --- |
 * | `飞船Y = 5 − 起落架高度` | 把"异空间舱室高度"当成"飞船底部高度"（旧口径，2026-11-24 作废） |
 * | `驾驶舱Y = 飞船接地点 + 5` | 同上，把两个独立量强行相加 |
 *
 * 本对象的入参**只有** `contactHeightM`，就是不给"5 m 进来参与运算"留任何入口。
 *
 * ## 为什么只让最低点贴地
 *
 * 实测三点不共面：前腿比左主腿高 0.230 m、右主腿高 0.017 m。本轮按
 * `design/egress.md` §1.4 只要求**最低接地点**贴合地形，其余两条腿允许悬空，
 * 因此 `pitch` / `roll` 恒为 0，不做三点拟合。日志可以用
 * [noseGearFloatM] / [rightGearFloatM] 说明"船头微微抬起"。
 */
object ShipLandingPose {

    /**
     * 由地形接触面高度构造飞船姿态。
     *
     * @param contactHeightM 出舱落点处的地形接触面高度（米，`TerrainHeightField.contactHeightM`）
     * @param yawRadians 偏航（弧度），本轮由调用方传 0
     * @param scale 整机显示缩放（无单位，默认 [ShipLandingGear.DISPLAY_SCALE]）：
     *   缩放越大，"最低接地点到原点"这段距离同比变长，原点必须抬得更高
     */
    fun of(
        contactHeightM: Double,
        yawRadians: Float = 0.0f,
        scale: Double = ShipLandingGear.DISPLAY_SCALE,
    ): ShipPose =
        ShipPose(
            originHeightM = ShipLandingGear.originHeightM(contactHeightM, scale),
            yawRadians = yawRadians,
            pitchRadians = 0.0f,
            rollRadians = 0.0f,
        )

    /**
     * 起落架的**接触高度**（米）。
     *
     * 定义上它就等于地形接触面高度（起落架落在地面上）；这里单独成一个函数，
     * 是为了让读数 / 日志有唯一出口，并明确它**不是**从驾驶舱 5 m 推出来的：
     *
     * ```
     * 起落架接触高度 = 地形接触面（不由 5 m 派生）
     * 驾驶舱离地      = 5.0 m（不由起落架派生）
     * ```
     *
     * @param terrainContactHeightM 地形接触面高度（米）
     */
    fun gearContactHeightM(terrainContactHeightM: Double): Double = terrainContactHeightM

    /** 只让最低点贴地时，前起落架会离地多高（米，实测约 0.230 m）。 */
    fun noseGearFloatM(): Double = ShipLandingGear.floatHeightM(ShipLandingGear.front)

    /** 只让最低点贴地时，右主起落架会离地多高（米，实测约 0.017 m）。 */
    fun rightGearFloatM(): Double = ShipLandingGear.floatHeightM(ShipLandingGear.rightMain)
}
