package com.spacetraveler.platform

/**
 * 设备状态的**中立快照**：电量 + WiFi 信号。
 *
 * ## 为什么单独一个数据类
 *
 * 读这两项要用 Android 平台 API（[DeviceStatusMonitor]），而面板 UI 只该关心"要画几格、几成电"。
 * 中间隔一个纯 Kotlin 数据类，UI 不需要认识 `Intent` / `NetworkCapabilities`，
 * 换数据源（真机换成别的实现）时 UI 一行都不用改。
 *
 * 所有字段都带默认值，表示"还没读到"：UI 必须能画空状态，不能假设一定有值。
 *
 * @param batteryPercent 剩余电量百分比 0..100；`null` 表示还没读到（不是 0）
 * @param batteryCharging 是否正在充电（`FULL` 也算充电，否则充满后图标会"看起来没插电"）
 * @param wifiSignalLevel WiFi 信号格数 0..[WIFI_SIGNAL_LEVELS]；0 表示未连接 WiFi
 * @param wifiRssiDbm 原始 RSSI（dBm，越接近 0 越强）；只用于日志排查，UI 不直接显示
 */
data class DeviceStatus(
    val batteryPercent: Int? = null,
    val batteryCharging: Boolean = false,
    val wifiSignalLevel: Int = 0,
    val wifiRssiDbm: Int? = null,
)

/**
 * WiFi 图标的格数上限（= 状态条上画几条弧）。
 *
 * 4 格与 iOS / Android 系统状态栏一致：再细的分档在 640 dp 的面板上肉眼分辨不出来。
 */
const val WIFI_SIGNAL_LEVELS: Int = 4

/**
 * RSSI（dBm）→ 信号格数（0..4）。
 *
 * ## 阈值依据
 *
 * Android 自己的 `WifiManager.calculateSignalLevel` 用 `RSSI_MIN=-90` / `RSSI_MAX=-50` 做等分；
 * 这里按同一区间取四档边界（-55 / -67 / -75 / -85），与 `calculateSignalLevel(rssi, 5)` 的分档基本对齐。
 * 不直接调框架方法：它是 Android API，写不进 JVM 单测；判定逻辑放这里才能被单测覆盖。
 *
 * 经验参考：-50 左右是"隔一堵墙的同一房间"（模拟器实测 `AndroidWifi` = -50），
 * -85 以下基本已断流。
 *
 * @param rssiDbm 收到的信号强度，单位 dBm（负数；0 或正数是"未知"的非法值）
 * @return 0..4；未知/非法值按 0 处理（宁可显示"没信号"，也不要显示满格骗人）
 */
fun wifiSignalLevelFromRssi(rssiDbm: Int): Int =
    when {
        // RSSI 为 0 或正数只可能是驱动给了"未知"占位，不是真实信号
        rssiDbm >= 0 -> 0
        rssiDbm >= -55 -> 4
        rssiDbm >= -67 -> 3
        rssiDbm >= -75 -> 2
        rssiDbm >= -85 -> 1
        else -> 0
    }
