package com.tacz.legacy.common.foundation

import com.mojang.authlib.Agent
import com.mojang.authlib.GameProfile
import com.mojang.authlib.GameProfileRepository
import com.mojang.authlib.ProfileLookupCallback
import com.mojang.authlib.minecraft.MinecraftSessionService
import com.tacz.legacy.TACZLegacy
import net.minecraftforge.fml.common.FMLCommonHandler
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 按玩家名查皮肤（标靶、靶车上的头像）。原版 1.12 的 TileEntitySkull 在主线程上联网查询，这里放到后台线程。
 * 查不到（没有网络、没有这个玩家）时不回调，显示默认皮肤。
 */
internal object PlayerProfiles {
    private val executor: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { Thread(it, "TACZ profile lookup").apply { isDaemon = true } }
    }

    /** 结果在服务器线程回调 */
    fun lookupOnServer(name: String, onResolved: (GameProfile) -> Unit) {
        val server = FMLCommonHandler.instance().minecraftServerInstance ?: return
        lookup(name, { server.gameProfileRepository }, { server.minecraftSessionService }) { profile ->
            server.addScheduledTask { onResolved(profile) }
        }
    }

    /** [onResolved] 在后台线程回调 */
    fun lookup(
        name: String,
        repository: () -> GameProfileRepository,
        sessions: () -> MinecraftSessionService,
        onResolved: (GameProfile) -> Unit,
    ) {
        if (!VALID_NAME.matches(name)) {
            return
        }
        executor.execute {
            try {
                repository().findProfilesByNames(
                    arrayOf(name), Agent.MINECRAFT,
                    object : ProfileLookupCallback {
                        override fun onProfileLookupSucceeded(profile: GameProfile) = onResolved(sessions().fillProfileProperties(profile, true))

                        override fun onProfileLookupFailed(profile: GameProfile, exception: Exception) = Unit
                    },
                )
            } catch (e: RuntimeException) {
                TACZLegacy.logger.debug("Player profile lookup failed for {}", name, e)
            }
        }
    }

    private val VALID_NAME = Regex("\\w{1,16}")
}
