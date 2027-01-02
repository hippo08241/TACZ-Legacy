package com.tacz.legacy.common.crafting

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.item.AmmoBoxItem
import com.tacz.legacy.common.item.GunPegboardItem
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.IRecipe
import net.minecraft.util.ResourceLocation
import net.minecraft.world.World
import net.minecraftforge.oredict.DyeUtils
import net.minecraftforge.registries.IForgeRegistryEntry

/** 洞洞板与弹药盒染色（上游的 DyeableLeatherItem）：一件物品 + 任意染料，混色规则与原版皮革盔甲相同。 */
internal class DyeableItemRecipe : IForgeRegistryEntry.Impl<IRecipe>(), IRecipe {
    init {
        registryName = ResourceLocation(TACZLegacy.MOD_ID, "gun_pegboard_dye")
    }

    /** 其他模组会在还没有世界的时候查询配方（Thermal Expansion 启动时用 null 试每种原木） */
    override fun matches(inv: InventoryCrafting, worldIn: World?): Boolean = findParts(inv) != null

    override fun getCraftingResult(inv: InventoryCrafting): ItemStack {
        val (dyeable, dyes) = findParts(inv) ?: return ItemStack.EMPTY
        val result = dyeable.copy().apply { count = 1 }
        val sum = IntArray(3)
        var maxSum = 0
        var n = 0
        val existing = GunPegboardItem.getColor(dyeable)
        if (existing >= 0) {
            val r = existing shr 16 and 255
            val g = existing shr 8 and 255
            val b = existing and 255
            maxSum += maxOf(r, maxOf(g, b))
            sum[0] += r; sum[1] += g; sum[2] += b
            n++
        }
        for (dye in dyes) {
            val rgb = DyeUtils.colorFromStack(dye).get().colorComponentValues
            val r = (rgb[0] * 255f).toInt()
            val g = (rgb[1] * 255f).toInt()
            val b = (rgb[2] * 255f).toInt()
            maxSum += maxOf(r, maxOf(g, b))
            sum[0] += r; sum[1] += g; sum[2] += b
            n++
        }
        var r = sum[0] / n
        var g = sum[1] / n
        var b = sum[2] / n
        val avgMax = maxSum.toFloat() / n
        val peak = maxOf(r, maxOf(g, b)).toFloat().coerceAtLeast(1f)
        r = (r * avgMax / peak).toInt()
        g = (g * avgMax / peak).toInt()
        b = (b * avgMax / peak).toInt()
        GunPegboardItem.setColor(result, (r shl 16) + (g shl 8) + b)
        return result
    }

    private fun findParts(inv: InventoryCrafting): Pair<ItemStack, List<ItemStack>>? {
        var dyeable = ItemStack.EMPTY
        val dyes = ArrayList<ItemStack>()
        for (i in 0 until inv.sizeInventory) {
            val stack = inv.getStackInSlot(i)
            if (stack.isEmpty) continue
            when {
                stack.item is GunPegboardItem || stack.item is AmmoBoxItem -> if (dyeable.isEmpty) dyeable = stack else return null
                DyeUtils.isDye(stack) -> dyes.add(stack)
                else -> return null
            }
        }
        return if (dyeable.isEmpty || dyes.isEmpty()) null else dyeable to dyes
    }

    override fun canFit(width: Int, height: Int): Boolean = width * height >= 2

    override fun getRecipeOutput(): ItemStack = ItemStack.EMPTY

    override fun isDynamic(): Boolean = true
}
