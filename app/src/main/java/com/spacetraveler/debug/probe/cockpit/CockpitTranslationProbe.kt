package com.spacetraveler.debug.probe.cockpit

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay

/**
 * S1 门控探针：**普通 glTF 节点（`skins = 0`）写 `setPosition` 能不能出画**。
 *
 * ## 为什么这一条必须先验
 *
 * 速度推杆的整套方案压在它上面：滑架是 `ThrottleSlide` 节点沿本地 Z 的平移
 * （`z = +0.035 − 0.070 × 杆位`）。望远镜只验过**旋转**（KB §7.5.1），
 * 平移是否同样生效在本次探针之前**完全未知**。失败 ⇒ 走模型动作文档 §9 方案 A
 * （把移动件拆成独立 GLB + 挂自建实体），那是另一套装配，不能先做抓握再回来改。
 *
 * ## 判据：同机位时间 A/B
 *
 * | 阶段 | 时长 | 滑架 z |
 * | --- | --- | --- |
 * | REST | 前 [REST_HOLD_MS] ms | `0`（资产静止位，杆位 0.5 = 零速） |
 * | FORWARD | 之后一直是 | `−0.035`（推到最前 = 越界档） |
 *
 * 同机位截两帧：**滑架 / 立柱 / 握把 / 横梁区变化，未被滑架遮挡的底板区 0 变化**。
 * 只验"某处有变化"不够 —— 底板也变说明写位置把整件挪走了，那正是"写平移会出画但语义错"。
 *
 * ## 为什么只放一台、相机不动
 *
 * 两台并排看形状差异没法归因（位置不同、透视不同）。整机摆在眼位正前方 0.9 m，
 * 0.20 m 宽的推杆在 0.9 m 处张角约 12°，足够分辨 35 mm 的行程。
 *
 * @param content 场景内容容器（`initial` 里传入）
 * @param eyeWorldM 眼位（Stage 坐标，米）
 */
@OptIn(ExperimentalSpatialApi::class)
suspend fun runCockpitTranslationProbe(content: SpatialViewContent, eyeWorldM: Vector3) {
    Log.i(TAG, "S1 门控：眼位=(${eyeWorldM.x}, ${eyeWorldM.y}, ${eyeWorldM.z})")

    val model =
        runCatching { Entity.loadSuspend(THROTTLE_ASSET) }
            .onFailure { Log.w(TAG, "S1 门控：推杆加载失败 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
    if (model == null) {
        Log.w(TAG, "S1 门控：探针无法进行（推杆没加载出来）")
        return
    }
    model.setName("CockpitThrottleProbeRig")

    // 摆在眼位正前方、底座贴地：相机不动，整机在视野中央。
    val root = Entity().apply { setName("CockpitThrottleProbeRoot") }
    root.addChild(model)
    runCatching {
        root.components[TransformComponent::class.java]
            ?.setPosition(Vector3(eyeWorldM.x, 0f, eyeWorldM.z - DISTANCE_M))
    }.onFailure { Log.w(TAG, "S1 门控：摆放失败 -> ${it.message}") }
    content.addEntity(root)

    logTree(model, "rest")

    val slide = runCatching { model.findEntity(SLIDE_NODE) }.getOrNull()
    val transform = slide?.components[TransformComponent::class.java]
    if (slide == null || transform == null) {
        Log.w(TAG, "S1 门控：找不到 $SLIDE_NODE（或它没有 TransformComponent），本次 A/B 不成立")
        return
    }

    // ---------- REST 段：不碰滑架 ----------
    Log.i(TAG, "S1 门控：REST 段开始（${REST_HOLD_MS} ms，滑架 z=0）")
    delay(REST_HOLD_MS)

    // ---------- 循环 A/B ----------
    // 一次写完就停的话，截图必须在 25 s 那个窗口里恰好拍到 REST —— 实测会错过。
    // 改成 REST / FORWARD 每段 [PHASE_HOLD_MS] ms 来回切，截图只要落在任意一段内即可配对。
    repeat(A_B_CYCLES) { cycle ->
        val wrote =
            runCatching { transform.setPosition(Vector3(0f, 0f, FORWARD_Z_M)); true }
                .onFailure { Log.w(TAG, "S1 门控：写平移失败 -> ${it.message}") }
                .getOrDefault(false)
        val readBack = runCatching { transform.position }.getOrNull()
        Log.i(
            TAG,
            "S1 门控：FORWARD#$cycle 写入 z=$FORWARD_Z_M 成功=$wrote " +
                "回读=(${readBack?.x}, ${readBack?.y}, ${readBack?.z})",
        )
        if (!wrote) {
            Log.w(TAG, "S1 门控：平移没写上，本次 A/B 不成立")
            return
        }
        delay(PHASE_HOLD_MS)

        runCatching { transform.setPosition(Vector3(0f, 0f, 0f)) }
        val restReadBack = runCatching { transform.position }.getOrNull()
        Log.i(
            TAG,
            "S1 门控：REST#$cycle 回读=(${restReadBack?.x}, ${restReadBack?.y}, ${restReadBack?.z})",
        )
        delay(PHASE_HOLD_MS)
    }
    Log.i(TAG, "S1 门控：A/B 循环结束（$A_B_CYCLES 轮）—— " + "判据：滑架区变化 + 未被遮挡的底板区 0 变化")
}

/** 把整棵子树的节点名 / 局部位置 / 子节点数打进日志（核对层级用）。 */
private fun logTree(root: Entity, tag: String) {
    val stack = ArrayDeque<Pair<Entity, Int>>()
    stack.addLast(root to 0)
    var visited = 0
    while (stack.isNotEmpty() && visited < TREE_LOG_LIMIT) {
        val (entity, depth) = stack.removeLast()
        visited += 1
        val transform = entity.components[TransformComponent::class.java]
        val position = transform?.position
        val children = runCatching { entity.getChildrenCount() }.getOrDefault(0)
        Log.i(
            TAG,
            "S1 树[$tag] ${"  ".repeat(depth)}${entity.getName()} " +
                "pos=(${position?.x}, ${position?.y}, ${position?.z}) children=$children",
        )
        if (children > 0) {
            runCatching { entity.getChildren() }.getOrNull()?.forEach { child ->
                stack.addLast(child to depth + 1)
            }
        }
    }
    if (visited >= TREE_LOG_LIMIT) Log.w(TAG, "S1 树[$tag] 到上限 $TREE_LOG_LIMIT 个节点，已截断")
}

/** S1 门控探针总开关。取证完改回 `false`，不要留在产品构建里。 */
const val COCKPIT_TRANSLATION_PROBE_ATTACHED: Boolean = false

private const val TAG = "ST-COCKPIT-S1"

/** 推杆资产（`asset://` 根 = `app/src/main/assets/`）。 */
private const val THROTTLE_ASSET = "asset://cockpit/flight_throttle_v3.glb"

/** 平移关节节点名。 */
private const val SLIDE_NODE = "ThrottleSlide"

/** 离眼距离（米）：推杆 0.20 m 宽，0.9 m 外张角约 12°，行程 35 mm 可分辨。 */
private const val DISTANCE_M = 0.9f

/** REST 段时长（毫秒）：Stage 起来要 10 s 以上，留 25 s 才来得及在 REST 段内截图。 */
private const val REST_HOLD_MS = 25_000L

/** 每段时长（毫秒）：循环 A/B 的 REST / FORWARD 各占这么长。 */
private const val PHASE_HOLD_MS = 20_000L

/** 循环轮数：每轮 2 × [PHASE_HOLD_MS]，6 轮 ≈ 4 分钟，足够在任意时刻截到两段。 */
private const val A_B_CYCLES = 6

/** FORWARD 段滑架 z（米）：满行程前端，对应杆位 1.0（越界档）。 */
private const val FORWARD_Z_M = -0.035f

/** 树遍历日志上限：推杆 3 个节点，给 16 足够，超了说明层级比预期深。 */
private const val TREE_LOG_LIMIT = 16
