package com.spacetraveler.surface.gpu

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.SurfaceClimate

/**
 * T3 地形块片元着色器（`terrainChunk.glsl`）的**全部参数**，纯数据、零平台类型。
 *
 * ## 为什么要有这一层
 *
 * 着色器的 28 个端口不能散在调用点里：端口顺序写错一位不会报错，只会画错一块地
 * （`inputs:Default_N` 是按**声明顺序**映射到 GLSL 形参的，见 KB 06 §4.0.4）。
 * 所以参数先在这里定型，再由 `TerrainMeshPool` 按固定顺序写进材质。
 * 领域层只看这个数据类，不 import 任何 `com.pico.spatial.*`。
 *
 * ## 与 CPU 顶点色烘焙的关系
 *
 * F1 阶段本类与 `SurfaceColorizer` / `TerrainChunkMeshBuilder.colorOf` **并行存在**
 * （组合根开关二选一）：片元路径的 `sunDirectionBody` / `seaLevel01` / `amplitudeM` /
 * `viewDistanceM` / `hasAtmosphere` 与顶点色路径同源同值，保证两条路径 A/B 时昼夜相位、
 * 色板、雾的饱和距离一致。F2 删顶点色烘焙后，本类成为唯一入口。
 *
 * ## 坐标系（与 `terrainChunk.glsl` 文件头一致）
 *
 * 所有方向量都是**天体坐标系（body frame）**：`ChunkMesh.normals` 来自
 * `TerrainHeightField.normalAt`（天体坐标单位法线），而 object 空间法线 = 这些原始数据，
 * 所以太阳 / 锚点方向必须与它同框。`eyeOffsetFromAnchorBody` 是「观察者位置 − 块锚点」
 * 的 body frame 向量（CPU 侧 double 相减后转 float，不把 6.4e6 大数带进片元）。
 *
 * @param sunDirectionBody 指向主星的方向（天体坐标系，单位）
 * @param anchorDirectionBody 块中心方向（天体坐标系，单位），还原高度的径向分量
 * @param anchorHeightM 块中心高度（米，相对海平面），高度基线。**海面块仍传真实海床高**：
 *   压成海面的块（`ChunkMesh.isSeaSurfaceBlock`）几何径向分量恒为 0，水深只能由它给出
 *   （片元 `heightM = anchorHeightM + 0` ⇒ 走水面分支，`depthM = −heightM`）。传 0 会让
 *   海面被判成"0 m 高的平地"，水面分支不执行（BUG-0153）
 * @param eyeOffsetFromAnchorBody 观察者位置 − 块锚点（天体坐标系，米），距离雾的输入。
 *   这里的**块锚点**是网格实际使用的那个（海面块在水面），否则雾会按 4.5 km 算
 * @param palette 外观色板（线性光，通常 5 段；不足 5 段由 [of] 补齐）
 * @param seaLevel01 海平面在色板里的归一化位置（0–1）
 * @param amplitudeM 高程振幅（米，3σ），heightRatio 的分母
 * @param viewDistanceM 本带视距（米），雾在 0.6× 处饱和
 * @param hasAtmosphere 是否有大气（影响环境光强度与天空色）
 * @param invTwoRadiusM 曲率项 `1/(2R)`（1/米）。片元用它把「切平面径向分量」还原成球面高度：
 *   `h ≈ anchorHeight + dot(fragPos, anchorDir) + ρ²/(2R)`。**不许**改传 `radiusM`
 *   （6.4e6 进片元就会被量化，ADR-0003 §2.2.1 / 本方案 §9 禁止项）
 * @param detailFrame 反照率细节 / 微法线的绝对整数格坐标基准（见 [TerrainChunkDetailFrame]）
 * @param detailSeed 细节噪声种子（0–16777215，float32 可精确表示；CPU 侧取低 24 位）
 * @param daySky 白昼天空色（线性光，按气候档取 `GroundSkyPalette.daySkyOf`）：
 *   雾的饱和目标。夜面 / 无大气由着色器按太阳高度混向夜面色，所以这里传**满白昼**那一档，
 *   不要预先调暗。写死地球蓝的后果：火星地面被雾拉成青绿色（2026-11-18）。
 * @param horizonUv 地平线图的取样基（地形自阴影）。`null` = 这个块不查自阴影：
 *   材质保留 `.usda` 里的默认基向量、贴图槽保持占位图（全 0 ⇒ 仰角 0° ⇒ 无阴影），
 *   与"这个功能不存在"逐像素一致（设计文档 §5 的 L0/L1 降级）。
 * @param hasLiquidWater 这个天体是否有**液态水海洋**（`SurfaceClimate.hasLiquidWater`）：
 *   只影响水面分支的开关。`false` ⇒ 片元永远走 `albedo × lightFactor`（陆地位）。
 *   为什么必须有这个端口：旧判据只有 `heightM < 0`，而"低于基准面"不等于"有海"——
 *   火星基准面在 −1667.9 m，视场内整片地面都被判成深水，水面分支不含自阴影，
 *   于是地平线图算对了画面却逐像素不变（2026-11-19 B1 卡点，BUG-0142）。
 * @param usesVertexAlbedo 是否用**顶点色里的真实反照率**当底色（地形生成途径
 *   `TerrainRelief.usesRealAlbedo`）。`false` ⇒ 片元完全忽略顶点色，走程序化色板，
 *   与加这个端口之前逐像素一致。**只替换底色**：岩石化 / 峰顶 / 细节 / 假 AO /
 *   光照 / 雾照旧作用在它上面 —— 否则 87 m 带边界上（T2 贴图 ↔ T3 片元）会跳色。
 */
data class TerrainChunkShaderParams(
    val sunDirectionBody: DoubleVec3,
    val anchorDirectionBody: DoubleVec3,
    val anchorHeightM: Double,
    val eyeOffsetFromAnchorBody: DoubleVec3,
    val palette: List<PaletteColor>,
    val seaLevel01: Double,
    val amplitudeM: Double,
    val viewDistanceM: Double,
    val hasAtmosphere: Boolean,
    val invTwoRadiusM: Double,
    val detailFrame: TerrainChunkDetailFrame,
    val detailSeed: Double,
    val daySky: PaletteColor,
    val horizonUv: HorizonUvBasis? = null,
    val hasLiquidWater: Boolean = true,
    val usesVertexAlbedo: Boolean = false,
    /**
     * 载具照明灯（船）相对**本块锚点**的位置（天体坐标系，米）。
     *
     * 默认 [DoubleVec3.ZERO] 表示"灯就在块锚点上"，此时 [lampGain] 默认 0 ⇒ 灯是关的，
     * 所以缺省值与"这个端口不存在"逐像素一致。产品路径由 `TerrainSurfaceRig`
     * 每帧按"观察者 − 块锚点"写入（见 `TerrainMeshPool.setShipLamp`）。
     */
    val lampOffsetFromAnchorBody: DoubleVec3 = DoubleVec3.ZERO,
    /**
     * 载具照明灯增益（0 = 关灯，产品默认 `ShipLamp.DEFAULT_GAIN`）。
     *
     * 与 [lampOffsetFromAnchorBody] 分开传：灯心随船逐帧变，增益只在调试扫值 / 开关时变，
     * 两个端口分开写才能"动一个不重写另一个"。
     */
    val lampGain: Double = 0.0,
) {
    companion object {
        /** 色板段数上限（着色器按 5 段写死：`p0..p4`）。 */
        private const val PALETTE_SLOTS = 5

        /**
         * 把色板补齐 / 截断到 [PALETTE_SLOTS] 段。
         *
         * 与 [PlanetSurfaceRecipe.padPalette] 同一个语义：着色器按 5 段写死，
         * 少于 5 段时复制最后一段占位，多于 5 段时丢掉末尾（当前预置都是 5 段，只是兜底）。
         */
        fun padPalette(palette: List<PaletteColor>): List<PaletteColor> {
            if (palette.isEmpty()) {
                return List(PALETTE_SLOTS) { PaletteColor(0.5, 0.5, 0.5) }
            }
            val padded = palette.take(PALETTE_SLOTS).toMutableList()
            while (padded.size < PALETTE_SLOTS) padded.add(padded.last())
            return padded
        }
    }
}
