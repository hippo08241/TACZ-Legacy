package com.tacz.legacy.api.util;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants;

import javax.annotation.Nullable;

/**
 * Lua 脚本读写 NBT 的访问器（上游 api/util/LuaNbtAccessor）。
 * 状态机脚本只应读取：在客户端改写物品 NBT 会与服务端不一致。
 */
@SuppressWarnings("unused")
public final class LuaNbtAccessor {
    private final NBTTagCompound nbt;

    public LuaNbtAccessor(NBTTagCompound nbt) {
        this.nbt = nbt;
    }

    @Nullable
    public static LuaNbtAccessor from(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        return tag == null ? null : new LuaNbtAccessor(tag);
    }

    public static LuaNbtAccessor from(NBTTagCompound nbt) {
        return new LuaNbtAccessor(nbt);
    }

    public boolean contains(String key) {
        return nbt.hasKey(key);
    }

    public boolean contains(String key, int type) {
        return nbt.hasKey(key, type);
    }

    public LuaNbtAccessor newCompoundTag() {
        return new LuaNbtAccessor(new NBTTagCompound());
    }

    public int getInt(String key) {
        return nbt.getInteger(key);
    }

    public double getDouble(String key) {
        return nbt.getDouble(key);
    }

    public float getFloat(String key) {
        return nbt.getFloat(key);
    }

    public long getLong(String key) {
        return nbt.getLong(key);
    }

    public String getString(String key) {
        return nbt.getString(key);
    }

    public boolean getBoolean(String key) {
        return nbt.getBoolean(key);
    }

    /** 上游签名（多了一个 nbt 参数）的兼容版本 */
    public boolean getBoolean(NBTTagCompound other, String key) {
        return other.getBoolean(key);
    }

    @Nullable
    public LuaNbtAccessor getCompound(String key) {
        if (!nbt.hasKey(key, Constants.NBT.TAG_COMPOUND)) {
            return null;
        }
        return from(nbt.getCompoundTag(key));
    }

    public void putInt(String key, int value) {
        nbt.setInteger(key, value);
    }

    public void putDouble(String key, double value) {
        nbt.setDouble(key, value);
    }

    public void putFloat(String key, float value) {
        nbt.setFloat(key, value);
    }

    public void putLong(String key, long value) {
        nbt.setLong(key, value);
    }

    public void putString(String key, String value) {
        nbt.setString(key, value);
    }

    public void putBoolean(String key, boolean value) {
        nbt.setBoolean(key, value);
    }

    public void putCompound(String key, @Nullable LuaNbtAccessor value) {
        if (value != null) {
            nbt.setTag(key, value.nbt());
        }
    }

    public NBTTagCompound nbt() {
        return nbt;
    }
}
