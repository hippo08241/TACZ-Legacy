package com.tacz.legacy.integration.jei

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.application.gunsmith.GunSmithScriptRecipes
import com.tacz.legacy.common.registry.LegacyCreativeTabs
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import mezz.jei.api.IGuiHelper
import mezz.jei.api.gui.IDrawable
import mezz.jei.api.gui.IRecipeLayout
import mezz.jei.api.ingredients.IIngredients
import mezz.jei.api.ingredients.VanillaTypes
import mezz.jei.api.recipe.IRecipeCategory
import mezz.jei.api.recipe.IRecipeWrapper
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.I18n
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation

/** 查询页上的一行说明文字；[x] 为 null 时居中 */
internal class QueryLabel(val x: Int?, val y: Int, val text: () -> String)

/**
 * 查询页的内容。被查询的物品作为产物，所以在 JEI 里查看它的配方就能看到（与上游相同）。
 * [query] 是只含 ID 的数据，枪包重载后用它判断哪些页面没有变化。
 */
internal class QueryWrapper(
    val query: Any,
    private val output: ItemStack,
    private val inputs: List<List<ItemStack>>,
    private val labels: List<QueryLabel>,
) : IRecipeWrapper {
    val inputCount: Int get() = inputs.size

    override fun getIngredients(ingredients: IIngredients) {
        ingredients.setInputLists(VanillaTypes.ITEM, inputs)
        ingredients.setOutput(VanillaTypes.ITEM, output)
    }

    override fun drawInfo(minecraft: Minecraft, recipeWidth: Int, recipeHeight: Int, mouseX: Int, mouseY: Int) {
        val font = minecraft.fontRenderer
        labels.forEach { label ->
            val text = label.text()
            font.drawString(text, label.x ?: ((recipeWidth - font.getStringWidth(text)) / 2), label.y, TEXT_COLOR)
        }
    }

    private companion object {
        const val TEXT_COLOR: Int = 0x555555
    }
}

/** 四种查询页共用的分类：上方一格是被查询的物品，下面按 9 列排列结果。坐标与上游各 QueryCategory 相同 */
internal class QueryCategory(
    guiHelper: IGuiHelper,
    private val name: String,
    icon: ItemStack,
    private val layout: Layout,
    private val load: (JeiQueryData) -> List<QueryWrapper>,
) : IRecipeCategory<QueryWrapper> {
    /** 坐标是物品左上角 */
    class Layout(val width: Int, val height: Int, val outputX: Int, val outputY: Int, val inputX: Int, val inputY: Int)

    private val background: IDrawable = guiHelper.createBlankDrawable(layout.width, layout.height)
    private val slot: IDrawable = guiHelper.slotDrawable
    private val icon: IDrawable = guiHelper.createDrawableIngredient(icon)

    fun wrappers(data: JeiQueryData): List<QueryWrapper> = load(data)

    override fun getUid(): String = "${TACZLegacy.MOD_ID}.$name"

    override fun getTitle(): String = I18n.format("jei.tacz.$name.title")

    override fun getModName(): String = TACZLegacy.MOD_NAME

    override fun getBackground(): IDrawable = background

    override fun getIcon(): IDrawable = icon

    override fun setRecipe(recipeLayout: IRecipeLayout, wrapper: QueryWrapper, ingredients: IIngredients) {
        val stacks = recipeLayout.itemStacks
        // JEI 1.12 的坐标是槽位背景的左上角，物品在其内 1 像素
        stacks.init(0, false, layout.outputX - 1, layout.outputY - 1)
        repeat(wrapper.inputCount) { index ->
            stacks.init(index + 1, true, layout.inputX - 1 + index % COLUMNS * SLOT_SIZE, layout.inputY - 1 + index / COLUMNS * SLOT_SIZE)
        }
        repeat(wrapper.inputCount + 1) { index -> stacks.setBackground(index, slot) }
        stacks.set(ingredients)
    }

    internal companion object {
        private const val COLUMNS: Int = 9
        private const val SLOT_SIZE: Int = 18
        private const val PAGE_LABEL_Y: Int = 145
        private val PAGED_LAYOUT = Layout(162, 156, 73, 1, 1, 35)

        fun createAll(guiHelper: IGuiHelper): List<QueryCategory> {
            val gunIcon = LegacyCreativeTabs.GUN_RIFLE.icon
            // 上游的分类页签按 UID 排列，查询页排在制作台前面
            return listOf(
                QueryCategory(guiHelper, "ammo_query", LegacyCreativeTabs.AMMO.icon, PAGED_LAYOUT) { data -> data.ammoQueries.map(::ammoQuery) },
                QueryCategory(guiHelper, "attachment_query", LegacyCreativeTabs.ATTACHMENT_SCOPE.icon, Layout(160, 145, 72, 0, 0, 20)) { data ->
                    data.attachmentQueries.map(::attachmentQuery)
                },
                QueryCategory(guiHelper, "gun_ammo_query", gunIcon, Layout(162, 58, 73, 1, 73, 39)) { data -> data.gunAmmoQueries.map(::gunAmmoQuery) },
                QueryCategory(guiHelper, "gun_attachment_query", gunIcon, PAGED_LAYOUT) { data -> data.gunAttachmentQueries.map(::gunAttachmentQuery) },
            )
        }

        private fun attachmentQuery(query: JeiQueryData.AttachmentQuery): QueryWrapper {
            val shown = query.guns.map { listOf(gunStack(it)) }
            if (query.extraGuns.isEmpty()) {
                return QueryWrapper(query, attachmentStack(query.attachment), shown, emptyList())
            }
            return QueryWrapper(
                query,
                attachmentStack(query.attachment),
                shown + listOf(query.extraGuns.map(::gunStack)),
                listOf(QueryLabel(128, 134) { I18n.format("jei.tacz.attachment_query.more") }),
            )
        }

        private fun gunAttachmentQuery(query: JeiQueryData.GunAttachmentQuery): QueryWrapper = QueryWrapper(
            query,
            gunStack(query.gun),
            query.attachments.map { listOf(attachmentStack(it)) },
            listOfNotNull(
                QueryLabel(null, 22) { I18n.format("jei.tacz.gun_attachment_query.group", typeName(query.type), query.page.total) },
                pageLabel("gun_attachment_query", query.page),
            ),
        )

        private fun gunAmmoQuery(query: JeiQueryData.GunAmmoQuery): QueryWrapper = QueryWrapper(
            query,
            gunStack(query.gun),
            listOf(listOf(ammoStack(query.ammo))),
            listOf(QueryLabel(null, 24) { I18n.format("jei.tacz.gun_ammo_query.ammo") }),
        )

        private fun ammoQuery(query: JeiQueryData.AmmoQuery): QueryWrapper = QueryWrapper(
            query,
            ammoStack(query.ammo),
            query.guns.map { listOf(gunStack(it)) },
            listOfNotNull(
                QueryLabel(null, 22) { I18n.format("jei.tacz.ammo_query.guns", query.page.total) },
                pageLabel("ammo_query", query.page),
            ),
        )

        private fun pageLabel(name: String, page: JeiQueryData.QueryPage): QueryLabel? =
            QueryLabel(null, PAGE_LABEL_Y) { I18n.format("jei.tacz.$name.page", page.number, page.count) }.takeIf { page.count > 1 }

        /** 类型名称由枪包的语言文件提供 */
        private fun typeName(type: AttachmentType): String {
            val key = "tacz.type.${type.serializedName}.name"
            return TACZGunPackPresentation.translatedOrRaw(TACZGunPackRuntimeRegistry.getSnapshot(), key) ?: key
        }

        private fun gunStack(id: ResourceLocation): ItemStack = GunSmithScriptRecipes.createGun(id.toString(), 1)

        private fun attachmentStack(id: ResourceLocation): ItemStack = GunSmithScriptRecipes.createAttachment(id.toString(), 1)

        private fun ammoStack(id: ResourceLocation): ItemStack = GunSmithScriptRecipes.createAmmo(id.toString(), 1)
    }
}
