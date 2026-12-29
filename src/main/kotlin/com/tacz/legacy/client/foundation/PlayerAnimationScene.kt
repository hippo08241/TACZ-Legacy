package com.tacz.legacy.client.foundation

import com.fuzs.aquaacrobatics.entity.Pose
import com.fuzs.aquaacrobatics.entity.player.IPlayerResizeable
import com.mojang.authlib.GameProfile
import com.mojang.authlib.minecraft.MinecraftProfileTexture
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.event.GunMeleeEvent
import com.tacz.legacy.api.event.GunReloadEvent
import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityOtherPlayerMP
import net.minecraft.client.multiplayer.WorldClient
import net.minecraft.client.network.NetworkPlayerInfo
import net.minecraft.entity.Entity
import net.minecraft.entity.passive.EntityPig
import net.minecraft.init.Items
import net.minecraft.inventory.EntityEquipmentSlot
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumHand
import net.minecraft.util.ResourceLocation
import net.minecraft.world.World
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.Loader
import net.minecraftforge.fml.common.eventhandler.Event
import net.minecraftforge.fml.relauncher.ReflectionHelper
import net.minecraftforge.fml.relauncher.Side
import java.util.Random
import java.util.UUID

/** 一个固定姿势的玩家；[freezeAt] 之后不再 tick，两边的截图停在同一时刻 */
internal class PosedPlayerSpec(
    val gun: ItemStack,
    val walk: Float = 0f,
    val sprint: Boolean = false,
    val sneak: Boolean = false,
    val aim: Boolean = false,
    val fly: Boolean = false,
    val lie: Boolean = false,
    val ride: Boolean = false,
    val armor: Boolean = false,
    val slim: Boolean = false,
    val headYaw: Float = 0f,
    val pitch: Float = 0f,
    val melee: Int = 0,
    val freezeAt: Int = 40,
    val event: ((PosedPlayer) -> Event)? = null,
)

/** 第三人称动作的对照场景：只在客户端存在的假玩家，排成一行（原作一侧的截图工具用同样的摆法） */
internal object PlayerAnimationScene {
    const val EVENT_TICK: Int = 30
    private const val FIRST_ID: Int = 900000
    private const val SPACING: Double = 1.15
    private const val DISTANCE: Double = 3.3
    private val spawned = mutableListOf<Entity>()

    /** 场景名称与摆放方法；趴下需要 Aqua Acrobatics */
    fun scenes(rifle: ItemStack, pistol: ItemStack, minigun: ItemStack): List<Pair<String, () -> Unit>> = buildList<Pair<String, () -> Unit>> {
        fun scene(name: String, yaw: Float, vararg specs: PosedPlayerSpec) = add(name to { show(yaw, *specs) })
        val fire = { it: PosedPlayer -> GunShootEvent(it, it.heldItemMainhand, Side.CLIENT) }
        val reload = { it: PosedPlayer -> GunReloadEvent(it, it.heldItemMainhand, Side.CLIENT) }
        val melee = { it: PosedPlayer -> GunMeleeEvent(it, it.heldItemMainhand, Side.CLIENT) }
        val loops = arrayOf(
            PosedPlayerSpec(rifle), PosedPlayerSpec(rifle, walk = 0.6f), PosedPlayerSpec(rifle, walk = 1f, sprint = true), PosedPlayerSpec(rifle, aim = true),
            PosedPlayerSpec(rifle, sneak = true), PosedPlayerSpec(rifle, walk = 0.4f, sneak = true), PosedPlayerSpec(rifle, walk = 0.6f, fly = true),
        )
        scene("pa_loop", 30f, *loops)
        scene("pa_loop_side", 90f, *loops)
        scene(
            "pa_guns", 30f,
            PosedPlayerSpec(pistol), PosedPlayerSpec(pistol, aim = true), PosedPlayerSpec(pistol, walk = 0.4f, sneak = true), PosedPlayerSpec(minigun),
            PosedPlayerSpec(minigun, walk = 1f, sprint = true), PosedPlayerSpec(rifle, sneak = true, armor = true), PosedPlayerSpec(rifle, slim = true),
        )
        scene(
            "pa_view", 0f,
            PosedPlayerSpec(rifle, headYaw = 60f), PosedPlayerSpec(rifle, headYaw = -60f), PosedPlayerSpec(rifle, pitch = -50f), PosedPlayerSpec(rifle, pitch = 50f),
            PosedPlayerSpec(minigun, pitch = 40f), PosedPlayerSpec(rifle, ride = true, headYaw = 40f), PosedPlayerSpec(rifle, sneak = true, headYaw = 60f, aim = true),
        )
        scene(
            "pa_once", 30f,
            PosedPlayerSpec(rifle, freezeAt = 32, event = fire), PosedPlayerSpec(rifle, aim = true, freezeAt = 32, event = fire),
            PosedPlayerSpec(rifle, freezeAt = 42, event = reload), PosedPlayerSpec(rifle, freezeAt = 60, event = reload),
            PosedPlayerSpec(rifle, melee = 0, freezeAt = 38, event = melee), PosedPlayerSpec(rifle, melee = 1, freezeAt = 38, event = melee),
            PosedPlayerSpec(rifle, melee = 2, freezeAt = 38, event = melee),
        )
        if (Loader.isModLoaded("aquaacrobatics")) {
            val lying = arrayOf(
                PosedPlayerSpec(rifle, lie = true), PosedPlayerSpec(rifle, lie = true, walk = 0.4f), PosedPlayerSpec(rifle, lie = true, aim = true),
                PosedPlayerSpec(rifle, lie = true, headYaw = 40f), PosedPlayerSpec(rifle, lie = true, pitch = -25f),
                PosedPlayerSpec(rifle, lie = true, freezeAt = 32, event = fire), PosedPlayerSpec(rifle, lie = true, freezeAt = 50, event = reload),
            )
            scene("pa_lie", 30f, *lying)
            scene("pa_lie_side", 90f, *lying)
        }
    }.let { scenes ->
        // 关闭动作后应与没有安装 PlayerAnimator 的原作相同
        scenes + scenes.map { (name, show) ->
            name.replace("pa_", "pa_off_") to { show(); LegacyConfigManager.client.enablePlayerAnimation = false }
        }
    }

    private fun show(bodyYaw: Float, vararg specs: PosedPlayerSpec) {
        clear()
        val world = Minecraft.getMinecraft().world
        val viewer = Minecraft.getMinecraft().player
        specs.forEachIndexed { index, spec ->
            val player = PosedPlayer(world, spec, bodyYaw, FIRST_ID + index)
            player.fix()
            player.setPositionAndRotation(viewer.posX + (index - (specs.size - 1) / 2.0) * SPACING, viewer.posY, viewer.posZ - DISTANCE, bodyYaw, spec.pitch)
            add(world, FIRST_ID + index, player)
            if (spec.ride) {
                val pig = EntityPig(world)
                pig.setPositionAndRotation(player.posX, player.posY, player.posZ, bodyYaw, 0f)
                pig.renderYawOffset = bodyYaw
                add(world, FIRST_ID + 100 + index, pig)
                player.startRiding(pig, true)
            }
        }
    }

    private fun add(world: WorldClient, id: Int, entity: Entity) {
        world.addEntityToWorld(id, entity)
        spawned += entity
    }

    /** 两边使用同样的皮肤才能比较第一人称的手臂 */
    fun setLocalSkin(slim: Boolean) {
        val info = Minecraft.getMinecraft().connection!!.getPlayerInfo(Minecraft.getMinecraft().player.uniqueID)
        ReflectionHelper.setPrivateValue(NetworkPlayerInfo::class.java, info, if (slim) "slim" else "default", "skinType")
        ReflectionHelper.getPrivateValue<MutableMap<MinecraftProfileTexture.Type, ResourceLocation>, NetworkPlayerInfo>(NetworkPlayerInfo::class.java, info, "playerTextures")[
            MinecraftProfileTexture.Type.SKIN,
        ] = skin(slim)
    }

    fun skin(slim: Boolean): ResourceLocation = ResourceLocation("textures/entity/${if (slim) "alex" else "steve"}.png")

    fun clear() {
        LegacyConfigManager.client.enablePlayerAnimation = true
        spawned.forEach { Minecraft.getMinecraft().world.removeEntityFromWorld(it.entityId) }
        spawned.clear()
    }
}

internal class PosedPlayer(world: World, private val spec: PosedPlayerSpec, private val bodyYaw: Float, seed: Int) :
    EntityOtherPlayerMP(world, GameProfile(UUID(0L, seed.toLong()), "posed$seed")) {
    private val fixedRandom = object : Random() {
        override fun nextInt(bound: Int): Int = spec.melee % bound
    }

    init {
        setHeldItem(EnumHand.MAIN_HAND, spec.gun)
        if (spec.armor) {
            setItemStackToSlot(EntityEquipmentSlot.HEAD, ItemStack(Items.IRON_HELMET))
            setItemStackToSlot(EntityEquipmentSlot.CHEST, ItemStack(Items.IRON_CHESTPLATE))
            setItemStackToSlot(EntityEquipmentSlot.LEGS, ItemStack(Items.IRON_LEGGINGS))
            setItemStackToSlot(EntityEquipmentSlot.FEET, ItemStack(Items.IRON_BOOTS))
        }
    }

    override fun getRNG(): Random = fixedRandom

    override fun getSkinType(): String = if (spec.slim) "slim" else "default"

    override fun getLocationSkin(): ResourceLocation = PlayerAnimationScene.skin(spec.slim)

    override fun onUpdate() {
        if (ticksExisted >= spec.freezeAt) {
            return
        }
        fix()
        super.onUpdate()
        fix()
        if (ticksExisted == PlayerAnimationScene.EVENT_TICK) {
            spec.event?.let { MinecraftForge.EVENT_BUS.post(it(this)) }
        }
    }

    fun fix() {
        isSneaking = spec.sneak
        isSprinting = spec.sprint
        capabilities.isFlying = spec.fly
        onGround = !spec.fly
        prevRenderYawOffset = bodyYaw
        renderYawOffset = bodyYaw
        prevRotationYaw = bodyYaw
        rotationYaw = bodyYaw
        prevRotationYawHead = bodyYaw + spec.headYaw
        rotationYawHead = bodyYaw + spec.headYaw
        prevRotationPitch = spec.pitch
        rotationPitch = spec.pitch
        prevLimbSwingAmount = spec.walk
        limbSwingAmount = spec.walk
        IGunOperator.fromLivingEntity(this).getDataHolder().aimingProgress = if (spec.aim) 1f else 0f
        if (spec.lie) {
            (this as IPlayerResizeable).setPose(Pose.SWIMMING)
        }
    }
}
