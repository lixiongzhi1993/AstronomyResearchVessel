package com.spacetraveler.warp

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyFrameGeometry

/**
 * 跃迁演出里 **3D 模型实体该沿哪个方向摆**——全部返回 Stage 单位方向（米制、Y 向上、−Z 正前方）。
 *
 * ## 为什么必须单独一处
 *
 * 同一个错在本项目里已经出现过三次：把**天球方向**（`SkyBody.direction`、`WarpTarget.direction`，
 * 固定在宇宙里、不随船转）直接写进 Stage 的 Transform，漏乘"天球 → Stage"的旋转 `R`。
 * 漏了之后的现象都是同一类：玩家一转船头，天球在转、模型却按"天球 = Stage"钉在原地。
 *
 * | 路径 | 症状 | 何时修的 |
 * | --- | --- | --- |
 * | 行星球面代理（T1） | 球停在原方位、地表跟着姿态自转 | 2026-11-03（`SkyFrameGeometry`） |
 * | 停靠的星系模型 | 玩家转头，停靠的星系从窗外跑掉 | 2026-11-16（`applyDockedComposition` 内联换算） |
 * | **跃迁逼近的星系模型** | 模型落在窗户之外 / 身后，看着像"星系从后方飞过、越飞越小" | 2026-11-16（本文件，BUG-0113） |
 *
 * 所以这里不再让调用点各自拼方向：每一种演出只有一个函数，JVM 单测能逐条锁住
 * 「天球方向必须过 `R`」「船尾必须是机头反向」。
 *
 * ## 三种演出，方向的物理来源不同
 *
 * | 演出 | 方向从哪来 | 已经是 Stage 吗 |
 * | --- | --- | --- |
 * | 逼近 / 停靠 | 目标天体在**天球**上的方向 | ❌ 必须乘 `R` |
 * | 疾驰离别（船尾后掠） | 飞船**机头的反向** | ✅ `modelAttitude` 就是船体 → Stage |
 * | 普通离别 / 演示 | 眼睛 → 最大那扇窗的窗心 | ✅ 房间里的窗位姿 |
 *
 * 这个区别正是上一次踩坑的地方：疾驰离别用的是 `dustNoseStageDirection`（**星尘层的取证字段**，
 * 只在星尘层已建好、且本帧 `delta > 0` 时才更新），它为空时旧代码静默退回"最大那扇窗"——
 * 于是"甩在身后的星系"偶尔被摆到了正前方。方向一律现算，不读任何取证缓存。
 */
object WarpModelPlacement {

    /**
     * 逼近 / 停靠的星系模型该沿哪个方向摆：天球方向 → Stage。
     *
     * 唯一换算处是 [SkyFrameGeometry.stageDirection]（它同时被行星球面代理与 T2 窗面投影使用），
     * 这里只是把它包成"演出的语义名"，让调用点没有机会跳过。
     *
     * @param skyDirection 目标在**天球**上的方向（`WarpTarget.direction` / `SkyBody.direction`），
     *   固定宇宙、不随船转；非单位向量会被归一化，零向量返回零向量
     * @param skyToStage 天球 → Stage 的旋转 `R`（`FlightState.skyRotation`）
     * @return Stage 单位方向；`R` 为单位阵时等于输入方向
     */
    fun approachStageDirection(skyDirection: Vec3, skyToStage: FlightQuat): Vec3 =
        SkyFrameGeometry.stageDirection(skyDirection, skyToStage)

    /**
     * 疾驰档离别时"船尾"在 Stage 里的单位方向（= 机头反向）。
     *
     * 机头是锚点模型的 `−Z`：`modelAttitude.rotate(Vec3.FORWARD)`（与
     * `FlightState.headingInRoom` 同一个量）。取反得到船尾方向。
     *
     * 为什么不用 `−dustNoseStageDirection`：那是星尘层的**日志取证字段**，只在
     * 星尘层建好且本帧有 `delta` 时刷新，首帧 / 星尘层建失败时为空，旧代码就在那里
     * 静默退化成"最大那扇窗的方向"，使这段"甩在身后"的演出偶尔反过来。
     *
     * @param modelAttitude 船体 → Stage 的姿态（`FlightState.modelAttitude`）
     * @return Stage 单位方向（机头反向）
     */
    fun shearRearStageDirection(modelAttitude: FlightQuat): Vec3 =
        modelAttitude.rotate(Vec3.FORWARD).unaryMinus()
}
