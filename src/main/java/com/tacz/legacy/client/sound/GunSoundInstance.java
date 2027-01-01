package com.tacz.legacy.client.sound;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.addon.tweaks.client.MonoSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.MovingSound;
import net.minecraft.client.audio.Sound;
import net.minecraft.client.audio.SoundEventAccessor;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;

/**
 * 枪械音效实例（上游 1.2.0 GunSoundInstance / EntityTrackingGunSoundInstance）。
 * <p>
 * 音源是枪包 {@code tacz_sounds} 下的 ogg 文件时直接把它交给声音引擎（不经过 sounds.json）；
 * 不存在时按上游回退到 sounds.json 中注册的同名音效事件。衰减固定为 NONE，远近只由创建时按距离缩放的响度决定。
 */
@SideOnly(Side.CLIENT)
public class GunSoundInstance extends MovingSound implements TACZClientSoundHandle {
    private static final SoundEvent PLACEHOLDER_EVENT = new SoundEvent(new ResourceLocation(TACZLegacy.MOD_ID, "gun"));

    /** 音源位置。 */
    public enum Placement {
        /**
         * 自己听到的音效（上游 relative，放在听者处）。1.12 无法设置相对音源，这里跟随本人脚下：
         * 音源在听者正下方时左右声道均衡，与放在听者处听感相同，移动时也不会左右漂移。
         */
        LISTENER,
        /** 固定在播放时实体所在位置（上游非跟随、非相对，例如开火声）。 */
        STATIC,
        /** 跟随实体眼睛高度（上游 EntityTrackingGunSoundInstance）。 */
        TRACKING
    }

    private final Entity entity;
    private final ResourceLocation registryName;
    private final Placement placement;
    private final boolean taczFile;
    private final boolean stopWithOwner;

    public GunSoundInstance(Entity entity, int soundDistance, ResourceLocation registryName, float volume, float pitch,
                            Placement placement, boolean taczFile, boolean stopWithOwner) {
        super(taczFile ? PLACEHOLDER_EVENT : new SoundEvent(registryName), SoundCategory.PLAYERS);
        this.entity = entity;
        this.registryName = registryName;
        this.placement = placement;
        this.taczFile = taczFile;
        this.stopWithOwner = stopWithOwner;
        this.repeat = false;
        this.repeatDelay = 0;
        this.attenuationType = AttenuationType.NONE;
        this.volume = volume;
        this.pitch = pitch;
        updatePosition();
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (placement != Placement.LISTENER && player != null && soundDistance > 0) {
            float distance = (float) Math.sqrt(player.getDistanceSq(this.xPosF, this.yPosF, this.zPosF));
            float scaledVolume = this.volume * (1.0F - Math.min(1.0F, distance / soundDistance));
            this.volume = scaledVolume * scaledVolume;
        }
    }

    @Override
    public void update() {
        if (entity == null || stopWithOwner && isInvalidOwner(entity)) {
            this.donePlaying = true;
            return;
        }
        if (placement != Placement.STATIC) {
            updatePosition();
        }
    }

    /** 上游 isInvalidSoundOwner：实体已移除或正在死亡。 */
    static boolean isInvalidOwner(Entity entity) {
        return entity.isDead || entity instanceof EntityLivingBase && ((EntityLivingBase) entity).getHealth() <= 0;
    }

    @Override
    public ResourceLocation getSoundLocation() {
        return taczFile ? registryName : super.getSoundLocation();
    }

    @Override
    @Nullable
    public SoundEventAccessor createAccessor(SoundHandler handler) {
        if (!taczFile) {
            return super.createAccessor(handler);
        }
        SoundEventAccessor accessor = new SoundEventAccessor(registryName, null);
        Sound resolvedSound = MonoSounds.appliesTo(entity, registryName)
                ? MonoSounds.sound(registryName)
                : new Sound(registryName.toString(), 1.0F, 1.0F, 1, Sound.Type.FILE, false);
        accessor.addSound(resolvedSound);
        this.sound = resolvedSound;
        return accessor;
    }

    public ResourceLocation getRegistryName() {
        return registryName;
    }

    public Placement getPlacement() {
        return placement;
    }

    public Entity getEntity() {
        return entity;
    }

    @Nullable
    @Override
    public ResourceLocation getSoundId() {
        return registryName;
    }

    @Override
    public void stop() {
        this.donePlaying = true;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft != null && minecraft.getSoundHandler() != null) {
            minecraft.getSoundHandler().stopSound(this);
        }
    }

    public boolean isStopped() {
        return this.donePlaying;
    }

    private void updatePosition() {
        if (entity == null) {
            return;
        }
        this.xPosF = (float) entity.posX;
        this.yPosF = (float) (placement == Placement.TRACKING ? entity.posY + entity.getEyeHeight() : entity.posY);
        this.zPosF = (float) entity.posZ;
    }
}
