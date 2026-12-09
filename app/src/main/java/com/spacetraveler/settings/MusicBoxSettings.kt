package com.spacetraveler.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.musicbox.MusicBoxInstrument

/**
 * **天体唱片机的配置项**：中心乐器（钢琴 / 琵琶）。
 *
 * ## 归属
 *
 * 按 ADR-0031 §2.3，配置项放这里，与宏开关（`MusicBoxFeature.ENABLED`）分开：
 * 宏开关决定"这个功能存不存在"，本类只决定"存在的那个功能用哪件乐器"。
 *
 * ## 单一写者
 *
 * 本类是该偏好键的**唯一写者**（[setInstrument]）；装配层
 * `MusicBoxSystem` 只读 [instrument]，不再自己维护一份内存字段。
 * 两份状态一定会出现"设置页勾了琵琶、实际还挂钢琴"。
 *
 * ## 默认值
 *
 * 未设置 / 值写坏时回落到钢琴：与 2026-12-08 首版行为一致，不改变老存档的观感。
 *
 * ## 为什么读写走 [Store]
 *
 * 偏好本身只有"读一行 / 写一行"，但 JVM 单测里没有 Android `Context`。
 * 把这两行抽成后端之后，单测注入内存实现就能验证"默认值 / 写穿 / 重新构造后还在"，
 * 不必为一个配置项引入 Robolectric。
 */
class MusicBoxSettings internal constructor(private val store: Store) {

    /**
     * @param context 用于打开应用私有偏好文件（只取 `applicationContext`，不持有 Activity）
     */
    constructor(context: Context) : this(SharedPreferencesStore(context.applicationContext))

    /**
     * 中心乐器（已持久化）。
     *
     * 只被装配层读去决定挂哪份 GLB，以及设置页显示勾选；**不参与**播放 / 轨道等判定。
     * 值恒为 [MusicBoxInstrument.PIANO] 或 [MusicBoxInstrument.PIPA]。
     */
    var instrument: String by
        mutableStateOf(MusicBoxInstrument.normalize(store.read()))
        private set

    /**
     * 切换中心乐器。
     *
     * @param next 外部输入（大小写 / 空格都会被归一化）
     * @return 值真的变了返回 `true`（调用方据此决定要不要重建乐器实体）
     */
    fun setInstrument(next: String): Boolean {
        val normalized = MusicBoxInstrument.normalize(next)
        if (normalized == instrument) return false
        instrument = normalized
        store.write(normalized)
        return true
    }

    /** 偏好读写的最小后端（正式实现是 [SharedPreferencesStore]；单测用内存实现）。 */
    internal interface Store {
        /** 读原始字符串；没有写过返回 `null`。 */
        fun read(): String?

        /** 写入原始字符串（异步落盘由实现决定）。 */
        fun write(value: String)
    }

    /** 正式后端：与其他设置共用 `spacetraveler_settings`。 */
    private class SharedPreferencesStore(context: Context) : Store {
        private val preferences: SharedPreferences =
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

        override fun read(): String? = preferences.getString(KEY_INSTRUMENT, null)

        override fun write(value: String) {
            preferences.edit().putString(KEY_INSTRUMENT, value).apply()
        }
    }

    private companion object {
        /** 与其他设置共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 中心乐器的偏好键。 */
        const val KEY_INSTRUMENT = "musicbox.instrument"
    }
}
