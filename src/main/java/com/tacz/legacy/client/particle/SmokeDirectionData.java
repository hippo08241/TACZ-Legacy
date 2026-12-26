package com.tacz.legacy.client.particle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import javax.annotation.Nullable;

/**
 * 枪烟发射方向配置（上游 SmokeDirectionData）。两种写法：
 * <ul>
 *   <li>角度：{@code smoke_directions: [{plane_angle, out_angle}, ...]} + {@code smoke_spread_angle}（度）</li>
 *   <li>向量：{@code smoke_direction: [x, y, z]} 或 {@code [[x, y, z], ...]} + {@code smoke_spread}</li>
 * </ul>
 * 坐标是直觉空间：+X 右、+Y 上、-Z 枪口前方。写错或零向量时视为不配置。
 */
public final class SmokeDirectionData {
    public static final int MAX_DIRECTIONS = 4;
    public static final float DEFAULT_SPREAD = 0.35f;
    public static final float DEFAULT_SPREAD_ANGLE = 20.0f;

    public static final class Config {
        private final float[][] directions;
        private final float spread;
        private final boolean angleMode;

        public Config(float[][] directions, float spread, boolean angleMode) {
            this.directions = directions;
            this.spread = spread;
            this.angleMode = angleMode;
        }

        public float[][] directions() {
            return directions;
        }

        public float spread() {
            return spread;
        }

        public boolean angleMode() {
            return angleMode;
        }
    }

    private SmokeDirectionData() {
    }

    @Nullable
    public static Config parse(@Nullable JsonElement angles, @Nullable Float spreadAngle,
                               @Nullable JsonElement vectors, @Nullable Float spread) {
        float[][] angleDirections = parseAngles(angles);
        if (angleDirections != null) {
            return new Config(angleDirections, parseSpreadAngle(spreadAngle), true);
        }
        float[][] legacyDirections = parseDirections(vectors);
        return legacyDirections == null ? null : new Config(legacyDirections, parseSpread(spread), false);
    }

    @Nullable
    private static float[][] parseAngles(@Nullable JsonElement element) {
        if (element == null || (!element.isJsonArray() && !element.isJsonObject())) {
            return null;
        }
        JsonArray array;
        if (element.isJsonArray()) {
            array = element.getAsJsonArray();
        } else {
            array = new JsonArray();
            array.add(element);
        }
        if (array.size() == 0) {
            return null;
        }
        int count = Math.min(array.size(), MAX_DIRECTIONS);
        float[][] result = new float[count][];
        for (int i = 0; i < count; i++) {
            JsonElement direction = array.get(i);
            if (!direction.isJsonObject()) {
                return null;
            }
            JsonElement plane = direction.getAsJsonObject().get("plane_angle");
            JsonElement out = direction.getAsJsonObject().get("out_angle");
            if (!isFiniteNumber(plane) || !isFiniteNumber(out)) {
                return null;
            }
            float planeDegrees = plane.getAsFloat();
            float outDegrees = out.getAsFloat();
            if (planeDegrees < -180 || planeDegrees > 180 || outDegrees < -90 || outDegrees > 90) {
                return null;
            }
            double planeRadians = Math.toRadians(planeDegrees);
            double outRadians = Math.toRadians(outDegrees);
            result[i] = new float[]{(float) (Math.cos(outRadians) * Math.cos(planeRadians)),
                    (float) (Math.cos(outRadians) * Math.sin(planeRadians)),
                    (float) -Math.sin(outRadians)};
        }
        return result;
    }

    private static boolean isFiniteNumber(@Nullable JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && Float.isFinite(value.getAsFloat());
    }

    public static float parseSpreadAngle(@Nullable Float angle) {
        return angle != null && Float.isFinite(angle) && angle >= 0 && angle <= 180 ? angle : DEFAULT_SPREAD_ANGLE;
    }

    @Nullable
    public static float[][] parseDirections(@Nullable JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return null;
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() == 0) {
            return null;
        }
        boolean multiple = array.get(0) != null && array.get(0).isJsonArray();
        int count = multiple ? Math.min(array.size(), MAX_DIRECTIONS) : 1;
        float[][] result = new float[count][];
        for (int i = 0; i < count; i++) {
            float[] dir = parseVector(multiple ? array.get(i) : array);
            if (dir == null) {
                return null;
            }
            result[i] = dir;
        }
        return result;
    }

    public static float parseSpread(@Nullable Float spread) {
        return spread != null && Float.isFinite(spread) && spread >= 0.0f ? spread : DEFAULT_SPREAD;
    }

    @Nullable
    private static float[] parseVector(@Nullable JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return null;
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() != 3) {
            return null;
        }
        float[] dir = new float[3];
        for (int i = 0; i < 3; i++) {
            JsonElement component = array.get(i);
            if (component == null || !component.isJsonPrimitive() || !component.getAsJsonPrimitive().isNumber()) {
                return null;
            }
            dir[i] = component.getAsFloat();
            if (!Float.isFinite(dir[i])) {
                return null;
            }
        }
        float length = (float) Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]);
        if (length <= 1.0e-6f) {
            return null;
        }
        return new float[]{dir[0] / length, dir[1] / length, dir[2] / length};
    }
}
