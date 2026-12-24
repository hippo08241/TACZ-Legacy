package com.tacz.legacy.integration.groovyscript;

import com.cleanroommc.groovyscript.api.GroovyLog;
import com.cleanroommc.groovyscript.api.IIngredient;
import com.cleanroommc.groovyscript.registry.VirtualizedRegistry;
import com.tacz.legacy.common.application.gunsmith.GunSmithScriptRecipes;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * GroovyScript：修改 TACZ 枪械工作台的配方。
 * <pre>
 * def table = mods.tacz.gun_smith_table
 * table.addRecipe('mypack:gun/cheap_m4a1', table.gun('tacz:m4a1'), [item('minecraft:iron_ingot') * 4, ore('plankWood')])
 * table.addRecipe('mypack:ammo/bulk_9mm', table.ammo('tacz:9mm', 60), [item('minecraft:gunpowder') * 2], 'tacz:ammo', 'tacz:ammo_workbench')
 * table.removeRecipe('tacz:gun/aa12')
 * table.removeByOutput(table.gun('tacz:ak47'))
 * table.removeAll()
 * </pre>
 * 支持 /gs reload：重载前清空之前脚本的修改。
 */
public final class GunSmithTable extends VirtualizedRegistry<Object> {
    @Override
    public void onReload() {
        GunSmithScriptRecipes.reset();
    }

    public void addRecipe(String id, ItemStack output, Collection<IIngredient> inputs) {
        addRecipe(id, output, inputs, null, null);
    }

    public void addRecipe(String id, ItemStack output, Collection<IIngredient> inputs, String group) {
        addRecipe(id, output, inputs, group, null);
    }

    public void addRecipe(String id, ItemStack output, Collection<IIngredient> inputs, String group, String blockId) {
        if (output == null || output.isEmpty() || inputs == null || inputs.isEmpty()) {
            GroovyLog.get().error("[TACZ] gun_smith_table.addRecipe({}): output and at least one input are required", id);
            return;
        }
        List<Ingredient> ingredients = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (IIngredient input : inputs) {
            if (input == null || input.isEmpty()) {
                GroovyLog.get().error("[TACZ] gun_smith_table.addRecipe({}): empty input", id);
                return;
            }
            ingredients.add(input.toMcIngredient());
            counts.add(Math.max(1, input.getAmount()));
        }
        GunSmithScriptRecipes.addRecipe(id, output, ingredients, counts, group, blockId);
    }

    public void removeRecipe(String id) {
        GunSmithScriptRecipes.removeRecipe(id);
    }

    public void removeByOutput(IIngredient output) {
        GunSmithScriptRecipes.removeByOutput(output::test);
    }

    /**
     * 按物品移除：除了物品本身，还要求结果包含给定物品的 NBT（TACZ 的枪械/弹药/配件都是同一个物品，靠 NBT 里的 ID 区分；
     * GroovyScript 的 ItemStack 匹配默认忽略 NBT，会把所有枪械都移除）。
     */
    public void removeByOutput(ItemStack output) {
        GunSmithScriptRecipes.removeByOutput(stack -> stack.getItem() == output.getItem()
                && (!output.getHasSubtypes() || stack.getMetadata() == output.getMetadata())
                && (output.getTagCompound() == null || NBTUtil.areNBTEquals(output.getTagCompound(), stack.getTagCompound(), true)));
    }

    public void removeAll() {
        GunSmithScriptRecipes.removeAll();
    }

    /** 枪械物品（第一个射击模式、空弹匣） */
    public ItemStack gun(String id) {
        return GunSmithScriptRecipes.createGun(id, 1);
    }

    public ItemStack ammo(String id) {
        return GunSmithScriptRecipes.createAmmo(id, 1);
    }

    public ItemStack ammo(String id, int count) {
        return GunSmithScriptRecipes.createAmmo(id, count);
    }

    public ItemStack attachment(String id) {
        return GunSmithScriptRecipes.createAttachment(id, 1);
    }
}
