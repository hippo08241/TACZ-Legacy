package com.tacz.legacy.common.advancement

import com.google.gson.JsonObject
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.advancements.Advancement
import net.minecraft.advancements.AdvancementManager
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.crafting.CraftingManager
import net.minecraft.util.JsonUtils
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.translation.I18n
import net.minecraftforge.event.entity.living.LivingDeathEvent
import net.minecraftforge.fml.common.FMLCommonHandler
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent

/** 枪包里的进度（上游的枪包同时是数据包，进度由原版读取；1.12 由本类转换后交给 AdvancementManager） */
internal object GunPackAdvancements {
    /** 当前服务器已经加载的枪包进度，用来判断重载枪包后有没有变化 */
    private var loaded: Map<ResourceLocation, JsonObject> = emptyMap()

    /** AdvancementManager 每次（重新）加载时调用；存档和模组里的同名进度优先 */
    @JvmStatic
    fun addTo(builders: MutableMap<ResourceLocation, Advancement.Builder>) {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        loaded = snapshot.advancements
        @Suppress("DEPRECATION")
        val converter = AdvancementConverter(packText = { key ->
            if (I18n.canTranslate(key)) null else TACZGunPackPresentation.localizedText(snapshot, key)
        })
        for ((id, source) in snapshot.advancements) {
            if (id in builders) {
                continue
            }
            try {
                builders[id] = JsonUtils.gsonDeserialize(AdvancementManager.GSON, converter.convert(source).toString(), Advancement.Builder::class.java) ?: continue
            } catch (e: UnsupportedAdvancementException) {
                TACZLegacy.logger.info("Skipped advancement {}, not possible in this version: {}", id, e.message)
            } catch (e: RuntimeException) {
                TACZLegacy.logger.warn("Failed to load advancement {}: {}", id, e.message)
            }
        }
    }

    /** 枪包重载后调用（服务器线程）；与原版 /reload 一样先保存玩家进度再重新加载 */
    fun onPacksReloaded() {
        if (loaded == TACZGunPackRuntimeRegistry.getSnapshot().advancements) {
            return
        }
        val server = FMLCommonHandler.instance().minecraftServerInstance ?: return
        server.playerList.saveAllPlayerData()
        server.advancementManager.reload()
        server.playerList.reloadResources()
    }

    /** 与原版 player_killed_entity 相同：算在谁头上由 attackingEntity 决定 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onLivingDeath(event: LivingDeathEvent) {
        val killed: EntityLivingBase = event.entityLiving
        val player = killed.attackingEntity as? EntityPlayerMP ?: return
        TACZCriteria.PLAYER_KILLED_ENTITY.trigger(player) { it.player.test(player, player) && it.entity.test(player, killed) }
    }

    @SubscribeEvent
    fun onItemCrafted(event: PlayerEvent.ItemCraftedEvent) {
        val player = event.player as? EntityPlayerMP ?: return
        val grid = event.craftMatrix as? InventoryCrafting ?: return
        if (!TACZCriteria.RECIPE_CRAFTED.isWatchedBy(player)) {
            return
        }
        // 触发时材料还没有扣除，可以查到用的是哪个配方
        val recipe = CraftingManager.findMatchingRecipe(grid, player.world)?.registryName ?: return
        val used = (0 until grid.sizeInventory).map(grid::getStackInSlot).filterNot { it.isEmpty }
        TACZCriteria.RECIPE_CRAFTED.trigger(player) { condition ->
            condition.recipe == recipe && condition.ingredients.all { ingredient -> used.any(ingredient::test) }
        }
    }
}
