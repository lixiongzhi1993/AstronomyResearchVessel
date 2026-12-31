package com.spacetraveler.porthole

import android.util.Log
import com.spacetraveler.universe.SkyBody

/** 每个舷窗空间独立记录原因。圆面重新接管或拆场时清除旧的去重键。 */
internal class DiscSkipLog {
    /**
     * 上一次记录的「天球圆面没接管」原因**类别**（key = 天体 label，value = 括号前的类别键）。
     *
     * 存在的理由：外部视角下"窗外没有行星"有两种完全不同的原因 —— **框不进窗**
     * 与**该画但没画**（参数不可用 / 别的带已接管 / 世界根未建）。两者在截图上都是星空，
     * 只能靠这条读数区分。只在**类别**变化时打一行，60 Hz 下不刷屏
     * （存整条原因串会让逐帧变的夹角值把去重顶掉，见 [log] / BUG-0183）。
     */
    private val discSkipReasons = HashMap<String, String>()

    fun remove(label: String) {
        discSkipReasons.remove(label)
    }

    fun clear() = discSkipReasons.clear()

    fun tiny(sky: SkyBody) {
        log(sky.label, "角径过小") {
            "（半角=${"%.2f".format(sky.halfAngleDegrees)}° < ${MIN_DISC_HALF_ANGLE_DEG}°，该由 impostor 画）"
        }
    }

    /**
     * 记一次「圆面没接管」的原因（同一天体、同一**类别**只打一次日志）。
     *
     * 去重键用 [discSkipLogCategory]（括号前的类别），**不是**整条原因串：
     * 原因里带着「最近窗法线夹角=47.0° 天体半角=0.03°」这种逐帧变的量，按整串比等于没去重 ——
     * 2026-11-23 实测 T1 接近段每帧一条（5 s 内 537 行），把「圆面已接管」那一行顶出了
     * logcat 环缓冲，取证时只能看到"未接管"看不到"接管过"（BUG-0183，与 BUG-0179 / BUG-0128 同类）。
     *
     * 换类别（锥外 → 角径过小 → T2 接管）时照旧各打一行，读数不会因此变哑。
     *
     * @param label 天体 label（与 [SkyBody.label] 同一套 key）
     * @param reason 一句话原因，取值来自 [updatePlanetSphereProxies] 的几个出口
     */
    internal inline fun log(label: String, reason: String, detail: () -> String = { "" }) {
        val category = discSkipLogCategory(reason)
        if (discSkipReasons.put(label, category) == category) return
        Log.i(TAG_PORTHOLE_SPACE, "SURFACE-DISC: 未接管 天体=$label 原因=$reason${detail()}")
    }
}

/**
 * 「圆面没接管」原因串 → 去重用的**类别键**（取第一个全角括号之前的文字）。
 *
 * 各出口的原因串都写成 `类别（逐帧会变的数字）`：
 * `注视锥外（最近窗法线夹角=47.0° 天体半角=0.03°）`、`角径过小（半角=7.60° < …）`。
 * 括号里那半截每帧都不同（夹角随飞船位置变），拿整串当去重键等于每帧一条。
 *
 * 为什么类别键只取到括号前：**括号前的类别才是"为什么没画"的答案**，括号里只是当帧的数值；
 * 而数值一旦进了去重键，日志量就由帧率决定（2026-11-23 实测 5 s 537 行，BUG-0183）。
 *
 * @param reason 一句原因串（见 [PortholeSpace.updatePlanetSphereProxies] 的各出口）
 * @return 括号前的类别；没有括号时返回整串（原样比较，行为与旧实现一致）
 */
internal fun discSkipLogCategory(reason: String): String = reason.substringBefore('（').trim()
