package com.spacetraveler.platform

import android.content.Context
import android.util.Log
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.sqrt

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

    /**
     * 座舱三件套（摇杆 / 推杆 / 仪表台）**整组中心**的键前缀（BUG-0331）。
     *
     * 只存"这一套在哪"一个点，不存逐件位姿：逐件存会把单件拖动造成的散乱布局
     * 一代代带下去（真机：恢复后三件相距 1 m 以上、高度各不相同）。
     * 相对间距由 `CockpitLayout` 的出厂口径重新给。
     */
    private const val KEY_GEAR_PREFIX = "gear."

    /** 位姿到 Stage 原点的最大水平距离（米）：再远就不是"舱内摆件"了。 */
    private const val MAX_HORIZONTAL_DISTANCE_M = 6f

    /** 允许的高度区间（米，Stage 坐标）：低于地板或高过天花板都算坏数据。 */
    private const val MIN_HEIGHT_M = -0.6f
    private const val MAX_HEIGHT_M = 3.2f

    /**
     * 四元数长度的下限。
     *
     * 单位四元数长度是 1；小于 0.5 说明存进来的不是旋转（全 0、被写成 NaN 后归零、
     * 或只写了一部分分量），用它画家具会得到缩放为 0 的实体。
     */
    private const val MIN_QUAT_LENGTH = 0.5f

    /**
     * 一份装置位姿：位置（米）+ 朝向（单位向量）+ 可选完整姿态。
     *
     * @param positionM 装置中心（米，Stage 坐标）
     * @param facing 正面朝向（单位向量，由装置指向玩家）；平板背板需要它才能"正面朝人"
     * @param rotation 完整姿态（局部 → Stage）。用户 2026-12-08 起平板可以跟手腕转，
     *   只存 [facing] 会丢掉绕朝向轴的滚转 —— 下次启动平板会"先跳正"再跟着转。
     *   `null` = 旧记录 / 调用方只给朝向，读回时按 [facing] 处理。
     */
    data class DevicePose(
        val positionM: Vec3,
        val facing: Vec3,
        val rotation: FlightQuat? = null,
    )

    /** 平板上次的位姿；没有记录或记录不可信时返回 `null`。 */
    fun loadTablet(context: Context): DevicePose? {
        val prefs = preferences(context) ?: return null
        val position = readVec3(prefs, "${KEY_TABLET_PREFIX}pos") ?: return null
        val facing = readVec3(prefs, "${KEY_TABLET_PREFIX}facing") ?: return null
        if (!isPlausible(position)) return null
        if (facing.lengthSquared() < 0.5f) return null
        return DevicePose(
            positionM = position,
            facing = facing.normalized(),
            rotation = readQuat(prefs, "${KEY_TABLET_PREFIX}quat"),
        )
    }

    /** 记住平板的位姿。 */
    fun saveTablet(context: Context, pose: DevicePose) {
        val prefs = preferences(context) ?: return
        if (!isPlausible(pose.positionM)) return
        val editor =
            prefs.edit()
                .putFloat("${KEY_TABLET_PREFIX}pos.x", pose.positionM.x)
                .putFloat("${KEY_TABLET_PREFIX}pos.y", pose.positionM.y)
                .putFloat("${KEY_TABLET_PREFIX}pos.z", pose.positionM.z)
                .putFloat("${KEY_TABLET_PREFIX}facing.x", pose.facing.x)
                .putFloat("${KEY_TABLET_PREFIX}facing.y", pose.facing.y)
                .putFloat("${KEY_TABLET_PREFIX}facing.z", pose.facing.z)
        pose.rotation?.let { rotation ->
            editor
                .putFloat("${KEY_TABLET_PREFIX}quat.x", rotation.x)
                .putFloat("${KEY_TABLET_PREFIX}quat.y", rotation.y)
                .putFloat("${KEY_TABLET_PREFIX}quat.z", rotation.z)
                .putFloat("${KEY_TABLET_PREFIX}quat.w", rotation.w)
        }
        editor.apply()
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

    /**
     * 三件套**整体**上次停在哪（三件几何中心，米，Stage 坐标）。
     *
     * ## 为什么存"整组一个点"而不是逐件位姿（BUG-0331）
     *
     * 原来按件存（`fixture.joystick` / `fixture.throttle` / `fixture.console`），
     * 自锁定抓握又是逐件搬的 —— 一次单件拖动就把"这一套"的相对关系改掉，
     * 而且逐件存下来的**高度**也会各自漂（真机实测：恢复后推杆 y=0.96 m、
     * 仪表台 y=0.72 m，而地板在 0 附近）。用户看到的是"三个组件散得很远、够不到"。
     *
     * 三件套在语义上是一台设备：跨启动只要恢复"这一套在哪"，
     * 相对间距与朝向由 `CockpitLayout` 的出厂口径重新给（见 `CockpitAssemblyRig.moveGearTo`）。
     * 这样任何一次跨启动都不会把上一轮的散乱布局继承下来。
     *
     * @param centerM 三件根位置的算术平均（米）；`y` = 这一套的**底面**高度
     * @param rotation 整组朝向（局部 → Stage）。目前产品恒为出厂朝向，留字段是为了
     *   以后允许"整组转向"时不必再改存储格式
     */
    data class GearPose(val centerM: Vec3, val rotation: FlightQuat)

    /** 三件套上次停的中心；没有记录或记录不可信时返回 `null`。 */
    fun loadGear(context: Context): GearPose? {
        val prefs = preferences(context) ?: return null
        val center = readVec3(prefs, "${KEY_GEAR_PREFIX}center") ?: return null
        if (!isPlausible(center)) return null
        val x = prefs.getFloat("${KEY_GEAR_PREFIX}quat.x", Float.NaN)
        val y = prefs.getFloat("${KEY_GEAR_PREFIX}quat.y", Float.NaN)
        val z = prefs.getFloat("${KEY_GEAR_PREFIX}quat.z", Float.NaN)
        val w = prefs.getFloat("${KEY_GEAR_PREFIX}quat.w", Float.NaN)
        val rotation =
            if (x.isFinite() && y.isFinite() && z.isFinite() && w.isFinite()) {
                FlightQuat(x, y, z, w).normalized()
            } else {
                FlightQuat.IDENTITY
            }
        return GearPose(centerM = center, rotation = rotation)
    }

    /** 记住三件套的整组中心（自锁定松手 / 重新放置后调用）。 */
    fun saveGear(context: Context, pose: GearPose) {
        val prefs = preferences(context) ?: return
        if (!isPlausible(pose.centerM)) return
        prefs.edit()
            .putFloat("${KEY_GEAR_PREFIX}center.x", pose.centerM.x)
            .putFloat("${KEY_GEAR_PREFIX}center.y", pose.centerM.y)
            .putFloat("${KEY_GEAR_PREFIX}center.z", pose.centerM.z)
            .putFloat("${KEY_GEAR_PREFIX}quat.x", pose.rotation.x)
            .putFloat("${KEY_GEAR_PREFIX}quat.y", pose.rotation.y)
            .putFloat("${KEY_GEAR_PREFIX}quat.z", pose.rotation.z)
            .putFloat("${KEY_GEAR_PREFIX}quat.w", pose.rotation.w)
            .apply()
    }

    /** 清掉全部布局记录（测试 / 手工清场用；调试通道目前没有对应指令，见 `docs/bugs/BUG-0315`）。 */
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
     * 读一份可选四元数；键不存在 / 不是数 / 模长过小一律返回 `null`。
     *
     * 「键不存在」是正常形态：旧版本只存了朝向，读回时应按朝向重建而不是丢整条记录。
     */
    private fun readQuat(prefs: android.content.SharedPreferences, prefix: String): FlightQuat? {
        val x = prefs.getFloat("$prefix.x", Float.NaN)
        val y = prefs.getFloat("$prefix.y", Float.NaN)
        val z = prefs.getFloat("$prefix.z", Float.NaN)
        val w = prefs.getFloat("$prefix.w", Float.NaN)
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || !w.isFinite()) return null
        val rotation = FlightQuat(x, y, z, w)
        if (rotation.length() < MIN_QUAT_LENGTH) return null
        return rotation.normalized()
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
