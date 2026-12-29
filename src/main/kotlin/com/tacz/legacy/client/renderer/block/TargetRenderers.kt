package com.tacz.legacy.client.renderer.block

import com.mojang.authlib.GameProfile
import com.mojang.authlib.minecraft.MinecraftProfileTexture
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.model.bedrock.BedrockModel
import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.client.resource.InternalBedrockModels
import com.tacz.legacy.common.block.LegacyTallBlock
import com.tacz.legacy.common.block.LegacyTargetBlock
import com.tacz.legacy.common.block.entity.StatueTileEntity
import com.tacz.legacy.common.block.entity.TargetTileEntity
import com.tacz.legacy.common.block.LegacyStatueBlock
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.TargetMinecartEntity
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.foundation.PlayerProfiles
import net.minecraft.block.state.IBlockState
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType
import net.minecraft.client.renderer.entity.RenderManager
import net.minecraft.client.renderer.entity.RenderMinecart
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sin

private fun texture(path: String) = ResourceLocation(TACZLegacy.MOD_ID, "textures/$path.png")

/** 上游 entityTranslucent：开启混合并双面绘制 */
private inline fun drawTranslucent(draw: () -> Unit) {
    GlStateManager.enableRescaleNormal()
    GlStateManager.enableBlend()
    GlStateManager.tryBlendFuncSeparate(
        GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
        GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
    )
    GlStateManager.disableCull()
    draw()
    GlStateManager.enableCull()
    GlStateManager.disableBlend()
    GlStateManager.disableRescaleNormal()
}

/** 头像是没有厚度的面片，正反面贴图不同，必须剔除背面 */
private fun drawHead(head: BedrockPart) {
    head.visible = true
    GlStateManager.enableCull()
    head.render()
    GlStateManager.disableCull()
}

/** 标靶（上游 TargetRenderer）：倒下和立起时上半部绕支架转动，命名过的标靶显示玩家头像 */
@SideOnly(Side.CLIENT)
internal class TargetRenderer : TileEntitySpecialRenderer<TargetTileEntity>() {
    override fun render(te: TargetTileEntity, x: Double, y: Double, z: Double, partialTicks: Float, destroyStage: Int, alpha: Float) {
        val model = InternalBedrockModels.get("target") ?: return
        val state = te.world.getBlockState(te.pos)
        if (state.block !is LegacyTargetBlock) {
            return
        }
        val degrees = -(te.lastRotation + (te.rotation - te.lastRotation) * partialTicks)
        val head = model.getNode("head") ?: return
        head.visible = false
        model.getNode("target_upper")?.xRot = Math.toRadians(degrees.toDouble()).toFloat()

        GlStateManager.pushMatrix()
        GlStateManager.translate(x + 0.5, y + 0.225, z + 0.5)
        GlStateManager.rotate(-state.getValue(LegacyTallBlock.FACING).horizontalIndex * 90f, 0f, 1f, 0f)
        GlStateManager.rotate(180f, 0f, 0f, 1f)
        GlStateManager.translate(0f, -1.275f, 0.0125f)
        drawTranslucent {
            bindTexture(TEXTURE)
            model.render()
            te.owner?.let { owner ->
                GlStateManager.translate(0f, 1.25f, 0f)
                GlStateManager.rotate(degrees, 1f, 0f, 0f)
                bindTexture(PlayerSkins.of(owner))
                drawHead(head)
            }
        }
        GlStateManager.popMatrix()
    }

    override fun isGlobalRenderer(te: TargetTileEntity): Boolean = true

    private companion object {
        val TEXTURE = texture("block/target")
    }
}

/** 雕像（上游 StatueRenderer）：枪在雕像前上下浮动 */
@SideOnly(Side.CLIENT)
internal class StatueRenderer : TileEntitySpecialRenderer<StatueTileEntity>() {
    override fun render(te: StatueTileEntity, x: Double, y: Double, z: Double, partialTicks: Float, destroyStage: Int, alpha: Float) {
        val model = InternalBedrockModels.get("statue") ?: return
        val state = te.world.getBlockState(te.pos)
        if (state.block !is LegacyStatueBlock) {
            return
        }
        GlStateManager.pushMatrix()
        GlStateManager.translate(x + 0.5, y + 1.5, z + 0.5)
        GlStateManager.rotate(-(state.getValue(LegacyTallBlock.FACING).horizontalIndex + 2) % 4 * 90f, 0f, 1f, 0f)
        GlStateManager.rotate(180f, 0f, 0f, 1f)
        bindTexture(TEXTURE)
        drawBlockEntityModel(model)

        if (!te.gun.isEmpty) {
            GlStateManager.scale(0.5f, 0.5f, 0.5f)
            GlStateManager.translate(0f, -0.875f, -1.2f)
            GlStateManager.rotate(180f, 0f, 0f, 1f)
            GlStateManager.translate(0.0, sin(GunTime.nowMillis() / 500.0) * 0.1, 0.0)
            val lightX = OpenGlHelper.lastBrightnessX
            val lightY = OpenGlHelper.lastBrightnessY
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240f, 240f)
            Minecraft.getMinecraft().renderItem.renderItem(te.gun, TransformType.FIXED)
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY)
        }
        GlStateManager.popMatrix()
    }

    override fun isGlobalRenderer(te: StatueTileEntity): Boolean = true

    private companion object {
        val TEXTURE = texture("block/statue")
    }
}

/** 工作台与雕像：EnableBlockEntityTranslucent 开启时按半透明绘制，否则只有透明与不透明（上游默认） */
internal fun drawBlockEntityModel(model: BedrockModel) {
    if (LegacyConfigManager.client.blockEntityTranslucent) {
        drawTranslucent { model.render() }
        return
    }
    GlStateManager.enableRescaleNormal()
    GlStateManager.disableBlend()
    model.render()
    GlStateManager.disableRescaleNormal()
}

/** 靶车（上游 TargetMinecartRenderer）：模型自带矿车，原版矿车用透明贴图隐藏 */
@SideOnly(Side.CLIENT)
internal class TargetMinecartRenderer(manager: RenderManager) : RenderMinecart<TargetMinecartEntity>(manager) {
    init {
        shadowSize = 0.25f
    }

    override fun getEntityTexture(entity: TargetMinecartEntity): ResourceLocation = EMPTY_TEXTURE

    override fun renderCartContents(entity: TargetMinecartEntity, partialTicks: Float, state: IBlockState) {
        val model = InternalBedrockModels.get("target_minecart") ?: return
        val heads = listOfNotNull(model.getNode("head"), model.getNode("head2"))
        heads.forEach { it.visible = false }

        GlStateManager.pushMatrix()
        // 新版本的矿车渲染器在这之前已经转过 90 度
        GlStateManager.rotate(90f, 0f, 1f, 0f)
        GlStateManager.translate(0.5f, 1.875f, 0.5f)
        GlStateManager.scale(1.5f, 1.5f, 1.5f)
        GlStateManager.rotate(180f, 0f, 0f, 1f)
        GlStateManager.rotate(-90f, 0f, 1f, 0f)
        drawTranslucent {
            bindTexture(TEXTURE)
            model.render()
            if (entity.hasCustomName()) {
                bindTexture(PlayerSkins.of(PlayerSkins.profile(entity.customNameTag)))
                GlStateManager.translate(0f, 1f, -4.5f / 16f)
                heads.forEach { head ->
                    drawHead(head)
                    GlStateManager.translate(0f, 0f, 0.01f)
                }
            }
        }
        GlStateManager.popMatrix()
    }

    private companion object {
        val TEXTURE = texture("entity/target_minecart")
        val EMPTY_TEXTURE = texture("entity/empty")
    }
}

/** 标靶上的头像：有皮肤数据时用玩家皮肤，否则按 UUID 用默认皮肤（与原版头颅相同） */
@SideOnly(Side.CLIENT)
internal object PlayerSkins {
    private val profiles = ConcurrentHashMap<String, GameProfile>()
    private val repository by lazy {
        YggdrasilAuthenticationService(Minecraft.getMinecraft().proxy, UUID.randomUUID().toString()).createProfileRepository()
    }

    fun of(profile: GameProfile): ResourceLocation {
        val skins = Minecraft.getMinecraft().skinManager
        val skin = skins.loadSkinFromCache(profile)[MinecraftProfileTexture.Type.SKIN]
        return if (skin != null) {
            skins.loadSkin(skin, MinecraftProfileTexture.Type.SKIN)
        } else {
            DefaultPlayerSkin.getDefaultSkin(EntityPlayer.getUUID(profile))
        }
    }

    /** 靶车只同步名字，皮肤由客户端查询；查到之前返回只有名字的档案 */
    fun profile(name: String): GameProfile = profiles.computeIfAbsent(name) {
        PlayerProfiles.lookup(name, { repository }, { Minecraft.getMinecraft().sessionService }) { profiles[name] = it }
        GameProfile(null, name)
    }
}
