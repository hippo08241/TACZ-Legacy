package com.tacz.legacy.client.model.bedrock;

import com.tacz.legacy.client.resource.pojo.model.FaceItem;
import com.tacz.legacy.client.resource.pojo.model.FaceUVsItem;
import net.minecraft.util.EnumFacing;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Objects;

/**
 * Per-face UV bedrock cube.
 * Adapted from upstream TACZ BedrockCubePerFace for 1.12.2 rendering.
 */
public class BedrockCubePerFace extends BedrockCube {
    public BedrockCubePerFace(float x, float y, float z, float width, float height, float depth,
                              float delta, float texWidth, float texHeight, FaceUVsItem faces) {
        super(createPolygons(x, y, z, width, height, depth, delta, texWidth, texHeight, faces),
                x, y, z, width, height, depth);
    }

    /** 没有 UV 的面不生成 */
    private static BedrockPolygon[] createPolygons(float x, float y, float z, float width, float height, float depth,
                                                   float delta, float texWidth, float texHeight, FaceUVsItem faces) {
        BedrockPolygon[] polygons = new BedrockPolygon[6];

        float xEnd = x + width;
        float yEnd = y + height;
        float zEnd = z + depth;
        x = x - delta;
        y = y - delta;
        z = z - delta;
        xEnd = xEnd + delta;
        yEnd = yEnd + delta;
        zEnd = zEnd + delta;

        BedrockVertex vertex1 = new BedrockVertex(x, y, z, 0.0F, 0.0F);
        BedrockVertex vertex2 = new BedrockVertex(xEnd, y, z, 0.0F, 8.0F);
        BedrockVertex vertex3 = new BedrockVertex(xEnd, yEnd, z, 8.0F, 8.0F);
        BedrockVertex vertex4 = new BedrockVertex(x, yEnd, z, 8.0F, 0.0F);
        BedrockVertex vertex5 = new BedrockVertex(x, y, zEnd, 0.0F, 0.0F);
        BedrockVertex vertex6 = new BedrockVertex(xEnd, y, zEnd, 0.0F, 8.0F);
        BedrockVertex vertex7 = new BedrockVertex(xEnd, yEnd, zEnd, 8.0F, 8.0F);
        BedrockVertex vertex8 = new BedrockVertex(x, yEnd, zEnd, 8.0F, 0.0F);

        polygons[2] = getTexturedQuad(new BedrockVertex[]{vertex6, vertex5, vertex1, vertex2}, texWidth, texHeight, EnumFacing.DOWN, faces);
        polygons[3] = getTexturedQuad(new BedrockVertex[]{vertex3, vertex4, vertex8, vertex7}, texWidth, texHeight, EnumFacing.UP, faces);
        polygons[1] = getTexturedQuad(new BedrockVertex[]{vertex1, vertex5, vertex8, vertex4}, texWidth, texHeight, EnumFacing.WEST, faces);
        polygons[4] = getTexturedQuad(new BedrockVertex[]{vertex2, vertex1, vertex4, vertex3}, texWidth, texHeight, EnumFacing.NORTH, faces);
        polygons[0] = getTexturedQuad(new BedrockVertex[]{vertex6, vertex2, vertex3, vertex7}, texWidth, texHeight, EnumFacing.EAST, faces);
        polygons[5] = getTexturedQuad(new BedrockVertex[]{vertex5, vertex6, vertex7, vertex8}, texWidth, texHeight, EnumFacing.SOUTH, faces);
        return Arrays.stream(polygons).filter(Objects::nonNull).toArray(BedrockPolygon[]::new);
    }

    @Nullable
    private static BedrockPolygon getTexturedQuad(BedrockVertex[] positionsIn, float texWidth, float texHeight,
                                                  EnumFacing direction, FaceUVsItem faces) {
        FaceItem face = faces.getFace(direction);
        if (face == FaceItem.EMPTY) {
            return null;
        }
        float u1 = face.getUv()[0];
        float v1 = face.getUv()[1];
        float u2 = u1 + face.getUvSize()[0];
        float v2 = v1 + face.getUvSize()[1];
        return new BedrockPolygon(positionsIn, u1, v1, u2, v2, texWidth, texHeight, false, direction);
    }
}
