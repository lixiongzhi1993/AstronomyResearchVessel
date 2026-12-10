package com.spacetraveler.cockpit

import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 座舱三件套（飞行摇杆 / 速度推杆 / 中央仪表台）的**可抓握近似壳**。
 *
 * ## 为什么单独一份表
 *
 * 抓握判据原来给每个部位一个**球**（`GrabFixture.radiusM`），那是"以抓握点为心、
 * 半径按手感取的球"。三件套里只有摇杆底座勉强接近球，其余都不像 —— 而且错的方向两边都有：
 *
 * | 部位 | 旧球判据（含手半径 0.055 m） | 实物 | 旧判据的后果 |
 * | --- | --- | --- | --- |
 * | 飞行摇杆杆身 | 以杆头为心、可及 0.115 m | 半径 0.030 m 的杆 + 握把 | 杆周围 8.5 cm 的**空气**都算贴住 |
 * | 速度推杆推杆 | 同上 | 高 0.20 m 的推杆 | 同上 |
 * | 推杆底座 | 以底座为心、可及 0.155 m | 0.33 × 0.20 × 0.27 m | 两个**前角**离抓握点 0.21 m ⇒ 抓不到 |
 * | 摇杆底座 | 可及 0.145 m | 0.20 × 0.29 × 0.20 m | 四角勉强（0.14 m），侧面边缘时抓时不到 |
 * | 中央仪表台 | 可及 0.315 m | 1.09 × 0.35 × 0.60 m | 只有正中 0.63 m 宽的一段能抓，**两端 0.23 m 完全抓不到** |
 *
 * 2026-12-08 用户给的口径（`docs/design/grab-interaction.md` §2.1）是"模型外扩 1 cm 的
 * 简单近似构型"：**球 / 长方体 / 胶囊**把整件裹住，每种物品按自己的形状登记。
 * 外扩量由 `interaction/GrabShell.GRAB_SHELL_SLACK_M` 统一加，不写在表里。
 *
 * ## 坐标
 *
 * 表里登记的是**装配根局部**的 Stage 米（`y = 0` = 地板，与 `CockpitLayout` 一致）。
 * 装配根在建立时就有朝向（仪表台 `CockpitLayout.CONSOLE_YAW_RADIANS = −90°`，
 * 推杆 / 摇杆 `0°`），之后抓握的"跟手腕转"还会继续改它（用户 2026-12-08 补充需求）。
 * 所以 [shellsOf] 必须收**当前根姿态**：先转再平移。少这一步，
 * 仪表台一转就会"看得见的台面抓不到、台面外的空气抓得到"（旧实现只平移）。
 *
 * 尺寸来源逐条写在常量注释里；能由 `CockpitLayout` 常量算出来的不写死，
 * 免得改装配布局后抓握区域留在旧位置。
 */
/**
 * 杆身关节的**当前状态**（抓握壳要跟着关节走，见 BUG-0331）。
 *
 * ## 为什么必须单独一组参数
 *
 * 杆身（推杆 / 摇杆）不是静止的家具：推杆滑架沿局部 Z 前后各走 3.5 cm、
 * 摇杆杆身绕枢轴倒 ±18°（握把顶端位移最多 4 cm）。壳如果按"中位竖直"算，
 * 杆被推走之后就是"壳在空气里、杆在外面" —— 玩家看到的是"手贴在推杆上抓不到"。
 *
 * @param slideOffsetM 推杆滑架相对中位的局部 Z 偏移（米，`+` 拉、`−` 推）
 * @param pivotM 摇杆枢轴支点（装配根局部，米）；`null` = 没有枢轴（壳按竖直算）
 * @param tilt 摇杆枢轴当前旋转（局部 → 装配根）；默认单位阵 = 杆竖直
 */
data class LeverShellMotion(
    val slideOffsetM: Float = 0f,
    val pivotM: Vec3? = null,
    val tilt: FlightQuat = FlightQuat.IDENTITY,
) {

    /**
     * 把一个**静止在装配根局部**的壳摆到当前位置：平移滑架偏移，或绕枢轴转。
     *
     * @param shell 静止位姿下的壳（局部，米）
     * @param rotateAboutPivot true = 按摇杆枢轴旋转（推杆不传，它只平移）
     */
    fun placed(shell: GrabShell, rotateAboutPivot: Boolean): GrabShell {
        if (!rotateAboutPivot) return shell.translatedBy(Vec3(0f, 0f, slideOffsetM))
        val pivot = pivotM ?: return shell
        // 绕支点转：先把支点搬到原点，转而再搬回去
        return shell.translatedBy(-pivot).rotatedBy(tilt).translatedBy(pivot)
    }
}

object CockpitGrabEnvelope {

    // ------------------------------------------------------------------
    // 飞行摇杆（`cockpit/joystick.glb`）：整体 0.204 × 0.290 × 0.196 m
    // ------------------------------------------------------------------

    /** 摇杆底座半尺寸（米）：整体包络的宽/深，高度只取底座段 0.120 m 的一半。 */
    private val JOYSTICK_BASE_HALF_M = Vec3(0.102f, 0.060f, 0.098f)

    /** 摇杆底座中心高度（米）：底面贴地，所以中心 = 半高。 */
    private const val JOYSTICK_BASE_CENTER_Y_M = 0.060f

    /**
     * 摇杆杆身 / 握把的**实测几何**（米，装配根局部）。
     *
     * 来源 `tools/asset/build_flight_controls.py`（v3 程序化资产，`flight_stick_v3.glb`）：
     *
     * | 段 | 几何 | 常量 |
     * | --- | --- | --- |
     * | 轴杆 | 从球心 `y = 0.086` 到 `0.198`，半径 0.0115 | 枢轴高度见 `CockpitLayout`（装配根给的 `pivotM`）/ `JOYSTICK_SHAFT_TOP_Y_M` |
     * | 握把 | `0.044 × 0.076 × 0.060` 的盒，`y = 0.198…0.274` | `JOYSTICK_GRIP_HALF_M` / `JOYSTICK_GRIP_CENTER_Y_M` |
     *
     * 旧实现用一根 `y = 0.125…0.260`、半径 0.030 的胶囊把两段一起裹住：
     * 杆下端少 4 cm、握把顶端少 1.4 cm，而半径比轴杆粗 2 倍 —— 杆两侧 2 cm 的空气算贴住、
     * 握把顶上那条抓不到（用户 2026-12-09："握持位置依然对不上"）。
     *
     * ## 为什么下端从球关节 `0.086` 抬到 `0.130`（用户 2026-12-09 第 4 条）
     *
     * 手球半径 0.055 + 物体侧外扩 0.01 ⇒ **贴住 = 离壳面 6.5 cm 以内**，而
     * `GrabPartPriority` 让即时抓握**无条件压过**自锁定：杆壳够到哪儿，底座的握拳 3 s 就在哪儿失效。
     *
     * 按实物算（底座 = 底板 0…0.024 + 壳座 0.024…0.050 + 皮碗 0.056…0.086）：
     * 壳座外缘 `(r = 0.062, y = 0.050)` 到"从 0.086 起的杆轴"距离 `0.077`，
     * 减杆半径 0.0115 只剩 `0.0655` —— 正好压在 6.5 cm 判据上，底座一圈都抓不稳
     * （用户看到的是"只有底板最外圈能抓")。抬到 0.130 之后同一测点的 gap 是 `0.0897`，
     * 壳座 / 皮碗 / 底板全部稳定落在底座壳里；杆身只剩 `0.130…0.198` 是即时抓握，
     * 加 6.5 cm 判据仍然覆盖整个握把与杆的上半段。
     */
    private const val JOYSTICK_SHAFT_BOTTOM_Y_M = 0.130f
    private const val JOYSTICK_SHAFT_TOP_Y_M = 0.198f
    private const val JOYSTICK_SHAFT_RADIUS_M = 0.0115f

    /** 摇杆握把盒半尺寸（米）：0.044 × 0.076 × 0.060 的一半。 */
    private val JOYSTICK_GRIP_HALF_M = Vec3(0.022f, 0.038f, 0.030f)

    /** 摇杆握把盒中心高度（米）：(0.198 + 0.274) / 2。 */
    private const val JOYSTICK_GRIP_CENTER_Y_M = 0.236f

    // ------------------------------------------------------------------
    // 速度推杆（`cockpit/throttle.glb`）：整体 0.327 × 0.200 × 0.268 m
    // ------------------------------------------------------------------

    /** 推杆底座半尺寸（米）：整体包络的宽/深，高度只取底座 + 轨道段 0.110 m 的一半。 */
    private val THROTTLE_BASE_HALF_M = Vec3(0.1635f, 0.055f, 0.134f)

    /** 推杆底座中心高度（米）：底面贴地。 */
    private const val THROTTLE_BASE_CENTER_Y_M = 0.055f

    /**
     * 推杆的**两条握把**（米，装配根局部）。
     *
     * 来源 `tools/asset/build_flight_controls.py`（`flight_throttle_v3.glb`）：
     * 两条握把以中线为中心对称，`x = ±0.062`，每条 `0.050 × 0.118 × 0.150`，
     * `y = 0.058…0.176`（含喉箍），沿 `ThrottleSlide` 的局部 Z 平移 ±0.035 m。
     *
     * ## 旧实现为什么必然偏（用户 2026-12-09："手在推杆前方约 10 cm"）
     *
     * 旧壳是**一根** `x = 0`、半径 0.030 的胶囊 —— 那正好落在两条握把**之间的空气**里：
     * - 玩家抓右侧握把时，判定点离胶囊轴 6.2 cm，只有把"手半径 5.5 + 外扩 1.0"全吃掉才勉强算贴住；
     * - 再叠上掌心比握把轴线靠后（拳头握住物体时判定点应在**指根**而不是掌心），
     *   就变成"手得往前顶 10 cm 才抓得到"。
     *
     * 现在按实物登记两个盒，判定点落在握把本体上。
     */
    private const val THROTTLE_GRIP_CENTER_X_M = 0.062f

    /**
     * 握把盒半尺寸（米）：`x = 0.025`（握把宽 0.050 的一半）、`z = 0.075`（前后深 0.150 的一半）。
     *
     * `y = 0.028` 不是"握把本体的一半"，而是**从甲板顶上抬起来的即时抓握区**：
     * 握把本体 `0.058…0.176`，但手球半径 + 外扩 = 6.5 cm 的判据会**向下溢出**，
     * 盒底贴着 0.058 时，甲板面（0.046）上任意一点离盒底只有 1.2 cm ⇒ 整块甲板都被
     * 即时抓握抢走，底座自锁定（握拳 3 s）只剩 `|x| > 0.152` 的一条 1.1 cm 窄边能触发
     * （用户 2026-12-09 第 4 条："底座只有下方一小块区域"）。
     *
     * 抬到 `0.120…0.176`（盒底 = 甲板顶 0.046 + 6.5 cm 判据 + 9 mm 余量）之后：
     * - 甲板上任一测点到盒底 ≥ 0.074 > 0.065 ⇒ 底座稳定可抓；
     * - 握把本体仍然整段落在即时判据里（盒底 + 6.5 cm 向下 = 0.055，握把从 0.058 起），
     *   连握把下端与顶上的横梁（0.164…0.200）都在范围内 —— 玩家的手感不变。
     */
    private val THROTTLE_GRIP_HALF_M = Vec3(0.025f, 0.028f, 0.075f)

    /** 握把盒中心高度（米）：(0.120 + 0.176) / 2，只覆盖握把本体 + 喉箍的上半段。 */
    private const val THROTTLE_GRIP_CENTER_Y_M = 0.148f

    // ------------------------------------------------------------------
    // 中央仪表台（`cockpit/console.glb`）：Stage 包络 1.094 × 0.350 × 0.604 m
    // ------------------------------------------------------------------

    /**
     * 仪表台模型局部尺寸（米，未缩放）：`cockpit/SOURCE.md` 的 `console.glb` 实测包络
     * `0.552 × 0.320 × 1.000`（X 宽 / Y 高 / Z 长）。
     */
    private const val CONSOLE_LOCAL_WIDTH_M = 0.552f
    private const val CONSOLE_LOCAL_HEIGHT_M = 0.320f
    private const val CONSOLE_LOCAL_LENGTH_M = 1.000f

    /**
     * 仪表台在**装配根局部**的半尺寸（米）。
     *
     * 局部口径沿用模型：`x` = 宽（0.552 × 缩放）、`z` = 长（1.000 × 缩放）、
     * `y` = 高（0.320 × 缩放 = 0.350，与 `CONSOLE_LIFT_M` 一致，原点在几何中心）。
     * 不要在这里预先绕 −90°：那个朝向由装配根的当前姿态给（[shellsOf] 会转），
     * 预先转一次再被根转一次，变成转了 180°。
     */
    private val CONSOLE_HALF_LOCAL_M: Vec3 =
        Vec3(
            x = CONSOLE_LOCAL_WIDTH_M * CockpitLayout.CONSOLE_SCALE / 2f,
            y = CONSOLE_LOCAL_HEIGHT_M * CockpitLayout.CONSOLE_SCALE / 2f,
            z = CONSOLE_LOCAL_LENGTH_M * CockpitLayout.CONSOLE_SCALE / 2f,
        )

    /** 仪表台中心高度（米）：装配根在地板，模型抬到 `CONSOLE_LIFT_M`。 */
    private const val CONSOLE_CENTER_Y_M = CockpitLayout.CONSOLE_LIFT_M

    /**
     * 该部位的可抓握壳（**世界坐标**：先按装配根姿态旋转，再按装配根位置平移）。
     *
     * @param partId 部位 id（见 `interaction/GrabCatalog`）
     * @param originM 装配根位置（Stage 米）
     * @param rotation 装配根**当前**姿态（局部 → 世界）；默认单位阵 = 与 Stage 轴对齐，
     *   只有"根确实没转过"时才可省略（仪表台建立时就转了 −90°，不要漏传）
     * @param motion 杆身关节当前状态（推杆滑架偏移 / 摇杆枢轴倾斜）；默认"静止中位"。
     *   **必须传**：杆被推走之后壳留在原地，玩家看到"贴在杆上却抓不到"（BUG-0331）
     * @return 1–N 个凸体；未知部位返回空表（调用方按"没有可抓区域"处理，不要抛）
     */
    fun shellsOf(
        partId: String,
        originM: Vec3,
        rotation: FlightQuat = FlightQuat.IDENTITY,
        motion: LeverShellMotion = LeverShellMotion(),
    ): List<GrabShell> {
        val local =
            when (partId) {
                GrabCatalog.joystickLever.id ->
                    listOf(
                        // 轴杆（胶囊，绕球心转）
                        GrabShell.Capsule(
                            aM = Vec3(0f, JOYSTICK_SHAFT_BOTTOM_Y_M, 0f),
                            bM = Vec3(0f, JOYSTICK_SHAFT_TOP_Y_M, 0f),
                            radiusM = JOYSTICK_SHAFT_RADIUS_M,
                        ),
                        // 握把（盒，绕球心转）
                        GrabShell.Box(
                            centerM = Vec3(0f, JOYSTICK_GRIP_CENTER_Y_M, 0f),
                            rightAxis = Vec3(1f, 0f, 0f),
                            upAxis = Vec3(0f, 1f, 0f),
                            forwardAxis = Vec3(0f, 0f, 1f),
                            halfExtentsM = JOYSTICK_GRIP_HALF_M,
                        ),
                    ).map { motion.placed(it, rotateAboutPivot = true) }
                GrabCatalog.joystick.id ->
                    listOf(
                        GrabShell.Box(
                            centerM = Vec3(0f, JOYSTICK_BASE_CENTER_Y_M, 0f),
                            rightAxis = Vec3(1f, 0f, 0f),
                            upAxis = Vec3(0f, 1f, 0f),
                            forwardAxis = Vec3(0f, 0f, 1f),
                            halfExtentsM = JOYSTICK_BASE_HALF_M,
                        ),
                    )
                GrabCatalog.throttleLever.id ->
                    listOf(-THROTTLE_GRIP_CENTER_X_M, THROTTLE_GRIP_CENTER_X_M).map { centerX ->
                        // 两条握把各自一个盒：判定点必须落在握把本体上，不能落在两杆之间的空气里
                        GrabShell.Box(
                            centerM = Vec3(centerX, THROTTLE_GRIP_CENTER_Y_M, 0f),
                            rightAxis = Vec3(1f, 0f, 0f),
                            upAxis = Vec3(0f, 1f, 0f),
                            forwardAxis = Vec3(0f, 0f, 1f),
                            halfExtentsM = THROTTLE_GRIP_HALF_M,
                        )
                    }.map { motion.placed(it, rotateAboutPivot = false) }
                GrabCatalog.throttle.id ->
                    listOf(
                        GrabShell.Box(
                            centerM = Vec3(0f, THROTTLE_BASE_CENTER_Y_M, 0f),
                            rightAxis = Vec3(1f, 0f, 0f),
                            upAxis = Vec3(0f, 1f, 0f),
                            forwardAxis = Vec3(0f, 0f, 1f),
                            halfExtentsM = THROTTLE_BASE_HALF_M,
                        ),
                    )
                GrabCatalog.console.id ->
                    listOf(
                        GrabShell.Box(
                            centerM = Vec3(0f, CONSOLE_CENTER_Y_M, 0f),
                            rightAxis = Vec3(1f, 0f, 0f),
                            upAxis = Vec3(0f, 1f, 0f),
                            forwardAxis = Vec3(0f, 0f, 1f),
                            halfExtentsM = CONSOLE_HALF_LOCAL_M,
                        ),
                    )
                else -> emptyList()
            }
        return local.map { it.rotatedBy(rotation).translatedBy(originM) }
    }

    /**
     * 该部位在**装配根局部**的**整体包络半尺寸**（米）：调试射线用它换外接半径。
     *
     * 与 [shellsOf] 的壳不是同一个东西：壳是"手够不够得到"的形状，
     * 包络是"这件东西占多大"的外接盒（射线判定仍要一个球 / 盒的尺度）。
     *
     * 返回的是**局部**半尺寸，但调用方只用它的**长度**（外接球半径），
     * 而长度与旋转无关 —— 所以这份表不需要跟着根姿态重算。
     *
     * @param partId 部位 id
     * @return 半尺寸（局部轴）；未知部位返回 `null`
     */
    fun envelopeHalfExtentsM(partId: String): Vec3? =
        when (partId) {
            GrabCatalog.joystick.id -> Vec3(0.102f, 0.145f, 0.098f)
            GrabCatalog.throttle.id -> Vec3(0.1635f, 0.100f, 0.134f)
            GrabCatalog.console.id -> CONSOLE_HALF_LOCAL_M
            GrabCatalog.joystickLever.id ->
                // 射线判据只取长度当外接球半径：轴杆口径 + 握把深度，够包住整根杆。
                // y 是"握把中心到顶面的一半"（0.137 m），不是真实包络半高（0.130…0.274 ⇒ 0.072）：
                // 这里刻意给宽一点，保证射线从这个距离命中整根杆（2026-12-09 审查 R9 已注明口径）。
                Vec3(JOYSTICK_GRIP_HALF_M.x, (JOYSTICK_GRIP_CENTER_Y_M + JOYSTICK_GRIP_HALF_M.y) / 2f, JOYSTICK_GRIP_HALF_M.z)
            GrabCatalog.throttleLever.id ->
                // 两条握把的合包络：x 到外缘 0.087，z 取单条握把半深
                Vec3(THROTTLE_GRIP_CENTER_X_M + THROTTLE_GRIP_HALF_M.x, THROTTLE_GRIP_HALF_M.y, THROTTLE_GRIP_HALF_M.z)
            else -> null
        }
}
