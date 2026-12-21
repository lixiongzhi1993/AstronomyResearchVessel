package com.spacetraveler.telescope

import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3

/**
 * 望远镜**三个可抓部位**的凸体近似壳（Stage 米）：镜筒胶囊 / 控制屏 OBB / 支架圆柱。
 *
 * ## 为什么单独成文件
 *
 * `grab-interaction.md` §2.1 要求"可抓区域 = 模型外扩 1 cm 的近似壳"，而壳是**几何**，
 * 不该埋在三个 adapter 里各写一遍（那样一改尺寸就三处不同步）。这里全部是纯函数：
 * 输入装配根位姿 + 关节角，输出 Stage 坐标的 [GrabShell]；不 import 任何 SDK 类型，
 * 因此能在 JVM 里逐点验"正面 / 背面 / 侧面都抓得到、空气抓不到"。
 *
 * ## 三段各自的形状与依据
 *
 * | 部位 | 形状 | 尺寸来源 |
 * | --- | --- | --- |
 * | 镜筒 | 胶囊（沿光轴） | `telescope_tube_v5.glb`：z ∈ [−0.70, +0.69]，径向最大 0.146（寻星镜） |
 * | 控制屏 | OBB | `telescope_screen_v5.glb`：0.235 × 0.200 × 0.044，局部 XY 为屏面 |
 * | 支架 | 圆柱（立柱 + 叉体） | `telescope_base_v5.glb`：立柱半径 0.158、叉体 0.198 |
 *
 * 1 cm 外扩不在这里加：由 [GrabShell.touches] 统一加一次（物体侧只加一次，§4.4）。
 */
object TelescopeGrabShells {

    /**
     * 抓握门槛（米）：掌心到物体表面 ≤ 手球 5.5 cm + 物体侧 1 cm。
     *
     * 三个部位共用同一个门（`grab-interaction.md` §2.1），所以"握筒 / 握屏 / 扶支架"
     * 三件事的接触难度一致，不会出现"镜子摸得到、屏幕摸不到"。
     */
    const val REACH_M: Float = GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M

    /** 镜筒胶囊半径（米，`s = 1`）：实测径向最大 0.146（寻星镜外沿），取 0.13 让主筒占主导。 */
    const val TUBE_RADIUS_AT_UNIT_M: Float = 0.13f

    /** 镜筒胶囊半长（米，`s = 1`）：覆盖整根筒身（实测 z ∈ [−0.70, +0.69]）。 */
    const val TUBE_HALF_LENGTH_AT_UNIT_M: Float = 0.70f

    /** 控制屏半宽（米，`s = 1`）：资产 x 跨度 0.235 的一半。 */
    const val SCREEN_HALF_WIDTH_AT_UNIT_M: Float = 0.1175f

    /** 控制屏半高（米，`s = 1`）：资产 y 跨度 0.200 的一半。 */
    const val SCREEN_HALF_HEIGHT_AT_UNIT_M: Float = 0.10f

    /** 控制屏半厚（米，`s = 1`）：资产 z 跨度 0.044 的一半。 */
    const val SCREEN_HALF_THICKNESS_AT_UNIT_M: Float = 0.022f

    /** 支架圆柱半径（米，`s = 1`）：叉体实测 0.198，取 0.20。 */
    const val STAND_RADIUS_AT_UNIT_M: Float = 0.20f

    /** 支架可抓段下限（米，`s = 1`，相对地面）：留 3 cm 避免"手刚落地"就命中。 */
    const val STAND_BOTTOM_AT_UNIT_M: Float = 0.03f

    /**
     * 支架可抓段上限（米，`s = 1`，相对地面）：0.98 m。
     *
     * 刻意压在支架屏连杆（`1.105`·`s`）以下 —— 再往上握拳应当是"抓屏 / 握筒"的即时动作，
     * 不能同时被支架的 3 s 自锁定抢走。
     */
    const val STAND_TOP_AT_UNIT_M: Float = 0.98f

    /** 双精度 → 本项目 `Vec3`（逐分量搬运，米）。 */
    private fun DoubleVec3.toVec3(): Vec3 = Vec3(x.toFloat(), y.toFloat(), z.toFloat())

    /**
     * 镜筒壳：沿当前光轴的胶囊。
     *
     * @param assemblyPositionM 装配根位置（Stage 米）
     * @param assemblyRotation 装配根旋转（装配根 → Stage）
     * @param scale 整机缩放 `s`
     * @param angles 当前镜筒指向（装配根坐标）
     */
    fun tubeShellM(
        assemblyPositionM: DoubleVec3,
        assemblyRotation: DoubleQuat,
        scale: Double,
        angles: TelescopeMountAngles,
    ): GrabShell.Capsule {
        val safeScale = if (scale.isFinite() && scale > 0.0) scale else 1.0
        val unitScale = safeScale.toFloat()
        val pivot =
            assemblyPositionM +
                assemblyRotation.rotate(TelescopeTubeGrip.PITCH_AXIS_LOCAL_M * safeScale)
        val direction = assemblyRotation.rotate(angles.direction())
        val pivotVec = pivot.toVec3()
        val axis = direction.toVec3()
        val half = TUBE_HALF_LENGTH_AT_UNIT_M * unitScale
        return GrabShell.Capsule(
            aM = pivotVec - axis * half,
            bM = pivotVec + axis * half,
            radiusM = TUBE_RADIUS_AT_UNIT_M * unitScale,
        )
    }

    /**
     * 控制屏壳：屏面 OBB。
     *
     * @param assemblyPositionM 装配根位置（Stage 米）
     * @param assemblyRotation 装配根旋转（装配根 → Stage）
     * @param scale 整机缩放 `s`
     * @param screenCenterLocalM 屏心（装配根坐标，米）
     * @param screenRotation 屏面姿态（装配根坐标：局部 XY 为屏面、Z 为厚度）
     */
    fun screenShellM(
        assemblyPositionM: DoubleVec3,
        assemblyRotation: DoubleQuat,
        scale: Double,
        screenCenterLocalM: DoubleVec3,
        screenRotation: DoubleQuat,
    ): GrabShell.Box {
        val safeScale = if (scale.isFinite() && scale > 0.0) scale else 1.0
        val unitScale = safeScale.toFloat()
        val center =
            assemblyPositionM + assemblyRotation.rotate(screenCenterLocalM * safeScale)
        // 屏面在装配根里的姿态：先按关节转，再按装配根转
        val localRotation = (assemblyRotation * screenRotation).normalized()
        return GrabShell.Box(
            centerM = center.toVec3(),
            rightAxis = localRotation.rotate(DoubleVec3(1.0, 0.0, 0.0)).toVec3(),
            upAxis = localRotation.rotate(DoubleVec3(0.0, 1.0, 0.0)).toVec3(),
            forwardAxis = localRotation.rotate(DoubleVec3(0.0, 0.0, 1.0)).toVec3(),
            halfExtentsM =
                Vec3(
                    SCREEN_HALF_WIDTH_AT_UNIT_M * unitScale,
                    SCREEN_HALF_HEIGHT_AT_UNIT_M * unitScale,
                    SCREEN_HALF_THICKNESS_AT_UNIT_M * unitScale,
                ),
        )
    }

    /**
     * 支架壳：竖直圆柱（从地面附近到支架屏连杆以下）。
     *
     * 支架不随俯仰 / 偏航转，轴线恒为世界 `+Y`；只跟装配根位置与缩放走。
     *
     * @param assemblyPositionM 装配根位置（Stage 米；其 `y` 就是地面）
     * @param scale 整机缩放 `s`
     */
    fun standShellM(
        assemblyPositionM: DoubleVec3,
        scale: Double,
    ): GrabShell.Cylinder {
        val safeScale = if (scale.isFinite() && scale > 0.0) scale else 1.0
        val unitScale = safeScale.toFloat()
        val bottom = assemblyPositionM.y.toFloat() + STAND_BOTTOM_AT_UNIT_M * unitScale
        val top = assemblyPositionM.y.toFloat() + STAND_TOP_AT_UNIT_M * unitScale
        return GrabShell.Cylinder(
            centerM =
                Vec3(
                    assemblyPositionM.x.toFloat(),
                    (bottom + top) * 0.5f,
                    assemblyPositionM.z.toFloat(),
                ),
            axisM = Vec3.UP,
            halfHeightM = (top - bottom) * 0.5f,
            radiusM = STAND_RADIUS_AT_UNIT_M * unitScale,
        )
    }
}
