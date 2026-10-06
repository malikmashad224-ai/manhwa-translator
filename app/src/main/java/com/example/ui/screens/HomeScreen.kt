package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SettingsRepository
import com.example.model.DialogueBox
import com.example.model.Language
import com.example.model.UserSettings
import com.example.ocr.DialogueBoxDetector
import com.example.translation.TranslationManager
import com.example.ui.components.LanguageSelectorModal
import com.example.ui.theme.MangaAccent
import com.example.ui.theme.MangaBackground
import com.example.ui.theme.MangaCardBorder
import com.example.ui.theme.MangaDark
import com.example.ui.theme.MangaPrimary
import com.example.ui.theme.MangaSecondary
import com.example.ui.theme.MangaSuccess
import com.example.ui.theme.MangaSurface
import com.example.ui.theme.MangaSurfaceVariant
import com.example.ui.theme.MangaTextPrimary
import com.example.ui.theme.MangaTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    settingsRepository: SettingsRepository,
    isServiceRunning: Boolean,
    onStartServiceClick: () -> Unit,
    onStopServiceClick: () -> Unit,
    onOpenSettingsClick: () -> Unit
) {
    val settings by settingsRepository.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showSourceSelector by remember { mutableStateOf(false) }
    var showTargetSelector by remember { mutableStateOf(false) }

    // Demo panel states
    var sampleTranslated by remember { mutableStateOf(false) }
    var sampleLoading by remember { mutableStateOf(false) }
    var sampleText by remember { mutableStateOf("이것이... 진정한 힘인가?!") }
    var sampleTranslation by remember { mutableStateOf("Is this... the true power?!") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MangaBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // App Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "MANHWA",
                        color = MangaPrimary,
                        fontWeight = FontWeight.Black,
                        fontSize = 22.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "TRANSLATOR",
                        color = MangaTextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    )
                }
                Text(
                    text = "Floating Screen Overlay & Comic Inpainting",
                    color = MangaTextSecondary,
                    fontSize = 12.sp
                )
            }
            IconButton(
                onClick = onOpenSettingsClick,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MangaSurface)
            ) {
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = MangaTextPrimary)
            }
        }

        // Master Floating Overlay Service Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MangaSurface),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (isServiceRunning) MangaSuccess.copy(alpha = 0.6f) else MangaCardBorder
            )
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (isServiceRunning) MangaSuccess else Color.Gray)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isServiceRunning) "Floating Overlay Active" else "Floating Overlay Inactive",
                            color = if (isServiceRunning) MangaSuccess else MangaTextSecondary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MangaSurfaceVariant)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${settings.translationProvider} Mode",
                            color = MangaSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Text(
                    text = if (isServiceRunning) {
                        "The floating translator ball is floating over other apps. Tap the ball while reading manhwa or manga to translate any dialogue box."
                    } else {
                        "Launch the floating translator window to read webtoons, manga, or comics in other apps with seamless on-screen translation."
                    },
                    color = MangaTextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )

                Button(
                    onClick = {
                        if (isServiceRunning) onStopServiceClick() else onStartServiceClick()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isServiceRunning) Color(0xFFEF4444) else MangaPrimary
                    )
                ) {
                    Icon(
                        if (isServiceRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isServiceRunning) "Stop Floating Overlay" else "Start Floating Overlay",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }

        // Language Pairing Selector Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MangaSurface),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MangaCardBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "TRANSLATION PAIR",
                    color = MangaTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Source Language Card
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showSourceSelector = true },
                        colors = CardDefaults.cardColors(containerColor = MangaSurfaceVariant),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(text = settings.sourceLanguage.flag, fontSize = 24.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = settings.sourceLanguage.displayName,
                                color = MangaTextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "Source (Original)",
                                color = MangaTextSecondary,
                                fontSize = 10.sp
                            )
                        }
                    }

                    // Swap Button
                    IconButton(
                        onClick = {
                            if (settings.sourceLanguage != Language.AUTO) {
                                val prevSrc = settings.sourceLanguage
                                val prevTgt = settings.targetLanguage
                                settingsRepository.setSourceLanguage(prevTgt)
                                settingsRepository.setTargetLanguage(prevSrc)
                            }
                        },
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .clip(CircleShape)
                            .background(MangaSurfaceVariant)
                    ) {
                        Icon(
                            Icons.Default.SwapHoriz,
                            contentDescription = "Swap Languages",
                            tint = MangaPrimary
                        )
                    }

                    // Target Language Card
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showTargetSelector = true },
                        colors = CardDefaults.cardColors(containerColor = MangaSurfaceVariant),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(text = settings.targetLanguage.flag, fontSize = 24.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = settings.targetLanguage.displayName,
                                color = MangaTextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "Target (Translated)",
                                color = MangaTextSecondary,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }

        // Auto-Translate Toggle Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MangaSurface),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MangaCardBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MangaPrimary.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.AutoMode,
                            contentDescription = null,
                            tint = MangaPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Continuous Auto-Translate",
                            color = MangaTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Auto-detects speech bubbles as you scroll",
                            color = MangaTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }

                Switch(
                    checked = settings.autoTranslate,
                    onCheckedChange = { settingsRepository.setAutoTranslate(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = MangaPrimary
                    )
                )
            }
        }

        // Live Demo & In-App Translation Tester
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MangaSurface),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MangaCardBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "COMIC TRANSLATION PREVIEW",
                        color = MangaTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = if (sampleTranslated) "Translated" else "Original Korean",
                        color = if (sampleTranslated) MangaSecondary else MangaAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Comic speech bubble preview panel
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF131c31), Color(0xFF0c1322))
                            )
                        )
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Speech bubble box
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .border(2.dp, Color.Black, RoundedCornerShape(16.dp))
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (sampleLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = MangaPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = if (sampleTranslated) sampleTranslation else sampleText,
                                color = Color.Black,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val samples = listOf(
                                "이것이... 진정한 힘인가?!" to "Is this... the true power?!",
                                "절대 용서하지 않겠다!" to "I will never forgive you!",
                                "너와 나는 이제 끝이야." to "You and I are over now.",
                                "시스템이 각성되었습니다." to "The system has awakened.",
                                "대체 무슨 일이 일어난 거지?" to "What on earth just happened?"
                            )
                            val next = samples.random()
                            sampleText = next.first
                            sampleTranslation = next.second
                            sampleTranslated = false
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("New Sample", fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            sampleLoading = true
                            scope.launch {
                                val manager = TranslationManager(context)
                                val box = DialogueBox(
                                    id = "sample",
                                    rect = Rect(0, 0, 100, 100),
                                    originalText = sampleText,
                                    sourceLanguage = settings.sourceLanguage,
                                    detectedLanguage = Language.KOREAN
                                )
                                val results = manager.translateDialogues(listOf(box), settings)
                                val result = results.firstOrNull()?.translatedText
                                if (!result.isNullOrBlank()) {
                                    sampleTranslation = result
                                }
                                sampleTranslated = true
                                sampleLoading = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MangaSecondary)
                    ) {
                        Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (sampleTranslated) "Re-Translate" else "Translate", fontSize = 12.sp)
                    }
                }
            }
        }

        // Quick Stats Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(
                modifier = Modifier.weight(1f),
                colors = CardDefaults.cardColors(containerColor = MangaSurface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("142", color = MangaPrimary, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    Text("Dialogues", color = MangaTextSecondary, fontSize = 11.sp)
                }
            }
            Card(
                modifier = Modifier.weight(1f),
                colors = CardDefaults.cardColors(containerColor = MangaSurface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("28", color = MangaSecondary, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    Text("Chapters", color = MangaTextSecondary, fontSize = 11.sp)
                }
            }
            Card(
                modifier = Modifier.weight(1f),
                colors = CardDefaults.cardColors(containerColor = MangaSurface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("412", color = MangaAccent, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    Text("Ads Blocked", color = MangaTextSecondary, fontSize = 11.sp)
                }
            }
        }
    }

    if (showSourceSelector) {
        LanguageSelectorModal(
            title = "Select Source Language",
            currentLanguage = settings.sourceLanguage,
            allowAuto = true,
            onLanguageSelected = { settingsRepository.setSourceLanguage(it) },
            onDismiss = { showSourceSelector = false }
        )
    }

    if (showTargetSelector) {
        LanguageSelectorModal(
            title = "Select Target Language",
            currentLanguage = settings.targetLanguage,
            allowAuto = false,
            onLanguageSelected = { settingsRepository.setTargetLanguage(it) },
            onDismiss = { showTargetSelector = false }
        )
    }
}
