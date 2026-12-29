package com.tacz.legacy.integration.jei

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.application.gunsmith.GunSmithScriptRecipes
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.util.ResourceLocation
import java.util.EnumMap

/**
 * 枪械、配件、弹药之间的对应关系（上游 compat/jei/entry 的 AttachmentQueryData、GunAmmoQueryEntry、AmmoQueryEntry）。
 *
 * 这里只处理 ID 与排序，不接触 JEI 与物品堆叠，方便测试；[JeiQueryData.load] 从枪包数据收集输入。
 */
internal data class JeiQueryData(
    val attachmentQueries: List<AttachmentQuery>,
    val gunAttachmentQueries: List<GunAttachmentQuery>,
    val gunAmmoQueries: List<GunAmmoQuery>,
    val ammoQueries: List<AmmoQuery>,
) {
    /** 一个配件能装在某一类枪械中的哪些枪上；[extraGuns] 是一页放不下、在最后一格轮流显示的枪 */
    data class AttachmentQuery(val attachment: ResourceLocation, val guns: List<ResourceLocation>, val extraGuns: List<ResourceLocation>)

    /** 一把枪能装的某一类配件（分页） */
    data class GunAttachmentQuery(val gun: ResourceLocation, val type: AttachmentType, val attachments: List<ResourceLocation>, val page: QueryPage)

    /** 一把枪使用的弹药 */
    data class GunAmmoQuery(val gun: ResourceLocation, val ammo: ResourceLocation)

    /** 使用某种弹药的枪（分页） */
    data class AmmoQuery(val ammo: ResourceLocation, val guns: List<ResourceLocation>, val page: QueryPage)

    /** [total] 是全部页加起来的数量 */
    data class QueryPage(val total: Int, val number: Int, val count: Int)

    data class Gun(val id: ResourceLocation, val type: String, val sort: Int, val ammo: ResourceLocation?)

    data class Attachment(val id: ResourceLocation, val type: AttachmentType, val sort: Int)

    data class Ammo(val id: ResourceLocation, val sort: Int)

    companion object {
        /** 配件页最多直接显示的枪械数量 */
        const val MAX_GUNS_SHOWN: Int = 60

        /** 其余页面每页的物品数量 */
        const val ITEMS_PER_PAGE: Int = 54

        /** 配件页按枪械类型分开，顺序与上游 GunTabType 相同 */
        private val GUN_TYPES: List<String> = listOf("pistol", "sniper", "rifle", "shotgun", "smg", "rpg", "mg", "dmr")

        fun load(snapshot: TACZRuntimeSnapshot): JeiQueryData {
            val gunStacks = snapshot.guns.keys.associateWith { GunSmithScriptRecipes.createGun(it.toString(), 1) }
                .filterValues { it.item is IGun }
            val attachmentStacks = snapshot.attachments.keys.associateWith { GunSmithScriptRecipes.createAttachment(it.toString(), 1) }
            return create(
                guns = snapshot.guns.values.filter { it.id in gunStacks }
                    .map { Gun(it.id, it.index.type, it.index.sort, it.data.ammoId?.takeIf(snapshot.ammos::containsKey)) },
                attachments = snapshot.attachments.values.filterNot { it.index.hidden }
                    .map { Attachment(it.id, AttachmentType.fromSerializedName(it.index.type), it.index.sort) },
                ammos = snapshot.ammos.map { (id, index) -> Ammo(id, index.sort) },
                compatible = { gun, attachment ->
                    val stack = gunStacks.getValue(gun.id)
                    (stack.item as IGun).allowAttachment(stack, attachmentStacks.getValue(attachment.id))
                },
                allowsType = { gun, type ->
                    val stack = gunStacks.getValue(gun.id)
                    (stack.item as IGun).allowAttachmentType(stack, type)
                },
            )
        }

        fun create(
            guns: List<Gun>,
            attachments: List<Attachment>,
            ammos: List<Ammo>,
            compatible: (Gun, Attachment) -> Boolean,
            allowsType: (Gun, AttachmentType) -> Boolean,
        ): JeiQueryData {
            // 上游配件页里枪械的顺序来自 HashMap，没有意义；这里统一按 sort 排列
            val sortedGuns = guns.sortedWith(compareBy(Gun::sort).thenBy { it.id.toString() })
            val sortedAttachments = attachments.sortedWith(compareBy(Attachment::sort).thenBy { it.id.toString() })

            val gunsByAttachment = HashMap<ResourceLocation, MutableMap<String, MutableList<ResourceLocation>>>()
            val gunAttachmentQueries = ArrayList<GunAttachmentQuery>()
            for (gun in sortedGuns) {
                val byType = EnumMap<AttachmentType, MutableList<ResourceLocation>>(AttachmentType::class.java)
                val allowed = HashMap<AttachmentType, Boolean>()
                for (attachment in sortedAttachments) {
                    // “枪 → 配件”还要求枪有这类配件的槽位；“配件 → 枪”只看两者是否兼容（与上游相同）
                    val slotAllowed = attachment.type != AttachmentType.NONE && allowed.getOrPut(attachment.type) { allowsType(gun, attachment.type) }
                    val knownGunType = gun.type in GUN_TYPES
                    if ((!knownGunType && !slotAllowed) || !compatible(gun, attachment)) {
                        continue
                    }
                    if (knownGunType) {
                        gunsByAttachment.getOrPut(attachment.id, ::HashMap).getOrPut(gun.type, ::ArrayList) += gun.id
                    }
                    if (slotAllowed) {
                        byType.getOrPut(attachment.type, ::ArrayList) += attachment.id
                    }
                }
                byType.forEach { (type, ids) -> paged(ids) { items, page -> gunAttachmentQueries += GunAttachmentQuery(gun.id, type, items, page) } }
            }

            val attachmentQueries = sortedAttachments.flatMap { attachment ->
                val groups = gunsByAttachment[attachment.id].orEmpty()
                GUN_TYPES.mapNotNull(groups::get).map { ids -> AttachmentQuery(attachment.id, ids.take(MAX_GUNS_SHOWN), ids.drop(MAX_GUNS_SHOWN)) }
            }

            val gunAmmoQueries = sortedGuns.mapNotNull { gun -> gun.ammo?.let { GunAmmoQuery(gun.id, it) } }
            val gunsByAmmo = gunAmmoQueries.groupBy(GunAmmoQuery::ammo, GunAmmoQuery::gun)
            val ammoQueries = ArrayList<AmmoQuery>()
            ammos.sortedWith(compareBy(Ammo::sort).thenBy { it.id.toString() }).forEach { ammo ->
                paged(gunsByAmmo[ammo.id].orEmpty()) { items, page -> ammoQueries += AmmoQuery(ammo.id, items, page) }
            }
            return JeiQueryData(attachmentQueries, gunAttachmentQueries, gunAmmoQueries, ammoQueries)
        }

        private inline fun paged(items: List<ResourceLocation>, add: (List<ResourceLocation>, QueryPage) -> Unit) {
            val pages = items.chunked(ITEMS_PER_PAGE)
            pages.forEachIndexed { index, page -> add(page, QueryPage(items.size, index + 1, pages.size)) }
        }
    }
}
