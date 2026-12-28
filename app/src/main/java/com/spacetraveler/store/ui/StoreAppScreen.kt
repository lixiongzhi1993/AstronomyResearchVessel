package com.spacetraveler.store.ui

import com.spacetraveler.universe.MoonDiagram
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.store.StoreActionResult
import com.spacetraveler.store.StoreCardBody
import com.spacetraveler.store.StoreCardDiagram
import com.spacetraveler.store.StoreCatalog
import com.spacetraveler.store.StoreItem
import com.spacetraveler.store.StoreItemEffect
import com.spacetraveler.store.StoreItemKind
import com.spacetraveler.store.StoreItemText
import com.spacetraveler.store.StoreState
import com.spacetraveler.store.adapter.StoreRepository
import com.spacetraveler.tablet.ui.tabletString
import kotlinx.coroutines.delay

/**
 * 平板「商城」页（需求 2026-12-11 第 1–8 条）。
 *
 * ## 布局口径（照需求原文）
 *
 * - 两个分区：**珍藏品** / **消耗品**，顺序固定；
 * - 珍藏品卡片：模型图 → 名称 → 价格；买过之后价格位置写「已购买」；
 * - 消耗品卡片：模型图 → 名称 → 价格 → 当前拥有数量（`n/99`）；
 * - 点卡片才弹出操作（取出 / 收起 / 购买 / 使用），卡片本身不直接改状态 ——
 *   误触最贵的代价是"多看了一眼弹层"，不是"买错东西"。
 *
 * ## 状态从哪来
 *
 * 读一次 [StoreRepository.version] 触发重组，再读 [StoreRepository.state] 的快照。
 * 采购 / 取出 / 使用全部经仓库（落盘由它保证），界面自己不写盘。
 *
 * ## 世界动作
 *
 * 商城只改"我有什么、装了什么"；真正把机器 / 花放进房间由宿主做。
 * 宿主通过三类回调接上，**成功才扣消耗品**（[StoreActionResult.ok]）：
 * - [onTakeOut] / [onPutAway]：珍藏品取出 / 收起（`replacedId` 非空 = 换皮肤）；
 * - [onUseConsumable]：非卡片类消耗品（天星花蜜）；
 * - [onCollectBody]：天体收藏卡选中一颗天体后的收藏动作。
 *
 * @param repository 商城装配层（状态唯一写者）
 * @param cardBodies 天体收藏卡可选的当前行星系天体；空 = 不在行星系内
 * @param onTakeOut 取出珍藏品（返回世界动作结果；失败时界面回滚提示）
 * @param onPutAway 收起珍藏品
 * @param onUseConsumable 使用非卡片类消耗品
 * @param onCollectBody 天体收藏卡收藏一颗天体
 * @param onBack 返回主屏
 */
@Composable
fun StoreAppScreen(
    repository: StoreRepository,
    cardBodies: List<StoreCardBody>,
    onTakeOut: (item: StoreItem, replacedId: String?) -> StoreActionResult,
    onPutAway: (item: StoreItem) -> StoreActionResult,
    onUseConsumable: (item: StoreItem) -> StoreActionResult,
    onCollectBody: (key: String) -> StoreActionResult,
    onBack: () -> Unit,
) {
    // 订阅式读取：version 变化 ⇒ 本页重组（领域层不认识 Compose）。
    // 这个变量本身不参与布局，但**必须在组合里读一次**：读就是订阅。
    @Suppress("UNUSED_VARIABLE") val version = repository.version
    val state = repository.state

    var selectedId by remember { mutableStateOf<String?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    // 弹层回调不是 @Composable：字符串在这里用 Context 现取（语言切换时 Context 变 ⇒ 重组）。
    val context = LocalContext.current
    fun nameOf(item: StoreItem): String =
        StoreItemText.nameResOf(item.id)?.let { context.getString(it) } ?: item.displayName

    // 提示 4 秒后自动消失；新提示会重置计时（LaunchedEffect 以 notice 为键）。
    LaunchedEffect(notice) {
        val shown = notice ?: return@LaunchedEffect
        delay(NOTICE_MILLIS)
        if (notice == shown) notice = null
    }

    // 版本号只用于触发重组；上面的读取已建立订阅，这里删掉重复读取。

    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(TabletColors.appBackground)
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        if (pickerOpen) {
            CardPicker(
                bodies = cardBodies,
                onCancel = { pickerOpen = false },
                onCollect = { body ->
                    val result = onCollectBody(body.key)
                    if (!result.ok) {
                        notice = result.message
                    } else if (!repository.useConsumable(StoreCatalog.CELESTIAL_CARD_ID)) {
                        // 世界动作成功但卡已经用光：不静默吞掉，明确告诉玩家状态不一致。
                        notice = result.message
                    } else {
                        notice =
                            context.getString(
                                R.string.store_card_collected,
                                body.name,
                                state.ownedCount(StoreCatalog.CELESTIAL_CARD_ID),
                            )
                        pickerOpen = false
                    }
                },
            )
        } else {
            StoreList(
                state = state,
                onSelect = { selectedId = it.id },
                onBack = onBack,
            )
        }

        // 操作弹层：只盖住底部，列表仍可见（玩家知道自己点的是哪一张卡）。
        val selected = selectedId?.let { id -> StoreCatalog.item(id) }
        if (selected != null) {
            ActionSheet(
                item = selected,
                state = state,
                onDismiss = { selectedId = null },
                onBuy = {
                    val outcome = repository.purchase(selected.id)
                    notice =
                        when (outcome) {
                            StoreState.PurchaseOutcome.BOUGHT ->
                                if (selected.isCollectible) {
                                    context.getString(R.string.store_notice_bought_collectible, nameOf(selected))
                                } else {
                                    context.getString(
                                        R.string.store_notice_bought_consumable,
                                        nameOf(selected),
                                        state.ownedCount(selected.id),
                                    )
                                }
                            StoreState.PurchaseOutcome.ALREADY_OWNED ->
                                context.getString(R.string.store_notice_owned, nameOf(selected))
                            StoreState.PurchaseOutcome.AT_LIMIT ->
                                context.getString(R.string.store_notice_at_limit, nameOf(selected))
                            StoreState.PurchaseOutcome.UNKNOWN_ITEM ->
                                context.getString(R.string.store_notice_unknown)
                        }
                },
                onTakeOut = {
                    when (val outcome = repository.takeOut(selected.id)) {
                        is StoreState.TakeOutOutcome.TakenOut -> {
                            val result = onTakeOut(selected, outcome.replacedId)
                            if (!result.ok) {
                                // 世界没放出来：把状态退回去，避免"商城说装上了、房间是空的"。
                                repository.putAway(selected.id)
                                if (outcome.replacedId != null) {
                                    repository.takeOut(outcome.replacedId)
                                }
                            }
                            notice =
                                if (result.ok) {
                                    val replacedName =
                                        outcome.replacedId?.let { id ->
                                            StoreCatalog.item(id)?.let { nameOf(it) }
                                        }
                                    if (replacedName != null) {
                                        context.getString(
                                            R.string.store_notice_replaced,
                                            nameOf(selected),
                                            replacedName,
                                        )
                                    } else {
                                        context.getString(R.string.store_notice_taken_out, nameOf(selected))
                                    }
                                } else {
                                    result.message
                                }
                        }
                        is StoreState.TakeOutOutcome.AlreadyEquipped ->
                            notice = context.getString(R.string.store_notice_taken_out, nameOf(selected))
                        StoreState.TakeOutOutcome.NotOwned ->
                            notice = context.getString(R.string.store_notice_not_owned, nameOf(selected))
                        StoreState.TakeOutOutcome.NotCollectible ->
                            notice = context.getString(R.string.store_notice_not_collectible, nameOf(selected))
                        StoreState.TakeOutOutcome.UnknownItem ->
                            notice = context.getString(R.string.store_notice_unknown)
                    }
                },
                onPutAway = {
                    val changed = repository.putAway(selected.id)
                    val result = if (changed) onPutAway(selected) else StoreActionResult.success("")
                    if (changed && !result.ok) {
                        // 世界没收回：恢复"装着"，让界面与世界一致。
                        repository.takeOut(selected.id)
                    }
                    notice =
                        if (changed && result.ok) {
                            context.getString(R.string.store_notice_put_away, nameOf(selected))
                        } else if (!result.ok) {
                            result.message
                        } else {
                            context.getString(R.string.store_notice_not_owned, nameOf(selected))
                        }
                },
                onUse = {
                    when (selected.effect) {
                        StoreItemEffect.CELESTIAL_CARD -> {
                            if (cardBodies.isEmpty()) {
                                notice = context.getString(R.string.store_card_pick_empty)
                            } else {
                                pickerOpen = true
                            }
                        }
                        else -> {
                            val result = onUseConsumable(selected)
                            if (result.ok) {
                                repository.useConsumable(selected.id)
                                notice = result.message
                            } else {
                                notice = result.message
                            }
                        }
                    }
                },
            )
        }

        // 提示条固定在底部（不遮卡片，也不随滚动跑）。
        notice?.let { text ->
            Box(
                modifier =
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TabletColors.surfaceElevated)
                        .border(1.dp, TabletColors.cardStroke, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text(text = text, fontSize = TabletMetrics.rowValue, color = TabletColors.textSecondary)
            }
        }
    }
}

/** 商品列表（两个分区 + 卡片网格）。 */
@Composable
private fun StoreList(
    state: StoreState,
    onSelect: (StoreItem) -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TabletNavBar(title = tabletString(R.string.store_title), onBack = onBack, trailing = null)
        Spacer(modifier = Modifier.height(6.dp))
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        ) {
            StoreSection(
                title = tabletString(R.string.store_section_collectible),
                note = tabletString(R.string.store_note_collectible),
                items = StoreCatalog.itemsOf(StoreItemKind.COLLECTIBLE),
                state = state,
                onSelect = onSelect,
            )
            Spacer(modifier = Modifier.height(10.dp))
            StoreSection(
                title = tabletString(R.string.store_section_consumable),
                note = tabletString(R.string.store_note_consumable),
                items = StoreCatalog.itemsOf(StoreItemKind.CONSUMABLE),
                state = state,
                onSelect = onSelect,
            )
        }
    }
}

/** 一个商品分区：标题 + 一句规则说明 + 卡片网格。 */
@Composable
private fun StoreSection(
    title: String,
    note: String,
    items: List<StoreItem>,
    state: StoreState,
    onSelect: (StoreItem) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = title, fontSize = TabletMetrics.rowTitle, fontWeight = FontWeight(600), color = TabletColors.textPrimary)
        Text(text = note, fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        Spacer(modifier = Modifier.height(6.dp))
        items.chunked(STORE_COLUMNS).forEach { chunk ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                chunk.forEach { item ->
                    StoreCard(
                        modifier = Modifier.weight(1f),
                        item = item,
                        state = state,
                        onClick = { onSelect(item) },
                    )
                }
                repeat((STORE_COLUMNS - chunk.size).coerceAtLeast(0)) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * 一张商品卡：模型图 → 名称 → 价格（→ 拥有数量）。
 *
 * 卡片高度随图片比例固定，名称最多两行 —— 名称折行时下面的价格不会跳位。
 */
@Composable
private fun StoreCard(
    modifier: Modifier,
    item: StoreItem,
    state: StoreState,
    onClick: () -> Unit,
) {
    val owned = state.owns(item.id)
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(TabletMetrics.cardCorner))
                .background(TabletColors.surface)
                .border(1.dp, TabletColors.cardStroke, RoundedCornerShape(TabletMetrics.cardCorner))
                .clickable(onClick = onClick)
                .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StoreThumbnail(item = item, modifier = Modifier.fillMaxWidth().aspectRatio(1.25f))
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = itemName(item),
            fontSize = TabletMetrics.rowValue,
            color = TabletColors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (item.isCollectible) {
            val priceText =
                if (owned) {
                    tabletString(R.string.store_purchased)
                } else {
                    tabletString(R.string.store_price, item.price)
                }
            Text(
                text = priceText,
                fontSize = TabletMetrics.caption,
                color = if (owned) TabletColors.success else TabletColors.textSecondary,
                textAlign = TextAlign.Center,
            )
        } else {
            Text(
                text = tabletString(R.string.store_price, item.price),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textSecondary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = tabletString(R.string.store_count, state.ownedCount(item.id), item.maxOwned),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 商品模型图（程序化占位图；美术素材到位后换成 `Painter` 即可，卡片布局不用改）。 */
@Composable
private fun StoreThumbnail(item: StoreItem, modifier: Modifier) {
    val colors =
        when (item.effect) {
            StoreItemEffect.TURNTABLE_PIANO -> listOf(Color(0xFF8A6A1F), Color(0xFF1A1208))
            StoreItemEffect.TURNTABLE_PIPA -> listOf(Color(0xFF7A3A5A), Color(0xFF180A12))
            StoreItemEffect.PET_HUMMINGBIRD -> listOf(Color(0xFF1E6E62), Color(0xFF07211F))
            StoreItemEffect.CELESTIAL_CARD -> listOf(Color(0xFF2A5FA8), Color(0xFF0B1830))
            StoreItemEffect.STAR_NECTAR -> listOf(Color(0xFF3F7A2E), Color(0xFF0C1A08))
            StoreItemEffect.NONE -> listOf(TabletColors.surfaceElevated, TabletColors.surface)
        }
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(colors)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            when (item.effect) {
                StoreItemEffect.TURNTABLE_PIANO -> drawTurntable(showStrings = false)
                StoreItemEffect.TURNTABLE_PIPA -> drawTurntable(showStrings = true)
                StoreItemEffect.PET_HUMMINGBIRD -> drawHummingbird()
                StoreItemEffect.CELESTIAL_CARD -> drawCard()
                StoreItemEffect.STAR_NECTAR -> drawFlower()
                StoreItemEffect.NONE -> drawUnknown()
            }
        }
    }
}

/** 操作弹层：把"点卡片之后能做什么"收在一处。 */
@Composable
private fun ActionSheet(
    item: StoreItem,
    state: StoreState,
    onDismiss: () -> Unit,
    onBuy: () -> Unit,
    onTakeOut: () -> Unit,
    onPutAway: () -> Unit,
    onUse: () -> Unit,
) {
    val owned = state.owns(item.id)
    val equipped = state.isEquipped(item.id)
    Box(modifier = Modifier.fillMaxSize()) {
        // 遮罩：点空白处关闭。放在弹层**之前**，弹层自己不吃这一层的事件。
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable(onClick = onDismiss),
        )
        Column(
            modifier =
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                    .background(TabletColors.surfaceElevated)
                    .padding(horizontal = TabletMetrics.pagePadding, vertical = 12.dp),
        ) {
            Text(text = itemName(item), fontSize = TabletMetrics.titlePage, fontWeight = FontWeight(600), color = TabletColors.textPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!owned) {
                    StoreButton(label = tabletString(R.string.store_buy), primary = true, onClick = onBuy)
                } else if (item.isCollectible) {
                    if (equipped) {
                        StoreButton(label = tabletString(R.string.store_put_away), primary = true, onClick = onPutAway)
                    } else {
                        StoreButton(label = tabletString(R.string.store_take_out), primary = true, onClick = onTakeOut)
                    }
                } else {
                    StoreButton(
                        label = tabletString(R.string.store_buy),
                        primary = false,
                        enabled = state.ownedCount(item.id) < item.maxOwned,
                        onClick = onBuy,
                    )
                    StoreButton(
                        label = tabletString(R.string.store_use),
                        primary = true,
                        enabled = state.ownedCount(item.id) > 0,
                        onClick = onUse,
                    )
                }
                StoreButton(label = tabletString(R.string.store_close), primary = false, onClick = onDismiss)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    if (item.isCollectible) {
                        tabletString(R.string.store_price, item.price)
                    } else {
                        tabletString(R.string.store_count, state.ownedCount(item.id), item.maxOwned)
                    },
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
    }
}

/**
 * 天体收藏卡：**行星系结构图**（中心天体 + 轨道圈 + 天体点）→ 选一颗 → 收藏。
 *
 * ## 为什么是图而不是列表
 *
 * 需求第 7 条原文是"系统显示屏上显示当前行星系结构图（天体轨道 + 天体），玩家选择
 * 天体点击收藏"。列表能完成"选一颗"，但看不出这颗在哪条轨道、与谁相邻 —— 那是这张
 * 卡唯一比"直接收藏最近天体"多出来的东西。
 *
 * ## 几何从哪来
 *
 * 归一化半径 / 相位角 / 点色来自 [StoreCardBody]（组合根从 `hudSystemBodiesOf` 搬来，
 * 与 hud-2 轨道图同一份天文口径）；"归一化 → 像素"与命中判定在 [StoreCardDiagram]，
 * 这里只画与接事件。
 *
 * ## 卫星
 *
 * 卫星可在母行星周围的小圈上点选。选中同一组的任一天体也会列出卫星小格。
 * 点选与收藏共用天体键，只有世界动作成功才扣卡。
 */
@Composable
private fun CardPicker(
    bodies: List<StoreCardBody>,
    onCancel: () -> Unit,
    onCollect: (StoreCardBody) -> Unit,
) {
    // 可绘制的天体。卫星沿用母行星位置，再叠加局部偏移。
    val diagramBodies = remember(bodies) { StoreCardDiagram.diagramBodies(bodies) }
    var selectedKey by remember(bodies) { mutableStateOf<String?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val selected = bodies.firstOrNull { it.key == selectedKey }
    val satellites = remember(bodies, selectedKey) { StoreCardDiagram.satellitesOf(bodies, selected?.parentKey ?: selectedKey) }

    Column(modifier = Modifier.fillMaxSize()) {
        TabletNavBar(
            title = tabletString(R.string.store_card_pick_title),
            onBack = onCancel,
            backLabel = tabletString(R.string.store_card_cancel),
        )
        Text(
            text = tabletString(R.string.store_card_pick_note),
            fontSize = TabletMetrics.caption,
            color = TabletColors.textTertiary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        if (bodies.isEmpty()) {
            Text(
                text = tabletString(R.string.store_card_pick_empty),
                fontSize = TabletMetrics.rowValue,
                color = TabletColors.textSecondary,
            )
            return@Column
        }
        // 轨道图：点哪里选哪颗（容差见 `StoreCardDiagram.HIT_FRACTION`）
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(TabletMetrics.cardCorner))
                    .background(TabletColors.surface)
                    .border(1.dp, TabletColors.cardStroke, RoundedCornerShape(TabletMetrics.cardCorner))
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(diagramBodies) {
                        detectTapGestures { offset ->
                            val size = canvasSize
                            if (size.width > 0 && size.height > 0) {
                                val hit =
                                    StoreCardDiagram.hitTest(
                                        bodies = diagramBodies,
                                        xPx = offset.x,
                                        yPx = offset.y,
                                        widthPx = size.width,
                                        heightPx = size.height,
                                    )
                                if (hit != null) selectedKey = hit.key
                            }
                        }
                    },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawSystemDiagram(diagramBodies, selectedKey, canvasSize)
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        if (satellites.isNotEmpty()) {
            Text(
                text = tabletString(R.string.store_card_moons),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                satellites.forEach { moon ->
                    SatelliteChip(
                        moon = moon,
                        selected = moon.key == selectedKey,
                        onClick = { selectedKey = moon.key },
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = selected?.name ?: tabletString(R.string.store_card_pick_none),
                    fontSize = TabletMetrics.rowTitle,
                    color = TabletColors.textPrimary,
                )
                if (selected != null) {
                    Text(
                        text = selected.detail,
                        fontSize = TabletMetrics.caption,
                        color = TabletColors.textTertiary,
                    )
                }
            }
            StoreButton(
                label = tabletString(R.string.store_card_collect),
                primary = true,
                enabled = selected != null,
                onClick = { selected?.let(onCollect) },
            )
        }
    }
}

/** 卫星小格：选中态填色，未选中描边。 */
@Composable
private fun SatelliteChip(
    moon: StoreCardBody,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            Modifier.clip(shape)
                .background(if (selected) TabletColors.surfaceElevated else TabletColors.surface)
                .border(1.dp, if (selected) TabletColors.accent else TabletColors.cardStroke, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = moon.name,
            fontSize = TabletMetrics.rowValue,
            color = if (selected) TabletColors.accent else TabletColors.textSecondary,
        )
    }
}

/**
 * 画一张行星系结构图：中心天体 + 轨道圈 + 天体点 + 选中环。
 *
 * @param bodies 进图的天体（`StoreCardDiagram.diagramBodies` 的结果）
 * @param selectedKey 当前选中的天体键；`null` = 没有选中环
 * @param size 画布像素尺寸（与绘制坐标系一致）
 */
private fun DrawScope.drawSystemDiagram(
    bodies: List<StoreCardBody>,
    selectedKey: String?,
    size: IntSize,
) {
    if (size.width <= 0 || size.height <= 0) return
    val shortSide = minOf(size.width, size.height).toFloat()
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    // 中心天体：暖白盘 + 一圈很淡的晕，示意"这里是母星"
    drawCircle(
        color = Color(0x33FFE9AE),
        radius = shortSide * StoreCardDiagram.CENTER_GLOW_FRACTION,
        center = center,
    )
    drawCircle(
        color = Color(0xFFFFE9AE),
        radius = shortSide * StoreCardDiagram.CENTER_FRACTION,
        center = center,
    )
    // 轨道圈：每个天体一条
    bodies.forEach { body ->
        if (body.isCenter) return@forEach
        val host = StoreCardDiagram.parentPointPx(body, size.width, size.height)
        drawCircle(
            color = if (body.moon == null) Color(0x2EFFFFFF) else Color(MoonDiagram.ORBIT_ARGB),
            radius = StoreCardDiagram.orbitRadiusPx(body, size.width, size.height),
            center = if (body.moon == null) center else Offset(host.x, host.y),
            style = Stroke(width = if (body.moon == null) 1.2f else 1.2f * MoonDiagram.WIDTH_RATIO),
        )
    }
    // 天体点 + 选中环
    bodies.forEach { body ->
        val point = StoreCardDiagram.pointPx(body, size.width, size.height)
        val offset = Offset(point.x, point.y)
        val scale = StoreCardDiagram.bodyRadiusPx(body, size.width, size.height) /
            (shortSide * StoreCardDiagram.BODY_FRACTION) * if (body.moon == null) 1f else MoonDiagram.RADIUS_RATIO
        drawCircle(
            color = Color(body.tintArgb),
            radius = shortSide * if (body.isCenter) StoreCardDiagram.CENTER_FRACTION else StoreCardDiagram.BODY_FRACTION * scale,
            center = offset,
        )
        if (body.key == selectedKey) {
            drawCircle(
                color = TabletColors.accent,
                radius = shortSide * StoreCardDiagram.SELECT_RING_FRACTION * scale,
                center = offset,
                style = Stroke(width = 2.5f),
            )
        }
    }
}

/** 弹层按钮：主操作填色、次操作描边；`enabled = false` 时变灰且不响应。 */
@Composable
private fun StoreButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(TabletMetrics.buttonCorner)
    Box(
        modifier =
            Modifier.height(TabletMetrics.buttonHeight)
                .clip(shape)
                .background(
                    when {
                        !enabled -> TabletColors.surfacePressed.copy(alpha = 0.5f)
                        primary -> TabletColors.accent
                        else -> TabletColors.surfacePressed
                    },
                )
                .border(1.dp, if (primary) Color.Transparent else TabletColors.cardStroke, shape)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = TabletMetrics.buttonLabel,
            color = if (enabled) TabletColors.textPrimary else TabletColors.textTertiary,
        )
    }
}

/** 商品名（本地化资源优先；缺失时回落目录里的中文名）。 */
@Composable
private fun itemName(item: StoreItem): String =
    StoreItemText.nameResOf(item.id)?.let { tabletString(it) } ?: item.displayName

// ---- 占位图（程序化；不用网络素材） --------------------------------------

/** 唱片机：圆盘 + 中心孔 + 唱臂；琵琶皮肤多画四条弦。 */
private fun DrawScope.drawTurntable(showStrings: Boolean) {
    val center = Offset(size.width * 0.46f, size.height * 0.52f)
    val radius = size.minDimension * 0.30f
    drawCircle(color = Color(0xFFD9C07A), radius = radius, center = center)
    drawCircle(color = Color(0xFF241A0A), radius = radius * 0.86f, center = center)
    drawCircle(color = Color(0xFF8A6A1F), radius = radius * 0.16f, center = center)
    // 唱臂：从右上斜插到盘心
    drawLine(
        color = Color(0xFFE8E2D0),
        start = Offset(size.width * 0.76f, size.height * 0.20f),
        end = Offset(center.x + radius * 0.55f, center.y - radius * 0.35f),
        strokeWidth = size.minDimension * 0.035f,
    )
    if (showStrings) {
        repeat(4) { index ->
            val x = size.width * (0.30f + index * 0.10f)
            drawLine(
                color = Color(0xFFF2D8E6),
                start = Offset(x, size.height * 0.14f),
                end = Offset(x, size.height * 0.80f),
                strokeWidth = size.minDimension * 0.012f,
            )
        }
    }
}

/** 蜂鸟：身体 + 两片翼 + 喙 + 眼。 */
private fun DrawScope.drawHummingbird() {
    val bodyCenter = Offset(size.width * 0.46f, size.height * 0.58f)
    val bodyW = size.width * 0.20f
    val bodyH = size.height * 0.22f
    drawOval(
        color = Color(0xFF4FD1E0),
        topLeft = Offset(bodyCenter.x - bodyW / 2f, bodyCenter.y - bodyH / 2f),
        size = Size(bodyW, bodyH),
    )
    drawCircle(color = Color(0xFF1B5A66), radius = size.minDimension * 0.10f, center = Offset(bodyCenter.x + bodyW * 0.30f, bodyCenter.y - bodyH * 0.50f))
    // 翼：两片斜椭圆
    drawOval(
        color = Color(0xCCBFEFF5),
        topLeft = Offset(bodyCenter.x - bodyW * 0.4f, bodyCenter.y - bodyH * 1.30f),
        size = Size(bodyW * 0.9f, bodyH * 1.2f),
    )
    drawOval(
        color = Color(0x99BFEFF5),
        topLeft = Offset(bodyCenter.x + bodyW * 0.05f, bodyCenter.y - bodyH * 1.10f),
        size = Size(bodyW * 0.75f, bodyH * 0.95f),
    )
    // 喙
    val beak = Path().apply {
        moveTo(bodyCenter.x + bodyW * 0.42f, bodyCenter.y - bodyH * 0.42f)
        lineTo(bodyCenter.x + bodyW * 1.25f, bodyCenter.y - bodyH * 0.18f)
        lineTo(bodyCenter.x + bodyW * 0.42f, bodyCenter.y - bodyH * 0.10f)
        close()
    }
    drawPath(beak, color = Color(0xFFFFB74D))
    // 尾羽
    drawLine(
        color = Color(0xFF2C8C9C),
        start = Offset(bodyCenter.x - bodyW * 0.42f, bodyCenter.y + bodyH * 0.30f),
        end = Offset(bodyCenter.x - bodyW * 1.35f, bodyCenter.y + bodyH * 0.70f),
        strokeWidth = size.minDimension * 0.035f,
    )
    drawCircle(color = Color(0xFF0A0F14), radius = size.minDimension * 0.018f, center = Offset(bodyCenter.x + bodyW * 0.32f, bodyCenter.y - bodyH * 0.55f))
}

/** 收藏卡：圆角矩形 + 星纹。 */
private fun DrawScope.drawCard() {
    val inset = size.minDimension * 0.16f
    drawRoundRect(
        color = Color(0xFFCFE4FF),
        topLeft = Offset(inset, inset * 1.2f),
        size = Size(size.width - inset * 2f, size.height - inset * 2.4f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.minDimension * 0.08f),
    )
    val center = Offset(size.width / 2f, size.height / 2f)
    val outer = size.minDimension * 0.20f
    val inner = outer * 0.45f
    val star = Path()
    repeat(10) { index ->
        val angle = (-90f + index * 36f) * (Math.PI / 180f).toFloat()
        val r = if (index % 2 == 0) outer else inner
        val point = Offset(center.x + kotlin.math.cos(angle) * r, center.y + kotlin.math.sin(angle) * r)
        if (index == 0) star.moveTo(point.x, point.y) else star.lineTo(point.x, point.y)
    }
    star.close()
    drawPath(star, color = Color(0xFF1B3B6B))
}

/** 天星花蜜：花茎 + 五瓣 + 花芯。 */
private fun DrawScope.drawFlower() {
    val base = Offset(size.width * 0.50f, size.height * 0.86f)
    val top = Offset(size.width * 0.50f, size.height * 0.40f)
    drawLine(color = Color(0xFF7FC26A), start = base, end = top, strokeWidth = size.minDimension * 0.045f)
    val petalRadius = size.minDimension * 0.11f
    repeat(5) { index ->
        val angle = (index * 72f - 90f) * (Math.PI / 180f).toFloat()
        val center = Offset(top.x + kotlin.math.cos(angle) * petalRadius * 1.5f, top.y + kotlin.math.sin(angle) * petalRadius * 1.5f)
        drawCircle(color = Color(0xFFFF8FB3), radius = petalRadius, center = center)
    }
    drawCircle(color = Color(0xFFFFE08A), radius = petalRadius * 0.75f, center = top)
    // 叶片
    drawOval(
        color = Color(0xFF4C8C3F),
        topLeft = Offset(base.x - size.width * 0.16f, base.y - size.height * 0.26f),
        size = Size(size.width * 0.16f, size.height * 0.10f),
    )
}

/** 未知商品：虚线方块 + 问号。 */
private fun DrawScope.drawUnknown() {
    drawRect(
        color = Color(0x66FFFFFF),
        topLeft = Offset(size.width * 0.2f, size.height * 0.2f),
        size = Size(size.width * 0.6f, size.height * 0.6f),
        style = Stroke(width = size.minDimension * 0.03f),
    )
    drawCircle(color = Color(0x99FFFFFF), radius = size.minDimension * 0.05f, center = Offset(size.width / 2f, size.height / 2f))
}

/** 卡片列数：3 列在 760 dp 宽的面板上单卡约 230 dp，图片与三行字都放得下。 */
private const val STORE_COLUMNS = 3

/** 提示条停留时长（毫秒）。4 s 够读完一行中文，又不会一直压住卡片。 */
private const val NOTICE_MILLIS = 4_000L
