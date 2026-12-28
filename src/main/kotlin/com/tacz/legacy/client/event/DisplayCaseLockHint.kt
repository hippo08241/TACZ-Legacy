package com.tacz.legacy.client.event

import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.I18n
import net.minecraft.util.EnumHand
import net.minecraft.util.math.RayTraceResult
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.event.entity.player.PlayerInteractEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent

/** 展示柜锁定提示（上游 GunDisplayCaseClientInteractionEvent + DisplayCaseLockHintOverlay）：准星下方显示 2 秒。 */
internal object DisplayCaseLockHint {
    private const val DISPLAY_TICKS: Int = 40
    private const val Y_OFFSET: Int = 32
    private const val COLOR: Int = 0xFFFF55

    private var message: String = ""
    private var ticksRemaining: Int = 0

    /** 空手右键展示柜（潜行是切换锁，不提示） */
    @SubscribeEvent
    fun onUse(event: PlayerInteractEvent.RightClickBlock) {
        if (!event.world.isRemote || event.hand != EnumHand.MAIN_HAND) {
            return
        }
        val player = event.entityPlayer
        if (!player.heldItemMainhand.isEmpty || player.isSneaking || player.isSpectator) {
            return
        }
        showForTarget(Minecraft.getMinecraft(), lockedOnly = false)
    }

    internal fun showForTarget(mc: Minecraft, lockedOnly: Boolean) {
        val hit = mc.objectMouseOver ?: return
        if (hit.typeOfHit != RayTraceResult.Type.BLOCK || mc.world == null) {
            return
        }
        val state = mc.world.getBlockState(hit.blockPos)
        if (state.block !is LegacyGunDisplayCaseBlock) {
            return
        }
        val locked = state.getValue(LegacyGunDisplayCaseBlock.LOCKED)
        if (lockedOnly && !locked) {
            return
        }
        val chord = mc.gameSettings.keyBindSneak.displayName + " + " + mc.gameSettings.keyBindUseItem.displayName
        message = I18n.format(if (locked) "gui.tacz.display_case.locked_hint" else "gui.tacz.display_case.unlocked_hint", chord)
        ticksRemaining = DISPLAY_TICKS
    }

    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase == TickEvent.Phase.END && ticksRemaining > 0) {
            ticksRemaining--
        }
    }

    @SubscribeEvent
    fun onRenderOverlay(event: RenderGameOverlayEvent.Post) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL || ticksRemaining <= 0) {
            return
        }
        val font = Minecraft.getMinecraft().fontRenderer
        val width = event.resolution.scaledWidth
        font.drawString(message, (width - font.getStringWidth(message)) / 2, event.resolution.scaledHeight / 2 + Y_OFFSET, COLOR)
    }
}
