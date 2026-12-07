package com.spacetraveler.universe

/**
 * 程序化天图**还没绑上**时，窗外该拿什么当底图（纯函数，JVM 可测）。
 *
 * ## 为什么需要这条规则（缺口 #22 后半）
 *
 * 程序化星系档的窗外底图**就是**"这一片天"的全部内容：换一个星系就必须换一张。
 * 旧实现只有一条兜底 —— 天图没烘好就**保留当前底图**。这在"还在烘"时是对的
 * （玩家能看到上一片天，而且那 0.3 s 有白光遮住），但在**烘焙失败**时是错的：
 * 玩家明明到了新星系，窗外却是**上一颗星系**的天 —— 那是原则 1 禁止的假天空，
 * 比黑底更糟（黑底是"没画出来"，假天空是"画了错的东西"）。
 *
 * 所以只有三种状态、三种做法，必须显式区分。
 *
 * ## 三档的判据
 *
 * | 状态 | 什么时候 | 底图 |
 * | --- | --- | --- |
 * | [BakeStatus.READY] | `GalaxySkyTextureCache.isReady` 为真 | 换成这张烘好的天图 |
 * | [BakeStatus.BAKING] | 没烘好、也没失败过 | **保留当前底图**（有白光遮住，且时间有限） |
 * | [BakeStatus.FAILED] | 烘焙失败集里有这个键，或注册两次都失败 | **黑底**（`sharedVoidSkyTexture`），星空层 / 深空层照常 |
 */
object ProceduralSkyFallback {

    /** 该订单的天图处于哪一阶段。 */
    enum class BakeStatus {
        /** 已经烘好、可以绑。 */
        READY,

        /** 还在后台烘，或还没开始。 */
        BAKING,

        /** 烘不出来（生成失败 / 注册两次都失败）；本次舞台生命周期内不再重试。 */
        FAILED,
    }

    /** 这一帧窗外底图该做什么。 */
    enum class Backdrop {
        /** 绑这张烘好的天图。 */
        SHOW_BAKED_SKY,

        /** 保留当前底图，等白光窗口里的绑定。 */
        KEEP_PREVIOUS,

        /** 改黑底，**不许**继续显示上一颗星系的天。 */
        BLACK_SKY,
    }

    /**
     * 按烘焙阶段给出底图做法。
     *
     * @param status 该订单的天图阶段
     * @return 底图做法（永不为空）
     */
    fun backdropFor(status: BakeStatus): Backdrop =
        when (status) {
            BakeStatus.READY -> Backdrop.SHOW_BAKED_SKY
            BakeStatus.BAKING -> Backdrop.KEEP_PREVIOUS
            BakeStatus.FAILED -> Backdrop.BLACK_SKY
        }
}
