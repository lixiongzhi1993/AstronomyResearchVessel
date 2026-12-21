package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.PlanetarySystem

/**
 * 一个行星系的**几何常量**：行星 / 卫星在系内局部坐标里的中心位置。
 *
 * ## 为什么值得缓存（实测依据）
 *
 * `SystemSkyFromCruise.planetCentersLocalAuDouble` 每算一次要做：
 *
 * 1. 每颗行星一次 `fnv1a64("<系统 id>/planet/<index>")`（64 位哈希）；
 * 2. 每颗卫星一次**字符串拼接** `"$systemId/moon/$moonName"` + 再一次哈希；
 * 3. 每颗卫星一次 `system.planets.indexOfFirst { it.name == moon.parentName }`
 *    —— 字符串线性查找，行星数 × 卫星数。
 *
 * 而它的输入**只有一个**（不可变的数据类 [PlanetarySystem]），输出与帧无关。
 * 2026-12-07 的调用点统计（`rg` 全仓）：`PortholeEditorHost` 8 处、`PortholeSpace` 1 处、
 * `SystemBodyOrbitProbe` 2 处、`SurfaceBandAssembly` 2 处 —— 其中至少三处在**同一帧**
 * 里对**同一个 system** 各算一遍。`ST/skyProxy` 的 0.6–0.8 ms 里就有它的一份。
 *
 * 所以缓存命中时省下的不只是哈希，还有每帧那几次字符串拼接带来的 GC 压力 ——
 * 后者在 40 fps 的场景里是"帧间隔偶发多跳一档"的常见来源。
 *
 * ## 为什么键是**实例引用**（`===`）而不是 `id`
 *
 * [PlanetarySystem] 是 `data class`（不可变）：抵达新星系时组合根换的是**整个实例**
 * （`PortholeEditorHost` 里 8 处 `cruiseSystem = system` 都是新对象）。
 * 用引用判等既 O(1)、又不会在"同名系统被重新生成"时给出过期值。
 * 用 `id` 做键反而更危险：同一 id 的两份系统在轨道参数上可能不同。
 *
 * ## 线程约束
 *
 * 只在主线程使用（调用点全在帧循环 / 建件路径上）。**不加锁**：
 * 加锁会让每帧十几次的读变成一次潜在争用点，而这条路径本来就没有第二个写者。
 *
 * ## 返回值不许改
 *
 * [planetCenters] / [moonsWithCenters] 返回的是**缓存里的同一份列表**。
 * `List` 在 Kotlin 里是只读接口，`sorted()` 之类会返回新列表，所以正常用法安全；
 * 但**不要**强转成 `MutableList` 再改，那会让下一帧读到被改过的几何。
 */
class SystemGeometryCache {

    /** 当前缓存对应的系统实例（引用判等）；`null` = 还没缓存过。 */
    private var cachedSystem: PlanetarySystem? = null

    /** 行星中心（AU，双精度），与 `system.planets` 等长。 */
    private var planetCentersAu: List<DoubleVec3> = emptyList()

    /** 行星中心（AU，单精度），与 [planetCentersAu] 等长。 */
    private var planetCentersAuFloat: List<Vec3> = emptyList()

    /** 卫星 + 中心（AU，双精度），只含母行星存在的那些。 */
    private var moonsWithCentersAu: List<Pair<Moon, DoubleVec3>> = emptyList()

    /** 这一份缓存是不是就是 `system` 的。 */
    fun isCachedFor(system: PlanetarySystem): Boolean = cachedSystem === system

    /**
     * 行星中心（AU，双精度）。
     *
     * @param system 行星系
     * @param compute 未命中时用它算出结果（调用方传纯函数，便于单测注入）
     * @return 与 `system.planets` 等长的列表
     */
    fun planetCenters(
        system: PlanetarySystem,
        compute: (PlanetarySystem) -> List<DoubleVec3>,
    ): List<DoubleVec3> {
        if (cachedSystem !== system) {
            cachedSystem = system
            planetCentersAu = compute(system)
            planetCentersAuFloat = emptyList()
            moonsWithCentersAu = emptyList()
        }
        return planetCentersAu
    }

    /**
     * 行星中心（AU，单精度）。
     *
     * 由 [planetCenters] 的结果降精度得到，同样缓存 —— 两条路径在同一帧里都会被用到
     * （渲染侧要 Float、近域判定要 Double），换算一次就够。
     *
     * @param system 行星系
     * @param computeDouble 双精度算法
     * @return 与 `system.planets` 等长的列表
     */
    fun planetCentersFloat(
        system: PlanetarySystem,
        computeDouble: (PlanetarySystem) -> List<DoubleVec3>,
    ): List<Vec3> {
        val doubles = planetCenters(system, computeDouble)
        if (planetCentersAuFloat.isEmpty() && doubles.isNotEmpty()) {
            planetCentersAuFloat =
                doubles.map { center -> Vec3(center.x.toFloat(), center.y.toFloat(), center.z.toFloat()) }
        }
        return planetCentersAuFloat
    }

    /**
     * 卫星 + 中心（AU，双精度）。
     *
     * ## 为什么这里必须同时要求「行星算法」
     *
     * 卫星位置 = 母行星中心 + 偏移，所以它读同一份行星表。若这条路径自己把新的 system
     * 视为"未命中"却只填卫星、不填行星，那么紧接着调用 [planetCenters] 的调用方会
     * **命中一份空表**（真实形态：`moonsWithCentersLocalAu` 之后紧跟
     * `planetCentersLocalAuDouble`，得到空列表，行星整片消失）。
     *
     * 所以这里显式先把行星表算好，让两条路径共用同一次失效。
     *
     * @param system 行星系
     * @param computePlanets 行星中心的算法（与 [planetCenters] 同一个纯函数）
     * @param compute 卫星位置的算法
     * @return 卫星与中心的配对列表
     */
    fun moonsWithCenters(
        system: PlanetarySystem,
        computePlanets: (PlanetarySystem) -> List<DoubleVec3>,
        compute: (PlanetarySystem) -> List<Pair<Moon, DoubleVec3>>,
    ): List<Pair<Moon, DoubleVec3>> {
        // 必须先走 planetCenters：它负责失效 + 清空卫星缓存
        planetCenters(system, computePlanets)
        if (moonsWithCentersAu.isEmpty() && system.moons.isNotEmpty()) {
            moonsWithCentersAu = compute(system)
        }
        return moonsWithCentersAu
    }

    /** 丢掉缓存（换场景 / 卸载系统时调用；正常换系统靠引用判等即可失效）。 */
    fun reset() {
        cachedSystem = null
        planetCentersAu = emptyList()
        planetCentersAuFloat = emptyList()
        moonsWithCentersAu = emptyList()
    }
}
