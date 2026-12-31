package com.tacz.legacy.common.resource

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DefaultGunPackExporterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val source: File by lazy {
        folder.newFolder("source").apply {
            resolve("a.json").writeText("a")
            resolve("sub/deep").mkdirs()
            resolve("sub/deep/b.json").writeText("bb")
        }
    }
    private val target: File by lazy { folder.root.resolve("target") }
    private val stamp: FileTime = FileTime.fromMillis(1_700_000_000_000L)

    private fun mirror(time: FileTime? = stamp) = DefaultGunPackExporter.mirrorDirectory(source.toPath(), target.toPath(), time)

    private fun contents(root: File): Map<String, String> =
        root.walkTopDown().filter { it != root }.associate { it.relativeTo(root).invariantSeparatorsPath to if (it.isFile) it.readText() else "<dir>" }

    @Test
    fun `copies everything the first time and nothing the second time`() {
        mirror()
        assertEquals(contents(source), contents(target))

        // 크기와 시각이 같으면 내용을 읽지 않으므로, 바꿔 둔 내용이 남아 있으면 다시 복사하지 않은 것이다
        val file = target.resolve("a.json")
        file.writeText("x")
        Files.setLastModifiedTime(file.toPath(), stamp)
        mirror()
        assertEquals("x", file.readText())
    }

    @Test
    fun `restores edited files and removes files that are not in the pack`() {
        mirror()
        target.resolve("a.json").writeText("c")
        target.resolve("sub/deep/b.json").delete()
        target.resolve("extra/more").mkdirs()
        target.resolve("extra/more/c.json").writeText("c")
        target.resolve("sub/d.json").writeText("d")
        mirror()
        assertEquals(contents(source), contents(target))
    }

    @Test
    fun `a different mod file is copied again even when the size is the same`() {
        mirror()
        source.resolve("a.json").writeText("z")
        mirror(FileTime.fromMillis(stamp.toMillis() + 60_000L))
        assertEquals("z", target.resolve("a.json").readText())
    }

    @Test
    fun `without a stamp the time of each file is used`() {
        mirror(null)
        source.resolve("a.json").apply {
            writeText("z")
            setLastModified(stamp.toMillis())
        }
        mirror(null)
        assertEquals(contents(source), contents(target))
    }

    @Test
    fun `files and folders with swapped names are replaced`() {
        target.resolve("a.json/inner").mkdirs()
        target.resolve("a.json/inner/x").writeText("x")
        target.resolve("sub").writeText("not a folder")
        mirror()
        assertEquals(contents(source), contents(target))
    }

    @Test
    fun `a link is replaced without touching what it points to`() {
        val linked = folder.newFolder("linked").apply { resolve("mine.txt").writeText("mine") }
        Files.createSymbolicLink(target.toPath(), linked.toPath())
        mirror()
        assertFalse(Files.isSymbolicLink(target.toPath()))
        assertEquals(contents(source), contents(target))
        assertTrue(linked.resolve("mine.txt").isFile)
        assertEquals(1, linked.list()?.size)
    }
}
