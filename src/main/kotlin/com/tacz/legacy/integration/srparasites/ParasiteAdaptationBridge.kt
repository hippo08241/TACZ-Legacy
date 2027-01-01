package com.tacz.legacy.integration.srparasites

import java.lang.reflect.Method
import net.minecraft.entity.Entity

/** 访问对方的类，只能由 [ParasiteAdaptationCompat] 调用。jar 有一百多 MB，只用到两个公开方法，所以用反射而不加编译依赖 */
internal object ParasiteAdaptationBridge {
    class Adaptation(val names: MutableList<String>, val points: MutableList<Int>)

    private const val PACKAGE: String = "com.dhanantry.scapeandrunparasites.entity.ai"

    private val parasite: Class<*>
    private val names: Method
    private val points: Method

    init {
        try {
            parasite = load("$PACKAGE.misc.EntityPMalleable") ?: load("$PACKAGE.EntityPMalleable") ?: throw ClassNotFoundException("EntityPMalleable")
            names = parasite.getMethod("getResistanceS")
            points = parasite.getMethod("getResistanceI")
        } catch (e: ReflectiveOperationException) {
            throw LinkageError("Unknown Scape and Run: Parasites version", e)
        }
    }

    /** 会适应伤害的寄生体返回它正在使用的列表（修改会直接生效），其他实体返回 null */
    @Suppress("UNCHECKED_CAST")
    fun adaptationOf(entity: Entity): Adaptation? {
        if (!parasite.isInstance(entity)) {
            return null
        }
        return Adaptation(names.invoke(entity) as MutableList<String>, points.invoke(entity) as MutableList<Int>)
    }

    private fun load(name: String): Class<*>? = try {
        Class.forName(name)
    } catch (_: ClassNotFoundException) {
        null
    }
}
