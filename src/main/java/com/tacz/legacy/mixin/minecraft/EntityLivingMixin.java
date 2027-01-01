package com.tacz.legacy.mixin.minecraft;

import com.tacz.legacy.addon.mobgun.MobGuns;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.item.EntityItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 附加内容“生物用枪”：按设置不捡地上的枪，只有被给予枪的生物才会开枪 */
@Mixin(EntityLiving.class)
public abstract class EntityLivingMixin {
    @Inject(method = "updateEquipmentIfNeeded", at = @At("HEAD"), cancellable = true)
    private void tacz$leaveGuns(EntityItem itemEntity, CallbackInfo ci) {
        if (!MobGuns.mayPickUp((EntityLiving) (Object) this, itemEntity.getItem())) {
            ci.cancel();
        }
    }
}
