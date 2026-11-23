package com.spacetraveler.landing

/**
 * `starship_v1_rigged.glb` 在**起落架放下姿态**下的实测几何（飞船局部坐标，米）。
 *
 * ## 数值从哪来（不要重新估、不要凭旧注释）
 *
 * 2026-11-24 用 `docs/resources/starship_v1_rigged/tools/measure_landing_pose.py`
 * 对 GLB **直接求值**得到：在 `LandingGear_Deploy` 的末帧（t = 2.0 s）按 glTF 蒙皮公式
 * `p' = Σ w · (global(joint) · inverseBind) · p` 算每个顶点，再按主导权重骨分组。
 * 结果落在同目录的 `landing_pose.json`。改模型 / 改绑定后必须重跑脚本并同步本文件。
 *
 * ## 坐标约定
 *
 * - 原点：模型包围盒中心（X / Z 居中，Y 上贴近机腹）；单位 **米**；`scale = 1`。
 * - 机头 **−Z**（glTF 约定），Y 向上，右手系。**不需要**再绕 Y 旋转。
 * - 三腿最低点 `y = −0.222845 m`，所以"让最低接地点贴地"要把整机抬高 `+0.222845 m`。
 *
 * ## 三个高度永不相减（2026-11-24 口径）
 *
 * | 量 | 值 | 谁算 |
 * | --- | --- | --- |
 * | 驾驶舱地面离地 | 5.0 m（`SurfaceContact.LANDING_HOVER_ALTITUDE_M`） | 降落悬停 / T4 分带 |
 * | 飞船接地点 | = 地形接触面 | [originHeightM] |
 * | 机腹净空 | [BELLY_CLEARANCE_M]（0.66 m） | 模型派生 |
 *
 * 三者互不相减：驾驶舱 5 m 是"房间在异空间里的高度"，与起落架没有任何换算关系。
 */
object ShipLandingGear {

    /**
     * 一个起落架的接地点（飞船局部坐标，米）。
     *
     * @param boneName 绑定里的骨名，用于和 GLB 动画 / 顶点组对照
     * @param xM 局部 X（米，+X 为右翼方向）
     * @param yM 局部 Y（米，接地面高度；越小越低）
     * @param zM 局部 Z（米，机头在 −Z）
     */
    data class Contact(
        val boneName: String,
        val xM: Double,
        val yM: Double,
        val zM: Double,
    )

    /** 前起落架（机头侧，局部 z ≈ −6.75 m）。 */
    val front: Contact = Contact(boneName = "land.front", xM = 0.001693, yM = 0.007206, zM = -6.752334)

    /** 左主起落架（+X 一侧）。 */
    val leftMain: Contact = Contact(boneName = "land01.L", xM = -2.850228, yM = -0.222845, zM = 0.107534)

    /** 右主起落架（−X 一侧）。 */
    val rightMain: Contact = Contact(boneName = "land01.R", xM = 2.860123, yM = -0.205805, zM = 0.097680)

    /** 三个接地点，顺序固定为 前 / 左主 / 右主（外接圆与降落判定共用）。 */
    val contacts: List<Contact> = listOf(front, leftMain, rightMain)

    /**
     * 三腿里最低的局部 Y（米）＝ `左主 −0.222845`。
     *
     * 摆放飞船时用它，**不是**用"腹部 −0.2228"这种巧合值：两者数值接近是因为主腿
     * 接地脚正好落在腹部平面上，但语义不同（腹部不是支撑点）。
     */
    val lowestContactLocalY: Double = contacts.minOf { it.yM }

    /**
     * 放下姿态下船体（非起落架顶点）的最低局部 Y（米）。
     *
     * 比三腿最低点高 [BELLY_CLEARANCE_M]：这个数决定"人能不能站到机腹下"。
     */
    const val HULL_LOWEST_LOCAL_Y_M: Double = 0.441748

    /**
     * 机腹净空（米）＝ 船体最低 Y − 三腿最低 Y ≈ **0.6646 m**。
     *
     * 1.7 m 的人站不直，所以出舱落点会按 `design/egress.md` §2.3 沿机身外移 ≤ 1 m。
     * 这是模型量出来的派生量，不是设计输入；改模型后必须重跑脚本。
     */
    const val BELLY_CLEARANCE_M: Double = 0.664594

    /** 三点外接圆圆心（局部 XZ，米）；Z 偏向机头侧。 */
    const val FOOTPRINT_CENTER_X_M: Double = 0.000059
    const val FOOTPRINT_CENTER_Z_M: Double = -2.730250

    /** 放下姿态包围盒尺寸（米）：X 翼展 / Y 高 / Z 机身长。 */
    const val MODEL_WIDTH_M: Double = 14.186505
    const val MODEL_HEIGHT_M: Double = 6.058021
    const val MODEL_LENGTH_M: Double = 17.441309

    /**
     * 把"最低接地点要落在地形接触面上"换算成**飞船原点的高度**（米，Stage 坐标）。
     *
     * `originY = contactHeightM − lowestContactLocalY`。因为 `lowestContactLocalY` 是负的，
     * 结果等于"接触面高度 + 0.222845 m" —— 换成负号写成减法，是为了让
     * "接地点贴合 contactHeight"这个语义只有一处实现。
     *
     * @param contactHeightM 出舱落点处的地形接触面高度（米，与 `TerrainHeightField.contactHeightM` 同源）
     * @return 飞船实体的 Y 位置（米）
     */
    fun originHeightM(contactHeightM: Double): Double = contactHeightM - lowestContactLocalY

    /**
     * 只让**最低**那条腿贴地时，某个接地点会离地多高（米）。
     *
     * 2026-11-24 实测：前腿比左主腿高 **0.230 m**、右主腿高 0.017 m。设计上本轮
     * **只要求最低接地点贴合地形，其余两条腿允许悬空**（`design/egress.md` §1.4），
     * 所以不做三点姿态拟合；这里只提供读数，便于日志说明"船头微微抬起"。
     *
     * @param contact 要问的那条腿
     * @return 该腿接地点离地高度（米，≥ 0）
     */
    fun floatHeightM(contact: Contact): Double = contact.yM - lowestContactLocalY
}
