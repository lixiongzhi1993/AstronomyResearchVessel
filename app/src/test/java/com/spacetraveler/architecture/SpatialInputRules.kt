package com.spacetraveler.architecture

import com.spacetraveler.interaction.InteractiveSurfaceCatalog
import com.spacetraveler.interaction.SurfaceStatus
import java.io.File

/**
 * **标准空间输入的准入闸**（2026-12-07 建立）。
 *
 * ## 为什么要有它
 *
 * 用户 2026-12-07：「凡是我们自己做的 UI 界面，眼追和手势操作都不太适配……
 * 每当新增 hud 或者 UI 界面时必须接入标准手势控制」。
 *
 * 这句话只写在文档里一定会烂：新增一块自绘 UI 时，最省事的写法就是建一块
 * 只挂 `ModelComponent` 的贴图四边形 —— 它画得出来、看得见、截图也"对"，
 * 唯一的问题是**平台根本不认为它存在**（没有碰撞体 / 可交互组件就选不中），
 * 于是眼追和捏合永远打不到它，只能退回本项目自建的射线 + 关节分类。
 * 2026-12-07 真机实测就是这个形态：系统侧连续 `pinch = 1`，应用侧一次都没收到。
 *
 * 所以判据必须能自动判，而且**两个方向都要红**（与 [HostBudgetRules] 同一套棘轮思想）：
 *
 * | 情况 | 判据 |
 * | --- | --- |
 * | 已接好的面被改回自绘 | `MIGRATED` 目录里找不到 `attachInteractableSurface(` / `SpatialSurface` |
 * | 接了还在欠账表里 | `PENDING` **本文件**里同时出现组件挂载、`SpatialSurface` 与自己的 `surfaceId` |
 * | 欠账越积越多 | `PENDING` 条目数超过 [InteractiveSurfaceCatalog.PENDING_MAX] |
 * | 手搓组件绕过统一入口 | `MIGRATED` 目录里直接出现 `CollisionComponent(` |
 * | 平台面板被改成自绘 | `SYSTEM_PANEL` 目录里找不到 `AttachmentPanel(` |
 * | 欠账没有可搜索标记 | `PENDING` 目录里找不到 `TODO(交互标准)` |
 *
 * ## 为什么 MIGRATED 按目录、PENDING 按文件
 *
 * 一块面常常是"Rig 管状态 + Entity 管实体"两个文件（控制条就是），锁死单个文件名会
 * 逼着人把组件挂到错误的一层 —— 所以**已迁移**按目录扫（够严，又不会因为拆文件假红）。
 * 反过来"还在欠账表里"必须按**这块面自己的文件**判：`hud/adapter` 里切换按钮已迁移、
 * 四屏面板还欠着，目录粒度会把后者判成"已接"（2026-12-07 实际踩到一次假红）。
 *
 * 只读文本、不编译，`:app:testDebugUnitTest` 里毫秒级跑完。
 */
object SpatialInputRules {

    /** 判定用到的文本标记（改这些词等于改判据，改之前先想清楚）。 */
    private val MARKER_INTERACTABLE = listOf("attachInteractableSurface(", "setSurfaceInteractive(")

    /** 自绘面必须实现的接口名（实现它就必然有 `surfaceId`，才能进路由）。 */
    private const val MARKER_SURFACE = "SpatialSurface"

    /** 欠账标记：每个 `PENDING` 目录里必须能 grep 到，方便评审时一眼看见。 */
    private const val MARKER_TODO = "TODO(交互标准)"

    /** 平台面板的判定标记。 */
    private const val MARKER_SYSTEM_PANEL = "AttachmentPanel("

    /** 手搓组件的判定标记（`MIGRATED` 目录里不许出现）。 */
    private const val MARKER_RAW_COLLISION = "CollisionComponent("

    /** 这段文本里有没有"挂可命中体积"的痕迹（两个统一入口都算）。 */
    private fun hasInteractableMarker(text: String): Boolean =
        MARKER_INTERACTABLE.any { text.contains(it) }

    /**
     * 扫一遍源码，返回所有违规（空 = 通过）。
     *
     * @param sourceRoot `app/src/main/java/com/spacetraveler`
     */
    fun violations(sourceRoot: File): List<String> {
        val problems = mutableListOf<String>()
        val entries = InteractiveSurfaceCatalog.entries

        // 目录内容缓存：同一目录的多条登记只读一次
        val dirText = mutableMapOf<String, String?>()
        fun textOf(file: String): String? =
            dirText.getOrPut(file.substringBeforeLast('/')) {
                val dir = File(sourceRoot, file.substringBeforeLast('/'))
                if (!dir.isDirectory) {
                    null
                } else {
                    dir.listFiles { f -> f.isFile && f.name.endsWith(".kt") }
                        ?.sortedBy { it.name }
                        ?.joinToString("\n") { it.readText() }
                }
            }

        // 单文件内容缓存：`PENDING` 的"已经接了没有"必须按**这块面自己的文件**判，
        // 不能按目录（`hud/adapter` 里切换按钮已迁移、四屏面板还欠着，目录粒度会假红）
        val fileText = mutableMapOf<String, String?>()
        fun ownTextOf(file: String): String? =
            fileText.getOrPut(file) { File(sourceRoot, file).takeIf { it.isFile }?.readText() }

        val duplicateIds = entries.groupBy { it.surfaceId }.filterValues { it.size > 1 }.keys
        duplicateIds.forEach { problems += "surfaceId 重复登记：「$it」（路由只能有一个同 id 的面）" }

        entries.forEach { entry ->
            val text = textOf(entry.ownerFile)
            if (text == null) {
                problems +=
                    "登记的文件不存在：${entry.ownerFile}（${entry.label}）—— " +
                        "改名 / 删除请同步 InteractiveSurfaceCatalog.entries"
                return@forEach
            }
            when (entry.status) {
                SurfaceStatus.MIGRATED -> {
                    if (!hasInteractableMarker(text)) {
                        problems +=
                            "${entry.label}：${entry.ownerFile} 所在目录没有挂可命中体积的入口" +
                                "（`${MARKER_INTERACTABLE.joinToString("` / `")}`）—— " +
                                "没挂碰撞体的自绘面在平台看来不存在，眼追 / 捏合永远选不中它"
                    }
                    if (!text.contains(MARKER_SURFACE)) {
                        problems +=
                            "${entry.label}：${entry.ownerFile} 所在目录没有实现 `$MARKER_SURFACE` —— " +
                                "面必须能被 SpatialClickRouter 按 id 认领"
                    }
                    if (text.contains(MARKER_RAW_COLLISION)) {
                        problems +=
                            "${entry.label}：${entry.ownerFile} 所在目录直接用了 `$MARKER_RAW_COLLISION` —— " +
                                "请走 platform/InteractableSurface.kt 的统一入口（含可见性联动与日志）"
                    }
                }

                SurfaceStatus.PENDING -> {
                    // 用**本文件**判（不是目录）：同目录另一块面可能已经迁移，
                    // 那是好事，不该把还欠着的那块一起判成"已接"
                    val own = ownTextOf(entry.ownerFile)
                    val wired =
                        own != null &&
                            hasInteractableMarker(own) &&
                            own.contains(MARKER_SURFACE) &&
                            own.contains("\"${entry.surfaceId}\"")
                    if (wired) {
                        problems +=
                            "${entry.label}：已经接了标准输入，却还挂在欠账表里 —— " +
                                "请把 InteractiveSurfaceCatalog 里这一行改成 MIGRATED，并把 PENDING_MAX 减一"
                    }
                    if (!text.contains(MARKER_TODO)) {
                        problems +=
                            "${entry.label}：${entry.ownerFile} 所在目录缺少 `$MARKER_TODO` 标记 —— " +
                                "欠账要能被 grep 到，否则下次评审看不见"
                    }
                }

                SurfaceStatus.SYSTEM_PANEL -> {
                    if (!text.contains(MARKER_SYSTEM_PANEL)) {
                        problems +=
                            "${entry.label}：${entry.ownerFile} 所在目录没有 `$MARKER_SYSTEM_PANEL` —— " +
                                "平台面板是「眼追 / 捏合免费」的前提；改成自绘就必须按 MIGRATED 那条走"
                    }
                    if (hasInteractableMarker(text)) {
                        problems +=
                            "${entry.label}：平台面板不需要自建可命中体积（会与系统那套重复）"
                    }
                }
            }
        }

        val pending = InteractiveSurfaceCatalog.withStatus(SurfaceStatus.PENDING).size
        if (pending > InteractiveSurfaceCatalog.PENDING_MAX) {
            problems +=
                "未接入标准空间输入的面板有 $pending 块，超过上限 ${InteractiveSurfaceCatalog.PENDING_MAX} —— " +
                    "新增可点面必须同时接入标准链路，不能只加欠账"
        }
        return problems
    }
}
