package com.tacz.legacy.common.item

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import net.minecraft.block.state.IBlockState
import net.minecraft.client.resources.I18n
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.IItemPropertyGetter
import net.minecraft.item.ItemBlock
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.EnumFacing
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.util.text.TextFormatting
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 洞洞板物品（上游 GunPegboardItem，可染色）：颜色与皮革盔甲一样存在 display.color。
 * 未染色的洞洞板贴着已染色的洞洞板放置（非潜行）时会继承它的颜色。
 */
internal class GunPegboardItem(block: LegacyGunPegboardBlock) : ItemBlock(block) {
    init {
        // 匿名类而非 lambda：IItemPropertyGetter.apply 只在客户端存在，invokedynamic 在专用服务器上会出错
        addPropertyOverride(ResourceLocation(TACZLegacy.MOD_ID, "dyed"), object : IItemPropertyGetter {
            override fun apply(stack: ItemStack, worldIn: World?, entityIn: EntityLivingBase?): Float = if (hasColor(stack)) 1.0f else 0.0f
        })
    }

    override fun placeBlockAt(
        stack: ItemStack, player: EntityPlayer, world: World, pos: BlockPos, side: EnumFacing,
        hitX: Float, hitY: Float, hitZ: Float, newState: IBlockState,
    ): Boolean {
        var color = getColor(stack)
        var inherited = false
        if (color < 0 && !player.isSneaking) {
            val target = world.getTileEntity(pos.offset(side.opposite)) as? GunPegboardTileEntity
            if (target != null && target.color >= 0) {
                color = target.color
                inherited = true
            }
        }
        if (!super.placeBlockAt(stack, player, world, pos, side, hitX, hitY, hitZ, newState)) {
            return false
        }
        (world.getTileEntity(pos) as? GunPegboardTileEntity)?.setColor(color, inherited)
        return true
    }

    @SideOnly(Side.CLIENT)
    override fun addInformation(stack: ItemStack, worldIn: World?, tooltip: MutableList<String>, flagIn: ITooltipFlag) {
        super.addInformation(stack, worldIn, tooltip, flagIn)
        tooltip.add(TextFormatting.GRAY.toString() + I18n.format("tooltip.tacz.gun_pegboard.dye"))
        tooltip.add(TextFormatting.GRAY.toString() + I18n.format("tooltip.tacz.gun_pegboard.link_color"))
    }

    internal companion object {
        fun hasColor(stack: ItemStack): Boolean = stack.tagCompound?.getCompoundTag("display")?.hasKey("color", 99) == true

        /** 未染色返回 -1 */
        fun getColor(stack: ItemStack): Int =
            if (hasColor(stack)) stack.tagCompound!!.getCompoundTag("display").getInteger("color") and 0xFFFFFF else -1

        fun setColor(stack: ItemStack, color: Int) {
            val tag = stack.tagCompound ?: NBTTagCompound().also { stack.tagCompound = it }
            if (color < 0) {
                if (tag.hasKey("display")) {
                    tag.getCompoundTag("display").removeTag("color")
                    if (tag.getCompoundTag("display").isEmpty) tag.removeTag("display")
                }
                if (tag.isEmpty) stack.tagCompound = null
                return
            }
            if (!tag.hasKey("display", 10)) tag.setTag("display", NBTTagCompound())
            tag.getCompoundTag("display").setInteger("color", color and 0xFFFFFF)
        }
    }
}
