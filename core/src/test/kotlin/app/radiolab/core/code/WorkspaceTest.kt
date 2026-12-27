package app.radiolab.core.code

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WorkspaceTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var w: Workspace
    private var clock = 1000L

    @Before fun open() { w = Workspace(folder.root) { clock } }

    private fun refused(problem: WorkspaceProblem, block: () -> Unit) = assertEquals(problem, assertThrows(WorkspaceException::class.java, block).problem)

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> for ((n, t) in entries) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray().let(::ByteArrayInputStream)

    @Test fun createsReadsAndWrites() {
        w.create("First", mapOf("main.py" to "print(1)\n", "lib/a.py" to "x = 1"))
        assertEquals(listOf("lib", "lib/a.py", "results", "main.py"), w.files("First").map { it.path })
        w.writeText("First", "main.py", "print(2)\r\n")
        assertEquals("print(2)\n", w.readText("First", "main.py"))
        assertEquals(listOf("First"), w.projects().map { it.name })
        refused(WorkspaceProblem.EXISTS) { w.create("First") }
        assertFalse(File(folder.root, "projects/First").list()!!.any { it.endsWith(".tmp") })
    }

    @Test fun namesAndPathsCannotLeaveTheProject() {
        w.create("P")
        for (n in listOf("", " ", "..", ".hidden", "a/b", "a\\b", "x".repeat(81), "a\u0000", "a:b")) refused(WorkspaceProblem.INVALID_NAME) { w.create(n) }
        for (p in listOf("../x", "a/../../x", "/etc/passwd", "a//b", "..")) refused(WorkspaceProblem.INVALID_NAME) { w.writeText("P", p, "") }
        Files.createSymbolicLink(File(w.directory("P"), "link").toPath(), folder.root.toPath())
        refused(WorkspaceProblem.INVALID_NAME) { w.writeText("P", "link/x", "") }
        assertFalse(w.files("P").any { it.path == "link" })
    }

    @Test fun deletingAProjectDoesNotFollowLinks() {
        val outside = folder.newFile("precious.txt").apply { writeText("keep") }
        w.create("P")
        Files.createSymbolicLink(File(w.directory("P"), "link").toPath(), folder.root.toPath())
        w.delete("P")
        assertFalse(w.exists("P"))
        assertEquals("keep", outside.readText())
    }

    @Test fun renamesAndDuplicates() {
        w.create("A", mapOf("main.py" to "1"))
        w.snapshot("A", "main.py", "0")
        assertEquals("A 2", w.duplicate("A"))
        assertEquals("1", w.readText("A 2", "main.py"))
        refused(WorkspaceProblem.EXISTS) { w.rename("A", "A 2") }
        w.rename("A", "B")
        assertEquals(1, w.history("B", "main.py").size)
        assertEquals("test.py", w.renameFile("B", "main.py", "test.py"))
        assertEquals(1, w.history("B", "test.py").size)
        w.deleteFile("B", "test.py")
        refused(WorkspaceProblem.NOT_FOUND) { w.readText("B", "test.py") }
    }

    @Test fun historyKeepsDistinctVersionsUpToALimit() {
        w.create("P", mapOf("main.py" to ""))
        repeat(60) { w.snapshot("P", "main.py", "v$it"); w.snapshot("P", "main.py", "v$it") }
        val h = w.history("P", "main.py")
        assertEquals(Workspace.MAX_VERSIONS, h.size)
        assertEquals("v59", w.version("P", "main.py", h.first().savedMillis))
        assertEquals("v20", w.version("P", "main.py", h.last().savedMillis))
    }

    @Test fun archivesRoundTrip() {
        w.create("Lab", mapOf("main.py" to "è = 1", "lib/a.py" to "x"))
        val out = ByteArrayOutputStream()
        w.exportZip("Lab", out)
        val name = w.importZip(ByteArrayInputStream(out.toByteArray()), "download.zip")
        assertEquals("Lab 2", name)
        assertEquals("è = 1", w.readText(name, "main.py"))
        assertEquals(w.files("Lab").map { it.path }, w.files(name).map { it.path })
        assertEquals("loose", w.importZip(zip("a.py" to "1", "b.py" to "2"), "loose.zip"))
    }

    @Test fun aBundleSaysHowToRepeatTheWork() {
        w.create("Lab", mapOf("main.py" to "abc", "results/a.csv" to "x"))
        fun bundle(name: String) = ByteArrayOutputStream().also { w.exportBundle(name, it, mapOf("app" to "9.9", "packages" to mapOf("numpy" to "1.23.3"))) }.toByteArray()
        val name = w.importZip(ByteArrayInputStream(bundle("Lab")), "b.zip")
        val sums = w.readText(name, "reproduce/SHA256SUMS")
        assertTrue(sums, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad  main.py\n" in sums && "  results/a.csv\n" in sums)
        assertTrue("\"numpy\": \"1.23.3\"" in w.readText(name, "reproduce/environment.json"))
        // Exported again, it does not describe its own description.
        val again = w.importZip(ByteArrayInputStream(bundle(name)), "c.zip")
        assertEquals(w.files(name).map { it.path }, w.files(again).map { it.path })
        assertEquals(sums, w.readText(again, "reproduce/SHA256SUMS"))
    }

    @Test fun hostileArchivesLeaveNothing() {
        for (n in listOf("../evil.py", "a/../../evil.py", "/evil.py", "..\\evil.py", "C:/evil.py"))
            refused(WorkspaceProblem.BAD_ARCHIVE) { w.importZip(zip("ok.py" to "1", n to "x"), "z.zip") }
        refused(WorkspaceProblem.BAD_ARCHIVE) { w.importZip(ByteArrayInputStream("not a zip".toByteArray()), "z.zip") }
        assertTrue(w.projects().isEmpty())
        assertFalse(folder.root.walk().any { it.name.contains("evil") || it.name.startsWith("import-") })
    }

    @Test fun importedFilesGetAFreeName() {
        w.create("P", mapOf("a.csv" to "1"))
        assertEquals("a-2.csv", w.importFile("P", "a.csv", ByteArrayInputStream("2".toByteArray())))
        assertEquals("etc_passwd", w.importFile("P", "../etc:passwd", ByteArrayInputStream(ByteArray(1))))
        refused(WorkspaceProblem.NOT_TEXT) { w.readText("P", "etc_passwd") }
    }

    @Test fun aCopyTakesAFreeName() {
        w.create("P", mapOf("a.b/LICENSE" to "l", "main.py" to "x", "main-2.py" to "y"))
        assertEquals("main-3.py", w.duplicateFile("P", "main.py"))
        assertEquals("x", w.readText("P", "main-3.py"))
        assertEquals("a.b/LICENSE-2", w.duplicateFile("P", "a.b/LICENSE"))
        refused(WorkspaceProblem.NOT_FOUND) { w.duplicateFile("P", "a.b") }
    }
}
