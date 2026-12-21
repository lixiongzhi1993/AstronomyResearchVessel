package com.spacetraveler.starmap

import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.celestialUnitDirection

/** 观测方向和飞行用距离。系外行星与宿主共用同一行星系入口，不虚构独立的跃迁位置。 */
class SkyPositions private constructor(private val records: Map<String, Position>) {
    class Position(
        val id: String, val name: String, val kind: WarpTargetKind,
        val raHours: Float, val decDegrees: Float, val distanceLy: Double, val estimated: Boolean,
    ) {
        fun target() = WarpTarget(id, name, kind, celestialUnitDirection(raHours, decDegrees), distanceLy,
            parentId = HomeGalaxy.ID.takeIf { kind == WarpTargetKind.PLANETARY_SYSTEM })
        fun world() = ChartDirection.worldFromStageDirection(
            celestialUnitDirection(raHours, decDegrees), distanceLy / StarMapScale.LY_PER_MPC,
        )
    }

    operator fun get(id: String): Position? = records[id.removePrefix(PREFIX)]

    companion object {
        const val PREFIX = "sky:"
        val EMPTY = SkyPositions(emptyMap())

        fun parse(lines: Sequence<String>): SkyPositions {
            val records = HashMap<String, Position>()
            val links = HashMap<String, String>()
            for (line in lines) {
                val row = line.split('\t')
                if (row.size == 2) {
                    links[row[0]] = row[1]
                    continue
                }
                val kind = when (row[1]) {
                    "C" -> WarpTargetKind.GALAXY_CLUSTER
                    "G" -> WarpTargetKind.GALAXY
                    "S" -> WarpTargetKind.PLANETARY_SYSTEM
                    else -> error("Unknown position type")
                }
                records[row[0]] = Position(PREFIX + row[0], row[6], kind, row[2].toFloat(), row[3].toFloat(),
                    row[4].toDouble(), row[5] == "1")
            }
            for ((uid, host) in links) records[uid] = records.getValue(host)
            return SkyPositions(records)
        }
    }
}
