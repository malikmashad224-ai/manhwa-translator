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
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: AUTO
        }

        fun detectFromText(text: String): Language {
            var hangulCount = 0
            var cjkCount = 0
            var kanaCount = 0
            var latinCount = 0

            for (ch in text) {
                when (ch.code) {
                    in 0xAC00..0xD7A3, in 0x1100..0x11FF, in 0x3130..0x318F -> hangulCount++
                    in 0x3040..0x309F, in 0x30A0..0x30FF -> kanaCount++
                    in 0x4E00..0x9FFF, in 0x3400..0x4DBF -> cjkCount++
                    in 'A'.code..'Z'.code, in 'a'.code..'z'.code -> latinCount++
                }
            }

            return when {
                hangulCount > 0 && hangulCount >= cjkCount -> KOREAN
                kanaCount > 0 -> JAPANESE
                cjkCount > 0 && cjkCount > latinCount -> CHINESE
                else -> AUTO
            }
        }
    }
}
