package com.tacz.legacy.client.event

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.TACZPackConvertor
import net.minecraft.util.text.ITextComponent
import net.minecraft.util.text.TextComponentTranslation
import net.minecraft.util.text.TextFormatting
import net.minecraft.util.text.event.ClickEvent
import net.minecraft.util.text.event.HoverEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent

/** 单人或局域网世界里有旧格式枪包时，进入世界后提示转换（上游 PlayerEnterWorld） */
internal object LegacyPackNotice {
    private const val PREFIX: String = "message.tacz.convert_from_legacy"

    @SubscribeEvent
    fun onPlayerLoggedIn(event: PlayerEvent.PlayerLoggedInEvent) {
        val gameDirectory = LegacyConfigManager.getGameDirectory() ?: return
        if (TACZPackConvertor.hasLegacyPacks(gameDirectory)) {
            messages().forEach { event.player.sendMessage(TextComponentTranslation("message.tacz.pre").appendSibling(it)) }
        }
    }

    internal fun messages(): List<ITextComponent> {
        val button = TextComponentTranslation("$PREFIX.button").apply {
            style.color = TextFormatting.GREEN
            style.clickEvent = ClickEvent(ClickEvent.Action.RUN_COMMAND, "/tacz convert")
            style.hoverEvent = HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponentTranslation("$PREFIX.hover"))
        }
        return listOf(
            TextComponentTranslation("$PREFIX.intro"),
            TextComponentTranslation("$PREFIX.intro2"),
            TextComponentTranslation(PREFIX).appendSibling(button),
            TextComponentTranslation("$PREFIX.hint"),
            TextComponentTranslation("$PREFIX.hide"),
        )
    }
}
