package com.tacz.legacy.common.config

import com.tacz.legacy.TACZLegacy
import net.minecraftforge.common.config.Configuration
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent
import net.minecraftforge.fml.relauncher.Side
import java.io.File

/** /tacz config 명령으로 바꿀 수 있는 서버 설정 */
internal enum class ServerToggleKey(
    internal val translationKey: String,
    internal val option: BooleanOption<ServerConfigValues>,
) {
    DEFAULT_TABLE_LIMIT("commands.tacz.config.default_table_limit", ConfigDefinitions.ENABLE_TABLE_FILTER),
    SERVER_SHOOT_NETWORK_CHECK("commands.tacz.config.server_shoot_network_check", ConfigDefinitions.SERVER_SHOOT_NETWORK_CHECK),
    SERVER_SHOOT_COOLDOWN_CHECK("commands.tacz.config.server_shoot_cooldown_check", ConfigDefinitions.SERVER_SHOOT_COOLDOWN_CHECK),
}

internal object LegacyConfigManager {
    internal const val CONFIG_SUBDIR: String = "tacz"
    internal const val PRELOAD_FILE_NAME: String = "tacz-pre.cfg"
    internal const val COMMON_FILE_NAME: String = "tacz-common.cfg"
    internal const val CLIENT_FILE_NAME: String = "tacz-client.cfg"
    internal const val SERVER_FILE_NAME: String = "tacz-server.cfg"

    internal val preload: PreloadConfigValues = PreloadConfigValues()
    internal val common: CommonConfigValues = CommonConfigValues()
    internal val client: ClientConfigValues = ClientConfigValues()
    internal val server: ServerConfigValues = ServerConfigValues()

    private var baseConfigDirectory: File? = null
    private var modConfigDirectory: File? = null
    private var gameDirectory: File? = null
    private var lastLoadedSide: Side = Side.SERVER

    private val DEFAULT_PRELOAD: PreloadConfigValues = PreloadConfigValues()
    private val DEFAULT_COMMON: CommonConfigValues = CommonConfigValues()
    private val DEFAULT_CLIENT: ClientConfigValues = ClientConfigValues()
    private val DEFAULT_SERVER: ServerConfigValues = ServerConfigValues()

    private var preloadConfig: Configuration? = null
    private var commonConfig: Configuration? = null
    private var clientConfig: Configuration? = null
    private var serverConfig: Configuration? = null

    internal fun loadPreloadConfig(configDirectory: File): Unit {
        baseConfigDirectory = configDirectory
        modConfigDirectory = File(configDirectory, CONFIG_SUBDIR).apply { mkdirs() }
        val cfg = Configuration(File(modConfigDirectory, PRELOAD_FILE_NAME))
        preloadConfig = cfg
        loadFile(cfg, "preload", fromDisk = true) {
            cfg.addCustomCategoryComment("gunpack", ConfigDefinitions.PRELOAD_GUNPACK_CATEGORY_COMMENT)
            ConfigDefinitions.PRELOAD.forEach { it.load(cfg, preload, DEFAULT_PRELOAD) }
        }
    }

    internal fun loadMainConfigs(event: FMLPreInitializationEvent): Unit {
        val configDir = modConfigDirectory ?: File(event.modConfigurationDirectory, CONFIG_SUBDIR).apply { mkdirs() }
        modConfigDirectory = configDir
        baseConfigDirectory = event.modConfigurationDirectory
        gameDirectory = event.modConfigurationDirectory.parentFile
        lastLoadedSide = event.side

        loadCommonConfig(Configuration(File(configDir, COMMON_FILE_NAME)))
        loadClientConfig(Configuration(File(configDir, CLIENT_FILE_NAME)), event.side)
        loadServerConfig(Configuration(File(configDir, SERVER_FILE_NAME)))
        syncDerivedViews()
    }

    internal fun reloadAll(): Unit {
        val baseDir = baseConfigDirectory ?: return
        loadPreloadConfig(baseDir)
        loadCommonConfig(Configuration(File(requireNotNull(modConfigDirectory), COMMON_FILE_NAME)))
        loadClientConfig(Configuration(File(requireNotNull(modConfigDirectory), CLIENT_FILE_NAME)), lastLoadedSide)
        loadServerConfig(Configuration(File(requireNotNull(modConfigDirectory), SERVER_FILE_NAME)))
        syncDerivedViews()
    }

    /** 游戏内配置界面使用的配置文件（键用于界面分组与翻译）。 */
    internal fun configsForGui(): List<Pair<String, Configuration>> = listOfNotNull(
        clientConfig?.let { "client" to it },
        commonConfig?.let { "common" to it },
        serverConfig?.let { "server" to it },
    )

    /** 把配置界面修改过的值写回磁盘，再从同一组 Property 重新读取全部数值。 */
    internal fun saveGuiEditsAndReload(): Unit {
        // 不从磁盘重新 load：打开着的配置界面仍持有这些 Property 对象，重建会让之后的修改丢失
        commonConfig?.let { cfg ->
            cfg.save()
            loadCommonConfig(cfg, fromDisk = false)
        }
        clientConfig?.let { cfg ->
            cfg.save()
            loadClientConfig(cfg, lastLoadedSide, fromDisk = false)
        }
        serverConfig?.let { cfg ->
            cfg.save()
            loadServerConfig(cfg, fromDisk = false)
        }
        syncDerivedViews()
    }

    internal fun shouldOverwriteDefaultPack(): Boolean = !preload.defaultPackDebug

    internal fun setOverwriteEnabled(enabled: Boolean): Unit {
        preload.defaultPackDebug = !enabled
        val cfg = preloadConfig ?: return
        cfg.get("gunpack", "DefaultPackDebug", false).set(!enabled)
        cfg.save()
    }

    internal fun applyServerToggle(key: ServerToggleKey, enabled: Boolean): Unit {
        val cfg = serverConfig
        if (cfg == null) {
            key.option.property.set(server, enabled)
            return
        }
        key.option.store(cfg, server, DEFAULT_SERVER, enabled)
        cfg.save()
    }

    internal fun getModConfigDirectory(): File? = modConfigDirectory

    internal fun getGameDirectory(): File? = gameDirectory

    @JvmStatic
    fun isLaserFadeOutEnabledForJava(): Boolean = client.enableLaserFadeOut

    @JvmStatic
    fun gunHurtBobMultiplierForJava(): Float = client.gunHurtBobMultiplier.toFloat()

    private fun loadCommonConfig(cfg: Configuration, fromDisk: Boolean = true): Unit {
        commonConfig = cfg
        loadFile(cfg, "common", fromDisk) { ConfigDefinitions.COMMON.forEach { it.load(cfg, common, DEFAULT_COMMON) } }
    }

    private fun loadClientConfig(cfg: Configuration, side: Side, fromDisk: Boolean = true): Unit {
        clientConfig = cfg
        loadFile(cfg, "${side.name.lowercase()} client", fromDisk) { ConfigDefinitions.CLIENT.forEach { it.load(cfg, client, DEFAULT_CLIENT) } }
    }

    private fun loadServerConfig(cfg: Configuration, fromDisk: Boolean = true): Unit {
        serverConfig = cfg
        loadFile(cfg, "server", fromDisk) { ConfigDefinitions.SERVER.forEach { it.load(cfg, server, DEFAULT_SERVER) } }
    }

    /** 파일을 읽고(필요하면) 항목을 반영한 뒤, 새로 추가된 항목이 있으면 저장한다. 읽다가 실패하면 기본값을 유지한다. */
    private inline fun loadFile(cfg: Configuration, label: String, fromDisk: Boolean, apply: () -> Unit) {
        try {
            if (fromDisk) {
                cfg.load()
            }
            apply()
        } catch (t: Throwable) {
            TACZLegacy.logger.warn("Failed to load $label config, using defaults.", t)
        } finally {
            if (cfg.hasChanged()) {
                cfg.save()
            }
        }
    }

    private fun syncDerivedViews(): Unit {
        HeadShotAabbConfigRead.reload(server.headShotAabb)
        InteractKeyConfigRead.reload(
            blockWhitelist = server.interactKeyWhitelistBlocks,
            entityWhitelist = server.interactKeyWhitelistEntities,
            blockBlacklist = server.interactKeyBlacklistBlocks,
            entityBlacklist = server.interactKeyBlacklistEntities,
        )
    }
}
