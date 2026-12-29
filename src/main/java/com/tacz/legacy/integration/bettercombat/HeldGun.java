package com.tacz.legacy.integration.bettercombat;

import com.tacz.legacy.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;

/** 近战类模组接管鼠标和准星之前的判断：主手持枪时左右键属于开火和瞄准，准星由枪械绘制。 */
public final class HeldGun {
    private HeldGun() {
    }

    public static boolean isInMainHand() {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player != null && player.getHeldItemMainhand().getItem() instanceof IGun;
    }
}
