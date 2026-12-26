package com.cypher.music.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cypher.music.data.LiquidGlassConfig
import com.cypher.music.data.ShaderColorMode
import com.cypher.music.ui.theme.AmbientArtworkColors
import com.cypher.music.ui.theme.IosDarkBackground
import com.cypher.music.ui.theme.LocalReducedMotion

// High-performance solid surface modifier (Anti-Glassmorphism container)
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(16.dp),
    backgroundColor: Color = Color(0xFF18181B),
    borderColor: Color = Color(0xFF27272A),
    borderWidth: Dp = 1.dp
): Modifier = this
    .clip(shape)
    .background(backgroundColor)
    .border(borderWidth, borderColor, shape)

fun Modifier.liquidGlassFloating(
    shape: Shape = RoundedCornerShape(24.dp)
): Modifier = this.liquidGlass(
    shape = shape,
    backgroundColor = Color(0xFF18181B),
    borderColor = Color(0xFF27272A),
    borderWidth = 1.dp
)

/**
 * Android Graphics Shading Language (AGSL) Liquid Glass Fluid Mesh Shader.
 * Generates an organic, flowing chromatic mesh gradient with smooth domain warping,
 * optical dispersion, and delicate AMOLED glass grain — authentic Apple Music ambient glow.
 */
private const val AGSL_LIQUID_GLASS = """
    uniform float2 iResolution;
    uniform float iTime;
    uniform float iSpeed;
    uniform float iDistortion;
    uniform float iOpacity;
    uniform half4 color1;
    uniform half4 color2;
    uniform half4 color3;

    half4 main(in float2 fragCoord) {
        float2 uv = fragCoord.xy / iResolution.xy;
        float aspect = iResolution.x / iResolution.y;
        float2 p = uv;
        p.x *= aspect;

        float t = iTime * iSpeed * 0.32;

        // Smooth organic convection warping (low frequency, no harsh wrinkles)
        float warpFactor = clamp(iDistortion, 0.0, 2.0) * 0.32;
        float2 flow = float2(
            sin(p.y * 2.2 + t * 0.65) * 0.6 + cos(p.x * 1.5 - t * 0.45) * 0.4,
            cos(p.x * 2.2 + t * 0.55) * 0.6 + sin(p.y * 1.5 + t * 0.35) * 0.4
        ) * warpFactor;

        float2 warpedP = p + flow;

        // 3 Organic floating chromatic cores (metaballs)
        // Core 1 (Dominant): Upper drifting luminous mass
        float2 c1 = float2(0.35 * aspect, 0.32) + float2(sin(t * 0.52), cos(t * 0.42)) * 0.22;
        float d1 = length(warpedP - c1);
        float w1 = smoothstep(0.92, 0.05, d1);

        // Core 2 (Secondary): Lower right circulating mass
        float2 c2 = float2(0.68 * aspect, 0.68) + float2(cos(t * 0.44), sin(t * 0.54)) * 0.24;
        float d2 = length(warpedP - c2);
        float w2 = smoothstep(0.88, 0.05, d2);

        // Core 3 (Accent): Weaving organic fluid accent
        float2 c3 = float2(0.42 * aspect, 0.80) + float2(sin(t * 0.62 + 1.2), cos(t * 0.48 + 0.9)) * 0.20;
        float d3 = length(warpedP - c3);
        float w3 = smoothstep(0.72, 0.05, d3);

        // Deep rich OLED base tone
        half3 baseDark = half3(0.05, 0.05, 0.07);

        // Velvet fluid color blending
        half3 col = baseDark;
        col = mix(col, color1.rgb * 0.92, clamp(w1 * 1.25, 0.0, 1.0));
        col = mix(col, color2.rgb * 0.88, clamp(w2 * 1.15, 0.0, 1.0));
        col += color3.rgb * (w3 * 0.70);

        // Native GPU Chromatic Aberration & Optical Dispersion at fluid boundaries
        float edge = abs(w1 - w2);
        float dispersion = smoothstep(0.32, 0.0, edge) * 0.18 * clamp(iDistortion, 0.1, 2.0);
        col.r += dispersion * color1.r;
        col.b += dispersion * color3.b;
        col.g += dispersion * 0.5 * color2.g;

        // Soft vertical depth falloff ensuring foreground text & controls are 100% legible
        float vignette = smoothstep(1.35, 0.35, length((uv - 0.5) * float2(1.1, 1.25)));
        col *= mix(0.82, 1.05, vignette);

        // Fine analog glass dithering to eliminate 8-bit banding on mobile OLEDs
        float grain = (fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453) - 0.5) * 0.022;
        col += half3(grain);

        return half4(clamp(col, 0.0, 1.0), iOpacity);
    }
"""

/**
 * Full AGSL Liquid Glass Ambient Background.
 * Renders on Android 13+ (API 33+) via native RuntimeShader.
 * Seamlessly falls back to an animated multi-layer radial gradient on API < 33.
 *
 * The shader repaints every frame while it runs, which is a 60 Hz wake-up even when the
 * song is paused. [animate] lets the caller stop the drift in that case: the same
 * palette is then drawn once, with no shader and no frames. A backgrounded app gets the
 * frozen picture too, so a paused Now Playing screen costs nothing.
 */
@Composable
fun LiquidGlassBackground(
    config: LiquidGlassConfig,
    dynamicColors: AmbientArtworkColors,
    modifier: Modifier = Modifier,
    animate: Boolean = true
) {
    if (!config.isEnabled || config.overallOpacity <= 0.01f) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(IosDarkBackground)
        )
        return
    }

    // Resolve 3 palette colors based on selected mode
    val (col1, col2, col3) = remember(config.colorMode, config.customColor1, config.customColor2, config.customColor3, dynamicColors) {
        if (config.colorMode == ShaderColorMode.DYNAMIC) {
            Triple(
                dynamicColors.dominant,
                dynamicColors.secondary,
                dynamicColors.accent
            )
        } else {
            Triple(
                Color(config.customColor1),
                Color(config.customColor2),
                Color(config.customColor3)
            )
        }
    }

    // Reduced motion (adjustment in Settings or the system accessibility setting),
    // paused playback or a backgrounded window: no AGSL shader and no drifting
    // animation, just the palette frozen in place. This is the battery saver for the
    // 60 fps `setRequestedFrameRate` loop.
    if (LocalReducedMotion.current || !animate || !isWindowResumed()) {
        StaticLiquidGlassRenderer(
            col1 = col1,
            col2 = col2,
            col3 = col3,
            opacity = config.overallOpacity,
            modifier = modifier
        )
        return
    }

    val infiniteTransition = rememberInfiniteTransition(label = "LiquidGlassTransition")
    val animTime by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 100000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "LiquidGlassTime"
    )
    val timeProvider = remember { { animTime } }

    // Native 100% GPU-accelerated AGSL RuntimeShader (Android 13 / API 33+).
    // android.graphics.RuntimeShader does not exist before API 33, so creating it
    // on Android 10 crashed Now Playing with NoClassDefFoundError. Older versions
    // use the documented animated gradient fallback instead.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AgslLiquidGlassRenderer(
            col1 = col1,
            col2 = col2,
            col3 = col3,
            timeProvider = timeProvider,
            speed = config.animationSpeed,
            distortion = config.distortionScale,
            opacity = config.overallOpacity,
            modifier = modifier
        )
    } else {
        LegacyLiquidGlassRenderer(
            col1 = col1,
            col2 = col2,
            col3 = col3,
            timeProvider = timeProvider,
            opacity = config.overallOpacity,
            modifier = modifier
        )
    }
}

/**
 * True while the window is in front. A paused app must not ask the GPU for frames.
 */
@Composable
private fun isWindowResumed(): Boolean {
    val owner = LocalLifecycleOwner.current
    var resumed by remember(owner) {
        mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

/**
 * Reduced-motion variant: the same three palette pools, drawn once with no shader
 * and no animation. Keeps the artwork-driven colour identity without motion.
 */
@Composable
private fun StaticLiquidGlassRenderer(
    col1: Color,
    col2: Color,
    col3: Color,
    opacity: Float,
    modifier: Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(IosDarkBackground)
            .drawWithCache {
                val radius = size.maxDimension * 0.95f
                val top = Brush.radialGradient(
                    colors = listOf(col1.copy(alpha = opacity * 0.55f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(size.width * 0.18f, size.height * 0.10f),
                    radius = radius
                )
                val side = Brush.radialGradient(
                    colors = listOf(col2.copy(alpha = opacity * 0.45f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(size.width * 0.95f, size.height * 0.55f),
                    radius = radius
                )
                val bottom = Brush.radialGradient(
                    colors = listOf(col3.copy(alpha = opacity * 0.35f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(size.width * 0.32f, size.height * 0.96f),
                    radius = radius
                )
                onDrawBehind {
                    drawRect(brush = top)
                    drawRect(brush = side)
                    drawRect(brush = bottom)
                }
            }
    )
}

/**
 * API 29-32 ambient glow: three slowly drifting radial pools over the OLED base.
 * Visually the same family as the shader, without needing RuntimeShader.
 */
@Composable
private fun LegacyLiquidGlassRenderer(
    col1: Color,
    col2: Color,
    col3: Color,
    timeProvider: () -> Float,
    opacity: Float,
    modifier: Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(IosDarkBackground)
            .drawWithCache {
                val radius = size.maxDimension * 0.95f
                onDrawBehind {
                    val drift = (kotlin.math.sin(timeProvider() / 100f) * 0.5f + 0.5f)
                    val top = Brush.radialGradient(
                        colors = listOf(col1.copy(alpha = opacity * 0.55f), Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * (0.10f + 0.12f * drift), size.height * 0.08f),
                        radius = radius
                    )
                    val side = Brush.radialGradient(
                        colors = listOf(col2.copy(alpha = opacity * 0.45f), Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.95f, size.height * (0.50f + 0.18f * (1f - drift))),
                        radius = radius
                    )
                    val bottom = Brush.radialGradient(
                        colors = listOf(col3.copy(alpha = opacity * 0.35f), Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * (0.30f + 0.10f * (1f - drift)), size.height * 0.96f),
                        radius = radius
                    )
                    drawRect(brush = top)
                    drawRect(brush = side)
                    drawRect(brush = bottom)
                }
            }
    )
}

/*
 * RuntimeShader is API 33+. The caller already gates on TIRAMISU, but lint cannot see
 * the check through the composable lambda, so the requirement is declared here instead
 * of silencing the analysis for the whole file.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslLiquidGlassRenderer(
    col1: Color,
    col2: Color,
    col3: Color,
    timeProvider: () -> Float,
    speed: Float,
    distortion: Float,
    opacity: Float,
    modifier: Modifier
) {
    val shader = remember { RuntimeShader(AGSL_LIQUID_GLASS) }
    val brush = remember(shader) { ShaderBrush(shader) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(IosDarkBackground)
            .drawWithCache {
                shader.setFloatUniform("iResolution", size.width, size.height)
                shader.setFloatUniform("iSpeed", speed)
                shader.setFloatUniform("iDistortion", distortion)
                shader.setFloatUniform("iOpacity", opacity)

                shader.setFloatUniform("color1", col1.red, col1.green, col1.blue, col1.alpha)
                shader.setFloatUniform("color2", col2.red, col2.green, col2.blue, col2.alpha)
                shader.setFloatUniform("color3", col3.red, col3.green, col3.blue, col3.alpha)

                onDrawBehind {
                    // Read animated time strictly in the Draw phase to avoid 60-120 Hz recomposition.
                    shader.setFloatUniform("iTime", timeProvider())
                    drawRect(brush = brush)
                }
            }
    )
}

/**
 * Backward-compatible AmbientMeshBackground bridging to the new customizable LiquidGlassBackground.
 */
@Composable
fun AmbientMeshBackground(
    colors: AmbientArtworkColors,
    intensity: Float = 0.65f,
    modifier: Modifier = Modifier,
    config: LiquidGlassConfig = LiquidGlassConfig(overallOpacity = intensity)
) {
    LiquidGlassBackground(
        config = config.copy(overallOpacity = intensity),
        dynamicColors = colors,
        modifier = modifier
    )
}
