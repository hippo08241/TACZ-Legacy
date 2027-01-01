package com.tacz.legacy.client.event;

import com.tacz.legacy.api.client.other.KeepingItemRenderer;
import com.tacz.legacy.api.entity.IGunOperator;
import com.tacz.legacy.addon.scope.client.ScopePip;
import com.tacz.legacy.api.item.IAttachment;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.api.item.attachment.AttachmentType;
import com.tacz.legacy.client.resource.GunDisplayInstance;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.gameplay.ClientAimingProgress;
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex;
import com.tacz.legacy.client.resource.pojo.display.gun.AdsCurve;
import com.tacz.legacy.client.resource.pojo.display.gun.AdsFov;
import com.tacz.legacy.common.resource.TACZGunPackPresentation;
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry;
import com.tacz.legacy.util.math.Easing;
import com.tacz.legacy.util.math.MathUtil;
import com.tacz.legacy.util.math.SecondOrderDynamics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

public final class FirstPersonFovHooks {
    private static final SecondOrderDynamics WORLD_FOV_DYNAMICS = new SecondOrderDynamics(0.5f, 1.2f, 0.5f, 0f);
    private static final SecondOrderDynamics ITEM_MODEL_FOV_DYNAMICS = new SecondOrderDynamics(0.5f, 1.2f, 0.5f, 0f);

    @Nullable
    private static Float lastWorldFov;
    @Nullable
    private static Float lastItemModelFov;

    private FirstPersonFovHooks() {
    }

    public static float applyFovModifier(float originalFov, float partialTicks, boolean useFOVSetting) {
        float resolved = useFOVSetting
                ? applyScopeMagnification(originalFov, partialTicks)
                : applyGunModelFovModifying(originalFov, partialTicks);
        if (useFOVSetting) {
            lastWorldFov = resolved;
        } else {
            lastItemModelFov = resolved;
        }
        return resolved;
    }

    @Nullable
    public static Float getLastWorldFov() {
        return lastWorldFov;
    }

    @Nullable
    public static Float getLastItemModelFov() {
        return lastItemModelFov;
    }

    /** 上游 CameraSetupEvent.getFovProgress：有曲线时按曲线，否则 easeInExpo。 */
    public static float computeFovProgress(float aimingProgress, @Nullable AdsCurve curve) {
        if (curve == null) {
            return (float) Easing.easeInExpo(aimingProgress);
        }
        return curve.evaluate(aimingProgress);
    }

    /** 上游：magnificationToFov(1 + (zoom - 1) * fovProgress, fov)。 */
    public static float computeMagnifiedWorldFov(float originalFov, float zoom, float fovProgress) {
        return (float) MathUtil.magnificationToFov(1.0f + (zoom - 1.0f) * fovProgress, originalFov);
    }

    /** 上游：Mth.lerp(fovProgress, modelFov, modifiedFov)。 */
    public static float blendItemModelFov(float modelFov, float modifiedFov, float fovProgress) {
        return modelFov + (modifiedFov - modelFov) * fovProgress;
    }

    /** 上游：开镜优先用瞄具 views_fov[zoom % n]，其次枪的 zoom_model_fov，最后 model_fov。 */
    public static float resolveItemModelFovTarget(@Nullable float[] viewsFov, int zoomNumber, @Nullable Float zoomModelFov, float modelFov) {
        if (viewsFov != null && viewsFov.length > 0) {
            return viewsFov[Math.floorMod(zoomNumber, viewsFov.length)];
        }
        if (zoomModelFov != null && zoomModelFov > 0.0f) {
            return zoomModelFov;
        }
        return modelFov;
    }

    private static float applyScopeMagnification(float originalFov, float partialTicks) {
        EntityLivingBase living = getRenderViewLivingEntity();
        if (living == null) {
            return originalFov;
        }
        ItemStack stack = getRenderedMainItem(living);
        IGun iGun = IGun.getIGunOrNull(stack);
        if (iGun == null) {
            return WORLD_FOV_DYNAMICS.update(originalFov);
        }
        float zoom = ScopePip.worldZoom(stack, iGun.getAimingZoom(stack));
        GunDisplayInstance display = resolveDisplay(iGun, stack);
        AdsFov adsFov = display == null ? null : display.getAdsFov();
        AdsFov.Channel curve = adsFov == null ? null : adsFov.getWorld();
        float fovProgress = computeFovProgress(resolveAimingProgress(living, partialTicks), curve);
        float targetFov = computeMagnifiedWorldFov(originalFov, zoom, fovProgress);
        float smoothedFov = WORLD_FOV_DYNAMICS.update(targetFov);
        return curve == null || curve.isSmooth() ? smoothedFov : targetFov;
    }

    private static float applyGunModelFovModifying(float originalFov, float partialTicks) {
        EntityLivingBase living = getRenderViewLivingEntity();
        if (living == null) {
            return originalFov;
        }
        ItemStack stack = getRenderedMainItem(living);
        IGun iGun = IGun.getIGunOrNull(stack);
        if (iGun == null) {
            return ITEM_MODEL_FOV_DYNAMICS.update(originalFov);
        }
        GunDisplayInstance display = resolveDisplay(iGun, stack);
        // 常驻状态使用枪械本身 model_fov；开镜状态优先使用配件 fov，若无则使用枪械本身 zoom_model_fov。
        float modelFov = display == null ? originalFov : display.getModelFov();
        float modifiedFov = ScopePip.modelFov(stack, resolveGunItemModelFovTarget(iGun, stack, display, modelFov));
        AdsFov adsFov = display == null ? null : display.getAdsFov();
        AdsFov.Channel curve = adsFov == null ? null : adsFov.getModel();
        float fovProgress = computeFovProgress(resolveAimingProgress(living, partialTicks), curve);
        float targetFov = blendItemModelFov(modelFov, modifiedFov, fovProgress);
        float smoothedFov = ITEM_MODEL_FOV_DYNAMICS.update(targetFov);
        return curve == null || curve.isSmooth() ? smoothedFov : targetFov;
    }

    private static float resolveGunItemModelFovTarget(IGun iGun, ItemStack stack, @Nullable GunDisplayInstance display, float modelFov) {
        ItemStack scopeStack = iGun.getAttachment(stack, AttachmentType.SCOPE);
        if (scopeStack.isEmpty()) {
            scopeStack = iGun.getBuiltinAttachment(stack, AttachmentType.SCOPE);
        }
        if (!scopeStack.isEmpty()) {
            IAttachment iAttachment = IAttachment.getIAttachmentOrNull(scopeStack);
            if (iAttachment != null) {
                ClientAttachmentIndex attachmentIndex = TACZClientAssetManager.INSTANCE.getAttachmentVariantIndex(scopeStack);
                if (attachmentIndex == null) {
                    attachmentIndex = TACZClientAssetManager.INSTANCE.getAttachmentIndex(iAttachment.getAttachmentId(scopeStack));
                }
                if (attachmentIndex != null) {
                    return resolveItemModelFovTarget(
                            attachmentIndex.getViewsFov(),
                            iAttachment.getZoomNumber(scopeStack),
                            null,
                            modelFov
                    );
                }
            }
        }
        Float zoomModelFov = display == null ? null : display.getZoomModelFov();
        return resolveItemModelFovTarget(null, 0, zoomModelFov, modelFov);
    }

    @Nullable
    private static GunDisplayInstance resolveDisplay(IGun iGun, ItemStack stack) {
        ResourceLocation displayId = TACZGunPackPresentation.INSTANCE.resolveGunDisplayId(
                TACZGunPackRuntimeRegistry.currentSnapshotForJava(),
                iGun.getGunId(stack)
        );
        return displayId == null ? null : TACZClientAssetManager.INSTANCE.getGunDisplayInstance(displayId);
    }

    @Nullable
    private static EntityLivingBase getRenderViewLivingEntity() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null) {
            return null;
        }
        Entity entity = minecraft.getRenderViewEntity();
        return entity instanceof EntityLivingBase ? (EntityLivingBase) entity : null;
    }

    private static ItemStack getRenderedMainItem(EntityLivingBase living) {
        if (living instanceof EntityPlayerSP && KeepingItemRenderer.getRenderer() != null) {
            ItemStack currentItem = KeepingItemRenderer.getRenderer().getCurrentItem();
            if (currentItem != null && !currentItem.isEmpty()) {
                return currentItem;
            }
        }
        return living.getHeldItemMainhand();
    }

    /** 上游：本地玩家用 tick 间插值的客户端开镜进度，其他实体用同步值（均未经渲染平滑）。 */
    private static float resolveAimingProgress(EntityLivingBase living, float partialTicks) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft != null && living == minecraft.player) {
            return ClientAimingProgress.get(living, partialTicks);
        }
        return IGunOperator.fromLivingEntity(living).getSynAimingProgress();
    }
}