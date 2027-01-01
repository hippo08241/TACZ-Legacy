package com.tacz.legacy.common.config

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.addon.AddonConfigValues
import com.tacz.legacy.addon.AddonDefinition
import com.tacz.legacy.addon.Addons
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.minecraftforge.fml.common.network.ByteBufUtils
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
    internal const val COMPAT_FILE_NAME: String = "tacz-compat.cfg"
    internal const val ADDONS_FILE_NAME: String = "tacz-addons.cfg"
    internal const val CLIENT_FILE_NAME: String = "tacz-client.cfg"
    internal const val SERVER_FILE_NAME: String = "tacz-server.cfg"

    internal val preload: PreloadConfigValues = PreloadConfigValues()
    internal val common: CommonConfigValues = CommonConfigValues()
    internal val compat: CompatConfigValues = CompatConfigValues()
    internal val client: ClientConfigValues = ClientConfigValues()

    /** 이 쪽(서버 또는 싱글플레이)의 tacz-server.cfg에서 읽은 값 */
    private val localServer: ServerConfigValues = ServerConfigValues()

    /** 원격 서버에 접속해 있을 때 서버가 보내 준 값(원작의 SyncConfig와 같은 역할). 접속을 끊으면 지운다 */
    @Volatile
    private var remoteServer: ServerConfigValues? = null

    private val localAddons: AddonConfigValues = AddonConfigValues()

    @Volatile
    private var remoteAddons: AddonConfigValues? = null

    /** 실제로 적용되는 에드온 설정: 게임 규칙에 영향을 주는 항목은 [server]처럼 접속한 서버의 값을 따른다 */
    internal val addons: AddonConfigValues
        get() = remoteAddons ?: localAddons

    /** 실제로 적용되는 서버 설정: 원격 서버에 접속해 있으면 서버가 보낸 값, 아니면 로컬 파일의 값 */
    internal val server: ServerConfigValues
        get() = remoteServer ?: localServer

    private var baseConfigDirectory: File? = null
    private var modConfigDirectory: File? = null
    private var gameDirectory: File? = null
    private var lastLoadedSide: Side = Side.SERVER

    private val DEFAULT_PRELOAD: PreloadConfigValues = PreloadConfigValues()
    private val DEFAULT_COMMON: CommonConfigValues = CommonConfigValues()
    private val DEFAULT_COMPAT: CompatConfigValues = CompatConfigValues()
    private val DEFAULT_ADDONS: AddonConfigValues = AddonConfigValues()
    private val DEFAULT_CLIENT: ClientConfigValues = ClientConfigValues()
    private val DEFAULT_SERVER: ServerConfigValues = ServerConfigValues()

    private var preloadConfig: Configuration? = null
    private var commonConfig: Configuration? = null
    private var compatConfig: Configuration? = null
    private var addonConfig: Configuration? = null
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
        loadCompatConfig(Configuration(File(configDir, COMPAT_FILE_NAME)))
        loadAddonConfig(Configuration(File(configDir, ADDONS_FILE_NAME)))
        loadClientConfig(Configuration(File(configDir, CLIENT_FILE_NAME)), event.side)
        loadServerConfig(Configuration(File(configDir, SERVER_FILE_NAME)))
        syncDerivedViews()
    }

    internal fun reloadAll(): Unit {
        val baseDir = baseConfigDirectory ?: return
        loadPreloadConfig(baseDir)
        loadCommonConfig(Configuration(File(requireNotNull(modConfigDirectory), COMMON_FILE_NAME)))
        loadCompatConfig(Configuration(File(requireNotNull(modConfigDirectory), COMPAT_FILE_NAME)))
        loadAddonConfig(Configuration(File(requireNotNull(modConfigDirectory), ADDONS_FILE_NAME)))
        loadClientConfig(Configuration(File(requireNotNull(modConfigDirectory), CLIENT_FILE_NAME)), lastLoadedSide)
        loadServerConfig(Configuration(File(requireNotNull(modConfigDirectory), SERVER_FILE_NAME)))
        syncDerivedViews()
        ServerConfigSync.broadcast()
    }

    /** 游戏内配置界面使用的配置文件（键用于界面分组与翻译）。 */
    internal fun configsForGui(): List<Pair<String, Configuration>> = listOfNotNull(
        clientConfig?.let { "client" to it },
        commonConfig?.let { "common" to it },
        compatConfig?.let { "compat" to it },
        addonConfig?.let { "addons" to it },
        serverConfig?.let { "server" to it },
        preloadConfig?.let { "preload" to it },
    )

    /** 把配置界面修改过的值写回磁盘，再从同一组 Property 重新读取全部数值。 */
    internal fun saveGuiEditsAndReload(): Unit {
        // 不从磁盘重新 load：打开着的配置界面仍持有这些 Property 对象，重建会让之后的修改丢失
        commonConfig?.let { cfg ->
            cfg.save()
            loadCommonConfig(cfg, fromDisk = false)
        }
        compatConfig?.let { cfg ->
            cfg.save()
            loadCompatConfig(cfg, fromDisk = false)
        }
        addonConfig?.let { cfg ->
            cfg.save()
            loadAddonConfig(cfg, fromDisk = false)
        }
        clientConfig?.let { cfg ->
            cfg.save()
            loadClientConfig(cfg, lastLoadedSide, fromDisk = false)
        }
        serverConfig?.let { cfg ->
            cfg.save()
            loadServerConfig(cfg, fromDisk = false)
        }
        preloadConfig?.let { cfg ->
            cfg.save()
            ConfigDefinitions.PRELOAD.forEach { it.load(cfg, preload, DEFAULT_PRELOAD) }
        }
        syncDerivedViews()
        // 싱글플레이·LAN 호스트가 설정 화면에서 서버 설정을 바꾼 경우 LAN 접속자에게도 반영
        ServerConfigSync.broadcast()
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
            key.option.property.set(localServer, enabled)
            return
        }
        key.option.store(cfg, localServer, DEFAULT_SERVER, enabled)
        cfg.save()
        ServerConfigSync.broadcast()
    }

    /** 원격 서버가 보낸 값: 서버 설정과, 에드온 설정 가운데 게임 규칙에 영향을 주는 항목 */
    internal class RemoteConfig(val server: ServerConfigValues, val addons: AddonConfigValues)

    /** 서버 설정을 동기화 메시지로 보낼 바이트로 만든다(항목마다 키·길이·값, 모르는 키는 받는 쪽에서 건너뛸 수 있음) */
    internal fun encodeServerConfig(): ByteArray {
        val out = Unpooled.buffer()
        val entries = syncedOptions(localServer, localAddons)
        ByteBufUtils.writeVarInt(out, entries.size, 5)
        entries.forEach { (key, option) ->
            val value = Unpooled.buffer()
            option.write(value)
            ByteBufUtils.writeUTF8String(out, key)
            ByteBufUtils.writeVarInt(out, value.readableBytes(), 5)
            out.writeBytes(value)
        }
        return ByteArray(out.readableBytes()).also { out.readBytes(it) }
    }

    /** 받은 동기화 바이트를 값 객체로 푼다. 받지 못한 항목은 기본값 */
    internal fun decodeServerConfig(bytes: ByteArray): RemoteConfig {
        val result = RemoteConfig(ServerConfigValues(), AddonConfigValues())
        val buf = Unpooled.wrappedBuffer(bytes)
        val byKey = syncedOptions(result.server, result.addons)
        repeat(ByteBufUtils.readVarInt(buf, 5)) {
            val key = ByteBufUtils.readUTF8String(buf)
            val length = ByteBufUtils.readVarInt(buf, 5)
            val slice = buf.readSlice(length)
            byKey[key]?.read(slice)
        }
        return result
    }

    /** 동기화하는 항목과 그 값을 담는 객체를 묶은 것 */
    private class BoundOption<V : Any>(private val option: ConfigOption<V, *>, private val values: V) {
        fun write(buf: ByteBuf): Unit = option.write(buf, values)

        fun read(buf: ByteBuf): Unit = option.read(buf, values)
    }

    private fun syncedOptions(server: ServerConfigValues, addons: AddonConfigValues): Map<String, BoundOption<*>> = buildMap {
        ConfigDefinitions.SERVER.forEach { put(it.key, BoundOption(it, server)) }
        Addons.ALL.forEach { putAddon(it, addons) }
    }

    private fun <V : Any> MutableMap<String, BoundOption<*>>.putAddon(addon: AddonDefinition<V>, values: AddonConfigValues): Unit =
        addon.synced.forEach { put(addon.syncKey(it), BoundOption(it, addon.values(values))) }

    /** 원격 서버가 보낸 서버 설정을 적용한다(클라이언트 메인 스레드에서 호출) */
    internal fun applyRemoteServerConfig(values: ServerConfigValues, addons: AddonConfigValues = AddonConfigValues()): Unit {
        remoteServer = values
        Addons.ALL.forEach { it.copyLocal(localAddons, addons) }
        remoteAddons = addons
        syncDerivedViews()
        TACZLegacy.logger.info("Applied server config from the remote server: {}", values)
    }

    /** 원격 서버와의 연결이 끊기면 로컬 값으로 되돌린다 */
    internal fun clearRemoteServerConfig(): Unit {
        if (remoteServer != null) {
            remoteServer = null
            remoteAddons = null
            syncDerivedViews()
        }
    }

    internal fun getModConfigDirectory(): File? = modConfigDirectory

    internal fun getGameDirectory(): File? = gameDirectory

    @JvmStatic
    fun isLaserFadeOutEnabledForJava(): Boolean = client.enableLaserFadeOut

    @JvmStatic
    fun gunHurtBobMultiplierForJava(): Float = client.gunHurtBobMultiplier.toFloat()

    @JvmStatic
    fun isScopeLensEnabledForJava(): Boolean = client.enableExperimentalScopeLens

    @JvmStatic
    fun hitSoundConcurrencyLimitForJava(): Int = client.hitSoundConcurrencyLimit

    @JvmStatic
    fun defaultSoundConcurrencyLimitForJava(): Int = client.defaultSoundConcurrencyLimit

    @JvmStatic
    fun highFrequencySoundConcurrencyLimitForJava(): Int = client.highFrequencySoundConcurrencyLimit

    @JvmStatic
    fun isFirstPersonAnimationSoundTrackingForJava(): Boolean = client.firstPersonAnimationSoundTracking

    @JvmStatic
    fun isScopeThermalEnabledForJava(): Boolean = client.enableScopeThermal

    private fun loadCommonConfig(cfg: Configuration, fromDisk: Boolean = true): Unit {
        commonConfig = cfg
        loadFile(cfg, "common", fromDisk) { ConfigDefinitions.COMMON.forEach { it.load(cfg, common, DEFAULT_COMMON) } }
    }

    private fun loadCompatConfig(cfg: Configuration, fromDisk: Boolean = true): Unit {
        compatConfig = cfg
        loadFile(cfg, "compat", fromDisk) {
            commonConfig?.let { old ->
                moveOptions(old, ConfigDefinitions.COMPAT_OLD_CATEGORY, cfg, ConfigDefinitions.COMPAT)
                if (old.hasChanged()) {
                    old.save()
                }
            }
            ConfigDefinitions.COMPAT.forEach { it.load(cfg, compat, DEFAULT_COMPAT) }
        }
    }

    private fun loadAddonConfig(cfg: Configuration, fromDisk: Boolean = true): Unit {
        addonConfig = cfg
        loadFile(cfg, "add-ons", fromDisk) { Addons.ALL.forEach { it.load(cfg, localAddons, DEFAULT_ADDONS) } }
        // 서버에 접속한 채로 설정 화면에서 바꾼 경우
        remoteAddons?.let { remote -> Addons.ALL.forEach { it.copyLocal(localAddons, remote) } }
    }

    /** 다른 파일로 옮긴 항목: 새 파일에 아직 없으면 [from]에 적힌 값을 이어받고, 옛 항목은 지운다 */
    internal fun moveOptions(from: Configuration, fromCategory: String, to: Configuration, options: List<ConfigOption<*, *>>): Unit {
        if (!from.hasCategory(fromCategory)) return
        val old = from.getCategory(fromCategory)
        for (option in options) {
            val property = old[option.key] ?: continue
            if (!to.hasKey(option.category, option.key)) {
                to.getCategory(option.category).put(option.key, property)
            }
            old.remove(option.key)
        }
    }

    private fun loadClientConfig(cfg: Configuration, side: Side, fromDisk: Boolean = true): Unit {
        clientConfig = cfg
        loadFile(cfg, "${side.name.lowercase()} client", fromDisk) { ConfigDefinitions.CLIENT.forEach { it.load(cfg, client, DEFAULT_CLIENT) } }
    }

    private fun loadServerConfig(cfg: Configuration, fromDisk: Boolean = true): Unit {
        serverConfig = cfg
        loadFile(cfg, "server", fromDisk) { ConfigDefinitions.SERVER.forEach { it.load(cfg, localServer, DEFAULT_SERVER) } }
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
        GunPegboardItemConfigRead.reload(server.gunPegboardWhitelistItems, server.gunPegboardBlacklistItems)
        MaterialSubstituteConfigRead.reload(server.materialSubstitutes)
        LinkedPartConfigRead.reload(compat.linkedPartEntityIds)
        ThermalImagingConfigRead.reload(client.scopeThermalBlacklist, client.scopeThermalWhitelist)
        Addons.ALL.forEach { it.onChanged() }
    }
}
