package com.tacz.legacy.common

import com.tacz.legacy.common.advancement.GunPackAdvancements
import com.tacz.legacy.common.advancement.TACZCriteria
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.block.entity.LegacyBlockEntities
import com.tacz.legacy.common.config.ServerConfigSync
import com.tacz.legacy.common.crafting.AmmoStorageRecipeRegisterer
import com.tacz.legacy.common.event.BlockInteractionEvents
import com.tacz.legacy.common.event.LegacyMissingMappingHandler
import com.tacz.legacy.common.event.PreventGunLeftClickHandler
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import com.tacz.legacy.common.gui.LegacyGuiHandler
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.registry.BlockRegisterer
import com.tacz.legacy.common.registry.EntityRegisterer
import com.tacz.legacy.common.registry.ItemRegisterer
import com.tacz.legacy.common.registry.SoundRegisterer
import com.tacz.legacy.common.resource.TACZPackSyncServer
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.network.NetworkRegistry

internal open class CommonProxy {
    init {
        MinecraftForge.EVENT_BUS.register(BlockRegisterer)
        MinecraftForge.EVENT_BUS.register(ItemRegisterer)
        MinecraftForge.EVENT_BUS.register(EntityRegisterer)
        MinecraftForge.EVENT_BUS.register(SoundRegisterer)
        MinecraftForge.EVENT_BUS.register(LegacyMissingMappingHandler)
        MinecraftForge.EVENT_BUS.register(PreventGunLeftClickHandler)
        MinecraftForge.EVENT_BUS.register(BlockInteractionEvents)
        MinecraftForge.EVENT_BUS.register(AmmoStorageRecipeRegisterer)
        MinecraftForge.EVENT_BUS.register(ShooterTickHandler)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.common.event.BulletKnockbackHandler)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.common.event.GunSoundAngerHandler)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.common.event.BulletHitboxEvents)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.common.event.RespawnAutoReloadHandler)
        MinecraftForge.EVENT_BUS.register(ServerConfigSync)
        MinecraftForge.EVENT_BUS.register(TACZPackSyncServer)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.common.resource.GunPackLootInjections)
        MinecraftForge.EVENT_BUS.register(GunPackAdvancements)
        MinecraftForge.EVENT_BUS.register(FocusedSmokeRuntime)
    }

    internal open fun preInit(): Unit {
        LegacyBlockEntities.registerAll()
        TACZCriteria.register()
        TACZNetworkHandler.init()
        NetworkRegistry.INSTANCE.registerGuiHandler(TACZLegacy, LegacyGuiHandler)
    }

    internal open fun init(): Unit = Unit

    internal open fun postInit(): Unit = Unit

    /** /tacz reload 重载完枪包之后调用（服务器线程）。专用服务器无事可做。 */
    internal open fun onGunPacksReloaded(): Unit = Unit

    internal open fun createClientGuiElement(id: Int, player: EntityPlayer, world: World, pos: BlockPos): Any? = null
}
