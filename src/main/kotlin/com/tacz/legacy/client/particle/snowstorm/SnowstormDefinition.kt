package com.tacz.legacy.client.particle.snowstorm

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.client.particle.molang.MolangExpression
import net.minecraft.util.ResourceLocation

/**
 * Bedrock/Snowstorm 粒子定义（`particle_definitions/<id>.particle.json`）的精简版，
 * 只覆盖上游 SBM 运行时里枪械效果会用到的组件；未知组件忽略。
 */
public class SnowstormDefinition(
    public val identifier: ResourceLocation,
    public val material: Material,
    /** 已展开为 `textures/...png` 的路径；为 null 时不渲染 */
    public val texture: ResourceLocation?,
    public val emitter: EmitterConfig,
    public val particle: ParticleConfig,
) {
    public enum class Material {
        PARTICLES_OPAQUE, PARTICLES_ALPHA, PARTICLES_BLEND, PARTICLES_ADD, ENERGY_SWIRL, PARTICLES_EMISSIVE;

        /** 叠加混合（不写深度） */
        public val additive: Boolean get() = this == PARTICLES_ADD || this == ENERGY_SWIRL || this == PARTICLES_EMISSIVE

        public companion object {
            public fun parse(raw: String?): Material = when (raw?.lowercase()) {
                "particles_opaque" -> PARTICLES_OPAQUE
                "particles_blend" -> PARTICLES_BLEND
                "particles_add" -> PARTICLES_ADD
                "energy_swirl" -> ENERGY_SWIRL
                "particles_emissive" -> PARTICLES_EMISSIVE
                else -> PARTICLES_ALPHA
            }
        }
    }

    public class LocalSpace(public val position: Boolean, public val rotation: Boolean, public val velocity: Boolean)

    /** SBM 扩展 `sbm:fp_emitter_local_space`：第一人称发射器的局部空间与是否投递到世界 */
    public class FpLocalSpace(
        public val position: Boolean,
        public val rotation: Boolean,
        public val velocity: Boolean,
        public val toWorld: Boolean,
    )

    public sealed class Rate {
        public class Instant(public val count: MolangExpression) : Rate()
        public class Steady(public val spawnRate: MolangExpression, public val maxParticles: MolangExpression) : Rate()
    }

    public sealed class Lifetime {
        public class Once(public val activeTime: MolangExpression) : Lifetime()
        public class Looping(public val activeTime: MolangExpression, public val sleepTime: MolangExpression) : Lifetime()
        public class Expression(public val activation: MolangExpression, public val expiration: MolangExpression) : Lifetime()
    }

    public enum class ShapeKind { POINT, SPHERE, BOX, DISC }

    public enum class DirectionMode { OUTWARDS, INWARDS, CUSTOM }

    public class Shape(
        public val kind: ShapeKind,
        public val offset: Array<MolangExpression>,
        public val radius: MolangExpression,
        public val halfDimensions: Array<MolangExpression>,
        /** disc 平面法线，null 表示 y 轴 */
        public val planeNormal: Array<MolangExpression>?,
        public val surfaceOnly: Boolean,
        public val directionMode: DirectionMode,
        public val direction: Array<MolangExpression>?,
    )

    public class EmitterConfig(
        public val localSpace: LocalSpace?,
        public val fpLocalSpace: FpLocalSpace?,
        public val creationExpression: MolangExpression?,
        public val perUpdateExpression: MolangExpression?,
        public val rate: Rate?,
        public val lifetime: Lifetime,
        public val shape: Shape?,
    )

    public enum class FacingMode { ROTATE_XYZ, ROTATE_Y, LOOKAT_XYZ, LOOKAT_Y, DIRECTION_X, DIRECTION_Y, DIRECTION_Z, EMITTER_TRANSFORM_XY, EMITTER_TRANSFORM_XZ, EMITTER_TRANSFORM_YZ, LOOKAT_DIRECTION }

    public class Flipbook(
        public val baseUv: Array<MolangExpression>,
        public val sizeUv: Array<MolangExpression>,
        public val stepUv: Array<MolangExpression>,
        public val framesPerSecond: Float,
        public val maxFrame: MolangExpression,
        public val stretchToLifetime: Boolean,
        public val loop: Boolean,
    )

    public class Billboard(
        public val size: Array<MolangExpression>,
        public val facingMode: FacingMode,
        public val textureWidth: Int,
        public val textureHeight: Int,
        /** 静态 UV：u, v, w, h（像素） */
        public val uv: Array<MolangExpression>?,
        public val flipbook: Flipbook?,
    ) {
        public val dynamic: Boolean get() = flipbook != null || !size[0].isConstant || !size[1].isConstant
    }

    public sealed class Tinting {
        public class Static(public val color: Array<MolangExpression>) : Tinting()
        public class Gradient(
            public val interpolant: MolangExpression,
            public val stops: FloatArray,
            public val colors: Array<Array<MolangExpression>>,
        ) : Tinting()
    }

    public class Motion(
        public val linearAcceleration: Array<MolangExpression>?,
        public val linearDrag: MolangExpression?,
        public val rotationAcceleration: MolangExpression?,
        public val rotationDrag: MolangExpression?,
    )

    public class ParticleConfig(
        public val perUpdateExpression: MolangExpression?,
        public val maxLifetime: MolangExpression,
        public val expirationExpression: MolangExpression?,
        /** 标量初速度（沿发射方向） */
        public val initialSpeed: MolangExpression?,
        /** 向量初速度 */
        public val initialVelocity: Array<MolangExpression>?,
        public val initialRotation: MolangExpression?,
        public val initialRotationRate: MolangExpression?,
        public val motion: Motion?,
        public val billboard: Billboard?,
        public val tinting: Tinting?,
        public val environmentLighting: Boolean,
    )

    public companion object {
        /** @throws IllegalArgumentException 结构不合法 */
        @JvmStatic
        public fun parse(root: JsonObject, fallbackId: ResourceLocation): SnowstormDefinition {
            val effect = root.getAsJsonObject("particle_effect") ?: throw IllegalArgumentException("missing particle_effect")
            val description = effect.getAsJsonObject("description") ?: JsonObject()
            val identifier = description.get("identifier")?.takeIf { it.isJsonPrimitive }?.asString
                ?.let { runCatching { ResourceLocation(it) }.getOrNull() } ?: fallbackId
            val renderParams = description.getAsJsonObject("basic_render_parameters") ?: JsonObject()
            val material = Material.parse(renderParams.get("material")?.takeIf { it.isJsonPrimitive }?.asString)
            val texture = renderParams.get("texture")?.takeIf { it.isJsonPrimitive }?.asString?.let(::expandTexture)
            val components = effect.getAsJsonObject("components") ?: JsonObject()
            return SnowstormDefinition(identifier, material, texture, parseEmitter(components), parseParticle(components))
        }

        /** `tacz:particle/flash_strip` → `tacz:textures/particle/flash_strip.png`（已是 textures/ 开头则只补扩展名） */
        internal fun expandTexture(raw: String): ResourceLocation? {
            val location = runCatching { ResourceLocation(raw) }.getOrNull() ?: return null
            var path = location.path
            if (!path.startsWith("textures/")) path = "textures/$path"
            if (!path.endsWith(".png")) path = "$path.png"
            return ResourceLocation(location.namespace, path)
        }

        private fun parseEmitter(c: JsonObject): EmitterConfig {
            val localSpace = c.obj("minecraft:emitter_local_space")?.let {
                LocalSpace(it.bool("position"), it.bool("rotation"), it.bool("velocity"))
            }
            val fpLocalSpace = c.obj("sbm:fp_emitter_local_space")?.let {
                FpLocalSpace(it.bool("position"), it.bool("rotation"), it.bool("velocity"), it.bool("to_world"))
            }
            val init = c.obj("minecraft:emitter_initialization")
            val rate: Rate? = c.obj("minecraft:emitter_rate_instant")?.let { Rate.Instant(it.expr("num_particles", "10")) }
                ?: c.obj("minecraft:emitter_rate_steady")?.let { Rate.Steady(it.expr("spawn_rate", "1"), it.expr("max_particles", "50")) }
            val lifetime: Lifetime = c.obj("minecraft:emitter_lifetime_once")?.let { Lifetime.Once(it.expr("active_time", "10")) }
                ?: c.obj("minecraft:emitter_lifetime_looping")?.let { Lifetime.Looping(it.expr("active_time", "10"), it.expr("sleep_time", "0")) }
                ?: c.obj("minecraft:emitter_lifetime_expression")?.let { Lifetime.Expression(it.expr("activation_expression", "1"), it.expr("expiration_expression", "0")) }
                // 缺省时避免发射器永不结束
                ?: Lifetime.Once(MolangExpression.constant(1.0))
            val shape = parseShape(c)
            return EmitterConfig(
                localSpace = localSpace,
                fpLocalSpace = fpLocalSpace,
                creationExpression = init?.optionalExpr("creation_expression"),
                perUpdateExpression = init?.optionalExpr("per_update_expression"),
                rate = rate,
                lifetime = lifetime,
                shape = shape,
            )
        }

        private fun parseShape(c: JsonObject): Shape? {
            val entries = listOf(
                "minecraft:emitter_shape_point" to ShapeKind.POINT,
                "minecraft:emitter_shape_sphere" to ShapeKind.SPHERE,
                "minecraft:emitter_shape_box" to ShapeKind.BOX,
                "minecraft:emitter_shape_disc" to ShapeKind.DISC,
            )
            for ((key, kind) in entries) {
                val obj = c.obj(key) ?: continue
                val directionElement = obj.get("direction")
                var mode = DirectionMode.OUTWARDS
                var direction: Array<MolangExpression>? = null
                if (directionElement != null && directionElement.isJsonPrimitive && directionElement.asJsonPrimitive.isString) {
                    if (directionElement.asString.equals("inwards", ignoreCase = true)) mode = DirectionMode.INWARDS
                } else if (directionElement != null && directionElement.isJsonArray) {
                    direction = vector3(directionElement.asJsonArray, "0")
                    mode = DirectionMode.CUSTOM
                }
                val planeNormal = obj.get("plane_normal")?.let { element ->
                    when {
                        element.isJsonArray -> vector3(element.asJsonArray, "0")
                        element.isJsonPrimitive && element.asString.equals("x", ignoreCase = true) -> constVector(1.0, 0.0, 0.0)
                        element.isJsonPrimitive && element.asString.equals("z", ignoreCase = true) -> constVector(0.0, 0.0, 1.0)
                        else -> null
                    }
                }
                return Shape(
                    kind = kind,
                    offset = obj.get("offset")?.takeIf { it.isJsonArray }?.let { vector3(it.asJsonArray, "0") } ?: constVector(0.0, 0.0, 0.0),
                    radius = obj.expr("radius", "1"),
                    halfDimensions = obj.get("half_dimensions")?.takeIf { it.isJsonArray }?.let { vector3(it.asJsonArray, "0.5") }
                        ?: constVector(0.5, 0.5, 0.5),
                    planeNormal = planeNormal,
                    surfaceOnly = obj.bool("surface_only"),
                    directionMode = mode,
                    direction = direction,
                )
            }
            return null
        }

        private fun parseParticle(c: JsonObject): ParticleConfig {
            val init = c.obj("minecraft:particle_initialization")
            val lifetime = c.obj("minecraft:particle_lifetime_expression")
            val speedElement = c.get("minecraft:particle_initial_speed")
            var speed: MolangExpression? = null
            var velocity: Array<MolangExpression>? = null
            if (speedElement != null) {
                if (speedElement.isJsonArray) velocity = vector3(speedElement.asJsonArray, "0") else speed = exprOf(speedElement, "0")
            }
            val spin = c.obj("minecraft:particle_initial_spin")
            val motion = c.obj("minecraft:particle_motion_dynamic")?.let {
                Motion(
                    linearAcceleration = it.get("linear_acceleration")?.takeIf(JsonElement::isJsonArray)?.let { a -> vector3(a.asJsonArray, "0") },
                    linearDrag = it.optionalExpr("linear_drag_coefficient"),
                    rotationAcceleration = it.optionalExpr("rotation_acceleration"),
                    rotationDrag = it.optionalExpr("rotation_drag_coefficient"),
                )
            }
            return ParticleConfig(
                perUpdateExpression = init?.optionalExpr("per_update_expression"),
                maxLifetime = lifetime?.expr("max_lifetime", "1") ?: MolangExpression.constant(1.0),
                expirationExpression = lifetime?.optionalExpr("expiration_expression"),
                initialSpeed = speed,
                initialVelocity = velocity,
                initialRotation = spin?.optionalExpr("rotation"),
                initialRotationRate = spin?.optionalExpr("rotation_rate"),
                motion = motion,
                billboard = c.obj("minecraft:particle_appearance_billboard")?.let(::parseBillboard),
                tinting = c.get("minecraft:particle_appearance_tinting")?.takeIf { it.isJsonObject }?.asJsonObject?.let(::parseTinting),
                environmentLighting = c.has("minecraft:particle_appearance_lighting"),
            )
        }

        private fun parseBillboard(obj: JsonObject): Billboard {
            val size = obj.get("size")?.takeIf { it.isJsonArray }?.asJsonArray?.let {
                arrayOf(exprOf(it.getOrNull(0), "0.1"), exprOf(it.getOrNull(1), "0.1"))
            } ?: arrayOf(MolangExpression.constant(0.1), MolangExpression.constant(0.1))
            val mode = when (obj.get("facing_camera_mode")?.asString?.lowercase()) {
                "rotate_y" -> FacingMode.ROTATE_Y
                "lookat_xyz" -> FacingMode.LOOKAT_XYZ
                "lookat_y" -> FacingMode.LOOKAT_Y
                "lookat_direction" -> FacingMode.LOOKAT_DIRECTION
                "direction_x" -> FacingMode.DIRECTION_X
                "direction_y" -> FacingMode.DIRECTION_Y
                "direction_z" -> FacingMode.DIRECTION_Z
                "emitter_transform_xy" -> FacingMode.EMITTER_TRANSFORM_XY
                "emitter_transform_xz" -> FacingMode.EMITTER_TRANSFORM_XZ
                "emitter_transform_yz" -> FacingMode.EMITTER_TRANSFORM_YZ
                else -> FacingMode.ROTATE_XYZ
            }
            val uvObj = obj.obj("uv")
            val texW = uvObj?.get("texture_width")?.asInt ?: 1
            val texH = uvObj?.get("texture_height")?.asInt ?: 1
            var uv: Array<MolangExpression>? = null
            var flipbook: Flipbook? = null
            val fb = uvObj?.obj("flipbook")
            if (fb != null) {
                flipbook = Flipbook(
                    baseUv = vector2(fb.get("base_UV"), "0", "0"),
                    sizeUv = vector2(fb.get("size_UV"), "1", "1"),
                    stepUv = vector2(fb.get("step_UV"), "0", "0"),
                    framesPerSecond = fb.get("frames_per_second")?.asFloat ?: 1f,
                    maxFrame = fb.expr("max_frame", "1"),
                    stretchToLifetime = fb.bool("stretch_to_lifetime"),
                    loop = fb.bool("loop"),
                )
            } else if (uvObj != null && uvObj.get("uv")?.isJsonArray == true) {
                val start = vector2(uvObj.get("uv"), "0", "0")
                val size = vector2(uvObj.get("uv_size"), "1", "1")
                uv = arrayOf(start[0], start[1], size[0], size[1])
            } else {
                uv = arrayOf(MolangExpression.ZERO, MolangExpression.ZERO, MolangExpression.constant(texW.toDouble()), MolangExpression.constant(texH.toDouble()))
            }
            return Billboard(size, mode, texW, texH, uv, flipbook)
        }

        private fun parseTinting(obj: JsonObject): Tinting? {
            val color = obj.get("color") ?: return null
            if (color.isJsonObject && color.asJsonObject.has("gradient")) {
                val gradientObj = color.asJsonObject
                val interpolant = gradientObj.expr("interpolant", "0")
                val gradient = gradientObj.get("gradient")
                val stops = ArrayList<Float>()
                val colors = ArrayList<Array<MolangExpression>>()
                if (gradient.isJsonObject) {
                    gradient.asJsonObject.entrySet()
                        .mapNotNull { (key, value) -> key.toFloatOrNull()?.let { it to value } }
                        .sortedBy { it.first }
                        .forEach { (stop, value) ->
                            stops += stop
                            colors += colorOf(value)
                        }
                } else if (gradient.isJsonArray) {
                    val array = gradient.asJsonArray
                    array.forEachIndexed { index, value ->
                        stops += if (array.size() <= 1) 0f else index.toFloat() / (array.size() - 1)
                        colors += colorOf(value)
                    }
                }
                if (colors.isEmpty()) return null
                return Tinting.Gradient(interpolant, stops.toFloatArray(), colors.toTypedArray())
            }
            return Tinting.Static(colorOf(color))
        }

        private fun colorOf(element: JsonElement): Array<MolangExpression> {
            if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
                val rgba = parseHexColor(element.asString)
                return Array(4) { MolangExpression.constant(rgba[it].toDouble()) }
            }
            if (element.isJsonArray) {
                val array = element.asJsonArray
                return arrayOf(
                    exprOf(array.getOrNull(0), "1"),
                    exprOf(array.getOrNull(1), "1"),
                    exprOf(array.getOrNull(2), "1"),
                    exprOf(array.getOrNull(3), "1"),
                )
            }
            return Array(4) { MolangExpression.constant(1.0) }
        }

        /** `#AARRGGBB`（Bedrock）或 `#RRGGBB` */
        internal fun parseHexColor(raw: String): FloatArray {
            val hex = raw.removePrefix("#")
            return try {
                if (hex.length >= 8) {
                    floatArrayOf(
                        hex.substring(2, 4).toInt(16) / 255f,
                        hex.substring(4, 6).toInt(16) / 255f,
                        hex.substring(6, 8).toInt(16) / 255f,
                        hex.substring(0, 2).toInt(16) / 255f,
                    )
                } else {
                    floatArrayOf(hex.substring(0, 2).toInt(16) / 255f, hex.substring(2, 4).toInt(16) / 255f, hex.substring(4, 6).toInt(16) / 255f, 1f)
                }
            } catch (_: RuntimeException) {
                floatArrayOf(1f, 1f, 1f, 1f)
            }
        }

        private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject

        private fun JsonObject.bool(key: String): Boolean =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrDefault(false) } ?: false

        private fun JsonObject.expr(key: String, fallback: String): MolangExpression = exprOf(get(key), fallback)

        private fun JsonObject.optionalExpr(key: String): MolangExpression? = get(key)?.takeUnless { it.isJsonNull }?.let { exprOf(it, "0") }

        private fun JsonArray.getOrNull(index: Int): JsonElement? = if (index < size()) get(index) else null

        private fun exprOf(element: JsonElement?, fallback: String): MolangExpression {
            if (element == null || element.isJsonNull) return MolangExpression.parse(fallback)
            if (element.isJsonPrimitive) {
                val primitive = element.asJsonPrimitive
                if (primitive.isNumber) return MolangExpression.constant(primitive.asDouble)
                if (primitive.isBoolean) return MolangExpression.constant(if (primitive.asBoolean) 1.0 else 0.0)
                return MolangExpression.parse(primitive.asString)
            }
            return MolangExpression.parse(fallback)
        }

        private fun vector3(array: JsonArray, fallback: String): Array<MolangExpression> =
            arrayOf(exprOf(array.getOrNull(0), fallback), exprOf(array.getOrNull(1), fallback), exprOf(array.getOrNull(2), fallback))

        private fun vector2(element: JsonElement?, fallbackX: String, fallbackY: String): Array<MolangExpression> {
            val array = element?.takeIf { it.isJsonArray }?.asJsonArray
            return arrayOf(exprOf(array?.getOrNull(0), fallbackX), exprOf(array?.getOrNull(1), fallbackY))
        }

        private fun constVector(x: Double, y: Double, z: Double): Array<MolangExpression> =
            arrayOf(MolangExpression.constant(x), MolangExpression.constant(y), MolangExpression.constant(z))
    }
}
