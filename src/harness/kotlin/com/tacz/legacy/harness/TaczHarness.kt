package com.tacz.legacy.harness

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.Tags
import com.tacz.legacy.harness.client.FocusedSmokeClientHooks
import com.tacz.legacy.harness.client.GameObserver
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.FMLCommonHandler
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.common.event.FMLInitializationEvent
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent

/**
 * 测试用模组：自动流程、截图与兼容性检查。单独打包，不进入发布的 jar。
 * 没有 `-Dtacz.focusedSmoke=true` 时只输出启动标记，不做任何事。
 */
@Mod(
    modid = TaczHarness.MOD_ID,
    name = "TACZ Legacy Test Harness",
    version = Tags.VERSION,
    acceptableRemoteVersions = "*",
    dependencies = "required-after:${TACZLegacy.MOD_ID}",
    modLanguageAdapter = "io.github.chaosunity.forgelin.KotlinAdapter",
)
public object TaczHarness {
    public const val MOD_ID: String = "tacz_harness"
    private const val AUDIO_PREFLIGHT_PROPERTY: String = "tacz.audio.preflight"

    init {
        if (FocusedSmokeRuntime.enabled) {
            MinecraftForge.EVENT_BUS.register(FocusedSmokeRuntime)
            if (FMLCommonHandler.instance().side.isClient) {
                registerClient()
            }
        }
    }

    private fun registerClient() {
        // 枪包载入时逐条列出不能播放的音效
        if (System.getProperty(AUDIO_PREFLIGHT_PROPERTY) == null) {
            System.setProperty(AUDIO_PREFLIGHT_PROPERTY, "true")
        }
        MinecraftForge.EVENT_BUS.register(FocusedSmokeClientHooks)
        MinecraftForge.EVENT_BUS.register(GameObserver)
    }

    @Mod.EventHandler
    public fun preInit(event: FMLPreInitializationEvent): Unit = started("PREINIT")

    @Mod.EventHandler
    public fun init(event: FMLInitializationEvent): Unit = started("INIT")

    @Mod.EventHandler
    public fun postInit(event: FMLPostInitializationEvent): Unit = started("POSTINIT")

    /** 本体在同一阶段出错时不会走到这里（scripts/runclient_smoke.sh 等待这些标记） */
    private fun started(phase: String): Unit = TACZLegacy.logger.info("[FoundationSmoke] {} complete.", phase)
}
