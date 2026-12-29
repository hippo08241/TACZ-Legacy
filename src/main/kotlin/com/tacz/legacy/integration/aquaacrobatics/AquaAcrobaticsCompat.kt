package com.tacz.legacy.integration.aquaacrobatics

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.entity.player.EntityPlayer
import net.minecraftforge.fml.common.Loader

/**
 * Aqua Acrobatics 兼容（可选依赖）。1.12.2 本身没有趴下姿势，TACZ 的趴下借用该模组的“强制爬行”：
 * 玩家进入 1 格高的爬行姿势（碰撞箱、视线高度、模型都由它处理，并同步给服务端与其他玩家）。
 *
 * 未安装该模组时所有方法都是空操作，趴下功能不可用。只有安装时才会加载 [AquaAcrobaticsBridge]。
 */
public object AquaAcrobaticsCompat {
    public const val MOD_ID: String = "aquaacrobatics"

    @JvmStatic
    public val isLoaded: Boolean by lazy { Loader.isModLoaded(MOD_ID) }

    /**
     * 在所有模组初始化完成后调用。Aqua Acrobatics 的强制爬行默认关闭（enableToggleCrawling=false），
     * TACZ 允许趴下时把它打开。必须晚于它的客户端初始化：它只在启动时该选项为 true 才注册自己的爬行键（默认同为 C），
     * 这样就只有 TACZ 的趴下键，两个键不会互相抵消。
     */
    @JvmStatic
    public fun postInit() {
        if (!isLoaded) {
            return
        }
        applyCrawlConfig()
        TACZLegacy.logger.info("Aqua Acrobatics detected: TACZ crawling uses its forced crawling pose")
    }

    /**
     * 它的 @Config 在配置界面修改后会从文件重新读取，可能覆盖我们打开的选项，
     * 因此每次切换趴下状态前都重新打开（只是写一个静态字段）。
     */
    private fun applyCrawlConfig() {
        if (LegacyConfigManager.server.enableCrawl) {
            AquaAcrobaticsBridge.enableForcedCrawling()
        }
    }

    /** 让玩家进入/退出爬行姿势；未安装时返回 false */
    @JvmStatic
    public fun setCrawling(player: EntityPlayer, crawling: Boolean): Boolean {
        if (!isLoaded) {
            return false
        }
        applyCrawlConfig()
        return AquaAcrobaticsBridge.setForcingCrawling(player, crawling)
    }

    /** 玩家当前是否处于强制爬行状态 */
    @JvmStatic
    public fun isCrawling(player: EntityPlayer): Boolean = isLoaded && AquaAcrobaticsBridge.isForcingCrawling(player)

    /** 玩家是否趴着（包括在 1 格高的空间里被迫趴下）；其他玩家的姿势由它的数据同步传来 */
    @JvmStatic
    public fun isLying(player: EntityPlayer): Boolean = isLoaded && AquaAcrobaticsBridge.isLying(player)

    /** 玩家是否在水中疾跑游泳 */
    @JvmStatic
    public fun isSwimming(player: EntityPlayer): Boolean = isLoaded && AquaAcrobaticsBridge.isSwimming(player)
}
