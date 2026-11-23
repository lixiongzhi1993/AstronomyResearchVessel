package com.spacetraveler.surface.adapter

import java.util.concurrent.atomic.AtomicReference

/**
 * 地形自阴影的**运行期控制面**：取证用的常量仰角覆盖 + 烘焙状态读数。
 *
 * ## 为什么不是编译期开关
 *
 * [com.spacetraveler.debug.DebugSwitches] 里的开关改一次要重编 + 重装（本项目一轮分钟级），
 * 而 B1（整片变暗）与 B7（关掉阴影与今天逐像素一致）需要**同一台设备、同一机位、隔几秒**
 * 的两张图做 A/B。中间夹一次构建会把机位、太阳相位、帧统计全都换掉，差值就不再是阴影的贡献。
 * 所以这一项走运行期控制（与 `debug/command` 的其它摆位指令同一条理由）。
 *
 * ## 单一的写者
 *
 * 只有组合根（`PortholeEditorHost` 的调试指令分支）写它，数据源与池子只读。
 * 这就是"隐式全局可变单例"的反面：对象是**显式注入**的，不是 `object`。
 *
 * ## 语义
 *
 * | [forcedElevationDeg] | 含义 |
 * | --- | --- |
 * | `null` | 产品行为：按位移阈值真烘地平线图 |
 * | `0` | 取证：无遮挡（阴影项恒 1），用来拍 B1/B7 的"基准帧" |
 * | `90` | 取证：全遮挡（只剩环境光），用来拍 B1 的"全暗帧" |
 *
 * 0 与 90 都**不改变**任何产品解算：它只换喂给材质的贴图像素。
 */
class HorizonShadowControls {

    /**
     * 强制使用的常量仰角（度，0–90）；`null` = 不强制，走真烘焙。
     *
     * 用 [AtomicReference] 而不是 `@Volatile var Float?`：`Float?` 在 JVM 上是装箱对象，
     * `@Volatile` 只保证引用可见性、不保证拆装箱无撕裂 —— 这里虽然只写一次、
     * 数据源一次读，但换成 `AtomicReference` 就没有"要不要解释这个"的成本了。
     */
    private val forcedElevation = AtomicReference<Float?>(null)

    /** 最近一次烘焙耗时（毫秒）；没烘过为 0。只用于 `horizon` 读数的"B8 成本"一项。 */
    @Volatile
    var lastBakeMillis: Double = 0.0
        private set

    /** 最近一次烘焙的序号（每次成功出图 +1）；0 = 还没烘过。 */
    @Volatile
    var lastBakeSerial: Long = 0
        private set

    /** 最近一次烘焙的观察者位置（天体坐标系，米）；`null` = 还没烘过。 */
    @Volatile
    var lastBakeCenterBodyM: com.spacetraveler.math.DoubleVec3? = null
        private set

    /** 当前强制值；`null` = 真烘焙。 */
    val forcedElevationDeg: Float? get() = forcedElevation.get()

    /**
     * 设强制仰角。
     *
     * @param elevationDeg 0–90 度；`null` = 回到真烘焙
     */
    fun forceElevationDeg(elevationDeg: Float?) {
        if (elevationDeg != null) {
            require(elevationDeg >= 0f && elevationDeg <= 90f) { "仰角必须在 0–90 度：$elevationDeg" }
        }
        forcedElevation.set(elevationDeg)
    }

    /** 数据源在后台线程烘完之后回写（只有数据源会调）。 */
    fun recordBake(millis: Double, serial: Long, centerBodyM: com.spacetraveler.math.DoubleVec3) {
        lastBakeMillis = millis
        lastBakeSerial = serial
        lastBakeCenterBodyM = centerBodyM
    }
}
