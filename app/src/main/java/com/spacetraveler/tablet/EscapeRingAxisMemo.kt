package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3

/**
 * 两条逃逸圈各自**上一帧的轴向**（BUG-0145 第 3 次复现的结构性修法）。
 *
 * ## 为什么是两套坐标
 *
 * 项目里画两根逃逸圈，它们落在**两个不同的基**里：
 *
 * | 消费者 | 顶点是什么坐标 | 谁负责转到 Stage |
 * | --- | --- | --- |
 * | 窗外那条（`PortholeSpace.showEscapeRing`） | 已经是 Stage 方向 | 不再转（BUG-0145 §4） |
 * | 导航球那条（`NavSphereRenderState`） | 天球方向 | 实体乘 `skyRotation` |
 *
 * 于是"两根圈落在同一个世界方向"只能靠**喂给导航球的值**来保证：
 * `navSphereSkyAxis = skyRotation⁻¹ · portholeStageAxis`。若把天球方向的轴直接喂进去，
 * 两条圈就相差一整个旋转 —— 贴地时表现为"导航球的圈翻到脚下"（用户 2026-12-09 报）。
 *
 * ## 为什么是独立的小类
 *
 * 这两份记忆只被三处读写：窗外圈写入 [portholeStageAxis]、`updateNavSphere` 读它并写
 * [navSphereSkyAxis]、`ring` 读数读两份对比。它们都不需要组合根的其它状态，
 * 但留在组合根里就要占 **2 个可变字段**（`HostBudgetRules` 的棘轮不允许悄悄涨）。
 *
 * [navSphereSkyAxis] 只给读数用：要读"真的传下去的那个数"，而不是在读数里另算一份
 * —— 另算一份就等于自证（BUG-0145 §7 第 5 条）。
 */
class EscapeRingAxisMemo {

    /**
     * 窗外那条圈的 Stage 轴向（背离天体，已单位化）；`null` = 本帧不画圈。
     *
     * 写者：`PortholeEditorHost.applyProximity`（每帧按当前天体算一次，
     * 不与飞船姿态有关 —— 贴地时必须指向当地天顶）。
     */
    var portholeStageAxis: Vec3? = null

    /**
     * 本帧**实际喂给导航球**的轴向（天球坐标，已按导航球的 `skyRotation` 预补偿）；
     * `null` = 本帧不画圈。
     *
     * 写者：`PortholeEditorHost.updateNavSphere`。当导航球把它乘回 `skyRotation` 之后，
     * 结果必须与 [portholeStageAxis] 逐位一致。
     */
    var navSphereSkyAxis: Vec3? = null
}
