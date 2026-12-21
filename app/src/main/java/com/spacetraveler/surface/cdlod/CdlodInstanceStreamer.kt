package com.spacetraveler.surface.cdlod

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.gpu.TerrainChunkDetailFrame
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * CDLOD **实例描述**：一个被选中的四叉树节点，交给适配层写成 `MeshInstancesResource`
 * 的一个 instance（纯数据，不 import 平台 SDK）。
 *
 * ## customData 布局（必须与 `cdlodVertex.glsl` 形参 + `CdlodVertexScene.usda`
 * `InstanceData0..12` 的 `inputs:in1` 索引严格一致，KB 06 §4.0.4 第 2 条）
 *
 * | 索引 | 内容 | 单位 / 范围 |
 * | --- | --- | --- |
 * | 0 | `face` 立方球面编号 | 0..5 |
 * | 1 | `u0` 块左下角绝对面内 u | [-1, 1] |
 * | 2 | `v0` 块左下角绝对面内 v | [-1, 1] |
 * | 3 | `step` 每格面内步长 | = 2 / 2^level / 8 |
 * | 4 | `lodStartM` morph 开始距离 | 米 |
 * | 5 | `lodEndM` morph 结束距离 | 米 |
 * | 6 | `maxBand` **已废弃**（保留槽位，恒 0） | 不再读 |
 * | 7..9 | `fineBase` 绝对 2 m 格号整数部分 | 无量纲（整数值） |
 * | 10..12 | `fineFraction` 绝对 2 m 格号小数部分 | [0, 1) |
 *
 * 7..12 是片元微法线（ADR-0034）的「局部重定基」：`fineBase + fineFraction` = 节点球面
 * 中心 `centerBodyM` 的绝对 2 m 格坐标，片元再加 `localBody / 2m` 还原绝对格号，跨节点连续。
 *
 * ## 为什么 `u0` / `step` 必须是 2 的幂倒数（位对位，无裂缝的数学来源）
 *
 * `u0 = x·2/2^level − 1`、`step = 2/2^level/8` 都是「整数 / 2 的幂」形式，且分子
 * < 2^24（level ≤ 18 时 x < 2^18），在 Float32 里**精确表示**。于是同一物理边界在
 * 粗级（`u0 + 8·step`）与细级（邻块 `u0`）算出**逐位相同**的 `u`，球面方向、高度、
 * 位置在粗/细两级严格相等 —— 这就是 §3.3 "边界无台阶"的来源（见 `cdlodVertex.glsl` 头注释）。
 *
 * @property key 节点地址（四叉树 `face/level/x/y`，稳定可复现）
 * @property centerBodyM 块**球面中心**的天体坐标（米，`centerDir × R`，不含高度）。
 *   适配层用它算 instance transform 位置 = `centerBodyM − 锚点`（floating origin）。
 * @property face 立方球面编号（customData[0]）
 * @property u0 面内起点 u（customData[1]）
 * @property v0 面内起点 v（customData[2]）
 * @property step 面内步长（customData[3]）
 * @property lodStartM morph 开始距离（customData[4]）
 * @property lodEndM morph 结束距离（customData[5]）
 * @property maxBand **已废弃**（customData[6]，保留槽位，恒 0）：频带改由 GLSL 顶点分支的
 *   逐顶点距离 `cdMaxBand(dist)` 连续决定（见 [CdlodBandBudget.maxBandForDistance]）。
 *   槽位不删是为了维持 USDA `InstanceData7..12` 的端口顺序，删掉会整体前移一位。
 * @property fineBase 绝对 2 m 格号整数部分（customData[7..9]，无量纲整数值；片元微法线重定基）
 * @property fineFraction 绝对 2 m 格号小数部分（customData[10..12]，各分量 [0,1)）
 */
data class CdlodInstanceDesc(
    val key: TerrainChunkKey,
    val centerBodyM: DoubleVec3,
    val face: Float,
    val u0: Float,
    val v0: Float,
    val step: Float,
    val lodStartM: Float,
    val lodEndM: Float,
    val maxBand: Float,
    val fineBase: DoubleVec3,
    val fineFraction: DoubleVec3,
) {
    /** 打包成 `MeshInstancesResource.Instance` 的 `customData`（长度恒 [CUSTOM_DATA_COUNT]）。 */
    fun customData(): FloatArray =
        floatArrayOf(
            face, u0, v0, step, lodStartM, lodEndM, maxBand,
            fineBase.x.toFloat(), fineBase.y.toFloat(), fineBase.z.toFloat(),
            fineFraction.x.toFloat(), fineFraction.y.toFloat(), fineFraction.z.toFloat(),
        )

    companion object {
        /** 每实例自定义数据槽位数（[CdlodVertexScene.usda] 的 `InstanceData0..12`）。 */
        const val CUSTOM_DATA_COUNT = 13

        /** 索引常量：改布局时只动这里 + USDA + GLSL 三处，别散落魔法数。 */
        const val INDEX_FACE = 0
        const val INDEX_U0 = 1
        const val INDEX_V0 = 2
        const val INDEX_STEP = 3
        const val INDEX_LOD_START = 4
        const val INDEX_LOD_END = 5
        const val INDEX_MAX_BAND = 6
        const val INDEX_FINE_BASE_X = 7
        const val INDEX_FINE_BASE_Y = 8
        const val INDEX_FINE_BASE_Z = 9
        const val INDEX_FINE_FRACTION_X = 10
        const val INDEX_FINE_FRACTION_Y = 11
        const val INDEX_FINE_FRACTION_Z = 12
    }
}

/**
 * CDLOD **单一树 runner 的纯逻辑半**（R1-D）：按需把选中的节点转成实例描述列表。
 *
 * ## 它做什么
 *
 * 1. 用 [CdlodNodeSelector] 按「距离 vs 块边长」选节点（纯函数，确定性）；
 * 2. 对每个节点算 13 个 customData 标量（含由块球面中心派生的微法线格号）。
 *
 * 它**不碰平台 SDK**：`MeshInstancesResource`、`Transform`、材质 uniform 的写入都在
 * 适配层（R1-E），本类只产出纯数据 —— 因此可脱离模拟器做 JVM 单测
 * （`modular-decoupling.mdc` §四的验金石）。
 *
 * ## floating origin 归属
 *
 * 本类产出的是**绝对天体坐标**的 [CdlodInstanceDesc.centerBodyM]（米，量级 6.4e6）。
 * "减锚点 / 减相机"的换算在顶点着色器做：那是「天体坐标 → 渲染坐标」的唯一入口，
 * 不能散落进本纯函数（`coordinate-space.mdc`：换算只做一次，位置唯一）。
 *
 * ## 驻留复用（BUG-0387）
 *
 * 每个流的种子、半径和选级参数不可变，节点集合只依赖体固相机。仅记上一次成功提交的位置，
 * 不保留第二份实例。相机移动仍按原精度选级，不用位移阈值跨过细分或地平线边界。
 *
 * @param bodySeed 天体种子（节点地址的一部分，跨会话不变）
 * @param bodyRadiusM 天体半径（米）
 * @param maxLevel 最细四叉树级别（默认 [CdlodNodeSelector.DEFAULT_MAX_LEVEL] = 18）
 * @param lodDistScale 距离分级系数（默认 [CdlodNodeSelector.LOD_DIST_SCALE] = 5，
 *   与 morph 常量约束共用）
 * @param horizonMarginRad 地平线剔除安全余量（弧度，默认 [CdlodNodeSelector.HORIZON_CULL_MARGIN_RAD]）
 */
class CdlodInstanceStreamer(
    private val bodySeed: Long,
    private val bodyRadiusM: Double,
    private val maxLevel: Int = CdlodNodeSelector.DEFAULT_MAX_LEVEL,
    private val lodDistScale: Double = CdlodNodeSelector.LOD_DIST_SCALE,
    private val horizonMarginRad: Double = CdlodNodeSelector.HORIZON_CULL_MARGIN_RAD,
) {
    init {
        require(bodyRadiusM > 0.0 && bodyRadiusM.isFinite()) { "半径必须为正有限值：$bodyRadiusM" }
        require(horizonMarginRad >= 0.0) { "horizonMarginRad 必须非负：$horizonMarginRad" }
    }

    /** 当前实例集合对应的体固相机（米）；部分提交失败或换天体后不能复用。 */
    private var residentCameraM: DoubleVec3? = null

    /**
     * 当前实例集合对应的视野前向（体固系）。
     *
     * 头显追踪有亚度抖动。与上次成功提交的夹角小于 [VIEW_AXIS_HYSTERESIS_RAD] 时复用，
     * 不把每一帧噪声当成一次重选。20° 细级缓冲比这个滞回大一个数量级，
     * 屏内地面不会因为少转 2° 就掉成粗叶子。相机位置仍要精确相等
     * （设计禁止用位移阈值判断「相机没动」）。
     */
    private var residentForwardBody: DoubleVec3? = null

    /** 前次成功提交时也已锁定停靠，才能排除下降末帧或起飞首帧的真实位移。 */
    private var residentDocked = false

    /** 自建流以来真正执行四叉树遍历的次数，含失败的提交。 */
    var selectionCount = 0L
        private set

    /** 静止时省下的遍历次数，用于区分复用与渲染停转。 */
    var reuseCount = 0L
        private set

    /** 清空实例前撤销上次凭据；即使清空失败也不能假设集合完整。 */
    fun invalidateResidency() {
        residentCameraM = null
        residentForwardBody = null
    }

    /**
     * [docked] 仅指座舱 DOCKED 位置锁。锁定期间 AU 往返仍可能改变 Double 尾数；
     * 仅当着色器收到的三轴也完全相同时复用。出舱和飞行始终按 Double 米判断。
     * [submit] 必须在整套实例就绪后才返回 true。
     *
     * @param viewForwardBody 视野前向（天体固定系，VR 头显）；零向量 = 不按视锥分级。
     *   与上次夹角超过 [VIEW_AXIS_HYSTERESIS_RAD] 才重选。锥外节点仍在列表里，只是更粗。
     */
    fun syncInstances(
        cameraBodyM: DoubleVec3,
        viewForwardBody: DoubleVec3 = DoubleVec3.ZERO,
        docked: Boolean = false,
        submit: (List<CdlodInstanceDesc>) -> Boolean,
    ): Boolean {
        val previous = residentCameraM
        val sameForward = forwardWithinHysteresis(residentForwardBody, viewForwardBody)
        val sameLockedPosition = docked && residentDocked && previous != null &&
            previous.x.toFloat() == cameraBodyM.x.toFloat() &&
            previous.y.toFloat() == cameraBodyM.y.toFloat() &&
            previous.z.toFloat() == cameraBodyM.z.toFloat()
        val sameView = (cameraBodyM == previous && sameForward) || (sameLockedPosition && sameForward)
        if (residentDocked == docked && sameView) {
            reuseCount++
            return true
        }
        // 失败也可能已增删部分实例；即使下一帧回到原位，也要重新对账。
        invalidateResidency()
        selectionCount++
        if (!submit(frameInstances(cameraBodyM, viewForwardBody))) return false
        residentCameraM = cameraBodyM
        residentForwardBody = viewForwardBody
        residentDocked = docked
        return true
    }

    /**
     * 给定相机位置，算出**这一帧该画的实例描述列表**（确定性，同输入同输出）。
     *
     * 顺序与 [CdlodNodeSelector.selectNodes] 一致：先面（0..5），面内深度优先 ——
     * 确定性，不依赖任何随机源。
     *
     * @param cameraBodyM 相机在天体坐标系里的位置（米，相对天心）
     * @param viewForwardBody 视野前向（天体固定系，VR 头显）；零向量 = 不按视锥分级
     */
    fun frameInstances(
        cameraBodyM: DoubleVec3,
        viewForwardBody: DoubleVec3 = DoubleVec3.ZERO,
    ): List<CdlodInstanceDesc> {
        val selector =
            CdlodNodeSelector(
                bodySeed = bodySeed,
                bodyRadiusM = bodyRadiusM,
                cameraBodyM = cameraBodyM,
                maxLevel = maxLevel,
                lodDistScale = lodDistScale,
                horizonMarginRad = horizonMarginRad,
                viewForwardBody = viewForwardBody,
            )
        val nodes = selector.selectNodes()
        val instances = ArrayList<CdlodInstanceDesc>(nodes.size)
        for (node in nodes) instances += describe(node)
        return instances
    }

    /**
     * 两次头显前向是否落在同一滞回桶里。
     *
     * 两者都是零向量（不分级）算相同。只有一方为零则不同。
     * 夹角余弦 ≥ [VIEW_AXIS_HYSTERESIS_COS] 才复用。
     */
    private fun forwardWithinHysteresis(previous: DoubleVec3?, next: DoubleVec3): Boolean {
        if (previous == null) return false
        val previousLen2 = previous.lengthSquared()
        val nextLen2 = next.lengthSquared()
        val previousOff = previousLen2 <= FORWARD_EPSILON
        val nextOff = nextLen2 <= FORWARD_EPSILON
        if (previousOff || nextOff) return previousOff && nextOff
        val cosine = DoubleVec3.dot(previous, next) / sqrt(previousLen2 * nextLen2)
        return cosine >= VIEW_AXIS_HYSTERESIS_COS
    }

    /** 单个节点 → 实例描述（customData 全用 Float 运算，与 GPU 位对位，见类头注释）。 */
    private fun describe(node: TerrainChunkKey): CdlodInstanceDesc {
        val gridSize = node.gridSize.toFloat()
        // 2 的幂倒数：x·2/2^level − 1 精确（x < 2^18 < 2^24），边界顶点 u 位对位一致
        val u0 = node.x * 2.0f / gridSize - 1.0f
        val v0 = node.y * 2.0f / gridSize - 1.0f
        val step = 2.0f / gridSize / CdlodSharedGrid.QUADS.toFloat()
        // morph 区间：lodEnd = 块边长 × scale，lodStart = lodEnd × (1 − zone)
        val range = CdlodMorph.morphRange(node.chunkEdgeM(bodyRadiusM), lodDistScale)
        // 频带上限已废弃（2026-12-13 连续性修复）：GLSL 顶点分支改用逐顶点距离
        // `cdMaxBand(dist)` 连续决定频带（见 [CdlodBandBudget.maxBandForDistance]），
        // 不再需要 per-instance maxBand。customData[6] 保留槽位（USDA InstanceData6 仍连线
        // 到 GLSL 的 maxBand 形参，移除会使 7..12 端口顺序前移），赋 0 占位。
        val maxBand = 0
        // 片元微法线（ADR-0034）的绝对 2 m 格号：以节点球面中心为锚点重定基。
        // `fineBase` 是 float32 精确整数（≤ 2^24），`fineFraction` ∈ [0,1) —— 与片元里
        // `ivec3(fineBase) + ivec3(floor(fineFraction + localBody/2))` 逐位还原绝对格号。
        val centerBodyM = node.centerDirection() * bodyRadiusM
        val detailFrame = TerrainChunkDetailFrame.of(centerBodyM)
        return CdlodInstanceDesc(
            key = node,
            centerBodyM = centerBodyM,
            face = node.face.toFloat(),
            u0 = u0,
            v0 = v0,
            step = step,
            lodStartM = range.lodStartM.toFloat(),
            lodEndM = range.lodEndM.toFloat(),
            maxBand = maxBand.toFloat(),
            fineBase = detailFrame.fineCellBase,
            fineFraction = detailFrame.fineCellFraction,
        )
    }

    companion object {
        /**
         * 头显前向滞回（弧度）：`2°`。
         *
         * 小于细级缓冲（20°）一个数量级：抖动不重选，真正转头仍会把细级锥跟过去。
         * 不用于相机位置。
         */
        const val VIEW_AXIS_HYSTERESIS_RAD: Double = 2.0 * kotlin.math.PI / 180.0

        /** [VIEW_AXIS_HYSTERESIS_RAD] 的余弦，复用比较时不再每帧算一次。 */
        private val VIEW_AXIS_HYSTERESIS_COS: Double = cos(VIEW_AXIS_HYSTERESIS_RAD)

        /** 前向长度平方低于此值视为「未提供视轴」（关闭视锥分级）。 */
        private const val FORWARD_EPSILON = 1e-12
    }
}
