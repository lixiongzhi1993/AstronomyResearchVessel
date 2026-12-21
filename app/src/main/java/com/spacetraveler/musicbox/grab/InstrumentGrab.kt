package com.spacetraveler.musicbox.grab

import com.spacetraveler.interaction.GrabRotation
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 天体唱片机**中心乐器**的即时抓握（设计 §8.6：`GrabMode.INSTANT`）。
 *
 * ## 语义
 *
 * - **抓住**：握拳 + 掌心到中心锚点 ≤ [pickRadiusM]（0.13 m = 核心球 0.10 + 3 cm 余量），
 *   当帧生效（不等 3 s —— 它不是自锁定部位）。
 * - **跟手**：整机位置 = 掌心 + 抓住那一刻的偏移；**位移夹在召唤原点 [maxDisplacementM] 内**
 *   （需求："限制在召唤原点 1.2 m 内"），夹取发生在写入之前，所以手伸到 3 m 外也不会把
 *   唱片机拖出舱外。
 * - **跟手腕**：旋转 = `Δ(手) · 起点姿态`，按 [GrabRotation.STEP_DEGREES]（1°）量化。
 *   没有手腕姿态（手柄 / 只剩掌心）时退化为纯平移。
 * - **松手**：停在当前位姿（不弹回），旋转也保留；下一次握住从**当前**姿态继续。
 *
 * ## 为什么旋转只给"中心乐器"，不给整套轨道
 *
 * 需求（§8.7）明确"旋转不进轨道计算"，而轨道上的天体必须**北极始终朝上**
 * （§8.5 / `recordPoleDirection` 判据 `y ≈ 1`）。若把旋转写进整机根节点，
 * 公转面与天体极轴会一起被扳歪，判据立刻失效。所以适配层把这条旋转写进
 * `corePivot`（乐器自己的枢轴），根节点只平移。
 *
 * ## 为什么这个类不碰 SDK
 *
 * 它只算"该不该抓、抓住后整机该在哪、该转多少"。读写实体留在 `MusicBoxTurntableRig`，
 * 于是 JVM 里能直接测命中 / 夹取 / 旋转量化 / 松手保持，不需要模拟器。
 *
 * 全部坐标是 **Stage 坐标**（米，原点在玩家脚下、`+Y` 向上、`−Z` 为正前方）。
 *
 * @param pickRadiusM 抓握命中半径（米）：掌心到中心锚点的距离上限
 * @param maxDisplacementM 位移上限（米）：相对召唤原点的最大平移量
 */
class InstrumentGrab(
    private val pickRadiusM: Float = DEFAULT_PICK_RADIUS_M,
    private val maxDisplacementM: Float = DEFAULT_MAX_DISPLACEMENT_M,
) {

    /**
     * 中心乐器的当前位姿。
     *
     * @param centerM 锚点位置（米，Stage 坐标）—— 公转圆心，不是模型原点
     * @param rotation 乐器枢轴的完整姿态（局部 → Stage）；`null` = 还没有旋转（保持装配姿态）
     */
    data class Pose(
        val centerM: Vec3,
        val rotation: FlightQuat? = null,
    )

    /**
     * 一次 [update] 的结果。
     *
     * @param holding 这一帧是否正被抓住（跟手）
     * @param started 这一帧是否**刚抓住**（调用方据此打日志）
     * @param centerM 抓住时整机该在的位置（米，已按上限夹取）；没抓住时 `null`（保持原位）
     * @param rotation 抓住时乐器枢轴该摆的姿态（1° 量化后的绝对量）；`null` = 本帧不改姿态
     */
    data class Step(
        val holding: Boolean,
        val started: Boolean = false,
        val centerM: Vec3? = null,
        val rotation: FlightQuat? = null,
    )

    /** 是否正被抓住。 */
    var isHolding: Boolean = false
        private set

    /**
     * 乐器枢轴的当前旋转（绝对量，局部 → Stage）。
     *
     * 松手后仍然保留：需求"松手停在当前位姿"，下次握住从这条姿态继续，
     * 而不是回到装配姿态再转一次（那会看到"手一握就跳正"）。
     */
    var rotation: FlightQuat? = null
        private set

    /** 抓住瞬间"整机锚点 − 掌心"的偏移（米）：跟手时保持不变，物体不跳。 */
    private var offsetM: Vec3 = Vec3.ZERO

    /** 抓住瞬间的手腕姿态：抓握旋转按"相对起点"算，避免逐帧累积漂移。 */
    private var startHandQuat: FlightQuat? = null

    /** 抓住瞬间的乐器姿态：同上，作为旋转的绝对起点。 */
    private var startInstrumentQuat: FlightQuat? = null

    /**
     * 推进一帧。
     *
     * @param instrument 本帧中心乐器位姿（还没被本次抓握改动过）
     * @param summonOriginM 召唤原点（米）：位移夹取的圆心；`null` = 没有原点，不夹取
     * @param handM 本帧**掌心**位置（米）；`null` = 没有手部数据
     * @param handQuat 本帧**手腕**姿态（局部 → Stage）；`null` = 没有旋转数据（纯平移）
     * @param fistHeld 本帧是否保持握拳（抓握键）
     * @return 见 [Step]
     */
    fun update(
        instrument: Pose,
        summonOriginM: Vec3?,
        handM: Vec3?,
        handQuat: FlightQuat?,
        fistHeld: Boolean,
    ): Step {
        if (!fistHeld) {
            isHolding = false
            startHandQuat = null
            startInstrumentQuat = null
            return Step(holding = false)
        }
        if (handM == null) {
            // 握拳成立但本帧没有掌心（追踪丢帧 / 调试手关掉）：松开，别让整机挂在"手里"
            isHolding = false
            startHandQuat = null
            startInstrumentQuat = null
            return Step(holding = false)
        }
        if (isHolding) {
            val target = clampedCenter(handM + offsetM, summonOriginM)
            val startRoot = startInstrumentQuat
            val targetRotation =
                if (startRoot == null) {
                    null
                } else {
                    GrabRotation.following(startRoot, startHandQuat, handQuat)
                }
            if (targetRotation != null) rotation = targetRotation
            return Step(holding = true, centerM = target, rotation = targetRotation)
        }
        if (handM.distanceTo(instrument.centerM) > pickRadiusM) return Step(holding = false)
        offsetM = instrument.centerM - handM
        startHandQuat = handQuat
        startInstrumentQuat = instrument.rotation ?: rotation ?: FlightQuat.IDENTITY
        isHolding = true
        return Step(
            holding = true,
            started = true,
            centerM = clampedCenter(instrument.centerM, summonOriginM),
            rotation = rotation,
        )
    }

    /**
     * 放过这次抓握（收起唱片机 / 场景重建）：只清状态，不动任何实体。
     *
     * 旋转**不**清：乐器姿态是"装置当前长什么样"，收起再召唤应当仍是同一姿态
     * （与位移同一条口径 —— 重新召唤会把位置写回原点，但朝向没有理由跳变）。
     */
    fun initialize(rotation: FlightQuat?) {
        cancel()
        this.rotation = rotation
    }

    fun cancel() {
        isHolding = false
        offsetM = Vec3.ZERO
        startHandQuat = null
        startInstrumentQuat = null
    }

    /** 把目标位置夹到召唤原点 [maxDisplacementM] 之内（球面夹取，不逐轴夹）。 */
    private fun clampedCenter(targetM: Vec3, originM: Vec3?): Vec3 =
        if (originM == null) targetM else clampToOrigin(targetM, originM, maxDisplacementM)

    companion object {
        /**
         * 抓握命中半径（米）：`CORE_RADIUS_M (0.10) + 0.03`。
         *
         * 依据 §8.6「掌心到锚点 ≤ CORE_RADIUS_M + 0.03 = 0.13」。留 3 cm 是为了容忍
         * "手罩在 20 cm 球外面"（乐器只占球内一部分，玩家看不到那个球的边界）。
         */
        const val DEFAULT_PICK_RADIUS_M: Float = 0.13f

        /** 位移上限（米）：需求"限制在召唤原点 1.2 m 内"。 */
        const val DEFAULT_MAX_DISPLACEMENT_M: Float = 1.2f

        /**
         * 把位置夹到圆心的球内（纯函数，单测直接断言）。
         *
         * 球面夹取而不是逐轴夹：逐轴夹会把"斜着往前伸"变成"沿墙角走"，
         * 玩家看到的是一条折线（两轴先后触顶），球面夹取则沿径向停住。
         *
         * @param targetM 期望位置（米）
         * @param originM 圆心（米）
         * @param maxM 半径（米）；`<= 0` 表示不夹取
         * @return 夹取后的位置；`target` 在球内时原样返回
         */
        fun clampToOrigin(targetM: Vec3, originM: Vec3, maxM: Float): Vec3 {
            if (maxM <= 0f) return targetM
            val delta = targetM - originM
            val distance = delta.length()
            if (!distance.isFinite() || distance <= maxM) return targetM
            return originM + delta * (maxM / distance)
        }
    }
}
