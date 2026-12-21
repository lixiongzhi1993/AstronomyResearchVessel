package com.spacetraveler.companion

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 两件**可抓放道具**（栖杆 / 天星花蜜）的抓握几何（**纯函数**，零 SDK，JVM 可测）。
 *
 * ## 为什么单独一个文件
 *
 * 抓握壳的形状必须与实物一致（`GrabShell` 的注释：球 / 盒子按件的真实形状登记），
 * 而"这个件有多大"是 [CompanionSpec] 里已经定过的数字。把"尺寸 → 盒子（含偏航）"
 * 这一步抽出来，就能在 JVM 里直接断言"杆转了 90° 之后长边横在 X 上"，
 * 不必进模拟器往空气里握手。
 *
 * ## 锚点取几何中心，不取底面
 *
 * 抓握判定用的是**整件的空间占位**：手贴到杆端、花盆口都该算"贴住"。
 * 底面中心（`y = 0`）是**放置**口径（吸附 / 是否放平），两者不要混用 ——
 * 底面在杆脚时，把手伸到杆顶去抓会差 0.065 m 判不进去。
 *
 * ## 坐标系
 *
 * 入参与返回值都是**内容空间**（米），与 `CompanionSystem` 的实体一致
 * （追踪值在进入抓握判定前已由 `StageToContentFrame` 换算，见 BUG-0328 §11）。
 */
object CompanionPropShapes {

    /**
     * 栖杆的抓握锚点（杆的几何中心）。
     *
     * @param baseM 杆底座中心（内容空间米）
     * @return 锚点 = 底座 + 上方向 × 半高
     */
    fun perchAnchorM(baseM: Vec3, rotation: FlightQuat = FlightQuat.IDENTITY): Vec3 =
        baseM + rotation.rotate(Vec3.UP) * (CompanionSpec.PERCH_SIZE_M.y * 0.5f)

    /**
     * 花盆的抓握锚点（整朵花的几何中心）。
     *
     * @param baseM 花盆底面中心（内容空间米）
     * @return 锚点 = 底面 + 上方向 × 半高
     */
    fun nectarAnchorM(baseM: Vec3): Vec3 = baseM + Vec3.UP * (CompanionSpec.FLOWER_SIZE_M.y * 0.5f)

    /**
     * 栖杆的抓握壳：一个**会跟着偏航转**的长方体。
     *
     * 用长方体的理由：杆是 0.052 × 0.065 × 0.197 的细长件，球近似会让"杆端外侧 10 cm 的空气"
     * 也算贴住；长方体则只在实物周围留出 `GRAB_SHELL_SLACK_M`。
     *
     * @param baseM 杆底座中心（内容空间米）
     * @param yawRadians 杆的偏航（弧度，绕 +Y，与 `PerchRig.moveTo` 同一口径）
     * @return 长方体壳；三个轴跟着偏航转（杆被玩家转过 90° 后长边横在 X 上）
     */
    fun perchShell(baseM: Vec3, yawRadians: Float): GrabShell = perchShell(baseM, yawQuaternion(yawRadians))

    fun perchShell(baseM: Vec3, rotation: FlightQuat): GrabShell {
        return GrabShell.Box(
            centerM = perchAnchorM(baseM, rotation),
            rightAxis = rotation.rotate(Vec3.RIGHT),
            upAxis = rotation.rotate(Vec3.UP),
            // 第三个轴用**道具局部 +Z**（不是 `Vec3.FORWARD` = −Z）：`GrabShell.Box` 的三轴是
            // 物体的局部基，与 `CockpitGrabEnvelope` / `TelescopeGrabShells` 的写法一致。
            forwardAxis = rotation.rotate(Vec3(0f, 0f, 1f)),
            halfExtentsM = CompanionSpec.PERCH_SIZE_M * 0.5f,
        )
    }

    /**
     * 花盆的抓握壳：一个轴对齐长方体（花没有玩家可转的偏航，摆位只改底面位置）。
     *
     * @param baseM 花盆底面中心（内容空间米）
     * @return 长方体壳（长边沿 Z：0.210 宽 / 0.319 高 / 0.184 深）
     */
    fun nectarShell(baseM: Vec3): GrabShell =
        GrabShell.Box(
            centerM = nectarAnchorM(baseM),
            rightAxis = Vec3.RIGHT,
            upAxis = Vec3.UP,
            // 同 `perchShell`：三轴是道具局部基，+Z 为第三个轴。
            forwardAxis = Vec3(0f, 0f, 1f),
            halfExtentsM = CompanionSpec.FLOWER_SIZE_M * 0.5f,
        )

    /** 绕 +Y 的偏航四元数（与 `PerchRig` / `HummingbirdRig` 同口径）。 */
    fun yawQuaternion(yawRadians: Float): FlightQuat {
        val half = yawRadians * 0.5f
        return FlightQuat(0f, sin(half), 0f, cos(half))
    }
}
