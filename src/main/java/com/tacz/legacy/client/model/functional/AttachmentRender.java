package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.api.item.IAttachment;
import com.tacz.legacy.api.item.attachment.AttachmentType;
import com.tacz.legacy.client.model.BedrockAttachmentModel;
import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.model.IFunctionalRenderer;
import com.tacz.legacy.client.renderer.RenderDistance;
import com.tacz.legacy.client.renderer.item.SlotTextureRenderer;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.util.function.Consumer;

/**
 * Functional renderer for attachments mounted on a gun model node.
 */
public class AttachmentRender implements IFunctionalRenderer {
    private final BedrockGunModel bedrockGunModel;
    private final AttachmentType type;

    public AttachmentRender(BedrockGunModel bedrockGunModel, AttachmentType type) {
        this.bedrockGunModel = bedrockGunModel;
        this.type = type;
    }

    /**
     * 渲染一个装在枪上的配件，包括它的槽位转接器和外观变体。
     *
     * @param deferredSlotAdapter 第一人称的瞄具转接器延后到枪体的模板测试窗口绘制（镜内不显示）；为 null 时立即绘制
     */
    public static void renderAttachment(
            ItemStack attachmentItem,
            ItemStack gunItem,
            AttachmentType type,
            @Nullable ResourceLocation gunTexture,
            boolean bloomOnly,
            @Nullable Consumer<IFunctionalRenderer> deferredSlotAdapter
    ) {
        if (attachmentItem == null || attachmentItem.isEmpty()) {
            return;
        }
        IAttachment iAttachment = IAttachment.getIAttachmentOrNull(attachmentItem);
        if (iAttachment == null) {
            return;
        }
        ResourceLocation attachmentId = iAttachment.getAttachmentId(attachmentItem);
        ClientAttachmentIndex attachmentIndex = TACZClientAssetManager.INSTANCE.getAttachmentIndex(attachmentId);
        if (attachmentIndex == null) {
            // 没有对应的配件，渲染黑紫材质以提醒
            if (!bloomOnly) {
                GlStateManager.pushMatrix();
                GlStateManager.translate(0.0f, -1.5f, 0.0f);
                SlotTextureRenderer.renderMissingAttachment();
                GlStateManager.popMatrix();
                rebindTexture(gunTexture);
            }
            return;
        }
        ClientAttachmentIndex slotAdapter = TACZClientAssetManager.INSTANCE.getSlotAdapterIndex(gunItem, type, attachmentId);
        ClientAttachmentIndex variant = TACZClientAssetManager.INSTANCE.getAttachmentVariantIndex(attachmentItem);

        GlStateManager.pushMatrix();
        GlStateManager.translate(0.0f, -1.5f, 0.0f);
        if (slotAdapter != null) {
            if (deferredSlotAdapter != null && attachmentIndex.isScope()) {
                FloatBuffer capturedModelView = captureCurrentModelView();
                deferredSlotAdapter.accept(light -> withModelView(capturedModelView, () -> {
                    renderModel(slotAdapter, ItemStack.EMPTY, gunItem, false);
                    rebindTexture(gunTexture);
                }));
            } else {
                renderModel(slotAdapter, ItemStack.EMPTY, gunItem, bloomOnly);
            }
            applyMountOffset(slotAdapter.getMountOffset());
        }
        ClientAttachmentIndex rendered = attachmentIndex;
        if (variant != null && variant.isOverlayVariant()) {
            renderModel(variant, attachmentItem, gunItem, bloomOnly);
            applyMountOffset(variant.getMountOffset());
        } else if (variant != null && variant.hasModel()) {
            rendered = variant;
        }
        ClientAttachmentIndex.LodModel lodModel = RenderDistance.isLowPolyPass() ? attachmentIndex.getLodModel() : null;
        if (lodModel != null) {
            renderModel(lodModel.getModel(), lodModel.getTexture(), attachmentItem, gunItem, bloomOnly);
        } else {
            renderModel(rendered, attachmentItem, gunItem, bloomOnly);
        }
        GlStateManager.popMatrix();
        rebindTexture(gunTexture);
    }

    private static void applyMountOffset(@Nullable Vector3f offset) {
        if (offset != null) {
            GlStateManager.translate(offset.x() / 16.0f, -offset.y() / 16.0f, offset.z() / 16.0f);
        }
    }

    private static void rebindTexture(@Nullable ResourceLocation gunTexture) {
        if (gunTexture != null) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(gunTexture);
        }
    }

    private static void renderModel(ClientAttachmentIndex index, ItemStack attachmentItem, ItemStack gunItem, boolean bloomOnly) {
        renderModel(index.getAttachmentModel(), index.getModelTexture(), attachmentItem, gunItem, bloomOnly);
    }

    private static void renderModel(@Nullable BedrockAttachmentModel model, @Nullable ResourceLocation textureId, ItemStack attachmentItem, ItemStack gunItem, boolean bloomOnly) {
        ResourceLocation registeredTexture = textureId == null ? null : TACZClientAssetManager.INSTANCE.getTextureLocation(textureId);
        if (model == null || registeredTexture == null) {
            return;
        }
        Minecraft.getMinecraft().getTextureManager().bindTexture(registeredTexture);
        if (bloomOnly) {
            model.renderBloom(attachmentItem, gunItem);
        } else {
            model.render(attachmentItem, gunItem);
        }
        model.cleanAnimationTransform();
        model.cleanCameraAnimationTransform();
    }

    @Override
    public void render(int light) {
        ItemStack attachmentItem = bedrockGunModel.getAttachmentItem(type);
        if (attachmentItem == null || attachmentItem.isEmpty()) {
            return;
        }
        FloatBuffer capturedModelView = captureCurrentModelView();
        ItemStack gunItem = bedrockGunModel.getCurrentGunItem();
        ResourceLocation gunTexture = bedrockGunModel.getActiveGunTexture();
        bedrockGunModel.delegateRender(delegatedLight -> withModelView(capturedModelView,
                () -> renderAttachment(attachmentItem, gunItem, type, gunTexture, false, null)));
    }

    @Override
    public void renderBloom(int light) {
        ItemStack attachmentItem = bedrockGunModel.getAttachmentItem(type);
        if (attachmentItem == null || attachmentItem.isEmpty()) {
            return;
        }
        renderAttachment(attachmentItem, bedrockGunModel.getCurrentGunItem(), type, bedrockGunModel.getActiveGunTexture(), true, null);
    }

    private static FloatBuffer captureCurrentModelView() {
        FloatBuffer buffer = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, buffer);
        buffer.rewind();
        return buffer;
    }

    private static void withModelView(FloatBuffer capturedModelView, Runnable action) {
        GlStateManager.pushMatrix();
        try {
            capturedModelView.rewind();
            GL11.glLoadMatrix(capturedModelView);
            action.run();
        } finally {
            GlStateManager.popMatrix();
        }
    }
}
