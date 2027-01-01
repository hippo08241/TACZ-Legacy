package com.tacz.legacy.common.entity

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.config.LinkedPartConfigRead
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.Entity
import net.minecraft.entity.boss.EntityDragon
import net.minecraft.entity.passive.EntityCow
import net.minecraft.entity.passive.EntityPig
import net.minecraft.init.Bootstrap
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.world.World
import org.junit.After
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test

class MultiPartTargetsTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    open class Base
    class Host : Base()

    /** 与寄生虫模组 EntityBody 相同的形态：直接继承基类、用 parent 字段持有本体 */
    open class BodyPart : Base() {
        @Suppress("unused")
        protected var parent: Host? = null
    }

    class SubBodyPart : BodyPart()

    class OwnedThing : Base() {
        @Suppress("unused")
        private var owner: Host? = null
    }

    class ParentNotEntity : Base() {
        @Suppress("unused")
        private var parentName: String = ""
    }

    @Test
    fun `parent field of entity type is found`() {
        val field = MultiPartTargets.findParentField(BodyPart::class.java, Base::class.java)
        assertNotNull(field)
        assertEquals("parent", field!!.name)
        val part = BodyPart()
        val host = Host()
        field.set(part, host)
        assertSame(host, field.get(part))
    }

    @Test
    fun `parent field declared in superclass is found`() {
        assertEquals("parent", MultiPartTargets.findParentField(SubBodyPart::class.java, Base::class.java)?.name)
    }

    @Test
    fun `fields not named parent or not of entity type are ignored`() {
        assertNull(MultiPartTargets.findParentField(OwnedThing::class.java, Base::class.java))
        assertNull(MultiPartTargets.findParentField(ParentNotEntity::class.java, Base::class.java))
        assertNull(MultiPartTargets.findParentField(Host::class.java, Base::class.java))
    }

    /** 기생충 모드의 EntityBody처럼 월드에 등록하지 않고 parent로 본체를 가리키는 부위 */
    private class Hitbox(world: World, @Suppress("unused") private val parent: Entity) : Entity(world) {
        override fun entityInit(): Unit = Unit
        override fun readEntityFromNBT(compound: NBTTagCompound): Unit = Unit
        override fun writeEntityToNBT(compound: NBTTagCompound): Unit = Unit
    }

    private val config get() = LegacyConfigManager.compat

    private fun dragonParts(dragon: EntityDragon): List<Entity> = dragon.parts!!.toList()

    private fun creatureOf(entity: Entity): Entity = MultiPartTargets.creatureOf(entity, MultiPartTargets.rootOf(entity))

    /** 마디가 이어진 몹 대신 돼지를 차례로 태운다. 맨 앞이 [0] */
    private fun worm(world: World, length: Int): List<EntityPig> = List(length) { EntityPig(world) }.also { segments ->
        segments.zipWithNext { front, back -> assertTrue(back.startRiding(front, true)) }
    }

    @After
    fun resetConfig() {
        config.multiPartHitOnce = true
        config.multiPartHitOnceEntityIds = listOf("srparasites:*")
        LinkedPartConfigRead.reload(config.linkedPartEntityIds)
    }

    @Test
    fun `all hitboxes of a listed mob are one creature`() {
        config.multiPartHitOnceEntityIds = listOf("minecraft:*")
        val world = TestWorld()
        val dragon = EntityDragon(world)
        assertEquals(setOf<Entity>(dragon), dragonParts(dragon).map(::creatureOf).toSet())
        val pig = EntityPig(world)
        assertEquals(listOf<Entity>(pig, pig, pig), listOf(pig, Hitbox(world, pig), Hitbox(world, pig)).map(::creatureOf))
        assertNotSame(creatureOf(pig), creatureOf(EntityPig(world)))
    }

    @Test
    fun `every hitbox of a mob which is not listed is hit separately`() {
        val world = TestWorld()
        val dragon = EntityDragon(world)
        val parts = dragonParts(dragon)
        // 기본값은 기생충 모드의 몹뿐이므로 엔더 드래곤은 원작처럼 부위마다 맞는다
        assertEquals(parts, parts.map(::creatureOf))
        val pig = EntityPig(world)
        val hitbox = Hitbox(world, pig)
        config.multiPartHitOnceEntityIds = listOf("Minecraft:Pig")
        assertSame(pig, creatureOf(hitbox))
        assertEquals(parts, parts.map(::creatureOf))
        config.multiPartHitOnce = false
        assertSame(hitbox, creatureOf(hitbox))
        // 피해를 받는 본체는 설정과 상관없이 같다
        assertSame(dragon, MultiPartTargets.rootOf(parts[0]))
    }

    @Test
    fun `linked segments count as one creature but keep their own health`() {
        val world = TestWorld()
        val worm = worm(world, 5)
        config.multiPartHitOnceEntityIds = listOf("minecraft:pig")
        assertEquals("not linked", 5, worm.map(::creatureOf).toSet().size)
        LinkedPartConfigRead.reload(listOf("broken entry", " Minecraft:Pig = getRidingEntity "))
        assertEquals(setOf<Entity>(worm.first()), worm.map(::creatureOf).toSet())
        assertEquals(worm, worm.map { MultiPartTargets.rootOf(it) })
        // 끊어지면 뒤쪽은 다른 한 마리다
        worm[2].dismountRidingEntity()
        assertEquals(listOf(worm[0], worm[0], worm[2], worm[2], worm[2]), worm.map(::creatureOf))
        config.multiPartHitOnce = false
        assertEquals(worm, worm.map(::creatureOf))
    }

    @Test
    fun `linked segments may point to each other or to a missing member`() {
        val world = TestWorld()
        val pig = EntityPig(world)
        config.multiPartHitOnceEntityIds = listOf("minecraft:*")
        LinkedPartConfigRead.reload(listOf("minecraft:pig=noSuchMember", "minecraft:cow=getHealth"))
        assertSame(pig, creatureOf(pig))
        val cow = EntityCow(world)
        assertSame(cow, creatureOf(cow))
        assertNull("only members that can give an entity", LinkedPartConfigRead.findReader(EntityPig::class.java, "setDead"))
        LinkedPartConfigRead.reload(listOf("minecraft:pig=getEntityId"))
        assertSame(pig, creatureOf(pig))
    }
}
