package com.spacetraveler.architecture

import java.io.File

/**
 * **点击必须如实申报交互源类型**（BUG-0325 的静态闸）。
 *
 * ## 为什么这条必须是静态闸
 *
 * 2026-12-09 真机：真实手部捏合判出来了（日志有 `CABIN-HAND: 捏合 → 排入一次点击`），
 * 但注入时**没带类型**，消费侧只好按默认的 `RAY_PINCH`（手柄扳机）去问白名单，
 * 而白名单按产品口径只放行 `GAZE_PINCH + DIRECT_PINCH + POKE` ⇒ 每一次捏合都被
 * "源开关拒绝"整条丢掉。用户看到的就是「掐捏不灵敏 / 放置星图捏合多次无反应」。
 *
 * 这条错法在真机上表现为"什么都没发生"，**没有任何异常、没有任何画面变化**，
 * 只能靠日志里那行"被源开关拒绝"才看得出来。所以必须用静态闸把两个写侧钉住：
 *
 * 1. 手部捏合（`flushHandClick`）必须申报 `ClickKind.DIRECT_PINCH` —— 它就是近场直接捏合，
 *    不是手柄扳机；
 * 2. 消费侧不许把类型写死成 `RAY_PINCH`（那样所有自建输入又会被一起拒掉）。
 *
 * 只读文本、不编译，毫秒级跑完。
 */
object ClickSourceDeclarationRules {

    /** 组合根（相对 `app/src/main/java/com/spacetraveler`）。 */
    private const val HOST_FILE = "tablet/PortholeEditorHost.kt"

    /** 手部捏合注入点必须出现的类型申报。 */
    private const val HAND_PINCH_DECLARATION = "injectClick(ClickKind.DIRECT_PINCH)"

    /** 消费侧不许出现的写死判据（类型必须来自这一次点击自己的申报）。 */
    private val HARD_CODED_GATE =
        listOf(
            "allows(ClickKind.RAY_PINCH)",
            "allows(ClickKind.GAZE_PINCH)",
            "allows(ClickKind.DIRECT_PINCH)",
            "allows(ClickKind.POKE)",
        )

    /**
     * 扫一遍组合根，返回所有违规（空 = 通过）。
     *
     * @param sourceRoot `app/src/main/java/com/spacetraveler`
     */
    fun violations(sourceRoot: File): List<String> {
        val file = File(sourceRoot, HOST_FILE)
        if (!file.isFile) {
            return listOf(
                "组合根文件不存在：$HOST_FILE —— 改名 / 删除请同步 ClickSourceDeclarationRules" +
                    "（否则这条闸静默失效）",
            )
        }
        val text = file.readText()
        val problems = mutableListOf<String>()
        if (!text.contains(HAND_PINCH_DECLARATION)) {
            problems +=
                "$HOST_FILE 里没有 `$HAND_PINCH_DECLARATION` —— 手部捏合必须申报 DIRECT_PINCH。" +
                    "申报成默认的 RAY_PINCH 会被产品白名单当「手柄扳机（已关闭）」整条丢掉，" +
                    "真机上表现为捏合无反应（BUG-0325）"
        }
        HARD_CODED_GATE.forEach { token ->
            if (text.contains(token)) {
                problems +=
                    "$HOST_FILE 出现写死的门控 `$token` —— 点击类型必须取这一次点击自己的申报" +
                        "（`consumeTriggerClickKind`），写死会把自建手势与调试注入一起拒掉（BUG-0325）"
            }
        }
        return problems
    }
}
