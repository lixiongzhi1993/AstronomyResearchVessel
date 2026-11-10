package com.spacetraveler.predev.navigator.context

import com.spacetraveler.predev.navigator.json.MiniJson
import com.spacetraveler.predev.navigator.json.bool
import com.spacetraveler.predev.navigator.json.number
import com.spacetraveler.predev.navigator.json.objectValue
import com.spacetraveler.predev.navigator.json.string
import com.spacetraveler.predev.navigator.json.stringList
import java.nio.file.Files
import java.nio.file.Path

/**
 * 从父项目导出的 JSON 读一份 [UniverseContext]。
 *
 * 约定：字段缺失时用"未知"（null / 0）而不是抛错 —— 导出端少一个字段不应该让导航员整段罢工。
 * 但**顶层对象**必须存在，否则说明导出流程本身坏了，应当早失败。
 */
object ContextJsonLoader {

    /** 读取文件；文件不存在抛 [IllegalArgumentException]，消息里给出绝对路径。 */
    fun load(path: Path): UniverseContext {
        require(Files.exists(path)) { "上下文文件不存在：${path.toAbsolutePath()}" }
        return parse(Files.readString(path, Charsets.UTF_8))
    }

    /** 解析 JSON 文本。 */
    fun parse(text: String): UniverseContext {
        val root = MiniJson.parseObject(text)
        val ship = root.objectValue("ship")
        val position = root.objectValue("position")
        val target = root.objectValue("target")
        val resources = root.objectValue("resources")
        val scan = root.objectValue("scan")

        return UniverseContext(
            shipName = ship?.string("name") ?: "本舰",
            currentSystem = position?.string("system") ?: "未知行星系",
            currentGalaxy = position?.string("galaxy") ?: "未知星系",
            targetName = target?.string("name"),
            targetKind = TargetKind.parse(target?.string("kind")),
            distanceMeters = target?.number("distanceMeters"),
            etaSeconds = target?.number("etaSeconds"),
            speedMetersPerSecond = ship?.number("speedMetersPerSecond"),
            fuelPercent = resources?.number("fuelPercent"),
            hullPercent = resources?.number("hullPercent"),
            hazard = HazardLevel.parse(root.string("hazard")),
            scannedBodyCount = scan?.number("bodyCount")?.toInt() ?: 0,
            notableFacts = root.stringList("notableFacts") ?: emptyList(),
        )
    }

    /** 生成样本 JSON（`sample` 命令用），字段名与父项目约定一致。 */
    fun toJson(context: UniverseContext): String = buildString {
        appendLine("{")
        appendLine("  \"ship\": {")
        appendLine("    \"name\": ${quote(context.shipName)},")
        appendLine("    \"speedMetersPerSecond\": ${numberOrNull(context.speedMetersPerSecond)}")
        appendLine("  },")
        appendLine("  \"position\": {")
        appendLine("    \"system\": ${quote(context.currentSystem)},")
        appendLine("    \"galaxy\": ${quote(context.currentGalaxy)}")
        appendLine("  },")
        appendLine("  \"target\": {")
        appendLine("    \"name\": ${context.targetName?.let(::quote) ?: "null"},")
        appendLine("    \"kind\": \"${context.targetKind.name}\",")
        appendLine("    \"distanceMeters\": ${numberOrNull(context.distanceMeters)},")
        appendLine("    \"etaSeconds\": ${numberOrNull(context.etaSeconds)}")
        appendLine("  },")
        appendLine("  \"resources\": {")
        appendLine("    \"fuelPercent\": ${numberOrNull(context.fuelPercent)},")
        appendLine("    \"hullPercent\": ${numberOrNull(context.hullPercent)}")
        appendLine("  },")
        appendLine("  \"hazard\": \"${context.hazard.name}\",")
        appendLine("  \"scan\": { \"bodyCount\": ${context.scannedBodyCount} },")
        appendLine("  \"notableFacts\": [")
        context.notableFacts.forEachIndexed { index, fact ->
            val comma = if (index == context.notableFacts.lastIndex) "" else ","
            appendLine("    ${quote(fact)}$comma")
        }
        appendLine("  ]")
        append("}")
    }

    private fun numberOrNull(value: Double?): String = value?.toString() ?: "null"

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** 供 `doctor` 用：只判断文件能否解析，不保留结果。 */
    fun canLoad(path: Path): Boolean =
        runCatching { load(path) }.isSuccess
}
