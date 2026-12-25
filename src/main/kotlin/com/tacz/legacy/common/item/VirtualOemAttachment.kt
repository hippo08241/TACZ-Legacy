package com.tacz.legacy.common.item

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.resource.TACZBuiltinAttachmentDefinition
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import java.util.EnumMap

/**
 * 原厂（OEM）配件，对应上游 1.2.0 的 VirtualOemAttachment / DefaultGunAttachments。
 *
 * gun data 的 builtin_attachments 列出了一把枪自带的原厂配件。玩家可以在改装界面不消耗物品直接装上它们，
 * 新造出来的枪也会默认装上 default_attached。这样装上的配件带有 [TAG] 标记：
 * 拆下或被别的配件替换时直接消失，不返还物品，避免凭空刷出配件。
 */
internal object VirtualOemAttachment {
    const val TAG: String = "VirtualOemAttachment"

    private fun builtin(gunId: ResourceLocation, type: AttachmentType): TACZBuiltinAttachmentDefinition? =
        TACZGunPackRuntimeRegistry.getSnapshot().guns[gunId]?.data?.builtinAttachments?.get(type.serializedName)

    /** 该配件是否是这把枪在该槽位可选的原厂配件。 */
    fun isAllowedVirtualOem(gunId: ResourceLocation, attachmentId: ResourceLocation, type: AttachmentType): Boolean =
        builtin(gunId, type)?.attachments?.contains(attachmentId) == true

    /** 是否在改装界面里列出（已经作为外观显示在枪上的那一个不重复列出）。 */
    fun shouldShowIcon(gunId: ResourceLocation, attachmentId: ResourceLocation, type: AttachmentType): Boolean {
        val builtin = builtin(gunId, type) ?: return false
        return attachmentId in builtin.attachments && builtin.showIcon && attachmentId != builtin.displayAttachment
    }

    /** 配件索引里标注了 builtin_attachment（只作为原厂配件存在的配件）。 */
    fun isBuiltinAttachment(attachmentId: ResourceLocation): Boolean =
        TACZGunPackRuntimeRegistry.getSnapshot().attachments[attachmentId]?.index?.builtinAttachment == true

    fun mark(attachmentStack: ItemStack): Unit {
        val tag = attachmentStack.tagCompound ?: NBTTagCompound().also(attachmentStack::setTagCompound)
        tag.setBoolean(TAG, true)
    }

    fun isMarked(attachmentStack: ItemStack): Boolean =
        attachmentStack.tagCompound?.getBoolean(TAG) == true

    /** 生成一个带标记的原厂配件物品。 */
    fun create(attachmentId: ResourceLocation): ItemStack = ItemStack(LegacyItems.ATTACHMENT).also { stack ->
        LegacyItems.ATTACHMENT.setAttachmentId(stack, attachmentId)
        mark(stack)
    }

    /** 新枪默认装上的原厂配件（各槽位的 default_attached）。 */
    fun defaults(gunId: ResourceLocation): Map<AttachmentType, ResourceLocation> {
        val result = EnumMap<AttachmentType, ResourceLocation>(AttachmentType::class.java)
        val builtins = TACZGunPackRuntimeRegistry.getSnapshot().guns[gunId]?.data?.builtinAttachments ?: return result
        builtins.forEach { (slot, builtin) ->
            val type = AttachmentType.fromSerializedName(slot)
            val defaultId = builtin.defaultAttachment ?: return@forEach
            if (type != AttachmentType.NONE) {
                result[type] = defaultId
            }
        }
        return result
    }

    /** 给新造的枪装上默认原厂配件；槽位已有配件或该配件不被允许时跳过（上游 putAllVirtualAttachment）。 */
    fun installDefaults(gunStack: ItemStack): Unit {
        val iGun = IGun.getIGunOrNull(gunStack) ?: return
        defaults(iGun.getGunId(gunStack)).forEach { (type, attachmentId) ->
            if (iGun.getAttachmentId(gunStack, type) == DefaultAssets.EMPTY_ATTACHMENT_ID) {
                iGun.installAttachment(gunStack, create(attachmentId))
            }
        }
    }
}
