package com.tacz.legacy.client.resource.index;

import com.tacz.legacy.client.model.BedrockAttachmentModel;
import com.tacz.legacy.client.resource.LazyAsset;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.pojo.display.LaserConfig;
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay;
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentLod;
import com.tacz.legacy.client.resource.pojo.display.gun.TextShow;
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion;
import com.tacz.legacy.util.ColorHex;
import net.minecraft.util.ResourceLocation;
import org.apache.commons.lang3.StringUtils;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Client-side attachment render/runtime index.
 *
 * Mirrors the upstream TACZ ClientAttachmentIndex responsibilities needed for
 * mounted attachment rendering in Legacy: resolve attachment model/texture,
 * adapter/default visibility metadata, and optic view selection metadata.
 */
public class ClientAttachmentIndex {
    /** 模型在第一次使用时才读取 */
    private LazyAsset<BedrockAttachmentModel> attachmentModel;
    private boolean modelExists;
    @Nullable
    private ResourceLocation modelTexture;
    @Nullable
    private ResourceLocation slotTexture;
    private LazyAsset<LodModel> lodModel;
    @Nullable
    private String adapterNodeName;
    private boolean showMuzzle;
    private boolean showMount = true;
    private float idleScopeHeightAdjust = 0;
    private float muzzleFlashOffset = 0;
    private com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig scopeLens;
    private float[] zoom = new float[]{1.0f};
    private int[] views = new int[]{1};
    private boolean scope;
    private boolean sight;
    private float fov = 70.0f;
    private float[] viewsFov = new float[]{70.0f};
    @Nullable
    private LaserConfig laserConfig;
    private boolean overlayVariant;
    @Nullable
    private Vector3f mountOffset;
    private java.util.Map<String, com.tacz.legacy.client.resource.pojo.display.SoundData> sounds = java.util.Collections.emptyMap();

    private ClientAttachmentIndex() {
    }

    public static ClientAttachmentIndex create(AttachmentDisplay display, TACZClientAssetManager assets) {
        ClientAttachmentIndex index = new ClientAttachmentIndex();
        index.slotTexture = display.getSlotTextureLocation();
        index.modelTexture = display.getTexture();
        index.adapterNodeName = display.getAdapterNodeName();
        index.showMuzzle = display.isShowMuzzle();
        index.showMount = display.isShowMount();
        index.idleScopeHeightAdjust = display.getIdleScopeHeightAdjust();
        index.muzzleFlashOffset = display.getMuzzleFlashOffset();
        index.zoom = normalizeZoom(display.getZoom());
        index.views = normalizeViews(display.getViews());
        index.scope = display.isScope();
        index.sight = display.isSight();
        index.fov = display.getFov();
        index.viewsFov = normalizeViewsFov(display.getViewsFov(), index.fov);
        index.overlayVariant = display.isOverlayVariant();
        index.mountOffset = display.getMountOffset();
        index.laserConfig = display.getLaserConfig();
        if (display.getSounds() != null) {
            index.sounds = new java.util.HashMap<>(display.getSounds());
        }
        index.scopeLens = display.getScopeLens();
        index.modelExists = assets.hasModel(display.getModel());
        index.attachmentModel = new LazyAsset<>("attachment model " + display.getModel(), () -> {
            BedrockAttachmentModel model = loadAttachmentModel(display.getModel(), assets, index.scope, index.sight);
            if (model != null) {
                checkTextShow(display, model);
                model.setScopeLens(index.scopeLens);
            }
            return model;
        });
        index.lodModel = new LazyAsset<>("low poly attachment model", () -> loadLodModel(display.getAttachmentLod(), assets, index.scope, index.sight));
        return index;
    }

    private static void checkTextShow(AttachmentDisplay display, BedrockAttachmentModel model) {
        Map<String, TextShow> textShowMap = collectTextShowMap(display.getTextShows());
        model.setTextShowList(textShowMap);
    }

    private static Map<String, TextShow> collectTextShowMap(Map<String, TextShow> configuredTextShows) {
        Map<String, TextShow> textShowMap = new HashMap<>();
        configuredTextShows.forEach((key, textShow) -> {
            if (StringUtils.isNoneBlank(key)) {
                textShow.setColorInt(ColorHex.colorTextToRgbInt(textShow.getColorText()));
                textShowMap.put(key, textShow);
            }
        });
        return textShowMap;
    }

    @Nullable
    private static BedrockAttachmentModel loadAttachmentModel(
            @Nullable ResourceLocation modelLocation,
            TACZClientAssetManager assets,
            boolean scope,
            boolean sight
    ) {
        if (modelLocation == null) {
            return null;
        }
        TACZClientAssetManager.ModelData modelData = assets.getModel(modelLocation);
        if (modelData == null) {
            return null;
        }
        BedrockAttachmentModel model = new BedrockAttachmentModel(modelData.getPojo(), modelData.getVersion());
        model.setIsScope(scope);
        model.setIsSight(sight);
        return model;
    }

    @Nullable
    private static LodModel loadLodModel(@Nullable AttachmentLod lod, TACZClientAssetManager assets, boolean scope, boolean sight) {
        if (lod == null || lod.getModelLocation() == null || lod.getModelTexture() == null) {
            return null;
        }
        TACZClientAssetManager.ModelData modelData = assets.getModel(lod.getModelLocation());
        if (modelData == null) {
            return null;
        }
        BedrockAttachmentModel model = new BedrockAttachmentModel(modelData.getPojo(), modelData.getVersion());
        model.setIsScope(scope);
        model.setIsSight(sight);
        return new LodModel(model, lod.getModelTexture());
    }

    private static float[] normalizeZoom(@Nullable float[] zoomValues) {
        if (zoomValues == null || zoomValues.length == 0) {
            return new float[]{1.0f};
        }
        float[] result = Arrays.copyOf(zoomValues, zoomValues.length);
        for (int i = 0; i < result.length; i++) {
            result[i] = Math.max(1.0f, result[i]);
        }
        return result;
    }

    private static int[] normalizeViews(@Nullable int[] viewValues) {
        if (viewValues == null || viewValues.length == 0) {
            return new int[]{1};
        }
        int[] result = Arrays.copyOf(viewValues, viewValues.length);
        for (int i = 0; i < result.length; i++) {
            result[i] = Math.max(1, result[i]);
        }
        return result;
    }

    /** 没有 views_fov 的瞄具使用 fov（上游一致） */
    static float[] normalizeViewsFov(@Nullable float[] rawViewsFov, float fallbackFov) {
        if (rawViewsFov == null || rawViewsFov.length == 0) {
            return new float[]{fallbackFov};
        }
        float[] result = Arrays.copyOf(rawViewsFov, rawViewsFov.length);
        for (int i = 0; i < result.length; i++) {
            if (!(result[i] > 0.0f)) {
                result[i] = fallbackFov;
            }
        }
        return result;
    }

    @Nullable
    public BedrockAttachmentModel getAttachmentModel() {
        return attachmentModel.get();
    }

    @Nullable
    public ResourceLocation getModelTexture() {
        return modelTexture;
    }

    @Nullable
    public ResourceLocation getSlotTexture() {
        return slotTexture;
    }

    @Nullable
    public LodModel getLodModel() {
        return lodModel.get();
    }

    @Nullable
    public String getAdapterNodeName() {
        return adapterNodeName;
    }

    public boolean isShowMount() {
        return showMount;
    }

    public float getIdleScopeHeightAdjust() {
        return idleScopeHeightAdjust;
    }

    public float getMuzzleFlashOffset() {
        return muzzleFlashOffset;
    }

    public com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig getScopeLens() {
        return scopeLens;
    }

    public boolean isShowMuzzle() {
        return showMuzzle;
    }

    public float[] getZoom() {
        return Arrays.copyOf(zoom, zoom.length);
    }

    public int[] getViews() {
        return Arrays.copyOf(views, views.length);
    }

    /** 部件音效（install / uninstall 等）。 */
    public java.util.Map<String, com.tacz.legacy.client.resource.pojo.display.SoundData> getSounds() {
        return sounds;
    }

    public boolean isScope() {
        return scope;
    }

    public boolean isSight() {
        return sight;
    }

    public float getFov() {
        return fov;
    }

    @Nullable
    public LaserConfig getLaserConfig() {
        return laserConfig;
    }

    public float[] getViewsFov() {
        return Arrays.copyOf(viewsFov, viewsFov.length);
    }

    /** 作为外观变体时：叠加在配件上（true），还是替换配件模型（false） */
    public boolean isOverlayVariant() {
        return overlayVariant;
    }

    /** 作为转接器或叠加变体时：其上配件的位移（Blockbench 单位） */
    @Nullable
    public Vector3f getMountOffset() {
        return mountOffset;
    }

    public boolean hasModel() {
        return modelExists && modelTexture != null;
    }

    public static final class LodModel {
        private final BedrockAttachmentModel model;
        private final ResourceLocation texture;

        private LodModel(BedrockAttachmentModel model, ResourceLocation texture) {
            this.model = model;
            this.texture = texture;
        }

        public BedrockAttachmentModel getModel() {
            return model;
        }

        public ResourceLocation getTexture() {
            return texture;
        }
    }
}
