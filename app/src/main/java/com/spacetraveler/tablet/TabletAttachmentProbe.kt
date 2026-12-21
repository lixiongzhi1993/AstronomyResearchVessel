package com.spacetraveler.tablet

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.spacetraveler.debug.DEBUG_PORTAL_SHAPE_PROBE
import com.spacetraveler.debug.DEBUG_TABLET_ATTACHMENT_PROBE

/**
 * R2 探针：**能不能把 Compose 内容画进 Stage 的 3D 场景**。
 *
 * ## 为什么这是硬门槛
 *
 * 设置平板要用 Compose 画（形状、边框、十来个控件）。如果 Compose 挂不上，
 * 平板就只能退化成"3D 贴图 UI"——排版与交互全部自己画，成本翻几倍。
 * 见 [ADR-0006](../../../../../../docs/architecture/ADR-0006-porthole-custom-shape.md) §5 R2。
 *
 * ## 实测结论（模拟器 6.1.9，PICO OS 0.11.24，2026-10-31）
 *
 * 1. **能画**：`AttachmentPanel` 的 Compose 内容确实出现在 3D 场景里（截图上是一整块青绿，
 *    像素占比可判读）。
 * 2. **必须挂在模型实体下**：`attachments.entity(id)` 取回的实体只有一个 `TransformComponent`，
 *    直接 `content.addEntity(...)` 进场景**不会显示**（面板窗口建了、容器也报 visible，
 *    但画面上一片空白）。按官方示例写成 `modelEntity.addChild(panelEntity)` 再
 *    `content.addEntity(modelEntity)` 才画得出来。
 * 3. **`attachments` 作用域必须每次重组都声明**：它是声明式的，平台按 id 覆盖旧面板。
 *    自己加"只登记一次"的保护会让面板窗口在 1 s 后被销毁且不再重建。
 * 4. 显影与否**和 `AttachmentPanelComponent` 在不在实体上无关**：整轮实测里那个实体始终只有
 *    `TransformComponent`，`hasPanel=false`，但面板照样画出来了。不要拿它当判据。
 *
 * ## 判读方式
 *
 * 面板内容是**青绿**纯色 + 一行黑字。[TABLET_PROBE_COLOR] 是刻意选的：房间（木/白/暖光）
 * 与星空（黑/白点）里都不会出现，所以"看不看得见"可以退化成像素统计，不靠肉眼。
 *
 * ⚠️ 位置别放正中（x≈0）：正前方 z≈−1.2 m 处挂着 2D 窗口，会把探针整个遮住
 * （R1 探针踩过同一个坑）。本探针挂在 R1 的宿主面板上，位于左侧视野。
 */

/** 探针面板的 id：`AttachmentPanelBuilder.AttachmentPanel` 用它认领实体。 */
const val TABLET_PROBE_KEY = "PortholeTabletProbe"

/** 探针面板的尺寸（dp）：720×480 ≈ 1.8×1.2 m。大面板在截图里成块出现，像素判定最稳。 */
private const val TABLET_PROBE_WIDTH_DP = 720
private const val TABLET_PROBE_HEIGHT_DP = 480

/** 面板底色：青绿。房间与星空里都不出现，便于像素判定。 */
private val TABLET_PROBE_COLOR = Color(0xFF12E0C8)

private const val TAG_TABLET_PROBE = "SpaceTraveler"

/**
 * 在 `SpatialView` 的 `attachments` 作用域里登记 R2 探针面板。
 *
 * 这个作用域是**唯一**能让平台替我们建 ComposeView（含生命周期）的地方：
 * 自己 new `ComposeView` 再 `setContent`，在没有宿主 lifecycle 时会直接抛异常。
 *
 * **不要加"只登记一次"的保护**：作用域每次重组都会重新执行，平台按 id 覆盖旧面板。
 */
fun AttachmentPanelBuilder.registerTabletAttachmentProbe() {
    AttachmentPanel(
        TABLET_PROBE_KEY,
        IntSize(TABLET_PROBE_WIDTH_DP, TABLET_PROBE_HEIGHT_DP),
        AttachmentPanelComponent.Alignment.CENTER,
    ) {
        TabletProbeContent()
    }
    Log.i(
        TAG_TABLET_PROBE,
        "TABLET-PROBE: attachment registered key=$TABLET_PROBE_KEY " +
            "size=${TABLET_PROBE_WIDTH_DP}x${TABLET_PROBE_HEIGHT_DP}dp",
    )
}

/**
 * 把面板实体挂到一个能渲染的模型实体下，再把模型实体加进场景。
 *
 * 宿主用 R1 探针面板（已验证能渲染）：这样"面板没显示"只可能是面板本身的问题，
 * 不会和"宿主模型没渲染"混在一起。
 *
 * @param content `initial` 给的内容容器，负责把实体加进场景
 * @param entity `SpatialViewAttachments.entity(id)` 取回的面板实体；为空说明 id 没对上
 * @param hostPanels R1 已建好的宿主面板。**不要在这里再调一次 `addPortalShapeProbes()`**：
 *   那会在同一位置再建一组面板（实测：叠出两块同形状面板，视觉上像"两个白屏"）
 * @return 是否成功绑定
 */
fun attachTabletAttachmentProbe(
    content: SpatialViewContent,
    entity: Entity?,
    hostPanels: List<ModelEntity>,
): Boolean {
    if (entity == null) {
        Log.w(TAG_TABLET_PROBE, "TABLET-PROBE: entity 为空，附件面板没有绑到实体（id 或调用时序不对）")
        return false
    }
    // 面板实体自身的位姿是相对宿主的；归零即贴在宿主面板中心
    entity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0f))
    val host: ModelEntity = hostPanels.firstOrNull() ?: run {
        Log.w(TAG_TABLET_PROBE, "TABLET-PROBE: 宿主面板创建失败，无法验证挂载")
        return false
    }
    host.addChild(entity)
    content.addEntity(host)
    Log.i(
        TAG_TABLET_PROBE,
        "TABLET-PROBE: bound panel to host panelComponents=${describeComponents(entity)} " +
            "hostComponents=${describeComponents(host)}",
    )
    return true
}

/** 把实体的组件类名连成一串，用于日志判读。 */
private fun describeComponents(entity: Entity): String =
    entity.components.joinToString(prefix = "[", postfix = "]") { it.javaClass.simpleName }

/**
 * 探针面板的 Compose 内容：一整块青绿底 + 一行黑字。
 *
 * 底色负责"有没有画出来"，文字负责"排版有没有生效"。
 */
@Composable
private fun TabletProbeContent() {
    Box(modifier = Modifier.fillMaxSize().background(TABLET_PROBE_COLOR)) {
        BasicText(
            text = "PORTHOLE TABLET · R2",
            style = TextStyle(color = Color.Black),
            modifier = Modifier.align(Alignment.Center),
        )
    }
}
