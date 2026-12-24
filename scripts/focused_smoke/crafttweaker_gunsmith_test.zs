// FocusedSmoke：CraftTweaker 枪械工作台配方接口测试（FOCUSED_SMOKE_WITH_CRAFTTWEAKER=true 时复制到 run/scripts）
import mods.tacz.GunSmithTable;

GunSmithTable.removeRecipe("tacz:gun/aa12");
GunSmithTable.removeByOutput(GunSmithTable.gun("tacz:ak47"));
GunSmithTable.addRecipe("tacz_test:gun/cheap_m4a1", GunSmithTable.gun("tacz:m4a1"), [<minecraft:iron_ingot> * 2, <ore:stickWood>]);
GunSmithTable.addRecipe("tacz_test:ammo/bulk_9mm", GunSmithTable.ammo("tacz:9mm", 60), [<minecraft:gunpowder> * 3], "tacz:ammo", "tacz:ammo_workbench");
