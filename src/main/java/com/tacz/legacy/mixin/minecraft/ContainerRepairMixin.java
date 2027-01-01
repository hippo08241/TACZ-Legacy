package com.tacz.legacy.mixin.minecraft;

import com.tacz.legacy.addon.durability.DurabilityEvents;
import net.minecraft.inventory.ContainerRepair;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 附加内容“耐久”：所有的枪是同一个物品，原版会把两把不同的枪合并成一把。
 * AnvilUpdateEvent 取消之后会留下上一次的产物，所以在这里拦截。
 */
@Mixin(ContainerRepair.class)
public abstract class ContainerRepairMixin {
    @Shadow
    @Final
    private IInventory outputSlot;

    @Shadow
    @Final
    private IInventory inputSlots;

    @Shadow
    public int maximumCost;

    @Inject(method = "updateRepairOutput", at = @At("HEAD"), cancellable = true)
    private void tacz$keepDifferentGunsApart(CallbackInfo ci) {
        if (DurabilityEvents.isMismatched(inputSlots.getStackInSlot(0), inputSlots.getStackInSlot(1))) {
            outputSlot.setInventorySlotContents(0, ItemStack.EMPTY);
            maximumCost = 0;
            ci.cancel();
        }
    }
}
