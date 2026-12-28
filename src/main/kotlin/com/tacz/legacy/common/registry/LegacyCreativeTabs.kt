package com.tacz.legacy.common.registry

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.LegacyBlockItem
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.SnapshotScopedCache
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.creativetab.CreativeTabs
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.util.NonNullList
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.util.Locale

/** 创造模式标签页：顺序、标题、图标与内容排列和上游 ModCreativeTabs 相同。 */
internal object LegacyCreativeTabs {
    internal val OTHER: CreativeTabs = object : ModTab("tacz.other", "itemGroup.tab.tacz.other") {
        override fun createIcon(): ItemStack = ItemStack(LegacyItems.GUN_SMITH_TABLE)

        @SideOnly(Side.CLIENT)
        override fun displayAllRelevantItems(items: NonNullList<ItemStack>) {
            val own = NonNullList.create<ItemStack>()
            super.displayAllRelevantItems(own)
            items += otherTabOrder(own)
        }
    }

    internal val AMMO: CreativeTabs = object : ModTab("tacz.ammo", "itemGroup.tab.tacz.ammo") {
        override fun createIcon(): ItemStack {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val ammoId = DefaultAssets.DEFAULT_AMMO_ID.takeIf(snapshot.ammos::containsKey)
                ?: TACZGunPackPresentation.sortedAmmos(snapshot).firstOrNull()?.key
            return ItemStack(LegacyItems.AMMO).apply { ammoId?.let { LegacyItems.AMMO.setAmmoId(this, it) } }
        }
    }

    internal val ATTACHMENT_SCOPE: CreativeTabs = AttachmentTab(AttachmentType.SCOPE, "scope_acog_ta31")
    internal val ATTACHMENT_MUZZLE: CreativeTabs = AttachmentTab(AttachmentType.MUZZLE, "muzzle_compensator_trident")
    internal val ATTACHMENT_STOCK: CreativeTabs = AttachmentTab(AttachmentType.STOCK, "stock_militech_b5")
    internal val ATTACHMENT_GRIP: CreativeTabs = AttachmentTab(AttachmentType.GRIP, "grip_magpul_afg_2")
    internal val ATTACHMENT_EXTENDED_MAG: CreativeTabs = AttachmentTab(AttachmentType.EXTENDED_MAG, "extended_mag_3")
    internal val ATTACHMENT_LASER: CreativeTabs = AttachmentTab(AttachmentType.LASER, "laser_compact")

    internal val GUN_PISTOL: CreativeTabs = GunTab("pistol", "glock_17")
    internal val GUN_SNIPER: CreativeTabs = GunTab("sniper", "ai_awp")
    internal val GUN_DMR: CreativeTabs = GunTab("dmr", "mk14")
    internal val GUN_RIFLE: CreativeTabs = GunTab("rifle", "ak47")
    internal val GUN_SHOTGUN: CreativeTabs = GunTab("shotgun", "db_short")
    internal val GUN_SMG: CreativeTabs = GunTab("smg", "hk_mp5a5")
    internal val GUN_RPG: CreativeTabs = GunTab("rpg", "rpg7")
    internal val GUN_MG: CreativeTabs = GunTab("mg", "m249")

    internal val DECORATION: CreativeTabs = OTHER

    internal val gunCategoryTabs: Array<CreativeTabs> =
        arrayOf(GUN_PISTOL, GUN_SNIPER, GUN_DMR, GUN_RIFLE, GUN_SHOTGUN, GUN_SMG, GUN_RPG, GUN_MG)

    internal val attachmentCategoryTabs: Array<CreativeTabs> =
        arrayOf(ATTACHMENT_SCOPE, ATTACHMENT_MUZZLE, ATTACHMENT_STOCK, ATTACHMENT_GRIP, ATTACHMENT_EXTENDED_MAG, ATTACHMENT_LASER)

    /** 是否本模组的标签页 */
    internal fun isOwnTab(tab: CreativeTabs): Boolean = tab is ModTab

    internal fun gunTypeForTab(tab: CreativeTabs): String? = (tab as? GunTab)?.type

    internal fun attachmentTypeForTab(tab: CreativeTabs): AttachmentType? = (tab as? AttachmentTab)?.type

    /** 物品所在的标签页；枪械与配件按自身类型决定 */
    internal fun tabOf(stack: ItemStack): CreativeTabs? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return when (val item = stack.item) {
            is IGun -> {
                val type = snapshot.guns[item.getGunId(stack)]?.index?.type?.trim()?.lowercase(Locale.ROOT)
                gunCategoryTabs.firstOrNull { gunTypeForTab(it) == type }
            }
            is IAttachment -> attachmentCategoryTabs.firstOrNull { attachmentTypeForTab(it) == item.getType(stack) }
            else -> item.creativeTab
        }
    }

    /** 上游“其他”标签页的排列：工作台 → 靶子 → 雕像 → 挂板 → 储存箱 → 展示柜 → 靶车 → 弹药盒；别的模组加进来的排在最后 */
    internal fun otherTabOrder(stacks: List<ItemStack>): List<ItemStack> {
        val items: List<Item> = with(LegacyItems) {
            listOf(
                TARGET, STATUE, GUN_PEGBOARD, GLOW_GUN_PEGBOARD, AMMO_STORAGE, AMMO_STORAGE_GOLD, AMMO_STORAGE_DIAMOND,
                GUN_DISPLAY_CASE, TARGET_MINECART, AMMO_BOX,
            )
        }
        val blockIds = TACZGunPackPresentation.sortedBlocks(TACZGunPackRuntimeRegistry.getSnapshot()).map { it.id }
        return stacks.sortedBy { stack ->
            val item = stack.item
            val block = if (item is LegacyBlockItem) blockIds.indexOf(item.getBlockId(stack)) else -1
            when {
                block >= 0 -> block
                item in items -> blockIds.size + items.indexOf(item)
                else -> Int.MAX_VALUE
            }
        }
    }

    private abstract class ModTab(label: String, private val titleKey: String) : CreativeTabs(label) {
        private val iconCache = SnapshotScopedCache<String, ItemStack>()

        /** 图标取自枪包数据：同一份数据内只生成一次 */
        @SideOnly(Side.CLIENT)
        override fun getIcon(): ItemStack = iconCache.get(TACZGunPackRuntimeRegistry.getSnapshot(), "icon", ::createIcon)

        /** 上游的标题是 tacz.type.<类型>.name，由枪包语言文件提供；界面会再翻译一次，已翻译好的文字原样显示 */
        @SideOnly(Side.CLIENT)
        override fun getTranslationKey(): String =
            TACZGunPackPresentation.translatedOrRaw(TACZGunPackRuntimeRegistry.getSnapshot(), titleKey) ?: titleKey
    }

    private class GunTab(val type: String, private val iconPath: String) : ModTab("tacz.guns.$type", "tacz.type.$type.name") {
        override fun createIcon(): ItemStack {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val gunId = modId(iconPath).takeIf(snapshot.guns::containsKey)
                ?: TACZGunPackPresentation.sortedGuns(snapshot).firstOrNull { it.index.type.equals(type, ignoreCase = true) }?.id
            return ItemStack(LegacyItems.MODERN_KINETIC_GUN).apply { gunId?.let { LegacyItems.MODERN_KINETIC_GUN.setGunId(this, it) } }
        }
    }

    private class AttachmentTab(val type: AttachmentType, private val iconPath: String) :
        ModTab("tacz.attachments.${type.serializedName}", "tacz.type.${type.serializedName}.name") {
        override fun createIcon(): ItemStack {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val attachmentId = modId(iconPath).takeIf(snapshot.attachments::containsKey)
                ?: TACZGunPackPresentation.sortedAttachments(snapshot)
                    .firstOrNull { AttachmentType.fromSerializedName(it.index.type) == type }?.id
            return ItemStack(LegacyItems.ATTACHMENT).apply { attachmentId?.let { LegacyItems.ATTACHMENT.setAttachmentId(this, it) } }
        }
    }

    private fun modId(path: String): ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, path)
}
