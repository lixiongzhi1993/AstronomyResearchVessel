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
     * 会**直接返回 Stage 坐标**的访问器（名字里带 `current` 的都是平台追踪出口）。
     *
     * 刻意只收射线 / 位姿这一族：`sample()` 与 `hmd.current()` 的消费形态差异太大
     * （有的同帧 `map`、有的在下一个表达式里换算），收进来只会逼出一长串豁免。
     * 这条闸的目标是"判定射线别漏换算"，不是把每个 provider 都管一遍。
     */
    internal val RAW_TRACKING_ACCESSORS: List<String> =
        listOf(
            "hudEyeRay.currentRay()",
            "hudEyeRay.currentGaze()",
            "hudControllerRay.currentRay()",
            "hudControllerRay.currentHandPoses()",
        )

    /**
     * 允许**原样**使用追踪访问器返回值的调用点（`文件|访问器` → 期望出现次数）。
     *
     * ## 为什么需要这一层（2026-12-10 恢复事故实测）
     *
     * [TRACKING_ALLOWED_FILES] 只拦"谁能 import 平台追踪模块"，拦不住下面这种：
     * 宿主本来就有 `stageFrame`，某处却直接把 `hudEyeRay.currentRay()` 交给判定。
     * 那个文件不在白名单违规里（它没 import tracking），但换算就是少了一次。
     * 恢复事故里 `advanceCabinEgress()` 的出舱弹窗射线正好这样丢过一次 ——
     * 编译通过、单测全绿、模拟器 `|Δ|=0` 也看不出来，是**逐方法字节码比对**才发现的。
     *
     * 所以这里钉死"哪些调用点可以原样用"，并**记账次数**：
     * 新增一处原样使用 → 次数超了 → 测试红；删掉一处没下调 → 也红。
     *
     * ## 当前登记项的理由
     *
     * | 文件 | 访问器 | 次数 | 为什么可以原样 |
     * | --- | --- | --- | --- |
     * | `tablet/PortholeEditorHost.kt` | `hudControllerRay.currentHandPoses()` | 3 | ① `contentControllerPoses()` 拿完**紧接着**逐位姿换算（同一函数内）；② 沉浸星图、③ 星图桌手势只用**相对量**（`now − before` 的位移与双手间距），常量平移会抵消 |
     *
     * 其余文件的同类调用都在**同一行**里过 `toContent*`（如 `SurfaceStage` / `MediaImmersivePage`），
     * 不需要登记。
     */
    internal val RAW_ACCESSOR_ALLOWED: Map<String, Int> =
        mapOf("tablet/PortholeEditorHost.kt|hudControllerRay.currentHandPoses()" to 3)

    /** 出现在同一行即视为"已经换算过"。 */
    private const val CONVERSION_MARKER = "toContent"

    /**
     * 扫一遍源码，返回"原样使用了追踪访问器值"的违规（空 = 通过）。
     *
     * 判据：某行出现 [RAW_TRACKING_ACCESSORS] 之一，且**同一行没有** `toContent`；
     * 这种行按 `文件|访问器` 计数，超过 [RAW_ACCESSOR_ALLOWED] 登记的次数就报违规。
     *
     * @param sourceRoot `app/src/main/java/com/spacetraveler`
     */
    fun rawAccessorViolations(sourceRoot: File): List<String> {
        val counts = mutableMapOf<String, MutableList<String>>()
        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val relative = file.relativeTo(sourceRoot).invariantSeparatorsPath
                file.readLines().forEachIndexed { index, line ->
                    // 注释 / KDoc 里出现的名字不算调用点（说明文字经常引用这些 API）
                    val trimmed = line.trim()
                    if (trimmed.startsWith("*") || trimmed.startsWith("//") || trimmed.startsWith("/*")) {
                        return@forEachIndexed
                    }
                    if (line.contains(CONVERSION_MARKER)) return@forEachIndexed
                    RAW_TRACKING_ACCESSORS.forEach { accessor ->
                        if (!line.contains(accessor)) return@forEach
                        counts.getOrPut("$relative|$accessor") { mutableListOf() }
                            .add("${relative}:${index + 1}")
                    }
                }
            }
        val problems = mutableListOf<String>()
        counts.forEach { (key, sites) ->
            val allowed = RAW_ACCESSOR_ALLOWED[key] ?: 0
            if (sites.size > allowed) {
                problems +=
                    "$key 有 ${sites.size} 处原样使用（登记 $allowed 处）：${sites.joinToString(", ")} —— " +
                        "这些位置拿到的是 **Stage** 坐标，与 content 实体比较前必须过 " +
                        "`stageFrame.toContent*(…)`；确实只用相对量 / 紧接着换算的，" +
                        "登记进 `StageSpaceRules.RAW_ACCESSOR_ALLOWED` 并写清理由与次数"
            }
        }
        // 反向：登记了却没那么用，说明代码换了写法或登记过期 —— 不检查的话闸会静默放宽。
        // 只对**真实存在**的文件做反向检查：临时目录里的用例只验"能不能拦"，
        // 不该因为别的文件不在那个目录里而失败。
        RAW_ACCESSOR_ALLOWED.forEach { (key, allowed) ->
            val filePath = key.substringBefore('|')
            if (!File(sourceRoot, filePath).exists()) return@forEach
            val actual = counts[key]?.size ?: 0
            if (actual < allowed) {
                problems +=
                    "$key 登记了 $allowed 处原样使用，实际只有 $actual 处 —— " +
                        "换算到了就请下调 `StageSpaceRules.RAW_ACCESSOR_ALLOWED`，" +
                        "否则这条闸会静默放宽"
            }
        }
        return problems
    }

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
