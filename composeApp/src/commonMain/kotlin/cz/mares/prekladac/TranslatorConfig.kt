package cz.mares.prekladac

data class TargetLanguage(
    val code: String,
    val flag: String,
    val shortLabel: String,
    val czechName: String,
    val englishName: String
)

object SupportedLanguages {
    val all: List<TargetLanguage> = listOf(
        TargetLanguage("en", "🇬🇧", "EN", "Angličtina", "English"),
        TargetLanguage("de", "🇩🇪", "DE", "Němčina", "German"),
        TargetLanguage("pl", "🇵🇱", "PL", "Polština", "Polish"),
        TargetLanguage("uk", "🇺🇦", "UK", "Ukrajinština", "Ukrainian"),
        TargetLanguage("es", "🇪🇸", "ES", "Španělština", "Spanish"),
        TargetLanguage("fr", "🇫🇷", "FR", "Francouzština", "French"),
        TargetLanguage("it", "🇮🇹", "IT", "Italština", "Italian"),
        TargetLanguage("ru", "🇷🇺", "RU", "Ruština", "Russian"),
        TargetLanguage("nl", "🇳🇱", "NL", "Nizozemština", "Dutch"),
        TargetLanguage("hu", "🇭🇺", "HU", "Maďarština", "Hungarian"),
        TargetLanguage("ro", "🇷🇴", "RO", "Rumunština", "Romanian"),
        TargetLanguage("hr", "🇭🇷", "HR", "Chorvatština", "Croatian"),
        TargetLanguage("tr", "🇹🇷", "TR", "Turečtina", "Turkish"),
        TargetLanguage("vi", "🇻🇳", "VI", "Vietnamština", "Vietnamese"),
        TargetLanguage("ar", "🇪🇬", "AR", "Arabština", "Arabic"),
        TargetLanguage("sk", "🇸🇰", "SK", "Slovenština", "Slovak")
    )

    private val extendedCatalog: List<TargetLanguage> = all + listOf(
        TargetLanguage("pt", "🇵🇹", "PT", "Portugalština", "Portuguese"),
        TargetLanguage("sv", "🇸🇪", "SV", "Švédština", "Swedish"),
        TargetLanguage("da", "🇩🇰", "DA", "Dánština", "Danish"),
        TargetLanguage("no", "🇳🇴", "NO", "Norština", "Norwegian"),
        TargetLanguage("nb", "🇳🇴", "NO", "Norština", "Norwegian"),
        TargetLanguage("fi", "🇫🇮", "FI", "Finština", "Finnish"),
        TargetLanguage("el", "🇬🇷", "EL", "Řečtina", "Greek"),
        TargetLanguage("bg", "🇧🇬", "BG", "Bulharština", "Bulgarian"),
        TargetLanguage("sr", "🇷🇸", "SR", "Srbština", "Serbian"),
        TargetLanguage("sl", "🇸🇮", "SL", "Slovinština", "Slovenian"),
        TargetLanguage("lt", "🇱🇹", "LT", "Litevština", "Lithuanian"),
        TargetLanguage("lv", "🇱🇻", "LV", "Lotyština", "Latvian"),
        TargetLanguage("et", "🇪🇪", "ET", "Estonština", "Estonian"),
        TargetLanguage("he", "🇮🇱", "HE", "Hebrejština", "Hebrew"),
        TargetLanguage("iw", "🇮🇱", "HE", "Hebrejština", "Hebrew"),
        TargetLanguage("zh", "🇨🇳", "ZH", "Čínština", "Chinese"),
        TargetLanguage("ja", "🇯🇵", "JA", "Japonština", "Japanese"),
        TargetLanguage("ko", "🇰🇷", "KO", "Korejština", "Korean"),
        TargetLanguage("hi", "🇮🇳", "HI", "Hindština", "Hindi"),
        TargetLanguage("th", "🇹🇭", "TH", "Thajština", "Thai")
    )

    val defaultFavorites: Set<String> = setOf("en", "de", "pl", "uk", "es", "fr")

    fun byCode(code: String): TargetLanguage = resolve(code)

    fun resolve(code: String, customNameHint: String? = null): TargetLanguage {
        val clean = code.trim().lowercase().substringBefore('-').substringBefore('_')
        if (clean.isEmpty() || clean == "cs" || clean == "cz" || clean == "und") {
            return all.first()
        }
        val found = extendedCatalog.firstOrNull { it.code == clean }
        if (found != null) return found

        val upper = clean.uppercase().take(3)
        val label = customNameHint?.takeIf { it.isNotBlank() } ?: upper
        return TargetLanguage(
            code = clean,
            flag = "🌐",
            shortLabel = upper,
            czechName = label,
            englishName = label
        )
    }
}

object PhonePrefixDetector {
    private val prefixPairs: List<Pair<String, String>> = listOf(
        "380" to "uk",
        "385" to "hr",
        "386" to "sl",
        "381" to "sr",
        "359" to "bg",
        "351" to "pt",
        "358" to "fi",
        "353" to "en",
        "352" to "fr",
        "370" to "lt",
        "371" to "lv",
        "372" to "et",
        "423" to "de",
        "971" to "ar",
        "972" to "he",
        "49" to "de",
        "43" to "de",
        "41" to "de",
        "44" to "en",
        "48" to "pl",
        "33" to "fr",
        "39" to "it",
        "34" to "es",
        "31" to "nl",
        "32" to "fr",
        "36" to "hu",
        "40" to "ro",
        "30" to "el",
        "45" to "da",
        "46" to "sv",
        "47" to "no",
        "90" to "tr",
        "84" to "vi",
        "20" to "ar",
        "86" to "zh",
        "81" to "ja",
        "82" to "ko",
        "91" to "hi",
        "66" to "th",
        "55" to "pt",
        "52" to "es",
        "54" to "es",
        "61" to "en",
        "64" to "en",
        "1" to "en",
        "7" to "ru"
    )

    private val phoneCandidateRegex = Regex("""(?:\+|00)[\d\s\-().]{7,22}""")

    fun detectForeignLangFromText(rawText: String): String? {
        if (rawText.isBlank()) return null
        val cleaned = stripDirectionalMarks(rawText)
        val match = phoneCandidateRegex.find(cleaned) ?: return null
        val rawCandidate = match.value
        val digitsOnly = buildString {
            for (ch in rawCandidate) {
                if (ch.isDigit()) append(ch)
            }
        }
        val intlDigits = if (rawCandidate.trimStart().startsWith("00")) {
            digitsOnly.removePrefix("00")
        } else {
            digitsOnly
        }
        if (intlDigits.length < 8) return null

        // České (+420) a slovenské (+421) číslo nepovažujeme za cizojazyčné
        if (intlDigits.startsWith("420") || intlDigits.startsWith("421")) {
            return null
        }

        for ((prefix, langCode) in prefixPairs) {
            if (intlDigits.startsWith(prefix)) {
                return langCode
            }
        }
        return "en"
    }

    private fun stripDirectionalMarks(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '\u00A0' -> sb.append(' ')
                '\u200E', '\u200F',
                in '\u202A'..'\u202E',
                in '\u2066'..'\u2069' -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}

object EmailDomainDetector {
    private val tldToLang: kotlin.collections.Map<String, String> = mapOf(
        "de" to "de",
        "at" to "de",
        "ch" to "de",
        "li" to "de",
        "uk" to "en",
        "ie" to "en",
        "us" to "en",
        "au" to "en",
        "nz" to "en",
        "ca" to "en",
        "pl" to "pl",
        "ua" to "uk",
        "fr" to "fr",
        "be" to "fr",
        "lu" to "fr",
        "it" to "it",
        "es" to "es",
        "mx" to "es",
        "ar" to "es",
        "nl" to "nl",
        "hu" to "hu",
        "ro" to "ro",
        "hr" to "hr",
        "si" to "sl",
        "rs" to "sr",
        "bg" to "bg",
        "pt" to "pt",
        "br" to "pt",
        "se" to "sv",
        "dk" to "da",
        "no" to "no",
        "fi" to "fi",
        "gr" to "el",
        "tr" to "tr",
        "ru" to "ru",
        "vn" to "vi",
        "il" to "he",
        "ae" to "ar",
        "eg" to "ar",
        "cn" to "zh",
        "jp" to "ja",
        "kr" to "ko"
    )

    private val emailRegex = Regex("""[a-zA-Z0-9._%+\-]+@[a-zA-Z0-9.\-]+\.([a-zA-Z]{2,10})""")

    fun detectForeignLangFromEmailAddress(rawText: String): String? {
        if (!rawText.contains('@')) return null
        val matches = emailRegex.findAll(rawText)
        for (m in matches) {
            val tld = m.groupValues[1].lowercase()
            if (tld == "cz" || tld == "sk") return null
            val mapped = tldToLang[tld]
            if (mapped != null) return mapped
        }
        return null
    }
}

enum class BarTriggerMode(
    val id: String,
    val title: String,
    val subtitle: String
) {
    SMART_FOREIGN(
        id = "smart_foreign",
        title = "Automaticky jen u cizinců + roletka",
        subtitle = "V českých chatech a e-mailech neviditelná; vyskočí u cizího jazyka, předvolby nebo z roletky"
    ),
    TILE_ONLY(
        id = "tile_only",
        title = "Pouze ručně přes dlaždici v roletce",
        subtitle = "Trvale skrytá; zapneš ji v horní roletce a po odchodu z aplikace se sama vypne"
    ),
    ALWAYS_IN_CHATS(
        id = "always_in_chats",
        title = "Vždy ve vybraných aplikacích",
        subtitle = "Zobrazí se při každém otevření vybraného chatu nebo e-mailu"
    );

    companion object {
        fun byId(id: String): BarTriggerMode = entries.firstOrNull { it.id == id } ?: SMART_FOREIGN
    }
}

data class GeminiModelOption(
    val id: String,
    val title: String,
    val subtitle: String
)

object DefaultGeminiModels {
    const val DEFAULT_MODEL_ID = "gemini-3.5-flash-lite"

    val presets: List<GeminiModelOption> = listOf(
        GeminiModelOption(
            id = "gemini-3.5-flash-lite",
            title = "Gemini 3.5 Flash-Lite",
            subtitle = "Blesková odezva pro krátké zprávy v chatu"
        ),
        GeminiModelOption(
            id = "gemini-3.8-flash",
            title = "Gemini 3.8 Flash",
            subtitle = "Plný rychlý Flash pro delší souvětí a e-maily"
        ),
        GeminiModelOption(
            id = "gemini-4-hydrogen",
            title = "Gemini 4 Hydrogen",
            subtitle = "Nejnovější generace modelu v AI Studiu"
        ),
        GeminiModelOption(
            id = "gemini-2.5-flash-lite",
            title = "Gemini 2.5 Flash-Lite",
            subtitle = "Stabilní ultrarychlý Flash-Lite model"
        ),
        GeminiModelOption(
            id = "gemini-2.5-flash",
            title = "Gemini 2.5 Flash",
            subtitle = "Ověřený univerzální Flash model"
        )
    )
}

data class ChatAppOption(
    val packageName: String,
    val label: String,
    val subtitle: String,
    val defaultEnabled: Boolean
)

object KnownChatApps {
    val list: List<ChatAppOption> = listOf(
        ChatAppOption("com.whatsapp", "WhatsApp", "Osobní konverzace WhatsApp", true),
        ChatAppOption("com.whatsapp.w4b", "WhatsApp Business", "Firemní účet WhatsApp", true),
        ChatAppOption("com.google.android.apps.messaging", "Zprávy Google (SMS/RCS)", "Výchozí SMS aplikace na S24 Ultra", true),
        ChatAppOption("com.samsung.android.messaging", "Zprávy Samsung (SMS)", "Klasické SMS zprávy Samsung", true),
        ChatAppOption("com.samsung.android.email.provider", "Samsung Email", "Příchozí a odchozí e-maily Samsung", true),
        ChatAppOption("com.google.android.gm", "Gmail", "E-mailové zprávy Google Gmail", false),
        ChatAppOption("com.facebook.orca", "Messenger", "Facebook Messenger konverzace", false),
        ChatAppOption("org.telegram.messenger", "Telegram", "Zprávy v aplikaci Telegram", false),
        ChatAppOption("com.viber.voip", "Viber", "Konverzace ve Viberu", false),
        ChatAppOption("com.instagram.android", "Instagram Direct", "Zprávy na Instagramu", false),
        ChatAppOption("org.thoughtcrime.securesms", "Signal", "Šifrované konverzace Signal", false)
    )

    val defaultEnabledPackages: Set<String> = list
        .filter { it.defaultEnabled }
        .map { it.packageName }
        .toSet()

    fun isEmailPackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower == "com.samsung.android.email.provider" ||
            lower == "com.google.android.gm" ||
            lower == "com.microsoft.office.outlook" ||
            lower.contains(".email") ||
            lower.contains(".mail")
    }
}

enum class ToneStyle(
    val id: String,
    val label: String,
    val promptHint: String
) {
    NATURAL(
        id = "natural",
        label = "Přirozený chat",
        promptHint = "Překládej přirozeně, stručně a hovorově, jako běžnou zprávu ve WhatsAppu nebo SMS."
    ),
    POLITE(
        id = "polite",
        label = "Zdvořilý (klient)",
        promptHint = "Použij slušný, zdvořilý a profesionální tón vhodný například pro komunikaci se zákazníkem nebo cizincem."
    ),
    LITERAL(
        id = "literal",
        label = "Přesný význam",
        promptHint = "Překládej věcně a přesně bez volného přikrášlování."
    );

    companion object {
        fun byId(id: String): ToneStyle = entries.firstOrNull { it.id == id } ?: NATURAL
    }
}

data class AppSettings(
    val apiKey: String = "",
    val modelId: String = DefaultGeminiModels.DEFAULT_MODEL_ID,
    val targetLangCode: String = "en",
    val favoriteLangCodes: Set<String> = SupportedLanguages.defaultFavorites,
    val enabledPackages: Set<String> = KnownChatApps.defaultEnabledPackages,
    val showInAllApps: Boolean = false,
    val floatingBarEnabled: Boolean = true,
    val barTriggerModeId: String = BarTriggerMode.SMART_FOREIGN.id,
    val manualSessionActive: Boolean = false,
    val autoSwitchReplyLang: Boolean = true,
    val autoCopyOutgoing: Boolean = false,
    val toneStyleId: String = ToneStyle.NATURAL.id
) {
    val activeLanguage: TargetLanguage
        get() = SupportedLanguages.resolve(targetLangCode)

    val activeTone: ToneStyle
        get() = ToneStyle.byId(toneStyleId)

    val activeTriggerMode: BarTriggerMode
        get() = BarTriggerMode.byId(barTriggerModeId)

    fun orderedFavoriteLanguages(): List<TargetLanguage> {
        val codes = if (favoriteLangCodes.isEmpty()) setOf("en", "de") else favoriteLangCodes
        val filtered = SupportedLanguages.all.filter { it.code in codes }
        return if (filtered.isEmpty()) listOf(SupportedLanguages.resolve(targetLangCode)) else filtered
    }

    fun nextFavoriteLanguageCode(): String {
        val list = orderedFavoriteLanguages()
        if (list.isEmpty()) return targetLangCode
        val idx = list.indexOfFirst { it.code == targetLangCode }
        val nextIdx = if (idx < 0) 0 else (idx + 1) % list.size
        return list[nextIdx].code
    }
}
