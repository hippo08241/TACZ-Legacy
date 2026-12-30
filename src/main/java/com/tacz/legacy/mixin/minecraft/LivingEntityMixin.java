package com.tacz.legacy.mixin.minecraft;

import com.tacz.legacy.api.entity.IGunOperator;
import com.tacz.legacy.api.entity.KnockBackModifier;
import com.tacz.legacy.api.entity.ReloadState;
import com.tacz.legacy.api.entity.ShootResult;
import com.tacz.legacy.common.entity.shooter.*;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * 将 IGunOperator 和 KnockBackModifier 接口注入到所有 EntityLivingBase 上。
 * 对应上游 TACZ 的 LivingEntityMixin。
 */
@Mixin(EntityLivingBase.class)
public abstract class LivingEntityMixin implements IGunOperator, KnockBackModifier {

    @Unique
    private ShooterDataHolder tacz$dataHolder;

    @Unique
    private LivingEntityDrawGun tacz$drawGun;

    @Unique
    private LivingEntityShoot tacz$shoot;

    @Unique
    private LivingEntityReload tacz$reload;

    @Unique
    private LivingEntityAim tacz$aim;

    @Unique
    private LivingEntityBolt tacz$bolt;

    @Unique
    private LivingEntityFireSelect tacz$fireSelect;

    @Unique
    private LivingEntityMelee tacz$melee;

    @Unique
    private LivingEntitySprint tacz$sprint;

    @Unique
    private LivingEntityAmmoCheck tacz$ammoCheck;

    @Unique
    private LivingEntityUnload tacz$unload;

    @Unique
    private LivingEntityCrawl tacz$crawl;
    @Unique
    private LivingEntityHeat tacz$heat;

    @Inject(method = "<init>*", at = @At("RETURN"))
    private void tacz$onInit(CallbackInfo ci) {
        EntityLivingBase self = (EntityLivingBase) (Object) this;
        tacz$dataHolder = new ShooterDataHolder();
        tacz$drawGun = new LivingEntityDrawGun(self, tacz$dataHolder);
        tacz$shoot = new LivingEntityShoot(self, tacz$dataHolder, tacz$drawGun);
        tacz$reload = new LivingEntityReload(self, tacz$dataHolder, tacz$drawGun, tacz$shoot);
        tacz$aim = new LivingEntityAim(self, tacz$dataHolder, tacz$drawGun);
        tacz$bolt = new LivingEntityBolt(self, tacz$dataHolder, tacz$drawGun, tacz$shoot);
        tacz$fireSelect = new LivingEntityFireSelect(self, tacz$dataHolder);
        tacz$melee = new LivingEntityMelee(self, tacz$dataHolder, tacz$drawGun);
        tacz$sprint = new LivingEntitySprint(self, tacz$dataHolder);
        tacz$ammoCheck = new LivingEntityAmmoCheck(self, tacz$dataHolder);
        tacz$unload = new LivingEntityUnload(self, tacz$dataHolder, tacz$drawGun, tacz$shoot, tacz$melee);
        tacz$crawl = new LivingEntityCrawl(self, tacz$dataHolder);
        tacz$heat = new LivingEntityHeat(self, tacz$dataHolder);
    }

    /**
     * 瞄准、换弹（收尾阶段除外）时不能疾跑，与上游 getProcessedSprintStatus 一致：客户端按住疾跑键时原版每 tick
     * 都会调用 setSprinting(true)，服务端收到 START_SPRINTING 也会调用；两侧都在这里拦下。
     */
    @ModifyVariable(method = "setSprinting", at = @At("HEAD"), argsOnly = true)
    private boolean tacz$blockSprintWhileReloading(boolean sprinting) {
        SprintAttemptNotifier.onSetSprinting((EntityLivingBase) (Object) this, sprinting);
        if (sprinting && tacz$sprint != null && tacz$sprint.shouldBlockSprint()) {
            return false;
        }
        return sprinting;
    }

    // ---- IGunOperator ----

    @Override
    public long getSynShootCoolDown() {
        return tacz$shoot.getShootCoolDown();
    }

    @Override
    public long getSynMeleeCoolDown() {
        return tacz$melee.getMeleeCoolDown();
    }

    @Override
    public long getSynDrawCoolDown() {
        return tacz$drawGun.getDrawCoolDown();
    }

    @Override
    public boolean getSynIsBolting() {
        return tacz$dataHolder.isBolting;
    }

    @Override
    public ReloadState getSynReloadState() {
        return tacz$reload.getReloadState();
    }

    @Override
    public float getSynAimingProgress() {
        return tacz$dataHolder.aimingProgress;
    }

    @Override
    public boolean getSynIsAiming() {
        return tacz$dataHolder.isAiming;
    }

    @Override
    public float getSynSprintTime() {
        return tacz$dataHolder.sprintTimeS;
    }

    @Override
    public void initialData() {
        tacz$dataHolder.initialData();
    }

    @Override
    public void draw(Supplier<ItemStack> gunItemSupplier) {
        tacz$drawGun.draw(gunItemSupplier);
    }

    @Override
    public void holster() {
        tacz$drawGun.holster();
    }

    @Override
    public void bolt() {
        tacz$bolt.bolt();
    }

    @Override
    public void reload() {
        tacz$reload.reload();
    }

    @Override
    public void cancelReload() {
        tacz$reload.cancelReload();
    }

    @Override
    public void forceCancelReload() {
        tacz$reload.forceCancelReload();
    }

    @Override
    public void fireSelect() {
        tacz$fireSelect.fireSelect();
    }

    @Override
    public void aim(boolean isAiming) {
        tacz$aim.aim(isAiming);
    }

    @Override
    public void zoom() {
        tacz$aim.zoom();
    }

    @Override
    public void unloadAmmo() {
        tacz$unload.unloadAmmo();
    }

    @Override
    public void crawl(boolean isCrawl) {
        tacz$crawl.crawl(isCrawl);
    }

    @Override
    public void melee() {
        tacz$melee.melee();
    }

    @Override
    public ShootResult shoot(Supplier<Float> pitch, Supplier<Float> yaw, long timestamp) {
        return tacz$shoot(pitch, yaw, timestamp, 0f, false);
    }

    @Override
    public ShootResult shoot(Supplier<Float> pitch, Supplier<Float> yaw, long timestamp, float chargeProgress) {
        return tacz$shoot(pitch, yaw, timestamp, chargeProgress, true);
    }

    @Unique
    private ShootResult tacz$shoot(Supplier<Float> pitch, Supplier<Float> yaw, long timestamp, float chargeProgress, boolean hasChargeContext) {
        EntityLivingBase self = (EntityLivingBase) (Object) this;
        // 只有玩家的客户端会自行预测换弹和拉栓并比服务端先结束；其他生物由服务端直接控制，与上游一样按实际时间判断
        if (!self.world.isRemote && self instanceof EntityPlayer) {
            tacz$reload.advanceWithinGrace();
            // 拉栓同理：在宽限时间内即可结束时视为已经结束
            if (tacz$dataHolder.isBolting && tacz$dataHolder.boltTimestamp > 0) {
                long originalTimestamp = tacz$dataHolder.boltTimestamp;
                tacz$dataHolder.boltTimestamp = originalTimestamp - LivingEntityShoot.SYNC_GRACE_MS;
                tacz$bolt.tickBolt();
                if (tacz$dataHolder.isBolting) {
                    tacz$dataHolder.boltTimestamp = originalTimestamp;
                }
            }
        }
        return tacz$shoot.shoot(pitch, yaw, timestamp, chargeProgress, hasChargeContext);
    }

    @Override
    public boolean needCheckAmmo() {
        return tacz$ammoCheck.needCheckAmmo();
    }

    @Override
    public boolean consumesAmmoOrNot() {
        return tacz$ammoCheck.consumesAmmoOrNot();
    }

    @Override
    public float getProcessedSprintStatus() {
        return tacz$sprint.getProcessedSprintStatus();
    }

    @Override
    public ShooterDataHolder getDataHolder() {
        return tacz$dataHolder;
    }

    @Override
    public void tick() {
        tacz$reload.tickReload();
        tacz$bolt.tickBolt();
        tacz$aim.tickAimingProgress();
        tacz$melee.tickMelee();
        tacz$sprint.tickSprint();
        tacz$crawl.tickCrawling();
        tacz$heat.tickHeat();
    }

    // ---- KnockBackModifier ----

    @Override
    public void resetKnockBackStrength() {
        tacz$dataHolder.knockbackStrength = -1.0;
    }

    @Override
    public double getKnockBackStrength() {
        return tacz$dataHolder.knockbackStrength;
    }

    @Override
    public void setKnockBackStrength(double strength) {
        tacz$dataHolder.knockbackStrength = strength;
    }
}
