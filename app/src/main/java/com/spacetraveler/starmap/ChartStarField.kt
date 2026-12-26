package com.spacetraveler.starmap

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 星系尺度上的一颗光点。一颗光点 = 一个行星系。
 *
 * @param index 在星场里的序号，同时是**行星系序号**（[ChartPlanetarySystem.of] 的第二参数）
 * @param offsetMpc 相对宿主星系中心的位置（Mpc，世界坐标，已转到世界方向）
 * @param red 显示用 sRGB 红（0–255）
 * @param green 显示用 sRGB 绿
 * @param blue 显示用 sRGB 蓝
 * @param flux 相对光度（0–1），只用来略微分出点径
 */
class ChartGalaxyStar(
    val index: Int,
    val offsetMpc: ChartVector,
    val red: Int,
    val green: Int,
    val blue: Int,
    val flux: Double,
)

/**
 * 一颗星系的立体星图：盘、核球与亮臂上的光点。
 *
 * ## 与子项目的关系（**必须知道的差异**）
 *
 * 子项目 `GalaxyStarField` 用 `GalaxyGenome(pgc).toParameters()` + `GalaxySampler` 采样，
 * 与它自己的星系模型、天球渲染共用同一份基因串。本轮集成**还没有移植那套采样器**，
 * 这里先用同样输入（PGC）、同样输出契约的**解析模型**顶上：
 * 指数盘 + 两条对数旋臂 + 核球，参数由 PGC 哈希决定。
 *
 * 差异只在"光点摆在哪"，**不影响**：
 * - 光点序号 ↔ 行星系序号的对应（两套都是 `index`）；
 * - 盘半径、法向、颜色这三样在锁定与显示里的用法。
 *
 * 待 `galaxy` 包移植完成后，只替换本文件内部实现，`StarMapLock` / 渲染 / 目标映射一行都不用改。
 * 这条差异登记在 `docs/changes/2026-11-13-star-map-integration.md` 的「未覆盖」里。
 *
 * @param radiusMpc 盘半径（Mpc）。视半径小于它的 1/3 时外盘开始让位给内部恒星
 * @param normal 盘面法向（单位向量，世界坐标）
 * @param stars 全部光点，已转到世界方向
 */
class ChartStarField(
    val radiusMpc: Double,
    val normal: ChartVector,
    val stars: List<ChartGalaxyStar>,
) {

    /** 离给定偏移最近的光点。空星场返回 `null`。 */
    fun nearest(focusOffsetMpc: ChartVector): ChartGalaxyStar? {
        var best: ChartGalaxyStar? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (star in stars) {
            val distance = (star.offsetMpc - focusOffsetMpc).lengthSquared()
            if (distance < bestDistance) {
                bestDistance = distance
                best = star
            }
        }
        return best
    }

    companion object {

        /** 盘面光点数。要能看出旋臂，又要在拖动时投得完（沙盘合并成一个网格，见适配层）。 */
        const val DISK_STAR_COUNT: Int = 4200

        /** 核球与棒上的光点。中心放大后仍有光点，不会空成一个洞。 */
        const val BULGE_STAR_COUNT: Int = 1600

        /** 旋臂上额外的亮星，让臂在光点里仍然可读。 */
        const val BRIGHT_ARM_STAR_COUNT: Int = 700

        /** 1 kpc = 0.001 Mpc。星表的尺度惯用 kpc，这里统一换到 Mpc。 */
        private const val MPC_PER_KPC: Double = 0.001

        /**
         * 最近用过的星场缓存。
         *
         * 6 个：玩家在星图上最多同时在"当前星系 + 刚看过的几个"之间来回，
         * 缓存太大只会把内存从"光点"挪到"没人看的星系"上。
         */
        private val cache = object : LinkedHashMap<Int, ChartStarField>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ChartStarField>?): Boolean =
                size > 6
        }

        /**
         * 头几颗光点的缓存（键 = PGC，值 = 已生成的前缀）。
         *
         * 只给 [headStars] 用：目标表按群取前 8 颗，同一个群会被反复问到（重建索引 / 重新锁定），
         * 缓存能省掉重复采样。6 条与整张星场的缓存同量级。
         */
        private val headCache = object : LinkedHashMap<Int, List<ChartGalaxyStar>>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, List<ChartGalaxyStar>>?): Boolean =
                size > 6
        }

        /**
         * 这颗星系的光点（确定性）。
         *
         * @param pgc 宿主星系的 PGC，同时是参数哈希的种子
         */
        fun of(pgc: Int): ChartStarField = synchronized(cache) {
            cache.getOrPut(pgc) { build(pgc, Int.MAX_VALUE) }
        }

        /**
         * 只取这颗星系的**头几颗**光点（盘面采样的前缀），不建整张星场。
         *
         * ## 为什么需要它（BUG-0111）
         *
         * "星系群 → 中心星系 + 8 个行星系"只用到前几颗光点的**序号与位置**
         * （`ChartUniverse.SYSTEMS_PER_GROUP = 8`），而 [of] 一次要生成 6 500 颗
         * （盘 4 200 + 核球 1 600 + 亮臂 700）。目标表要展开 800 个群：旧实现等于在主线程上
         * 造 **520 万颗光点**，只用得上 6 400 颗，实测越过 5 s 输入派发超时
         * （`am_anr`，见 `docs/bugs/BUG-0111`）。
         *
         * 前缀是**逐位相同**的：盘面循环先跑、序号按加入顺序递增，所以"前 N 颗"就是
         * 整张星场的前 N 项 —— 截断只少跑后面的迭代，不改变随机序列的任何一位。
         *
         * @param pgc 宿主星系的 PGC（与 [of] 同一个种子，前缀因此一致）
         * @param count 要几颗；夹到 `1..`[DISK_STAR_COUNT]（核球 / 亮臂不在前缀里）
         * @return 长度 = `min(count, DISK_STAR_COUNT)` 的光点表
         */
        fun headStars(pgc: Int, count: Int): List<ChartGalaxyStar> = synchronized(cache) {
            val wanted = count.coerceIn(1, DISK_STAR_COUNT)
            val cached = headCache[pgc]
            if (cached != null && cached.size >= wanted) {
                // 长度刚好就是缓存本身：返回同一对象，调用方不必担心每次多一层 subList 视图
                return if (cached.size == wanted) cached else cached.subList(0, wanted)
            }
            val built = build(pgc, wanted).stars
            headCache[pgc] = built
            built
        }

        /** 只走与恒星场一致的随机前缀，避免为读取盘面法线而在帧线程生成整盘恒星。 */
        fun diskOf(pgc: Int): ChartStarField = build(pgc, 0)

        /**
         * 建星场。
         *
         * @param pgc 种子
         * @param starLimit 最多生成多少颗；`Int.MAX_VALUE` = 整张星场。
         *   小于 [DISK_STAR_COUNT] 时只跑盘面循环的前几轮，结果与整张星场的**前缀逐位相同**
         *   （见 [headStars]）
         */
        private fun build(pgc: Int, starLimit: Int): ChartStarField {
            val random = ChartRandom(pgc.toLong() and 0xffffffffL)
            // 盘半径 8–30 kpc：小星系与银河同级的大盘都在这个区间，便于共用同一套视觉预算
            val diskRadiusKpc = 8.0 + random.nextDouble() * 22.0
            val bulgeRatio = 0.12 + random.nextDouble() * 0.10
            val armCount = 2 + (random.nextDouble() * 2.0).toInt()
            // 旋臂张角 12°–20° 是盘星系的常见量级；再大臂会绕成环
            val pitch = Math.toRadians(12.0 + random.nextDouble() * 8.0)
            val armPhase = random.nextDouble() * PI * 2.0

            val tilt = random.nextDouble() * PI
            val spin = random.nextDouble() * PI * 2.0
            val normal = ChartVector(
                sin(tilt) * cos(spin),
                cos(tilt),
                sin(tilt) * sin(spin),
            ).normalized()
            val rawX = ChartVector(-sin(spin), 0.0, cos(spin))
            val axisX = (rawX - normal * rawX.dot(normal)).normalized()
            val axisZ = normal.cross(axisX).normalized()

            val stars = ArrayList<ChartGalaxyStar>(
                minOf(starLimit, DISK_STAR_COUNT + BULGE_STAR_COUNT + BRIGHT_ARM_STAR_COUNT),
            )
            var index = 0

            // 盘：指数面密度。半径用 -scale·ln(u) 采样，外盘不会挤成一圈边
            val scaleKpc = diskRadiusKpc / 3.2
            repeat(minOf(DISK_STAR_COUNT, starLimit)) {
                val u = random.nextDouble().coerceIn(1e-6, 1.0)
                val radius = (-scaleKpc * ln(u)).coerceAtMost(diskRadiusKpc * 1.15)
                val angle = random.nextDouble() * PI * 2.0
                val arm = armStrength(radius, angle, armCount, pitch, armPhase)
                val x = cos(angle) * radius
                val z = sin(angle) * radius
                // 盘厚 3% 半径：正面看是盘，侧看有厚度
                val y = (random.nextDouble() - 0.5) * radius * 0.06
                val young = arm.coerceIn(0.0, 1.0)
                // 旋臂上八成是年轻星，臂间是年老星。不要把两色在 RGB 里线性混合：
                // 蓝白和暖黄的中点是近白，加法材质下又会糊成一团白（BUG-0078）。
                val onArm = young > 0.45 && random.nextDouble() < 0.80
                stars.add(
                    star(
                        index = index++,
                        localKpc = ChartVector(x, y, z),
                        axisX = axisX,
                        normal = normal,
                        axisZ = axisZ,
                        color = if (onArm) YOUNG else OLD,
                        flux = (0.25 + young * 0.55).coerceAtMost(1.0),
                    ),
                )
            }

            // 核球：中心附近的高斯团，压扁到 0.6 倍半径，避免成一个球
            repeat(minOf(BULGE_STAR_COUNT, starLimit - stars.size)) {
                var x: Double
                var y: Double
                var z: Double
                do {
                    x = random.nextGaussian() * diskRadiusKpc * bulgeRatio
                    y = random.nextGaussian() * diskRadiusKpc * bulgeRatio * 0.6
                    z = random.nextGaussian() * diskRadiusKpc * bulgeRatio
                } while (x * x + y * y + z * z > (diskRadiusKpc * 0.35) * (diskRadiusKpc * 0.35))
                stars.add(
                    star(
                        index = index++,
                        localKpc = ChartVector(x, y, z),
                        axisX = axisX,
                        normal = normal,
                        axisZ = axisZ,
                        color = BULGE,
                        flux = 0.55 + random.nextDouble() * 0.45,
                    ),
                )
            }

            // 亮臂：沿对数螺线撒点，让臂即使缩到 40 颗光点也还认得出
            repeat(minOf(BRIGHT_ARM_STAR_COUNT, starLimit - stars.size)) {
                val arm = (random.nextDouble() * armCount).toInt()
                val t = 0.15 + random.nextDouble() * 0.95
                val radius = diskRadiusKpc * t
                val armAngle = arm * PI * 2.0 / armCount + ln(t) / kotlin.math.tan(pitch) + armPhase
                val jitter = (random.nextDouble() - 0.5) * 0.10
                val angle = armAngle + jitter
                val x = cos(angle) * radius
                val z = sin(angle) * radius
                val y = (random.nextDouble() - 0.5) * diskRadiusKpc * 0.02
                // 一成多的红超巨星，避免整条臂读成一块均匀的蓝布（与子项目色板同一用意）。
                val color = if (random.nextDouble() < 0.12) RED_SUPERGIANT else YOUNG
                stars.add(
                    star(
                        index = index++,
                        localKpc = ChartVector(x, y, z),
                        axisX = axisX,
                        normal = normal,
                        axisZ = axisZ,
                        color = color,
                        flux = 0.75 + random.nextDouble() * 0.25,
                    ),
                )
            }

            return ChartStarField(
                radiusMpc = diskRadiusKpc * MPC_PER_KPC,
                normal = normal,
                stars = stars,
            )
        }

        /**
         * 一个盘面位置落在旋臂上的相对强度（0 = 臂间，1 = 臂心）。
         *
         * 对数螺线上"半径 r 处的臂角"是 `θ(r) = ln(r) / tan(pitch)`。
         * 光点的角距 `φ − θ(r)` 折到相邻两条臂的间隔里，离臂心越远越暗。
         *
         * @param radiusKpc 到盘心半径（kpc）。与 `ln` 的相位有关，单位只影响整条臂的相位偏移
         * @param angle 光点的方位角（弧度）
         * @param armCount 旋臂条数
         * @param pitch 旋臂张角（弧度）
         * @param phase 整条臂的相位（弧度）
         */
        private fun armStrength(
            radiusKpc: Double,
            angle: Double,
            armCount: Int,
            pitch: Double,
            phase: Double,
        ): Double {
            if (radiusKpc <= 1e-6) return 1.0
            val step = PI * 2.0 / armCount
            val armAngle = ln(radiusKpc) / kotlin.math.tan(pitch) + phase
            val delta = (angle - armAngle).absoluteModulo(step)
            val distanceToArm = minOf(delta, step - delta)
            // 0.25 rad 的衰减宽度比真实盘星系宽：6500 颗光点里要能看出连续的臂
            return (1.0 - distanceToArm / 0.25).coerceIn(0.0, 1.0)
        }

        private fun Double.absoluteModulo(modulus: Double): Double {
            val remainder = this % modulus
            return if (remainder < 0.0) remainder + modulus else remainder
        }

        /**
         * 盘内局部坐标（kpc）→ 世界偏移（Mpc）。
         *
         * @param localKpc 盘面内坐标（kpc），Y 是盘法向
         */
        private fun star(
            index: Int,
            localKpc: ChartVector,
            axisX: ChartVector,
            normal: ChartVector,
            axisZ: ChartVector,
            color: IntArray,
            flux: Double,
        ): ChartGalaxyStar {
            val offset = axisX * (localKpc.x * MPC_PER_KPC) +
                normal * (localKpc.y * MPC_PER_KPC) +
                axisZ * (localKpc.z * MPC_PER_KPC)
            return ChartGalaxyStar(index, offset, color[0], color[1], color[2], flux)
        }

        /**
         * 旋臂年轻星，sRGB。与子项目 `GalaxyPalette.youngArm`（128, 172, 255）同一组。
         * 最低/最高通道 = 0.50，蓝白还分得开。
         */
        private val YOUNG = intArrayOf(128, 172, 255)

        /**
         * 盘面年老星，sRGB。
         *
         * 子项目 `oldDisk` 是 (255, 236, 208)，色度比 0.82，在暗底 alpha 混合下仍能看出暖意，
         * 送进加法材质就和白没区别。这里把蓝通道收到 120，色度比 0.47，仍是暖黄。
         */
        private val OLD = intArrayOf(255, 214, 120)

        /**
         * 核球，sRGB。子项目 `bulge`（255, 198, 140），色度比 0.55，比盘面更橙。
         */
        private val BULGE = intArrayOf(255, 198, 140)

        /**
         * 旋臂上的少数红超巨星，sRGB。子项目 `redSupergiant` 再收一点蓝，色度比 0.28。
         */
        private val RED_SUPERGIANT = intArrayOf(255, 140, 72)
    }
}

/**
 * 星图用的确定性伪随机（SplitMix64）。
 *
 * 不用 `kotlin.random.Random`：它的算法由标准库保证，但**不保证跨版本**
 * （JDK 与 Android 各自实现过），而星场必须"同一个 PGC 永远同一批光点"。
 * 这里就是 SplitMix64 的移位与乘法，跨平台一致。
 *
 * @param seed 初始种子（PGC）
 */
internal class ChartRandom(seed: Long) {

    private var state: Long = seed

    /** 下一个 64 位值。 */
    fun nextLong(): Long {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    /** 下一个 [0, 1) 的双精度值。 */
    fun nextDouble(): Double = (nextLong() ushr 11) * (1.0 / (1L shl 53))

    /** 标准正态（Box–Muller）。核球采样用。 */
    fun nextGaussian(): Double {
        val u1 = nextDouble().coerceAtLeast(1e-12)
        val u2 = nextDouble()
        return sqrt(-2.0 * ln(u1)) * cos(PI * 2.0 * u2)
    }
}
