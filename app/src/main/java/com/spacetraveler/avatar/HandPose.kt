package com.spacetraveler.avatar

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/** 哪只手。 */
enum class HandSide {
    LEFT,
    RIGHT,
}

/**
 * 手部关节的**项目口径**（与 PICO SDK 的 26 个关节一一对应）。
 *
 * ## 为什么要自己再列一遍
 *
 * `modular-decoupling.mdc` 规定领域层不得 import `com.pico.spatial.*`：
 * 绑定与手势判定是纯逻辑，必须能在 JVM 上喂假数据单测。所以 SDK 的
 * `HandJoint.Index` 只能出现在适配层，跨过来的只有这个枚举。
 *
 * ## 命名口径
 *
 * 与 SDK 同名同义（`PALM` 掌心、`WRIST` 手腕、五指的 `METACARPAL / PROXIMAL /
 * INTERMEDIATE / DISTAL / TIP`）。拇指没有 `INTERMEDIATE`，SDK 里是
 * `THUMB_METACARPAL / THUMB_PROXIMAL / THUMB_DISTAL / THUMB_TIP`，这里照抄。
 *
 * 现在只消费 `WRIST`（第一人称手挂件的位姿根），其余关节留给以后的手指姿态识别
 * —— 平台只给关节，不给你"握拳 / 张掌"这种语义（见
 * `docs/knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md` §5）。
 */
enum class HandJointKind {
    PALM,
    WRIST,
    THUMB_METACARPAL,
    THUMB_PROXIMAL,
    THUMB_DISTAL,
    THUMB_TIP,
    INDEX_METACARPAL,
    INDEX_PROXIMAL,
    INDEX_INTERMEDIATE,
    INDEX_DISTAL,
    INDEX_TIP,
    MIDDLE_METACARPAL,
    MIDDLE_PROXIMAL,
    MIDDLE_INTERMEDIATE,
    MIDDLE_DISTAL,
    MIDDLE_TIP,
    RING_METACARPAL,
    RING_PROXIMAL,
    RING_INTERMEDIATE,
    RING_DISTAL,
    RING_TIP,
    LITTLE_METACARPAL,
    LITTLE_PROXIMAL,
    LITTLE_INTERMEDIATE,
    LITTLE_DISTAL,
    LITTLE_TIP,
}

/**
 * 一个关节的一次采样。
 *
 * @param positionM 关节位置（米，Stage 坐标：原点在会话开始时的脚下，`+Y` 向上，`−Z` 为前）
 * @param rotation 关节姿态（单位四元数，**局部 → 世界**；局部 `−Z` 是"指向前方"的约定与头显一致）
 */
data class HandJointPose(
    val positionM: Vec3,
    val rotation: FlightQuat,
)

/** 一帧手部数据的来源（决定绑定时要不要补偏移、要不要降级）。 */
enum class HandSource {
    /** 手部追踪（26 关节，需要 Full Space + `HAND_TRACKING` 权限）。 */
    HAND_TRACKING,

    /** 手柄位姿（只有腕位姿，没有手指关节；模拟器给的是静态占位，KB C37）。 */
    CONTROLLER,

    /** 调试注入（`avatar hand inject`），用来在没有输入的机器上验通路。 */
    INJECTED,
}

/**
 * 一只手的一帧数据。
 *
 * @param side 左 / 右
 * @param joints 有数据的关节（手部追踪给 26 个；手柄只给 [HandJointKind.WRIST]）
 * @param source 数据来源
 * @param gripAmount 握持程度 0…1（手柄握持键 / 手部捏合强度；拿不到时为 0）
 */
data class HandFrame(
    val side: HandSide,
    val joints: Map<HandJointKind, HandJointPose>,
    val source: HandSource,
    val gripAmount: Float = 0f,
    /** Trigger and grip are separate controller inputs. No synthetic finger skeleton. */
    val controllerTrigger: Boolean = false,
) {

    /** 手腕（手部追踪优先取 `WRIST`，手柄与调试注入也填在 `WRIST` 上）；没有就退到掌心。 */
    val wrist: HandJointPose? get() = joints[HandJointKind.WRIST] ?: joints[HandJointKind.PALM]

    /**
     * **掌心**位置（米，Stage 坐标）；取不到时为 `null`。
     *
     * ## 为什么必须集中一处（BUG-0305）
     *
     * 掌心原本有两个口径：手势分类器 (`HandGestureClassifier.palmOf`) 走
     * 「`PALM` → 五掌骨平均」，而四个抓握适配器走「`PALM` → `WRIST`」。
     * 真机上同一帧因此可能拿到**两个不同的点**：分类器拿着五掌骨平均值判出"握拳"，
     * 抓握适配器却因为 `PALM` 缺失退到腕关节 —— 腕在掌心后方 4–6 cm，
     * 于是"握拳成立、手贴到 0 条"能同时出现，日志还看不出原因。
     *
     * 这里的顺序与分类器完全一致，抓握必须用这个属性，不要自己从 `joints` 里取。
     */
    val palmM: Vec3?
        get() = palmPositionOf(joints)

    /**
     * **抓握判定点**（米，Stage 坐标）；取不到时为 `null`。
     *
     * 这是抓握路径取手位置**唯一**的入口（平板 / 舷窗 / 家具 / 望远镜 / 座舱 / 锚点 / 音乐盒）。
     *
     * ## 判定点是「握持腔」，不是掌心（BUG-0331）
     *
     * | 来源 | 判定点 | 为什么 |
     * | --- | --- | --- |
     * | 手部追踪 / 调试注入 | [fistGripPointM] | 拳头握住物体时，物体躺在**指根连线**上，不在掌心 |
     * | 手柄 | 腕位姿 | 手柄只有一个腕位姿，而那个位姿**就是握持点**（≈ 掌心） |
     *
     * ## 为什么从掌心改到指根（2026-12-09 真机）
     *
     * 用户原话："手的抓握位置和摇杆/推杆的实际位置存在 10 cm 左右的偏差，手在推杆前方约 10 cm"。
     * 掌心在握把轴线**后方**（手指握上去时，掌心中线落在杆的后侧）：判据拿掌心去够杆，
     * 玩家就得把手往前顶大约"掌心→指根"的距离（4–7 cm），再叠上壳的半径，观感就是"手过杆 10 cm"。
     * 换成指根（四个近节指骨的连线中心）之后，手一合拢到杆上，判定点就在杆上。
     *
     * 手柄没有手指关节，若在抓握路径上要求指根，手柄用户会**完全抓不到东西**
     * （`fistGripPointM` 为 `null`）—— 所以判定点仍然按来源分叉。
     *
     * ## 为什么必须集中一处（BUG-0328）
     *
     * 2026-12-09 真机：5 个适配器取掌心、座舱与望远镜取腕，于是同一次抓握存在**两个判定点**。
     * 腕在掌心后方 4–6 cm，手贴在模型上时判定点还在空气里；而日志只打"距=xx cm"，
     * 看不出点本身取错了。调用方**不要**自己从 [joints] 里取 `WRIST`。
     */
    val grabPointM: Vec3?
        get() =
            when (source) {
                // 手柄：位姿即握持点（掌心），没有手指关节可用
                HandSource.CONTROLLER ->
                    joints[HandJointKind.WRIST]?.positionM ?: joints[HandJointKind.PALM]?.positionM
                // 手部追踪 / 调试注入：握持腔（指根连线），缺指骨时退回掌心
                HandSource.HAND_TRACKING, HandSource.INJECTED -> fistGripPointM
            }

    /**
     * **握持腔中心**（米，Stage 坐标）：拳头里那根被握住的杆所在的位置。
     *
     * 取法：四个近节指骨（`*_PROXIMAL`，即指根 / 掌指关节）的**平均点**，
     * 再沿"掌心 → 指根"方向外推 [FIST_GRIP_ADVANCE_M]（握把半径 + 手指厚度的一半）。
     *
     * - 少于 3 个指根时退回 [palmM]：宁可少 5 cm 的修正，也不拿单根手指的偏差当整只手；
     * - 掌心也取不到时返回 `null`（调用方按"没有手点"处理）。
     *
     * 手张开时这个点只是"手前方的位置"，不影响任何手势判定 —— 只有抓握读它。
     */
    val fistGripPointM: Vec3?
        get() {
            val palm = palmM ?: return null
            val knuckles =
                listOf(
                    HandJointKind.INDEX_PROXIMAL,
                    HandJointKind.MIDDLE_PROXIMAL,
                    HandJointKind.RING_PROXIMAL,
                    HandJointKind.LITTLE_PROXIMAL,
                ).mapNotNull { joints[it]?.positionM }
            if (knuckles.size < MIN_KNUCKLES_FOR_GRIP) return palm
            var sum = Vec3.ZERO
            for (point in knuckles) sum += point
            val centroid = sum / knuckles.size.toFloat()
            val toKnuckles = centroid - palm
            val length = toKnuckles.length()
            if (length < MIN_PALM_TO_KNUCKLE_M) return palm
            return centroid + toKnuckles * (FIST_GRIP_ADVANCE_M / length)
        }

    /**
     * **掐捏接触点**（米，Stage 坐标）：拇指尖与食指尖的中点；缺关节时为 `null`。
     *
     * ## 为什么掐捏不能用 [grabPointM]（2026-12-11 真机反馈）
     *
     * 握持腔在**指根连线**上（掌前约 13.5 cm），而掐捏的真实接触点在**指尖**
     * （掌前约 17 cm）：两者相差 3.5 cm，且方向固定差"指尖那一段"。
     * 用握持腔去点一颗 3.5 cm 的缩略唱片（命中半径 5.75 cm）时，这 3.5 cm 白白吃掉
     * 61% 的容差，观感就是"看着点上了却没选中"。
     *
     * 设计口径是"玩家**手指**点击选中此天体"（`docs/design/celestial-music-box.md` §9.1），
     * 所以掐捏必须用指尖，不能用握持腔。
     *
     * 只读到 `THUMB_TIP` / `INDEX_TIP` 两个关节；任一缺失返回 `null`（调用方退回握持腔），
     * 因为"只有一个指尖"算不出接触点。
     */
    val pinchPointM: Vec3?
        get() {
            if (source == HandSource.CONTROLLER) {
                return wrist?.takeIf { controllerTrigger }?.let { it.positionM + it.rotation.rotate(Vec3.FORWARD) * .04f }
            }
            val thumbTip = joints[HandJointKind.THUMB_TIP]?.positionM ?: return null
            val indexTip = joints[HandJointKind.INDEX_TIP]?.positionM ?: return null
            return (thumbTip + indexTip) * 0.5f
        }

    /**
     * 这一帧是否**真的有一只被追踪到的手**（不是平台未建立追踪时的全零占位）。
     *
     * ## 为什么需要（BUG-0333）
     *
     * 真机 2026-12-09 日志里出现过 `左手=掌((0.00, 0.00, 0.00)) 腕((0.00, 0.00, 0.00))`：
     * 平台已经把这只手列进 `latestData`，但 26 个关节全压在 Stage 原点（追踪尚未建立）。
     * 这种帧会被分类器读成"四指全蜷"→ **判成握拳**，于是它抢到控制权、抓握判定点变成
     * 世界原点，玩家的手再怎么贴模型都"距=88.5cm 未够到"。
     *
     * 判据：**关节之间至少有一个不同点**（真手的 26 关节不可能完全重合），
     * 或者唯一关节（手柄 / 注入）离 Stage 原点足够远（原点在脚下，不是手的位置）。
     * 只有"全重合且贴在原点"这一种形态被判为无效，正常手形一律通过。
     */
    val isTracked: Boolean
        get() {
            if (joints.isEmpty()) return false
            val first = joints.values.first().positionM
            var spread = false
            for (joint in joints.values) {
                val v = joint.positionM
                val q = joint.rotation
                if (!v.x.isFinite() || !v.y.isFinite() || !v.z.isFinite() ||
                    !q.x.isFinite() || !q.y.isFinite() || !q.z.isFinite() || !q.w.isFinite()
                ) return false
                if ((v - first).lengthSquared() > COLLAPSED_HAND_EPSILON_M * COLLAPSED_HAND_EPSILON_M) spread = true
            }
            return spread || (source != HandSource.HAND_TRACKING && first.length() > COLLAPSED_HAND_EPSILON_M)
        }
}

/**
 * 由关节表求**掌心**位置（米，与关节同一坐标系）。
 *
 * 取法按可信度递减，与 `HandGestureClassifier` 共用同一份实现：
 * 1. 平台给的 `PALM`（26 关节追踪一般都有）；
 * 2. 五个掌骨的**平均**（`PALM` 缺失时的骨性近似，比腕关节更接近掌心）；
 * 3. 一个都不缺时才用；缺 3 个以上返回 `null`（不拿腕冒充掌心）。
 *
 * @param joints 一只手这一帧的关节表
 * @return 掌心位置；无法可信求得时为 `null`
 */
fun palmPositionOf(joints: Map<HandJointKind, HandJointPose>): Vec3? {
    joints[HandJointKind.PALM]?.let { return it.positionM }
    val metacarpals =
        listOf(
            HandJointKind.THUMB_METACARPAL,
            HandJointKind.INDEX_METACARPAL,
            HandJointKind.MIDDLE_METACARPAL,
            HandJointKind.RING_METACARPAL,
            HandJointKind.LITTLE_METACARPAL,
        ).mapNotNull { joints[it]?.positionM }
    if (metacarpals.size < MIN_METACARPALS_FOR_PALM) return null
    var sum = Vec3.ZERO
    for (point in metacarpals) sum += point
    return sum / metacarpals.size.toFloat()
}

/**
 * 求掌心所需的掌骨数量下限：少于 3 个时平均值会被单根骨头带偏，宁可判"没有掌心"。
 */
private const val MIN_METACARPALS_FOR_PALM: Int = 3

/**
 * 判定"这一帧的手是真手"的容差（米，5 mm）。
 *
 * 意义见 [HandFrame.isTracked]：全零占位帧的 26 个关节完全重合且落在 Stage 原点；
 * 真手关节之间至少差几厘米，注入 / 手柄的单关节也离脚下原点 ≥1 m。
 * 5 mm 远小于任何真实手指间距，又足够挡住浮点噪声。
 */
private const val COLLAPSED_HAND_EPSILON_M: Float = 0.005f

/**
 * 求握持腔所需的**指根数量下限**：少于 3 个时平均值会被单根手指带偏。
 *
 * 与 [MIN_METACARPALS_FOR_PALM] 同一口径 —— 宁可退回掌心，也不拿一只手的两根骨头当整只手。
 */
private const val MIN_KNUCKLES_FOR_GRIP: Int = 3

/**
 * 掌心到指根的最小距离（米）：小于它就当作坏帧（真手这段至少 3 cm）。
 *
 * 用它当退化判据，而不是直接除：方向向量长度接近 0 时归一化会放大噪声，
 * 让判定点瞬间跳到厘米级以外的位置。
 */
private const val MIN_PALM_TO_KNUCKLE_M: Float = 0.02f

/**
 * 握持腔相对指根连线再前推的距离（米）。
 *
 * 物理来源：拳头握住一根 Ø50–60 mm 的握把时，杆的轴线落在指根连线之外约
 * "握把半径 25–30 mm + 手指厚度的一半 10 mm"处。取 3 cm 是这两个量的保守合计：
 * 太小则掌侧仍然够不到（用户 2026-12-09："手在推杆前方约 10 cm"），
 * 太大则手还没碰到杆就算贴住。**手感不对只调这一个常量**，不要再动判定点取的关节。
 */
private const val FIST_GRIP_ADVANCE_M: Float = 0.03f

/**
 * **手关节动作数据的读取接口**（本项目唯一入口）。
 *
 * ## 为什么是一个接口而不是直接调 SDK
 *
 * 手部有两个来源，运行时的绑定逻辑必须与来源无关：
 *
 * | 来源 | 实现 | 给什么 | 前提 |
 * | --- | --- | --- | --- |
 * | 手部追踪 | `adapter/HandPoseSource` 里的 `HandTrackingProvider` | 26 关节 + 捏合 | Full Space + `HAND_TRACKING` 权限 |
 * | 手柄 | 同一个适配层里的 `ControllerTrackingProvider` | 腕位姿 | 手柄在线 |
 *
 * 组合根选一个（或按可用性自动降级），领域层只认这个接口的返回值。
 * 以后要做"26 关节 → 握拳 / OK 手势"的识别，就是在这个接口之上写**纯函数**，
 * 而不是再开一条 SDK 通道。
 *
 * ## 失败口径
 *
 * `sample()` **不抛异常**：没权限、追踪没启动、平台还没给第一帧时返回空列表。
 * 调用方把空列表当成"这一帧没有手"，保持上一帧判定或按无手处理，
 * 不要用上一次的旧数据硬撑（旧数据会让手粘在空气里）。
 */
interface HandJointSource {

    /** 日志用的名字（"手部追踪" / "手柄" / "调试注入"）。 */
    val label: String

    /**
     * 启动数据源。**幂等**。
     *
     * @return 是否至少有一条可用通道；false 表示当前没有通道，异步授权后 [sample] 可以恢复
     */
    fun start(): Boolean

    /** 停止数据源。**幂等**；不调用会一直占着追踪会话。 */
    fun stop()

    /**
     * 读本帧的双手数据。
     *
     * @return 有数据的手（0–2 个），顺序不保证；空列表 = 这一帧没有手
     */
    fun sample(): List<HandFrame>
}

/**
 * 手柄启动失败时，手部权限可能还在系统队列中。保留同一实例，让后续 sample 限频检查授权。
 * 首次启动的结果只用于诊断，生命周期仍由调用方负责，退出时必须 stop。
 */
internal fun <S : HandJointSource> S.startForSampling(report: (Result<Boolean>) -> Unit): S {
    report(runCatching { start() })
    return this
}
