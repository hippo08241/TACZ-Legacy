package com.tacz.legacy.harness.mixin;

import com.tacz.legacy.api.entity.ShootResult;
import com.tacz.legacy.common.entity.shooter.LivingEntityShoot;
import com.tacz.legacy.harness.HarnessLog;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 记录服务端对每次射击请求的判定（包括时间戳被拒绝的 NETWORK_FAIL） */
@Mixin(value = LivingEntityShoot.class, remap = false)
public abstract class LivingEntityShootMixin {
    @Shadow
    @Final
    private EntityLivingBase shooter;

    @Inject(
            method = "shoot(Ljava/util/function/Supplier;Ljava/util/function/Supplier;JFZ)Lcom/tacz/legacy/api/entity/ShootResult;",
            at = @At("RETURN")
    )
    private void harness$logResult(CallbackInfoReturnable<ShootResult> cir) {
        if (!shooter.world.isRemote) {
            HarnessLog.log("SERVER_SHOOT_RESULT shooter=" + shooter.getName() + " gun=" + HarnessLog.gunId(shooter.getHeldItemMainhand())
                    + " result=" + cir.getReturnValue());
        }
    }
}
