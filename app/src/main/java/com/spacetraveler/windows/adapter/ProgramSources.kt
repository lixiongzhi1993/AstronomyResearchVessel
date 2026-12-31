package com.spacetraveler.windows.adapter

import android.content.Context
import android.os.Environment
import com.spacetraveler.windows.ExeIndex
import com.spacetraveler.windows.ProgramException
import com.spacetraveler.windows.ProgramIssue
import com.spacetraveler.windows.WindowsLibrary
import com.spacetraveler.windows.WindowsPreset
import com.spacetraveler.windows.WindowsProgram
import com.spacetraveler.windows.checkProgram
import java.io.File
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Direct listing needs no picker. An app-owned inbox always works without device-wide access. */
internal data class ImportRoots(val inbox: File?, val folders: List<File>, val sharedAccess: Boolean) {
    val index = ExeIndex(folders)
}

@Suppress("DEPRECATION")
internal fun deviceImportRoots(context: Context): ImportRoots {
    val inbox = context.externalMediaDirs.firstOrNull()?.let { File(it, "Windows") }
        ?.takeIf { it.isDirectory || it.mkdirs() }
    val appFolders = context.getExternalFilesDirs("Windows").filterNotNull()
    val shared = Environment.isExternalStorageManager()
    val volumes = context.getSystemService(android.os.storage.StorageManager::class.java)
        ?.storageVolumes.orEmpty().mapNotNull { it.directory }
    val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    return ImportRoots(inbox, (listOfNotNull(inbox, downloads) + appFolders +
        if (shared) volumes else emptyList()).distinct(), shared)
}

/** No cookies, credentials, WebView downloads or arbitrary input URLs. Verify the publisher bytes before extracting. */
internal fun WindowsLibrary.fetch(preset: WindowsPreset): WindowsProgram {
    try {
        return fetchArchive(preset, preset.url)
    } catch (e: ProgramException) {
        val mirror = preset.publisherMirror
        if (e.issue != ProgramIssue.DOWNLOAD || mirror == null) throw e
        return fetchArchive(preset, mirror)
    }
}

private fun WindowsLibrary.fetchArchive(preset: WindowsPreset, source: String): WindowsProgram {
    var url = URL(source)
    val hosts = setOf(url.host, "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    repeat(4) {
        checkProgram(url.protocol == "https" && url.host in hosts && url.userInfo == null &&
            (url.port == -1 || url.port == 443), ProgramIssue.DOWNLOAD)
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 9_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("User-Agent", "AstronomyResearchVessel/1 WindowsStore")
            val code = connection.responseCode
            android.util.Log.i("SpaceTraveler", "WINDOWS: publisher ${url.host} HTTP $code")
            when (code) {
                200 -> return connection.inputStream.buffered().use { installPreset(preset, it) }
                301, 302, 303, 307, 308 -> {
                    val location = connection.getHeaderField("Location") ?: throw ProgramException(ProgramIssue.DOWNLOAD)
                    url = URL(url, location)
                }
                else -> throw ProgramException(ProgramIssue.DOWNLOAD)
            }
        } catch (io: IOException) {
            android.util.Log.w("SpaceTraveler", "WINDOWS: publisher ${url.host} ${io.javaClass.simpleName}")
            throw ProgramException(ProgramIssue.DOWNLOAD)
        } finally {
            connection.disconnect()
        }
    }
    throw ProgramException(ProgramIssue.DOWNLOAD)
}
