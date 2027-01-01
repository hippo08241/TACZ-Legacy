package com.tacz.legacy.addon.tweaks

import com.tacz.legacy.TACZLegacy
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Gui
import net.minecraft.potion.Potion
import net.minecraft.potion.PotionEffect
import net.minecraft.util.ResourceLocation
import net.minecraftforge.event.RegistryEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 状态效果“无尽弹药”：射击不消耗弹匣里的子弹。只能用 `/effect` 等方式得到，只在启用本附加内容时有作用。
 * 注册表必须在两端一致，所以不管是否启用都注册。图标来自 TaCZ Tweaks（GPLv3）。
 */
internal object EndlessAmmoPotion : Potion(false, 0) {
    private val ICON: ResourceLocation = ResourceLocation("tacz_addons", "textures/mob_effect/endless_ammo.png")
    private const val ICON_SIZE: Int = 18

    init {
        setRegistryName(TACZLegacy.MOD_ID, "endless_ammo")
        setPotionName("effect.tacz.endless_ammo")
        setBeneficial()
    }

    @SubscribeEvent
    fun onRegister(event: RegistryEvent.Register<Potion>): Unit = event.registry.register(this)

    // 图标是单独的文件，不在原版的效果图集里
    override fun hasStatusIcon(): Boolean = false

    @SideOnly(Side.CLIENT)
    override fun renderInventoryEffect(effect: PotionEffect, gui: Gui, x: Int, y: Int, z: Float): Unit = drawIcon(x + 6, y + 7)

    @SideOnly(Side.CLIENT)
    override fun renderHUDEffect(effect: PotionEffect, gui: Gui, x: Int, y: Int, z: Float, alpha: Float): Unit = drawIcon(x + 3, y + 3)

    @SideOnly(Side.CLIENT)
    private fun drawIcon(x: Int, y: Int) {
        Minecraft.getMinecraft().textureManager.bindTexture(ICON)
        Gui.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, ICON_SIZE, ICON_SIZE, ICON_SIZE.toFloat(), ICON_SIZE.toFloat())
    }
}
