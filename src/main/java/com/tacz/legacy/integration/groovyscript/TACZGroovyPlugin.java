package com.tacz.legacy.integration.groovyscript;

import com.cleanroommc.groovyscript.api.GroovyPlugin;
import com.cleanroommc.groovyscript.compat.mods.GroovyContainer;
import com.cleanroommc.groovyscript.compat.mods.GroovyPropertyContainer;
import com.tacz.legacy.TACZLegacy;
import org.jetbrains.annotations.NotNull;

/**
 * GroovyScript 兼容入口：GroovyScript 通过 ASM 扫描实现了 {@link GroovyPlugin} 的类自动注册。
 * 脚本里用 {@code mods.tacz.gun_smith_table}（或 {@code mods.tacz.gunSmithTable}）访问。
 */
public final class TACZGroovyPlugin implements GroovyPlugin {
    @Override
    public @NotNull String getModId() {
        return TACZLegacy.MOD_ID;
    }

    @Override
    public @NotNull String getContainerName() {
        return "TACZ";
    }

    @Override
    public GroovyPropertyContainer createGroovyPropertyContainer() {
        return new Container();
    }

    @Override
    public void onCompatLoaded(GroovyContainer<?> container) {
    }

    public static final class Container extends GroovyPropertyContainer {
        public final GunSmithTable gunSmithTable = new GunSmithTable();

        public Container() {
            addProperty(gunSmithTable);
        }
    }
}
