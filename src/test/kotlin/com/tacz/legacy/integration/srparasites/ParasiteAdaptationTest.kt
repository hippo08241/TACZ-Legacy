package com.tacz.legacy.integration.srparasites

import com.tacz.legacy.common.entity.BulletDamageSources
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.testsupport.TestPlayer
import com.tacz.legacy.testsupport.TestWorld
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.monster.EntityZombie
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.item.ItemStack
import net.minecraft.util.DamageSource
import net.minecraft.world.Explosion
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ParasiteAdaptationTest {
    private companion object {
        const val GUN_ITEM: String = "tacz:modern_kinetic_gun"
        const val NINE: String = "tacz_bullet_tacz_9mm"
        const val RIFLE: String = "tacz_bullet_tacz_556x45"
    }

    @Before
    fun setup() {
        Bootstrap.register()
    }

    /** SRP의 EntityPMalleable이 적응을 찾고 배우는 방법 */
    private class Parasite(private val cap: Int = 10) {
        val names = ArrayList<String>()
        val points = ArrayList<Int>()

        val learned: Map<String, Int> get() = names.zip(points).toMap()

        fun adapt(name: String): Int {
            val index = names.indexOf(name)
            if (index >= 0) {
                points[index] = points[index] + 1
            } else if (names.size < cap) {
                names += name
                points += 1
            }
            return names.indexOf(name).let { if (it < 0) 0 else points[it] }
        }

        /** @param lookup 이 버전의 SRP가 실제로 찾는 이름 */
        fun shot(name: String, lookup: String): Int {
            val borrowed = BorrowedAdaptation(names, points, name, setOf(GUN_ITEM) - name)
            val result = adapt(lookup)
            borrowed.giveBack()
            borrowed.giveBack()
            return result
        }
    }

    @Test
    fun `versions that look up the held item still learn each name separately`() {
        val parasite = Parasite()
        repeat(3) { parasite.shot(NINE, GUN_ITEM) }
        assertEquals("another ammo starts from nothing", 1, parasite.shot(RIFLE, GUN_ITEM))
        assertEquals(4, parasite.shot(NINE, GUN_ITEM))
        assertEquals(mapOf(NINE to 4, RIFLE to 1), parasite.learned)
    }

    @Test
    fun `versions that look up the damage type give the same result`() {
        val parasite = Parasite()
        repeat(3) { parasite.shot(NINE, NINE) }
        assertEquals(1, parasite.shot(RIFLE, RIFLE))
        assertEquals(mapOf(NINE to 3, RIFLE to 1), parasite.learned)
    }

    @Test
    fun `adaptation to the held item itself is kept aside`() {
        val parasite = Parasite()
        repeat(5) { parasite.adapt(GUN_ITEM) }
        assertEquals("gun melee does not count for bullets", 1, parasite.shot(NINE, GUN_ITEM))
        assertEquals(mapOf(GUN_ITEM to 5, NINE to 1), parasite.learned)
    }

    @Test
    fun `the limit on different damage types still applies`() {
        val parasite = Parasite(cap = 2)
        parasite.adapt("minecraft:iron_sword")
        parasite.shot(NINE, GUN_ITEM)
        assertEquals(0, parasite.shot(RIFLE, GUN_ITEM))
        assertEquals("a known name still grows when the list is full", 2, parasite.shot(NINE, GUN_ITEM))
        assertEquals(mapOf("minecraft:iron_sword" to 1, NINE to 2), parasite.learned)
    }

    @Test
    fun `nothing is learned when the parasite does not learn`() {
        val parasite = Parasite()
        BorrowedAdaptation(parasite.names, parasite.points, NINE, setOf(GUN_ITEM)).giveBack()
        assertEquals(emptyMap<String, Int>(), parasite.learned)
    }

    @Test
    fun `names cover the held item and the damage type but leave other mobs alone`() {
        val world = TestWorld()
        val player = TestPlayer(world)
        val bullet = EntityKineticBullet(world)
        fun bulletFrom(owner: EntityLivingBase?, direct: Boolean = false): DamageSource =
            BulletDamageSources.create(NINE, bullet, owner, ignoreArmor = false, directFromOwner = direct)

        player.setItemStackToSlot(EntityEquipmentSlot.MAINHAND, ItemStack(Items.IRON_SWORD))
        for (direct in listOf(false, true)) {
            assertEquals(setOf("minecraft:iron_sword", NINE), ParasiteAdaptationCompat.namesSrpMayUse(bulletFrom(player, direct)))
        }
        player.setItemStackToSlot(EntityEquipmentSlot.MAINHAND, ItemStack.EMPTY)
        assertEquals(setOf("minecraft:air", NINE), ParasiteAdaptationCompat.namesSrpMayUse(bulletFrom(player)))
        assertEquals(setOf(NINE), ParasiteAdaptationCompat.namesSrpMayUse(bulletFrom(null)))
        assertEquals(emptySet<String>(), ParasiteAdaptationCompat.namesSrpMayUse(bulletFrom(EntityZombie(world))))

        val explosion = DamageSource.causeExplosionDamage(Explosion(world, player, 0.0, 0.0, 0.0, 1f, false, false))
        assertEquals(setOf("minecraft:air", "explosion.player"), ParasiteAdaptationCompat.namesSrpMayUse(explosion))
    }
}
