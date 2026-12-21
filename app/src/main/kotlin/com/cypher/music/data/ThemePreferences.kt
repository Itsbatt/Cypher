package com.cypher.music.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class SurfaceStyle(val title: String) {
    OLED_PURE("OLED Puro"),
    DEEP_CHARCOAL("Carbón"),
    GRAPHITE("Grafito"),
    LIGHT_CLEAN("Claro")
}

data class DerivedThemeColors(
    val accent: Long,
    val background: Long,
    val card: Long,
    val separator: Long,
    val textPrimary: Long,
    val textSecondary: Long,
    val glassColor1: Long,
    val glassColor2: Long,
    val glassColor3: Long
) {
    companion object {
        private const val WHITE_ARGB = 0xFFFFFFFFL
        private const val DARK_INK_ARGB = 0xFF0A090CL

        /** WCAG 2.1 relative luminance in `[0.0, 1.0]` for an opaque ARGB colour. */
        fun relativeLuminance(argb: Long): Float {
            fun linearize(channel: Int): Float {
                val c = channel / 255f
                return if (c <= 0.03928f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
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
         * Finds an HSV colour with exact [hue] and [saturation] whose WCAG relative luminance
         * matches [targetLuminance]. This prevents yellow/green/cyan surfaces from looking
         * washed-out or muddy compared to purple/blue at the same HSV value.
         */
        private fun colorAtLuminance(hue: Float, saturation: Float, targetLuminance: Float): Long {
            val maxAtSat = HsvColor(hue, saturation, 1f).toArgb()
            if (relativeLuminance(maxAtSat) < targetLuminance) {
                // Deep blues/indigos cannot reach targetLuminance at high saturation even at V=1;
                // gently reduce saturation at V=1 so the accent stays crisp and legible on dark cards.
                var loS = 0f
                var hiS = saturation
                var best = maxAtSat
                repeat(12) {
                    val midS = (loS + hiS) * 0.5f
                    val candidate = HsvColor(hue, midS, 1f).toArgb()
                    best = candidate
                    if (relativeLuminance(candidate) < targetLuminance) hiS = midS else loS = midS
                }
                return best
            }
            var lo = 0f
            var hi = 1f
            var best = HsvColor(hue, saturation, targetLuminance.coerceIn(0f, 1f)).toArgb()
            repeat(12) {
                val mid = (lo + hi) * 0.5f
                val candidate = HsvColor(hue, saturation, mid).toArgb()
                best = candidate
                if (relativeLuminance(candidate) < targetLuminance) lo = mid else hi = mid
            }
            return best
        }

        /**
         * Derives a perceptually balanced dark palette (background, card, borders, text tones,
         * and liquid glass tints) from any user-picked accent colour, guaranteeing readable
         * contrast across all hues (including bright yellow/cyan/white and very dark tones).
         */
        fun fromAccent(accentArgb: Long): DerivedThemeColors {
            val opaqueAccent = 0xFF000000L or (accentArgb and 0x00FFFFFFL)
            val hsv = HsvColor.fromArgb(opaqueAccent)
            val hue = hsv.hue
            val baseSat = hsv.saturation

            fun sat(scale: Float, maxSat: Float): Float =
                if (baseSat < 0.05f) 0f else (baseSat * scale).coerceIn(0f, maxSat)

            // Ensure the accent itself is never too dark to read on dark cards/backgrounds.
            val rawLum = relativeLuminance(opaqueAccent)
            val calibratedAccent = if (rawLum < 0.16f) {
                val liftedSat = if (baseSat < 0.05f) 0f else baseSat.coerceIn(0.35f, 0.78f)
                colorAtLuminance(hue, liftedSat, 0.22f)
            } else {
                opaqueAccent
            }

            return DerivedThemeColors(
                accent = calibratedAccent,
                background = colorAtLuminance(hue, sat(0.85f, 0.34f), 0.009f),
                card = colorAtLuminance(hue, sat(0.78f, 0.30f), 0.022f),
                separator = colorAtLuminance(hue, sat(0.65f, 0.28f), 0.085f),
                textPrimary = colorAtLuminance(hue, sat(0.10f, 0.05f), 0.91f),
                textSecondary = colorAtLuminance(hue, sat(0.24f, 0.14f), 0.50f),
                glassColor1 = calibratedAccent,
                glassColor2 = colorAtLuminance(hue, sat(0.80f, 0.65f), 0.12f),
                glassColor3 = colorAtLuminance(hue, sat(0.85f, 0.45f), 0.025f)
            )
        }
    }
}

data class ThemePreferences(
    val accentColor: Long = 0xFF9D7BB0L, // Lavanda Cypher (#9D7BB0)
    val surfaceStyle: SurfaceStyle = SurfaceStyle.OLED_PURE,
    val customBackground: Long = 0xFF0D0B11L, // Minimalist deep OLED
    val customCard: Long = 0xFF16141DL,
    val customSeparator: Long? = null,
    val customTextPrimary: Long? = null,
    val customTextSecondary: Long? = null,
    val hasBorder: Boolean = true,
    val cornerRadius: Float = 20f,
    val hapticsEnabled: Boolean = true,
    val artworkSpringPhysics: Boolean = true,
    val ambientGlowEnabled: Boolean = true,
    val ambientGlowIntensity: Float = 0.85f,
    val glassTintAlpha: Float = 0.05f,
    val crossfadeSeconds: Int = 0, // 0 = Desactivado, 2, 4, 6, 8
    val autoplayEnabled: Boolean = true,
    val liquidGlassConfig: LiquidGlassConfig = LiquidGlassConfig(
        customColor1 = 0xFF9D7BB0L,
        customColor2 = 0xFF7A588EL,
        customColor3 = 0xFF352244L
    )
) {
    /**
     * Applies [accentArgb] and adapts the whole interface (background, cards, borders,
     * text tones and Liquid Glass shader) to harmonious variations of that colour.
     */
    fun withAdaptiveAccent(accentArgb: Long): ThemePreferences {
        val derived = DerivedThemeColors.fromAccent(accentArgb)
        return copy(
            accentColor = derived.accent,
            customBackground = derived.background,
            customCard = derived.card,
            customSeparator = derived.separator,
            customTextPrimary = derived.textPrimary,
            customTextSecondary = derived.textSecondary,
            liquidGlassConfig = liquidGlassConfig.copy(
                customColor1 = derived.glassColor1,
                customColor2 = derived.glassColor2,
                customColor3 = derived.glassColor3
            )
        )
    }
}

val LocalThemePreferences = staticCompositionLocalOf { ThemePreferences() }

// Curated vibrant accent palette for Settings
val AccentPalette = listOf(
    0xFF9D7BB0L to "Lavanda Cypher",
    0xFFB89BC9L to "Morado Pastel",
    0xFF7A588EL to "Lavanda Oscuro",
    0xFF651FFFL to "Índigo",
    0xFF00E5FFL to "Cian Eléctrico",
    0xFF10B981L to "Esmeralda",
    0xFFFFB300L to "Oro Ámbar",
    0xFFFF334BL to "Coral",
    0xFFFA243CL to "Rojo Carmín",
    0xFFFFFFFFL to "Blanco Puro"
)

// Base background tone options (OLED / Dark / Tints)
val BackgroundTones = listOf(
    0xFF0D0B11L to "Cypher Dark",
    0xFF000000L to "OLED Puro",
    0xFF0E0E10L to "Carbón",
    0xFF120B18L to "Púrpura Profundo",
    0xFF18181BL to "Grafito"
)

// Card surface container options
val CardTones = listOf(
    0xFF16141DL to "Cypher Card",
    0xFF18181CL to "Carbón",
    0xFF222228L to "Elevado",
    0xFF2A2A32L to "Translúcido",
    0xFF141824L to "Azulado"
)

val CrossfadeOptions = listOf(
    0 to "Desactivado",
    2 to "2 segundos",
    4 to "4 segundos",
    6 to "6 segundos",
    8 to "8 segundos",
    10 to "10 segundos"
)

class ThemePreferencesManager(private val context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("cypher_theme_prefs", Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(loadPreferences())
    val preferences: StateFlow<ThemePreferences> = _preferences.asStateFlow()

    fun setUserId(userId: String) {
        // Single user personal app
    }

    private fun loadPreferences(): ThemePreferences {
        val jsonStr = prefs.getString("theme_config", null) ?: return ThemePreferences()
        return try {
            val json = JSONObject(jsonStr)
            ThemePreferences(
                accentColor = json.optLong("accentColor", 0xFF9D7BB0L),
                surfaceStyle = SurfaceStyle.valueOf(json.optString("surfaceStyle", SurfaceStyle.OLED_PURE.name)),
                customBackground = json.optLong("customBackground", 0xFF0D0B11L),
                customCard = json.optLong("customCard", 0xFF16141DL),
                customSeparator = if (json.has("customSeparator") && !json.isNull("customSeparator")) json.optLong("customSeparator") else null,
                customTextPrimary = if (json.has("customTextPrimary") && !json.isNull("customTextPrimary")) json.optLong("customTextPrimary") else null,
                customTextSecondary = if (json.has("customTextSecondary") && !json.isNull("customTextSecondary")) json.optLong("customTextSecondary") else null,
                hasBorder = json.optBoolean("hasBorder", true),
                cornerRadius = json.optDouble("cornerRadius", 20.0).toFloat(),
                hapticsEnabled = json.optBoolean("hapticsEnabled", true),
                artworkSpringPhysics = json.optBoolean("artworkSpringPhysics", true),
                ambientGlowEnabled = json.optBoolean("ambientGlowEnabled", true),
                ambientGlowIntensity = json.optDouble("ambientGlowIntensity", 0.85).toFloat(),
                glassTintAlpha = json.optDouble("glassTintAlpha", 0.05).toFloat(),
                crossfadeSeconds = json.optInt("crossfadeSeconds", 0),
                autoplayEnabled = json.optBoolean("autoplayEnabled", true),
                liquidGlassConfig = LiquidGlassConfig(
                    colorMode = runCatching {
                        ShaderColorMode.valueOf(json.optString("shaderColorMode", ShaderColorMode.DYNAMIC.name))
                    }.getOrDefault(ShaderColorMode.DYNAMIC),
                    customColor1 = json.optLong("shaderCustomColor1", 0xFF9D7BB0L),
                    customColor2 = json.optLong("shaderCustomColor2", 0xFF7A588EL),
                    customColor3 = json.optLong("shaderCustomColor3", 0xFF352244L),
                    animationSpeed = json.optDouble("shaderSpeed", 0.60).toFloat(),
                    distortionScale = json.optDouble("shaderDistortion", 0.70).toFloat(),
                    overallOpacity = json.optDouble("shaderOpacity", 0.65).toFloat(),
                    isEnabled = json.optBoolean("shaderEnabled", true)
                )
            )
        } catch (_: Exception) {
            ThemePreferences()
        }
    }

    fun updatePreferences(update: (ThemePreferences) -> ThemePreferences) {
        val newPrefs = update(_preferences.value)
        _preferences.value = newPrefs
        savePreferences(newPrefs)
    }

    /** Raw JSON of the current theme, embedded in the backup file. */
    fun exportJson(): String = prefs.getString("theme_config", null) ?: JSONObject().toString()

    /** Restores a theme produced by [exportJson]; invalid input leaves the theme untouched. */
    fun importJson(json: String): Boolean {
        val parsed = runCatching { JSONObject(json) }.getOrNull() ?: return false
        if (parsed.length() == 0) return false
        prefs.edit().putString("theme_config", parsed.toString()).apply()
        _preferences.value = loadPreferences()
        return true
    }

    fun resetToDefaults() {
        val defaultPrefs = ThemePreferences()
        _preferences.value = defaultPrefs
        savePreferences(defaultPrefs)
    }

    private fun savePreferences(themePrefs: ThemePreferences) {
        val json = JSONObject().apply {
            put("accentColor", themePrefs.accentColor)
            put("surfaceStyle", themePrefs.surfaceStyle.name)
            put("customBackground", themePrefs.customBackground)
            put("customCard", themePrefs.customCard)
            themePrefs.customSeparator?.let { put("customSeparator", it) }
            themePrefs.customTextPrimary?.let { put("customTextPrimary", it) }
            themePrefs.customTextSecondary?.let { put("customTextSecondary", it) }
            put("hasBorder", themePrefs.hasBorder)
            put("cornerRadius", themePrefs.cornerRadius)
            put("hapticsEnabled", themePrefs.hapticsEnabled)
            put("artworkSpringPhysics", themePrefs.artworkSpringPhysics)
            put("ambientGlowEnabled", themePrefs.ambientGlowEnabled)
            put("ambientGlowIntensity", themePrefs.ambientGlowIntensity)
            put("glassTintAlpha", themePrefs.glassTintAlpha)
            put("crossfadeSeconds", themePrefs.crossfadeSeconds)
            put("autoplayEnabled", themePrefs.autoplayEnabled)
            put("shaderColorMode", themePrefs.liquidGlassConfig.colorMode.name)
            put("shaderCustomColor1", themePrefs.liquidGlassConfig.customColor1)
            put("shaderCustomColor2", themePrefs.liquidGlassConfig.customColor2)
            put("shaderCustomColor3", themePrefs.liquidGlassConfig.customColor3)
            put("shaderSpeed", themePrefs.liquidGlassConfig.animationSpeed)
            put("shaderDistortion", themePrefs.liquidGlassConfig.distortionScale)
            put("shaderOpacity", themePrefs.liquidGlassConfig.overallOpacity)
            put("shaderEnabled", themePrefs.liquidGlassConfig.isEnabled)
        }
        prefs.edit().putString("theme_config", json.toString()).apply()
    }
}
