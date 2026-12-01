package cz.mares.prekladac

sealed class TranslationOutcome {
    data class Success(
        val translatedText: String,
        val usedModelId: String,
        val detectedLangCode: String? = null
    ) : TranslationOutcome()

    data class Error(
        val message: String
    ) : TranslationOutcome()
}

data class DiscoveredModelsOutcome(
    val models: List<String>,
    val errorMessage: String? = null
)

object GeminiTranslator {
    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    private val langHeaderRegex = Regex("""^\s*\[?\s*LANG\s*:\s*([a-zA-Z\-]{2,8})\s*]?\s*""", RegexOption.IGNORE_CASE)

    suspend fun translateOutgoing(
        czechOrSourceText: String,
        settings: AppSettings,
        isEmailContext: Boolean = false
    ): TranslationOutcome {
        val clean = czechOrSourceText.trim()
        if (clean.isEmpty()) {
            return TranslationOutcome.Error("Políčko se zprávou je prázdné.")
        }
        val lang = settings.activeLanguage
        val tone = settings.activeTone
        val systemInstruction = if (isEmailContext) {
            buildString {
                append("Jsi profesionální překladač e-mailů (předmět nebo tělo e-mailu). ")
                append("Uživatel píše česky na mobilní klávesnici 4x3 (T9), takže vstup může postrádat diakritiku nebo obsahovat drobný překlep. ")
                append("Pochop přesný smysl textu a přelož ho kultivovaně do cílového jazyka: ")
                append("${lang.englishName} (${lang.czechName}, kód ${lang.code}). ")
                append("Zachovej členění na odstavce, oslovení, důležité údaje (časy, data, adresy, ceny) i závěrečný pozdrav nebo podpis. ")
                append("Pokud je vstup krátký řádek bez tečky (předmět e-mailu), přelož ho jako přirozený a výstižný předmět e-mailu. ")
                append("VRAŤ VÝHRADNĚ SAMOTNÝ PŘELOŽENÝ TEXT bez uvozovek, bez vysvětlivek a bez komentářů.")
            }
        } else {
            buildString {
                append("Jsi bleskový překladač zpráv pro mobilní konverzace (WhatsApp, SMS). ")
                append("Uživatel píše česky na klávesnici 4x3 (T9), takže vstup může obsahovat hovorové obraty, ")
                append("zkratky, chybějící diakritiku nebo drobný překlep. ")
                append("Pochop přesný smysl věty a přelož ji do cílového jazyka: ")
                append("${lang.englishName} (${lang.czechName}, kód ${lang.code}). ")
                append(tone.promptHint).append(" ")
                append("Zachovej emotikony a přirozené členění věty. ")
                append("VRAŤ VÝHRADNĚ SAMOTNÝ PŘELOŽENÝ TEXT bez uvozovek, bez vysvětlivek a bez komentářů.")
            }
        }
        return executeTranslation(
            userText = clean,
            systemPrompt = systemInstruction,
            settings = settings,
            parseDetectedLangTag = false,
            timeoutMs = if (isEmailContext) 24000 else 18000
        )
    }

    suspend fun translateIncomingToCzech(
        foreignText: String,
        settings: AppSettings,
        isEmailContext: Boolean = false
    ): TranslationOutcome {
        val clean = foreignText.trim()
        if (clean.isEmpty()) {
            return TranslationOutcome.Error("Na obrazovce se nenašel žádný text k překladu.")
        }
        val systemInstruction = if (isEmailContext) {
            buildString {
                append("Jsi překladač příchozích e-mailů. ")
                append("Automaticky rozpoznej cizí jazyk e-mailu a přelož předmět i obsah e-mailu přirozeně, přehledně a věcně do češtiny. ")
                append("Na úplně první řádek odpovědi napiš značku [LANG:xx], kde xx je dvoupísmenný ISO 639-1 kód rozpoznaného cizího jazyka (např. [LANG:en], [LANG:de], [LANG:pl], [LANG:fr]). ")
                append("Od dalšího řádku vypiš čistý český překlad se zachováním přehledných odstavců a přesných údajů (časy, adresy, čísla rezervací, částky). ")
                append("Vynech zbytečné reklamní patičky nebo právní doložky na samém konci, pokud nenesou důležitou informaci. ")
                append("Kromě úvodní značky [LANG:xx] a samotného českého překladu nepiš žádné komentáře.")
            }
        } else {
            buildString {
                append("Jsi překladač příchozích chatových zpráv (WhatsApp, SMS). ")
                append("Automaticky rozpoznej jazyk příchozí zprávy a přelož ji přirozeně a srozumitelně do češtiny. ")
                append("Na úplně první řádek odpovědi napiš značku [LANG:xx], kde xx je dvoupísmenný ISO 639-1 kód rozpoznaného cizího jazyka (např. [LANG:en], [LANG:de], [LANG:pl], [LANG:uk], [LANG:fr]). ")
                append("Hned na další řádek napiš čistý český překlad. ")
                append("Pokud vstup obsahuje více zpráv pod sebou (např. s odrážkou •), přelož každou na samostatný řádek se stejnou odrážkou. ")
                append("Kromě úvodní značky [LANG:xx] a samotného českého překladu nepiš žádné uvozovky ani vysvětlivky.")
            }
        }
        return executeTranslation(
            userText = clean,
            systemPrompt = systemInstruction,
            settings = settings,
            parseDetectedLangTag = true,
            timeoutMs = if (isEmailContext) 24000 else 18000
        )
    }

    suspend fun translateSmartSelection(
        selectedText: String,
        forceToCzech: Boolean?,
        settings: AppSettings
    ): TranslationOutcome {
        val clean = selectedText.trim()
        if (clean.isEmpty()) {
            return TranslationOutcome.Error("Označený text je prázdný.")
        }
        return when (forceToCzech) {
            true -> translateIncomingToCzech(clean, settings)
            false -> translateOutgoing(clean, settings)
            null -> {
                val lang = settings.activeLanguage
                val tone = settings.activeTone
                val systemInstruction = buildString {
                    append("Jsi chytrý obousměrný překladač konverzací a e-mailů. ")
                    append("Pokud je vstupní text napsaný v češtině (i bez háčků a čárek), přelož ho do jazyka ${lang.englishName} (${lang.czechName}). ")
                    append("Pokud je vstupní text v jiném jazyce než v češtině, přelož ho do přirozené češtiny. ")
                    append(tone.promptHint).append(" ")
                    append("VRAŤ VÝHRADNĚ SAMOTNÝ PŘELOŽENÝ TEXT bez uvozovek a bez vysvětlivek.")
                }
                executeTranslation(
                    userText = clean,
                    systemPrompt = systemInstruction,
                    settings = settings,
                    parseDetectedLangTag = false,
                    timeoutMs = 20000
                )
            }
        }
    }

    suspend fun testApiKeyAndModel(settings: AppSettings): TranslationOutcome {
        return translateOutgoing("Ahoj, za pět minut jsem u tebe.", settings)
    }

    suspend fun fetchAvailableModels(apiKey: String): DiscoveredModelsOutcome {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return DiscoveredModelsOutcome(emptyList(), "Nejprve zadej svůj Gemini API klíč.")
        }
        val res = PlatformBridge.httpGet(
            url = "$BASE_URL/models?pageSize=100",
            headers = mapOf("x-goog-api-key" to cleanKey),
            timeoutMs = 12000
        )
        if (res.errorMessage != null) {
            return DiscoveredModelsOutcome(emptyList(), "Chyba sítě: ${res.errorMessage}")
        }
        if (res.statusCode !in 200..299) {
            val apiErr = extractApiErrorMessage(res.body) ?: "HTTP ${res.statusCode}"
            return DiscoveredModelsOutcome(emptyList(), "API vrátilo chybu: $apiErr")
        }

        val parsed = MiniJson.parse(res.body) as? JsonObj
            ?: return DiscoveredModelsOutcome(emptyList(), "Nečitelná odpověď seznamu modelů.")

        val modelsArr = parsed.fields["models"] as? JsonArr
            ?: return DiscoveredModelsOutcome(emptyList(), "Seznam modelů je prázdný.")

        val result = mutableListOf<String>()
        for (item in modelsArr.items) {
            val obj = item as? JsonObj ?: continue
            val rawName = (obj.fields["name"] as? JsonStr)?.value ?: continue
            val methods = (obj.fields["supportedGenerationMethods"] as? JsonArr)
                ?.items
                ?.mapNotNull { (it as? JsonStr)?.value }
                .orEmpty()
            if ("generateContent" !in methods) continue
            val shortId = rawName.removePrefix("models/").trim()
            if (shortId.startsWith("gemini", ignoreCase = true) &&
                !shortId.contains("embedding", ignoreCase = true) &&
                !shortId.contains("imagen", ignoreCase = true) &&
                !shortId.contains("veo", ignoreCase = true) &&
                !shortId.contains("tts", ignoreCase = true) &&
                !shortId.contains("audio", ignoreCase = true)
            ) {
                result.add(shortId)
            }
        }

        val sorted = result.distinct().sortedWith(
            compareBy<String> { id ->
                when {
                    id.contains("flash-lite", ignoreCase = true) && !id.contains("preview", ignoreCase = true) -> 0
                    id.contains("flash-lite", ignoreCase = true) -> 1
                    id.contains("flash", ignoreCase = true) && !id.contains("preview", ignoreCase = true) -> 2
                    id.contains("flash", ignoreCase = true) -> 3
                    id.contains("hydrogen", ignoreCase = true) -> 4
                    else -> 5
                }
            }.thenByDescending { it }
        )

        return if (sorted.isEmpty()) {
            DiscoveredModelsOutcome(emptyList(), "Pro tento klíč nebyly nalezeny textové modely Gemini.")
        } else {
            DiscoveredModelsOutcome(sorted, null)
        }
    }

    private fun extractDetectedTagAndText(raw: String): Pair<String?, String> {
        val match = langHeaderRegex.find(raw) ?: return null to raw.trim()
        val rawCode = match.groupValues[1].lowercase().substringBefore('-').trim()
        val remainder = raw.substring(match.range.last + 1).trim()
        val validCode = rawCode.takeIf { it.length in 2..3 && it != "cs" && it != "cz" && it != "und" }
        return if (remainder.isNotEmpty()) {
            validCode to remainder
        } else {
            validCode to raw.trim()
        }
    }

    private suspend fun executeTranslation(
        userText: String,
        systemPrompt: String,
        settings: AppSettings,
        parseDetectedLangTag: Boolean,
        timeoutMs: Int
    ): TranslationOutcome {
        val cleanKey = settings.apiKey.trim()
        if (cleanKey.isEmpty()) {
            return TranslationOutcome.Error("Chybí Gemini API klíč. Otevři Překladač PM a ulož svůj klíč.")
        }
        val requestedModel = settings.modelId.trim().removePrefix("models/").ifEmpty {
            DefaultGeminiModels.DEFAULT_MODEL_ID
        }

        val firstTry = callGenerateContent(
            apiKey = cleanKey,
            modelId = requestedModel,
            systemPrompt = systemPrompt,
            userText = userText,
            timeoutMs = timeoutMs
        )

        if (firstTry is SingleCallResult.ModelNotFound) {
            val discovered = fetchAvailableModels(cleanKey)
            val fallbackModel = discovered.models.firstOrNull { it != requestedModel }
            if (fallbackModel != null) {
                val updated = PlatformBridge.loadSettings().copy(modelId = fallbackModel)
                PlatformBridge.saveSettings(updated)
                PlatformBridge.notifyServiceSettingsChanged()

                val retry = callGenerateContent(
                    apiKey = cleanKey,
                    modelId = fallbackModel,
                    systemPrompt = systemPrompt,
                    userText = userText,
                    timeoutMs = timeoutMs
                )
                return when (retry) {
                    is SingleCallResult.Ok -> buildSuccessOutcome(retry.text, fallbackModel, parseDetectedLangTag)
                    is SingleCallResult.ModelNotFound -> TranslationOutcome.Error("Model $fallbackModel nebyl nalezen.")
                    is SingleCallResult.Failure -> TranslationOutcome.Error(retry.reason)
                }
            }
            return TranslationOutcome.Error(
                "Model '$requestedModel' není na tvém API klíči dostupný. Otevři aplikaci a klikni na Načíst z API."
            )
        }

        return when (firstTry) {
            is SingleCallResult.Ok -> buildSuccessOutcome(firstTry.text, requestedModel, parseDetectedLangTag)
            is SingleCallResult.ModelNotFound -> TranslationOutcome.Error("Model nebyl nalezen.")
            is SingleCallResult.Failure -> TranslationOutcome.Error(firstTry.reason)
        }
    }

    private fun buildSuccessOutcome(
        rawText: String,
        usedModelId: String,
        parseDetectedLangTag: Boolean
    ): TranslationOutcome.Success {
        return if (parseDetectedLangTag) {
            val (langCode, cleanTranslation) = extractDetectedTagAndText(rawText)
            TranslationOutcome.Success(
                translatedText = cleanTranslation,
                usedModelId = usedModelId,
                detectedLangCode = langCode
            )
        } else {
            TranslationOutcome.Success(
                translatedText = rawText.trim(),
                usedModelId = usedModelId,
                detectedLangCode = null
            )
        }
    }

    private sealed class SingleCallResult {
        data class Ok(val text: String) : SingleCallResult()
        data object ModelNotFound : SingleCallResult()
        data class Failure(val reason: String) : SingleCallResult()
    }

    private suspend fun callGenerateContent(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userText: String,
        timeoutMs: Int
    ): SingleCallResult {
        val payload = buildString {
            append("{")
            append("\"system_instruction\":{\"parts\":[{\"text\":\"")
            append(MiniJson.escape(systemPrompt))
            append("\"}]},")
            append("\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":\"")
            append(MiniJson.escape(userText))
            append("\"}]}],")
            append("\"generationConfig\":{\"temperature\":0.2}")
            append("}")
        }

        val response = PlatformBridge.httpPostJson(
            url = "$BASE_URL/models/$modelId:generateContent",
            jsonBody = payload,
            headers = mapOf("x-goog-api-key" to apiKey),
            timeoutMs = timeoutMs
        )

        if (response.errorMessage != null) {
            return SingleCallResult.Failure("Chyba připojení: ${response.errorMessage}")
        }

        if (response.statusCode == 404) {
            return SingleCallResult.ModelNotFound
        }

        if (response.statusCode !in 200..299) {
            val detail = extractApiErrorMessage(response.body) ?: "HTTP ${response.statusCode}"
            val friendly = when (response.statusCode) {
                400 -> "Neplatný požadavek nebo API klíč ($detail)"
                401, 403 -> "Neplatný nebo nepovolený Gemini API klíč ($detail)"
                429 -> "Překročen bezplatný limit dotazů za minutu (zkus za pár sekund znovu)."
                else -> "Chyba Gemini API ($detail)"
            }
            return SingleCallResult.Failure(friendly)
        }

        val root = MiniJson.parse(response.body) as? JsonObj
            ?: return SingleCallResult.Failure("Nečitelná JSON odpověď ze serveru.")

        val candidates = (root.fields["candidates"] as? JsonArr)?.items.orEmpty()
        if (candidates.isEmpty()) {
            return SingleCallResult.Failure("Gemini nevrátilo žádný text (zpráva mohla být zablokována filtrem).")
        }

        val firstCandidate = candidates.firstOrNull() as? JsonObj
            ?: return SingleCallResult.Failure("Chybí obsah kandidáta v odpovědi.")
        val contentObj = firstCandidate.fields["content"] as? JsonObj
            ?: return SingleCallResult.Failure("Prázdná odpověď modelu.")
        val partsArr = (contentObj.fields["parts"] as? JsonArr)?.items.orEmpty()

        val outputBuilder = StringBuilder()
        for (part in partsArr) {
            val partObj = part as? JsonObj ?: continue
            val isThought = (partObj.fields["thought"] as? JsonBool)?.value == true
            if (isThought) continue
            val partText = (partObj.fields["text"] as? JsonStr)?.value
            if (!partText.isNullOrEmpty()) {
                outputBuilder.append(partText)
            }
        }

        val finalTranslation = outputBuilder.toString().trim()
        return if (finalTranslation.isEmpty()) {
            SingleCallResult.Failure("Model vrátil prázdný překlad.")
        } else {
            SingleCallResult.Ok(finalTranslation)
        }
    }

    private fun extractApiErrorMessage(rawJson: String): String? {
        val root = MiniJson.parse(rawJson) as? JsonObj ?: return null
        val errObj = root.fields["error"] as? JsonObj ?: return null
        return (errObj.fields["message"] as? JsonStr)?.value?.trim()
    }
}

internal sealed class JsonVal
internal data class JsonObj(val fields: kotlin.collections.Map<String, JsonVal>) : JsonVal()
internal data class JsonArr(val items: List<JsonVal>) : JsonVal()
internal data class JsonStr(val value: String) : JsonVal()
internal data class JsonNum(val raw: String) : JsonVal()
internal data class JsonBool(val value: Boolean) : JsonVal()
internal data object JsonNull : JsonVal()

internal object MiniJson {
    fun escape(input: String): String {
        val sb = StringBuilder(input.length + 16)
        for (ch in input) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        val hex = ch.code.toString(16).padStart(4, '0')
                        sb.append("\\u").append(hex)
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    fun parse(src: String): JsonVal? {
        return try {
            Parser(src).parseRoot()
        } catch (_: Throwable) {
            null
        }
    }

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseRoot(): JsonVal? {
            skipWs()
            if (pos >= s.length) return null
            return parseValue()
        }

        private fun skipWs() {
            while (pos < s.length) {
                val c = s[pos]
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++ else break
            }
        }

        private fun parseValue(): JsonVal {
            skipWs()
            if (pos >= s.length) return JsonNull
            return when (val c = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonStr(parseString())
                't' -> {
                    pos += 4
                    JsonBool(true)
                }
                'f' -> {
                    pos += 5
                    JsonBool(false)
                }
                'n' -> {
                    pos += 4
                    JsonNull
                }
                else -> {
                    if (c == '-' || c.isDigit()) parseNumber() else {
                        pos++
                        JsonNull
                    }
                }
            }
        }

        private fun parseObject(): JsonObj {
            pos++
            val map = LinkedHashMap<String, JsonVal>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return JsonObj(map)
            }
            while (pos < s.length) {
                skipWs()
                if (pos < s.length && s[pos] == '}') {
                    pos++
                    break
                }
                val key = parseString()
                skipWs()
                if (pos < s.length && s[pos] == ':') pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                } else if (pos < s.length && s[pos] == '}') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return JsonObj(map)
        }

        private fun parseArray(): JsonArr {
            pos++
            val list = ArrayList<JsonVal>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return JsonArr(list)
            }
            while (pos < s.length) {
                skipWs()
                if (pos < s.length && s[pos] == ']') {
                    pos++
                    break
                }
                list.add(parseValue())
                skipWs()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                } else if (pos < s.length && s[pos] == ']') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return JsonArr(list)
        }

        private fun parseString(): String {
            if (pos < s.length && s[pos] == '"') pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                if (c == '"') break
                if (c == '\\' && pos < s.length) {
                    when (val esc = s[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 <= s.length) {
                                val hex = s.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16)
                                if (code != null) sb.append(code.toChar())
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseNumber(): JsonNum {
            val start = pos
            while (pos < s.length) {
                val c = s[pos]
                if (c.isDigit() || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++
                } else {
                    break
                }
            }
            return JsonNum(s.substring(start, pos))
        }
    }
}
