package com.spacetraveler.surface

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import kotlin.math.pow

/** 图集线程负责查找和生成，保养线程仅定期合并访问并备份表。主线程只能 trim，不等文件锁。 */
internal class SkinPixelStore(
    private val folder: File,
    private val memoryBytes: Long,
    private val writer: Executor,
    private val free: () -> Long = { folder.usableSpace },
    private val clock: () -> Long = System::currentTimeMillis,
    private val reserveBytes: Long = 128L * 1024 * 1024,
) {
    private class Entry(
        val id: String, val system: String, val file: File, val count: Int, val crc: Long,
        val payload: Long, var time: Long, var heat: Double,
    ) {
        val length = payload + count * 4L
        @Volatile var pixels: IntArray? = null
        val inMemory get() = pixels != null
        val hit = AtomicBoolean()
    }

    data class Load(val pixels: IntArray, val source: String)
    private val index = ConcurrentHashMap<String, Entry>()
    // 已可显示但尚未登记。只持有原像素引用，内存回收不需要等待正在写入的工作线程。
    private class Pending(
        val pixels: IntArray, var demand: Boolean, val system: String, val keep: () -> Boolean,
        val generationMs: Long,
    ) {
        var hits = 0
        var writing = false
    }
    private val staging = LinkedHashMap<String, Pending>(4, 0.75f, true)
    private var queued = 0
    private var queuedBytes = 0L
    private val resident = HashSet<Entry>()
    private val candidates = LinkedHashMap<String, Pair<Long, Double>>(256, 0.75f, true)
    private val snapshot = SkinHeatSnapshot(folder)
    private var bytes = 0L
    private var residentLimit = memoryBytes
    @Volatile var used = 0L
        private set
    var budget = 0L
        private set
    private var opened = false
    private var lastBackup = 0L
    @Volatile private var dirty = false

    private fun rebuildBonus(ms: Long): Double =
        if (ms < 1_000L) 0.0 else kotlin.math.log2(ms / 1_000.0).coerceIn(0.0, 4.0)

    private fun decay(heat: Double, time: Long, now: Long) =
        heat * 0.5.pow((now - time).coerceAtLeast(0L) / 259200000.0)

    // 星系图归属星系，行星图归属行星系。用完整路径段，避免 g1 误中 g10。
    private fun localTo(e: Entry, system: String) = system.isNotBlank() && (
        e.system == system || e.id.startsWith("sky:") && (
            system.startsWith(e.system + "/") || system == "Sol" && e.system == "galaxy:Milky Way"
        )
    )

    private fun rank(e: Entry, now: Long, system: String) =
        decay(e.heat, e.time, now) + (if (e.hit.get()) 2 else 0) +
            (if (localTo(e, system)) 1 else 0)

    fun open(currentSystem: String?): String {
        check(!opened)
        opened = true
        folder.mkdirs()
        budget = free().coerceAtLeast(0L) / 5
        val now = clock()
        lastBackup = now
        val files = requireNotNull(folder.listFiles())
        val saved = snapshot.read(files.size)
        var removed = 0
        for (file in files) {
            if (!file.isFile || !NAME.matches(file.name)) continue
            val e = if (file.extension == "tmp") null else runCatching { header(file) }.getOrNull()
            if (e == null) {
                if (file.delete()) removed++ else used += file.length()
                continue
            }
            val row = saved[file.nameWithoutExtension]?.takeIf { it.time >= e.time }
            e.heat = 0.7 * decay(row?.heat ?: e.heat, row?.time ?: e.time, now)
            e.time = now
            used += e.length
            index[e.id] = e
        }
        fun local(e: Entry) = localTo(e, currentSystem.orEmpty())
        if (used + snapshot.reservation(index.size) > budget) snapshot.discard()
        for (e in index.values.sortedWith(compareBy<Entry> { local(it) }.thenBy { it.heat })) {
            if (used + snapshot.reservation(index.size) > budget || (!local(e) && e.heat < 1.0)) {
                if (remove(e)) removed++
            }
        }
        dirty = index.isNotEmpty() || saved.isNotEmpty()
        return "entries=${index.size} removed=$removed local=${index.values.count(::local)} used=$used budget=$budget"
    }

    fun touch(id: String) {
        index[id]?.let { it.hit.set(true); return }
        synchronized(resident) {
            val pending = staging[id]
            if (pending == null) {
                index[id]?.hit?.set(true)
            } else {
                pending.hits = (pending.hits + 1).coerceAtMost(16)
                pending.demand = true
                if (!pending.writing) enqueue(id, pending)
            }
        }
    }

    internal fun inMemory(id: String): Boolean? = index[id]?.inMemory

    @Synchronized fun maintain(): Boolean {
        val now = clock()
        for (e in index.values) {
            if (!e.hit.getAndSet(false)) continue
            e.heat = (decay(e.heat, e.time, now) + 2).coerceAtMost(32.0)
            e.time = now
            dirty = true
        }
        if (!dirty || now - lastBackup in 0L until 60_000L) return false
        lastBackup = now
        val required = snapshot.reservation(index.size)
        if (used + required > budget || free() < reserveBytes + required - snapshot.size) return false
        dirty = false
        try {
            snapshot.write(index.values.map {
                SkinHeatSnapshot.Row(it.file.nameWithoutExtension, it.time, decay(it.heat, it.time, now), it.inMemory)
            })
        } catch (failure: Exception) {
            dirty = true
            throw failure
        }
        return true
    }

    private fun remove(e: Entry): Boolean {
        synchronized(resident) {
            release(e)
            index.remove(e.id)
        }
        if (e.file.exists() && !e.file.delete()) {
            index[e.id] = e
            return false
        }
        used -= e.length
        dirty = true
        return true
    }

    /** 写入前先验证可替换集合。冷候选不能挤掉更热的旧资源。 */
    private fun makeSpace(length: Long, system: String, heat: Double, now: Long): Boolean {
        val overhead = snapshot.reservation(index.size + 1)
        if (length + overhead > budget) return false
        val required = maxOf(used + length + overhead - budget,
            reserveBytes + length + overhead - snapshot.size - free())
        if (required <= 0) return true
        val value = heat + if (system.isBlank()) 0 else 1
        // 仅在超预算时遍历。每字节收益低的优先，整批受害者价值也必须低于新项。
        val candidates = index.values.mapNotNull { entry ->
            val score = rank(entry, now, system)
            if (score < value) entry to score else null
        }.sortedBy { (entry, score) -> score / entry.length }
        val victims = ArrayList<Entry>()
        var available = 0L
        var cost = 0.0
        for ((entry, score) in candidates) {
            cost += score
            if (cost >= value) return false
            victims.add(entry)
            available += entry.length
            if (available >= required) break
        }
        if (available < required) return false
        var freed = 0L
        for (e in victims) {
            if (remove(e)) freed += e.length
            if (freed >= required) break
        }
        return freed >= required && free() >= reserveBytes + length
    }

    private fun backup(id: String, system: String, pending: Pending): Entry? {
        val pixels = pending.pixels
        if (pixels.size !in 1..MAX_PIXELS) return null
        val name = digest(id)
        val tmp = File(folder, "$name.tmp")
        val dest = File(folder, "$name.argb")
        if (tmp.exists() || dest.exists()) return null
        val now = clock()
        val bonus = synchronized(resident) {
            // 只在实际需要时给重建成本加分。对数、封顶，单次慢调度不能压过反复命中。
            val value = (if (pending.demand) 4.0 + rebuildBonus(pending.generationMs) else 1.6) +
                2.0 * pending.hits
            pending.hits = 0
            value
        }
        val previous = candidates[id]?.let { decay(it.second, it.first, now) } ?: 0.0
        val heat = (previous + bonus).coerceAtMost(32.0)
        val header = ByteArrayOutputStream()
        DataOutputStream(header).use {
            it.writeInt(MAGIC)
            it.writeLong(now)
            it.writeDouble(heat)
            it.writeUTF(id)
            it.writeUTF(system)
            it.writeInt(pixels.size)
        }
        if (!makeSpace(header.size() + 8L + pixels.size * 4L, system, heat, now)) {
            candidates[id] = now to heat
            if (candidates.size > 256) candidates.remove(candidates.keys.first())
            return null
        }
        try {
            val crc = CRC32()
            RandomAccessFile(tmp, "rw").use { out ->
                out.write(header.toByteArray())
                out.writeLong(0L)
                blocks(pixels) { buffer, start, n ->
                    buffer.asIntBuffer().put(pixels, start, n)
                    crc.update(buffer.array(), 0, n * 4)
                    out.write(buffer.array(), 0, n * 4)
                }
                out.seek(header.size().toLong())
                out.writeLong(crc.value)
                out.fd.sync()
            }
            check(tmp.renameTo(dest))
            val e = Entry(id, system, dest, pixels.size, crc.value, header.size() + 8L, now, heat)
            used += e.length
            dirty = true
            candidates.remove(id)
            return e
        } finally {
            if (tmp.exists() && !tmp.delete()) used += tmp.length()
        }
    }

    fun obtain(id: String, system: String, count: Int, keep: () -> Boolean,
               demand: () -> Boolean = { true }, bake: () -> IntArray): Load {
        val e = synchronized(resident) {
            val pending = staging[id]
            if (pending != null && pending.pixels.size == count) {
                pending.hits = (pending.hits + 1).coerceAtMost(16)
                pending.demand = pending.demand || demand()
                if (!pending.writing) enqueue(id, pending)
                return Load(pending.pixels, "ram")
            }
            index[id]
        }
        if (e != null) {
            val memory = e.pixels
            if (memory != null && memory.size == count) {
                e.hit.set(true)
                return Load(memory, "ram")
            }
            val restored = runCatching { restore(e, count) }.getOrNull()
            if (restored != null) {
                e.hit.set(true)
                synchronized(resident) {
                    if (index[id] === e) admit(e, restored, system, keep)
                }
                return Load(restored, "disk")
            }
            synchronized(this) { if (index[id] === e) remove(e) }
        }
        val started = System.nanoTime()
        val pixels = bake()
        val generationMs = (System.nanoTime() - started) / 1_000_000
        check(pixels.size == count)
        synchronized(resident) {
            val pending = Pending(pixels, demand(), system, keep, generationMs)
            if (keep() && count * 4L <= minOf(memoryBytes, MAX_WRITING_BYTES)) {
                val available = minOf(memoryBytes, MAX_WRITING_BYTES) - count * 4L
                fun hasRoom() = staging.size < 4 && staging.values.sumOf { it.pixels.size * 4L } <= available
                while (!hasRoom()) {
                    val victim = staging.entries.firstOrNull { !it.value.writing } ?: break
                    staging.remove(victim.key)
                }
                if (hasRoom()) staging[id] = pending
            }
            enqueue(id, pending)
        }
        return Load(pixels, "bake")
    }

    /** 只投递引用。队列满时保留可用的近期结果，绝不在调用线程代写。 */
    private fun enqueue(id: String, pending: Pending) {
        val system = pending.system
        val size = pending.pixels.size * 4L
        if (queued >= 4 || queuedBytes + size > MAX_WRITING_BYTES) return
        pending.writing = true
        queued++
        queuedBytes += size
        fun finish() {
            pending.writing = false
            queued--
            queuedBytes -= size
        }
        try {
            writer.execute {
                synchronized(this) {
                    val e = runCatching { backup(id, system, pending) }.getOrNull()
                    synchronized(resident) {
                        finish()
                        if (e != null) {
                            // 文件写入期间的复用信号在发布时合并，绝不提前登记待备份项。
                            e.heat = (e.heat + 2.0 * pending.hits).coerceAtMost(32.0)
                            index[id] = e
                            if (staging[id] === pending) {
                                staging.remove(id)
                                admit(e, pending.pixels, system, pending.keep)
                            }
                        }
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            finish()
        }
    }

    private fun admit(e: Entry, pixels: IntArray, system: String, keep: () -> Boolean) {
        val size = pixels.size * 4L
        if (size > residentLimit || !keep() || !resident.add(e)) return
        e.pixels = pixels
        dirty = true
        bytes += size
        val now = clock()
        while (bytes > residentLimit) release(resident.minBy { rank(it, now, system) })
    }

    /** 只撤掉低热项的常驻引用。在途备份仍持有原数组，绝不在此读写文件。 */
    fun resizeResident(limit: Long, system: String): Long = synchronized(resident) {
        residentLimit = limit.coerceIn(0L, memoryBytes)
        val before = bytes
        if (bytes > residentLimit) {
            val now = clock()
            for (entry in resident.sortedBy { rank(it, now, system) }) {
                release(entry)
                if (bytes <= residentLimit) break
            }
        }
        before - bytes
    }

    private fun release(e: Entry) {
        if (resident.remove(e)) {
            e.pixels = null
            bytes -= e.count * 4L
            dirty = true
        }
    }

    fun trim() = synchronized(resident) {
        for (e in resident) e.pixels = null
        resident.clear()
        staging.clear()
        bytes = 0L
        dirty = true
    }

    private fun header(file: File): Entry = RandomAccessFile(file, "r").use { input ->
        require(input.readInt() == MAGIC)
        val time = input.readLong()
        val heat = input.readDouble()
        require(time >= 0 && heat in 0.0..32.0)
        val id = input.readUTF()
        require(file.name == digest(id) + ".argb")
        val system = input.readUTF()
        val count = input.readInt()
        val crc = input.readLong()
        require(count in 1..MAX_PIXELS && input.filePointer + count * 4L == input.length())
        Entry(id, system, file, count, crc, input.filePointer, time, heat)
    }

    private fun restore(e: Entry, count: Int): IntArray {
        require(e.count == count)
        val pixels = IntArray(count)
        val crc = CRC32()
        RandomAccessFile(e.file, "r").use { input ->
            input.seek(e.payload)
            blocks(pixels) { buffer, start, n ->
                input.readFully(buffer.array(), 0, n * 4)
                crc.update(buffer.array(), 0, n * 4)
                buffer.asIntBuffer().get(pixels, start, n)
            }
        }
        require(crc.value == e.crc)
        return pixels
    }

    private inline fun blocks(pixels: IntArray, block: (ByteBuffer, Int, Int) -> Unit) {
        val buffer = ByteBuffer.allocate(65536)
        for (i in pixels.indices step 16384) block(buffer, i, minOf(16384, pixels.size - i))
    }

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_WRITING_BYTES = 8L * 1024 * 1024
        const val MAX_PIXELS = 16 * 1024 * 1024
        const val MAGIC = 0x534B0001
        val NAME = Regex("[a-f0-9]{64}[.](argb|tmp)")
    }
}
