package com.tacz.legacy.client.resource

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.resource.pojo.animation.bedrock.BedrockAnimationFile
import java.io.File
import java.io.InputStream
import java.lang.ref.WeakReference
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import net.minecraft.util.ResourceLocation

/** 枪包文件夹、枪包 zip 或模组自带资源里的一个文件，使用时才打开 */
internal class PackAsset private constructor(private val source: File?, private val zip: Boolean, val path: String) {
    fun <T> read(block: (InputStream) -> T): T = when {
        source == null -> requireNotNull(openClasspath(path)) { "Missing resource $path" }.use(block)
        zip -> ZipFile(source).use { file ->
            val entry = requireNotNull(file.getEntry(path)) { "Missing $path in ${source.name}" }
            file.getInputStream(entry).use(block)
        }
        else -> Files.newInputStream(source.toPath().resolve(path)).use(block)
    }

    fun readBytes(): ByteArray = read(InputStream::readBytes)

    fun readText(): String = String(readBytes(), StandardCharsets.UTF_8)

    /** 同一个枪包里的另一个文件；没有时为 null */
    fun sibling(otherPath: String): PackAsset? = PackAsset(source, zip, otherPath).takeIf { asset ->
        runCatching { asset.read { } }.isSuccess
    }

    override fun toString(): String = "$path (${source?.name ?: "mod resources"})"

    /** 查找文件用的枪包；zip 在查找期间保持打开 */
    internal class Pack private constructor(private val source: File, private val zip: ZipFile?) : AutoCloseable {
        fun find(path: String): PackAsset? {
            val exists = if (zip != null) zip.getEntry(path) != null else Files.isRegularFile(source.toPath().resolve(path))
            return if (exists) PackAsset(source, zip != null, path) else null
        }

        override fun close() {
            zip?.close()
        }

        internal companion object {
            fun open(file: File): Pack? = when {
                file.isDirectory -> Pack(file, null)
                file.isFile && file.name.endsWith(".zip", ignoreCase = true) -> try {
                    Pack(file, ZipFile(file))
                } catch (exception: Exception) {
                    TACZLegacy.logger.warn("Failed to open pack zip: {}", file.name, exception)
                    null
                }
                else -> null
            }
        }
    }

    internal companion object {
        fun onClasspath(path: String): PackAsset? = openClasspath(path)?.use { PackAsset(null, false, path) }

        private fun openClasspath(path: String): InputStream? = PackAsset::class.java.classLoader.getResourceAsStream(path)
    }
}

/**
 * 显示文件引用的模型、贴图、动画和脚本分别在哪个枪包里。
 *
 * 读取枪包时只查找位置，内容在第一次使用时才读取：几十把枪里一次游戏通常只会看到几把，
 * 全部读进来既慢又占内存。同一个文件在几个枪包里都有时，用排在前面的枪包，最后才是模组自带的资源。
 */
internal class PackAssetIndex private constructor(
    val models: Map<ResourceLocation, PackAsset>,
    val textures: Map<ResourceLocation, PackAsset>,
    val animations: Map<ResourceLocation, PackAsset>,
    val scripts: Map<ResourceLocation, PackAsset>,
) {
    /** 几十把枪共用的默认动画，正在使用时不重复读取 */
    val sharedAnimations: MutableMap<ResourceLocation, WeakReference<BedrockAnimationFile>> = ConcurrentHashMap()

    internal companion object {
        val EMPTY: PackAssetIndex = PackAssetIndex(emptyMap(), emptyMap(), emptyMap(), emptyMap())

        fun build(packs: List<File>, plan: TACZClientAssetManager.ClientAssetLoadPlan): PackAssetIndex {
            val opened = packs.mapNotNull(PackAsset.Pack::open)
            try {
                /** 同一个枪包里按 [paths] 的顺序优先 */
                fun locate(ids: Set<ResourceLocation>, paths: (ResourceLocation) -> List<String>): Map<ResourceLocation, PackAsset> {
                    val found = LinkedHashMap<ResourceLocation, PackAsset>()
                    ids.forEach { id ->
                        val candidates = paths(id)
                        val asset = opened.firstNotNullOfOrNull { pack -> candidates.firstNotNullOfOrNull(pack::find) }
                            ?: candidates.firstNotNullOfOrNull(PackAsset::onClasspath)
                        if (asset != null) {
                            found[id] = asset
                        }
                    }
                    return found
                }
                return PackAssetIndex(
                    models = locate(plan.models) { listOf("assets/${it.namespace}/geo_models/${it.path}.json") },
                    // 贴图 ID 已经是完整路径：tacz:textures/gun/uv/ak47.png
                    textures = locate(plan.textures) { listOf("assets/${it.namespace}/${it.path}") },
                    animations = locate(plan.animations) {
                        listOf("assets/${it.namespace}/animations/${it.path}.animation.json", "assets/${it.namespace}/animations/${it.path}$GLTF_SUFFIX")
                    },
                    scripts = locate(plan.scripts) { listOf("assets/${it.namespace}/scripts/${it.path}.lua") },
                )
            } finally {
                opened.forEach(PackAsset.Pack::close)
            }
        }

        const val GLTF_SUFFIX: String = ".gltf"
    }
}
