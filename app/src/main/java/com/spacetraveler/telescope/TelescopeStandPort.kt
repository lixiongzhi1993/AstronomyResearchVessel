package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3

/**
 * 望远镜支架被**自锁定抓握**搬动时，抓握层需要的那一组能力（用户 2026-12-07 R5.3）。
 *
 * ## 为什么是接口而不是直接拿 `TelescopeInstallationRig`
 *
 * 抓握状态机（3 s 计时 / 拖动 / 松手重解）是纯逻辑，要能在 JVM 里重放；
 * 而 `TelescopeInstallationRig` 握着一整棵平台 ECS 实体树（GLB 关节、球冠网格、Portal 世界），
 * 在单测里建不出来。把"读当前安装 / 写预览位姿 / 提交新安装"抽成三条最小契约，
 * 状态机与几何都能脱离平台测试，实现类（`telescope/adapter/TelescopeInstallationRig`）
 * 只负责把这三条接到实体树上。
 *
 * ## 为什么预览与提交分开
 *
 * 拖动是 60 Hz 的连续动作，而"重解球冠窗 + 重建挖孔 + 重新接入窗内宇宙"是重力级的操作
 * （球冠几何重算、挖孔区重算、宇宙世界按新窗心重建）。拖动期间只写实体变换（[previewOffset]），
 * 松手那一帧才允许走 [commitRelocation]；否则每帧重建一次窗内世界。
 */
interface TelescopeStandPort {

    /** 当前安装结果（位置 / 朝向 / 球冠几何）。拖动期间**不变**，松手提交后才换成新的。 */
    val installation: TelescopeInstallation

    /** 建这台望远镜时用的装配档（缩放 / 窗心高 / 转轴到墙的距离）：搬动不改变机器尺寸。 */
    val mountScale: TelescopeMountScale

    /**
     * 拖动预览：把整机与球冠窗**整体平移** [deltaM]（米，Stage 坐标）。
     *
     * 只写实体变换，不改 [installation]、不重建网格、不碰窗内宇宙。
     * 竖向也跟手：玩家举起来能看到它被抬起来；松手时重解会把高度收回墙面基准
     * （望远镜是落地式，见 `TelescopeRelocation` 的说明）。
     *
     * @param deltaM 相对**当前安装位姿**的平移（米，Stage 坐标）
     */
    fun previewOffset(deltaM: DoubleVec3)

    /** 取消预览：把实体变换写回 [installation] 的位姿（松手没找到合法墙面时用）。 */
    fun clearPreview()

    /**
     * 提交一次搬动：写新位姿、重建窗内宇宙（旧世界按窗注销、新世界按新窗心建）。
     *
     * 调用方必须先用 `TelescopeRelocation` 解出合法结果；本方法不再校验墙面。
     *
     * @param newInstallation 重解后的安装结果（球冠几何与装配档不变，位置 / 朝向可能变）
     * @return `true` = 位姿已写（窗内宇宙建失败时也返回 `true`，只降级成玻璃色）
     */
    fun commitRelocation(newInstallation: TelescopeInstallation): Boolean
}
