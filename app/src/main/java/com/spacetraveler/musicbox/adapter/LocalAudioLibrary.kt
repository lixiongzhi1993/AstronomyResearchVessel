package com.spacetraveler.musicbox.adapter

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Log

/**
 * 本机音乐库里的一首。
 *
 * @param uri 读取地址（`content://media/external/audio/media/<id>`）；交给
 *   `MusicBoxRecordStore.candidateOf` 读元数据并按需流式拷贝
 * @param displayName 文件名（不含目录）
 * @param title 音频标签里的标题；`null` / 空 = 标签没写，界面退回文件名
 * @param artist 音频标签里的艺术家；`null` = 标签没写
 * @param durationMs 时长（毫秒；`0` = 系统没给）
 * @param sizeBytes 文件大小（字节）
 */
data class LocalAudioEntry(
    val uri: String,
    val displayName: String,
    val title: String?,
    val artist: String?,
    val durationMs: Long,
    val sizeBytes: Long,
    val folder: String,
) {
    /** 列表里显示的名字（标签标题优先，退回文件名）。 */
    val label: String
        get() = title?.takeIf { it.isNotBlank() } ?: displayName
}

/**
 * 读设备上的**音乐文件清单**（`MediaStore.Audio`）。
 *
 * ## 为什么用 MediaStore 而不是自己扫目录
 *
 * Android 10 起不能随便遍历 `/sdcard`（分区存储），`MediaStore` 是系统维护的索引。
 * 这条与「流媒体播放」页的 `LocalVideoLibrary` 同一条口径。
 *
 * ## 为什么不去拉系统「选文件」界面
 *
 * 见 [MusicAudioAccess] 的类注释：从 Stage 里拉外部 Activity 会把整个空间场景打没（BUG-0319）。
 * 所以音乐盒必须自己列，不能借系统界面。
 *
 * ## 必须有读媒体权限
 *
 * 缺权限时 `query` **不抛异常、返回 0 行**，调用方必须先判权限（[MusicAudioAccess.isGranted]），
 * 否则界面会稳定地误报"本机没有音乐"。
 *
 * ## 失败不抛
 *
 * 模拟器上可能完全没有媒体库；查询失败时返回空列表，让页面显示"本机没有找到音乐"，
 * 而不是把整页打成错误态。
 */
object LocalAudioLibrary {

    /**
     * 列出本机音频，按"最近添加在前"。
     *
     * 只取系统认定为音乐或时长 > 0 的条目：`IS_MUSIC` 在部分设备上对 sideload 的文件是 0，
     * 所以用 `IS_MUSIC != 0 OR DURATION > 0` 兜住 adb push / 下载进来的音频。
     *
     * @param context 任意上下文（内部用 `applicationContext`）
     * @return 音频列表；查询失败为空列表
     */
    fun list(context: Context): List<LocalAudioEntry> {
        val app = context.applicationContext
        val projection =
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.RELATIVE_PATH,
                MediaStore.Audio.Media.VOLUME_NAME,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
            )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 0"
        return runCatching {
                app.contentResolver
                    .query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        projection,
                        selection,
                        null,
                        "${MediaStore.Audio.Media.DATE_ADDED} DESC",
                    )
                    ?.use { cursor ->
                        val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        val nameIndex =
                            cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                        val pathIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
                        val volumeIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.VOLUME_NAME)
                        val titleIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                        val artistIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                        val durationIndex =
                            cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                        val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                        buildList {
                            while (cursor.moveToNext()) {
                                val id = cursor.getLong(idIndex)
                                val sizeBytes = cursor.getLong(sizeIndex)
                                // 0 字节的条目（扫描残留 / 未下载完）加了也生成不了唱片，直接跳过
                                if (sizeBytes <= 0L) continue
                                add(
                                    LocalAudioEntry(
                                        uri =
                                            ContentUris.withAppendedId(
                                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                                id,
                                            )
                                                .toString(),
                                        displayName =
                                            cursor.getString(nameIndex) ?: "未命名音频",
                                        title = cursor.getString(titleIndex),
                                        artist = cursor.getString(artistIndex),
                                        durationMs = cursor.getLong(durationIndex),
                                        sizeBytes = sizeBytes,
                                        folder = listOf(cursor.getString(volumeIndex), cursor.getString(pathIndex))
                                            .filterNotNull().joinToString("/").trim('/'),
                                    ),
                                )
                            }
                        }
                    }
                    .orEmpty()
            }
            .onFailure { Log.w(TAG, "MUSICBOX: 读本机音乐失败 -> ${it.message}") }
            .getOrDefault(emptyList())
    }

    private const val TAG = "SpaceTraveler"
}
