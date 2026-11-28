package com.example.model

enum class Language(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val flag: String
) {
    AUTO("auto", "Auto Detect", "Auto Detect", "🌐"),
    ENGLISH("en", "English", "English", "🇺🇸"),
    KOREAN("ko", "Korean", "한국어", "🇰🇷"),
    CHINESE("zh", "Chinese", "中文", "🇨🇳"),
    JAPANESE("ja", "Japanese", "日本語", "🇯🇵"),
    SPANISH("es", "Spanish", "Español", "🇪🇸"),
    FRENCH("fr", "French", "Français", "🇫🇷"),
    GERMAN("de", "German", "Deutsch", "🇩🇪"),
    VIETNAMESE("vi", "Vietnamese", "Tiếng Việt", "🇻🇳"),
    INDONESIAN("id", "Indonesian", "Bahasa", "🇮🇩"),
    URDU("ur", "Urdu", "اردو", "🇵🇰"),
    HINDI("hi", "Hindi", "हिन्दी", "🇮🇳"),
    ARABIC("ar", "Arabic", "العربية", "🇸🇦"),
    RUSSIAN("ru", "Russian", "Русский", "🇷🇺"),
    PORTUGUESE("pt", "Portuguese", "Português", "🇧🇷");

    companion object {
        fun fromCode(code: String?): Language {
            if (code == null) return AUTO
            val normalized = code.lowercase().substringBefore("-")
            // values() is compatible with all Kotlin versions
            return values().firstOrNull { it.code.equals(normalized, ignoreCase = true) } ?: AUTO
        }

        fun detectFromText(text: String): Language {
            if (text.isBlank()) return AUTO

            var hangul = 0
            var kana = 0
            var cjk = 0
            var latin = 0
            var cyrillic = 0
            var arabic = 0
            var devanagari = 0
            var total = 0

            for (ch in text) {
                val c = ch.code
                when {
                    c in 0xAC00..0xD7A3 || c in 0x1100..0x11FF || c in 0x3130..0x318F -> hangul++
                    c in 0x3040..0x309F || c in 0x30A0..0x30FF -> kana++
                    c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF -> cjk++
                    c in 0x0600..0x06FF || c in 0x0750..0x077F ||
                        c in 0x08A0..0x08FF || c in 0xFB50..0xFDFF ||
                        c in 0xFE70..0xFEFF -> arabic++
                    c in 0x0900..0x097F -> devanagari++
                    c in 0x0400..0x04FF -> cyrillic++
                    (c in 'A'.code..'Z'.code) || (c in 'a'.code..'z'.code) ||
                        (c in 0x00C0..0x024F) -> latin++
                }
                if (!ch.isWhitespace() && !ch.isDigit()) total++
            }

            if (total == 0) return AUTO

            return when {
                kana > 0 -> JAPANESE
                hangul > 0 -> KOREAN
                cjk > 0 && cjk >= latin -> CHINESE

                arabic > 0 -> {
                    // Urdu-specific chars: ٹ ڈ ڑ ں ھ ے
                    val hasUrduSpecific = text.any { it.code in 0x0679..0x06D3 }
                    if (hasUrduSpecific) URDU else ARABIC
                }

                devanagari > 0 -> HINDI
                cyrillic > 0 -> RUSSIAN
                latin > 0 -> AUTO
                else -> AUTO
            }
        }
    }
}