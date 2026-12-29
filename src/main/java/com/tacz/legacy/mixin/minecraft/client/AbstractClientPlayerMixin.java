package com.tacz.legacy.mixin.minecraft.client;

import com.tacz.legacy.client.animation.third.player.AnimatedPlayer;
import com.tacz.legacy.client.animation.third.player.PlayerAnimations;
import net.minecraft.client.entity.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** 第三人称动作的状态（PlayerAnimator 的 PlayerEntityMixin） */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin implements AnimatedPlayer {
    @Unique
    private PlayerAnimations tacz$animations;

    @Override
    public PlayerAnimations tacz$getAnimations() {
        if (tacz$animations == null) {
            tacz$animations = new PlayerAnimations((AbstractClientPlayer) (Object) this);
        }
        return tacz$animations;
    }
}
