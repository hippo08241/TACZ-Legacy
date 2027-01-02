package com.tacz.legacy.addon.durability

import com.google.gson.JsonParser
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.GunPropertyCache
import com.tacz.legacy.common.resource.TACZPackAccumulator
import com.tacz.legacy.common.resource.TACZPackEntryType
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DurabilityProfileTest {
    private val config: DurabilityConfig get() = LegacyConfigManager.addons.durability
    private val defaults = DurabilityConfig()

    private fun gun(type: String): List<Triple<TACZPackEntryType, ResourceLocation, String>> = listOf(
        Triple(TACZPackEntryType.GUN_INDEX, ResourceLocation("tacz", type), """{"data":"tacz:data","type":"$type","display":"tacz:d"}"""),
    )

    private fun snapshot(vararg files: Pair<ResourceLocation, String>): TACZRuntimeSnapshot = TACZPackAccumulator().apply {
        accept(TACZPackEntryType.GUN_DATA, ResourceLocation("tacz", "data"), """{"ammo":"tacz:a","rpm":600}""")
        defaults.guns.keys.flatMap(::gun).forEach { (type, id, text) -> accept(type, id, text) }
        accept(TACZPackEntryType.GUN_INDEX, ResourceLocation("tacz", "minigun"), """{"data":"tacz:data","type":"mg","display":"tacz:d"}""")
        files.forEach { (id, text) -> accept(TACZPackEntryType.ADDON_DURABILITY, id, text) }
    }.build()

    private fun install(vararg files: Pair<ResourceLocation, String>) {
        config.enabled = true
        TACZGunPackRuntimeRegistry.applyRemoteData(snapshot(*files))
        DurabilityProfiles.reload()
    }

    @After
    fun tearDown() {
        config.enabled = false
        config.overrides = defaults.overrides
        config.usePackValues = true
        config.guns.getValue("rifle").maxDurability = defaults.guns.getValue("rifle").maxDurability
        TACZGunPackRuntimeRegistry.clearForTests()
        DurabilityProfiles.reload()
    }

    private fun profile(name: String): DurabilityProfile? = DurabilityProfiles.ofGun(ResourceLocation("tacz", name))

    @Test
    fun `the value of the gun type is used and single guns can differ`() {
        install()
        val rifle = profile("rifle")!!
        assertEquals(1000, rifle.maxDurability)
        assertEquals(8, rifle.repairCost)
        assertTrue(rifle.jam)
        assertEquals(3, rifle.stats.size)
        val minigun = profile("minigun")!!
        assertEquals(2000, minigun.maxDurability)
        assertFalse(minigun.jam)
        assertEquals(0.5f, minigun.stats.first().maxReduction)
        assertNull(profile("unknown"))
    }

    @Test
    fun `a pack file replaces the type and an override replaces the file`() {
        install(
            ResourceLocation("gundb", "rifle") to """{"MaxDurability":10,"Jam":true,"JamChance":0.5,"Stats":[{"Type":["Damage","ADS"],"ReductionThreshold":0.5,"MaxReduction":0.25}]}""",
            ResourceLocation("mypack", "rifle") to """{"MaxDurability":20,"Stats":[{"Type":"RPM","ReductionThreshold":0.5,"MaxReduction":0.25}]}""",
            ResourceLocation("gundb", "tacz/minigun") to """{"enabled":false}""",
            ResourceLocation("gundb", "tacz/smg") to """{"enabled":false}""",
        )
        assertEquals(20, profile("rifle")!!.maxDurability)
        assertEquals(setOf(WornStat.RPM), profile("rifle")!!.stats.single().stats)
        // 설정의 개별 값에 MaxDurability가 있으므로 꺼 놓은 파일보다 앞선다
        assertEquals(2000, profile("minigun")!!.maxDurability)
        assertNull(profile("smg"))
        config.usePackValues = false
        DurabilityProfiles.reload()
        assertEquals(1000, profile("rifle")!!.maxDurability)
        assertNotNull(profile("smg"))
    }

    @Test
    fun `zero durability turns it off for a type`() {
        config.guns.getValue("rifle").maxDurability = 0
        install()
        assertNull(profile("rifle"))
    }

    @Test
    fun `json files of the original are read`() {
        val fields = DurabilityProfiles.fieldsOf(
            JsonParser().parse("""{"RepairItem":"#forge:ingots/iron","MaxDurability":600,"Jam":true,"RepairCost":16,"XpCost":1.5,"Stats":[{"Type":"RPM","ReductionThreshold":0.8,"MaxReduction":0.75}]}""").asJsonObject,
        )
        assertEquals("#forge:ingots/iron", fields["repairitem"])
        assertEquals("RPM:0.8:0.75", fields["stats"])
    }

    @Test
    fun `performance and jamming follow the original curves`() {
        val reduction = StatReduction(setOf(WornStat.DAMAGE), 0.8f, 0.4f)
        assertEquals(1f, reduction.factor(1f), 1e-6f)
        assertEquals(1f, reduction.factor(0.8f), 1e-6f)
        assertEquals(0.8f, reduction.factor(0.4f), 1e-6f)
        assertEquals(0.6f, reduction.factor(0f), 1e-6f)
        val profile = DurabilityProfile(100, "", 4, 0.25f, false, true, 0.2f, 0.85f, emptyList())
        assertEquals(0f, profile.jamChance(0.85f), 1e-6f)
        assertEquals(0.05f, profile.jamChance(0.425f), 1e-6f)
        assertEquals(0.2f, profile.jamChance(0f), 1e-6f)
    }

    @Test
    fun `a repair uses only the items it needs`() {
        val profile = DurabilityProfile(1000, "", 8, 1f, false, true, 0.2f, 0.85f, emptyList())
        val partial = DurabilityEvents.repair(damage = 300, available = 64, profile = profile)
        assertEquals(listOf(0, 3, 3), listOf(partial.damage, partial.used, partial.cost))
        val short = DurabilityEvents.repair(damage = 1000, available = 2, profile = profile)
        assertEquals(listOf(750, 2, 2), listOf(short.damage, short.used, short.cost))
    }

    @Test
    fun `worn guns get slower and less accurate`() {
        Bootstrap.register()
        val gun = LegacyItems.MODERN_KINETIC_GUN
        val stack = ItemStack(gun)
        gun.setGunId(stack, ResourceLocation("tacz", "rifle"))
        install()
        val profile = profile("rifle")!!
        val base = GunPropertyCache.of(stack)!!
        assertEquals(600, base.rpm)
        stack.itemDamage = profile.maxDurability
        assertEquals(profile.maxDurability, stack.itemDamage)
        assertEquals(0, stack.metadata)
        assertTrue(stack.isItemDamaged)
        val worn = GunPropertyCache.of(stack)!!
        assertEquals(360, worn.rpm)
        assertEquals(base.aimTimeS / 0.35f, worn.aimTimeS, 1e-3f)
        assertEquals(base.inaccuracy.getValue("stand") / 0.6f, worn.inaccuracy.getValue("stand"), 1e-3f)
        assertEquals(GunDurability.Blocked.BROKEN, GunDurability.blocked(stack))
        assertEquals(1.65f, GunDurability.recoilMultiplier(stack, gun), 1e-3f)
        config.enabled = false
        assertEquals(600, GunPropertyCache.of(stack)!!.rpm)
        assertEquals(0, stack.itemDamage)
        assertFalse(stack.isItemStackDamageable)
        assertNull(GunDurability.blocked(stack))
    }

    /** 잘못된 파일은 설정의 종류별 값을 쓰고, 총을 쓸 때마다 예외가 나면 안 된다 */
    @Test
    fun `an invalid pack file falls back to the configured values`() {
        val configured = defaults.guns.getValue("rifle").maxDurability
        for (text in listOf(
            """{"Stats":["x"]}""",
            """{"Stats":[{"ReductionThreshold":0.5,"MaxReduction":0.2}]}""",
            """{"Stats":[{"Type":"DAMAGE"}]}""",
            """{"enabled":{}}""",
        )) {
            install(ResourceLocation("gundb", "rifle") to text)
            assertEquals(text, configured, profile("rifle")!!.maxDurability)
        }
        install(ResourceLocation("gundb", "rifle") to """{"enabled":null,"MaxDurability":900}""")
        assertEquals(900, profile("rifle")!!.maxDurability)
    }
}
