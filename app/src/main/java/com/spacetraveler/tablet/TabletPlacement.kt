package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * 平板背板该摆在哪、朝哪（纯数据，米 / 单位向量，Stage 坐标）。
 *
 * @param positionM 背板中心位置（米）
 * @param facing 背板正面朝向（单位向量，由平板指向玩家）。
 *   面板的正面与背板局部 `+Z` 同向，所以这个向量就是"玩家能读到屏幕"的方向
 */
data class TabletPose(
    val positionM: Vec3,
    val facing: Vec3,
)

/**
 * 把一个平板摆到**玩家当前视角的某个方位**（默认左右两侧之一，不再挡正前方）。
 *
 * ## 为什么以"头部位置 + 头部前向"为输入
 *
 * 玩家可能站/坐在房间的任何地方，而 `Stage` 坐标原点固定在**打开那一刻的脚下**。
 * 用固定坐标（曾经是 `(0.30, 1.25, -1.10)`，右前方避让舷窗）只对"站着没动、正对 −Z"的
 * 玩家成立，而且一眼就能看出"平板不在正前方"；一旦走动或转头，平板还会跑到视野外。
 * 所以位置由头姿现算。
 *
 * ## 方位（2026-11-19 第 5 条）
 *
 * 默认 [CABIN_SIDE_AZIMUTH_DEGREES]（右侧 45°）：正前方 ±22.5° 的"中间 45° 全角视野"
 * 必须清空，由负责人规定。45° 的依据见 [CABIN_SIDE_AZIMUTH_DEGREES] 的推导。
 *
 * ## 为什么要水平化前向
 *
 * 抬头看天花板时头前向接近 `+Y`，直接沿它前移会把平板放到头顶；
 * 低头同理会放到脚下。取水平分量后再放置，平板永远在"眼前一臂远"的位置，
 * 只用 `dropM` 让它略低于视线。
 *
 * @param headPositionM 头部位置（米，Stage 坐标）
 * @param headForward 头部前向（单位向量；不必水平）
 * @param distanceM 平板中心到头部的水平距离（米）
 * @param dropM 平板中心比头部低多少（米）。正值 = 向下，读起来不挡正前方视线
 * @param azimuthDegrees 方位（度）：0 = 头正前方，+90 = 右手边
 * @return 背板位置与朝向
 */
fun tabletPoseNearViewer(
    headPositionM: Vec3,
    headForward: Vec3,
    distanceM: Float = TABLET_TERMINAL_DISTANCE_M,
    dropM: Float = TABLET_TERMINAL_DROP_M,
    azimuthDegrees: Float = CABIN_SIDE_AZIMUTH_DEGREES,
): TabletPose {
    val flatForward =
        Vec3(headForward.x, 0f, headForward.z)
            .normalized()
            // 头几乎竖直向下/向上看时水平分量接近零：退回 Stage 的正前方，别产生 NaN
            .let { if (it.lengthSquared() < FLAT_FORWARD_EPSILON) Vec3.FORWARD else it }
    // 右手边 = 前向 × 上（forward=(0,0,−1) 时得到 (1,0,0)）
    val right = Vec3.cross(flatForward, Vec3.UP).normalized()
    val azimuthRad = Math.toRadians(azimuthDegrees.toDouble()).toFloat()
    val direction = (flatForward * cos(azimuthRad) + right * sin(azimuthRad)).normalized()
    val positionM = headPositionM + direction * distanceM - Vec3.UP * dropM
    // 背板正面要朝玩家：玩家在 headPositionM，平板在 positionM，方向就是 head − tablet
    return TabletPose(positionM = positionM, facing = -direction)
}

/**
 * 舱内装置默认方位的**左右两侧**（度，正前 0、右 +）。
 *
 * 取 45° 的依据：需求要求"中间 45° 全角视野内清空" ⇒ 中心空缺是 ±22.5°。
 * 两块装置都有实际宽度，近侧边缘不能压进 22.5°：
 * - 平板宽 60.8 cm（`SETTINGS_TABLET_WIDTH_DP`）、放在 0.80 m ⇒ 半宽张角 20.8°，
 *   中心在 45° 时近侧边缘在 24.2°（留 1.7° 余量）；
 * - 星图桌半径约 35 cm、放在 1.15 m ⇒ 半宽张角 16.9°，
 *   中心在 −45° 时近侧边缘在 −28.1°（留 5.6° 余量）。
 *
 * 取 35° 时平板近侧边缘会落到 14.2° —— 直接压在中央视野里，所以不能用更小的角。
 */
const val CABIN_SIDE_AZIMUTH_DEGREES = 45f

/**
 * 平板中心到玩家头部的水平距离（米）。
 *
 * 0.80 m 的依据：面板宽 60.8 cm（`SETTINGS_TABLET_WIDTH_DP` = 760 dp × 0.8 mm），
 * 放在 0.80 m 时半宽张角 `atan(0.304 / 0.80) ≈ 20.8°`，配合
 * [CABIN_SIDE_AZIMUTH_DEGREES] = 45° 的近侧边缘落在 24.2° —— 刚好让开中央 45° 视野。
 * 比 0.75 m 远 5 cm 就是为了这 1.7° 的余量（0.75 m 时近侧边缘只有 22.1°，会压线）。
 */
private const val TABLET_TERMINAL_DISTANCE_M = 0.80f

/**
 * 平板中心相对头部的下沉量（米）。
 *
 * 8 cm：站立视线正对的是房间远处，平板中心略低于视线时，
 * 抬眼看窗外与低头读屏两件事互不遮挡。
 */
private const val TABLET_TERMINAL_DROP_M = 0.08f

/** 判定"前向的水平分量已经退化"的阈值（模长平方，无单位）。 */
private const val FLAT_FORWARD_EPSILON = 1e-4f

/**
 * 兜底眼高（米，Stage 坐标的 Y）。
 *
 * 与 `universe/GalacticAim.playerEyePositionM()` 同一个值；平台不给有效头部位置时用它。
 */
internal const val DEFAULT_EYE_HEIGHT_M = 1.6f

/**
 * 认为"平台没给有效头部位置"的距离阈值（米，到 Stage 原点的距离）。
 *
 * Stage 原点在玩家**脚下**，正常头位到原点至少有一个身高（≥1.2 m，坐姿也 >0.9 m）。
 * 实测模拟器 6.1.9 的 `HMDTrackingProvider` 在静止时返回 `(0, 0, 0)`：
 * 它只跑通了追踪会话，没有给出真实头位。0.3 m 远低于任何合理眼位，
 * 命中它就说明"这是占位零值，不是玩家位置"。
 */
private const val MIN_TRACKABLE_HEAD_DISTANCE_M = 0.3f

/**
 * 认为"高度不合理"的眼高下限（米）。
 *
 * ## 2026-12-08 从 0.9 降到 0.5（HUD 悬在头顶的根因之一）
 *
 * 原值 0.9 m 的依据是"成年人坐姿眼高约 1.15 m"，但那只是**标准坐姿**。
 * 玩家半躺在新月椅 / 沙发里时，头显（头部中心，不是眼睛）报到 0.6–0.85 m 完全正常；
 * 命中 0.9 这条就会把**真实的低位头显**当成平台坏数据，抬回 1.6 m 兜底 ——
 * 表现出来正是用户报的「HUD 在很高的位置，而且不随头显移动（像被钉在空中）」。
 *
 * 0.5 m 仍然远高于"平台把 Y 也报成零"的那个坏值（实测就是 `(0,0,0)`，
 * 由 [MIN_TRACKABLE_HEAD_DISTANCE_M] 那一支负责），所以挡零值的能力没有变化。
 */
private const val MIN_VALID_EYE_HEIGHT_M = 0.5f

/**
 * 把平台给的头姿修正成**能用来摆实体**的眼位。
 *
 * 平台可能返回"有追踪会话但没有真实位姿"的零值（实测模拟器 `HMDPose.position == (0,0,0)`）。
 * 直接拿它摆放会把平板放到脚下 —— 这是必须挡住的一种输入，不是精度问题。
 *
 * 修正规则（只改位置，不改朝向：朝向零值本身就会在 [HmdPoseSource] 里被拒）：
 *
 * | 情况 | 处理 |
 * | --- | --- |
 * | 位置落在原点 [MIN_TRACKABLE_HEAD_DISTANCE_M] 米内 | 整份位置换成默认眼位（原点 + 1.6 m） |
 * | 高度低于 [MIN_VALID_EYE_HEIGHT_M] | 保留水平位置，高度抬到默认眼高 |
 * | 其余 | 原样返回 |
 *
 * @param head 平台读到的原始头姿
 */
fun usableHeadPose(head: HeadPose): HeadPose {
    val raw = head.positionM
    if (raw.length() <= MIN_TRACKABLE_HEAD_DISTANCE_M) {
        return head.copy(positionM = Vec3(0f, DEFAULT_EYE_HEIGHT_M, 0f))
    }
    if (raw.y < MIN_VALID_EYE_HEIGHT_M) {
        return head.copy(positionM = Vec3(raw.x, DEFAULT_EYE_HEIGHT_M, raw.z))
    }
    return head
}
