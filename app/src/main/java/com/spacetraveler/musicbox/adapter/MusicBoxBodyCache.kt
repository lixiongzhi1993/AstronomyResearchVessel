package com.spacetraveler.musicbox.adapter

import android.content.Context
import android.util.Log
import com.spacetraveler.musicbox.CelestialLibraryCodec
import com.spacetraveler.musicbox.CollectedBody
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyDescriptorCodec
import com.spacetraveler.musicbox.record.RecordLayout
import com.spacetraveler.musicbox.record.RecordSurface
import com.spacetraveler.musicbox.track.TrackCandidate
import com.spacetraveler.musicbox.track.TrackDraftCodec
import java.io.File

/**
 * 收藏库 / 天体档案 / 曲目草稿的**磁盘适配**。
 *
 * ## 布局
 *
 * ```text
 * filesDir/musicbox/
 *   library.json                 收藏库（身份 + 名字 + 档位 + 唱片 id）
 *   bodies/<fingerprint>.json    天体完整配方（不可变，与库分开读）
 *   bodies/<fingerprint>.albedo.png / .height.r8   收藏时定格的颜色与视差高度
 *   drafts/<fingerprint>.json    待打包曲目（只有元数据，几 KB）
 *   records/<recordId>.jpg       唱片容器（见 MusicBoxRecordStore）
 * ```
 *
 * ## 为什么"库"与"配方"分开
 *
 * 列表页每次刷新只读 `library.json`（几十条 × 几百字节）。如果配方也塞进去，
 * 一次刷新就要解析几十份完整档案（每份含外观参数、环、模型描述），在平板上是
 * 明显的一次卡顿。配方是不可变的，按需读即可。
 *
 * ## 写盘纪律
 *
 * 全部走"写临时文件 → rename"：写到一半被杀进程时，旧文件仍完整（rename 是原子的）。
 * 直接覆写会在断电 / 强杀后留下半截 JSON，下一次启动整库读不出来。
 */
class MusicBoxBodyCache(context: Context) {

    private val root: File = File(context.applicationContext.filesDir, ROOT_DIR)
    private val bodiesDir: File = File(root, "bodies")
    private val draftsDir: File = File(root, "drafts")

    private fun ensureDirs() {
        if (!root.exists()) root.mkdirs()
        if (!bodiesDir.exists()) bodiesDir.mkdirs()
        if (!draftsDir.exists()) draftsDir.mkdirs()
    }

    // ---- 收藏库 ----

    /** 没有文件是新玩家，读取失败为 null，不能触发预设写入。 */
    fun loadLibrary(): List<CollectedBody>? {
        val file = File(root, LIBRARY_FILE)
        if (!file.isFile) return emptyList()
        return runCatching {
            val bodies = checkNotNull(CelestialLibraryCodec.decodeOrNull(file.readText(Charsets.UTF_8)))
            Log.i(TAG, "MUSICBOX: 收藏库已装载 ${bodies.size} 条")
            bodies
        }.onFailure { Log.w(TAG, "MUSICBOX: 收藏库读取失败 -> ${it.message}") }.getOrNull()
    }

    /** 写收藏库（原子替换）。 */
    fun saveLibrary(bodies: List<CollectedBody>) {
        ensureDirs()
        writeAtomically(File(root, LIBRARY_FILE), CelestialLibraryCodec.encode(bodies))
    }

    // ---- 天体配方 ----

    /** 天体配方文件（**不保证存在**）。 */
    fun descriptorFile(fingerprint: String): File = File(bodiesDir, "$fingerprint.json")

    /** 读一份配方；不存在 / 解析失败返回 `null`。 */
    fun loadDescriptor(fingerprint: String): BodyDescriptor? {
        val file = descriptorFile(fingerprint)
        if (!file.isFile) return null
        return runCatching { BodyDescriptorCodec.decode(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    /** 写一份配方（已经存在就跳过 —— 配方按定义不可变）。 */
    fun saveDescriptor(descriptor: BodyDescriptor) {
        ensureDirs()
        val file = descriptorFile(descriptor.identity.fingerprint)
        if (file.isFile) return
        writeAtomically(file, BodyDescriptorCodec.encode(descriptor))
    }

    /** 先写像素，最后原子替换带哈希的档案。中途退出时可凭原配方重试。 */
    internal fun saveSurface(descriptor: BodyDescriptor, surface: RecordSurface) {
        ensureDirs()
        val key = descriptor.identity.fingerprint
        writeBytes(surfaceFile(key, RecordLayout.ALBEDO_ENTRY), surface.albedo)
        writeBytes(surfaceFile(key, RecordLayout.HEIGHT_ENTRY), surface.height)
        writeBytes(descriptorFile(key), BodyDescriptorCodec.encode(surface.archive(descriptor)).toByteArray())
    }

    internal fun loadSurface(key: String): RecordSurface? {
        val descriptor = loadDescriptor(key) ?: return null
        if (descriptor.identity.fingerprint != key || descriptor.bake.heightHash.isEmpty()) return null
        return RecordSurface.read(descriptor) { name, limit ->
            val file = surfaceFile(key, name)
            if (file.length() in 1L..limit.toLong()) file.readBytes() else null
        }
    }

    private fun surfaceFile(key: String, name: String) = File(bodiesDir, "$key.$name")

    private fun writeBytes(target: File, bytes: ByteArray) {
        val temp = File(target.parentFile, target.name + ".tmp")
        temp.writeBytes(bytes)
        check(temp.renameTo(target)) { "无法保存 ${target.name}" }
    }

    // ---- 曲目草稿 ----

    /** 读某颗天体的待打包曲目；没有草稿返回空列表。 */
    fun loadDraft(fingerprint: String): List<TrackCandidate> {
        val file = File(draftsDir, "$fingerprint.json")
        if (!file.isFile) return emptyList()
        return runCatching { TrackDraftCodec.decode(file.readText(Charsets.UTF_8)) }
            .getOrDefault(emptyList())
    }

    /** 写待打包曲目。 */
    fun saveDraft(fingerprint: String, tracks: List<TrackCandidate>) {
        ensureDirs()
        writeAtomically(File(draftsDir, "$fingerprint.json"), TrackDraftCodec.encode(tracks))
    }

    /** 清掉某颗天体的草稿（生成唱片成功 / 删除天体时）。 */
    fun clearDraft(fingerprint: String) {
        File(draftsDir, "$fingerprint.json").delete()
    }

    // ---- 清理 ----

    /** 删除一颗收藏体的全部磁盘痕迹（配方 + 草稿）。 */
    fun deleteBody(fingerprint: String) {
        descriptorFile(fingerprint).delete()
        surfaceFile(fingerprint, RecordLayout.ALBEDO_ENTRY).delete()
        surfaceFile(fingerprint, RecordLayout.HEIGHT_ENTRY).delete()
        File(draftsDir, "$fingerprint.json").delete()
    }

    /** 写临时文件再 rename；失败时打日志但不抛（调用方继续跑，下次再写）。 */
    private fun writeAtomically(target: File, text: String) {
        runCatching {
            writeBytes(target, text.toByteArray(Charsets.UTF_8))
        }.onFailure { Log.w(TAG, "MUSICBOX: 写 ${target.name} 失败 -> ${it.message}") }
    }

    companion object {
        /** 根目录名。 */
        const val ROOT_DIR: String = "musicbox"

        /** 收藏库文件名。 */
        const val LIBRARY_FILE: String = "library.json"

        private const val TAG = "SpaceTraveler"
    }
}
