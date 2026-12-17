package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 一条**指向射线**（立方体本地坐标，米）。
 *
 * 只表示"从哪里、朝哪指"，不含任何手柄语义：真机由手柄位姿构造，模拟器由调试指令
 * （`chart ray <方位> <仰角>`）构造，测试给固定值 —— 与 `modular-decoupling.mdc` §四
 * 的 `PickRay` 范式一致。
 *
 * @param originM 起点（米）
 * @param direction 方向（单位向量；构造时统一归一化）
 */
data class ImmersivePickRay(
    val originM: Vec3,
    val direction: Vec3,
) {

    companion object {

        /**
         * 由"方位角 / 仰角"构造一条从 [originM] 出发的射线（Stage 坐标约定）。
         *
         * 角度口径与 `hud ray` 一致：方位角 0° = 正前方（−Z）、+90° = 右手边（+X）；
         * 仰角 0° = 水平、正值向上。模拟器没有手柄位姿（KB C13），这条构造是
         * **唯一的可复现指向来源**。
         *
         * @param originM 起点（米）
         * @param azimuthDegrees 方位角（度）
         * @param elevationDegrees 仰角（度）
         */
        fun fromAzimuthElevation(
            originM: Vec3,
            azimuthDegrees: Double,
            elevationDegrees: Double,
        ): ImmersivePickRay {
            val azimuth = Math.toRadians(azimuthDegrees)
            val elevation = Math.toRadians(elevationDegrees)
            val horizontal = (
                Vec3.FORWARD * cos(azimuth).toFloat() +
                    Vec3.RIGHT * sin(azimuth).toFloat()
                ).normalized()
            val direction = (
                horizontal * cos(elevation).toFloat() +
                    Vec3.UP * sin(elevation).toFloat()
                ).normalized()
            return ImmersivePickRay(originM = originM, direction = direction)
        }
    }
}

/**
 * 指向点在 HUD 上的落点（需求第 9 条 2026-12-04 补充：手柄指向点要在 HUD 上）。
 *
 * @param u 横向 UV（0 = 左边缘，1 = 右边缘）
 * @param v 纵向 UV（0 = 下边缘，1 = 上边缘）
 * @param pointM 落点（立方体本地坐标，米）—— 光标就画在这里
 * @param distanceM 起点到落点的距离（米）
 * @param target 落点命中的可点区域；`null` = 落在面板空白处
 */
data class ImmersiveHudHit(
    val u: Double,
    val v: Double,
    val pointM: Vec3,
    val distanceM: Double,
    val target: ImmersiveHudLayout.Target?,
)

/**
 * 手柄指向 → HUD 面板落点的**纯几何判定**。
 *
 * 只做三件事：射线与面板平面求交、把交点换算成面板 UV、在版式里查可点区域。
 * 不含"点下去做什么"（那是组合根），也不碰 SDK。
 */
object ImmersiveHudPointer {

    /** 射线与面板法线的点积低于它按"平行"处理（避免除零把落点甩到无穷远）。 */
    private const val PARALLEL_EPSILON: Double = 1e-4

    /**
     * 命中距离上限（米）。
     *
     * 3 m：面板最远只在 1 m 触发区里出现，留三倍余量避免"隔着房间点中"这种不合理命中。
     */
    const val MAX_HIT_DISTANCE_M: Double = 3.0

    /**
     * 求一条射线与 HUD 面板的交点。
     *
     * @param pose 面板位姿（中心 / 右 / 上 / 法线，立方体本地坐标）
     * @param ray 指向射线（同一套坐标）
     * @param page 当前页（决定按钮区域的集合）
     * @param context 搜索页状态（键盘 / 结果列表）
     * @return 落点；射线与面板平行、交点在背后、或落在面板外时返回 `null`
     */
    fun hit(
        pose: ImmersiveHudPose,
        ray: ImmersivePickRay,
        page: ImmersiveHudTab,
        context: ImmersiveHudLayout.Context = ImmersiveHudLayout.Context(),
    ): ImmersiveHudHit? {
        val point = planePoint(pose, ray) ?: return null
        return atPoint(pose, point, page, context, (point - ray.originM).length().toDouble())
    }

    /** 已捕获的拖动可越过面板边界，在同一平面继续跟随扳机射线。 */
    fun planePoint(pose: ImmersiveHudPose, ray: ImmersivePickRay): Vec3? {
        val denominator = Vec3.dot(ray.direction, pose.normal).toDouble()
        if (abs(denominator) < PARALLEL_EPSILON) return null
        val distance = Vec3.dot(pose.centerM - ray.originM, pose.normal).toDouble() / denominator
        if (!distance.isFinite() || distance <= 0.0 || distance > MAX_HIT_DISTANCE_M) return null
        return ray.originM + ray.direction * distance.toFloat()
    }

    /** 平台点击已是米制落点，须先通过厚度判定。射线和平台共用 UV 与圆形命中。 */
    fun atPoint(
        pose: ImmersiveHudPose,
        point: Vec3,
        page: ImmersiveHudTab,
        context: ImmersiveHudLayout.Context = ImmersiveHudLayout.Context(),
        distance: Double = 0.0,
    ): ImmersiveHudHit? {
        val offset = point - pose.centerM
        if (abs(Vec3.dot(offset, pose.normal)) > 0.006f) return null
        val u = Vec3.dot(offset, pose.right).toDouble() / ImmersiveHud.PANEL_WIDTH_M + 0.5
        val v = Vec3.dot(offset, pose.up).toDouble() / ImmersiveHud.PANEL_HEIGHT_M + 0.5
        if (u !in 0.0..1.0 || v !in 0.0..1.0) return null
        val target = ImmersiveHudLayout.regions(page, context).firstOrNull { it.contains(u, v) }?.target
        return ImmersiveHudHit(
            u = u,
            v = v,
            pointM = point,
            distanceM = distance,
            target = target,
        )
    }
}
