package com.tacz.legacy.mixin.compat;

import net.minecraftforge.fml.common.Loader;
import zone.rong.mixinbooter.ILateMixinLoader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只在对应模组存在时加载针对它的混入。确认过的版本见 docs/COMPATIBILITY.md */
public class LateMixinLoader implements ILateMixinLoader {
    /** modid → 混入配置 */
    private static final Map<String, String> CONFIGS = new LinkedHashMap<>();

    static {
        CONFIGS.put("mousetweaks", "mixins.tacz.mousetweaks.json");
        // Better Combat Rebirth
        CONFIGS.put("bettercombatmod", "mixins.tacz.bettercombatmod.json");
        // Immersive Combat
        CONFIGS.put("bettercombat", "mixins.tacz.immersivecombat.json");
    }

    @Override
    public List<String> getMixinConfigs() {
        List<String> configs = new ArrayList<>();
        CONFIGS.forEach((modId, config) -> {
            if (Loader.isModLoaded(modId)) {
                configs.add(config);
            }
        });
        return configs;
    }

    @Override
    public boolean shouldMixinConfigQueue(String mixinConfig) {
        return true;
    }
}
