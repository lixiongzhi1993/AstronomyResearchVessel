package com.spacetraveler.debug.probe.surface

import android.util.Log
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 行星表面着色器的**真机编译阶梯**：逐档加载一份 Prewarm 材质，只量"编译 + 管线落地"的耗时。
 *
 * ## 它回答的唯一问题
 *
 * ~40 s 的编译时间**到底花在文件里的哪一部分**。这个问题必须由真机回答：
 * 同一份 GLSL 在桌面 Mesa / 模拟器上是秒级，在 Adreno 840 + `libllvm-qgl.so` 上是分钟级。
 *
 * 已经测出的点（BUG-0343，`docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md`）：
 *
 * | 形态 | 实测编译 |
 * | --- | --- |
 * | 常量色（P0 探针） | 78 ms |
 * | `planetSurfaceLite.glsl`（45 个 `uvec2` 算子） | 40 639 ms |
 * | 32 位哈希、每段 3 层（27 层） | 37 430 ms |
 * | 32 位哈希、九段原样（36 层） | 41 165 ms |
 * | 64 位 + `umulExtended` | ≥ 7 min 挂死（已判定不可用，不进阶梯） |
 *
 * 「换掉 64 位只省 10%」这条结论推翻了口径假设，于是问题变成：**是不是整份文件都被编译，
 * 与调用了什么无关？** 阶梯补两档回答它：
 *
 * | 档 | 材质 | 内容 | 想回答 |
 * | --- | --- | --- | --- |
 * | `L0-skeleton` | `LadderSkeleton` | 种子算完就 `return vec3(0.5)`，其余函数全部留着不调 | 花了 40 s 的**是不是"函数体存在"** |
 * | `L1-height-only` | `LadderHeight` | 只调九段高度场 `psHeightM` | 高度场这一块单独值多少 |
 * | `L2-lf-only` | `LadderLf` | 只调一次 `psLfMeters`（五类地貌） | 地貌公式贵不贵 |
 * | `L3-dem-normal` | `LadderDemNorm` | 只调 `psDemNormalAt` | DEM 法线 |
 * | `L4-normal-fn` | `LadderNorm` | 只调 `psNormalAt`（内部 4× 高度 + 4× 地貌） | **决定性**：4 份内联是不是那 34 s |
 * | `L5-normal` | `LadderNormal` | 高度 + 法线就早退 | 与 L4 对齐（含 DEM 分支与两者共存） |
 * | `L6-albedo` | `LadderAlbedo` | 再加 `psBiome` + 反照率 | 底色 |
 * | `L7-terrain` | `LadderTerrain` | 地形链走完（到受光为止） | 着色 |
 * | `L8-haze-only` | `LadderHaze` | 只调 `psLimbHaze` / `psApplyLimbHaze` | 临边大气 |
 * | `L9-clouds-only` | `LadderClouds` | 只调 `psApplyCloudDecks` | 体积云 |
 * | `L10-no-cloud` | `LadderNoCloud` | 全量减云（水面分支也走完） | 云之外的全部 |
 * | `L11-32bit-thin` | `Ladder32Thin` | 32 位混洗、每段 3 层（27 层） | 层数的影响 |
 * | `L12-32bit-full` | `Ladder32Full` | 32 位混洗、九段原样（36 层） | 产品规模的上限 |
 *
 * ## 一档冷、一档热（2026-12-10 实测，必须知道）
 *
 * 同一份 GLSL 第二次加载只要 17–38 ms：Adreno 把编译结果按**着色器内容**缓存，
 * 连重装 APK 都不失效。所以阶梯里的读数只对**本档第一次**可信，
 * 想重测必须改 GLSL（哪怕加一行注释之外的无用常量），否则量到的是缓存命中。
 *
 * ## 三条纪律（都来自已经踩过的坑）
 *
 * 1. **只在后台线程跑**。主线程调用会让输入派发超时（`Input dispatching timed out`），
 *    后台线程虽然不会卡主线程，但编译本身会冻住渲染线程 —— 所以本轮必须在
 *    "没有人戴着头显操作、也没有帧压力"的时候跑，且**从便宜到贵**排列，
 *    真挂了能从日志一眼看出停在哪一档。
 * 2. **每档之间停 1.5 s**。编译产物落在平台侧缓存里，连续调用会让后一档的读数
 *    混进前一档的缓存命中，1.5 s 是让渲染线程把上一次的管线提交做完。
 * 3. **加载完立刻丢掉引用**。本探针只要"编译发生过了"这个事实与耗时，
 *    不建实体、不进场景 —— 建成实体反而会把 GPU 推向出图阶段，读数不再是编译时间。
 *
 * ## 它不是产品路径
 *
 * `surface ladder` 是调试指令；四份阶梯材质与产品材质**不同源**
 * （32 位版的哈希与 CPU `ValueNoise3.hash` 不等价），只能用于实测，
 * 生成脚本见 `tools/asset/make-shader-ladder.py`。
 *
 * 阶梯材质装在**只进 debug 的** `ladder-asset.bundle`（2026-12-10 从产品包拆出，
 * 见 BUG-0345）：14 份 20 万行图会让产品包从 1.8 MB 涨到 6.6 MB。所以 release 包里
 * 没有这个 bundle，本指令在 release 上只会回「没有资产包」。
 */
object ShaderCompileLadder {

    /** 日志标签：与全项目一致，`adb logcat -s SpaceTraveler` 一次筛出。 */
    private const val TAG = "SpaceTraveler"

    /** 日志前缀：与 `SURFACE-GPU` / `TERRAIN-CHUNK-SHADER` 区分，方便 `grep SHADER-LADDER`。 */
    private const val LOG_PREFIX = "SHADER-LADDER"

    /** 随 APK 打包的**阶梯**资产包（`ladder-asset` 模块产出，只进 debug 构建）。 */
    private const val BUNDLE_URL = "asset://ladder-asset.bundle"

    /** 两档之间的冷却（毫秒）：见类注释第 2 条纪律。 */
    private const val COOLDOWN_MILLIS = 1_500L

    /**
     * 一档阶梯。
     *
     * @param label 日志里的短名（`L1-32bit-thin` 这种，方便一眼对上文档里的表）
     * @param path bundle 内材质全路径（叶子名不行，必须从场景名开始，KB 06 §4.0.3）
     */
    private data class Step(val label: String, val path: String)

    /**
     * 阶梯序列：**从便宜到贵**。
     *
     * 顺序是有意的：如果某一档把运行时干掉，日志里最后一条 `start` 就是肇事者。
     * `L0-skeleton` 排第一：它是唯一"若也慢就说明整份文件都被编译"的一档。
     * `umulExtended` 那一档**不进序列** —— 它已实测挂死 ≥ 7 min（真机已验证），
     * 留在序列里只会让每次阶梯都白等 7 分钟，且必然要强杀进程才能收场。
     */
    private val STEPS =
        listOf(
            Step("L0-skeleton", "CompileLadderScene/Root/LadderSkeleton/LadderSkeletonMaterial"),
            Step("L1-height-only", "CompileLadderScene/Root/LadderHeight/LadderHeightMaterial"),
            Step("L2-lf-only", "CompileLadderScene/Root/LadderLf/LadderLfMaterial"),
            Step("L3-dem-normal", "CompileLadderScene/Root/LadderDemNorm/LadderDemNormMaterial"),
            Step("L4-normal-fn", "CompileLadderScene/Root/LadderNorm/LadderNormMaterial"),
            Step("L5-normal", "CompileLadderScene/Root/LadderNormal/LadderNormalMaterial"),
            Step("L6-albedo", "CompileLadderScene/Root/LadderAlbedo/LadderAlbedoMaterial"),
            Step("L7-terrain", "CompileLadderScene/Root/LadderTerrain/LadderTerrainMaterial"),
            Step("L8-haze-only", "CompileLadderScene/Root/LadderHaze/LadderHazeMaterial"),
            Step("L9-clouds-only", "CompileLadderScene/Root/LadderClouds/LadderCloudsMaterial"),
            Step("L10-no-cloud", "CompileLadderScene/Root/LadderNoCloud/LadderNoCloudMaterial"),
            Step("L11-32bit-thin", "CompileLadderScene/Root/Ladder32Thin/Ladder32ThinMaterial"),
            Step("L12-32bit-full", "CompileLadderScene/Root/Ladder32Full/Ladder32FullMaterial"),
        )

    /** 是否有一轮正在跑：重复触发会让两份编译争同一块驱动内存，读数与结论都不可信。 */
    private val running = AtomicBoolean(false)

    /**
     * 跑一轮阶梯（异步，立即返回）。
     *
     * @return 一行回执：要么"已开始"，要么"已有一轮在跑"。耗时结果只出现在日志里，
     *   因为整轮可能持续十几秒到几十秒，同步等会把调用方（调试指令）卡住。
     */
    fun run(): String {
        if (!running.compareAndSet(false, true)) {
            return "$LOG_PREFIX: 已有一轮在跑，等它出 summary"
        }
        Thread({ runAll() }, "ST-ShaderCompileLadder").apply {
            isDaemon = true
            start()
        }
        return "$LOG_PREFIX: 已开始 ${STEPS.size} 档（每档之间停 ${COOLDOWN_MILLIS / 1000}s），" +
            "结果看日志 `$LOG_PREFIX:`"
    }

    /**
     * 顺序加载每一档并记录耗时。
     *
     * 全程在 [run] 起的那一条线程上；任何一档失败都**不中断**后面的档
     * （失败本身就是结论：说明这一形态在这台设备上不可用）。
     */
    private fun runAll() {
        try {
            val bundle =
                runCatching { AssetBundle.load(BUNDLE_URL) }
                    .onFailure {
                        Log.w(
                            TAG,
                            "$LOG_PREFIX: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}",
                        )
                    }
                    .getOrNull()
            if (bundle == null) {
                Log.w(TAG, "$LOG_PREFIX: 没有资产包，阶梯中止")
                return
            }

            Log.i(TAG, "$LOG_PREFIX: ===== 开始 ${STEPS.size} 档 =====")
            var previousMillis = -1L
            for (step in STEPS) {
                // 每档之前先报原生堆：编译器的 bad_alloc 是原生堆打满，
                // 有这一行才能分辨"这一档贵"与"上一档没释放"。
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "%s: start %s path=%s nativeHeap=%.1fMB",
                        LOG_PREFIX,
                        step.label,
                        step.path,
                        nativeHeapMegabytes(),
                    ),
                )
                val startedAtNanos = System.nanoTime()
                val loaded =
                    runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, step.path) }
                        .onFailure {
                            Log.w(
                                TAG,
                                "$LOG_PREFIX: ${step.label} 抛异常 -> " +
                                    "${it.javaClass.simpleName}: ${it.message}",
                            )
                        }
                        .getOrNull()
                val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
                previousMillis = millis
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "%s: done %s %s 用时=%dms nativeHeap=%.1fMB",
                        LOG_PREFIX,
                        step.label,
                        if (loaded != null) "成功" else "失败(材质为 null)",
                        millis,
                        nativeHeapMegabytes(),
                    ),
                )
                Thread.sleep(COOLDOWN_MILLIS)
            }
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "%s: ===== summary 最后一档 %dms（逐档耗时看上面每行 done）=====",
                    LOG_PREFIX,
                    previousMillis,
                ),
            )
        } catch (interrupted: InterruptedException) {
            // 线程被要求收工时不要吞掉中断标记；本探针不参与产品生命周期，记一行即可。
            Thread.currentThread().interrupt()
            Log.w(TAG, "$LOG_PREFIX: 被中断，阶梯未跑完")
        } finally {
            running.set(false)
        }
    }

    /**
     * 当前原生堆占用（MB）。
     *
     * 用 `Debug.getNativeHeapAllocatedSize()` 而不是 `Runtime.totalMemory()`：
     * 编译器爆的是 `bad_alloc`（原生），Java 堆读数在那时完全正常，看了会误判。
     */
    private fun nativeHeapMegabytes(): Double =
        android.os.Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0)
}
