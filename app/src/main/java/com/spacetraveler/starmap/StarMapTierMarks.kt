package com.spacetraveler.starmap

import com.spacetraveler.universe.WarpTargetKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 星图三层结构的**形态标记**：星系团 / 星系 / 行星系用三种不同的几何，不靠文字。
 *
 * ## 为什么必须靠形态（而不是名字）
 *
 * 星图缩到最远档时，一个群（星系团区域）只有 1–2 像素，行星系连光点都被抽稀掉；
 * 文字标签在这个尺度上根本放不下，而且星表层是生成物，名字本身就是虚拟编号
 * （`VirtualDesignation`）。玩家要能一眼区分"这是一团、一个星系，还是一个行星系"，
 * 只能靠**形状**：三个角 / 六条边 / 四角括号的差别在十几像素上仍然认得出。
 *
 * ## 三个形状与它们的判据
 *
 * | 层级 | 形状 | 笔画 | 段数 | 为什么这个形状 |
 * | --- | --- | --- | --- | --- |
 * | 星系团 | 四角折角括号（开口朝圆心） | 4 | 8 | "包围"语义：一团里有很多成员，括号表示范围 |
 * | 星系 | 六边形环 | 1（闭合） | 6 | 盘状结构的抽象轮廓，段数介于三角与括号之间 |
 * | 行星系 | 三角环 | 1（闭合） | 3 | 最少边的闭合环 = 最小的可锁层级 |
 *
 * 段数 8 / 6 / 3 两两不同，所以"形状不同"可以写成断言（见 `StarMapTierMarksTest`），
 * 不需要靠人眼。
 *
 * ## 坐标
 *
 * 全部是**单位半径**的标记局部坐标（x 右、y 上，与实体局部 +Z 朝向眼睛对应），
 * 由适配层缩放到 [RETICLE_GAP_RATIO] × 瞄准圈半径。标记落在瞄准圈**外面**：
 * 圈本身表示"瞄准在这里"，标记表示"这一层的目标长什么样"，两者不重叠。
 */
enum class StarMapTierShape(
    /** 日志与读数里的中文名（设计名：星系团 / 星系 / 行星系）。 */
    val label: String,
) {

    /** 星系团区域：四角折角括号。 */
    CLUSTER_BRACKETS("星系团"),

    /** 星系：六边形环。 */
    GALAXY_HEXAGON("星系"),

    /** 行星系：三角环。 */
    SYSTEM_TRIANGLE("行星系"),
}

/**
 * 三层形态标记的**唯一判定入口**与几何来源（纯函数，零 SDK 依赖）。
 *
 * ## 为什么判定要收在一处
 *
 * "现在该画哪个形状"有两个输入：锁定的目标层级、以及当前缩放层级。
 * 如果适配层自己写 `if (locked != null)`、面板再写一份，两处必然漂移；
 * 而且"锁了星系却还画行星系的标记"这种错误不会报错，只能靠人眼看出来。
 * 所以判定只在这里，适配层只负责把 [shapeOf] 的结果变成网格。
 *
 * ## 选择规则
 *
 * 1. 锁定的目标是三层结构之一（星系团 / 星系 / 行星系）→ 用**目标**的层级。
 * 2. 锁定的是星体（恒星 / 行星等）或未锁定 → 用**当前缩放层级**（[StarMapLevel]）。
 *
 * 第 2 条是有意的：未锁定时标记表示"你正在看哪一层"，锁上三层目标后表示"锁到哪一层"。
 * 两种语义共用同一套形状，玩家不需要记两套图例。
 */
object StarMapTierMarks {

    /**
     * 标记半径 / 瞄准圈半径。
     *
     * 1.26：瞄准圈外径 = 1.0，标记内侧（括号的臂根）在 0.81 × 1.26 = 1.012，
     * 刚好贴在圈外；六边形与三角环在 0.86 / 0.90 × 1.26 = 1.08 / 1.13，
     * 不会压到圈线（圈线宽约 0.2 × 半径）。
     */
    const val RETICLE_GAP_RATIO: Float = 1.26f

    /**
     * 标记线宽（半宽）/ 标记半径。
     *
     * 0.030：标记半径约 10 mm 时线宽约 0.6 mm，0.5 m 视距下约 1 像素；
     * 再细在模拟器上会断续，再粗三角与六边形会被读成同一团。
     */
    const val LINE_HALF_WIDTH_RATIO: Float = 0.030f

    /** 括号的角位置（单位半径，x 与 y 同值）。 */
    private const val BRACKET_CORNER: Float = 0.70f

    /** 括号每条臂的长度（单位半径）。 */
    private const val BRACKET_ARM: Float = 0.30f

    /** 六边形环半径（单位半径）。 */
    private const val HEXAGON_RADIUS: Float = 0.86f

    /** 三角环半径（单位半径）。 */
    private const val TRIANGLE_RADIUS: Float = 0.90f

    /**
     * 锁定目标 → 形态。
     *
     * 只有三层结构有标记；星体（恒星 / 行星 / 矮行星 / 致密残骸）返回 `null`，
     * 由调用方退回 [shapeOfLevel] —— 星体不参与跃迁层级，给它一个第四种形状会让图例变成四档。
     *
     * @param kind 锁定目标的种类；`null` = 未锁定
     */
    fun shapeOfKind(kind: WarpTargetKind?): StarMapTierShape? = when (kind) {
        WarpTargetKind.GALAXY_CLUSTER -> StarMapTierShape.CLUSTER_BRACKETS
        WarpTargetKind.GALAXY -> StarMapTierShape.GALAXY_HEXAGON
        WarpTargetKind.PLANETARY_SYSTEM -> StarMapTierShape.SYSTEM_TRIANGLE
        else -> null
    }

    /**
     * 缩放层级 → 形态（未锁定 / 锁着星体时用）。
     *
     * 三个 [StarMapLevel] 与三层目标一一对应，所以这里不需要"猜"。
     *
     * @param level 当前视半径所属的层级
     */
    fun shapeOfLevel(level: StarMapLevel): StarMapTierShape = when (level) {
        StarMapLevel.CLUSTER_REGION -> StarMapTierShape.CLUSTER_BRACKETS
        StarMapLevel.GALAXY -> StarMapTierShape.GALAXY_HEXAGON
        StarMapLevel.PLANETARY_SYSTEM -> StarMapTierShape.SYSTEM_TRIANGLE
    }

    /**
     * 本帧该画哪个形态（判定规则见类注释）。
     *
     * @param lockedKind 锁定目标的种类；`null` = 未锁定
     * @param level 当前缩放层级
     */
    fun shapeOf(lockedKind: WarpTargetKind?, level: StarMapLevel): StarMapTierShape =
        shapeOfKind(lockedKind) ?: shapeOfLevel(level)

    /**
     * 形态 → 线段表（单位半径）。
     *
     * 每条线段 4 个浮点：`x0, y0, x1, y1`，首尾相接的线段共享端点（见闭合形状的判据）。
     * 返回值顺序固定，所以网格顶点顺序与日志读数可以逐次对比。
     *
     * @param shape 形态
     */
    fun strokesOf(shape: StarMapTierShape): List<FloatArray> = when (shape) {
        StarMapTierShape.CLUSTER_BRACKETS -> bracketStrokes()
        StarMapTierShape.GALAXY_HEXAGON -> ringStrokes(vertices = 6, radius = HEXAGON_RADIUS)
        StarMapTierShape.SYSTEM_TRIANGLE -> ringStrokes(vertices = 3, radius = TRIANGLE_RADIUS)
    }

    /**
     * 一行读数（日志 / `starmap status` 用）：`四角括号 8 段` 这类**可核对**的量。
     *
     * @param shape 形态
     */
    fun describe(shape: StarMapTierShape): String =
        "${describeShapeName(shape)} ${strokesOf(shape).size} 段"

    /** 形状的中文几何名（日志用，区别于层级名 [StarMapTierShape.label]）。 */
    fun describeShapeName(shape: StarMapTierShape): String = when (shape) {
        StarMapTierShape.CLUSTER_BRACKETS -> "四角括号"
        StarMapTierShape.GALAXY_HEXAGON -> "六边形环"
        StarMapTierShape.SYSTEM_TRIANGLE -> "三角环"
    }

    /** 闭合形状必为 `true`：括号是四段离散的折角，其余是整圈。 */
    fun isClosed(shape: StarMapTierShape): Boolean = shape != StarMapTierShape.CLUSTER_BRACKETS

    /**
     * 四角折角括号：每个角两条臂，臂从角点朝**圆心方向**折回。
     *
     * 坐标：角在 `(±0.70, ±0.70)`（半径 0.99，仍在单位半径内 —— 适配层会把整个标记
     * 缩放到间隙半径，端点越界会让标记超出固定包围盒 1.05），横臂到 `(±0.40, ±0.70)`，
     * 竖臂到 `(±0.70, ±0.40)`。于是括号围住的是中央的方形区域，而缺口朝向四个正方向
     * —— 与闭合环一眼可分。
     */
    private fun bracketStrokes(): List<FloatArray> {
        val strokes = ArrayList<FloatArray>(8)
        for (signX in intArrayOf(-1, 1)) {
            for (signY in intArrayOf(-1, 1)) {
                val cornerX = signX * BRACKET_CORNER
                val cornerY = signY * BRACKET_CORNER
                // 横臂：从角点向圆心一侧收回
                strokes += floatArrayOf(cornerX - signX * BRACKET_ARM, cornerY, cornerX, cornerY)
                // 竖臂：同上
                strokes += floatArrayOf(cornerX, cornerY - signY * BRACKET_ARM, cornerX, cornerY)
            }
        }
        return strokes
    }

    /**
     * 正多边形环（首尾相连）。
     *
     * 第一个顶点放在 +Y（正上方），之后顺时针排 —— 与"上"的定义一致，
     * 三角与六边形在截图里都有一条水平底边（三角朝上）或对称轴（六边形）。
     *
     * @param vertices 边数（3 = 三角环，6 = 六边形环）
     * @param radius 顶点到圆心距离（单位半径）
     */
    private fun ringStrokes(vertices: Int, radius: Float): List<FloatArray> {
        require(vertices >= 3) { "正多边形至少三条边：$vertices" }
        val points = ArrayList<Pair<Float, Float>>(vertices)
        for (index in 0 until vertices) {
            val angle = PI / 2.0 - 2.0 * PI * index / vertices
            points += (cos(angle) * radius).toFloat() to (sin(angle) * radius).toFloat()
        }
        val strokes = ArrayList<FloatArray>(vertices)
        for (index in 0 until vertices) {
            val from = points[index]
            val to = points[(index + 1) % vertices]
            strokes += floatArrayOf(from.first, from.second, to.first, to.second)
        }
        return strokes
    }
}
