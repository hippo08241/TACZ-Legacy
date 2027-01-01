package com.tacz.legacy.addon.scope

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.addon.AddonConfigValues
import com.tacz.legacy.addon.AddonDefinition
import com.tacz.legacy.common.config.BooleanOption
import com.tacz.legacy.common.config.FloatOption
import com.tacz.legacy.common.config.IntOption
import com.tacz.legacy.common.config.StringListOption
import net.minecraft.util.ResourceLocation

/** 조준할 때 화면 전체가 아니라 조준경 렌즈 안만 확대하는 에드온의 설정. 모두 화면에만 영향을 주므로 각자의 파일을 따른다 */
internal class ScopePipConfig {
    var enabled: Boolean = false
    var resolution: Int = 1024
    var updateInterval: Int = 1
    var minimumZoom: Double = 1.5
    var opticScale: Double = 1.85

    /** 렌즈 바깥의 배율. 0이면 총의 기계식 조준 배율(1배 이하면 1.25배) */
    var surroundingZoom: Double = 0.0

    /** 조준했을 때 총 모델의 시야각. 0이면 건팩의 값 */
    var modelFov: Double = 0.0
    var particles: Boolean = true
    var weather: Boolean = true
    var mouseWheelZoom: Boolean = true
    var requireAlt: Boolean = false
    var zoomMessage: Boolean = true
    var scopes: List<String> = listOf("tacz:scope_lpvo_1_6 lpvo=true min=1 max=6 clicks=3")

    @Volatile
    private var parsedScopes: Pair<List<String>, Map<ResourceLocation, ScopeSettings>>? = null

    /** [scopes]에 적은 조준경별 값. 목록이 바뀌면 다시 읽는다 */
    fun settingsOf(scope: ResourceLocation): ScopeSettings {
        val parsed = parsedScopes?.takeIf { it.first === scopes } ?: (scopes to scopes.mapNotNull(ScopeSettings::parse).toMap()).also { parsedScopes = it }
        return parsed.second[scope] ?: ScopeSettings.defaultOf(scope)
    }

    internal companion object {
        private const val ID: String = "scope"

        val DEFINITION: AddonDefinition<ScopePipConfig> = AddonDefinition(
            ID,
            "Scopes Overhaul: when aiming, only the picture inside the lens of a scope is magnified. Only changes what you see.",
            AddonConfigValues::scope,
            synced = emptyList(),
            local = listOf(
                BooleanOption("Enabled", ID, "Enable this add-on. It does nothing while a shader pack is in use.", ScopePipConfig::enabled),
                IntOption("Resolution", ID, "Width and height of the picture in the lens, in pixels. Lower it for more FPS.", ScopePipConfig::resolution, 128, 4096),
                IntOption("UpdateInterval", ID, "Draw the picture in the lens only every this many frames. Raise it for more FPS.", ScopePipConfig::updateInterval, 1, 10),
                FloatOption("MinimumZoom", ID, "Scopes and sights with a lower zoom than this magnify the whole screen as usual.", ScopePipConfig::minimumZoom, 1f, 20f),
                FloatOption("OpticScale", ID, "Strength of the magnification in the lens: 1 + (zoom - 1) * OpticScale.", ScopePipConfig::opticScale, 0.1f, 10f),
                FloatOption(
                    "SurroundingZoom", ID,
                    "Zoom of the world around the lens. 0: the iron sight zoom of the gun, but at least 1.25.",
                    ScopePipConfig::surroundingZoom, 0f, 10f,
                ),
                FloatOption("ModelFov", ID, "Field of view of the gun model while aiming through the lens. 0: the value of the gun pack.", ScopePipConfig::modelFov, 0f, 120f),
                BooleanOption("Particles", ID, "Draw particles in the lens.", ScopePipConfig::particles),
                BooleanOption("Weather", ID, "Draw rain, snow and clouds in the lens.", ScopePipConfig::weather),
                BooleanOption("MouseWheelZoom", ID, "Change the zoom of variable scopes with the mouse wheel while aiming.", ScopePipConfig::mouseWheelZoom),
                BooleanOption("RequireAlt", ID, "The mouse wheel only changes the zoom while Alt is held.", ScopePipConfig::requireAlt),
                BooleanOption("ZoomMessage", ID, "Show the zoom when it changes.", ScopePipConfig::zoomMessage),
                StringListOption(
                    "Scopes", ID,
                    "Values for single scopes. Each line: the attachment id, then name=value pairs: lpvo (variable zoom), min, max, clicks (steps from min to max), " +
                        "scale (OpticScale), fov (ModelFov). Scopes with lpvo in their id are variable without an entry.",
                    ScopePipConfig::scopes,
                ),
            ),
        )
    }
}

/** 조준경 하나의 값. null은 전체 설정이나 건팩의 배율을 따른다 */
internal class ScopeSettings(
    val variable: Boolean,
    val minZoom: Float? = null,
    val maxZoom: Float? = null,
    val clicks: Int = DEFAULT_CLICKS,
    val opticScale: Float? = null,
    val modelFov: Float? = null,
) {
    companion object {
        const val DEFAULT_CLICKS: Int = 3

        fun defaultOf(scope: ResourceLocation): ScopeSettings = ScopeSettings(variable = "lpvo" in scope.path)

        /** `ID 이름=값 …` 한 줄. 틀린 줄은 기록하고 건너뛴다 */
        fun parse(line: String): Pair<ResourceLocation, ScopeSettings>? {
            val parts = line.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
            if (parts.isEmpty()) {
                return null
            }
            try {
                val id = ResourceLocation(parts.first().lowercase())
                val values = parts.drop(1).associate { it.substringBefore('=').lowercase() to it.substringAfter('=', "") }
                fun number(name: String): Float? = values[name]?.toFloat()?.also { require(it.isFinite() && it >= 0f) { "$name=$it" } }
                return id to ScopeSettings(
                    variable = values["lpvo"]?.toBoolean() ?: defaultOf(id).variable,
                    minZoom = number("min")?.takeIf { it > 0f },
                    maxZoom = number("max")?.takeIf { it > 0f },
                    clicks = number("clicks")?.toInt()?.coerceAtLeast(1) ?: DEFAULT_CLICKS,
                    opticScale = number("scale")?.takeIf { it > 0f },
                    modelFov = number("fov")?.takeIf { it > 0f },
                )
            } catch (exception: RuntimeException) {
                TACZLegacy.logger.warn("Ignored the scope settings '{}': {}", line, exception.message)
                return null
            }
        }
    }
}
