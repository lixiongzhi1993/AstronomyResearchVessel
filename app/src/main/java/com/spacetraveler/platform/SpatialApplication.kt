package com.spacetraveler.platform

import android.app.Application
import android.content.pm.ApplicationInfo
import com.pico.spatial.ui.foundation.dsl.launch
import com.spacetraveler.debug.perf.ProcessResourceMonitor
import com.spacetraveler.mainApp

/**
 * 应用进程入口（组合根：只在这里装配进程级的东西）。
 *
 * 资源监视器在**进程启动**就开：它量的是整个进程，不是某一个 Stage；
 * 早开一秒，第一条 `res` 就能读到已经算好的窗口，而不是"还在采第一个窗口"。
 */
class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 只在可调试包里采：release 不该有一条每秒读 /proc 的线程（与调试指令通道同一判据）
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            ProcessResourceMonitor.start()
        }
        launch(::mainApp)
    }
}
