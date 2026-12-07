package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material

/**
 * `PortalMaterial` 的可达性探针。
 *
 * ## 为什么需要这个探针
 *
 * 「舷窗里看到真实的 3D 宇宙（视差正确）」这条路**只有** `PortalComponent` + `PortalMaterial`
 * 一条，没有第二条。但 `PortalMaterial` 的 Kotlin 构造器是 `internal`：
 *
 * - Kotlin 侧：编译报 `Cannot access 'constructor(BlendingMode)': it is internal`
 * - Java 侧：字节码虽是 public，但 javac 解析类符号时需要
 *   `com.pico.spatial.foundation.extensions.spatial.resource.PortalMaterial`，
 *   而这个包**没随任何 AAR 发出来**（实测 `com/pico/spatial/foundation/` 在所有 AAR 里 0 个类）
 *
 * 剩下唯一没试过的路是**反射**：`internal` 只是**编译期**修饰，运行时类里的构造器仍是
 * `public`。**实测通过**（模拟器日志 `PORTAL-PROBE: OK`）—— 所以本函数在生产代码里也保留，
 * 作为「材质可达性」的自检：SDK 升级后若这行日志消失，说明反射被堵上了，需要重新评估。
 *
 * @return 构造成功时返回材质实例；任何一步失败都返回 null 并打日志（不抛异常，
 *   避免把一次能力探测变成应用崩溃）。调用方**必须**在 null 时降级到 `UnlitMaterial`。
 */
fun probePortalMaterial(): Material? {
    return try {
        val clazz = Class.forName("com.pico.spatial.core.ecs.resource.PortalMaterial")
        val ctor = clazz.getConstructor(BlendingMode::class.java)
        val material = ctor.newInstance(BlendingMode.OPAQUE) as Material
        Log.i(TAG_PORTAL, "PORTAL-PROBE: OK, constructed ${material.javaClass.name}")
        material
    } catch (t: Throwable) {
        // NoClassDefFoundError / InvocationTargetException / NoSuchMethodException 都归到这里：
        // 结论只有一个 —— 这条路当前不可用
        Log.w(TAG_PORTAL, "PORTAL-PROBE: FAILED -> ${t.javaClass.name}: ${t.message}", t)
        null
    }
}

private const val TAG_PORTAL = "SpaceTraveler"
