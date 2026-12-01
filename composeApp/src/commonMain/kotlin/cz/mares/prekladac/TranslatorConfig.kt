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
        TargetLanguage("sk", "🇸🇰", "SK", "Slovenština", "Slovak"),
        TargetLanguage("ar", "🇪🇬", "AR", "Arabština", "Arabic")
    )

    val defaultFavorites: Set<String> = setOf("en", "de", "pl", "uk", "es")

    fun byCode(code: String): TargetLanguage {
        return all.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: all.first()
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
            subtitle = "Plný rychlý Flash pro delší souvětí"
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
    val autoCopyOutgoing: Boolean = false,
    val toneStyleId: String = ToneStyle.NATURAL.id
) {
    val activeLanguage: TargetLanguage
        get() = SupportedLanguages.byCode(targetLangCode)

    val activeTone: ToneStyle
        get() = ToneStyle.byId(toneStyleId)

    fun orderedFavoriteLanguages(): List<TargetLanguage> {
        val codes = if (favoriteLangCodes.isEmpty()) setOf("en", "de") else favoriteLangCodes
        val filtered = SupportedLanguages.all.filter { it.code in codes }
        return if (filtered.isEmpty()) listOf(SupportedLanguages.byCode(targetLangCode)) else filtered
    }

    fun nextFavoriteLanguageCode(): String {
        val list = orderedFavoriteLanguages()
        if (list.isEmpty()) return targetLangCode
        val idx = list.indexOfFirst { it.code == targetLangCode }
        val nextIdx = if (idx < 0) 0 else (idx + 1) % list.size
        return list[nextIdx].code
    }
}
