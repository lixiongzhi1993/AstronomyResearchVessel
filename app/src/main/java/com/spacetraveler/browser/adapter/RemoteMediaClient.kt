package com.spacetraveler.browser.adapter

import com.spacetraveler.browser.RemoteDrive
import com.spacetraveler.browser.RemoteDriveKind
import com.spacetraveler.browser.RemoteEntry
import java.io.Closeable
import java.io.InputStream

/**
 * 网络磁盘的**只读访问**接口（列目录 + 按偏移读字节）。
 *
 * ## 为什么是"按偏移读"而不是 `InputStream`
 *
 * 播放器要 seek：它会先读文件头拿 `moov`，再跳到中间取关键帧。只给一个顺序流的话
 * 每次 seek 都要重新建连接并丢弃已读数据。所以这里的契约是
 * "给我 `offset`、`length`，把那段字节填进来"，两个实现各用自己最省的方式做到：
 *
 * - WebDAV：一次带 `Range: bytes=offset-` 的 GET；
 * - SMB：`file.read(buffer, offset)` 直接定位读。
 */
interface RemoteMediaClient : Closeable {

    /**
     * 列出一个目录。
     *
     * @param path 相对磁盘根的路径（以 `/` 开头）
     * @return 成功 = 条目列表（目录在前）；失败 = 带原因的 `Result.failure`
     */
    fun list(path: String): Result<List<RemoteEntry>>

    /**
     * 取一个文件的字节数。
     *
     * @param path 相对磁盘根的路径
     * @return 字节数
     * @throws java.io.IOException 文件不存在或没有权限
     */
    fun size(path: String): Long

    /**
     * 打开一个"可按偏移读"的句柄。
     *
     * @param path 相对磁盘根的路径
     */
    fun openReader(path: String): RemoteByteReader

    /** 释放连接（WebDAV 是短连接，默认什么都不用做；SMB 要保持一条会话）。 */
    override fun close() = Unit

    companion object {

        /**
         * 按协议建客户端。
         *
         * @param drive 磁盘配置
         */
        fun of(drive: RemoteDrive): RemoteMediaClient =
            when (drive.kind) {
                RemoteDriveKind.WEBDAV -> WebDavClient(drive)
                RemoteDriveKind.SMB -> SmbClient(drive)
            }
    }
}

/**
 * 可按偏移读的字节源。
 *
 * 实现方**不做缓存**：读多少给多少。缓存交给上面的 HTTP 代理（它按块读），
 * 两层都做缓存会让"文件多大占多少内存"变得不可预测。
 */
interface RemoteByteReader : Closeable {

    /** 文件总字节数。 */
    val length: Long

    /**
     * 从 [offset] 起读最多 [length] 字节到 [destination]。
     *
     * @return 实际读到的字节数；`-1` = 已到文件尾
     */
    fun readAt(offset: Long, destination: ByteArray, destinationOffset: Int, length: Int): Int
}

/**
 * `RemoteByteReader` 的**最小公共实现**：把"打开一个从某偏移开始的流"这件事留给子类。
 *
 * 两个协议都能"从某偏移开始拿一个 `InputStream`"（WebDAV 用 Range 头、SMB 用偏移读），
 * 于是顺序读的部分可以共用：先记下起点，往后读到底，遇到跨度大的 seek 才重开。
 *
 * @param startOffset 本次流覆盖的起始偏移
 */
abstract class StreamBackedReader(protected val startOffset: Long) : RemoteByteReader {

    /** 当前流；`null` = 还没打开或已读到底。 */
    private var stream: InputStream? = null

    /** 当前流已经消费到的绝对偏移。 */
    private var position: Long = startOffset

    /** 打开一个从 [offset] 开始的流。 */
    protected abstract fun openStream(offset: Long): InputStream

    override fun readAt(offset: Long, destination: ByteArray, destinationOffset: Int, length: Int): Int {
        if (offset >= this.length) return -1
        // 已经在这个偏移上、或只是往后小步前进：接着用现有流（顺序播放就是这一种）。
        if (stream != null && offset < position) {
            closeStream()
        }
        if (stream == null) {
            stream = openStream(offset)
            position = offset
        } else if (offset > position) {
            // 往前跳：丢弃中间字节（顺序解码只需要连续读，跳过即可）。
            val skip = offset - position
            val skipped = runCatching { skipFully(skip) }.getOrElse { closeStream(); return -1 }
            if (!skipped) return -1
            position = offset
        }
        val current = stream ?: return -1
        val read = current.read(destination, destinationOffset, length)
        if (read > 0) position += read
        return read
    }

    /** 丢弃 [count] 字节；读不到返回 `false`（调用方据此关流重开）。 */
    private fun skipFully(count: Long): Boolean {
        var remaining = count
        val buffer = ByteArray(8 * 1024)
        while (remaining > 0) {
            val current = stream ?: return false
            val want = minOf(remaining, buffer.size.toLong()).toInt()
            val read = current.read(buffer, 0, want)
            if (read <= 0) return false
            remaining -= read
        }
        return true
    }

    override fun close() {
        closeStream()
    }

    private fun closeStream() {
        runCatching { stream?.close() }
        stream = null
    }
}
