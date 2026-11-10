package com.spacetraveler.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 设备状态的**平台适配层**：订阅电量与 WiFi 信号，产出 [DeviceStatus] 流。
 *
 * ## 为什么要用 Android 平台 API
 *
 * PICO Spatial SDK（BOM 6.1.9）**没有**电量 / 网络类接口：
 * 官方文档索引（661 行）里没有任何 battery / wifi 条目，本地 aar 里也没有对应类。
 * 但空间应用本身是一个普通 Android 应用，电池广播与 `ConnectivityManager` 都在。
 *
 * ## 权限
 *
 * | 数据 | 权限 | 类型 |
 * | --- | --- | --- |
 * | 电量 | **无**（`ACTION_BATTERY_CHANGED` 是受保护的系统广播，只读） | — |
 * | WiFi 信号 | `ACCESS_NETWORK_STATE` + `ACCESS_WIFI_STATE` | 普通权限，安装即授予，无弹窗 |
 *
 * 不需要 `ACCESS_FINE_LOCATION`：那一条只在读 SSID / BSSID 时才需要，本项目不读。
 *
 * ## 失效时的降级
 *
 * 两条订阅各自 `runCatching`：坏一条不影响另一条；读不到就保持 [DeviceStatus] 的默认值
 * （电量为 `null`、WiFi 0 格），UI 画空状态并在日志里说明，而不是让整块面板崩掉或显示假数据。
 *
 * ## 生命周期
 *
 * [start] / [stop] 必须成对：面板离开组合时 [stop] 会注销广播与网络回调，
 * 否则面板销毁后还在收广播（解耦规则「长跑数据源成对开关」）。
 *
 * @param context 任意 Context；内部只保留 `applicationContext`，不会泄漏 Activity
 */
class DeviceStatusMonitor(context: Context) {

    private val appContext: Context = context.applicationContext

    private val mutableStatus = MutableStateFlow(DeviceStatus())

    /** 当前设备状态。面板用 `collectAsState()` 订阅；只有本类会写。 */
    val status: StateFlow<DeviceStatus> = mutableStatus.asStateFlow()

    private var batteryReceiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var isStarted = false

    /** 上一次写进日志的值，用于"只在变化时打日志"（WiFi 回调在高频上报时会刷屏）。 */
    private var loggedBatteryPercent: Int? = null
    private var loggedCharging: Boolean? = null
    private var loggedSignalLevel: Int? = null

    /** 开始订阅。重复调用是空操作（重组时可能被调多次）。 */
    fun start() {
        if (isStarted) return
        isStarted = true
        startBattery()
        startWifi()
    }

    /** 停止订阅并释放平台回调。重复调用是空操作。 */
    fun stop() {
        if (!isStarted) return
        isStarted = false
        batteryReceiver?.let { receiver ->
            runCatching { appContext.unregisterReceiver(receiver) }
                .onFailure { Log.w(TAG, "DEVICE-STATUS: 注销电量广播失败：${it.message}") }
        }
        batteryReceiver = null
        networkCallback?.let { callback ->
            runCatching {
                    appContext.getSystemService(ConnectivityManager::class.java)
                        ?.unregisterNetworkCallback(callback)
                }
                .onFailure { Log.w(TAG, "DEVICE-STATUS: 注销 WiFi 回调失败：${it.message}") }
        }
        networkCallback = null
    }

    // ---------------------------------------------------------------- 电量

    private fun startBattery() {
        runCatching {
                val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(receivingContext: Context?, intent: Intent?) {
                            intent?.let { applyBattery(it) }
                        }
                    }
                batteryReceiver = receiver
                // 这个广播是粘性的：注册时立刻返回当前状态，不必等第一次变化
                val sticky =
                    ContextCompat.registerReceiver(
                        appContext,
                        receiver,
                        filter,
                        ContextCompat.RECEIVER_NOT_EXPORTED,
                    )
                sticky?.let { applyBattery(it) }
            }
            .onFailure {
                Log.w(TAG, "DEVICE-STATUS: 电量订阅失败（电量将显示为空）：${it.message}")
            }
    }

    /**
     * 解析一条电池广播。
     *
     * `EXTRA_LEVEL` / `EXTRA_SCALE` 都是"设备相关整数"，必须相除才得到百分比；
     * 直接拿 `level` 当百分比在 scale ≠ 100 的设备上会显示错值。
     */
    private fun applyBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
        val chargeStatus = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging =
            chargeStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
                chargeStatus == BatteryManager.BATTERY_STATUS_FULL
        mutableStatus.update { it.copy(batteryPercent = percent, batteryCharging = charging) }
        if (percent != loggedBatteryPercent || charging != loggedCharging) {
            loggedBatteryPercent = percent
            loggedCharging = charging
            Log.i(TAG, "DEVICE-STATUS: 电量=${percent?.let { "$it%" } ?: "未知"} 充电=$charging")
        }
    }

    // ---------------------------------------------------------------- WiFi

    private fun startWifi() {
        runCatching {
                val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
                if (connectivity == null) {
                    Log.w(TAG, "DEVICE-STATUS: 没有 ConnectivityManager，WiFi 显示 0 格")
                    return
                }
                // 先读一次当前网络：回调只在"变化"时来，面板可能是在网络已连上之后才打开的
                applyWifiCapabilities(connectivity.getNetworkCapabilities(connectivity.activeNetwork))

                val request =
                    NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .build()
                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onCapabilitiesChanged(
                            network: Network,
                            networkCapabilities: NetworkCapabilities,
                        ) {
                            applyWifiCapabilities(networkCapabilities)
                        }

                        override fun onLost(network: Network) {
                            // 断开 WiFi：格数归 0，但保留电量那片（两条订阅互不影响）
                            applyWifiRssi(null)
                        }
                    }
                networkCallback = callback
                connectivity.registerNetworkCallback(request, callback)
            }
            .onFailure {
                Log.w(TAG, "DEVICE-STATUS: WiFi 订阅失败（信号显示 0 格）：${it.message}")
            }
    }

    /**
     * 从网络能力里取 RSSI。
     *
     * 两条来源都试，因为不同系统版本给的东西不一样：
     * 1. `NetworkCapabilities.transportInfo`（API 31+ 的正路）；
     * 2. `WifiManager.connectionInfo.rssi`（老路，已 deprecated 但模拟器上稳定有值）。
     *
     * 拿不到就按"无信号"处理。
     */
    private fun applyWifiCapabilities(capabilities: NetworkCapabilities?) {
        if (capabilities == null || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            applyWifiRssi(null)
            return
        }
        applyWifiRssi(readRssi(capabilities))
    }

    private fun readRssi(capabilities: NetworkCapabilities): Int? {
        val fromCapabilities =
            runCatching {
                    @Suppress("DEPRECATION")
                    (capabilities.transportInfo as? WifiInfo)?.rssi
                }
                .getOrNull()
        if (fromCapabilities != null && fromCapabilities < 0) return fromCapabilities

        return runCatching {
                @Suppress("DEPRECATION")
                appContext.getSystemService(WifiManager::class.java)?.connectionInfo?.rssi
            }
            .getOrNull()
            ?.takeIf { it < 0 }
    }

    /** 写入一档 RSSI；`null` 表示当前没有 WiFi 连接。 */
    private fun applyWifiRssi(rssiDbm: Int?) {
        val level = rssiDbm?.let { wifiSignalLevelFromRssi(it) } ?: 0
        mutableStatus.update { it.copy(wifiSignalLevel = level, wifiRssiDbm = rssiDbm) }
        if (level != loggedSignalLevel) {
            loggedSignalLevel = level
            Log.i(
                TAG,
                "DEVICE-STATUS: WiFi rssi=${rssiDbm ?: "无连接"} → ${level}/${WIFI_SIGNAL_LEVELS} 格",
            )
        }
    }

    private companion object {
        /** 与项目其他日志同一个 tag，`adb logcat -s SpaceTraveler` 一次看全。 */
        const val TAG = "SpaceTraveler"
    }
}
