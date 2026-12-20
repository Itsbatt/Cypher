package com.cypher.music.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.cypher.music.data.ThemePreferences

/**
 * Tracks active modal sheets/menus so the main window content can apply a real
 * RenderEffect backdrop blur on Android 12+ (API 31+) regardless of whether
 * system-level cross-window blur is enabled by the device/emulator.
 */
class BackdropBlurController {
    var activeCount by mutableIntStateOf(0)
        private set
    var blurRadiusDp by mutableStateOf(24.dp)
        private set

    fun acquire(radiusDp: Dp) {
        blurRadiusDp = radiusDp
        activeCount++
    }

    fun release() {
        activeCount = (activeCount - 1).coerceAtLeast(0)
    }
}

val LocalBackdropBlurController = compositionLocalOf<BackdropBlurController?> { null }

/**
 * Applies real hardware-accelerated window blur behind ModalBottomSheet / Dialog
 * windows on Android 12+ (API 31+), and coordinates in-window RenderEffect backdrop
 * blur via [LocalBackdropBlurController] so the underlying UI is always blurred.
 */
@Composable
fun ApplySheetWindowBlur(
    enabled: Boolean = true,
    blurRadiusDp: Dp = 28.dp
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val blurPx = with(density) { blurRadiusDp.roundToPx().coerceAtLeast(1) }
    val blurController = LocalBackdropBlurController.current

    DisposableEffect(enabled, blurRadiusDp, blurController) {
        if (enabled && blurController != null) {
            blurController.acquire(blurRadiusDp)
            onDispose { blurController.release() }
        } else {
            onDispose { }
        }
    }

    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.setBackgroundBlurRadius(blurPx)
            window.setDimAmount(0.36f)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setBackgroundBlurRadius(0)
            }
            window.setDimAmount(0.55f)
        }
    }
}

/**
 * Translucent glassmorphism surface overlay for modal sheets and contextual menus.
 * Pairs with [ApplySheetWindowBlur] and a translucent `containerColor` on the sheet.
 */
fun Modifier.cypherGlassSheetSurface(
    themePrefs: ThemePreferences,
    shape: Shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
): Modifier = composed {
    val accent = Color(themePrefs.accentColor)
    val tintAlpha = themePrefs.glassTintAlpha.coerceIn(0.04f, 0.16f)
    this
        .clip(shape)
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    accent.copy(alpha = tintAlpha),
                    Color(0xFF141418).copy(alpha = 0.28f),
                    Color(0xFF0E0E12).copy(alpha = 0.42f)
                )
            )
        )
        .border(
            width = 1.dp,
            color = Color.White.copy(alpha = 0.14f),
            shape = shape
        )
}

/**
 * Computes a translucent container color that lets hardware window blur shine through
 * on Android 12+ while staying legible on older Android versions.
 */
fun cypherSheetContainerColor(
    themePrefs: ThemePreferences,
    baseColor: Color = Color(0xFF141418)
): Color {
    val glassEnabled = themePrefs.liquidGlassConfig.isEnabled
    val supportsWindowBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val alpha = when {
        glassEnabled && supportsWindowBlur ->
            themePrefs.liquidGlassConfig.overallOpacity.coerceIn(0.62f, 0.80f)
        glassEnabled ->
            themePrefs.liquidGlassConfig.overallOpacity.coerceIn(0.84f, 0.94f)
        else -> 0.96f
    }
    return baseColor.copy(alpha = alpha)
}
