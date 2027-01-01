package com.tacz.legacy.mixin.minecraft;

import com.tacz.legacy.addon.tweaks.Tweaks;
import net.minecraft.enchantment.EnchantmentProtection;
import net.minecraft.util.DamageSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 附加内容“操作调整”的 BulletProtection：弹射物保护对子弹有效。
 * 子弹伤害源本身仍不算弹射物伤害，免得影响其他按弹射物处理的逻辑。
 */
@Mixin(EnchantmentProtection.class)
public abstract class EnchantmentProtectionMixin {
    @Shadow
    @Final
    public EnchantmentProtection.Type protectionType;

    @Inject(method = "calcModifierDamage", at = @At("RETURN"), cancellable = true)
    private void tacz$protectFromBullets(int level, DamageSource source, CallbackInfoReturnable<Integer> cir) {
        if (protectionType == EnchantmentProtection.Type.PROJECTILE && cir.getReturnValueI() == 0
                && !source.canHarmInCreative() && Tweaks.isReducedByProjectileProtection(source)) {
            cir.setReturnValue(level * 2);
        }
    }
}
