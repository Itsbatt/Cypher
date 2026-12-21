package com.cypher.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cypher.desktop.app.AppState
import com.cypher.desktop.ui.glass.cypherGlass
import java.awt.Desktop
import java.net.URI

/**
 * Selector de dispositivos Cypher Connect + emparejamiento QR.
 * Permite elegir si el sonido y los controles actúan sobre este PC o sobre el móvil conectado,
 * transferir la canción actual en ambos sentidos o emparejar un nuevo dispositivo por QR.
 */
@Composable
fun ConnectServerDialog(
    state: AppState,
    accent: Color,
    onDismiss: () -> Unit
) {
    val connectHighlight = remember(accent) { accent.vividConnectAccent() }
    val ui by state.state.collectAsState()
    val pb by state.playback.collectAsState()
    val phone = ui.connectedPhone
    val phoneOnline = ui.isPhoneConnected
    val controllingPhone = ui.isControllingPhone

    var activeIp by remember { mutableStateOf(state.connectServer.lanIp) }
    val allIps = remember { state.connectServer.findAllLanIps() }
    val connectUrl = "http://$activeIp:${state.connectServer.port}?token=${state.connectServer.token}"
    var showQrSection by remember(phoneOnline) { mutableStateOf(!phoneOnline) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .width(440.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .cypherGlass(accent = accent, cornerRadiusDp = 24f, opacity = 0.80f, density = 0.70f, strength = 0.90f)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
                    .clickable(enabled = false) {}
                    .padding(24.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    // Header
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Smartphone,
                                contentDescription = null,
                                tint = if (controllingPhone) connectHighlight else accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    "Cypher Connect",
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Elige en qué dispositivo quieres escuchar y controlar",
                                    color = Color.White.copy(alpha = 0.55f),
                                    fontSize = 11.sp
                                )
                            }
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, "Cerrar", tint = Color.White.copy(alpha = 0.7f))
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Dispositivo 1: Este ordenador
                    val pcActive = !controllingPhone
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (pcActive) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.03f))
                            .border(
                                1.dp,
                                if (pcActive) connectHighlight.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable {
                                if (controllingPhone) state.setControlPhoneActive(false)
                                onDismiss()
                            }
                            .padding(14.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Computer,
                                contentDescription = null,
                                tint = if (pcActive) connectHighlight else Color.White.copy(alpha = 0.6f),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Este ordenador", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (pcActive) "Dispositivo activo • Altavoces del PC" else "Haz clic para controlar este PC",
                                    color = if (pcActive) connectHighlight else Color.White.copy(alpha = 0.5f),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (pcActive) {
                                Icon(Icons.Rounded.Check, "Activo", tint = connectHighlight, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Dispositivo 2: Móvil conectado (si está en línea)
                    if (phoneOnline && phone != null) {
                        val phoneSubtitle = when {
                            controllingPhone && phone.title.isNotBlank() ->
                                "Controlando móvil • ${phone.title}"
                            controllingPhone ->
                                "Controlando móvil • Altavoces del teléfono"
                            phone.title.isNotBlank() ->
                                "Conectado • ${phone.title}"
                            else ->
                                "Conectado • Haz clic para controlar el móvil"
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (controllingPhone) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.03f))
                                .border(
                                    1.dp,
                                    if (controllingPhone) connectHighlight.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f),
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    state.setControlPhoneActive(true)
                                    onDismiss()
                                }
                                .padding(14.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Smartphone,
                                    contentDescription = null,
                                    tint = if (controllingPhone) connectHighlight else Color.White.copy(alpha = 0.6f),
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        phone.deviceName.ifBlank { "Cypher Móvil" },
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        phoneSubtitle,
                                        color = if (controllingPhone) connectHighlight else Color.White.copy(alpha = 0.5f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (controllingPhone) {
                                    Icon(Icons.Rounded.Check, "Activo", tint = connectHighlight, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Handoff rápido bidireccional PC <-> Móvil
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (pb.track != null) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(accent.copy(alpha = 0.16f))
                                        .border(1.dp, accent.copy(alpha = 0.32f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            state.sendCurrentTrackToPhone()
                                            onDismiss()
                                        }
                                        .padding(vertical = 10.dp, horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Enviar actual al móvil", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (phone.title.isNotBlank()) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            state.pullTrackFromPhoneToPc()
                                            onDismiss()
                                        }
                                        .padding(vertical = 10.dp, horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Traer del móvil al PC", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Botón desplegable para QR si ya hay un móvil conectado
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .clickable { showQrSection = !showQrSection }
                                .padding(vertical = 9.dp, horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.QrCode2, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (showQrSection) "Ocultar código QR" else "Mostrar código QR / Web Remote",
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    if (showQrSection) {
                        Spacer(Modifier.height(14.dp))

                        Text(
                            "Escanea este código QR con la app de Cypher en tu móvil conectado a la misma red Wi-Fi.",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(16.dp))

                        Box(
                            Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(8.dp)
                        ) {
                            QrCode(
                                content = connectUrl,
                                size = 180.dp,
                                dark = Color(0xFF14101A),
                                light = Color.White
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Box(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                connectUrl,
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (allIps.size > 1) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Adaptador:", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp)
                                allIps.forEach { ip ->
                                    val isSelected = ip == activeIp
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isSelected) accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.05f))
                                            .border(1.dp, if (isSelected) accent else Color.Transparent, RoundedCornerShape(6.dp))
                                            .clickable {
                                                activeIp = ip
                                                state.connectServer.activeIp = ip
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            ip,
                                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.7f),
                                            fontSize = 10.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        if (!phoneOnline && pb.track != null) {
                            Button(
                                onClick = {
                                    state.sendCurrentTrackToPhone()
                                    onDismiss()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = accent),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(40.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Smartphone,
                                    contentDescription = null,
                                    tint = Color(0xFF14101A),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Enviar canción actual al móvil",
                                    color = Color(0xFF14101A),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                        }

                        Button(
                            onClick = {
                                runCatching {
                                    Desktop.getDesktop().browse(URI(connectUrl))
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.12f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Icon(
                                Icons.Rounded.OpenInBrowser,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Probar mando web en este equipo",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
