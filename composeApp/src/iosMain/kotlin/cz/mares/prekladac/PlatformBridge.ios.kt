package cz.mares.prekladac

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUserDefaults
import platform.Foundation.dataWithBytes
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.UIKit.UIPasteboard
import platform.posix.memcpy
import kotlin.coroutines.resume

@Composable
actual fun rememberCredentialBridge(): CredentialBridge {
    return remember {
        object : CredentialBridge {
            override val isSupported: Boolean = false
            override suspend fun saveCredentials(username: String, secret: String) {}
            override suspend fun loadCredentials(): Pair<String, String>? = null
        }
    }
}

actual object PlatformBridge {
    private val prefs: NSUserDefaults
        get() = NSUserDefaults.standardUserDefaults

    actual fun loadSettings(): AppSettings {
        val favRaw = prefs.stringForKey("fav_langs")
        val pkgRaw = prefs.stringForKey("enabled_pkgs")
        return AppSettings(
            apiKey = prefs.stringForKey("api_key") ?: "",
            modelId = prefs.stringForKey("model_id") ?: DefaultGeminiModels.DEFAULT_MODEL_ID,
            targetLangCode = prefs.stringForKey("target_lang") ?: "en",
            favoriteLangCodes = favRaw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
                ?: SupportedLanguages.defaultFavorites,
            enabledPackages = pkgRaw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
                ?: KnownChatApps.defaultEnabledPackages,
            showInAllApps = prefs.boolForKey("show_all_apps"),
            floatingBarEnabled = if (prefs.objectForKey("floating_enabled") == null) true else prefs.boolForKey("floating_enabled"),
            barTriggerModeId = prefs.stringForKey("bar_trigger_mode") ?: BarTriggerMode.SMART_FOREIGN.id,
            manualSessionActive = prefs.boolForKey("manual_session_active"),
            autoSwitchReplyLang = if (prefs.objectForKey("auto_switch_reply") == null) true else prefs.boolForKey("auto_switch_reply"),
            autoCopyOutgoing = prefs.boolForKey("auto_copy"),
            toneStyleId = prefs.stringForKey("tone_style") ?: ToneStyle.NATURAL.id
        )
    }

    actual fun saveSettings(settings: AppSettings) {
        prefs.setObject(settings.apiKey, "api_key")
        prefs.setObject(settings.modelId, "model_id")
        prefs.setObject(settings.targetLangCode, "target_lang")
        prefs.setObject(settings.favoriteLangCodes.joinToString(","), "fav_langs")
        prefs.setObject(settings.enabledPackages.joinToString(","), "enabled_pkgs")
        prefs.setBool(settings.showInAllApps, "show_all_apps")
        prefs.setBool(settings.floatingBarEnabled, "floating_enabled")
        prefs.setObject(settings.barTriggerModeId, "bar_trigger_mode")
        prefs.setBool(settings.manualSessionActive, "manual_session_active")
        prefs.setBool(settings.autoSwitchReplyLang, "auto_switch_reply")
        prefs.setBool(settings.autoCopyOutgoing, "auto_copy")
        prefs.setObject(settings.toneStyleId, "tone_style")
    }

    actual fun getPermissionStatus(): PermissionStatus {
        return PermissionStatus(
            isAndroid = false,
            overlayGranted = false,
            accessibilityGranted = false,
            serviceRunning = false
        )
    }

    actual fun openOverlaySettings() {}
    actual fun openAccessibilitySettings() {}
    actual fun openAppDetailsSettings() {}
    actual fun requestAddQuickTile() {}

    actual fun copyToClipboard(label: String, text: String) {
        UIPasteboard.generalPasteboard.string = text
    }

    actual fun notifyServiceSettingsChanged() {}

    actual suspend fun httpGet(
        url: String,
        headers: kotlin.collections.Map<String, String>,
        timeoutMs: Int
    ): HttpResult = executeIosRequest(url = url, method = "GET", body = null, headers = headers, timeoutMs = timeoutMs)

    actual suspend fun httpPostJson(
        url: String,
        jsonBody: String,
        headers: kotlin.collections.Map<String, String>,
        timeoutMs: Int
    ): HttpResult {
        val merged = LinkedHashMap<String, String>()
        merged["Content-Type"] = "application/json; charset=utf-8"
        merged.putAll(headers)
        return executeIosRequest(url = url, method = "POST", body = jsonBody, headers = merged, timeoutMs = timeoutMs)
    }

    @OptIn(ExperimentalForeignApi::class)
    private suspend fun executeIosRequest(
        url: String,
        method: String,
        body: String?,
        headers: kotlin.collections.Map<String, String>,
        timeoutMs: Int
    ): HttpResult = suspendCancellableCoroutine { cont ->
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl == null) {
            cont.resume(HttpResult(0, "", "Neplatná URL adresa"))
            return@suspendCancellableCoroutine
        }
        val req = NSMutableURLRequest.requestWithURL(nsUrl)
        req.setHTTPMethod(method)
        req.timeoutInterval = (timeoutMs / 1000.0).coerceAtLeast(5.0)
        for ((k, v) in headers) {
            req.setValue(v, forHTTPHeaderField = k)
        }
        if (body != null) {
            val bytes = body.encodeToByteArray()
            if (bytes.isNotEmpty()) {
                val nsData = bytes.usePinned { pinned ->
                    NSData.dataWithBytes(pinned.addressOf(0), bytes.size.toULong())
                }
                req.setHTTPBody(nsData)
            }
        }
        val task = NSURLSession.sharedSession.dataTaskWithRequest(req) { data, response, error ->
            if (error != null) {
                if (cont.isActive) {
                    cont.resume(HttpResult(0, "", error.localizedDescription))
                }
                return@dataTaskWithRequest
            }
            val code = (response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 200
            val text = data?.toUtf8String().orEmpty()
            if (cont.isActive) {
                cont.resume(HttpResult(code, text, null))
            }
        }
        cont.invokeOnCancellation { task.cancel() }
        task.resume()
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun NSData.toUtf8String(): String {
        val len = length.toInt()
        if (len <= 0 || bytes == null) return ""
        val buf = ByteArray(len)
        buf.usePinned { pinned ->
            memcpy(pinned.addressOf(0), bytes, length)
        }
        return buf.decodeToString()
    }
}
