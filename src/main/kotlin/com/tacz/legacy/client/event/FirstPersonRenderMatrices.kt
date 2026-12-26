package com.tacz.legacy.client.event

import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.client.resource.pojo.display.gun.AdsPath
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

internal object FirstPersonRenderMatrices {
    internal data class PositioningNode(
        val x: Float,
        val y: Float,
        val z: Float,
        val xRot: Float,
        val yRot: Float,
        val zRot: Float,
        val hasParent: Boolean,
    )

    internal data class ResolvedPositioningPaths(
        val idlePath: List<PositioningNode>?,
        val aimingPath: List<PositioningNode>?,
        val usedIdleFallback: Boolean,
        val usedAimingFallback: Boolean,
    )

    internal fun fromBedrockPath(nodePath: List<BedrockPart>?): List<PositioningNode>? {
        return nodePath?.map { part ->
            PositioningNode(
                x = part.x,
                y = part.y,
                z = part.z,
                xRot = part.xRot,
                yRot = part.yRot,
                zRot = part.zRot,
                hasParent = part.parent != null,
            )
        }
    }

    internal fun buildPositioningNodeInverse(nodePath: List<PositioningNode>?): Matrix4f {
        val matrix = Matrix4f().identity()
        if (nodePath == null) {
            return matrix
        }
        for (i in nodePath.indices.reversed()) {
            val part = nodePath[i]
            matrix.rotateX(-part.xRot)
            matrix.rotateY(-part.yRot)
            matrix.rotateZ(-part.zRot)
            if (part.hasParent) {
                matrix.translate(-part.x / 16.0f, -part.y / 16.0f, -part.z / 16.0f)
            } else {
                matrix.translate(-part.x / 16.0f, 1.5f - part.y / 16.0f, -part.z / 16.0f)
            }
        }
        return matrix
    }

    internal fun appendPath(
        primary: List<PositioningNode>?,
        secondary: List<PositioningNode>?,
    ): List<PositioningNode>? {
        if (primary.isNullOrEmpty()) {
            return secondary
        }
        if (secondary.isNullOrEmpty()) {
            return primary
        }
        val combined = ArrayList<PositioningNode>(primary.size + secondary.size)
        combined.addAll(primary)
        combined.addAll(secondary)
        return combined
    }

    internal fun resolvePositioningPaths(
        idlePath: List<PositioningNode>?,
        aimingPath: List<PositioningNode>?,
    ): ResolvedPositioningPaths {
        val normalizedIdle = idlePath?.takeIf { it.isNotEmpty() }
        val normalizedAiming = aimingPath?.takeIf { it.isNotEmpty() }
        return ResolvedPositioningPaths(
            idlePath = normalizedIdle ?: normalizedAiming,
            aimingPath = normalizedAiming ?: normalizedIdle,
            usedIdleFallback = normalizedIdle == null && normalizedAiming != null,
            usedAimingFallback = normalizedAiming == null && normalizedIdle != null,
        )
    }

    internal fun resolveScopeViewSwitchIndex(views: IntArray?, zoomNumber: Int): Int {
        if (views == null || views.isEmpty()) {
            return 0
        }
        val rawIndex = views[Math.floorMod(zoomNumber, views.size)]
        return (rawIndex - 1).coerceAtLeast(0)
    }

    internal fun buildAimingPositioningTransform(
        idlePath: List<PositioningNode>?,
        aimingPath: List<PositioningNode>?,
        aimingProgress: Float,
    ): Matrix4f {
        val idleMatrix = buildPositioningNodeInverse(idlePath)
        if (aimingPath == null) {
            return idleMatrix
        }
        val clampedProgress = aimingProgress.coerceIn(0.0f, 1.0f)
        if (clampedProgress <= 0.0f) {
            return idleMatrix
        }
        val aimingMatrix = buildPositioningNodeInverse(aimingPath)
        if (clampedProgress >= 1.0f) {
            return aimingMatrix
        }
        return interpolateMatrix(idleMatrix, aimingMatrix, clampedProgress)
    }

    internal fun interpolateMatrix(from: Matrix4f, to: Matrix4f, alpha: Float): Matrix4f {
        val fromTranslation = from.getTranslation(Vector3f())
        val toTranslation = to.getTranslation(Vector3f())
        val blendedTranslation = fromTranslation.lerp(toTranslation, alpha, Vector3f())

        val blendedRotation = from.getNormalizedRotation(Quaternionf())
            .slerp(to.getNormalizedRotation(Quaternionf()), alpha)

        return Matrix4f()
            .translation(blendedTranslation)
            .rotate(blendedRotation)
    }

    /**
     * 上游 1.2.0：旋转按 rotation 曲线插值后，位移各轴再按自己的曲线补到同一瞄准终点。
     * transform 的位移此时已是 idle + (aim - idle) * rotationProgress * weight。
     */
    internal fun applyAdsPathTranslation(
        transform: Matrix4f,
        idleMatrix: Matrix4f,
        aimingMatrix: Matrix4f,
        adsPath: AdsPath?,
        pathProgress: Float,
        rotationProgress: Float,
        positioningWeight: Float,
    ) {
        if (adsPath == null) {
            return
        }
        transform.m30(transform.m30() + (aimingMatrix.m30() - idleMatrix.m30()) * (adsPath.x(pathProgress) - rotationProgress) * positioningWeight)
        transform.m31(transform.m31() + (aimingMatrix.m31() - idleMatrix.m31()) * (adsPath.y(pathProgress) - rotationProgress) * positioningWeight)
        transform.m32(transform.m32() + (aimingMatrix.m32() - idleMatrix.m32()) * (adsPath.z(pathProgress) - rotationProgress) * positioningWeight)
    }

    /** 上游 idle_scope_height_adjust：未开镜时把枪抬高（像素/16），按高度进度逐渐归零。 */
    internal fun applyIdleScopeHeightAdjust(transform: Matrix4f, adjustPixels: Float, heightProgress: Float) {
        if (adjustPixels == 0.0f) {
            return
        }
        transform.m31(transform.m31() + adjustPixels / 16.0f * (1.0f - heightProgress))
    }

    internal fun isFinite(matrix: Matrix4f): Boolean {
        return matrix.m00().isFinite() && matrix.m01().isFinite() && matrix.m02().isFinite() && matrix.m03().isFinite() &&
            matrix.m10().isFinite() && matrix.m11().isFinite() && matrix.m12().isFinite() && matrix.m13().isFinite() &&
            matrix.m20().isFinite() && matrix.m21().isFinite() && matrix.m22().isFinite() && matrix.m23().isFinite() &&
            matrix.m30().isFinite() && matrix.m31().isFinite() && matrix.m32().isFinite() && matrix.m33().isFinite()
    }
}