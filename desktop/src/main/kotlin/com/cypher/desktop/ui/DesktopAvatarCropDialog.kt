package com.cypher.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cypher.desktop.ui.glass.cypherGlass
import com.cypher.shared.image.AvatarCropMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Interactive 1:1 (square + circular mask) crop dialog for Desktop profile avatars.
 */
@Composable
fun DesktopAvatarCropDialog(
    sourceFile: File,
    accent: Color,
    onConfirm: (File) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var loadedImage by remember(sourceFile) { mutableStateOf<BufferedImage?>(null) }
    var loadFailed by remember(sourceFile) { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    var zoom by remember(sourceFile) { mutableFloatStateOf(1f) }
    var offsetX by remember(sourceFile) { mutableFloatStateOf(0f) }
    var offsetY by remember(sourceFile) { mutableFloatStateOf(0f) }

    val viewportDp = 260.dp
    val viewportPx = with(LocalDensity.current) { viewportDp.toPx() }

    LaunchedEffect(sourceFile) {
        loadFailed = false
        loadedImage = withContext(Dispatchers.IO) {
            runCatching { ImageIO.read(sourceFile) }.getOrNull()
        }
        if (loadedImage == null) loadFailed = true
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .width(380.dp)
                .clip(RoundedCornerShape(24.dp))
                .cypherGlass(accent = accent, cornerRadiusDp = 24f, opacity = 0.84f, density = 0.72f, strength = 0.90f)
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Ajustar foto de perfil",
                color = CypherColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Arrastra y ajusta el zoom para encuadrar (1:1).",
                color = CypherColors.TextTertiary,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(18.dp))

            Box(
                Modifier
                    .size(viewportDp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0A0A0D)),
                contentAlignment = Alignment.Center
            ) {
                val img = loadedImage
                if (img != null) {
                    val composeBmp = remember(img) { img.toComposeImageBitmap() }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(img, zoom) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val bounds = AvatarCropMath.computePanBounds(
                                        imageWidth = img.width,
                                        imageHeight = img.height,
                                        viewportPx = viewportPx,
                                        zoom = zoom
                                    )
                                    offsetX = (offsetX + dragAmount.x).coerceIn(-bounds.maxOffsetX, bounds.maxOffsetX)
                                    offsetY = (offsetY + dragAmount.y).coerceIn(-bounds.maxOffsetY, bounds.maxOffsetY)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = composeBmp,
                            contentDescription = "Vista previa de recorte",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoom
                                    scaleY = zoom
                                    translationX = offsetX
                                    translationY = offsetY
                                }
                        )
                    }

                    Canvas(Modifier.fillMaxSize()) {
                        val circlePath = Path().apply {
                            addOval(Rect(Offset.Zero, size))
                        }
                        clipPath(circlePath, clipOp = ClipOp.Difference) {
                            drawRect(Color.Black.copy(alpha = 0.58f))
                        }
                        drawCircle(
                            color = Color.White.copy(alpha = 0.55f),
                            radius = size.minDimension / 2f - 1f,
                            style = Stroke(width = 2f)
                        )
                    }
                } else if (loadFailed) {
                    Text("No se pudo leer la imagen", color = Color(0xFFFF453A), fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Zoom", color = CypherColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.width(10.dp))
                Slider(
                    value = zoom,
                    onValueChange = { nextZoom ->
                        zoom = nextZoom
                        val img = loadedImage
                        if (img != null) {
                            val bounds = AvatarCropMath.computePanBounds(
                                imageWidth = img.width,
                                imageHeight = img.height,
                                viewportPx = viewportPx,
                                zoom = nextZoom
                            )
                            offsetX = offsetX.coerceIn(-bounds.maxOffsetX, bounds.maxOffsetX)
                            offsetY = offsetY.coerceIn(-bounds.maxOffsetY, bounds.maxOffsetY)
                        }
                    },
                    valueRange = 1f..3f,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, enabled = !isSaving) {
                    Text("Cancelar", color = CypherColors.TextSecondary)
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val img = loadedImage ?: return@Button
                        isSaving = true
                        scope.launch {
                            val cropped = withContext(Dispatchers.IO) {
                                saveCroppedDesktopAvatar(img, viewportPx, zoom, offsetX, offsetY)
                            }
                            isSaving = false
                            if (cropped != null) onConfirm(cropped) else onDismiss()
                        }
                    },
                    enabled = loadedImage != null && !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (isSaving) "Guardando..." else "Aplicar", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun saveCroppedDesktopAvatar(
    source: BufferedImage,
    viewportPx: Float,
    zoom: Float,
    offsetX: Float,
    offsetY: Float
): File? {
    return runCatching {
        val crop = AvatarCropMath.computeSquareCropRect(
            imageWidth = source.width,
            imageHeight = source.height,
            viewportPx = viewportPx,
            zoom = zoom,
            offsetX = offsetX,
            offsetY = offsetY
        )
        val targetSize = 512
        val out = BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(
            source,
            0, 0, targetSize, targetSize,
            crop.left, crop.top, crop.left + crop.size, crop.top + crop.size,
            null
        )
        g.dispose()
        val temp = File.createTempFile("cypher_avatar_crop_", ".png")
        ImageIO.write(out, "png", temp)
        temp
    }.getOrNull()
}
