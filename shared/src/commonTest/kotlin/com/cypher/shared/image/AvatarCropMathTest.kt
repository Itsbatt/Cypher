package com.cypher.shared.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AvatarCropMathTest {

    @Test
    fun `center crop of landscape image at zoom 1x produces centered square`() {
        val rect = AvatarCropMath.computeSquareCropRect(
            imageWidth = 1000,
            imageHeight = 500,
            viewportPx = 300f,
            zoom = 1f,
            offsetX = 0f,
            offsetY = 0f
        )
        assertEquals(500, rect.size)
        assertEquals(250, rect.left)
        assertEquals(0, rect.top)
    }

    @Test
    fun `panning right beyond bounds clamps cleanly inside image`() {
        val bounds = AvatarCropMath.computePanBounds(1000, 500, 300f, 1f)
        assertTrue(bounds.maxOffsetX > 0f)
        assertEquals(0f, bounds.maxOffsetY)

        val rect = AvatarCropMath.computeSquareCropRect(
            imageWidth = 1000,
            imageHeight = 500,
            viewportPx = 300f,
            zoom = 1f,
            offsetX = 9999f,
            offsetY = 0f
        )
        assertEquals(0, rect.left)
        assertEquals(500, rect.size)
    }

    @Test
    fun `zoom 2x halves crop side`() {
        val rect = AvatarCropMath.computeSquareCropRect(
            imageWidth = 800,
            imageHeight = 800,
            viewportPx = 400f,
            zoom = 2f,
            offsetX = 0f,
            offsetY = 0f
        )
        assertEquals(400, rect.size)
        assertEquals(200, rect.left)
        assertEquals(200, rect.top)
    }
}
