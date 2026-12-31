package com.spacetraveler.windows

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WindowsLibraryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val catalog get() = File("src/main/assets/windows")
    private val root get() = File(tmp.root, "private")
    private val library get() = WindowsLibrary(root)

    private fun install(preset: WindowsPreset) =
        File(catalog, preset.archiveName).inputStream().use { library.installPreset(preset, it) }

    private fun sample(): ByteArray {
        val preset = windowsPresets.first()
        return ZipFile(File(catalog, preset.archiveName)).use { zip ->
            zip.getInputStream(zip.getEntry(preset.member)).use { it.readBytes() }
        }
    }

    private fun expect(reason: ProgramIssue, block: () -> Unit) {
        try {
            block()
            fail("Expected $reason")
        } catch (expected: ProgramException) {
            assertEquals(reason, expected.issue)
        }
    }

    @Test fun catalogPayloadsAreInstallablePinnedAndPersistent() {
        assertTrue(windowsPresets.size >= 2)
        for (entry in windowsPresets) {
            assertTrue(entry.url.startsWith("https://"))
            val first = install(entry)
            assertEquals(entry.programHash, first.id)
            assertEquals(entry.name, first.title)
            assertEquals(first, install(entry))
            assertEquals(first, library.verified(first))
            assertEquals(entry, first.preset)
        }
        assertEquals(windowsPresets.size, library.list().size)
        assertEquals(windowsPresets.size, root.listFiles()!!.size)
    }

    @Test fun trustedMemberAndArchiveAreVerifiedIndependentlyBeforeCommit() {
        val entry = windowsPresets.first()
        expect(ProgramIssue.DAMAGED) { install(entry.copy(archiveHash = "bad")) }
        expect(ProgramIssue.MALFORMED) { install(entry.copy(member = "../outside")) }
        expect(ProgramIssue.DAMAGED) { install(entry.copy(member = "../outside.exe")) }
        expect(ProgramIssue.DAMAGED) { install(entry.copy(programHash = "bad")) }
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test fun importHasSeparateCopyAndNeverDeletesOriginal() {
        val folder = tmp.newFolder("import")
        val index = ExeIndex(listOf(folder))
        val file = File(folder, "计算器.ExE").apply { writeBytes(sample()) }
        val first = library.installLocal(index, file)
        assertNotEquals(file, first.executable)
        assertEquals(first, install(windowsPresets.first()))
        file.writeText("changed")
        assertEquals(first, library.verified(first))
        library.uninstall(first)
        assertEquals("changed", file.readText())
        assertFalse(first.executable.exists())
        assertTrue(library.list().isEmpty())
        val again = install(windowsPresets.first())
        assertNotEquals(first.installation, again.installation)
        expect(ProgramIssue.ACCESS) { library.uninstall(first) }
        assertEquals(again, library.verified(again))
    }

    @Test fun tamperedCopyDoesNotLaunchOrOverwriteAnotherProgram() {
        val first = install(windowsPresets.first())
        val other = install(windowsPresets.last())
        first.executable.writeBytes(first.executable.readBytes().apply { this[lastIndex] = (last() + 1).toByte() })
        expect(ProgramIssue.DAMAGED) { library.verified(first) }
        expect(ProgramIssue.DAMAGED) { install(windowsPresets.first()) }
        expect(ProgramIssue.ACCESS) { library.uninstall(first.copy(executable = other.executable)) }
        library.uninstall(first)
        assertEquals(other, library.verified(other))
    }

    @Test fun indexListsOneFolderWithDirectoriesFirstAndIgnoresUnrelatedFiles() {
        val folder = tmp.newFolder("inbox")
        val child = File(folder, "z").apply { mkdir() }
        File(child, "deep.exe").writeText("a")
        File(folder, "one.EXE").writeText("a")
        File(folder, "picture.jpg").writeText("b")
        val index = ExeIndex(listOf(folder, folder))
        assertEquals(1, index.roots.size)
        assertEquals(listOf("z", "one.EXE"), index.children(folder).map { it.file.name })
        assertEquals("deep.exe", index.children(child).single().file.name)
        expect(ProgramIssue.ACCESS) { index.children(tmp.root) }
        expect(ProgramIssue.ACCESS) { index.open(File(folder, "picture.jpg")).close() }
    }

    @Test fun indexRejectsParentTraversalAndLinks() {
        val folder = tmp.newFolder("allowed")
        val other = tmp.newFolder("allowed-more")
        val outside = File(other, "outside.exe").apply { writeBytes(sample()) }
        val index = ExeIndex(listOf(folder))
        expect(ProgramIssue.ACCESS) { index.open(outside).close() }
        expect(ProgramIssue.ACCESS) { index.open(File(folder, "../allowed-more/outside.exe")).close() }
        // Some Windows CI accounts cannot create symlinks. Parent and prefix checks above are unconditional.
        val link = File(folder, "shortcut.exe")
        if (runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess) {
            expect(ProgramIssue.ACCESS) { index.open(link).close() }
            assertTrue(index.children(folder).isEmpty())
        }
    }

    @Test fun invalidNamesAndFailedImportsLeaveNoInstallOrStagingEntry() {
        listOf(".exe", "a.exe.txt", "   .exe", "../a.exe", "a\u202e.exe", "a\n.exe", "a:b.exe").forEach {
            assertFalse(it, isExeName(it))
        }
        val inbox = tmp.newFolder("inbox")
        val source = File(inbox, "bad.exe").apply { writeText("MZ") }
        expect(ProgramIssue.MALFORMED) { library.installLocal(ExeIndex(listOf(inbox)), source) }
        assertTrue(root.listFiles().orEmpty().isEmpty())
        assertTrue(source.isFile)
    }

    @Test fun rejectsDllUnsupportedArchitectureClrInconsistentSectionAndUnmappedEntry() {
        val original = sample()
        val pe = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN).getInt(0x3c)
        val optional = pe + 24
        val table = optional + ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN).getShort(pe + 20)
        val blob = tmp.newFile("invalid.exe")
        fun change(reason: ProgramIssue, modify: ByteBuffer.() -> Unit) {
            blob.writeBytes(ByteBuffer.wrap(original.clone()).order(ByteOrder.LITTLE_ENDIAN).apply(modify).array())
            expect(reason) { validatePortableExecutable(blob) }
        }
        change(ProgramIssue.MALFORMED) { putInt(0x3c, Int.MAX_VALUE) }
        change(ProgramIssue.ARCHITECTURE) { putShort(pe + 4, 0x8664.toShort()) }
        change(ProgramIssue.ARCHITECTURE) { putShort(optional, 0x20b) }
        change(ProgramIssue.MALFORMED) { putShort(pe + 22, 0x2002) }
        change(ProgramIssue.MALFORMED) { putInt(optional + 16, 1) }
        change(ProgramIssue.MALFORMED) { putInt(table + 20, Int.MAX_VALUE) }
        change(ProgramIssue.ARCHITECTURE) { putInt(optional + 96 + 14 * 8, 1) }
    }

    @Test fun streamLimitAppliesBeforeCommittingOverflowingChunk() {
        val sink = java.io.ByteArrayOutputStream()
        expect(ProgramIssue.SIZE) { byteArrayOf(1, 2, 3).inputStream().copyProgramTo(sink, 2) }
        assertEquals(0, sink.size())
    }
}
