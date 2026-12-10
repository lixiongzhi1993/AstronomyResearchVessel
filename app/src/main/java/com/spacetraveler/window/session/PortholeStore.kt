package com.spacetraveler.window.session

import android.content.Context
import android.util.Log

/**
 * **舷窗布置的持久化**：把整份 [PortholeSnapshot] 写进 `SharedPreferences`（缺口 #1）。
 *
 * ## 为什么它住在 `window` 而不是 `platform`（R7，2026-12-05）
 *
 * 存档格式由 [PortholeRegistryCodec] 定义，那是窗面领域的一部分（哪些字段必须同时成立、
 * 版本号怎么升）。放在最低层会让 `platform` 反向 import `window`。规则是
 * **适配器跟着被存的数据走**（与 `starmap/StarMapNavStore`、`flight/FlightSaveStore` 同一口径）。
 *
 * ## 为什么整份存成一段文本
 *
 * 舷窗是"一份整体布置"：状态、墙面、重心、几何必须同时成立。拆成十几个偏好键之后，
 * 写一半被杀进程会留下自相矛盾的存档（墙是新的、形状是旧的），而每个键单独看都合法。
 * 编解码在 [PortholeRegistryCodec]（纯函数、JVM 可测），这里只负责 IO。
 *
 * ## 读失败 / 写失败怎么办
 *
 * - 读失败（偏好打不开 / 文本损坏 / 版本不认识）：返回 `null`，调用方走"首次启动"的
 *   默认布置。**不抛异常**：舷窗丢了是"回出厂"，不能把 Stage 一起拖死。
 * - 写失败：只记一行警告。布置是"下次启动的便利"，不是运行时依赖。
 *
 * ## 何时写
 *
 * 写入时机由调用方决定（组合根按"变更后 1 s 内最多一次 + 退出时补一次"）。
 * 这里不做节流：只有调用方知道"此刻的布置是否稳定到值得存"。
 */
class PortholeStore(context: Context) {

    private val preferences =
        runCatching {
            context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        }.onFailure { Log.w(TAG, "PORTHOLE-SAVE: 打开偏好失败 -> ${it.message}") }
            .getOrNull()

    /**
     * 读上一次的布置；没有记录 / 记录不可信时返回 `null`。
     *
     * 返回 `null` 时调用方应当安装默认窗，而不是"沿用空表"：空表同样会让
     * `PortholeEditorHost` 装默认窗，两条路径最终一致，但打日志时必须能分开
     * （"没有存档" vs "存档损坏"）。
     */
    fun read(): PortholeSnapshot? {
        val prefs = preferences ?: return null
        val text =
            runCatching { prefs.getString(KEY_SNAPSHOT, null) }
                .onFailure { Log.w(TAG, "PORTHOLE-SAVE: 读取失败 -> ${it.message}") }
                .getOrNull()
        if (text.isNullOrBlank()) return null
        val snapshot = PortholeRegistryCodec.decode(text)
        if (snapshot == null) {
            // 明确说"存档无效"而不是静默回默认：玩家报"窗没了"时要能指到这一行
            Log.w(TAG, "PORTHOLE-SAVE: 布置存档无效（长度=${text.length}），回默认布置")
            return null
        }
        Log.i(TAG, "PORTHOLE-SAVE: 读到布置 ${snapshot.records.size} 扇 下一id=${snapshot.nextId}")
        return snapshot
    }

    /**
     * 写一份布置（覆盖旧存档）。
     *
     * @param snapshot 要存的快照
     * @return 是否真的写下去了（`false` = 偏好不可用 / 写失败）
     */
    fun write(snapshot: PortholeSnapshot): Boolean {
        val prefs = preferences ?: return false
        val text = PortholeRegistryCodec.encode(snapshot.records, snapshot.nextId)
        return runCatching {
            // `commit()` 而不是 `apply()`：布置变更稀疏（玩家动作驱动、且已节流到 1 s 一次），
            // 而"刚摆好就退出"是很常见的操作，异步写有概率还没落盘就被杀进程。
            prefs.edit().putString(KEY_SNAPSHOT, text).commit()
        }.onFailure { Log.w(TAG, "PORTHOLE-SAVE: 写入失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 「左右侧舷窗是否已补齐」的一次性迁移标志。
     *
     * 为什么需要它，而不是靠版本号：`PortholeRegistryCodec.VERSION` 描述的是**存档格式**，
     * 而"默认布置包含左右侧窗"是**布局语义**。如果用版本号承载，那么"房间这次没扫到左右墙、
     * 一扇都没装上"也会把版本写高，玩家换到有侧墙的房间后就永远补不上。
     *
     * 语义：本机升级后第一次启动为 `false` → 组合根把两侧缺的窗装一次 → 装齐后置 `true`。
     * 置位之后玩家自己删掉侧窗不会被强行装回（默认布置只在注册表为空 / 刚重铺时动手）。
     */
    fun isSideViewportsInstalled(): Boolean {
        val prefs = preferences ?: return false
        return runCatching { prefs.getBoolean(KEY_SIDE_VIEWPORTS, false) }
            .onFailure { Log.w(TAG, "PORTHOLE-SAVE: 读侧舷窗标志失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    /** 记录"左右侧舷窗已补齐"（见 [isSideViewportsInstalled]）。写失败只记一行警告。 */
    fun markSideViewportsInstalled() {
        val prefs = preferences ?: return
        runCatching { prefs.edit().putBoolean(KEY_SIDE_VIEWPORTS, true).commit() }
            .onFailure { Log.w(TAG, "PORTHOLE-SAVE: 写侧舷窗标志失败 -> ${it.message}") }
    }

    /** 清掉布置记录（调试 `porthole clear` / 玩家删光窗时用）：下次启动回默认布置。 */
    fun clear() {
        val prefs = preferences ?: return
        runCatching {
            prefs.edit().remove(KEY_SNAPSHOT).remove(KEY_SIDE_VIEWPORTS).commit()
        }.onFailure { Log.w(TAG, "PORTHOLE-SAVE: 清除失败 -> ${it.message}") }
        Log.i(TAG, "PORTHOLE-SAVE: 已清除布置存档，下次启动回默认布置")
    }

    private companion object {
        /** 与飞行存档 / 舱内布局分开：舷窗布置将来可能有多个房间槽位。 */
        const val PREFERENCES_NAME = "porthole_layout"

        /** 单槽位键。 */
        const val KEY_SNAPSHOT = "porthole.snapshot"

        /** 左右侧舷窗是否已补齐（一次性迁移标志，见 [isSideViewportsInstalled]）。 */
        const val KEY_SIDE_VIEWPORTS = "porthole.sideViewports"

        const val TAG = "SpaceTraveler"
    }
}
