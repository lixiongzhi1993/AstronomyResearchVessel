package com.spacetraveler.universe.adapter

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVector3
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * **地面太阳盘**的网格：一个不用贴图的径向衰减圆盘（BUG-0216 的修复）。
 *
 * ## 为什么不用贴图（这是本文件存在的唯一理由）
 *
 * 第一版是"4 顶点四边形 + `sharedBodyImpostorTexture()`"。实测（2026-11-28 模拟器，
 * 地球 −30°/273°、`sun phase 30`、相机精确对准 `SUN-DISK` 打印的 Stage 方向、`ship off`）：
 * 实体在、`ModelComponent.isVisible = true`、基色满亮、方向与相机 `forward` 逐位吻合，
 * 但画面**一个像素都没有**；把 `setBaseColorTexture(...)` 那一行注释掉、其余一字不改再装，
 * 同机位立刻出现一块 34×20 px 的实心亮块。
 *
 * 所以根因是平台行为，不是本项目的参数：**给这类 `UnlitMaterial` 绑基色贴图之后，
 * 这个实体整批不画**。同一现象在云团粒子层上已经量过一整张 A/B 表
 * （`surface/adapter/CloudPuffMesh.kt` 文件头：绑贴图 4 种组合全部 0.0x，不绑 15.94）。
 * 云团当时的选择是"软边改成几何做"，太阳盘照同一条路走：
 * 圆面 / 亮边 / 外发光全部由**顶点色**承担，网格是一条环形扇面。
 *
 * ## 形状取自同一条曲线，不是另画一套
 *
 * 每个顶点的强度直接读 [bodyImpostorIntensityAt]（归一化半径 = `到圆心的距离 / 四边形半边长`）：
 * 圆面内部临边昏暗、圆面边缘压到发光强度、外侧二次幂衰减到 0。
 * 于是 T1 天体圆面、T2 片元日盘、T3 地面太阳盘用的仍是**一条外形曲线**（V7 的口径），
 * 换的只是"这条曲线的采样点落在顶点上还是纹素上"。
 *
 * ## 几何结构
 *
 * | 部分 | 半径（以**物理圆面半径**为单位） | 作用 |
 * | --- | --- | --- |
 * | 圆心 + 扇形 | 0 | 圆面中心（强度 1） |
 * | 圆面环 | [SUN_DISK_DISC_RING_SHARES] | 临边昏暗的采样点 |
 * | 亮边过渡 | 1.0 | 物理角半径 —— 太阳的**可见圆面边界** |
 * | 发光环 | [SUN_DISK_GLOW_RING_SHARES] | 二次幂衰减到四边形边界（`BODY_HALO_SCALE`） |
 *
 * 环数按"屏幕上这条曲线有多陡"定：太阳贴地时圆面直径约 13 px，圆面内部只分得到
 * 几个像素，所以圆面内 4 圈、发光 3 圈；总顶点 1 + 24 × 7 = 169，一次 draw call。
 *
 * ## 坐标系
 *
 * 顶点方向是本函数的 `direction`（**ENU**，与 `showSunDisk` 的入参同一系），
 * 切平面基取 [discBasisOf]（与天体圆面同一实现）。整块几何随后由调用方按
 * `ENU → Stage` 的四元数旋转 —— 所以这里烘的是方向，不是姿态。
 *
 * @param direction 太阳方向（ENU，单位向量；零向量会让 `discBasisOf` 抛异常，调用方已归一化）
 * @param halfAngleDeg 太阳**物理**半角（度）
 * @param radiusM 四边形所在球半径（米）。与 [bodyImpostorBoundingBox] 的入参必须同一个值
 * @param red / green / blue 基色调（线性光 0–1，逐顶点乘强度；加法混合下即"加多少光"）
 * @return 可直接喂给 `createBodyImpostorMesh(model, radiusM)` 的模型
 */
fun createSunDiskMeshModel(
    direction: Vec3,
    halfAngleDeg: Float,
    radiusM: Float,
    red: Float,
    green: Float,
    blue: Float,
): MeshModel {
    val view = direction.toVector3().normalize()
    val (tangent, bitangent) = discBasisOf(view)
    val center = view.times(radiusM)
    // 朝球心：与星点 / 天体圆面同一约定（材质关剔除，这里只保证法线可用）
    val normal = view.times(-1f)
    // 物理圆面半径（米）：四边形半径是它的 BODY_HALO_SCALE 倍
    val discRadiusM =
        (tan(Math.toRadians(halfAngleDeg.toDouble())) * radiusM).toFloat()

    // 环半径（以圆面半径为单位）：圆面内 4 圈 + 发光 3 圈，最后一圈正好是四边形边界
    val ringShares = SUN_DISK_DISC_RING_SHARES + SUN_DISK_GLOW_RING_SHARES
    val vertexBudget = 1 + SUN_DISK_SECTOR_COUNT * ringShares.size

    val positions = ArrayList<Vector3>(vertexBudget)
    val normals = ArrayList<Vector3>(vertexBudget)
    val colors = ArrayList<Color4>(vertexBudget)
    val indices = ArrayList<Int>(SUN_DISK_SECTOR_COUNT * (1 + 2 * ringShares.size))

    val centerIndex = positions.size
    positions += center
    normals += normal
    colors += Color4(red, green, blue, 1f)

    val ringStartIndices = IntArray(ringShares.size)
    ringShares.forEachIndexed { ringIndex, share ->
        ringStartIndices[ringIndex] = positions.size
        val ringRadiusM = discRadiusM * share
        // 归一化半径：0 = 圆心，1 = 四边形边界（`1 / BODY_HALO_SCALE` 处是圆面边缘）
        val intensity = bodyImpostorIntensityAt(share / BODY_HALO_SCALE)
        for (sector in 0 until SUN_DISK_SECTOR_COUNT) {
            val angle = sector.toFloat() / SUN_DISK_SECTOR_COUNT * TWO_PI
            val offsetTangent = ringRadiusM * cos(angle)
            val offsetBitangent = ringRadiusM * sin(angle)
            positions += center.plus(tangent.times(offsetTangent)).plus(bitangent.times(offsetBitangent))
            normals += normal
            colors += Color4(red * intensity, green * intensity, blue * intensity, 1f)
        }
    }

    // 圆心扇形
    val firstRing = ringStartIndices[0]
    for (sector in 0 until SUN_DISK_SECTOR_COUNT) {
        indices += centerIndex
        indices += firstRing + sector
        indices += firstRing + (sector + 1) % SUN_DISK_SECTOR_COUNT
    }
    // 环与环之间：绕向与天体圆面一致（+T → +B 为逆时针）
    for (ringIndex in 0 until ringShares.size - 1) {
        val inner = ringStartIndices[ringIndex]
        val outer = ringStartIndices[ringIndex + 1]
        for (sector in 0 until SUN_DISK_SECTOR_COUNT) {
            val innerCurrent = inner + sector
            val innerNext = inner + (sector + 1) % SUN_DISK_SECTOR_COUNT
            val outerCurrent = outer + sector
            val outerNext = outer + (sector + 1) % SUN_DISK_SECTOR_COUNT
            indices += innerCurrent
            indices += outerCurrent
            indices += outerNext
            indices += innerCurrent
            indices += outerNext
            indices += innerNext
        }
    }

    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/** 绕圆心的扇区数。
 *
 * 24：太阳贴地时圆面直径约 13 px，一格 15° 对应临边约 1.7 px —— 再密只是加顶点。
 * 恒星逼近（圆面几百像素）时同一张盘也够：24 边的内接多边形在 300 px 的盘上偏差 < 1 px。
 */
internal const val SUN_DISK_SECTOR_COUNT = 24

/**
 * 圆面内部的环半径（以圆面半径为单位）。
 *
 * 最后一格 **1.0** 就是物理角半径：它是"太阳有多大"的唯一边界，
 * 缺了它圆面会一路亮到发光环里，看起来比 `SUN-DISK` 报的半角大一圈。
 */
internal val SUN_DISK_DISC_RING_SHARES = floatArrayOf(0.35f, 0.65f, 0.85f, 1f)

/**
 * 圆面之外的发光环半径（以圆面半径为单位）。
 *
 * 最后一格必须是 [BODY_HALO_SCALE]：那是四边形边界，也是 [bodyImpostorIntensityAt]
 * 归零的位置。少放一圈会让四边形四角留下硬边。
 */
internal val SUN_DISK_GLOW_RING_SHARES = floatArrayOf(1.3f, 1.8f, BODY_HALO_SCALE)

/** 2π：一圈的角度。 */
private const val TWO_PI = (Math.PI * 2.0).toFloat()
