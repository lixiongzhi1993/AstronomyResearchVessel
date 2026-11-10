package com.spacetraveler.predev.techprobe

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * 父项目（`SpaceTraveler`）的定位与**写入边界**。
 *
 * ## 为什么需要它
 *
 * 本子项目靠读取父项目源码与索引工作，但任何写错路径的产物（报告、缓存、临时脚本）
 * 都会污染父项目工作区。所有写操作必须先经过 [requireWritable]，把"越界"变成启动期异常，
 * 而不是事后的 `git status` 才发现。
 *
 * ## 定位规则（按顺序）
 *
 * 1. 系统属性 `predev.parent.root`（测试与手动指定用）；
 * 2. 当前工作目录的上一级 —— Gradle 的 `run` / `test` 工作目录都是本子项目根。
 *
 * 命中后再做**形状校验**：必须同时存在 `settings.gradle.kts` 与 `docs/index/symbols.json`。
 * 校验的作用是防止把"随便一个上级目录"当父项目（例如误从 `C:\` 运行）。
 */
object ParentRoot {

    /** 覆盖父项目根的系统属性名。 */
    const val PROPERTY_NAME = "predev.parent.root"

    /** 预研子项目目录名前缀。父项目内只有这些目录允许被本子项目写入。 */
    const val LOCAL_DIR_PREFIX = "pre_dev_"

    /** 父项目根的校验标志：这两个文件都在，才认为是 SpaceTraveler。 */
    private val REQUIRED_MARKERS = listOf("settings.gradle.kts", "docs/index/symbols.json")

    /**
     * 解析父项目根。
     *
     * @return 规范化后的绝对路径。
     * @throws IllegalStateException 上级目录不像父项目，或系统属性指向了不存在的位置。
     */
    fun resolve(): Path {
        val explicit = System.getProperty(PROPERTY_NAME)
        val candidate =
            if (explicit.isNullOrBlank()) {
                Paths.get("").toAbsolutePath().normalize().parent
                    ?: error("当前工作目录没有上级目录，无法推断父项目根；请设 -D$PROPERTY_NAME=<父项目根>")
            } else {
                Paths.get(explicit).toAbsolutePath().normalize()
            }
        val missing = REQUIRED_MARKERS.filterNot { Files.exists(candidate.resolve(it)) }
        check(missing.isEmpty()) {
            "父项目根 $candidate 缺少标志文件 $missing。" +
                "如果是从别处运行，请用 -D$PROPERTY_NAME=<SpaceTraveler 根> 指定。"
        }
        return candidate
    }

    /** 本子项目根：当前工作目录（Gradle 以子项目根为工作目录）。 */
    fun localProjectRoot(): Path = Paths.get("").toAbsolutePath().normalize()

    /**
     * 校验写入目标**不在父项目里**（除非在某个 `pre_dev_*` 目录内）。
     *
     * @param target 计划写入的路径（可以尚未创建）。
     * @return 规范化后的绝对路径，便于调用方直接使用。
     * @throws IllegalArgumentException 目标落在父项目的非子项目区域。
     */
    fun requireWritable(target: Path): Path {
        val parent = resolve()
        val absolute = target.toAbsolutePath().normalize()
        if (!absolute.startsWith(parent)) return absolute
        val firstSegment = parent.relativize(absolute).firstOrNull()?.toString().orEmpty()
        require(firstSegment.startsWith(LOCAL_DIR_PREFIX)) {
            "拒绝写入父项目文件：$absolute。子项目只能写 $LOCAL_DIR_PREFIX* 目录内的文件。"
        }
        return absolute
    }

    /** `out/` 目录（可重跑产物），不存在则创建。写入前经 [requireWritable] 校验。 */
    fun outDir(): Path {
        val dir = requireWritable(localProjectRoot().resolve("out"))
        Files.createDirectories(dir)
        return dir
    }
}
