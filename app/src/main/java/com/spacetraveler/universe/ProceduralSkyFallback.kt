package com.spacetraveler.universe

/**
 * 静态阶段与旧图归属分开判断。刚进程序化星系时全景照片属于母星系，
 * 此时只显示目标星系自己的星点和中性底。桶内移动允许复用同星系旧图，
 * 直到新图注册且换绑成功。等待期间仍保留订单，只有最终失败才撤单。
 */
object ProceduralSkyFallback {

    /** 订单键以完整星系 ID 和竖线开头。不能把 g10 的天图交给 g1。 */
    internal fun canReuse(boundKey: String?, galaxyId: String): Boolean =
        boundKey != null && boundKey.startsWith(galaxyId) && boundKey.getOrNull(galaxyId.length) == '|'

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

        /** 只保留属于目标星系的底图。 */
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
