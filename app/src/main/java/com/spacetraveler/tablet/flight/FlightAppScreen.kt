package com.spacetraveler.tablet.flight

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightControl
import com.spacetraveler.flight.FlightOperation
import com.spacetraveler.flight.SpeedReading
import com.spacetraveler.flight.ThrottleLever
import com.spacetraveler.flight.ThrottleTier
import com.spacetraveler.navigation.FlightTelemetry
import com.spacetraveler.tablet.panelVerticalScroll
import com.spacetraveler.tablet.pointerProbe
import com.spacetraveler.warp.WarpPhase

/**
 * 驾驶台应用的界面。
 *
 * ## 这一层只做一件事：把手柄 / 滑块的位置翻译成 `FlightAxis` 的数值
 *
 * 所有运动学都在 `flight/` 里（纯 Kotlin，可单测），这里不碰任何速度、角度、四元数。
 * 后期接实体操作台时，操作台调用同一组 `FlightControl` 方法即可，
 * 界面与操作台是**并列的两个输入源**，不互相依赖。
 *
 * ## 布局（2026-11-01 第二次改版：竖长推力杆 + 短翻滚条）
 *
 * ```
 * ┌──────────────────────────────────────────────────────────────┐
 * │ ‹ 驾驶台                                          航行中       │ 导航栏 36
 * ├──────────────────────────────────────────────────────────────┤
 * │ 0.0012 km/s  亚光速        航程 1.2 万 km   油门 100%  杆位 50% │ HUD 68
 * │ 船头天体：M31 仙女座星系（星系） 偏 3.4°                        │
 * │ 所在 Abell 3560 / Abell 3560 G1 / Abell 3560 G1-S3 / …-S3 A     │
 * ├───────────────────────────────┬───────────────┬──────────────┤
 * │  ╭──────╮   ╭──────╮          │ 档位  本档上限 │   推力        │
 * │  │ 平移 │   │ 转向 │          │ 亚光速  3000   │  ┌──┐        │
 * │  ╰──────╯   ╰──────╯          │ 行星系超巡     │  │  │  越界  │
 * │                               │ 行星系跃迁     │  │██│        │
 * │ 翻滚 ┌───────────┐            │ 星系跃迁       │  │██│  行程  │
 * │ 左←→右          │            │ 星系团跃迁     │  │██│        │
 * │  [      全停      ]           │ ┌───────────┐  │  │  │  零速  │
 * │  说明文字…                     │ │ 跃迁面板   │  │  │  │        │
 * └───────────────────────────────┴───────────────┴──────────────┘
 * ```
 *
 * 三条改版依据（负责人 2026-11-01 12:50）：
 *
 * 1. **推力杆要更长**：从"轮盘行里 116 dp 的竖条"变成**整列通高约 340 dp**。
 *    推力杆是唯一需要"微调"的控件（亚光速每 1% 行程都在改速度），
 *    而翻滚只有"左 / 右"两档语义，不需要长行程 —— 这就是第 2 条的依据。
 * 2. **翻滚条要更短**：从占满整行的约 660 dp 缩到约 257 dp。
 * 3. **推力杆默认在正中 = 零速**：见 `ThrottleLever.ZERO_SPEED_POSITION`。
 *
 * ## HUD 为什么放在应用里而不是空间里
 *
 * 空间 HUD 要每帧改一张贴图或一组文字实体，代价远大于一块面板内容；
 * 而玩家操作时本来就看面板。空间 HUD 留到真机联调时再评估。
 *
 * @param control 驾驶会话；`null` = 房间还没扫完（还没决定船头朝向）
 * @param telemetry 当前 HUD 快照
 * @param onLockTarget 点"锁定"按钮：把船头朝向的候选锁下来（导航球不再自动锁定）
 * @param onBack 返回主屏
 */
@Composable
fun FlightAppScreen(
    control: FlightControl?,
    telemetry: FlightTelemetry,
    onLockTarget: () -> Unit,
    onBack: () -> Unit,
) {
    val ready = control != null

    // 诊断：把 dp/sp 到 px 的换算打出来。面板是 3D 贴图，字号"看着大"时，
    // 到底是 sp 写大了、还是平台 density 不是 1，只能靠这条日志分辨。
    val density = LocalDensity.current
    LaunchedEffect(density) {
        Log.i(
            TAG_FLIGHT_UI,
            "FLIGHT-UI: density=${density.density} fontScale=${density.fontScale} " +
                "caption=${with(density) { TabletMetrics.caption.toPx() }}px " +
                "rowTitle=${with(density) { TabletMetrics.rowTitle.toPx() }}px",
        )
    }

    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(TabletColors.appBackground)
                // 诊断：面板内容实际拿到的 dp 尺寸（只打一次变化量，不会刷屏）。
                // 面板是 3D 里的贴图，**看不到滚动条**，内容超出一行就会被静默裁掉 ——
                // 这条日志是唯一能在不改代码的情况下确认"跑没跑版"的证据。
                .onSizeChanged { Log.i(TAG_FLIGHT_UI, "FLIGHT-UI: 面板内容 ${it.width}x${it.height} px") }
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        TabletNavBar(title = "驾驶台", onBack = onBack, trailing = telemetry.motionReadout)
        Spacer(modifier = Modifier.height(6.dp))

        // 档位与杆位都从 telemetry 取（会话是唯一真值来源），界面不再自己算一份
        TelemetryCard(telemetry = telemetry, onLockTarget = onLockTarget)
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .weight(1f)
                    // 诊断：控制区高度。三个子列都按它撑，任何一列超出都会被这里看出来
                    .onSizeChanged { Log.i(TAG_FLIGHT_UI, "FLIGHT-UI: 控制区 ${it.height} px") },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // ---- 左列：两个轮盘 + 短翻滚条 + 全停 + 说明 ----
            Column(
                modifier =
                    Modifier.weight(1f)
                        .fillMaxHeight()
                        // 指针探针：这一列是 scrollable 的父级。若它「越过slop」而轮盘没有，
                        // 说明竖向拖拽被页面滚动抢走了（拖盘面 = 滚页面）。
                        .pointerProbe("滚动列")
                        // 自写滚动：平台的 `verticalScroll` 用 touchSlop（本面板 64 px = 5.1 cm），
                        // 上下滑一下要手指走 5 厘米才动，实测同样失灵。见 PanelDrag.kt。
                        .panelVerticalScroll(rememberScrollState()),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    StickPad(
                        title = "平移",
                        axesLabel = "左右 / 上下",
                        enabled = ready,
                        // 只给宽度，高度由内容撑开：若写成 `size(PAD_SIZE)`，
                        // 列高被锁死成直径，标题两行会吃掉盘面的高度，圆盘底部被裁掉一截。
                        modifier = Modifier.width(PAD_SIZE),
                        onDeflection = { deflection ->
                            control?.setAxis(FlightAxis.STRAFE_HORIZONTAL, deflection.x)
                            control?.setAxis(FlightAxis.STRAFE_VERTICAL, deflection.y)
                        },
                    )
                    StickPad(
                        title = "转向",
                        axesLabel = "偏航 / 俯仰",
                        enabled = ready,
                        modifier = Modifier.width(PAD_SIZE),
                        onDeflection = { deflection ->
                            // 轮盘的 +y 是"上"（屏幕坐标已翻转过），俯仰的 +1 是"抬头"，方向一致
                            control?.setAxis(FlightAxis.YAW, deflection.x)
                            control?.setAxis(FlightAxis.PITCH, deflection.y)
                        },
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                RollSliderRow(enabled = ready, control = control)
                Spacer(modifier = Modifier.height(10.dp))
                // 全停必须是独立的大按钮：慌乱时容易点错小格子
                StopRow(control = control, enabled = ready)

                Spacer(modifier = Modifier.height(6.dp))
                BasicText(
                    text =
                        if (ready) {
                            "推力杆正中是零速（往上推加速、往下拉后退）；松手不回中。" +
                                "推过最上端那一格为越界升档，跃迁档会先对齐再充能 3 秒。" +
                                "两个轮盘与翻滚条松手自动回中。"
                        } else {
                            "等待房间扫描完成：还不知道船头朝向，暂时不能开始飞行。"
                        },
                    style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textTertiary),
                )
            }

            // ---- 中列：档位阶梯 + 跃迁面板 ----
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                TierLadder(
                    currentTier = telemetry.tier,
                    overdriveHoldFraction = telemetry.overdriveHoldFraction,
                )
                Spacer(modifier = Modifier.height(8.dp))
                WarpPanel(telemetry = telemetry, modifier = Modifier.fillMaxWidth().weight(1f))
            }

            // ---- 右列：通高推力杆 ----
            ThrottleColumn(
                enabled = ready,
                position = telemetry.throttleLeverPosition,
                tier = telemetry.tier,
                modifier = Modifier.width(THROTTLE_COLUMN_WIDTH).fillMaxHeight(),
                onPositionChange = { position -> control?.setThrottleLever(position) },
            )
        }
    }
}

/**
 * 轮盘直径（dp）。
 *
 * 116 dp = **9.3 cm**（1 dp = 0.8 mm）：单指行程约 58 dp，仍能分出
 * "微调 / 半速 / 满速"三档，左右手推到底的距离也是手臂的自然行程。
 *
 * **两个轮盘必须等大**——不等大时左右手的"推多远"会变成两套肌肉记忆。
 */
private val PAD_SIZE = 116.dp

/**
 * 推力杆那一列的宽度（dp）。
 *
 * 66 dp = 5.3 cm：色带 8 + 间距 6 + 轨道 44 + 两侧呼吸 8。
 * 再宽只会让"推力"标签与杆之间空出一截；再窄则色带与轨道会挤在一起看不出分区。
 */
private val THROTTLE_COLUMN_WIDTH = 66.dp

/** 推力杆滑块宽度（dp）：拇指能按住，又不至于占掉整列。 */
private val THROTTLE_TRACK_WIDTH = 44.dp

/** 推力杆色带宽度（dp）：太细看不清分区，太粗会喧宾夺主。 */
private val THROTTLE_RAIL_WIDTH = 8.dp

/**
 * HUD 卡片的固定高度（dp）。三行文字（速度 / 船头天体 / 所在层级链）+ 上下 7 dp 内边距。
 *
 * 从 56 dp 加到 68 dp 是为了第三行：四级链条（星系团 / 星系 / 行星系 / 星体）
 * 必须独占一行才看得全。card 仍然定高，读数变长不会把下面的控件挤走。
 */
private val HUD_HEIGHT = 68.dp

/**
 * 速度读数的固定宽度（dp）。
 *
 * 19 sp 的数字最多 11 个字符（`0.0012 km/s`，小数位已限制到 4 位），
 * 150 dp 足够；固定之后读数变长不会挤压右侧的档位与航程。
 */
private val HUD_SPEED_WIDTH = 150.dp

/** 横向翻滚滑块的高度（dp）。与按钮高度同量级，手指好按。 */
private val ROLL_SLIDER_HEIGHT = 32.dp

/** 翻滚条左侧标签列宽度（dp）。 */
private val ROLL_LABEL_WIDTH = 52.dp

/**
 * "锁定"按钮高度（dp）。
 *
 * 22 dp 是为了塞进定高 HUD 卡片的第二行（68 dp 三行 + 间距后每行只有约 18–22 dp）：
 * 再高会把第三行（所在层级链）挤出去。宽度由文字与内边距决定，不写死。
 */
private val LOCK_BUTTON_HEIGHT = 22.dp

/** 驾驶台布局诊断日志的 tag（与面板的组合日志分开，方便 `logcat -s` 过滤）。 */
private const val TAG_FLIGHT_UI = "SpaceTraveler"

/**
 * HUD 卡片：速度 / 档位 / 航程 + 船头正对的天体 + 跃迁状态。
 *
 * ## 为什么整块**定高**、每行**单行截断**
 *
 * 读数一变长就把卡片撑大，是这类 HUD 最典型的坏味道：速度从 `0 km/s` 变成
 * `3000 km/s` 时卡片高度/宽度跟着跳，下面的控件被挤得重新排布，
 * 玩家正在拖的手柄会"跑掉"。所以：
 *
 * - 卡片固定 [HUD_HEIGHT]，用 `verticalArrangement` 居中排版；
 * - 速度占固定宽度 [HUD_SPEED_WIDTH]，数字变长只在自己那一格里变粗，不挤压别人；
 * - 所有行 `maxLines = 1` + `softWrap = false`，宁可截断也不换行。
 *
 * @param telemetry 已格式化的快照（档位、杆位、跃迁状态都由它携带）
 * @param onLockTarget 点"锁定"按钮时的回调（锁的是船头朝向的候选）
 */
@Composable
private fun TelemetryCard(telemetry: FlightTelemetry, onLockTarget: () -> Unit) {
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    val reading = SpeedReading.of(telemetry.tier, telemetry.displaySpeedKmPerSecond)
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .height(HUD_HEIGHT)
                .clip(shape)
                .background(TabletColors.surface)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .padding(horizontal = TabletMetrics.cardPadding, vertical = 7.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                text = reading.text(),
                modifier = Modifier.width(HUD_SPEED_WIDTH),
                style = TextStyle(fontSize = TabletMetrics.displayNumeric, color = TabletColors.textPrimary),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            BasicText(
                text = telemetry.tier.titleZh,
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
                maxLines = 1,
                softWrap = false,
            )
            Spacer(modifier = Modifier.weight(1f))
            BasicText(
                text = telemetry.odometerReadout,
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            Spacer(modifier = Modifier.width(12.dp))
            BasicText(
                text = telemetry.throttleReadout,
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            Spacer(modifier = Modifier.width(12.dp))
            BasicText(
                text = "杆位 ${(telemetry.throttleLeverPosition * 100f).toInt()}%",
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textTertiary),
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 船头朝向的可锁定目标 = "锁定"按钮锁的就是这一行显示的东西。
            // 2026-11-08 起锁定全手动：没有候选时这一行写"视野内没有可锁定目标"并禁用按钮。
            BasicText(
                text = telemetry.headingCandidateReadout,
                modifier = Modifier.weight(1f),
                style =
                    TextStyle(
                        fontSize = TabletMetrics.caption,
                        color =
                            if (telemetry.headingCandidateName != null) {
                                TabletColors.stateEditing
                            } else {
                                TabletColors.textTertiary
                            },
                    ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(8.dp))
            LockTargetButton(telemetry = telemetry, onLock = onLockTarget)
        }
        Spacer(modifier = Modifier.height(3.dp))
        // 所在层级的四级链条（星系团 / 星系 / 行星系 / 星体）：独占一行，
        // 因为天体名本身带空格与连字符，挤在"船头天体"那一行会被截断到只剩前两级。
        BasicText(
            text = telemetry.locationChainReadout,
            modifier = Modifier.fillMaxWidth(),
            style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * "锁定"按钮：把船头朝向的候选锁下来。
 *
 * ## 为什么锁定的入口只有一个按钮
 *
 * 负责人 2026-11-08 明确：**导航球不再自动锁定**，只有玩家点这个按钮才锁。
 * 所以按钮旁边那一行（[FlightTelemetry.headingCandidateReadout]）不是装饰 ——
 * 它显示的就是"点下去会锁到谁"，两者必须是同一份候选（`FlightSession.headingCandidate`）。
 *
 * 三种外观各有含义，缺一个玩家就会误以为按钮坏了：
 *
 * | 状态 | 外观 | 原因 |
 * | --- | --- | --- |
 * | 已锁上的就是候选 | "已锁定" + 禁用 | 再点一次没有意义 |
 * | 有候选、可改主意 | "锁定" + 强调色 | 正常可点 |
 * | 没有候选 / 相位不允许 | "锁定" + 灰 | 对齐 / 充能 / 跃迁中不能改目标 |
 *
 * @param telemetry 当前快照（候选、可锁性、是否已锁都从它读）
 * @param onLock 点按钮时的回调
 */
@Composable
private fun LockTargetButton(telemetry: FlightTelemetry, onLock: () -> Unit) {
    val locked = telemetry.isHeadingCandidateLocked
    val enabled = telemetry.canLockHeadingCandidate && !locked
    val shape = RoundedCornerShape(TabletMetrics.buttonCorner)
    Box(
        modifier =
            Modifier.height(LOCK_BUTTON_HEIGHT)
                .clip(shape)
                .background(
                    when {
                        locked -> TabletColors.stateReal.copy(alpha = 0.22f)
                        enabled -> TabletColors.accent.copy(alpha = 0.85f)
                        else -> TabletColors.surfaceElevated
                    },
                )
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .clickable(enabled = enabled, onClick = onLock)
                .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = telemetry.lockButtonLabel,
            style =
                TextStyle(
                    fontSize = TabletMetrics.caption,
                    color =
                        when {
                            locked -> TabletColors.stateReal
                            enabled -> TabletColors.textPrimary
                            else -> TabletColors.textTertiary
                        },
                ),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 档位阶梯：五档竖排，当前档高亮，右侧是本档的速度上限。
 *
 * ## 为什么放在驾驶台上
 *
 * 升档的门槛是**本档上限的 97%**（见 `TierController`），玩家要在越界档里
 * 盯着速度爬到上限附近，所以"我现在是哪一档、这一档最高多少"是操作中真正要看的信息。
 *
 * @param currentTier 当前档位（高亮那一行）
 * @param overdriveHoldFraction 越界档按住升档的进度 `0..1`；大于 0 时在最下面多画一条进度
 */
@Composable
private fun TierLadder(currentTier: ThrottleTier, overdriveHoldFraction: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text = "档位", fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
            Spacer(modifier = Modifier.weight(1f))
            Text(text = "本档上限", fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        }
        ThrottleTier.entries.forEach { tier ->
            TierLadderRow(tier = tier, isCurrent = tier == currentTier)
        }
        if (overdriveHoldFraction > 0f) {
            OverdriveHoldBar(fraction = overdriveHoldFraction)
        }
    }
}

/**
 * 升档按住进度条：填满的一瞬间会升档。
 *
 * ## 为什么画在阶梯下面而不是弹窗
 *
 * 升档的那 1.8 s 里速度读数**不再变化**（已经顶在本档上限），
 * 没有这条进度就会被读成"杆推到底没反应，界面卡住了"。
 * 放在阶梯正下方，眼睛从"本档上限"往下扫一眼就能看到还差多少。
 *
 * @param fraction 进度 `0..1`
 */
@Composable
private fun OverdriveHoldBar(fraction: Float) {
    val shape = RoundedCornerShape(3.dp)
    Column(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .height(5.dp)
                    .clip(shape)
                    .background(TabletColors.hairline),
        ) {
            Box(
                modifier =
                    Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(shape)
                        .background(TabletColors.stateConfirmed),
            )
        }
        Text(
            text = "按住升档 ${(fraction.coerceIn(0f, 1f) * 100f).toInt()}%",
            fontSize = TabletMetrics.caption,
            color = TabletColors.stateConfirmed,
        )
    }
}

/**
 * 档位阶梯里的一行：左色条 + 名称，右上限读数。
 *
 * @param tier 这一行代表的档位
 * @param isCurrent 是否是当前档（加深底色 + 色条变强调色）
 */
@Composable
private fun TierLadderRow(tier: ThrottleTier, isCurrent: Boolean) {
    val shape = RoundedCornerShape(5.dp)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(22.dp)
                .clip(shape)
                .background(if (isCurrent) TabletColors.surfaceElevated else Color.Transparent)
                .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier.width(3.dp)
                    .height(12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (isCurrent) TabletColors.accent else TabletColors.hairline),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = tier.titleZh,
            fontSize = TabletMetrics.rowValue,
            color = if (isCurrent) TabletColors.textPrimary else TabletColors.textSecondary,
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = SpeedReading.of(tier, tier.speedBandKmPerSecond().max).text(),
            fontSize = TabletMetrics.caption,
            color = if (isCurrent) TabletColors.accent else TabletColors.textTertiary,
        )
    }
}

/**
 * 跃迁面板：目标 / 距离 / 充能或倒计时。
 *
 * ## 为什么挂在档位阶梯下面
 *
 * 这一列在 M2 时就留了余量（方案 §8.2 原文："后续 M3 的跃迁充能 / 退出倒计时也挂在这一列，
 * 不新增布局"）。跃迁状态与档位是同一件事的两个面：**升到哪一档**决定**能不能跃迁**，
 * 所以它们在视觉上也该挨着。
 *
 * ## 三块信息按"驾驶时最想知道的顺序"排
 *
 * 1. **锁的是谁**（目标名 + 层级）—— 3 秒充能里玩家唯一要确认的东西；
 * 2. **多远、偏多少度**—— 决定"要不要转向"与"要不要继续加速"；
 * 3. **还差多久**（充能进度 / 抵达倒计时）—— 决定"要不要松手"。
 *
 * @param telemetry HUD 快照
 * @param modifier 尺寸（由调用方给剩余高度）
 */
@Composable
private fun WarpPanel(telemetry: FlightTelemetry, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    val hasTarget = telemetry.warpTargetName != null
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(TabletColors.surface)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .padding(horizontal = 9.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                text = "跃迁",
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
                maxLines = 1,
                softWrap = false,
            )
            Spacer(modifier = Modifier.weight(1f))
            BasicText(
                text = telemetry.warpPhaseLabel(),
                style = TextStyle(fontSize = TabletMetrics.caption, color = phaseColor(telemetry.warpPhase)),
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        BasicText(
            text = telemetry.warpHeadline,
            style =
                TextStyle(
                    fontSize = TabletMetrics.rowValue,
                    color = if (hasTarget) TabletColors.stateEditing else TabletColors.textTertiary,
                ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        BasicText(
            text = telemetry.warpDetail,
            style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textTertiary),
            maxLines = 2,
            softWrap = true,
            overflow = TextOverflow.Ellipsis,
        )
        // 跃迁档只能向前：转向 / 平移 / 后退的输入在输入层就被归零了，
        // 不说明的话玩家拨轮盘毫无反应，会以为控件坏了
        if (telemetry.isForwardOnly) {
            Spacer(modifier = Modifier.height(2.dp))
            BasicText(
                text = "跃迁中 · 仅前进（无转向 / 平移 / 后退）",
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.warning),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ArrivalSection(telemetry)
        Spacer(modifier = Modifier.weight(1f))

        // 进度条：充能阶段画充能进度，抵达倒计时阶段画剩余时间（两者不会同时出现）
        val progress = warpProgress(telemetry)
        if (progress != null) {
            WarpProgressBar(progress = progress, color = phaseColor(telemetry.warpPhase))
            Spacer(modifier = Modifier.height(4.dp))
        }
        BasicText(
            text = telemetry.warpStatusText,
            style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
            maxLines = 2,
            softWrap = true,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 跃迁面板里的「已抵达」小节：一行摘要 + 若干成员行。
 *
 * ## 三个层级共用这一块
 *
 * 行星系的行是"字母序号 + 类型 + 轨道 + 温度"，星系 / 星系团目前**只有摘要行**（成员
 * 是程序化生成的星系 / 恒星系，逐条列出会把一列 200 dp 宽的面板撑满，价值也低）。
 *
 * ## 为什么放在跃迁面板里而不是新开一块
 *
 * 抵达之后玩家最想知道的是"我在哪、周围有什么"，这与"我锁的是谁"是同一栏问题
 * （方案 §8.2：M3 之后的状态都挂在这一列，不新增布局）。
 * 还没抵达过任何目标时（`arrivalHeadline == null`）整段不出现。
 *
 * ## 为什么只列前几行
 *
 * 一行一颗、最多 4 行：面板高度是固定的（由剩余空间决定），
 * 8 颗行星会把下面的跃迁进度条挤出去 —— 那一条比"第 6 颗行星在哪"更常看。
 *
 * @param telemetry HUD 快照（只读抵达摘要与成员行两个字段）
 */
@Composable
private fun ArrivalSection(telemetry: FlightTelemetry) {
    val headline = telemetry.arrivalHeadline ?: return
    val lines = telemetry.arrivalMemberLines
    Spacer(modifier = Modifier.height(6.dp))
    BasicText(
        text = "已抵达：$headline",
        style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.stateEditing),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )
    lines.take(MAX_ARRIVED_BODY_LINES).forEach { line ->
        BasicText(
            text = line,
            style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textTertiary),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val hidden = lines.size - MAX_ARRIVED_BODY_LINES
    if (hidden > 0) {
        BasicText(
            text = "另 $hidden 颗行星",
            style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textTertiary),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 抵达小节里最多列几颗行星（再多的折成"另 N 颗"）。 */
private const val MAX_ARRIVED_BODY_LINES = 4

/**
 * 跃迁进度 `0..1`；没有进度可画时返回 `null`。
 *
 * - 充能阶段：直接用 [FlightTelemetry.warpChargeProgress]；
 * - 倒计时阶段：用 `1 − 剩余/10`，所以条是**填满的趋势**（越满越接近抵达）。
 *
 * @param telemetry HUD 快照
 */
private fun warpProgress(telemetry: FlightTelemetry): Float? =
    when {
        telemetry.warpPhase == WarpPhase.CHARGING -> telemetry.warpChargeProgress
        telemetry.warpCountdownSeconds != null -> {
            (1.0 - telemetry.warpCountdownSeconds / 10.0).toFloat().coerceIn(0f, 1f)
        }
        else -> null
    }

/** 相位对应的颜色：充能用橙（等待）、跃迁中用青（进行）、抵达用绿。 */
private fun phaseColor(phase: WarpPhase): Color =
    when (phase) {
        WarpPhase.CHARGING, WarpPhase.ALIGNING -> TabletColors.warning
        WarpPhase.TRANSIT -> TabletColors.stateEditing
        WarpPhase.ARRIVED -> TabletColors.success
        WarpPhase.MISSED -> TabletColors.danger
        WarpPhase.IDLE -> TabletColors.textTertiary
    }

/** 相位的中文短标签（HUD 右上角那一格）。 */
private fun FlightTelemetry.warpPhaseLabel(): String =
    when (warpPhase) {
        WarpPhase.IDLE -> "待机"
        WarpPhase.ALIGNING -> "对准中"
        WarpPhase.CHARGING -> "充能中"
        WarpPhase.TRANSIT -> "跃迁中"
        WarpPhase.ARRIVED -> "已抵达"
        WarpPhase.MISSED -> "已越过"
    }

/**
 * 一条细进度条（高 4 dp）。
 *
 * 用 Canvas 而不是 Box + fillMaxWidth(fraction)：
 * 分数为 0 时 Box 会退化成一个 0 宽的空盒子，在暗底上看不出"这里有进度条"。
 *
 * @param progress `0..1` 的进度
 * @param color 进度色
 */
@Composable
private fun WarpProgressBar(progress: Float, color: Color) {
    Canvas(modifier = Modifier.fillMaxWidth().height(4.dp)) {
        drawRect(color = TabletColors.surfaceElevated, size = Size(size.width, size.height))
        drawRect(
            color = color,
            topLeft = Offset.Zero,
            size = Size(size.width * progress.coerceIn(0f, 1f), size.height),
        )
    }
}

/**
 * 推力杆（纵向、不回中）+ 分区色带 + 分区说明。
 *
 * ## 为什么杆这么长
 *
 * 341 dp ≈ **27 cm** 的行程（1 dp = 0.8 mm）。这是负责人 2026-11-01 12:50 的明确要求
 * （"推力条应该更长"），也是有依据的：亚光速的前进段用平方曲线，
 * 前 20% 行程只覆盖 4% 的速度 —— 行程太短时"想稳在 300 km/s"根本做不到。
 *
 * ## 分区文字为什么常驻
 *
 * 这根杆的四段含义（降档 / 后退 / 行程 / 越界）不能靠玩家自己记住；
 * 一旦记错，最坏情况是把"想停"推成了"升档"。
 *
 * @param enabled 是否可操作
 * @param position 当前杆位 0..1（正中 = 零速）
 * @param tier 当前档位（决定色带的分区）
 * @param modifier 尺寸
 * @param onPositionChange 杆位变化
 */
@Composable
private fun ThrottleColumn(
    enabled: Boolean,
    position: Float,
    tier: ThrottleTier,
    modifier: Modifier = Modifier,
    onPositionChange: (Float) -> Unit,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = "推力", fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        BasicText(
            text = throttleZoneLabel(tier, position),
            style = TextStyle(fontSize = TabletMetrics.caption, color = zoneColor(tier, position)),
            maxLines = 1,
            softWrap = false,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.Center,
        ) {
            ThrottleZoneRail(
                tier = tier,
                modifier = Modifier.width(THROTTLE_RAIL_WIDTH).fillMaxHeight(),
            )
            Spacer(modifier = Modifier.width(6.dp))
            AxisSlider(
                axis = SliderAxis.VERTICAL,
                springReturn = false,
                // 默认杆位就是零速点：第一次进驾驶台看到的手柄在正中，船不动
                restPosition = ThrottleLever.ZERO_SPEED_POSITION,
                enabled = enabled,
                onValueChange = onPositionChange,
                modifier = Modifier.width(THROTTLE_TRACK_WIDTH).fillMaxHeight(),
                // 杆位的唯一所有者是会话：全停等操作会把杆位复位到零速点，
                // 滑块必须跟着回去，否则界面显示与真实输入不一致
                externalValue = position,
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        BasicText(
            text = if (ThrottleLever.hasReverseSpeed(tier)) "后退 · 0 · 前进" else "0 · 前进",
            style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textTertiary),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 横向翻滚滑块行：标签 + **短**滑块。
 *
 * 滑块自身回中，所以这里**不需要**额外的"归零"按钮 —— 松手就是归零。
 * 长度只有约 257 dp（上一版占满整行约 660 dp）：翻滚是"左 / 右"两档语义，
 * 要让位给真正需要精度的推力杆。
 *
 * @param enabled 是否可操作
 * @param control 驾驶会话
 */
@Composable
private fun RollSliderRow(enabled: Boolean, control: FlightControl?) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.width(ROLL_LABEL_WIDTH)) {
            Text(text = "翻滚", fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
            Text(text = "左 ← → 右", fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        }
        Spacer(modifier = Modifier.width(8.dp))
        AxisSlider(
            axis = SliderAxis.HORIZONTAL,
            springReturn = true,
            restPosition = 0.5f,
            enabled = enabled,
            onValueChange = { value ->
                // 滑块 0..1 → 翻滚 -1..1；0.5 是正中间（无输入）
                control?.setAxis(FlightAxis.ROLL, (value - 0.5f) * 2f)
            },
            modifier = Modifier.weight(1f).height(ROLL_SLIDER_HEIGHT),
        )
    }
}

/**
 * 全停按钮：清掉所有输入（含模拟轴），**并把推力杆收回零速点**。
 *
 * 推力杆不回弹，"只清按钮"是停不下来的（杆停在 0.5 就等于还在要半档速度）。
 * 收油只动杆位，不动档位与油门倍率：全停是松手，不是降档或关引擎。
 *
 * @param control 驾驶会话；`null` 时禁用
 * @param enabled 是否可点
 */
@Composable
private fun StopRow(control: FlightControl?, enabled: Boolean) {
    val shape = RoundedCornerShape(TabletMetrics.buttonCorner)
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.buttonHeight)
                .clip(shape)
                .background(TabletColors.danger.copy(alpha = if (enabled) 0.85f else 0.25f))
                .clickable(enabled = enabled, onClick = { control?.press(FlightOperation.STOP) }),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "全停",
            fontSize = TabletMetrics.buttonLabel,
            color = if (enabled) TabletColors.textPrimary else TabletColors.textTertiary,
        )
    }
}

/**
 * 推力杆当前所处区段的一句话说明。
 *
 * 只依赖 `ThrottleLever` 的公开判断，不重复实现分区数值 —— 分区改了这里自动跟上。
 *
 * @param tier 当前档位
 * @param position 杆位 0..1
 */
private fun throttleZoneLabel(tier: ThrottleTier, position: Float): String =
    when {
        ThrottleLever.isOverdrive(position) -> "越界·升档"
        ThrottleLever.isDownshiftRequested(tier, position) -> {
            if (tier == ThrottleTier.SUBLIGHT) "后退尽头" else "降档"
        }
        ThrottleLever.hasReverseSpeed(tier) && position < ThrottleLever.ZERO_SPEED_POSITION -> "后退"
        else -> "行程 ${throttleTravelPercent(tier, position)}%"
    }

/** 区段说明的颜色：越界与降档需要显眼，其余保持次要色。 */
private fun zoneColor(tier: ThrottleTier, position: Float) =
    when {
        ThrottleLever.isOverdrive(position) -> TabletColors.stateConfirmed
        ThrottleLever.isDownshiftRequested(tier, position) -> TabletColors.warning
        else -> TabletColors.textTertiary
    }

/**
 * 推力杆当前行程占本档的百分比（四舍五入到整数）。
 *
 * @param tier 当前档位
 * @param position 杆位 0..1
 * @return `0..100`
 */
private fun throttleTravelPercent(tier: ThrottleTier, position: Float): Int =
    (ThrottleLever.longitudinalFraction(tier, position) * 100f).toInt().coerceIn(0, 100)
