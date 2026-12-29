package com.tacz.legacy.client.foundation

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.common.block.LegacyBlocks
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.gui.LegacyGuiIds
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.block.Block
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.inventory.GuiContainerCreative
import net.minecraft.client.settings.KeyBinding
import net.minecraft.creativetab.CreativeTabs
import net.minecraft.item.ItemStack
import net.minecraft.util.math.BlockPos
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 测试通过后依次打开各界面供截图：tacz.focusedSmoke.guiStages 用分号分隔，每 4 秒一个阶段。
 * - creative:<标签页名>：打开创造模式物品栏的该标签页
 * - button:<序号>：点击当前界面上第几个可见的按钮
 * - ammo_storage：在玩家旁边放一个装满多种弹药的储存箱并打开
 * - block:<方块 ID>：关闭界面，在准星前方 3 格放一个方块（检查交互提示）
 * - interact：按一次交互键
 */
@SideOnly(Side.CLIENT)
internal object GuiStageSmoke {
    private const val STAGE_MS = 4000L
    private var startedAtMs = 0L
    private var stage = 0

    fun tick(mc: Minecraft) {
        val stages = System.getProperty("tacz.focusedSmoke.guiStages").orEmpty().split(';').filter(String::isNotBlank)
        if (stage >= stages.size || mc.player == null) {
            return
        }
        if (startedAtMs == 0L) {
            startedAtMs = System.currentTimeMillis()
        }
        if (System.currentTimeMillis() - startedAtMs < stage * STAGE_MS) {
            return
        }
        val current = stages[stage++]
        val result = runCatching { run(mc, current) }
        TACZLegacy.logger.info("[FocusedSmoke] GUI_STAGE_{} stage={} result={}", stage, current, result)
    }

    private fun run(mc: Minecraft, stage: String): Any = when (stage.substringBefore(':')) {
        "creative" -> openCreativeTab(mc, stage.substringAfter(':'))
        "button" -> pressButton(mc, stage.substringAfter(':').toInt())
        "ammo_storage" -> openAmmoStorage(mc)
        "block" -> placeBlockAhead(mc, stage.substringAfter(':'))
        "interact" -> pressInteractKey(mc)
        else -> error("unknown stage")
    }

    /** 仅在开发环境（MCP 名称）运行 */
    private fun openCreativeTab(mc: Minecraft, label: String): Any {
        val screen = GuiContainerCreative(mc.player)
        mc.displayGuiScreen(screen)
        val tab = CreativeTabs.CREATIVE_TAB_ARRAY.first { it.tabLabel == label }
        GuiContainerCreative::class.java.getDeclaredMethod("setCurrentCreativeTab", CreativeTabs::class.java)
            .apply { isAccessible = true }
            .invoke(screen, tab)
        return (screen.inventorySlots as GuiContainerCreative.ContainerCreative).itemList.size
    }

    private fun pressButton(mc: Minecraft, index: Int): Any {
        val screen = mc.currentScreen ?: error("no screen")
        @Suppress("UNCHECKED_CAST")
        val buttons = GuiScreen::class.java.getDeclaredField("buttonList").apply { isAccessible = true }.get(screen) as List<GuiButton>
        val button = buttons.filter { it.visible && it.enabled }[index]
        GuiScreen::class.java.getDeclaredMethod("mouseClicked", Int::class.java, Int::class.java, Int::class.java)
            .apply { isAccessible = true }
            .invoke(screen, button.x + button.width / 2, button.y + button.height / 2, 0)
        return button.id
    }

    private fun openAmmoStorage(mc: Minecraft): Any {
        val server = mc.integratedServer ?: error("no server")
        val playerId = mc.player.uniqueID
        server.addScheduledTask {
            val player = server.playerList.getPlayerByUUID(playerId)
            val pos = player.position.up(3)
            player.world.setBlockState(pos, LegacyBlocks.AMMO_STORAGE.defaultState)
            val storage = player.world.getTileEntity(pos) as AmmoStorageTileEntity
            TACZGunPackPresentation.sortedAmmos(TACZGunPackRuntimeRegistry.getSnapshot()).take(9).forEachIndexed { index, (id, _) ->
                val stack = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, id) }
                repeat(1 shl index) { storage.inventory.insert(stack.copy().apply { count = stack.maxStackSize }, false) }
            }
            player.openGui(TACZLegacy, LegacyGuiIds.AMMO_STORAGE, player.world, pos.x, pos.y, pos.z)
        }
        return true
    }

    private fun placeBlockAhead(mc: Minecraft, blockId: String): Any {
        mc.player.closeScreen()
        mc.displayGuiScreen(null)
        val block = Block.getBlockFromName(blockId) ?: error("no block")
        val pos = BlockPos(mc.player.getPositionEyes(1f).add(mc.player.lookVec.scale(3.0)))
        val server = mc.integratedServer ?: error("no server")
        val dimension = mc.player.dimension
        server.addScheduledTask { server.getWorld(dimension).setBlockState(pos, block.defaultState) }
        return pos
    }

    private fun pressInteractKey(mc: Minecraft): Any {
        // Xvfb 下窗口没有焦点，输入处理会被跳过
        mc.inGameHasFocus = true
        KeyBinding.onTick(LegacyKeyBindings.INTERACT.keyCode)
        return mc.objectMouseOver?.typeOfHit.toString()
    }
}
