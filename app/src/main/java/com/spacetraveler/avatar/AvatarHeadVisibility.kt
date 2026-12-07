package com.spacetraveler.avatar

import com.spacetraveler.math.Vec3

/**
 * 第一人称下"头要不要藏"的判据：**眼睛离头中心多近**。
 *
 * ## 为什么不再无条件藏头
 *
 * 旧做法是第一人称一律把 `BodyHead` 关掉。后果是：只要玩家和形象的相对位置稍微分开
 * （全息移动时形象在别处走、松杆对齐的那一帧、以后联机看别人的形象），**头永远是消失的**。
 * 用户 2026-12-05 的要求是把判据换成距离：
 *
 * > 视线远离头的位置时，头应该可见；即玩家视线在头附近一定范围内时看不见头即可。
 *
 * 于是"第一人称 / 第三人称"不再是切头的原因，只有**眼睛与头中心的距离**是。
 * 这样一条判据同时覆盖三种情况（不需要另加开关）：
 *
 * | 情况 | 眼到头距离 | 结果 |
 * | --- | --- | --- |
 * | 玩家就在形象里面（`IDLE`） | ≈ 0.27 m（眼高 1.65、头心 1.38） | 藏 |
 * | 全息移动中形象走远了（`AIM`） | 几米 | 显示 |
 * | 松杆对齐（`SETTLE`）刚回到脚下 | 从远到近连续变化 | 到阈值那一刻切换 |
 *
 * ## 阈值怎么来的
 *
 * [HIDE_RADIUS_M] = 0.50 m。交付件（`AvatarRig.TARGET_HEIGHT_M` = 1.60 m）的头中心在
 * 模型空间 y ≈ 0.861（由构建脚本实测并写进 `AvatarHeadPivot` 节点），乘 1.6 后
 * 头心离地 ≈ 1.38 m；玩家眼高约 1.62 m（舱外门净空同一套人体尺度）⇒ 重合时两者相距 ≈ 0.24 m。
 * 阈值必须明显大于这个数（否则第一人称会看进头里），又必须小于"一个身位"
 * （否则站在形象旁边也看不见头）。0.50 m 落在中间，且比头的半宽（≈ 0.13 m）大得多，
 * 留给呼吸 / 走路时头部的摆动余量。
 */
object AvatarHeadVisibility {

    /**
     * 藏头半径（米）：眼与头中心的距离小于它时**不画头**。
     *
     * 0.50 m 的推导见类注释；调大 ⇒ 更容易藏（退化成"永远藏"），调小 ⇒ 容易看进头内壁。
     */
    const val HIDE_RADIUS_M: Float = 0.50f

    /**
     * 这一帧要不要藏头。
     *
     * @param eyeStageM 眼睛位置（米，Stage 坐标）；拿不到传 `null`
     * @param headAnchorStageM 头中心（米，Stage 坐标）；形象还没就位传 `null`
     * @param fallbackHidden 两者有任一缺失时的取值（调用方按"当前是不是第一人称"给）
     * @return `true` = 这一帧不画头
     */
    fun hidden(eyeStageM: Vec3?, headAnchorStageM: Vec3?, fallbackHidden: Boolean): Boolean {
        if (eyeStageM == null || headAnchorStageM == null) return fallbackHidden
        return eyeStageM.distanceTo(headAnchorStageM) < HIDE_RADIUS_M
    }

    /**
     * 一行读数（日志 / `avatar status`）：`头=DIST 距离=0.27m`。
     *
     * @param eyeStageM 眼睛位置；`null` = 还没头姿
     * @param headAnchorStageM 头中心；`null` = 形象还没就位
     * @param hidden 本帧是否藏
     */
    fun describe(eyeStageM: Vec3?, headAnchorStageM: Vec3?, hidden: Boolean): String {
        val distance =
            if (eyeStageM == null || headAnchorStageM == null) {
                "无（眼位=${eyeStageM != null} 头锚=${headAnchorStageM != null}）"
            } else {
                "%.2fm".format(eyeStageM.distanceTo(headAnchorStageM))
            }
        return "头=${if (hidden) "藏" else "显示"} 距离=$distance 阈值=%.2fm".format(HIDE_RADIUS_M)
    }
}
