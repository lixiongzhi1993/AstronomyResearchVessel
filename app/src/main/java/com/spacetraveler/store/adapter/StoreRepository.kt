package com.spacetraveler.store.adapter

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.store.StoreCatalog
import com.spacetraveler.store.StoreState
import com.spacetraveler.store.StoreStateCodec

/**
 * 商城状态的**装配层**：装载 / 落盘 / 变更通知（本包唯一碰 Android 的地方）。
 *
 * ## 为什么包一层
 *
 * 领域层 [StoreState] 不知道磁盘存在；界面也不该自己写盘 —— 否则"买了但没保存"
 * 这种缺陷要在重启后才发现。所有写操作都从这里过一遍，**改了就存**。
 *
 * ## 重组信号
 *
 * [version] 是 Compose 状态，由 [StoreState.addListener] 更新。
 * 界面读一次 [version] 再读快照，就能在购买 / 取出后立即刷新；
 * 领域层不必 import Compose。
 *
 * ## 启动容错
 *
 * 版本不认识 / 文件坏掉时按"空存档"启动并**不覆盖**旧文件：
 * 覆盖会让玩家在升级一次之后永久丢掉已购商品。下一次真正购买时才写新格式。
 */
class StoreRepository private constructor(private val preferences: SharedPreferences) {

    /** 领域状态（唯一写者）。 */
    val state: StoreState = StoreState()

    /**
     * 内容版本（Compose 可观察）。
     *
     * 初值取 [StoreState.version]；装载完之后再同步一次，界面第一次组合就能读到正确内容。
     */
    var version: Long by mutableStateOf(0L)
        private set

    init {
        // 目录写错时在构造期就炸，不要带着脏目录去读玩家的存档
        StoreCatalog.validate()
        load()
        state.addListener { version = state.version }
        version = state.version
    }

    /** 购买（失败不改状态、不写盘）。 */
    fun purchase(id: String): StoreState.PurchaseOutcome {
        val outcome = state.purchase(id)
        if (outcome == StoreState.PurchaseOutcome.BOUGHT) save()
        return outcome
    }

    /** 取出珍藏品（替换同组旧皮肤时也写盘）。 */
    fun takeOut(id: String): StoreState.TakeOutOutcome {
        val outcome = state.takeOut(id)
        if (outcome is StoreState.TakeOutOutcome.TakenOut) save()
        return outcome
    }

    /** 收起珍藏品。 */
    fun putAway(id: String): Boolean {
        val changed = state.putAway(id)
        if (changed) save()
        return changed
    }

    /** 用掉一件消耗品（返回 `false` 时调用方**不要**做世界动作）。 */
    fun useConsumable(id: String): Boolean {
        val used = state.useConsumable(id)
        if (used) save()
        return used
    }

    /** 装载（坏档按空存档处理，不覆盖文件）。 */
    private fun load() {
        val text = preferences.getString(KEY_STATE, null) ?: return
        val snapshot = StoreStateCodec.decode(text) ?: return
        state.restore(owned = snapshot.owned, equipped = snapshot.equipped)
    }

    /** 落盘（`apply` 异步写，不阻塞点击）。 */
    private fun save() {
        val text =
            StoreStateCodec.encode(
                owned = state.ownedSnapshot(),
                equipped = state.equippedSnapshot(),
            )
        preferences.edit().putString(KEY_STATE, text).apply()
    }

    companion object {

        /** 与其他设置共用 `spacetraveler_settings`（商城不是独立账号体系）。 */
        private const val PREFERENCES_NAME: String = "spacetraveler_settings"

        /** 商城状态键。 */
        private const val KEY_STATE: String = "store_state_v1"

        /**
         * 建一个商城装配层。
         *
         * @param context 只取 `applicationContext`（不持有 Activity）
         */
        fun create(context: Context): StoreRepository =
            StoreRepository(
                context.applicationContext.getSharedPreferences(
                    PREFERENCES_NAME,
                    Context.MODE_PRIVATE,
                ),
            )
    }
}
