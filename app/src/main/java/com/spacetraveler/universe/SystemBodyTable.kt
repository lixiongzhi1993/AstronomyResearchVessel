package com.spacetraveler.universe

import com.spacetraveler.autopilot.SkyBodyDatum
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3

/**
 * 当前行星系的**天体几何表**：主星 + 行星 + 卫星，一份数据源。
 *
 * ## 为什么必须只有一张表（BUG-0231 的结构性修法）
 *
 * 「导航瞄哪儿」「哪颗挡视野」「窗外画出的球有多大」是同一件事的三个消费者。
 * 旧实现里航点解析（`waypointBodyGeometryOf`）只遍历行星与卫星，
 * **从不解析中心恒星** ⇒ 恒星航点永远拿不到球心与半径，2 s 后导航放弃、
 * 180 s 后航线判它不可达（BUG-0231）。而遮挡判定另外写了一遍遍历，两份遍历必然漂移。
 *
 * 现在三个消费者都从 [bodiesOf] 拿同一个列表，[find] 只做按显示名查表 ——
 * "锁上的那颗"与"画出来的那颗"不可能各算一套（BUG-0057 / BUG-0178 的同一类教训）。
 *
 * ## 天体类型是穷举的，不是按算例
 *
 * 表按「系统中心 → 行星 → 卫星」三段构造，每段都无条件产出。新增一类天体
 * （伴星 / 生成卫星）时必须在对应的段里加分支，而不是在消费者里补 `if`。
 *
 * ## 纯逻辑
 *
 * 不 import 任何平台 SDK，也不读全局状态 ⇒ 可用 `PlanetarySystemGenerator` 在 JVM 里
 * 直接断言「本系任意可锁定天体都能查到几何」。
 */
object SystemBodyTable {

    /**
     * 本系全部天体的几何表。
     *
     * 顺序固定为「中心天体 → 行星（下标序）→ 卫星（数据源序）」：调用方可以按
     * `bodies[0]` 取主星（遮挡判定与近域碰撞都是这个约定）。
     *
     * @param system 当前行星系
     * @param starDir 中心天体在天球上的方向（只用于生成虚拟显示名；与摆位调用方同源）
     * @param planetCenters 行星中心（系内局部坐标，AU）；缺项的行星会被跳过
     * @param moonEntries 卫星与其中心（系内局部坐标，AU）
     * @return 天体表；长度 = 1 + 有中心的行星数 + 卫星数
     */
    fun bodiesOf(
        system: PlanetarySystem,
        starDir: Vec3,
        planetCenters: List<DoubleVec3>,
        moonEntries: List<Pair<Moon, DoubleVec3>>,
    ): List<SkyBodyDatum> {
        val bodies = ArrayList<SkyBodyDatum>(1 + planetCenters.size + moonEntries.size)
        // 段 1：系统中心（恒星 / 中子星 / 白矮星 / 黑洞）。半径与 T1 / T2 / 日盘同源，
        // 都用 `SUN_RADIUS_IN_AU` —— 飞越观测距（`8.0 R`）必须与画面对得上。
        bodies +=
            SkyBodyDatum(
                label = VirtualDesignation.centerNameOf(system, starDir),
                centerAu = DoubleVec3.ZERO,
                radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
            )
        // 段 2：行星。显示名与 `systemBodyList()` / 航点标签同一份（生成的系统带 `-b` 后缀）。
        system.planets.forEachIndexed { index, planet ->
            val center = planetCenters.getOrNull(index) ?: return@forEachIndexed
            bodies +=
                SkyBodyDatum(
                    label = VirtualDesignation.planetNameOf(system, planet, index, starDir),
                    centerAu = center,
                    radiusAu = PlanetLanding.surfaceRadiusAuOf(planet),
                )
        }
        // 段 3：卫星。太阳系保留目录名，生成系统沿用母行星的显示名并加卫星序号。
        moonEntries.forEach { (moon, center) ->
            bodies +=
                SkyBodyDatum(
                    label = VirtualDesignation.moonNameOf(system, moon, starDir),
                    centerAu = center,
                    radiusAu = PlanetLanding.surfaceRadiusAuOf(system.id, moon),
                )
        }
        return bodies
    }

    /**
     * 在几何表里按**显示名**查天体。
     *
     * @param bodies [bodiesOf] 产出的表（或它的过滤结果）
     * @param label 显示名（航点 / `systemBodyList()` / 日志同一份）
     * @return 命中的天体；不在表里返回 `null`（调用方据此判「不在本系 / 名字打错」）
     */
    fun find(bodies: List<SkyBodyDatum>, label: String): SkyBodyDatum? =
        bodies.firstOrNull { it.label == label }
}
