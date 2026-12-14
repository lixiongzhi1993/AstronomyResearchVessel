package com.spacetraveler.surface.cdlod

import com.spacetraveler.celestial.noise.TcHashU32
import com.spacetraveler.celestial.terrain.SurfaceTerrain
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.surface.ShipLamp
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.gpu.TerrainChunkDetailFrame
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CDLOD 顶点着色器（`cdlodVertex.glsl`）与 Kotlin 侧（[TcHashU32] / [SurfaceTerrain]）的
 * **32 位位对位镜像锁**（`gpu-dual-path.mdc` 的 JVM 侧）。
 *
 * ## 为什么必须锁
 *
 * v3 §3.3 的「CPU/GPU 位对位硬约束」：碰撞（CPU Float32 [TcHashU32]）与渲染（GPU Float32
 * `cdlodVertex.glsl`）必须对同一方向算出**同一**高度，否则"看到的山"与"撞到的山"差几十米
 * （玩家陷地）。GLSL 是手写镜像，漏一个频带、抄错一位频率或一个混洗常量，编译不报错、
 * 模拟器上也看不出（都是"一片地形"），只会在真机上表现为"山的位置 / 高度 / 海陆线与碰撞不符"。
 *
 * ## 锁的范围（R2 后，12 段全顶点算 D1=C）
 *
 * 1. `cdHeight` 的 12 段振幅 / 频率 / 脊状标记，逐项 = [TcHashU32.VERTEX_BANDS]；
 * 2. 归一化四常数（fBm/ridge 的均值 / 标准差），逐位 = [TcHashU32] 的四常数；
 * 3. 海平面 `CD_SEA_LEVEL_M` = [SurfaceTerrain.seaLevelMeters]；
 * 4. `cdBandSeed` / `cdHashU32` 的混洗常量序列 = [TcHashU32.bandSeed32] / [TcHashU32.hashU32]。
 *
 * 读文件方式与 `CloudFieldParityTest` 相同（相对 `app/` 模块根）。
 */
class CdlodVertexShaderParityTest {

    /** 顶点着色器源文件（相对 `app/` 模块根）。 */
    private val shaderFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets/cdlodVertex.glsl")

    private fun source(): String {
        assertTrue("着色器文件必须存在：${shaderFile.absolutePath}", shaderFile.isFile)
        // Windows 检出可能使用 CRLF，比较公式和函数边界前统一行尾。
        return shaderFile.readText().replace("\r\n", "\n")
    }

    /** 抽 `const float CD_X = <数>;` 的数值表。 */
    private fun floatConstants(text: String): Map<String, Double> {
        val pattern = Regex("""const\s+float\s+(CD_[A-Z0-9_]+)\s*=\s*(-?[0-9]+(?:\.[0-9]+)?)\s*;""")
        return pattern.findAll(text).associate { match ->
            match.groupValues[1] to match.groupValues[2].toDouble()
        }
    }

    /**
     * 抽 `cdHeight` 函数体里按顺序出现的 `振幅 * cdSigned(Fbm3|Ridged3)(dir, 频率, ...)`。
     *
     * 返回三元组 `(振幅, 是否脊状, 频率)`，顺序即频带下标 0..11 —— 这恰好就是
     * [TcHashU32.VERTEX_BANDS] 的逐项镜像。
     */
    private fun heightTerms(text: String): List<Triple<Double, Boolean, Double>> {
        val start = text.indexOf("float cdHeight(")
        assertTrue("cdlodVertex.glsl 里找不到 cdHeight", start >= 0)
        val bodyStart = text.indexOf('{', start)
        val bodyEnd = text.indexOf("\n}", bodyStart)
        assertTrue("cdHeight 没有正常闭合", bodyEnd > bodyStart)
        val body = text.substring(bodyStart, bodyEnd)
        val pattern = Regex("""(\d+(?:\.\d+)?)\s*\*\s*cdSigned(Ridged3|Fbm3)\(dir,\s*([0-9]+(?:\.[0-9]+)?)""")
        return pattern.findAll(body).map { match ->
            Triple(
                match.groupValues[1].toDouble(),
                match.groupValues[2] == "Ridged3",
                match.groupValues[3].toDouble(),
            )
        }.toList()
    }

    /**
     * 12 段几何频带必须逐项位对位：振幅、频率、脊状标记都 = [TcHashU32.VERTEX_BANDS]。
     *
     * 用 [Float.toRawBits] 比频率 / 振幅（不是 Double 容差）：GLSL 字面量与 Kotlin
     * Float 字面量必须解析成**同一个** IEEE 754 单精度位模式，容差会掩盖"少写一位小数"
     * 这类漂移。这条同时锁死"段数不能回退到 9 段"（R2 前）。
     */
    @Test
    fun `cdHeight 十二段振幅频率脊状标记与 TcHashU32 位对位`() {
        val terms = heightTerms(source())
        assertEquals("几何频带段数必须是 12（不是 R2 前的 9 段）", 12, terms.size)
        assertEquals(12, TcHashU32.VERTEX_BANDS.size)
        for (index in 0 until 12) {
            val band = TcHashU32.VERTEX_BANDS[index]
            val (amplitude, ridged, frequency) = terms[index]
            assertEquals(
                "band $index 振幅位模式漂移（GLSL '$amplitude' vs Kotlin '${band.amplitudeM}')",
                band.amplitudeM.toRawBits(),
                amplitude.toFloat().toRawBits(),
            )
            assertEquals(
                "band $index 频率位模式漂移（GLSL '$frequency' vs Kotlin '${band.frequency}')",
                band.frequency.toRawBits(),
                frequency.toFloat().toRawBits(),
            )
            assertEquals("band $index 脊状标记不一致", band.ridged, ridged)
        }
    }

    /** 归一化四常数（fBm/ridge 的均值与标准差）必须逐位 = [TcHashU32]。 */
    @Test
    fun `归一化四常数与 TcHashU32 位对位`() {
        val constants = floatConstants(source())
        val expected =
            mapOf(
                "CD_FBM3_MEAN" to TcHashU32.FBM3_MEAN,
                "CD_FBM3_SIGMA" to TcHashU32.FBM3_SIGMA,
                "CD_RIDGED3_MEAN" to TcHashU32.RIDGED3_MEAN,
                "CD_RIDGED3_SIGMA" to TcHashU32.RIDGED3_SIGMA,
            )
        for ((name, kotlinValue) in expected) {
            val actual = constants[name] ?: throw AssertionError("cdlodVertex.glsl 缺少常量 $name")
            assertEquals(
                "$name 位模式漂移（GLSL '$actual' vs Kotlin '$kotlinValue')",
                kotlinValue.toRawBits(),
                actual.toFloat().toRawBits(),
            )
        }
    }

    /**
     * 海平面 `CD_SEA_LEVEL_M` 必须 = [SurfaceTerrain.seaLevelMeters]（Float32 字面量精度内）。
     *
     * 海平面差一位，顶点位移与碰撞的"海陆分界"就错开，玩家在岸边陷地或悬空。
     */
    @Test
    fun `海平面常量与 SurfaceTerrain 一致`() {
        val constants = floatConstants(source())
        val actual = constants["CD_SEA_LEVEL_M"] ?: throw AssertionError("cdlodVertex.glsl 缺少常量 CD_SEA_LEVEL_M")
        // seaLevelMeters 是 Double 推导（0.55·sqrt(ΣA²)），GLSL 是 Float32 字面量；
        // Float32 在 2177 量级的分辨率 ~0.0002 m，容差取 0.01 m 足以区分"抄错"。
        assertEquals("海平面漂移", SurfaceTerrain.seaLevelMeters, actual, 0.01)
    }

    /**
     * `cdMaxBand` 的距离阈值必须逐项 = [TcHashU32.VERTEX_BANDS][1..11] 的波长（米）。
     *
     * 这是 2026-12-13「逐顶点距离决定频带」替代「节点 level 离散」的核心：阈值表抄错一位，
     * 某个距离下相邻节点会多/少算一个频带（band 4 振幅 550 m），边界又会出现高度悬崖。
     */
    @Test
    fun `cdMaxBand 距离阈值与 TcHashU32 波长表位对位`() {
        val text = source()
        val start = text.indexOf("float cdMaxBand(")
        assertTrue("cdlodVertex.glsl 里找不到 cdMaxBand", start >= 0)
        val body = text.substring(text.indexOf('{', start), text.indexOf("\n}", start))
        val thresholds =
            Regex("""if\s*\(\s*nyquist\s*<=\s*([0-9]+(?:\.[0-9]+)?)""")
                .findAll(body)
                .map { it.groupValues[1].toFloat() }
                .toList()
        assertEquals("cdMaxBand 必须有 11 个阈值（band 1..11）", 11, thresholds.size)
        for (index in 0 until 11) {
            val band = TcHashU32.VERTEX_BANDS[index + 1]
            assertEquals(
                "band ${index + 1} 阈值位模式漂移（GLSL '${thresholds[index]}' vs Kotlin '${band.wavelengthM}')",
                band.wavelengthM.toRawBits(),
                thresholds[index].toRawBits(),
            )
        }
    }

    /**
     * `cdMaxBand` 的奈奎斯特系数必须是 `dist × 0.1`，与 [CdlodBandBudget.NYQUIST_DIST_RATIO] 一致。
     *
     * 系数是「距离连续」的数学来源：leaf 边界 `dist ≈ levelSize × 2.5`，顶点间距 `levelSize/8`，
     * 奈奎斯特 `= 2 × 间距 = levelSize/4 = dist/10`。系数漂移，频带裁剪点整体错位。
     */
    @Test
    fun `cdMaxBand 奈奎斯特系数与 CdlodBandBudget 一致`() {
        val text = source()
        val start = text.indexOf("float cdMaxBand(")
        assertTrue("cdlodVertex.glsl 里找不到 cdMaxBand", start >= 0)
        val body = text.substring(text.indexOf('{', start), text.indexOf("\n}", start))
        val match = Regex("""float\s+nyquist\s*=\s*dist\s*\*\s*([0-9]+(?:\.[0-9]+)?)\s*;""").find(body)
        assertTrue("cdMaxBand 必须用 nyquist = dist × 系数，实际：$body", match != null)
        assertEquals("奈奎斯特系数漂移", CdlodBandBudget.NYQUIST_DIST_RATIO, match!!.groupValues[1].toDouble(), 1e-12)
    }

    /** `cdBandSeed` 的混洗常量序列必须 = [TcHashU32.bandSeed32]（0x9E3779B1 / 0x85EBCA6B，>>16 / >>13）。 */
    @Test
    fun `cdBandSeed 混洗常量与 TcHashU32 一致`() {
        val text = source()
        val start = text.indexOf("uint cdBandSeed(")
        assertTrue("cdlodVertex.glsl 里找不到 cdBandSeed", start >= 0)
        val body = text.substring(text.indexOf('{', start), text.indexOf("\n}", start))
        assertTrue("cdBandSeed 必须用 0x9E3779B1（bandIndex 打散）", body.contains("0x9E3779B1u"))
        assertTrue("cdBandSeed 必须用 0x85EBCA6B（乘加）", body.contains("0x85EBCA6Bu"))
        assertTrue("cdBandSeed 必须 >> 16", body.contains(">> 16"))
        assertTrue("cdBandSeed 必须 >> 13", body.contains(">> 13"))
    }

    /**
     * `cdHashU32` 的混洗常量序列必须 = [TcHashU32.hashU32]（五个 32 位常数 + 三次右移）。
     *
     * 这是"CPU/GPU 位对位"的根：哈希逐位相同，高度才逐位相同。抄错一个常数，
     * 整颗天体的山都换一套形状（换哈希 = 换山的形状，见 `TcHashU32` 类头注释）。
     */
    @Test
    fun `cdHashU32 混洗常量与 TcHashU32 一致`() {
        val text = source()
        val start = text.indexOf("uint cdHashU32(")
        assertTrue("cdlodVertex.glsl 里找不到 cdHashU32", start >= 0)
        val body = text.substring(text.indexOf('{', start), text.indexOf("\n}", start))
        for (literal in
            listOf(
                "0x9E3779B1u",
                "0x85EBCA77u",
                "0xC2B2AE3Du",
                "0x2C1B3C6Du",
                "0x297A2D39u",
            )) {
            assertTrue("cdHashU32 缺少混洗常量 $literal", body.contains(literal))
        }
        assertTrue("cdHashU32 必须 >> 15（第一轮）", body.contains(">> 15"))
        assertTrue("cdHashU32 必须 >> 12", body.contains(">> 12"))
    }

    /**
     * 光照常量（`CD_AMBIENT_*` / `CD_DIFFUSE`）必须与 T3 `terrainChunk.glsl` 的 `TC_*` 同值。
     *
     * BUG-0381（夜面地形黑到不可读）的根因之一是第一阶段光照写死 `0.10 + 0.90 × ndl`，
     * 没有随太阳仰角衰减、也没有载具灯。第二阶段对齐 T3 后，这条锁保证两组常量不漂移：
     * 环境光满昼/夜面地板、衰减区间、漫反射系数都与 T3 逐值一致，否则 CDLOD 与 T3 的
     * "同一片地表同一亮度"会各说各话。
     */
    @Test
    fun `光照环境光常量与T3同值`() {
        val constants = floatConstants(source())
        val expected =
            mapOf(
                "CD_AMBIENT_WITH_ATMOSPHERE" to 0.30,
                "CD_AMBIENT_AIRLESS" to 0.22,
                "CD_AMBIENT_NIGHT_WITH_ATMOSPHERE" to 0.10,
                "CD_AMBIENT_NIGHT_AIRLESS" to 0.03,
                "CD_AMBIENT_SUN_LOW" to -0.22,
                "CD_AMBIENT_SUN_FULL" to 0.22,
                "CD_DIFFUSE" to 0.70,
            )
        for ((name, value) in expected) {
            val actual = constants[name] ?: throw AssertionError("cdlodVertex.glsl 缺少常量 $name")
            assertEquals("$name 漂移（GLSL '$actual' vs T3 '$value')", value, actual, 1e-9)
        }
    }

    /** 载具灯常量（`CD_SHIP_LAMP_*`）必须与 [ShipLamp]（Kotlin 权威）同值，见 BUG-0381。 */
    @Test
    fun `载具灯常量与ShipLamp同值`() {
        val constants = floatConstants(source())
        val falloff =
            constants["CD_SHIP_LAMP_FALLOFF_M"]
                ?: throw AssertionError("cdlodVertex.glsl 缺少常量 CD_SHIP_LAMP_FALLOFF_M")
        val facing =
            constants["CD_SHIP_LAMP_FACING_FLOOR"]
                ?: throw AssertionError("cdlodVertex.glsl 缺少常量 CD_SHIP_LAMP_FACING_FLOOR")
        assertEquals("衰减长度漂移会让「落点满亮」的高度整体挪位", ShipLamp.FALLOFF_M.toDouble(), falloff, 1e-4)
        assertEquals("背坡保底份额漂移会把褶皱画成纯黑死区", ShipLamp.FACING_FLOOR.toDouble(), facing, 1e-4)
    }

    /**
     * morph 的距离口径必须用**球面位置** `dir * radiusM`（不含地形高度），禁止用含高度的
     * `finePos`（2026-12-13「地块形状/拼接异常」的根因，BUG-0382）。
     *
     * 地形起伏（±数 km）远大于 morph 区间（L18 仅 ~15 m）：若 `dist` 用 `finePos`，脚下细块的
     * 高山顶点被误判为"远处"而 `morphK` 拉满塌陷、低洼顶点 `morphK = 0` 不塌，同一块内
     * 一部分顶点塌到粗级、一部分留在细级 ⇒ 块内网格畸变 + 相邻块边界裂开。
     *
     * CPU 节点选择（[CdlodNodeSelector] 的 `distM`，球面中心距离）与 GPU morph 必须同口径：
     * 距离都忽略地形高度，只保留相机离地高度在 `cameraBody` 里。
     */
    @Test
    fun `morph 距离口径用球面位置不用含高度 finePos`() {
        val text = source()
        val morphKIndex = text.indexOf("float morphK")
        assertTrue("cdlodVertex.glsl 里找不到 morphK", morphKIndex >= 0)
        // morphK 之前最近的 `float dist` 定义（morph 段的 dist 赋值）。
        val distIndex = text.lastIndexOf("float dist", morphKIndex)
        assertTrue("morphK 之前找不到 dist 定义", distIndex >= 0)
        val distLine = text.substring(distIndex, text.indexOf(';', distIndex) + 1)
        assertTrue(
            "morph 的 dist 必须用球面位置 dir*radiusM，实际：$distLine",
            distLine.contains("distance(cameraBody, dir * radiusM)"),
        )
        assertTrue(
            "morph 的 dist 禁止用含高度的 finePos（地形高度会主导 morph 区间），实际：$distLine",
            !distLine.contains("finePos"),
        )
    }

    /** BUG-0386：实例随父级旋转，修改器在场景根系相加；跨面同一点最终也要重合。 */
    @Test
    fun `斜视时共享边两侧位移和坡面法线都跟随天体旋转`() {
        // 校验实际顶点分支，不能只验证 Kotlin 的理想投影式。
        val vertex = source().substringAfter("void cdlodVertex(").substringBefore("#else")
            .replace(Regex("""//[^\n]*|\s+"""), "")
        assertTrue(vertex.contains("skyToStage=vec4(-stageToSkyX,-stageToSkyY,-stageToSkyZ,stageToSkyW);"))
        assertTrue(vertex.contains("offset=cdRotateByQuat(relative*frameData.z-position,skyToStage);"))
        assertTrue(vertex.contains("normalOut=cdRotateByQuat(n,skyToStage);"))
        assertTrue(vertex.contains("color=vec4(localBody/max(1.0,lodEnd/32768.0),h);"))

        // +X 面顶边和 +Y 面右边相接，两个共享网格上的原始坐标不同（米）。
        val east = TerrainChunkKey(721619L, 0, 6, 32, 63)
        val north = TerrainChunkKey(721619L, 2, 6, 63, 32)
        val radiusM = 6_371_000.0
        val edge = east.directionAt(0.5, 1.0)
        assertEquals(edge, north.directionAt(1.0, 0.5))
        // 天体固定系中取边中点上方 1 km，避免退化为两项正负抵消的零向量。
        val reliefM = edge.toVec3() * 1_000f
        // 三轴非零弧度避免单位姿态掩盖漏转。
        val rotation = FlightQuat.fromLocalEuler(0.8f, -0.44f, 0.2f)
        val expected = rotation.rotate(reliefM)
        val endpoints = listOf(east to Vec3(0f, 0f, 0.5f), north to Vec3(0.5f, 0f, 0f))
        for ((key, position) in endpoints) {
            // 天体固定系米，原点在平均球面共享边；引擎先摆网格，修改器再把顶点推到地表。
            val center = ((key.centerDirection() - edge) * radiusM).toVec3()
            val original = rotation.rotate(center + position)
            val delta = reliefM - center - position
            assertTrue("旧路径必须能复现错位", (original + delta).distanceTo(expected) > 1_000f)
            // 公共原点只压缩地形输出，原始网格位置由修改器原尺寸抵消。
            for (scale in listOf(1f, 0.05f)) {
                val plane = rotation.rotate(position)
                val offset = rotation.rotate(reliefM * scale - position)
                assertTrue("两侧必须命中同一地表点", (plane + offset).distanceTo(expected * scale) < 0.001f)
            }
        }
    }

    /** 2000 km 轨道复现：共享平面的九个位置经世界坐标往返后不能合并为同一格。 */
    @Test
    fun `given an orbital view all grid indices survive world space rounding`() {
        val frame = com.spacetraveler.surface.SurfaceFrame(com.spacetraveler.math.DoubleVec3.AXIS_Z, 6371000.0)
        val scale = CdlodView(frame, 2e6).renderScale.toFloat()
        val translation = 2e6f * scale
        val coordinates = (0..8).map { it / 8f - 0.5f }
        assertTrue("旧路径必须暴露丢格", coordinates.map { translation + it * scale }.distinct().size < 9)
        assertEquals((0..8).toList(), coordinates.map { Math.round((translation + it - translation) * 8f + 4f) })
        val rig = File("src/main/java/com/spacetraveler/surface/cdlod/adapter/CdlodSurfaceRig.kt").readText()
        assertTrue("共享格点不可跟随显示比例压缩", !rig.substringAfter("private fun placeRoot(")
            .substringBefore("private fun applyInstances(").contains("setScaleVector"))
    }

    /** 地貌的晶格、盐和噪声不能随载体改变。 */
    @Test
    fun `landform formulas are shared with planetary surface`() {
        val planet = File(shaderFile.parentFile, "planetSurface.glsl").readText().replace("\r\n", "\n")
        val begin = "[LANDFORM-BLOCK-BEGIN]"
        val end = "[LANDFORM-BLOCK-END]"
        assertTrue(source().contains(begin) && source().contains(end))
        assertEquals(planet.substringAfter(begin).substringBefore(end), source().substringAfter(begin).substringBefore(end))
    }

    /** 只比较原始噪声常量抓不住“地球陆地画成海床”；同时检查实际位移表达式和材质连线。 */
    @Test
    fun `given earth DEM and ocean when morphing then sample real elevation and move geometry to contact`() {
        val shader = source().replace(Regex("""\s+"""), "")
        val scene = File(shaderFile.parentFile, "../Scenes/CdlodVertexScene.usda").readText()
        assertTrue(scene.contains("DemElevationImage.outputs:out"))
        assertTrue("上传已翻行，北纬 42° 不得读到南纬 42°", shader.contains("pixel.y=size.y-1-clamp(pixel.y,0,size.y-1);"))
        assertTrue(shader.contains("texelFetch(materialParams_DemElevationImage_file,pixel,0)"))
        assertTrue(shader.contains("floatprocedural=fine*(relief.x/peakM);"))
        assertTrue(shader.contains("floatdem=cdDemMeters(dir);"))
        assertTrue(shader.contains("returnmix(procedural,clamp(dem+tapered,-11500.0,11500.0),relief.z);"))
        assertTrue(shader.contains("vec4contact=hasWater>0.5?max(heights,vec4(0.0)):heights;"))
        assertTrue(shader.contains("mix(dir*contact.x,evenDir*contact.w,morphK)"))
        assertTrue(shader.contains("floath=mix(heights.x,heights.w,morphK);"))
        assertTrue(shader.contains("sampleIndex==3?distance(cameraBody,evenDir*radiusM):dist"))
    }

    /**
     * 片元微法线常量（`CD_DETAIL_*` / `CD_MICRO_FADE_*`）必须与 T3 `terrainChunk.glsl` 的
     * `TC_DETAIL_*` 同值、格宽与 [TerrainChunkDetailFrame.FINE_CELL_M] 同值。
     *
     * ADR-0034 把片元微法线「拉回本项目」，微法线的**细节尺度**必须与 T3 逐值一致，
     * 否则同一片地表 CDLOD 与 T3 的碎石/草叶起伏尺度各说各话（原则 2「同一位置稳定」）。
     */
    @Test
    fun `片元微法线常量与T3同值`() {
        val constants = floatConstants(source())
        val cellM =
            constants["CD_DETAIL_CELL_FINE_M"]
                ?: throw AssertionError("cdlodVertex.glsl 缺少常量 CD_DETAIL_CELL_FINE_M")
        val step =
            constants["CD_DETAIL_BUMP_STEP_CELLS"]
                ?: throw AssertionError("cdlodVertex.glsl 缺少常量 CD_DETAIL_BUMP_STEP_CELLS")
        val strength =
            constants["CD_DETAIL_BUMP_STRENGTH"]
                ?: throw AssertionError("cdlodVertex.glsl 缺少常量 CD_DETAIL_BUMP_STRENGTH")
        // 格宽 2 m：与 TerrainChunkDetailFrame.FINE_CELL_M 同值（T3 同源）。
        assertEquals(
            "细节格宽漂移（GLSL $cellM vs Kotlin ${TerrainChunkDetailFrame.FINE_CELL_M}）",
            TerrainChunkDetailFrame.FINE_CELL_M,
            cellM,
            1e-9,
        )
        // 采样步长 0.6 格 / 强度 0.55：与 T3 tcPerturbNormal 同口径。
        val t3 = File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")
        assertTrue("terrainChunk.glsl 必须存在：${t3.absolutePath}", t3.isFile)
        val t3Constants =
            Regex("""const\s+float\s+(TC_[A-Z0-9_]+)\s*=\s*(-?[0-9]+(?:\.[0-9]+)?)\s*;""")
                .findAll(t3.readText())
                .associate { it.groupValues[1] to it.groupValues[2].toDouble() }
        val t3Step =
            t3Constants["TC_DETAIL_BUMP_STEP_CELLS"]
                ?: throw AssertionError("terrainChunk.glsl 缺少常量 TC_DETAIL_BUMP_STEP_CELLS")
        val t3Strength =
            t3Constants["TC_DETAIL_BUMP_STRENGTH"]
                ?: throw AssertionError("terrainChunk.glsl 缺少常量 TC_DETAIL_BUMP_STRENGTH")
        assertEquals("微法线采样步长漂移（CDLOD vs T3）", t3Step, step, 1e-9)
        assertEquals("微法线强度漂移（CDLOD vs T3）", t3Strength, strength, 1e-9)
    }

    /**
     * 双阶段结构完整：`cdlodVertex` 必须是 `#ifdef HAS_MODIFIER_POSITION`（顶点）+ `#else`
     * （片元）两分支，且 4 个输出（offset / normalOut / color / litColor）在两分支都被写。
     *
     * 这是 ADR-0034 的机制前提：同一个 Custom Function 的源码被 inline 进 materialVertex
     * （有 `#define HAS_MODIFIER_POSITION`）与 material（没有）。若缺 `#else` 或某个 out 参数
     * 只在单分支写，matc 会静默降级或报未初始化，材质不进包（阶段 1 探针验证过该约定）。
     */
    @Test
    fun `双阶段结构完整且四输出双分支都写`() {
        val text = source()
        val fnStart = text.indexOf("void cdlodVertex(")
        assertTrue("cdlodVertex.glsl 里找不到 cdlodVertex 函数", fnStart >= 0)
        val fnEnd = Regex("""(?m)^}$""").find(text, fnStart)?.range?.first ?: -1
        assertTrue("cdlodVertex 没有正常闭合", fnEnd > fnStart)
        val body = text.substring(fnStart, fnEnd)
        assertTrue("缺顶点分支标记 #ifdef HAS_MODIFIER_POSITION", body.contains("#ifdef HAS_MODIFIER_POSITION"))
        assertTrue("缺片元分支标记 #else", body.contains("#else"))
        assertTrue("缺 #endif 闭合", body.contains("#endif"))
        for (out in listOf("offset", "normalOut", "color", "litColor")) {
            // 每个输出名至少出现 2 次赋值（顶点分支一次 + 片元分支一次），
            // 用 `out = ` 与 `out = vec` 的粗判据不充分，改用「出现次数 ≥ 4」：
            // 形参声明 1 次 + 两个分支各写 1 次 = 3 次起（`color` 会更多，见片元分支 `vec4(0.0)`）。
            val occurrences = Regex("\\b$out\\b").findAll(body).count()
            assertTrue("输出 $out 在两分支都要写（出现次数 $occurrences < 3）", occurrences >= 3)
        }
    }
}
