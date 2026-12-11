package com.spacetraveler.placement

import com.spacetraveler.math.Vec3

/**
 * 平板在**内容空间**的摆放帧（米 / 单位向量）—— 商城召唤物的定位基准。
 *
 * ## 为什么不按眼位放（2026-12-11 负责人实测后的口径）
 *
 * 旧口径是"眼位 + 视线前向 1 m，再吸附到低于眼睛的水平面"。实测从商城点「使用」后
 * 花落在 `y = 0.39 m` 的地板上，玩家正看着平板，屏幕上写着"已放到眼前的平面上"，
 * 画面里却什么都没有（负责人原话：「天星花蜜从商城取用的时候，没有出现在平板附近」）。
 *
 * 平板是玩家此刻**正在看**的对象，所以召唤物只有落在它旁边、与它同高，玩家才能在
 * 点完「使用」的那一眼里确认东西真的出来了。这条口径对花 / 栖杆 / 唱片机一致。
 *
 * @param centerM 平板背板中心（米，内容空间）
 * @param facing 平板正面朝向（指向玩家；不必水平，只有水平分量参与定位）
 */
data class TabletDeployFrame(
    val centerM: Vec3,
    val facing: Vec3,
)

/**
 * 召唤物在平板旁边占的"格"（米）：横向偏移 + 朝玩家方向的拉出量。
 *
 * ## 坐标系（相对平板，全部水平）
 *
 * ```
 *            玩家
 *              ↑ facing（拉出为正）
 *   ───────────┼───────────  平板屏幕平面
 *    PLAYER    │    外侧     lateral（屏幕右手边为正）
 * ```
 *
 * ## 为什么是这三个数
 *
 * 平板半宽 `0.304 m`（`SETTINGS_TABLET_WIDTH_DP = 760 dp × 0.8 mm = 0.608 m`），
 * 三件道具都落在它的**右侧外沿之外**，所以不会挡住屏幕，也不会互相插进对方身体：
 *
 * | 格 | lateral | pull | 依据 |
 * | --- | --- | --- | --- |
 * | [FLOWER] | 0.46 | +0.16 | 平板半宽 0.304 + 花半宽 0.105 + 约 5 cm 缝；前拉 0.16 让花不被屏幕玻璃切到 |
 * | [PERCH] | 0.46 | −0.12 | 与花同一条横向槽位，但退到屏幕平面之后：两件同时在场时不重叠（深度差 0.28 m > 两者半深之和 0.19 m） |
 * | [TURNTABLE] | 0.86 | +0.06 | 唱片机核心半径 0.10 m、最内轨 0.20 m；离花 / 杆中心 ≥ 0.40 m，放得下核心与第一圈轨道 |
 */
enum class StoreDeploySlot(
    /** 屏幕右手边偏移（米）；正值 = 远离画面中心。 */
    val lateralM: Float,
    /** 朝玩家方向的拉出量（米）；正值 = 在屏幕平面之前（靠玩家）。 */
    val pullTowardPlayerM: Float,
) {
    /** 天星花蜜：浮空、底面水平，落在平板右侧外沿。 */
    FLOWER(0.46f, 0.16f),

    /** 栖杆（蜂鸟的休息支架）：与花同槽位、退到屏幕平面之后。 */
    PERCH(0.46f, -0.12f),

    /** 天体唱片机：更外侧一格，给核心和第一圈轨道留空间。 */
    TURNTABLE(0.86f, 0.06f),
}

/**
 * 把"平板旁边的第几格"算成**内容空间**的落点（纯函数，JVM 全测）。
 *
 * 输出点的 `y` **恒等于平板中心的 `y`**（"与平板保持相同高度"），
 * 且横向 / 拉出两个方向都取水平分量 —— 平板被抓握拧歪时，召唤物也不会跟着倾斜，
 * 花盆底面永远水平。
 */
object StoreDeployLayout {

    /** 认为"平板朝向已经竖直到没有水平分量"的阈值（模长平方，无单位）。 */
    private const val FLAT_FACING_EPSILON = 1e-6f

    /**
     * 落点（米，内容空间）。
     *
     * @param frame 平板摆放帧
     * @param slot 占哪一格
     * @return 落点：花 / 栖杆 = 底面中心，唱片机 = 整机中心；`y` = 平板中心高度
     */
    fun anchorOf(frame: TabletDeployFrame, slot: StoreDeploySlot): Vec3 {
        val facing = flatFacing(frame.facing)
        // 屏幕右手边 = UP × facing（facing 指向玩家时，得到玩家右手边的水平向量）
        val lateral = Vec3.cross(Vec3.UP, facing).normalized()
        return Vec3(
            frame.centerM.x + lateral.x * slot.lateralM + facing.x * slot.pullTowardPlayerM,
            frame.centerM.y,
            frame.centerM.z + lateral.z * slot.lateralM + facing.z * slot.pullTowardPlayerM,
        )
    }

    /**
     * 平板朝向的水平单位向量。
     *
     * 平板被玩家抓在手里时可以任意拧（`2026-12-08` 起跟手腕转），抬头看天花板那一刻
     * 屏幕可能接近水平朝上 —— 此时水平分量为零，退回 Stage 正前方，绝不产生 NaN。
     */
    private fun flatFacing(facing: Vec3): Vec3 {
        val flat = Vec3(facing.x, 0f, facing.z)
        return if (flat.lengthSquared() < FLAT_FACING_EPSILON) Vec3.FORWARD else flat.normalized()
    }
}
