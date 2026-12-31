package com.tacz.legacy.common.resource

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.resource.ResourceManager
import com.tacz.legacy.common.config.LegacyConfigManager
import java.io.File
import java.net.URI
import java.nio.file.FileSystemAlreadyExistsException
import java.nio.file.FileSystemException
import java.nio.file.FileSystems
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.concurrent.TimeUnit

internal data class ExportResult(
    val exported: Boolean,
    val skipped: Boolean,
    val targetDirectory: File,
    val backupDirectory: File?,
)

internal object DefaultGunPackExporter {
    internal const val DEFAULT_PACK_NAME: String = "tacz_default_gun"
    private const val RESOURCE_ROOT: String = "assets/tacz/custom/tacz_default_gun"

    internal fun exportIfNeeded(gameDirectory: File): ExportResult {
        val taczDirectory = File(gameDirectory, TACZLegacy.MOD_ID).apply { mkdirs() }
        val targetDirectory = File(taczDirectory, DEFAULT_PACK_NAME)
        val overwrite = LegacyConfigManager.shouldOverwriteDefaultPack()

        if (targetDirectory.exists() && !overwrite) {
            exportRegisteredResources(taczDirectory, overwrite)
            TACZGunPackRuntimeRegistry.reload(gameDirectory)
            return ExportResult(exported = false, skipped = true, targetDirectory = targetDirectory, backupDirectory = null)
        }

        targetDirectory.mkdirs()
        copyBundledPackTo(targetDirectory.toPath(), RESOURCE_ROOT, javaClass.classLoader)
        exportRegisteredResources(taczDirectory, overwrite)
        TACZGunPackRuntimeRegistry.reload(gameDirectory)
        return ExportResult(exported = true, skipped = false, targetDirectory = targetDirectory, backupDirectory = null)
    }

    private fun exportRegisteredResources(rootDirectory: File, overwrite: Boolean): Unit {
        ResourceManager.EXTRA_ENTRIES.forEach { entry ->
            val targetDirectory = File(rootDirectory, entry.extraDirName)
            if (targetDirectory.exists() && !overwrite) {
                return@forEach
            }
            targetDirectory.mkdirs()
            runCatching {
                copyBundledPackTo(targetDirectory.toPath(), entry.srcPath, entry.modMainClass.classLoader)
            }.onSuccess {
                TACZLegacy.logger.info(
                    "Exported registered gun pack resource {} from {} to {}.",
                    entry.srcPath,
                    entry.modMainClass.name,
                    targetDirectory,
                )
            }.onFailure { throwable ->
                TACZLegacy.logger.warn(
                    "Failed to export registered gun pack resource {} from {}.",
                    entry.srcPath,
                    entry.modMainClass.name,
                    throwable,
                )
            }
        }
    }

    private fun copyBundledPackTo(targetDirectory: Path, resourceRoot: String, classLoader: ClassLoader): Unit {
        val resourceUrl = classLoader.getResource(resourceRoot)
            ?: throw IllegalStateException("Unable to locate bundled default gun pack at $resourceRoot")

        when (resourceUrl.protocol) {
            "file" -> mirrorDirectory(Paths.get(resourceUrl.toURI()), targetDirectory, stamp = null)
            "jar" -> {
                val jarRootUri = URI.create(resourceUrl.toURI().toString().substringBefore("!"))
                // 여기서 새로 연 jar 파일시스템은 복사 후 닫는다(다른 곳에서 이미 열어 둔 것은 그대로 둔다)
                var openedHere = false
                val fileSystem = try {
                    FileSystems.newFileSystem(jarRootUri, emptyMap<String, Any>()).also { openedHere = true }
                } catch (_: FileSystemAlreadyExistsException) {
                    FileSystems.getFileSystem(jarRootUri)
                }
                try {
                    val jarFile = Paths.get(URI.create(jarRootUri.toString().removePrefix("jar:")))
                    mirrorDirectory(fileSystem.getPath("/$resourceRoot"), targetDirectory, stamp = wholeSeconds(Files.getLastModifiedTime(jarFile)))
                } finally {
                    if (openedHere) {
                        fileSystem.close()
                    }
                }
            }
            else -> throw IllegalStateException("Unsupported resource protocol: ${resourceUrl.protocol}")
        }
    }

    /**
     * [targetRoot]의 내용을 [sourceRoot]와 똑같이 만든다. 예전에는 시작할 때마다 전부 지우고 다시 복사했지만,
     * 이미 같은 파일은 그대로 두고 없는 파일은 지우므로 결과는 같다.
     *
     * 내보낸 파일의 수정 시각을 [stamp](모드 jar의 수정 시각)로 맞춰 두고, 크기와 시각이 같으면 같은 파일로 본다.
     * 사용자가 고친 파일은 시각이 달라지고, 모드를 바꾸면 jar의 시각이 달라져 다시 복사된다.
     * [stamp]가 null이면(개발 환경) 원본 파일 각각의 수정 시각을 쓴다.
     */
    internal fun mirrorDirectory(sourceRoot: Path, targetRoot: Path, stamp: FileTime?) {
        // 폴더 자리에 링크가 있으면 링크가 가리키는 곳을 건드리지 않고 링크만 지운다
        if (Files.isSymbolicLink(targetRoot)) {
            Files.delete(targetRoot)
        }
        try {
            mirrorChanged(sourceRoot, targetRoot, stamp)
        } catch (_: FileSystemException) {
            // 파일과 폴더의 이름이 겹치는 등 맞출 수 없는 상태면 예전처럼 지우고 새로 복사한다
            targetRoot.toFile().deleteRecursively()
            mirrorChanged(sourceRoot, targetRoot, stamp)
        }
    }

    private fun mirrorChanged(sourceRoot: Path, targetRoot: Path, stamp: FileTime?) {
        Files.createDirectories(targetRoot)
        val existing = HashMap<String, BasicFileAttributes>()
        val directories = ArrayList<Path>()
        Files.walkFileTree(targetRoot, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult = FileVisitResult.CONTINUE.also { directories.add(dir) }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult =
                FileVisitResult.CONTINUE.also { existing[relativeName(targetRoot, file)] = attrs }
        })
        val keptDirectories = HashSet<Path>()
        Files.walkFileTree(sourceRoot, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                val target = targetRoot.resolve(relativeName(sourceRoot, dir))
                keptDirectories.add(target.normalize())
                Files.createDirectories(target)
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                val name = relativeName(sourceRoot, file)
                val time = stamp ?: wholeSeconds(attrs.lastModifiedTime())
                val current = existing.remove(name)
                if (current == null || current.size() != attrs.size() || wholeSeconds(current.lastModifiedTime()) != time) {
                    val target = targetRoot.resolve(name)
                    Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING)
                    Files.setLastModifiedTime(target, time)
                }
                return FileVisitResult.CONTINUE
            }
        })
        existing.keys.forEach { Files.deleteIfExists(targetRoot.resolve(it)) }
        directories.asReversed().filterNot { it.normalize() in keptDirectories }.forEach(Files::deleteIfExists)
    }

    private fun relativeName(root: Path, path: Path): String = root.relativize(path).toString().replace('\\', '/').removeSuffix("/")

    /** 파일 시스템마다 저장하는 정밀도가 달라(FAT은 2초) 짝수 초로 맞춘다 */
    private fun wholeSeconds(time: FileTime): FileTime = FileTime.from(Math.floorDiv(time.to(TimeUnit.SECONDS), 2L) * 2L, TimeUnit.SECONDS)
}
