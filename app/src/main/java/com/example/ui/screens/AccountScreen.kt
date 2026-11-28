package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SettingsRepository
import com.example.model.DialogueBox
import com.example.model.Language
import com.example.translation.TranslationManager
import com.example.ui.theme.MangaAccent
import com.example.ui.theme.MangaBackground
import com.example.ui.theme.MangaCardBorder
import com.example.ui.theme.MangaPrimary
import com.example.ui.theme.MangaSurface
import com.example.ui.theme.MangaSurfaceVariant
import com.example.ui.theme.MangaTextPrimary
import com.example.ui.theme.MangaTextSecondary
import kotlinx.coroutines.launch

@Composable
fun AccountScreen(
    settingsRepository: SettingsRepository,
    translationManager: TranslationManager = remember { TranslationManager() }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by settingsRepository.settings.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var translatedText by remember { mutableStateOf("") }
    var isTranslating by remember { mutableStateOf(false) }

    var sourceLang by remember { mutableStateOf(Language.AUTO) }
    var targetLang by remember { mutableStateOf(settings.targetLanguage) }

    var showSourceMenu by remember { mutableStateOf(false) }
    var showTargetMenu by remember { mutableStateOf(false) }

    val clipboardManager = remember {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }

    val allLanguages = listOf(
        Language.AUTO, Language.KOREAN, Language.JAPANESE,
        Language.CHINESE, Language.ENGLISH
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MangaBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // User Profile Header
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MangaSurface),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MangaCardBorder)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(52.dp).clip(CircleShape)
                        .background(MangaPrimary.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Person,
                        contentDescription = "Avatar",
                        tint = MangaPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Manhwa Reader",
                            color = MangaTextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MangaAccent)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "PRO TRIAL",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Engine: ${settings.translationProvider}",
                        color = MangaTextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Quick Text Translate Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MangaSurface),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MangaCardBorder)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Translate,
                        contentDescription = null,
                        tint = MangaPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Quick Text Translate",
                        color = MangaTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Language Selectors
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box {
                        OutlinedButton(
                            onClick = { showSourceMenu = true },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(sourceLang.displayName, fontSize = 12.sp, color = MangaTextPrimary)
                        }
                        DropdownMenu(
                            expanded = showSourceMenu,
                            onDismissRequest = { showSourceMenu = false }
                        ) {
                            allLanguages.forEach { lang ->
                                DropdownMenuItem(
                                    text = { Text(lang.displayName, fontSize = 13.sp) },
                                    onClick = {
                                        sourceLang = lang
                                        showSourceMenu = false
                                    }
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            if (sourceLang != Language.AUTO) {
                                val temp = sourceLang
                                sourceLang = targetLang
                                targetLang = temp
                            }
                        },
                        enabled = sourceLang != Language.AUTO
                    ) {
                        Icon(
                            Icons.Default.SwapHoriz,
                            contentDescription = "Swap",
                            tint = if (sourceLang != Language.AUTO) MangaAccent
                            else MangaTextSecondary.copy(alpha = 0.4f)
                        )
                    }

                    Box {
                        OutlinedButton(
                            onClick = { showTargetMenu = true },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(targetLang.displayName, fontSize = 12.sp, color = MangaTextPrimary)
                        }
                        DropdownMenu(
                            expanded = showTargetMenu,
                            onDismissRequest = { showTargetMenu = false }
                        ) {
                            allLanguages.filter { it != Language.AUTO }.forEach { lang ->
                                DropdownMenuItem(
                                    text = { Text(lang.displayName, fontSize = 13.sp) },
                                    onClick = {
                                        targetLang = lang
                                        showTargetMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                // Input Field
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.fillMaxWidth().height(130.dp),
                    placeholder = {
                        Text(
                            "Type or paste dialogue/text...",
                            fontSize = 13.sp,
                            color = MangaTextSecondary
                        )
                    },
                    trailingIcon = {
                        Column {
                            if (inputText.isNotEmpty()) {
                                IconButton(onClick = { inputText = "" }) {
                                    Icon(
                                        Icons.Default.Clear,
                                        contentDescription = "Clear",
                                        tint = MangaTextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(onClick = {
                                val clip = clipboardManager.primaryClip
                                    ?.getItemAt(0)?.text?.toString().orEmpty()
                                if (clip.isNotBlank()) inputText = clip
                            }) {
                                Icon(
                                    Icons.Default.ContentPaste,
                                    contentDescription = "Paste",
                                    tint = MangaPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MangaPrimary,
                        unfocusedBorderColor = MangaCardBorder,
                        focusedTextColor = MangaTextPrimary,
                        unfocusedTextColor = MangaTextPrimary
                    ),
                    shape = RoundedCornerShape(12.dp)
                )

                // Translate Button
                Button(
                    onClick = {
                        if (inputText.isBlank()) return@Button
                        isTranslating = true
                        scope.launch {
                            try {
                                val dummyBox = DialogueBox(
                                    id = "manual_text",
                                    rect = android.graphics.Rect(),
                                    originalText = inputText.trim(),
                                    sourceLanguage = sourceLang,
                                    detectedLanguage = sourceLang
                                )
                                val currentSettings = settings.copy(targetLanguage = targetLang)
                                val res = translationManager.translateDialogues(
                                    listOf(dummyBox), currentSettings
                                )
                                translatedText = res.firstOrNull()?.translatedText.orEmpty()
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    "Translation failed: ${e.message}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } finally {
                                isTranslating = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MangaPrimary),
                    enabled = !isTranslating && inputText.isNotBlank()
                ) {
                    if (isTranslating) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Translating...", color = Color.White, fontSize = 13.sp)
                    } else {
                        Icon(
                            Icons.Default.Translate,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Translate Text",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Result
                AnimatedVisibility(visible = translatedText.isNotBlank()) {
                    Surface(
                        color = MangaSurfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Translation Result",
                                    color = MangaPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(
                                    onClick = {
                                        clipboardManager.setPrimaryClip(
                                            ClipData.newPlainText("Translated Text", translatedText)
                                        )
                                        Toast.makeText(context, "Copied!", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Copy",
                                        tint = MangaTextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = translatedText,
                                color = MangaTextPrimary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
