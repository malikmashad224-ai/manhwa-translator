package com.example.translation

import com.example.model.DialogueBox
import com.example.model.Language

interface TranslationService {
    suspend fun translate(
        text: String,
        sourceLang: Language,
        targetLang: Language
    ): Result<String>

    suspend fun translateDialogueBox(
        dialogue: DialogueBox,
        targetLang: Language
    ): DialogueBox {
        val effectiveSource = if (dialogue.sourceLanguage == Language.AUTO) {
            dialogue.detectedLanguage
        } else {
            dialogue.sourceLanguage
        }
        val result = translate(dialogue.originalText, effectiveSource, targetLang)
        val translated = result.getOrNull() ?: dialogue.originalText
        return dialogue.copy(translatedText = translated)
    }
}
