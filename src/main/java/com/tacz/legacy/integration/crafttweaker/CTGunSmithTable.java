package com.tacz.legacy.integration.crafttweaker;

import com.tacz.legacy.common.application.gunsmith.GunSmithScriptRecipes;
import crafttweaker.CraftTweakerAPI;
import crafttweaker.IAction;
import crafttweaker.annotations.ModOnly;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IIngredient;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import net.minecraft.item.crafting.Ingredient;
import stanhebben.zenscript.annotations.Optional;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

import java.util.ArrayList;
import java.util.List;

/**
 * CraftTweaker 脚本接口：修改 TACZ 枪械工作台的配方。
 * <pre>
 * import mods.tacz.GunSmithTable;
 * // 添加：ID、结果、材料（数量写在材料上，例如 &lt;minecraft:iron_ingot&gt; * 4）、可选分类、可选工作台
 * GunSmithTable.addRecipe("mypack:gun/ak47_cheap", GunSmithTable.gun("tacz:ak47"), [&lt;minecraft:iron_ingot&gt; * 4, &lt;ore:plankWood&gt;]);
 * GunSmithTable.addRecipe("mypack:ammo/9mm_bulk", GunSmithTable.ammo("tacz:9mm", 60), [&lt;minecraft:gunpowder&gt; * 2], "tacz:ammo", "tacz:ammo_workbench");
 * // 移除
 * GunSmithTable.removeRecipe("tacz:gun/aa12");
 * GunSmithTable.removeByOutput(GunSmithTable.gun("tacz:m4a1"));
 * GunSmithTable.removeAll();
 * </pre>
 * 移除按结果匹配时比较物品与 NBT（枪械、弹药、配件的 ID 都在 NBT 里）。
 */
@ZenRegister
@ModOnly("tacz")
@ZenClass("mods.tacz.GunSmithTable")
public final class CTGunSmithTable {
    private CTGunSmithTable() {
    }

    @ZenMethod
    public static void addRecipe(String id, IItemStack output, IIngredient[] inputs, @Optional String group, @Optional String blockId) {
        if (output == null || inputs == null || inputs.length == 0) {
            CraftTweakerAPI.logError("[TACZ] GunSmithTable.addRecipe(" + id + "): output and at least one input are required");
            return;
        }
        List<Ingredient> ingredients = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (IIngredient input : inputs) {
            if (input == null) {
                CraftTweakerAPI.logError("[TACZ] GunSmithTable.addRecipe(" + id + "): null input");
                return;
            }
            ingredients.add(CraftTweakerMC.getIngredient(input));
            counts.add(Math.max(1, input.getAmount()));
        }
        CraftTweakerAPI.apply(new Action("Adding gun smith recipe " + id,
                () -> GunSmithScriptRecipes.addRecipe(id, CraftTweakerMC.getItemStack(output), ingredients, counts, group, blockId)));
    }

    @ZenMethod
    public static void removeRecipe(String id) {
        CraftTweakerAPI.apply(new Action("Removing gun smith recipe " + id, () -> GunSmithScriptRecipes.removeRecipe(id)));
    }

    @ZenMethod
    public static void removeByOutput(IIngredient output) {
        CraftTweakerAPI.apply(new Action("Removing gun smith recipes for " + output, () -> GunSmithScriptRecipes.removeByOutput(stack -> {
            IItemStack iStack = CraftTweakerMC.getIItemStack(stack);
            return iStack != null && output.matches(iStack);
        })));
    }

    @ZenMethod
    public static void removeAll() {
        CraftTweakerAPI.apply(new Action("Removing all gun pack gun smith recipes", GunSmithScriptRecipes::removeAll));
    }

    /** 枪械物品（第一个射击模式、空弹匣） */
    @ZenMethod
    public static IItemStack gun(String id) {
        return CraftTweakerMC.getIItemStack(GunSmithScriptRecipes.createGun(id, 1));
    }

    @ZenMethod
    public static IItemStack ammo(String id, @Optional(valueLong = 1) int count) {
        return CraftTweakerMC.getIItemStack(GunSmithScriptRecipes.createAmmo(id, count));
    }

    @ZenMethod
    public static IItemStack attachment(String id) {
        return CraftTweakerMC.getIItemStack(GunSmithScriptRecipes.createAttachment(id, 1));
    }

    private static final class Action implements IAction {
        private final String description;
        private final Runnable body;

        private Action(String description, Runnable body) {
            this.description = description;
            this.body = body;
        }

        @Override
        public void apply() {
            body.run();
        }

        @Override
        public String describe() {
            return description;
        }
    }
}
