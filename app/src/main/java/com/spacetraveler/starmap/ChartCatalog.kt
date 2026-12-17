package com.spacetraveler.starmap

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Cosmicflows-4 里的一个星系群。
 *
 * 位置由**表上的光度距离 + 超星系经纬度**算出，不用 SGX/SGY/SGZ 三列：
 * 那三列的单位是视向速度（km/s），不是距离。把速度当距离会把宇宙压成一张壳。
 *
 * @param pgc 群内主星系的 PGC（表列 1PGC），同时是这一群在星图里的稳定 id
 * @param memberCount 群内星系数（表列 Ngal），只用来定光点亮度与结构权重
 * @param positionMpc 相对银河系的位置（Mpc，超星系直角坐标）
 */
data class GalaxyGroupRecord(
    val pgc: Int,
    val memberCount: Int,
    val positionMpc: ChartVector,
)

/**
 * 唯一一张宇宙星图用的星系群表。
 *
 * 来源：Tully, Kourkchi, Courtois 等 2023, ApJ 944, 94（DOI 10.3847/1538-4357/ac94d8），
 * VizieR `J/ApJ/944/94/groups`，随仓库携带的副本见 `app/src/main/assets/starmap/cosmicflows4-groups.tsv`。
 * **没有 seed**：读进来就是这一份，任何设备、任何启动顺序都得到同一个宇宙。
 *
 * 连线是**显示用**的近邻连接（间距上限 [LINK_SEPARATION_MPC]），不是 Tempel 纤维表。
 *
 * @param groups 有可用距离的星系群，顺序与文件一致
 * @param linkFrom 连线起点下标，与 [linkTo] 等长
 * @param linkTo 连线终点下标
 */
class ChartCatalog(
    val groups: List<GalaxyGroupRecord>,
    val linkFrom: IntArray,
    val linkTo: IntArray,
    val positions: SkyPositions = SkyPositions.EMPTY,
) {

    /** 最远一群到银河系的距离（Mpc）。用来核对"模型边界是否真的包住全部星系"。 */
    val maxDistanceMpc: Double = groups.maxOfOrNull { it.positionMpc.length() } ?: 0.0

    /** 数字前缀与层级名称查询只取最近几条，按距离排序的索引在首次搜索时生成。 */
    internal val nearestGroups by lazy {
        groups.sortedWith(compareBy<GalaxyGroupRecord>({ it.positionMpc.lengthSquared() }, { it.pgc.toString() }))
    }

    /** PGC → 群。锁定与"定位飞船"都要从 id 反查位置。 */
    private val byPgc: Map<Int, GalaxyGroupRecord> by lazy {
        groups.associateBy { it.pgc }
    }

    /**
     * 按 PGC 取群。
     *
     * @param pgc 主星系 PGC
     * @return 对应的群；星表里没有时返回 `null`
     */
    fun groupOf(pgc: Int): GalaxyGroupRecord? = byPgc[pgc]

    companion object {

        /** 近邻连线的最长间距（Mpc）。只连最近的一条：再多会把空洞涂满。 */
        const val LINK_SEPARATION_MPC: Double = 11.0

        /** 每个群主动连出的条数。 */
        const val LINKS_PER_GROUP: Int = 1

        /**
         * 解析 VizieR 导出的 TSV。
         *
         * 跳过 `#` 注释、单位行与横线。距离优先用 `Dist`（Mpc，第 5 列）；
         * 缺失时用距离模数 `DMav`：`d = 10^((DM − 25) / 5)`。
         * 两者都没有的行整行丢弃 —— 没有距离的群不能当跃迁目标（倒计时算不出来）。
         *
         * @param text 表内容（制表符分隔）
         * @throws IllegalArgumentException 表里没有任何可用距离行（说明文件放错或格式变了）
         */
        fun parse(text: String, positions: SkyPositions = SkyPositions.EMPTY): ChartCatalog {
            val groups = ArrayList<GalaxyGroupRecord>(40_000)
            for (raw in text.lineSequence()) {
                if (raw.isEmpty() || raw[0] == '#') continue
                val columns = raw.split('\t')
                if (columns.size < 5) continue
                val pgc = columns[0].trim().toIntOrNull() ?: continue
                val members = columns[1].trim().toIntOrNull() ?: 0
                val sglDeg = columns[2].trim().toDoubleOrNull() ?: continue
                val sgbDeg = columns[3].trim().toDoubleOrNull() ?: continue
                val listedDistance = columns[4].trim().toDoubleOrNull() ?: 0.0
                val modulus = columns.getOrNull(5)?.trim()?.toDoubleOrNull() ?: 0.0
                val distanceMpc = when {
                    listedDistance > 0.05 -> listedDistance
                    modulus > 20.0 -> 10.0.pow((modulus - 25.0) / 5.0)
                    else -> continue
                }
                groups.add(
                    GalaxyGroupRecord(
                        pgc = pgc,
                        memberCount = members,
                        positionMpc = supergalacticPosition(sglDeg, sgbDeg, distanceMpc),
                    ),
                )
            }
            require(groups.isNotEmpty()) { "星系群表里没有可用的距离行" }
            val (from, to) = linkNearest(groups.map { it.positionMpc }, LINK_SEPARATION_MPC, LINKS_PER_GROUP)
            return ChartCatalog(groups, from, to, positions)
        }

        /**
         * 超星系经纬度 + 距离 → 星图坐标（Mpc）。
         *
         * SGX = d cos(b) cos(l)，SGY = d cos(b) sin(l)，SGZ = d sin(b)。
         * 星图把 SGZ 放在 Y 轴（超星系北朝上），Z 取 −SGY，
         * 这样 X×Y=Z 与银道直角坐标同为右手系，微波背景壳才不会与星系位置互为镜像。
         *
         * @param longitudeDeg 超星系经度（度）
         * @param latitudeDeg 超星系纬度（度）
         * @param distanceMpc 距离（Mpc）
         */
        fun supergalacticPosition(
            longitudeDeg: Double,
            latitudeDeg: Double,
            distanceMpc: Double,
        ): ChartVector {
            val longitude = Math.toRadians(longitudeDeg)
            val latitude = Math.toRadians(latitudeDeg)
            val planar = distanceMpc * cos(latitude)
            return ChartVector(
                planar * cos(longitude),
                distanceMpc * sin(latitude),
                -planar * sin(longitude),
            )
        }

        /**
         * 每个点连最近的若干邻居，间距不超过 [separationMpc]。
         *
         * 下标较小的一端负责记录，所以每条线只出现一次。
         * 格子边长等于间距上限，查 27 个相邻格就够，不做两两比较（38k² 会卡死）。
         *
         * @param positions 全部位置（Mpc）
         * @param separationMpc 连线最长间距（Mpc）
         * @param maxPerPoint 每个点最多连出几条
         * @return 起点下标数组与终点下标数组，等长
         */
        fun linkNearest(
            positions: List<ChartVector>,
            separationMpc: Double,
            maxPerPoint: Int,
        ): Pair<IntArray, IntArray> {
            val cell = separationMpc
            val buckets = HashMap<Long, MutableList<Int>>(positions.size * 2)
            val cellX = IntArray(positions.size)
            val cellY = IntArray(positions.size)
            val cellZ = IntArray(positions.size)
            for (index in positions.indices) {
                val point = positions[index]
                val ix = floor(point.x / cell).toInt()
                val iy = floor(point.y / cell).toInt()
                val iz = floor(point.z / cell).toInt()
                cellX[index] = ix
                cellY[index] = iy
                cellZ[index] = iz
                buckets.getOrPut(packCell(ix, iy, iz)) { ArrayList(4) }.add(index)
            }
            val from = ArrayList<Int>(positions.size)
            val to = ArrayList<Int>(positions.size)
            val limit2 = separationMpc * separationMpc
            // 0.15 Mpc 以内视为同一个对象：表里有同一群被列两次的行，连成线会成一个黑点
            val sameObject2 = 0.15 * 0.15
            for (index in positions.indices) {
                val origin = positions[index]
                var first = -1
                var firstDistance = limit2
                var second = -1
                var secondDistance = limit2
                var third = -1
                var thirdDistance = limit2
                val ix = cellX[index]
                val iy = cellY[index]
                val iz = cellZ[index]
                for (dx in -1..1) {
                    for (dy in -1..1) {
                        for (dz in -1..1) {
                            val bucket = buckets[packCell(ix + dx, iy + dy, iz + dz)] ?: continue
                            for (other in bucket) {
                                if (other <= index) continue
                                val neighbor = positions[other]
                                val ox = origin.x - neighbor.x
                                val oy = origin.y - neighbor.y
                                val oz = origin.z - neighbor.z
                                val distance2 = ox * ox + oy * oy + oz * oz
                                if (distance2 <= sameObject2 || distance2 >= limit2) continue
                                if (distance2 < firstDistance) {
                                    third = second
                                    thirdDistance = secondDistance
                                    second = first
                                    secondDistance = firstDistance
                                    first = other
                                    firstDistance = distance2
                                } else if (distance2 < secondDistance) {
                                    third = second
                                    thirdDistance = secondDistance
                                    second = other
                                    secondDistance = distance2
                                } else if (distance2 < thirdDistance) {
                                    third = other
                                    thirdDistance = distance2
                                }
                            }
                        }
                    }
                }
                if (first >= 0) {
                    from.add(index)
                    to.add(first)
                }
                if (maxPerPoint > 1 && second >= 0) {
                    from.add(index)
                    to.add(second)
                }
                if (maxPerPoint > 2 && third >= 0) {
                    from.add(index)
                    to.add(third)
                }
            }
            return from.toIntArray() to to.toIntArray()
        }

        /** 三个格子坐标压成一个桶键。范围只到 ±几百格，乘法哈希够用。 */
        private fun packCell(ix: Int, iy: Int, iz: Int): Long =
            ix.toLong() * 73856093L xor iy.toLong() * 19349663L xor iz.toLong() * 83492791L
    }
}
