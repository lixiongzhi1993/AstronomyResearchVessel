package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.MutableVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.PlanetSurfaceKind
import kotlin.math.sqrt

/**
 * T2 曲壳带的**岩质 / 冰质天体**着色器：把一个命中点变成"那里长什么样"。
 *
 * ## 与 T1（`SphereProxy`）的关系
 *
 * 同一个高度场、同一套 `SurfaceColorizer`、同一个光照约定 —— 换的只是**采样密度**。
 * T1 的顶点间距约 4.3°，采不到山脉层（0.18° 的特征），所以只能取大陆层；
 * T2 的纹素地距可以小到几十米，这时才把山脉与山脊层放回来。
 *
 * ## 近景细节 / 天空（2026-11-03 起走开源移植，禁止自研替代）
 *
 * | 能力 | 实现 | 来源 |
 * | --- | --- | --- |
 * | 近景 albedo | [NearSurfaceDetail] | FastNoiseLite MIT（ADR-0002） |
 * | 天空 + 太阳盘 + 云 | [AtmosphericSky] | Nishita 相位 + opengl_sky MIT |
 *
 * @param body 天体尺度（半径 / 大气 / 种子）
 * @param field 高度场（高度与法线的唯一来源）
 * @param toBodyX 投影坐标 → 天体坐标的行向量（投影坐标 = **天球坐标**）
 * @param toBodyY 同上，天体 Y
 * @param toBodyZ 同上，天体 Z
 * @param sunDirectionBody 指向主星的方向（天体坐标系，单位）
 * @param centerDirectionUnit 眼睛 → 天体中心的单位方向（**天球坐标**）
 * @param eyeDistanceM 眼睛到天体中心的距离（米）
 * @param sphereRadiusM 光栅器**实际求交的球面半径**（米，默认 = 平均球面）。
 *   盆地 / 海沟里眼会落在平均球面以下：那时必须传"平均球面 + 脚下接触面高度"，
 *   否则光栅器判成"眼在天体内"整幅跳过（2026-11-26 火星盆地实测：覆盖 0%）。
 *   只影响**几何**（求交 / 地平线 / 纹素地距），高度场的采样与色板仍按 [body]。
 */
class TerrainSurfacePainter(
    private val body: BodyScale,
    private val field: TerrainHeightField,
    private val toBodyX: DoubleVec3,
    private val toBodyY: DoubleVec3,
    private val toBodyZ: DoubleVec3,
    private val sunDirectionBody: DoubleVec3,
    override val centerDirectionUnit: DoubleVec3,
    override val eyeDistanceM: Double,
    /**
     * 云走体积步进还是四层球壳兜底（`gpu-dual-path.mdc` 两版）。
     *
     * 默认 `true`：CPU 光栅是**近距**的那条路（足迹 < 64 m 时 GPU 窗面被关掉），
     * 也是云的厚度最看得出来的距离段。`false` 只作 CPU 预算不够时的降级 ——
     * 两层实现读同一个 `CloudField`，换回来时云的形状不跳，只是少了上下沿与自阴影。
     */
    private val useVolumeMarch: Boolean = true,
    private val sphereRadiusM: Double = body.radiusM,
) : SurfaceViewPainter {

    /** 半径取**求交球面**：平均球面在盆地里会高于眼睛（见构造参数注释）。 */
    override val radiusM: Double get() = sphereRadiusM

    /** 细节法线的复用容器（逐纹素复用；本类只被光栅循环在单线程里调用）。 */
    private val normalScratch = MutableVec3()

    /** 体积云步进的复用容器（同上：每帧上万个纹素，不能在循环里新建）。 */
    private val cloudScratch = GpuCloudMarch.Scratch()
    /** 底色的复用容器（同上）。 */
    private val biomeScratch = MutableLinearRgb()

    /** 波法线的复用容器（逐纹素复用；长度 3，写入单位法线）。 */
    private val waterNormal = DoubleArray(3)

    /**
     * FastNoiseLite 近景细节（按天体种子建一次；热循环里只调 [NearSurfaceDetail.albedoMultiplier]）。
     */
    private val nearDetail = NearSurfaceDetail(body.seed)

    /**
     * 该天体的外观配方（色板 / 海平面的唯一来源；构造一次，热循环只读）。
     *
     * 海平面会被高度场的**途径覆盖值**改写（[TerrainHeightField.seaLevel01Override]）：
     * 程序化途径把海平面放在 `PlanetAppearance.seaLevel`（0.46，调出来的海陆比），
     * 而真实 DEM 途径的零高程就是海平面，必须落在 0.5 —— 否则撒哈拉会被判成海洋
     * （2026-11-20 加 DEM 途径时发现的量纲错位，见 `TerrainRelief` 类注释）。
     */
    private val appearance =
        PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body).let { preset ->
            val override = field.seaLevel01Override
            if (override == null) preset else preset.copy(seaLevel = override)
        }

    /**
     * 这颗天体自己的大气剖面（`P2-B6`）：标高 / 光学厚度 / 云量按天体取，
     * 不是全局一份地球值。构造一次，热循环只读。
     */
    private val atmosphere = AtmosphereProfile.of(body)

    /**
     * 本带视距：眼到**地平线**的距离（米），远景雾化的唯一尺度。
     *
     * 为什么不用"窗跨"或"纹素地距"：这两者随高度连续变化，做分母会让雾的浓淡随
     * 视角漂移（同一片海在窗心与窗边雾不一样浓）。地平线距离只随**眼高**变，
     * 一帧之内是常量，雾就只跟"看得多远"有关。
     *
     * 眼高 = `eyeDistanceM − sphereRadiusM`：贴地时约 8 km，223 km 轨道上约 1 690 km。
     */
    private val horizonDistanceM: Double =
        DistanceHaze.horizonDistanceM(sphereRadiusM, eyeDistanceM - sphereRadiusM)

    /**
     * 云的合成器（一颗天体一个，构造一次）。
     *
     * T2 的 CPU 光栅（真机在 240 km 以下走这条路）以前**完全没有云** —— 云只在
     * GLSL 窗面里画，而窗面在这个高度已被足迹门槛挡掉。现在两条路读同一个云场。
     *
     * 高度表取**该天体自己的云壳**（`CloudDeck.of(atmosphere)`）：火星 15–25 km、
     * 2 g 温带行星 1.0–6.5 km，不再是地球的 2–13 km。
     */
    private val deck = CloudDeck.of(atmosphere)

    /** 云场采样器（与高度表同源，四条路径共用）。 */
    private val clouds = CloudField.Sampler(body.seed, deck)

    /**
     * 白昼天空色（按气候档），云与地面雾共用同一个值。
     *
     * 先按该天体的**云量**做阴天压暗 / 去饱和（[SkyOptics.applyOvercast]）：阴天的天更灰、
     * 地面雾也跟着暗，与 T3 穹顶走同一个函数 —— 换带时"天有多灰"不会跳。
     */
    private val daySky =
        SkyOptics.applyOvercast(
            GroundSkyPalette.daySkyOf(body.climate),
            SkyOptics.overcastOf(atmosphere.cloudCoverage01),
        )

    /**
     * 眼离**海平面**的高度（米）：天空密度按它衰减（60 km ⇒ 抬头是黑的）。
     *
     * 用 `eyeDistanceM − radiusM`，不加地形高度：地形起伏在 6 km 量级，
     * 相对 8–16 km 的标高是次要项，而它改动会让"贴地 5 m"与"按键读数 5 m"对不上。
     */
    private val eyeAltitudeM: Double get() = (eyeDistanceM - body.radiusM).coerceAtLeast(0.0)

    /** 眼睛在天体坐标系下的位置（米）。云壳求交要用；`centerDirectionUnit` 是"眼 → 天心"。 */
    private val eyeBodyX: Double =
        -(centerDirectionUnit.x * toBodyX.x + centerDirectionUnit.y * toBodyX.y + centerDirectionUnit.z * toBodyX.z) *
            eyeDistanceM
    private val eyeBodyY: Double =
        -(centerDirectionUnit.x * toBodyY.x + centerDirectionUnit.y * toBodyY.y + centerDirectionUnit.z * toBodyY.z) *
            eyeDistanceM
    private val eyeBodyZ: Double =
        -(centerDirectionUnit.x * toBodyZ.x + centerDirectionUnit.y * toBodyZ.y + centerDirectionUnit.z * toBodyZ.z) *
            eyeDistanceM

    override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) {
        val dx = sample.normalX * toBodyX.x + sample.normalY * toBodyX.y + sample.normalZ * toBodyX.z
        val dy = sample.normalX * toBodyY.x + sample.normalY * toBodyY.y + sample.normalZ * toBodyY.z
        val dz = sample.normalX * toBodyZ.x + sample.normalY * toBodyZ.y + sample.normalZ * toBodyZ.z
        val heightM = field.heightForTexelM(dx, dy, dz, sample.texelGroundM)
        val detailWeight = field.detailWeightForTexel(sample.texelGroundM)
        var normalX = dx
        var normalY = dy
        var normalZ = dz
        if (detailWeight >= NORMAL_DETAIL_MIN_WEIGHT) {
            field.normalAtInto(dx, dy, dz, body.radiusM, normalScratch, sample.texelGroundM)
            val fraction = detailWeight.coerceIn(0.0, 1.0)
            val mixedX = dx + (normalScratch.x - dx) * fraction
            val mixedY = dy + (normalScratch.y - dy) * fraction
            val mixedZ = dz + (normalScratch.z - dz) * fraction
            val mixedLength = sqrt(mixedX * mixedX + mixedY * mixedY + mixedZ * mixedZ)
            if (mixedLength < NORMAL_ZERO_LENGTH_EPSILON) {
                normalX = 0.0
                normalY = 0.0
                normalZ = 0.0
            } else {
                normalX = mixedX / mixedLength
                normalY = mixedY / mixedLength
                normalZ = mixedZ / mixedLength
            }
        }
        // 底色：途径有真实反照率就用它（地球 DEM 途径 → `albedo_4096.png`），
        // 否则退回程序化色板。海平面覆盖只对色板有意义，反照率里海洋本来就是暗蓝。
        val usesRealAlbedo =
            baseColorInto(dx, dy, dz, heightM, sample.texelGroundM, biomeScratch)
        // FastNoiseLite 域扭曲 ridged：只改颜色，不动高度（碰撞/地平线仍只看高度场）。
        // 真实反照率是 10 km/纹素的大尺度色，米级起伏只能靠这一层补齐。
        val texture =
            nearDetail.albedoMultiplier(
                directionX = dx,
                directionY = dy,
                directionZ = dz,
                radiusM = body.radiusM,
                texelGroundM = sample.texelGroundM,
            )
        // 真实反照率下的海面不乘微观纹理：`albedoMultiplier` 是 ridged 噪声（山脊状明暗），
        // 叠在镜面般的洋面上会变成一片"藻斑"。程序化色板的海洋本来就带自己的色带，照旧保留。
        val applyTexture = !usesRealAlbedo || heightM >= 0.0
        if (applyTexture) {
            biomeScratch.red = (biomeScratch.red * texture).coerceIn(0f, 1f)
            biomeScratch.green = (biomeScratch.green * texture).coerceIn(0f, 1f)
            biomeScratch.blue = (biomeScratch.blue * texture).coerceIn(0f, 1f)
        }
        // 这一格是海面吗？判据与色板同一处（`heightRatio` 对海平面），程序化与 DEM 两条途径
        // 都成立 —— 两条途径的海平面差异已经写进 `appearance.seaLevel`（见 `appearance` 注释）。
        //
        // 判海必须同时满足两条，二者缺一都会把干天体画成海：
        //
        // ① [TerrainHeightField.hasLiquidWater]（来自 `BodyScale.climate`）—— 这颗星到底有没有
        //    液态水。它与 T3 片元的 `hasLiquidWater` 端口同源，是 BUG-0142（火星整片走水面分支）
        //    与 BUG-0151（撒哈拉被细节噪声压到基准面以下）共同的判据。
        // ② `seaLevel > 0` —— 海平面本身要真的在海面以上。火星档用 `seaLevel = 0` 表示"没有液态水"
        //    （见 `PlanetAppearance.seaLevel` 注释），此时盆地里的 `heightRatio` 会是负值，
        //    只靠 ① 挡住了，但 ② 是一条独立的、不看气候档的护栏。
        // ③ 海区必须与**色板**同一处判：色板用 `heightRatio < seaLevel` 画洋面，
        //    用 `heightM < 0` 判海会让"色板说是水、着色器说是地"的窄带出现在每条海岸线上。
        val heightRatio = heightM / field.amplitudeM
        if (WaterShading.isSea(heightRatio, appearance.seaLevel, field.hasLiquidWater)) {
            shadeWaterInto(
                out = out,
                normalX = normalX,
                normalY = normalY,
                normalZ = normalZ,
                hitX = dx,
                hitY = dy,
                hitZ = dz,
                heightRatio = heightRatio,
                texelGroundM = sample.texelGroundM,
                texture = texture,
                distanceM = sample.distanceM,
            )
        } else {
            SurfaceColorizer.shadeInto(
                biome = biomeScratch,
                normalX = normalX,
                normalY = normalY,
                normalZ = normalZ,
                sunX = sunDirectionBody.x,
                sunY = sunDirectionBody.y,
                sunZ = sunDirectionBody.z,
                // 远景雾化：距离取这条射线的真实交点到眼距离，视距取地平线距离。
                // 以前这两个值恒为 `0.0`（= 不吃雾），T2 的远处地表因此一直是"贴纸"感；
                // 现在与 T3 / 水面走同一条 `AerialPerspective` 曲线。
                distanceM = sample.distanceM,
                viewDistanceM = horizonDistanceM,
                hasAtmosphere = body.hasAtmosphere,
                out = out,
                // 雾的饱和色必须与穹顶 / T3 着色器同一个值，否则带间切换时地面和天空对不上
                daySky = daySky,
                // 天顶 = 该纹素的径向方向（`d*`）；法线是坡面法线，两者不能混用：
                // 用坡面法线算昼夜，背阴坡会在正午被判成夜面，缩略图里出现"整片山坡发黑"。
                upX = dx,
                upY = dy,
                upZ = dz,
            )
        }
        // 云：与 GLSL 窗面同一套云场（`CloudField`），走**体积步进**（`GpuCloudMarch`）。
        // 无大气 / 云量 0 时直接返回，不付采样。
        //
        // 为什么这里也要步进而不是继续用四层壳：CPU 光栅是**近距离**（足迹 < 64 m）的那条路，
        // 恰好是"云的厚度最看得出来"的距离段。球壳版在这一段只能给出四张薄片，
        // 换到体积版之后 CPU / GPU 两条路的云是同一个积分器（只是步数不同）。
        if (body.hasAtmosphere && !useVolumeMarch) {
            // 降级路径：四层球壳合成（更省 CPU，但没有厚度与自阴影）。
            clouds.compositeInto(
                baseRed = out.red,
                baseGreen = out.green,
                baseBlue = out.blue,
                surfaceDirX = dx,
                surfaceDirY = dy,
                surfaceDirZ = dz,
                eyeBodyX = eyeBodyX,
                eyeBodyY = eyeBodyY,
                eyeBodyZ = eyeBodyZ,
                radiusM = body.radiusM,
                footprintM = sample.texelGroundM,
                coverage = appearance.cloudCoverage,
                sunDirX = sunDirectionBody.x,
                sunDirY = sunDirectionBody.y,
                sunDirZ = sunDirectionBody.z,
                hazeRed = daySky.red.toDouble(),
                hazeGreen = daySky.green.toDouble(),
                hazeBlue = daySky.blue.toDouble(),
                out = out,
            )
        } else if (body.hasAtmosphere) {
            var rayX = dx * body.radiusM - eyeBodyX
            var rayY = dy * body.radiusM - eyeBodyY
            var rayZ = dz * body.radiusM - eyeBodyZ
            val rayLength = sqrt(rayX * rayX + rayY * rayY + rayZ * rayZ)
            if (rayLength > 0.0) {
                rayX /= rayLength
                rayY /= rayLength
                rayZ /= rayLength
                GpuCloudMarch.compositeVolumeInto(
                    sampler = clouds,
                    baseRed = out.red,
                    baseGreen = out.green,
                    baseBlue = out.blue,
                    surfaceDirX = dx,
                    surfaceDirY = dy,
                    surfaceDirZ = dz,
                    camBodyX = eyeBodyX,
                    camBodyY = eyeBodyY,
                    camBodyZ = eyeBodyZ,
                    rayBodyX = rayX,
                    rayBodyY = rayY,
                    rayBodyZ = rayZ,
                    radiusM = body.radiusM,
                    footprintM = sample.texelGroundM,
                    coverage = appearance.cloudCoverage,
                    sunDirX = sunDirectionBody.x,
                    sunDirY = sunDirectionBody.y,
                    sunDirZ = sunDirectionBody.z,
                    hazeRed = daySky.red.toDouble(),
                    hazeGreen = daySky.green.toDouble(),
                    hazeBlue = daySky.blue.toDouble(),
                    steps = GpuCloudMarch.STEPS_CPU,
                    lightSteps = GpuCloudMarch.LIGHT_STEPS_CPU,
                    scratch = cloudScratch,
                    out = out,
                )
            }
        }
    }

    /**
     * 水面着色（菲涅尔 / 波法线 / 深度吸收 / 碎光 / 泡沫）。
     *
     * 公式与 `planetSurface.glsl` 的 `psShadeWater` 同源，逐项对照见 [WaterShading] 的类注释。
     * 在 CPU 光栅这条路上，海面以前是"深蓝的陆地"（只有 Lambert + 天光），掠射角看过去完全
     * 不反天，读成一块平板；这个函数把那条 GLSL 的数学补回来，两条路才给出同一个海面。
     *
     * ## 天光取哪一份
     *
     * 反射的天空用**地平线方向**取 [daySky]（这样海天交界处不会出现"水里一种蓝、天里另一种蓝"
     * 的硬边），天顶方向按 [SKY_ZENITH_SCALE] 压暗 —— 正对水面时反射的是偏深的天顶。
     * 单一标量是简化：GLSL 那侧两个常量各自带不同色偏（天顶更蓝），要做到逐位一致得把
     * 两份天空常量搬过来，而 CPU 侧的 [daySky] 本来就按天体气候档变，照搬常量反而会与天空脱钩。
     *
     * @param out 写入结果
     * @param normalX/Y/Z 坡面法线（水面≈径向；波法线在内部再扰动）
     * @param hitX/Y/Z 命中点的单位方向（天体坐标系）
     * @param heightRatio 该点的归一化高程（与色板判海平面的同一个量）
     * @param texelGroundM 纹素地距（米）：波纹按它淡出
     * @param texture 近景细节乘子（0–1）：用来打碎泡沫边缘，不做平滑的一圈白边
     */
    private fun shadeWaterInto(
        out: MutableLinearRgb,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        hitX: Double,
        hitY: Double,
        hitZ: Double,
        heightRatio: Double,
        texelGroundM: Double,
        texture: Float,
        distanceM: Double,
    ) {
        WaterShading.waveNormalInto(
            out = waterNormal,
            normalX = normalX,
            normalY = normalY,
            normalZ = normalZ,
            hitX = hitX,
            hitY = hitY,
            hitZ = hitZ,
            footprintM = texelGroundM,
            waveStrength = WATER_WAVE_STRENGTH,
        )
        // 视线 = 命中点 → 眼睛（与 GLSL 的 `viewDirBody` 同一方向约定）
        val hitDistanceM = sphereRadiusM
        var viewX = eyeBodyX - hitX * hitDistanceM
        var viewY = eyeBodyY - hitY * hitDistanceM
        var viewZ = eyeBodyZ - hitZ * hitDistanceM
        val viewLength = sqrt(viewX * viewX + viewY * viewY + viewZ * viewZ)
        if (viewLength > 0.0) {
            viewX /= viewLength
            viewY /= viewLength
            viewZ /= viewLength
        } else {
            viewX = hitX
            viewY = hitY
            viewZ = hitZ
        }
        // 深度：海平面以下的归一化高差换回米（与 `depthSaturation01` 的特征长度同一量纲）
        val depthM = ((appearance.seaLevel - heightRatio) * field.amplitudeM).coerceAtLeast(0.0)
        // 岸线泡沫：只在海平面以上一点点宽的一条带里，强度用细节乘子打碎
        val shoreShare = ((appearance.seaLevel - heightRatio) / FOAM_BAND_RATIO).coerceIn(0.0, 1.0)
        val foam = (1.0 - shoreShare) * (FOAM_BREAKUP_BASE + FOAM_BREAKUP_GAIN * texture).coerceIn(0.0, 1.0)
        WaterShading.shadeInto(
            out = out,
            normalX = waterNormal[0],
            normalY = waterNormal[1],
            normalZ = waterNormal[2],
            viewX = viewX,
            viewY = viewY,
            viewZ = viewZ,
            sunX = sunDirectionBody.x,
            sunY = sunDirectionBody.y,
            sunZ = sunDirectionBody.z,
            depthM = depthM,
            foam = foam,
            waveStrength = WATER_WAVE_STRENGTH,
            skyZenithRed = daySky.red * SKY_ZENITH_SCALE,
            skyZenithGreen = daySky.green * SKY_ZENITH_SCALE,
            skyZenithBlue = daySky.blue * SKY_ZENITH_SCALE,
            skyHorizonRed = daySky.red.toDouble(),
            skyHorizonGreen = daySky.green.toDouble(),
            skyHorizonBlue = daySky.blue.toDouble(),
            distanceM = distanceM,
            viewDistanceM = horizonDistanceM,
        )
    }

    /**
     * T2 的**底色**（不含近景纹理、光照与云）：与 T1 `SphereProxy.baseColorAt` 同源的那一层。
     *
     * ## 为什么单独开放这个函数
     *
     * "同一 `(纬度, 经度)` 在 T1 顶点色与 T2 底色上是不是同一个颜色"必须能单独断言。
     * 把底色从 `colorInto` 的重型路径（法线细节 + FastNoiseLite 纹理 + 体积云）里拆出来之后：
     *
     * - 纹素地距取 [TerrainHeightField.CONTINENT_FOOTPRINT_M] 时，[TerrainHeightField.heightForTexelM]
     *   与 T1 用的 `continentHeightM` 是同一个采样足迹 → 高度比相同；
     * - 色板同样是 [appearance]（构造时由 `PlanetAppearanceSource.appearanceOf(ROCKY, body)` 取，
     *   只有真实 DEM 途径会改写海平面）；
     * - 因此两带底色逐位相同（锁在 `BandPaletteHomologyTest`）。
     *
     * @param x 单位方向 X 分量（**天体固定系**）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     * @param heightM 该点已带限的高度（米，由调用方按纹素地距取）
     * @param texelGroundM 纹素地距（米）：真实反照率按它选 mip
     * @param out 写入底色
     * @return `true` = 用了真实反照率（此时色板不参与）；`false` = 走了程序化色板
     */
    fun baseColorInto(
        x: Double,
        y: Double,
        z: Double,
        heightM: Double,
        texelGroundM: Double,
        out: MutableLinearRgb,
    ): Boolean {
        val usesRealAlbedo = field.albedoInto(x, y, z, texelGroundM, out)
        if (!usesRealAlbedo) {
            SurfaceColorizer.biomeColorInto(
                heightRatio = heightM / field.amplitudeM,
                appearance = appearance,
                out = out,
            )
        }
        return usesRealAlbedo
    }

    /**
     * 地平线以上：有大气 → [AtmosphericSky]（太阳盘 + 散射 + 云）；无大气 → 透明。
     */
    override fun skyColorInto(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        out: MutableLinearRgb,
        timeSeconds: Double,
    ): Boolean {
        if (!body.hasAtmosphere) return false
        val centerBodyX =
            centerDirectionUnit.x * toBodyX.x + centerDirectionUnit.y * toBodyX.y +
                centerDirectionUnit.z * toBodyX.z
        val centerBodyY =
            centerDirectionUnit.x * toBodyY.x + centerDirectionUnit.y * toBodyY.y +
                centerDirectionUnit.z * toBodyY.z
        val centerBodyZ =
            centerDirectionUnit.x * toBodyZ.x + centerDirectionUnit.y * toBodyZ.y +
                centerDirectionUnit.z * toBodyZ.z
        val rayBodyX = rayX * toBodyX.x + rayY * toBodyX.y + rayZ * toBodyX.z
        val rayBodyY = rayX * toBodyY.x + rayY * toBodyY.y + rayZ * toBodyZ.z
        val rayBodyZ = rayX * toBodyZ.x + rayY * toBodyZ.y + rayZ * toBodyZ.z
        // 天顶 = 背离球心
        val upX = -centerBodyX
        val upY = -centerBodyY
        val upZ = -centerBodyZ
        AtmosphericSky.sampleInto(
            viewX = rayBodyX,
            viewY = rayBodyY,
            viewZ = rayBodyZ,
            sunX = sunDirectionBody.x,
            sunY = sunDirectionBody.y,
            sunZ = sunDirectionBody.z,
            upX = upX,
            upY = upY,
            upZ = upZ,
            out = out,
            profile = atmosphere,
            eyeAltitudeM = eyeAltitudeM,
            hazeRed = daySky.red.toDouble(),
            hazeGreen = daySky.green.toDouble(),
            hazeBlue = daySky.blue.toDouble(),
        )
        return true
    }

    private companion object {
        private const val NORMAL_ZERO_LENGTH_EPSILON = 1e-12

        /**
         * 法线细节的**最低权重**：低于它直接用球面法线，一次差分噪声都不采。
         *
         * ## 为什么是 0.15
         *
         * 权重 `w` 的含义是"细节层对高度的贡献比例"，法线相对球面法线的偏移也大致按 `w` 缩放。
         * 实测口径（BUG-0065）：半角 80° 的曲壳带纹素地距约 2.15 km，`w ≈ 0.058` ——
         * 此时 4 次高度采样（36 层噪声）换来的法线偏移只有 `0.058 × 坡度`；
         * 地球山脉 30° 坡也只差约 1.7°，落在 8 位 sRGB 的量化误差附近，肉眼不可分。
         *
         * 反过来说，`w ≥ 0.15` 时法线偏移可达 4.5° 以上，开始能看出山脊的迎光/背光，
         * 这时 36 层噪声才值得付。
         *
         * 这个门槛只影响**光照方向**，不改高度、不改地平线、不改碰撞（三者都只读 [field]）。
         */
        private const val NORMAL_DETAIL_MIN_WEIGHT = 0.15

        /**
         * 水面的波浪强度倍率（1 = 常态，与 GLSL 侧的默认一致）。
         *
         * 它乘在碎光与波法线上：调大 → 高光更碎、倒影更晃；调小 → 更像镜面。
         * 不做成产品参数（现在没有 UI 入口），先按 GLSL 的常态值对齐。
         */
        private const val WATER_WAVE_STRENGTH = 1.0

        /**
         * 反射天顶的压暗系数（相对 [daySky]）。
         *
         * 0.55 是把 GLSL 的两个天空常量换成单标量后的结果：那里天顶/地平线的绿通道比是
         * `0.32 / 0.70 ≈ 0.46`，红 `0.32`、蓝 `0.63`；取中间值 0.55，让"正对水面偏深、
         * 掠射偏亮"这个关系成立，同时保持与 CPU 侧 [daySky] 同色相。
         */
        private const val SKY_ZENITH_SCALE = 0.55

        /**
         * 岸线泡沫带的宽度（归一化高程，相对满量程）。
         *
         * 0.006 ⇒ 地球档约 30–40 m 的一条带：足够在"刚出水面的礁石 / 滩涂"处读出来，
         * 又不会把整个大陆架涂白。它只影响**颜色**，不改海平面、不改碰撞。
         */
        private const val FOAM_BAND_RATIO = 0.006

        /** 泡沫强度的下限（细节乘子为 0 时仍留一点泡沫，否则岸边整条消失）。 */
        private const val FOAM_BREAKUP_BASE = 0.35

        /** 泡沫强度随细节乘子的放大系数（与 [FOAM_BREAKUP_BASE] 相加后钳到 0–1）。 */
        private const val FOAM_BREAKUP_GAIN = 0.9f
    }
}
