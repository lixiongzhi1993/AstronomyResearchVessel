package com.spacetraveler.browser.adapter

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Log

/**
 * 本机视频库里的一项。
 *
 * @param uri 播放地址（`content://media/external/video/media/<id>`）
 * @param displayName 文件名（不含目录）
 * @param durationMs 时长（毫秒；`0` = 系统没给）
 * @param sizeBytes 文件大小（字节；用于排序与"是不是大文件"的判断）
 */
data class LocalVideoEntry(
    val uri: String,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
)

/**
 * 读设备上的**视频文件清单**（`MediaStore.Video`）。
 *
 * ## 为什么用 MediaStore 而不是自己扫目录
 *
 * Android 10 起不能随便遍历 `/sdcard`（分区存储），而 `MediaStore` 是系统维护的索引。
 *
 * ## 必须有读媒体权限
 *
 * `MediaStore` 只对**本应用自己写入**的媒体免权限。列出下载 / adb push / 相册里的视频，
 * Android 13 起要 `READ_MEDIA_VIDEO`（12 及以下 `READ_EXTERNAL_STORAGE`）。
 * 缺权限时 `query` **不抛异常、返回 0 行**，所以调用方必须先判权限
 * （见 [MediaPermission]），否则界面会稳定地误报"本机没有视频"。
 *
 * ## 失败不抛
 *
 * 模拟器上可能完全没有媒体库；查询失败（权限 / 系统 bug）时返回空列表，让「流媒体播放」
 * 页显示"本机没有找到视频"，而不是把整页打成错误态。
 */
object LocalVideoLibrary {

    /**
     * 列出全部视频，按"最近添加在前"。
     *
     * @param context 任意上下文（内部用 `applicationContext`）
     * @return 视频列表；查询失败为空列表
     */
    fun list(context: Context): List<LocalVideoEntry> {
        val app = context.applicationContext
        val projection =
            arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
            )
        return runCatching {
                app.contentResolver
                    .query(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        projection,
                        null,
                        null,
                        "${MediaStore.Video.Media.DATE_ADDED} DESC",
                    )
                    ?.use { cursor ->
                        val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                        val nameIndex =
                            cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                        val durationIndex =
                            cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                        val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                        buildList {
                            while (cursor.moveToNext()) {
                                val id = cursor.getLong(idIndex)
                                val uri =
                                    ContentUris.withAppendedId(
                                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                                        id,
                                    )
                                add(
                                    LocalVideoEntry(
                                        uri = uri.toString(),
                                        displayName =
                                            cursor.getString(nameIndex) ?: "未命名视频",
                                        durationMs = cursor.getLong(durationIndex),
                                        sizeBytes = cursor.getLong(sizeIndex),
                                    ),
                                )
                            }
                        }
                    }
                    .orEmpty()
            }
            .onFailure { Log.w(TAG, "BROWSER: 读本机视频失败 -> ${it.message}") }
            .getOrDefault(emptyList())
    }

    private const val TAG = "SpaceTraveler"
}

/** 把字节数写成 `1.2 GB` 这种短串（列表里放不下完整字节数）。 */
fun formatBytes(bytes: Long): String =
    when {
        bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
        else -> "$bytes B"
    }

/** 毫秒 → `分:秒`（与播放控制条同一种写法，避免同一个时长出现两种格式）。 */
fun formatDuration(milliseconds: Long): String {
    if (milliseconds <= 0L) return "--:--"
    val totalSeconds = milliseconds / 1000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
