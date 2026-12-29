package com.tacz.legacy.client.foundation

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import com.tacz.legacy.common.block.LegacyBlocks
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyTallBlock
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageRefitGun
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiIngame
import net.minecraft.client.gui.advancements.GuiScreenAdvancements
import net.minecraft.client.resources.I18n
import net.minecraft.entity.EntityLiving
import net.minecraft.entity.monster.EntityEnderman
import net.minecraft.entity.monster.EntitySkeleton
import net.minecraft.entity.passive.EntityPig
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.init.Items
import net.minecraft.inventory.ContainerWorkbench
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.CraftingManager
import net.minecraft.item.crafting.Ingredient
import net.minecraft.util.DamageSource
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.common.crafting.IShapedRecipe
import net.minecraftforge.event.entity.EntityJoinWorldEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.ReflectionHelper
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/** 在游戏里实际完成枪包的每个进度：条件差一点时不能完成，条件满足时必须完成；最后打开进度界面供对照 */
@SideOnly(Side.CLIENT)
internal object AdvancementScene {
    private val mc: Minecraft get() = Minecraft.getMinecraft()
    private val failures = ArrayList<String>()
    private var moveShooterAway = false
    private var worldUpdating = false
    private var shooterReturn: Pair<EntityPlayerMP, Double>? = null

    /** 依次执行的动作，前面是执行之后等待的毫秒数 */
    fun steps(): List<Pair<Long, () -> Unit>> = listOf(
        1500L to { mc.displayGuiScreen(null); MinecraftForge.EVENT_BUS.register(this); server(::reset) },
        500L to { server(::obtain) },
        500L to { server(::craft) },
        500L to { server(::place) },
        500L to { server(::kill) },
        500L to { server { setUpRefit(it) } },
        500L to { TACZNetworkHandler.sendToServer(ClientMessageRefitGun(1, 0, AttachmentType.SCOPE)) },
        1500L to { server { expect(it, "after refit", "craft_first_attachment"); setUpTarget(it) }; mc.player.rotationYaw = 180f; mc.player.rotationPitch = 4.3f },
        1000L to ::shoot,
        500L to { checkHitMessage(); server { expect(it, "target hit from nearby"); setUpTarget(it) }; moveShooterAway = true },
        1000L to ::shoot,
        500L to { moveShooterAway = false; server { expect(it, "target hit from far away", "target_hit"); finish(it) } },
    )

    fun open() {
        val manager = mc.connection!!.advancementManager
        mc.displayGuiScreen(GuiScreenAdvancements(manager))
        manager.setSelectedTab(manager.advancementList.getAdvancement(ResourceLocation("tacz", "root")), true)
    }

    private fun server(action: (EntityPlayerMP) -> Unit) {
        val server = mc.integratedServer ?: return
        val id = mc.player.uniqueID
        server.addScheduledTask {
            runCatching { server.playerList.getPlayerByUUID(id).let(action) }.onFailure {
                failures += it.toString()
                TACZLegacy.logger.error("[FocusedSmoke] ADVANCEMENT_STEP_FAIL", it)
            }
        }
    }

    // ---------------- 记录 ----------------

    private var done: Set<String> = emptySet()

    private fun EntityPlayerMP.completed(): Map<String, Boolean> = serverWorld.minecraftServer!!.advancementManager.advancements
        .filter { it.id.namespace == "tacz" }.associate { it.id.path to advancements.getProgress(it).isDone }

    /** 从上次检查到现在，恰好完成了 [gained] 这些进度（根进度随时可能自动完成，不算） */
    private fun expect(player: EntityPlayerMP, label: String, vararg gained: String) {
        val now = player.completed().filterValues { it }.keys - "root"
        val actual = now - done
        done = now
        val ok = actual == gained.toSet()
        TACZLegacy.logger.info("[FocusedSmoke] ADVANCEMENT {} {} gained={}", if (ok) "OK" else "WRONG", label, actual)
        if (!ok) failures += "$label: expected ${gained.toList()} but got $actual"
    }

    private fun reset(player: EntityPlayerMP) {
        val server = player.serverWorld.minecraftServer!!
        player.inventory.clear()
        player.inventoryContainer.detectAndSendChanges()
        server.commandManager.executeCommand(server, "advancement revoke ${player.name} from tacz:root")
        done = emptySet()
        expect(player, "revoked")
    }

    private fun finish(player: EntityPlayerMP) {
        val server = player.serverWorld.minecraftServer!!
        for (command in listOf("", "reload", "tacz reload")) {
            if (command.isNotEmpty()) server.commandManager.executeCommand(server, command)
            val all = player.completed()
            TACZLegacy.logger.info("[FocusedSmoke] ADVANCEMENT_TOTAL after '{}': {}/{}", command, all.values.count { it }, all.size)
            if (all.size != 22 || !all.values.all { it }) failures += "after '$command': ${all.filterValues { !it }.keys} of ${all.size}"
        }
        TACZLegacy.logger.info("[FocusedSmoke] ADVANCEMENT_TEST {} {}", if (failures.isEmpty()) "PASS" else "FAIL", failures)
    }

    // ---------------- 获得、制作、放置 ----------------

    private fun gun(id: String, vararg attachments: String) = ItemStack(LegacyItems.MODERN_KINETIC_GUN).also { stack ->
        LegacyItems.MODERN_KINETIC_GUN.setGunId(stack, ResourceLocation("tacz", id))
        LegacyItems.MODERN_KINETIC_GUN.setFireMode(stack, FireMode.SEMI)
        LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(stack, 10)
        attachments.forEach { LegacyItems.MODERN_KINETIC_GUN.installAttachment(stack, attachment(it)) }
    }

    private fun attachment(id: String) = ItemStack(LegacyItems.ATTACHMENT).also { LegacyItems.ATTACHMENT.setAttachmentId(it, ResourceLocation("tacz", id)) }

    private fun obtain(player: EntityPlayerMP) {
        fun give(stack: ItemStack, vararg gained: String) {
            player.inventory.setInventorySlotContents(9, stack)
            player.inventoryContainer.detectAndSendChanges()
            expect(player, "got ${stack.displayName}", *gained)
        }
        give(ItemStack(Items.APPLE))
        give(ItemStack(LegacyItems.AMMO_BOX), "ammo_reserve")
        give(ItemStack(LegacyItems.AMMO_STORAGE_GOLD), "bigger_ammo_reserve")
        give(ItemStack(LegacyItems.STATUE), "arms_exhibition")
        give(ItemStack(LegacyItems.TARGET_MINECART), "range_time")
        give(gun("ak47"), "craft_first_gun")
        give(gun("timeless50"), "timeless_zero")
        val five = arrayOf("scope_acog_ta31", "muzzle_silencer_ursus", "oem_stock_tactical", "laser_compact", "extended_mag_1")
        val almost = gun("m4a1", *five)
        give(almost)
        val grip = TACZGunPackRuntimeRegistry.getSnapshot().attachments.keys
            .first { id -> attachment(id.path).let { LegacyItems.ATTACHMENT.getType(it) == AttachmentType.GRIP && LegacyItems.MODERN_KINETIC_GUN.allowAttachment(almost, it) } }
        give(gun("m4a1", *five, grip.path), "full_assault")
    }

    private fun craft(player: EntityPlayerMP) {
        fun craft(fill: (ContainerWorkbench) -> Unit) {
            val table = ContainerWorkbench(player.inventory, player.world, player.position)
            fill(table)
            val result = table.craftResult.getStackInSlot(0)
            check(!result.isEmpty) { "nothing to craft from ${(0 until 9).map(table.craftMatrix::getStackInSlot)}" }
            // 与点击结果格相同：先从结果格取出，再结算
            table.getSlot(0).onTake(player, table.getSlot(0).decrStackSize(result.count))
        }
        fun craftRecipe(id: ResourceLocation) = craft { table ->
            val recipe = checkNotNull(CraftingManager.getRecipe(id)) { "no recipe $id" }
            val width = (recipe as? IShapedRecipe)?.recipeWidth ?: 3
            recipe.ingredients.forEachIndexed { index, ingredient ->
                ingredient.getMatchingStacks().firstOrNull()?.let { table.craftMatrix.setInventorySlotContents(index / width * 3 + index % width, it.copy()) }
            }
        }
        val unusable = CraftingManager.REGISTRY.filter { recipe ->
            recipe.registryName?.namespace == "tacz" && recipe.ingredients.any { it !== Ingredient.EMPTY && it.getMatchingStacks().isEmpty() }
        }
        if (unusable.isNotEmpty()) failures += "recipes without materials: ${unusable.map { it.registryName }}"
        craftRecipe(ResourceLocation("minecraft", "ladder"))
        expect(player, "crafted a ladder")
        for (table in listOf("gun_smith_table", "ammo_workbench", "attachment_workbench")) {
            craftRecipe(ResourceLocation("tacz", table))
            expect(player, "crafted $table", table)
        }
        craft { table ->
            table.craftMatrix.setInventorySlotContents(0, ItemStack(LegacyItems.GUN_PEGBOARD))
            table.craftMatrix.setInventorySlotContents(4, ItemStack(Items.DYE, 1, 1))
        }
        expect(player, "dyed a pegboard", "pegboard_place_gun")
    }

    private fun place(player: EntityPlayerMP) {
        val world = player.serverWorld
        val pos = BlockPos(player).up(6)
        fun use(block: net.minecraft.block.Block, stack: ItemStack) {
            player.setHeldItem(EnumHand.MAIN_HAND, stack)
            val state = world.getBlockState(pos)
            block.onBlockActivated(world, pos, state, player, EnumHand.MAIN_HAND, EnumFacing.NORTH, 0.1f, 0.9f, 0.8125f)
        }
        val case = LegacyBlocks.GUN_DISPLAY_CASE
        world.setBlockState(pos, case.defaultState.withProperty(LegacyGunDisplayCaseBlock.LOCKED, true))
        use(case, gun("ak47"))
        expect(player, "used a gun on a locked display case")
        world.setBlockState(pos, case.defaultState.withProperty(LegacyGunDisplayCaseBlock.LOCKED, false))
        use(case, attachment("scope_acog_ta31"))
        expect(player, "placed an attachment in a display case")
        world.setBlockToAir(pos)
        world.setBlockState(pos, case.defaultState.withProperty(LegacyGunDisplayCaseBlock.LOCKED, false))
        use(case, gun("ak47"))
        expect(player, "placed a gun in a display case", "display_case_place_gun")
        world.setBlockToAir(pos)
        world.setBlockState(pos, LegacyBlocks.STATUE.defaultState)
        use(LegacyBlocks.STATUE, gun("ak47"))
        expect(player, "placed a gun on a statue", "faith_into_chamber")
        world.setBlockToAir(pos)
    }

    // ---------------- 击杀 ----------------

    private fun kill(player: EntityPlayerMP) {
        fun kill(mob: EntityLiving, distance: Double, held: ItemStack, vararg gained: String) {
            player.setHeldItem(EnumHand.MAIN_HAND, held)
            mob.setPosition(player.posX + distance, player.posY, player.posZ)
            mob.attackEntityFrom(DamageSource.causePlayerDamage(player), 10_000f)
            check(mob.health <= 0f) { "${mob.name} survived" }
            expect(player, "killed ${mob.name} from $distance with ${held.displayName}", *gained)
        }
        val world = player.serverWorld
        kill(EntityPig(world), 3.0, ItemStack(Items.IRON_SWORD))
        kill(EntityPig(world), 3.0, gun("ak47"), "times_changed")
        kill(EntityEnderman(world), 3.0, ItemStack(Items.IRON_SWORD))
        kill(EntityEnderman(world), 3.0, gun("ak47"), "dodge_this")
        kill(EntitySkeleton(world), 99.0, gun("ak47"))
        kill(EntityPig(world), 101.0, gun("ak47"))
        kill(EntitySkeleton(world), 101.0, gun("ak47"), "sniper_showdown")
        kill(EntityPig(world), 74.0, gun("springfield1873"))
        kill(EntityPig(world), 76.0, gun("springfield1873"), "hunt_showdown")
        kill(EntityPig(world), 3.0, gun("hk_mk23", "muzzle_silencer_wraith"))
        kill(EntityPig(world), 3.0, gun("hk_mk23", "muzzle_silencer_wraith", "laser_peq6"), "invisible")
        player.setElytraFlying()
        kill(EntityPig(world), 3.0, ItemStack(Items.IRON_SWORD))
        kill(EntityPig(world), 3.0, gun("ak47"), "gunship")
        player.clearElytraFlying()
    }

    // ---------------- 改装与标靶 ----------------

    private fun setUpRefit(player: EntityPlayerMP) {
        player.inventory.currentItem = 0
        player.inventory.setInventorySlotContents(0, gun("ak47"))
        player.inventory.setInventorySlotContents(1, attachment("scope_hamr"))
        expect(player, "before refit")
    }

    private fun setUpTarget(player: EntityPlayerMP) {
        val world = player.serverWorld
        val origin = BlockPos(player)
        player.connection.setPlayerLocation(origin.x + 0.5, origin.y.toDouble(), origin.z + 0.5, 180f, 4.3f)
        BlockPos.getAllInBox(origin.add(-1, 0, -5), origin.add(1, 3, 1)).forEach { world.setBlockToAir(it) }
        val pos = origin.north(4)
        val state = LegacyBlocks.TARGET.defaultState.withProperty(LegacyTallBlock.FACING, EnumFacing.NORTH)
        world.setBlockState(pos, state)
        state.block.onBlockPlacedBy(world, pos, state, player, ItemStack.EMPTY)
    }

    private fun shoot() {
        check(mc.player.heldItemMainhand.item is IGun) { "no gun in hand" }
        TACZLegacy.logger.info("[FocusedSmoke] ADVANCEMENT_SHOOT {}", LegacyClientShootCoordinator.attemptShoot(mc.player, IGunOperator.fromLivingEntity(mc.player)))
    }

    /** 子弹命中标靶后，动作栏要显示伤害和距离 */
    private fun checkHitMessage() {
        val overlay = ReflectionHelper.getPrivateValue<String, GuiIngame>(GuiIngame::class.java, mc.ingameGUI, "overlayMessage", "field_73838_g").orEmpty()
        val expected = I18n.format("message.tacz.target_minecart.hit", "", "").substringBefore(":")
        if (expected !in overlay) failures += "target hit message: '$overlay'"
        TACZLegacy.logger.info("[FocusedSmoke] ADVANCEMENT_HIT_MESSAGE '{}'", overlay)
    }

    /**
     * 有子弹在飞时，世界更新期间把射手放到 130 格外，更新完再放回来。
     * 移动数据包在世界更新之外处理，所以不会被当成玩家瞬移。
     */
    @SubscribeEvent
    fun onWorldTick(event: TickEvent.WorldTickEvent) {
        worldUpdating = event.phase == TickEvent.Phase.START
        if (worldUpdating) {
            event.world.loadedEntityList.filterIsInstance<EntityKineticBullet>().firstOrNull()?.let(::moveShooter)
        } else {
            shooterReturn?.let { (shooter, z) -> shooter.setPosition(shooter.posX, shooter.posY, z) }
            shooterReturn = null
        }
    }

    /** 子弹也可能在世界更新途中（玩家自己的更新里）射出，并在同一刻命中 */
    @SubscribeEvent
    fun onBulletSpawned(event: EntityJoinWorldEvent) {
        if (worldUpdating && !event.world.isRemote) {
            (event.entity as? EntityKineticBullet)?.let(::moveShooter)
        }
    }

    private fun moveShooter(bullet: EntityKineticBullet) {
        val shooter = bullet.thrower as? EntityPlayerMP ?: return
        if (moveShooterAway && shooterReturn == null) {
            shooterReturn = shooter to shooter.posZ
            shooter.setPosition(shooter.posX, shooter.posY, shooter.posZ + 130)
        }
    }
}
