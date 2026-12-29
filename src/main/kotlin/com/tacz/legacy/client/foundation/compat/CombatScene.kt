package com.tacz.legacy.client.foundation.compat

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.foundation.compat.CompatSuite.Action
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.client.Minecraft
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.entity.monster.EntityHusk
import net.minecraft.init.Blocks
import net.minecraft.init.Items
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.entity.living.LivingHurtEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent

/**
 * 用真实的鼠标点击（xdotool）检查持枪时的左右键：近处有敌人或方块时应当只开火或瞄准，不会挥拳、用副手攻击或破坏方块。
 * 近战类模组会抢在按键处理之前拦截鼠标事件，直接调用开火函数测不出来。
 */
internal object CombatScene {
    private val mc: Minecraft get() = Minecraft.getMinecraft()
    private var target: EntityHusk? = null
    private val damage = ArrayList<String>()
    private var swings = 0
    private var swinging = false
    private var aimed = false
    private var ammoBefore = 0
    private var wall: BlockPos? = null

    fun actions(): List<Action> = buildList {
        // 虚拟显示器没有窗口管理器，要自己给游戏窗口焦点
        add(Action(500) { MinecraftForge.EVENT_BUS.register(CombatScene); xdotool("search", "--name", "Minecraft", "windowfocus", "mousemove", "400", "240") })
        click("left_near", 1, 120)
        click("left_hold", 1, 900)
        click("left_offhand_sword", 1, 120, offhand = ItemStack(Items.DIAMOND_SWORD))
        click("left_far", 1, 120, distance = 12.0)
        click("left_block", 1, 120, distance = 0.0)
        click("right_near", 3, 900)
        click("right_offhand_sword", 3, 900, offhand = ItemStack(Items.DIAMOND_SWORD))
        click("melee_key", 0, 100)
        // 对照：空手和铁剑仍按各模组自己的规则攻击
        click("fist", 1, 120, mainhand = ItemStack.EMPTY)
        click("iron_sword", 1, 120, mainhand = ItemStack(Items.IRON_SWORD))
        add(Action(300) { CompatSuite.server { target?.setDead() }; MinecraftForge.EVENT_BUS.unregister(CombatScene) })
    }

    private fun MutableList<Action>.click(
        name: String, button: Int, holdMs: Long, mainhand: ItemStack? = null, offhand: ItemStack = ItemStack.EMPTY, distance: Double = 2.5,
    ) {
        add(Action(2500) { prepare(mainhand ?: rifle(), offhand, distance) })
        add(Action(holdMs) { begin(); if (button == 0) xdotool("key", "v") else xdotool("mousedown", "$button") })
        add(Action(1000) { if (button != 0) xdotool("mouseup", "$button") })
        add(Action(200) { report(name) })
    }

    private fun rifle() = ItemStack(LegacyItems.MODERN_KINETIC_GUN).also {
        LegacyItems.MODERN_KINETIC_GUN.setGunId(it, ResourceLocation("tacz", "ak47"))
        LegacyItems.MODERN_KINETIC_GUN.setFireMode(it, FireMode.AUTO)
        LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(it, AMMO)
        LegacyItems.MODERN_KINETIC_GUN.setBulletInBarrel(it, true)
    }

    private fun prepare(mainhand: ItemStack, offhand: ItemStack, distance: Double) {
        mc.displayGuiScreen(null)
        mc.setIngameFocus()
        mc.player.rotationYaw = 180f
        mc.player.rotationPitch = 4f
        mc.player.inventory.currentItem = 0
        CompatSuite.server { player ->
            player.connection.setPlayerLocation(player.posX, player.posY, player.posZ, 180f, 4f)
            player.inventory.currentItem = 0
            player.inventory.setInventorySlotContents(0, mainhand)
            player.setItemStackToSlot(EntityEquipmentSlot.OFFHAND, offhand)
            target?.setDead()
            target = null
            val origin = BlockPos(player)
            BlockPos.getAllInBox(origin.add(-3, 0, -14), origin.add(3, 3, -1)).forEach { player.world.setBlockState(it, Blocks.AIR.defaultState, 2) }
            wall = null
            if (distance == 0.0) {
                wall = origin.add(0, 1, -2).also { player.world.setBlockState(it, Blocks.STONE.defaultState) }
                return@server
            }
            target = EntityHusk(player.world).apply {
                setPositionAndRotation(player.posX, player.posY, player.posZ - distance, 0f, 0f)
                setNoAI(true)
                getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).baseValue = 1000.0
                getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE).baseValue = 1.0
                getEntityAttribute(SharedMonsterAttributes.ARMOR).baseValue = 0.0
                health = 1000f
                player.world.spawnEntity(this)
            }
        }
    }

    private fun begin() {
        damage.clear(); swings = 0; swinging = mc.player.isSwingInProgress; aimed = false
        ammoBefore = ammo()
    }

    private fun ammo(): Int = mc.player.heldItemMainhand.let { if (it.item === LegacyItems.MODERN_KINETIC_GUN) LegacyItems.MODERN_KINETIC_GUN.getCurrentAmmoCount(it) else -1 }

    private fun report(name: String) = CompatSuite.server { player ->
        val sources = damage.groupingBy { it }.eachCount().map { "${it.key}x${it.value}" }
        val wallState = wall?.let { if (player.world.isAirBlock(it)) " wall=BROKEN" else " wall=kept" }.orEmpty()
        CompatSuite.log("COMBAT $name shots=${ammoBefore - ammo()} damage=$sources swings=$swings aimed=$aimed$wallState focus=${mc.inGameHasFocus}")
    }

    private fun xdotool(vararg arguments: String) {
        ProcessBuilder("xdotool", *arguments).inheritIO().start().waitFor()
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onHurt(event: LivingHurtEvent) {
        if (event.entityLiving === target) {
            damage += "${event.source.damageType}:${"%.1f".format(event.amount)}"
        }
    }

    @SubscribeEvent
    fun onTick(event: TickEvent.ClientTickEvent) {
        val player = mc.player ?: return
        if (event.phase != TickEvent.Phase.END) {
            return
        }
        if (player.isSwingInProgress && !swinging) {
            swings++
        }
        swinging = player.isSwingInProgress
        aimed = aimed || IGunOperator.fromLivingEntity(player).getSynIsAiming()
    }

    private const val AMMO = 30
}
