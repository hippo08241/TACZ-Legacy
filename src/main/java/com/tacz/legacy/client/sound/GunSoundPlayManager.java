package com.tacz.legacy.client.sound;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.addon.tweaks.client.TweaksClient;
import com.tacz.legacy.client.audio.TACZAudioRequestOrigin;
import com.tacz.legacy.client.audio.TACZAudioRuntime;
import com.tacz.legacy.common.config.LegacyConfigManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.MarkerManager;

import javax.annotation.Nullable;

/**
 * 客户端枪械音效播放（上游 1.2.0 SoundPlayManager）。
 * <p>
 * 每类音效的音源位置与同时播放上限与上游一致：
 * <ul>
 *     <li>自己的一般音效（换弹、检视、拉栓、切枪、近战、空击、击杀、卸弹、改装）：一般上限，放在听者处；</li>
 *     <li>动画关键帧音效：高频上限，自己的放在听者处，别人的跟随实体；</li>
 *     <li>自己的开火声：高频上限，固定在开火位置；</li>
 *     <li>命中提示音：命中上限，自己的放在听者处；</li>
 *     <li>服务端发来的别人的声音：开火声用高频上限、其余用一般上限，跟随实体。</li>
 * </ul>
 * 配置 FirstPersonAnimationSoundTracking 打开时，自己的一般音效与动画音效改为跟随眼睛位置。
 */
@SideOnly(Side.CLIENT)
public class GunSoundPlayManager {
    private static final Marker MARKER = MarkerManager.getMarker("GunSound");
    /** 刚提交的音效在声音线程开始播放前，isSoundPlaying 可能仍为 false，这几 tick 内视为正在播放。 */
    private static final int SUBMIT_GRACE_TICKS = 2;
    private static final SoundConcurrencyLimiter<TrackedSound> LIMITER = new SoundConcurrencyLimiter<>(
            GunSoundPlayManager::isActive, tracked -> tracked.instance.stop());
    @Nullable
    private static volatile SoundPlaybackBackend testingPlaybackBackend;
    private static int clientTicks;

    /** 自己的一般音效（上游 playClientSound(entity, SoundData, ...)）。 */
    @Nullable
    public static TACZClientSoundHandle playClientSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance) {
        boolean tracking = LegacyConfigManager.isFirstPersonAnimationSoundTrackingForJava();
        return play(entity, soundName, volume, pitch, distance, TACZAudioRequestOrigin.GENERIC,
                tracking ? GunSoundInstance.Placement.TRACKING : GunSoundInstance.Placement.LISTENER,
                LegacyConfigManager.defaultSoundConcurrencyLimitForJava());
    }

    /** 动画关键帧音效（上游 playAnimationSound）。 */
    @Nullable
    public static TACZClientSoundHandle playAnimationSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance) {
        GunSoundInstance.Placement placement = GunSoundInstance.Placement.TRACKING;
        if (isLocalPlayer(entity) && !LegacyConfigManager.isFirstPersonAnimationSoundTrackingForJava()) {
            placement = GunSoundInstance.Placement.LISTENER;
        }
        if (soundName != null) {
            TweaksClient.shareSound(entity, soundName, volume, pitch, distance);
        }
        return play(entity, soundName, volume, pitch, distance, TACZAudioRequestOrigin.ANIMATION, placement,
                LegacyConfigManager.highFrequencySoundConcurrencyLimitForJava());
    }

    /** 自己的开火/消音开火声（上游 playShootSound / playSilenceSound）：固定在开火位置。 */
    @Nullable
    public static TACZClientSoundHandle playFireSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance) {
        return play(entity, soundName, volume, pitch, distance, TACZAudioRequestOrigin.GENERIC,
                GunSoundInstance.Placement.STATIC, LegacyConfigManager.highFrequencySoundConcurrencyLimitForJava());
    }

    /** 命中/爆头提示音（上游 playHeadHitSound / playFleshHitSound）。 */
    @Nullable
    public static TACZClientSoundHandle playHitSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance) {
        GunSoundInstance.Placement placement = isLocalPlayer(entity) ? GunSoundInstance.Placement.LISTENER : GunSoundInstance.Placement.TRACKING;
        return play(entity, soundName, volume, pitch, distance, TACZAudioRequestOrigin.GENERIC, placement,
                LegacyConfigManager.hitSoundConcurrencyLimitForJava());
    }

    /** 服务端发来的其他实体的声音（上游 playMessageSound）：跟随实体，开火声使用高频上限。 */
    @Nullable
    public static TACZClientSoundHandle playNetworkSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance, boolean highFrequency) {
        int limit = highFrequency ? LegacyConfigManager.highFrequencySoundConcurrencyLimitForJava() : LegacyConfigManager.defaultSoundConcurrencyLimitForJava();
        return play(entity, soundName, volume, pitch, distance, TACZAudioRequestOrigin.SERVER_MESSAGE,
                GunSoundInstance.Placement.TRACKING, limit);
    }

    @Nullable
    public static TACZClientSoundHandle playNetworkSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance) {
        return playNetworkSound(entity, soundName, volume, pitch, distance, false);
    }

    @Nullable
    private static TACZClientSoundHandle play(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance,
                                              TACZAudioRequestOrigin origin, GunSoundInstance.Placement placement, int concurrencyLimit) {
        if (soundName == null) {
            return null;
        }
        SoundPlaybackBackend backend = testingPlaybackBackend;
        if (backend != null) {
            return backend.play(entity, soundName, volume, pitch, distance, origin);
        }
        return TACZAudioRuntime.play(entity, soundName, volume, pitch, distance, origin,
                taczFile -> playWithMinecraft(entity, soundName, volume, pitch, distance, origin, placement, concurrencyLimit, taczFile));
    }

    /**
     * Public test seam for interval/sound-channel tests.
     */
    public static void setPlaybackBackendForTesting(SoundPlaybackBackend backend) {
        testingPlaybackBackend = backend;
    }

    public static void resetPlaybackBackendForTesting() {
        testingPlaybackBackend = null;
    }

    public static float applyClientDistanceMix(@Nullable Entity entity, float volume, int distance) {
        if (entity == null || distance <= 0) {
            return volume;
        }
        try {
            Minecraft minecraft = Minecraft.getMinecraft();
            EntityPlayerSP player = minecraft == null ? null : minecraft.player;
            if (player == null) {
                return volume;
            }
            float mixVolume = volume * (1.0F - Math.min(1.0F, (float) Math.sqrt(player.getDistanceSq(entity.posX, entity.posY, entity.posZ)) / distance));
            return mixVolume * mixVolume;
        } catch (NoClassDefFoundError ignored) {
            return volume;
        }
    }

    @Nullable
    private static TACZClientSoundHandle playWithMinecraft(@Nullable Entity entity, ResourceLocation soundName, float volume, float pitch, int distance,
                                                           TACZAudioRequestOrigin origin, GunSoundInstance.Placement placement,
                                                           int concurrencyLimit, boolean taczFile) {
        // 上游 canPlaySound：静音实体不发声
        if (entity == null || entity.isSilent()) {
            return null;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.getSoundHandler() == null) {
            return null;
        }
        SoundHandler handler = minecraft.getSoundHandler();
        if (concurrencyLimit > 0) {
            LIMITER.beforePlay(entity.getEntityId(), soundName, concurrencyLimit);
        }
        boolean stopWithOwner = concurrencyLimit > 0 || placement == GunSoundInstance.Placement.TRACKING;
        GunSoundInstance instance = new GunSoundInstance(entity, distance, soundName, volume, pitch, placement, taczFile, stopWithOwner);
        TACZLegacy.logger.debug(MARKER, "Playing gun sound {} via {} (vol={}, pitch={}, dist={}, placement={}, file={})",
                soundName, origin, volume, pitch, distance, placement, taczFile);
        handler.playSound(instance);
        if (concurrencyLimit > 0) {
            LIMITER.track(entity.getEntityId(), soundName, new TrackedSound(instance, clientTicks));
        }
        return instance;
    }

    private static boolean isActive(TrackedSound tracked) {
        if (tracked.instance.isStopped()) {
            return false;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        SoundHandler handler = minecraft == null ? null : minecraft.getSoundHandler();
        return handler != null && handler.isSoundPlaying(tracked.instance)
                || clientTicks - tracked.submittedTick <= SUBMIT_GRACE_TICKS;
    }

    /** 上游 onClientTick：每 5 tick 清理已结束的音效；离开世界时停止并清空。 */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        clientTicks++;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.world == null) {
            LIMITER.stopAll();
            return;
        }
        if (clientTicks % 5 == 0 && !LIMITER.isEmpty()) {
            LIMITER.prune();
        }
    }

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        if (event.getWorld().isRemote) {
            TACZClientGunSoundCoordinator.forgetPlayGunSound();
        }
    }

    private static boolean isLocalPlayer(@Nullable Entity entity) {
        if (entity == null) {
            return false;
        }
        try {
            Minecraft minecraft = Minecraft.getMinecraft();
            return minecraft != null && entity == minecraft.player;
        } catch (NoClassDefFoundError ignored) {
            return false;
        }
    }

    @FunctionalInterface
    public interface SoundPlaybackBackend {
        @Nullable
        TACZClientSoundHandle play(@Nullable Entity entity, ResourceLocation soundName, float volume, float pitch, int distance, TACZAudioRequestOrigin origin);
    }

    private static final class TrackedSound {
        private final GunSoundInstance instance;
        private final int submittedTick;

        private TrackedSound(GunSoundInstance instance, int submittedTick) {
            this.instance = instance;
            this.submittedTick = submittedTick;
        }
    }
}
