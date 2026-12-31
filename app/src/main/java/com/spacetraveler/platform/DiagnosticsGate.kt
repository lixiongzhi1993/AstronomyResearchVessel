package com.spacetraveler.platform

import com.spacetraveler.BuildConfig
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/**
 * 「这个包要不要开诊断通道」的**唯一**判据（调试指令服务 / perf 探针 / `/proc` 采样）。
 *
 * ## 为什么不能只看 `FLAG_DEBUGGABLE`（2026-12-11）
 *
 * 真机测 T2 光栅时发现一个方法学问题：`debug` 构建是 `debuggable`，而 ART
 * **拒绝给 debuggable 应用做 AOT 优化** —— 在设备上 `cmd package compile -m speed -f`
 * 返回 Success，dexopt 状态仍是 `verify`（`reason=cmdline`）。同一段光栅在宿主 JVM 是
 * 3.4 µs/纹素、在 debug 包里是 78 µs/纹素（差 23 倍），这个数字不能代表发版表现。
 *
 * 为了量到"发版到底几帧"，`app/build.gradle.kts` 增了 `perf` 构建类型：
 * 非 debuggable（ART 会真的优化）、不混淆（日志可读）、debug 签名（可 `adb install`）。
 * 但它因此丢了 `FLAG_DEBUGGABLE`，诊断通道与 `OPEN_STAGE` 启动参数都会被关掉，
 * 于是**测不了**。
 *
 * 先检查构建开关，仅在明确允许诊断的 debug / perf 变体继续检查 `FLAG_DEBUGGABLE` **或** manifest 里的
 * `com.spacetraveler.diagnostics = true`。
 *
 * ## 那条 meta-data 只写在 `app/src/perf/AndroidManifest.xml`
 *
 * 正式包即使使用网络浏览媒体，也不允许初始化诊断监听。
 */
object DiagnosticsGate {

    /** manifest 里的开关名（只在 `perf` 变体的清单里出现）。 */
    const val META_DATA_NAME = "com.spacetraveler.diagnostics"

    /**
     * 当前进程要不要开诊断通道。
     *
     * @param context 任意应用上下文（用包管理器读自己的 meta-data）
     * @return 当前构建允许诊断，且本包可调试或声明了诊断标识
     */
    fun isEnabled(context: Context): Boolean {
        if (!BuildConfig.ENABLE_DIAGNOSTICS) return false
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) return true
        // 读不到 meta-data 时按"关"处理：产品包里没有这条，异常路径也不该开调试入口。
        return runCatching {
            val info =
                context.packageManager.getApplicationInfo(
                    context.packageName,
                    PackageManager.GET_META_DATA,
                )
            info.metaData?.getBoolean(META_DATA_NAME, false) == true
        }.getOrDefault(false)
    }
}
