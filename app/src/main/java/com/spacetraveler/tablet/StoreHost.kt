package com.spacetraveler.tablet

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.companion.adapter.CompanionSystem
import com.spacetraveler.hud.hudBodyTintArgbOf
import com.spacetraveler.hud.hudSystemBodiesOf
import com.spacetraveler.musicbox.MusicBoxInstrument
import com.spacetraveler.musicbox.adapter.MusicBoxSystem
import com.spacetraveler.musicbox.adapter.NearbyBodyRef
import com.spacetraveler.musicbox.adapter.NearbyCollectSource
import com.spacetraveler.musicbox.adapter.NearbyCollectTarget
import com.spacetraveler.placement.StoreDeployLayout
import com.spacetraveler.placement.StoreDeploySlot
import com.spacetraveler.placement.TabletDeployFrame
import com.spacetraveler.store.CARD_TINT_FALLBACK_ARGB
import com.spacetraveler.store.StoreActionResult
import com.spacetraveler.store.StoreCardBody
import com.spacetraveler.store.StoreCatalog
import com.spacetraveler.store.StoreItem
import com.spacetraveler.store.StoreItemEffect
import com.spacetraveler.store.StoreState
import com.spacetraveler.store.adapter.StoreRepository
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.centerDesignationOf
import com.spacetraveler.universe.centerKindToTargetKind

private const val CENTER_KEY = "center"
private const val COMPANION_KEY_PREFIX = "companion:"

/**
 * 商城的**世界接线**（取出 / 收起 / 使用；需求 2026-12-11）。
 *
 * ## 为什么单独一个类
 *
 * `PortholeEditorHost` 的结构规模受 `HostBudgetRules` 约束（import / 函数 / 可变字段 / 包）。
 * 商城逻辑本身不需要帧节拍，只需要四样只有组合根拿得到的东西：
 * 商城仓库、天体唱片机句柄、当前行星系、唱片机的召唤 / 收起入口。
 * 把这四样以 lambda 注入，逻辑就能整块搬出来；组合根只多一个 `val` 与一处 `updateSystem`。
 *
 * ## 谁写什么
 *
 * - [repository]：持有状态的唯一写者（购买 / 取出 / 使用后立即落盘）；
 * - [cardBodies]：组合根切换行星系时发布的本系天体快照（Compose 状态）；
 * - 世界实体（唱片机 / 花盆 / 宠物）由宿主通过 [deployRecordPlayer] 生成，
 *   本类只负责"能不能做"与失败原因，不直接碰 ECS。
 *
 * ## 已接线 / 未接线（不要混）
 *
 * | 商品 | 取出 / 使用 | 现状 |
 * | --- | --- | --- |
 * | 天体唱片机-钢琴 / 琵琶 | 切乐器 + 召唤 | ✅ 已接线 |
 * | 天体收藏卡 | 选天体 → `MusicBoxSystem.collect` | ✅ 已接线 |
 * | 智能宠物-飞轮蜂鸟 | 召唤 / 收起 | ✅ 已接线（`CompanionSystem`） |
 * | 天星花蜜 | 生成花盆 | ✅ 已接线（浮空落在平板旁，旧花即刻销毁） |
 *
 * 未接线的两类**不会**静默成功：界面把失败原因显示给玩家，并回滚刚写下的持有状态。
 *
 * ## 召唤物落在哪
 *
 * 一律落在**平板旁边、与平板同高**（`placement/StoreDeployAnchor`）：花 / 栖杆 / 唱片机
 * 各占一格。2026-12-11 之前是"眼前 1 m 吸附到低于眼睛的水平面"，玩家对着平板点「使用」
 * 时东西跑到地板上，看起来像没生成（负责人原话：「没有出现在平板附近」）。
 *
 * @param context 应用上下文（商城仓库落盘用）
 * @param musicBox 天体唱片机句柄；宏开关关闭时为 `null`
 * @param arrivedSystem 当前到达的行星系（`null` = 不在系内）
 * @param deployRecordPlayer 唱片机召唤 / 收起（宿主提供；第二参数 = 落点，`null` = 沿用旧口径）
 * @param companion 宠物蜂鸟句柄；未装配时为 `null`
 * @param tabletFrame 平板摆放帧（内容空间；读不到时为 `null`）
 */
class StoreHost(
    context: Context,
    private val musicBox: MusicBoxSystem?,
    private val arrivedSystem: () -> PlanetarySystem?,
    private val deployRecordPlayer: (Boolean, Vec3?) -> String,
    private val companion: CompanionSystem? = null,
    private val tabletFrame: () -> TabletDeployFrame? = { null },
) {

    /** 商城持有状态（购买 / 取出 / 使用的唯一写者）。 */
    val repository: StoreRepository = StoreRepository.create(context)

    internal var companionWarmupPending = true
        private set

    /** 仅为已经拥有蜂鸟的玩家准备模型，不改变背包或取出状态。 */
    internal fun prewarmOwnedCompanion() {
        companionWarmupPending = false
        if (repository.state.ownedCount(StoreCatalog.PET_HUMMINGBIRD_ID) > 0) companion?.prewarm()
    }

    /** 天体收藏卡可选的本系天体（Compose 可观察）。 */
    var cardBodies: List<StoreCardBody> by mutableStateOf(emptyList())
        private set

    /** 收藏卡只依赖不可变的行星系，不随船位、当前锁定或目标距离变化。 */
    private var cardSystem: PlanetarySystem? = null

    /**
     * 发布"当前行星系"的天体快照（组合根每帧调一次）。
     *
     * 在生成轨道图和每颗卫星的说明之前判定。离系传 null 要清空，重建同名星系也要重新取表。
     */
    fun updateSystem(system: PlanetarySystem?) {
        if (system === cardSystem) return
        val bodies = cardBodiesOf(system)
        if (bodies != cardBodies) cardBodies = bodies
        cardSystem = system
    }

    /**
     * 取出珍藏品。
     *
     * @param replacedId 同皮肤组刚被替换掉的旧商品（唱片机不需要它：切乐器是原地重建）
     */
    fun takeOut(item: StoreItem, replacedId: String?): StoreActionResult =
        when (item.effect) {
            StoreItemEffect.TURNTABLE_PIANO -> deployTurntableSkin(MusicBoxInstrument.PIANO)
            StoreItemEffect.TURNTABLE_PIPA -> deployTurntableSkin(MusicBoxInstrument.PIPA)
            StoreItemEffect.PET_HUMMINGBIRD -> deployCompanion()
            StoreItemEffect.CELESTIAL_CARD, StoreItemEffect.STAR_NECTAR ->
                StoreActionResult.failure("「${item.displayName}」是消耗品，请用「使用」")
            StoreItemEffect.NONE ->
                StoreActionResult.failure("「${item.displayName}」的世界效果尚未接线")
        }

    /** 收起珍藏品。 */
    fun putAway(item: StoreItem): StoreActionResult =
        when (item.effect) {
            StoreItemEffect.TURNTABLE_PIANO, StoreItemEffect.TURNTABLE_PIPA -> {
                val line = deployRecordPlayer(false, null)
                if (line.contains("未装配") || line.contains("失败")) {
                    StoreActionResult.failure(line)
                } else {
                    StoreActionResult.success("已收起天体唱片机")
                }
            }
            StoreItemEffect.PET_HUMMINGBIRD -> stowCompanion()
            else -> StoreActionResult.failure("「${item.displayName}」不是可收起的世界实体")
        }

    /**
     * 使用非卡片类消耗品（天体收藏卡不走这里：要先选天体再扣卡）。
     */
    fun useConsumable(item: StoreItem): StoreActionResult =
        when (item.effect) {
            StoreItemEffect.CELESTIAL_CARD ->
                StoreActionResult.failure("天体收藏卡要在弹出的系统显示屏里选择天体")
            StoreItemEffect.STAR_NECTAR -> spawnNectar()
            else -> StoreActionResult.failure("「${item.displayName}」是珍藏品，请用「取出」")
        }

    /** 取出蜂鸟：召唤 / 加载中；失败回滚。栖杆落在平板旁边。 */
    private fun deployCompanion(): StoreActionResult {
        val bird = companion ?: return StoreActionResult.failure("宠物功能未装配（同伴模块关闭）")
        val outcome = bird.summon(anchorOf(StoreDeploySlot.PERCH))
        return if (outcome.ok) {
            StoreActionResult.success("已取出智能宠物-飞轮蜂鸟")
        } else {
            StoreActionResult.failure(outcome.line)
        }
    }

    /** 收起蜂鸟（总是成功：不在场也算已收起）。 */
    private fun stowCompanion(): StoreActionResult {
        val bird = companion ?: return StoreActionResult.success("已收起智能宠物-飞轮蜂鸟")
        bird.dismiss()
        return StoreActionResult.success("已收起智能宠物-飞轮蜂鸟")
    }

    /**
     * 调试指令 `store <动作> [参数]` 的唯一入口（**后门，不是产品路径**）。
     *
     * ## 为什么需要
     *
     * 产品入口是「平板商城里的卡片 → 操作弹层」，而模拟器点不进空间窗口（KB C13），
     * 真机上每次验一条规则要点十几下。这条指令把**同一批产品方法**（[purchase] /
     * [takeOut] / [putAway] / [useConsumable] / [collectBody] 与仓库）按界面相同的顺序
     * 调一遍：界面先改状态再调世界、失败回滚的口径在这里逐字照抄。
     *
     * ## 它不做什么
     *
     * 不替玩家决定买什么（必须给 id）、不伪造世界结果（失败照样回滚并回报原因）、
     * 不绕过"卡才 1 张就收不了第二颗"这类规则（次数与持有量都走 [State]）。
     *
     * @param action 动作词（小写）：`status` / `buy` / `take` / `put` / `use` / `collect`
     * @param argument 商品 id（`buy` / `take` / `put` / `use`）或天体键（`collect`，`center` / `companion:<下标>` / `planet:<下标>` / `moon:<名>`）
     * @return 一行给人看的回执
     */
    fun debug(action: String, argument: String?): String {
        val state = repository.state
        val arg = argument?.trim().orEmpty()
        return when (action) {
            "status" -> statusLine()
            "buy" -> {
                val item = itemOf(arg) ?: return "store：目录里没有「$arg」"
                when (val outcome = repository.purchase(item.id)) {
                    StoreState.PurchaseOutcome.BOUGHT ->
                        "store：已购买「${item.displayName}」，持有 ${state.ownedCount(item.id)}/${item.maxOwned}"
                    StoreState.PurchaseOutcome.ALREADY_OWNED -> "store：「${item.displayName}」已经购买过"
                    StoreState.PurchaseOutcome.AT_LIMIT -> "store：「${item.displayName}」已到 ${item.maxOwned} 件上限"
                    StoreState.PurchaseOutcome.UNKNOWN_ITEM -> "store：目录里没有「$arg」"
                }
            }
            "take" -> {
                val item = itemOf(arg) ?: return "store：目录里没有「$arg」"
                when (val outcome = repository.takeOut(item.id)) {
                    is StoreState.TakeOutOutcome.TakenOut -> {
                        val result = takeOut(item, outcome.replacedId)
                        if (!result.ok) {
                            // 与界面同一口径：世界没放出来就退回状态，避免"商城说装上了、房间是空的"
                            repository.putAway(item.id)
                            outcome.replacedId?.let { repository.takeOut(it) }
                        }
                        "store：${result.message}"
                    }
                    is StoreState.TakeOutOutcome.AlreadyEquipped -> "store：「${item.displayName}」已经在场"
                    StoreState.TakeOutOutcome.NotOwned -> "store：还没购买「${item.displayName}」"
                    StoreState.TakeOutOutcome.NotCollectible -> "store：「${item.displayName}」不是可取出商品"
                    StoreState.TakeOutOutcome.UnknownItem -> "store：目录里没有「$arg」"
                }
            }
            "put" -> {
                val item = itemOf(arg) ?: return "store：目录里没有「$arg」"
                val changed = repository.putAway(item.id)
                val result = if (changed) putAway(item) else StoreActionResult.success("没在装，无需收起")
                if (changed && !result.ok) repository.takeOut(item.id)
                "store：${result.message}"
            }
            "use" -> {
                val item = itemOf(arg) ?: return "store：目录里没有「$arg」"
                if (state.ownedCount(item.id) <= 0) return "store：还没购买「${item.displayName}」"
                if (item.effect == StoreItemEffect.CELESTIAL_CARD) {
                    return "store：天体收藏卡要先选天体，用 `store collect <天体键>`"
                }
                val result = useConsumable(item)
                if (result.ok) repository.useConsumable(item.id)
                "store：${result.message}（剩 ${state.ownedCount(item.id)} 件）"
            }
            "collect" -> {
                if (arg.isEmpty()) return "store：collect 需要天体键（center / companion:<下标> / planet:<下标> / moon:<名>）"
                val card = StoreCatalog.item(StoreCatalog.CELESTIAL_CARD_ID)
                    ?: return "store：目录里没有天体收藏卡"
                if (state.ownedCount(card.id) <= 0) return "store：天体收藏卡数量为 0，不能收藏"
                val result = collectBody(arg)
                if (result.ok) {
                    repository.useConsumable(card.id)
                    "store：${result.message}（卡剩 ${state.ownedCount(card.id)} 张）"
                } else {
                    "store：${result.message}"
                }
            }
            else -> "store：不认识的动作为「$action」（可用 status/buy/take/put/use/collect）"
        }
    }

    /** 一行商城读数：每件商品的持有 / 在装 + 本系可收藏天体数。 */
    private fun statusLine(): String {
        val state = repository.state
        val items =
            StoreCatalog.ITEMS.joinToString(" ") { item ->
                val owned = state.ownedCount(item.id)
                val mark =
                    when {
                        owned <= 0 -> "未购"
                        // 消耗品没有"在装"这回事（用一件扣一件），只有持有量
                        item.isConsumable -> "持有"
                        state.isEquipped(item.id) -> "装"
                        else -> "收"
                    }
                "${item.displayName}=$owned/$mark"
            }
        val bodies = cardBodies.joinToString("、") { it.name }.ifEmpty { "无" }
        val system = arrivedSystem()?.let { "在系内（可收藏 $bodies）" } ?: "不在行星系内"
        return "store：$items | $system"
    }

    /** 按 id 找目录项（调试入口用；带 id 的商品才认识）。 */
    private fun itemOf(id: String): StoreItem? = StoreCatalog.item(id)

    /**
     * 使用一朵天星花蜜：**浮空落在平板旁边**（与平板同高、底面水平），旧花即刻销毁。
     *
     * 没有平板帧时（平板背板还没挂上）退回旧口径：眼前 1 m 吸附到低于眼睛的水平面。
     */
    private fun spawnNectar(): StoreActionResult {
        val bird = companion ?: return StoreActionResult.failure("宠物功能未装配（同伴模块关闭）")
        val anchor = anchorOf(StoreDeploySlot.FLOWER)
        val outcome = if (anchor != null) bird.useFlower(anchor) else bird.useFlower()
        return if (outcome.ok) {
            StoreActionResult.success("天星花蜜已放到平板旁（${slotText(StoreDeploySlot.FLOWER)}）")
        } else {
            StoreActionResult.failure(outcome.line)
        }
    }

    /**
     * 平板旁边某一格的落点（米，内容空间）；读不到平板帧时 `null`。
     *
     * @param slot 要占的格（花 / 栖杆 / 唱片机）
     */
    private fun anchorOf(slot: StoreDeploySlot): Vec3? =
        tabletFrame()?.let { StoreDeployLayout.anchorOf(it, slot) }

    /** 格位的给人看的位置说明（写进界面回执，方便对照"东西该在哪"）。 */
    private fun slotText(slot: StoreDeploySlot): String =
        "平板${if (slot.lateralM < 0f) "左" else "右"}侧、与平板同高"

    /**
     * 天体收藏卡：把一颗天体收进「天体唱片」。
     *
     * 与 `collectNearby()` 的区别：卡**不要求玩家贴近**，只要在当前行星系里就能收
     * （需求第 7 条"行星系级别天文结构"），所以这里不走 `CollectRules` 的距离判据。
     *
     * @param key `planet:<index>` / `moon:<name>`
     */
    fun collectBody(key: String): StoreActionResult {
        val system = arrivedSystem() ?: return StoreActionResult.failure("当前不在行星系内")
        val box = musicBox ?: return StoreActionResult.failure("天体唱片功能未装配")
        val target =
            when {
                key == CENTER_KEY ->
                    NearbyCollectTarget(system, NearbyBodyRef.Center, centerDesignationOf(system.id))
                key.startsWith(COMPANION_KEY_PREFIX) -> {
                    val index = key.removePrefix(COMPANION_KEY_PREFIX).toIntOrNull()
                        ?: return StoreActionResult.failure("天体键无法解析：$key")
                    val star = system.companions.getOrNull(index)
                        ?: return StoreActionResult.failure("这颗伴星已不在当前行星系")
                    NearbyCollectTarget(system, NearbyBodyRef.CompanionStar(index), star.name)
                }
                key.startsWith(PLANET_KEY_PREFIX) -> {
                    val index =
                        key.removePrefix(PLANET_KEY_PREFIX).toIntOrNull()
                            ?: return StoreActionResult.failure("天体键无法解析：$key")
                    val planet =
                        system.planets.getOrNull(index)
                            ?: return StoreActionResult.failure("这颗行星已不在当前行星系")
                    NearbyCollectTarget(system, NearbyBodyRef.Planet(index), planet.name)
                }
                key.startsWith(MOON_KEY_PREFIX) -> {
                    val name = key.removePrefix(MOON_KEY_PREFIX)
                    val moon =
                        system.moons.firstOrNull { it.name == name }
                            ?: return StoreActionResult.failure("这颗卫星已不在当前行星系")
                    NearbyCollectTarget(system, NearbyBodyRef.Moon(name), moon.name)
                }
                else -> return StoreActionResult.failure("未知的天体键：$key")
            }
        val descriptor =
            NearbyCollectSource.descriptorOf(target)
                ?: return StoreActionResult.failure("无法读取这颗天体的档案")
        val line = box.collect(descriptor, target.label)
        // `collect` 的返回串既可能是"已收藏"也可能是"已在收藏库"：
        // 以库里是否真有这条指纹为准，避免把去重提示当成失败。
        val collected = box.bodies().any { it.fingerprint == descriptor.identity.fingerprint }
        return if (collected) StoreActionResult.success(line) else StoreActionResult.failure(line)
    }

    /** 取出唱片机：切中心乐器（原地重建）并保证机器在场（落在平板旁边）。 */
    private fun deployTurntableSkin(instrument: String): StoreActionResult {
        val box = musicBox ?: return StoreActionResult.failure("天体唱片机功能未装配")
        box.setInstrument(instrument)
        val line = deployRecordPlayer(true, anchorOf(StoreDeploySlot.TURNTABLE))
        return if (line.contains("已召唤") || line.contains("已在此处")) {
            StoreActionResult.success("已取出天体唱片机（${slotText(StoreDeploySlot.TURNTABLE)}）")
        } else {
            StoreActionResult.failure(line)
        }
    }

    /**
     * 本系可收藏天体，包括没有行星的星系中心。
     *
     * 行星键用**下标**：同一系里两颗行星重名是生成器的合法输出，名字不是稳定键；
     * 卫星用名字（本系内唯一，与 `FlightSession.systemBodyList` 同口径）。
     *
     * ## 轨道图几何从哪来
     *
     * 行星的归一化半径、相位角、点色一律取自 `hud.hudSystemBodiesOf`
     * （hud-2 轨道图的唯一来源），这里只做 name → key 的搬运，不另算一份。
     * 卫星的 `parentKey` 由 `moon.parentName` 反查行星下标得到。
     *
     * 伴星和行星同样使用 HUD 上的轨道位置。
     */
    private fun cardBodiesOf(system: PlanetarySystem?): List<StoreCardBody> {
        if (system == null) return emptyList()
        val diagram = hudSystemBodiesOf(system).associateBy { it.name }
        return buildList {
            add(
                StoreCardBody(
                    key = CENTER_KEY,
                    name = centerDesignationOf(system.id),
                    detail = system.centerLabel,
                    tintArgb = hudBodyTintArgbOf(centerKindToTargetKind(system.centerKind)),
                    isCenter = true,
                ),
            )
            system.planets.forEachIndexed { index, planet ->
                val shape = diagram[planet.name]
                add(
                    StoreCardBody(
                        key = "$PLANET_KEY_PREFIX$index",
                        name = planet.name,
                        detail = planet.kind.label,
                        orbitFraction = shape?.orbitFraction,
                        bodyFraction = shape?.bodyFraction ?: 1f,
                        azimuthDegrees = shape?.azimuthDegrees ?: 0f,
                        tintArgb = shape?.tintArgb ?: CARD_TINT_FALLBACK_ARGB,
                    ),
                )
            }
            system.companions.forEachIndexed { index, star ->
                val shape = diagram.getValue(star.name)
                add(
                    StoreCardBody(
                        key = "$COMPANION_KEY_PREFIX$index",
                        name = star.name,
                        detail = star.kind.label,
                        orbitFraction = shape.orbitFraction,
                        bodyFraction = shape.bodyFraction,
                        azimuthDegrees = shape.azimuthDegrees,
                        tintArgb = shape.tintArgb,
                    ),
                )
            }
            system.moons.forEach { moon ->
                val parentIndex = system.planets.indexOfFirst { it.name == moon.parentName }
                val shape = diagram[moon.name]
                add(
                    StoreCardBody(
                        key = "$MOON_KEY_PREFIX${moon.name}",
                        name = moon.name,
                        detail = "卫星 · 绕 ${moon.parentName}",
                        orbitFraction = shape?.orbitFraction,
                        bodyFraction = shape?.bodyFraction ?: 1f,
                        azimuthDegrees = shape?.azimuthDegrees ?: 0f,
                        tintArgb = shape?.tintArgb ?: CARD_TINT_FALLBACK_ARGB,
                        moon = shape?.moon,
                        parentKey = if (parentIndex >= 0) "$PLANET_KEY_PREFIX$parentIndex" else null,
                    ),
                )
            }
        }
    }
}
