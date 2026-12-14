package com.spacetraveler.cockpit

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.placement.CabinFootprints

/**
 * 座舱操作三件套的**摆位口径**（米，Stage 坐标：原点在玩家脚下、Y 向上、−Z 为正前方）。
 *
 * ## 为什么三件都落在地板上
 *
 * 真实房间里没有"驾驶台"这件家具（`cockpit-systems.md` §1.1：操纵台是**可摆放的家具**）。
 * 三件进场后玩家可以抓起来重新放（见 [com.spacetraveler.interaction.GrabCatalog]），所以初值只需要：
 * ① 在玩家手臂够得到的范围；② 不挡中央 45° 视野的水平视线；③ 底座贴地不悬空。
 *
 * 三件都按**底面中心 = 原点**摆（v3 资产的约定，见 `design/flight-controls-model-motion.md` §2.4），
 * 所以 `y = 0` 就是"落在地板上"，**不要**再加 Tripo 版的 `pivot_bottom_offset`。
 *
 * ## 为什么先定仪表台
 *
 * 仪表台决定另两件的位置：推杆 / 摇杆放在它**后方**（靠近玩家）的两侧，玩家双手自然落在上面。
 * 2026-12-09 起两杆整组后移 0.30 m、仪表台留在原处，于是仪表台**单独前出**一整层
 * （见 `CabinFootprints.DEFAULT_CONTROL_Z_M` 的推导），不再是三件挤在同一深度。
 * 改仪表台位置时只要同步改这里的三组常量，不要在 rig 里再算一遍。
 */
object CockpitLayout {

    /** 三件套的装配根（Stage 坐标，米）：`y = 0` = 地板。 */
    val CONSOLE_POSITION_M: DoubleVec3 = DoubleVec3(0.0, 0.0, CabinFootprints.DEFAULT_CONSOLE_Z_M.toDouble())

    /**
     * 速度推杆：玩家**左**前方。
     *
     * 2026-12-09（用户第 1 条）：推杆与摇杆**左右对调** —— 摇杆改到右手、推杆改到左手。
     * 两杆从中心线两侧的 60 cm 各内移 10 cm，横向间距由 CabinFootprints 统一给出。
     */
    val THROTTLE_POSITION_M: DoubleVec3 =
        DoubleVec3(-CabinFootprints.DEFAULT_CONTROL_X_M.toDouble(), 0.0, CabinFootprints.DEFAULT_CONTROL_Z_M.toDouble())

    /** 飞行摇杆：玩家**右**前方（与推杆对称；2026-12-09 与推杆对调）。 */
    val JOYSTICK_POSITION_M: DoubleVec3 =
        DoubleVec3(CabinFootprints.DEFAULT_CONTROL_X_M.toDouble(), 0.0, CabinFootprints.DEFAULT_CONTROL_Z_M.toDouble())

    /**
     * 仪表台绕竖直轴的朝向（弧度）。
     *
     * Tripo 资产的正面约定是本地 **+X**（`cockpit/SOURCE.md`「缩放、落位与朝向」），
     * 而玩家站在 +Z 一侧。`R_y(θ)` 把 +X 映到 `(cosθ, 0, −sinθ)`，
     * 所以 `θ = −90°` 时正面指向 **+Z（玩家）**。
     *
     * 顺带把两个托盘也定死了：本地 +Z（左托盘）映到 −X（玩家左手），
     * 本地 −Z（右托盘）映到 +X（玩家右手）—— 与用户说的"左托盘放地形、右托盘放飞船"一致。
     */
    const val CONSOLE_YAW_RADIANS: Double = -Math.PI / 2.0

    /** v3 推杆 / 摇杆的正面本来就是 −Z（远离玩家 = 前推），装配根不需要额外朝向。 */
    const val CONTROLS_YAW_RADIANS: Double = 0.0

    // ------------------------------------------------------------------
    // 中央仪表台（`cockpit/console.glb`）的模型局部口径
    // ------------------------------------------------------------------

    /** 以台底为原点，模型、显示件及其局部偏移统一缩至原来的 2/3。 */
    const val CONSOLE_RATIO = 2f / 3f
    const val CONSOLE_SCALE: Float = 1.0944f * CONSOLE_RATIO

    /**
     * 模型节点在装配根里的抬升（米）：Tripo 资产的原点在**几何中心**，
     * 不抬升半个台高会陷进地板一半。
     */
    const val CONSOLE_LIFT_M: Float = 0.175f * CONSOLE_RATIO

    /**
     * 左托盘圆心（模型局部，米）：**2026-12-03 由 `console.glb` 网格实测**。
     *
     * 实测方法：俯视投影渲染（2 mm/px）→ 取「压暗的圆形盘面」质心与半径 → 与三角面
     * 求交读该点表面高度。两组值都对称于 z=0（±0.325），说明它们确实是模型长轴两端。
     *
     * 旧值 `x≈−0.075, y=0.145, z≈+0.31` 有**三处错**（用户 2026-12-03 报"没放到托盘上、
     * 明显偏移、太小"）：① X 符号反了，显示件被推到盘面另一侧 0.16 m；② Y 取了 0.145，
     * 比盘面高 0.13 m（浮在护栏之上）；③ 半径按 0.045 摆，只有盘面的 0.6 倍。
     *
     * 注意两个托盘 **Z 一正一负**：它们不是"左右并排"，而是"前后两端"；
     * 仪表台转过 −90° 之后才成为玩家的左右手（本地 +Z → Stage −X = 玩家左手）。
     */
    private val LEFT_TRAY_LOCAL_M: DoubleVec3 = DoubleVec3(0.0761, 0.0238, 0.3247)

    /** 右托盘圆心（模型局部，米）：与左托盘同法实测。 */
    private val RIGHT_TRAY_LOCAL_M: DoubleVec3 = DoubleVec3(0.0707, 0.0259, -0.3232)

    /** 托盘盘面半径（模型局部，米）：实测暗色圆盘 r ≈ 0.072（0.065 全暗、0.080 起变亮）。 */
    const val TRAY_RADIUS_LOCAL_M: Double = 0.072

    /**
     * 托盘盘面法线的倾斜角（弧度）：实测两面法线 ≈ `(0.42, 0.91, 0)` ⇒ 24.8°。
     *
     * 仪表台是**斜面**（面向玩家前下方），平躺摆的显示件会一半埋进台面：
     * 半径 0.074 m 的盘在 24.8° 斜面上，边缘高差 `0.074 × tan24.8° ≈ 34 mm`。
     * 所以显示件必须跟着这个法线倾斜，而不是用单位阵平铺。
     */
    val TRAY_TILT_RADIANS: Double = kotlin.math.atan2(0.4198, 0.9076)

    /** 托盘法线（模型局部 = 装配根朝向，单位向量）：+Y 绕 +Z 转 −[TRAY_TILT_RADIANS]。 */
    fun trayNormalLocal(): DoubleVec3 =
        DoubleVec3(kotlin.math.sin(TRAY_TILT_RADIANS), kotlin.math.cos(TRAY_TILT_RADIANS), 0.0)

    /**
     * 显示件沿托盘法线抬起的高度（米）：60 mm。
     *
     * ## 为什么是 60 mm（2026-12-03 第四轮调整）
     *
     * 第一版取 4 mm（"嵌在盘面上"），用户看实机后反馈**"完全贴在托盘上，需要上浮一些"**；
     * 第二轮 20 mm、第三轮 30 mm，用户仍然读成"贴着"，第四轮明确要求**"再增加一倍到 60 mm"**。
     * 原因不是穿面，而是**透视上分不出来**：显示件与盘面共面时，两者在画面上始终重合，
     * 任何视角都读成"一块贴在托盘上的图案"。要读成"浮在托盘上方的东西"，必须有足够的
     * **离面间距**造成视差 —— 抬头 / 低头时显示件的轮廓相对盘沿发生位移，眼睛才认得出高度。
     *
     * 缩放前的取值口径：托盘盘面半径 0.074 m，60 mm ≈ 半径的 0.8 倍（盘面直径 0.148 m 的 0.4 倍）。
     * 8 mm 以内只差 0.5° 视角，读成"贴着"；60 mm 是用户拍板的上界，再高就会明显脱离
     * 托盘包络、读成"悬浮的全息件"而不是"托盘上的显示"。这是**观感量**，不是几何约束，
     * 要调只改这一个数（地形与飞船共用，两者间距才会一致）。
     *
     * 抬升沿**盘面法线**而不是竖直：盘面倾斜 24.8°，沿竖直抬 60 mm 只有 54.5 mm
     * 是离面距离，且四周离面量不均（近端比远端更贴）。
     */
    const val TRAY_DISPLAY_LIFT_M: Float = 0.060f * CONSOLE_RATIO

    /** 左托盘圆心（装配根坐标，米）：地形六边形放这里。 */
    fun leftTrayM(): DoubleVec3 = trayToAssembly(LEFT_TRAY_LOCAL_M)

    /** 右托盘圆心（装配根坐标，米）：飞船线框放这里。 */
    fun rightTrayM(): DoubleVec3 = trayToAssembly(RIGHT_TRAY_LOCAL_M)

    /**
     * 模型局部 → 装配根：先乘缩放、再加落位抬升，最后**沿盘面法线**抬显示高度。
     *
     * 顺序不能反：先加抬升再乘缩放，托盘会跟着抬高 `0.175 × (s−1)` ≈ 1.6 cm，
     * 落到模型外面（这一处与 `cockpit/SOURCE.md` 的"先 scale 再 pivot"是同一条纪律）。
     * 抬升沿法线而不是竖直，是因为盘面倾斜 24.8°，竖直抬 60 mm 只有 54.5 mm 是离面距离。
     */
    private fun trayToAssembly(localM: DoubleVec3): DoubleVec3 {
        val scale = CONSOLE_SCALE.toDouble()
        val normal = trayNormalLocal()
        val lift = TRAY_DISPLAY_LIFT_M.toDouble()
        return DoubleVec3(
            x = localM.x * scale + normal.x * lift,
            y = localM.y * scale + CONSOLE_LIFT_M + normal.y * lift,
            z = localM.z * scale + normal.z * lift,
        )
    }

    // ------------------------------------------------------------------
    // 托盘显示件的尺度
    // ------------------------------------------------------------------

    /**
     * 地形六边形的外接圆半径（米）：**与盘面圆内切**（留 6% 边距，不压盘沿）。
     *
     * `0.072 × 1.0944 × 0.94 ≈ 0.074`。用户 2026-12-03 原话："俯视图面积应该与托盘圆面内切"；
     * 六边形的外接圆与盘面圆重合，就是六边形的六个角顶到盘沿 —— 所以取的是外接圆半径，
     * 不是内切圆半径。
     */
    const val TERRAIN_HEX_RADIUS_M: Float = 0.074f * CONSOLE_RATIO

    /**
     * 托盘里小飞船的机身长度（米）：**俯视外接圆与盘面圆内切**。
     *
     * 线框资产的俯视最大半径 = 8.767 单位（全长 17.4413 单位），即"机尾到机头"正好是
     * 俯视矩形的对角。要让它整个落进半径 0.074 m 的盘面圆：
     * `长度 = 17.4413 / 8.767 × 0.074 ≈ 0.147 m`。
     *
     * 旧值 0.085 m 只有这个的 0.58 倍 —— 用户说"太小了"。
     */
    const val SHIP_WIRE_LENGTH_M: Float = 0.147f * CONSOLE_RATIO

    /**
     * 托盘里小飞船**壳体**的机身长度（米）：与线框同一个内切口径。
     *
     * 换形态不改尺寸：内切是按俯视外接圆算的，与"画线"还是"画面"无关。
     * 单独留一个名字，是为了让"壳体"这条代码路径不去引用一个名字里带 `WIRE` 的常量
     * （将来线框真被删掉时，壳体不会因为改名而失踪）。
     */
    const val SHIP_SHELL_LENGTH_M: Float = SHIP_WIRE_LENGTH_M

    /** 小飞船线半宽（米，缩放后）：0.6 mm 宽，在 0.4 m 视距上约 1–2 px，不会糊成面片。 */
    const val SHIP_WIRE_HALF_WIDTH_M: Float = 0.0006f * CONSOLE_RATIO

    /**
     * 托盘显示件在**仪表台装配根**里的、绕盘面法线的偏航（弧度，基础朝向）。
     *
     * 资产机头是本地 −Z。要让机头指向**玩家正前方**（Stage −Z，也就是"玩家看到的是
     * 从船尾看过去"的仪表视角），就必须先抵消仪表台根自己的 −90°。
     *
     * | 层 | 转角 | 机头落在 |
     * | --- | --- | --- |
     * | 仪表台根 | −90° | 本地 −Z → Stage +Z（玩家） |
     * | 本常量（旧值 −90°） | −90° | 再转一次 ⇒ 机头指向**玩家**（用户："朝向反了"） |
     * | 本常量（现值 +90°） | +90° | 两次相消 ⇒ 机头指向 Stage −Z（正前方） |
     */
    const val SHIP_WIRE_YAW_RADIANS: Double = Math.PI / 2.0

    /**
     * 托盘显示件的**倾斜**四元数：+Y 转到 [trayNormalLocal]（局部 → 装配根）。
     *
     * 绕 +Z 轴转 −[TRAY_TILT_RADIANS]：`R_z(θ)·(0,1,0) = (−sinθ, cosθ, 0)`，
     * θ 取负才得到 +X 分量（法线朝玩家一侧倒）。
     */
    fun trayTiltQuat(): DoubleQuat =
        DoubleQuat.fromAxisAngle(DoubleVec3(0.0, 0.0, 1.0), -TRAY_TILT_RADIANS)

    /**
     * 把"盘面朝上（XZ 平面）、+Y 为高度"的几何摆进托盘的四元数：
     * `qTilt · qFlat`，其中 `qFlat = R_x(−90°)`。
     *
     * `LandingDiskGeometry` 的顶点是 `(东, 北, 高度)` —— 盘面在 **XY** 平面、+Z 朝上
     * （见该类的 `Geometry` 文档）。仪表台托盘要的是 XZ 平面，所以先绕 X 转 −90°
     * （+Z → +Y、+Y → −Z），再按盘面倾斜转一次。漏掉 `qFlat` 时盘面是**竖着**的，
     * 这正是用户 2026-12-03 看到"地形没放到托盘上"的直接原因。
     */
    fun trayFlatQuat(): DoubleQuat =
        trayTiltQuat() *
            DoubleQuat.fromAxisAngle(DoubleVec3(1.0, 0.0, 0.0), -Math.PI / 2.0)

    /**
     * 三件套**出厂几何中心**（米，Stage；`y = 0` = 底面贴地）。
     *
     * 三件根位置的算术平均，与 `CockpitAssemblyRig.gearCenterM()` 的口径一致：
     * 玩家说"这一套东西在哪"指的是三件的中心，不是任何单件的原点。
     * 放置时以它为锚，才能让"放下的位置"与"虚影中心"是同一个点（BUG-0310 的同一条口径）。
     */
    val GEAR_CENTER_M: DoubleVec3 =
        DoubleVec3(
            (CONSOLE_POSITION_M.x + THROTTLE_POSITION_M.x + JOYSTICK_POSITION_M.x) / 3.0,
            (CONSOLE_POSITION_M.y + THROTTLE_POSITION_M.y + JOYSTICK_POSITION_M.y) / 3.0,
            (CONSOLE_POSITION_M.z + THROTTLE_POSITION_M.z + JOYSTICK_POSITION_M.z) / 3.0,
        )

    /**
     * 把三件套按**出厂相对布局**摆到 [targetCenterM] 时，各件的根位置（米，Stage）。
     *
     * ## 为什么要有这个纯函数（BUG-0331）
     *
     * 用户 2026-12-09：重新放置驾驶组件后，摇杆 / 推杆 / 仪表台**继承了上一轮的比例**
     * ——因为自锁定抓握是逐件搬的，三件的相对关系被一次次的单件拖动改掉了，
     * 再整体"平移"只是把散开的布局搬到别处，于是"距离太远，无法顺利操作"。
     *
     * 重新放置 = 重新摆一套设备，不是搬一堆零件：这里显式回到出厂间距。
     * 纯函数（只做加减）便于 JVM 用例锁住"放下后间距与出厂一致"这条不变式。
     *
     * @param targetCenterM 三件套目标几何中心（米，`y` 是**底面**高度）
     * @param floorY 地板基准（米）；根位置按它抬升，与装配时同一口径
     * @return 三件根位置（`console` / `throttle` / `joystick` 顺序固定）
     */
    fun gearRootsAt(targetCenterM: com.spacetraveler.math.Vec3, floorY: Float): GearRoots {
        // 只搬底面：目标中心越低就越贴近地板，但不会把三件按到地板下
        val centerY = maxOf(targetCenterM.y, floorY)
        val dx = targetCenterM.x - GEAR_CENTER_M.x.toFloat()
        // 根位置已经抬过一层地板基准，这里只补"从地板到目标底面"的差，不能再加一次 floorY
        val dy = centerY - floorY - GEAR_CENTER_M.y.toFloat()
        val dz = targetCenterM.z - GEAR_CENTER_M.z.toFloat()
        return GearRoots(
            consoleM = CONSOLE_POSITION_M.liftedBy(floorY).shiftedBy(dx, dy, dz),
            throttleM = THROTTLE_POSITION_M.liftedBy(floorY).shiftedBy(dx, dy, dz),
            joystickM = JOYSTICK_POSITION_M.liftedBy(floorY).shiftedBy(dx, dy, dz),
        )
    }
}

/** [CockpitLayout.gearRootsAt] 的结果：三件装配根的 Stage 位置（米）。 */
data class GearRoots(
    val consoleM: DoubleVec3,
    val throttleM: DoubleVec3,
    val joystickM: DoubleVec3,
)

/**
 * 把装配根的位置整体抬高 [dy] 米（Stage 坐标）。
 *
 * 为什么需要：三件套的装配根按"`y = 0` 就是地板"设计，但平台给的 Stage 原点不一定
 * 在地板上 —— 本机模拟器房间扫出的地板基准是 `y = +0.39 m`。抬到真实地板基准上，
 * 三件套才站在地上，而不是沉进地板（沉进去之后一开逐像素遮挡就整件被地板吞掉）。
 *
 * @param dy 地板基准高度（米）；`0` = 平台地板就是 Stage `y = 0`（行为不变）
 */
fun DoubleVec3.liftedBy(dy: Float): DoubleVec3 = if (dy == 0f) this else DoubleVec3(x, y + dy, z)

/**
 * 把装配根的位置按 Stage 三轴平移（[dx] / [dy] / [dz]，米）。
 *
 * 与 [liftedBy] 分开：那个只表达"地板基准"，这个表达"整套搬到别处"，
 * 读代码时能一眼分出"为什么抬"和"为什么移"。
 */
fun DoubleVec3.shiftedBy(dx: Float, dy: Float, dz: Float): DoubleVec3 =
    if (dx == 0f && dy == 0f && dz == 0f) {
        this
    } else {
        DoubleVec3(x + dx, y + dy, z + dz)
    }
