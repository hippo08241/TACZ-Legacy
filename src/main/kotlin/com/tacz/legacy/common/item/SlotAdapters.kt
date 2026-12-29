package com.tacz.legacy.common.item

import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import com.tacz.legacy.common.resource.TACZSlotAdapterDefinition
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.util.Constants

/**
 * 枪上选用的槽位转接器（上游 SlotAdapterHelper，NBT 相同）。
 * 选了转接器后，这个槽能装的配件由转接器决定，不再看枪自己的允许列表。
 */
internal object SlotAdapters {
    private const val TAG: String = "SlotAdapters"
    private const val ADAPTER_TAG_PREFIX: String = "adapter/"

    fun get(gun: ItemStack, type: AttachmentType): ResourceLocation? =
        gun.tagCompound?.getCompoundTag(TAG)?.getString(type.name)?.takeIf(String::isNotEmpty)?.let(::parseId)

    fun set(gun: ItemStack, type: AttachmentType, adapterId: ResourceLocation) {
        val root = gun.tagCompound ?: NBTTagCompound().also { gun.tagCompound = it }
        if (!root.hasKey(TAG, Constants.NBT.TAG_COMPOUND)) {
            root.setTag(TAG, NBTTagCompound())
        }
        root.getCompoundTag(TAG).setString(type.name, adapterId.toString())
    }

    fun remove(gun: ItemStack, type: AttachmentType) {
        val root = gun.tagCompound ?: return
        val adapters = root.getCompoundTag(TAG)
        adapters.removeTag(type.name)
        if (adapters.isEmpty) {
            root.removeTag(TAG)
        }
    }

    /** 这把枪在该槽位可选的转接器，按枪的允许列表里 `#…:adapter/…` 标签的顺序 */
    fun available(gun: ItemStack, type: AttachmentType): Map<ResourceLocation, TACZSlotAdapterDefinition> {
        val gunId = IGun.getIGunOrNull(gun)?.getGunId(gun) ?: return emptyMap()
        return available(TACZGunPackRuntimeRegistry.getSnapshot(), gunId, type)
    }

    internal fun available(snapshot: TACZRuntimeSnapshot, gunId: ResourceLocation, type: AttachmentType): Map<ResourceLocation, TACZSlotAdapterDefinition> {
        val result = LinkedHashMap<ResourceLocation, TACZSlotAdapterDefinition>()
        val visited = HashSet<ResourceLocation>()
        fun expand(tagId: ResourceLocation) {
            if (!visited.add(tagId)) {
                return
            }
            for (entry in snapshot.attachmentTags[tagId].orEmpty()) {
                val nested = parseTag(entry)
                if (nested != null) {
                    expand(nested)
                    continue
                }
                val adapterId = parseId(entry) ?: continue
                snapshot.slotAdapters[adapterId]?.takeIf { it.slot == type }?.let { result.putIfAbsent(adapterId, it) }
            }
        }
        snapshot.allowAttachmentTags[gunId].orEmpty()
            .mapNotNull(::parseTag)
            .filter { it.path.startsWith(ADAPTER_TAG_PREFIX) }
            .forEach(::expand)
        return result
    }

    /** 当前选用且这把枪仍然支持的转接器 */
    fun selected(gun: ItemStack, type: AttachmentType): ResourceLocation? = get(gun, type)?.takeIf(available(gun, type)::containsKey)

    fun allowsDirectAttachment(gun: ItemStack, attachmentId: ResourceLocation): Boolean {
        val gunId = IGun.getIGunOrNull(gun)?.getGunId(gun) ?: return false
        return TACZGunPackPresentation.allowsAttachment(TACZGunPackRuntimeRegistry.getSnapshot(), gunId, attachmentId)
    }

    fun allowsAttachment(gun: ItemStack, type: AttachmentType, attachmentId: ResourceLocation): Boolean {
        if (type == AttachmentType.NONE) {
            return false
        }
        val adapterId = selected(gun, type) ?: return allowsDirectAttachment(gun, attachmentId)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return snapshot.slotAdapters[adapterId]?.let { supports(it, attachmentId, snapshot) } ?: false
    }

    fun supports(
        adapter: TACZSlotAdapterDefinition,
        attachmentId: ResourceLocation,
        snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot(),
    ): Boolean = TACZGunPackPresentation.matchesAttachment(snapshot, adapter.allowedAttachments, attachmentId)

    /** 实际生效（需要渲染）的转接器：选用了、枪支持、并且能装当前配件 */
    @JvmStatic
    fun effective(gun: ItemStack, type: AttachmentType, attachmentId: ResourceLocation): ResourceLocation? {
        // 绝大多数枪没有选用转接器，先看 NBT，避免每帧展开标签
        val adapterId = get(gun, type) ?: return null
        val adapter = available(gun, type)[adapterId] ?: return null
        return adapterId.takeIf { supports(adapter, attachmentId) }
    }

    /**
     * 选用转接器（[adapterId] 为空表示取消）。当前配件在新的选择下仍要能装，否则拒绝，需要先拆下配件。
     * @return 是否已修改枪
     */
    fun select(gun: ItemStack, iGun: IGun, type: AttachmentType, adapterId: ResourceLocation?): Boolean {
        if (type == AttachmentType.NONE || !iGun.allowAttachmentType(gun, type)) {
            return false
        }
        val attachmentStack = iGun.getAttachment(gun, type)
        val attachment = IAttachment.getIAttachmentOrNull(attachmentStack)
        if (!attachmentStack.isEmpty && attachment?.getType(attachmentStack) != type) {
            return false
        }
        val adapter = adapterId?.let { available(gun, type)[it] ?: return false }
        if (!canSelect(gun, adapter, attachment?.getAttachmentId(attachmentStack))) {
            return false
        }
        if (adapterId == null) remove(gun, type) else set(gun, type, adapterId)
        return true
    }

    /** 换成 [adapter]（为空表示不用转接器）后，已装的 [attachmentId] 是否仍然合法 */
    fun canSelect(gun: ItemStack, adapter: TACZSlotAdapterDefinition?, attachmentId: ResourceLocation?): Boolean = when {
        attachmentId == null -> true
        adapter == null -> allowsDirectAttachment(gun, attachmentId)
        else -> supports(adapter, attachmentId)
    }

    private fun parseTag(value: String): ResourceLocation? = if (value.startsWith("#")) parseId(value.substring(1)) else null

    private fun parseId(value: String): ResourceLocation? = runCatching { ResourceLocation(value) }.getOrNull()
}
