package com.tacz.legacy.command

import com.tacz.legacy.common.application.gunsmith.GunSmithScriptRecipes
import com.tacz.legacy.common.block.LegacyBlocks
import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.command.CommandBase
import net.minecraft.command.ICommandSender
import net.minecraft.command.WrongUsageException
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.BlockPos
import net.minecraft.util.text.TextComponentTranslation
import net.minecraft.util.text.TextFormatting
import net.minecraft.world.World

/**
 * `/tacz debug pegboard <개수> <same|different> [x y z]`: 총을 건 타공판을 벽처럼 세워 그리기 성능을 본다
 * (원작 PegboardStressCommand). 자리를 생략하면 바라보는 쪽 네 칸 앞에 세운다.
 */
internal object PegboardStressCommand {
    private const val MAX_GUNS: Int = 16_384
    private const val BOARDS_PER_ROW: Int = 32
    private const val WORLD_HEIGHT: Int = 256

    /** 한 판에 총 네 자루 */
    private val DISPLAY_SLOTS: List<Int> = listOf(1, 3, 9, 11)

    internal fun execute(sender: ICommandSender, args: Array<String>) {
        val mode = args.getOrNull(3)?.lowercase()
        if ((args.size != 4 && args.size != 7) || (mode != "same" && mode != "different")) {
            throw WrongUsageException("/tacz debug pegboard <count> <same|different> [x y z]")
        }
        val requested = CommandBase.parseInt(args[2], 1, MAX_GUNS)
        val origin = if (args.size == 7) CommandBase.parseBlockPos(sender, args, 4, false) else null
        place(sender, requested, same = mode == "same", origin = origin)
    }

    private fun place(sender: ICommandSender, requested: Int, same: Boolean, origin: BlockPos?) {
        val guns = guns()
        if (guns.isEmpty()) {
            fail(sender, "no_guns")
            return
        }
        val world = sender.entityWorld
        val boards = (requested + DISPLAY_SLOTS.size - 1) / DISPLAY_SLOTS.size
        val forward = EnumFacing.fromAngle((sender.commandSenderEntity?.rotationYaw ?: 0f).toDouble())
        val start = origin ?: BlockPos(sender.positionVector).offset(forward, 4).up()
            .offset(forward.rotateY(), -(minOf(BOARDS_PER_ROW, boards) - 1) / 2)
        val positions = positions(start, forward.rotateY(), boards)
        positions.firstOrNull { it.y !in 0 until WORLD_HEIGHT || !world.isBlockLoaded(it) || !world.isAirBlock(it) }?.let { blocked ->
            fail(sender, "blocked", text(blocked))
            return
        }

        var placed = 0
        positions.forEach { pos ->
            val slots = DISPLAY_SLOTS.take(requested - placed)
            val contents = slots.withIndex().associate { (index, slot) -> slot to guns[if (same) 0 else (placed + index) % guns.size] }
            if (!placeBoard(world, pos, forward.opposite, contents)) {
                fail(sender, "failed", placed, text(pos))
                return
            }
            placed += slots.size
        }
        val kinds = if (same) 1 else minOf(requested, guns.size)
        sender.sendMessage(TextComponentTranslation("commands.tacz.debug.pegboard.success", placed, boards, kinds, text(start)))
    }

    /** 오른쪽으로 [BOARDS_PER_ROW]칸씩, 아래에서 위로 */
    internal fun positions(start: BlockPos, right: EnumFacing, boards: Int): List<BlockPos> =
        List(boards) { start.offset(right, it % BOARDS_PER_ROW).up(it / BOARDS_PER_ROW) }

    private fun placeBoard(world: World, pos: BlockPos, facing: EnumFacing, contents: Map<Int, ItemStack>): Boolean {
        val state = LegacyBlocks.GUN_PEGBOARD.defaultState.withProperty(LegacyGunPegboardBlock.FACING, facing)
        return world.setBlockState(pos, state, 2) && (world.getTileEntity(pos) as? GunPegboardTileEntity)?.setItems(contents) == true
    }

    /** 크리에이티브 목록과 같은 순서 */
    private fun guns(): List<ItemStack> =
        TACZGunPackRuntimeRegistry.getSnapshot().guns.entries
            .sortedWith(compareBy({ it.value.index.sort }, { it.key.toString() }))
            .map { GunSmithScriptRecipes.createGun(it.key.toString()) }

    private fun text(pos: BlockPos): String = "${pos.x}, ${pos.y}, ${pos.z}"

    private fun fail(sender: ICommandSender, key: String, vararg args: Any) =
        sender.sendMessage(TextComponentTranslation("commands.tacz.debug.pegboard.$key", *args).apply { style.color = TextFormatting.RED })
}
