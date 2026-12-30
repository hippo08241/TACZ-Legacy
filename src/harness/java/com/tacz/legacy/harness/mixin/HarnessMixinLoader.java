package com.tacz.legacy.harness.mixin;

import zone.rong.mixinbooter.ILateMixinLoader;

import java.util.Collections;
import java.util.List;

/** 只有打开测试时才往本体里插入观察点 */
public class HarnessMixinLoader implements ILateMixinLoader {
    @Override
    public List<String> getMixinConfigs() {
        return Boolean.getBoolean("tacz.focusedSmoke") ? Collections.singletonList("mixins.tacz_harness.json") : Collections.emptyList();
    }
}
