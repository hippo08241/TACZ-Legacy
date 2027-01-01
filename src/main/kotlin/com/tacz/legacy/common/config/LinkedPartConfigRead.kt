package com.tacz.legacy.common.config

import com.tacz.legacy.TACZLegacy
import java.lang.reflect.Modifier
import java.util.Optional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.world.World
import net.minecraft.world.WorldServer

/**
 * 兼容设置 LinkedPartEntityIds：由多个独立实体连成的一只生物（例如每一节都是一个实体的蠕虫）。
 *
 * 每行写“实体 ID=成员名”。成员是那个实体的字段或无参方法，给出它前面（所属）的实体，
 * 可以直接是实体，也可以是 UUID 或实体编号；最前面的一节返回 null。
 */
internal object LinkedPartConfigRead {
    private const val MAX_LINKS: Int = 64
    private val ENTRY = Regex("([a-z0-9_.-]+:[a-z0-9_./-]+)\\s*=\\s*([A-Za-z_$][A-Za-z0-9_$]*)", RegexOption.IGNORE_CASE)

    /** 实体 ID → 成员名 */
    @Volatile
    private var members: Map<String, String> = parse(CompatConfigValues().linkedPartEntityIds)

    /** 按实体类缓存的读取方法，没有这个成员时为 empty */
    private val readers: MutableMap<Class<*>, Optional<(Entity) -> Any?>> = ConcurrentHashMap()

    internal fun reload(lines: List<String>) {
        members = parse(lines)
        readers.clear()
    }

    /** 沿着连接找到最前面的实体；不在设置里的实体返回自身 */
    internal fun headOf(entity: Entity): Entity {
        var current = entity
        repeat(MAX_LINKS) {
            val next = previousOf(current) ?: return current
            if (next === entity || next === current) {
                return current
            }
            current = next
        }
        return current
    }

    private fun previousOf(entity: Entity): Entity? {
        if (members.isEmpty()) {
            return null
        }
        val member = members[EntityList.getKey(entity)?.toString() ?: return null] ?: return null
        val reader = readers.computeIfAbsent(entity.javaClass) { Optional.ofNullable(findReader(it, member)) }.orElse(null) ?: return null
        val value = try {
            reader(entity)
        } catch (e: ReflectiveOperationException) {
            null
        } catch (e: RuntimeException) {
            null
        }
        return when (value) {
            is Entity -> value
            is UUID -> byUuid(entity.world, value)
            is Int -> entity.world.getEntityByID(value)
            else -> null
        }
    }

    private fun byUuid(world: World, id: UUID): Entity? =
        if (world is WorldServer) world.getEntityFromUuid(id) else world.loadedEntityList.firstOrNull { it.uniqueID == id }

    /** 在 [type] 及其父类中查找名为 [member] 的字段或无参方法，类型必须能表示一个实体 */
    internal fun findReader(type: Class<*>, member: String): ((Entity) -> Any?)? {
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            try {
                current.declaredMethods.firstOrNull { it.name == member && it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) && pointsToEntity(it.returnType) }?.let { method ->
                    method.isAccessible = true
                    return { entity -> method.invoke(entity) }
                }
                current.declaredFields.firstOrNull { it.name == member && !Modifier.isStatic(it.modifiers) && pointsToEntity(it.type) }?.let { field ->
                    field.isAccessible = true
                    return { entity -> field.get(entity) }
                }
            } catch (e: LinkageError) {
                // 对方类引用了没有安装的模组，继续查找父类
                TACZLegacy.logger.debug("Cannot inspect {}", current.name, e)
            }
            current = current.superclass
        }
        // 同一个实体 ID 在对方的旧版本里可能没有这种连接，不算错误
        TACZLegacy.logger.info("LinkedPartEntityIds: {} has no field or method named {} that gives an entity", type.name, member)
        return null
    }

    private fun pointsToEntity(type: Class<*>): Boolean =
        Entity::class.java.isAssignableFrom(type) || type.isInterface || type == UUID::class.java || type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType

    private fun parse(lines: List<String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        lines.map(String::trim).filter(String::isNotEmpty).forEach { line ->
            val match = ENTRY.matchEntire(line)
            if (match == null) {
                TACZLegacy.logger.warn("Ignored LinkedPartEntityIds entry '{}': expected entity=member, for example srparasites:pri_tozoon=getFollowing", line)
            } else {
                result[match.groupValues[1].lowercase()] = match.groupValues[2]
            }
        }
        return result
    }
}
