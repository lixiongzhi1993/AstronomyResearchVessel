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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.cockpit.CockpitStickMapping
import com.spacetraveler.cockpit.CockpitStickMode
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightAxisSource
import com.spacetraveler.flight.FlightControl
import com.spacetraveler.flight.FlightOperation
import com.spacetraveler.drive.SpeedBand
import com.spacetraveler.flight.SpeedReading
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.landing.LandingReadout
import com.spacetraveler.navigation.FlightTelemetry
import com.spacetraveler.navigation.WarpProgressKind
import com.spacetraveler.navigation.arrivalMemberReadouts
import com.spacetraveler.navigation.headingCandidateReadout
import com.spacetraveler.navigation.lockButtonLabel
import com.spacetraveler.navigation.locationChainReadout
import com.spacetraveler.navigation.motionReadout
import com.spacetraveler.navigation.odometerReadout
import com.spacetraveler.navigation.throttleReadout
import com.spacetraveler.navigation.warpDetail
import com.spacetraveler.navigation.warpHeadline
import com.spacetraveler.navigation.warpProgressLabel
import com.spacetraveler.navigation.warpStatusLine
import com.spacetraveler.navigation.warpProgressReadout
import com.spacetraveler.readout.TargetDistance
import com.spacetraveler.readout.buttonLabel
import com.spacetraveler.readout.statusText
import com.spacetraveler.design.panelVerticalScroll
import com.spacetraveler.tablet.pointerProbe
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.drive.TierController
import com.spacetraveler.tablet.ui.LocalReadoutTexts
import com.spacetraveler.tablet.ui.tabletString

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
 * @param stickMode 实体摇杆当前模式（只读；唯一写者是座舱控制台的 `CockpitControlDeck`）。
 *   滚转模式下转向轮盘的左右轴要改成滚转 —— 用户 2026-12-09 第 1 条："这个模式是平板上
 *   的转向轮盘保留俯仰方向，并把左右转向替换成左右翻滚"。界面只读这个值，不改它。
 * @param onLockTarget 点"锁定"按钮：把船头朝向的候选锁下来（导航球不再自动锁定）
 * @param onRequestLanding 点"降落"按钮：地形达标时开始自动降落到 5 m 悬停
 * @param onTakeoff 点"起飞"按钮：停靠状态下自动升到 100 m 并交回自动控制
 * @param onBack 返回主屏
 */
@Composable
fun FlightAppScreen(
    control: FlightControl?,
    telemetry: FlightTelemetry,
    /**
     * 降落读数（离地高度 / 坡度 / 是否可降落）。
     *
     * 为什么单独传、不塞进 [FlightTelemetry]：`navigation` 是纯领域层，
     * 不该为了转发一个降落读数而依赖 `landing` 包（2026-11-21 解除领域环）。
     * 组装点在组合根（`TabletShell` 从宿主取），界面只读不算。
     */
    landing: LandingReadout?,
    stickMode: CockpitStickMode,
    onLockTarget: () -> Unit,
    onRequestLanding: () -> Unit,
    onTakeoff: () -> Unit,
    onBack: () -> Unit,
) {
    val ready = control != null

    // 切摇杆模式时把**平板**那两路让出去。
    //
    // 场景：转向模式下把转向轮盘推到一边（YAW 非零）→ 松手前另一只手点模式按钮 → 轮盘
    // 后续事件只写新轴（ROLL），YAW 就停在上一个值上，船会自己一直转。
    // 现在轴有来源了（`FlightAxisSource`）：这里**让出**而不是写 0 —— 写 0 会压住
    // 自动驾驶 / 调试在同一轴上的意图（审查 R2），让出则自然落到下一个来源。
    val knownStickMode = remember { mutableStateOf(stickMode) }
    LaunchedEffect(stickMode) {
        if (knownStickMode.value != stickMode) {
            knownStickMode.value = stickMode
            control?.releaseAxes(FlightAxisSource.TABLET_PAD, FlightAxis.YAW, FlightAxis.ROLL)
        }
    }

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
        // 诊断：读数文案到底解析成了哪一种语言。面板画在 3D 贴图上，切语言后
        // 截图看不出字（KB C20），所以把几条**带措辞**的读数打成一行 —— 这是
        // 「切到 English 后读数里还有没有中文」的唯一可 grep 证据。
        // 只在语言变化时打（不挂 telemetry，否则每帧一条）。
        val readoutTexts = LocalReadoutTexts.current
        LaunchedEffect(readoutTexts.language) {
            val sample =
                telemetry.copy(
                    odometerMeters = 1.2e9,
                    throttle = 0.45f,
                    isStationary = false,
                    headingCandidateName = telemetry.headingCandidateName ?: "S1 b",
                    headingCandidateKind = telemetry.headingCandidateKind ?: WarpTargetKind.PLANET,
                    headingCandidateDistance = telemetry.headingCandidateDistance ?: TargetDistance.Orbit(0.42),
                )
            Log.i(
                TAG_FLIGHT_UI,
                "FLIGHT-UI: 读数语言=${readoutTexts.language} " +
                    "航程=${sample.odometerReadout(readoutTexts)} " +
                    "油门=${sample.throttleReadout(readoutTexts)} " +
                    "船头=${sample.headingCandidateReadout(readoutTexts)} " +
                    "锁定=${sample.lockButtonLabel(readoutTexts)}",
            )
        }
        TabletNavBar(
            title = tabletString(R.string.flight_title),
            onBack = onBack,
            trailing = telemetry.motionReadout(LocalReadoutTexts.current),
        )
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
                        title = tabletString(R.string.flight_strafe),
                        axesLabel = tabletString(R.string.flight_strafe_axes),
                        enabled = ready,
                        // 只给宽度，高度由内容撑开：若写成 `size(PAD_SIZE)`，
                        // 列高被锁死成直径，标题两行会吃掉盘面的高度，圆盘底部被裁掉一截。
                        modifier = Modifier.width(PAD_SIZE),
                        onDeflection = { deflection ->
                            control?.noteManualInput()
                            control?.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.STRAFE_HORIZONTAL, deflection.x)
                            control?.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.STRAFE_VERTICAL, deflection.y)
                        },
                        onRelease = {
                            control?.releaseAxes(
                                FlightAxisSource.TABLET_PAD,
                                FlightAxis.STRAFE_HORIZONTAL,
                                FlightAxis.STRAFE_VERTICAL,
                            )
                        },
                    )
                    StickPad(
                        title = tabletString(R.string.flight_rotate),
                        // 滚转模式里左右轴是滚转，标签必须跟着变 —— 面板画在 3D 贴图上，
                        // 玩家看不到别的提示，标题若还写"偏航"就是在骗人。
                        axesLabel =
                            tabletString(
                                if (stickMode == CockpitStickMode.ROLL) {
                                    R.string.flight_rotate_axes_roll
                                } else {
                                    R.string.flight_rotate_axes
                                },
                            ),
                        enabled = ready,
                        modifier = Modifier.width(PAD_SIZE),
                        onDeflection = { deflection ->
                            // 轮盘的 +y 是"上"（屏幕坐标已翻转过），俯仰的 +1 是"抬头"，方向一致。
                            // 左右轴按**摇杆模式**接：转向模式接偏航，滚转模式接滚转（用户 2026-12-09 第 1 条）。
                            val channels =
                                CockpitStickMapping.rotatePadChannels(
                                    mode = stickMode,
                                    pitchInput = deflection.y,
                                    lateralInput = deflection.x,
                                )
                            control?.noteManualInput()
                            control?.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.PITCH, channels.pitch)
                            // 左右轴按模式只写**本盘负责的那一路**，另一路让出。
                            // 写 0 会变成"我要这一轴停在 0"，压住自动驾驶 / 调试的意图。
                            if (stickMode == CockpitStickMode.ROLL) {
                                control?.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.ROLL, channels.roll)
                                control?.releaseAxis(FlightAxisSource.TABLET_PAD, FlightAxis.YAW)
                            } else {
                                control?.setAxis(FlightAxisSource.TABLET_PAD, FlightAxis.YAW, channels.yaw)
                                control?.releaseAxis(FlightAxisSource.TABLET_PAD, FlightAxis.ROLL)
                            }
                        },
                        onRelease = {
                            control?.releaseAxes(
                                FlightAxisSource.TABLET_PAD,
                                FlightAxis.PITCH,
                                FlightAxis.YAW,
                                FlightAxis.ROLL,
                            )
                        },
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                RollSliderRow(enabled = ready, control = control)
                Spacer(modifier = Modifier.height(10.dp))
                // 全停必须是独立的大按钮：慌乱时容易点错小格子
                StopRow(control = control, enabled = ready)

                Spacer(modifier = Modifier.height(8.dp))
                // 降落：只有"离地 ≤ 200 m 且地面达标"才可点（判据在 `LandingSite`，
                // 界面只读宿主给的读数，不自己算一份）
                LandingRow(
                    landing = landing,
                    enabled = ready,
                    onRequestLanding = onRequestLanding,
                    onTakeoff = onTakeoff,
                )

                Spacer(modifier = Modifier.height(6.dp))
                BasicText(
                    text =
                        if (ready) {
                            tabletString(R.string.flight_note_ready)
                        } else {
                            tabletString(R.string.flight_note_waiting)
                        },
                    style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textTertiary),
                )
            }

            // ---- 中列：档位阶梯 + 跃迁面板 ----
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                TierLadder(
                    currentTier = telemetry.tier,
                    overdriveHoldFraction = telemetry.overdriveHoldFraction,
                    supercruiseBand = telemetry.supercruiseBand,
                )
                Spacer(modifier = Modifier.height(8.dp))
                WarpPanel(telemetry = telemetry, modifier = Modifier.fillMaxWidth().weight(1f))
            }

            // ---- 右列：通高推力杆 ----
            ThrottleColumn(
                enabled = ready,
                position = telemetry.throttleLeverPosition,
                tier = telemetry.tier,
                supercruiseBand = telemetry.supercruiseBand,
                modifier = Modifier.width(THROTTLE_COLUMN_WIDTH).fillMaxHeight(),
                onPositionChange = { position ->
                    control?.noteManualInput()
                    control?.setThrottleLever(position)
                },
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
    val texts = LocalReadoutTexts.current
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
                text = tabletString(telemetry.tier.titleRes()),
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
                maxLines = 1,
                softWrap = false,
            )
            Spacer(modifier = Modifier.weight(1f))
            BasicText(
                text = telemetry.odometerReadout(texts),
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            Spacer(modifier = Modifier.width(12.dp))
            BasicText(
                text = telemetry.throttleReadout(texts),
                style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textSecondary),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            Spacer(modifier = Modifier.width(12.dp))
            BasicText(
                text = tabletString(R.string.flight_lever_position, (telemetry.throttleLeverPosition * 100f).toInt()),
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
                text = telemetry.headingCandidateReadout(texts),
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
            text = telemetry.locationChainReadout(texts),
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
    val texts = LocalReadoutTexts.current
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
            text = telemetry.lockButtonLabel(texts),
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
 * @param supercruiseBand 当前生效的超巡区间（小系里上限远低于 200c，见 `SystemCruiseBand`）
 */
@Composable
private fun TierLadder(
    currentTier: ThrottleTier,
    overdriveHoldFraction: Float,
    supercruiseBand: SpeedBand,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text = tabletString(R.string.flight_tier), fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
            Spacer(modifier = Modifier.weight(1f))
            Text(text = tabletString(R.string.flight_tier_cap), fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        }
        ThrottleTier.entries.forEach { tier ->
            TierLadderRow(
                tier = tier,
                isCurrent = tier == currentTier,
                // 其它档位仍是常量表；超巡换成按系定标的那一份
                band = if (tier == ThrottleTier.SUPERCRUISE) supercruiseBand else tier.speedBandKmPerSecond(),
            )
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
            text = tabletString(R.string.flight_hold_upgrade, (fraction.coerceIn(0f, 1f) * 100f).toInt()),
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
 * @param band 这一档**当前生效**的区间（超巡按系定标，其余为常量表）
 */
@Composable
private fun TierLadderRow(tier: ThrottleTier, isCurrent: Boolean, band: SpeedBand) {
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
            text = tabletString(tier.titleRes()),
            fontSize = TabletMetrics.rowValue,
            color = if (isCurrent) TabletColors.textPrimary else TabletColors.textSecondary,
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = SpeedReading.of(tier, band.max).text(),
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
    val texts = LocalReadoutTexts.current
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    val hasTarget = telemetry.warpTargetName != null
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(TabletColors.surface)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .padding(horizontal = 9.dp, vertical = 8.dp)
                // 诊断：这块面板实际拿到多少高度。它由"档位阶梯吃掉之后剩下的空间"决定，
                // 文字区（weight）会被压到 0，但进度条槽位是定高的 —— 高度不够时先看这条日志
                // 判断是"面板太矮"还是"条没数据"（BUG-0110）。
                .onSizeChanged { Log.i(TAG_FLIGHT_UI, "FLIGHT-UI: 跃迁面板 ${it.width}x${it.height} px") },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                text = tabletString(R.string.flight_warp),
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
        // 文本区：先让它吃剩余高度。面板高度是被档位阶梯（10 行 × 22 dp）挤剩下的
        // 一百来 dp，抵达信息一多就会超出 —— 超出时裁这里，**不裁下面的进度条**
        // （BUG-0110：旧实现把进度条放在可变文本之后，抵达后第一行一出现它就整条被推没了）。
        Column(modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
            BasicText(
                text = telemetry.warpHeadline(texts),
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
                text = telemetry.warpDetail(texts),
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
                    text = tabletString(R.string.flight_warp_forward_only),
                    style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.warning),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ArrivalSection(telemetry)
        }

        // 进度条：**唯一一条**，槽位高度固定。
        // 充能计时（橙）与 10 s 跳出窗口（青）共用它，颜色 + 右侧标签区分类型；
        // 没有进度可画时也占着这一格，避免状态切换时整块面板上下跳。
        Spacer(modifier = Modifier.height(2.dp))
        WarpProgressSlot(telemetry)

        Spacer(modifier = Modifier.height(2.dp))
        BasicText(
            text = telemetry.warpStatusLine(texts),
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
    val lines = telemetry.arrivalMemberReadouts(LocalReadoutTexts.current)
    Spacer(modifier = Modifier.height(6.dp))
    BasicText(
        text = tabletString(R.string.flight_arrived, headline),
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
            text = tabletString(R.string.flight_more_planets, hidden),
            style = TextStyle(fontSize = TabletMetrics.caption, color = TabletColors.textTertiary),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 抵达小节里最多列几颗行星（再多的折成"另 N 颗"）。 */
private const val MAX_ARRIVED_BODY_LINES = 4

/**
 * 跃迁进度条的**固定槽位**（高度 [WARP_PROGRESS_SLOT_HEIGHT]）。
 *
 * ## 为什么要有槽位（BUG-0110）
 *
 * 旧实现把进度条放在"文字之后、状态行之前"，且槽位高度随内容变化：面板只剩约 120 dp，
 * 抵达信息（摘要 + 3 行成员）一出现就把条顶出可视区，玩家在 10 s 跳出窗口里**看不到任何进度**。
 * 现在槽位高度写死、位置固定，文字区先吃剩余高度（超出就裁文字），条永远在。
 *
 * ## 两种进度共用这条（用户 2026-11-16 要求）
 *
 * | 类型 | 颜色 | 读数 |
 * | --- | --- | --- |
 * | 充能计时（3 s） | 橙 `warning` | `充能 45%` |
 * | 10 s 跳出窗口 | 青 `stateEditing` | `跳出窗口 6.4 s` |
 *
 * 没有进度可画时槽位留空 —— 状态切换不该让整块面板上下跳。
 *
 * @param telemetry HUD 快照（只读 `warpProgressReadout`）
 */
@Composable
private fun WarpProgressSlot(telemetry: FlightTelemetry) {
    val texts = LocalReadoutTexts.current
    val readout = telemetry.warpProgressReadout
    val label = telemetry.warpProgressLabel(texts)
    // 诊断：进度条**类型切换**时打一行（不是每帧）。截图看不清时，这是"条到底有没有数据"
    // 的唯一证据 —— 类型 + 值的来源都在这里（BUG-0110 的复测判据）。
    // 日志固定取中文口径，不随界面语言漂移。
    LaunchedEffect(readout?.kind) {
        Log.i(
            TAG_FLIGHT_UI,
            "FLIGHT-UI: 跃迁进度条 类型=${readout?.kind ?: "无"} " +
                "标签=${telemetry.warpProgressLabel(com.spacetraveler.readout.ReadoutTexts.Chinese) ?: "-"}",
        )
    }
    Box(modifier = Modifier.fillMaxWidth().height(WARP_PROGRESS_SLOT_HEIGHT)) {
        if (readout == null) return@Box
        val color = warpProgressColor(readout.kind)
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WarpProgressTrack(
                progress = readout.fraction,
                color = color,
                modifier = Modifier.weight(1f).height(WARP_PROGRESS_BAR_HEIGHT),
            )
            Spacer(modifier = Modifier.width(6.dp))
            BasicText(
                text = label ?: "",
                style = TextStyle(fontSize = TabletMetrics.caption, color = color),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** 进度条槽位总高（dp）：条 6 + 上下各留 3，给 9 sp 的标签留出基线空间。 */
private val WARP_PROGRESS_SLOT_HEIGHT = 12.dp

/**
 * 进度条本体高度（dp）。
 *
 * 取 6 是因为它与档位阶梯里的色条同量级，扫一眼就能对上；4 在暗底上偏细（目测）。
 * 注意：用户 2026-11-16 报的"看不见"**不是**条太细 —— 是整条被可变文本挤出面板可见区
 * （BUG-0110 根因 A/B），加粗救不了。这里只是顺手取一个与相邻元素协调的值。
 */
private val WARP_PROGRESS_BAR_HEIGHT = 6.dp

/**
 * 进度类型 → 颜色。
 *
 * 只在这里做映射：类型是数据（[WarpProgressReadout]），颜色是表现，两者不混。
 *
 * @param kind 进度类型
 */
private fun warpProgressColor(kind: WarpProgressKind): Color =
    when (kind) {
        WarpProgressKind.CHARGE -> TabletColors.warning
        WarpProgressKind.EXIT_WINDOW -> TabletColors.stateEditing
    }

/**
 * 一条细进度条。
 *
 * 用 Canvas 而不是 Box + fillMaxWidth(fraction)：
 * 分数为 0 时 Box 会退化成一个 0 宽的空盒子，在暗底上看不出"这里有进度条"。
 *
 * @param progress `0..1` 的进度
 * @param color 进度色（由 [warpProgressColor] 决定）
 * @param modifier 尺寸（高度由调用方给）
 */
@Composable
private fun WarpProgressTrack(progress: Float, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRect(color = TabletColors.surfaceElevated, size = Size(size.width, size.height))
        drawRect(
            color = color,
            topLeft = Offset.Zero,
            size = Size(size.width * progress.coerceIn(0f, 1f), size.height),
        )
    }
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

/** 相位短标签（HUD 右上角那一格）：文案走资源，日志里仍是 [WarpPhase] 的中文名。 */
@Composable
private fun FlightTelemetry.warpPhaseLabel(): String = tabletString(warpPhase.labelRes())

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
 * @param supercruiseBand 当前生效的超巡区间（行程百分比按它归一）
 * @param modifier 尺寸
 * @param onPositionChange 杆位变化
 */
@Composable
private fun ThrottleColumn(
    enabled: Boolean,
    position: Float,
    tier: ThrottleTier,
    supercruiseBand: SpeedBand,
    modifier: Modifier = Modifier,
    onPositionChange: (Float) -> Unit,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = tabletString(R.string.flight_throttle), fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        BasicText(
            text = throttleZoneLabel(tier, position, supercruiseBand),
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
            text =
                tabletString(
                    if (ThrottleLever.hasReverseSpeed(tier)) R.string.flight_throttle_scale_reverse
                    else R.string.flight_throttle_scale_forward,
                ),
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
            Text(text = tabletString(R.string.flight_roll), fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
            Text(text = tabletString(R.string.flight_roll_axis), fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        }
        Spacer(modifier = Modifier.width(8.dp))
        AxisSlider(
            axis = SliderAxis.HORIZONTAL,
            springReturn = true,
            restPosition = 0.5f,
            enabled = enabled,
            onValueChange = { value ->
                // 滑块 0..1 → 翻滚 -1..1；0.5 是正中间（无输入）
                control?.noteManualInput()
                control?.setAxis(FlightAxisSource.TABLET_SLIDER, FlightAxis.ROLL, (value - 0.5f) * 2f)
            },
            onRelease = { control?.releaseAxis(FlightAxisSource.TABLET_SLIDER, FlightAxis.ROLL) },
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
                .clickable(
                    enabled = enabled,
                    onClick = {
                        control?.noteManualInput()
                        control?.press(FlightOperation.STOP)
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = tabletString(R.string.flight_all_stop),
            fontSize = TabletMetrics.buttonLabel,
            color = if (enabled) TabletColors.textPrimary else TabletColors.textTertiary,
        )
    }
}

/**
 * 降落按钮 + 一行状态说明。
 *
 * ## 为什么按钮和说明必须在一起
 *
 * 按钮禁用时**必须说出理由**（太高 / 太陡 / 太崎岖 / 下方没有陆地），否则玩家只会
 * 觉得"这个按钮坏了"。理由的文案由 [LandingReadout.statusText] 统一给出 ——
 * 与空间里那块全息盘同一份判定（`LandingSite`），不会出现"盘是红的、按钮说可以落"。
 *
 * ## 为什么可降落时用绿色而不是强调蓝
 *
 * 绿色是降落判定的"可降落"色（中央仪表台左托盘的地形六边形用同一个绿）：座舱里看到绿盘、
 * 低头看到绿按钮，两个通道说同一件事。蓝色在本项目里已经是"主要动作"（返回、锁定），
 * 再拿它表示"安全降落"会让两者混起来。
 *
 * @param landing 降落评估读数；`null` = 还没有评估（第一帧）
 * @param enabled 驾驶会话是否就绪（房间扫完、船头朝向已定）
 * @param onRequestLanding 点按钮：开始自动降落
 * @param onTakeoff 点按钮：停靠状态下起飞（同一个按钮位，按 `docked` 切换）
 */
@Composable
private fun LandingRow(
    landing: LandingReadout?,
    enabled: Boolean,
    onRequestLanding: () -> Unit,
    onTakeoff: () -> Unit,
) {
    // 同一个按钮位承担两个动作：停在 5 m 时它是"起飞"，其余时候是"降落"。
    // 分开两个按钮会让玩家在停靠后找不到"怎么走"，而停靠本来就是"除非起飞否则不动"。
    val texts = LocalReadoutTexts.current
    val docked = landing?.docked == true
    val canRequest = enabled && landing?.canRequest == true
    val canTakeoff = enabled && landing?.canTakeoff == true
    val clickable = canRequest || canTakeoff
    val shape = RoundedCornerShape(TabletMetrics.buttonCorner)
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .height(TabletMetrics.buttonHeight)
                    .clip(shape)
                    .background(
                        if (clickable) {
                            TabletColors.success.copy(alpha = 0.85f)
                        } else {
                            TabletColors.surfaceElevated.copy(alpha = if (enabled) 0.9f else 0.4f)
                        },
                    )
                    .clickable(enabled = clickable) {
                        if (canTakeoff) onTakeoff() else onRequestLanding()
                    },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = landing?.buttonLabel(texts) ?: tabletString(R.string.flight_land),
                fontSize = TabletMetrics.buttonLabel,
                color = if (clickable) TabletColors.textPrimary else TabletColors.textTertiary,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        BasicText(
            text = landing?.statusText(texts) ?: tabletString(R.string.flight_no_landable),
            style =
                TextStyle(
                    fontSize = TabletMetrics.caption,
                    color = if (clickable) TabletColors.success else TabletColors.textTertiary,
                ),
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
 * @param band 当前档位生效的区间（超巡按系定标）
 */
@Composable
private fun throttleZoneLabel(tier: ThrottleTier, position: Float, band: SpeedBand): String =
    when {
        ThrottleLever.isOverdrive(position) -> tabletString(R.string.flight_zone_overdrive)
        ThrottleLever.isDownshiftRequested(tier, position) -> {
            if (tier == ThrottleTier.SUBLIGHT) {
                tabletString(R.string.flight_zone_reverse_end)
            } else {
                tabletString(R.string.flight_zone_downshift)
            }
        }
        ThrottleLever.hasReverseSpeed(tier) && position < ThrottleLever.ZERO_SPEED_POSITION ->
            tabletString(R.string.flight_zone_reverse)
        else ->
            tabletString(
                R.string.flight_zone_travel,
                throttleTravelPercent(tier, position, band),
            )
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
 * @param band 当前档位生效的区间（超巡按系定标时上限远小于 200c，按它归一才是"杆推到头"）
 * @return `0..100`
 */
private fun throttleTravelPercent(tier: ThrottleTier, position: Float, band: SpeedBand): Int =
    (ThrottleLever.longitudinalFraction(tier, position, band) * 100f).toInt().coerceIn(0, 100)



