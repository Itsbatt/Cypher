package com.cypher.shared.image

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SquareCropRect(
    val left: Int,
    val top: Int,
    val size: Int
)

data class PanBounds(
    val maxOffsetX: Float,
    val maxOffsetY: Float
)

/**
 * Shared 1:1 square crop math for both Android and Desktop avatar editors.
 * Assumes the source image is fit into a square [viewportPx] viewport using
 * ContentScale.Crop semantics at zoom = 1f, then scaled by [zoom] (>= 1f)
 * and translated by ([offsetX], [offsetY]) in viewport pixels.
 */
object AvatarCropMath {

    fun computePanBounds(
        imageWidth: Int,
        imageHeight: Int,
        viewportPx: Float,
        zoom: Float
    ): PanBounds {
        if (imageWidth <= 0 || imageHeight <= 0 || viewportPx <= 0f) {
            return PanBounds(0f, 0f)
        }
        val safeZoom = zoom.coerceAtLeast(1f)
        val baseScale = max(viewportPx / imageWidth.toFloat(), viewportPx / imageHeight.toFloat())
        val totalScale = baseScale * safeZoom
        val scaledW = imageWidth * totalScale
        val scaledH = imageHeight * totalScale
        return PanBounds(
            maxOffsetX = ((scaledW - viewportPx) / 2f).coerceAtLeast(0f),
            maxOffsetY = ((scaledH - viewportPx) / 2f).coerceAtLeast(0f)
        )
    }

    fun computeSquareCropRect(
        imageWidth: Int,
        imageHeight: Int,
        viewportPx: Float,
        zoom: Float,
        offsetX: Float,
        offsetY: Float
    ): SquareCropRect {
        if (imageWidth <= 0 || imageHeight <= 0) return SquareCropRect(0, 0, 1)
        if (viewportPx <= 0f) {
            val side = min(imageWidth, imageHeight)
            return SquareCropRect((imageWidth - side) / 2, (imageHeight - side) / 2, side)
        }
        val safeZoom = zoom.coerceAtLeast(1f)
        val baseScale = max(viewportPx / imageWidth.toFloat(), viewportPx / imageHeight.toFloat())
        val totalScale = baseScale * safeZoom
        val scaledW = imageWidth * totalScale
        val scaledH = imageHeight * totalScale

        val bounds = computePanBounds(imageWidth, imageHeight, viewportPx, safeZoom)
        val clampedX = offsetX.coerceIn(-bounds.maxOffsetX, bounds.maxOffsetX)
        val clampedY = offsetY.coerceIn(-bounds.maxOffsetY, bounds.maxOffsetY)

        val imgLeft = (viewportPx - scaledW) / 2f + clampedX
        val imgTop = (viewportPx - scaledH) / 2f + clampedY

        val rawLeft = ((0f - imgLeft) / totalScale).roundToInt().coerceIn(0, imageWidth - 1)
        val rawTop = ((0f - imgTop) / totalScale).roundToInt().coerceIn(0, imageHeight - 1)
        val desiredSize = (viewportPx / totalScale).roundToInt().coerceAtLeast(1)
        val maxAvail = min(imageWidth - rawLeft, imageHeight - rawTop).coerceAtLeast(1)
        return SquareCropRect(
            left = rawLeft,
            top = rawTop,
            size = min(desiredSize, maxAvail)
        )
    }
}
