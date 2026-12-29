package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.common.foundation.GunTime;
import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.model.IFunctionalRenderer;
import com.tacz.legacy.client.model.SlotModel;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.pojo.display.gun.MuzzleFlash;
import com.tacz.legacy.integration.optifine.OptifineCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Renders a muzzle flash billboard at the "muzzle_flash" bone position.
 * Port of upstream TACZ MuzzleFlashRender, adapted for 1.12.2 GL immediate mode.
 * <p>
 * The flash is displayed for 50ms after a shot, with a random Z rotation
 * and scale-in animation during the first half of the display period.
 */
public class MuzzleFlashRender implements IFunctionalRenderer {
    private static final SlotModel MUZZLE_FLASH_MODEL = new SlotModel(true);
    /** 50ms display time（测试截图时可用 tacz.focusedSmoke.muzzleFlashHoldMs 延长） */
    private static final long TIME_RANGE = Long.getLong("tacz.focusedSmoke.muzzleFlashHoldMs", 50L);
    private static final String FOCUSED_SMOKE_PROPERTY = "tacz.focusedSmoke";

    public static boolean isSelf = false;
    private static long shootTimeStamp = -1;
    /** 其他实体（其他玩家等）的开火时间戳，由服务端广播的开火消息记录（与上游 TP_SHOOT_TIMESTAMPS 一致） */
    private static final Map<EntityLivingBase, Long> TP_SHOOT_TIMESTAMPS = new WeakHashMap<>();
    /** 第三人称渲染其他实体手中的枪时，由物品渲染器设置为该实体 */
    @Nullable
    public static EntityLivingBase thirdPersonEntity = null;
    /** 第三人称渲染（物品渲染器设置）：此时额外画沿枪管方向的十字面片，侧面也能看到火焰 */
    public static boolean thirdPersonView = false;
    /** 十字面片沿枪管前移的方向（模型空间 z 轴符号） */
    private static final float SIDE_FORWARD = Float.parseFloat(System.getProperty("tacz.muzzleFlashSideForward", "-0.5"));
    /** 正在渲染手持物品层的实体（LayerHeldItemMixin 设置） */
    @Nullable
    public static EntityLivingBase currentLayerEntity = null;
    private static long lastVisibleLogShootTimestamp = Long.MIN_VALUE;
    private static float muzzleFlashRandomRotate = 0;

    /** Set by the renderer before model.render() each frame. */
    @Nullable
    private MuzzleFlash activeMuzzleFlash;

    private final BedrockGunModel bedrockGunModel;

    public MuzzleFlashRender(BedrockGunModel bedrockGunModel) {
        this.bedrockGunModel = bedrockGunModel;
    }

    public static void onShoot() {
        shootTimeStamp = GunTime.nowMillis();
        muzzleFlashRandomRotate = (float) (Math.random() * 360);
    }

    /** 客户端收到其他实体开火时调用 */
    public static void onEntityShoot(EntityLivingBase entity) {
        TP_SHOOT_TIMESTAMPS.put(entity, GunTime.nowMillis());
    }

    private boolean isSilenced() {
        net.minecraft.item.ItemStack gunItem = bedrockGunModel.getCurrentGunItem();
        com.tacz.legacy.api.item.IGun iGun = com.tacz.legacy.api.item.IGun.getIGunOrNull(gunItem);
        if (iGun == null) {
            return false;
        }
        return com.tacz.legacy.client.particle.MuzzleSilenceCheck.isSilenced(gunItem, iGun);
    }

    public void setActiveMuzzleFlash(@Nullable MuzzleFlash muzzleFlash) {
        this.activeMuzzleFlash = muzzleFlash;
    }

    @Override
    public void render(int light) {
        if (OptifineCompat.isRenderShadow()) {
            return;
        }
        long shotAt;
        if (isSelf) {
            shotAt = shootTimeStamp;
        } else if (thirdPersonEntity != null) {
            Long timestamp = TP_SHOOT_TIMESTAMPS.get(thirdPersonEntity);
            if (timestamp == null) {
                return;
            }
            shotAt = timestamp;
        } else {
            return;
        }
        long time = GunTime.nowMillis() - shotAt;
        if (time > TIME_RANGE) {
            if (!isSelf) {
                TP_SHOOT_TIMESTAMPS.remove(thirdPersonEntity);
            }
            return;
        }

        if (activeMuzzleFlash == null) {
            return;
        }
        // renew 枪械的火光由 snowstorm 粒子表现，不再画旧四边形火光（上游 1.2.0）
        if (activeMuzzleFlash.isRenew()) {
            return;
        }
        // 装了消音器（use_silence_sound）时不画火光（上游 SilenceModifier 检查）
        if (isSilenced()) {
            return;
        }
        ResourceLocation texture = activeMuzzleFlash.getTexture();
        if (texture == null) {
            return;
        }
        ResourceLocation registeredTexture = TACZClientAssetManager.INSTANCE.getTextureLocation(texture);
        if (registeredTexture == null) {
            return;
        }

        if (isFocusedSmokeEnabled() && shotAt > 0L && lastVisibleLogShootTimestamp != shotAt) {
            lastVisibleLogShootTimestamp = shotAt;
            TACZLegacy.logger.info(
                    "[FocusedSmoke] MUZZLE_FLASH_VISIBLE self={} entity={} texture={} registered={} ageMs={} scale={}",
                    isSelf,
                    isSelf ? "local" : thirdPersonEntity.getName(),
                    texture,
                    registeredTexture,
                    time,
                    activeMuzzleFlash.getScale()
            );
        }

        float scale = 0.5f * activeMuzzleFlash.getScale();
        float scaleTime = TIME_RANGE / 2.0f;
        scale = time < scaleTime ? (scale * (time / scaleTime)) : scale;
        float previousLightX = OpenGlHelper.lastBrightnessX;
        float previousLightY = OpenGlHelper.lastBrightnessY;

        Minecraft.getMinecraft().getTextureManager().bindTexture(registeredTexture);
        // 火焰是自发光的：关闭 GL 光照（否则会按法线被枪模型的光照压暗，看起来像落在阴影里），并用不染色的纯白顶点色
        boolean lightingWasEnabled = GL11.glIsEnabled(GL11.GL_LIGHTING);
        GlStateManager.disableLighting();
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);

        try {
            // Render translucent background layer
            GlStateManager.pushMatrix();
            {
                GlStateManager.enableBlend();
                GlStateManager.tryBlendFuncSeparate(
                        GlStateManager.SourceFactor.SRC_ALPHA,
                        GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                        GlStateManager.SourceFactor.ONE,
                        GlStateManager.DestFactor.ZERO
                );
                GlStateManager.scale(scale, scale, scale);
                GlStateManager.rotate(muzzleFlashRandomRotate, 0f, 0f, 1f);
                GlStateManager.translate(0f, -1f, 0f);
                // Full brightness for the flash
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
                MUZZLE_FLASH_MODEL.render();
            }
            GlStateManager.popMatrix();

            if (thirdPersonView) {
                // 原版火焰面片垂直于枪管，从侧面看只剩一条线；第三人称再画两片沿枪管的十字面片
                GlStateManager.disableCull();
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
                for (int axis = 0; axis < 2; axis++) {
                    GlStateManager.pushMatrix();
                    GlStateManager.scale(scale, scale, scale);
                    GlStateManager.translate(0f, 0f, SIDE_FORWARD);
                    GlStateManager.rotate(muzzleFlashRandomRotate + axis * 90f, 0f, 0f, 1f);
                    GlStateManager.rotate(90f, 0f, 1f, 0f);
                    GlStateManager.translate(0f, -1f, 0f);
                    MUZZLE_FLASH_MODEL.render();
                    GlStateManager.popMatrix();
                }
                GlStateManager.enableCull();
                GlStateManager.tryBlendFuncSeparate(
                        GlStateManager.SourceFactor.SRC_ALPHA,
                        GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                        GlStateManager.SourceFactor.ONE,
                        GlStateManager.DestFactor.ZERO
                );
            }

            // Render glow layer (smaller, additive)
            GlStateManager.pushMatrix();
            {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
                float glowScale = scale / 2f;
                GlStateManager.scale(glowScale, glowScale, glowScale);
                GlStateManager.rotate(muzzleFlashRandomRotate, 0f, 0f, 1f);
                GlStateManager.translate(0f, -0.9f, 0f);
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
                MUZZLE_FLASH_MODEL.render();
                // Restore blend func
                GlStateManager.tryBlendFuncSeparate(
                        GlStateManager.SourceFactor.SRC_ALPHA,
                        GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                        GlStateManager.SourceFactor.ONE,
                        GlStateManager.DestFactor.ZERO
                );
            }
            GlStateManager.popMatrix();
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, previousLightX, previousLightY);
            if (lightingWasEnabled) {
                GlStateManager.enableLighting();
            }
            GlStateManager.disableBlend();
            ResourceLocation activeGunTexture = bedrockGunModel.getActiveGunTexture();
            if (activeGunTexture != null) {
                Minecraft.getMinecraft().getTextureManager().bindTexture(activeGunTexture);
            }
        }
    }

    private static boolean isFocusedSmokeEnabled() {
        return Boolean.parseBoolean(System.getProperty(FOCUSED_SMOKE_PROPERTY, "false"));
    }
}
