package com.tacz.legacy

import com.tacz.legacy.addon.mobgun.MobGuns
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.client.ClientProxy
import com.tacz.legacy.command.TaczServerCommand
import com.tacz.legacy.common.CommonProxy
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.crafting.PackRecipes
import com.tacz.legacy.common.entity.shooter.BurstFireTaskScheduler
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.GunPackReport
import com.tacz.legacy.addon.ammobox.AmmoBoxBaubles
import com.tacz.legacy.addon.durability.GunDurability
import com.tacz.legacy.addon.npc.GunnerNpcs
import com.tacz.legacy.addon.npc.NpcData
import com.tacz.legacy.integration.aquaacrobatics.AquaAcrobaticsCompat
import com.tacz.legacy.integration.carryon.CarryOnCompat
import com.tacz.legacy.integration.hurttimer.HurtTimerCompat
import com.tacz.legacy.integration.hybridserver.HybridServerCompat
import com.tacz.legacy.integration.srparasites.ParasiteAdaptationCompat
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.common.SidedProxy
import net.minecraftforge.fml.common.event.FMLInitializationEvent
import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent
import net.minecraftforge.fml.common.event.FMLServerAboutToStartEvent
import net.minecraftforge.fml.common.event.FMLServerStartingEvent
import net.minecraftforge.fml.common.event.FMLServerStoppedEvent
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

@Mod(
    modid = TACZLegacy.MOD_ID,
    name = TACZLegacy.MOD_NAME,
    version = TACZLegacy.VERSION,
    acceptedMinecraftVersions = "[1.12.2]",
    dependencies = "required-after:forge@[14.23.5.2847,);required-after:forgelin_continuous@[2.3.0.0,);after:aquaacrobatics",
    modLanguageAdapter = "io.github.chaosunity.forgelin.KotlinAdapter",
    guiFactory = "com.tacz.legacy.client.gui.config.LegacyGuiFactory",
)
public object TACZLegacy {
    public const val MOD_ID: String = Tags.MOD_ID
    public const val MOD_NAME: String = Tags.MOD_NAME
    public const val VERSION: String = Tags.VERSION

    @JvmField
    internal var logger: Logger = LogManager.getLogger(MOD_ID)

    public fun getLogger(): Logger = logger

    @JvmStatic
    @SidedProxy(
        clientSide = "com.tacz.legacy.client.ClientProxy",
        serverSide = "com.tacz.legacy.common.CommonProxy",
    )
    internal lateinit var proxy: CommonProxy

    @Mod.EventHandler
    public fun preInit(event: FMLPreInitializationEvent): Unit {
        logger = event.modLog
        event.modMetadata.version = Tags.VERSION

        LegacyConfigManager.loadPreloadConfig(event.modConfigurationDirectory)

        LegacyConfigManager.loadMainConfigs(event)

        val exportResult = DefaultGunPackExporter.exportIfNeeded(requireNotNull(LegacyConfigManager.getGameDirectory()))
        logger.info(
            "Default gun pack export: exported={}, skipped={}, target={}, backup={}",
            exportResult.exported,
            exportResult.skipped,
            exportResult.targetDirectory,
            exportResult.backupDirectory,
        )

        proxy.preInit()
        AmmoBoxBaubles.preInit()
    }

    @Mod.EventHandler
    public fun init(event: FMLInitializationEvent): Unit {
        proxy.init()
        CarryOnCompat.init()
        HybridServerCompat.init()
        ParasiteAdaptationCompat.init()
        AmmoBoxBaubles.init()
        GunDurability.init()
        GunnerNpcs.init()
        MobGuns.init()
        Tweaks.init()
    }

    @Mod.EventHandler
    public fun postInit(event: FMLPostInitializationEvent): Unit {
        proxy.postInit()
        AquaAcrobaticsCompat.postInit()
    }

    @Mod.EventHandler
    public fun loadComplete(event: FMLLoadCompleteEvent): Unit {
        HurtTimerCompat.init()
        PackRecipes.onLoadComplete()
    }

    /** 读完之后才生成出生点附近的地形，所以要在世界加载之前 */
    @Mod.EventHandler
    public fun serverAboutToStart(@Suppress("UNUSED_PARAMETER") event: FMLServerAboutToStartEvent): Unit = NpcData.reload()

    @Mod.EventHandler
    public fun serverStarting(event: FMLServerStartingEvent): Unit {
        event.registerServerCommand(TaczServerCommand)
        logger.info("Registered /tacz foundation command.")
        GunPackReport.warnMissingMaterials()
    }

    @Mod.EventHandler
    public fun serverStopped(event: FMLServerStoppedEvent): Unit = BurstFireTaskScheduler.clear()
}
