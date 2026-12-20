package com.spacetraveler.lighting.adapter

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.toVector3
import kotlin.math.cos

/**
 * 把**中央恒星**落成 Stage 世界里的一盏平行光（`DirectionalLightComponent`）。
 *
 * ## 为什么是平行光而不是点光源
 *
 * 恒星在 1 AU 处的张角是 0.27°：照到舷窗上时，窗框不同位置的入射方向差别小于
 * 万分之一度，点光源与平行光的画面完全一样，而平行光不参与衰减/阴影距离计算，更便宜。
 *
 * ## 方向从哪来（**实测项**）
 *
 * `DirectionalLightComponent` 只有 `color` / `intensity` / `castsShadow` 与阴影参数
 * （`javap` 核对过），**没有方向字段** —— 方向就是实体自身的旋转。
 * 但"局部 +Z 还是 −Z 是照射方向"平台没有写，所以取值在
 * [LIGHT_TRAVEL_LOCAL_AXIS] 一处集中，改一个常量即可翻转。
 *
 * ## 谁每帧喂它
 *
 * 组合根（`PortholeEditorHost`）在**系内超巡**那一支里调用 [update]：
 * 窗外画的是哪一颗主星、什么色温、多远，都取同一份 `bodies` / `system` 数据，
 * 不另算一套方向（BUG-0057 的教训：两套数据源画同一件事必然错位）。
 *
 * ## 生命周期
 *
 * 实体进 Stage 世界，跟 `SpatialViewContent` 同生共死；[release] 只在 Stage 拆除时调。
 * 没有光可画时用 [hide] 把强度归零，**不摘实体** —— 摘了再建要走一次实体创建，
 * 而强度归零在渲染上是同一件事（那一帧没有可见贡献）。
 */
class SystemLightRig private constructor(
    private val content: SpatialViewContent,
    private val entity: Entity,
    private val light: DirectionalLightComponent,
    private val fillEntity: Entity?,
    private val fillLight: DirectionalLightComponent?,
) {

    /** 当前已写入的强度（`NaN` = 还没写过）。 */
    private var appliedIntensity = Float.NaN

    /** 主光照向的方向（天球 −恒星方向，单位向量）；`null` = 还没写过。 */
    private var appliedTravel: Vec3? = null

    /** 当前已写入的补光强度（`NaN` = 还没写过）。 */
    private var appliedFillIntensity = Float.NaN

    /** 补光照向的方向（= 恒星方向：从房间背后照向窗口）；`null` = 还没写过。 */
    private var appliedFillTravel: Vec3? = null

    /**
     * 让光从**恒星方向**照进房间。
     *
     * @param directionToStar 船 → 恒星的天球单位方向（与窗外那颗星同源）
     * @param red 光色红分量（0–1，峰值已归一）
     * @param green 光色绿分量
     * @param blue 光色蓝分量
     * @param intensity 强度（0 = 关灯）；见 [SystemLightModel.intensityOf]
     * @param fillIntensity 补光强度（0 = 不补）："窗口那片大发光面"经房间反弹后的近似，
     *   见 [SystemLightModel.fillShareOf]。方向与主光**相反**，专门照亮主光打不到的背面
     */
    fun update(
        directionToStar: Vec3,
        red: Float,
        green: Float,
        blue: Float,
        intensity: Float,
        fillIntensity: Float = 0f,
    ) {
        if (!intensity.isFinite() || intensity <= MIN_VISIBLE_INTENSITY) {
            hide()
            return
        }
        val star = directionToStar.normalized()
        if (star.lengthSquared() < 0.5f) {
            hide()
            return
        }
        // 光**照向**的方向与"恒星在哪"相反：光从恒星飞过来
        val travel = -star
        val travelChanged =
            appliedTravel?.let { previous -> Vec3.dot(previous, travel) < DIRECTION_DOT_EPSILON } ?: true
        val intensityChanged =
            !appliedIntensity.isFinite() ||
                kotlin.math.abs(appliedIntensity - intensity) > INTENSITY_EPSILON
        val colorChanged = colorChanged(red, green, blue)
        if (!travelChanged && !intensityChanged && !colorChanged) {
            updateFill(star, red, green, blue, fillIntensity)
            return
        }

        if (travelChanged) {
            // 平行光没有方向字段：把实体转到"局部 +Z = 照射方向"
            val rotation = quatFromTo(LIGHT_TRAVEL_LOCAL_AXIS, travel.toVector3())
            entity.components[TransformComponent::class.java]?.setQuaternion(rotation)
            appliedTravel = travel
        }
        if (colorChanged) {
            light.color = Color4(red.coerceIn(0f, 1f), green.coerceIn(0f, 1f), blue.coerceIn(0f, 1f), 1f)
            appliedRed = red
            appliedGreen = green
            appliedBlue = blue
        }
        if (intensityChanged) {
            light.intensity = intensity
            appliedIntensity = intensity
        }
        updateFill(star, red, green, blue, fillIntensity)
    }

    /**
     * 写补光。方向恒为**恒星方向**（= 主光的反向）：光从房间背后飞向窗口。
     *
     * 主光很亮时补光也按同一色温着色 —— 补光与主光是同一颗恒星的光，
     * 不是第二盏灯（否则窗框会出现两种色温的分界）。
     *
     * @param star 船 → 恒星的单位方向
     * @param fillIntensity 补光强度（0 = 关）
     */
    private fun updateFill(
        star: Vec3,
        red: Float,
        green: Float,
        blue: Float,
        fillIntensity: Float,
    ) {
        val entity = fillEntity ?: return
        val fill = fillLight ?: return
        if (!fillIntensity.isFinite() || fillIntensity <= MIN_VISIBLE_INTENSITY) {
            if (appliedFillIntensity != 0f) {
                fill.intensity = 0f
                appliedFillIntensity = 0f
            }
            return
        }
        val travelChanged =
            appliedFillTravel?.let { previous -> Vec3.dot(previous, star) < DIRECTION_DOT_EPSILON } ?: true
        if (travelChanged) {
            val rotation = quatFromTo(LIGHT_TRAVEL_LOCAL_AXIS, star.toVector3())
            entity.components[TransformComponent::class.java]?.setQuaternion(rotation)
            appliedFillTravel = star
        }
        if (colorChanged(red, green, blue)) {
            fill.color = Color4(red.coerceIn(0f, 1f), green.coerceIn(0f, 1f), blue.coerceIn(0f, 1f), 1f)
            appliedRed = red
            appliedGreen = green
            appliedBlue = blue
        }
        if (!appliedFillIntensity.isFinite() ||
            kotlin.math.abs(appliedFillIntensity - fillIntensity) > INTENSITY_EPSILON
        ) {
            fill.intensity = fillIntensity
            appliedFillIntensity = fillIntensity
        }
    }

    /** 关灯（主光与补光强度归零）。方向与颜色保留，重新点亮时不会闪一下旧方向。 */
    fun hide() {
        if (appliedIntensity != 0f) {
            light.intensity = 0f
            appliedIntensity = 0f
        }
        if (fillEntity != null && appliedFillIntensity != 0f) {
            fillLight?.intensity = 0f
            appliedFillIntensity = 0f
        }
    }

    /** Stage 拆除时摘掉实体（幂等）。 */
    fun release() {
        runCatching { content.removeRoomEntity(entity) }
            .onFailure { Log.w(TAG_SYSTEM_LIGHT, "SYSTEM-LIGHT: 摘除失败 -> ${it.message}") }
        fillEntity?.let { fill ->
            runCatching { content.removeRoomEntity(fill) }
                .onFailure { Log.w(TAG_SYSTEM_LIGHT, "SYSTEM-LIGHT: 补光摘除失败 -> ${it.message}") }
        }
    }

    private fun colorChanged(red: Float, green: Float, blue: Float): Boolean =
        !appliedRed.isFinite() ||
            kotlin.math.abs(appliedRed - red) > COLOR_EPSILON ||
            kotlin.math.abs(appliedGreen - green) > COLOR_EPSILON ||
            kotlin.math.abs(appliedBlue - blue) > COLOR_EPSILON

    private var appliedRed = Float.NaN
    private var appliedGreen = Float.NaN
    private var appliedBlue = Float.NaN

    companion object {

        /**
         * 在 Stage 世界里建一盏（初始关闭的）平行光。
         *
         * 不吃阴影：本项目没有"房间的实体几何"参与渲染（KB C42），
         * 阴影贴图只会白付一份 pass，而画面上看不到任何投影。
         *
         * @param content Stage 世界
         * @return 装配好的灯；平台建不出来时返回 `null`（**不抛异常**，画面只是没有这盏灯）
         */
        fun attach(content: SpatialViewContent): SystemLightRig? =
            runCatching {
                    val light =
                        DirectionalLightComponent(
                            Color4(1f, 1f, 1f, 1f),
                            0f,
                            false,
                        )
                    val entity =
                        Entity().apply {
                            setName("SystemLight")
                            components.set(light)
                        }
                    content.addRoomEntity(entity)
                    // 补光（"整颗恒星是一盏灯"）：同一颗星的第二盏弱平行光，方向相反。
                    // 建不出来只少一层补光，主光照常（**不抛异常**）。
                    val fillAttached =
                        runCatching {
                            val fillLight = DirectionalLightComponent(Color4(1f, 1f, 1f, 1f), 0f, false)
                            val fillEntity =
                                Entity().apply {
                                    setName("SystemLightFill")
                                    components.set(fillLight)
                                }
                            content.addRoomEntity(fillEntity)
                            fillEntity to fillLight
                        }.onFailure {
                            Log.w(TAG_SYSTEM_LIGHT, "SYSTEM-LIGHT: 补光建不出来，只保留主光 -> ${it.message}")
                        }.getOrNull()
                    Log.i(
                        TAG_SYSTEM_LIGHT,
                        "SYSTEM-LIGHT: 平行光已挂上（初始强度 0，方向待首帧写入）" +
                            if (fillAttached == null) "；补光=无" else "；补光=已挂",
                    )
                    SystemLightRig(
                        content = content,
                        entity = entity,
                        light = light,
                        fillEntity = fillAttached?.first,
                        fillLight = fillAttached?.second,
                    )
                }
                .onFailure {
                    Log.w(TAG_SYSTEM_LIGHT, "SYSTEM-LIGHT: 平行光建不出来，舱内材质保持自发光兜底 -> ${it.message}")
                }
                .getOrNull()
    }
}

private const val TAG_SYSTEM_LIGHT = "SpaceTraveler"

/**
 * 平行光"照向哪"对应的实体**局部轴**。
 *
 * 取值来自官方《动态光照》原文：「The position and orientation of the light are determined
 * by the transform of the entity it is added to, **with the default orientation being (0, 0, -1)**」
 * —— 即实体未旋转时，光沿自身局部 `−Z` 方向照射。所以把 `−Z` 转到"光要走的方向"即可。
 *
 * 判据（真机 / 模拟器都能做）：`light dir 0 0` 与 `light dir 180 0` 两张截图，
 * 窗框**朝向恒星那一侧**应变亮；若反了只改这一个向量。
 */
private val LIGHT_TRAVEL_LOCAL_AXIS = Vector3(0f, 0f, -1f)

/** 方向变化阈值：约 0.05°，远小于一个像素的角分辨率。 */
private val DIRECTION_DOT_EPSILON = cos(Math.toRadians(0.05)).toFloat()

/** 强度变化阈值：1% 的相对变化看不出来，不必每帧写一次属性。 */
private const val INTENSITY_EPSILON = 0.01f

/** 颜色变化阈值（单通道 0–1）。 */
private const val COLOR_EPSILON = 0.01f

/** 强度低于它就当作"没有光"：引擎里 0.001 级的光也会参与一次光照计算，但看不出差别。 */
private const val MIN_VISIBLE_INTENSITY = 0.001f
