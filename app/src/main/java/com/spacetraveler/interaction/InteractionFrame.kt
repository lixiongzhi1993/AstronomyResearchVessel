package com.spacetraveler.interaction

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.gaze.GazeResult
import com.spacetraveler.math.Vec3

/**
 * 本帧指向射线来自哪一路输入。
 *
 * 顺位是产品口径（`interaction-standard.md` §2.4）：**眼追 → 手柄 → 头朝向**。
 * 眼手协同是系统默认交互方式，所以有眼追数据时永远用它；没有才降级。
 *
 * @property CONTROLLER 手柄射线（模拟器只给静态占位位姿，KB C37）
 * @property EYE 眼追射线（眼球位置 + 注视方向，退化时方向已换回头朝向）
 * @property HEAD 头朝向（眼追不可用时的兜底）
 */
enum class PointerSource {
    CONTROLLER,
    EYE,
    HEAD,
}

/**
 * 一只手在本帧的**键位快照**（捏合 / 握拳 / 控制手）。
 *
 * 只收判定要用的结论，不收 26 个关节：关节跟随 [InteractionFrame.hands] 走原类型，
 * 因为抓握壳、手部形象、剑指滑动的几何口径各不相同，强行归一化会丢精度（§4.6.1）。
 *
 * @param kind 主手手势（分类器 + 去抖；捏合以双阈值滞回结果为准）
 * @param pinchHeld 任意一侧**稳定**捏合（[com.spacetraveler.gesture.PinchHold] 的输出）
 * @param pinchSide 正在捏合的那只手；`null` = 都没捏
 * @param fistHeld 抓握键（控制手存在且这一帧没有换手）
 * @param fistSide 控制手；`null` = 两只手都没握拳
 * @param grabHand 参与抓握的手（控制手优先，换手帧为 `null`）
 * @param gestureHand 发起手势的那只手（谁捏用谁的手）
 */
data class HandKeySnapshot(
    val kind: HandGesture,
    val pinchHeld: Boolean,
    val pinchSide: HandSide?,
    val fistHeld: Boolean,
    val fistSide: HandSide?,
    val grabHand: HandFrame?,
    val gestureHand: HandFrame?,
)

/**
 * **一帧的眼手协同快照**（采集层的唯一出口，设计见 `interaction-arbitration.md` §1）。
 *
 * ## 为什么要有它
 *
 * 在它之前，手与眼各有一条链路，各自在自己的消费者里读平台：
 *
 * | 消费者 | 以前怎么拿 | 后果 |
 * | --- | --- | --- |
 * | HUD | 自己在 `advanceHudPointer` 里读眼追 | 眼只服务 HUD，其它模块没有眼 |
 * | 天体唱片机 | 自己调 `sampleCabinHand()` + `cabinFistKeys` | 与 HUD 不同帧 |
 * | 舷窗 / 平板 / 望远镜 / 家具 | 同上 | 同上 |
 *
 * 现在它们都只读这一份**不可变快照**：同一帧里"哪只手在捏 / 哪只手是控制手 /
 * 眼睛指着哪"只有一个答案。谁都不许再自己读一次平台追踪。
 *
 * ## 不变式（测试锁这几条）
 *
 * 1. 快照一旦构造就不可变；模块之间只能读，不能改。
 * 2. `pointerSource` 与实际采用的方向必须一致：`CONTROLLER` ⇒ 方向来自手柄。
 * 3. `fistHeld == false` 时 `grabHand` 可以是 `null`，但**不许**为 `null` 时仍让抓握模块起抓
 *    （抓握模块读 [HandKeySnapshot.fistHeld] 与 `grabHand`，两者同源）。
 *
 * @param serial 本进程内的帧序号（单调递增；日志对齐用）
 * @param nowSeconds 本帧的单调时钟（秒，与 `System.nanoTime` 同一基准）
 * @param hands 本帧双手（已换算到 **content** 空间）
 * @param keys 手势 / 抓握键快照
 * @param gaze 眼链路输出；`null` = 本帧没有推进眼链路（HUD 未启用时也应当有值）
 * @param pointerOriginM 本帧指向射线起点（content 空间，米）
 * @param pointerDirection 本帧指向射线方向（单位向量，content 空间）
 * @param pointerSource 这条射线来自哪一路
 */
data class InteractionFrame(
    val serial: Long,
    val nowSeconds: Double,
    val hands: List<HandFrame>,
    val keys: HandKeySnapshot,
    val gaze: GazeResult?,
    val pointerOriginM: Vec3,
    val pointerDirection: Vec3,
    val pointerSource: PointerSource,
) {
    /** 本帧是否至少有一只可用的手。 */
    val hasHands: Boolean get() = hands.isNotEmpty()

    /** 本帧指向是不是眼追（读数与日志判读用）。 */
    val pointerFromGaze: Boolean get() = pointerSource == PointerSource.EYE
}

/**
 * 装配 [InteractionFrame] 的**纯函数**（零 SDK、零状态，JVM 可逐帧重放）。
 *
 * 它只做两件事：① 把各路输入的结论拼成一份快照；② 按产品顺位选指向射线。
 * 判定本身（捏合滞回 / 控制手仲裁 / 手势分类）都在各自的领域类里，这里不重算。
 */
object InteractionFrameBuilder {

    /**
     * 装配一帧。
     *
     * @param serial 帧序号
     * @param nowSeconds 单调时钟（秒）
     * @param hands 本帧双手（content 空间）
     * @param keys 手势 / 抓握键快照
     * @param gaze 眼链路输出；`null` = 本帧没有眼链路（例如 HUD 模块被关掉）
     * @param controllerPointer 手柄射线（content 空间）；`null` = 没有手柄位姿
     * @param headEyeM 头部眼位（content 空间，米）—— 兜底起点
     * @param headForward 头朝向（单位向量）—— 兜底方向
     * @param forcedSource 调试强制源（`hud pointer gaze|controller|auto`）；`null` = 走产品顺位
     * @return 本帧快照
     */
    fun build(
        serial: Long,
        nowSeconds: Double,
        hands: List<HandFrame>,
        keys: HandKeySnapshot,
        gaze: GazeResult?,
        controllerPointer: PointerRayInput?,
        headEyeM: Vec3,
        headForward: Vec3,
        forcedSource: PointerSource? = null,
    ): InteractionFrame {
        val eyeOrigin = gaze?.originM ?: headEyeM
        val eyeDirection = gaze?.direction ?: headForward
        val eyeUsable = gaze?.hasEyeData == true
        val (originM, direction, source) =
            when (forcedSource) {
                // 调试强制：只改"用哪一路"，不改任何判定口径（`debug-isolation.mdc`）
                PointerSource.CONTROLLER ->
                    if (controllerPointer != null) {
                        Triple(controllerPointer.originM, controllerPointer.direction, PointerSource.CONTROLLER)
                    } else {
                        Triple(eyeOrigin, eyeDirection, PointerSource.EYE)
                    }
                PointerSource.EYE -> Triple(eyeOrigin, eyeDirection, PointerSource.EYE)
                PointerSource.HEAD -> Triple(headEyeM, headForward, PointerSource.HEAD)
                // 产品顺位：眼追 → 手柄 → 头朝向
                null ->
                    when {
                        eyeUsable -> Triple(eyeOrigin, eyeDirection, PointerSource.EYE)
                        controllerPointer != null ->
                            Triple(
                                controllerPointer.originM,
                                controllerPointer.direction,
                                PointerSource.CONTROLLER,
                            )
                        else -> Triple(headEyeM, headForward, PointerSource.HEAD)
                    }
            }
        return InteractionFrame(
            serial = serial,
            nowSeconds = nowSeconds,
            hands = hands,
            keys = keys,
            gaze = gaze,
            pointerOriginM = originM,
            pointerDirection = direction,
            pointerSource = source,
        )
    }
}

/**
 * 手柄射线的一次读数（content 空间）。
 *
 * 不复用 `hud.HudPointer`：那是 HUD 的类型，`interaction` 在它下面
 * （`hud` 已经 import `interaction`，反过来会成环）。
 *
 * @param originM 射线起点（米，content 空间）
 * @param direction 射线方向（不必归一化，消费侧会归一化）
 */
data class PointerRayInput(
    val originM: Vec3,
    val direction: Vec3,
)
