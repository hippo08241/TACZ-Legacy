package com.tacz.legacy.harness.client

import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.entity.item.EntityItem
import net.minecraft.entity.item.EntityMinecart
import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.animation.screen.RefitTransform
import com.tacz.legacy.client.animation.third.player.PlayerAnimationManager
import com.tacz.legacy.client.event.LegacyHitFeedbackState
import com.tacz.legacy.client.gui.GunRefitScreen
import com.tacz.legacy.client.gui.GunSmithTableScreen
import com.tacz.legacy.client.gui.RecipeViewerHooks
import com.tacz.legacy.client.gui.config.LegacyConfigScreen
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraftforge.fml.relauncher.ReflectionHelper
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.common.block.LegacyBlocks
import com.tacz.legacy.common.block.LegacyTallBlock
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.block.entity.GunSmithTableTileEntity
import com.tacz.legacy.common.block.entity.StatueTileEntity
import com.tacz.legacy.common.entity.TargetMinecartEntity
import com.tacz.legacy.harness.FocusedSmokeRuntime
import com.tacz.legacy.harness.HarnessLog
import com.tacz.legacy.common.foundation.GunTime
import com.tacz.legacy.common.gui.LegacyGuiIds
import com.tacz.legacy.common.item.AttachmentVariants
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.item.SlotAdapters
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.integration.shaderpack.ShaderPacks
import net.minecraft.block.Block
import net.minecraft.block.state.IBlockState
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType
import net.minecraft.client.settings.KeyBinding
import net.minecraft.client.tutorial.TutorialSteps
import net.minecraft.entity.passive.EntityPig
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.init.Blocks
import net.minecraft.item.ItemStack
import net.minecraft.tileentity.TileEntityChest
import net.minecraft.network.play.client.CPacketPlayerDigging
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import net.minecraft.util.ScreenShotHelper
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import net.minecraft.world.storage.loot.LootTableList
import net.minecraftforge.client.event.GuiScreenEvent
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.client.event.RenderHandEvent
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.client.config.GuiConfig
import net.minecraftforge.fml.client.config.GuiConfigEntries
import net.minecraftforge.fml.common.Loader
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.opengl.Display
import org.lwjgl.opengl.GL11
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.sin

/**
 * 与原作逐屏对照用：设置 tacz.focusedSmoke.parityOut 后，测试通过时依次打开各界面，
 * 在纯灰背景上按固定的旋转相位保存帧缓冲。步骤名称与原作一侧的截图工具相同。
 */
@SideOnly(Side.CLIENT)
internal object GuiParityCapture {
    private const val GRAY: Int = 0xFF808080.toInt()
    private const val READY_TIMEOUT_MS: Long = 3000L

    /** 三个都装了才检查与其他模组的连接 */
    private val COMPAT_MODS: List<String> = listOf("carryon", "shouldersurfing", "controllable")
    private val outputDir: File? = System.getProperty("tacz.focusedSmoke.parityOut")?.takeIf(String::isNotBlank)?.let(::File)

    private class Step(
        val name: String,
        val waitMs: Long,
        val phase: Long = -1L,
        val mouse: Pair<Int, Int> = 2 to 238,
        val fill: Boolean = true,
        /** 等待时间过后还要满足的条件；[READY_TIMEOUT_MS] 之后不再等 */
        val ready: () -> Boolean = { true },
        val setup: () -> Unit = {},
    )

    private val mc: Minecraft get() = Minecraft.getMinecraft()
    private var steps: List<Step> = emptyList()
    private var index = 0
    private var enteredAt = 0L
    private var entered = false
    private var capturing: Step? = null
    private var captured = false

    val active: Boolean get() = outputDir != null

    private const val THERMAL_DISTANCE = 12.0
    private const val THERMAL_TAG = "tacz_thermal_scene"
    private var thermalWall: BlockPos? = null

    /** 瞄准截图期间保持开镜 */
    private var aiming: Boolean = false

    fun tick() {
        if (outputDir == null || mc.player == null) {
            return
        }
        if (steps.isEmpty()) {
            outputDir.mkdirs()
            steps = buildSteps().filter { it.name.isEmpty() || Regex(System.getProperty("tacz.focusedSmoke.parityOnly").orEmpty().ifEmpty { ".*" }).matches(it.name) }
            mc.gameSettings.tutorialStep = TutorialSteps.NONE
            mc.tutorial.setStep(TutorialSteps.NONE)
            mc.toastGui.clear()
            mc.gameSettings.viewBobbing = false
            MinecraftForge.EVENT_BUS.register(this)
        }
        FocusedSmokeRuntime.setForcedAimActive(aiming)
        val step = steps.getOrNull(index) ?: return
        val now = System.currentTimeMillis()
        if (!entered) {
            entered = true
            enteredAt = now
            captured = false
            runCatching {
                step.setup()
                moveMouse(step)
            }.onFailure { TACZLegacy.logger.error("[FocusedSmoke] PARITY_STEP_FAIL {}", step.name, it) }
            capturing = step.takeIf { it.name.isNotEmpty() && it.waitMs == 0L }
        } else if (now - enteredAt >= step.waitMs) {
            if (step.name.isNotEmpty() && !captured) {
                capturing = step
                return
            }
            capturing = null
            entered = false
            if (++index == steps.size) {
                TACZLegacy.logger.info("[FocusedSmoke] PARITY_DONE")
            }
        }
    }

    private fun openConfigCategory(name: String) {
        mc.displayGuiScreen(LegacyConfigScreen(null))
        pressConfigEntry(name)
    }

    /** 点击当前配置界面里的一项 */
    private fun pressConfigEntry(name: String) {
        val entries = (mc.currentScreen as GuiConfig).entryList.listEntries
        val index = entries.indexOfFirst { it.configElement.name == name }
        when (val entry = entries[index]) {
            is GuiConfigEntries.CategoryEntry -> mc.displayGuiScreen(
                ReflectionHelper.getPrivateValue<GuiScreen, GuiConfigEntries.CategoryEntry>(GuiConfigEntries.CategoryEntry::class.java, entry, "childScreen"),
            )
            is GuiConfigEntries.ButtonEntry -> entry.valueButtonPressed(index)
        }
    }

    // ---------------- 场景 ----------------

    private fun buildSteps(): List<Step> = buildList {
        fun silent(waitMs: Long, setup: () -> Unit) = add(Step("", waitMs, setup = setup))
        fun centered(x: Int, y: Int, width: Int, height: Int) = (427 - width) / 2 + x to (240 - height) / 2 + y
        fun smith(recipe: String, name: String) {
            silent(200) { (mc.currentScreen as GunSmithTableScreen).selectRecipe(id(recipe)) }
            for (i in listOf(0, 2)) add(Step("${name}_p$i", 60, phase = i * 1000L))
        }
        silent(500) { hold(ItemStack.EMPTY); placeTable("gun_smith_table") }
        silent(1200) { openTable() }
        listOf("ak47", "glock_17", "ai_awp", "m249", "rpg7").forEach { smith("gun/$it", "smith_gun_$it") }
        add(Step("smith_filter", 500, phase = 0) { click(centered(-6, 4, 344, 186)) })
        add(Step("smith_result_tip", 500, phase = 0, mouse = centered(144 + 30, 66 + 17 + 8, 344, 186)) { click(centered(-6, 4, 344, 186)) })
        add(Step("smith_ing_tip", 60, phase = 0, mouse = centered(254 + 8, 62 + 8, 344, 186)))
        silent(800) { mc.player.closeScreen(); placeTable("attachment_workbench") }
        silent(1200) { openTable() }
        listOf("scope_acog_ta31", "muzzle_silencer_ursus", "extended_mag_1", "sight_uh1").forEach { smith("attachments/$it", "smith_att_$it") }
        silent(800) { mc.player.closeScreen(); placeTable("ammo_workbench") }
        silent(1200) { openTable() }
        listOf("762x39", "12g", "rpg_rocket").forEach { smith("ammo/$it", "smith_ammo_$it") }
        silent(1200) { mc.player.closeScreen(); hold(m4()); placeTable("gun_smith_table") }
        add(Step("smith_empty", 1500) { openTable() })

        silent(1500) { mc.player.closeScreen() }
        add(Step("refit_overview", 2500, fill = false) { mc.displayGuiScreen(GunRefitScreen()) })
        listOf(AttachmentType.SCOPE, AttachmentType.MUZZLE, AttachmentType.STOCK, AttachmentType.GRIP, AttachmentType.LASER, AttachmentType.EXTENDED_MAG)
            .forEach { type -> add(Step("refit_${type.name.lowercase()}", 1500, fill = false) { refitView(type) }) }
        add(Step("refit_none", 1500, fill = false) { refitView(AttachmentType.NONE) })
        // 枪会随待机动画轻微晃动：连拍一段，用来区分晃动与真正的位置差异
        repeat(16) { add(Step("sway_$it", 170, fill = false)) }
        add(Step("refit_diagrams", 500, fill = false) { click(150 to 18) })
        add(Step("refit_slot_tip", 500, mouse = 427 - 30 + 9 to 19, fill = false))
        silent(300) { click(150 to 215) }
        silent(1500) { refitView(AttachmentType.LASER) }
        add(Step("refit_laser_drag", 500, fill = false) {
            val screen = mc.currentScreen as GunRefitScreen
            val before = screen.currentEditableLaserColor() ?: error("no editable laser")
            val after = RefitScreenDriver.dragLaserColor(screen) ?: error("no editable laser")
            HarnessLog.log("LASER_DRAG ${"%06X".format(before and 0xFFFFFF)} -> ${"%06X".format(after and 0xFFFFFF)}")
        })

        silent(300) { mc.displayGuiScreen(null) }
        add(Step("storage", 1500) { openStorage() })
        add(Step("storage_cap_tip", 300, mouse = centered(60, 25, 176, 194)))
        add(Step("storage_ammo_tip", 300, mouse = centered(16, 52, 176, 194)))

        add(Step("loot_chest", 1200) { openBonusChest() })
        if (Loader.isModLoaded("jei")) {
            silent(300) { mc.player.closeScreen(); hold(ItemStack.EMPTY); placeTable("gun_smith_table") }
            silent(1200) { openTable() }
            add(Step("jei_gun", 1500) { JeiParityScene.showRecipes(gun("m249", FireMode.AUTO, 0)) })
            add(Step("jei_gun_transfer", 1200) { click(305 to 130) })
            add(Step("jei_ammo_unavailable", 1200) { JeiParityScene.showRecipes(ammo("762x39", 1)) })
            // 枪包重载后替换配方：仍然只有一页
            add(Step("jei_gun_reloaded", 1500) {
                RecipeViewerHooks.onRecipesChanged?.invoke()
                JeiParityScene.showRecipes(gun("m249", FireMode.AUTO, 0))
            })
            add(Step("jei_q_attachment", 1200) { JeiParityScene.showQuery(attachment("scope_acog_ta31"), "attachment_query") })
            add(Step("jei_q_gun_attachment", 800) { JeiParityScene.showQuery(gun("m4a1", FireMode.AUTO, 0), "gun_attachment_query") })
            add(Step("jei_q_gun_ammo", 800) { JeiParityScene.showQuery(gun("m4a1", FireMode.AUTO, 0), "gun_ammo_query") })
            add(Step("jei_q_ammo", 800) { JeiParityScene.showQuery(ammo("556x45", 1), "ammo_query") })
            add(Step("jei_creative", 1500) {
                JeiParityScene.bookmark(TACZGunPackRuntimeRegistry.getSnapshot().guns.keys.map { gun(it.toString(), FireMode.SEMI, 0) })
                mc.displayGuiScreen(null)
                HarnessAccess.openCreative("tacz.guns.rifle")
            })
            add(Step("jei_storage", 800) { JeiParityScene.showRecipes(ItemStack(LegacyItems.AMMO_STORAGE_GOLD)) })
        }

        add(Step("ctx_a", 600) {
            mc.displayGuiScreen(ContextScreen(gun("ak47", FireMode.AUTO, 30), m4(), attachment("scope_acog_ta31"), attachment("extended_mag_1")))
        })
        add(Step("ctx_b", 600) {
            val table = ItemStack(LegacyItems.GUN_SMITH_TABLE).also { LegacyItems.GUN_SMITH_TABLE.setBlockId(it, id("gun_smith_table")) }
            mc.displayGuiScreen(ContextScreen(ammo("762x39", 1), ammo("rpg_rocket", 1), ItemStack(LegacyItems.AMMO_BOX), table))
        })
        add(Step("ctx_c", 600) {
            mc.displayGuiScreen(
                ContextScreen(
                    riser("m4a1", "zztest:scope_high", "scope_acog_ta31"), riser("m4a1", "riser_rail_high", "sight_uh1", "zztest:sight_overlay"),
                    riser("m4a1", "", "scope_acog_ta31", "zztest:acog_replace"), riser("deagle", "riser_pistol_high", "sight_rmr_dot"),
                ),
            )
        })
        silent(1500) { mc.displayGuiScreen(null); hold(riser("m4a1", "riser_rail_high", "sight_uh1")) }
        add(Step("refit_riser_all", 2500, fill = false) { mc.displayGuiScreen(GunRefitScreen()) })
        add(Step("refit_riser", 1500, mouse = 427 - 100 to 56, fill = false) { refitView(AttachmentType.SCOPE) })

        // 依次点击：不可用的转接器（不变）、另一个转接器、外观变体
        listOf("blocked" to (350 to 70), "adapter" to (350 to 108), "variant" to (270 to 61)).forEach { (name, at) ->
            add(Step("refit_click_$name", 900, fill = false) { click(at) })
        }

        fun aim(name: String, gun: ItemStack, aim: Boolean = true) {
            silent(200) { mc.displayGuiScreen(null); aiming = false; hold(gun) }
            add(Step("aim_$name", 2200, fill = false) { aiming = aim })
        }
        // zztest 是只在测试时放进 run/tacz 的小枪包：能装高倍镜的转接器和两种外观变体，默认枪包里没有
        aim("riser_hip", riser("m4a1", "zztest:scope_high", "scope_acog_ta31"), aim = false)
        aim("acog", riser("m4a1", "", "scope_acog_ta31"))
        aim("acog_riser", riser("m4a1", "zztest:scope_high", "scope_acog_ta31"))
        aim("acog_replace", riser("m4a1", "", "scope_acog_ta31", "zztest:acog_replace"))
        aim("uh1_overlay", riser("m4a1", "riser_rail_high", "sight_uh1", "zztest:sight_overlay"))
        aim("uh1", riser("m4a1", "", "sight_uh1"))
        aim("uh1_riser", riser("m4a1", "riser_rail_high", "sight_uh1"))
        aim("unity", riser("ak47", "riser_rail_unity", "sight_t2"))
        aim("pistol", riser("deagle", "riser_pistol_high", "sight_rmr_dot"))
        aim("hamr", riser("ak47", "", "scope_hamr"))
        aim("mk5", riser("ai_awp", "", "scope_mk5hd"))
        aim("elcan", riser("m249", "", "scope_elcan_4x"))
        aim("iron", riser("ak47", "", ""))
        silent(300) { server { thermalTargets(it) } }
        aim("thermal", riser("m4a1", "", "scope_reap_ir"))
        silent(300) { aiming = false; server(::clearThermalTargets) }

        // 弹壳很快飞出画面，所以就在它被画出的那一帧截图。泵动式要等自动上膛时才抛壳，其余枪开枪时就抛
        listOf("pump" to "m1897", "auto" to "qr_24").forEach { (name, id) ->
            silent(2500) { mc.displayGuiScreen(null); hold(gun(id, FireMode.AUTO, 5)) }
            add(Step("shell_$name", 0, fill = false, ready = { HarnessLog.shellsDrawn > 0 }) {
                HarnessLog.shellsDrawn = 0
                LegacyClientShootCoordinator.attemptShoot(mc.player, IGunOperator.fromLivingEntity(mc.player))
            })
        }

        silent(1500) { mc.displayGuiScreen(null); worldScene() }
        add(Step("world_blocks", 1500, fill = false) { mc.gameSettings.hideGUI = true; look(10f) })
        add(Step("world_cart", 700, fill = false) { mc.player.rotationYaw = 222f })
        add(Step("world_target", 700, fill = false) { mc.gameSettings.hideGUI = false; look(4.3f) })
        add(Step("world_target_hit", 700, fill = false) { LegacyClientShootCoordinator.attemptShoot(mc.player, IGunOperator.fromLivingEntity(mc.player)) })
        add(Step("world_target_reset", 5500, fill = false))
        silent(1500) { mc.displayGuiScreen(null); wallScene(wall = false) }
        add(Step("world_third", 1500, fill = false) { mc.gameSettings.hideGUI = true; mc.gameSettings.thirdPersonView = 2; look(0f) })
        silent(1500) { mc.gameSettings.thirdPersonView = 0; hold(ItemStack.EMPTY); wallScene(wall = true) }
        add(Step("world_wall", 1500, fill = false) { look(0f) })
        playerAnimationSteps()
        silent(100) { mc.gameSettings.hideGUI = false }

        add(Step("creative_rifle", 1200) { mc.player.closeScreen(); HarnessAccess.openCreative("tacz.guns.rifle") })
        add(Step("creative_ammo", 800) { HarnessAccess.openCreative("tacz.ammo") })
        add(Step("creative_other", 800) { HarnessAccess.openCreative("tacz.other") })

        fun tip(name: String, stack: () -> ItemStack) = add(Step(name, 400) { mc.displayGuiScreen(TipScreen(stack())) })
        tip("tip_gun_ak47") { gun("ak47", FireMode.AUTO, 30) }
        tip("tip_gun_m4") { m4() }
        tip("tip_att_scope") { attachment("scope_acog_ta31") }
        tip("tip_att_mag") { attachment("extended_mag_1") }
        tip("tip_att_laser") { attachment("laser_compact") }
        tip("tip_ammo") { ammo("762x39", 1) }
        tip("tip_table") { ItemStack(LegacyItems.GUN_SMITH_TABLE).also { LegacyItems.GUN_SMITH_TABLE.setBlockId(it, id("gun_smith_table")) } }
        tip("tip_ammobox") { ItemStack(LegacyItems.AMMO_BOX) }
        tip("tip_ammobox_full") {
            ItemStack(LegacyItems.AMMO_BOX).also { LegacyItems.AMMO_BOX.setAmmoId(it, id("762x39")); LegacyItems.AMMO_BOX.setAmmoCount(it, 120) }
        }
        tip("tip_storage") { ItemStack(LegacyItems.AMMO_STORAGE) }

        silent(1500) {
            mc.displayGuiScreen(null)
            hold(gun("ak47", FireMode.AUTO, 30))
            server { it.inventory.setInventorySlotContents(3, ammo("762x39", 60)) }
        }
        add(Step("hud_ak47", 1500))
        add(Step("hud_low", 1500) { hold(gun("ak47", FireMode.SEMI, 3)) })
        add(Step("hud_burst", 1500) { hold(gun("m16a4", FireMode.BURST, 30)) })
        add(Step("hud_minigun", 1500) { hold(gun("minigun", FireMode.AUTO, 30)) })
        add(Step("hud_heat", 1500) { server { player -> player.heldItemMainhand.let { (it.item as IGun).setHeatAmount(it, 450f) } } })
        add(Step("hud_empty", 1500) { hold(gun("ak47", FireMode.AUTO, 0)) })
        add(Step("hud_kill", 250) { repeat(3) { LegacyHitFeedbackState.markKill(3000L) } })
        add(Step("hud_interact_chest", 1500) { ahead(Blocks.CHEST) })
        add(Step("hud_interact_table", 1500) { ahead(LegacyBlocks.GUN_SMITH_TABLE) })

        add(Step("config_root", 800, fill = false) { mc.displayGuiScreen(LegacyConfigScreen(null)) })
        listOf("key", "render", "gun", "other").forEach { name ->
            add(Step("config_$name", 600, fill = false) { openConfigCategory("config.tacz.${if (name == "gun" || name == "other") "common" else "client"}.$name") })
        }
        add(Step("config_crosshair", 600, fill = false) { openConfigCategory("config.tacz.client.render"); pressConfigEntry("CrosshairType") })

        // 两把同型号的枪互换：枪的 ID 不变，也要重新切枪
        // 先正常关闭容器：前面直接换掉创造模式界面时，客户端仍以为它开着，副手格子的更新会写进它的第一格
        silent(500) { mc.player.closeScreen(); hold(ItemStack.EMPTY) }
        silent(2500) { hold(gun("m4a1", FireMode.AUTO, 30)); server { it.setHeldItem(EnumHand.OFF_HAND, gun("m4a1", FireMode.AUTO, 7)) } }
        var drawBefore = 0L
        silent(600) {
            drawBefore = IGunOperator.fromLivingEntity(mc.player).getDataHolder().drawTimestamp
            mc.connection!!.sendPacket(CPacketPlayerDigging(CPacketPlayerDigging.Action.SWAP_HELD_ITEMS, BlockPos.ORIGIN, EnumFacing.DOWN))
        }
        silent(100) {
            val stack = mc.player.heldItemMainhand
            val ammo = (stack.item as? IGun)?.getCurrentAmmoCount(stack)
            val redrawn = IGunOperator.fromLivingEntity(mc.player).getDataHolder().drawTimestamp != drawBefore
            TACZLegacy.logger.info("[FocusedSmoke] SWAP_HANDS_{} ammo={} redrawn={}", if (ammo == 7 && redrawn) "PASS" else "FAIL", ammo, redrawn)
            server { it.setHeldItem(EnumHand.OFF_HAND, ItemStack.EMPTY) }
        }

        if (COMPAT_MODS.all(Loader::isModLoaded)) {
            silent(1500) { mc.displayGuiScreen(null); CompatScene.checkCarryOn(); hold(ItemStack.EMPTY) }
            silent(300) { CompatScene.setFocused(true); CompatScene.checkButtonsWithoutGun(); hold(m4()) }
            val crosshair = LegacyConfigManager.client.crosshairType
            silent(2500) { CompatScene.setShoulderSurfing(true); LegacyConfigManager.client.crosshairType = "CIRCLE_3" }
            add(Step("compat_shoulder", 1000, fill = false) { CompatScene.checkButtonsWhileHoldingGun(aiming = false) })
            add(Step("compat_shoulder_aim", 1500, fill = false) { aiming = true })
            silent(300) { CompatScene.checkButtonsWhileHoldingGun(aiming = true) }
            silent(1500) { aiming = false; CompatScene.setShoulderSurfing(false); LegacyConfigManager.client.crosshairType = crosshair }
            silent(400) { CompatScene.pressReload() }
            silent(3000) { CompatScene.checkReloading(); CompatScene.setFocused(false) }
        }

        if (System.getProperty("tacz.focusedSmoke.parityOnly").orEmpty().let { it.isEmpty() || it.contains("advancements") }) {
            AdvancementScene.steps().forEach { (wait, action) -> silent(wait, action) }
            silent(6000) { mc.toastGui.clear() }
            add(Step("advancements", 1000) { AdvancementScene.open() })
        }
    }

    /** 第三人称动作：假玩家的各种姿势，然后是真正的本地玩家 */
    private fun MutableList<Step>.playerAnimationSteps() {
        fun silent(waitMs: Long, setup: () -> Unit) = add(Step("", waitMs, setup = setup))
        val rifle = gun("ak47", FireMode.AUTO, 20)
        silent(1500) { mc.displayGuiScreen(null); wallScene(wall = false); hold(ItemStack.EMPTY) }
        silent(300) { server { player -> player.world.getEntitiesWithinAABB(EntityItem::class.java, AxisAlignedBB(BlockPos(player)).grow(10.0)).forEach(EntityItem::setDead) } }
        PlayerAnimationScene.scenes(rifle, gun("glock_17", FireMode.SEMI, 17), gun("minigun", FireMode.AUTO, 30)).forEach { (name, show) ->
            add(Step(name, 3500, fill = false) { mc.gameSettings.hideGUI = true; mc.gameSettings.clouds = 0; look(12f); show() })
        }
        silent(1500) { PlayerAnimationScene.clear(); hold(rifle); mc.gameSettings.thirdPersonView = 2; server { it.inventory.setInventorySlotContents(3, ammo("762x39", 60)) } }
        add(Step("pa_self_reload", 1000, fill = false) {
            mc.inGameHasFocus = true
            KeyBinding.onTick(LegacyKeyBindings.RELOAD.keyCode)
        })
        silent(4000) { mc.inGameHasFocus = false }
        add(Step("pa_self_walk", 1200, fill = false) { KeyBinding.setKeyBindState(mc.gameSettings.keyBindBack.keyCode, true) })
        silent(1200) { KeyBinding.setKeyBindState(mc.gameSettings.keyBindBack.keyCode, false) }
        // 第一人称的手臂与第三人称共用玩家模型，动作不能影响它
        listOf(false, true).forEach { slim ->
            add(Step(if (slim) "pa_first_slim" else "pa_first", 1500, fill = false) {
                mc.gameSettings.thirdPersonView = 0
                mc.gameSettings.hideGUI = false
                PlayerAnimationScene.setLocalSkin(slim)
            })
        }
        silent(500) { togglePlayerAnimation(expected = false) }
        silent(500) { togglePlayerAnimation(expected = true) }
        silent(200) { hold(ItemStack.EMPTY) }
    }

    /** 像玩家一样在配置界面里切换并点“完成”：数值立即生效，也写进文件 */
    private fun togglePlayerAnimation(expected: Boolean) {
        openConfigCategory("config.tacz.client.render")
        pressConfigEntry("EnablePlayerAnimation")
        repeat(2) { HarnessAccess.press(mc.currentScreen!!, GuiButton(2000, 0, 0, "")) }
        val stack = mc.player.heldItemMainhand
        val file = LegacyConfigManager.configsForGui().toMap().getValue("client").configFile
        val saved = file.readLines().any { it.trim() == "B:EnablePlayerAnimation=$expected" }
        val passed = LegacyConfigManager.client.enablePlayerAnimation == expected && PlayerAnimationManager.hasAnimation(stack) == expected && saved
        TACZLegacy.logger.info("[FocusedSmoke] PLAYER_ANIMATION_TOGGLE_{} enabled={}", if (passed) "PASS" else "FAIL", expected)
    }

    private class TipScreen(private val stack: ItemStack) : GuiScreen() {
        override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) = renderToolTip(stack, 20, 30)
        override fun doesGuiPauseGame(): Boolean = false
    }

    /** 同一批物品在各显示场合下的样子，每行一个物品 */
    private class ContextScreen(private vararg val stacks: ItemStack) : GuiScreen() {
        override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
            stacks.forEachIndexed { row, stack ->
                CONTEXTS.forEachIndexed { col, context ->
                    GlStateManager.pushMatrix()
                    GlStateManager.translate(42f + col * 84, 30f + row * 58, 150f)
                    GlStateManager.scale(32f, -32f, 32f)
                    GlStateManager.rotate(20f, 1f, 0f, 0f)
                    GlStateManager.rotate(35f, 0f, 1f, 0f)
                    GlStateManager.enableDepth()
                    RenderHelper.enableStandardItemLighting()
                    mc.renderItem.renderItem(stack, context)
                    RenderHelper.disableStandardItemLighting()
                    GlStateManager.popMatrix()
                }
            }
        }

        override fun doesGuiPauseGame(): Boolean = false

        private companion object {
            val CONTEXTS = listOf(
                TransformType.GROUND, TransformType.FIXED, TransformType.HEAD, TransformType.THIRD_PERSON_RIGHT_HAND, TransformType.FIRST_PERSON_RIGHT_HAND,
            )
        }
    }

    private fun id(path: String) = if (':' in path) ResourceLocation(path) else ResourceLocation("tacz", path)

    /** 正前方两格一面洞洞板墙：装配件的枪、缺少枪包的枪和配件；[wall] 为 false 时只清空场地、手持枪（第三人称用） */
    private fun wallScene(wall: Boolean) {
        if (!wall) {
            hold(m4())
        }
        server { player ->
            val world = player.world
            val origin = BlockPos(player)
            player.connection.setPlayerLocation(origin.x + 0.5, origin.y.toDouble(), origin.z + 0.5, 180f, 0f)
            BlockPos.getAllInBox(origin.add(-6, 0, -6), origin.add(6, 4, 3)).forEach { world.setBlockState(it, Blocks.AIR.defaultState, 2) }
            world.getEntitiesWithinAABB(EntityMinecart::class.java, AxisAlignedBB(origin).grow(8.0)).forEach { it.setDead() }
            if (!wall) {
                return@server
            }
            fun hang(x: Int, vararg items: Pair<Int, ItemStack>) {
                val pos = origin.add(x, 1, -2)
                world.setBlockState(pos, LegacyBlocks.GUN_PEGBOARD.defaultState.withProperty(LegacyGunPegboardBlock.FACING, EnumFacing.SOUTH))
                val board = world.getTileEntity(pos) as GunPegboardTileEntity
                items.forEach { (slot, stack) -> board.setItem(slot, stack) }
            }
            val unknownScope = attachment("nopack:scope")
            val broken = m4().also { it.tagCompound?.setTag("AttachmentSCOPE", unknownScope.writeToNBT(NBTTagCompound())) }
            hang(-1, 5 to m4(), 13 to riser("ak47", "", "scope_hamr"))
            hang(0, 5 to riser("m249", "", "scope_elcan_4x"), 13 to gun("nopack:gun", FireMode.AUTO, 1), 15 to unknownScope)
            hang(1, 5 to broken, 13 to attachment("scope_acog_ta31"), 15 to ammo("762x39", 1), 12 to ammo("nopack:ammo", 1))
        }
    }

    private fun gun(path: String, mode: FireMode, ammo: Int): ItemStack = ItemStack(LegacyItems.MODERN_KINETIC_GUN).also {
        val gun = LegacyItems.MODERN_KINETIC_GUN
        gun.setGunId(it, id(path))
        gun.setFireMode(it, mode)
        gun.setCurrentAmmoCount(it, ammo)
        gun.setBulletInBarrel(it, false)
    }

    private fun attachment(path: String): ItemStack = ItemStack(LegacyItems.ATTACHMENT).also { LegacyItems.ATTACHMENT.setAttachmentId(it, id(path)) }

    private fun ammo(path: String, count: Int): ItemStack = ItemStack(LegacyItems.AMMO, count).also { LegacyItems.AMMO.setAmmoId(it, id(path)) }

    private fun m4(): ItemStack = gun("m4a1", FireMode.AUTO, 30).also { stack ->
        listOf("scope_acog_ta31", "muzzle_silencer_ursus", "oem_stock_tactical", "laser_compact", "extended_mag_1")
            .forEach { LegacyItems.MODERN_KINETIC_GUN.installAttachment(stack, attachment(it)) }
    }

    /** 只装瞄具（可带转接器）的枪 */
    private fun riser(gunPath: String, adapter: String, scope: String, variant: String = ""): ItemStack = gun(gunPath, FireMode.SEMI, 5).also { stack ->
        LegacyItems.MODERN_KINETIC_GUN.setBulletInBarrel(stack, true)
        if (adapter.isNotEmpty()) {
            SlotAdapters.set(stack, AttachmentType.SCOPE, id(adapter))
        }
        if (scope.isNotEmpty()) {
            LegacyItems.MODERN_KINETIC_GUN.installAttachment(stack, attachment(scope).also { if (variant.isNotEmpty()) AttachmentVariants.set(it, id(variant)) })
        }
    }

    // ---------------- 动作 ----------------

    private fun server(action: (EntityPlayerMP) -> Unit) {
        val server = mc.integratedServer ?: return
        val uuid = mc.player.uniqueID
        server.addScheduledTask {
            val player = server.playerList.getPlayerByUUID(uuid)
            action(player)
            player.inventoryContainer.detectAndSendChanges()
        }
    }

    /** 热成像：视线方向上三只静止的猪，最右边的一半挡在石墙后面 */
    private fun thermalTargets(player: EntityPlayerMP) {
        val yaw = Math.toRadians(player.rotationYaw.toDouble())
        val forward = Vec3d(-sin(yaw), 0.0, cos(yaw))
        for (side in -1..1) {
            val at = player.positionVector.add(forward.scale(THERMAL_DISTANCE)).add(Vec3d(-forward.z, 0.0, forward.x).scale(side * 1.2))
            EntityPig(player.world).apply {
                setLocationAndAngles(at.x, player.posY, at.z, player.rotationYaw + 90f, 0f)
                setNoAI(true)
                tags.add(THERMAL_TAG)
                player.world.spawnEntity(this)
            }
            if (side == 1) {
                thermalWall = BlockPos(at.subtract(forward.scale(1.5)))
                player.world.setBlockState(thermalWall!!, Blocks.STONE.defaultState)
            }
        }
    }

    private fun clearThermalTargets(player: EntityPlayerMP) {
        player.world.loadedEntityList.filter { THERMAL_TAG in it.tags }.forEach { it.setDead() }
        thermalWall?.let(player.world::setBlockToAir)
    }

    private fun hold(stack: ItemStack) = server { player ->
        player.setHeldItem(EnumHand.MAIN_HAND, stack.copy())
        player.inventory.setInventorySlotContents(3, player.inventory.getStackInSlot(3))
    }

    private fun tablePos(player: net.minecraft.entity.Entity) = BlockPos(player).up(4)

    private fun placeTable(blockId: String) = server { player ->
        val pos = tablePos(player)
        player.world.setBlockState(pos, LegacyBlocks.GUN_SMITH_TABLE.defaultState)
        (player.world.getTileEntity(pos) as GunSmithTableTileEntity).let {
            it.blockId = id(blockId)
            it.markDirty()
        }
        val state = player.world.getBlockState(pos)
        player.world.notifyBlockUpdate(pos, state, state, 3)
    }

    private fun openTable() = server { player ->
        tablePos(player).let { player.openGui(TACZLegacy, LegacyGuiIds.GUN_SMITH_TABLE, player.world, it.x, it.y, it.z) }
    }

    private fun openStorage() = server { player ->
        val pos = BlockPos(player).up(3)
        player.world.setBlockState(pos, LegacyBlocks.AMMO_STORAGE.defaultState)
        val storage = player.world.getTileEntity(pos) as AmmoStorageTileEntity
        listOf("9mm", "762x39", "556x45", "12g", "338", "50bmg", "45acp").forEachIndexed { i, path ->
            repeat(1 shl i) { storage.inventory.insert(ammo(path, 1).apply { count = maxStackSize }, false) }
        }
        player.openGui(TACZLegacy, LegacyGuiIds.AMMO_STORAGE, player.world, pos.x, pos.y, pos.z)
    }

    private fun look(pitch: Float) {
        mc.player.rotationYaw = 180f
        mc.player.rotationPitch = pitch
    }

    /** 正前方一排：雕像、制作台、标靶（旁边是红石灯）、命名过的标靶、靶车 */
    private fun worldScene() {
        hold(gun("ak47", FireMode.SEMI, 30))
        server { player ->
            val world = player.world
            val origin = BlockPos(player)
            player.connection.setPlayerLocation(origin.x + 0.5, origin.y.toDouble(), origin.z + 0.5, 180f, 0f)
            val row = origin.north(4)
            BlockPos.getAllInBox(row.add(-6, 0, -1), row.add(6, 4, 3)).forEach { world.setBlockState(it, Blocks.AIR.defaultState, 2) }
            fun place(pos: BlockPos, state: IBlockState, stack: ItemStack) {
                world.setBlockState(pos, state)
                state.block.onBlockPlacedBy(world, pos, state, player, stack)
            }
            val target = LegacyBlocks.TARGET.defaultState.withProperty(LegacyTallBlock.FACING, EnumFacing.NORTH)
            place(row.add(-4, 0, 0), LegacyBlocks.STATUE.defaultState.withProperty(LegacyTallBlock.FACING, EnumFacing.SOUTH), ItemStack.EMPTY)
            (world.getTileEntity(row.add(-4, 0, 0)) as StatueTileEntity).setGun(gun("ak47", FireMode.SEMI, 30), world.getBlockState(row.add(-4, 0, 0)))
            place(row.add(-2, 0, 0), LegacyBlocks.GUN_SMITH_TABLE.defaultState.withProperty(LegacyTallBlock.FACING, EnumFacing.NORTH), ItemStack.EMPTY)
            place(row, target, ItemStack.EMPTY)
            world.setBlockState(row.east(), Blocks.REDSTONE_LAMP.defaultState)
            place(row.add(3, 0, 0), target, ItemStack(LegacyItems.TARGET).setStackDisplayName("Tester"))
            world.setBlockState(row.add(4, 0, 1), Blocks.RAIL.defaultState)
            world.spawnEntity(TargetMinecartEntity(world, row.x + 4.5, row.y + 0.0625, row.z + 1.5).apply { customNameTag = "jeb_" })
        }
    }

    private fun openBonusChest() = server { player ->
        val pos = BlockPos(player).up(3)
        player.world.setBlockState(pos, Blocks.CHEST.defaultState)
        val chest = player.world.getTileEntity(pos) as TileEntityChest
        chest.setLootTable(LootTableList.CHESTS_SPAWN_BONUS_CHEST, 1L)
        player.displayGUIChest(chest)
    }

    /** 在正前方放方块。先放平视线：之前开枪的后坐力会让准星从较矮的箱子上方越过 */
    private fun ahead(block: Block) {
        mc.player.rotationPitch = 0f
        val pos = BlockPos(mc.player.getPositionEyes(1f).add(mc.player.lookVec.scale(3.0)))
        server { it.world.setBlockState(pos, block.defaultState) }
    }

    private fun refitView(type: AttachmentType) {
        RefitTransform.changeRefitScreenView(type)
        (mc.currentScreen as GunRefitScreen).refreshFromServer()
    }

    private fun click(at: Pair<Int, Int>) {
        val screen = mc.currentScreen ?: return
        HarnessAccess.click(screen, at.first, at.second)
    }

    private fun moveMouse(step: Step) {
        val scale = ScaledResolution(mc).scaleFactor
        val x = Display.getX() + step.mouse.first * scale + 1
        val y = Display.getY() + step.mouse.second * scale + 1
        // 先移开再移到目标：位置没有变化时不会产生鼠标事件
        ProcessBuilder("xdotool", "mousemove", "${Display.getX() + 20}", "${Display.getY() + 20}", "mousemove", "$x", "$y").start().waitFor()
    }

    // ---------------- 截图 ----------------

    private fun waitPhase() {
        val phase = capturing?.phase?.takeIf { it >= 0 } ?: return
        val until = System.currentTimeMillis() + 9000
        while (System.currentTimeMillis() < until) {
            val since = Math.floorMod(GunTime.nowMillis() - phase, 8000L)
            if (since < 8) {
                return
            }
            Thread.sleep(if (since < 7900) minOf(8000 - since - 60, 200) else 1)
        }
    }

    private fun fillScreen() {
        GlStateManager.disableDepth()
        Gui.drawRect(0, 0, 2000, 2000, GRAY)
        GlStateManager.enableDepth()
        GlStateManager.color(1f, 1f, 1f, 1f)
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun onScreen(event: GuiScreenEvent.DrawScreenEvent.Pre) {
        waitPhase()
        if (steps.getOrNull(index)?.fill != false) {
            fillScreen()
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun onOverlay(event: RenderGameOverlayEvent.Pre) {
        if (event.type == RenderGameOverlayEvent.ElementType.ALL && mc.currentScreen == null && steps.getOrNull(index)?.fill != false) {
            fillScreen()
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    fun onHand(event: RenderHandEvent) {
        // 光影包把手部画进自己的多缓冲目标，合成后才写回主画面，这时清成灰色会连手部一起盖掉
        if (ShaderPacks.isInUse()) {
            return
        }
        if (mc.currentScreen is GunRefitScreen || steps.getOrNull(index)?.name.orEmpty().startsWith("aim_")) {
            GlStateManager.clearColor(0.5f, 0.5f, 0.5f, 1f)
            GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT)
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    fun onRenderTick(event: TickEvent.RenderTickEvent) {
        val step = capturing ?: return
        if (event.phase != TickEvent.Phase.END || captured) {
            return
        }
        if (!step.ready() && System.currentTimeMillis() - enteredAt < step.waitMs + READY_TIMEOUT_MS) {
            return
        }
        captured = true
        val image = ScreenShotHelper.createScreenshot(mc.displayWidth, mc.displayHeight, mc.framebuffer)
        ImageIO.write(image, "png", File(outputDir, "${step.name}.png"))
        TACZLegacy.logger.info("[FocusedSmoke] PARITY_SHOT {} phase={} screen={}", step.name, GunTime.nowMillis() % 8000, mc.currentScreen?.javaClass?.simpleName)
    }
}
