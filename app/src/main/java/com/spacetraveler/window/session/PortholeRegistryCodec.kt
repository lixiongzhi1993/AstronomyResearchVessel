package com.spacetraveler.window.session

import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.FrameProfile
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.MAX_SIDE_COUNT
import com.spacetraveler.window.shape.MIN_SIDE_COUNT
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.Shape2D
import kotlin.math.abs

/**
 * 一次落盘的舷窗快照：全部记录 + 下一个可用 id。
 *
 * 为什么 id 分配器也要存：`PortholeRegistry` 的 id 单调递增、不复用（便于日志追踪）。
 * 只存记录的话，重启后 `nextId` 从 1 开始，新建的窗会撞上已恢复的旧 id ——
 * 注册表按 id 覆盖，表现是"新建一扇，另一扇消失了"。
 *
 * @param records 全部舷窗（顺序即创建顺序）
 * @param nextId 下一个可分配的 id（必须大于所有记录的 id）
 * @param version 这份快照是**哪个版本写**的（v1 没有"自动铺的窗"标记，见
 *   [PortholeRegistryCodec.VERSION]）。恢复自愈只在 `version >= 2` 时才信任
 *   `autoInstalled` 字段，v1 的存档要额外用"唯一一扇窗 + 放不进任何墙"这两条几何证据兜底。
 */
data class PortholeSnapshot(
    val records: List<PortholeRecord>,
    val nextId: Long,
    val version: Int = PortholeRegistryCodec.VERSION,
)

/**
 * [PortholeSnapshot] 的文本编解码（纯函数，JVM 可测）。
 *
 * ## 为什么整份存成一段文本
 *
 * 舷窗是"一份整体布置"：状态、墙面、重心、几何必须同时成立。拆成十几个偏好键之后，
 * 写一半被杀进程会留下自相矛盾的存档（墙是新的、形状是旧的），而每个键单独看都合法。
 * 整段文本 + 版本行，要么整份有效，要么整份作废、回默认布置。
 *
 * ## 格式
 *
 * ```
 * v=2
 * next=7
 * w=3;REAL;MEDIUM;BLACK;0.01;-0.11
 * auto=1
 * host=8383749;2.40;1.30
 * out=27;0.1;0.2;0.3;0.2;...
 * end
 * w=4;EDITING;THIN;RED;0.0;-0.2
 * sh=poly;6;0.0;-0.2;0.26;0.0
 * end
 * ```
 *
 * - `v=` 必须是第一个非空行；版本不认识就整份拒绝（不"缺几个键就用默认值"）。
 * - **v1 仍可读**：v1 的记录没有 `auto=` 行，一律读成"玩家画的"（`autoInstalled = false`）；
 *   恢复自愈另有几何兜底，见 `PortholeSnapshot.version`。
 * - 一条记录从 `w=` 开始、到 `end` 结束；`auto=` / `host=` / `sh=` / `out=` 只属于当前记录。
 * - `auto=1` 表示这扇窗是程序自动铺的（默认整墙窗 / 后舷窗），允许"放不进当前墙就重铺"。
 * - `REAL` 窗只有 `out=`（外轮廓），虚拟窗只有 `sh=`（图元列表），与 [PortholeRecord] 的约定一致。
 * - 未知键、缺 `end`、重复 id、非有限数字一律**整份拒绝**：宁可回默认布置，
 *   也不要恢复出一半舷窗 —— 玩家看到"少了一扇"比"回到出厂"更难解释。
 *
 * ## 数值上限（防止被改坏的存档造出巨大网格）
 *
 * 坐标 / 半径上限 [MAX_COORDINATE_M] = 50 m，椭圆采样段数上限 [MAX_SEGMENT_COUNT]。
 * 舱内布置量级是米，50 m 已经远超任何真实房间；超限说明文件不是我们写的。
 */
object PortholeRegistryCodec {

    /**
     * 当前版本号。字段增删必须 +1，并在 [decode] 里写清旧版本怎么处理。
     *
     * - v1：记录头 + 可选的墙面行 + 图元行 / 轮廓行；
     * - v2（2026-12-10）：记录内新增可选行 `auto=1`（程序自动铺的窗），见 [PortholeRecord.autoInstalled]。
     *   v1 存档照常读，`autoInstalled` 读成 `false`。
     */
    const val VERSION: Int = 2

    /** 能读的最老版本：v1 没有自动窗标记，恢复自愈改用几何证据（见 `PortholeSnapshot.version`）。 */
    const val MIN_READABLE_VERSION: Int = 1

    /**
     * 从哪个版本开始，记录里会写 `auto=1`（程序自动铺的窗）。
     *
     * 恢复自愈判"这份存档是否缺少自动窗标记"时必须用**这个常量**，不能用 [VERSION]：
     * 后者将来还会涨（每加一个字段就 +1），用 `version < VERSION` 会把"格式更老但已有
     * `auto=` 行"的存档误判成遗留存档，从而把玩家画的窗当成自动窗丢弃。
     */
    const val AUTO_FLAG_VERSION: Int = 2

    /** 单份快照最多存多少扇窗。产品布置是个位数，64 足够；超限视为坏文件。 */
    const val MAX_RECORDS: Int = 64

    /** 单扇窗最多存多少个图元（平板一次叠一块，8 已经很多）。 */
    const val MAX_SHAPES_PER_RECORD: Int = 8

    /** 轮廓 / 凸包最多存多少个顶点。整墙标点窗实测约 27 点，256 足够。 */
    const val MAX_OUTLINE_POINTS: Int = 256

    /** 坐标与半径的绝对值上限（米）。见类型注释「数值上限」。 */
    const val MAX_COORDINATE_M: Float = 50f

    /** 椭圆采样段数下限：低于 8 段画出的是多边形而不是椭圆（与 `EllipseShape` 的 `require` 一致）。 */
    const val MIN_SEGMENT_COUNT: Int = 8

    /** 椭圆采样段数上限：96 段已经看不出棱，512 是坏文件。 */
    const val MAX_SEGMENT_COUNT: Int = 512

    /**
     * 恢复时允许墙面尺寸与存档差多少（米）。
     *
     * 房间扫描每次有几厘米抖动：重心恰好落在墙边时，若按逐位比较会莫名"脱离墙面"。
     * 5 cm 以内视为同一面墙仍在承载，超出才判定重心出墙（ADR-0006 D10）。
     */
    const val RESTORE_WALL_SLACK_M: Float = 0.05f

    private const val RECORD_PREFIX = "w="
    private const val HOST_PREFIX = "host="
    private const val AUTO_PREFIX = "auto="
    private const val SHAPE_PREFIX = "sh="
    private const val OUTLINE_PREFIX = "out="
    private const val NEXT_PREFIX = "next="
    private const val RECORD_END = "end"
    private const val SEPARATOR = ';'

    /**
     * 把一份快照编码成可持久化的文本。
     *
     * @param records 全部舷窗
     * @param nextId 下一个可用 id；小于等于最大 id 时会被抬到 `最大 id + 1`
     * @return 多行文本（以换行结尾）
     */
    fun encode(records: List<PortholeRecord>, nextId: Long): String {
        val safeNext = maxOf(nextId, (records.maxOfOrNull { it.id } ?: 0L) + 1L)
        return buildString {
            append("v=").append(VERSION).append('\n')
            append(NEXT_PREFIX).append(safeNext).append('\n')
            for (record in records) {
                append(RECORD_PREFIX)
                append(record.id).append(SEPARATOR)
                append(record.state.name).append(SEPARATOR)
                append(record.style.thickness.name).append(SEPARATOR)
                append(record.style.color.name).append(SEPARATOR)
                append(record.anchor.x).append(SEPARATOR)
                append(record.anchor.y)
                if (record.style.profile != FrameProfile.RECTANGLE) append(SEPARATOR).append(record.style.profile.name)
                append('\n')
                if (record.autoInstalled) append(AUTO_PREFIX).append(1).append('\n')
                record.host?.let { host ->
                    append(HOST_PREFIX)
                    append(host.planeId.value).append(SEPARATOR)
                    append(host.halfWidthM).append(SEPARATOR)
                    append(host.halfHeightM)
                    (host.spatialFrame ?: host.mountedFrame)?.let { frame ->
                        for (v in listOf(frame.originM, frame.rightAxis, frame.upAxis, frame.normalAxis)) {
                            append(SEPARATOR).append(v.x).append(SEPARATOR).append(v.y).append(SEPARATOR).append(v.z)
                        }
                        if (host.spatialFrame == null) append(SEPARATOR).append("wall")
                    }
                    append('\n')
                }
                record.shapes.forEach { shape -> appendShape(this, shape) }
                if (record.outline.isNotEmpty()) {
                    append(OUTLINE_PREFIX).append(record.outline.size)
                    record.outline.forEach { point ->
                        append(SEPARATOR).append(point.x).append(SEPARATOR).append(point.y)
                    }
                    append('\n')
                }
                append(RECORD_END).append('\n')
            }
        }
    }

    /**
     * 解码；任何一处不可信都返回 `null`（调用方回默认布置并记日志）。
     *
     * @param text 落盘文本（可能为空 / 被截断 / 被人手改过）
     */
    fun decode(text: String?): PortholeSnapshot? {
        if (text.isNullOrBlank()) return null
        var version: Int? = null
        var nextId: Long? = null
        val records = ArrayList<PortholeRecord>()
        var builder: RecordBuilder? = null
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (version == null) {
                // 第一个非空行必须是版本行：它决定后面所有行的解释方式
                if (!line.startsWith("v=")) return null
                version = line.removePrefix("v=").toIntOrNull() ?: return null
                if (version !in MIN_READABLE_VERSION..VERSION) return null
                continue
            }
            when {
                line.startsWith(NEXT_PREFIX) -> {
                    if (nextId != null) return null
                    nextId = line.removePrefix(NEXT_PREFIX).toLongOrNull() ?: return null
                }
                line.startsWith(RECORD_PREFIX) -> {
                    // 上一条还没 end：文件被截断过
                    if (builder != null) return null
                    builder = parseRecordHead(line.removePrefix(RECORD_PREFIX)) ?: return null
                }
                line.startsWith(HOST_PREFIX) -> {
                    val current = builder ?: return null
                    if (current.host != null) return null
                    current.host = parseHost(line.removePrefix(HOST_PREFIX)) ?: return null
                }
                line.startsWith(AUTO_PREFIX) -> {
                    val current = builder ?: return null
                    // 只有 v2 起才认 `auto=`；v1 出现它就是文件被改坏了
                    if (version <= 1) return null
                    if (current.autoInstalled) return null
                    if (line.removePrefix(AUTO_PREFIX) != "1") return null
                    current.autoInstalled = true
                }
                line.startsWith(SHAPE_PREFIX) -> {
                    val current = builder ?: return null
                    if (current.shapes.size >= MAX_SHAPES_PER_RECORD) return null
                    current.shapes += parseShape(line.removePrefix(SHAPE_PREFIX)) ?: return null
                }
                line.startsWith(OUTLINE_PREFIX) -> {
                    val current = builder ?: return null
                    if (current.outline.isNotEmpty()) return null
                    current.outline = parsePointList(line.removePrefix(OUTLINE_PREFIX)) ?: return null
                }
                line == RECORD_END -> {
                    val current = builder ?: return null
                    val record = current.build() ?: return null
                    if (record.id <= 0L) return null
                    if (records.any { it.id == record.id }) return null
                    if (records.size >= MAX_RECORDS) return null
                    records += record
                    builder = null
                }
                // 未知键整份拒绝：说明文件不是这个版本写的，继续读只会恢复出一半布置
                else -> return null
            }
        }
        if (builder != null || version == null || nextId == null) return null
        if (nextId <= 0L) return null
        val maxId = records.maxOfOrNull { it.id } ?: 0L
        // nextId 必须严格大于最大 id，否则恢复后新窗会撞号（见 PortholeSnapshot 注释）
        if (nextId <= maxId) return null
        return PortholeSnapshot(records = records, nextId = nextId, version = version)
    }

    /**
     * 把恢复出来的记录对齐到**当前这一次房间扫描**的承载面。
     *
     * 三条规则：
     * 1. `planeId` 在当前承载面表里找得到 → 用**当前**的半宽 / 半高替换存档值
     *    （房间重新扫描后尺寸会变，沿用旧尺寸会让 D10 判据用错边界）；
     * 2. 找不到这面墙（换了房间 / 墙面被家具挡住没扫到）→ `host = null`，窗变悬浮；
     * 3. 重心出了当前墙面的矩形（含 [RESTORE_WALL_SLACK_M] 容差）→ 同样 `host = null`，
     *    与 ADR-0006 D10「重心出墙即脱离」保持同一条规则。
     *
     * 悬浮窗仍保留平面坐标，所以"位置"不会丢；只是它不再渲染星空（背面玻璃）。
     *
     * @param records 解码出来的记录
     * @param available 当前房间的全部承载面
     */
    fun reconcileHosts(
        records: List<PortholeRecord>,
        available: List<HostPlane>,
    ): List<PortholeRecord> {
        if (records.isEmpty()) return records
        val byPlane = available.associateBy { it.planeId }
        return records.map { record ->
            val stored = record.host ?: return@map record
            if (stored.spatialFrame != null) return@map record
            val current = byPlane[stored.planeId] ?: return@map record.copy(host = null)
            val inside =
                abs(record.anchor.x) <= current.halfWidthM + RESTORE_WALL_SLACK_M &&
                    abs(record.anchor.y) <= current.halfHeightM + RESTORE_WALL_SLACK_M
            if (!inside) return@map record.copy(host = null)
            record.copy(host = current)
        }
    }

    /** 写一条图元行。三类图元各有自己的字段顺序，见类型注释的格式段。 */
    private fun appendShape(builder: StringBuilder, shape: Shape2D) {
        builder.append(SHAPE_PREFIX)
        when (shape) {
            is RegularPolygonShape -> {
                builder.append("poly").append(SEPARATOR)
                builder.append(shape.sideCount).append(SEPARATOR)
                builder.append(shape.center.x).append(SEPARATOR)
                builder.append(shape.center.y).append(SEPARATOR)
                builder.append(shape.circumradiusM).append(SEPARATOR)
                builder.append(shape.rotationRad)
            }
            is EllipseShape -> {
                builder.append("ell").append(SEPARATOR)
                builder.append(shape.focusA.x).append(SEPARATOR)
                builder.append(shape.focusA.y).append(SEPARATOR)
                builder.append(shape.focusB.x).append(SEPARATOR)
                builder.append(shape.focusB.y).append(SEPARATOR)
                builder.append(shape.semiMajorM).append(SEPARATOR)
                builder.append(shape.segmentCount)
            }
            is HullShape -> {
                builder.append("hull").append(SEPARATOR).append(shape.points.size)
                shape.points.forEach { point ->
                    builder.append(SEPARATOR).append(point.x).append(SEPARATOR).append(point.y)
                }
            }
        }
        builder.append('\n')
    }

    /**
     * 解析 `w=` 之后的内容：`id;STATE;THICKNESS;COLOR;anchorX;anchorY`。
     *
     * 枚举按名字读（不用序号）：加档位时序号会整体错位，而名字对不上会明确失败。
     */
    private fun parseRecordHead(text: String): RecordBuilder? {
        val parts = text.split(SEPARATOR)
        if (parts.size !in 6..7) return null
        val profile = if (parts.size == 6) FrameProfile.RECTANGLE else enumOrNull<FrameProfile>(parts[6]) ?: return null
        val id = parts[0].toLongOrNull() ?: return null
        val state = enumOrNull<PortholeState>(parts[1]) ?: return null
        val thickness = enumOrNull<FrameThickness>(parts[2]) ?: return null
        val color = enumOrNull<FrameColor>(parts[3]) ?: return null
        val anchorX = finiteFloat(parts[4]) ?: return null
        val anchorY = finiteFloat(parts[5]) ?: return null
        if (!coordinateInRange(anchorX) || !coordinateInRange(anchorY)) return null
        return RecordBuilder(
            id = id,
            state = state,
            style = PortholeStyle(thickness = thickness, color = color, profile = profile),
            anchor = Point2(anchorX, anchorY),
        )
    }

    /** 解析 `host=planeId;halfWidth;halfHeight`。 */
    private fun parseHost(text: String): HostPlane? {
        val parts = text.split(SEPARATOR)
        val mounted = parts.size == 16 && parts.last() == "wall"
        if (parts.size != 3 && parts.size != 15 && !mounted) return null
        val planeId = parts[0].toLongOrNull() ?: return null
        val halfWidth = finiteFloat(parts[1]) ?: return null
        val halfHeight = finiteFloat(parts[2]) ?: return null
        if (halfWidth <= 0f || halfHeight <= 0f) return null
        if (!coordinateInRange(halfWidth) || !coordinateInRange(halfHeight)) return null
        val frame = if (parts.size == 15 || mounted) {
            val axes = parts.subList(3, 15).map { finiteFloat(it) ?: return null }.chunked(3) {
                com.spacetraveler.math.Vec3(it[0], it[1], it[2])
            }
            if (axes.drop(1).any { kotlin.math.abs(it.length() - 1f) > 0.001f }) return null
            com.spacetraveler.window.render.PlaneFrame(axes[0], axes[1], axes[2], axes[3], halfWidth, halfHeight)
        } else null
        if (mounted && frame != null) {
            val cross = com.spacetraveler.math.Vec3.cross(frame.rightAxis, frame.upAxis)
            if ((cross - frame.normalAxis).length() > .002f ||
                kotlin.math.abs(com.spacetraveler.math.Vec3.dot(frame.rightAxis, frame.upAxis)) > .002f
            ) return null
            return HostPlane(PlaneId(planeId), halfWidth, halfHeight, mountedFrame = frame)
        }
        return HostPlane(PlaneId(planeId), halfWidth, halfHeight, frame)
    }

    /** 解析 `sh=` 之后的内容，三类图元各一个分支。 */
    private fun parseShape(text: String): Shape2D? {
        val parts = text.split(SEPARATOR)
        if (parts.isEmpty()) return null
        return when (parts[0]) {
            "poly" -> {
                if (parts.size != 6) return null
                val sideCount = parts[1].toIntOrNull() ?: return null
                if (sideCount !in MIN_SIDE_COUNT..MAX_SIDE_COUNT) return null
                val centerX = finiteFloat(parts[2]) ?: return null
                val centerY = finiteFloat(parts[3]) ?: return null
                val radius = finiteFloat(parts[4]) ?: return null
                val rotation = finiteFloat(parts[5]) ?: return null
                if (!coordinateInRange(centerX) || !coordinateInRange(centerY)) return null
                if (radius <= 0f || !coordinateInRange(radius)) return null
                if (!rotation.isFinite() || abs(rotation) > MAX_ROTATION_RAD) return null
                RegularPolygonShape(
                    sideCount = sideCount,
                    center = Point2(centerX, centerY),
                    circumradiusM = radius,
                    rotationRad = rotation,
                )
            }
            "ell" -> {
                if (parts.size != 7) return null
                val ax = finiteFloat(parts[1]) ?: return null
                val ay = finiteFloat(parts[2]) ?: return null
                val bx = finiteFloat(parts[3]) ?: return null
                val by = finiteFloat(parts[4]) ?: return null
                val semiMajor = finiteFloat(parts[5]) ?: return null
                val segments = parts[6].toIntOrNull() ?: return null
                if (!coordinateInRange(ax) || !coordinateInRange(ay)) return null
                if (!coordinateInRange(bx) || !coordinateInRange(by)) return null
                if (semiMajor <= 0f || !coordinateInRange(semiMajor)) return null
                if (segments !in MIN_SEGMENT_COUNT..MAX_SEGMENT_COUNT) return null
                EllipseShape(
                    focusA = Point2(ax, ay),
                    focusB = Point2(bx, by),
                    semiMajorM = semiMajor,
                    segmentCount = segments,
                )
            }
            "hull" -> {
                val points = parsePointList(text.removePrefix("hull$SEPARATOR")) ?: return null
                if (points.size < 3) return null
                HullShape(points)
            }
            else -> null
        }
    }

    /** 解析 `点数;x0;y0;x1;y1;…`。点数必须与实际坐标个数一致。 */
    private fun parsePointList(text: String): List<Point2>? {
        val parts = text.split(SEPARATOR)
        if (parts.isEmpty()) return null
        val count = parts[0].toIntOrNull() ?: return null
        if (count < 3 || count > MAX_OUTLINE_POINTS) return null
        if (parts.size != 1 + count * 2) return null
        val points = ArrayList<Point2>(count)
        for (index in 0 until count) {
            val x = finiteFloat(parts[1 + index * 2]) ?: return null
            val y = finiteFloat(parts[2 + index * 2]) ?: return null
            if (!coordinateInRange(x) || !coordinateInRange(y)) return null
            points += Point2(x, y)
        }
        return points
    }

    /** `true` = 这个坐标值在允许范围内（有限且不超过 [MAX_COORDINATE_M]）。 */
    private fun coordinateInRange(value: Float): Boolean =
        value.isFinite() && abs(value) <= MAX_COORDINATE_M

    /** 解析非有限值一律当失败（NaN / Infinity 会让后续每次比较都变成 false）。 */
    private fun finiteFloat(text: String): Float? {
        val value = text.toFloatOrNull() ?: return null
        return if (value.isFinite()) value else null
    }

    /** 按名字取枚举项；名字不匹配时返回 null（不抛异常，让整份存档作废）。 */
    private inline fun <reified T : Enum<T>> enumOrNull(name: String): T? =
        enumValues<T>().firstOrNull { it.name == name }

    /** 解析过程中的可变记录，[build] 时做"状态与几何是否自洽"的最后一道校验。 */
    private class RecordBuilder(
        val id: Long,
        val state: PortholeState,
        val style: PortholeStyle,
        val anchor: Point2,
    ) {
        var host: HostPlane? = null
        var autoInstalled: Boolean = false
        val shapes = ArrayList<Shape2D>()
        var outline: List<Point2> = emptyList()

        /**
         * 收尾校验（ADR-0006 的约定）：
         * - `REAL` 只有外轮廓、至少 3 点；
         * - 虚拟窗只有图元、至少 1 个；
         * - 两者不能同时出现（同时出现说明状态与几何不一致，恢复出来必然画错）。
         */
        fun build(): PortholeRecord? {
            return when (state) {
                PortholeState.REAL -> {
                    if (shapes.isNotEmpty()) return null
                    if (outline.size < 3) return null
                    PortholeRecord(
                        id = id,
                        state = state,
                        shapes = emptyList(),
                        outline = outline,
                        style = style,
                        host = host,
                        anchor = anchor,
                        autoInstalled = autoInstalled,
                    )
                }
                else -> {
                    if (outline.isNotEmpty() || shapes.isEmpty()) return null
                    PortholeRecord(
                        id = id,
                        state = state,
                        shapes = shapes.toList(),
                        outline = emptyList(),
                        style = style,
                        host = host,
                        anchor = anchor,
                        autoInstalled = autoInstalled,
                    )
                }
            }
        }
    }

    /**
     * 正多边形旋转角上限（弧度）。
     *
     * 2π 已经覆盖一整圈；再大的数只可能是坏文件。允许负值（逆时针 / 顺时针都是合法旋转）。
     */
    private const val MAX_ROTATION_RAD = 2f * kotlin.math.PI.toFloat()
}
