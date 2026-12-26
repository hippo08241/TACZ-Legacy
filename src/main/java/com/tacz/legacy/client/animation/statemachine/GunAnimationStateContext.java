package com.tacz.legacy.client.animation.statemachine;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.api.entity.IGunOperator;
import com.tacz.legacy.api.entity.ReloadState;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.api.item.attachment.AttachmentType;
import com.tacz.legacy.api.item.gun.FireMode;
import com.tacz.legacy.api.util.LuaNbtAccessor;
import com.tacz.legacy.common.foundation.GunTime;
import com.tacz.legacy.client.gameplay.ClientAmmoCount;
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator;
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime;
import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.model.functional.ShellRender;
import com.tacz.legacy.client.resource.GunDisplayInstance;
import com.tacz.legacy.client.resource.pojo.display.gun.ShellEjection;
import com.tacz.legacy.common.resource.BoltType;
import com.tacz.legacy.common.resource.GunCombatData;
import com.tacz.legacy.common.resource.GunDataAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import org.joml.Vector3f;
import org.luaj.vm2.LuaTable;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.function.Function;

/**
 * 枪械动画状态上下文 — Lua 脚本通过此上下文查询枪械/玩家状态。
 * Port of upstream TACZ GunAnimationStateContext, adapted for 1.12.2 APIs.
 */
@SuppressWarnings("unused")
public class GunAnimationStateContext extends ItemAnimationStateContext {
    private static final String HEAT_AMOUNT_TAG = "HeatAmount";

    private ItemStack currentGunItem = ItemStack.EMPTY;
    private @Nullable IGun iGun;
    private @Nullable GunDisplayInstance display;
    private @Nullable GunCombatData gunData;
    private float walkDistAnchor = 0f;
    private @Nullable LuaNbtAccessor nbtUtil;

    private <T> Optional<T> processGunData(java.util.function.BiFunction<IGun, GunDisplayInstance, T> processor) {
        if (iGun != null && display != null) {
            return Optional.ofNullable(processor.apply(iGun, display));
        }
        return Optional.empty();
    }

    private <T> Optional<T> processGunOperator(Function<IGunOperator, T> processor) {
        EntityPlayer player = Minecraft.getMinecraft().player;
        if (player instanceof IGunOperator) {
            return Optional.ofNullable(processor.apply((IGunOperator) player));
        }
        return Optional.empty();
    }

    private <T> Optional<T> processCameraEntity(Function<Entity, T> processor) {
        Entity entity = Minecraft.getMinecraft().getRenderViewEntity();
        if (entity != null) {
            return Optional.ofNullable(processor.apply(entity));
        }
        return Optional.empty();
    }

    public boolean hasBulletInBarrel() {
        return processGunData((iGun, display) -> {
            if (gunData != null && gunData.getBoltType() == BoltType.OPEN_BOLT) {
                return false;
            }
            return iGun.hasBulletInBarrel(currentGunItem);
        }).orElse(false);
    }

    public boolean isOverHeat() {
        return gunData != null
                && gunData.getHasHeatData()
                && iGun != null
                && iGun.isOverheatLocked(currentGunItem);
    }

    public long getShootInterval() {
        if (gunData != null) {
            FireMode fireMode = iGun != null ? iGun.getFireMode(currentGunItem) : FireMode.UNKNOWN;
            if (fireMode == FireMode.BURST && gunData.getBurstMinInterval() > 0) {
                return Math.max((long) (gunData.getBurstMinInterval() * 1000f), 0L);
            }
            if (iGun != null) {
                // 与实际射击相同的射速（开火模式调整、配件、过热）
                return Math.max(com.tacz.legacy.common.resource.GunPropertyCache.Companion.shootIntervalMs(
                        currentGunItem, iGun, iGun.getGunId(currentGunItem), gunData), 0L);
            }
            return Math.max(gunData.getShootIntervalMs(), 0L);
        }
        return 0L;
    }

    public long getLastShootTimestamp() {
        return com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator.INSTANCE.getClientLastShootTimestampMs();
    }

    /** 当前枪械时间（毫秒），单人游戏暂停时不前进。不是 Unix 时间戳，需要真实时间用 {@link #getRealSystemTimestamp()} */
    public long getCurrentTimestamp() {
        return GunTime.nowMillis();
    }

    /** 真实系统时间（Unix 毫秒时间戳），不受游戏暂停影响 */
    public long getRealSystemTimestamp() {
        return System.currentTimeMillis();
    }

    public void adjustClientShootInterval(long alpha) {
        com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator.INSTANCE.adjustClientShootTimestamp(alpha);
    }

    /** 弹匣中的弹药数（不含膛内）；背包直读的枪返回背包弹药数（上游一致） */
    public int getAmmoCount() {
        return processGunData((iGun, display) -> {
            EntityPlayerSP player = Minecraft.getMinecraft().player;
            if (iGun.useInventoryAmmo(currentGunItem) && player != null && player.getHeldItemMainhand() == currentGunItem) {
                return ClientAmmoCount.getCached(player, currentGunItem);
            }
            return iGun.getCurrentAmmoCount(currentGunItem);
        }).orElse(0);
    }

    /** 弹匣容量（含扩容弹匣，不含膛内）。逐发装填的状态机用它计算要装几发 */
    public int getMaxAmmoCount() {
        return processGunData((iGun, display) -> LegacyGunRefitRuntime.INSTANCE.computeAmmoCapacity(currentGunItem)).orElse(0);
    }

    /** 持枪实体（或虚拟备弹）是否还有可消耗的弹药，创造模式恒为 true（上游读摄像机实体） */
    public boolean hasAmmoToConsume() {
        Boolean needCheck = processCameraEntity(entity -> entity instanceof IGunOperator ? ((IGunOperator) entity).needCheckAmmo() : null).orElse(true);
        if (!needCheck) return true;
        if (iGun != null && iGun.useDummyAmmo(currentGunItem)) {
            return iGun.getDummyAmmoAmount(currentGunItem) > 0;
        }
        return processCameraEntity(entity -> {
            if (entity instanceof EntityLivingBase) {
                return iGun != null && iGun.hasInventoryAmmo((EntityLivingBase) entity, currentGunItem, true);
            }
            return false;
        }).orElse(false);
    }

    public int getMagExtentLevel() {
        if (iGun == null) {
            return 0;
        }
        ResourceLocation attachmentId = iGun.getAttachmentId(currentGunItem, AttachmentType.EXTENDED_MAG);
        return MathHelper.clamp(GunDataAccessor.getAttachmentExtendedMagLevel(attachmentId), 0, 3);
    }

    public int getFireMode() {
        return processGunData((iGun, display) -> iGun.getFireMode(currentGunItem).ordinal()).orElse(0);
    }

    /** 本地玩家的瞄准进度（0~1），在两个 tick 之间按 partialTicks 插值（上游 getClientAimingProgress） */
    public float getAimingProgress() {
        return processGunOperator(op -> {
            float prev = op.getDataHolder().prevAimingProgress;
            float current = op.getSynAimingProgress();
            return prev + (current - prev) * MathHelper.clamp(partialTicks, 0f, 1f);
        }).orElse(0f);
    }

    public boolean isAiming() {
        return processGunOperator(op -> op.getSynIsAiming()).orElse(false);
    }

    /** 本地玩家的蓄力进度（上游 1.2.0，与 getAimingProgress 一样读本地玩家） */
    public float getChargeProgress() {
        return processGunOperator(op -> com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator.getChargeProgress()).orElse(0f);
    }

    @Nullable
    private com.tacz.legacy.common.resource.GunChargeData currentChargeData() {
        if (gunData == null || iGun == null) {
            return null;
        }
        return gunData.getChargeData(iGun.getFireMode(currentGunItem));
    }

    /** 当前开火模式的最大蓄力，没有蓄力配置时为 0 */
    public float getMaxCharge() {
        com.tacz.legacy.common.resource.GunChargeData chargeData = currentChargeData();
        return chargeData != null ? chargeData.getMaxCharge() : 0f;
    }

    /** 当前开火模式的开火阈值，没有蓄力配置时为 0 */
    public float getChargeThreshold() {
        com.tacz.legacy.common.resource.GunChargeData chargeData = currentChargeData();
        return chargeData != null ? chargeData.getFireThreshold() : 0f;
    }

    /** 本地玩家本 tick 是否在蓄力（上游 1.2.0，枪包 1.1.8 的默认状态机会调用） */
    public boolean isCharging() {
        return processGunOperator(op -> com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator.isCharging()).orElse(false);
    }

    /** 本地玩家的客户端射击冷却（毫秒），手里不是枪时为 -1 */
    public long getShootCoolDown() {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player == null ? 0L : LegacyClientShootCoordinator.getClientShootCoolDownMs(player);
    }

    public int getReloadStateType() {
        return processCameraEntity(entity -> {
            if (entity instanceof IGunOperator) {
                return ((IGunOperator) entity).getSynReloadState().getStateType().ordinal();
            }
            return ReloadState.StateType.NOT_RELOADING.ordinal();
        }).orElse(ReloadState.StateType.NOT_RELOADING.ordinal());
    }

    public boolean isInputUp() {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player != null && player.movementInput != null && player.movementInput.forwardKeyDown;
    }

    public boolean isInputDown() {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player != null && player.movementInput != null && player.movementInput.backKeyDown;
    }

    public boolean isInputLeft() {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player != null && player.movementInput != null && player.movementInput.leftKeyDown;
    }

    public boolean isInputRight() {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player != null && player.movementInput != null && player.movementInput.rightKeyDown;
    }

    public boolean isInputJumping() {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player != null && player.movementInput != null && player.movementInput.jump;
    }

    public boolean isCrawl() {
        return processGunOperator(op -> op.getDataHolder().isCrawling).orElse(false);
    }

    public boolean isOnGround() {
        return processCameraEntity(entity -> entity.onGround).orElse(false);
    }

    public boolean isCrouching() {
        return processCameraEntity(Entity::isSneaking).orElse(false);
    }

    public boolean shouldSlide() {
        return processCameraEntity(entity -> gunData != null && entity.isSneaking() && gunData.canSlide()).orElse(false);
    }

    public void anchorWalkDist() {
        processCameraEntity(entity -> {
            walkDistAnchor = entity.distanceWalkedModified
                    + (entity.distanceWalkedModified - entity.prevDistanceWalkedModified) * partialTicks;
            return null;
        });
    }

    public float getWalkDist() {
        return processCameraEntity(entity -> {
            float currentWalkDist = entity.distanceWalkedModified
                    + (entity.distanceWalkedModified - entity.prevDistanceWalkedModified) * partialTicks;
            return currentWalkDist - walkDistAnchor;
        }).orElse(0f);
    }

    public void popShellFrom(int index) {
        if (display == null) {
            logFocusedSmokeShellSkipped(index, "display_missing");
            return;
        }
        ShellEjection shellEjection = display.getShellEjection();
        if (shellEjection == null) {
            logFocusedSmokeShellSkipped(index, "shell_ejection_missing");
            return;
        }
        BedrockGunModel gunModel = display.getGunModel();
        if (gunModel == null) {
            logFocusedSmokeShellSkipped(index, "gun_model_missing");
            return;
        }
        Vector3f velocity = shellEjection.getRandomVelocity();
        ShellRender shellRender = gunModel.getShellRender(index);
        boolean mainAdded = false;
        int mainActive = 0;
        if (shellRender != null) {
            shellRender.addShell(velocity);
            mainAdded = true;
            mainActive = shellRender.getActiveShellCount();
        }

        boolean lodAdded = false;
        int lodActive = 0;
        GunDisplayInstance.LodModel lodModel = display.getLodModel();
        if (lodModel != null) {
            ShellRender lodShellRender = lodModel.getModel().getShellRender(index);
            if (lodShellRender != null) {
                lodShellRender.addShell(velocity);
                lodAdded = true;
                lodActive = lodShellRender.getActiveShellCount();
            }
        }

        logFocusedSmokeShellPop(index, shellEjection, mainAdded, lodAdded, mainActive, lodActive);
    }

    public LuaTable getStateMachineParams() {
        if (display != null) {
            LuaTable param = display.getStateMachineParam();
            return param == null ? new LuaTable() : param;
        }
        return new LuaTable();
    }

    /**
     * 当前枪械物品的 NBT 访问器（上游 1.2.0）。只应读取：客户端改写 NBT 会与服务端不一致。
     * 物品没有 NBT 时为 null。
     */
    @Nullable
    public LuaNbtAccessor getNbtAccessor() {
        return nbtUtil;
    }

    public String getAttachment(String type) {
        try {
            AttachmentType t = AttachmentType.valueOf(type);
            if (iGun != null) {
                return iGun.getAttachmentId(currentGunItem, t).toString();
            }
        } catch (IllegalArgumentException ignored) {
        }
        return "tacz:empty";
    }

    public float getHeatProgress() {
        if (gunData == null || !gunData.getHasHeatData()) {
            return 0f;
        }
        float heatMax = gunData.getHeatMax();
        if (heatMax <= 0f) {
            return 0f;
        }
        float heatAmount = currentGunItem.hasTagCompound() ? currentGunItem.getTagCompound().getFloat(HEAT_AMOUNT_TAG) : 0f;
        return MathHelper.clamp(heatAmount / heatMax, 0f, 1f);
    }

    /**
     * 状态机脚本请不要调用此方法。此方法用于状态机更新时设置当前的物品对象。
     */
    public void setCurrentGunItem(ItemStack currentGunItem) {
        this.currentGunItem = currentGunItem;
        this.iGun = IGun.getIGunOrNull(currentGunItem);
        if (iGun != null) {
            ResourceLocation gunId = iGun.getGunId(currentGunItem);
            gunData = GunDataAccessor.getGunData(gunId);
        } else {
            gunData = null;
        }
        NBTTagCompound tag = currentGunItem.getTagCompound();
        if (nbtUtil == null || tag == null || nbtUtil.nbt() != tag) {
            nbtUtil = tag == null ? null : new LuaNbtAccessor(tag);
        }
    }

    public void setDisplay(@Nullable GunDisplayInstance display) {
        this.display = display;
    }

    private void logFocusedSmokeShellPop(int index, ShellEjection shellEjection, boolean mainAdded, boolean lodAdded, int mainActive, int lodActive) {
        if (!isFocusedSmokeEnabled()) {
            return;
        }
        ResourceLocation gunId = iGun != null ? iGun.getGunId(currentGunItem) : null;
        TACZLegacy.logger.info(
                "[FocusedSmoke] SHELL_POP gun={} index={} mainAdded={} lodAdded={} mainActive={} lodActive={} lifetimeMs={} initialVelocity={} randomVelocity={} acceleration={} angularVelocity={}",
                gunId != null ? gunId : "unknown",
                index,
                mainAdded,
                lodAdded,
                mainActive,
                lodActive,
                Math.max((long) (shellEjection.getLivingTime() * 1000.0f), 0L),
                formatVector(shellEjection.getInitialVelocity()),
                formatVector(shellEjection.getRandomVelocity()),
                formatVector(shellEjection.getAcceleration()),
                formatVector(shellEjection.getAngularVelocity())
        );
    }

    private void logFocusedSmokeShellSkipped(int index, String reason) {
        if (!isFocusedSmokeEnabled()) {
            return;
        }
        ResourceLocation gunId = iGun != null ? iGun.getGunId(currentGunItem) : null;
        TACZLegacy.logger.info(
                "[FocusedSmoke] SHELL_POP_SKIPPED gun={} index={} reason={}",
                gunId != null ? gunId : "unknown",
                index,
                reason
        );
    }

    private static boolean isFocusedSmokeEnabled() {
        return Boolean.parseBoolean(System.getProperty("tacz.focusedSmoke", "false"));
    }

    private static String formatVector(Vector3f vector) {
        return String.format("[%.3f,%.3f,%.3f]", vector.x(), vector.y(), vector.z());
    }
}
