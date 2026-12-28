package com.cypher.music.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cypher.music.ui.theme.ResolvedThemeColors
import com.cypher.music.ui.utils.LocalIsTv
import com.cypher.music.ui.utils.tvFocusHighlight
import com.cypher.music.ui.utils.tvTextFieldFocusEscape

/**
 * Shared profile dialog. Used non-dismissible for first-launch onboarding and
 * dismissible when editing the name/photo from Settings, so both flows share one UI.
 */
@Composable
fun UsernameDialog(
    currentName: String,
    currentAvatarUri: String? = null,
    avatarColor: Color? = null,
    themeColors: ResolvedThemeColors,
    isOnboarding: Boolean,
    onConfirm: (name: String, avatarUri: Uri?, clearAvatar: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val isTv = LocalIsTv.current
    val defaultName = if (currentName.isBlank() && isOnboarding && isTv) "Cypher TV" else currentName
    var name by remember(currentName, isTv) { mutableStateOf(defaultName) }
    val confirmFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isTv, isOnboarding) {
        if (isTv && isOnboarding) {
            kotlinx.coroutines.delay(150)
            runCatching { confirmFocusRequester.requestFocus() }
        }
    }
    var pickedAvatarUri by remember(currentAvatarUri) { mutableStateOf<Uri?>(null) }
    var pendingCropUri by remember { mutableStateOf<Uri?>(null) }
    var clearAvatar by remember(currentAvatarUri) { mutableStateOf(false) }
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingCropUri = uri
        }
    }

    pendingCropUri?.let { cropSource ->
        AvatarCropDialog(
            sourceUri = cropSource,
            themeColors = themeColors,
            onConfirm = { croppedUri ->
                pickedAvatarUri = croppedUri
                clearAvatar = false
                pendingCropUri = null
            },
            onDismiss = { pendingCropUri = null }
        )
    }
    val previewUri = when {
        clearAvatar -> null
        pickedAvatarUri != null -> pickedAvatarUri?.toString()
        else -> currentAvatarUri
    }
    val hasAvatar = !previewUri.isNullOrBlank()
    val canSave = name.isNotBlank()

    Dialog(
        onDismissRequest = { if (!isOnboarding) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isOnboarding,
            dismissOnClickOutside = !isOnboarding
        )
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = themeColors.cardBackground,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (isOnboarding) "Bienvenido a Cypher" else "Tu perfil",
                    color = themeColors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = if (isOnboarding) {
                        "Elige tu nombre y, si quieres, una foto de perfil."
                    } else {
                        "Tu nombre y foto se actualizarán al instante en toda la aplicación."
                    },
                    color = themeColors.textSecondary,
                    fontSize = 13.sp
                )

                Spacer(modifier = Modifier.height(18.dp))

                Box(contentAlignment = Alignment.BottomEnd) {
                    ProfileAvatar(
                        avatarUri = previewUri,
                        backgroundColor = avatarColor ?: themeColors.accent,
                        size = 76.dp,
                        iconSize = 40.dp,
                        contentDescription = "Foto de perfil",
                        modifier = Modifier
                            .border(1.5.dp, themeColors.separator, CircleShape)
                            .clickable {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                    )
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(themeColors.accent)
                            .border(1.5.dp, themeColors.cardBackground, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (hasAvatar) "Cambiar foto" else "Añadir foto",
                        color = themeColors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    if (hasAvatar) {
                        Text(
                            text = "Quitar",
                            color = themeColors.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    pickedAvatarUri = null
                                    clearAvatar = true
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tu nombre") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = themeColors.textPrimary,
                        unfocusedTextColor = themeColors.textPrimary,
                        focusedBorderColor = themeColors.accent,
                        unfocusedBorderColor = themeColors.separator,
                        focusedLabelColor = themeColors.accent,
                        unfocusedLabelColor = themeColors.textSecondary,
                        cursorColor = themeColors.accent
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { if (canSave) onConfirm(name, pickedAvatarUri, clearAvatar) }
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvTextFieldFocusEscape(
                            onEnter = { if (canSave) onConfirm(name, pickedAvatarUri, clearAvatar) }
                        )
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isOnboarding) {
                        TextButton(onClick = onDismiss) {
                            Text(
                                text = "Cancelar",
                                color = themeColors.textSecondary,
                                fontSize = 15.sp
                            )
                        }
                    }

                    Button(
                        onClick = { if (canSave) onConfirm(name, pickedAvatarUri, clearAvatar) },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = themeColors.accent,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .focusRequester(confirmFocusRequester)
                            .tvFocusHighlight(
                                accentColor = Color.White,
                                shape = RoundedCornerShape(12.dp),
                                focusedScale = 1.05f
                            )
                    ) {
                        Text(
                            text = if (isOnboarding) "Empezar" else "Guardar",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}
