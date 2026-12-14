package com.spacetraveler.companion

/**
 * 啾啾**自己说的话**（脚本驱动的"鸟的语言"，纯 Kotlin，JVM 可测）。
 *
 * ## 为什么不许回显玩家的指令
 *
 * 旧实现把 `来吃饭` / `来啦` / `去那边` 直接画在鸟头上。负责人 2026-12-11 指出这是错位的：
 * 那几句话是**玩家的命令**（麦克风 → STT 文本 → 截取指令），鸟只是执行者；
 * 把玩家说的话当成鸟说的话展示给玩家，等于对着镜子读字幕。
 *
 * 现在每一条气泡都是鸟自己的一句话，写法有两条约定：
 *
 * 1. **以拟声开头**（`啾…` / `啾！` / `啾～`）：先听到叫，才读到字；
 * 2. 拟声之后最多一句短语（≤ [CompanionBubbleText.CHARS_PER_LINE] ×
 *    [CompanionBubbleText.MAX_LINES] 个全角字，否则气泡会截断成省略号）。
 *
 * ## 有文本必有鸟叫，有鸟叫不一定有文本
 *
 * 由**类型**保证，不是靠调用方自觉：
 *
 * - 每条 [CompanionUtterance] 都必须指定 [sound]（构造函数必填），所以"只给文本不给声音"编译不过；
 * - [sound] 不允许是 [CompanionSound.WING_HUM]（见 `init`）：振翅是机械运转声，不是"叫"；
 * - 反过来成立：`CompanionVoice.ambientChirp` 的定时鸟鸣、召唤 / 吃饱的事件鸟鸣
 *   都可以**没有文本**单独响 —— "有鸟叫不一定有文本"。
 *
 * 静音期（「安静」指令之后）由 `CompanionSystem.speak` 拦在更外面：不能叫的时候也不给文本，
 * 否则一条没有声音的文本会让玩家以为"它还在说话"。
 *
 * ## 什么时候**不该**有文本
 *
 * 技术故障（资产加载失败、场景容器没就绪）不是鸟的想法，不许画成鸟的气泡：
 * 那时鸟可能根本不在场。这类只进日志与调试回执。
 *
 * @property text 气泡文本（鸟的口吻，以拟声开头，短句）
 * @property sound 与文本同时响的那一条鸟鸣（必填；不能是振翅声）
 */
enum class CompanionUtterance(
    val text: String,
    val sound: CompanionSound,
) {

    /** 「过来」：飞到眼前悬停、等玩家手势（问候音，需求 §c 原文"发出啾啾鸟叫声"）。 */
    COME("啾！我来啦", CompanionSound.CHIRP_GREETING),

    /** 「去那边」：已经解算出落点，起飞过去。 */
    GO_THERE("啾！这就过去", CompanionSound.CHIRP_HAPPY),

    /** 「去那边」但视线里没有可落的水平面（平视 / 抬头）：问一句，不改世界状态。 */
    NO_LANDING("啾？哪边呀", CompanionSound.CHIRP_BORED),

    /** 「安静」被接受：**这一声叫完**才进入静音期（静音期内不再叫、也不再给文本）。 */
    QUIET_ACK("啾…那我先安静", CompanionSound.CHIRP_BORED),

    /** 「来吃饭」/ 饿了：看见花蜜，起飞过去（"馋"用饿的哀求音，与吃完的满足音区分）。 */
    EAT_FOUND("啾！有蜜！", CompanionSound.CHIRP_HUNGRY),

    /** 想吃饭但场景里没有花：说明原因，不制造"飞过去又飞回来"的空动作。 */
    NO_FLOWER("啾…没看到花", CompanionSound.CHIRP_BORED),

    /** 花在但已被抽干（花瓣花蕊都已消失）：只剩空杆。 */
    FLOWER_EMPTY("啾？这朵空了", CompanionSound.CHIRP_BORED),

    /** 采蜜结算完成（吃完 / 抽干）：满足的三连音，与 [EAT_FOUND] 成对。 */
    EAT_DONE("啾～好甜", CompanionSound.CHIRP_HAPPY),

    /** 去花的路上超时（够不着 / 被挡）：这是"着急"音色的正式用途。 */
    EAT_UNREACHABLE("啾！够不着", CompanionSound.CHIRP_ANXIOUS),

    /** 采蜜途中花被玩家搬走：这段飞行已经没有意义，退回悬停并问一句。 */
    FLOWER_MOVED("啾？花呢", CompanionSound.CHIRP_ANXIOUS),

    /**
     * 「回去」：已经朝休息支架起飞（需求 2026-12-14）。
     *
     * 用轻快音而不是"服从"的短音：回支架对鸟来说是"回家"，不是被赶走；
     * 与 [COME]（问候音）成对，玩家听得出两个方向相反的动作。
     */
    GO_BACK("啾！回去啦", CompanionSound.CHIRP_HAPPY),

    /** 「回去」但没有休息支架（没召唤 / 已收起）：说明原因，不制造空飞。 */
    NO_PERCH("啾？栖杆呢", CompanionSound.CHIRP_BORED),
    ;

    init {
        require(text.isNotBlank()) { "鸟说的话不能是空文本：$name" }
        require(sound != CompanionSound.WING_HUM) {
            "振翅声不是鸟鸣，不能作为「$name」的伴音（有文本必有鸟叫）"
        }
    }
}
