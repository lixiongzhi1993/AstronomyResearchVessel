package com.spacetraveler.interaction

import com.spacetraveler.math.Vec3
import java.util.Locale

/**
 * 抓握**未命中**的限频取证（BUG-0305 的可观测性修复）。
 *
 * ## 为什么需要它
 *
 * 2026-12-08 真机上四个抓握适配器（平板 / 舷窗 / 望远镜支架 / 家具）都只在**命中时**
 * 打日志，握拳 23 次、命中 0 条 —— 但"0 条命中"本身证明不了任何事：
 *
 * | 实际原因 | 现象是否相同 |
 * | --- | --- |
 * | 掌心坐标不是 Stage 米（口径错） | 是 |
 * | 手真的没伸到物件旁边 | 是 |
 * | 适配器那一帧根本没跑到（早退 / 被闸挡住） | 是 |
 * | 握拳与掌心来自不同帧 / 不同手 | 是 |
 *
 * 四种原因的修法完全不同，没有读数就只能猜。所以这里只做一件事：
 * **握拳但没贴到时，按固定间隔把"手在哪、目标在哪、差多少、判定上限是多少"打一行**。
 * 有这一行，上面四种原因就能靠一次真机复现分辨出来。
 *
 * ## 为什么不是"每帧都打"
 *
 * 握拳可能持续数秒，60 Hz 下每帧一行会把日志冲爆（真机 logcat 缓冲几秒就滚完）。
 * 1 s 一条足够看清"手在往哪移动、离目标还剩多少"，也不影响帧率。
 *
 * ## 为什么由调用方拼文本
 *
 * 每个适配器的"目标"定义不同（平板盒体距离 / 窗轮廓距离 / 支架半径），
 * 拼字符串要读适配器的内部量。这里只负责**限频**与统一的格式前缀，
 * 文本用 lambda 懒构造 —— 被限频挡掉的那些帧不该付出拼字符串的代价。
 */
class GrabProbe(
    /** 标签：出现在行首，用来分辨是哪一个适配器打的（如 `TABLET-GRAB`）。 */
    private val tag: String,
    /** 两条读数之间的最小间隔（秒）；1 s 是"看得出手在移动"与"不刷屏"的折中。 */
    private val intervalSeconds: Double = DEFAULT_INTERVAL_SECONDS,
) {

    /** 上一次真正打出的时刻（秒）；初值取负无穷 = 第一条立刻打。 */
    private var lastSeconds: Double = Double.NEGATIVE_INFINITY

    /**
     * 取一条限频读数。
     *
     * @param nowSeconds 单调时钟（秒）；非有限值时不打（时钟坏了就不要污染日志）
     * @param text 本帧要打的正文；**只有真的到了间隔才调用**
     * @return 要打的那一行（已带标签）；`null` = 限频挡掉 / 时钟不可用
     */
    fun take(nowSeconds: Double, text: () -> String): String? {
        if (!nowSeconds.isFinite()) return null
        if (nowSeconds - lastSeconds < intervalSeconds) return null
        lastSeconds = nowSeconds
        return "$tag: ${text()}"
    }

    /** 清掉限频记忆：下一次调用立刻能打（换目标 / 松拳后重新开始观察时用）。 */
    fun reset() {
        lastSeconds = Double.NEGATIVE_INFINITY
    }

    companion object {

        /** 默认限频间隔（秒）。 */
        const val DEFAULT_INTERVAL_SECONDS: Double = 1.0

        /**
         * 一条"握拳但未够到"的标准正文。
         *
         * 故意把**手的位置**写全（三轴 + 单位）：坐标口径错位最常见的表现就是
         * 整条读数在"手应该到的地方"旁边的某个固定偏移上，三轴一起看才认得出。
         *
         * @param handM 掌心位置（米，Stage）
         * @param targetLabel 目标的人读名（"平板" / "#3 的外边框" …）
         * @param gapM 当前手到目标判定体的距离（米）
         * @param reachM 判据上限（米）：`gapM <= reachM` 才算命中
         */
        fun missLine(handM: Vec3, targetLabel: String, gapM: Float, reachM: Float): String =
            String.format(
                Locale.US,
                "握拳但未够到 %s：手=%s 距=%.1fcm 判据≤%.1fcm",
                targetLabel,
                handM.describe(),
                gapM * 100f,
                reachM * 100f,
            )

        /**
         * 一条"握拳但拿不到手位置"的正文。
         *
         * 这是 BUG-0305 的另一半盲区：`handM == null` 时旧代码直接早退、一行都不打，
         * 于是"关节没给掌心"与"手离得远"在日志上完全一样。
         *
         * @param targetLabel 目标的人读名
         * @param frameCount 本帧拿到的手数（0 = 一帧手部数据都没有）
         */
        fun noHandLine(targetLabel: String, frameCount: Int): String = String.format(
            Locale.US,
            "握拳但拿到的手位置为空，无法判 %s（本帧手=%d 只；关节缺 PALM 时至少要有掌骨或 WRIST）",
            targetLabel,
            frameCount,
        )
    }
}
