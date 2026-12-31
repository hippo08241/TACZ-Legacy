package com.tacz.legacy.command

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.config.ServerToggleKey
import com.tacz.legacy.common.foundation.TaczDebugState
import com.tacz.legacy.common.item.GunTooltipPart
import com.tacz.legacy.common.advancement.GunPackAdvancements
import com.tacz.legacy.common.resource.GunPackLootInjections
import com.tacz.legacy.common.resource.GunPackReport
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackSyncServer
import java.util.Locale
import net.minecraft.command.CommandBase
import net.minecraft.command.CommandException
import net.minecraft.command.ICommandSender
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.server.MinecraftServer
import net.minecraft.util.math.BlockPos
import net.minecraft.util.text.TextComponentString
import net.minecraft.util.text.TextComponentTranslation

internal object TaczServerCommand : CommandBase() {
    private const val ISSUES_PER_PAGE: Int = 8

    private val toggleNameMap: Map<String, ServerToggleKey> = mapOf(
        "default_table_limit" to ServerToggleKey.DEFAULT_TABLE_LIMIT,
        "server_shoot_network_check" to ServerToggleKey.SERVER_SHOOT_NETWORK_CHECK,
        "server_shoot_cooldown_check" to ServerToggleKey.SERVER_SHOOT_COOLDOWN_CHECK,
    )

    override fun getName(): String = "tacz"

    override fun getUsage(sender: ICommandSender): String =
        "/tacz reload | packs | issues [namespace] [page] | overwrite <true|false> | config <default_table_limit|server_shoot_network_check|server_shoot_cooldown_check> <true|false> | debug <true|false> | attachment_lock [player] <true|false> | dummy [player] <amount> | hide_tooltip_part [player] <mask>"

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
            "overwrite" -> handleOverwrite(sender, args)
            "config" -> handleConfig(sender, args)
            "debug" -> handleDebug(sender, args)
            "attachment_lock" -> handleAttachmentLock(server, sender, args)
            "dummy" -> handleDummyAmmo(server, sender, args)
            "hide_tooltip_part" -> handleHideTooltipPart(server, sender, args)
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
                listOf("reload", "packs", "issues", "overwrite", "config", "debug", "attachment_lock", "dummy", "hide_tooltip_part")
            )
        }
        if (args.size == 2 && (args[0].equals("overwrite", true) || args[0].equals("debug", true))) {
            return getListOfStringsMatchingLastWord(args, listOf("true", "false"))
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
        val key = toggleNameMap[args[1].lowercase(Locale.ROOT)]
        if (key == null) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val enabled = parseBoolean(args[2])
        LegacyConfigManager.applyServerToggle(key, enabled)
        sender.sendMessage(TextComponentTranslation("${key.translationKey}.${if (enabled) "enabled" else "disabled"}"))
    }

    private fun handleDebug(sender: ICommandSender, args: Array<String>): Unit {
        if (args.size < 2) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        TaczDebugState.enabled = parseBoolean(args[1])
        sender.sendMessage(TextComponentString("[TACZ] debug ${if (TaczDebugState.enabled) "enabled" else "disabled"}."))
    }

    private fun handleAttachmentLock(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit {
        val (player, valueIndex) = resolvePlayer(server, sender, args, defaultValueIndex = 1)
        if (args.size <= valueIndex) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val locked = parseBoolean(args[valueIndex])
        withHeldGun(player, sender) { gunStack, gun ->
            gun.setAttachmentLock(gunStack, locked)
            sender.sendMessage(TextComponentString("[TACZ] set attachment lock=${locked} for ${player.name}."))
        }
    }

    private fun handleDummyAmmo(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit {
        val (player, valueIndex) = resolvePlayer(server, sender, args, defaultValueIndex = 1)
        if (args.size <= valueIndex) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val amount = parseInt(args[valueIndex], 0)
        withHeldGun(player, sender) { gunStack, gun ->
            gun.setDummyAmmoAmount(gunStack, amount)
            sender.sendMessage(TextComponentString("[TACZ] set dummy ammo=${amount} for ${player.name}."))
        }
    }

    private fun handleHideTooltipPart(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit {
        val (player, valueIndex) = resolvePlayer(server, sender, args, defaultValueIndex = 1)
        if (args.size <= valueIndex) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val mask = parseInt(args[valueIndex], 0)
        withHeldGun(player, sender) { gunStack, _ ->
            GunTooltipPart.setHideFlags(gunStack, mask)
            sender.sendMessage(TextComponentString("[TACZ] set tooltip mask=${mask} for ${player.name}."))
        }
    }

    private fun resolvePlayer(
        server: MinecraftServer,
        sender: ICommandSender,
        args: Array<String>,
        defaultValueIndex: Int,
    ): Pair<EntityPlayerMP, Int> {
        if (args.size >= defaultValueIndex + 2) {
            return getPlayer(server, sender, args[1]) to (defaultValueIndex + 1)
        }
        val commandPlayer = sender.commandSenderEntity as? EntityPlayerMP
            ?: throw CommandException("commands.generic.player.unspecified")
        return commandPlayer to defaultValueIndex
    }

    private fun withHeldGun(
        player: EntityPlayerMP,
        sender: ICommandSender,
        operation: (ItemStack, IGun) -> Unit,
    ): Unit {
        val stack = player.heldItemMainhand
        val gun = IGun.getIGunOrNull(stack)
        if (stack.isEmpty || gun == null) {
            sender.sendMessage(TextComponentString("[TACZ] ${player.name} is not holding a TACZ gun."))
            return
        }
        operation(stack, gun)
    }
}
