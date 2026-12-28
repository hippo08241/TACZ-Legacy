package com.tacz.legacy.client.model.papi;

import com.tacz.legacy.client.model.functional.RangefinderManager;
import net.minecraft.item.ItemStack;

import java.util.function.Function;

/** 测距仪文字（上游 RangefinderPapi）。 */
public class RangefinderPapi implements Function<ItemStack, String> {
    public static final String NAME = "rangefinder";

    @Override
    public String apply(ItemStack stack) {
        return RangefinderManager.getText(stack);
    }
}
