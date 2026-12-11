package com.cypher.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Un QR real ocupa como mucho unos 2,3 KB; por encima el codificador falla. */
private const val MAX_QR_BYTES = 2300

/**
 * A QR drawn straight from zxing's bit matrix: no bitmap round trip, so it stays crisp at
 * any size and follows the theme colours. It carries the same cypher://p2p code the user
 * can copy as text, which is how a playlist travels between devices without a server.
 *
 * When the code does not fit in a QR (a long playlist with titles), the box says so instead
 * of leaving a blank white square, which is what the encoder failure used to look like.
 */
@Composable
fun QrCode(
    content: String,
    size: Dp = 240.dp,
    dark: Color = Color(0xFF14101A),
    light: Color = Color(0xFFF2EDF2)
) {
    val tooLarge = remember(content) { content.toByteArray(Charsets.UTF_8).size > MAX_QR_BYTES }
    val matrix = remember(content, tooLarge) {
        if (tooLarge) {
            null
        } else {
            runCatching {
                val hints = mapOf(
                    EncodeHintType.CHARACTER_SET to "UTF-8",
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
                    EncodeHintType.MARGIN to 1
                )
                QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 512, 512, hints)
            }.getOrNull()
        }
    }

    Box(
        Modifier.size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(light)
            .padding(10.dp)
    ) {
        if (matrix == null) {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "El código no cabe en un QR",
                    color = dark,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Esta lista es muy larga. Usa «Copiar código» y pégalo en el móvil.",
                    color = dark.copy(alpha = 0.62f),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                )
            }
            return@Box
        }
        Canvas(Modifier.fillMaxSize()) {
            val cells = matrix.width
            // The canvas already excludes the padding, so its own width is the real size.
            val cell = this.size.width / cells
            for (y in 0 until cells) {
                for (x in 0 until cells) {
                    if (!matrix.get(x, y)) continue
                    drawRect(
                        color = dark,
                        topLeft = Offset(x * cell, y * cell),
                        size = Size(cell + 0.5f, cell + 0.5f)
                    )
                }
            }
        }
    }
}
