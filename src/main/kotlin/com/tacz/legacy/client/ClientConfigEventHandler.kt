package com.tacz.legacy.client

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.client.event.ConfigChangedEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.network.FMLNetworkEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

@SideOnly(Side.CLIENT)
internal object ClientConfigEventHandler {
    @SubscribeEvent
    internal fun onConfigChanged(event: ConfigChangedEvent.OnConfigChangedEvent): Unit {
        if (event.modID == TACZLegacy.MOD_ID) {
            // 配置界面点“完成”后 GuiConfig 只改了内存里的 Property：先写回磁盘再读取数值。
            // 不能从磁盘重新 load，否则未保存的修改会被丢弃，打开着的界面也会持有过期的 Property。
            LegacyConfigManager.saveGuiEditsAndReload()
        }
    }

    /** 원격 서버에서 나가면 서버가 보낸 설정을 지우고 로컬 값으로 돌아간다(이 이벤트는 네트워크 스레드에서 온다) */
    @SubscribeEvent
    internal fun onDisconnect(event: FMLNetworkEvent.ClientDisconnectionFromServerEvent): Unit {
        Minecraft.getMinecraft().addScheduledTask { LegacyConfigManager.clearRemoteServerConfig() }
    }
}
