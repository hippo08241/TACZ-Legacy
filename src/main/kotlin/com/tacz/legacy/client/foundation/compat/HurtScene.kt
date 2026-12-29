package com.tacz.legacy.client.foundation.compat

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.event.EntityHurtByGunEvent
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.foundation.compat.CompatSuite.Action
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.client.Minecraft
import net.minecraft.entity.SharedMonsterAttributes
import net.minecraft.entity.monster.EntityHusk
import net.minecraft.init.Blocks
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.entity.living.LivingDamageEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side

/** 连射、霰弹、近战与火箭对同一只尸壳（白天不会着火）的伤害：命中次数与实际扣血应当一致，不受无敌时间模组影响 */
internal object HurtScene {
    private const val HEALTH: Double = 1000.0
    private var target: EntityHusk? = null
    private var hits = 0
    private var expected = 0f
    private var damageEvents = 0
    private var shots = 0
    private val mc: Minecraft get() = Minecraft.getMinecraft()

    fun actions(): List<Action> = buildList {
        add(Action(100) { MinecraftForge.EVENT_BUS.register(HurtScene) })
        listOf(Triple("minigun", FireMode.AUTO, 40), Triple("hk_mp5a5", FireMode.AUTO, 20), Triple("m870", FireMode.SEMI, 1), Triple("glock_17", FireMode.SEMI, 1)).forEach { (gun, mode, ticks) ->
            add(Action(2500) { prepare(gun, mode) })
            repeat(ticks) { add(Action(48) { shoot() }) }
            add(Action(1200) {})
            add(Action(200) { report(gun) })
        }
        add(Action(2500) { prepare("rpg7", FireMode.SEMI) })
        add(Action(2500) { shoot() })
        add(Action(200) { report("rpg7") })
        add(Action(2500) { prepare("m4a1", FireMode.SEMI, distance = 1.6) })
        repeat(3) { add(Action(1500) { CompatSuite.server { IGunOperator.fromLivingEntity(it).melee() } }) }
        add(Action(200) { report("melee") })
        add(Action(300) { CompatSuite.server { target?.setDead() }; MinecraftForge.EVENT_BUS.unregister(HurtScene) })
    }

    private fun prepare(gun: String, mode: FireMode, distance: Double = 5.0) {
        hits = 0; expected = 0f; damageEvents = 0; shots = 0
        mc.displayGuiScreen(null)
        mc.player.rotationPitch = 4f
        CompatSuite.server { player ->
            player.connection.setPlayerLocation(player.posX, player.posY, player.posZ, 180f, 4f)
            val stack = ItemStack(LegacyItems.MODERN_KINETIC_GUN)
            LegacyItems.MODERN_KINETIC_GUN.setGunId(stack, ResourceLocation("tacz", gun))
            LegacyItems.MODERN_KINETIC_GUN.setFireMode(stack, mode)
            LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(stack, 200)
            LegacyItems.MODERN_KINETIC_GUN.setBulletInBarrel(stack, true)
            player.inventory.currentItem = 0
            player.inventory.setInventorySlotContents(0, stack)
            target?.setDead()
            val origin = BlockPos(player)
            BlockPos.getAllInBox(origin.add(-3, 0, -9), origin.add(3, 3, -1)).forEach { player.world.setBlockState(it, Blocks.AIR.defaultState, 2) }
            target = EntityHusk(player.world).apply {
                setPositionAndRotation(player.posX, player.posY, player.posZ - distance, 0f, 0f)
                setNoAI(true)
                getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).baseValue = HEALTH
                getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE).baseValue = 1.0
                getEntityAttribute(SharedMonsterAttributes.ARMOR).baseValue = 0.0
                health = HEALTH.toFloat()
                player.world.spawnEntity(this)
            }
        }
        mc.player.inventory.currentItem = 0
    }

    private fun shoot() {
        mc.player.rotationYaw = 180f
        mc.player.rotationPitch = 4f
        if (LegacyClientShootCoordinator.attemptShoot(mc.player, IGunOperator.fromLivingEntity(mc.player)).name == "SUCCESS") {
            shots++
        }
    }

    private fun report(gun: String) = CompatSuite.server {
        val zombie = target ?: return@server
        val lost = zombie.maxHealth - zombie.health
        val ok = hits > 0 && kotlin.math.abs(lost - expected) < maxOf(1f, expected * 0.02f)
        CompatSuite.log("HURT $gun ${if (gun == "rpg7" || gun == "melee") "INFO" else if (ok) "PASS" else "FAIL"} shots=$shots hits=$hits damageEvents=$damageEvents expected=$expected lost=$lost")
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onHurtByGun(event: EntityHurtByGunEvent.Post) {
        if (event.logicalSide == Side.SERVER && event.hurtEntity === target) {
            hits++
            expected += event.amount
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onDamage(event: LivingDamageEvent) {
        if (event.entityLiving === target) {
            damageEvents++
        }
    }
}
