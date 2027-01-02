package com.tacz.legacy.client.particle

import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.block.state.IBlockState
import net.minecraft.client.Minecraft
import net.minecraft.client.particle.IParticleFactory
import net.minecraft.client.particle.Particle
import net.minecraft.client.renderer.BufferBuilder
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.block.Block
import net.minecraft.entity.Entity
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

@SideOnly(Side.CLIENT)
internal object LegacyParticleFactoryRegistry {
    internal const val BULLET_HOLE_ID: Int = 2001

    internal fun register(): Unit {
        Minecraft.getMinecraft().effectRenderer.registerParticle(BULLET_HOLE_ID, BulletHoleParticleFactory())
    }
}

/**
 * 参数：`[blockStateId, faceIndex, blockX, blockY, blockZ]`。
 */
@SideOnly(Side.CLIENT)
internal class BulletHoleParticleFactory : IParticleFactory {
    override fun createParticle(
        particleID: Int,
        worldIn: World,
        xCoordIn: Double,
        yCoordIn: Double,
        zCoordIn: Double,
        xSpeedIn: Double,
        ySpeedIn: Double,
        zSpeedIn: Double,
        vararg parameters: Int,
    ): Particle? {
        if (parameters.size < 5) {
            return null
        }
        val state = Block.getStateById(parameters[0])
        val face = EnumFacing.byIndex(parameters[1])
        val blockPos = BlockPos(parameters[2], parameters[3], parameters[4])
        return BulletHoleParticle(worldIn, xCoordIn, yCoordIn, zCoordIn, face, blockPos, state)
    }
}

/**
 * 弹孔粒子：贴在被击中方块表面的一小块暗色方块材质，与上游 TACZ BulletHoleParticle 的表现一致。
 * 方块被破坏或替换后自动消失。
 */
@SideOnly(Side.CLIENT)
internal class BulletHoleParticle(
    worldIn: World,
    xCoordIn: Double,
    yCoordIn: Double,
    zCoordIn: Double,
    private val face: EnumFacing,
    private val blockPos: BlockPos,
    private val blockState: IBlockState,
    /** 上游：弹孔先以枪/弹药的曳光颜色发热发光，30 tick 内冷却成黑色 */
    private val tintRed: Float = 0.1f,
    private val tintGreen: Float = 0.1f,
    private val tintBlue: Float = 0.1f,
) : Particle(worldIn, xCoordIn, yCoordIn, zCoordIn) {
    private val uOffset: Int
    private val vOffset: Int
    private val surfaceOffset: Double

    init {
        canCollide = false
        motionX = 0.0
        motionY = 0.0
        motionZ = 0.0
        particleGravity = 0.0f
        // 上游：寿命 = 配置值 + 随机(配置值/2)
        val configLife = LegacyConfigManager.client.bulletHoleParticleLife
        particleMaxAge = if (configLife <= 1) configLife.coerceAtLeast(1) else configLife + rand.nextInt(configLife / 2)
        particleAlpha = 0.9f
        particleScale = 0.05f
        particleRed = tintRed
        particleGreen = tintGreen
        particleBlue = tintBlue
        val sprite: TextureAtlasSprite = Minecraft.getMinecraft().blockRendererDispatcher.blockModelShapes.getTexture(blockState)
        setParticleTexture(sprite)
        // 上游：取方块材质里随机的一个像素
        uOffset = rand.nextInt(16)
        vOffset = rand.nextInt(16)
        surfaceOffset = rand.nextFloat() * 0.005 + 0.005
    }

    override fun getFXLayer(): Int = 1

    override fun onUpdate(): Unit {
        prevPosX = posX
        prevPosY = posY
        prevPosZ = posZ
        if (particleAge++ >= particleMaxAge || world.getBlockState(blockPos) !== blockState) {
            setExpired()
            return
        }
        val threshold = LegacyConfigManager.client.bulletHoleParticleFadeThreshold.coerceIn(0.0, 1.0)
        val progress = particleAge.toDouble() / particleMaxAge.toDouble()
        if (progress >= threshold && threshold < 1.0) {
            val remaining = ((1.0 - progress) / (1.0 - threshold)).coerceIn(0.0, 1.0)
            particleAlpha = 0.9f * remaining.toFloat()
        }
    }

    override fun renderParticle(
        buffer: BufferBuilder,
        entityIn: Entity,
        partialTicks: Float,
        rotationX: Float,
        rotationZ: Float,
        rotationYZ: Float,
        rotationXY: Float,
        rotationXZ: Float,
    ) {
        val sprite = particleTexture ?: return
        val minU = sprite.getInterpolatedU(uOffset.toDouble())
        val maxU = sprite.getInterpolatedU((uOffset + 1).toDouble())
        val minV = sprite.getInterpolatedV(vOffset.toDouble())
        val maxV = sprite.getInterpolatedV((vOffset + 1).toDouble())

        val size = particleScale.toDouble()
        // 略微偏离表面防止 Z-fighting
        val offset = surfaceOffset
        val cx = posX - Particle.interpPosX + face.xOffset * offset
        val cy = posY - Particle.interpPosY + face.yOffset * offset
        val cz = posZ - Particle.interpPosZ + face.zOffset * offset

        // 击中面所在平面内的两条正交轴
        val ax = if (face.axis == EnumFacing.Axis.X) 0.0 else size
        val ay = if (face.axis == EnumFacing.Axis.X) size else 0.0
        val by = if (face.axis == EnumFacing.Axis.Z) size else 0.0
        val bz = if (face.axis == EnumFacing.Axis.Z) 0.0 else size

        // 上游：0~30 tick 内亮度从 15 降到 0，颜色随之从曳光颜色变黑
        val glow = maxOf(15 - particleAge / 2, 0)
        val skyLight = glow * 16
        val blockLight = glow * 16
        val colorPercent = glow / 15.0f
        val red = particleRed * colorPercent
        val green = particleGreen * colorPercent
        val blue = particleBlue * colorPercent
        // 正面与背面各绘制一次，保证任意朝向的面都不会被背面剔除。同时可能有几百个弹孔，所以每帧不创建数组
        val positive = face.axisDirection == EnumFacing.AxisDirection.POSITIVE
        for (vertex in 0 until 8) {
            val step = if (vertex < 4) vertex else 7 - vertex
            val corner = if (positive) step else 3 - step
            val a = if (corner < 2) -1.0 else 1.0
            val b = if (corner == 0 || corner == 3) -1.0 else 1.0
            buffer.pos(cx + ax * a, cy + ay * a + by * b, cz + bz * b)
                .tex((if (a < 0.0) maxU else minU).toDouble(), (if (b < 0.0) maxV else minV).toDouble())
                .color(red, green, blue, particleAlpha)
                .lightmap(skyLight, blockLight)
                .endVertex()
        }
    }

    override fun getBrightnessForRender(partialTick: Float): Int {
        // 使用被击中面外侧方块的光照，而不是方块内部（通常为 0）
        return world.getCombinedLight(blockPos.offset(face), 0)
    }
}
