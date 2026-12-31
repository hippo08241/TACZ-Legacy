package com.tacz.legacy.client.resource;

import com.tacz.legacy.client.animation.third.player.PlayerAnimationAssets;
import com.tacz.legacy.client.resource.pojo.display.gun.ControllableData;
import com.tacz.legacy.api.item.gun.FireMode;
import com.tacz.legacy.client.resource.pojo.display.SoundData;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.api.client.animation.AnimationController;
import com.tacz.legacy.api.client.animation.Animations;
import com.tacz.legacy.api.client.animation.ObjectAnimation;
import com.tacz.legacy.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.legacy.api.client.animation.statemachine.LuaStateMachineFactory;
import com.tacz.legacy.client.animation.statemachine.GunAnimationStateContext;
import com.tacz.legacy.client.model.BedrockAmmoModel;
import com.tacz.legacy.client.model.BedrockAnimatedModel;
import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.resource.gltf.GltfAnimationData;
import com.tacz.legacy.client.resource.pojo.animation.bedrock.BedrockAnimationFile;
import com.tacz.legacy.client.resource.pojo.display.gun.AdsFov;
import com.tacz.legacy.client.resource.pojo.display.gun.AdsPath;
import com.tacz.legacy.client.resource.pojo.display.gun.AdsPreset;
import com.tacz.legacy.client.resource.pojo.display.gun.DefaultAnimationType;
import com.tacz.legacy.client.resource.pojo.display.gun.AmmoCountStyle;
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay;
import com.tacz.legacy.client.resource.pojo.display.gun.GunLod;
import com.tacz.legacy.client.resource.pojo.display.LaserConfig;
import com.tacz.legacy.client.resource.pojo.display.gun.ShellEjection;
import com.tacz.legacy.client.resource.pojo.display.gun.GunTransform;
import com.tacz.legacy.client.resource.pojo.display.gun.TextShow;
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion;
import com.tacz.legacy.sound.SoundManager;
import com.tacz.legacy.util.ColorHex;
import net.minecraft.util.ResourceLocation;
import org.apache.commons.lang3.StringUtils;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.lib.jse.CoerceJavaToLua;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 经过处理和校验的枪械显示运行时数据。
 * Port of upstream TACZ GunDisplayInstance for 1.12.2.
 *
 * 模型和动画在第一次使用时才读取（{@link LazyAsset}），音效、缩放、镜头等小数据在读取枪包时就准备好。
 */
public class GunDisplayInstance {
    private static final ResourceLocation DEFAULT_RIFLE_ANIMATION = new ResourceLocation("tacz", "rifle_default");
    private static final ResourceLocation DEFAULT_PISTOL_ANIMATION = new ResourceLocation("tacz", "pistol_default");

    private LazyAsset<BedrockGunModel> gunModel;
    private LazyAsset<LodModel> lodModel;
    private LazyAsset<LuaAnimationStateMachine<GunAnimationStateContext>> animationStateMachine;
    /** 枪自己指定的弹壳模型，枪和低模共用 */
    private LazyAsset<TACZClientAssetManager.ShellRenderAsset> shellAsset;
    private @Nullable LuaTable stateMachineParam;
    private Map<String, SoundData> sounds = Maps.newHashMap();
    private @Nullable GunTransform transform;
    private @Nullable ShellEjection shellEjection;
    private ResourceLocation modelTexture;
    private float ironZoom = 1.2f;
    private float modelFov = 70f;
    private float zoomModelFov = 70f;
    private @Nullable AdsPath adsPath;
    private @Nullable AdsFov adsFov;
    private boolean showCrosshair = false;
    private AmmoCountStyle ammoCountStyle = AmmoCountStyle.NORMAL;
    private @Nullable LaserConfig laserConfig;
    private Map<String, ControllableData> controllableData = Collections.emptyMap();
    private ResourceLocation playerAnimator3rd = PlayerAnimationAssets.INSTANCE.getDEFAULT_ID();
    private boolean is3rdFixedHand = false;

    private GunDisplayInstance() {}

    @Nullable
    public static GunDisplayInstance create(GunDisplay display, TACZClientAssetManager assets) {
        GunDisplayInstance instance = new GunDisplayInstance();
        try {
            instance.checkTextureAndModel(display, assets);
            instance.checkLod(display, assets);
            instance.checkAnimation(display, assets);
            instance.checkSounds(display);
            instance.checkTransform(display);
            instance.checkShellEjection(display, assets);
            instance.checkLaserConfig(display);
            instance.ironZoom = Math.max(display.getIronZoom(), 1.0f);
            instance.modelFov = display.getModelFov() <= 0 ? 70f : display.getModelFov();
            instance.zoomModelFov = display.getZoomModelFov() <= 0 ? 70f : display.getZoomModelFov();
            instance.checkAds(display, assets);
            instance.showCrosshair = display.isShowCrosshair();
            instance.ammoCountStyle = display.getAmmoCountStyle();
            if (display.getPlayerAnimator3rd() != null) {
                instance.playerAnimator3rd = display.getPlayerAnimator3rd();
                instance.is3rdFixedHand = display.is3rdFixedHand();
            }
            if (display.getControllableData() != null) {
                instance.controllableData = display.getControllableData();
            }
            return instance;
        } catch (Exception e) {
            TACZLegacy.logger.warn("Failed to create GunDisplayInstance: {}", e.getMessage());
            return null;
        }
    }

    private void checkTextureAndModel(GunDisplay display, TACZClientAssetManager assets) {
        ResourceLocation modelLocation = display.getModelLocation();
        if (modelLocation == null) throw new IllegalArgumentException("display missing model");
        if (!assets.hasModel(modelLocation)) throw new IllegalArgumentException("model not found: " + modelLocation);

        ResourceLocation textureLocation = display.getModelTexture();
        if (textureLocation == null) throw new IllegalArgumentException("display missing texture");
        modelTexture = textureLocation;

        gunModel = new LazyAsset<>("gun model " + modelLocation, () -> loadModel(display, assets, modelLocation, true));
    }

    @Nullable
    private BedrockGunModel loadModel(GunDisplay display, TACZClientAssetManager assets, ResourceLocation location, boolean textShow) {
        TACZClientAssetManager.ModelData modelData = assets.getModel(location);
        if (modelData == null) {
            return null;
        }
        BedrockGunModel model = new BedrockGunModel(modelData.getPojo(), modelData.getVersion());
        model.setShellEjection(shellEjection);
        model.setShellRenderAsset(shellAsset.get());
        if (textShow) {
            model.setTextShowList(collectTextShowMap(display.getTextShows()));
        }
        return model;
    }

    private void checkLod(GunDisplay display, TACZClientAssetManager assets) {
        GunLod gunLod = display.getGunLod();
        lodModel = new LazyAsset<>("low poly gun model", () -> {
            if (gunLod == null || gunLod.getModelLocation() == null || gunLod.getModelTexture() == null) {
                return null;
            }
            BedrockGunModel model = loadModel(display, assets, gunLod.getModelLocation(), false);
            return model == null ? null : new LodModel(model, gunLod.getModelTexture());
        });
    }

    private void checkAnimation(GunDisplay display, TACZClientAssetManager assets) {
        ResourceLocation location = display.getAnimationLocation();
        ResourceLocation fallbackLocation = resolveFallbackAnimationLocation(display);
        for (ResourceLocation animation : new ResourceLocation[]{location, fallbackLocation}) {
            if (animation != null && !assets.hasAnimation(animation)) {
                throw new IllegalArgumentException("animation not found: " + animation);
            }
        }
        // Initialize state machine
        ResourceLocation smLocation = display.getStateMachineLocation() == null
                ? new ResourceLocation("tacz", "default_state_machine") : display.getStateMachineLocation();
        LuaTable script = assets.getScript(smLocation);
        if (script == null) {
            TACZLegacy.logger.warn("State machine script not found: {}, gun will have no animation", smLocation);
        }
        animationStateMachine = new LazyAsset<>("animation " + location, () -> {
            BedrockGunModel model = getGunModel();
            if (script == null || model == null) {
                return null;
            }
            return new LuaStateMachineFactory<GunAnimationStateContext>()
                    .setController(createController(assets, model, location, fallbackLocation))
                    .setLuaScripts(script)
                    .build();
        });
        // Load state machine params
        Map<String, Object> params = display.getStateMachineParam();
        if (params != null) {
            stateMachineParam = new LuaTable();
            for (Map.Entry<String, Object> entry : params.entrySet()) {
                stateMachineParam.set(entry.getKey(), CoerceJavaToLua.coerce(entry.getValue()));
            }
        }
    }

    private static AnimationController createController(
            TACZClientAssetManager assets, BedrockGunModel model, @Nullable ResourceLocation location, @Nullable ResourceLocation fallbackLocation) {
        AnimationController controller;
        BedrockAnimationFile animFile = location == null ? null : assets.getAnimationFile(location);
        if (animFile != null) {
            controller = Animations.createControllerFromBedrock(animFile, model);
        } else {
            GltfAnimationData gltfAnimation = location == null ? null : assets.getGltfAnimation(location);
            controller = gltfAnimation == null
                    ? new AnimationController(Lists.newArrayList(), model)
                    : Animations.createControllerFromGltf(gltfAnimation, model);
        }
        BedrockAnimationFile fallbackFile = fallbackLocation == null ? null : assets.getAnimationFile(fallbackLocation);
        if (fallbackFile != null) {
            provideAnimationPrototypesIfAbsent(controller, fallbackFile);
        }
        return controller;
    }

    @Nullable
    static ResourceLocation resolveFallbackAnimationLocation(GunDisplay display) {
        ResourceLocation explicit = display.getDefaultAnimation();
        if (explicit != null) {
            return explicit;
        }
        return resolveBuiltInDefaultAnimation(display.getDefaultAnimationType());
    }

    @Nullable
    static ResourceLocation resolveBuiltInDefaultAnimation(@Nullable DefaultAnimationType type) {
        if (type == null) {
            return null;
        }
        switch (type) {
            case RIFLE:
                return DEFAULT_RIFLE_ANIMATION;
            case PISTOL:
                return DEFAULT_PISTOL_ANIMATION;
            default:
                return null;
        }
    }

    static void provideAnimationPrototypesIfAbsent(AnimationController controller, BedrockAnimationFile animationFile) {
        List<ObjectAnimation> animationList = Animations.createAnimationFromBedrock(animationFile);
        for (ObjectAnimation animation : animationList) {
            controller.providePrototypeIfAbsent(animation.name, () -> new ObjectAnimation(animation));
        }
    }

    /** 上游 1.2.0：显示文件写了音效时，缺少的默认音效（空击、切换模式、命中、击杀、近战）用模组自带音效补上。 */
    private void checkSounds(GunDisplay display) {
        sounds = Maps.newHashMap();
        Map<String, SoundData> soundMaps = display.getSounds();
        if (soundMaps == null || soundMaps.isEmpty()) {
            return;
        }
        sounds.putAll(soundMaps);
        sounds.putIfAbsent(SoundManager.DRY_FIRE_SOUND, defaultSound(SoundManager.DRY_FIRE_SOUND));
        sounds.putIfAbsent(SoundManager.FIRE_SELECT, defaultSound(SoundManager.FIRE_SELECT));
        sounds.putIfAbsent(SoundManager.HEAD_HIT_SOUND, defaultSound(SoundManager.HEAD_HIT_SOUND));
        sounds.putIfAbsent(SoundManager.FLESH_HIT_SOUND, defaultSound(SoundManager.FLESH_HIT_SOUND));
        sounds.putIfAbsent(SoundManager.KILL_SOUND, defaultSound(SoundManager.KILL_SOUND));
        sounds.putIfAbsent(SoundManager.MELEE_BAYONET, defaultSound("melee_bayonet/melee_bayonet_01"));
        sounds.putIfAbsent(SoundManager.MELEE_STOCK, defaultSound("melee_stock/melee_stock_01"));
        sounds.putIfAbsent(SoundManager.MELEE_PUSH, defaultSound("melee_stock/melee_stock_02"));
    }

    private static SoundData defaultSound(String path) {
        return SoundData.of(new ResourceLocation(TACZLegacy.MOD_ID, path));
    }

    private void checkTransform(GunDisplay display) {
        GunTransform t = display.getTransform();
        if (t == null || t.getScale() == null) {
            transform = GunTransform.getDefault();
        } else {
            transform = t;
        }
    }

    private void checkShellEjection(GunDisplay display, TACZClientAssetManager assets) {
        shellEjection = display.getShellEjection();
        // 上游 checkShellModel：枪自己指定的弹壳模型与贴图优先于弹药的弹壳显示
        shellAsset = new LazyAsset<>("shell model", () -> {
            if (shellEjection == null || shellEjection.getModelLocation() == null || shellEjection.getModelTexture() == null) {
                return null;
            }
            ResourceLocation texture = assets.getTextureLocation(shellEjection.getModelTexture());
            TACZClientAssetManager.ModelData modelData = texture == null ? null : assets.getModel(shellEjection.getModelLocation());
            return modelData == null ? null : new TACZClientAssetManager.ShellRenderAsset(
                    new BedrockAmmoModel(modelData.getPojo(), modelData.getVersion()), texture);
        });
    }

    private void checkLaserConfig(GunDisplay display) {
        laserConfig = display.getLaserConfig();
    }

    private static Map<String, TextShow> collectTextShowMap(Map<String, TextShow> configuredTextShows) {
        Map<String, TextShow> textShowMap = Maps.newHashMap();
        configuredTextShows.forEach((key, value) -> {
            if (StringUtils.isNoneBlank(key)) {
                value.setColorInt(ColorHex.colorTextToRgbInt(value.getColorText()));
                textShowMap.put(key, value);
            }
        });
        return textShowMap;
    }

    // --- Getters ---

    /** 读取失败时为 null */
    @Nullable
    public BedrockGunModel getGunModel() {
        return gunModel.get();
    }

    @Nullable
    public LodModel getLodModel() {
        return lodModel.get();
    }

    /** 还没有画过低模时为 null，不会为此读取低模 */
    @Nullable
    public LodModel getLodModelIfLoaded() {
        return lodModel.getIfLoaded();
    }

    /** 第三人称、掉落物等需要的模型是否已经读取 */
    public boolean isModelLoaded(boolean lowPoly) {
        if (lowPoly) {
            if (!lodModel.isLoaded()) {
                return false;
            }
            if (lodModel.getIfLoaded() != null) {
                return true;
            }
        }
        return gunModel.isLoaded();
    }

    /** 提前读取模型；{@code animation} 为 true 时连同第一人称动画。可以在后台线程调用 */
    public void prepare(boolean lowPoly, boolean animation) {
        if (!lowPoly || lodModel.get() == null) {
            gunModel.get();
        }
        if (animation) {
            animationStateMachine.get();
        }
    }

    /**
     * Set the active gun texture for hand renderers so they can restore it
     * after binding the player skin texture.
     */
    public void setActiveGunTexture(@Nullable ResourceLocation texture) {
        BedrockGunModel model = gunModel.get();
        if (model != null) {
            model.setActiveGunTexture(texture);
        }
    }

    @Nullable
    public LuaAnimationStateMachine<GunAnimationStateContext> getAnimationStateMachine() {
        return animationStateMachine.get();
    }

    @Nullable
    public LuaTable getStateMachineParam() {
        return stateMachineParam;
    }

    /** 音效 id（不含响度/音调设置）。 */
    @Nullable
    public ResourceLocation getSound(String name) {
        SoundData data = sounds.get(name);
        return data == null ? null : data.getSound();
    }

    /** 上游 getSounds(name)：带响度/音调设置的音效。 */
    @Nullable
    public SoundData getSoundData(String name) {
        return sounds.get(name);
    }

    public Map<String, SoundData> getSounds() {
        return sounds;
    }

    @Nullable
    public GunTransform getTransform() {
        return transform;
    }

    @Nullable
    public ShellEjection getShellEjection() {
        return shellEjection;
    }

    public ResourceLocation getModelTexture() {
        return modelTexture;
    }

    public float getIronZoom() {
        return ironZoom;
    }

    public float getModelFov() {
        return modelFov;
    }

    public float getZoomModelFov() {
        return zoomModelFov;
    }

    /** 枪自身的 ads_path 优先，其次为预设；四条曲线都有效时才返回。 */
    @Nullable
    public AdsPath getAdsPath() {
        return adsPath;
    }

    /** 枪自身的 ads_fov 优先，其次为预设。 */
    @Nullable
    public AdsFov getAdsFov() {
        return adsFov;
    }

    private void checkAds(GunDisplay display, TACZClientAssetManager assets) {
        ResourceLocation presetId = display.getAdsPreset();
        ResourceLocation legacyId = TACZClientAssetManager.LEGACY_ADS_PRESET_ID;
        AdsPreset preset = assets.getAdsPreset(presetId == null ? legacyId : presetId);
        if (preset == null && presetId != null) {
            TACZLegacy.logger.warn("Missing ADS preset {} referenced by gun display; falling back to {}", presetId, legacyId);
            preset = assets.getAdsPreset(legacyId);
        }
        AdsPath path = display.getAdsPath();
        if (path == null && preset != null) {
            path = preset.getPath();
        }
        adsPath = path != null && path.isValid() ? path : null;
        AdsFov fov = display.getAdsFov();
        adsFov = fov != null ? fov : (preset == null ? null : preset.getFov());
    }

    /** 该开火模式的手柄震动设置；枪包没有填写时为 null */
    @Nullable
    public ControllableData getControllableData(FireMode fireMode) {
        return controllableData.get(fireMode.name().toLowerCase(Locale.ROOT));
    }

    /** 第三人称动作文件；枪包没有指定时使用步枪的动作 */
    public ResourceLocation getPlayerAnimator3rd() {
        return playerAnimator3rd;
    }

    /** 手臂不随俯仰转动（例如抵在腰间的加特林） */
    public boolean is3rdFixedHand() {
        return is3rdFixedHand;
    }

    public boolean isShowCrosshair() {
        return showCrosshair;
    }

    public AmmoCountStyle getAmmoCountStyle() {
        return ammoCountStyle;
    }

    @Nullable
    public LaserConfig getLaserConfig() {
        return laserConfig;
    }

    public static final class LodModel {
        private final BedrockGunModel model;
        private final ResourceLocation texture;

        private LodModel(BedrockGunModel model, ResourceLocation texture) {
            this.model = model;
            this.texture = texture;
        }

        public BedrockGunModel getModel() {
            return model;
        }

        public ResourceLocation getTexture() {
            return texture;
        }
    }
}
