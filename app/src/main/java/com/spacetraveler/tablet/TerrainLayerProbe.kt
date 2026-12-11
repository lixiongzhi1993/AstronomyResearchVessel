package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.porthole.PortholeSpace
import com.spacetraveler.surface.AtmosphereLayerFade
import com.spacetraveler.universe.CelestialDepthCompression

/**
 * `SURFACE-LAYERS` 取证读数：窗外画面此刻**每一层**各是什么状态。
 *
 * ## 为什么需要这行（BUG-0359）
 *
 * 用户报的是"靠近到一定距离天体整颗消失，然后才出现远景地形"。要判这句话，
 * 必须同时看到四件事的**先后**：
 *
 * 1. 球面代理的 alpha 与实体可见性（它是不是被淡出了）；
 * 2. 地形在画块数 / 计划块数 / 接管门槛（接管时到底有几块是真的）；
 * 3. 以眼为球心的大气四层开没开（>100 km 关掉 ⇒ 没有临边与气辉）；
 * 4. 判据本身（物理半角、离地高度）。
 *
 * 这四样分散在 `PortholeSpace`（代理）、`TerrainSurfaceRig`（地形）、组合根（大气）里，
 * 任何一处单独看日志都会得出"我以为它在画"的错误结论。
 *
 * ## 为什么单独成一个类
 *
 * 组合根的结构规模有棘轮（`HostBudgetTest`）：这行读数带一个限流字段与一个惰性格式化，
 * 写进组合根就是 +1 函数 +2 字段。搬成同包的 `val` 句柄后组合根只多一个字段，
 * 且读数的**字段口径**（哪几层、怎么拼）可以单独演进，不用每次动巨类。
 *
 * ## 限流
 *
 * 1 s（`SURFACE_LAYERS_LOG_INTERVAL_SECONDS`）：先判限流再格式化 —— 这行要拼 6 个
 * 字符串 + 读一次 ECS 可见性，60 Hz 逐帧做是白付；读数落后 ≤1 s 不影响取证
 * （判的是"先后"，不是单帧）。
 */
internal class TerrainLayerProbe {

    /** 上一次打印的时刻（`nanoTime`）；`0L` = 还没打过。 */
    private var lastLoggedNanos: Long = 0L

    /** 最近一次算出的整行正文；`surface band` 调试读数直接拼它。 */
    private var lastText: String = "SURFACE-LAYERS 未算"

    /** 最近一行的正文（不含时间戳），供调试读数拼接。 */
    val readout: String
        get() = lastText

    /**
     * 记一帧的四层状态；未到限流间隔时**什么都不做**（也不分配字符串）。
     *
     * @param space 舷窗空间（读代理的 alpha / 可见性；`null` 时调用方不应调本函数）
     * @param bodyLabel 天体 label（日志 / 代理查询的 key）
     * @param body 天体尺度（只读 `hasAtmosphere`）
     * @param eyeAboveGroundM 眼离脚下接触面高度（米）
     * @param radiusM 天体半径（米）
     * @param distanceAu 眼到球心距离（AU）
     * @param residentChunks 已在画的地形块数
     * @param wantedChunks 计划块数
     * @param requiredChunks 首次接管的门槛块数（`TerrainTakeoverGate` 给出的值）
     * @param shellText 全球壳这一层的读数（`可见 / 隐藏 / 未建`）
     */
    fun note(
        space: PortholeSpace,
        bodyLabel: String,
        body: BodyScale,
        eyeAboveGroundM: Double,
        radiusM: Double,
        distanceAu: Double,
        residentChunks: Int,
        wantedChunks: Int,
        requiredChunks: Int,
        shellText: String,
    ) {
        val now = System.nanoTime()
        val intervalNanos = (SURFACE_LAYERS_LOG_INTERVAL_SECONDS * NANOS_PER_SECOND).toLong()
        if (lastLoggedNanos != 0L && now - lastLoggedNanos < intervalNanos) return
        lastLoggedNanos = now
        // 物理半角：不能用 `SkyBody.halfAngleDegrees`（被 60° 显示上限截断）
        val physicalHalfAngleDeg =
            Math.toDegrees(
                CelestialDepthCompression.halfAngleRadOf(radiusM / METERS_PER_AU, distanceAu),
            )
        val atmosphere = AtmosphereLayerFade.describe(eyeAboveGroundM, body.hasAtmosphere)
        val text =
            "SURFACE-LAYERS 天体=$bodyLabel " +
                "半角=${"%.2f".format(physicalHalfAngleDeg)}° " +
                "离地=${"%.1f".format(eyeAboveGroundM / 1_000.0)}km " +
                "代理[${space.planetProxyLayersOf(bodyLabel)}] " +
                "$shellText " +
                "地形=$residentChunks/$wantedChunks(门槛=$requiredChunks) " +
                "大气=$atmosphere"
        lastText = text
        Log.i(TAG_EDITOR_HOST, text)
    }
}
