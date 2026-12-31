package com.tacz.legacy.client.resource

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackAssetIndexTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun directory(name: String, vararg files: Pair<String, String>): File = folder.newFolder(name).also { root ->
        files.forEach { (path, text) -> root.resolve(path).apply { parentFile.mkdirs() }.writeText(text) }
    }

    private fun zip(name: String, vararg files: Pair<String, String>): File = folder.newFile(name).also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            files.forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun build(
        vararg packs: File,
        models: Set<String> = emptySet(),
        textures: Set<String> = emptySet(),
        animations: Set<String> = emptySet(),
        scripts: Set<String> = emptySet(),
    ): PackAssetIndex {
        fun ids(names: Set<String>) = names.mapTo(LinkedHashSet(), ::ResourceLocation)
        return PackAssetIndex.build(packs.toList(), TACZClientAssetManager.ClientAssetLoadPlan(ids(models), ids(textures), ids(animations), ids(scripts)))
    }

    private fun Map<ResourceLocation, PackAsset>.text(id: String): String? = this[ResourceLocation(id)]?.readText()

    @Test
    fun `the first pack wins for folders and zips`() {
        val first = zip("first.zip", "assets/pack/geo_models/gun/a.json" to "zip a")
        val second = directory(
            "second",
            "assets/pack/geo_models/gun/a.json" to "folder a",
            "assets/pack/geo_models/gun/b.json" to "folder b",
            "assets/pack/textures/gun/a.png" to "texture",
            "assets/pack/scripts/s.lua" to "script",
        )
        val index = build(
            first, second,
            models = setOf("pack:gun/a", "pack:gun/b", "pack:gun/missing"), textures = setOf("pack:textures/gun/a.png"), scripts = setOf("pack:s"),
        )
        assertEquals("zip a", index.models.text("pack:gun/a"))
        assertEquals("folder b", index.models.text("pack:gun/b"))
        assertEquals(2, index.models.size)
        assertEquals("texture", index.textures.text("pack:textures/gun/a.png"))
        assertEquals("script", index.scripts.text("pack:s"))
    }

    @Test
    fun `bedrock animations are used before gltf only inside the same pack`() {
        val first = directory("first", "assets/pack/animations/a.gltf" to "gltf 1", "assets/pack/animations/b.gltf" to "gltf b", "assets/pack/animations/b.animation.json" to "json b")
        val second = zip("second.zip", "assets/pack/animations/a.animation.json" to "json 2")
        val index = build(first, second, animations = setOf("pack:a", "pack:b"))
        assertEquals("gltf 1", index.animations.text("pack:a"))
        assertEquals("json b", index.animations.text("pack:b"))
    }

    @Test
    fun `other files of the same pack can be opened`() {
        val pack = zip("pack.zip", "assets/pack/animations/a.gltf" to "gltf", "assets/pack/animations/a.bin" to "buffer")
        val asset = build(pack, animations = setOf("pack:a")).animations.getValue(ResourceLocation("pack:a"))
        assertEquals("buffer", asset.sibling("assets/pack/animations/a.bin")?.readText())
        assertNull(asset.sibling("assets/pack/animations/none.bin"))
    }

    @Test
    fun `broken and missing packs are skipped`() {
        val broken = folder.newFile("broken.zip").apply { writeText("not a zip") }
        val good = directory("good", "assets/pack/scripts/s.lua" to "script")
        assertEquals("script", build(broken, File(folder.root, "none"), good, scripts = setOf("pack:s")).scripts.text("pack:s"))
    }

    @Test
    fun `files in the mod itself are used last`() {
        val id = "tacz:lang/en_us.lang"
        val pack = directory("pack", "assets/tacz/$id".replace("tacz:", "") to "from pack")
        assertEquals("from pack", build(pack, textures = setOf(id)).textures.text(id))
        assertTrue(build(textures = setOf(id)).textures.text(id).orEmpty().length > "from pack".length)
    }
}
