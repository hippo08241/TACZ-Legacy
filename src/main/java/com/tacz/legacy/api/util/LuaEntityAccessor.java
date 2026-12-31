package com.tacz.legacy.api.util;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;

/** Lua 脚本对射手的简单操作：发消息、读取生命值、造成伤害（上游 api/util/LuaEntityAccessor）。 */
@SuppressWarnings("unused")
public final class LuaEntityAccessor {
    private final EntityLivingBase entity;

    public LuaEntityAccessor(EntityLivingBase entity) {
        this.entity = entity;
    }

    public void sendSystemMessage(ITextComponent message) {
        entity.sendMessage(message);
    }

    /** 显示在快捷栏上方，只对玩家有效 */
    public void sendActionBar(ITextComponent message) {
        if (entity instanceof EntityPlayer) {
            ((EntityPlayer) entity).sendStatusMessage(message, true);
        }
    }

    public float getHealth() {
        return entity.getHealth();
    }

    public boolean hurt(float amount) {
        return entity.attackEntityFrom(DamageSource.GENERIC, amount);
    }

    public ITextComponent literal(String text) {
        return new TextComponentString(text);
    }

    public ITextComponent translatable(String key) {
        return new TextComponentTranslation(key);
    }

    public ITextComponent translatable(String key, ITextComponent... components) {
        return new TextComponentTranslation(key, (Object[]) components);
    }
}
