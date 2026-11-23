package com.spacetraveler.universe

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.WindowViewport

/**
 * 「天球坐标 → Stage 坐标」的**唯一换算处**：天体摆位与 T2 窗面投影都走这里。
 *
 * ## 两个坐标系为什么必须分开
 *
 * | 坐标系 | 谁在里面不动 | 典型量 |
 * | --- | --- | --- |
 * | 天球（宇宙） | 天体、星点、银河 | `SkyBody.direction`、`SystemSkyFromCruise` 的方向 |
 * | Stage（房间） | 房间、舷窗、眼睛 | 实体 Transform、`WindowViewport` |
 *
 * 两者之间差一个姿态旋转 `R`（`navigation/adapter/SkyFlightRig.skyRotation`，天球 → Stage）。
 * 玩家转身时**房间不动、宇宙动**（`docs/design/navigation.md` §0.1），
 * 所以天球里的内容必须先乘 `R` 才能写进房间的 Transform。
 *
 * ## 2026-11-03 的缺陷：行星两条路径都漏了这一步
 *
 * 恒星层早就按 `R` 换算（`star/adapter/StarLayer.applyLayout`），行星没有：
 *
 * | 路径 | 旧做法 | 症状 |
 * | --- | --- | --- |
 * | T1 球面代理 | 位置 = 天球方向 × 距离，只有实体的**四元数**乘了 `R` | 球停在原方位、地表跟着姿态自转 |
 * | T2 窗面投影 | 眼/窗面在 Stage，球心方向却是天球坐标 | 整窗永远糊满地表，看不出自己在飞离 |
 *
 * 用户看到的就是：「飞船转向时，天体在视角方位位置不动，而是天体在自转」。
 * 视觉验收见 `SkyFrameGeometryTest`（含两条回归锁，防止再退回旧做法）。
 *
 * ## 单位与精度
 *
 * - 输入/输出方向都是**单位向量**；位置单位是**米**；
 * - 双精度用于 T2（窗面相对眼只有 0.5 m，但射线方向要精确到 1e-6 才不会抖）；
 * - 单精度 [Vec3] 版本只给「渲染实体的局部位置」（≤ 2 km 量级，误差 ≪ 1 mm）。
 */
object SkyFrameGeometry {

    /**
     * 天球方向 → Stage 单位方向。
     *
     * @param skyDirection 天球坐标方向（固定宇宙，不随船转）；非单位向量会被归一化
     * @param skyToStage 天球 → Stage 的旋转（`skyRotation(attitude)`，即 `A⁻¹`）
     * @return Stage 单位方向（原点在玩家脚下、Y 向上、−Z 正前方）；零向量返回零向量
     */
    fun stageDirection(skyDirection: Vec3, skyToStage: FlightQuat): Vec3 =
        skyToStage.rotate(skyDirection.normalized())

    /**
     * 天体在「天球根局部坐标」里的位置（米）。
     *
     * 天球根只做平移、不旋转（见 `PortholeSpace.createUniverseWorld` 与 `SkyEyeAnchor`），
     * 所以它的局部坐标轴与 Stage 同向 —— 这里返回的向量可以直接写进 Transform。
     *
     * @param skyDirection 天球方向（单位）
     * @param skyToStage 天球 → Stage 的旋转
     * @param distanceM 眼睛到天体中心的距离（米，> 0）；转向**不改变**它，所以角径不变
     */
    fun localPositionM(skyDirection: Vec3, skyToStage: FlightQuat, distanceM: Double): Vec3 {
        val unit = stageDirection(skyDirection, skyToStage)
        return Vec3((unit.x * distanceM).toFloat(), (unit.y * distanceM).toFloat(), (unit.z * distanceM).toFloat())
    }

    /**
     * 把一扇窗的位姿从 Stage 换到**天球坐标**（T2 窗面投影用）。
     *
     * 结果以**眼睛为原点**：调用方把 `DoubleVec3.ZERO` 当眼位传给
     * `SurfaceViewRasterizer.render`，此时窗面内每条射线的方向正是
     * `R⁻¹ ·（Stage 方向）`，与 `SurfaceViewPainter.centerDirectionUnit`（天球坐标）
     * 落在同一个坐标系里。这样转向时球心的天球方向不变、窗面却真的转了，
     * 行星的圆面才会滑出舷窗。
     *
     * @param eyeM 眼睛位置（米，Stage 坐标）
     * @param viewport 窗面位姿（米，Stage 坐标）
     * @param skyToStage 天球 → Stage 的旋转
     * @return 以眼为原点的窗面位姿（米，天球坐标）
     */
    fun skyFrameViewport(eyeM: DoubleVec3, viewport: WindowViewport, skyToStage: FlightQuat): WindowViewport {
        val toSky = skyToStage.conjugate()
        return WindowViewport(
            centerM = toSky.rotate(viewport.centerM - eyeM),
            rightAxis = toSky.rotate(viewport.rightAxis),
            upAxis = toSky.rotate(viewport.upAxis),
            normalAxis = toSky.rotate(viewport.normalAxis),
            halfWidthM = viewport.halfWidthM,
            halfHeightM = viewport.halfHeightM,
        )
    }

    /**
     * 用四元数旋转一个**双精度**向量（`q · v · q⁻¹`）。
     *
     * 与 [FlightQuat.rotate] 同一个公式，只是不降到单精度：T2 的窗面相对眼只有 0.5 m，
     * 单精度的 1 ulp ≈ 6e-8 m 虽然够用，但方向量再归一化就会把这点误差放大到 1e-7 rad，
     * 在地平线附近表现为一两像素的抖动。这里直接用双精度算完。
     */
    private fun FlightQuat.rotate(vector: DoubleVec3): DoubleVec3 {
        val qx = x.toDouble()
        val qy = y.toDouble()
        val qz = z.toDouble()
        val qw = w.toDouble()
        // t = 2 · (q.xyz × v)；v' = v + w·t + q.xyz × t
        val tx = 2.0 * (qy * vector.z - qz * vector.y)
        val ty = 2.0 * (qz * vector.x - qx * vector.z)
        val tz = 2.0 * (qx * vector.y - qy * vector.x)
        return DoubleVec3(
            vector.x + qw * tx + (qy * tz - qz * ty),
            vector.y + qw * ty + (qz * tx - qx * tz),
            vector.z + qw * tz + (qx * ty - qy * tx),
        )
    }
}
