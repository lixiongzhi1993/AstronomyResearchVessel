package com.spacetraveler.architecture

import java.io.File

/**
 * **平台追踪数据的入点白名单**（2026-12-09 坐标空间审查的静态闸）。
 *
 * ## 为什么要有这条闸
 *
 * 审查 `docs/review/2026-12-09-coordinate-space-audit.md` 的根因只有一句：
 * 平台的追踪数据报在 **Stage** 坐标系，而实体写在 **内容空间**，两者差一个房间向量
 * `T`（真机 / 模拟器都实测 `|T| = 25.6 cm`）。缺陷不是"忘了写换算"，而是**新入点
 * 一个接一个出现时没人提醒"这里也要换算"** —— 审计一轮找出 15 处，靠人眼在
 * 两万行的宿主里找第 16 处是不现实的。
 *
 * 所以把"哪些文件还能直接摸到 Stage 数据"钉死成一张白名单：
 *
 * - 白名单里的都是**适配层**（把 SDK 类型转成本项目类型，不做判定）；
 * - 其余任何文件 `import com.pico.spatial.tracking.*` 都会被这条闸拦下；
 * - 新增入点必须先在白名单登记，登记这个动作本身就要求回答"它换算了吗、谁换算"。
 *
 * ## 名单里每一项的换算责任
 *
 * | 文件 | 给出什么 | 谁负责换算 |
 * | --- | --- | --- |
 * | `tablet/HmdPoseSource.kt` | 头姿（Stage） | `PortholeEditorHost.currentEyePositionM()` / `SurfaceStage.contentHeadPose()` / `MediaImmersivePage` |
 * | `hud/adapter/ControllerRaySource.kt` | 手柄射线（Stage） | `PortholeEditorHost.controllerRayOf()` → `stageToContentPointer` |
 * | `tablet/EyeRaySource.kt` | 眼球注视射线（Stage） | 同上（`controllerRayOf` 的降级分支） |
 * | `avatar/adapter/HandPoseSource.kt` | 手部关节（Stage） | `PortholeEditorHost.sampleCabinHand()` 逐关节换算 |
 * | `locomotion/adapter/ThumbstickInput.kt` | 摇杆轴（无量纲） | 不需要（不是位置） |
 * | `debug/ControllerProbe.kt` | 调试读数 | 不需要（只打日志） |
 *
 * 只读文本、不编译，毫秒级跑完。
 */
object StageSpaceRules {

    /**
     * 允许直接 import 平台追踪模块的文件（相对 `app/src/main/java/com/spacetraveler`）。
     *
     * `internal` 是为了让测试能验证"每个登记项都真的还在读追踪数据"（改名后闸会静默放宽）。
     */
    internal val TRACKING_ALLOWED_FILES: Set<String> =
        setOf(
            "avatar/adapter/HandPoseSource.kt",
            "debug/ControllerProbe.kt",
            "hud/adapter/ControllerRaySource.kt",
            "locomotion/adapter/ThumbstickInput.kt",
            "tablet/EyeRaySource.kt",
            "tablet/HmdPoseSource.kt",
        )

    /** 追踪模块的 import 前缀；命中它 = 这个文件能直接拿到 Stage 数据。 */
    private const val TRACKING_IMPORT_PREFIX = "import com.pico.spatial.tracking."

    /**
     * 扫一遍源码，返回所有违规（空 = 通过）。
     *
     * @param sourceRoot `app/src/main/java/com/spacetraveler`
     */
    fun violations(sourceRoot: File): List<String> {
        val problems = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val relative = file.relativeTo(sourceRoot).invariantSeparatorsPath
                if (!file.readText().contains(TRACKING_IMPORT_PREFIX)) return@forEach
                if (relative in TRACKING_ALLOWED_FILES) {
                    seen += relative
                    return@forEach
                }
                problems +=
                    "$relative 直接 import 了平台追踪模块 —— 它拿到的是 **Stage** 坐标，" +
                        "写进实体 / 与实体比较之前必须过 `StageToContentFrame`。" +
                        "确实该在这里读（适配层不做判定）时，把它登记进 `StageSpaceRules.TRACKING_ALLOWED_FILES`，" +
                        "并在注释里写清谁来换算（审查 2026-12-09 A/B/C 类）"
            }
        TRACKING_ALLOWED_FILES.forEach { expected ->
            if (expected !in seen) {
                problems +=
                    "白名单登记的文件没有出现追踪 import：$expected —— 改名 / 搬家后请同步 " +
                        "`StageSpaceRules`，否则这条闸会静默放宽"
            }
        }
        return problems
    }
}
