package com.spacetraveler.windows

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Private installs. Commit an entire directory once, after verifying the staged bytes. IO thread only. */
internal class WindowsLibrary(private val root: File) {
    private val hashName = Regex("[0-9a-f]{64}")
    private val programName = "program.exe"
    private val manifestName = "program.dat"

    /** No absolute source path survives installation. Each installation gets a distinct WebView origin. */
    private fun read(directory: File): WindowsProgram? {
        if (!hashName.matches(directory.name) || Files.isSymbolicLink(directory.toPath())) return null
        val program = File(directory, programName)
        val manifest = File(directory, manifestName)
        if (!Files.isRegularFile(program.toPath(), LinkOption.NOFOLLOW_LINKS) ||
            !Files.isRegularFile(manifest.toPath(), LinkOption.NOFOLLOW_LINKS)
        ) return null
        return runCatching {
            DataInputStream(manifest.inputStream()).use {
                val install = UUID.fromString(it.readUTF()).toString()
                val name = it.readUTF()
                val size = it.readLong()
                if (size !in 1..MAX_PROGRAM_BYTES || !isExeName(name)) return null
                WindowsProgram(directory.name, name, size, install, program)
            }
        }.getOrNull()
    }

    /** Excludes interrupted writes and incomplete removals, keeps corrupt payloads removable. */
    fun list(): List<WindowsProgram> =
        root.listFiles().orEmpty().mapNotNull(::read)
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { program: WindowsProgram -> program.title }
                .thenBy { it.id })

    /** Re-check before each launch, including after an app update or an interrupted copy. */
    fun verified(program: WindowsProgram): WindowsProgram {
        val saved = read(File(root, program.id))
        checkProgram(saved == program && program.executable.length() == program.size, ProgramIssue.DAMAGED)
        val hash = program.executable.inputStream().use { it.copyProgramTo(Discard) }
        checkProgram(hash == program.id, ProgramIssue.DAMAGED)
        validatePortableExecutable(program.executable)
        return program
    }

    fun installLocal(index: ExeIndex, file: File): WindowsProgram = install(file.name) { _, program ->
        index.open(file).use { input -> program.outputStream().use { input.copyProgramTo(it) } }
    }

    fun installPreset(preset: WindowsPreset, input: InputStream): WindowsProgram =
        install(preset.exeName) { folder, program ->
            val archive = File(folder, "install.zip")
            unpackPreset(preset, archive, input, program)
            Files.delete(archive.toPath())
            preset.programHash
        }

    /** A failed copy or duplicate can never replace a known working install. */
    private fun install(name: String, write: (File, File) -> String): WindowsProgram {
        checkProgram(isExeName(name), ProgramIssue.MALFORMED)
        checkProgram(root.isDirectory || root.mkdirs(), ProgramIssue.STORAGE)
        val folder = Files.createTempDirectory(root.toPath(), ".install-").toFile()
        try {
            val program = File(folder, programName)
            val hash = write(folder, program)
            validatePortableExecutable(program)
            val target = File(root, hash)
            DataOutputStream(File(folder, manifestName).outputStream()).use {
                it.writeUTF(UUID.randomUUID().toString())
                it.writeUTF(name)
                it.writeLong(program.length())
            }
            synchronized(commitLock) {
                read(target)?.let { return verified(it) }
                Files.move(folder.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                return read(target) ?: throw ProgramException(ProgramIssue.STORAGE)
            }
        } finally {
            if (folder.exists()) discardStaging(folder)
        }
    }

    /** Remove only files owned by the private install. Never delete the player's import source. */
    fun uninstall(program: WindowsProgram) = synchronized(commitLock) {
        checkProgram(hashName.matches(program.id), ProgramIssue.ACCESS)
        val folder = File(root, program.id)
        checkProgram(read(folder) == program, ProgramIssue.ACCESS)
        val bin = File(root, ".removed-" + UUID.randomUUID())
        Files.move(folder.toPath(), bin.toPath(), StandardCopyOption.ATOMIC_MOVE)
        discardStaging(bin)
    }

    private fun discardStaging(folder: File) {
        listOf(manifestName, programName, "install.zip").forEach { File(folder, it).delete() }
        folder.delete()
    }

    private object Discard : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    private companion object {
        val commitLock = Any()
    }
}

/** Single path component, also used as the guest's display name. No invisible bidi overrides. */
internal fun isExeName(name: String): Boolean =
    name.length in 5..255 && name.dropLast(4).isNotBlank() && name.endsWith(".exe", ignoreCase = true) &&
        name.none { it.isISOControl() || it in "/\\:*?\"<>|" || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }

/** Read one selected directory at a time. Restrict traversal and final opens to the same Android roots. */
internal class ExeIndex(allowedRoots: List<File>) {
    val roots = allowedRoots.mapNotNull { runCatching { it.canonicalFile }.getOrNull() }.distinct()

    private fun accessible(file: File): File {
        val normalized = file.absoluteFile.toPath().normalize()
        val canonical = file.canonicalFile
        checkProgram(
            normalized == canonical.toPath() && roots.any { normalized.startsWith(it.toPath()) },
            ProgramIssue.ACCESS,
        )
        return canonical
    }

    /** Folders first, then portable candidates. Skip links, device files and unrelated personal documents. */
    fun children(directory: File): List<ExeEntry> {
        val safe = accessible(directory)
        checkProgram(safe.isDirectory, ProgramIssue.ACCESS)
        val items = mutableListOf<ExeEntry>()
        Files.newDirectoryStream(safe.toPath()).use { stream ->
            for (path in stream) {
                val folder = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                if (folder || (isExeName(path.fileName.toString()) &&
                        Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                ) {
                    items += ExeEntry(path.toFile(), folder)
                }
            }
        }
        return items.sortedWith(compareByDescending<ExeEntry> { it.folder }.thenBy { it.file.name.lowercase() })
    }

    /** Revalidate at confirmation time. Files under shared storage can change while a prompt is open. */
    fun open(file: File): InputStream {
        val safe = accessible(file)
        checkProgram(isExeName(safe.name) && Files.isRegularFile(safe.toPath(), LinkOption.NOFOLLOW_LINKS),
            ProgramIssue.ACCESS)
        checkProgram(safe.length() <= MAX_PROGRAM_BYTES, ProgramIssue.SIZE)
        return Files.newInputStream(safe.toPath(), LinkOption.NOFOLLOW_LINKS)
    }
}

internal data class ExeEntry(val file: File, val folder: Boolean)
