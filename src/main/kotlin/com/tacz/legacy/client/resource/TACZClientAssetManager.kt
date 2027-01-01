package com.tacz.legacy.client.resource

import com.google.gson.GsonBuilder
import com.google.gson.stream.JsonReader
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.vmlib.LuaAnimationConstant
import com.tacz.legacy.api.vmlib.LuaGunAnimationConstant
import com.tacz.legacy.api.vmlib.LuaLibrary
import com.tacz.legacy.client.animation.third.player.PlayerAnimationAssets
import com.tacz.legacy.client.audio.TACZAudioReference
import com.tacz.legacy.client.audio.TACZAudioRuntime
import com.tacz.legacy.client.model.BedrockAmmoModel
import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.client.sound.GunPackAssetLocator
import com.tacz.legacy.client.sound.GunPackSoundResourcePack
import com.tacz.legacy.client.gui.RecipeViewerHooks
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex
import com.tacz.legacy.client.resource.gltf.GltfAnimationData
import com.tacz.legacy.client.resource.gltf.GltfAnimationParser
import com.tacz.legacy.client.resource.pojo.animation.bedrock.AnimationKeyframes
import com.tacz.legacy.client.resource.pojo.animation.bedrock.BedrockAnimationFile
import com.tacz.legacy.client.resource.pojo.animation.bedrock.ParticleEffectKeyframes
import com.tacz.legacy.client.resource.pojo.animation.bedrock.SoundEffectKeyframes
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay
import com.tacz.legacy.client.resource.pojo.display.block.BlockDisplay
import com.tacz.legacy.client.particle.snowstorm.SnowstormDefinition
import com.tacz.legacy.client.resource.pojo.display.gun.AdsPreset
import com.tacz.legacy.client.resource.pojo.display.gun.DefaultAnimationType
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.client.resource.pojo.model.BedrockModelPOJO
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion
import com.tacz.legacy.client.resource.pojo.model.CubesItem
import com.tacz.legacy.client.resource.serialize.AnimationKeyframesSerializer
import com.tacz.legacy.client.resource.serialize.ParticleEffectKeyframesSerializer
import com.tacz.legacy.client.resource.serialize.SoundEffectKeyframesSerializer
import com.tacz.legacy.client.resource.serialize.Vector3fSerializer
import com.tacz.legacy.common.item.AttachmentVariants
import com.tacz.legacy.common.item.SlotAdapters
import com.tacz.legacy.common.resource.GunPackScriptLoader
import com.tacz.legacy.common.resource.TACZDisplayDefinition
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZLoadedPack
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.client.Minecraft
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.apache.logging.log4j.MarkerManager
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaTable
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.lang.ref.WeakReference
import java.util.stream.Collectors
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque

/**
 * Client-side asset manager for TACZ gun packs.
 *
 * Loads bedrock models (geometry JSON), textures (PNG), and parses
 * display definitions from [TACZRuntimeSnapshot] on the client.
 *
 * The manager re-opens pack files (via [TACZLoadedPack.sourceFile])
 * to load binary/model assets that the common-side runtime skips.
 */
internal object TACZClientAssetManager {
    private val MARKER = MarkerManager.getMarker("TACZClientAssets")

    /** 上游 GunDisplayInstance 在未指定 ads_preset 时使用的预设。 */
    @JvmField
    val LEGACY_ADS_PRESET_ID = ResourceLocation("tacz", "legacy")
    private const val DEFAULT_PACK_CLASSPATH_ROOT = "assets/tacz/custom/tacz_default_gun"
    private val DEFAULT_RIFLE_ANIMATION_ID = ResourceLocation(TACZLegacy.MOD_ID, "rifle_default")
    private val DEFAULT_PISTOL_ANIMATION_ID = ResourceLocation(TACZLegacy.MOD_ID, "pistol_default")

    private val MODEL_GSON = GsonBuilder()
        .registerTypeAdapter(CubesItem::class.java, CubesItem.Deserializer())
        .create()

    private val DISPLAY_GSON = GsonBuilder()
        .registerTypeAdapter(ResourceLocation::class.java,
            com.google.gson.JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) })
        .registerTypeAdapter(org.joml.Vector3f::class.java, Vector3fSerializer())
        .create()

    private val ANIMATION_GSON = GsonBuilder()
        .registerTypeAdapter(AnimationKeyframes::class.java, AnimationKeyframesSerializer())
        .registerTypeAdapter(SoundEffectKeyframes::class.java, SoundEffectKeyframesSerializer())
        .registerTypeAdapter(ParticleEffectKeyframes::class.java, ParticleEffectKeyframesSerializer())
        .create()

    /** Parsed gun display data keyed by display ResourceLocation. */
    private val gunDisplays = LinkedHashMap<ResourceLocation, GunDisplay>()

    /** Parsed ammo display data keyed by display ResourceLocation. */
    private val ammoDisplays = LinkedHashMap<ResourceLocation, AmmoDisplay>()

    /** Parsed attachment display data keyed by display ResourceLocation. */
    private val attachmentDisplays = LinkedHashMap<ResourceLocation, AttachmentDisplay>()

    /** Parsed block display data keyed by display ResourceLocation. */
    private val blockDisplays = LinkedHashMap<ResourceLocation, BlockDisplay>()

    data class ModelData(val pojo: BedrockModelPOJO, val version: BedrockVersion)

    /** 模型、贴图、动画、脚本所在的文件；内容在第一次使用时才读取。重新读取枪包时整个换掉，后台线程可以安全地继续用旧的 */
    @Volatile
    private var assets: PackAssetIndex = PackAssetIndex.EMPTY

    /** 静态方块模型（工作台等）缓存，避免每帧重新构建 BedrockModel。 */
    private val staticBlockModels = HashMap<ResourceLocation, com.tacz.legacy.client.model.bedrock.BedrockModel?>()

    data class ShellRenderAsset(val model: BedrockAmmoModel, val textureLocation: ResourceLocation)

    /** 枪包贴图路径 → 贴图，第一次绑定时才读取 */
    @Volatile
    private var textures: Map<ResourceLocation, PackTexture> = emptyMap()

    /** 配件图标缩成 16×16 的版本，物品栏里使用 */
    @Volatile
    private var guiSlotTextures: Map<ResourceLocation, PackTexture> = emptyMap()

    /** Resolved gun pack sound resource ids referenced by displays / animation keyframes. */
    private val soundResources = LinkedHashSet<ResourceLocation>()

    /** Detailed sound reference origins for manifest / preflight. */
    private val audioReferences = LinkedHashMap<ResourceLocation, LinkedHashSet<TACZAudioReference>>()

    /** Source pack files backing the currently loaded runtime snapshot. */
    private val packSources = ArrayList<File>()

    /** Compiled Lua scripts keyed by script ResourceLocation. */
    @Volatile
    private var scripts: Map<ResourceLocation, LuaTable> = emptyMap()

    /** Lua VM libraries injected into script globals. */
    private val luaLibraries: List<LuaLibrary> = listOf(LuaAnimationConstant(), LuaGunAnimationConstant())

    /** Cached GunDisplayInstance objects, keyed by display ResourceLocation. */
    private val gunDisplayInstances = LinkedHashMap<ResourceLocation, GunDisplayInstance>()

    /** ADS presets (assets/<ns>/ads_presets/<path>.json) keyed by preset id, e.g. tacz:renew. */
    private val adsPresets = LinkedHashMap<ResourceLocation, AdsPreset>()

    /** Snowstorm particle definitions (assets/<ns>/particle_definitions/<path>.particle.json) keyed by id. */
    private val particleDefinitions = LinkedHashMap<ResourceLocation, SnowstormDefinition>()

    /** Cached ClientAttachmentIndex objects, keyed by attachment ResourceLocation. */
    private val attachmentIndices = LinkedHashMap<ResourceLocation, ClientAttachmentIndex>()

    /** 槽位转接器与配件外观变体的 display 和配件同格式，索引也共用 ClientAttachmentIndex */
    private val slotAdapterDisplays = LinkedHashMap<ResourceLocation, AttachmentDisplay>()
    private val slotAdapterIndices = LinkedHashMap<ResourceLocation, ClientAttachmentIndex>()
    private val attachmentVariantDisplays = LinkedHashMap<ResourceLocation, AttachmentDisplay>()
    private val attachmentVariantIndices = LinkedHashMap<ResourceLocation, ClientAttachmentIndex>()

    /** Cached shell render assets keyed by ammo ResourceLocation. */
    private val ammoShellRenderAssets = LinkedHashMap<ResourceLocation, ShellRenderAsset?>()

    fun getGunDisplay(id: ResourceLocation): GunDisplay? = gunDisplays[id]
    fun getAmmoDisplay(id: ResourceLocation): AmmoDisplay? = ammoDisplays[id]
    fun getAttachmentDisplay(id: ResourceLocation): AttachmentDisplay? = attachmentDisplays[id]
    fun getBlockDisplay(id: ResourceLocation): BlockDisplay? = blockDisplays[id]
    fun hasModel(id: ResourceLocation?): Boolean = id != null && id in assets.models
    fun hasAnimation(id: ResourceLocation?): Boolean = id != null && id in assets.animations

    /** 每次都重新读取，由调用方保存用它建立的模型 */
    fun getModel(id: ResourceLocation): ModelData? = assets.models[id]?.let { readAsset(it) { asset -> parseModel(id, asset.readText()) } }
    fun getStaticBlockModel(id: ResourceLocation): com.tacz.legacy.client.model.bedrock.BedrockModel? {
        if (id !in staticBlockModels) {
            staticBlockModels[id] = getModel(id)?.let { com.tacz.legacy.client.model.bedrock.BedrockModel(it.pojo, it.version) }
        }
        return staticBlockModels[id]
    }

    private val ammoModels = HashMap<ResourceLocation, BedrockAmmoModel?>()

    /** 弹药模型带有各视角的定位组，按模型 ID 缓存 */
    fun getAmmoModel(id: ResourceLocation): BedrockAmmoModel? {
        if (id !in ammoModels) {
            ammoModels[id] = getModel(id)?.let { BedrockAmmoModel(it.pojo, it.version) }
        }
        return ammoModels[id]
    }

    /** 提前解码贴图，可以在后台线程调用；没有登记或已经上传时什么都不做 */
    fun prepareTexture(id: ResourceLocation) {
        textures[id]?.prepare()
    }

    fun getTextureLocation(id: ResourceLocation): ResourceLocation? = textures[id]?.location
    fun getGuiSlotTextureLocation(id: ResourceLocation): ResourceLocation? = guiSlotTextures[id]?.location

    fun getAnimationFile(id: ResourceLocation): BedrockAnimationFile? {
        val assets = assets
        assets.sharedAnimations[id]?.get()?.let { return it }
        val asset = assets.animations[id]?.takeUnless(::isGltf) ?: return null
        return readAsset(asset) { ANIMATION_GSON.fromJson<BedrockAnimationFile>(lenientReader(it.readText()), BedrockAnimationFile::class.java) }
            ?.takeIf { !it.animations.isNullOrEmpty() }
            ?.also { assets.sharedAnimations[id] = WeakReference(it) }
    }

    fun getGltfAnimation(id: ResourceLocation): GltfAnimationData? {
        val asset = assets.animations[id]?.takeIf(::isGltf) ?: return null
        return readAsset(asset) { gltf ->
            GltfAnimationParser.parse(gltf.readText()) { uri -> gltf.sibling(resolveAnimationBufferPath(id, uri))?.readBytes() }
        }?.takeIf { it.animations.isNotEmpty() }
    }

    private fun isGltf(asset: PackAsset): Boolean = asset.path.endsWith(PackAssetIndex.GLTF_SUFFIX)

    private fun lenientReader(json: String): JsonReader = JsonReader(StringReader(json)).apply { isLenient = true }

    /** 读取失败时记录日志并返回 null */
    private fun <T> readAsset(asset: PackAsset, read: (PackAsset) -> T?): T? = try {
        read(asset)
    } catch (exception: Exception) {
        TACZLegacy.logger.warn(MARKER, "Failed to load {}", asset, exception)
        null
    }

    fun getScript(id: ResourceLocation): LuaTable? = scripts[id]
    fun getGunDisplayInstance(displayId: ResourceLocation): GunDisplayInstance? = gunDisplayInstances[displayId]
    fun getAttachmentIndex(attachmentId: ResourceLocation): ClientAttachmentIndex? = attachmentIndices[attachmentId]

    /** 枪上该槽位生效的转接器；没有时为 null */
    fun getSlotAdapterIndex(gun: ItemStack, type: AttachmentType, attachmentId: ResourceLocation): ClientAttachmentIndex? =
        SlotAdapters.effective(gun, type, attachmentId)?.let(slotAdapterIndices::get)

    /** 配件物品选用的外观变体；没有时为 null */
    fun getAttachmentVariantIndex(attachment: ItemStack): ClientAttachmentIndex? =
        AttachmentVariants.selected(attachment)?.let(attachmentVariantIndices::get)
    fun getAdsPreset(id: ResourceLocation): AdsPreset? = adsPresets[id]
    fun getParticleDefinition(id: ResourceLocation): SnowstormDefinition? = particleDefinitions[id]
    fun getAmmoShellRenderAsset(ammoId: ResourceLocation): ShellRenderAsset? {
        if (ammoShellRenderAssets.containsKey(ammoId)) {
            return ammoShellRenderAssets[ammoId]
        }
        val built = buildAmmoShellRenderAsset(ammoId)
        ammoShellRenderAssets[ammoId] = built
        return built
    }
    fun hasPackAsset(id: ResourceLocation): Boolean = GunPackAssetLocator.resourceExists(packSources, id)
    fun openPackAsset(id: ResourceLocation): InputStream? = try {
        GunPackAssetLocator.openResource(packSources, id)
    } catch (_: Exception) {
        null
    }

    internal data class ClientAssetLoadPlan(
        val models: Set<ResourceLocation>,
        val textures: Set<ResourceLocation>,
        val animations: Set<ResourceLocation>,
        val scripts: Set<ResourceLocation>,
    )

    internal fun buildAssetLoadPlan(
        gunDisplays: Collection<GunDisplay>,
        ammoDisplays: Collection<AmmoDisplay>,
        attachmentDisplays: Collection<AttachmentDisplay>,
        blockDisplays: Collection<BlockDisplay>,
    ): ClientAssetLoadPlan {
        val neededModels = LinkedHashSet<ResourceLocation>()
        val neededTextures = LinkedHashSet<ResourceLocation>()
        val neededAnimations = LinkedHashSet<ResourceLocation>()
        val neededScripts = LinkedHashSet<ResourceLocation>()

        for (display in gunDisplays) {
            display.modelLocation?.let(neededModels::add)
            display.modelTexture?.let(neededTextures::add)
            display.gunLod?.modelLocation?.let(neededModels::add)
            display.gunLod?.modelTexture?.let(neededTextures::add)
            display.animationLocation?.let(neededAnimations::add)
            display.defaultAnimation?.let(neededAnimations::add)
            when (display.defaultAnimationType) {
                DefaultAnimationType.RIFLE -> neededAnimations.add(DEFAULT_RIFLE_ANIMATION_ID)
                DefaultAnimationType.PISTOL -> neededAnimations.add(DEFAULT_PISTOL_ANIMATION_ID)
                null -> Unit
            }
            display.slotTextureLocation?.let(neededTextures::add)
            display.hudTextureLocation?.let(neededTextures::add)
            display.hudEmptyTextureLocation?.let(neededTextures::add)
            display.muzzleFlash?.texture?.let(neededTextures::add)
            display.shellEjection?.modelLocation?.let(neededModels::add)
            display.shellEjection?.modelTexture?.let(neededTextures::add)
            val scriptLoc = display.stateMachineLocation ?: ResourceLocation("tacz", "default_state_machine")
            neededScripts.add(scriptLoc)
        }

        for (display in ammoDisplays) {
            display.modelLocation?.let(neededModels::add)
            display.modelTexture?.let(neededTextures::add)
            display.slotTextureLocation?.let(neededTextures::add)
            display.ammoEntity?.modelLocation?.let(neededModels::add)
            display.ammoEntity?.modelTexture?.let(neededTextures::add)
            display.shellDisplay?.modelLocation?.let(neededModels::add)
            display.shellDisplay?.modelTexture?.let(neededTextures::add)
        }

        for (display in attachmentDisplays) {
            display.model?.let(neededModels::add)
            display.texture?.let(neededTextures::add)
            display.slotTextureLocation?.let(neededTextures::add)
            display.attachmentLod?.modelLocation?.let(neededModels::add)
            display.attachmentLod?.modelTexture?.let(neededTextures::add)
        }

        for (display in blockDisplays) {
            display.modelLocation?.let(neededModels::add)
            display.modelTexture?.let(neededTextures::add)
        }

        return ClientAssetLoadPlan(
            models = neededModels,
            textures = neededTextures,
            animations = neededAnimations,
            scripts = neededScripts,
        )
    }

    /**
     * Reload all client assets from the [snapshot].
     * Called after common-side pack loading completes, on the client thread.
     */
    fun reload(snapshot: TACZRuntimeSnapshot) {
        clear()
        packSources.addAll(snapshot.packs.values.map { it.sourceFile })
        parseGunDisplayDefinitions(snapshot.gunDisplays)
        parseAmmoDisplayDefinitions(snapshot.ammoDisplays)
        parseAttachmentDisplayDefinitions(snapshot.attachmentDisplays, attachmentDisplays, "attachment")
        parseAttachmentDisplayDefinitions(snapshot.slotAdapterDisplays, slotAdapterDisplays, "slot adapter")
        parseAttachmentDisplayDefinitions(snapshot.attachmentVariantDisplays, attachmentVariantDisplays, "attachment variant")
        parseBlockDisplayDefinitions(snapshot.blockDisplays)
        loadParticleDefinitions()
        val basePlan = buildAssetLoadPlan(
            gunDisplays = gunDisplays.values,
            ammoDisplays = ammoDisplays.values,
            attachmentDisplays = attachmentDisplays.values + slotAdapterDisplays.values + attachmentVariantDisplays.values,
            blockDisplays = blockDisplays.values,
        )
        // 粒子贴图随定义一起加载；枪包图标用于创造模式物品栏的枪包筛选
        val packLogos = snapshot.packInfos.mapNotNull { (namespace, info) -> info.logoTexture(namespace) }
        val advancementBackgrounds = snapshot.advancements.values.mapNotNull { advancement ->
            advancement.getAsJsonObject("display")?.get("background")?.asString?.let(::ResourceLocation)
        }.toSet()
        val loadPlan = basePlan.copy(
            textures = basePlan.textures + particleDefinitions.values.mapNotNull { it.texture } + packLogos + advancementBackgrounds,
        )

        GunPackAssetLocator.holdOpen(packSources).use {
            assets = PackAssetIndex.build(packSources, loadPlan)
            registerTextures()
            scanAnimationSounds()
            loadScripts()
        }

        // 进度界面直接用原始 ID 绑定贴图，不经过 getTextureLocation
        val textureManager = Minecraft.getMinecraft().textureManager
        advancementBackgrounds.forEach { id -> textures[id]?.let { textureManager.loadTexture(id, it) } }

        val audioReferenceSnapshot = LinkedHashMap<ResourceLocation, Set<TACZAudioReference>>()
        for ((soundId, references) in audioReferences) {
            audioReferenceSnapshot[soundId] = LinkedHashSet(references)
        }
        TACZAudioRuntime.reload(ArrayList(packSources), audioReferenceSnapshot)

        // Only keep the vanilla resource-pack bridge alive when explicitly running legacy fallback.
        // 枪包也可以像普通资源包一样用 sounds.json 定义声音事件（上游枪包就是资源包）
        val soundEventDomains = (snapshot.packs.values.map { it.meta.name } + snapshot.packInfos.keys).filterTo(LinkedHashSet()) { namespace ->
            hasPackAsset(ResourceLocation(namespace, "sounds.json"))
        }
        GunPackSoundResourcePack.synchronize(soundResources, soundEventDomains, TACZAudioRuntime.shouldUseLegacyMinecraftBridge())

        buildAttachmentIndices(snapshot)
        loadAdsPresets()
        PlayerAnimationAssets.reload(gunDisplays.values.mapNotNullTo(linkedSetOf(PlayerAnimationAssets.DEFAULT_ID)) { it.playerAnimator3rd }) { id ->
            openPackAsset(id)
                ?: openClasspathResource("assets/${id.namespace}/${id.path}")
                ?: openClasspathResource("$DEFAULT_PACK_CLASSPATH_ROOT/assets/${id.namespace}/${id.path}")
        }

        val totalDisplays = gunDisplays.size + ammoDisplays.size + attachmentDisplays.size + blockDisplays.size
        TACZLegacy.logger.info(MARKER,
            "Client assets reloaded: {} displays (gun={}, ammo={}, attach={}, block={}), {} models, {} textures, {} animations (bedrock={}, gltf={}), {} scripts",
            totalDisplays, gunDisplays.size, ammoDisplays.size, attachmentDisplays.size, blockDisplays.size,
            assets.models.size, textures.size, assets.animations.size,
            assets.animations.values.count { !isGltf(it) }, assets.animations.values.count(::isGltf), scripts.size)

        // Build GunDisplayInstance for each gun display
        buildGunDisplayInstances()
        RecipeViewerHooks.onRecipesChanged?.invoke()
    }

    /**
     * 枪包逻辑数据变化而显示资源不变时调用（例如应用/撤销了服务器同步的数据）：
     * 重建依赖配件索引的客户端索引，并清掉按弹药 ID 缓存的抛壳资源。
     */
    fun refreshRuntimeData(snapshot: TACZRuntimeSnapshot) {
        buildAttachmentIndices(snapshot)
        ammoShellRenderAssets.clear()
    }

    private fun buildAttachmentIndices(snapshot: TACZRuntimeSnapshot) {
        buildAttachmentIndices(snapshot.attachments.mapValues { it.value.index.display }, attachmentDisplays, attachmentIndices)
        buildAttachmentIndices(snapshot.slotAdapters.mapValues { it.value.display }, slotAdapterDisplays, slotAdapterIndices)
        buildAttachmentIndices(snapshot.attachmentVariants.mapValues { it.value.display }, attachmentVariantDisplays, attachmentVariantIndices)
        TACZLegacy.logger.info(
            MARKER, "Built {} client attachment indices, {} slot adapters, {} attachment variants",
            attachmentIndices.size, slotAdapterIndices.size, attachmentVariantIndices.size,
        )
    }

    private fun buildAttachmentIndices(
        displayIds: Map<ResourceLocation, ResourceLocation?>,
        displays: Map<ResourceLocation, AttachmentDisplay>,
        target: MutableMap<ResourceLocation, ClientAttachmentIndex>,
    ) {
        target.clear()
        for ((id, displayId) in displayIds) {
            val display = displays[displayId ?: continue] ?: continue
            runCatching {
                ClientAttachmentIndex.create(display, this)
            }.onSuccess { index ->
                target[id] = index
            }.onFailure { error ->
                TACZLegacy.logger.warn(MARKER, "Failed to build ClientAttachmentIndex for {}: {}", id, error.message)
            }
        }
    }

    private fun buildGunDisplayInstances() {
        for ((displayId, display) in gunDisplays) {
            try {
                val instance = GunDisplayInstance.create(display, this)
                if (instance != null) {
                    gunDisplayInstances[displayId] = instance
                }
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to build GunDisplayInstance for {}: {}", displayId, e.message)
            }
        }
        TACZLegacy.logger.info(MARKER, "Built {} gun display instances", gunDisplayInstances.size)
    }

    fun clear() {
        // Unregister dynamic textures
        (textures.values + guiSlotTextures.values).forEach(PackTexture::release)
        BedrockPart.releaseGeometry()
        gunDisplays.clear()
        ammoDisplays.clear()
        attachmentDisplays.clear()
        slotAdapterDisplays.clear()
        attachmentVariantDisplays.clear()
        blockDisplays.clear()
        assets = PackAssetIndex.EMPTY
        staticBlockModels.clear()
        ammoModels.clear()
        textures = emptyMap()
        guiSlotTextures = emptyMap()
        soundResources.clear()
        audioReferences.clear()
        packSources.clear()
        scripts = emptyMap()
        attachmentIndices.clear()
        slotAdapterIndices.clear()
        attachmentVariantIndices.clear()
        adsPresets.clear()
        particleDefinitions.clear()
        gunDisplayInstances.clear()
        ammoShellRenderAssets.clear()
        TACZAudioRuntime.clear()
    }

    private fun buildAmmoShellRenderAsset(ammoId: ResourceLocation): ShellRenderAsset? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val displayId = TACZGunPackPresentation.resolveAmmoDisplayId(snapshot, ammoId) ?: return null
        val display = ammoDisplays[displayId] ?: return null
        val shellDisplay = display.shellDisplay ?: return null
        val modelLocation = shellDisplay.modelLocation ?: return null
        val textureLocation = shellDisplay.modelTexture?.let(::getTextureLocation) ?: return null
        val modelData = getModel(modelLocation) ?: return null
        return ShellRenderAsset(
            model = BedrockAmmoModel(modelData.pojo, modelData.version),
            textureLocation = textureLocation,
        )
    }

    private fun registerSoundReference(
        soundId: ResourceLocation?,
        sourceType: String,
        ownerId: ResourceLocation? = null,
        key: String? = null,
    ) {
        if (soundId == null) {
            return
        }
        soundResources.add(soundId)
        audioReferences.getOrPut(soundId) { LinkedHashSet() }
            .add(TACZAudioReference(sourceType = sourceType, ownerId = ownerId, key = key))
    }

    private fun parseGunDisplayDefinitions(rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>) {
        for ((id, def) in rawDisplays) {
            try {
                val display = DISPLAY_GSON.fromJson(def.raw, GunDisplay::class.java)
                display.init()
                gunDisplays[id] = display
                display.sounds?.forEach { (soundKey, sound) ->
                    registerSoundReference(sound.sound, sourceType = "gun-display", ownerId = id, key = soundKey)
                    registerSoundReference(sound.sound, sourceType = "server-sound", ownerId = id, key = soundKey)
                }
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse gun display: {}", id, e)
            }
        }
    }

    /**
     * 上游以 JsonDataManager 读取 assets/<ns>/ads_presets 下的全部预设；这里按枪显示引用的预设 ID
     * （缺省为 tacz:legacy）从枪包和内置默认枪包读取，先找到的生效。
     */
    private fun loadAdsPresets() {
        val needed = LinkedHashSet<ResourceLocation>()
        needed.add(LEGACY_ADS_PRESET_ID)
        gunDisplays.values.mapNotNullTo(needed) { it.adsPreset }
        for (presetId in needed) {
            if (adsPresets.containsKey(presetId)) continue
            val assetId = ResourceLocation(presetId.namespace, "ads_presets/${presetId.path}.json")
            val stream = openPackAsset(assetId)
                ?: openClasspathResource("assets/${presetId.namespace}/ads_presets/${presetId.path}.json")
                ?: openClasspathResource("$DEFAULT_PACK_CLASSPATH_ROOT/assets/${presetId.namespace}/ads_presets/${presetId.path}.json")
                ?: continue
            try {
                stream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                    DISPLAY_GSON.fromJson(reader, AdsPreset::class.java)?.let { adsPresets[presetId] = it }
                }
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse ADS preset: {}", presetId, e)
            }
        }
    }

    /**
     * 上游 SBM ParticleDefinitionLoader：读取 renew 枪口效果引用的粒子定义（火光/枪烟 × 第一/第三人称）。
     * 文件名即定义 id（`tacz:muzzle_flash` → `assets/tacz/particle_definitions/muzzle_flash.particle.json`）。
     */
    private fun loadParticleDefinitions() {
        val needed = LinkedHashSet<ResourceLocation>()
        for (display in gunDisplays.values) {
            val muzzleFlash = display.muzzleFlash ?: continue
            if (!muzzleFlash.isRenew) continue
            muzzleFlash.firstPersonFlashId?.let(needed::add)
            muzzleFlash.firstPersonSmokeId?.let(needed::add)
            muzzleFlash.thirdPersonFlashId?.let(needed::add)
            muzzleFlash.thirdPersonSmokeId?.let(needed::add)
        }
        for (id in needed) {
            if (particleDefinitions.containsKey(id)) continue
            val relative = "particle_definitions/${id.path}.particle.json"
            val stream = openPackAsset(ResourceLocation(id.namespace, relative))
                ?: openClasspathResource("assets/${id.namespace}/$relative")
                ?: openClasspathResource("$DEFAULT_PACK_CLASSPATH_ROOT/assets/${id.namespace}/$relative")
            if (stream == null) {
                TACZLegacy.logger.warn(MARKER, "Missing particle definition: {}", id)
                continue
            }
            try {
                val json = stream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                    val jsonReader = JsonReader(reader)
                    jsonReader.isLenient = true
                    com.google.gson.JsonParser().parse(jsonReader).asJsonObject
                }
                particleDefinitions[id] = SnowstormDefinition.parse(json, id)
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse particle definition: {}", id, e)
            }
        }
    }

    private fun parseAmmoDisplayDefinitions(rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>) {
        for ((id, def) in rawDisplays) {
            try {
                val display = DISPLAY_GSON.fromJson(def.raw, AmmoDisplay::class.java)
                display.init()
                ammoDisplays[id] = display
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse ammo display: {}", id, e)
            }
        }
    }

    private fun parseAttachmentDisplayDefinitions(
        rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>,
        target: MutableMap<ResourceLocation, AttachmentDisplay>,
        kind: String,
    ) {
        for ((id, def) in rawDisplays) {
            try {
                val display = DISPLAY_GSON.fromJson(def.raw, AttachmentDisplay::class.java)
                display.init()
                target[id] = display
                display.sounds?.forEach { (soundKey, sound) ->
                    registerSoundReference(sound.sound, sourceType = "attachment-display", ownerId = id, key = soundKey)
                }
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse {} display: {}", kind, id, e)
            }
        }
    }

    private fun parseBlockDisplayDefinitions(rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>) {
        for ((id, def) in rawDisplays) {
            try {
                val display = DISPLAY_GSON.fromJson(def.raw, BlockDisplay::class.java)
                display.init()
                blockDisplays[id] = display
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse block display: {}", id, e)
            }
        }
    }

    private fun openClasspathResource(path: String): InputStream? =
        TACZClientAssetManager::class.java.classLoader.getResourceAsStream(path)

    // ------ Model parsing ------

    private fun parseModel(id: ResourceLocation, json: String): ModelData? {
        val pojo = MODEL_GSON.fromJson<BedrockModelPOJO>(lenientReader(json), BedrockModelPOJO::class.java)
        val version = BedrockVersion.fromPojo(pojo) ?: run {
            TACZLegacy.logger.warn(MARKER, "Unknown bedrock format version in model {}: {}", id, pojo.formatVersion)
            return null
        }
        return ModelData(pojo, version)
    }

    // ------ Texture loading ------

    private fun registerTextures() {
        textures = assets.textures.mapValues { (_, asset) -> PackTexture.register("pack", asset) }
        guiSlotTextures = assets.textures.filterKeys(::isAttachmentSlotTexture)
            .mapValues { (_, asset) -> PackTexture.register("pack_gui_slot", asset, ::buildGuiSlotThumbnail) }
    }

    private fun isAttachmentSlotTexture(id: ResourceLocation): Boolean = id.path.startsWith("attachment/slot/")

    private fun buildGuiSlotThumbnail(source: BufferedImage): BufferedImage {
        val bled = bleedTransparentPixelRgb(source)
        val thumbnail = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        val graphics = thumbnail.createGraphics()
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED)
        graphics.drawImage(bled, 0, 0, 16, 16, null)
        graphics.dispose()
        return bleedTransparentPixelRgb(thumbnail)
    }

    private fun bleedTransparentPixelRgb(source: BufferedImage): BufferedImage {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        val visited = BooleanArray(width * height)
        val queue = ArrayDeque<Int>()

        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val argb = source.getRGB(x, y)
                pixels[index] = argb
                if (((argb ushr 24) and 0xFF) > 0) {
                    visited[index] = true
                    queue.addLast(index)
                }
            }
        }

        while (!queue.isEmpty()) {
            val index = queue.removeFirst()
            val x = index % width
            val y = index / width
            val rgb = pixels[index] and 0x00FFFFFF

            if (x > 0) {
                val left = index - 1
                if (!visited[left]) {
                    visited[left] = true
                    pixels[left] = rgb
                    queue.addLast(left)
                }
            }
            if (x + 1 < width) {
                val right = index + 1
                if (!visited[right]) {
                    visited[right] = true
                    pixels[right] = rgb
                    queue.addLast(right)
                }
            }
            if (y > 0) {
                val up = index - width
                if (!visited[up]) {
                    visited[up] = true
                    pixels[up] = rgb
                    queue.addLast(up)
                }
            }
            if (y + 1 < height) {
                val down = index + width
                if (!visited[down]) {
                    visited[down] = true
                    pixels[down] = rgb
                    queue.addLast(down)
                }
            }
        }

        val result = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        result.setRGB(0, 0, width, height, pixels, 0, width)
        return result
    }

    // ------ Animation parsing ------

    /** 动画里用到的声音要先列入声音清单；文件较多，分到几个线程里读 */
    private fun scanAnimationSounds() {
        val scanned = assets.animations.entries.filterNot { isGltf(it.value) }.parallelStream()
            .map { (id, asset) -> id to readAsset(asset) { AnimationSoundScanner.scan(it.readText()) ?: emptyList<AnimationSoundScanner.Sound>().also { warnNoAnimations(id) } } }
            .collect(Collectors.toList())
        scanned.forEach { (id, sounds) ->
            sounds.orEmpty().forEach { sound ->
                registerSoundReference(
                    soundId = ResourceLocation(sound.effect),
                    sourceType = "animation-keyframe",
                    ownerId = id,
                    key = "${sound.animation}@${sound.time.toDoubleOrNull() ?: sound.time}",
                )
            }
        }
    }

    private fun warnNoAnimations(id: ResourceLocation) = TACZLegacy.logger.warn(MARKER, "Animation file has no animations: {}", id)

    private fun resolveAnimationBufferPath(id: ResourceLocation, uri: String): String {
        val normalized = uri.replace('\\', '/').removePrefix("./")
        if (normalized.contains(':')) {
            val resource = ResourceLocation(normalized)
            return "assets/${resource.namespace}/animations/${resource.path}"
        }
        val baseDir = id.path.substringBeforeLast('/', "")
        val resolved = if (baseDir.isEmpty()) normalized else "$baseDir/$normalized"
        return "assets/${id.namespace}/animations/$resolved"
    }

    // ------ Script loading ------

    /** 脚本之间用 require 互相引用，所以先读出全部源码，加载顺序不影响结果 */
    private fun loadScripts() {
        val sources = LinkedHashMap<ResourceLocation, String>()
        assets.scripts.forEach { (id, asset) -> readAsset(asset, PackAsset::readText)?.let { sources[id] = it } }
        val loader = GunPackScriptLoader(sources) { globals -> luaLibraries.forEach { it.install(globals) } }
        val loaded = LinkedHashMap<ResourceLocation, LuaTable>()
        for (id in sources.keys) {
            try {
                val script = loader.load(id) ?: continue
                // 有些脚本通过 self / this 而不是全局变量访问常量
                luaLibraries.forEach { it.install(script) }
                loaded[id] = script
            } catch (error: LuaError) {
                TACZLegacy.logger.warn(MARKER, "Failed to load script {}: {}", id, error.message)
            }
        }
        scripts = loaded
    }
}
