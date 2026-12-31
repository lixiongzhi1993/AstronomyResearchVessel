package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * 虚拟天体（以及虚拟结构）的命名规则。
 *
 * ## 为什么需要它（负责人 2026-11-16 决定）
 *
 * 可观测宇宙里星表能给出的只有**星系群的位置与距离**（`cosmicflows4-groups.tsv`），
 * 星系内部结构、行星系、天体全部是程序化生成的。此前这些生成物沿用了
 * `"PGC 12345"` / `"PGC 12345 星 #3"` / `"<系统 id> A"` 这类**看起来像真实编目**的名字，
 * 玩家（以及我们自己）无法分辨"这条数据是观测来的，还是生成的"。
 *
 * 所以：**没有观测数据的天体一律用本文件的命名方式**，并**不附任何天文资料描述**。
 *
 * ## 名字长什么样（2026-11-16 第二版：坐标式）
 *
 * ```
 * (虚拟)未知<类型>-<分区罗马数字>-J<HHMMSS><±DDMMSS>-<五位校验>
 * 例：(虚拟)未知恒星-IV-J183742+422911-A9F2K
 *     (虚拟)未知行星-IV-J183742+422911-A9F2K-b
 *     (虚拟)未知行星系-III-J183742+422911-A9F2K
 *     (虚拟)未知星系团-I-J121503-214022-7Q3MX
 * ```
 *
 * ### 为什么改成坐标式（负责人 2026-11-16 反馈"编号太短 / 不能 +1"）
 *
 * 第一版是"分区罗马数字 + 五位十进制序号（10001–99999）"，两个问题：
 * 1. **容量小**：每层 89 999 个，一眼能数完，和"可观测宇宙"的量级不匹配；
 * 2. **读起来像计数器**：一个连续序号会让人以为"第 N 个生成的"，而不是一个天体的名字。
 *
 * 现在改成**坐标 + 校验**两段，直接照抄真实星表的骨架：
 *
 * | 段 | 规则 | 依据 |
 * | --- | --- | --- |
 * | `J<HHMMSS><±DDMMSS>` | 天球方向按赤经 / 赤纬的**时分秒 / 度分秒**写，整秒量化 | 2MASS 的 `J18374212+4229113`、WISE 的 `J...` 都是这个形状；这是"没有专名时按位置命名"的主流做法 |
 * | `<五位校验>` | `fnv1a64(结构 key)` 的低 25 位，Crockford base32（去掉 I/L/O/U） | **无状态、可重算、跨重启一致**；完全不依赖"上一个编号"，所以不可能出现 +1 |
 *
 * 容量：赤经 86 400 格 × 赤纬 648 000 格 = 5.6×10¹⁰ 个天区格；
 * 每格 32⁵ = 33 554 432 个校验值 ⇒ 名字空间 **1.9×10¹⁸**，
 * 比"可观测宇宙的恒星数（~10²²）"小，但比**本项目实际会生成的任何规模**大十几个数量级
 * （目标表上限是万级，全展开也只有十万级）。名字**不是主键**，`WarpTarget.id` 才是。
 *
 * ### 同一系统为什么共用一段坐标与校验
 *
 * 真实编目里，行星挂在**母天体名下**（`Kepler-452 b`、`HD 10180 c`），母天体自己占一个编号。
 * 这里照做：
 *
 * | 对象 | 名字 |
 * | --- | --- |
 * | 行星系（跃迁目标） | `(虚拟)未知行星系-III-<坐标>-<校验>` |
 * | 中心恒星 / 黑洞 / 中子星 | `(虚拟)未知恒星-IV-<坐标>-<校验>`（**同一段坐标与校验**） |
 * | 行星 | `(虚拟)未知行星-IV-<坐标>-<校验>-b`（c / d …） |
 * | 卫星 | `…-b-I`（母行星后接罗马数字） |
 *
 * 于是同一个系统的天体**名字前缀完全相同**，只有类型词与后缀不同 —— 星图里锁的那颗、
 * 抵达后 HUD 上的那颗、行星列表里的那颗，读起来是一条链，而不是三个不相干的编号。
 *
 * ## 坐标取自哪个向量（必须先归一，且两处同源）
 *
 * [coordinateOf] 自己归一化，所以传未归一化的方向也不会算错。但**两处调用必须传同一个方向**：
 * 星图目标用 `WarpTarget.direction`，抵达后窗外用落点方向
 * （`LandingSite.centerDirection`，即 `target.direction.normalized()`）。
 * 两者是同一条方向；整秒量化只在恰好落在秒边界（概率 ~10⁻⁵ / 轴）时才可能差一位。
 *
 * ## 不是主键
 *
 * 名字可以重复，[WarpTarget.id] 不能。调用方**不要**用本命名的产物反查对象；
 * 需要反查请保存 id。
 */
object VirtualDesignation {

    /** 所有虚拟天体名字的固定前缀。界面据此判定"这条没有观测资料"。 */
    const val PREFIX: String = "(虚拟)"

    /** 类型名之前的固定词。与 [PREFIX] 一起保证"这是编出来的"。 */
    const val UNKNOWN: String = "未知"

    /**
     * 虚拟天体的资料说明：**没有**。
     *
     * 界面上任何"资料 / 百科 / 简介"位置遇到虚拟天体都应显示这一句，
     * 而不是拿生成参数拼一段看起来像观测结论的文字。
     */
    const val NO_DATA_NOTE: String = "无天文资料：位置与形态由星图种子生成，不代表观测结果"

    /**
     * 校验段长度（字符数）。
     *
     * 5 个 base32 字符 = 25 位 = 33 554 432 个值/天区格。取 5 而不是 4：
     * 4 位（约 104 万）在同一格塞下"一个系统的行星 + 若干星系"时也够，但 5 位是
     * 与 2MASS / WISE 那种"看起来像正式编号"的长度相称的最短选择（再长就难念了）。
     */
    const val CHECK_LENGTH: Int = 5

    /**
     * 坐标段的最短长度：`J` + 6 位赤经 = 7（完整坐标段是 `J` + 6 + 1 + 6 = 14 字符）。
     *
     * 用来在"按 `-` 拆开的名字里找坐标段"时把它和类型词 / 罗马数字 / 校验段分开：
     * 校验段的字母表里也有 `J`（长度 5），所以必须同时卡"以 J 开头"与"长度够"。
     * 负赤纬时坐标段自己带一个 `-`，被拆开后**赤经这一截只有 7 字符**，所以下限取 7。
     */
    private const val MIN_COORDINATE_LENGTH: Int = 7

    /** 赤纬段的数字位数（`DDMMSS`）。负赤纬让坐标段自己带一个 `-`，拆分后会多出一截。 */
    private const val DECLINATION_DIGITS: Int = 6

    /**
     * 校验段的字母表：Crockford base32（去掉容易看错的 `I` `L` `O` `U`）。
     *
     * 不区分大小写地写可以，但输出一律大写 —— 与真实星表的习惯一致。
     */
    private const val CHECK_ALPHABET: String = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    /**
     * 方向退化（零向量 / 非有限值）时用的坐标段。
     *
     * ⚠️ 它的字面值与"[Vec3.FORWARD] 的坐标"**完全相同**（00h00m00s / +00°00′00″）——
     * 这个字符串不是解码器，名字只用来读方位，所以两者不必区分。
     * 需要区分的场合用校验段（由对象自己的 key 派生），不要拿坐标段当身份。
     *
     * 它只该出现在防御分支里；正常调用一定会拿到有效方向。
     */
    const val UNKNOWN_DIRECTION_COORDINATE: String = "J000000+000000"

    /**
     * 结构层级分区。罗马数字 = 名字里类型词与坐标之间的那一段。
     *
     * @param numeral 名字里使用的罗马数字
     * @param meaning 中文含义（文档 / 调试显示用）
     */
    enum class Tier(val numeral: String, val meaning: String) {
        /** 星系团 / 星系群：星表里有真实位置，但没有逐成员几何。 */
        CLUSTER("I", "星系团 / 星系群"),

        /** 星系：由群中心位置派生，成员表不存在。 */
        GALAXY("II", "星系"),

        /** 行星系：由星系派生。 */
        SYSTEM("III", "行星系"),

        /** 天体：恒星 / 黑洞 / 中子星 / 行星 / 矮行星 / 卫星。 */
        BODY("IV", "天体"),

        /** 兜底：没有宿主结构的程序化目标（调试注入、缺星表时的降级宇宙）。 */
        FALLBACK("V", "无宿主结构"),
    }

    /**
     * 拼一个虚拟天体名。
     *
     * @param tier 结构层级分区（决定罗马数字）
     * @param typeLabel 类型中文名，如"恒星""行星""行星系""星系"；调用方传入
     * @param direction 该天体在 Stage 坐标系里的天球方向（不必归一化；零向量走兜底）
     * @param key 稳定 key（通常是 `WarpTarget.id` 或 `"<系统 id>"`），决定校验段
     * @return `"(虚拟)未知<类型>-<罗马数字>-<坐标>-<校验>"`
     */
    fun of(tier: Tier, typeLabel: String, direction: Vec3, key: String): String =
        "$PREFIX$UNKNOWN$typeLabel-${tier.numeral}-${coordinateOf(direction)}-${checkOf(key)}"

    /** 恒星（含"这是某行星系中心"的语义，但类型只写"恒星"）。 */
    fun star(direction: Vec3, key: String): String = of(Tier.BODY, "恒星", direction, key)

    /** 行星。 */
    fun planet(direction: Vec3, key: String): String = of(Tier.BODY, "行星", direction, key)

    /** 矮行星（真实分类，不由半径判定，见 [PlanetKind.DWARF_PLANET]）。 */
    fun dwarfPlanet(direction: Vec3, key: String): String = of(Tier.BODY, "矮行星", direction, key)

    /** 卫星。 */
    fun moonOf(direction: Vec3, key: String): String = of(Tier.BODY, "卫星", direction, key)

    /** 行星系（作为跃迁目标的结构）。 */
    fun system(direction: Vec3, key: String): String = of(Tier.SYSTEM, "行星系", direction, key)

    /** 星系。 */
    fun galaxy(direction: Vec3, key: String): String = of(Tier.GALAXY, "星系", direction, key)

    /** 星系团 / 星系群。星表里已有真实名字的群**不要**用这个（它是有观测数据的）。 */
    fun cluster(direction: Vec3, key: String): String = of(Tier.CLUSTER, "星系团", direction, key)

    /**
     * 天球方向 → 2MASS 式坐标段：`J<HHMMSS><±DDMMSS>`。
     *
     * ## 为什么用"赤经 / 赤纬"这两个词
     *
     * 本项目**没有**赤道坐标系的姿态标定（Stage 是原点在脚下、Y 向上、−Z 为正前方）。
     * 这里把"水平方位角"当作赤经、"仰角"当作赤纬来编码 —— 它是**本工程内部的一个球坐标**，
     * 不是真实天球坐标。名字只用来读方位（"这两个天体在同一片天区"），不用于任何计算。
     * 真接赤道坐标时要改的只有本函数。
     *
     * 量化到**整秒**（赤经 1 s = 15″，赤纬 1″），所以同一个方向的重复计算结果恒定。
     *
     * @param direction 天球方向；零向量 / 非有限值 → [UNKNOWN_DIRECTION_COORDINATE]
     * @return 形如 `J183742+422911` 的坐标段
     */
    fun coordinateOf(direction: Vec3): String {
        val lengthSquared = direction.lengthSquared()
        if (!lengthSquared.isFinite() || lengthSquared < 1e-8f) return UNKNOWN_DIRECTION_COORDINATE
        val inverseLength = 1.0 / sqrt(lengthSquared.toDouble())
        val x = direction.x * inverseLength
        val y = direction.y * inverseLength
        val z = direction.z * inverseLength

        // 方位角：以 −Z（Stage 正前方）为 0，向 +X 增大；映射到 [0, 24) 小时
        val hours = ((atan2(x, -z) / (2.0 * Math.PI)) * 24.0 + 24.0) % 24.0
        var rightAscensionSeconds = (hours * 3600.0).roundToLong() % 86_400L
        if (rightAscensionSeconds < 0L) rightAscensionSeconds += 86_400L
        val hourPart = rightAscensionSeconds / 3600L
        val minutePart = (rightAscensionSeconds % 3600L) / 60L
        val secondPart = rightAscensionSeconds % 60L

        // 仰角：−90°…+90°，整秒量化；90° 整时不会溢出到 91°
        val declinationDegrees = Math.toDegrees(asin(y.coerceIn(-1.0, 1.0)))
        val declineSign = if (declinationDegrees < 0.0) "-" else "+"
        val declinationSeconds = (abs(declinationDegrees) * 3600.0).roundToLong().coerceAtMost(324_000L)
        val degreePart = declinationSeconds / 3600L
        val declinationMinutePart = (declinationSeconds % 3600L) / 60L
        val declinationSecondPart = declinationSeconds % 60L

        return String.format(
            Locale.US,
            "J%02d%02d%02d%s%02d%02d%02d",
            hourPart,
            minutePart,
            secondPart,
            declineSign,
            degreePart,
            declinationMinutePart,
            declinationSecondPart,
        )
    }

    /**
     * 由稳定 key 派生 [CHECK_LENGTH] 位校验段（Crockford base32 大写）。
     *
     * 取 `fnv1a64(key)` 的低 25 位，每 5 位一个字符。**没有任何计数器参与** ——
     * 这是"不能拿上一个编号 +1"这条要求的结构性保证：同一个 key 永远同一个名字，
     * 不同 key 之间没有先后关系。
     *
     * @param key 稳定 key（用 `WarpTarget.id` 或 `"<系统 id>"`，不要用显示名）
     */
    fun checkOf(key: String): String {
        var bits = fnv1a64(key)
        val result = StringBuilder(CHECK_LENGTH)
        repeat(CHECK_LENGTH) {
            result.append(CHECK_ALPHABET[(bits and 0x1F).toInt()])
            bits = bits ushr 5
        }
        return result.toString()
    }

    /**
     * 行星序号 → 小写字母后缀（`b` `c` … 与 `Kepler-452 b` 的约定一致）。
     *
     * 序号从 **0 → `b`**（真实编目里 `a` 不给行星用，它是母星的占位）。
     * 超过 24 个后接 `aa` `ab` …（真实星表在行星极多的系统上也这么写）。
     *
     * @param index 行星在系统内按半长轴升序的序号（0 起）
     */
    fun planetLetterOf(index: Int): String {
        if (index <= 0) return "b"
        if (index < 25) return ('b' + index).toString()
        val overflow = index - 25
        return buildString {
            append('a' + (overflow / 26))
            append('a' + (overflow % 26))
        }
    }

    /**
     * 卫星序号 → 罗马数字（`I` `II` …，真实编目里就是 `Jupiter I` = Io）。
     *
     * @param index 卫星在母行星下的序号（0 起）
     */
    fun moonNumeralOf(index: Int): String = ROMAN_NUMERALS.getOrNull(index) ?: (index + 1).toString()

    /**
     * 某个名字是否是虚拟天体名。
     *
     * 只认前缀，不校验后面的格式：格式校验失败时把它当虚拟的**更安全**
     * （界面会隐藏资料，而不是给一个编出来的天体配上真资料）。
     *
     * @param name 显示名；`null` 视为非虚拟
     */
    fun isVirtual(name: String?): Boolean = name?.startsWith(PREFIX) == true

    /**
     * 虚拟天体名的类型部分（`"恒星"` / `"行星系"` …）；不是虚拟命名时返回 `null`。
     *
     * @param name 显示名
     */
    fun typeLabelOf(name: String?): String? {
        if (!isVirtual(name)) return null
        val body = name!!.removePrefix(PREFIX).removePrefix(UNKNOWN)
        val hyphen = body.indexOf('-')
        return if (hyphen <= 0) null else body.substring(0, hyphen)
    }

    /**
     * 读数用的**简名**：真实名原样返回，虚拟长名压成"坐标 + 尾部序号"。
     *
     * ## 为什么要压（2026-11-19，准星右侧读数）
     *
     * 准星右侧只有 6.4° × 2.0° 的一小块字，一行放不下
     * `(虚拟)未知行星-IV-J183742+422911-A9F2K-b` 这种 34 字的全名；
     * 而读数要回答的只是"我锁的是哪一颗"。
     *
     * | 原名 | 简名 | 丢掉的是什么 |
     * | --- | --- | --- |
     * | `地球` / `LHS 283` / `仙女座星系 M31` | 原样 | —— |
     * | `(虚拟)未知行星-IV-J183742+422911-A9F2K-b` | `J183742+422911-b` | `(虚拟)未知` / 类型词 / 分区罗马数字 / 校验段 |
     * | `(虚拟)未知行星系-III-J121503-214022-7Q3MX` | `J121503-214022` | 同上 |
     * | `…-b-I`（卫星） | `J183742+422911-b-I` | 只丢前缀与校验，**保留序号链** |
     *
     * 保留坐标的理由：它是虚拟天体里**唯一可读、可复述**的位置信息（真实星表
     * `2MASS J…` / `WISE J…` 就是这个形状）；保留尾巴序号的理由：同一系统的
     * 恒星 / 行星共用坐标与校验，丢了尾巴就分不出锁的是恒星还是第几颗行星。
     * 校验段可以丢 —— 它只防重名，读数里不承担识别作用。
     *
     * ## 不做的事
     *
     * - 不按 `/` 拆父级路径：真实星系名里就有 `室女 A / M87`，拆了会只剩 `M87`
     * - 不改真实名：`地球` 压缩不出任何更有用的东西
     *
     * @param name 显示名（可能带 `(虚拟)` 前缀）
     * @return 简名；不是虚拟命名、或格式不像虚拟命名时**原样返回**
     */
    fun shortDisplayNameOf(name: String): String {
        val trimmed = name.trim()
        if (!isVirtual(trimmed)) return trimmed
        val segments = trimmed.removePrefix(PREFIX).removePrefix(UNKNOWN).split('-')
        // 坐标段是唯一以 J 开头的那一段；负赤纬自带 '-'，会被 split 拆成两截
        val coordinateStart = segments.indexOfFirst { it.startsWith("J") && it.length >= MIN_COORDINATE_LENGTH }
        if (coordinateStart < 0) return trimmed
        val coordinateBuilder = StringBuilder(segments[coordinateStart])
        val next = segments.getOrNull(coordinateStart + 1)
        val mergedDeclination = next != null && next.length == DECLINATION_DIGITS && next.all { it.isDigit() }
        if (mergedDeclination) coordinateBuilder.append('-').append(next)
        // 坐标之后是校验段（丢掉），再之后才是行星 / 卫星序号（保留）
        val checkIndex = coordinateStart + if (mergedDeclination) 2 else 1
        val suffix = segments.drop(checkIndex + 1).filter { it.isNotBlank() }
        return if (suffix.isEmpty()) coordinateBuilder.toString() else coordinateBuilder.append('-').append(suffix.joinToString("-")).toString()
    }

    /**
     * 行星系中心天体的**显示名**。
     *
     * 只有真实数据来源（太阳系）保留正式名（"太阳"）；生成的行星系一律虚拟命名，
     * 且坐标与校验由**系统 id 与系统方向**决定，所以星图里锁的那个名字与到达后
     * HUD 上的名字**同一个**。
     *
     * @param system 行星系
     * @param direction 该系统在 Stage 坐标系里的天球方向（= 抵达时船头方向）
     * @return 显示名；`virtual = false` 时退回 [centerDesignationOf]
     */
    fun centerNameOf(system: PlanetarySystem, direction: Vec3): String =
        if (!system.virtual) {
            centerDesignationOf(system.id)
        } else {
            // 用 centerKind 而不是 centerLabel：后者对恒星是"G 型黄星"，
            // 拼出来会变成"(虚拟)未知G 型黄星-…"，类型段必须是"恒星/中子星/黑洞"。
            of(Tier.BODY, system.centerKind.label, direction, system.id)
        }

    /**
     * 行星的**显示名**（不改 [Planet.name]，那个是 id）。
     *
     * 生成系统里行星挂在母系统的坐标与校验之后（`…-b` / `…-c`），
     * 真实系统保留原名（"地球""月球"）。
     *
     * @param system 宿主行星系
     * @param planet 行星
     * @param index 行星在系统内按半长轴升序的序号（0 起）
     * @param direction **该系统的天球方向**（不是行星此刻的方位：行星会在系内移动，
     *   用它的实时方位算坐标会让同一颗行星飞一圈就换名字）
     */
    fun planetNameOf(
        system: PlanetarySystem,
        planet: Planet,
        index: Int,
        direction: Vec3,
    ): String =
        if (!system.virtual) {
            planet.name
        } else {
            "${of(Tier.BODY, planet.kind.label, direction, system.id)}-${planetLetterOf(index)}"
        }

    /** 与巡航、着陆和锁定共用的显示名。序号只在同一母行星内累计。 */
    fun moonNameOf(system: PlanetarySystem, moon: Moon, direction: Vec3): String {
        if (!system.virtual || moon !in system.moons) return moon.name
        val parent = system.planets.indexOfFirst { it.name == moon.parentName }
        if (parent < 0) return moon.name
        var sibling = 0
        for (candidate in system.moons) {
            if (candidate === moon) break
            if (candidate.parentName == moon.parentName) sibling++
        }
        return moonNameOf(system, moon, parent, sibling, direction)
    }

    /**
     * 卫星的**显示名**。
     *
     * 真卫星保留目录名，虚拟卫星接在母行星显示名之后。
     *
     * @param system 宿主行星系
     * @param moon 卫星
     * @param parentIndex 母行星在系统内的序号（决定 `-b` 这一段）
     * @param moonIndex 卫星在母行星下的序号
     * @param direction **该系统的天球方向**（理由同 [planetNameOf]）
     */
    fun moonNameOf(
        system: PlanetarySystem,
        moon: Moon,
        parentIndex: Int,
        moonIndex: Int,
        direction: Vec3,
    ): String =
        if (!system.virtual) {
            moon.name
        } else {
            val parent = planetNameOf(system, system.planets[parentIndex], parentIndex, direction)
            "$parent-${moonNumeralOf(moonIndex)}"
        }

    /**
     * 伴生致密天体的**显示名**。
     *
     * 真实系统保留原名（"BH-Test B"）；生成系统按中心天体的坐标 + 校验，接大写字母
     * `B` / `C` …（与 `centerDesignationOf` 的中心 `A` 同一套双星 / 三星惯例）。
     *
     * @param system 宿主行星系
     * @param companion 伴生天体
     * @param index 伴生天体在系统内的序号（0 起 → `B`）
     * @param direction **该系统的天球方向**（理由同 [planetNameOf]）
     */
    fun companionNameOf(
        system: PlanetarySystem,
        companion: CompanionBody,
        index: Int,
        direction: Vec3,
    ): String =
        if (!system.virtual) {
            companion.name
        } else {
            "${of(Tier.BODY, companion.kind.label, direction, system.id)}-${companionLetterOf(index)}"
        }

    /** 伴生天体序号 → 大写字母（`B` `C` …；`A` 留给中心天体）。 */
    fun companionLetterOf(index: Int): String {
        if (index < 25) return ('B' + index).toString()
        val overflow = index - 25
        return buildString {
            append('A' + (overflow / 26))
            append('A' + (overflow % 26))
        }
    }

    /** 1–20 的罗马数字；超出范围时退回阿拉伯数字（`moonNumeralOf` 的兜底）。 */
    private val ROMAN_NUMERALS: List<String> =
        listOf(
            "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X",
            "XI", "XII", "XIII", "XIV", "XV", "XVI", "XVII", "XVIII", "XIX", "XX",
        )
}
