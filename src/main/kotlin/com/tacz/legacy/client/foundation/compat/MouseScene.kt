package com.tacz.legacy.client.foundation.compat

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.client.foundation.compat.CompatSuite.Action
import com.tacz.legacy.common.block.LegacyBlocks
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.gui.LegacyGuiIds
import com.tacz.legacy.common.inventory.AmmoStorageContainer
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.gui.inventory.GuiContainer
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.inventory.InventoryBasic
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import org.lwjgl.opengl.Display

/** 用真实的鼠标输入（xdotool）操作弹药盒、弹药和弹药储存箱，每一步之后记录两端的物品与弹药总数 */
internal object MouseScene {
    private const val RIFLE: String = "tacz:762x39"
    private const val PISTOL: String = "tacz:9mm"
    private const val SETTLE_MS: Long = 700
    private val mc: Minecraft get() = Minecraft.getMinecraft()

    fun actions(): List<Action> = buildList {
        add(Action(800) { mc.displayGuiScreen(null); openChest() })
        add(Action(200) { report("chest_open") })
        steps(chestSteps())
        // 先等服务端处理完关闭，否则关闭的数据包可能晚到，把刚打开的储存箱关掉
        add(Action(600) { mc.player.closeScreen() })
        add(Action(800) { openStorage() })
        add(Action(300) { report("storage_open") })
        steps(storageSteps())
        add(Action(300) { mc.player.closeScreen() })
    }

    private fun MutableList<Action>.steps(steps: List<Pair<String, () -> Array<String>>>) = steps.forEach { (name, mouse) ->
        add(Action(SETTLE_MS) { xdotool(*mouse()) })
        add(Action(150) { report(name) })
    }

    private fun chestSteps(): List<Pair<String, () -> Array<String>>> = listOf(
        "pick_box" to { click(slot(2), 1) },
        "box_rmb_ammo" to { click(slot(0), 3) },
        "box_rmb_empty" to { click(slot(1), 3) },
        "box_rmb_empty_jitter" to { arrayOf(*move(slot(9)), "mousedown", "3", *pause(), *move(slot(9), 3), *pause(), "mouseup", "3") },
        "box_rmb_other_type" to { click(slot(3), 3) },
        "box_rmb_other_type_again" to { click(slot(3), 3) },
        "box_rmb_drag_empty" to { drag(3, slot(4), slot(5), slot(6)) },
        "box_rmb_drag_ammo" to { drag(3, slot(4), slot(5), slot(6)) },
        "put_box" to { click(slot(2), 1) },
        "pick_ammo" to { click(slot(8), 1) },
        "ammo_rmb_drag" to { drag(3, slot(10), slot(11), slot(12)) },
        "ammo_rmb_box" to { click(slot(2), 3) },
        "ammo_rmb_box_back" to { click(slot(2), 3) },
        "put_ammo" to { click(slot(13), 1) },
        "wheel_down_ammo" to { arrayOf(*move(slot(13)), *pause(), "click", "5", *pause(), "click", "5") },
        "wheel_up_ammo" to { arrayOf(*move(slot(13)), *pause(), "click", "4", *pause(), "click", "4") },
        "wheel_down_box" to { arrayOf(*move(slot(2)), *pause(), "click", "5") },
        "shift_drag" to { arrayOf("keydown", "shift", *drag(1, slot(10), slot(11), slot(12)), "keyup", "shift") },
    )

    private fun storageSteps(): List<Pair<String, () -> Array<String>>> = listOf(
        "cell_lmb" to { click(cell(0), 1) },
        "cell_rmb_put_one" to { click(cell(0), 3) },
        "cell_rmb_drag" to { drag(3, cell(0), cell(1), cell(2)) },
        "cell_lmb_put_all" to { click(cell(0), 1) },
        "cell_rmb_half" to { click(cell(0), 3) },
        "drop_to_slot" to { click(slot(0), 1) },
        "cell_wheel" to { arrayOf(*move(cell(0)), *pause(), "click", "5", *pause(), "click", "4") },
        "slot_wheel" to { arrayOf(*move(slot(0)), *pause(), "click", "5", *pause(), "click", "4") },
        "cell_shift_click" to { arrayOf("keydown", "shift", *click(cell(0), 1), "keyup", "shift") },
        "slot_shift_drag" to { arrayOf("keydown", "shift", *drag(1, slot(0), slot(1), slot(2)), "keyup", "shift") },
        "cell_to_slot_drag" to { drag(1, cell(0), slot(4), slot(5)) },
    )

    // ---------------- 鼠标 ----------------

    private val gui: GuiContainer get() = mc.currentScreen as GuiContainer

    private fun slot(index: Int): Pair<Int, Int> = gui.inventorySlots.getSlot(index).let { gui.guiLeft + it.xPos + 8 to gui.guiTop + it.yPos + 8 }

    /** 弹药储存箱里的虚拟格子 */
    private fun cell(index: Int): Pair<Int, Int> = gui.guiLeft + 16 + index * 18 to gui.guiTop + AmmoStorageContainer.STORAGE_Y + 8

    private fun move(at: Pair<Int, Int>, offset: Int = 0): Array<String> {
        val scale = ScaledResolution(mc).scaleFactor
        return arrayOf("mousemove", "${Display.getX() + (at.first + offset) * scale + 1}", "${Display.getY() + (at.second + offset) * scale + 1}")
    }

    private fun pause(): Array<String> = arrayOf("sleep", "0.12")

    private fun click(at: Pair<Int, Int>, button: Int): Array<String> =
        arrayOf(*move(at), *pause(), "mousedown", "$button", *pause(), "mouseup", "$button")

    private fun drag(button: Int, vararg path: Pair<Int, Int>): Array<String> =
        arrayOf(*move(path.first()), *pause(), "mousedown", "$button", *path.drop(1).flatMap { listOf(*pause(), *move(it)) }.toTypedArray(), *pause(), "mouseup", "$button")

    private fun xdotool(vararg arguments: String) {
        ProcessBuilder("xdotool", *arguments).start()
    }

    // ---------------- 物品 ----------------

    private fun ammo(id: String, count: Int): ItemStack = ItemStack(LegacyItems.AMMO, count).also { LegacyItems.AMMO.setAmmoId(it, ResourceLocation(id)) }

    private fun box(id: String, count: Int): ItemStack = ItemStack(LegacyItems.AMMO_BOX).also {
        LegacyItems.AMMO_BOX.setAmmoId(it, ResourceLocation(id))
        LegacyItems.AMMO_BOX.setAmmoCount(it, count)
    }

    private fun openChest() = CompatSuite.server { player ->
        player.inventory.clear()
        val chest = InventoryBasic("compat", false, 27)
        listOf(0 to ammo(RIFLE, 60), 2 to box(RIFLE, 120), 3 to ammo(PISTOL, 30), 8 to ammo(RIFLE, 40)).forEach { (index, stack) -> chest.setInventorySlotContents(index, stack) }
        player.displayGUIChest(chest)
    }

    private fun openStorage() = CompatSuite.server { player ->
        player.inventory.clear()
        player.inventory.itemStack = ItemStack.EMPTY
        player.inventory.setInventorySlotContents(10, ammo(RIFLE, 20))
        player.inventory.setInventorySlotContents(11, ammo(PISTOL, 20))
        val pos = BlockPos(player).up(3)
        player.world.setBlockState(pos, LegacyBlocks.AMMO_STORAGE.defaultState)
        val storage = player.world.getTileEntity(pos) as AmmoStorageTileEntity
        repeat(3) { storage.inventory.insert(ammo(RIFLE, 60), false) }
        storage.inventory.insert(ammo(PISTOL, 50), false)
        player.openGui(TACZLegacy, LegacyGuiIds.AMMO_STORAGE, player.world, pos.x, pos.y, pos.z)
    }

    private fun describe(stack: ItemStack): String = when (val item = stack.item) {
        is IAmmoBox -> "box(${item.getAmmoId(stack).path}*${item.getAmmoCount(stack)})"
        is IAmmo -> "${item.getAmmoId(stack).path}*${stack.count}"
        else -> "${item.registryName}*${stack.count}"
    }

    private fun total(stack: ItemStack): Long = when (val item = stack.item) {
        is IAmmoBox -> item.getAmmoCount(stack).toLong()
        is IAmmo -> stack.count.toLong()
        else -> 0L
    }

    private fun state(player: EntityPlayer): String {
        val container = player.openContainer
        val stacks = container.inventorySlots.filter { it.hasStack }
        val storage = (container as? AmmoStorageContainer)?.entries.orEmpty()
        val cursor = player.inventory.itemStack
        val total = stacks.sumOf { total(it.stack) } + storage.sumOf { it.count } + total(cursor)
        val cells = storage.joinToString(" ") { "${LegacyItems.AMMO.getAmmoId(it.sample).path}#${it.count}" }
        return "cursor=${if (cursor.isEmpty) "-" else describe(cursor)} slots=[${stacks.joinToString(" ") { "${it.slotNumber}:${describe(it.stack)}" }}] storage=[$cells] total=$total"
    }

    private fun report(name: String) {
        val client = state(mc.player)
        CompatSuite.server { player ->
            val server = state(player)
            CompatSuite.log("MOUSE $name ${if (client == server) "SYNC" else "DESYNC client: $client |"} $server")
        }
    }
}
