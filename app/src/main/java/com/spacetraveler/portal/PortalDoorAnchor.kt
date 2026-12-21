package com.spacetraveler.portal

import com.spacetraveler.math.HorizontalPoint

/**
 * 一扇门"上一帧采样锚点"的持有者（纯逻辑，零 SDK、JVM 可测）。
 *
 * ## 为什么要有它（BUG-0284）
 *
 * 穿行判定的输入永远是"上一帧锚点 + 本帧采样"。但世界是"人不动、世界动"的实现方式
 * （见 `content/SurfaceWorldRig.applyWorldShift`），于是**门的位移**里混进了两种意图完全不同的东西：
 *
 * - **走**：每帧几厘米（60 fps 下 1.2 m/s ≈ 2 cm），跨越点插值才有意义；
 * - **传送 / 重摆**：一帧几米到几十米（`avatar travel`、门重摆、`door walk` 交还真实眼位）。
 *   把它当"走过去"，会在门净开口里凭空插值出一个跨越点，触发一次**产品级**回舱切换。
 *
 * 纯函数看不出"这一帧是走还是传送"（两者在采样上只差一个步长），所以判据必须由调用方给：
 * 谁声明自己是传送，谁就**先**调 [invalidate] 再往下走。这里只提供这一个显式出口，
 * 不给"猜步长阈值"留口子 —— 产品 `SETTLE` 一次也能平移几米，按步长切会把正常走路切坏。
 *
 * @see PortalDoorTick 单帧判定（采样 / 穿行 / 观察侧）
 */
class PortalDoorAnchor {

    /** 上一帧锚点；`null` = 还没有（首帧 / 刚作废），此时一定不判跨越。 */
    private var anchor: DoorFrameSample? = null

    /** 供日志取"跨越前"的采样（必须在 [step] 之前读，见 `SurfaceWorldRig.tickExteriorDoor`）。 */
    val lastSample: DoorFrameSample?
        get() = anchor

    /**
     * 作废锚点：下一帧**一定**不判跨越。
     *
     * 四种调用时机（每一种都对应一种"眼位被搬过去"的事实）：
     * 1. 调试传送（`avatar travel`，一次跨几米）；
     * 2. 门重摆 / `door place`（门自己换了位置或朝向）；
     * 3. `door walk` 走完，假设眼位瞬移回真实眼位；
     * 4. 首次摆放（还没有可比的上一次采样）。
     */
    fun invalidate() {
        anchor = null
    }

    /**
     * 推进一帧：用当前锚点判跨越，并把本帧采样（或更早的带外锚点）存成下一帧的输入。
     *
     * @param eyeXZ 眼睛水平位置（米，Stage 坐标）
     * @param eyeYM 眼睛高度（米，Stage 坐标）
     * @param pose 门位姿（米，Stage 坐标）
     * @param previousSide 上一次观察侧（消抖用；`null` = 还没有）
     */
    fun step(
        eyeXZ: HorizontalPoint,
        eyeYM: Double,
        pose: DoorPose,
        previousSide: DoorFaceSide?,
    ): DoorTickResult {
        val result =
            PortalDoorTick.step(
                previous = anchor,
                eyeXZ = eyeXZ,
                eyeYM = eyeYM,
                pose = pose,
                previousSide = previousSide,
            )
        anchor = result.anchor
        return result
    }
}
