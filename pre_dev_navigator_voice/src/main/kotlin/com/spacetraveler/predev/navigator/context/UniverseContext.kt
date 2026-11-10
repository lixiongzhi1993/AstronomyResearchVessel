package com.spacetraveler.predev.navigator.context

/**
 * 目标天体的类别。决定导航员用哪个称呼与哪套"值得说的点"。
 *
 * 与父项目词汇表对齐：**行星系**（不是"恒星系统"）、**中央天体**（行星系的中心恒星）。
 */
enum class TargetKind(val spokenName: String) {
    /** 行星系的中央天体（恒星）。 */
    CENTRAL_BODY("中央天体"),
    /** 行星。 */
    PLANET("行星"),
    /** 卫星。 */
    MOON("卫星"),
    /** 空间锚点 / 航路点。 */
    WAYPOINT("航点"),
    /** 异常体（黑洞、遗迹等）。 */
    ANOMALY("异常体"),
    ;

    companion object {
        /** 按父项目导出的枚举名解析（大小写不敏感）；未知值退化成 [WAYPOINT]。 */
        fun parse(name: String?): TargetKind =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: WAYPOINT
    }
}

/** 危险等级：决定导航员是否要主动提醒，以及语气强度。 */
enum class HazardLevel(val spokenName: String) {
    NONE("无威胁"),
    LOW("低"),
    MODERATE("中等"),
    HIGH("高"),
    CRITICAL("极高"),
    ;

    companion object {
        fun parse(name: String?): HazardLevel =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: NONE
    }
}

/**
 * 宇宙快照：导航员能被允许"知道"的全部事实。
 *
 * ## 为什么是一个不可变快照而不是查询接口
 *
 * 导航员**不允许**自己计算或猜任何数值。父项目每次问答前把当前状态导出一份快照，
 * 导航员只能引用这里已有的字段。这样"胡说一个距离"在结构上就不可能发生。
 *
 * ## 单位
 *
 * - 距离、速度：米 / 米每秒（父项目 Stage 坐标的单位是米）。
 * - 时间：秒。
 * - 百分比：0–100。
 */
data class UniverseContext(
    /** 飞船名（用于称呼，例如"星尘号"）。 */
    val shipName: String,
    /** 当前所在行星系名。 */
    val currentSystem: String,
    /** 当前所在星系名（父项目的"星系"= 河系内的一个星系）。 */
    val currentGalaxy: String,
    /** 当前目标名；没有目标为 null。 */
    val targetName: String?,
    /** 目标类别。 */
    val targetKind: TargetKind,
    /** 到目标的距离（米）；未知为 null。 */
    val distanceMeters: Double?,
    /** 预计到达时间（秒）；未知为 null。 */
    val etaSeconds: Double?,
    /** 当前速度（米每秒）；未知为 null。 */
    val speedMetersPerSecond: Double?,
    /** 燃料百分比 0–100；未知为 null。 */
    val fuelPercent: Double?,
    /** 船体完整度百分比 0–100；未知为 null。 */
    val hullPercent: Double?,
    /** 当前危险等级。 */
    val hazard: HazardLevel,
    /** 已扫描天体数量。 */
    val scannedBodyCount: Int,
    /** 本次航行中值得说一句的事实（父项目生成，导航员只负责转述）。 */
    val notableFacts: List<String> = emptyList(),
) {
    /** 是否锁定了目标。 */
    fun hasTarget(): Boolean = targetName != null

    companion object {
        /** 演示 / 单测用的样本快照；`sample` 命令会把它写成 JSON。 */
        fun sample(): UniverseContext = UniverseContext(
            shipName = "星尘号",
            currentSystem = "开普勒-186",
            currentGalaxy = "猎户臂",
            targetName = "开普勒-186f",
            targetKind = TargetKind.PLANET,
            distanceMeters = 12_400_000.0,
            etaSeconds = 182.0,
            speedMetersPerSecond = 68_000.0,
            fuelPercent = 63.0,
            hullPercent = 92.0,
            hazard = HazardLevel.LOW,
            scannedBodyCount = 4,
            notableFacts = listOf(
                "该行星位于宜居带内",
                "行星系中央天体为 K 型主序星",
            ),
        )
    }
}
