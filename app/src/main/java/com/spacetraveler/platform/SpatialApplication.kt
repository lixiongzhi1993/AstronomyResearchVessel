package com.spacetraveler.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.spacetraveler.companion.adapter.PpsLogBridge
import com.spacetraveler.content.releaseMediaReturnSky
import com.spacetraveler.debug.perf.ProcessResourceMonitor
import com.spacetraveler.mainApp

/**
 * 应用进程入口（组合根：只在这里装配进程级的东西）。
 *
 * 资源监视器在**进程启动**就开：它量的是整个进程，不是某一个 Stage；
 * 早开一秒，第一条 `res` 就能读到已经算好的窗口，而不是"还在采第一个窗口"。
 */
class SpatialApplication : Application() {
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            RenderReserve.trim()
            releaseMediaReturnSky()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 只在诊断构建里采：release 不该有一条每秒读 /proc 的线程（与调试指令通道同一判据）。
        if (DiagnosticsGate.isEnabled(this)) {
            // 采集器一次扫描全包。SDK 的渲染和窗口子进程无需各自重复遍历 /proc。
            if (getProcessName() == packageName) ProcessResourceMonitor.start()
            // PPS 的失败路径不回调上层、只写自己的 MLog（默认两处落点都关），
            // 所以调试构建里必须把它的日志桥接进来，否则"语音没反应"永远查不到原因。
            PpsLogBridge.install(this)
        }
        launch(::mainApp)
    }
}
