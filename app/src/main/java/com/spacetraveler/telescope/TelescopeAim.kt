package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3

/**
 * 把 Stage 方向换算成**天球方向**（组合根注入，领域层不认识飞行会话）。
 *
 * 望远镜的像面盘求值用的是天球坐标（星表 `RA/Dec` 与 `SkyBody.direction` 同一套），
 * 而镜筒指向、玩家射线都在 Stage 里，两者差一个"天球 → 舱室"的旋转。
 * 纯函数与适配层都不该 `import` 飞行包，所以由组合根在构造时注入这一次换算
 * （`modular-decoupling.mdc` §四：输入来源与判定分开）。
 *
 * @see com.spacetraveler.telescope.adapter.TelescopeAssemblyRig
 */
fun interface TelescopeSkyOrientation {

    /**
     * Stage 方向 → 天球方向。
     *
     * @param stageDirection 方向（Stage 坐标，不必单位化）
     * @return 同一方向在天球坐标里的表达（不必单位化，采样器会归一）
     */
    fun toSky(stageDirection: Vec3): Vec3

    companion object {
        /** 恒等：Stage 与天球重合（JVM 测试 / 调试注入用）。 */
        val IDENTITY: TelescopeSkyOrientation = TelescopeSkyOrientation { it }
    }
}

/**
 * 望远镜**瞄准**的纯函数：玩家输入的方向 → 逻辑视向 θ。
 *
 * ## 为什么 θ 要夹在"指向锥"里
 *
 * 镜筒不能指向窗外没有玻璃的地方：光路必须从物镜穿过球冠窗面。
 * 窗心在装配根 `−Z` 方向 `d` 处，窗缘半径给定后，光轴相对 `−Z` 的最大偏角就是
 * [TelescopeApertureGeometry.thetaMaxDegrees]。所以 θ 被夹在
 * **以 `−Z` 为轴、半角 `θ_max` 的锥**内 —— 与 `φ` 的机械区间是两条独立的约束，
 * 缺一条就会出现"镜筒指着墙、画面还是星空"。
 *
 * ## 为什么复用 `TelescopeScreenGrab.clampToCone`
 *
 * 连杆锥与指向锥是同一道几何题（把一个方向夹到圆锥面上）。再写一份会让
 * "夹紧到锥面"出现两种落点（比例缩放 vs 绕轴旋转），画面与连杆就会各走一套。
 */
object TelescopeAim {

    /**
     * 镜筒静止方向（装配根坐标）：`yaw = 0, pitch = 0` 时指向 `−Z`。
     *
     * 资产把镜筒前端烘在 `−Z`；窗心也在装配根 `−Z` 上，所以它就是指向锥的轴。
     */
    val REST_DIRECTION: DoubleVec3 = DoubleVec3(0.0, 0.0, -1.0)

    /**
     * 玩家**凑到目镜前**的判据（米）：眼睛到目镜眼杯顶的距离上限。
     *
     * 0.35 m ≈ 臂展的一半。小于它才允许手柄射线改指向；否则玩家在房间里随便指一下
     * 望远镜就自己转，会与"看窗外"混淆。
     */
    const val ENGAGE_RADIUS_M: Double = 0.35

    /**
     * 像面重新求值的最小间隔（秒）。
     *
     * 星表逐星三角换算在 72 Hz 下没必要每帧做：50 ms（20 Hz）已经比人眼分辨画面
     * 更新的速度快，而网格重建由 `TelescopeFrame.signature` 再挡一次。
     */
    const val SAMPLE_INTERVAL_SECONDS: Double = 0.05

    /**
     * 玩家给的方向 → 夹进指向锥后的逻辑视向角。
     *
     * @param directionAssemblyLocal 玩家想看的方位（装配根坐标，不必单位化）
     * @param apertureThetaMaxDegrees 指向锥半角（度；由 [TelescopeApertureGeometry.thetaMaxDegrees] 给）
     * @return θ（俯仰已夹到机械区间）
     */
    fun anglesFromAim(
        directionAssemblyLocal: DoubleVec3,
        apertureThetaMaxDegrees: Double,
    ): TelescopeMountAngles {
        val limit = Math.toRadians(apertureThetaMaxDegrees.coerceAtLeast(0.0))
        val clamped = TelescopeScreenGrab.clampToCone(directionAssemblyLocal, REST_DIRECTION, limit)
        return TelescopeMountAngles.fromDirection(clamped).withPitchClamped()
    }

    /**
     * 换档：`+1` = 放大（视场变小），`-1` = 缩小。
     *
     * @param stepIndex 当前档位下标（`0` = 30°）
     * @param direction 方向：正 = 放大
     * @return 新下标，夹在 `0..FIELD_STEPS_DEGREES.lastIndex`
     */
    fun stepIndexAfter(stepIndex: Int, direction: Int): Int {
        val steps = TelescopeObservation.FIELD_STEPS_DEGREES
        val next = stepIndex + direction.coerceIn(-1, 1)
        return next.coerceIn(0, steps.lastIndex)
    }

    /**
     * 档位下标 → 视场全角（度）；越界时夹到两端。
     *
     * @param stepIndex 档位下标
     */
    fun fieldDegreesOf(stepIndex: Int): Double =
        TelescopeObservation.FIELD_STEPS_DEGREES[stepIndex.coerceIn(0, TelescopeObservation.FIELD_STEPS_DEGREES.lastIndex)]

    /**
     * 档位下标 → 倍率（`30 / F`）。
     *
     * @param stepIndex 档位下标
     */
    fun magnificationOf(stepIndex: Int): Double =
        TelescopeObservation.BASE_FIELD_DEGREES / fieldDegreesOf(stepIndex)

    /** 一行读数（`telescope status`）：档位 + 视场 + 倍率。 */
    fun describeField(stepIndex: Int): String =
        String.format(
            java.util.Locale.US,
            "档位=%d/%d 视场=%.3f° 倍率=%.1f×",
            stepIndex.coerceIn(0, TelescopeObservation.FIELD_STEPS_DEGREES.lastIndex),
            TelescopeObservation.FIELD_STEPS_DEGREES.lastIndex,
            fieldDegreesOf(stepIndex),
            magnificationOf(stepIndex),
        )
}
