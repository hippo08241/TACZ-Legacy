package com.tacz.legacy.client.sound;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.addon.tweaks.client.MonoSounds;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.mixin.minecraft.client.MinecraftInvoker;
import com.tacz.legacy.mixin.minecraft.client.SoundHandlerInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.resources.data.MetadataSerializer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.LoaderState;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import java.awt.image.BufferedImage;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Resource-pack bridge exposing gun pack sound assets to Minecraft's sound system.
 */
@SideOnly(Side.CLIENT)
public final class GunPackSoundResourcePack implements IResourcePack {
    private static final GunPackSoundResourcePack INSTANCE = new GunPackSoundResourcePack();

    private static final String SOUNDS_JSON = "sounds.json";

    private volatile Set<String> resourceDomains = Collections.emptySet();
    /** 带有原版格式 sounds.json 的命名空间 */
    private volatile Set<String> soundEventDomains = Collections.emptySet();

    private GunPackSoundResourcePack() {
    }

    @SuppressWarnings("deprecation")
    public static synchronized void synchronize(Set<ResourceLocation> soundResources, Set<String> soundEventDomains, boolean enabled) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null) {
            return;
        }
        boolean soundEventsChanged = !soundEventDomains.equals(INSTANCE.soundEventDomains);
        INSTANCE.soundEventDomains = Collections.unmodifiableSet(new LinkedHashSet<>(soundEventDomains));
        if (!enabled) {
            INSTANCE.resourceDomains = Collections.emptySet();
            boolean removed = removeInstalled(minecraft);
            if (removed) {
                TACZLegacy.logger.info("Refreshing resources after disabling gun pack sound bridge");
                minecraft.refreshResources();
            }
            return;
        }

        LinkedHashSet<String> newDomains = new LinkedHashSet<>();
        for (ResourceLocation soundId : soundResources) {
            newDomains.add(soundId.getNamespace());
        }
        newDomains.addAll(soundEventDomains);
        // 加进默认资源包列表，之后完整重载资源（F3+T、切换资源包）时会一起载入
        Set<String> oldDomains = ensureInstalled(minecraft) ? Collections.emptySet() : INSTANCE.resourceDomains;
        LinkedHashSet<String> addedDomains = new LinkedHashSet<>(newDomains);
        addedDomains.removeAll(oldDomains);
        if (!addedDomains.isEmpty()) {
            register(minecraft, addedDomains);
        }
        INSTANCE.resourceDomains = Collections.unmodifiableSet(newDomains);
        if (soundEventsChanged && minecraft.getSoundHandler() != null) {
            if (Loader.instance().hasReachedState(LoaderState.AVAILABLE)) {
                minecraft.getSoundHandler().onResourceManagerReload(minecraft.getResourceManager());
            } else {
                addSoundEvents(minecraft.getSoundHandler());
            }
        }
    }

    /** 启动时声音系统早就读过 sounds.json，而且可能正在另一个线程里打开；只补上枪包的声音事件，不重启它 */
    private static void addSoundEvents(SoundHandler handler) {
        SoundHandlerInvoker invoker = (SoundHandlerInvoker) handler;
        for (String domain : INSTANCE.soundEventDomains) {
            try {
                invoker.tacz$getSoundMap(INSTANCE.getInputStream(new ResourceLocation(domain, SOUNDS_JSON)))
                    .forEach((name, sounds) -> invoker.tacz$loadSoundResource(new ResourceLocation(domain, name), sounds));
            } catch (IOException | RuntimeException exception) {
                TACZLegacy.logger.warn("Could not read {} of the gun pack {}: {}", SOUNDS_JSON, domain, exception.toString());
            }
        }
    }

    /** 这个资源包只提供音效文件，加进资源管理器就能用；完整重载要重新处理所有模组的模型和贴图，会让启动慢很多 */
    private static void register(Minecraft minecraft, Set<String> domains) {
        INSTANCE.resourceDomains = domains;
        IResourceManager manager = minecraft.getResourceManager();
        if (manager instanceof SimpleReloadableResourceManager) {
            ((SimpleReloadableResourceManager) manager).reloadResourcePack(INSTANCE);
        } else {
            minecraft.refreshResources();
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean ensureInstalled(Minecraft minecraft) {
        List<IResourcePack> defaultResourcePacks = getDefaultResourcePacks(minecraft);
        if (defaultResourcePacks.contains(INSTANCE)) {
            return false;
        }
        defaultResourcePacks.add(INSTANCE);
        return true;
    }

    @SuppressWarnings("unchecked")
    private static boolean removeInstalled(Minecraft minecraft) {
        return getDefaultResourcePacks(minecraft).remove(INSTANCE);
    }

    @SuppressWarnings("unchecked")
    private static List<IResourcePack> getDefaultResourcePacks(Minecraft minecraft) {
        if (!(minecraft instanceof MinecraftInvoker)) {
            throw new IllegalStateException("MinecraftInvoker mixin not applied; unable to access default resource packs safely");
        }
        return ((MinecraftInvoker) minecraft).tacz$getDefaultResourcePacks();
    }

    /**
     * 原版总是在 sounds/ 里找 ogg：枪包的枪声放在 tacz_sounds/，用原版 sounds.json 定义的声音仍在 sounds/。
     *
     * @return 枪包里的位置；没有时返回 null
     */
    @Nullable
    private ResourceLocation locate(ResourceLocation location) {
        String path = location.getPath();
        if (path.equals(SOUNDS_JSON)) {
            return soundEventDomains.contains(location.getNamespace()) ? location : null;
        }
        if (path.endsWith(MonoSounds.SUFFIX)) {
            path = path.substring(0, path.length() - MonoSounds.SUFFIX.length()) + ".ogg";
        }
        if (!path.endsWith(".ogg")) {
            return null;
        }
        if (path.startsWith("sounds/")) {
            ResourceLocation gunSound = new ResourceLocation(location.getNamespace(), "tacz_sounds/" + path.substring("sounds/".length()));
            if (TACZClientAssetManager.INSTANCE.hasPackAsset(gunSound)) {
                return gunSound;
            }
            if (!soundEventDomains.contains(location.getNamespace())) {
                return null;
            }
        }
        ResourceLocation sound = new ResourceLocation(location.getNamespace(), path);
        return TACZClientAssetManager.INSTANCE.hasPackAsset(sound) ? sound : null;
    }

    @Override
    public InputStream getInputStream(ResourceLocation location) throws IOException {
        ResourceLocation located = locate(location);
        InputStream stream = located == null ? null : TACZClientAssetManager.INSTANCE.openPackAsset(located);
        if (stream == null) {
            throw new FileNotFoundException(location.toString());
        }
        return stream;
    }

    @Override
    public boolean resourceExists(ResourceLocation location) {
        return locate(location) != null;
    }

    @Override
    public Set<String> getResourceDomains() {
        return resourceDomains;
    }

    @Override
    @Nullable
    public <T extends IMetadataSection> T getPackMetadata(MetadataSerializer metadataSerializer, String metadataSectionName) {
        return null;
    }

    @Override
    public BufferedImage getPackImage() {
        return new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
    }

    @Override
    public String getPackName() {
        return "TACZ Gun Pack Sounds";
    }
}
