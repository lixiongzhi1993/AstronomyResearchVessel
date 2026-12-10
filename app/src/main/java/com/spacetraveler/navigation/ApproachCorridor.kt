package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * **接近走廊**：系内超巡 / 亚光速时，按"到最近天体"的**闭合速度**限速，防止一帧跨过退出壳。
 *
 * ## 为什么需要它（不是调参，是缺一段控制律）
 *
 * 行星系超巡满速约 200 c，一帧（1/60 s）位移约 **10⁶ km**，而地球直径只有 1.27×10⁴ km ——
 * 一帧能穿过 78 个地球。实测（2026-11-18 模拟器）从地球半角 4°（距心约 9.1 万 km）满杆飞向地球：
 *
 * ```
 * +4 s  SURFACE-GATE: 受到天体干扰，强制退出行星系超巡（天体半角=0.85° 门槛=72.5°，表面刷回）
 * +4 s  SURFACE-GATE: 触地悬停 天体=地球 最小离地=-6138560.95m 悬停=5.0m
 * ```
 *
 * `天体半角=0.85°` 说明**从来没有经过 72.5° 那个"占满视野"的瞬间**：船已经在地表下
 * 6,138 km，靠 `SurfaceContact` 的扫掠最小值捞回来。那是**救援**，不是降落。
 *
 * 引力井限速（[SystemCruiseState.gravityWellCappedStepAu]）只按"到**主星**的距离"算，
 * 对"飞向某颗行星"完全不看 —— 所以本对象补的是那一半。
 *
 * ## 限速律：闭合速度 ≤ 距离 ÷ [TIME_TO_IMPACT_SECONDS]
 *
 * 一句话：**任何时刻都还有 ≥ 10 s 才撞上**。写成速度上限（而不是"每帧位移 ≤ 0.1 × d"）
 * 是因为后者**与帧率耦合**：30 fps 下允许的速度是 60 fps 的两倍，换台设备手感就变。
 * 这里是 `d(t) = d₀ · e^(−t / T)` 的几何逼近，与帧率无关（见 `ApproachCorridorTest` 的幂等用例）。
 *
 * ## 为什么不是离地高度闸
 *
 * 2026-11-18 试过在此基础上再叠一道"一帧闭合量 ≤ 离平均球面的高度"，想顺手消掉
 * 实测的 `最小离地=-1429.44m`（最后一帧越过地表、由扫掠最小值捞回）。**实测失败，已撤回**：
 *
 * 1. 平均球面不是地表。地球脚下那一点的海盆比平均球面低 3.7 km，船被卡在
 * 平均球面（"离地 3.7 km"）就再也不动 —— 既不落地也不下坠。
 * 2. 这个数只说明"这一帧的路径最低点在地表下 1.4 km"，**不是船的最终位置**：
 * `SurfaceContact.minimumAlong` 取扫掠最小值后，同一帧就把船刷回 5 m 悬停，
 * 玩家看不到任何一帧在地下的画面。亚光速一帧最多 3.3 km，量级上也吃不掉什么。
 * 3. 要真按地形卡，就得把每颗天体的高度场传进来；那属于贴地判定的职责
 * （它已经有地形采样与扫掠），不属于这个只认中心距的纯函数。
 *
 * ## 只约束"正在靠近"的那个方向
 *
 * 限的是**径向闭合分量**，不是总速度：横向掠过某颗行星（`船头·指向天体 ≤ 0`）完全不受约束。
 * 否则"从地球飞向火星"会被侧面的地球一直压着速度。
 *
 * ## 坐标系
 *
 * 全部是**系内局部坐标**（原点 = 主星中心，AU）。船头也必须是系内局部分量
 * （`SystemSkyFromCruise.localDirectionOf` 的产物）—— 拿天球船头来比较是跨坐标系，符号会翻（BUG-0018）。
 */
object ApproachCorridor {

    /**
     * 闭合速度上限的时间常数（秒）：**限速 = 到该天体的距离 ÷ 10**。
     *
     * 10 s 的依据（负责人 2026-11-18 拍板）：任何一帧都要"还有 ≥10 s 才撞上"。
     * 于是从 4° 半角（9.1 万 km）飞到退出壳（约 6,680 km）的过程是
     * `10 · ln(91270 / 6680) ≈ 26 s` —— 是一段**看得见的逼近**，而不是一帧穿透。
     *
     * 调小（3 s）会变成"到门口才猛刹"，调大（30 s）会让系内巡航长期被压成爬行。
     * 改这个数只需要改这一处。
     */
    const val TIME_TO_IMPACT_SECONDS = 10.0

    /**
     * 本帧最多能走多远（AU，与 [requestedAu] 同号）。
     *
     * ## 判据
     *
     * 对每个天体求"径向闭合量上限"，取最紧的那一条：
     *
     * ```
     * 允许闭合 = d · (1 − e^(−Δt/T))      // 一帧内距离最多缩掉这么多
     * 允许步长 = 允许闭合 ÷ cosθ         // cosθ = 行进方向 · (天体 − 船位)/d
     * ```
     *
     * `cosθ ≤ 0`（侧向 / 背离）不参与比较：那时候"闭合"根本不成立。
     * **行进方向 = 船头 × sign(位移)**：倒车时用 −船头，否则倒着撞上去完全不减速。
     *
     * ## 输入不合法时原样返回（这是限速器，不是闸门）
     *
     * 与 [SystemCruiseState.gravityWellCappedStepAu] 的约定一致：位移为 0 / 非有限、
     * `Δt` 非正、船头长度为 0 —— 一律返回 `requestedAu`。真实推进由
     * [SystemCruiseState.advance] 自己丢掉非法位移，这里不该替它做决定。
     *
     * @param requestedAu 本帧原始请求位移（AU，**可正可负**：负 = 倒车）
     * @param headingLocal 船头单位方向（**系内局部**坐标）
     * @param shipAu 本帧起点船位（AU，系内局部）
     * @param bodyCentersAu 参与限速的天体中心（AU，系内局部；主星原点也要在列表里）
     * @param deltaSeconds 帧时长（秒）
     * @return 限速后的位移（AU，与 [requestedAu] 同号）
     */
    /**
     * @param timeToImpactSeconds 这一帧的"到站时间常数"（秒）。默认 [TIME_TO_IMPACT_SECONDS]，
     *   即现行手感不变。接近行星且正在藏材质预热时，由
     *   [com.spacetraveler.surface.gpu.SurfaceWarmupApproachLaw.timeConstantSeconds] 传入更大的值：
     *   它**只改变减速的斜率**，判定链（视界 / 停靠 / 触界降档）全部照旧生效
     *   （`first-principles.mdc` §四允许连续运动学控制，禁止跳变）
     * @return 限速后的位移（AU，与 [requestedAu] 同号）
     */
    fun clampedStepAu(
        requestedAu: Double,
        headingLocal: Vec3,
        shipAu: DoubleVec3,
        bodyCentersAu: List<DoubleVec3>,
        deltaSeconds: Double,
        timeToImpactSeconds: Double = TIME_TO_IMPACT_SECONDS,
    ): Double {
        if (requestedAu == 0.0 || !requestedAu.isFinite()) return requestedAu
        if (!(deltaSeconds > 0.0) || !deltaSeconds.isFinite()) return requestedAu
        if (bodyCentersAu.isEmpty()) return requestedAu
        // 非法的时间常数不许把限速器变成闸门：退回现行常量
        val horizonSeconds =
            if (timeToImpactSeconds.isFinite() && timeToImpactSeconds > 0.0) {
                timeToImpactSeconds
            } else {
                TIME_TO_IMPACT_SECONDS
            }
        val heading = headingLocal.normalized()
        if (heading.lengthSquared() < 0.5f) return requestedAu

        // 一帧内"距离最多缩掉的比例"：与帧长相关，与帧率无关（拆成两帧与一帧的乘积相同）
        val decay = exp(-deltaSeconds / horizonSeconds)
        if (!decay.isFinite() || decay >= 1.0) return requestedAu

        // 倒车时实际位移方向是 −船头：限速必须按"真正往哪走"算，否则倒着撞上去完全不减速。
        val travelSign = if (requestedAu < 0.0) -1.0 else 1.0

        var magnitude = abs(requestedAu)
        bodyCentersAu.forEach { center ->
            val dx = center.x - shipAu.x
            val dy = center.y - shipAu.y
            val dz = center.z - shipAu.z
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            if (!distance.isFinite() || distance <= 0.0) return@forEach
            // 行进方向与"指向该天体"的夹角余弦：≤ 0 = 不靠近，不约束
            val closingCosine =
                travelSign * (heading.x * dx + heading.y * dy + heading.z * dz) / distance
            if (!(closingCosine > 0.0)) return@forEach
            // 只按**球心距**卡，不按离地高度卡 —— 理由见类注释「为什么不是离地高度闸」。
            val allowedClosingAu = distance * (1.0 - decay)
            val allowedStepAu = allowedClosingAu / closingCosine
            if (allowedStepAu < magnitude) magnitude = allowedStepAu
        }
        return if (requestedAu < 0.0) -magnitude else magnitude
    }

    /**
     * **到瞄准点**的总步长上限：与 [clampedStepAu] 同一条 10 s 到站律，但**不看方向**。
     *
     * ## 为什么天体只需要闭合分量、瞄准点却要总步长
     *
     * 天体是"撞上去才算输"，横着掠过没有任何代价，所以 [clampedStepAu] 只压闭合分量。
     * 瞄准点不一样：这条航路要求"下一帧还在往它走"，而超巡的**速度与船头刚性耦合**
     * （速度 = 船头 × 档位速度，见 `status` 读数）。于是"转身"在大速度下等于**瞬移**：
     *
     * ```
     * 2026-11-25 模拟器：船到门后要转身 154°，偏差从 1° 跳到 154.5°，
     * 这 2 s 里沿旧船头方向飞了 0.16 AU，第 14 s 到 1.386 AU —— 再被走廊拉回。
     * ```
     *
     * 用同一条律把**总步长**也压成 `d(1 − e^(−Δt/10))`，转身期间到瞄准点的距离最坏按
     * `e^(t/10)` 增长，几秒的转身只放大到 1–2 倍，不会变成跨 AU 的跳变。
     *
     * ## 为什么不会卡死交接
     *
     * 交接判据看的是**到天体中心的距离**（`≤ 1.02 × 接近壳`），不是 `d_aim`。
     * 瞄准点在壳面上，`d_aim → 0` 时球心距还在 1.02 壳之外，交接照样触发
     * （地球量级：从 6×壳 走到 1.02×壳 约 16 s）。
     *
     * ## 输入不合法时原样返回（限速器，不是闸门）
     *
     * @param stepAu 本帧原始位移（AU，可正可负）
     * @param aimPointAu 当前瞄准点（AU，系内局部坐标）
     * @param shipAu 本帧起点船位（AU，系内局部）
     * @param deltaSeconds 帧时长（秒）
     * @param timeToImpactSeconds 这一帧的"到站时间常数"（秒）。默认 [TIME_TO_IMPACT_SECONDS]，
     *   与 [clampedStepAu] 同义：藏材质预热时两条律必须**用同一个数**，否则总步长那条
     *   （常量 10 s）会先收紧，减速被它抵消掉
     * @return 限速后的位移（AU，与 [stepAu] 同号）
     */
    fun cappedStepTowardAim(
        stepAu: Double,
        aimPointAu: DoubleVec3,
        shipAu: DoubleVec3,
        deltaSeconds: Double,
        timeToImpactSeconds: Double = TIME_TO_IMPACT_SECONDS,
    ): Double {
        if (stepAu == 0.0 || !stepAu.isFinite()) return stepAu
        if (!(deltaSeconds > 0.0) || !deltaSeconds.isFinite()) return stepAu
        val horizonSeconds =
            if (timeToImpactSeconds.isFinite() && timeToImpactSeconds > 0.0) {
                timeToImpactSeconds
            } else {
                TIME_TO_IMPACT_SECONDS
            }
        val dx = aimPointAu.x - shipAu.x
        val dy = aimPointAu.y - shipAu.y
        val dz = aimPointAu.z - shipAu.z
        val distance = sqrt(dx * dx + dy * dy + dz * dz)
        if (!distance.isFinite() || distance <= 0.0) return stepAu
        val decay = exp(-deltaSeconds / horizonSeconds)
        if (!decay.isFinite() || decay >= 1.0) return stepAu
        val allowedMagnitude = distance * (1.0 - decay)
        return if (abs(stepAu) <= allowedMagnitude) stepAu else if (stepAu < 0.0) -allowedMagnitude else allowedMagnitude
    }
}
