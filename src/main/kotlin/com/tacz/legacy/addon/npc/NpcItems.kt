package com.tacz.legacy.addon.npc

import com.tacz.legacy.addon.durability.GunDurability
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.application.gunsmith.ModernMaterials
import com.tacz.legacy.common.crafting.ModernTags
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.item.VirtualOemAttachment
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.world.WorldServer
import net.minecraft.world.storage.loot.LootContext
import net.minecraftforge.fml.common.registry.ForgeRegistries
import net.minecraftforge.oredict.OreDictionary
import java.util.Random

/** loadouts.json 里物品的写法：`%枪的 ID`、`$战利品表`、`#标签`，或普通的物品名 */
internal object NpcItems {
    fun resolve(text: String, world: WorldServer, random: Random): ItemStack {
        val name = text.drop(1)
        return when (text.firstOrNull()) {
            '%' -> gun(ResourceLocation(name))
            '$' -> fromTable(ResourceLocation(name), world, random).firstOrNull() ?: ItemStack.EMPTY
            '#' -> ModernTags.stacks(name).let { if (it.isEmpty()) ItemStack.EMPTY else concrete(it[random.nextInt(it.size)]) }
            else -> item(ResourceLocation(text))
        }
    }

    fun fromTable(table: ResourceLocation, world: WorldServer, random: Random): List<ItemStack> =
        world.lootTableManager.getLootTableFromLocation(table)
            .generateLootForPools(random, LootContext.Builder(world).build())
            .onEach { prepareGun(it, random) }
            .filter { it.item !is IGun || isLoaded(it) }

    private fun gun(id: ResourceLocation): ItemStack {
        val stack = ItemStack(LegacyItems.MODERN_KINETIC_GUN)
        LegacyItems.MODERN_KINETIC_GUN.setGunId(stack, id)
        return if (isLoaded(stack)) stack.also(VirtualOemAttachment::installDefaults) else ItemStack.EMPTY
    }

    /** 枪包里有没有这把枪 */
    private fun isLoaded(stack: ItemStack): Boolean = (stack.item as? IGun)?.getGunId(stack) in TACZGunPackRuntimeRegistry.getSnapshot().guns

    /** 战利品表里的枪只写了 ID：装上自带的配件；启用了耐久时是用过的枪（剩余 1%–50%，与上游的战利品表相同） */
    private fun prepareGun(stack: ItemStack, random: Random) {
        if (stack.item !is IGun || !isLoaded(stack)) return
        VirtualOemAttachment.installDefaults(stack)
        val profile = GunDurability.profile(stack) ?: return
        if (GunDurability.damage(stack) == 0) {
            val remaining = 0.01f + random.nextFloat() * 0.49f
            GunDurability.setDamage(stack, (profile.maxDurability * (1f - remaining)).toInt(), profile)
        }
    }

    private fun item(id: ResourceLocation): ItemStack {
        val modern = ModernMaterials.forMissingItem(id).firstOrNull()
        if (modern != null) {
            return concrete(modern)
        }
        return ForgeRegistries.ITEMS.takeIf { it.containsKey(id) }?.getValue(id)?.let(::ItemStack) ?: ItemStack.EMPTY
    }

    private fun concrete(stack: ItemStack): ItemStack =
        if (stack.metadata == OreDictionary.WILDCARD_VALUE) ItemStack(stack.item) else stack.copy()
}
