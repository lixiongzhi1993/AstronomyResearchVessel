package com.spacetraveler.platform

import android.util.Log
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3

/**
 * 给一块自绘 UI 面挂上**平台能命中的体积**（碰撞体 + 可交互组件）。
 *
 * ## 为什么缺这两个组件就等于"这块 UI 不存在"
 *
 * 平台的眼追、捏合、指尖戳、手柄射线，走的都是同一条空间输入管线：
 * 先做一次**带 3D 命中的选择**，再把手势投给被选中的实体
 * （KB `pico-spatial-runtime/06-interaction-and-gestures.md` §4.1）。
 * 没有 `CollisionComponent` 就没有可命中的体积；没有 `InteractableComponent`
 * 就算撞上了平台也不认。两者缺一，`SpatialPointerInfo.targetedEntity` /
 * `SpatialTapValue.targetEntity` 恒为 `null`，`SpatialTapValue.position` 也给不出落点。
 *
 * 本项目此前所有自绘 HUD（四屏、出舱弹窗、沉浸控制条）都只有 `ModelComponent`，
 * 所以**平台的眼追 + 捏合永远选不中它们**，只能靠"自建射线 + 26 关节分类"。
 * 2026-12-07 真机实测：系统侧连续打出 `right touch down pinch = 1`，
 * 应用侧 `MEDIA-IMMERSIVE: 捏合 → 一次点击` 一次都没有 —— 断点就在这里。
 *
 * ## 尺寸口径（容易错的地方）
 *
 * 碰撞盒按网格局部尺寸创建，平台随后会应用实体变换。
 * 单位四边形传 1 × 1，望远镜支架屏这样的米制网格传未缩放的实际宽高。
 *
 * 厚度给 [DEFAULT_THICKNESS_HALF_M]：太薄时平台射线从正面擦过会打空，
 * 太厚则会挡住同一方向后面的东西（本项目 HUD 一簇都在 0.5–1.4 m 内）。
 *
 * @param label 实体名 / 日志用；命中与可见性排查时靠它认出是哪块面
 * @param localWidth 网格本地宽度，单位片保持 1，米制网格传实际宽度
 * @param localHeight 网格本地高度，约定同 localWidth
 * @param thicknessHalfM 厚度**半值**（米，局部坐标）
 * @return `true` = 两个组件都挂上了；`false` = 平台拒绝（已记日志，UI 仍会画出来，只是点不中）
 */
fun Entity.attachInteractableSurface(
    label: String,
    thicknessHalfM: Float = DEFAULT_THICKNESS_HALF_M,
    localWidth: Float = 1f,
    localHeight: Float = 1f,
): Boolean {
    val shape =
        runCatching { ShapeResource.createBox(Vector3(localWidth / 2, localHeight / 2, thicknessHalfM.coerceAtLeast(1e-4f))) }
            .onFailure { Log.w(TAG_PLATFORM, "INTERACT: 碰撞盒创建失败（$label）-> ${it.message}") }
            .getOrNull() ?: return false
    return runCatching {
            components.set(
                CollisionComponent(
                    collisionShape = listOf(shape),
                    physicsMaterial = PhysicsMaterialResource(),
                ),
            )
            components.set(InteractableComponent())
            Log.i(
                TAG_PLATFORM,
                "INTERACT: 已挂可命中体积 $label（碰撞 + 可交互，眼追/捏合可选）",
            )
            true
        }
        .onFailure { Log.w(TAG_PLATFORM, "INTERACT: 可命中体积挂载失败（$label）-> ${it.message}") }
        .getOrDefault(false)
}

/**
 * 收起 / 展开时切换"能不能被平台选中"。
 *
 * ## 为什么必须跟着可见性一起切
 *
 * 隐藏一个实体只是把 `ModelComponent.isVisible` 写成 `false`，**碰撞体仍在**。
 * 隐藏的面板会继续吃掉眼追落点与捏合点击，表现为"看着画面中心，点击却被一块
 * 看不见的面板拿走"（本项目 HUD 四屏收起后仍在视野里，这个坑一定会踩到）。
 *
 * @param interactive `true` = 可以被眼追 / 捏合选中
 * @param label 日志用
 * @param thicknessHalfM 与 [attachInteractableSurface] 同一口径
 */
fun Entity.setSurfaceInteractive(
    interactive: Boolean,
    label: String,
    thicknessHalfM: Float = DEFAULT_THICKNESS_HALF_M,
    localWidth: Float = 1f,
    localHeight: Float = 1f,
) {
    if (!interactive) {
        runCatching {
            components.remove(CollisionComponent::class.java)
            components.remove(InteractableComponent::class.java)
        }.onFailure { Log.w(TAG_PLATFORM, "INTERACT: 撤销可命中体积失败（$label）-> ${it.message}") }
        return
    }
    // 两个组件都在就不重复建（每帧调也安全）
    val hasCollision = runCatching { components.has(CollisionComponent::class.java) }.getOrDefault(false)
    val hasInteractable = runCatching { components.has(InteractableComponent::class.java) }.getOrDefault(false)
    if (hasCollision && hasInteractable) return
    attachInteractableSurface(label, thicknessHalfM, localWidth, localHeight)
}

/**
 * 默认厚度半值（米，局部坐标）。
 *
 * 2 cm：单位四边形缩放 1 时厚度 4 cm，够平台射线稳定命中；
 * 又远小于本项目 HUD 面之间的最近间距（出舱弹窗 0.90 m、四屏 1.0–1.2 m、
 * 控制条 1.4 m），不会出现"打前面选中后面"。
 */
const val DEFAULT_THICKNESS_HALF_M: Float = 0.02f

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次看全）。 */
private const val TAG_PLATFORM = "SpaceTraveler"
