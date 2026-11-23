package com.spacetraveler.platform

import android.content.Context
import android.util.Log
import com.spacetraveler.math.Vec3

/**
 * 舱内装置（设置平板 / 全息星图桌）**上一轮的 Stage 位姿**，跨会话保存。
 *
 * ## 需求（负责人 2026-11-19 第 5 条 a）
 *
 * "下次重启会沿用上次物体放置位置"。所以每次摆好之后把位姿写进
 * `SharedPreferences`，下次启动先读它、读不到才用默认的左右 45° 布局。
 *
 * ## 已知边界：Stage 坐标**不是**房间坐标
 *
 * Stage 原点在"打开那一刻玩家脚下"，`−Z` 是那一刻的朝向。玩家换一个位置 / 朝向打开
 * Stage，这份位姿就会整体偏一个向量。真机上的正解是把位姿存成**空间锚点**
 * （`SpatialAnchor`），但本项目还没有锚点持久化的实现（KB 05「未验证」），
 * 所以这一版先存裸 Stage 坐标，并把边界写在文档里，而不是假装它跨房间稳定。
 *
 * 读回时做**合理性检查**（[isPlausible]）：只有落在一个正常人够得到的体积里才采用；
 * 数值异常（NaN / 在 30 m 外 / 埋在地下）一律当"没有记录"，退回默认布局。
 */
object CabinLayoutStore {

    private const val TAG = "SpaceTraveler"

    /** 偏好文件名（只存布局，不存任何凭据）。 */
    private const val PREFERENCES_NAME = "cabin_layout"

    private const val KEY_TABLET_PREFIX = "tablet."
    private const val KEY_STARMAP_PREFIX = "starmap."

    /** 位姿到 Stage 原点的最大水平距离（米）：再远就不是"舱内摆件"了。 */
    private const val MAX_HORIZONTAL_DISTANCE_M = 6f

    /** 允许的高度区间（米，Stage 坐标）：低于地板或高过天花板都算坏数据。 */
    private const val MIN_HEIGHT_M = -0.6f
    private const val MAX_HEIGHT_M = 3.2f

    /**
     * 一份装置位姿：位置（米）+ 朝向（单位向量）。
     *
     * @param positionM 装置中心（米，Stage 坐标）
     * @param facing 正面朝向（单位向量，由装置指向玩家）；平板背板需要它才能"正面朝人"
     */
    data class DevicePose(val positionM: Vec3, val facing: Vec3)

    /** 平板上次的位姿；没有记录或记录不可信时返回 `null`。 */
    fun loadTablet(context: Context): DevicePose? {
        val prefs = preferences(context) ?: return null
        val position = readVec3(prefs, "${KEY_TABLET_PREFIX}pos") ?: return null
        val facing = readVec3(prefs, "${KEY_TABLET_PREFIX}facing") ?: return null
        if (!isPlausible(position)) return null
        if (facing.lengthSquared() < 0.5f) return null
        return DevicePose(positionM = position, facing = facing.normalized())
    }

    /** 记住平板的位姿。 */
    fun saveTablet(context: Context, pose: DevicePose) {
        val prefs = preferences(context) ?: return
        if (!isPlausible(pose.positionM)) return
        prefs.edit()
            .putFloat("${KEY_TABLET_PREFIX}pos.x", pose.positionM.x)
            .putFloat("${KEY_TABLET_PREFIX}pos.y", pose.positionM.y)
            .putFloat("${KEY_TABLET_PREFIX}pos.z", pose.positionM.z)
            .putFloat("${KEY_TABLET_PREFIX}facing.x", pose.facing.x)
            .putFloat("${KEY_TABLET_PREFIX}facing.y", pose.facing.y)
            .putFloat("${KEY_TABLET_PREFIX}facing.z", pose.facing.z)
            .apply()
    }

    /** 星图桌上次的锚点；没有记录或记录不可信时返回 `null`。 */
    fun loadStarMap(context: Context): Vec3? {
        val prefs = preferences(context) ?: return null
        val position = readVec3(prefs, "${KEY_STARMAP_PREFIX}anchor") ?: return null
        return position.takeIf { isPlausible(it) }
    }

    /** 记住星图桌的锚点。 */
    fun saveStarMap(context: Context, anchorM: Vec3) {
        val prefs = preferences(context) ?: return
        if (!isPlausible(anchorM)) return
        prefs.edit()
            .putFloat("${KEY_STARMAP_PREFIX}anchor.x", anchorM.x)
            .putFloat("${KEY_STARMAP_PREFIX}anchor.y", anchorM.y)
            .putFloat("${KEY_STARMAP_PREFIX}anchor.z", anchorM.z)
            .apply()
    }

    /** 清掉全部布局记录（调试 `layout reset` 用）。 */
    fun clear(context: Context) {
        preferences(context)?.edit()?.clear()?.apply()
        Log.i(TAG, "CABIN-LAYOUT: 已清除布局记录，下次启动回默认左右布局")
    }

    private fun preferences(context: Context): android.content.SharedPreferences? =
        runCatching { context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE) }
            .onFailure { Log.w(TAG, "CABIN-LAYOUT: 打开偏好失败 -> ${it.message}") }
            .getOrNull()

    private fun readVec3(prefs: android.content.SharedPreferences, prefix: String): Vec3? {
        val x = prefs.getFloat("$prefix.x", Float.NaN)
        val y = prefs.getFloat("$prefix.y", Float.NaN)
        val z = prefs.getFloat("$prefix.z", Float.NaN)
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        return Vec3(x, y, z)
    }

    /**
     * 一条记录是否可信：够得到、没埋地下、没飘到天上、不是 NaN。
     *
     * 这条检查是**必须**的：Stage 重建后原点可能变化，旧记录会整体错位，
     * 直接把装置放到 20 m 外的虚空里比回到默认布局更糟。
     */
    private fun isPlausible(positionM: Vec3): Boolean {
        if (!positionM.x.isFinite() || !positionM.y.isFinite() || !positionM.z.isFinite()) return false
        val horizontal = kotlin.math.sqrt(positionM.x * positionM.x + positionM.z * positionM.z)
        if (horizontal > MAX_HORIZONTAL_DISTANCE_M) return false
        return positionM.y in MIN_HEIGHT_M..MAX_HEIGHT_M
    }
}
