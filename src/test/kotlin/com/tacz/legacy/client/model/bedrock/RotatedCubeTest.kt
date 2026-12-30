package com.tacz.legacy.client.model.bedrock

import com.google.gson.GsonBuilder
import com.tacz.legacy.client.resource.pojo.model.BedrockModelPOJO
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion
import com.tacz.legacy.client.resource.pojo.model.CubesItem
import net.minecraft.client.renderer.BufferBuilder
import net.minecraft.client.renderer.vertex.DefaultVertexFormats
import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 旋转的方块算进所在骨骼的几何体之后，结果要与“单独的部件 + 矩阵”相同。 */
class RotatedCubeTest {
    private val gson = GsonBuilder().registerTypeAdapter(CubesItem::class.java, CubesItem.Deserializer()).create()

    private fun pojo(): BedrockModelPOJO = gson.fromJson(
        """
        {"format_version": "1.12.0", "minecraft:geometry": [{
          "description": {"identifier": "geometry.test", "texture_width": 16, "texture_height": 16,
            "visible_bounds_width": 2, "visible_bounds_height": 2, "visible_bounds_offset": [0, 0, 0]},
          "bones": [{"name": "body", "pivot": [1, 2, 3], "cubes": [
            {"origin": [-3, 4, 1], "size": [2, 5, 3], "inflate": 0.25, "pivot": [2, 6, -1], "rotation": [15, -40, 70],
              "uv": {"north": {"uv": [0, 0], "uv_size": [2, 5]}, "up": {"uv": [4, 4], "uv_size": [2, 3]}}},
            {"origin": [0, 0, 0], "size": [1, 1, 1], "uv": [0, 0]}
          ]}]
        }]}
        """.trimIndent(),
        BedrockModelPOJO::class.java,
    )

    /** 旋转的方块仍作为单独部件的模型 */
    private fun separatePart(): BedrockPart = object : BedrockModel(pojo(), BedrockVersion.NEW) {
        override fun keepsRotatedCubesAsParts(boneName: String): Boolean = true
    }.getNode("body")!!.children.single()

    private class Vertex(val position: Vector3f, val normal: Vector3f)

    private fun vertices(cube: BedrockCube): List<Vertex> {
        val buffer = BufferBuilder(4096)
        buffer.begin(7, DefaultVertexFormats.POSITION_TEX_NORMAL)
        cube.compile(buffer)
        val bytes = buffer.byteBuffer
        val stride = DefaultVertexFormats.POSITION_TEX_NORMAL.size
        return List(buffer.vertexCount) { index ->
            val at = index * stride
            Vertex(
                Vector3f(bytes.getFloat(at), bytes.getFloat(at + 4), bytes.getFloat(at + 8)),
                Vector3f(bytes.get(at + 20) / 127f, bytes.get(at + 21) / 127f, bytes.get(at + 22) / 127f),
            )
        }
    }

    private fun assertClose(expected: Vector3f, actual: Vector3f, tolerance: Float) =
        assertTrue("expected $expected but was $actual", expected.distance(actual) < tolerance)

    @Test
    fun `rotated cube equals a separate part with the same transform`() {
        val bone = BedrockModel(pojo(), BedrockVersion.NEW).getNode("body")!!
        val part = separatePart()

        assertTrue(bone.children.isEmpty())
        // 没有旋转的方块排在前面
        assertEquals(listOf(24, 8), bone.cubes.map { vertices(it).size })

        val transform = Matrix4f().translate(part.x / 16f, part.y / 16f, part.z / 16f).rotateZ(part.zRot).rotateY(part.yRot).rotateX(part.xRot)
        val expected = vertices(part.cubes.single())
        val actual = vertices(bone.cubes[1])
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (separate, merged) ->
            assertClose(transform.transformPosition(Vector3f(separate.position)), merged.position, 1.0e-5f)
            assertClose(transform.transformDirection(Vector3f(separate.normal)), merged.normal, 0.02f)
        }
    }

    @Test
    fun `corners follow the rotation and ignore inflate`() {
        val bone = BedrockModel(pojo(), BedrockVersion.NEW).getNode("body")!!
        val part = separatePart()
        val transform = Matrix4f().translate(part.x, part.y, part.z).rotateZ(part.zRot).rotateY(part.yRot).rotateX(part.xRot)

        val separate = part.cubes.single().corners
        assertEquals(2f, separate[1].x - separate[0].x, 1.0e-5f)
        separate.zip(bone.cubes[1].corners).forEach { (corner, merged) ->
            assertClose(transform.transformPosition(Vector3f(corner)), merged, 1.0e-4f)
        }
    }
}
