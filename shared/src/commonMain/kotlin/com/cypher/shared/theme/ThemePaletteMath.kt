package com.cypher.shared.theme

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure HSV colour model shared between Android (`:app`) and Windows (`:desktop`).
 */
data class SharedHsvColor(
    val hue: Float,
    val saturation: Float,
    val value: Float
) {
    fun toArgb(alpha: Int = 255): Long {
        val h = ((hue % 360f) + 360f) % 360f
        val c = value.coerceIn(0f, 1f) * saturation.coerceIn(0f, 1f)
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = value.coerceIn(0f, 1f) - c
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (alpha.coerceIn(0, 255).toLong() shl 24) or
            (r.toLong() shl 16) or
            (g.toLong() shl 8) or
            b.toLong()
    }

    companion object {
        fun fromArgb(argb: Long): SharedHsvColor {
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            val hue = when {
                delta == 0f -> 0f
                max == r -> 60f * (((g - b) / delta) % 6f)
                max == g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }.let { if (it < 0f) it + 360f else it }
            val saturation = if (max == 0f) 0f else delta / max
            return SharedHsvColor(hue, saturation.coerceIn(0f, 1f), max.coerceIn(0f, 1f))
        }
    }
}

/**
 * Full harmonious dark palette derived from a single accent colour, shared across
 * Android and Desktop so both platforms produce identical contrast & visual tone.
 */
data class SharedDerivedPalette(
    val accent: Long,
    val background: Long,
    val surface: Long,
    val card: Long,
    val pill: Long,
    val border: Long,
    val separator: Long,
    val textPrimary: Long,
    val textSecondary: Long,
    val textTertiary: Long,
    val glassColor1: Long,
    val glassColor2: Long,
    val glassColor3: Long
)

object ThemePaletteMath {
    const val WHITE_ARGB = 0xFFFFFFFFL
    const val DARK_INK_ARGB = 0xFF0A090CL

    /** WCAG 2.1 relative luminance in `[0.0, 1.0]` for an opaque ARGB colour. */
    fun relativeLuminance(argb: Long): Float {
        fun linearize(channel: Int): Float {
            val c = channel / 255f
            return if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
        }
        val r = linearize(((argb ushr 16) and 0xFF).toInt())
        val g = linearize(((argb ushr 8) and 0xFF).toInt())
        val b = linearize((argb and 0xFF).toInt())
        return (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
    }

    /** WCAG contrast ratio in `[1.0, 21.0]` between two opaque ARGB colours. */
    fun contrastRatio(fgArgb: Long, bgArgb: Long): Float {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    /** Picks crisp white or dark ink so text/icons on [bgArgb] always have maximum contrast. */
    fun bestOnColor(bgArgb: Long): Long {
        val whiteContrast = contrastRatio(WHITE_ARGB, bgArgb)
        val darkContrast = contrastRatio(DARK_INK_ARGB, bgArgb)
        return if (whiteContrast >= darkContrast) WHITE_ARGB else DARK_INK_ARGB
    }

    /**
     * Produces a brighter, more saturated variation of [accentArgb] for active Cypher Connect
     * indicators so remote playback stands out without clashing with the custom theme.
     */
    fun vividConnectArgb(accentArgb: Long): Long {
        val opaque = 0xFF000000L or (accentArgb and 0x00FFFFFFL)
        val hsv = SharedHsvColor.fromArgb(opaque)
        if (hsv.saturation < 0.08f) return WHITE_ARGB
        val vividSat = (hsv.saturation + 0.30f).coerceIn(0.55f, 0.88f)
        val vividVal = maxOf(hsv.value, 0.96f).coerceIn(0.92f, 1.0f)
        return SharedHsvColor(hsv.hue, vividSat, vividVal).toArgb()
    }

    /**
     * Finds an HSV colour with exact [hue] and [saturation] whose WCAG relative luminance
     * matches [targetLuminance]. Gently reduces saturation at V=1 for deep blue/indigo hues.
     */
    fun colorAtLuminance(hue: Float, saturation: Float, targetLuminance: Float): Long {
        val maxAtSat = SharedHsvColor(hue, saturation, 1f).toArgb()
        if (relativeLuminance(maxAtSat) < targetLuminance) {
            var loS = 0f
            var hiS = saturation
            var best = maxAtSat
            repeat(12) {
                val midS = (loS + hiS) * 0.5f
                val candidate = SharedHsvColor(hue, midS, 1f).toArgb()
                best = candidate
                if (relativeLuminance(candidate) < targetLuminance) hiS = midS else loS = midS
            }
            return best
        }
        var lo = 0f
        var hi = 1f
        var best = SharedHsvColor(hue, saturation, targetLuminance.coerceIn(0f, 1f)).toArgb()
        repeat(12) {
            val mid = (lo + hi) * 0.5f
            val candidate = SharedHsvColor(hue, saturation, mid).toArgb()
            best = candidate
            if (relativeLuminance(candidate) < targetLuminance) lo = mid else hi = mid
        }
        return best
    }

    fun deriveFromAccent(accentArgb: Long): SharedDerivedPalette {
        val opaqueAccent = 0xFF000000L or (accentArgb and 0x00FFFFFFL)
        val hsv = SharedHsvColor.fromArgb(opaqueAccent)
        val hue = hsv.hue
        val baseSat = hsv.saturation

        fun sat(scale: Float, maxSat: Float): Float =
            if (baseSat < 0.05f) 0f else (baseSat * scale).coerceIn(0f, maxSat)

        val rawLum = relativeLuminance(opaqueAccent)
        val calibratedAccent = if (rawLum < 0.16f) {
            val liftedSat = if (baseSat < 0.05f) 0f else baseSat.coerceIn(0.35f, 0.78f)
            colorAtLuminance(hue, liftedSat, 0.22f)
        } else {
            opaqueAccent
        }

        return SharedDerivedPalette(
            accent = calibratedAccent,
            background = colorAtLuminance(hue, sat(0.85f, 0.34f), 0.009f),
            surface = colorAtLuminance(hue, sat(0.85f, 0.34f), 0.014f),
            card = colorAtLuminance(hue, sat(0.78f, 0.30f), 0.022f),
            pill = colorAtLuminance(hue, sat(0.72f, 0.28f), 0.038f),
            border = colorAtLuminance(hue, sat(0.65f, 0.28f), 0.085f),
            separator = colorAtLuminance(hue, sat(0.65f, 0.28f), 0.050f),
            textPrimary = colorAtLuminance(hue, sat(0.10f, 0.05f), 0.91f),
            textSecondary = colorAtLuminance(hue, sat(0.24f, 0.14f), 0.50f),
            textTertiary = colorAtLuminance(hue, sat(0.30f, 0.18f), 0.32f),
            glassColor1 = calibratedAccent,
            glassColor2 = colorAtLuminance(hue, sat(0.80f, 0.65f), 0.12f),
            glassColor3 = colorAtLuminance(hue, sat(0.85f, 0.45f), 0.025f)
        )
    }
}
