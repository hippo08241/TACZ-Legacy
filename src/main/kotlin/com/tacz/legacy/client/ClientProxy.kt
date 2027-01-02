package com.tacz.legacy.client

import com.tacz.legacy.addon.durability.DurabilityClient
import com.tacz.legacy.addon.npc.EntityGunnerNpc
import com.tacz.legacy.addon.npc.client.NpcAvatars
import com.tacz.legacy.addon.npc.client.RenderGunnerNpc
import com.tacz.legacy.addon.scope.client.ScopePip
import com.tacz.legacy.addon.scope.client.ScopePipRenderer
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.addon.tweaks.Tweaks
import com.tacz.legacy.addon.tweaks.client.TweaksClient
import com.tacz.legacy.client.animation.screen.RefitTransform
import com.tacz.legacy.client.animation.third.player.PlayerAnimationManager
import com.tacz.legacy.client.event.FirstPersonRenderGunEvent
import com.tacz.legacy.client.event.GunDisplayCaseHighlightHandler
import com.tacz.legacy.client.event.LegacyClientHitMarkHandler
import com.tacz.legacy.client.event.LegacyClientInputEventHandler
import com.tacz.legacy.client.event.LegacyClientOverlayEventHandler
import com.tacz.legacy.client.event.LegacyMovementFovHandler
import com.tacz.legacy.client.event.LegacyPackNotice
import com.tacz.legacy.client.event.TACZCameraRecoilHandler
import com.tacz.legacy.client.event.TooltipRenderer
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.client.gameplay.LegacyClientPlayerGunBridge
import com.tacz.legacy.client.gui.AmmoStorageScreen
import com.tacz.legacy.client.gui.GunSmithTableScreen
import com.tacz.legacy.client.gui.RecipeViewerHooks
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.client.particle.LegacyParticleFactoryRegistry
import com.tacz.legacy.client.registry.ModelRegisterer
import com.tacz.legacy.client.renderer.RenderDistance
import com.tacz.legacy.client.renderer.block.DisplayGridRenderer
import com.tacz.legacy.client.renderer.block.GunSmithTableTileEntityRenderer
import com.tacz.legacy.client.renderer.block.StatueRenderer
import com.tacz.legacy.client.renderer.block.TargetMinecartRenderer
import com.tacz.legacy.client.renderer.block.TargetRenderer
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.integration.lumenized.TACZBloomBridge
import com.tacz.legacy.client.renderer.entity.RenderKineticBullet
import com.tacz.legacy.client.renderer.item.TACZAmmoItemRenderer
import com.tacz.legacy.client.renderer.item.TACZAttachmentItemRenderer
import com.tacz.legacy.client.renderer.item.TACZBlockItemRenderer
import com.tacz.legacy.client.renderer.item.TACZGunItemRenderer
import com.tacz.legacy.client.resource.GunAssetPreloader
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.TACZClientPackSync
import com.tacz.legacy.client.util.RenderHelper
import com.tacz.legacy.common.CommonProxy
import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import com.tacz.legacy.common.block.entity.GunSmithTableTileEntity
import com.tacz.legacy.common.block.entity.StatueTileEntity
import com.tacz.legacy.common.block.entity.TargetTileEntity
import com.tacz.legacy.common.config.MaterialSubstituteConfigRead
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.entity.TargetMinecartEntity
import com.tacz.legacy.common.entity.shooter.ReloadCancelNotifier
import com.tacz.legacy.common.entity.shooter.SprintAttemptNotifier
import com.tacz.legacy.common.gui.LegacyGuiIds
import com.tacz.legacy.common.inventory.AmmoStorageContainer
import com.tacz.legacy.common.inventory.GunSmithTableContainer
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.integration.controllable.ControllableCompat
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.I18n
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.client.registry.ClientRegistry
import net.minecraftforge.fml.client.registry.IRenderFactory
import net.minecraftforge.fml.client.registry.RenderingRegistry

internal class ClientProxy : CommonProxy() {
    init {
        MinecraftForge.EVENT_BUS.register(ModelRegisterer)
        MinecraftForge.EVENT_BUS.register(ClientConfigEventHandler)
        MinecraftForge.EVENT_BUS.register(RenderDistance)
        MinecraftForge.EVENT_BUS.register(TACZClientPackSync)
        MinecraftForge.EVENT_BUS.register(GunAssetPreloader)
        MinecraftForge.EVENT_BUS.register(LegacyPackNotice)
        // 枪包文本跟随游戏设置里的语言
        TACZGunPackPresentation.clientLanguage = { Minecraft.getMinecraft().gameSettings?.language }
        // 物品提示需要客户端的字体折行与按键名
        LegacyRuntimeTooltipSupport.wrapText = { text, width ->
            Minecraft.getMinecraft().fontRenderer?.listFormattedStringToWidth(text, width) ?: text.lines()
        }
        LegacyRuntimeTooltipSupport.refitKeyName = { LegacyKeyBindings.REFIT.displayName }
        LegacyRuntimeTooltipSupport.shiftDown = { net.minecraft.client.gui.GuiScreen.isShiftKeyDown() }
        MinecraftForge.EVENT_BUS.register(TooltipRenderer)
        MinecraftForge.EVENT_BUS.register(LegacyClientHitMarkHandler)
        MinecraftForge.EVENT_BUS.register(LegacyClientInputEventHandler)
        MinecraftForge.EVENT_BUS.register(LegacyClientOverlayEventHandler)
        MinecraftForge.EVENT_BUS.register(LegacyMovementFovHandler)
        MinecraftForge.EVENT_BUS.register(PlayerAnimationManager)
        MinecraftForge.EVENT_BUS.register(GunDisplayCaseHighlightHandler)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.client.event.DisplayCaseLockHint)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.client.gui.CreativePackSidebar::class.java)
        // RefitTransform also uses @JvmStatic handlers on a Kotlin object.
        MinecraftForge.EVENT_BUS.register(RefitTransform::class.java)
        // FirstPersonRenderGunEvent uses @JvmStatic handlers on a Kotlin object.
        // Forge 1.12 only scans static subscribers when registering the class itself.
        MinecraftForge.EVENT_BUS.register(FirstPersonRenderGunEvent::class.java)
        MinecraftForge.EVENT_BUS.register(TACZCameraRecoilHandler::class.java)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.client.renderer.other.GunHurtBobTweak::class.java)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.client.particle.ParticleEventHandler::class.java)
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.client.renderer.scope.ScopeThermalRenderer::class.java)
        com.tacz.legacy.integration.shaderpack.ShaderPacks.registerIfPresent()
        MinecraftForge.EVENT_BUS.register(com.tacz.legacy.client.sound.GunSoundPlayManager::class.java)
    }

    override fun preInit(): Unit {
        super.preInit()
        RenderingRegistry.registerEntityRenderingHandler(
            EntityKineticBullet::class.java,
            IRenderFactory { manager -> RenderKineticBullet(manager) },
        )
        RenderingRegistry.registerEntityRenderingHandler(TargetMinecartEntity::class.java, IRenderFactory { manager -> TargetMinecartRenderer(manager) })
        RenderingRegistry.registerEntityRenderingHandler(EntityGunnerNpc::class.java, IRenderFactory { manager -> RenderGunnerNpc(manager) })
        MinecraftForge.EVENT_BUS.register(NpcAvatars)
    }

    override fun init(): Unit {
        super.init()
        LegacyKeyBindings.registerAll()
        ControllableCompat.init()
        DurabilityClient.init()
        ScopePip.init()
        TweaksClient.init()
        MinecraftForge.EVENT_BUS.register(ScopePipRenderer)
        LegacyParticleFactoryRegistry.register()
        // 本地玩家的换弹被取消（服务端拒绝、其他模组调用 cancelReload 等）时停止换弹动画
        ReloadCancelNotifier.clientListener = { entity ->
            val player = Minecraft.getMinecraft().player
            if (player != null && entity === player) {
                LegacyClientGunAnimationDriver.cancelReloadAnimation(player.heldItemMainhand)
            }
        }
        // 替代物品的设置改变后（设置界面、重载、服务器同步）刷新配方查看模组
        MaterialSubstituteConfigRead.onChanged = {
            Minecraft.getMinecraft().addScheduledTask { RecipeViewerHooks.onRecipesChanged?.invoke() }
        }
        // 本地玩家按疾跑时尝试打断换弹（上游 LocalPlayerMixin#swapSprintStatus）
        SprintAttemptNotifier.clientListener = { entity ->
            val player = Minecraft.getMinecraft().player
            if (player != null && entity === player && !Tweaks.gun { sprintWhileReloading }) {
                LegacyClientPlayerGunBridge.interruptReload(player)
            }
        }

        // Wire TEISR for gun items (requires "parent": "builtin/entity" in item model JSON)
        LegacyItems.MODERN_KINETIC_GUN.setTileEntityItemStackRenderer(TACZGunItemRenderer)
        LegacyItems.AMMO.setTileEntityItemStackRenderer(TACZAmmoItemRenderer)
        LegacyItems.ATTACHMENT.setTileEntityItemStackRenderer(TACZAttachmentItemRenderer)
        LegacyItems.GUN_SMITH_TABLE.setTileEntityItemStackRenderer(TACZBlockItemRenderer)
        LegacyItems.WORKBENCH_A.setTileEntityItemStackRenderer(TACZBlockItemRenderer)
        LegacyItems.WORKBENCH_B.setTileEntityItemStackRenderer(TACZBlockItemRenderer)
        LegacyItems.WORKBENCH_C.setTileEntityItemStackRenderer(TACZBlockItemRenderer)

        // World-space TESR for gun smith table / workbench blocks
        ClientRegistry.bindTileEntitySpecialRenderer(GunSmithTableTileEntity::class.java, GunSmithTableTileEntityRenderer())
        ClientRegistry.bindTileEntitySpecialRenderer(TargetTileEntity::class.java, TargetRenderer())
        ClientRegistry.bindTileEntitySpecialRenderer(StatueTileEntity::class.java, StatueRenderer())
        ClientRegistry.bindTileEntitySpecialRenderer(
            GunDisplayCaseTileEntity::class.java,
            DisplayGridRenderer(),
        )
        ClientRegistry.bindTileEntitySpecialRenderer(
            GunPegboardTileEntity::class.java,
            DisplayGridRenderer(),
        )
        ModelRegisterer.registerAmmoBoxPropertyOverride()

        // Load client-side assets (models, textures) from the already-loaded gun pack snapshot
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        TACZClientAssetManager.reload(snapshot)
        TACZBloomBridge.initIfPresent()
        // 瞄具镜片遮罩需要模板缓冲，必须在渲染开始前启用（渲染中途启用会重建帧缓冲导致画面错乱）
        RenderHelper.ensureMainFramebufferStencil()
    }

    /**
     * 单人游戏 / 局域网主机执行 /tacz reload 时，客户端与内置服务器共用快照，
     * 在客户端线程重载模型、贴图、动画等显示资源（上游 ReloadCommand.reloadClient）。
     */
    override fun onGunPacksReloaded(): Unit {
        val mc = Minecraft.getMinecraft()
        if (!mc.isIntegratedServerRunning) {
            return
        }
        mc.addScheduledTask {
            TACZClientAssetManager.reload(TACZGunPackRuntimeRegistry.getSnapshot())
        }
    }

    override fun createClientGuiElement(id: Int, player: EntityPlayer, world: World, pos: BlockPos): Any? {
        return when (id) {
            LegacyGuiIds.GUN_SMITH_TABLE -> GunSmithTableScreen(GunSmithTableContainer(player.inventory, world, pos), player.inventory)
            LegacyGuiIds.AMMO_STORAGE -> AmmoStorageScreen(
                AmmoStorageContainer(player, null),
                // 方块刚放下时客户端可能还没收到方块更新，此时用通用标题
                (world.getBlockState(pos).block as? LegacyAmmoStorageBlock)?.localizedName
                    ?: I18n.format("gui.tacz.ammo_storage.title"),
            )
            else -> null
        }
    }
}
