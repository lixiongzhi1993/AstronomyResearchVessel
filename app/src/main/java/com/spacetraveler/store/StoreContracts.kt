package com.spacetraveler.store

import com.spacetraveler.universe.MoonDiagram
import androidx.annotation.StringRes
import com.spacetraveler.R

/**
 * 商城里的一颗**可收藏天体**（天体收藏卡的系统显示屏）。
 *
 * 卫星沿用母星的位置，另用 [moon] 画局部小轨道。选择家族任一成员可从列表切换。
 *
 * 轨道几何（归一化半径 / 相位角 / 配色）直接取 `hud.hudSystemBodiesOf`，与 hud-2
 * 轨道图**同一份实现**：同一个行星系在两张图上位置一致，也与窗外那颗同一相位。
 *
 * @param key 用于回传的稳定键（`planet:<index>` / `moon:<name>`），不是玩家可见文本
 * @param name 天体显示名（与导航页 / 航点同一份）
 * @param detail 类型说明（行星类别 / 「卫星」）
 * @param orbitFraction 轨道半径的归一化对数刻度（0..1）；`null` = 没有几何信息
 * @param azimuthDegrees 轨道图相位角（度，0 = 右，逆时针为正）
 * @param tintArgb 轨道图上的点色（ARGB，按天体类型）
 * @param parentKey 母行星的 key（卫星用）；`null` = 行星 / 伴生天体
 */
data class StoreCardBody(
    val key: String,
    val name: String,
    val detail: String,
    val orbitFraction: Float? = null,
    val azimuthDegrees: Float = 0f,
    val tintArgb: Int = CARD_TINT_FALLBACK_ARGB,
    val parentKey: String? = null,
    val isCenter: Boolean = false,
    val moon: MoonDiagram? = null,
    /** 行星半径占可用径向区间的上限，卫星继承母行星的尺寸基准。 */
    val bodyFraction: Float = 1f,
)

/**
 * 轨道图天体点色的兜底（ARGB `0xFF9FB6C8`，中性冷灰蓝）。
 *
 * 正常情况下 hud 那边一定给得出这颗行星的配色（`hudBodyTintArgbOf`）；兜底只防
 * "同一系里两颗行星重名、`associateBy` 只留一颗"这类退化输入不至于把点画成透明。
 * 写成负十六进制是因为 `const val` 不能调 `.toInt()`。
 */
const val CARD_TINT_FALLBACK_ARGB: Int = -0x604938

/**
 * 一次"取出 / 使用 / 收藏"的世界动作结果。
 *
 * ## 为什么成功与否要由宿主说
 *
 * 只有世界知道"唱片机召唤成功没有""这颗天体能不能烘焙"。商城不能凭"按钮点下去了"
 * 就扣掉消耗品 —— 那会出现"卡没了、天体没收到"。
 *
 * @param ok 世界动作真的完成（`false` 时调用方**不得**扣消耗品 / 改状态）
 * @param message 一行给人看的说明（失败时写原因）
 */
data class StoreActionResult(
    val ok: Boolean,
    val message: String,
) {
    companion object {

        /** 成功。 */
        fun success(message: String): StoreActionResult = StoreActionResult(ok = true, message = message)

        /** 失败（[message] 必须是"为什么"，不是"失败了"）。 */
        fun failure(message: String): StoreActionResult =
            StoreActionResult(ok = false, message = message)
    }
}

/**
 * 商品 id → 界面文案资源。
 *
 * ## 为什么不在 [StoreItem] 里放 `@StringRes`
 *
 * 领域目录要能被 JVM 单测直接读（`StoreCatalog.items`），而 `R` 是 Android 生成的。
 * 把资源键留在界面层，目录只保留中文固定名（日志用）。
 */
object StoreItemText {

    /** 商品名的本地化资源；不认识的商品回落到目录里的中文名（`null`）。 */
    @StringRes
    fun nameResOf(id: String): Int? =
        when (id) {
            StoreCatalog.TURNTABLE_PIANO_ID -> R.string.store_item_turntable_piano
            StoreCatalog.TURNTABLE_PIPA_ID -> R.string.store_item_turntable_pipa
            StoreCatalog.PET_HUMMINGBIRD_ID -> R.string.store_item_pet_hummingbird
            StoreCatalog.CELESTIAL_CARD_ID -> R.string.store_item_celestial_card
            StoreCatalog.STAR_NECTAR_ID -> R.string.store_item_star_nectar
            else -> null
        }
}
