package com.spacetraveler.content

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.spacetraveler.R
import com.spacetraveler.EXTRA_OPEN_STAGE
import com.spacetraveler.EXTRA_OPEN_SURFACE_STAGE
import com.spacetraveler.EXTRA_SURFACE_STAGE_MIXED
import com.spacetraveler.SURFACE_STAGE_ID
import com.spacetraveler.UNIVERSE_STAGE_ID
import com.spacetraveler.debug.DebugSwitches
import com.spacetraveler.tablet.TabletTerminalLink
import kotlinx.coroutines.launch

/**
 * 默认窗口（房间里的 2D 界面）。当前只承担两件事：
 * 1. 确认模板工程的窗口链路正常；
 * 2. 提供一个入口打开宇宙 Stage。
 *
 * 产品化后这里换成仪表 / 航路 / 日志三个窗口的内容，见 docs/design/navigation.md §2.3。
 */
@Composable
fun HomePage() {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()

    // 两个按钮的"当前状态"，只用来**改文案**，不作为动作的开关。
    // 为什么不做成开关：状态可能过期（玩家从系统 UI 关掉 Stage / 把平板推开），
    // 那时把按钮禁掉就变成"真的点不动了"。所以按钮永远可点，只是文案说清现状。
    var stageOpened by remember { mutableStateOf(false) }
    var tabletSummoned by remember { mutableStateOf(false) }

    // 调试入口：`adb shell am start ... --ez com.spacetraveler.extra.OPEN_STAGE true`
    // 直接进 Stage。理由见 [EXTRA_OPEN_STAGE] 的注释（空间窗口的坐标无法用 adb 点进去）。
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val intent = activityOf(context)?.intent
        val debugOpenSurfaceStage =
            isDebuggable(context) &&
                intent?.getBooleanExtra(EXTRA_OPEN_SURFACE_STAGE, false) == true
        // G2 门控：地表留在 Mixed（要验"地表世界能不能把真实房间完全盖住"）
        val debugOpenSurfaceStageMixed =
            isDebuggable(context) &&
                intent?.getBooleanExtra(EXTRA_SURFACE_STAGE_MIXED, false) == true
        val debugOpenStage =
            isDebuggable(context) &&
                intent?.getBooleanExtra(EXTRA_OPEN_STAGE, false) == true
        if (debugOpenSurfaceStageMixed) {
            // 门控 G2：与 Full 那条完全同一条 openStage 通道，只把 style 换成 Mixed。
            // 判据见 docs/plans/2026-11-30-paired-portal-verification.md §P1。
            stageOpened = navigator.openSurfaceStage(reason = "调试入口 Mixed", style = StageStyle.Mixed)
        } else if (debugOpenSurfaceStage) {
            // V1：以 StageStyle.Full 直接开地表 Stage —— 验"模拟器能不能画纯虚拟内容"。
            // 走与产品相同的 openStage 通道，只是 style 换 Full；失败会打平台返回码。
            stageOpened = navigator.openSurfaceStage(reason = "调试入口")
        } else if (debugOpenStage) {
            stageOpened = navigator.openUniverseStage(reason = "调试入口")
        }
    }

    Column(
        modifier = Modifier.padding(horizontal = 32.dp),
    ) {
        Text(
            modifier = Modifier.size(671.dp, 96.dp).padding(vertical = 32.dp),
            text = stringResource(R.string.homepage_title),
            style = PicoTheme.typography.displaySmall,
            fontSize = 28.sp
        )
        Text(
            modifier = Modifier.size(816.dp, 52.dp),
            text = stringResource(R.string.homepage_body_definition),
            fontWeight = FontWeight(600),
            fontSize = 20.sp,
            color = Color(0x80000000)
        )
        Spacer(modifier = Modifier.height(20.dp))
        // 这里原来是模板自带的两块示例占位：一块 `Image`（模板图标）+ 一块空的 `SpatialView`，
        // 都套了 `Color.White.copy(0.2f)` 底。它们在明亮房间里看着就是两片白屏，挡视野，
        // 已整段删除（2026-10-31）。产品化的仪表 / 航路 / 日志内容按
        // docs/design/navigation.md §2.3 另行设计，不再用模板占位。
        Row(
            modifier = Modifier.padding(bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    scope.launch {
                        // Mixed：真实房间永远可见（舱内就是真实房间），虚拟物件叠加在上面。
                        // 不用 Progressive —— 产品决策里没有沉浸度这一档。
                        stageOpened = navigator.openUniverseStage(reason = "进入宇宙场景")
                    }
                }
            ) {
                Text(if (stageOpened) stringResource(R.string.homepage_in_scene) else stringResource(R.string.homepage_enter_scene))
            }

            // 平板终端：Stage 里那块模拟平板。按钮在默认窗口、平板在 Stage，
            // 所以这里走 `TabletTerminalLink` 这条显式通道（见该文件的注释）。
            Button(
                onClick = {
                    scope.launch {
                        // 平板挂在 Stage 里：Stage 没开就先把请求挂起（通道会补发），
                        // 同时把 Stage 打开，否则"打开平板终端"在 Stage 没开时永远看不见结果。
                        stageOpened = navigator.openUniverseStage(reason = "打开平板终端")
                        TabletTerminalLink.requestShow()
                        tabletSummoned = true
                    }
                }
            ) {
                Text(
                    if (tabletSummoned) {
                        stringResource(R.string.homepage_tablet_summoned)
                    } else {
                        stringResource(R.string.homepage_summon_tablet)
                    }
                )
            }
        }

        // ---- 以下只服务调试，只在可调试包里出现（见下面 isDebuggable 与 DebugSwitches）----
        // release 包里这一段整体不组合，玩家看不到任何"调试"字样。
        // 挤成一行：默认窗口只有 600dp 高，调试控件不能把产品内容顶出可视区
        if (isDebuggable(context)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "调试·星空 ${(DebugSwitches.skyDomeOpacity * 100).toInt()}%",
                    fontWeight = FontWeight(600),
                    fontSize = 16.sp,
                    color = Color(0x80000000)
                )
                Slider(
                    modifier = Modifier.size(220.dp, 40.dp),
                    value = DebugSwitches.skyDomeOpacity,
                    onValueChange = { DebugSwitches.skyDomeOpacity = it },
                )
                Button(onClick = { DebugSwitches.skyDomeOpacity = 0f }) {
                    Text("关")
                }
                Button(
                    onClick = {
                        scope.launch {
                            // 与产品入口同一条 Mixed，不再传 Progressive。
                            //
                            // 2026-11-14 对照（官方 stage 模板，同机、BOM 6.2.8，同一块 2 m 品红四边形）：
                            // style=1（Mixed）截图品红 2 123 156 px；把清单改成 style=2、沉浸度 0 后，
                            // 日志仍打印「已摆上」，截图品红 0 px，画面只剩房间。
                            // 官方模板注释写的就是这条：Progressive 在沉浸度 0 = 只有真实环境、没有虚拟内容。
                            // 本按钮以前传 Progressive，而 Stage 声明的初值是 0，所以点进来什么 3D 都没有
                            // （BUG-0095 / KB C64）。文案不改，避免把 KB C57 的点击坐标挪走。
                            navigator.openUniverseStage(reason = "调试：进入场景")
                        }
                    }
                ) {
                    Text("调试：进入场景（可调沉浸度）")
                }
            }
        }
    }
}

/**
 * 当前进程是否是**可调试包**。
 *
 * 为什么不用 `BuildConfig.DEBUG`：本工程没有开 `buildFeatures.buildConfig`
 * （AGP 8 默认关闭），为一个调试判断去改构建配置不值得。
 * `FLAG_DEBUGGABLE` 与 `BuildConfig.DEBUG` 等价，都只在 debug 构建里为真。
 *
 * @param context 任意应用上下文
 */
private fun isDebuggable(context: android.content.Context): Boolean =
    (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

/**
 * 从 Compose 的 `Context` 里找出宿主 Activity，用来读启动 Intent。
 *
 * `LocalContext` 在空间容器里可能是 `ContextWrapper`（容器自己的包装），
 * 所以必须逐层拆 `baseContext`，直接强转会失败。
 */
private fun activityOf(context: android.content.Context): android.app.Activity? {
    var current: android.content.Context? = context
    while (current !is android.app.Activity) {
        val wrapper = current as? android.content.ContextWrapper ?: return null
        current = wrapper.baseContext
    }
    return current
}

/** 日志标签：与其余模块共用，方便一次筛出整条链路。 */
private const val TAG_HOME = "SpaceTraveler"

/**
 * 用 [style] 打开地表 Stage（`P4-D6d` V1 用 `Full`；产品出舱与门控 G2 用 `Mixed`）。
 *
 * 与 [openUniverseStage] 分开的原因：两者开的是**不同容器**，而且出舱时必须先
 * `closeStage()` 再开（ADR-0004 C2：一次只能开一个 Stage）。本函数只负责"开"，
 * 关闭由出舱状态机（`egress/EgressPhase`）在 0.8 s 遮罩里做。
 *
 * @param reason 日志里的来源标签
 * @param style Stage 形态。默认 `Full` 只服务 V1 探针（"Full 能不能画纯虚拟内容"）；
 *   **产品出舱路径不许用默认值** —— 那会关掉舱外门透传，必须显式传 `Mixed`
 *   （见 `EgressStageTransition.SURFACE_STAGE_STYLE`）。
 * @return 这一次调用是否被平台接受（`Allowed`）
 */
private suspend fun SpatialNavigator.openSurfaceStage(
    reason: String,
    style: StageStyle = StageStyle.Full,
): Boolean {
    val result =
        runCatching { openStage(id = SURFACE_STAGE_ID, style = style) }
            .onFailure { Log.w(TAG_HOME, "STAGE-OPEN[$reason]: 抛异常 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
    return when (result) {
        is OpenStageResult.Allowed -> {
            Log.i(TAG_HOME, "STAGE-OPEN[$reason]: 平台接受（style=$style, id=$SURFACE_STAGE_ID）")
            true
        }
        is OpenStageResult.NotAllowed -> {
            Log.w(TAG_HOME, "STAGE-OPEN[$reason]: 平台拒绝（NotAllowed, style=$style）")
            false
        }
        is OpenStageResult.Error -> {
            Log.w(TAG_HOME, "STAGE-OPEN[$reason]: 失败 code=${result.code} reason=${result.reason}")
            false
        }
        null -> false
    }
}

/**
 * 打开宇宙 Stage，并把**平台返回的结果**说清楚。
 *
 * ## 为什么必须看返回值
 *
 * `SpatialNavigator.openStage` 是挂起函数，返回值是 `OpenStageResult`
 * （`Allowed` / `NotAllowed` / `Error`）。`NotAllowed` 最常见的含义是
 * **Stage 已经开着**，此时平台不会抛异常、不会有日志、画面也不会有任何变化 ——
 * 旧实现把返回值直接丢掉，于是玩家点按钮看到的就是"完全没反应"，
 * 而我们从日志里什么也查不到（2026-11-01 负责人报的就是这个）。
 *
 * 所以这里做三件事：拿结果、打日志、把"是否已在场景中"回传给按钮文案。
 *
 * ## 为什么不在这里 close 再 open
 *
 * 那会让整个 3D 场景重建（1–2 s 黑屏 + 重新扫房间），而"Stage 已经开着"时
 * 玩家本来就站在场景里，重建只会更糟。真要强制重开，应该由产品另外给一个
 * 显式的"重载场景"入口，而不是让"进入场景"这个按钮偷偷做。
 *
 * @param reason 日志里的来源标签，用来区分是哪个按钮发起的
 * @param style Stage 形态；默认 Mixed（产品决策：舱内 = 真实房间，不做沉浸度）
 * @return 这一次调用是否真的把 Stage 打开了（`Allowed`）；其余情况都返回 false
 */
private suspend fun SpatialNavigator.openUniverseStage(
    reason: String,
    style: StageStyle = StageStyle.Mixed,
): Boolean {
    val result =
        runCatching { openStage(id = UNIVERSE_STAGE_ID, style = style) }
            .onFailure { Log.w(TAG_HOME, "STAGE-OPEN[$reason]: 抛异常 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
    return when (result) {
        is OpenStageResult.Allowed -> {
            // 注意：Stage **已经开着**时平台也返回 Allowed，效果是把它重新聚焦
            // （实测容器 id 不变，只有 UNFOCUSE → FOCUSE，见 KB 03 §3.2）。
            // 所以 "Allowed" 的含义是"平台接受了这次请求"，不等于"新开了一个场景"。
            Log.i(TAG_HOME, "STAGE-OPEN[$reason]: 平台接受（style=$style）")
            true
        }
        is OpenStageResult.NotAllowed -> {
            // 实测：**已经打开**的 Stage 再 open 会返回 Allowed（只重新聚焦，见 KB 03 §3.2），
            // 所以走到 NotAllowed 说明是别的原因被平台拒了，不能断言"因为已经开着"。
            Log.w(TAG_HOME, "STAGE-OPEN[$reason]: 平台拒绝（NotAllowed），未打开新容器")
            false
        }
        is OpenStageResult.Error -> {
            Log.w(TAG_HOME, "STAGE-OPEN[$reason]: 失败 code=${result.code} reason=${result.reason}")
            false
        }
        // 平台没给出结果（被取消）：不改状态，避免把"已在场景"误判成"没进场景"
        null -> false
    }
}
