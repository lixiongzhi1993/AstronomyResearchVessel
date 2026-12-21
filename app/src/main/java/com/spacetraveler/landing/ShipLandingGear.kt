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
 * | 机腹净空（全船） | [BELLY_CLEARANCE_M]（0.66 m） | 模型派生 |
 * | 出舱口局部净空 | [HATCH_LOCAL_CLEARANCE_M]（2.43 m） | 模型派生；**出舱站立判据用这个** |
 *
 * 前两者互不相减：驾驶舱 5 m 是"房间在异空间里的高度"，与起落架没有任何换算关系。
 * 后两者是两个不同的量：全船最低点在机头侧龙骨，出舱口在机尾侧，相距 11 m 以上。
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
     *
     * 注意它是**模型局部米**（`scale = 1`）；实际摆放要乘显示缩放，走 [originHeightM]。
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
     * **这个数不是"出舱口能不能站人"的判据**：最低点落在 `x=+0.294 / z=−6.539`（机头侧龙骨），
     * 与出舱口（`z=+5.0`）相距 11 m 以上。拿它判定会得出"站不直"，进而把出舱落点
     * 无谓外移 4.4 m 到机尾外侧（2026-11-24 实测的错误路径，见 [HATCH_LOCAL_CLEARANCE_M]）。
     *
     * 它仍然有用的地方：判断"整艘船底下能不能走人 / 能不能塞进低矮地形"这类**全船**口径。
     * 这是模型量出来的派生量，不是设计输入；改模型后必须重跑脚本。
     */
    const val BELLY_CLEARANCE_M: Double = 0.664594

    /**
     * 站立占位半径（米）＝ **0.7 m**：一个人 + 转身余量。
     *
     * 局部净空就在出舱口 XZ 的这个圆内取船体最低 Y（[HATCH_LOCAL_CLEARANCE_M] 的采样口径）。
     * 取值与 `measure_hatch_anchors.py` 的采样半径一致，两处口径不要分开改。
     */
    const val HATCH_STAND_RADIUS_M: Double = 0.7

    /**
     * 中间出舱口 XZ 邻域内**船体最低局部 Y**（米）＝ **+2.2055 m**（`x=−0.004 / z=+5.040`）。
     *
     * 由 `docs/resources/starship_v1_rigged/tools/measure_hatch_clearance.py` 在
     * `LandingGear_Deploy` 末帧量得；左 / 右两口同为 +2.3503 m，取中口这个更小的值。
     */
    const val HATCH_HULL_LOCAL_Y_M: Double = 2.205476

    /**
     * **出舱口局部净空**（米）＝ 出舱口正下方船体最低 Y − 三腿最低 Y ≈ **2.4283 m**。
     *
     * 这才是"人站在出舱口正下方能不能站直"的判据（`design/egress.md` §2.3）：
     * 1.7 m 的人 + 头顶余量 ⇒ 2.2 m 门槛通过，**不需要沿机身外移**。
     * 三口实测：中 2.4283 / 左 2.5732 / 右 2.5732，取最小值（保守）。
     * 改模型后必须重跑 `measure_hatch_clearance.py`，否则这个常量会悄悄过期。
     */
    const val HATCH_LOCAL_CLEARANCE_M: Double = 2.428321

    /** 三点外接圆圆心（局部 XZ，米）；Z 偏向机头侧。 */
    const val FOOTPRINT_CENTER_X_M: Double = 0.000059
    const val FOOTPRINT_CENTER_Z_M: Double = -2.730250

    /** 放下姿态包围盒尺寸（米）：X 翼展 / Y 高 / Z 机身长。 */
    const val MODEL_WIDTH_M: Double = 14.186505
    const val MODEL_HEIGHT_M: Double = 6.058021
    const val MODEL_LENGTH_M: Double = 17.441309

    /**
     * 船体包围盒在局部 X 方向的半尺寸（米）＝ 翼展 / 2 ≈ **7.0933 m**。
     *
     * 模型原点在 X 上居中（±7.0933），所以 X 的半尺寸就是翼展的一半。
     * 用途：判断"脚下这一点到船体的水平距离"（`EgressPlacement.hullBoxDistance`）。
     */
    const val HULL_HALF_WIDTH_M: Double = MODEL_WIDTH_M / 2.0

    /**
     * 船体包围盒在局部 Z 方向的半尺寸（米）＝ 机身长 / 2 ≈ **8.7207 m**。
     *
     * 模型原点在 Z 上居中（±8.7207），机头在 −Z、机尾在 +Z。
     * 这个数是 2026-11-24 出舱落点问题的关键：中间出舱口在 `z = +5.0`，
     * 而机尾伸到 `z = +8.7207` —— **出舱口并不在机尾，机尾比它再往后 3.72 m**。
     */
    const val HULL_HALF_LENGTH_M: Double = MODEL_LENGTH_M / 2.0

    /**
     * 飞船整机的**显示缩放**（无单位，2026-11-24 负责人「可以适当放大飞船」）。
     *
     * ## 为什么是 1.25
     *
     * 模型本身是 1:1 真实米制（17.44 m 长 / 6.06 m 高），放大不是修正尺寸，而是**构图取舍**：
     * 人站在出舱口正下方时，机腹净空只有 2.43 m，抬头即顶到船底 —— 读起来像"棚子"而不是
     * "自己的飞船"。1.25 倍后净空 3.04 m、机高 7.57 m、机身 21.80 m，既有压迫感又留有头顶余量；
     * 再大（≥1.5）会把出舱口抬到 7 m 以上，光柱过长、人在地面上几乎看不见舱口的蓝圈。
     *
     * ## 缩放会跟着变的东西（不要各算各的）
     *
     * 缩放对**整机**是线性的，所以下面这些量全部由本函数派生，不要在别处再乘一遍：
     * 接地点高度偏移（[originHeightM]）、出舱口局部净空（[hatchClearanceM]）、
     * 船体包围盒半尺寸（[hullHalfWidthM] / [hullHalfLengthM]）、出舱口锚点
     * （`HatchAnchors.middle.scaledBy`）。**没变的**：驾驶舱离地 5 m（异空间舱室高度，
     * 与飞船外形无关，`design/egress.md` §1.2）。
     *
     * ## 为什么这里不改模型资产
     *
     * 资产里 `scale = 1` 是实测事实（README），重新导出 1.25 倍会让接地点 / 净空 / 蒙皮
     * 三组测量值全部作废、脚本要重跑；缩放只影响**摆放**，放在这里改一个数即可回退。
     */
    const val DISPLAY_SCALE: Double = 1.25

    /**
     * 把"最低接地点要落在地形接触面上"换算成**飞船原点的高度**（米，Stage 坐标）。
     *
     * `originY = contactHeightM − lowestContactLocalY × scale`。因为 `lowestContactLocalY`
     * 是负的，结果等于"接触面高度 + 0.222845 × scale" —— 换成负号写成减法，是为了让
     * "接地点贴合 contactHeight"这个语义只有一处实现。
     *
     * @param contactHeightM 出舱落点处的地形接触面高度（米，与 `TerrainHeightField.contactHeightM` 同源）
     * @param scale 整机显示缩放（无单位，默认 [DISPLAY_SCALE]；传 1.0 得到模型的真实米制摆放）
     * @return 飞船实体的 Y 位置（米）
     */
    fun originHeightM(contactHeightM: Double, scale: Double = DISPLAY_SCALE): Double =
        contactHeightM - lowestContactLocalY * scale

    /**
     * 出舱口**局部净空**在给定缩放下的世界高度（米）＝ 2.428321 × scale。
     *
     * 站立判据（`EgressPlacement.MIN_BELLY_CLEARANCE_M = 2.2`）吃的是这个量，
     * 不是模型原始米数：放大后净空同比变大，判据仍然成立且更宽松。
     *
     * @param scale 整机显示缩放（无单位）
     */
    fun hatchClearanceM(scale: Double = DISPLAY_SCALE): Double = HATCH_LOCAL_CLEARANCE_M * scale

    /**
     * 船体包围盒在 X 方向的**世界半尺寸**（米）＝ 7.0933 × scale。
     *
     * 用途：`EgressPlacement.hullBoxDistance` 判断"脚下这一点离船体多远"。
     * 传模型原始半尺寸给放大后的飞船会把人判得离船太近（外移不足 ⇒ 站在机翼下面）。
     *
     * @param scale 整机显示缩放（无单位）
     */
    fun hullHalfWidthM(scale: Double = DISPLAY_SCALE): Double = HULL_HALF_WIDTH_M * scale

    /**
     * 船体包围盒在 Z 方向的**世界半尺寸**（米）＝ 8.7207 × scale。
     *
     * @param scale 整机显示缩放（无单位）
     * @see hullHalfWidthM
     */
    fun hullHalfLengthM(scale: Double = DISPLAY_SCALE): Double = HULL_HALF_LENGTH_M * scale

    /**
     * 只让**最低**那条腿贴地时，某个接地点会离地多高（米）。
     *
     * 2026-11-24 实测：前腿比左主腿高 **0.230 m**、右主腿高 0.017 m。设计上本轮
     * **只要求最低接地点贴合地形，其余两条腿允许悬空**（`design/egress.md` §1.4），
     * 所以不做三点姿态拟合；这里只提供读数，便于日志说明"船头微微抬起"。
     *
     * @param contact 要问的那条腿
     * @param scale 整机显示缩放（无单位，默认 [DISPLAY_SCALE]）：离地高度同样线性放大
     * @return 该腿接地点离地高度（米，≥ 0）
     */
    fun floatHeightM(contact: Contact, scale: Double = DISPLAY_SCALE): Double =
        (contact.yM - lowestContactLocalY) * scale
}
