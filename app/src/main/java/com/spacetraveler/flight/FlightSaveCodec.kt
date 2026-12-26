package com.spacetraveler.flight

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.BodyAddress

/**
 * [FlightSave] 的文本编解码（纯函数，JVM 可测）。
 *
 * ## 为什么不用 JSON 库
 *
 * 存档只有 12 个标量，引入一个序列化库（Gson / kotlinx.serialization）会带来
 * 构建期与体积成本，而本项目的"存档损坏 → 回默认"要求把**错误路径**写得非常明确：
 * 缺字段、版本不认识、数字是 NaN 都必须能被判出来。手写编解码正好每一行都可读、
 * 每一处拒绝都有理由。
 *
 * ## 格式
 *
 * ```
 * v=3
 * cluster=chart:group/123
 * galaxy=-
 * system=Sol
 * xLy=0.0
 * ...
 * hz=-0.6424663
 * ux=0.1
 * uy=0.98
 * uz=0.02
 * docked=0
 * lock=-
 * ```
 *
 * - `v=3` 必须是**第一个非空行**：以后字段变了，旧版本读新存档要能被明确拒绝，
 *   而不是"缺了几个键就用默认值"（那会把"回太阳系"伪装成"读档成功"）。
 * - v1 → v2 的唯一变化是多了 `ux/uy/uz`（船体 +Y，滚转参考）。v1 存档仍可读，
 *   此时 `upDirection` 是零向量，恢复侧退回"按世界竖直摆平"的旧行为 ——
 *   玩家不该因为升级而丢掉上一次的位置。
 * - v2 → v3 的唯一变化是多了 `docked`（该船位是否是已停靠落点）。v1 / v2 存档仍可读，
 *   `docked` 给 `false`：旧版本本来就不记停靠，这是逐字复现旧行为，不是猜。
 * - `-` 表示 `null` id；空值也按 `null` 处理（旧版本可能写空串）。
 * - 未知键忽略；数字解析失败 / 非有限 → 整个存档无效。
 */
object FlightSaveCodec {

    /**
     * 当前版本号。字段增删必须 +1，并在 [decode] 里写清旧版本怎么处理。
     *
     * v1 → v2（2026-11-22）：新增 `ux/uy/uz`。原因：重启后位置与船头都能还原，
     * 但船体绕船头的滚转没存 ⇒ 翻滚差 56.56°、船体系方位 / 俯仰全变。
     *
     * v2 → v3（2026-11-24）：新增 `docked`。原因：回舱会重建组合根并读这份存档，
     * 位置回到了 5 m 落点，但模式是 `FLIGHT`（100 m 地板）⇒ 船被顶上去、必须重新降落
     * 才能再出舱（`P4-D6d-2` / 审查 S4）。
     */
    const val VERSION: Int = 3

    /**
     * 仍可读的旧版本。
     *
     * 只放"字段是当前版本的子集、缺失项有明确降级语义"的版本：
     * - v1 缺 `upDirection` → 降级成"没有滚转参考"（按世界竖直摆平）；
     * - v2 缺 `docked` → 降级成 `false`（旧版本从不记停靠）。
     *
     * 再往前没有这样的版本。
     */
    private const val LEGACY_VERSION_WITHOUT_UP: Int = 1

    /** 缺 `docked` 的旧版本（v2）：读回时按"未停靠"处理。 */
    private const val LEGACY_VERSION_WITHOUT_DOCKED: Int = 2

    /** `null` 的占位符（不能用空串：`key=` 在文本编辑器里分不清"没写"与"写了空"）。 */
    const val NULL_PLACEHOLDER: String = "-"

    /**
     * 编码成可持久化的文本。
     *
     * @param save 要存的存档
     * @return 多行文本（以换行结尾，UTF-8 安全）
     */
    fun encode(save: FlightSave): String {
        val address = save.address
        return buildString {
            append("v=").append(VERSION).append('\n')
            append("cluster=").append(address.clusterId ?: NULL_PLACEHOLDER).append('\n')
            append("galaxy=").append(address.galaxyId ?: NULL_PLACEHOLDER).append('\n')
            append("system=").append(address.systemId ?: NULL_PLACEHOLDER).append('\n')
            append("xLy=").append(save.positionLy.xLy).append('\n')
            append("yLy=").append(save.positionLy.yLy).append('\n')
            append("zLy=").append(save.positionLy.zLy).append('\n')
            append("ax=").append(save.systemPositionAu.x).append('\n')
            append("ay=").append(save.systemPositionAu.y).append('\n')
            append("az=").append(save.systemPositionAu.z).append('\n')
            append("hx=").append(save.heading.x).append('\n')
            append("hy=").append(save.heading.y).append('\n')
            append("hz=").append(save.heading.z).append('\n')
            append("ux=").append(save.upDirection.x).append('\n')
            append("uy=").append(save.upDirection.y).append('\n')
            append("uz=").append(save.upDirection.z).append('\n')
            append("fx=").append(save.frameForward.x).append('\n')
            append("fy=").append(save.frameForward.y).append('\n')
            append("fz=").append(save.frameForward.z).append('\n')
            append("docked=").append(if (save.docked) "1" else "0").append('\n')
            save.galacticObserver?.takeIf { it.galaxyId == address.galaxyId }?.let { point ->
                append("diskR=").append(point.radiusKpc).append('\n')
                append("diskH=").append(point.heightKpc).append('\n')
                append("diskA=").append(point.azimuthDegrees).append('\n')
                save.galaxyBoundaryKpc?.let { append("diskEdge=").append(it).append('\n') }
            }
            append("lock=").append(save.lockedTargetId ?: NULL_PLACEHOLDER).append('\n')
        }
    }

    /**
     * 解码；任何一处不可信都返回 `null`（调用方回默认开局并记日志）。
     *
     * @param text 存档文本（可能为空 / 被截断 / 被人手改过）
     */
    fun decode(text: String?): FlightSave? {
        if (text.isNullOrBlank()) return null
        val fields = HashMap<String, String>()
        var version: Int? = null
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val separator = line.indexOf('=')
            if (separator <= 0) return null
            val key = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()
            if (version == null) {
                // 第一个非空行必须是版本行：它决定后面所有键的解释方式
                if (key != "v") return null
                version = value.toIntOrNull() ?: return null
                continue
            }
            fields[key] = value
        }
        // 只认当前版本与明确写了降级语义的旧版本；其余一律整体拒绝
        if (version != VERSION &&
            version != LEGACY_VERSION_WITHOUT_DOCKED &&
            version != LEGACY_VERSION_WITHOUT_UP
        ) {
            return null
        }

        val xLy = fields["xLy"]?.toDoubleOrNull() ?: return null
        val yLy = fields["yLy"]?.toDoubleOrNull() ?: return null
        val zLy = fields["zLy"]?.toDoubleOrNull() ?: return null
        val ax = fields["ax"]?.toDoubleOrNull() ?: return null
        val ay = fields["ay"]?.toDoubleOrNull() ?: return null
        val az = fields["az"]?.toDoubleOrNull() ?: return null
        val hx = fields["hx"]?.toFloatOrNull() ?: return null
        val hy = fields["hy"]?.toFloatOrNull() ?: return null
        val hz = fields["hz"]?.toFloatOrNull() ?: return null
        // v1 没有滚转参考：零向量是"没记录"的显式标记，恢复侧据此退回按世界竖直摆平
        val up =
            if (version == LEGACY_VERSION_WITHOUT_UP) {
                Vec3.ZERO
            } else {
                Vec3(
                    fields["ux"]?.toFloatOrNull() ?: return null,
                    fields["uy"]?.toFloatOrNull() ?: return null,
                    fields["uz"]?.toFloatOrNull() ?: return null,
                )
            }
        val fx = fields["fx"]?.toFloatOrNull() ?: return null
        val fy = fields["fy"]?.toFloatOrNull() ?: return null
        val fz = fields["fz"]?.toFloatOrNull() ?: return null
        // v3 起才有 `docked`。**必须有值且只认 0 / 1**：写坏了当成 `false` 会让
        // "回到停靠"静默变成"悬在 5 m 的飞行态"，症状（船被顶到 100 m）与根因隔了很远。
        // v1 / v2 存档缺这一项是有明确语义的旧格式（当时不记停靠），按 `false` 读。
        val docked =
            if (version == VERSION) {
                when (fields["docked"]) {
                    "1" -> true
                    "0" -> false
                    else -> return null
                }
            } else {
                false
            }

        val position = UniversalPosition(xLy, yLy, zLy)
        // 非有限值必须拒：NaN 坐标会让后续每一次距离比较都变成 false，
        // 表现为"飞船在画面外、什么都锁不上"，且一眼看不出是存档的错
        if (!position.isFinite) return null
        if (!ax.isFinite() || !ay.isFinite() || !az.isFinite()) return null
        if (!hx.isFinite() || !hy.isFinite() || !hz.isFinite()) return null
        if (!up.x.isFinite() || !up.y.isFinite() || !up.z.isFinite()) return null
        if (!fx.isFinite() || !fy.isFinite() || !fz.isFinite()) return null

        fun diskValue(key: String) = fields[key]?.toDoubleOrNull()?.takeIf { it.isFinite() }
        val radius = diskValue("diskR")
        val height = diskValue("diskH")
        val angle = diskValue("diskA")
        val galaxy = idOf(fields["galaxy"])
        val observer = if (galaxy != null && radius != null && radius >= 0.0 && height != null && angle != null) {
            com.spacetraveler.galaxy.GalacticObserver(galaxy, radius, height, angle)
        } else null
        return FlightSave(
            address =
                BodyAddress(
                    clusterId = idOf(fields["cluster"]),
                    galaxyId = idOf(fields["galaxy"]),
                    systemId = idOf(fields["system"]),
                ),
            positionLy = position,
            systemPositionAu = DoubleVec3(ax, ay, az),
            heading = Vec3(hx, hy, hz),
            upDirection = up,
            frameForward = Vec3(fx, fy, fz),
            lockedTargetId = idOf(fields["lock"]),
            docked = docked,
            galacticObserver = observer,
            galaxyBoundaryKpc = diskValue("diskEdge")?.takeIf { observer != null && it > 0.0 },
        )
    }

    /** `-` / 空 / 键缺失 → `null`；其余原样返回（id 里允许空格与冒号）。 */
    private fun idOf(value: String?): String? =
        value?.takeIf { it.isNotEmpty() && it != NULL_PLACEHOLDER }
}
