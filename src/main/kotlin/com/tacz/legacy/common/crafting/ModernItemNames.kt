package com.tacz.legacy.common.crafting

import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries

/**
 * 1.13 起原版把“物品 + 元数据”拆成了独立的物品名（lime_dye、red_wool、charcoal……），枪包用的是新名字。
 * 这里只收录 1.12 里本来就有、只是名字或元数据不同的物品；1.12 没有的物品见 ModernMaterials。
 */
internal object ModernItemNames {
    /** 顺序就是方块类物品的元数据；染料和旗帜的元数据是反过来的（15 - 序号） */
    private val COLORS = listOf(
        "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
        "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black",
    )
    private val WOODS = listOf("oak", "spruce", "birch", "jungle", "acacia", "dark_oak")

    /** 新名字 → 旧名字与元数据 */
    private val RENAMED: Map<String, Pair<String, Int>> = HashMap<String, Pair<String, Int>>().apply {
        /** names 依次对应元数据 0、1、2…… */
        fun variants(old: String, vararg names: String) = names.forEachIndexed { meta, name -> put(name, old to meta) }

        COLORS.forEachIndexed { index, color ->
            for (kind in listOf("wool", "carpet", "concrete", "concrete_powder", "stained_glass", "stained_glass_pane", "bed")) {
                put("${color}_$kind", kind to index)
            }
            put("${color}_terracotta", "stained_hardened_clay" to index)
            put("${color}_dye", "dye" to 15 - index)
            put("${color}_banner", "banner" to 15 - index)
        }
        put("light_gray_shulker_box", "silver_shulker_box" to 0)
        put("light_gray_glazed_terracotta", "silver_glazed_terracotta" to 0)
        put("ink_sac", "dye" to 0)
        put("cocoa_beans", "dye" to 3)
        put("lapis_lazuli", "dye" to 4)
        put("bone_meal", "dye" to 15)

        WOODS.forEachIndexed { index, wood ->
            put("${wood}_planks", "planks" to index)
            put("${wood}_sapling", "sapling" to index)
            put("${wood}_slab", "wooden_slab" to index)
            val (suffix, meta) = if (index < 4) "" to index else "2" to index - 4
            put("${wood}_log", "log$suffix" to meta)
            put("${wood}_leaves", "leaves$suffix" to meta)
        }
        put("oak_trapdoor", "trapdoor" to 0)
        put("oak_button", "wooden_button" to 0)
        put("oak_pressure_plate", "wooden_pressure_plate" to 0)
        put("oak_sign", "sign" to 0)
        put("oak_fence", "fence" to 0)
        put("oak_fence_gate", "fence_gate" to 0)
        put("oak_door", "wooden_door" to 0)
        put("oak_boat", "boat" to 0)

        variants("stone", "stone", "granite", "polished_granite", "diorite", "polished_diorite", "andesite", "polished_andesite")
        variants("dirt", "dirt", "coarse_dirt", "podzol")
        variants("sand", "sand", "red_sand")
        variants("sponge", "sponge", "wet_sponge")
        variants("sandstone", "sandstone", "chiseled_sandstone", "cut_sandstone")
        variants("red_sandstone", "red_sandstone", "chiseled_red_sandstone", "cut_red_sandstone")
        variants("stonebrick", "stone_bricks", "mossy_stone_bricks", "cracked_stone_bricks", "chiseled_stone_bricks")
        variants("cobblestone_wall", "cobblestone_wall", "mossy_cobblestone_wall")
        variants("quartz_block", "quartz_block", "chiseled_quartz_block", "quartz_pillar")
        variants("prismarine", "prismarine", "prismarine_bricks", "dark_prismarine")
        variants("anvil", "anvil", "chipped_anvil", "damaged_anvil")
        variants(
            "stone_slab",
            "smooth_stone_slab", "sandstone_slab", "petrified_oak_slab", "cobblestone_slab", "brick_slab", "stone_brick_slab",
            "nether_brick_slab", "quartz_slab",
        )
        put("red_sandstone_slab", "stone_slab2" to 0)
        variants(
            "monster_egg",
            "infested_stone", "infested_cobblestone", "infested_stone_bricks", "infested_mossy_stone_bricks", "infested_cracked_stone_bricks",
            "infested_chiseled_stone_bricks",
        )
        put("grass", "tallgrass" to 1)
        put("fern", "tallgrass" to 2)
        put("dandelion", "yellow_flower" to 0)
        variants(
            "red_flower",
            "poppy", "blue_orchid", "allium", "azure_bluet", "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "oxeye_daisy",
        )
        variants("double_plant", "sunflower", "lilac", "tall_grass", "large_fern", "rose_bush", "peony")
        variants("coal", "coal", "charcoal")
        variants("golden_apple", "golden_apple", "enchanted_golden_apple")
        variants("fish", "cod", "salmon", "tropical_fish", "pufferfish")
        variants("cooked_fish", "cooked_cod", "cooked_salmon")
        variants("skull", "skeleton_skull", "wither_skeleton_skull", "zombie_head", "player_head", "creeper_head", "dragon_head")
        for (disc in listOf("13", "cat", "blocks", "chirp", "far", "mall", "mellohi", "stal", "strad", "ward", "11", "wait")) {
            put("music_disc_$disc", "record_$disc" to 0)
        }

        // 只改了名字的。有几个新名字在 1.12 指的是另一种物品（snow、melon、nether_brick……），所以先查这张表再查注册名
        mapOf(
            "grass_block" to "grass", "dirt_path" to "grass_path", "bricks" to "brick_block", "terracotta" to "hardened_clay",
            "cobblestone_stairs" to "stone_stairs", "end_stone_bricks" to "end_bricks", "nether_bricks" to "nether_brick", "nether_brick" to "netherbrick",
            "red_nether_bricks" to "red_nether_brick", "nether_quartz_ore" to "quartz_ore", "magma_block" to "magma", "slime_block" to "slime",
            "note_block" to "noteblock", "powered_rail" to "golden_rail", "spawner" to "mob_spawner", "cobweb" to "web",
            "snow" to "snow_layer", "snow_block" to "snow", "lily_pad" to "waterlily", "dead_bush" to "deadbush", "sugar_cane" to "reeds",
            "melon" to "melon_block", "melon_slice" to "melon", "glistering_melon_slice" to "speckled_melon",
            "carved_pumpkin" to "pumpkin", "jack_o_lantern" to "lit_pumpkin", "popped_chorus_fruit" to "chorus_fruit_popped",
            "firework_rocket" to "fireworks", "firework_star" to "firework_charge",
        ).forEach { (name, old) -> put(name, old to 0) }
    }

    /** 旧名字与元数据 → 新名字 */
    private val MODERN: Map<Pair<String, Int>, List<String>> by lazy {
        RENAMED.entries.groupBy({ it.value }, { it.key })
    }

    /** 1.12 的名字与元数据；名字没有变过的返回 null */
    internal fun legacy(id: ResourceLocation): Pair<String, Int>? = RENAMED[id.path].takeIf { id.namespace == "minecraft" }

    /** 1.12 的物品或方块在新版本里的名字 */
    internal fun modern(id: ResourceLocation, meta: Int): List<String> =
        if (id.namespace == "minecraft") MODERN[id.path to meta].orEmpty() else emptyList()

    /** 名字或元数据与 1.12 不同时返回对应的物品；名字没变（或 1.12 没有）时返回 null */
    internal fun renamed(id: ResourceLocation): ItemStack? {
        val (old, meta) = RENAMED[id.path].takeIf { id.namespace == "minecraft" } ?: return null
        if (meta == 0 && old == id.path) {
            return null
        }
        return ForgeRegistries.ITEMS.getValue(ResourceLocation("minecraft", old))?.let { ItemStack(it, 1, meta) }
    }

    internal fun names(): Set<String> = RENAMED.keys
}
