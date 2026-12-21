package com.spacetraveler.musicbox.record

/**
 * 生成唱片的**阶段**（只用于进度回报，不参与任何判定）。
 *
 * ## 为什么要有它
 *
 * 一张 40 MB 音轨的唱片在模拟器上要 60 s 以上，期间界面只有一句"生成中…"，
 * 玩家无法区分"在烘焙贴图"和"已经卡死"。阶段号让平板能逐段换文案
 * （`MusicBoxSystem.buildRecord` 把它翻成 [lastBuildMessage]）。
 *
 * ## 顺序
 *
 * 枚举声明顺序就是**时间顺序**，每次生成按顺序各回调一次（允许中间失败提前结束）。
 * 不要在某个阶段里再回调前面的阶段 —— 进度条式的回退会让界面看起来在重来。
 */
enum class RecordBuildStage {

    /** 检查曲目规则、拼清单 / 播放状态等轻量准备。 */
    PREPARING,

    /** 烘焙等距柱状反照率贴图（最慢的一段，缓存命中时几乎为 0）。 */
    BAKING_ALBEDO,

    /** 烘焙列表 / 文件管理器用的圆面封面。 */
    BAKING_COVER,

    /** 读源音频的真实长度（并发起后续拷贝）。 */
    READING_SOURCE,

    /** 把封面、贴图、音轨流式写进容器。 */
    WRITING,

    /** 写完后的结构 / CRC / 内容哈希自检。 */
    VERIFYING,
}
