package com.tacz.legacy.addon.tweaks

import com.tacz.legacy.common.entity.BulletDamageSources
import net.minecraft.entity.player.EntityPlayer
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.event.entity.living.LivingHurtEvent
import net.minecraftforge.fml.common.Loader
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * First Aid：子弹打中哪里就伤到哪个部位。
 *
 * First Aid 在 ProjectileImpactEvent 里记下命中的投射物（子弹已经会发出这个事件），
 * 在最低优先级的 LivingHurtEvent 里只对弹射物伤害使用它，其余随机分配部位。子弹不算弹射物伤害
 * （否则弹射物保护会减免它），所以在它处理之前让下一次询问回答“是”，只有这一次。
 */
internal object FirstAidCompat {
    fun init() {
        if (Loader.isModLoaded("firstaid")) {
            MinecraftForge.EVENT_BUS.register(this)
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    fun onHurt(event: LivingHurtEvent) {
        if (event.entityLiving is EntityPlayer && !event.entityLiving.world.isRemote && Tweaks.isOn { compat.firstAid }) {
            (event.source as? BulletDamageSources.Bullet)?.answerProjectileOnce()
        }
    }
}
