package com.tacz.legacy.mixin.minecraft;

import com.tacz.legacy.api.item.IAmmoBox;
import com.tacz.legacy.common.item.AmmoBoxInventoryInteractions;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(Container.class)
public abstract class ContainerMixin {
    @Shadow
    @Final
    private Set<Slot> dragSlots;

    @Shadow
    private int dragMode;

    @Shadow
    private int dragEvent;

    @Shadow
    protected abstract void resetDrag();

    @Shadow
    public abstract ItemStack slotClick(int slotId, int dragType, ClickType clickTypeIn, EntityPlayer player);

    @Inject(method = "slotClick", at = @At("HEAD"), cancellable = true)
    private void tacz$handleAmmoBoxSlotClick(
            int slotId,
            int dragType,
            ClickType clickType,
            EntityPlayer player,
            CallbackInfoReturnable<ItemStack> cir
    ) {
        if (clickType == ClickType.QUICK_CRAFT && tacz$isSingleSlotDrag(dragType, player)) {
            int slot = dragSlots.iterator().next().slotNumber;
            int button = dragMode;
            resetDrag();
            cir.setReturnValue(slotClick(slot, button, ClickType.PICKUP, player));
        } else if (AmmoBoxInventoryInteractions.tryHandleSlotClick((Container) (Object) this, slotId, dragType, clickType, player)) {
            cir.setReturnValue(player.inventory.getItemStack());
        }
    }

    /** 1.20 把只经过一格的拖动当作普通点击；1.12 会直接把弹药盒放进去，右键时手稍微一抖就取不出弹药 */
    @Unique
    private boolean tacz$isSingleSlotDrag(int dragType, EntityPlayer player) {
        return Container.getDragEvent(dragType) == 2 && dragEvent == 1 && dragSlots.size() == 1
                && player.inventory.getItemStack().getItem() instanceof IAmmoBox;
    }
}
