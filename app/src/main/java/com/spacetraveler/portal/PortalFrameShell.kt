package com.spacetraveler.portal

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 传送门**门框**的凸体近似壳（Stage 米）：2 段立柱 OBB + 1 段横梁 OBB，门洞内是空的。
 *
 * ## 为什么单独成文件
 *
 * 判定几何与 rig 的读写分开，才能在 JVM 里直接锁住"站在门洞里不该能搬门"
 * （BUG-0305 的教训：适配器一接平台就测不了，最后只剩真机试）。
 * 组合根只负责把 `DoorPose` 递进来，这里不 import 任何 SDK 类型。
 *
 * ## 三段怎么摆（门局部坐标：`right` = 门宽方向、`up` = +Y、`forward` = 门正面）
 *
 * | 段 | 中心（相对地板） | 半尺寸（右, 上, 法向） |
 * | --- | --- | --- |
 * | 左立柱 | `right = −(开口/2 + 柱宽/2)`，`up = 框高/2` | `(柱宽/2, 框高/2, 进深/2)` |
 * | 右立柱 | 同上取正 | 同上 |
 * | 横梁 | `up = 框高 − 梁高/2` | `(开口宽/2, 梁高/2, 进深/2)` |
 *
 * 立柱取全高、横梁只跨开口宽：三段拼起来正好是"整盒减掉门洞"，不会在角上留缝，
 * 也不会把门洞重复覆盖。门槛（`THRESHOLD_HEIGHT_M`）不进壳 —— 设计定的是立柱 + 横梁，
 * 且门槛贴地，抬门靠立柱即可。
 *
 * @param centerXM 门心水平 x（Stage 米）
 * @param centerZM 门心水平 z（Stage 米）
 * @param floorYM 门所在地板高度（Stage 米）：门框从它往上长
 * @param yawRadians 门偏航（弧度，绕 +Y；与 [DoorPose.yawRadians] 同口径）
 * @return 复合壳（固定 3 个子壳；尺寸全部取 [PairedPortalModel] 常量）
 */
fun portalFrameShellOf(
    centerXM: Float,
    centerZM: Float,
    floorYM: Float,
    yawRadians: Float,
): GrabShell {
    val sinYaw = sin(yawRadians.toDouble()).toFloat()
    val cosYaw = cos(yawRadians.toDouble()).toFloat()
    // 门局部轴（与 PairedPortalModel.frontDirection 同一式子）
    val right = Vec3(-cosYaw, 0f, sinYaw)
    val up = Vec3.UP
    val forward = Vec3(-sinYaw, 0f, -cosYaw)

    val outerHeight = PairedPortalModel.FRAME_OUTER_HEIGHT_M.toFloat()
    val postWidth = PairedPortalModel.POST_WIDTH_M.toFloat()
    val headHeight = PairedPortalModel.HEAD_HEIGHT_M.toFloat()
    val openingWidth = PairedPortalModel.OPENING_WIDTH_M.toFloat()
    val halfDepth = (PairedPortalModel.FRAME_DEPTH_M / 2.0).toFloat()

    /** 门局部（右/上偏移）→ Stage 中心点。 */
    fun centerOf(rightOffsetM: Float, upOffsetM: Float): Vec3 =
        Vec3(centerXM, 0f, centerZM) + right * rightOffsetM + up * (floorYM + upOffsetM)

    fun box(
        rightOffsetM: Float,
        upOffsetM: Float,
        halfRightM: Float,
        halfUpM: Float,
    ): GrabShell.Box =
        GrabShell.Box(
            centerM = centerOf(rightOffsetM, upOffsetM),
            rightAxis = right,
            upAxis = up,
            forwardAxis = forward,
            halfExtentsM = Vec3(halfRightM, halfUpM, halfDepth),
        )

    val postOffset = openingWidth * 0.5f + postWidth * 0.5f
    return GrabShell.Compound(
        listOf(
            box(
                rightOffsetM = -postOffset,
                upOffsetM = outerHeight * 0.5f,
                halfRightM = postWidth * 0.5f,
                halfUpM = outerHeight * 0.5f,
            ),
            box(
                rightOffsetM = postOffset,
                upOffsetM = outerHeight * 0.5f,
                halfRightM = postWidth * 0.5f,
                halfUpM = outerHeight * 0.5f,
            ),
            box(
                rightOffsetM = 0f,
                upOffsetM = outerHeight - headHeight * 0.5f,
                halfRightM = openingWidth * 0.5f,
                halfUpM = headHeight * 0.5f,
            ),
        ),
    )
}
