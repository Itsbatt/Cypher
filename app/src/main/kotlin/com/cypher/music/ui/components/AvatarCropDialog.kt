package com.cypher.music.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cypher.music.ui.theme.ResolvedThemeColors
import com.cypher.shared.image.AvatarCropMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Interactive 1:1 (square + circular mask) crop dialog shown after picking a profile image.
 */
@Composable
fun AvatarCropDialog(
    sourceUri: Uri,
    themeColors: ResolvedThemeColors,
    onConfirm: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loadedBitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var loadFailed by remember(sourceUri) { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    var zoom by remember(sourceUri) { mutableFloatStateOf(1f) }
    var offsetX by remember(sourceUri) { mutableFloatStateOf(0f) }
    var offsetY by remember(sourceUri) { mutableFloatStateOf(0f) }

    val viewportDp = 260.dp
    val viewportPx = with(LocalDensity.current) { viewportDp.toPx() }

    LaunchedEffect(sourceUri) {
        loadFailed = false
        loadedBitmap = withContext(Dispatchers.IO) {
            decodeScaledBitmap(context, sourceUri, maxDimension = 1600)
        }
        if (loadedBitmap == null) loadFailed = true
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ApplySheetWindowBlur(enabled = true, blurRadiusDp = 26.dp)
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = themeColors.cardBackground.copy(alpha = 0.94f),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Ajustar foto de perfil",
                    color = themeColors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Arrastra y haz zoom para encuadrar tu avatar (1:1).",
                    color = themeColors.textSecondary,
                    fontSize = 12.sp
                )

                Spacer(modifier = Modifier.height(18.dp))

                Box(
                    modifier = Modifier
                        .size(viewportDp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0A0A0D)),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = loadedBitmap
                    if (bmp != null) {
                        val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(bmp) {
                                    detectTransformGestures { _, pan, gestureZoom, _ ->
                                        val nextZoom = (zoom * gestureZoom).coerceIn(1f, 3f)
                                        val bounds = AvatarCropMath.computePanBounds(
                                            imageWidth = bmp.width,
                                            imageHeight = bmp.height,
                                            viewportPx = viewportPx,
                                            zoom = nextZoom
                                        )
                                        zoom = nextZoom
                                        offsetX = (offsetX + pan.x).coerceIn(-bounds.maxOffsetX, bounds.maxOffsetX)
                                        offsetY = (offsetY + pan.y).coerceIn(-bounds.maxOffsetY, bounds.maxOffsetY)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = imageBitmap,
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

                        // Circular avatar mask overlay
                        ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                            val circlePath = Path().apply {
                                addOval(
                                    androidx.compose.ui.geometry.Rect(
                                        Offset.Zero,
                                        size
                                    )
                                )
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
                        Text(
                            text = "No se pudo cargar la imagen",
                            color = Color(0xFFFF453A),
                            fontSize = 13.sp
                        )
                    } else {
                        CircularProgressIndicator(
                            color = themeColors.accent,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Zoom",
                        color = themeColors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Slider(
                        value = zoom,
                        onValueChange = { nextZoom ->
                            val bmp = loadedBitmap
                            zoom = nextZoom
                            if (bmp != null) {
                                val bounds = AvatarCropMath.computePanBounds(
                                    imageWidth = bmp.width,
                                    imageHeight = bmp.height,
                                    viewportPx = viewportPx,
                                    zoom = nextZoom
                                )
                                offsetX = offsetX.coerceIn(-bounds.maxOffsetX, bounds.maxOffsetX)
                                offsetY = offsetY.coerceIn(-bounds.maxOffsetY, bounds.maxOffsetY)
                            }
                        },
                        valueRange = 1f..3f,
                        colors = SliderDefaults.colors(
                            thumbColor = themeColors.accent,
                            activeTrackColor = themeColors.accent
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isSaving
                    ) {
                        Text("Cancelar", color = themeColors.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val bmp = loadedBitmap ?: return@Button
                            isSaving = true
                            scope.launch {
                                val outUri = withContext(Dispatchers.IO) {
                                    saveCroppedAvatar(
                                        context = context,
                                        source = bmp,
                                        viewportPx = viewportPx,
                                        zoom = zoom,
                                        offsetX = offsetX,
                                        offsetY = offsetY
                                    )
                                }
                                isSaving = false
                                if (outUri != null) {
                                    onConfirm(outUri)
                                } else {
                                    onDismiss()
                                }
                            }
                        },
                        enabled = loadedBitmap != null && !isSaving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = themeColors.accent,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isSaving) "Guardando..." else "Aplicar",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

private fun decodeScaledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxSide = maxOf(info.size.width, info.size.height)
                if (maxSide > maxDimension) {
                    val ratio = maxDimension.toFloat() / maxSide.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * ratio).toInt().coerceAtLeast(1),
                        (info.size.height * ratio).toInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        }
    }.getOrNull()
}

private fun saveCroppedAvatar(
    context: Context,
    source: Bitmap,
    viewportPx: Float,
    zoom: Float,
    offsetX: Float,
    offsetY: Float
): Uri? {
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
        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val srcRect = Rect(crop.left, crop.top, crop.left + crop.size, crop.top + crop.size)
        val dstRect = Rect(0, 0, targetSize, targetSize)
        canvas.drawBitmap(source, srcRect, dstRect, null)

        val outFile = File(context.cacheDir, "avatar_crop_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { fos ->
            output.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        output.recycle()
        Uri.fromFile(outFile)
    }.getOrNull()
}
