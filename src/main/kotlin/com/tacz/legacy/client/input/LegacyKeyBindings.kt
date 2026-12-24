package com.tacz.legacy.client.input

import net.minecraft.client.settings.KeyBinding
import net.minecraftforge.client.settings.KeyConflictContext
import net.minecraftforge.client.settings.KeyModifier
import net.minecraftforge.fml.client.registry.ClientRegistry
import org.lwjgl.input.Keyboard

internal object LegacyKeyBindings {
    private const val CATEGORY: String = "key.category.tacz"
    private const val MOUSE_LEFT: Int = -100
    private const val MOUSE_RIGHT: Int = -99

    internal val SHOOT: KeyBinding = KeyBinding("key.tacz.shoot.desc", KeyConflictContext.IN_GAME, MOUSE_LEFT, CATEGORY)
    internal val AIM: KeyBinding = KeyBinding("key.tacz.aim.desc", KeyConflictContext.IN_GAME, MOUSE_RIGHT, CATEGORY)
    internal val RELOAD: KeyBinding = KeyBinding("key.tacz.reload.desc", KeyConflictContext.IN_GAME, Keyboard.KEY_R, CATEGORY)
    internal val FIRE_SELECT: KeyBinding = KeyBinding("key.tacz.fire_select.desc", KeyConflictContext.IN_GAME, Keyboard.KEY_G, CATEGORY)
    internal val INSPECT: KeyBinding = KeyBinding("key.tacz.inspect.desc", KeyConflictContext.IN_GAME, Keyboard.KEY_H, CATEGORY)
    internal val MELEE: KeyBinding = KeyBinding("key.tacz.melee.desc", KeyConflictContext.IN_GAME, Keyboard.KEY_V, CATEGORY)
    internal val INTERACT: KeyBinding = KeyBinding("key.tacz.interact.desc", KeyConflictContext.IN_GAME, Keyboard.KEY_O, CATEGORY)
    internal val REFIT: KeyBinding = KeyBinding("key.tacz.refit.desc", KeyConflictContext.IN_GAME, Keyboard.KEY_Z, CATEGORY)
    // 与上游相同，默认和近战共用 V：瞄准时切换倍率，不瞄准时近战
    internal val ZOOM: KeyBinding = KeyBinding("key.tacz.zoom.desc", KeyConflictContext.IN_GAME, Keyboard.KEY_V, CATEGORY)
    // 与上游相同默认 Alt+R；按住 Alt 时 Forge 只把按键交给带 Alt 修饰的绑定，不会同时触发换弹
    // 与上游相同默认 C；趴下姿势需要 Aqua Acrobatics
    internal val CRAWL: KeyBinding = KeyBinding("key.tacz.crawl.desc", KeyConflictContext.IN_GAME, Keyboard.KEY_C, CATEGORY)
    internal val UNLOAD: KeyBinding = KeyBinding("key.tacz.unload.desc", KeyConflictContext.IN_GAME, KeyModifier.ALT, Keyboard.KEY_R, CATEGORY)
    // 与上游相同默认 Alt+T：打开游戏内配置界面（按住 Alt 时不会触发原版的聊天键 T）
    internal val OPEN_CONFIG: KeyBinding = KeyBinding("key.tacz.open_config.desc", KeyConflictContext.IN_GAME, KeyModifier.ALT, Keyboard.KEY_T, CATEGORY)

    private var registered: Boolean = false

    internal fun registerAll(): Unit {
        if (registered) {
            return
        }
        registered = true
        ClientRegistry.registerKeyBinding(SHOOT)
        ClientRegistry.registerKeyBinding(AIM)
        ClientRegistry.registerKeyBinding(RELOAD)
        ClientRegistry.registerKeyBinding(FIRE_SELECT)
        ClientRegistry.registerKeyBinding(INSPECT)
        ClientRegistry.registerKeyBinding(MELEE)
        ClientRegistry.registerKeyBinding(INTERACT)
        ClientRegistry.registerKeyBinding(REFIT)
        ClientRegistry.registerKeyBinding(ZOOM)
        ClientRegistry.registerKeyBinding(UNLOAD)
        ClientRegistry.registerKeyBinding(CRAWL)
        ClientRegistry.registerKeyBinding(OPEN_CONFIG)
    }
}
