package com.cypher.music.ui.utils

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Provides whether the app is currently running on an Android TV / Leanback device.
 * Defaults to false so phones and tablets keep their exact mobile layout.
 */
val LocalIsTv = staticCompositionLocalOf { false }

/**
 * Detects Android TV reliably across Android TV, Google TV, and Xiaomi/MiTV builds.
 */
fun Context.isAndroidTv(): Boolean {
    val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    if (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
        return true
    }
    val pm = packageManager
    return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        @Suppress("DEPRECATION")
        pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
}

/**
 * Adds a high-contrast D-pad focus ring, subtle scale pop, and translucent highlight
 * whenever this node receives hardware/remote focus. No-op visually when unfocused,
 * so touch devices are unaffected while TV and keyboard users always see where the
 * remote cursor is.
 */
fun Modifier.tvFocusHighlight(
    accentColor: Color = Color(0xFF9D7BB0),
    shape: Shape = RoundedCornerShape(14.dp),
    focusedScale: Float = 1.03f,
    borderWidth: Dp = 2.5.dp,
    fillAlpha: Float = 0.14f,
    onFocusedChanged: ((Boolean) -> Unit)? = null
): Modifier = composed {
    val isTv = LocalIsTv.current
    var isFocused by remember { mutableStateOf(false) }
    val scaleModifier = if (isTv) {
        // Skip per-item spring animations on low-power TV GPUs so rapid D-pad scrolling stays 60fps.
        Modifier
    } else {
        val scale by animateFloatAsState(
            targetValue = if (isFocused) focusedScale else 1f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
            label = "TvFocusScale"
        )
        Modifier.scale(scale)
    }
    this
        .then(scaleModifier)
        .onFocusChanged { state ->
            val nowFocused = state.isFocused || state.hasFocus
            if (isFocused != nowFocused) {
                isFocused = nowFocused
                onFocusedChanged?.invoke(nowFocused)
            }
        }
        .then(
            if (isFocused) {
                Modifier
                    .background(accentColor.copy(alpha = fillAlpha), shape)
                    .border(borderWidth, accentColor, shape)
            } else {
                Modifier
            }
        )
}

/**
 * Prevents Compose text fields from trapping Android TV D-pad Up/Down navigation.
 * Pressing DirectionDown / DirectionUp moves focus cleanly out of the text field.
 */
fun Modifier.tvTextFieldFocusEscape(
    onEnter: (() -> Unit)? = null
): Modifier = composed {
    val focusManager = LocalFocusManager.current
    this.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionDown -> {
                focusManager.moveFocus(FocusDirection.Down)
                true
            }
            Key.DirectionUp -> {
                focusManager.moveFocus(FocusDirection.Up)
                true
            }
            Key.Enter, Key.NumPadEnter -> {
                if (onEnter != null) {
                    onEnter()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }
}

/**
 * Global Android TV D-pad focus indication provided via `LocalIndication` at app root.
 * Every clickable, IconButton, Button, TextButton, Switch, and sheet item across the
 * entire app automatically renders a crisp glowing border + subtle tint when focused
 * by the TV remote, with zero per-composable overhead.
 */
data class TvFocusIndication(
    private val accentColor: Color = Color(0xFF9D7BB0),
    private val cornerRadiusDp: Dp = 12.dp,
    private val borderWidthDp: Dp = 2.5.dp
) : IndicationNodeFactory {

    override fun create(interactionSource: InteractionSource): DelegatableNode =
        TvFocusIndicationNode(
            interactionSource = interactionSource,
            accentColor = accentColor,
            cornerRadiusDp = cornerRadiusDp,
            borderWidthDp = borderWidthDp
        )

    private class TvFocusIndicationNode(
        private val interactionSource: InteractionSource,
        private val accentColor: Color,
        private val cornerRadiusDp: Dp,
        private val borderWidthDp: Dp
    ) : Modifier.Node(), DrawModifierNode {

        private var isFocused = false
        private var isPressed = false

        override fun onAttach() {
            coroutineScope.launch {
                var focusCount = 0
                var pressCount = 0
                interactionSource.interactions.collect { interaction ->
                    when (interaction) {
                        is FocusInteraction.Focus -> focusCount++
                        is FocusInteraction.Unfocus -> focusCount = (focusCount - 1).coerceAtLeast(0)
                        is PressInteraction.Press -> pressCount++
                        is PressInteraction.Release, is PressInteraction.Cancel ->
                            pressCount = (pressCount - 1).coerceAtLeast(0)
                    }
                    val nextFocused = focusCount > 0
                    val nextPressed = pressCount > 0
                    if (nextFocused != isFocused || nextPressed != isPressed) {
                        isFocused = nextFocused
                        isPressed = nextPressed
                        invalidateDraw()
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (isFocused || isPressed) {
                val radiusPx = cornerRadiusDp.toPx().coerceAtMost(size.minDimension / 2f)
                val strokePx = borderWidthDp.toPx()
                val inset = strokePx / 2f
                val fillAlpha = if (isPressed) 0.24f else 0.14f
                drawRoundRect(
                    color = accentColor.copy(alpha = fillAlpha),
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(inset, inset),
                    size = Size(
                        (size.width - strokePx).coerceAtLeast(0f),
                        (size.height - strokePx).coerceAtLeast(0f)
                    ),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(width = strokePx)
                )
            }
        }
    }
}
