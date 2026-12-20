package com.spacetraveler.tablet.settings

import com.spacetraveler.tablet.CalibrationStatus
import com.spacetraveler.tablet.RoomCalibrationSession
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import com.spacetraveler.companion.CompanionCommand
import com.spacetraveler.settings.BirdNameSettings
import com.spacetraveler.debug.perf.PerformanceMonitor
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletHairline
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.interaction.GrabMode
import com.spacetraveler.musicbox.MusicBoxInstrument
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.tablet.GrabCalibrationHost
import com.spacetraveler.platform.EmulatorRuntime
import com.spacetraveler.settings.FoveationSettings
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.settings.HudOrientationSettings
import com.spacetraveler.settings.AppLanguage
import com.spacetraveler.settings.AppLanguageSettings
import com.spacetraveler.settings.GraphicsPreset
import com.spacetraveler.settings.TabletTextScaleSettings
import com.spacetraveler.settings.UniverseDataSettings
import com.spacetraveler.settings.WorldHorizonRingSettings
import com.spacetraveler.settings.GAZE_HALF_ANGLE_MAX_DEG
import com.spacetraveler.settings.GAZE_HALF_ANGLE_MIN_DEG
import com.spacetraveler.settings.GAZE_HALF_ANGLE_STEP_DEG
import com.spacetraveler.settings.NavSphereSettings
import com.spacetraveler.settings.OperationGuideSettings
import com.spacetraveler.settings.ImmersiveChartSettings
import com.spacetraveler.settings.SkyQualitySettings
import com.spacetraveler.starmap.immersive.ImmersiveChartMode
import com.spacetraveler.starmap.immersive.ImmersiveChartParams
import com.spacetraveler.design.logPanelSize
import com.spacetraveler.tablet.ui.tabletString
import com.spacetraveler.universe.SkyPanoramaQuality

/**
 * 系统设置页（齿轮图标）。
 *
 * ## 分组
 *
 * 语言、锚点模型、蜂鸟命名和沉浸式星图尺寸常驻，其余选项默认折叠。
 *
 * 「画质预设」是**推导**出来的而不是自己存一份状态：它只写「星空贴图 + 注视分区」
 * 两个真正生效的设置，所以单项微调之后预设行会自动变成「自定义」，不会出现
 * "预设说标准、贴图其实是 2K"的自相矛盾（见 `settings/GraphicsPreset.kt`）。
 *
 * 不把还没实现的项目先摆上来 —— 空白开关会让人以为"点了没反应"
 * （与主屏"更多"占位的处理同理）。**音量 / 舒适暗角**目前就属于这一类：
 * 项目里零音频、平台没有后期管线（详见
 * `docs/changes/2026-11-23-settings-completion.md` §5）。
 *
 * ## 三种状态必须同时可见（星空组）
 *
 * 切 8K 要解码 134 MB 的贴图，耗时以秒计，而且可能失败（内存不足 / GPU 拒绝注册）。
 * 所以界面显示三件事：
 * 1. 选中的是哪一档（勾）；
 * 2. 已经生效的是哪一档；
 * 3. 失败时的原因（红字），否则玩家只会看到"选了 8K 画面还是 4K"。
 *
 * @param settings 画质设置（唯一写者在这个对象里）
 * @param navSphere 导航球设置（半径 / 标定物可见性）
 * @param immersiveChart 沉浸星图几何参数（立方体边长 / 展开边界 / 挤压进程）
 * @param foveation 分级渲染设置（注视分区开关 / 注视区半角）
 * @param hudOrientation HUD 朝向模式（手动握球 / 视线自动追随）
 * @param universeData 宇宙数据设置（「开启虚拟天体」开关）
 * @param textScale 平板字号设置（只影响平板面板的 sp）
 * @param horizonRing 天体世界视界圈的显示开关（只关画线，不关限速）
 * @param operationGuide 「开启操作引导」开关（只关中央仪表台屏的慢闪，不关起降判定）
 * @param language 界面语言（中文 / English；切换立刻生效）
 * @param musicBoxInstrument 天体唱片机的中心乐器；`null` = 功能关闭，整组不显示
 * @param onSelectMusicBoxInstrument 切中心乐器（已召唤则立刻重建，未召唤则下次生效）
 * @param onOpenHelp 打开「操作说明」页
 * @param onBack 返回主屏
 */
@Composable
internal fun SettingsAppScreen(
    calibration: RoomCalibrationSession,
    birdName: BirdNameSettings,
    settings: SkyQualitySettings,
    navSphere: NavSphereSettings,
    immersiveChart: ImmersiveChartSettings,
    foveation: FoveationSettings,
    hudOrientation: HudOrientationSettings,
    universeData: UniverseDataSettings,
    textScale: TabletTextScaleSettings,
    horizonRing: WorldHorizonRingSettings,
    operationGuide: OperationGuideSettings,
    language: AppLanguageSettings,
    grabCalibration: GrabCalibrationHost,
    musicBoxInstrument: String?,
    onSelectMusicBoxInstrument: (String) -> Unit,
    onOpenHelp: () -> Unit,
    onBack: () -> Unit,
) {
    var otherExpanded by remember { mutableStateOf(false) }
    var showNameLimit by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
    Column(
        modifier =
            Modifier.fillMaxSize()
                .logPanelSize("设置")
                .background(TabletColors.appBackground)
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        TabletNavBar(
            title = tabletString(R.string.settings_title),
            onBack = onBack,
            trailing =
                settings.appliedQuality?.let { tabletString(it.titleRes()) }
                    ?: tabletString(R.string.settings_not_applied),
        )
        Spacer(modifier = Modifier.height(6.dp))

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        ) settingsList@{
            SettingsGroup(title = tabletString(R.string.settings_group_language)) {
                AppLanguage.entries.forEach { option ->
                    ToggleRow(
                        title = tabletString(option.labelRes),
                        value = "",
                        checked = language.language == option,
                        onClick = { language.setLanguage(option) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = tabletString(R.string.settings_language_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup {
                ToggleRow(
                    title = tabletString(R.string.settings_anchor_visible),
                    value =
                        tabletString(
                            if (navSphere.anchorVisible) R.string.settings_value_shown
                            else R.string.settings_value_hidden,
                        ),
                    checked = navSphere.anchorVisible,
                    onClick = { navSphere.setAnchorVisible(!navSphere.anchorVisible) },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tabletString(R.string.settings_anchor_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup {
                LinkRow(
                    title = tabletString(R.string.room_calibrate),
                    value = tabletString(when (calibration.status) {
                        CalibrationStatus.IDLE -> R.string.room_check
                        CalibrationStatus.TRACKING -> R.string.room_tracking
                        CalibrationStatus.CHECKING -> R.string.room_checking
                        CalibrationStatus.APPLIED -> R.string.room_applied
                        CalibrationStatus.UNCHANGED -> R.string.room_unchanged
                        CalibrationStatus.UNAVAILABLE -> R.string.room_unavailable
                    }),
                    onClick = { calibration.request("manual") },
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            BirdNamePanel(birdName) { showNameLimit = true }
            Spacer(modifier = Modifier.height(10.dp))

            // 沉浸星图的三个几何参数（需求第 8 条）。约束与派生半径都在
            // `ImmersiveChartParams` 里，设置页只负责把玩家的输入递进去。
            SettingsGroup(title = tabletString(R.string.settings_chart_size)) {
                StepperRow(
                    title = tabletString(R.string.settings_immersive_cube_edge),
                    value =
                        tabletString(
                            R.string.settings_immersive_meter_value,
                            "%.2f".format(immersiveChart.params.cubeEdgeM),
                        ),
                    onMinus = { immersiveChart.nudgeCubeEdgeM(-1) },
                    onPlus = { immersiveChart.nudgeCubeEdgeM(1) },
                )
                TabletHairline()
                StepperRow(
                    title = tabletString(R.string.settings_immersive_boundary_radius),
                    value =
                        tabletString(
                            R.string.settings_immersive_meter_value,
                            "%.3f".format(immersiveChart.params.boundaryRadiusM),
                        ),
                    onMinus = { immersiveChart.nudgeBoundaryRadiusM(-1) },
                    onPlus = { immersiveChart.nudgeBoundaryRadiusM(1) },
                )
                TabletHairline()
                StepperRow(
                    title = tabletString(R.string.settings_immersive_squeeze_distance),
                    value =
                        tabletString(
                            R.string.settings_immersive_meter_value,
                            "%.3f".format(immersiveChart.params.squeezeDistanceM),
                        ),
                    onMinus = { immersiveChart.nudgeSqueezeDistanceM(-1) },
                    onPlus = { immersiveChart.nudgeSqueezeDistanceM(1) },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    tabletString(
                        R.string.settings_immersive_chart_note,
                        "%.2f".format(ImmersiveChartParams.MIN_CUBE_EDGE_M),
                        "%.2f".format(ImmersiveChartParams.MAX_BOUNDARY_RADIUS_M),
                        "%.2f".format(ImmersiveChartParams.MIN_SQUEEZE_DISTANCE_M),
                        "%.3f".format(immersiveChart.params.markedStructureRadiusM),
                    ),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup {
                LinkRow(
                    title = tabletString(R.string.settings_other),
                    value = tabletString(if (otherExpanded) R.string.settings_collapse else R.string.settings_expand),
                    onClick = { otherExpanded = !otherExpanded },
                )
            }
            if (!otherExpanded) return@settingsList

            Spacer(modifier = Modifier.height(10.dp))
            val monitoring = PerformanceMonitor.enabled
            SettingsGroup {
                ToggleRow(
                    title = tabletString(R.string.settings_performance),
                    value = tabletString(if (monitoring) R.string.settings_value_on else R.string.settings_value_off),
                    checked = monitoring,
                    onClick = { PerformanceMonitor.setMonitoring(!PerformanceMonitor.enabled) },
                )
            }
            Text(
                text = tabletString(R.string.settings_performance_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            if (monitoring) {
                PerformanceMonitor.endpoint?.let { address ->
                    Text(
                        text = if (address.isEmpty()) tabletString(R.string.settings_performance_unavailable)
                            else tabletString(R.string.settings_performance_lan) + "  " + address,
                        fontSize = TabletMetrics.caption,
                        color = TabletColors.textPrimary,
                    )
                }
            }
            if (PerformanceMonitor.logFailed) {
                Text(
                    text = tabletString(R.string.settings_performance_log_error),
                    fontSize = TabletMetrics.caption,
                    color = TabletColors.accent,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            SettingsGroup(title = tabletString(R.string.settings_group_immersive_chart)) {
                ToggleRow(
                    title = tabletString(R.string.settings_immersive_mode),
                    value =
                        tabletString(
                            if (immersiveChart.mode == ImmersiveChartMode.IMMERSIVE) {
                                R.string.settings_immersive_mode_immersive
                            } else {
                                R.string.settings_immersive_mode_tabletop
                            },
                        ),
                    checked = immersiveChart.mode == ImmersiveChartMode.IMMERSIVE,
                    onClick = {
                        immersiveChart.setMode(
                            if (immersiveChart.mode == ImmersiveChartMode.IMMERSIVE) {
                                ImmersiveChartMode.TABLETOP
                            } else {
                                ImmersiveChartMode.IMMERSIVE
                            },
                        )
                    },
                )
                // 生效时机必须写在设置页上：实体层在进舱那一刻建好，运行中换不了
                // （两套星图同时存在 = BUG-0264）。不写这一句，玩家会以为开关坏了。
                Text(
                    text = tabletString(R.string.settings_immersive_mode_note),
                    fontSize = TabletMetrics.caption,
                    color = TabletColors.textTertiary,
                    modifier = Modifier.padding(horizontal = TabletMetrics.cardPadding),
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = tabletString(R.string.settings_group_grab_calibration)) {
                for (part in grabCalibration.options) {
                    ToggleRow(
                        title = "${part.label} · ${part.grabArea}",
                        value =
                            tabletString(
                                if (part.mode == GrabMode.INSTANT) R.string.settings_grab_instant
                                else R.string.settings_grab_self_lock,
                            ),
                        checked = part.id == grabCalibration.selectedId,
                        onClick = { grabCalibration.select(part.id) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    grabCalibration.statusLine.ifEmpty {
                        tabletString(R.string.settings_grab_calibration_hint)
                    },
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = tabletString(R.string.settings_group_universe)) {
                ToggleRow(
                    title = tabletString(R.string.settings_virtual_bodies),
                    value =
                        tabletString(
                            if (universeData.virtualBodiesEnabled) R.string.settings_value_on
                            else R.string.settings_value_off,
                        ),
                    checked = universeData.virtualBodiesEnabled,
                    onClick = {
                        universeData.setVirtualBodiesEnabled(!universeData.virtualBodiesEnabled)
                    },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    tabletString(
                        if (universeData.virtualBodiesEnabled) R.string.settings_universe_explanation_on
                        else R.string.settings_universe_explanation_off,
                    ),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tabletString(R.string.settings_universe_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = tabletString(R.string.settings_group_navsphere)) {
                StepperRow(
                    title = tabletString(R.string.settings_radius),
                    value = tabletString(R.string.settings_radius_value, "%.2f".format(navSphere.radiusM)),
                    onMinus = { navSphere.nudgeRadius(-1) },
                    onPlus = { navSphere.nudgeRadius(1) },
                )
                TabletHairline()
                TargetVisibleRangeRow(navSphere)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    tabletString(
                        R.string.settings_radius_note,
                        "%.1f".format(NavSphereSpec.MIN_RADIUS_M),
                        "%.1f".format(NavSphereSpec.MAX_RADIUS_M),
                        "%.1f".format(NavSphereSpec.RADIUS_STEP_M),
                    ),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tabletString(R.string.settings_target_range_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = tabletString(R.string.settings_default_hand)) {
                for (side in listOf(HandSide.RIGHT, HandSide.LEFT)) {
                    ToggleRow(
                        title = tabletString(
                            if (side == HandSide.RIGHT) R.string.settings_right_hand else R.string.settings_left_hand,
                        ),
                        value = "",
                        checked = hudOrientation.defaultHand == side,
                        onClick = { hudOrientation.chooseDefaultHand(side) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tabletString(R.string.settings_default_hand_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            SettingsGroup(title = tabletString(R.string.settings_group_hud)) {
                ToggleRow(
                    title = tabletString(R.string.settings_hud_auto_orient),
                    value =
                        tabletString(
                            if (hudOrientation.autoOrientEnabled) R.string.settings_hud_orient_mode_auto
                            else R.string.settings_hud_orient_mode_manual,
                        ),
                    checked = hudOrientation.autoOrientEnabled,
                    onClick = {
                        hudOrientation.setMode(
                            if (hudOrientation.autoOrientEnabled) {
                                com.spacetraveler.hud.HudOrientationMode.MANUAL
                            } else {
                                com.spacetraveler.hud.HudOrientationMode.AUTO
                            },
                        )
                    },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tabletString(R.string.settings_hud_orient_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = tabletString(R.string.settings_group_foveation)) {
                ToggleRow(
                    title = tabletString(R.string.settings_gaze_partition),
                    value =
                        tabletString(
                            if (foveation.gazePartitionEnabled) R.string.settings_value_on
                            else R.string.settings_value_off,
                        ),
                    checked = foveation.gazePartitionEnabled,
                    onClick = {
                        foveation.setGazePartitionEnabled(!foveation.gazePartitionEnabled)
                    },
                )
                TabletHairline()
                StepperRow(
                    title = tabletString(R.string.settings_gaze_half_angle),
                    value =
                        tabletString(
                            R.string.settings_angle_full_value,
                            "%.1f".format(foveation.gazeHalfAngleDeg),
                            "%.1f".format(foveation.gazeHalfAngleDeg * 2f),
                        ),
                    onMinus = { foveation.nudgeGazeHalfAngleDeg(-1) },
                    onPlus = { foveation.nudgeGazeHalfAngleDeg(1) },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tabletString(R.string.settings_foveation_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    tabletString(
                        R.string.settings_gaze_angle_note,
                        "%.1f".format(GAZE_HALF_ANGLE_MIN_DEG),
                        "%.1f".format(GAZE_HALF_ANGLE_MAX_DEG),
                        "%.1f".format(GAZE_HALF_ANGLE_STEP_DEG),
                    ),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            // 画质预设放在「星空贴图」上面：它是"一次改一组"的入口，先粗后细。
            val emulator = remember { EmulatorRuntime.isEmulator() }
            val currentPreset =
                GraphicsPreset.presetOf(
                    quality = settings.quality,
                    gazePartitionEnabled = foveation.gazePartitionEnabled,
                    emulator = emulator,
                )
            SettingsGroup(title = tabletString(R.string.settings_group_preset)) {
                GraphicsPreset.entries.forEach { preset ->
                    PresetRow(
                        title = tabletString(preset.titleRes()),
                        detail = tabletString(preset.detailRes(emulator)),
                        selected = currentPreset == preset,
                        onClick = {
                            // 只写两个真正生效的设置；预设自己不存状态（推导见 GraphicsPreset）。
                            val target = GraphicsPreset.targetOf(preset, emulator)
                            foveation.setGazePartitionEnabled(target.gazePartitionEnabled)
                            settings.select(target.quality)
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    tabletString(
                        R.string.settings_preset_note,
                        currentPreset?.let { tabletString(it.titleRes()) }
                            ?: tabletString(R.string.settings_preset_custom),
                    ),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = tabletString(R.string.settings_group_sky)) {
                SkyPanoramaQuality.entries.forEach { quality ->
                    SkyQualityRow(
                        quality = quality,
                        selected = settings.quality == quality,
                        applied = settings.appliedQuality == quality,
                        onClick = { settings.select(quality) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            StatusLine(settings)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = tabletString(R.string.settings_sky_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = tabletString(R.string.settings_group_display)) {
                StepperRow(
                    title = tabletString(R.string.settings_text_scale),
                    value = tabletString(textScale.scale.titleRes()),
                    onMinus = { textScale.nudge(-1) },
                    onPlus = { textScale.nudge(1) },
                )
                TabletHairline()
                ToggleRow(
                    title = tabletString(R.string.settings_horizon_ring),
                    value =
                        tabletString(
                            if (horizonRing.ringVisible) R.string.settings_value_shown
                            else R.string.settings_value_hidden,
                        ),
                    checked = horizonRing.ringVisible,
                    onClick = { horizonRing.setRingVisible(!horizonRing.ringVisible) },
                )
                TabletHairline()
                ToggleRow(
                    title = tabletString(R.string.settings_operation_guide),
                    value =
                        tabletString(
                            if (operationGuide.enabled) R.string.settings_value_on
                            else R.string.settings_value_off,
                        ),
                    checked = operationGuide.enabled,
                    onClick = { operationGuide.setEnabled(!operationGuide.enabled) },
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    tabletString(
                        R.string.settings_display_note,
                        tabletString(
                            R.string.textscale_label,
                            tabletString(textScale.scale.titleRes()),
                            textScale.scale.factor,
                        ),
                    ),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tabletString(R.string.settings_horizon_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tabletString(R.string.settings_operation_guide_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            // 功能关闭时整组不出现：一组"点了没反应"的乐器选项比没有更糟。
            musicBoxInstrument?.let { current ->
                SettingsGroup(title = tabletString(R.string.settings_group_musicbox)) {
                    ToggleRow(
                        title = tabletString(R.string.settings_musicbox_piano),
                        value = "",
                        checked = current == MusicBoxInstrument.PIANO,
                        onClick = { onSelectMusicBoxInstrument(MusicBoxInstrument.PIANO) },
                    )
                    TabletHairline()
                    ToggleRow(
                        title = tabletString(R.string.settings_musicbox_pipa),
                        value = "",
                        checked = current == MusicBoxInstrument.PIPA,
                        onClick = { onSelectMusicBoxInstrument(MusicBoxInstrument.PIPA) },
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tabletString(R.string.settings_musicbox_note),
                    fontSize = TabletMetrics.caption,
                    color = TabletColors.textTertiary,
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            SettingsGroup(title = tabletString(R.string.settings_group_help)) {
                LinkRow(
                    title = tabletString(R.string.settings_help_link),
                    value = "›",
                    onClick = onOpenHelp,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = tabletString(R.string.settings_help_note),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
    }
        if (showNameLimit) {
            // 在空间平板内绘制，避免弹窗依赖独立的 Android 窗口。
            Box(
                Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f))
                    .clickable { showNameLimit = false },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.fillMaxWidth(0.8f).background(TabletColors.appBackground, RoundedCornerShape(12.dp))
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(text = tabletString(R.string.settings_bird_limit), color = TabletColors.textPrimary,
                        fontSize = TabletMetrics.rowTitle, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    NameButton(tabletString(R.string.settings_bird_edit), true) { showNameLimit = false }
                }
            }
        }
    }
}

/**
 * 一档画质预设的选择行：标题 + 一句代价说明 + 勾。
 *
 * 高度与 [SkyQualityRow] 一致（64 dp）：同样两行文字，48 dp 会被裁掉。
 *
 * @param title 档位名（流畅 / 标准 / 精细）
 * @param detail 一句代价说明（随环境变化，见 `GraphicsPreset.detailOf`）
 * @param selected 当前两个设置推导出来就是这一档
 * @param onClick 应用这一档（写星空贴图 + 注视分区两项）
 */
@Composable
private fun PresetRow(
    title: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowTallHeight)
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = detail, fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        }
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Text(text = "✓", fontSize = TabletMetrics.titlePage, color = TabletColors.accent)
            }
        }
    }
}

/**
 * 一行"点进去"的入口（操作说明这类打开子页面的项）。
 *
 * 与 [ToggleRow] 的区别：右侧是箭头而不是当前值 / 勾 —— 没有状态可读，
 * 点下去会换页。语义不同就用不同形状，避免玩家以为这里能"开关"什么。
 *
 * @param title 行标题
 * @param value 右侧文字（当前固定 `›`）
 * @param onClick 打开子页面
 */
@Composable
private fun LinkRow(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowHeight)
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        Spacer(modifier = Modifier.weight(1f))
        Text(text = value, fontSize = TabletMetrics.titlePage, color = TabletColors.accent)
    }
}

/**
 * 一行"标题 + − 数值 +"的步进行（半径这类连续量用）。
 *
 * 为什么用步进而不是滑块：面板上的滑块要"按住 - 拖动"，而这里的量需要**精确到 0.1 m**
 * 并且要能被射线 / 注视点中（KB C13：模拟器没有精确指向）。按钮点一下走一档，
 * 读数与吸附值始终一致，验起来也简单（点三次看到 2.30 m）。
 *
 * @param title 行标题
 * @param value 右侧当前值（已格式化）
 * @param onMinus 减一档
 * @param onPlus 加一档
 */
@Composable
private fun StepperRow(
    title: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowHeight)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        Spacer(modifier = Modifier.weight(1f))
        StepperButton(label = "−", onClick = onMinus)
        Text(
            modifier = Modifier.width(64.dp),
            text = value,
            fontSize = TabletMetrics.rowValue,
            color = TabletColors.textSecondary,
            textAlign = TextAlign.Center,
        )
        StepperButton(label = "+", onClick = onPlus)
    }
}

/**
 * 步进按钮：24×24 dp 的可点方块。
 *
 * 尺寸偏小是刻意的：它在行内，做大了会让"半径"那一行的读数被挤到边缘。
 * 可点区域另加 4 dp 内边距（视觉 24 dp、命中 32 dp）。
 */
@Composable
private fun StepperButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            Modifier.size(32.dp)
                .clip(shape)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = TabletMetrics.rowValue, color = TabletColors.accent)
    }
}

/**
 * "目标可见范围"那一行：标题 + 当前值，下面一条滑条。
 *
 * 为什么单独占一个两行块而不是复用 [StepperRow]：这个量要拖（110 档），
 * 用 − / + 连点 30 次才能从 15° 走到 60°，玩家根本不会去调。
 *
 * @param navSphere 导航球设置（读写都走它，与调试指令同一条路径）
 */
@Composable
private fun TargetVisibleRangeRow(navSphere: NavSphereSettings) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(horizontal = TabletMetrics.cardPadding, vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(TabletMetrics.rowHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = tabletString(R.string.settings_target_visible_range),
                fontSize = TabletMetrics.rowTitle,
                color = TabletColors.textPrimary,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text =
                    tabletString(
                        R.string.settings_angle_full_value,
                        "%.1f".format(navSphere.targetVisibleHalfAngleDegrees),
                        "%.1f".format(navSphere.targetVisibleHalfAngleDegrees * 2f),
                    ),
                fontSize = TabletMetrics.rowValue,
                color = TabletColors.textSecondary,
            )
        }
        SettingSlider(
            value = navSphere.targetVisibleHalfAngleDegrees,
            valueRange =
                NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES..
                    NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES,
            step = NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_STEP_DEGREES,
            onValueChange = { navSphere.setTargetVisibleHalfAngle(it) },
            onDragStateChange = { navSphere.setTargetVisiblePreview(it) },
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "${"%.1f".format(NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES)}°",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${"%.1f".format(NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES)}°",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}

/**
 * 一行开关（显示 / 隐藏这类二元设置）。
 *
 * 用"✓ 在右侧"而不是系统的 Switch：与星空画质那组的勾选语言一致，
 * 同一个页面里出现两种"选中"的表示法会让人以为它们语义不同。
 *
 * @param title 行标题
 * @param value 右侧当前值说明
 * @param checked 是否打开
 * @param onClick 点整行切换
 */
@Composable
private fun ToggleRow(
    title: String,
    value: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowHeight)
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        Spacer(modifier = Modifier.weight(1f))
        Text(text = value, fontSize = TabletMetrics.rowValue, color = TabletColors.textSecondary)
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (checked) {
                Text(text = "✓", fontSize = TabletMetrics.titlePage, color = TabletColors.accent)
            }
        }
    }
}

/**
 * 分组卡片：标题 + 若干行，行之间用发丝线分隔。
 *
 * @param title 分组标题（左对齐的小标题）
 * @param content 行内容
 */
@Composable
private fun BirdNamePanel(settings: BirdNameSettings, onTooLong: () -> Unit) {
    val focus = LocalFocusManager.current
    var draft by remember(settings.name) { mutableStateOf(TextFieldValue(settings.name)) }
    val name = draft.text.trim()
    val valid = draft.composition == null && CompanionCommand.isValidName(name)
    fun save(name: String) {
        settings.save(name)
        draft = TextFieldValue(settings.name)
        focus.clearFocus()
    }
    SettingsGroup(title = tabletString(R.string.settings_bird_title)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                text = tabletString(R.string.settings_bird_current, settings.name),
                color = TabletColors.textPrimary, fontSize = TabletMetrics.rowTitle,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val shape = RoundedCornerShape(8.dp)
                BasicTextField(
                    value = draft,
                    onValueChange = { next ->
                        val grewPastLimit = next.text.trim().length > CompanionCommand.MAX_NAME_LENGTH &&
                            (name.length <= CompanionCommand.MAX_NAME_LENGTH || draft.composition != null ||
                                next.text.trim().length > name.length)
                        draft = next
                        if (next.composition == null && grewPastLimit) {
                            focus.clearFocus()
                            onTooLong()
                        }
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = TabletColors.textPrimary, fontSize = TabletMetrics.rowValue),
                    cursorBrush = SolidColor(TabletColors.accent),
                    modifier = Modifier.weight(1f)
                        .background(TabletColors.appBackground, shape)
                        .border(1.dp, if (valid) TabletColors.cardStroke else TabletColors.danger, shape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
                NameButton(tabletString(R.string.settings_bird_save), valid && name != settings.name) {
                    save(name)
                }
                NameButton(tabletString(R.string.settings_bird_reset),
                    settings.name != CompanionCommand.PET_NAME || draft.text != settings.name) {
                    save(CompanionCommand.PET_NAME)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = tabletString(R.string.settings_bird_hint), fontSize = TabletMetrics.caption,
                color = if (valid) TabletColors.textSecondary else TabletColors.danger,
            )
        }
    }
}

@Composable
private fun NameButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Spacer(Modifier.width(8.dp))
    Box(
        Modifier.clip(shape).border(1.dp, TabletColors.cardStroke, shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(text = label, fontSize = TabletMetrics.rowValue,
            color = if (enabled) TabletColors.accent else TabletColors.textTertiary)
    }
}

@Composable
private fun SettingsGroup(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(text = title, fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
            Spacer(modifier = Modifier.height(6.dp))
        }
        val shape = RoundedCornerShape(TabletMetrics.cardCorner)
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .clip(shape)
                    .background(TabletColors.surface)
                    .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape),
            content = content,
        )
    }
}

/**
 * 一档画质的选择行。
 *
 * 高度 64 dp 而不是 48 dp：每档都有一句代价说明，两行文字塞进 48 dp 会被裁掉。
 *
 * @param quality 这一档的规格
 * @param selected 玩家选中了这一档
 * @param applied GPU 上已经是这一档
 * @param onClick 选中它
 */
@Composable
private fun SkyQualityRow(
    quality: SkyPanoramaQuality,
    selected: Boolean,
    applied: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowTallHeight)
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = tabletString(quality.titleRes()),
                    fontSize = TabletMetrics.rowTitle,
                    color = TabletColors.textPrimary,
                )
                if (applied) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tabletString(R.string.settings_sky_in_use),
                        fontSize = TabletMetrics.caption,
                        color = TabletColors.success,
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = tabletString(quality.detailRes()),
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
        // 勾选标记：用文字而不是图层，面板上画圆环的成本不值得（且更容易画歪）
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Text(text = "✓", fontSize = TabletMetrics.titlePage, color = TabletColors.accent)
            }
        }
    }
}

/**
 * 状态行：当前生效哪一档 / 正在切换 / 失败原因。
 *
 * @param settings 画质设置
 */
@Composable
private fun StatusLine(settings: SkyQualitySettings) {
    val applied = settings.appliedQuality
    val failure = settings.failureMessage
    val pending = applied != settings.quality
    val (text, color) =
        when {
            failure != null -> tabletString(R.string.settings_switch_failed, failure) to TabletColors.danger
            pending -> tabletString(R.string.settings_switching, settings.quality.widthPixels) to TabletColors.warning
            applied != null -> tabletString(R.string.settings_applied, tabletString(applied.titleRes())) to TabletColors.success
            else -> tabletString(R.string.settings_waiting_first_load) to TabletColors.textSecondary
        }
    Text(text = text, fontSize = TabletMetrics.caption, color = color)
}
