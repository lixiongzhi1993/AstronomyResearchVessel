package com.spacetraveler.musicbox.adapter

import android.util.Log
import java.io.File

/**
 * 唱片贴图的**磁盘缓存**：反照率 PNG 与封面 JPEG 按配方键复用。
 *
 * ## 为什么需要它
 *
 * 一张 40 MB 音轨的唱片在模拟器上要 62.9 s，其中 62.1 s（98.8%）是
 * `BodyBake.bakeAlbedo` + PNG 编码（见 `docs/perf/2026-12-08-record-build-cost.md`）。
 * 而"同一颗天体重新生成一张唱片"（删掉重来、换曲序、失败重试）是完全相同的一张图。
 * 把编码后的字节落盘复用，第二次生成只剩读源 / 写盘 / 校验。
 *
 * ## 存的是"编码后的字节"，不是像素
 *
 * 命中时直接把 PNG / JPEG 字节嵌进唱片容器，**不解码**。所以缓存读盘成本是
 * 几 MB 的顺序读，而不是一次 Bitmap 解码。
 *
 * ## 失败一律降级
 *
 * 缓存目录不可写、文件读坏、rename 失败：都只打一行警告，然后**当场重新烘焙**。
 * 缓存是加速手段，不是正确性前提——它坏掉不能让"生成唱片"跟着坏掉。
 *
 * ## 淘汰
 *
 * 按文件修改时间保留最新的 [MAX_CACHED_FILES] 个。反照率约 1–2 MB / 张，
 * 32 个文件约 30–60 MB；唱片本身动辄几十 MB，这个量级不构成新的存储风险。
 *
 * @param rootDir 缓存根目录（由调用方给出，便于 JVM 单测传临时目录）
 */
class BodyBakeCache(private val rootDir: File) {

    /**
     * 取反照率 PNG：命中读盘，未命中调用 [bake] 并落盘。
     *
     * @param key [com.spacetraveler.musicbox.body.BodyBakeKey.albedo] 给出的键
     * @param bake 真正烘焙 + 编码的闭包；返回 `null` 表示失败（不写缓存）
     * @return 编码后的 PNG 字节；失败时 `null`
     */
    fun albedoPng(key: String, bake: () -> ByteArray?): ByteArray? =
        getOrBake(File(rootDir, "albedo-$key.png"), KIND_ALBEDO, key, bake)

    /**
     * 取封面 JPEG：命中读盘，未命中调用 [bake] 并落盘。
     *
     * @param key [com.spacetraveler.musicbox.body.BodyBakeKey.icon] 给出的键
     * @param bake 真正烘焙 + 编码的闭包；返回 `null` 表示失败（不写缓存）
     * @return 编码后的 JPEG 字节；失败时 `null`
     */
    fun iconJpeg(key: String, bake: () -> ByteArray?): ByteArray? =
        getOrBake(File(rootDir, "icon-$key.jpg"), KIND_ICON, key, bake)

    private fun getOrBake(
        target: File,
        kind: String,
        key: String,
        bake: () -> ByteArray?,
    ): ByteArray? {
        val startNanos = System.nanoTime()
        if (target.isFile && target.length() > 0L) {
            val cached = runCatching { target.readBytes() }.getOrNull()
            if (cached != null && cached.isNotEmpty()) {
                Log.i(
                    TAG,
                    "MUSICBOX: 烘焙缓存 命中 $kind key=${shortKey(key)} " +
                        "读取=${elapsedMs(startNanos)}ms ${cached.size} 字节",
                )
                return cached
            }
            // 空文件 / 读失败：当成坏缓存删掉，继续走烘焙
            runCatching { target.delete() }
            Log.w(TAG, "MUSICBOX: 烘焙缓存 损坏 $kind key=${shortKey(key)}，重新烘焙")
        }
        val baked = bake() ?: return null
        writeAtomically(target, baked)
        Log.i(
            TAG,
            "MUSICBOX: 烘焙缓存 未命中 $kind key=${shortKey(key)} " +
                "烘焙=${elapsedMs(startNanos)}ms ${baked.size} 字节",
        )
        prune()
        return baked
    }

    /** 写临时文件再 rename；失败只记日志（缓存丢一次不影响生成）。 */
    private fun writeAtomically(target: File, bytes: ByteArray) {
        runCatching {
            val parent = target.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val temp = File(target.parentFile, target.name + ".tmp")
            temp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) error("rename 失败")
        }.onFailure { Log.w(TAG, "MUSICBOX: 缓存写入失败 ${target.name} -> ${it.message}") }
    }

    /** 只保留最新的 [MAX_CACHED_FILES] 个缓存文件（跨 albedo / icon 共用一个预算）。 */
    private fun prune() {
        val files = rootDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        if (files.size <= MAX_CACHED_FILES) return
        val overflow = files.sortedBy { it.lastModified() }.take(files.size - MAX_CACHED_FILES)
        var removed = 0
        overflow.forEach { file -> if (runCatching { file.delete() }.getOrDefault(false)) removed++ }
        if (removed > 0) {
            Log.i(TAG, "MUSICBOX: 烘焙缓存 淘汰 $removed 个（上限 $MAX_CACHED_FILES）")
        }
    }

    private fun shortKey(key: String): String = key.take(SHORT_KEY_CHARS)

    private fun elapsedMs(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000L

    companion object {
        /**
         * 缓存文件上限（反照率 + 封面合计）。
         *
         * 32 ≈ 16 颗天体各一套；再往上收益只是"更老的配方不重烘"，而唱片本身
         * 已经几十 MB 一张，缓存不该成为新的存储大头。
         */
        const val MAX_CACHED_FILES: Int = 32

        /** 日志里只露前 12 位键，够对上一次生成，又不刷屏。 */
        private const val SHORT_KEY_CHARS: Int = 12

        private const val KIND_ALBEDO = "albedo"
        private const val KIND_ICON = "icon"

        private const val TAG = "SpaceTraveler"
    }
}
