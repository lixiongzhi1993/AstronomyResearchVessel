package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.BodyScale
import kotlin.math.PI

/**
 * **全球壳**（S 层）的网格数据：立方球六个面的低模球体，顶点色与近层地形同源。
 *
 * ## 为什么需要这一层（BUG-0359 的结构修法）
 *
 * 旧的"谁画这颗天体"是**四选一**：圆面 → 球面代理 → 真几何地形 → 地表 Stage。
 * 每次换人都把上一层**直接关掉**，而新层只画窗外方向的一小块 ⇒ 玩家看到的是
 * "天体整颗消失，然后一块远景地形长出来"，中间没有任何连续过程。
 *
 * 现在改成**叠画**：全球壳永远在，近层就绪后叠在它上面。壳承担三件事：
 *
 * 1. **远景本体**：替代球面代理的"整颗球"职责，但它是立方球，与近层同一套块地址；
 * 2. **缺块兜底**：近层任何一个方向还没画出来时，那个方向看到的是壳，不是黑天；
 * 3. **大气载体**：大气壳（A 层）以天体为心，壳是它的几何参照。
 *
 * ## 为什么是立方球而不是继续用 icosphere
 *
 * 近层是立方球四叉树（[TerrainChunkKey.faceDirection]），壳用同一套映射 ⇒ 接缝、方向、
 * 色板采样点天然一致；代理球与近层是两套几何，正因如此才需要"换人"。
 *
 * ## 为什么顶点色直接复用 [SphereProxy.vertexColorAt]
 *
 * 色板同源是 `BandPaletteHomologyTest` 锁住的不变式：远处一颗球与贴近后的地面必须是
 * 同一个高度比 → 同一个色带。壳的顶点色只要走同一个入口、喂同一份
 * `continentHeightM`（大陆层带限高度），就不会在"代理 → 壳 → 近层"这条链上换脸。
 * 云也沿用代理那一份（换层时云系位置不跳）。
 *
 * ## 单位球 + 缩放
 *
 * 顶点是**单位**方向（长度 1），由实体缩放成真实半径。与代理同一条理由：
 * 单精度在 6.4e6 m 量级的顶点坐标上会抖，而在单位球上毫无精度问题。
 *
 * @param positions 单位球顶点（每顶点 3 个分量，天体固定系）
 * @param normals 单位球法线（与位置相同）
 * @param colors 顶点色（线性 RGB，已含光照与云）
 * @param indices 三角形索引（外向绕向：`(v00, v10, v01)`）
 */
class TerrainShellMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val colors: FloatArray,
    val indices: IntArray,
    /** 本网格的立方球级别（每面 `2^level × 2^level` 格）。 */
    val level: Int,
) {
    /** 顶点数。 */
    val vertexCount: Int get() = positions.size / 3

    /** 三角形数。 */
    val triangleCount: Int get() = indices.size / 3

    /** 一行说明，用于日志与预算核对。 */
    fun describe(): String = "全球壳 · L$level · 顶点 $vertexCount · 三角形 $triangleCount"
}

/**
 * 全球壳网格生成器（纯函数，不 import 平台 SDK）。
 *
 * ## 级别怎么选
 *
 * | 级别 | 每面格数 | 顶点 | 三角形 | 格角 | 用途 |
 * | --- | --- | --- | --- | --- | --- |
 * | 3 | 8×8 | 486 | 768 | 11.25° | 最小成本；大陆轮廓出现折线 |
 * | 4 | 16×16 | 1,734 | 3,072 | 5.63° | **默认**：与代理球 L4 的 4.3° 顶点间距同量级 |
 * | 5 | 32×32 | 6,534 | 12,288 | 2.81° | 只在真机低空回望时看得出差别 |
 *
 * 选 4 而不是 3：壳的轮廓（地平线弧）由顶点间距决定，11.25° 的折线在 60° 半角时
 * 能看出"多边形边"；5.63° 的弓高是 `1 − cos(2.8°) ≈ 0.0012 × 半径`，屏幕上约 1 px。
 *
 * ## 为什么不高
 *
 * 壳是**背景**：近层不出图时才被看到。它不该占上传预算（`createWithMeshModel` 约 0.5 s/次），
 * 也不该在换级时重算 —— 一颗天体一份，会话内不重建。
 */
object TerrainShell {

    /** 默认级别（见类注释的取舍表）。 */
    const val DEFAULT_LEVEL = 4

    /**
     * 壳半径相对天体半径的比例。
     *
     * **必须小于 1**：近层地形画在天体半径上，壳若同半径就会在远处与近层同深度打架
     * （`z-fighting` 表现为地平线上一条闪烁的带状噪声）。压到 0.999 之后壳的整面都在
     * 近层之后；地球尺度下内缩 6.4 km，在 845 km 高度上对应角差 < 0.05°，看不出来。
     */
    const val RADIUS_SCALE = 0.999

    /**
     * 构建全球壳网格。
     *
     * @param field 高度场：顶点色按它的**大陆层带限**高度取生物群系色（与代理 / 近层同源）
     * @param body 天体尺度（种子决定云与色板；`hasAtmosphere` 影响光照环境项）
     * @param sunDirection 指向主星的方向（**天体固定系**，单位向量）；
     *   [DoubleVec3.ZERO] = 只有环境光
     * @param level 立方球级别（默认 [DEFAULT_LEVEL]）
     */
    fun build(
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        level: Int = DEFAULT_LEVEL,
    ): TerrainShellMesh {
        require(level in 1..MAX_LEVEL) { "壳级别必须在 1..$MAX_LEVEL，收到 $level" }
        val cells = 1 shl level
        val side = cells + 1
        val verticesPerFace = side * side
        val vertexCount = verticesPerFace * TerrainChunkKey.FACE_COUNT
        val triangleCount = 2 * cells * cells * TerrainChunkKey.FACE_COUNT

        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val colors = FloatArray(vertexCount * 3)
        val indices = IntArray(triangleCount * 3)

        // 云采样器一次建好、逐顶点复用（与周期 `SphereProxy.build` 同一份云壳）
        val clouds = CloudField.Sampler(body.seed, CloudDeck.of(AtmosphereProfile.of(body)))
        // 顶点足迹 = 一格的角宽：色板 / 云的采样必须按**这层能分辨的最小角**取，
        // 否则会采到细噪声（代理当年踩过：单点采样得到花斑）
        val footprintRad = PI / 2.0 / cells

        var vertexCursor = 0
        var indexCursor = 0
        for (face in 0 until TerrainChunkKey.FACE_COUNT) {
            val faceBase = face * verticesPerFace
            for (row in 0..cells) {
                for (column in 0..cells) {
                    val direction =
                        TerrainChunkKey.faceDirection(
                            face = face,
                            u = column.toDouble() / cells * 2.0 - 1.0,
                            v = row.toDouble() / cells * 2.0 - 1.0,
                        )
                    val base = vertexCursor * 3
                    positions[base] = direction.x.toFloat()
                    positions[base + 1] = direction.y.toFloat()
                    positions[base + 2] = direction.z.toFloat()
                    // 单位球：位置即法线
                    normals[base] = positions[base]
                    normals[base + 1] = positions[base + 1]
                    normals[base + 2] = positions[base + 2]
                    val color =
                        SphereProxy.vertexColorAt(
                            field = field,
                            body = body,
                            sunDirection = sunDirection,
                            direction = direction,
                            cloudSampler = clouds,
                            // 壳没有真实地球皮肤这一层：皮肤是逐像素 mip 采样，
                            // 壳的顶点间距（5.6°）采到的只会是平均色，与程序化色板几乎同貌
                            earthSkin = null,
                            viewDirection = DoubleVec3.ZERO,
                            skinFrame = null,
                            cloudFootprintRad = footprintRad,
                        )
                    colors[base] = color.red
                    colors[base + 1] = color.green
                    colors[base + 2] = color.blue
                    vertexCursor++
                }
            }
            // 两个三角形：`(v00, v10, v01)` 与 `(v10, v11, v01)`
            // 六个面的 `faceDirection` 都是"u 增大 × v 增大 = 向外"，所以这套绕向逐面成立
            for (row in 0 until cells) {
                for (column in 0 until cells) {
                    val v00 = faceBase + row * side + column
                    val v10 = v00 + 1
                    val v01 = v00 + side
                    val v11 = v01 + 1
                    indices[indexCursor++] = v00
                    indices[indexCursor++] = v10
                    indices[indexCursor++] = v01
                    indices[indexCursor++] = v10
                    indices[indexCursor++] = v11
                    indices[indexCursor++] = v01
                }
            }
        }
        return TerrainShellMesh(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = indices,
            level = level,
        )
    }

    /**
     * 最高级别：超过 6（64×64 每面，25 万顶点）就不是"背景壳"了，
     * 建一次的上传代价会超过它替代掉的整片地形。
     */
    const val MAX_LEVEL = 6
}
