package com.tacz.legacy.common.network

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.network.message.client.*
import com.tacz.legacy.common.network.message.client.ClientMessageShareGunSound
import com.tacz.legacy.common.network.message.client.ClientMessageTiltGun
import com.tacz.legacy.common.network.message.event.*
import com.tacz.legacy.common.network.message.event.ServerMessageSharedGunSound
import net.minecraft.entity.Entity
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.fml.common.network.NetworkRegistry
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper
import net.minecraftforge.fml.relauncher.Side

/**
 * 基于 1.12.2 SimpleNetworkWrapper 的网络管理器。
 * 注册所有战斗/枪械相关的 C2S 和 S2C 消息。
 */
public object TACZNetworkHandler {

    @JvmField
    public val CHANNEL: SimpleNetworkWrapper = NetworkRegistry.INSTANCE.newSimpleChannel(TACZLegacy.MOD_ID)
    private var packetId: Int = 0

    public fun init() {
        // Client -> Server
        registerC2S<ClientMessageGunSmithCraft>()
        registerC2S<ClientMessageRefitGun>()
        registerC2S<ClientMessageUnloadAttachment>()
        registerC2S<ClientMessageLaserColor>()
        registerC2S<ClientMessagePlayerShoot>()
        registerC2S<ClientMessagePlayerReload>()
        registerC2S<ClientMessagePlayerCancelReload>()
        registerC2S<ClientMessagePlayerAim>()
        registerC2S<ClientMessagePlayerBolt>()
        registerC2S<ClientMessagePlayerDraw>()
        registerC2S<ClientMessagePlayerMelee>()
        registerC2S<ClientMessagePlayerFireSelect>()
        registerC2S<ClientMessageSyncBaseTimestamp>()

        // Server -> Client (events)
        registerS2C(ServerMessageGunShoot.Handler::class.java, ServerMessageGunShoot::class.java)
        registerS2C(ServerMessageReload.Handler::class.java, ServerMessageReload::class.java)
        registerS2C(ServerMessageMelee.Handler::class.java, ServerMessageMelee::class.java)
        registerS2C(ServerMessageSound.Handler::class.java, ServerMessageSound::class.java)
        registerS2C(ServerMessageGunFire.Handler::class.java, ServerMessageGunFire::class.java)
        registerS2C(ServerMessageGunDraw.Handler::class.java, ServerMessageGunDraw::class.java)
        registerS2C(ServerMessageGunFireSelect.Handler::class.java, ServerMessageGunFireSelect::class.java)
        registerS2C(ServerMessageGunHurt.Handler::class.java, ServerMessageGunHurt::class.java)
        registerS2C(ServerMessageGunKill.Handler::class.java, ServerMessageGunKill::class.java)
        registerS2C(ServerMessageRefreshRefitScreen.Handler::class.java, ServerMessageRefreshRefitScreen::class.java)
        registerS2C(ServerMessageSyncBaseTimestamp.Handler::class.java, ServerMessageSyncBaseTimestamp::class.java)
        registerS2C(ServerMessageBulletHitBlock.Handler::class.java, ServerMessageBulletHitBlock::class.java)
        registerS2C(ServerMessageReloadRejected.Handler::class.java, ServerMessageReloadRejected::class.java)
        // 新消息追加在末尾，避免改变已有消息的包 ID
        registerC2S<ClientMessagePlayerZoom>()
        registerC2S<ClientMessagePlayerUnloadGun>()
        registerS2C(ServerMessageGunUnload.Handler::class.java, ServerMessageGunUnload::class.java)
        registerC2S<ClientMessagePlayerCrawl>()
        registerS2C(
            ServerMessageAmmoStorageContents.Handler::class.java,
            ServerMessageAmmoStorageContents::class.java,
        )
        registerC2S<ClientMessageAmmoStorageClick>()
        registerC2S<ClientMessageAmmoStorageInteract>()
        registerS2C(ServerMessageSyncConfig.Handler::class.java, ServerMessageSyncConfig::class.java)
        registerS2C(ServerMessageSyncGunPack.Handler::class.java, ServerMessageSyncGunPack::class.java)
        registerC2S<ClientMessageInstallVirtualAttachment>()
        registerS2C(ServerMessageGunFirePost.Handler::class.java, ServerMessageGunFirePost::class.java)
        registerS2C(ServerMessageGunFinishReload.Handler::class.java, ServerMessageGunFinishReload::class.java)
        registerS2C(ServerMessageSyncAimingProgress.Handler::class.java, ServerMessageSyncAimingProgress::class.java)
        registerC2S<ClientMessageSetSlotAdapter>()
        registerC2S<ClientMessageSetAttachmentVariant>()
        registerS2C(ServerMessageSwapItem.Handler::class.java, ServerMessageSwapItem::class.java)
        registerC2S<ClientMessageClearJam>()
        registerC2S<ClientMessageTiltGun>()
        registerC2S<ClientMessageShareGunSound>()
        registerS2C(ServerMessageSharedGunSound.Handler::class.java, ServerMessageSharedGunSound::class.java)
    }

    /**
     * 发送消息到指定玩家。
     */
    @JvmStatic
    public fun sendToPlayer(msg: IMessage, player: EntityPlayerMP) {
        CHANNEL.sendTo(msg, player)
    }

    /**
     * 그 엔티티를 실제로 보고(추적하고) 있는 플레이어에게 보낸다. 엔티티 자신은 제외(원작 sendToTrackingEntity와 같음).
     * 예전에는 반경 128칸 안의 모두에게 보내 쏜 사람 자신도 받았고(로컬 플레이어의 사격·재장전 이벤트가 두 번 발생),
     * 128칸 밖에서 보고 있는 플레이어는 받지 못했다.
     */
    @JvmStatic
    public fun sendToTrackingEntity(msg: IMessage, entity: Entity) {
        CHANNEL.sendToAllTracking(msg, entity)
    }

    /** 추적 중인 플레이어와, 엔티티가 플레이어라면 그 자신에게도 보낸다(원작 sendToTrackingEntityAndSelf) */
    @JvmStatic
    public fun sendToTrackingEntityAndSelf(msg: IMessage, entity: Entity) {
        CHANNEL.sendToAllTracking(msg, entity)
        if (entity is EntityPlayerMP) {
            CHANNEL.sendTo(msg, entity)
        }
    }

    /**
     * 发送消息到指定位置附近的所有客户端。
     */
    @JvmStatic
    public fun sendToAllAround(msg: IMessage, dimension: Int, x: Double, y: Double, z: Double, range: Double) {
        CHANNEL.sendToAllAround(msg, NetworkRegistry.TargetPoint(dimension, x, y, z, range))
    }

    /**
     * 发送消息到指定维度内的所有客户端。
     */
    @JvmStatic
    public fun sendToDimension(msg: IMessage, dimension: Int) {
        CHANNEL.sendToDimension(msg, dimension)
    }

    /**
     * 发送消息到服务端。
     */
    @JvmStatic
    public fun sendToServer(msg: IMessage) {
        CHANNEL.sendToServer(msg)
    }

    private inline fun <reified T> registerC2S() where T : IMessage, T : IMessageHandler<T, IMessage?> {
        CHANNEL.registerMessage(T::class.java, T::class.java, packetId++, Side.SERVER)
    }

    private fun <REQ : IMessage> registerS2C(
        handlerClass: Class<out IMessageHandler<REQ, IMessage?>>,
        messageClass: Class<REQ>,
    ) {
        CHANNEL.registerMessage(handlerClass, messageClass, packetId++, Side.CLIENT)
    }
}
