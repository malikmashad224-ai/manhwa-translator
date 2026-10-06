package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.UserSettings
import com.example.ui.theme.MangaCardBorder
import com.example.ui.theme.MangaPrimary
import com.example.ui.theme.MangaSecondary
import com.example.ui.theme.MangaSurface
import com.example.ui.theme.MangaSurfaceVariant
import com.example.ui.theme.MangaTextPrimary
import com.example.ui.theme.MangaTextSecondary

@Composable
fun SettingsDialog(
    currentSettings: UserSettings,
    onSave: (UserSettings) -> Unit,
    onDismiss: () -> Unit
) {
    var provider by remember { mutableStateOf(currentSettings.translationProvider) }
    var apiKey by remember { mutableStateOf(currentSettings.customApiKey) }
    var ballSize by remember { mutableIntStateOf(currentSettings.floatingBallSizeDp) }
    var ballAlpha by remember { mutableFloatStateOf(currentSettings.floatingBallAlpha) }
    var maskOriginal by remember { mutableStateOf(currentSettings.maskOriginalText) }
    var preserveStyle by remember { mutableStateOf(currentSettings.preserveDialogueStyle) }
    var enhanceContrast by remember { mutableStateOf(currentSettings.enhanceContrast) }
    var upscaleSmall by remember { mutableStateOf(currentSettings.upscaleSmallText) }
    var adBlockMode by remember { mutableStateOf(currentSettings.adBlockMode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Translator Settings",
                color = MangaTextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
        },
        containerColor = MangaSurface,
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Translation Provider
                Text("Translation Engine", color = MangaTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MangaSurfaceVariant),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = provider == "Google",
                                onClick = { provider = "Google" },
                                colors = RadioButtonDefaults.colors(selectedColor = MangaPrimary)
                            )
                            Text("Google Translate (Free & Fast)", color = MangaTextPrimary, fontSize = 14.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = provider == "Gemini",
                                onClick = { provider = "Gemini" },
                                colors = RadioButtonDefaults.colors(selectedColor = MangaPrimary)
                            )
                            Text("Gemini 2.5 Flash (Comic Nuances)", color = MangaTextPrimary, fontSize = 14.sp)
                        }
                    }
                }

                if (provider == "Gemini") {
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Gemini API Key (Optional if configured)") },
                        placeholder = { Text("AIzaSy...") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MangaPrimary,
                            unfocusedBorderColor = MangaCardBorder,
                            focusedTextColor = MangaTextPrimary,
                            unfocusedTextColor = MangaTextPrimary
                        ),
                        singleLine = true
                    )
                }

                // Floating Ball Controls
                Text("Floating Overlay Ball", color = MangaTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Ball Size", color = MangaTextSecondary, fontSize = 13.sp)
                        Text("${ballSize}dp", color = MangaPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = ballSize.toFloat(),
                        onValueChange = { ballSize = it.toInt() },
                        valueRange = 40f..72f,
                        colors = SliderDefaults.colors(thumbColor = MangaPrimary, activeTrackColor = MangaPrimary)
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Transparency", color = MangaTextSecondary, fontSize = 13.sp)
                        Text("${(ballAlpha * 100).toInt()}%", color = MangaPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = ballAlpha,
                        onValueChange = { ballAlpha = it },
                        valueRange = 0.3f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = MangaPrimary, activeTrackColor = MangaPrimary)
                    )
                }

                // Vision & Comic Inpainting
                Text("Comic Text Clean & Masking", color = MangaTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Mask Original Text", color = MangaTextPrimary, fontSize = 14.sp)
                        Text("Samples bubble color to hide Korean text", color = MangaTextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = maskOriginal,
                        onCheckedChange = { maskOriginal = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = MangaPrimary)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enhance Manhwa Contrast", color = MangaTextPrimary, fontSize = 14.sp)
                        Text("Improves OCR on dark backgrounds", color = MangaTextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = enhanceContrast,
                        onCheckedChange = { enhanceContrast = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = MangaPrimary)
                    )
                }

                Spacer(Modifier.height(4.dp))
                // Ad Block Mode
                Text("Ad Blocking", color = MangaTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Balanced", "Aggressive", "Off").forEach { mode ->
                        val isSelected = adBlockMode.equals(mode, ignoreCase = true)
                        Button(
                            onClick = { 
                                adBlockMode = mode.lowercase()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSelected) MangaPrimary else MangaSurfaceVariant
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(mode, fontSize = 11.sp, color = if (isSelected) Color.White else MangaTextPrimary)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "Balanced: Blocks popups & video ads, allows banners",
                    color = MangaTextSecondary,
                    fontSize = 10.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        currentSettings.copy(
                            translationProvider = provider,
                            customApiKey = apiKey,
                            floatingBallSizeDp = ballSize,
                            floatingBallAlpha = ballAlpha,
                            maskOriginalText = maskOriginal,
                            preserveDialogueStyle = preserveStyle,
                            enhanceContrast = enhanceContrast,
                            upscaleSmallText = upscaleSmall,
                            adBlockMode = adBlockMode
                        )
                    )
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = MangaPrimary)
            ) {
                Text("Save", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MangaTextSecondary)
            }
        }
    )
}
