package com.spacetraveler.content

import com.spacetraveler.surface.SmoothLanding
import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.spacetraveler.EXTRA_OPEN_STAGE
import com.spacetraveler.EXTRA_OPEN_SURFACE_STAGE
import com.spacetraveler.EXTRA_SURFACE_STAGE_MIXED
import com.spacetraveler.SURFACE_STAGE_ID
import com.spacetraveler.UNIVERSE_STAGE_ID
import com.spacetraveler.hud.HudLaunchDefaults
import kotlinx.coroutines.launch

/**
 * 启动界面（房间里的 2D 窗口）。
 *
 * ## 2026-12-07 改版（用户需求第 3 条原话）
 *
 * 「游戏开始时显示的如图所示界面，删除上面所有的按钮，仅显示一段版权信息，
 * 下方有启动游戏的按钮，并有文本描述打开游戏即同意条款的描述」
 *
 * 所以这里**只剩**四样东西，从上到下：
 * 1. 作品名 `SpaceTraveler`；
 * 2. 版权信息；
 * 3. 「启动游戏」按钮；
 * 4. 条款说明小字。
 *
 * 旧的「进入宇宙场景」「打开平板终端」「调沉浸度滑杆 / 关星空」全部删除：
 * 玩家不需要理解 Stage / 平板终端这些工程概念，启动只有一条产品路径。
 *
 * ## 启动后做什么
 *
 * `openStage(UniverseStage, Mixed)` 打开舱内场景，并请求一次
 * [HudLaunchDefaults]：跟随玩家的 HUD **默认开启**、朝向**默认自动跟随**
 * （用户同一条需求的后半句）。HUD 的"隐藏 / 显示"切换按钮由剑指竖直滑动召唤。
 *
 * ## 调试入口还在
 *
 * 三条 `am start --ez ...` 的 Intent 通道**不是界面按钮**，只在可调试包里生效，
 * 保留是为了脚本化验 Stage（空间窗口没法用 adb 点进去）。它们不会出现在启动界面上。
 */
@Composable
fun HomePage() {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()

    // 只用来改按钮文案，不作为动作开关：Stage 状态可能被系统 UI 改掉，
    // 把按钮禁掉只会变成"真的点不动了"（与旧实现同一条理由）。
    var stageOpened by remember { mutableStateOf(false) }

    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val intent = activityOf(context)?.intent
        val debugOpenSurfaceStage =
            SmoothLanding.GENERATE_WORLD && isDebuggable(context) &&
                intent?.getBooleanExtra(EXTRA_OPEN_SURFACE_STAGE, false) == true
        // G2 门控：地表留在 Mixed（要验"地表世界能不能把真实房间完全盖住"）
        val debugOpenSurfaceStageMixed =
            SmoothLanding.GENERATE_WORLD && isDebuggable(context) &&
                intent?.getBooleanExtra(EXTRA_SURFACE_STAGE_MIXED, false) == true
        val debugOpenStage =
            isDebuggable(context) &&
                intent?.getBooleanExtra(EXTRA_OPEN_STAGE, false) == true
        if (debugOpenSurfaceStageMixed) {
            stageOpened = navigator.openSurfaceStage(reason = "调试入口 Mixed", style = StageStyle.Mixed)
        } else if (debugOpenSurfaceStage) {
            stageOpened = navigator.openSurfaceStage(reason = "调试入口")
        } else if (debugOpenStage) {
            HudLaunchDefaults.requestOnGameStart()
            stageOpened = navigator.openUniverseStage(reason = "调试入口")
        }
    }

    Column(modifier = Modifier.padding(horizontal = 40.dp, vertical = 32.dp)) {
        Text(
            text = "SpaceTraveler",
            style = PicoTheme.typography.displaySmall,
            fontWeight = FontWeight(700),
            fontSize = 40.sp,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = COPYRIGHT_TEXT,
            fontSize = 15.sp,
            color = Color(0x99000000),
        )
        Spacer(modifier = Modifier.height(44.dp))
        Button(
            onClick = {
                scope.launch {
                    // HUD 默认开启 + 自动跟随（用户 2026-12-07 需求第 3 条）。
                    // 必须在开 Stage 之前记账：舱内组合树首帧会消费它。
                    HudLaunchDefaults.requestOnGameStart()
                    stageOpened = navigator.openUniverseStage(reason = "启动游戏")
                }
            },
            modifier = Modifier.width(220.dp),
        ) {
            Text(if (stageOpened) "已在游戏中 · 重新进入" else "启动游戏", fontSize = 20.sp)
        }
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = TERMS_TEXT,
            fontSize = 12.sp,
            color = Color(0x80000000),
        )
    }
}

/** 版权行。作品名与年份写死在这里：没有发行主体，不需要可配置。 */
private const val COPYRIGHT_TEXT = "© 2026 SpaceTraveler Studio. 保留所有权利。"

/** 条款说明：用户要求"有文本描述打开游戏即同意条款"。 */
private const val TERMS_TEXT = "点击「启动游戏」即表示你已阅读并同意本作品的用户协议与隐私条款。"

/**
 * 当前进程是否是**可调试包**。
 *
 * 为什么不用 `BuildConfig.DEBUG`：本工程没有开 `buildFeatures.buildConfig`
 * （AGP 8 默认关闭），为一个调试判断去改构建配置不值得。
 * `FLAG_DEBUGGABLE` 与 `BuildConfig.DEBUG` 等价，都只在 debug 构建里为真。
 *
 * @param context 任意应用上下文
 */
private fun isDebuggable(context: Context): Boolean =
    com.spacetraveler.platform.DiagnosticsGate.isEnabled(context)

/**
 * 从 Compose 的 `Context` 里找出宿主 Activity，用来读启动 Intent。
 *
 * `LocalContext` 在空间容器里可能是 `ContextWrapper`（容器自己的包装），
 * 所以必须逐层拆 `baseContext`，直接强转会失败。
 */
private fun activityOf(context: Context): android.app.Activity? {
    var current: Context? = context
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
 * @param reason 日志里的来源标签
 * @param style Stage 形态。默认 `Full` 只服务 V1 探针；产品出舱路径必须显式传 `Mixed`。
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
 * `openStage` 是挂起函数，返回值是 `OpenStageResult`。`NotAllowed` 最常见的含义是
 * Stage 已经开着（此时平台不抛异常、画面不变），所以必须把结果写进日志，
 * 否则"点了没反应"永远查不到原因。
 *
 * ## 为什么不在这里 close 再 open
 *
 * 那会让整个 3D 场景重建（1–2 s 黑屏 + 重新扫房间）。Stage 已开时玩家本来就站在场景里，
 * 重建只会更糟（见 `docs/handover/` 里 2026-11-01 的记录）。
 *
 * @param reason 日志来源标签
 * @param style Stage 形态；默认 Mixed（产品决策：舱内 = 真实房间）
 * @return 这一次调用是否真的把 Stage 打开了（`Allowed`）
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
            // Stage 已经开着时平台也返回 Allowed，效果是重新聚焦（KB 03 §3.2）：
            // "Allowed" = 平台接受了这次请求，不等于"新开了一个场景"。
            Log.i(TAG_HOME, "STAGE-OPEN[$reason]: 平台接受（style=$style）")
            true
        }
        is OpenStageResult.NotAllowed -> {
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
