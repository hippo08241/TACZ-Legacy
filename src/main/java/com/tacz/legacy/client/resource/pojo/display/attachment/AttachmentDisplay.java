package com.tacz.legacy.client.resource.pojo.display.attachment;

import com.tacz.legacy.client.resource.pojo.display.SoundData;
import com.google.common.collect.Maps;
import com.google.gson.annotations.SerializedName;
import com.tacz.legacy.client.resource.pojo.display.LaserConfig;
import com.tacz.legacy.client.resource.pojo.display.gun.TextShow;
import net.minecraft.util.ResourceLocation;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.Map;

/**
 * Attachment display POJO — deserialized from gun pack attachment display JSON.
 * Port of upstream TACZ AttachmentDisplay.
 */
public class AttachmentDisplay {
    @SerializedName("slot")
    private ResourceLocation slotTextureLocation;

    @SerializedName("model")
    private ResourceLocation model;

    @SerializedName("texture")
    private ResourceLocation texture;

    @Nullable
    @SerializedName("lod")
    private AttachmentLod attachmentLod;

    @Nullable
    @SerializedName("adapter")
    private String adapterNodeName;

    @SerializedName("show_muzzle")
    private boolean showMuzzle = false;

    /** 安装此瞄具时是否显示枪上的导轨（mount 组）。自带导轨的瞄具设为 false（上游一致，默认 true） */
    @SerializedName("show_mount")
    private boolean showMount = true;
    /** 未开镜时瞄具的高度补偿（模型像素单位，开镜过程中按 ads_path.y 逐渐归零）。 */
    @SerializedName("idle_scope_height_adjust")
    private float idleScopeHeightAdjust = 0;
    /** 枪口配件：renew 枪口粒子沿枪口方向前移的距离（Blockbench 单位） */
    @SerializedName("muzzle_flash_offset")
    private float muzzleFlashOffset = 0.0f;
    /** 瞄具镜片效果（畸变、色差、暗角、着色、热成像/夜视），缺省为默认光学镜片 */
    @SerializedName("scope_lens")
    private ScopeLensConfig scopeLens = new ScopeLensConfig();

    @Nullable
    @SerializedName("zoom")
    private float[] zoom;

    @Nullable
    @SerializedName("views")
    private int[] views;

    @SerializedName("scope")
    private boolean isScope = false;

    @SerializedName("sight")
    private boolean isSight = false;

    @SerializedName("fov")
    private float fov = 70;

    @Nullable
    @SerializedName("views_fov")
    private float[] viewsFov;

    @Nullable
    @SerializedName("sounds")
    private Map<String, SoundData> sounds;

    @Nullable
    @SerializedName("laser")
    private LaserConfig laserConfig;

    /** 仅外观变体使用：replace（替换配件模型）或 overlay（叠加在配件模型上） */
    @Nullable
    @SerializedName("mode")
    private String variantMode = "replace";

    /** 仅槽位转接器和外观变体使用：其上配件的位移（Blockbench 单位） */
    @Nullable
    @SerializedName("mount_offset")
    private Vector3f mountOffset;

    @SerializedName("text_show")
    private Map<String, TextShow> textShows = Maps.newHashMap();

    public ResourceLocation getSlotTextureLocation() {
        return slotTextureLocation;
    }

    public ResourceLocation getModel() {
        return model;
    }

    public ResourceLocation getTexture() {
        return texture;
    }

    @Nullable
    public AttachmentLod getAttachmentLod() {
        return attachmentLod;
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

    public ScopeLensConfig getScopeLens() {
        return scopeLens;
    }

    public boolean isShowMuzzle() {
        return showMuzzle;
    }

    @Nullable
    public float[] getZoom() {
        return zoom;
    }

    @Nullable
    public int[] getViews() {
        return views;
    }

    public boolean isScope() {
        return isScope;
    }

    public boolean isSight() {
        return isSight;
    }

    public float getFov() {
        return fov;
    }

    @Nullable
    public float[] getViewsFov() {
        return viewsFov;
    }

    @Nullable
    public Map<String, SoundData> getSounds() {
        return sounds;
    }

    @Nullable
    public LaserConfig getLaserConfig() {
        return laserConfig;
    }

    public boolean isOverlayVariant() {
        return "overlay".equals(variantMode);
    }

    @Nullable
    public Vector3f getMountOffset() {
        return mountOffset;
    }

    public Map<String, TextShow> getTextShows() {
        return textShows;
    }

    /**
     * Post-deserialization texture path conversion.
     */
    public void init() {
        if (!Float.isFinite(muzzleFlashOffset) || muzzleFlashOffset < 0.0f) {
            muzzleFlashOffset = 0.0f;
        }
        if (scopeLens == null) {
            scopeLens = new ScopeLensConfig();
        }
        scopeLens.init();
        if (slotTextureLocation != null) {
            slotTextureLocation = expandTexturePath(slotTextureLocation);
        }
        if (texture != null) {
            texture = expandTexturePath(texture);
        }
        if (attachmentLod != null && attachmentLod.getModelTexture() != null) {
            attachmentLod.setModelTexture(expandTexturePath(attachmentLod.getModelTexture()));
        }
    }

    private static ResourceLocation expandTexturePath(ResourceLocation shortId) {
        return new ResourceLocation(shortId.getNamespace(), "textures/" + shortId.getPath() + ".png");
    }
}
