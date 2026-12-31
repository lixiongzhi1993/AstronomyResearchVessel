package com.spacetraveler.windows

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.ZipFile

/** A catalog entry pins both the publisher's archive and the only member that may be installed. */
internal data class WindowsPreset(
    val name: String,
    val publisher: String,
    val url: String,
    val member: String,
    val archiveHash: String,
    val programHash: String,
    val publisherMirror: String? = null,
) {
    val archiveName: String get() = url.substringAfterLast('/')
    val exeName: String get() = member.substringAfterLast('/')
}

/** Only portable builds verified with the bundled interpreter are promoted in the app store. */
internal val windowsPresets = listOf(
    WindowsPreset(
        "Excalibur", "Dave Bernazzani · 3.XX-10",
        "https://github.com/wavemotion-dave/Excalibur/releases/download/3.XX-10/Excalibur-3-XX-10.zip",
        "Excalibur-3-XX-10/Excal32.exe",
        "101ed3d944d57059797088366d9e8bdda4b85e95e0cdab71955efa68c67d7f90",
        "df24750d7dd5d591652781fe00240eadf6afd17cb8ca8f12bda6efa5d76d527b",
        "https://api.github.com/repos/wavemotion-dave/Excalibur/releases/assets/450145213",
    ),
    WindowsPreset(
        "Metapad", "Alexander Davidson · 3.0 LE",
        "https://liquidninja.com/metapad/downloads/mpad30LE.zip",
        "metapad.exe",
        "9eb97d495ffd017472b1d640fb7f1b79625ac10c7b89a90f5c4778908a013683",
        "79c9102c4bb1e082fc1e8572454950bac6b60d90244aefdd967e1eeb09225490",
    ),
)

/** System apps are declared separately by TabletAppId and can never become WindowsProgram entries. */
internal data class WindowsProgram(
    val id: String,
    val fileName: String,
    val size: Long,
    val installation: String,
    val executable: File,
) {
    val preset: WindowsPreset? get() = windowsPresets.find { it.programHash == id }
    val title: String get() = preset?.name ?: fileName.dropLast(4)
}

/** User-facing failures are translated at the tablet, never expose local exception messages. */
internal enum class ProgramIssue {
    ACCESS, SIZE, MALFORMED, ARCHITECTURE, DAMAGED, DOWNLOAD, STORAGE, UNAVAILABLE, INCOMPATIBLE,
    WINDOW, TIMEOUT, BUSY, INSTALL_SOURCE,
}

internal class ProgramException(val issue: ProgramIssue) : Exception(issue.name)

internal fun checkProgram(ok: Boolean, issue: ProgramIssue) {
    if (!ok) throw ProgramException(issue)
}

/** Bounds the copy before a renderer is allowed to allocate guest memory. */
internal const val MAX_PROGRAM_BYTES = 32L * 1024 * 1024
private const val MAX_ARCHIVE_BYTES = 4L * 1024 * 1024

/** Stream without loading the executable or archive into the main process heap. */
internal fun InputStream.copyProgramTo(output: OutputStream, limit: Long = MAX_PROGRAM_BYTES): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        total += count
        checkProgram(total <= limit, ProgramIssue.SIZE)
        digest.update(buffer, 0, count)
        output.write(buffer, 0, count)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** Checks MZ, COFF, PE32, executable flags, section extents and entry point in the private copy. */
internal fun validatePortableExecutable(file: File) = RandomAccessFile(file, "r").use { input ->
    val length = input.length()
    fun valid(condition: Boolean) = checkProgram(condition, ProgramIssue.MALFORMED)
    fun word(offset: Long): Int {
        valid(offset in 0..length - 2L)
        input.seek(offset)
        return input.readUnsignedByte() or (input.readUnsignedByte() shl 8)
    }
    fun dword(offset: Long) = word(offset).toLong() or (word(offset + 2).toLong() shl 16)

    checkProgram(length <= MAX_PROGRAM_BYTES, ProgramIssue.SIZE)
    valid(word(0) == 0x5a4d)
    val pe = dword(0x3c)
    valid(pe >= 64 && pe + 24 <= length && dword(pe) == 0x4550L)
    val optional = pe + 24
    val sectionCount = word(pe + 6)
    val optionalSize = word(pe + 20)
    val flags = word(pe + 22)
    checkProgram(word(pe + 4) == 0x14c && word(optional) == 0x10b, ProgramIssue.ARCHITECTURE)
    valid(flags and 2 != 0 && flags and 0x2000 == 0 && optionalSize >= 96 && sectionCount in 1..96)
    val sections = optional + optionalSize
    val headers = dword(optional + 60)
    val entry = dword(optional + 16)
    val imageSize = dword(optional + 56)
    valid(headers in (sections + 40L * sectionCount)..length)
    valid(entry in 1 until imageSize && imageSize in headers..(128L * 1024 * 1024))
    checkProgram(word(optional + 68) in 2..3, ProgramIssue.ARCHITECTURE)
    val directories = dword(optional + 92)
    valid(directories <= (optionalSize - 96) / 8)
    // CLR-only and mixed-mode binaries require a runtime that is not present in this VM.
    if (directories > 14) checkProgram(dword(optional + 96 + 14 * 8) == 0L, ProgramIssue.ARCHITECTURE)
    var hasCode = false
    repeat(sectionCount) { index ->
        val section = sections + index * 40L
        val rva = dword(section + 12)
        val size = dword(section + 16)
        val raw = dword(section + 20)
        val span = maxOf(dword(section + 8), size)
        valid(rva + span <= imageSize)
        if (size > 0L) valid(raw >= headers && raw + size <= length)
        if (entry in rva until rva + size && dword(section + 36) and 0x20000000L != 0L) hasCode = true
    }
    valid(hasCode)
}

/** Downloaded paths never determine an extraction target. Only the catalog member is read. */
internal fun unpackPreset(preset: WindowsPreset, archive: File, stream: InputStream, program: File) {
    val archiveHash = archive.outputStream().use { stream.copyProgramTo(it, MAX_ARCHIVE_BYTES) }
    checkProgram(archiveHash == preset.archiveHash, ProgramIssue.DAMAGED)
    ZipFile(archive).use { zip ->
        val entry = zip.getEntry(preset.member) ?: throw ProgramException(ProgramIssue.DAMAGED)
        checkProgram(!entry.isDirectory && entry.size in 1..MAX_PROGRAM_BYTES, ProgramIssue.SIZE)
        val hash = zip.getInputStream(entry).use { input -> program.outputStream().use { input.copyProgramTo(it) } }
        checkProgram(hash == preset.programHash, ProgramIssue.DAMAGED)
    }
}
