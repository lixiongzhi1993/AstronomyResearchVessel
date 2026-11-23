package com.spacetraveler.navigation.adapter

import android.util.Log
import com.pico.spatial.core.math.Quat
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.flight.FlightState
import com.spacetraveler.flight.ShakeModel
import com.spacetraveler.math.describe
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.galacticToEquatorialDirection

/**
 * 把**飞行姿态**接到**窗外天球**上的唯一转换处。
 *
 * ## 依赖方向
 *
 * 这是组合根，允许同时认识两边：
 *
 * ```
 * flight（姿态数学）  ──┐
 *                       ├──> SkyFlightRig ──> SkyOrientationSink（porthole 渲染实现）
 * universe（天球方向） ──┘
 * ```
 *
 * `flight` 不认识舷窗渲染器，渲染器也不认识 `FlightState`，
 * 所以换渲染方式（例如以后用真实场景相机）只需要换这一个类。
 *
 * ## 两个旋转在做什么（**推导过程写在下面，改符号前先读**）
 *
 * | 符号 | 含义 |
 * | --- | --- |
 * | `Δ` | 船体 → 舱室（Stage）：模型在房间里的姿态，只有抓握标定会改它 |
 * | `R` | 天球 → 舱室（Stage）：整片天球在房间里的朝向，只有飞行 / 对准会改它 |
 * | `A = R⁻¹ · Δ` | 船体 → 天球：飞船在天球里的姿态（只读导出，见 `FlightState.shipAttitude`） |
 *
 * 为什么 `R` 已经是"天球 → Stage"：玩家看到的是**船体坐标里的内容**。
 * 一颗天球方向为 `c` 的星，在船体坐标里是 `A⁻¹ · c`，换到房间坐标是 `Δ · A⁻¹ · c`。
 * 而 `Δ · A⁻¹ = R`（代数恒等式，ADR-0015 §2.2），所以**窗内画面的朝向就是 `R` 本身**，
 * 不需要再从姿态反推一次 —— 这正是拆分之后能删掉 `cabinFrame` / `skyMount` 的原因。
 *
 * `Δ` **与舷窗无关**：它不是"某一扇窗的平面"，而是舱室自身与飞船的刚性关系。
 * 舷窗只是观察口 —— 开在哪面墙、开几个、甚至一扇都不开，都不改变这条映射。
 *
 * 这一步**不能**写成 `A · Δ`。写成正号会得到相反的结果：右转时星空往右跑
 * （应该往左跑），而且转 180° 之后左右完全颠倒 —— 这是最容易写反的一处，
 * 所以单测里有一条 `右转会让星空向左移动`。
 *
 * ## 「房间不动、宇宙动」
 *
 * 玩家永远不动，是**整片天球**在转（`docs/design/navigation.md` §0.1）。
 * 所以转向不会晕动、不会穿墙，也不需要在房间里做任何位移。
 */
/**
 * 天球朝向的**接收方**：舷窗宇宙渲染器实现它，`navigation` 只认这个契约。
 *
 * 为什么需要它（2026-11-21 依赖倒置）：`SkyFlightRig` 原本直接持有
 * `porthole.PortholeSpace`，于是 `navigation → porthole`，与 `porthole → navigation`
 * （星尘 / 天空剖面）合成一个领域环。抽出接口后方向变成
 * `porthole → navigation.adapter`（实现方依赖契约），渲染器仍然只有一份。
 */
interface SkyOrientationSink {

    /** 补建 / 修复天球各层（冷启动时资源池可能建失败）。幂等，可每帧调。 */
    fun maintainSkyLayers()

    /**
     * 写入一次天球 → Stage 的旋转。
     *
     * @param rotation 天球 → Stage 的旋转 `R · S`（见 [skyRotation]）
     */
    fun applySkyOrientation(rotation: FlightQuat)
}

class SkyFlightRig(private val space: SkyOrientationSink) {

    /** 上一次应用过的天球旋转（用于跳过重复更新，避免每帧都写实体变换）。 */
    private var lastApplied: FlightQuat? = null

    /**
     * 应用一次飞行状态。
     *
     * @param state 当前飞行状态（只读；天球朝向直接取 `state.skyRotation`）
     * @param shake 本帧的座舱抖动量（度）；无抖动时传 [ShakeModel.Offset.NONE]
     * @return 真的写了实体变换时 true；姿态与抖动都没变（同一帧被调两次）时 false
     */
    fun apply(state: FlightState, shake: ShakeModel.Offset = ShakeModel.Offset.NONE): Boolean {
        // 星点 / 星尘可能在冷启动时因资源池紧张没建出来（KB C30）。
        // 这里每帧都试探一次（内部按 0.5 s 节流），否则"站着不动"时永远补不上，
        // 表现就是负责人反复报告的「星光 / 星尘轨迹消失」。
        space.maintainSkyLayers()
        val rotation = skyRotation(state, shake)
        if (rotation.closeEnoughTo(lastApplied)) return false
        val isFirstApplication = lastApplied == null
        lastApplied = rotation
        space.applySkyOrientation(rotation)
        // 首帧打一行：真机上"窗外一片黑"时，先看这行有没有出现、四元数对不对。
        // 之后不再打，否则每帧一行会把日志冲干净。
        // 同时打 `Δ` 与 `R`：拆分之后"窗外朝向"只由 `R` 决定，`Δ` 是模型在房间里的姿态，
        // 两者混了就会回到 BUG-0034 / BUG-0035 那种"写错量"。
        if (isFirstApplication) {
            logSkyFlight(
                rotation,
                note =
                    "首帧 模型Δ=${state.modelAttitude.describe()} " +
                        "天球R=${state.skyRotation.describe()} " +
                        "船头(宇宙)=${state.headingDirection().describe()}",
            )
        }
        return true
    }

    /**
     * 新建的宇宙世界要立刻对上当前姿态。
     *
     * 渲染器会记住最近一次的朝向并套用到新窗上，但"记住"发生在
     * [apply] 之后；如果新窗是在两次飞行更新之间建的，会短暂停在初始星空。
     * 组合根在每次建窗后调一下本方法即可，幂等。
     */
    fun reapply() {
        val rotation = lastApplied ?: return
        space.applySkyOrientation(rotation)
    }
}

/**
 * 由飞行状态算出窗外天球在 Stage 里的朝向：`R · S`（ADR-0015 §2.2）。
 *
 * `R = state.skyRotation`（天球 → 舱室）已经是"窗内画面"的完整答案：它是飞行 / 对准
 * 唯一写入的量。`S` 是**座舱抖动**（船体坐标系里的小角度摆动），右乘的含义是
 * "先按天球朝向摆好，再让整片天球在船体坐标系里晃一下"—— 正是玩家看到的
 * 「房间没动、窗外的宇宙在震」。抖动幅度只有零点几度，不影响方向断言。
 *
 * **不要**再传姿态 `A` 或任何"舱室安装基准"：`A = R⁻¹Δ` 是 `R` 与 `Δ` 的导出量，
 * 用它反推 `R` 会把刚拆开的两个自由度又揉回去（BUG-0034 / BUG-0035 的共同根因）。
 *
 * 抽成纯函数是为了能单测（不需要 SDK）。
 *
 * @param state 飞行状态（只读 [FlightState.skyRotation]）
 * @param shake 座舱抖动（度）；默认无抖动
 * @return 天球 → Stage 的旋转
 */
fun skyRotation(
    state: FlightState,
    shake: ShakeModel.Offset = ShakeModel.Offset.NONE,
): FlightQuat = (state.skyRotation * shakeRotation(shake)).normalized()

/**
 * 抖动偏移（度）→ 船体坐标系里的一个小旋转。
 *
 * 符号沿用 [FlightQuat.fromLocalEuler]：正偏航 = 绕船体 +Y 正转（天球向一侧摆）。
 * 抖动是**视觉噪声**，符号不需要与操纵方向语义对齐；但必须确定性 ——
 * 同一个 [ShakeModel.Offset] 永远得到同一个四元数。
 *
 * @param shake 抖动偏移（度）
 * @return 单位四元数；全零时是 [FlightQuat.IDENTITY]（不产生任何旋转）
 */
fun shakeRotation(shake: ShakeModel.Offset): FlightQuat {
    if (shake.isZero) return FlightQuat.IDENTITY
    val degreesToRadians = (Math.PI / 180.0).toFloat()
    return FlightQuat.fromLocalEuler(
        yawRadians = shake.yawDegrees * degreesToRadians,
        pitchRadians = shake.pitchDegrees * degreesToRadians,
        rollRadians = shake.rollDegrees * degreesToRadians,
    )
}

/**
 * 开局**模型姿态** `Δ₀`：单位四元数 = 水平正放、船头朝 Stage 的 −Z。
 *
 * ## 为什么是水平（2026-11-04 负责人要求）
 *
 * 负责人要求「锚点模型水平正放，朝向模拟器房间的大舷窗」。锚点模型是船体姿态的
 * **替身**（位姿刚性绑定飞船本体，见 `docs/design/nav-sphere.md` §6），
 * 所以"模型水平"只能由"房间里的姿态"实现 —— 也就是 `Δ`，不是 `A`。
 *
 * 旧的银心瞄准会让开局天球姿态带 ~150° 翻滚 / 34° 俯冲（模拟器实测
 * `方位=-152.5° 俯仰=-33.8° 滚转=176.7°`），看起来就是"翻过来的"。
 *
 * Stage 的 −Z 就是房间正前方（大舷窗所在的那面墙），所以单位四元数同时满足
 * "水平正放"与"朝向大舷窗"。**这条仍与舷窗无关**：−Z 是 Stage 的固定方向，
 * 不取任何一面墙的平面 —— 删掉所有舷窗（甚至整面墙），姿态不变。
 */
fun initialModelAttitude(): FlightQuat = FlightQuat.IDENTITY

/**
 * 开局**船在天球里的姿态** `A₀`：船头对准银心（银纬 −3°）。
 *
 * "开局窗外正前方是银心"现在由这条表达，而不是再由一个不参与代数的内容偏移
 * （`skyMount`，ADR-0015 §2.6 已删除）表达。组合根开局传 `Δ₀ = I`、`A₀ = 本函数`，
 * 于是 `R₀ = Δ₀ · A₀⁻¹ = galacticAimAttitude()⁻¹`，与旧版逐位相同 —— 画面不变，
 * 只是"船头朝哪"这个数据终于与窗外一致（旧版 `A₀ = I` 与窗外差约 150°）。
 *
 * 调试 / 跃迁瞄准这类"目标必须落在窗外正中"的入口**不要**用它：它们自己知道目标方向，
 * 直接用 `FlightQuat.facing(目标方向)` 当天球姿态。
 */
fun initialShipAttitude(): FlightQuat = galacticAimAttitude()

/**
 * "船头对准银心"的姿态（银纬 −3°，让银河带横穿视野而不是糊满）。
 *
 * 它同时是 [initialShipAttitude] 的原料：把"银心在 Stage 里的方向"表达成一个姿态。
 * `aligning(船头 −Z, 银心方向)` 的方向不能反：反过来的话船头会指向天球的相反一侧。
 */
fun galacticAimAttitude(): FlightQuat =
    FlightQuat.aligning(
        from = Vec3.FORWARD,
        to = galacticToEquatorialDirection(galacticLongitudeDeg = 0f, galacticLatitudeDeg = GALACTIC_AIM_LATITUDE_DEG),
    )

/**
 * 本项目四元数 → SDK 四元数。
 *
 * 分量顺序都是 `(x, y, z, w)`（PICO 的 `Quat(x, y, z, w)` 构造器已用 `javap` 核对），
 * 所以是逐分量搬运，不做任何符号翻转。这是**唯一**需要依赖 SDK 四元数约定的一行：
 * 万一真机上转向方向反了，先查这里和 [skyRotation] 的乘法顺序。
 */
fun FlightQuat.toSdkQuat(): Quat = Quat(x, y, z, w)

/**
 * 两个姿态是否几乎相同。
 *
 * 用 `(x,y,z,w)` 的曼哈顿距离；`q` 与 `−q` 表示同一姿态，所以取两者较小的那个。
 * 阈值 1e-4：60 fps 下最慢的翻滚（45°/s）每帧也转 0.013 rad，
 * 不会因为"变化太小"被误判成没动。
 */
private fun FlightQuat.closeEnoughTo(other: FlightQuat?, tolerance: Float = 1e-4f): Boolean {
    if (other == null) return false
    val direct =
        kotlin.math.abs(x - other.x) + kotlin.math.abs(y - other.y) +
            kotlin.math.abs(z - other.z) + kotlin.math.abs(w - other.w)
    if (direct < tolerance) return true
    val flipped =
        kotlin.math.abs(x + other.x) + kotlin.math.abs(y + other.y) +
            kotlin.math.abs(z + other.z) + kotlin.math.abs(w + other.w)
    return flipped < tolerance
}

private const val TAG_SKY_FLIGHT = "SpaceTraveler"

/** 对准时的银纬（度）：0 是银道面正中，负值偏南（避免核心糊满整个视野）。 */
private const val GALACTIC_AIM_LATITUDE_DEG = -3f

/** 日志用：把天球旋转打成一行（只在首帧与姿态大改时打，避免每帧刷屏）。 */
internal fun logSkyFlight(rotation: FlightQuat, note: String = "") {
    Log.i(TAG_SKY_FLIGHT, "SKY-FLIGHT: $note rotation=${rotation.describe()}")
}
