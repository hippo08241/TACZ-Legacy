package com.tacz.legacy.mixin.minecraft;

import com.tacz.legacy.common.network.TACZNetworkHandler;
import com.tacz.legacy.common.network.message.event.ServerMessageSwapItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.client.CPacketPlayerDigging;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 上游 ServerPlayNetHandlerMixin：交换主副手后先同步背包，再通知客户端切枪 */
@Mixin(NetHandlerPlayServer.class)
public abstract class NetHandlerPlayServerMixin {
    @Shadow
    public EntityPlayerMP player;

    /** 第二次 setHeldItem 之后两只手都已换好 */
    @Inject(
            method = "processPlayerDigging",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/entity/player/EntityPlayerMP;setHeldItem(Lnet/minecraft/util/EnumHand;Lnet/minecraft/item/ItemStack;)V",
                    ordinal = 1,
                    shift = At.Shift.AFTER
            )
    )
    private void tacz$notifySwapHands(CPacketPlayerDigging packet, CallbackInfo ci) {
        player.inventoryContainer.detectAndSendChanges();
        TACZNetworkHandler.INSTANCE.sendToPlayer(new ServerMessageSwapItem(), player);
    }
}
