package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3

/**
 * 一帧判档用的头姿采样（`PortholeEditorHost.activityPoseSample`）。
 *
 * 把"眼位"与"是否可信"绑在一起，避免出现"某处传了眼位、某处忘了传可信标记"的
 * 半可信状态 —— 那种状态正是 BUG-0054 的成因。
 *
 * @property eyeM 眼睛位置（米，Stage 坐标）；不可信时是上一次可信值或兜底眼高
 * @property forward 头显正前方（Stage，单位向量）；不可信时是 Stage 正前方 −Z
 * @property trusted `false` = 平台没给真实头姿（零值占位 / 读取失败），此时**不判档**
 */
internal class ActivityPoseSample(
    val eyeM: Vec3,
    val forward: Vec3,
    val trusted: Boolean,
)
