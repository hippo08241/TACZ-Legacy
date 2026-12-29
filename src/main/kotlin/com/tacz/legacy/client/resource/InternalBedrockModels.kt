package com.tacz.legacy.client.resource

import com.google.gson.GsonBuilder
import com.google.gson.stream.JsonReader
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.model.bedrock.BedrockModel
import com.tacz.legacy.client.resource.pojo.model.BedrockModelPOJO
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion
import com.tacz.legacy.client.resource.pojo.model.CubesItem
import net.minecraft.client.Minecraft
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/** 模组自带、由代码直接使用的基岩版模型（上游 InternalAssetLoader）：`assets/tacz/models/bedrock/` 下的文件，首次使用时加载 */
@SideOnly(Side.CLIENT)
internal object InternalBedrockModels {
    private val gson = GsonBuilder().registerTypeAdapter(CubesItem::class.java, CubesItem.Deserializer()).create()
    private val models = HashMap<String, BedrockModel?>()

    fun get(name: String): BedrockModel? = models.getOrPut(name) { load(ResourceLocation(TACZLegacy.MOD_ID, "models/bedrock/$name.json")) }

    private fun load(location: ResourceLocation): BedrockModel? = runCatching {
        Minecraft.getMinecraft().resourceManager.getResource(location).use { resource ->
            val reader = JsonReader(resource.inputStream.reader()).apply { isLenient = true }
            val pojo = gson.fromJson<BedrockModelPOJO>(reader, BedrockModelPOJO::class.java)
            BedrockModel(pojo, BedrockVersion.fromPojo(pojo) ?: error("unknown bedrock format version ${pojo.formatVersion}"))
        }
    }.onFailure { TACZLegacy.logger.warn("Failed to load internal model {}: {}", location, it.message) }.getOrNull()
}
