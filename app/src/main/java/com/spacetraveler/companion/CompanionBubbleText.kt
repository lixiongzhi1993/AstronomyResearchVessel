package com.spacetraveler.companion

import com.spacetraveler.math.Vec3

/**
 * 啾啾的**文本气泡**：内容排版与挂点（纯 Kotlin，JVM 可测）。
 *
 * 需求（2026-12-11 §c）：「文本气泡显示 AI 回复 / 鸟的即时反馈」（原例子是
 * `没有在平面放好，啾啾吃不到`，该门控已于 2026-12-11 14:0x 取消），气泡有一个
 * 尖角**指向蜂鸟头部**、显示面始终朝向玩家，文本输出完成后**超过 10 秒自动关闭**。
 * 这三条里"排版成几行""尖角指向哪""几秒后关"都是可断言的，全部落在这里；
 * 画成位图、上传贴图那一半在 `companion/adapter/CompanionBubble`。
 *
 * ## 文本从哪来（2026-12-11 15:2x 负责人定口径）
 *
 * **只说鸟自己的话**：脚本驱动的句子全在 `companion/CompanionUtterance`，
 * 每条必配一条鸟鸣（有文本必有鸟叫）。玩家说的指令不许回显成气泡 ——
 * 那是玩家的声音，不是鸟的台词。AI 回复接进来时同样遵守"有文本必有声音"（它自带 TTS）。
 *
 * ## 为什么气泡尺寸是常量而不是随文字变
 *
 * 随文字变会让尖角位置与四边形的中心一起漂移，指向就从"鸟头"变成"鸟头附近某处"；
 * 固定画布 + 居中排版能让尖角始终钉在 [CompanionBubblePlacement] 算出的那个点上。
 */
object CompanionBubbleText {

    /** 气泡显示时长（秒）。需求原文「超过 10 秒自动关闭」。 */
    const val SHOW_SECONDS: Float = 10f

    /** 最多几行；超出的部分截断（气泡不是日志窗，读不完就该短）。 */
    const val MAX_LINES: Int = 3

    /** 一行最多几个字（按汉字等宽量；英文按 2 个半角折 1 个汉字的近似在 [wrap] 里处理）。 */
    const val CHARS_PER_LINE: Int = 9

    /** 超长截断时接在最后一行的尾巴。 */
    const val ELLIPSIS: String = "…"

    /** 气泡四边形宽度（米）：约 34 cm，一臂距离下 3 行字刚好读得清。 */
    const val WIDTH_M: Float = 0.34f

    /** 气泡四边形高度（米）：含底部尖角（尖角占 [TAIL_HEIGHT_M]）。 */
    const val HEIGHT_M: Float = 0.17f

    /** 底部尖角高度（米）：这一段的尖端钉在鸟头上方。 */
    const val TAIL_HEIGHT_M: Float = 0.035f

    /** 尖角尖端到鸟头的间隙（米）：留 5 cm 免得贴脸。 */
    const val HEAD_GAP_M: Float = 0.05f

    /** 位图像素宽（2 的幂，平台贴图友好）。 */
    const val TEXTURE_WIDTH_PX: Int = 512

    /** 位图像素高。 */
    const val TEXTURE_HEIGHT_PX: Int = 256

    /**
     * 按"每行最多 [charsPerLine] 个字"折行。
     *
     * 半角字符按半个字计（`A` / 数字 / 空格），全角按 1 个字；这是给固定宽度画布的近似，
     * 精确宽度由光栅化那一侧用 `Paint.measureText` 再校一次。
     *
     * @param text 原文本（换行符会被当作强制断行）
     * @param charsPerLine 每行上限（全角字数）
     * @param maxLines 最多行数；超出时最后一行补 [ELLIPSIS]
     * @return 至少一行；空白文本返回空列表（气泡不该画出一个空框）
     */
    fun wrap(
        text: String,
        charsPerLine: Int = CHARS_PER_LINE,
        maxLines: Int = MAX_LINES,
    ): List<String> {
        val normalized = text.trim()
        if (normalized.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        for (hardLine in normalized.split('\n')) {
            var buffer = StringBuilder()
            var used = 0f
            for (char in hardLine) {
                val cost = if (isWide(char)) 1f else 0.5f
                if (used + cost > charsPerLine + 1e-3f && buffer.isNotEmpty()) {
                    lines += buffer.toString()
                    buffer = StringBuilder()
                    used = 0f
                }
                buffer.append(char)
                used += cost
            }
            if (buffer.isNotEmpty()) lines += buffer.toString()
        }
        if (lines.size <= maxLines) return lines
        val kept = lines.take(maxLines).toMutableList()
        kept[maxLines - 1] = kept[maxLines - 1].trimEnd() + ELLIPSIS
        return kept
    }

    /** 半角（`0x20..0x7E`）按半个字算宽度，其余（汉字 / 全角标点）按一个字。 */
    fun isWide(char: Char): Boolean = char.code !in 0x20..0x7E
}

/**
 * 气泡四边形的一次姿态（中心 + 正面朝向 + 上方向，均为**内容空间**米制单位）。
 *
 * @param centerM 四边形中心（米，内容空间）；尖角尖端在本帧的锚点上
 * @param toEye 四边形正面朝向（单位向量，指向眼睛）
 * @param upAxis 四边形上方向（单位向量，与 [toEye] 正交）
 */
data class CompanionBubblePose(
    val centerM: Vec3,
    val toEye: Vec3,
    val upAxis: Vec3,
)

/**
 * 把"鸟头 + 眼睛"算成气泡姿态（纯函数）。
 *
 * 规则（需求 §c：尖角指向鸟头、显示面始终朝向玩家）：
 * 1. 尖角尖端 = 鸟头顶 + [CompanionBubbleText.HEAD_GAP_M]（沿世界 +Y）；
 * 2. 四边形中心 = 尖端 + 上方向 × 半高（尖角在底部，所以中心要往上提）；
 * 3. 正面朝向 = 中心 → 眼睛的**水平**方向（只转偏航），上方向恒为世界 +Y：
 *    气泡像漫画对话框一样永远立着，尖角始终朝正下方指着鸟头。
 *    这一段是**产品取舍**：全向 billboard 在仰视时会把尖角转歪，而"尖角指向鸟头"
 *    是需求里写死的判据，优先级更高。
 */
object CompanionBubblePlacement {

    /**
     * @param headM 蜂鸟头部（米，内容空间）
     * @param eyeM 玩家眼睛（米，内容空间）
     * @param heightM 四边形高度（米）
     * @param gapM 尖角尖端到鸟头的间隙（米）
     * @return 姿态；眼睛与气泡重合（退化）时退回"朝正前方"的稳定姿态
     */
    fun pose(
        headM: Vec3,
        eyeM: Vec3,
        heightM: Float = CompanionBubbleText.HEIGHT_M,
        gapM: Float = CompanionBubbleText.HEAD_GAP_M,
    ): CompanionBubblePose {
        val tipM = headM + Vec3.UP * gapM
        val center = tipM + Vec3.UP * (heightM * 0.5f)
        // 只转偏航（竖直面）：气泡像漫画里的对话框一样**永远立着**，尖角始终朝正下方指着鸟头。
        // 全向 billboard 会让气泡跟着仰角一起歪 —— 尖角就会斜着戳到鸟头旁边，且"上方向"
        // 与尖角方向不再一致，两处口径互相打架。
        val flat = Vec3(eyeM.x - center.x, 0f, eyeM.z - center.z)
        val toEye = if (flat.lengthSquared() < 1e-6f) Vec3.FORWARD else flat.normalized()
        return CompanionBubblePose(centerM = center, toEye = toEye, upAxis = Vec3.UP)
    }
}
