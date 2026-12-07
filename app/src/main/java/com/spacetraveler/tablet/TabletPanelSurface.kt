package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3

/**
 * 平板**屏幕面**（平台 `AttachmentPanel` 那块 2D 面板）的射线命中判定（纯逻辑，JVM 可测）。
 *
 * ## 为什么需要它（2026-12-04）
 *
 * 平板不是我们画的网格，而是**平台托管的 Compose 面板**：指针由平台自己画、
 * 点击由平台自己派发（平台需要一次 3D 命中才把事件映射到面板纹理，见 KB C13 / §3.1）。
 * 我们那枚 3D 兜底指向光标（`applyHudCursor` → 1.15 m 兜底深度）不知道这件事，
 * 射线扫过平板时照旧画一枚琥珀环 —— 于是同一块屏上出现**两个点**，
 * 而且只有平台那枚能点（2026-12-04 用户截图，`docs/bugs/BUG-0272`）。
 *
 * 所以兜底光标要用这个判定**让位**：射线落在屏幕面上时本轮不画 3D 光标，
 * 让平台指针成为这块表面唯一的指向点。
 *
 * ## 坐标与单位
 *
 * 入参一律 **Stage（世界）坐标**、米。面板面用一帧右手正交基描述：
 * [normal] 指向观察者（面板正面），[right] 从屏幕左到右（观察者视角），[up] 从屏幕下到上。
 * 这三个向量必须正交且单位长；调用方从背板实体的四元数换算（见 `PortholeEditorHost`）。
 *
 * ## 只判屏幕面，不判金属边框
 *
 * 尺寸用**屏幕**的 60.8 × 41.6 cm（760 × 520 dp × 1 dp = 0.8 mm 的实测换算），
 * 不用背板的 62.4 × 43.2 cm。指着 8 mm 边框时不算落在这块可点表面上，
 * 我们的光标照旧画 —— 否则边框外侧会突然"没有指向反馈"。
 */
object TabletPanelSurface {

    /**
     * 屏幕面宽度（米）：760 dp × 0.8 mm/dp = 60.8 cm。
     *
     * 唯一来源是 [SCREEN_WIDTH_M]（`SettingsTablet`，与背板 / 碰撞盒同一套换算），
     * 不要在别处再写一份 0.608。
     */
    fun panelWidthM(): Float = SCREEN_WIDTH_M

    /** 屏幕面高度（米）：520 dp × 0.8 mm/dp = 41.6 cm（实测，同 [SCREEN_HEIGHT_M]）。 */
    fun panelHeightM(): Float = SCREEN_HEIGHT_M

    /** 面板上的命中点：`u` 左→右、`v` 上→下，均在 `0..1`（与 Compose 面板的 UV 同一口径）。 */
    data class Point(val u: Float, val v: Float)

    /**
     * 一条射线与屏幕面的交点。
     *
     * 只接受**从正面射入**的射线：[normal] 指向观察者，所以合法射线沿法线的分量必须是负的
     * （射线朝面板走）。判据写反过一次的历史见 `ConsoleScreenLayout.pointAtRay` 与
     * `BUG-0265`，这里用同一口径。
     *
     * @param originM 射线起点（Stage 米）
     * @param directionM 射线方向（Stage；不必归一化，但不能退化为零向量）
     * @param centerM 屏幕面中心（Stage 米；面板中心，不含边框）
     * @param normal 面板正面法线（单位，指向观察者）
     * @param right 屏幕右方向（单位，观察者视角左→右）
     * @param up 屏幕上方向（单位，观察者视角下→上）
     * @return 命中点 UV；平行 / 从背面打 / 交点在屏幕外 / 交点在射线起点后方时返回 `null`
     */
    fun pointAtRay(
        originM: Vec3,
        directionM: Vec3,
        centerM: Vec3,
        normal: Vec3,
        right: Vec3,
        up: Vec3,
    ): Point? {
        val denominator = Vec3.dot(directionM, normal)
        // 背面 / 平行：-0.05 相当于与面板夹角小于约 3°，那个角度本来就点不准（同 ConsoleScreenLayout）
        if (!denominator.isFinite() || denominator >= -MIN_FRONT_DOT) return null
        val toCenter = centerM - originM
        val distanceM = Vec3.dot(toCenter, normal) / denominator
        if (!distanceM.isFinite() || distanceM <= 0f) return null
        val hitM = originM + directionM * distanceM
        val offsetM = hitM - centerM
        val alongRightM = Vec3.dot(offsetM, right)
        val alongUpM = Vec3.dot(offsetM, up)
        // v 从上往下量：屏幕上边缘（+up）对应 v = 0，与 Compose 面板贴图的行序一致
        val u = 0.5f + alongRightM / panelWidthM()
        val v = 0.5f - alongUpM / panelHeightM()
        if (u < 0f || u > 1f || v < 0f || v > 1f) return null
        return Point(u = u, v = v)
    }

    /**
     * 认为"射线是从正面射入"的法线分量下限（无符号比较，越大越严格）。
     *
     * 0.05 ≈ 与面板夹角 2.9°：更斜的射线在 0.8 m 视距上落点误差已超过 4 cm，
     * 把它判成"命中平板"会让兜底光标在明显没指到屏幕时突然消失。
     */
    private const val MIN_FRONT_DOT = 0.05f
}
