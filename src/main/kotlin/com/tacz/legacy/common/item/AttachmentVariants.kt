package com.tacz.legacy.common.item

import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.common.foundation.ResourceIds
import com.tacz.legacy.common.resource.TACZAttachmentVariantDefinition
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackPresentation.hashOrdered
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation

/** 配件选用的外观变体（上游 VariantHelper + CommonAttachmentVariantIndex，NBT 相同）。 */
internal object AttachmentVariants {
    private const val TAG: String = "Variant"

    fun get(attachment: ItemStack): ResourceLocation? = get(attachment.tagCompound)

    private fun get(tag: NBTTagCompound?): ResourceLocation? =
        tag?.getString(TAG)?.takeIf(String::isNotEmpty)?.let { runCatching { ResourceIds.of(it) }.getOrNull() }

    fun set(attachment: ItemStack, variantId: ResourceLocation) {
        val tag = attachment.tagCompound ?: NBTTagCompound().also { attachment.tagCompound = it }
        tag.setString(TAG, variantId.toString())
    }

    fun remove(attachment: ItemStack) {
        attachment.tagCompound?.removeTag(TAG)
    }

    /** 该配件可选的变体，按 sort 排列 */
    fun available(attachmentId: ResourceLocation): List<Pair<ResourceLocation, TACZAttachmentVariantDefinition>> {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return snapshot.attachmentVariants.entries.hashOrdered { it.key }
            .filter { appliesTo(snapshot, it.value, attachmentId) }
            .sortedBy { it.value.sort.coerceIn(0, 65536) }
            .map { it.key to it.value }
    }

    /** 物品上选用、并且对这个配件有效的变体 */
    @JvmStatic
    fun selected(attachment: ItemStack): ResourceLocation? =
        selected(attachment.tagCompound, IAttachment.getIAttachmentOrNull(attachment)?.getAttachmentId(attachment))

    /** [tag] 是配件物品的数据；每帧读取倍率时用，不需要为枪上的配件创建物品 */
    fun selected(tag: NBTTagCompound?, attachmentId: ResourceLocation?): ResourceLocation? {
        val variantId = get(tag) ?: return null
        if (attachmentId == null) {
            return null
        }
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return variantId.takeIf { snapshot.attachmentVariants[it]?.let { variant -> appliesTo(snapshot, variant, attachmentId) } == true }
    }

    /** 选用变体（[variantId] 为空表示恢复默认）；变体对该配件无效时不修改并返回 false */
    fun select(attachment: ItemStack, variantId: ResourceLocation?): Boolean {
        if (variantId == null) {
            remove(attachment)
            return true
        }
        val attachmentId = IAttachment.getIAttachmentOrNull(attachment)?.getAttachmentId(attachment) ?: return false
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val variant = snapshot.attachmentVariants[variantId] ?: return false
        if (!appliesTo(snapshot, variant, attachmentId)) {
            return false
        }
        set(attachment, variantId)
        return true
    }

    internal fun appliesTo(snapshot: TACZRuntimeSnapshot, variant: TACZAttachmentVariantDefinition, attachmentId: ResourceLocation): Boolean =
        attachmentId in variant.targets ||
            TACZGunPackPresentation.matchesAttachment(snapshot, variant.targetTags.map { "#$it" }, attachmentId)
}
