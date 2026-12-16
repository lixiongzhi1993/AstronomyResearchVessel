package com.spacetraveler.universe

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * 程序化天球上的**星云**：域扭曲分形噪声 → 密度 → 按发射线色度分层的颜色。
 *
 * ## 需求与来源（2026-12-06 负责人需求 3b）
 *
 * "根据开源项目 BinaryConstruct/skyboxeditor 优化当前的天空背景球生成算法，
 * 为天空背景球添加星云效果"。
 *
 * 参考该项目的是**做法**，不是代码：它把立方体六个面各自烘一张噪声图，
 * 核心是"多频噪声 + 可调色带（palette ramp）"，而不是照片素材。
 * 本项目天球是**赤道等距柱面**（`GalaxySkyTexture`），所以同一套做法改成
 * "球面方向 → 三维噪声"，同时天然避开等距柱面在两极与左右接缝处的硬边
 * （与 `GalaxySkyTexture.fractalNoise` 采三维方向向量是同一条理由）。
 *
 * 许可证：skyboxeditor 只用来对齐思路，未移植任何代码，因此不产生署名义务
 * （`algorithm-provenance.mdc` 第 1 档：公开算法描述 + 自研实现）。
 *
 * ## 颜色从哪来（不手挑）
 *
 * 星云颜色由**谱线**决定，不是选一个好看的粉：
 * [NebulaSpectrum] 已经按 Hα / [O III] / [S II] 的波长与强度积出 CIE 色度。
 * 这里只做三件事：
 *
 * 1. 按一个**低频噪声**把云分成"电离氢区"与"反射星云"两类（真实天空里这两类
 *    在空间上就成片分开：Orion / 天鹅座 X 是成片的 HII 复合体，Pleiades / 女巫头
 *    是反射星云），不是按密度同心分成三段色带；
 * 2. 在 HII 区内部按**激发度**给偏色：最致密的核心混入更多 [O III]（青绿，
 *    M42 的梯形星团就是"粉红外壳 + 青绿核心"），稀薄处几乎纯 Hα（深红 / 粉）；
 * 3. 输出**线性 0–1**，与天图烘焙里 `sample.red/green/blue` 同一口径
 *    （贴图亮度的乘数在烘焙侧统一施加）。
 *
 * ⚠️ 旧实现（2026-12-06 上午）按密度把每朵云染成"外层蓝 → 中层青绿 → 核心粉"三段。
 * 三段色带等于**给每朵云套了一个行星状星云的壳**：行星状星云是 1 角分级的致密天体，
 * 在这个尺度（星云网格每格 0.70°）根本不该成片出现，而真实银河里的 HII 复合体
 * 是"大片粉红 + 少量青绿核心"。三段色带的直接后果是整片天的云都偏青绿、
 * 与"窗外是银河系"对不上。
 *
 * ## 为什么必须确定性
 *
 * 天图会随观察点在盘内的位置**重烘**（径向 0.30 kpc / 纵向 0.40 kpc，
 * 见 `GalaxySkyTextureCache`）。星云如果带随机种子，每次重烘都会换一片天 ——
 * 玩家往窗外看一眼就知道"刚才那片云不见了"。所以种子只由**星系稳定 id** 派生
 * （[seedOf]），同一星系永远是同一片星云；位置变了只改银河带，不改星云。
 *
 * ## 怎么叠、每档画不画
 *
 * 本类只负责"给定方向 + 种子 → 颜色"，不碰位图：叠加与增益在
 * [SkyNebulaOverlay]（母星系档与程序化档共用同一条实现），
 * 剖面之间怎么同步在那里有完整口径。
 */
object SkyNebula {

    /**
     * 星云在贴图上的**峰值强度**（线性，与银河带亮度同量纲）。
     *
     * 0.42：银河带中心约 1.0，星云核心叠加后约 1.4（被烘焙侧夹到 1）。
     * 取更低（0.2）在 1024×512 上几乎看不见；取更高（0.6）会把尘埃带的暗部填平，
     * "盘面有结构"这条信息就丢了。
     */
    const val PEAK_STRENGTH: Float = 0.42f

    /** 密度低于此值视为没有星云（不产生任何颜色），省掉后续计算。 */
    const val DENSITY_FLOOR: Float = 0.02f

    /**
     * 星云的确定性种子：稳定 id → 64 位哈希（FNV-1a）。
     *
     * 不用 `String.hashCode()`：它只有 32 位且常数固定，不同星系撞种子后
     * 会烘出**一模一样**的星云（隔着几 kpc 看到同一条云，一眼假）。
     *
     * @param galaxyId 星系稳定 id
     */
    fun seedOf(galaxyId: String): Long {
        var hash = FNV_OFFSET_BASIS
        for (character in galaxyId) {
            hash = hash xor character.code.toLong()
            hash *= FNV_PRIME
        }
        return hash
    }

    /**
     * 球面方向上的星云密度（0–1）。
     *
     * 两层域扭曲 + 低频团块 + 两级脊状纤维：
     *
     * ```
     * q = p + a₁ · N(p·f₁)                 // 第一层扭曲：把噪声"揉皱"
     * r = q + a₂ · N(q·f₂)                 // 第二层：再揉一次，产生缠绕
     * body   = FBM(r, 5 阶)                // 云团轮廓
     * strand = Ridged(r·k₁, 4 阶)          // 主丝（约 5–7° 宽）
     * thread = Ridged(r·k₂, 3 阶)          // 细丝（约 2–3° 宽）
     * wisps  = strand · (0.35 + 0.65·thread)
     * d = smoothstep(low, high, 0.45·body + 0.55·wisps)
     * ```
     *
     * 脊状项 `1−|2n−1|` 在 n≈0.5 处取 1，等值线是细长曲面，所以得到的是
     * 互相缠绕的纤维而不是一朵朵圆云（分形项本身做不到这件事）。
     *
     * @param x 方向向量 x（单位向量，不是 u/v：避免等距柱面的接缝）
     * @param y 方向向量 y
     * @param z 方向向量 z
     * @param seed [seedOf] 的返回值
     * @return 0–1；`1` = 致密核心
     */
    fun densityAt(x: Float, y: Float, z: Float, seed: Long): Float {
        val blended = blendedField(x, y, z, seed)
        return smoothStep(DENSITY_LOW, DENSITY_HIGH, blended)
    }

    /**
     * 域扭曲分形的**原始场**（未做阈值映射，0–1）。
     *
     * 单独摘出来是为了能给 [DENSITY_LOW] / [DENSITY_HIGH] 标定分位：
     * 这两个数必须按原始场的实际分布取，不能按"噪声大致均匀"去推
     * （2026-12-06 实测：按旧值映射后 52% 的**有天区**被判成"致密核心"，
     * 于是半个天空的云都被 [O III] 染成青绿 —— 正是要避免的那种"每朵云一个行星状壳"）。
     *
     * @param x 方向向量 x（单位向量）
     * @param y 方向向量 y
     * @param z 方向向量 z
     * @param seed 星系种子
     * @return 0–1
     */
    internal fun rawFieldAt(x: Float, y: Float, z: Float, seed: Long): Float = blendedField(x, y, z, seed)

    /** 域扭曲分形 → 混合后的原始场（未做阈值映射）。 */
    private fun blendedField(x: Float, y: Float, z: Float, seed: Long): Float {
        // 第一层扭曲
        val warpFrequency = WARP_FREQUENCY
        val warpScale = WARP_STRENGTH
        val wx = warpScale * (valueNoise(x * warpFrequency, y * warpFrequency, z * warpFrequency, seed + 0x1D1) - 0.5f)
        val wy = warpScale * (valueNoise(x * warpFrequency, y * warpFrequency, z * warpFrequency, seed + 0x2E2) - 0.5f)
        val wz = warpScale * (valueNoise(x * warpFrequency, y * warpFrequency, z * warpFrequency, seed + 0x3F3) - 0.5f)
        val qx = x + wx
        val qy = y + wy
        val qz = z + wz

        // 第二层扭曲：在揉皱后的坐标上再揉一次，产生纤维
        val wx2 = warpScale * (valueNoise(qx * warpFrequency * 2.07f, qy * warpFrequency * 2.07f, qz * warpFrequency * 2.07f, seed + 0x4A4) - 0.5f)
        val wy2 = warpScale * (valueNoise(qx * warpFrequency * 2.07f, qy * warpFrequency * 2.07f, qz * warpFrequency * 2.07f, seed + 0x5B5) - 0.5f)
        val wz2 = warpScale * (valueNoise(qx * warpFrequency * 2.07f, qy * warpFrequency * 2.07f, qz * warpFrequency * 2.07f, seed + 0x6C6) - 0.5f)
        val rx = qx + wx2
        val ry = qy + wy2
        val rz = qz + wz2

        // 团块（体）：低频 FBM 决定"这一片有没有星云"。
        val body = fractal(rx, ry, rz, seed)
        // 絮状（丝）：两级脊状分形。脊状变换 `1−|2n−1|` 的等值线是细长的曲面，
        // 乘上"沿上一阶脊生长"的权重之后就得到互相缠绕的纤维，而不是一朵朵圆云。
        //
        // 2026-12-06（负责人反馈"星云缺失絮状感"）：旧实现只有一档 2.6× 的脊、权重 0.22，
        // 且被 192×96 的网格双线性插值抹平 —— 上屏是大块均匀亮斑。现在：
        // ① 脊分两级（主丝 + 细丝），细丝的幅度乘在主丝上，避免两套丝各飘各的；
        // ② 网格提到 512×256（见 `SkyNebulaOverlay`），足以表达 2–4° 的丝；
        // ③ 团块只占 [BODY_SHARE]，明暗主要由丝决定。
        val strand = ridged(rx * STRAND_FREQUENCY, ry * STRAND_FREQUENCY, rz * STRAND_FREQUENCY, seed + 0x8E8, STRAND_OCTAVES)
        val thread = ridged(rx * THREAD_FREQUENCY, ry * THREAD_FREQUENCY, rz * THREAD_FREQUENCY, seed + 0x9F9, THREAD_OCTAVES)
        val wisps = strand * (THREAD_BASE + (1f - THREAD_BASE) * thread)
        // 让吸收带穿过发光区。独立的低频脊挖出暗巷，强度随细丝减弱，避免平铺黑洞。
        val dust = valueNoise(rx * 5.1f, ry * 5.1f, rz * 5.1f, seed + 0xAA1)
        val lane = 1f - smoothStep(0.012f, 0.105f, kotlin.math.abs(dust - 0.48f))
        return (body * BODY_SHARE + wisps * (1f - BODY_SHARE)) * (1f - 0.19f * lane * (1f - thread))
    }

    /**
     * 脊状分形（ridged multifractal）：`1 − |2n − 1|` 的等值线是细长曲面。
     *
     * 每一阶的幅度按上一阶的脊值衰减（[RIDGE_PERSISTENCE] 越大越"顺着一根丝长"），
     * 这是把 FBM 从"圆云"变成"缠绕纤维"的关键一步。
     *
     * @param x 采样坐标 x（已乘过基础频率前的倍数）
     * @param y 采样坐标 y
     * @param z 采样坐标 z
     * @param seed 种子（各阶各不相同）
     * @param octaves 阶数
     * @return 0–1，`1` = 正好落在脊线上
     */
    private fun ridged(x: Float, y: Float, z: Float, seed: Long, octaves: Int): Float {
        var frequency = BASE_FREQUENCY
        var amplitude = 1f
        var sum = 0f
        var normalization = 0f
        var weight = 1f
        for (octave in 0 until octaves) {
            val noise = valueNoise(x * frequency, y * frequency, z * frequency, seed + octave * 0x51EDL)
            val ridge = 1f - abs(2f * noise - 1f)
            sum += ridge * weight * amplitude
            normalization += amplitude
            weight = (ridge * RIDGE_PERSISTENCE + (1f - RIDGE_PERSISTENCE)).coerceIn(0f, 1f)
            frequency *= LACUNARITY
            amplitude *= GAIN
        }
        return if (normalization > 0f) (sum / normalization).coerceIn(0f, 1f) else 0f
    }

    /**
     * 星云在某个天球方向上的**线性颜色**（0–1 三分量）。
     *
     * ## 两类云（低频噪声决定，不是密度）
     *
     * | 类型 | 判据 | 颜色 | 物理对应 |
     * | --- | --- | --- | --- |
     * | 反射星云 | `typeBias ≥ [REFLECTION_THRESHOLD]` | 12000 K 黑体的散射连续谱（蓝白） | 尘埃散射 O/B 型星光（Pleiades / 女巫头 / NGC 7023） |
     * | 电离氢区 | 其余 | Hα 主导的粉红；核心按激发度混入 [O III] | 电离氢复合辐射（Orion / 天鹅座 X / 船底座） |
     *
     * 两类都再乘**盘面权重**（[SkyNebulaBand]，在 `SkyNebulaOverlay` 侧施加）：
     * 这里只回答"这个方向如果有云，该是什么颜色"。
     *
     * ## 核心为什么偏青绿
     *
     * HII 区的激发度由中心 O 型星给出：靠得越近，[O III] 500.7 nm 越强。
     * 所以在**同一朵云内部**用密度当作"离电离源多远"的代理：`core` 越大，
     * 混入的行星状星云色（[NebulaSpectrum] 按 [O III] 谱线积出的青绿）越多。
     * 混合份额随 [valueNoise] 在 [OIII_CORE_MIN]–[OIII_CORE_MAX] 之间摆 ——
     * 相邻两团不会同一个色，也不会把整片天偏成青绿。
     *
     * @param density [densityAt] 的返回值
     * @param x 方向向量 x（与 [densityAt] 同一次调用传入，类型与偏色要与密度同源）
     * @param y 方向向量 y
     * @param z 方向向量 z
     * @param seed 星系种子
     * @return 三分量线性颜色；密度低于 [DENSITY_FLOOR] 时返回全 0
     */
    fun linearColorAt(density: Float, x: Float, y: Float, z: Float, seed: Long): FloatArray {
        if (density <= DENSITY_FLOOR) return ZERO
        val core = ((density - CORE_START) / (1f - CORE_START)).coerceIn(0f, 1f)
        // 一个低频噪声同时给"激发度"与"反射占比"用：整片天只有几个复合体的走向
        val typeBias = typeBiasAt(x, y, z, seed)
        val intensity = density * density * PEAK_STRENGTH

        // 两类云在空间中连续混合。低频色场跨过阈值时不能产生一条锐利的双色边界。
        val reflectionShare = smoothStep(REFLECTION_THRESHOLD - 0.065f, REFLECTION_THRESHOLD + 0.065f, typeBias)
        val reflection = reflectionColor
        val hii = hiiRegionColor
        val oiii = planetaryColor
        // 稀薄处几乎纯 Hα（深红 / 粉），致密核心按激发度掺 [O III]（青绿）
        val bodyShare = OIII_BODY_MIN + (OIII_BODY_MAX - OIII_BODY_MIN) * typeBias
        val tealShare = (bodyShare + (1f - bodyShare) * core * OIII_CORE_GAIN).coerceIn(0f, 1f)
        // 过渡区由混合谱和散射连续谱共同照亮，经过近白色，避免叠出高饱和蓝紫边。
        val emission = 1f - smoothStep(0f, 0.5f, reflectionShare)
        val scatter = smoothStep(0.5f, 1f, reflectionShare) * REFLECTION_BRIGHTNESS
        val neutral = (1f - emission - scatter / REFLECTION_BRIGHTNESS) * 0.60f
        return floatArrayOf(
            (lerp(hii.first, oiii.first, tealShare) * emission + neutral + reflection.first * scatter) * intensity,
            (lerp(hii.second, oiii.second, tealShare) * emission + neutral + reflection.second * scatter) * intensity,
            (lerp(hii.third, oiii.third, tealShare) * emission + neutral + reflection.third * scatter) * intensity,
        )
    }

    /**
     * 某个天球方向上的"云类型"低频噪声（0–1）：越接近 1 越可能是反射星云。
     *
     * 频率只有 [TYPE_FREQUENCY]（1.1 格/单位）⇒ 一整片天只分成几块**复合体**，相邻云同类型 ——
     * 真实天空里 Orion / 天鹅座 X 是成片的 H II 复合体，Pleiades / 女巫头是成片的反射星云，
     * 不会一朵云一半红一半蓝。
     *
     * 单独摘出来是因为**阈值必须按这个噪声的实际分布标定**（见 [REFLECTION_THRESHOLD]）：
     * 值噪声是 8 个均匀格点的加权平均，分布集中在 0.5 附近，不能拿"均匀分布 ⇒ 阈值 0.8
     * 就是 20%"去推 —— 2026-12-06 实测按 0.80 卡出来的反射云占**有天区的 69%**，
     * 满天的云发蓝，与"银河系的星云以 Hα 粉红为主"相反。
     *
     * @param x 方向向量 x（单位向量）
     * @param y 方向向量 y
     * @param z 方向向量 z
     * @param seed 星系种子
     * @return 0–1
     */
    internal fun typeBiasAt(x: Float, y: Float, z: Float, seed: Long): Float =
        valueNoise(x * TYPE_FREQUENCY, y * TYPE_FREQUENCY, z * TYPE_FREQUENCY, seed + 0x7D7)

    /**
     * 天图烘焙用的一步：`(u, v)` → 星云线性颜色。
     *
     * 等距柱面坐标先转成球面方向再采样，所以两极不会出现"拉伸的条带"。
     *
     * @param u 横向归一化坐标（0–1，0.5 = 银心）
     * @param v 纵向归一化坐标（0–1，0 = 北极）
     * @param seed 星系种子
     */
    fun linearColorAtUv(u: Float, v: Float, seed: Long): FloatArray {
        val longitude = (u - 0.5f) * TWO_PI
        val latitude = (0.5f - v) * PI_F
        val cosLatitude = cos(latitude)
        val x = cosLatitude * cos(longitude)
        val y = cosLatitude * sin(longitude)
        val z = sin(latitude)
        val density = densityAt(x, y, z, seed)
        return linearColorAt(density, x, y, z, seed)
    }

    /** 分形：`FBM_OCTAVES` 阶值噪声，频率按 2.07 递增、幅度减半。 */
    private fun fractal(x: Float, y: Float, z: Float, seed: Long): Float {
        var frequency = BASE_FREQUENCY
        var amplitude = 1f
        var sum = 0f
        var normalization = 0f
        for (octave in 0 until FBM_OCTAVES) {
            sum += valueNoise(x * frequency, y * frequency, z * frequency, seed + octave * 0x9E37L) * amplitude
            normalization += amplitude
            frequency *= LACUNARITY
            amplitude *= GAIN
        }
        return if (normalization > 0f) (sum / normalization).coerceIn(0f, 1f) else 0f
    }

    /** 三维值噪声：格点哈希 + 三线性插值（C¹ 连续的 smoothstep 权重）。 */
    internal fun valueNoise(x: Float, y: Float, z: Float, seed: Long): Float {
        val x0 = floor(x)
        val y0 = floor(y)
        val z0 = floor(z)
        val fx = smoothStepUnit(x - x0)
        val fy = smoothStepUnit(y - y0)
        val fz = smoothStepUnit(z - z0)
        val ix = x0.toInt()
        val iy = y0.toInt()
        val iz = z0.toInt()
        val c000 = lattice(ix, iy, iz, seed)
        val c100 = lattice(ix + 1, iy, iz, seed)
        val c010 = lattice(ix, iy + 1, iz, seed)
        val c110 = lattice(ix + 1, iy + 1, iz, seed)
        val c001 = lattice(ix, iy, iz + 1, seed)
        val c101 = lattice(ix + 1, iy, iz + 1, seed)
        val c011 = lattice(ix, iy + 1, iz + 1, seed)
        val c111 = lattice(ix + 1, iy + 1, iz + 1, seed)
        val bottom = lerp(lerp(c000, c100, fx), lerp(c010, c110, fx), fy)
        val top = lerp(lerp(c001, c101, fx), lerp(c011, c111, fx), fy)
        return lerp(bottom, top, fz)
    }

    /**
     * 格点哈希 → 0–1。
     *
     * 与 `GalaxySkyTexture` 的细节层同一套整数混合（乘 + 异或），但**带种子**：
     * 星云要按星系不同，细节层不需要。
     */
    private fun lattice(x: Int, y: Int, z: Int, seed: Long): Float {
        var hash = x.toLong() * 374761393L + y * 668265263L + z * 2147483647L + seed
        hash = (hash xor (hash ushr 13)) * 1274126177L
        hash = hash xor (hash ushr 16)
        return ((hash and 0xFFFFFFFFL) / 4294967295.0).toFloat()
    }

    /** 线性插值。 */
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** 单位区间 smoothstep。 */
    private fun smoothStepUnit(t: Float): Float = t * t * (3f - 2f * t)

    /** 区间 smoothstep。 */
    private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
        if (edge1 <= edge0) return if (value >= edge1) 1f else 0f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** 域扭曲的基础频率（每单位方向向量的格数）。 */
    private const val WARP_FREQUENCY = 1.7f

    /**
     * 域扭曲强度（单位方向向量）。
     *
     * 0.55：把噪声揉出"云被拉扯"的层次；再大（0.9）会把结构揉成一片均匀的雾，
     * 再小（0.2）则看不出扭曲，退化成普通 FBM。
     */
    private const val WARP_STRENGTH = 0.55f

    /** 分形基础频率：约 2.6 格/单位 → 天球上几个大团。 */
    private const val BASE_FREQUENCY = 2.6f

    /** 分形阶数：5 阶到 1024 宽贴图的像素尺度。 */
    private const val FBM_OCTAVES = 5

    /** 频率递增比（非整数，避免各阶在格点上对齐出现重复花纹）。 */
    private const val LACUNARITY = 2.07f

    /** 幅度衰减：标准 0.5。 */
    private const val GAIN = 0.5f

    /** 团块（低频 FBM）在混合场里的占比：0.45 —— 轮廓仍有"云团"，但明暗主要交给丝。 */
    private const val BODY_SHARE = 0.45f

    /**
     * 主丝的脊状分形频率倍数（乘在 `BASE_FREQUENCY` 之前）。
     *
     * 3.6 ⇒ 基频 9.4 格/单位 ⇒ 一根丝约 5–7° 宽。再细（>6）在 512 网格上会闪，
     * 再粗（<2）又退回"圆云"。
     */
    private const val STRAND_FREQUENCY = 3.6f

    /**
     * 细丝的脊状分形频率倍数。
     *
     * 8.4 ⇒ 基频 21.8 格/单位 ⇒ 约 2–3° 的细纹，正好是 512×256 网格
     * （每格 0.7°）还能表达的最小尺度；再细就只剩插值噪声。
     */
    private const val THREAD_FREQUENCY = 8.4f

    /** 细丝对主丝的调制下限：0.35 ⇒ 主丝最暗处仍有 35% 亮度，不会被细丝切成断点。 */
    private const val THREAD_BASE = 0.35f

    /** 主丝阶数：4 阶（基频 × 2.07³ ≈ 30 格/单位）。 */
    private const val STRAND_OCTAVES = 4

    /** 细丝阶数：3 阶已到 512 网格的采样极限。 */
    private const val THREAD_OCTAVES = 3

    /**
     * 脊状分形的"沿丝生长"权重：0.78。
     *
     * 越接近 1，下一阶只在上一阶的脊线附近有幅度 ⇒ 纤维更长更连贯；
     * 取 1.0 会让丝变得像手绘线条（太干净），0.5 则各阶各自为政、又变成噪点。
     */
    private const val RIDGE_PERSISTENCE = 0.78f

    /**
     * 密度下界：低于它整片为 0（让大片天空保持"干净的深空"）。
     *
     * 0.500 取自 2026-12-06 的**原始场分位实测**（360×180 方向，64800 个方向）：
     * 原始场 p50 ≈ 0.482、p70 ≈ 0.531、p90 ≈ 0.599、p97 ≈ 0.655。
     * 取 p50 作下界 ⇒ **约 35% 的天区**有星云，其余是干净深空
     * （旧实现取 0.550/0.665 的窄窗，覆盖率只剩 11.6%，星云退化成零散亮斑）。
     *
     * ⚠️ 这两个数必须成对调整：窗口越窄，中段越快饱和，
     * 结果就是"每朵云几乎都是核心"（见 [CORE_START] 的实测）。
     */
    private const val DENSITY_LOW = 0.500f

    /**
     * 密度上界：smoothstep 的另一端。
     *
     * 0.720（原始场 p98.5 附近）—— 窗口跨 0.22 是**故意的**：
     * 旧值 0.665（跨 0.115）在云内中段就饱和，`d > 0.72` 覆盖了 **52% 的有天区**，
     * 半个天空的云被 [O III] 染成青绿。拉开到 0.22 之后密度是连续的亮暗梯度。
     */
    private const val DENSITY_HIGH = 0.720f

    /**
     * 密度到"核心"的起点：0.85。
     *
     * 实测（同上，360×180）：`d ≥ 0.85` 占**有天区的 6.5%** —— 与
     * "HII 区里真正被 O 型星强烈激发的核心只有少数几个"相符，
     * 也是 [OIII_CORE_GAIN] 能把核心染青绿而不让整片云变青的上限。
     * 旧值 0.72 配旧的窄窗 ⇒ 核心占 52%，整片天偏青，正是要修的那个现象。
     */
    private const val CORE_START = 0.85f

    /** 类型噪声的频率：比密度低一个量级 → 一整片天只分成几块"复合体"，相邻云同类型。 */
    private const val TYPE_FREQUENCY = 1.1f

    /**
     * 反射星云的占比阈值：0.575 → 约 20% 的**有天区**是反射型。
     *
     * ## 为什么不是"均匀分布 ⇒ 阈值 0.8 = 20%"
     *
     * [typeBiasAt] 是 8 个均匀格点的加权平均（值噪声），分布集中在 0.5 附近：
     * 2026-12-06 在 360×180 方向（64800 个方向，其中 7517 个有云）上实测，
     * 云内 typeBias 的 p70 ≈ 0.542、p80 ≈ 0.575、p85 ≈ 0.593。
     * 旧值 0.80 落在这个分布的**尾巴之外**（云内 p90 ≈ 0.61）——
     * 于是**一朵反射星云都没有**，整片天只剩 Hα 粉与青绿核心，
     * 与"银河系里 Pleiades / 女巫头那类蓝白色尘埃云确实成片存在"不符。
     *
     * ## 为什么是 20% 而不是 50%
     *
     * 反射星云必须**有照亮源**才可见（O/B 型星旁的尘埃），而 H II 区自带电离源；
     * 观测上粉色复合体在广角照片里占绝对多数。20% 是"少但到处都找得到"的比例，
     * 也是本项目最亮那张母星系全景里能看出来的量级。
     */
    private const val REFLECTION_THRESHOLD = 0.575f

    /**
     * 反射星云相对 HII 区的亮度：0.55。
     *
     * 尘埃只把照亮它的一小部分光散射向观察者（反照率约 0.6、散射相函数更小），
     * 观测上反射星云的表面亮度普遍低于同区域的 HII 发射。
     */
    private const val REFLECTION_BRIGHTNESS = 0.55f

    /** HII 区**外层**的 [O III] 份额下限：0（稀薄处几乎纯 Hα，深红）。 */
    private const val OIII_BODY_MIN = 0f

    /** HII 区外层的 [O III] 份额上限：0.18（激发度高的一侧偏紫 / 品红，不是青绿）。 */
    private const val OIII_BODY_MAX = 0.18f

    /**
     * 核心额外掺入 [O III] 的强度：0.55。
     *
     * 1.0 会把最致密的核心直接染成行星状星云的青绿（M42 的照片里核心确实是青绿，
     * 但外围仍是大片粉红）；0.55 让核心明显偏青、外壳保持粉红。
     */
    private const val OIII_CORE_GAIN = 0.55f

    /** FNV-1a 64 位偏移基。 */
    private const val FNV_OFFSET_BASIS = -3750763034362895579L

    /** FNV-1a 64 位质数。 */
    private const val FNV_PRIME = 1099511628211L

    private const val PI_F = 3.1415927f

    private const val TWO_PI = 6.2831855f

    /** 无星云时的常量返回值（避免每像素分配）。 */
    private val ZERO = FloatArray(3)

    /**
     * 三类星云的缓存色度：反射星云 / 行星状（[O III] 青绿）/ 电离氢区（Hα 粉）。
     *
     * 必须在**逐像素循环外**取：`NebulaSpectrum.displayColorOf` 内部是一次
     * `synchronized` + `HashMap` 查询，一张 1024×512 的天图会调 50 万次以上，
     * 每次都要进一次锁没有必要。
     */
    private val reflectionColor by lazy { NebulaSpectrum.displayColorOf(DeepSkyType.REFLECTION_NEBULA) }

    private val planetaryColor by lazy { NebulaSpectrum.displayColorOf(DeepSkyType.PLANETARY_NEBULA) }

    private val hiiRegionColor by lazy { NebulaSpectrum.displayColorOf(DeepSkyType.HII_REGION) }
}
