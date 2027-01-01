package com.tacz.legacy.command

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.addon.npc.GunnerNpcs
import com.tacz.legacy.addon.npc.NpcData
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.advancement.GunPackAdvancements
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.config.ServerToggleKey
import com.tacz.legacy.common.foundation.TaczDebugState
import com.tacz.legacy.common.item.GunTooltipPart
import com.tacz.legacy.common.resource.GunPackLootInjections
import com.tacz.legacy.common.resource.GunPackReport
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackConvertor
import com.tacz.legacy.common.resource.TACZPackSyncServer
import java.util.Locale
import net.minecraft.command.CommandBase
import net.minecraft.command.CommandException
import net.minecraft.command.CommandResultStats
import net.minecraft.command.EntityNotFoundException
import net.minecraft.command.ICommandSender
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraft.server.MinecraftServer
import net.minecraft.util.math.BlockPos
import net.minecraft.util.text.TextComponentString
import net.minecraft.util.text.TextComponentTranslation

internal object TaczServerCommand : CommandBase() {
    private const val ISSUES_PER_PAGE: Int = 8

    /** 원작 ConfigCommand의 항목 이름 */
    private val toggleNameMap: Map<String, ServerToggleKey> = mapOf(
        "defaultTableLimit" to ServerToggleKey.DEFAULT_TABLE_LIMIT,
        "serverShootNetworkCheck" to ServerToggleKey.SERVER_SHOOT_NETWORK_CHECK,
        "serverShootCooldownCheck" to ServerToggleKey.SERVER_SHOOT_COOLDOWN_CHECK,
    )

    override fun getName(): String = "tacz"

    override fun getUsage(sender: ICommandSender): String =
        "/tacz reload | packs | issues [namespace] [page] | convert | overwrite <true|false> | config <${toggleNameMap.keys.joinToString("|")}> <true|false> | debug <true|false> | debug pegboard <count> <same|different> [x y z] | attachment_lock [target] <true|false> | dummy [target] <amount> | hide_tooltip_part [target] <mask> | npc <loadout> [x y z]"

    override fun getRequiredPermissionLevel(): Int = 2

    override fun execute(server: MinecraftServer, sender: ICommandSender, args: Array<String>) {
        if (args.isEmpty()) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }

        when (args[0].lowercase(Locale.ROOT)) {
            "reload" -> handleReload(sender)
            "packs" -> handlePacks(sender)
            "issues" -> handleIssues(sender, args)
            "convert" -> handleConvert(sender)
            "overwrite" -> handleOverwrite(sender, args)
            "config" -> handleConfig(sender, args)
            "debug" -> handleDebug(sender, args)
            "attachment_lock" -> handleAttachmentLock(server, sender, args)
            "dummy" -> handleDummyAmmo(server, sender, args)
            "hide_tooltip_part" -> handleHideTooltipPart(server, sender, args)
            "npc" -> handleNpc(sender, args)
            else -> sender.sendMessage(TextComponentString(getUsage(sender)))
        }
    }

    override fun getTabCompletions(
        server: MinecraftServer,
        sender: ICommandSender,
        args: Array<String>,
        targetPos: BlockPos?
    ): MutableList<String> {
        if (args.isEmpty()) {
            return mutableListOf()
        }
        if (args.size == 1) {
            return getListOfStringsMatchingLastWord(
                args,
                listOf("reload", "packs", "issues", "convert", "overwrite", "config", "debug", "attachment_lock", "dummy", "hide_tooltip_part", "npc")
            )
        }
        if (args[0].equals("npc", true)) {
            return if (args.size == 2) getListOfStringsMatchingLastWord(args, NpcData.loadoutNames) else getTabCompletionCoordinate(args, 2, targetPos)
        }
        if (args.size == 2 && args[0].equals("overwrite", true)) {
            return getListOfStringsMatchingLastWord(args, listOf("true", "false"))
        }
        if (args[0].equals("debug", true)) {
            return when (args.size) {
                2 -> getListOfStringsMatchingLastWord(args, listOf("true", "false", "pegboard"))
                4 -> getListOfStringsMatchingLastWord(args, listOf("same", "different"))
                5, 6, 7 -> getTabCompletionCoordinate(args, 4, targetPos)
                else -> mutableListOf()
            }
        }
        if (args.size == 2 && args[0].equals("issues", true)) {
            return getListOfStringsMatchingLastWord(args, GunPackReport.packs().map(GunPackReport.Pack::namespace))
        }
        if (args.size == 2 && args[0].equals("config", true)) {
            return getListOfStringsMatchingLastWord(args, toggleNameMap.keys)
        }
        if (args.size == 3 && args[0].equals("config", true)) {
            return getListOfStringsMatchingLastWord(args, listOf("true", "false"))
        }
        if (args.size == 2 && (args[0].equals("attachment_lock", true) || args[0].equals("dummy", true) || args[0].equals("hide_tooltip_part", true))) {
            return getListOfStringsMatchingLastWord(args, server.onlinePlayerNames.toList())
        }
        if (args.size == 3 && args[0].equals("attachment_lock", true)) {
            return getListOfStringsMatchingLastWord(args, listOf("true", "false"))
        }
        return mutableListOf()
    }

    /**
     * 설정과 총기 팩을 다시 읽는다(원작 ReloadCommand와 같음). 기본 팩 덮어쓰기는 게임 시작 때만 한다 —
     * 예전에는 여기서도 기본 팩 폴더를 지우고 다시 복사해, 게임 중에 고친 기본 팩 내용이 사라졌다.
     */
    private fun handleReload(sender: ICommandSender): Unit {
        val startedAt = System.nanoTime()
        LegacyConfigManager.reloadAll()
        LegacyConfigManager.getGameDirectory()?.let(TACZGunPackRuntimeRegistry::reload)
        TACZPackSyncServer.broadcast()
        GunPackLootInjections.onPacksReloaded()
        GunPackAdvancements.onPacksReloaded()
        TACZLegacy.proxy.onGunPacksReloaded()
        GunPackReport.warnMissingMaterials()
        NpcData.reload()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000.0
        sender.sendMessage(TextComponentTranslation("commands.tacz.reload.success", String.format(Locale.ROOT, "%.3f", elapsedMs)))
    }

    private fun handlePacks(sender: ICommandSender): Unit {
        val packs = GunPackReport.packs()
        sender.sendMessage(TextComponentTranslation("commands.tacz.packs.title", packs.size))
        packs.forEach { pack ->
            sender.sendMessage(TextComponentTranslation(
                "commands.tacz.packs.entry",
                pack.name, pack.namespace, pack.version, pack.guns, pack.attachments, pack.ammos, pack.recipes,
            ))
        }
    }

    private fun handleIssues(sender: ICommandSender, args: Array<String>): Unit {
        // 네임스페이스와 쪽 번호는 둘 다 생략할 수 있다
        val namespace = args.getOrNull(1)?.takeIf { it.toIntOrNull() == null }
        val issues = GunPackReport.issues(namespace)
        if (issues.isEmpty()) {
            sender.sendMessage(TextComponentTranslation("commands.tacz.issues.none"))
            return
        }
        val pages = issues.chunked(ISSUES_PER_PAGE)
        val page = (args.getOrNull(if (namespace == null) 1 else 2)?.let { parseInt(it, 1, pages.size) } ?: 1)
        sender.sendMessage(TextComponentTranslation("commands.tacz.issues.title", issues.size, page, pages.size))
        pages[page - 1].forEach { issue -> sender.sendMessage(TextComponentString("- $issue")) }
    }

    private fun handleOverwrite(sender: ICommandSender, args: Array<String>): Unit {
        if (args.size < 2) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val enabled = parseBoolean(args[1])
        LegacyConfigManager.setOverwriteEnabled(enabled)
        sender.sendMessage(
            TextComponentTranslation(
                if (enabled) "commands.tacz.reload.overwrite_on" else "commands.tacz.reload.overwrite_off"
            )
        )
    }

    private fun handleConfig(sender: ICommandSender, args: Array<String>): Unit {
        if (args.size < 3) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val key = findToggle(args[1])
        if (key == null) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val enabled = parseBoolean(args[2])
        LegacyConfigManager.applyServerToggle(key, enabled)
        sender.sendMessage(TextComponentTranslation("${key.translationKey}.${if (enabled) "enabled" else "disabled"}"))
    }

    /** 예전부터 쓰던 default_table_limit 형식도 받는다 */
    internal fun findToggle(name: String): ServerToggleKey? =
        toggleNameMap.entries.firstOrNull { it.key.equals(name.replace("_", ""), ignoreCase = true) }?.value

    /** config/tacz/custom에 있는 옛 형식 총기 팩을 새 형식으로 바꿔 tacz 폴더에 넣는다(원작 ConvertCommand) */
    private fun handleConvert(sender: ICommandSender): Unit {
        val gameDirectory = LegacyConfigManager.getGameDirectory() ?: return
        TACZPackConvertor.convertAll(gameDirectory) { key, args ->
            sender.sendMessage(TextComponentTranslation("message.tacz.pre").appendSibling(TextComponentTranslation(key, *args)))
        }
    }

    private fun handleDebug(sender: ICommandSender, args: Array<String>): Unit {
        if (args.size < 2) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        if (args[1].equals("pegboard", true)) {
            PegboardStressCommand.execute(sender, args)
            return
        }
        TaczDebugState.enabled = parseBoolean(args[1])
        sender.sendMessage(TextComponentString("[TACZ] debug ${if (TaczDebugState.enabled) "enabled" else "disabled"}."))
    }

    private fun handleAttachmentLock(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit =
        forEachHeldGun(server, sender, args, { parseBoolean(it) }, "attachment lock") { stack, gun, locked -> gun.setAttachmentLock(stack, locked) }

    private fun handleDummyAmmo(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit =
        forEachHeldGun(server, sender, args, { parseInt(it, 0) }, "dummy ammo") { stack, gun, amount -> gun.setDummyAmmoAmount(stack, amount) }

    /** 에드온 NPC를 하나 불러낸다. /summon tacz:npc ~ ~ ~ {template:"이름"}과 같다 */
    private fun handleNpc(sender: ICommandSender, args: Array<String>) {
        if (args.size != 2 && args.size != 5) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        if (!GunnerNpcs.enabled) throw CommandException("commands.tacz.npc.disabled")
        if (args[1] !in NpcData.loadoutNames) throw CommandException("commands.tacz.npc.unknown", args[1])
        val origin = sender.positionVector
        val (x, y, z) = if (args.size == 2) {
            Triple(origin.x, origin.y, origin.z)
        } else {
            Triple(parseDouble(origin.x, args[2], true), parseDouble(origin.y, args[3], false), parseDouble(origin.z, args[4], true))
        }
        GunnerNpcs.spawn(sender.entityWorld, x, y, z, sender.commandSenderEntity?.rotationYaw ?: 0f, args[1])
        notifyCommandListener(sender, this, "commands.tacz.npc.success", args[1])
    }

    private fun handleHideTooltipPart(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit =
        forEachHeldGun(server, sender, args, { parseInt(it, 0) }, "tooltip mask") { stack, _, mask -> GunTooltipPart.setHideFlags(stack, mask) }

    /**
     * `<명령> [대상] <값>`: 대상이 손에 든 총마다 [operation]을 실행한다. 원작처럼 @a, @e와 총을 든 몹도 받고,
     * 대상을 생략하면 명령을 친 자신이다. 바꾼 총의 수는 명령 블록에서 읽을 수 있다.
     */
    private fun <T> forEachHeldGun(
        server: MinecraftServer,
        sender: ICommandSender,
        args: Array<String>,
        parse: (String) -> T,
        label: String,
        operation: (ItemStack, IGun, T) -> Unit,
    ) {
        if (args.size < 2) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val value = parse(args[if (args.size == 2) 1 else 2])
        val targets = if (args.size == 2) {
            listOf(sender.commandSenderEntity as? EntityLivingBase ?: throw CommandException("commands.generic.player.unspecified"))
        } else {
            getEntityList(server, sender, args[1]).ifEmpty { throw EntityNotFoundException("commands.generic.selector.notFound", args[1]) }
        }
        val changed = targets.filterIsInstance<EntityLivingBase>().filter { target ->
            val stack = target.heldItemMainhand
            val gun = IGun.getIGunOrNull(stack) ?: return@filter false
            operation(stack, gun, value)
            true
        }
        sender.setCommandStat(CommandResultStats.Type.AFFECTED_ENTITIES, changed.size)
        sender.sendMessage(TextComponentString(when (changed.size) {
            0 -> "[TACZ] ${if (targets.size == 1) "${targets.single().name} is" else "None of the ${targets.size} targets are"} holding ${if (targets.size == 1) "no TACZ gun" else "a TACZ gun"}."
            1 -> "[TACZ] set $label=$value for ${changed.single().name}."
            else -> "[TACZ] set $label=$value for ${changed.size} entities."
        }))
    }
}
