package com.spacetraveler.hud

import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.WarpTarget

/**
 * 舱内 HUD-2 每帧都接收最新目标表，但示意图只使用本系固有轨道和目标的标识、名称与种类。
 * 与 CruiseProjectionCache 一样，行星系按不可变实例判定。仅在场景线程持有最近一份图。
 * 选中和锁定下标仍由宿主逐帧求值，不能从这里向飞控或命中判定回传旧的目标几何。
 */
internal class HudSystemDiagramCache {
    /** 一份快照对应一次构图，目标顺序影响同名条目的匹配。 */
    private class Diagram(val system: PlanetarySystem, targets: List<WarpTarget>) {
        /** 复制引用序列，防止调用方替换同一个列表中的元素时漏掉改名或换表。 */
        private val rows = targets.toList()

        /** 原函数仍是示意图布局及卫星归属的唯一实现。 */
        val bodies = hudSystemBodiesOf(system, rows)

        /** 船位变化可以替换整张目标表。逐项核对所有构图输入，不为每帧生成新的键。 */
        fun matches(current: PlanetarySystem, targets: List<WarpTarget>): Boolean {
            if (current !== system || targets.size != rows.size) return false
            for (index in rows.indices) {
                val old = rows[index]
                val fresh = targets[index]
                if (old !== fresh && (old.id != fresh.id || old.name != fresh.name || old.kind != fresh.kind)) {
                    return false
                }
            }
            return true
        }
    }

    /** 舞台退出时连同轨道和目标表一起释放。 */
    private var last: Diagram? = null

    /** 返回本次输入对应的只读图。首次进入、换星系或更新目标元数据时重新构建。 */
    fun bodies(system: PlanetarySystem, targets: List<WarpTarget>): List<HudDiagramBody> {
        val previous = last
        if (previous != null && previous.matches(system, targets)) return previous.bodies
        return Diagram(system, targets).also { last = it }.bodies
    }

    /** 与 HUD 内容同时清空，防止旧舞台的天体被下一次进入持有。 */
    fun clear() {
        last = null
    }
}
