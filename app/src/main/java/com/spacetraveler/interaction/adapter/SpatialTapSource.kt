package com.spacetraveler.interaction.adapter

import android.content.Context
import android.util.Log
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialPointerEvent
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.pico.spatial.ui.geometry.Offset3D
import com.spacetraveler.interaction.ClickKind
import com.spacetraveler.interaction.ClickSource
import com.spacetraveler.interaction.SpatialClick
import com.spacetraveler.math.Vec3

/**
 * 把**平台的空间点击**接成一条 `SpatialClick` 流（Compose `Modifier` 扩展）。
 *
 * ## 为什么必须在 `SpatialView` 上挂这个 Modifier
 *
 * 平台的六个空间手势检测器都是 `PointerInputScope` 的扩展（KB `06-interaction-and-gestures.md` §2），
 * 只能挂在 `SpatialView` / `Modifier.pointerInput` 上。挂上之后同一套代码就同时覆盖
 * 眼手协同（`GazePinch`）、直接捏合（`DirectPinch`）、指尖戳（`Poke`）、
 * 手柄射线（`RayBasedPinch`）与鼠标（`Pointer`）—— 这才是"系统 UI 里眼追和手势都能用"
 * 的真正原因：**它走的是平台输入管线，不是应用自己算的射线**。
 *
 * ## 落点必须换算，不能直接用（2026-12-07 真机实测踩到的坑）
 *
 * `SpatialTapValue.position` / `SpatialPointerEventInfo.position3D` 的官方口径是
 * **`ViewCoordinateSpace.Local`：虚拟像素、原点在视图左上角**，
 * 而本项目的 UI 实体摆位与命中判定全在**米**（`SpatialView` 坐标 / Stage 坐标）。
 *
 * 真机日志证据（2026-12-07 22:11，`hud.toggle.chip` 那块面）：
 *
 * ```
 * INTERACT: 平台点击 kind=GazePinch 落点=(2037.00, -1269.00, 2235.01)m target=Entity{entityId=26}
 * SPATIAL-INPUT: 平台点击(GAZE_PINCH) 落点=(2037.00, -1269.00, 2235.01) → 面=未命中 处理=false
 * ```
 *
 * 平台**确实命中了我们的面**（`target` 非空），但我们把像素当米去比矩形，六次点击全部落空
 * （`spatial status` 读数 `输入路由=6次 认领=0次`）。所以这里必须走
 * `content.convertPosition(p, ViewCoordinateSpace.Local, content.localSpatialCoordinateSpace)`
 * —— `SpatialViewContent` 实现了 `SpatialCoordinateSpaceConverter`，
 * 返回的是**以视图中心为原点的米**，与本项目实体的 `TransformComponent.position` 同一口径。
 *
 * ## 一个 `pointerInput` 只放一个手势
 *
 * 官方约束（同 KB §4.2）：多个 `detectSpatial*` 放进同一个 `pointerInput` 会互相消费。
 * 所以本文件把"点击"和"悬停"拆成两个 Modifier，调用方按顺序链起来。
 *
 * ## 平台不给可用落点时怎么办
 *
 * 模拟器（以及没有挂碰撞体的面）会给 `targetEntity = null`、`position` 无效
 * （KB 06 §4.1：鼠标只产生 2D 触摸）。这时**不派发点击**，只打一行取证日志，
 * 绝不拿"面板中心"之类的占位点冒充落点 —— 那会让多按钮条永远只命中中间那一格，
 * 看起来"能点"但点哪都一样，比点不中更难查。
 *
 * @param context Android `Context`（检测器签名要求）
 * @param spaceOf 视图局部像素 → 场景空间（米）的换算入口；`null` = 还没有容器（不派发）
 * @param onTap 收到一次平台点击（落点已换算成场景空间的 [Vec3]）
 * @return 链上点击手势的 Modifier
 */
fun Modifier.spatialTapInput(
    context: Context,
    spaceOf: (Float, Float, Float) -> Vec3?,
    onTap: (SpatialClick) -> Unit,
): Modifier =
    pointerInput(context) {
        detectSpatialTapGesture(context, TargetEntity.any()) { tap ->
            val position = tap.position
            val kind = tap.interactionKind.logName
            val target = tap.targetEntity
            if (!position.isValid()) {
                // 占位点绝不冒充落点：宁可这一下作废，也不要"点哪都一样"
                Log.i(
                    TAG_SPATIAL_INPUT,
                    "INTERACT: 平台点击落点无效 kind=$kind " +
                        "raw=(${position.x},${position.y},${position.z}) target=$target",
                )
                return@detectSpatialTapGesture
            }
            val point = spaceOf(position.x, position.y, position.z)
            if (point == null) {
                Log.i(
                    TAG_SPATIAL_INPUT,
                    "INTERACT: 平台点击无法换算（场景容器未就绪）kind=$kind " +
                        "raw=(${position.x},${position.y},${position.z}) target=$target",
                )
                return@detectSpatialTapGesture
            }
            Log.i(
                TAG_SPATIAL_INPUT,
                "INTERACT: 平台点击 kind=$kind 像素=(${position.x},${position.y},${position.z}) " +
                    "→ 场景=${point.describe()}m target=$target",
            )
            onTap(
                SpatialClick(
                    pointM = point,
                    kind = tap.interactionKind.toClickKind(),
                    source = ClickSource.PLATFORM,
                    // BUG-0307 H8：平台命中的实体名要带出去。拆行实体之后
                    // "点在哪个实体上"比"uv 反推第几行"少一道几何推算。
                    // 模拟器 mouse 恒为 null（KB 06 §4.1），消费方必须能退化。
                    targetEntityName = runCatching { target?.getName() }.getOrNull(),
                    // M6 的起点：平台派发进入应用的时刻（见 SpatialClick.receivedAtMs）
                    receivedAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

/**
 * 把平台的**指针移动**接成悬停落点流。
 *
 * 用途只有一件：让自绘按钮在"指着它"时变亮（`interactive-affordance.mdc` 第 2 条）。
 *
 * 平台明确不向应用提供"注视点 hover 细节"（KB 06 §4.4），但 `position3D` 是**视图局部的
 * 像素点**（与 `SpatialTapValue.position` 同一口径），换算成米之后就是"指着的位置"。
 * **不消费事件**（返回 `false`）：系统 UI 与其它按钮还要常工。
 *
 * @param context Android `Context`
 * @param spaceOf 视图局部像素 → 场景空间（米）的换算入口；`null` = 还没容器
 * @param onHover 指针落点变化（含按下 / 抬起帧；调用方自行决定要不要区分）
 * @return 链上指针流的 Modifier
 */
fun Modifier.spatialHoverInput(
    context: Context,
    spaceOf: (Float, Float, Float) -> Vec3?,
    onHover: (pointM: Vec3, kind: ClickKind, pressed: Boolean) -> Unit,
): Modifier =
    pointerInput(context) {
        detectSpatialPointerEvent(context) { events ->
            events.forEach { info ->
                val position = info.position3D
                if (!position.isValid()) return@forEach
                val point = spaceOf(position.x, position.y, position.z) ?: return@forEach
                onHover(point, info.kind.toClickKind(), info.pressed)
            }
            false // 不吞事件：系统 UI 与按钮要常工
        }
    }

/**
 * 视图局部像素点 → **场景空间（米）**。
 *
 * ## 为什么必须由 `SpatialViewContent` 来算
 *
 * 像素与米之间的换算取决于**视图在空间里的实际尺寸 / 朝向 / 缩放**（`fillMaxSize()` 的视图
 * 在不同 Stage 里不是同一个比例），只有平台知道。`SpatialViewContent` 实现了
 * `SpatialCoordinateSpaceConverter`，它给的 `localSpatialCoordinateSpace` 就是
 * "以视图包围盒中心为原点、单位为米"的那个坐标系，正是本项目实体
 * `TransformComponent.position` 的口径。
 *
 * ## 失败即 `null`
 *
 * `convertPosition` 是原生调用，视图正在重建时可能抛异常；任一分量非有限也判无效。
 * 返回 `null` 时调用方**不派发**，绝不用脏点去判命中。
 *
 * @param x 视图局部像素 x（原点在视图左上角，向右为正）
 * @param y 视图局部像素 y（向下为正）
 * @param z 视图局部像素深度
 * @return 场景空间坐标（米，原点在视图中心）；无法换算时 `null`
 */
fun SpatialViewContent.spacePointOf(x: Float, y: Float, z: Float): Vec3? {
    if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
    return runCatching {
            val converted =
                convertPosition(
                    Vector3(x, y, z),
                    ViewCoordinateSpace.Local,
                    localSpatialCoordinateSpace,
                )
            if (!converted.x.isFinite() || !converted.y.isFinite() || !converted.z.isFinite()) {
                null
            } else {
                Vec3(converted.x, converted.y, converted.z)
            }
        }
        .onFailure {
            Log.w(TAG_SPATIAL_INPUT, "INTERACT: 视图局部点换算失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }
        .getOrNull()
}

/**
 * 平台 `InteractionKind` → 领域层 [ClickKind]。
 *
 * 一一对应，不合并、不新增：业务若按种类过滤（例如只接受眼手协同），
 * 就必须能看到平台原样的判定结果。
 */
internal fun InteractionKind.toClickKind(): ClickKind =
    when (this) {
        InteractionKind.GazePinch -> ClickKind.GAZE_PINCH
        InteractionKind.DirectPinch -> ClickKind.DIRECT_PINCH
        InteractionKind.Poke -> ClickKind.POKE
        InteractionKind.RayBasedPinch -> ClickKind.RAY_PINCH
        InteractionKind.Pointer -> ClickKind.POINTER
        InteractionKind.Unknown -> ClickKind.UNKNOWN
    }

/** 平台 `InteractionKind` 的短名（日志用；`name` 已经够短，这里只是避免各处拼字符串）。 */
internal val InteractionKind.logName: String
    get() = name

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_SPATIAL_INPUT = "SpaceTraveler"
