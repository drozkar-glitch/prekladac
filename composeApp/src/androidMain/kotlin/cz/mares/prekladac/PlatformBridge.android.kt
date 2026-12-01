package cz.mares.prekladac

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

internal object AndroidAppContext {
    private const val PREFS_NAME = "prekladac_pm_prefs"

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun get(): Context? = appContext

    fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
actual fun rememberCredentialBridge(): CredentialBridge {
    val context = LocalContext.current
    AndroidAppContext.init(context)
    return remember(context) {
        object : CredentialBridge {
            override val isSupported: Boolean = true

            override suspend fun saveCredentials(username: String, secret: String) {
                val activity = context.findActivity() ?: return
                try {
                    val manager = CredentialManager.create(activity)
                    val request = CreatePasswordRequest(id = username, password = secret)
                    manager.createCredential(activity, request)
                } catch (_: Throwable) {
                    // Zrušení okna uživatelem nebo nedostupnost správce tiše ignorujeme
                }
            }

            override suspend fun loadCredentials(): Pair<String, String>? {
                val activity = context.findActivity() ?: return null
                return try {
                    val manager = CredentialManager.create(activity)
                    val request = GetCredentialRequest(listOf(GetPasswordOption()))
                    val response = manager.getCredential(activity, request)
                    val cred = response.credential
                    if (cred is PasswordCredential) {
                        cred.id to cred.password
                    } else {
                        null
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }
}

actual object PlatformBridge {

    actual fun loadSettings(): AppSettings {
        val ctx = AndroidAppContext.get() ?: return AppSettings()
        val p = AndroidAppContext.prefs(ctx)

        val favSet = if (p.contains("fav_langs")) {
            p.getString("fav_langs", "")
                .orEmpty()
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
                .ifEmpty { SupportedLanguages.defaultFavorites }
        } else {
            SupportedLanguages.defaultFavorites
        }

        val pkgSet = if (p.contains("enabled_pkgs")) {
            p.getString("enabled_pkgs", "")
                .orEmpty()
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        } else {
            KnownChatApps.defaultEnabledPackages
        }

        return AppSettings(
            apiKey = p.getString("api_key", "").orEmpty(),
            modelId = p.getString("model_id", DefaultGeminiModels.DEFAULT_MODEL_ID)
                .orEmpty()
                .ifBlank { DefaultGeminiModels.DEFAULT_MODEL_ID },
            targetLangCode = p.getString("target_lang", "en").orEmpty().ifBlank { "en" },
            favoriteLangCodes = favSet,
            enabledPackages = pkgSet,
            showInAllApps = p.getBoolean("show_all_apps", false),
            floatingBarEnabled = p.getBoolean("floating_enabled", true),
            autoCopyOutgoing = p.getBoolean("auto_copy", false),
            toneStyleId = p.getString("tone_style", ToneStyle.NATURAL.id)
                .orEmpty()
                .ifBlank { ToneStyle.NATURAL.id }
        )
    }

    actual fun saveSettings(settings: AppSettings) {
        val ctx = AndroidAppContext.get() ?: return
        AndroidAppContext.prefs(ctx).edit()
            .putString("api_key", settings.apiKey)
            .putString("model_id", settings.modelId)
            .putString("target_lang", settings.targetLangCode)
            .putString("fav_langs", settings.favoriteLangCodes.joinToString(","))
            .putString("enabled_pkgs", settings.enabledPackages.joinToString(","))
            .putBoolean("show_all_apps", settings.showInAllApps)
            .putBoolean("floating_enabled", settings.floatingBarEnabled)
            .putBoolean("auto_copy", settings.autoCopyOutgoing)
            .putString("tone_style", settings.toneStyleId)
            .apply()
    }

    actual fun getPermissionStatus(): PermissionStatus {
        val ctx = AndroidAppContext.get() ?: return PermissionStatus(
            isAndroid = true,
            overlayGranted = false,
            accessibilityGranted = false,
            serviceRunning = false
        )
        val overlayOk = Settings.canDrawOverlays(ctx)
        val accessibilityOk = isAccessibilityServiceEnabled(ctx) || ChatTranslatorService.isServiceRunning
        return PermissionStatus(
            isAndroid = true,
            overlayGranted = overlayOk,
            accessibilityGranted = accessibilityOk,
            serviceRunning = ChatTranslatorService.isServiceRunning
        )
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        if (enabledServices.isBlank()) return false
        val fullComp = ComponentName(context, ChatTranslatorService::class.java).flattenToString()
        val shortComp = ComponentName(context, ChatTranslatorService::class.java).flattenToShortString()
        return enabledServices.split(':').any { entry ->
            entry.equals(fullComp, ignoreCase = true) || entry.equals(shortComp, ignoreCase = true)
        }
    }

    actual fun openOverlaySettings() {
        val ctx = AndroidAppContext.get() ?: return
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } catch (_: Throwable) {
            val fallback = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(fallback)
        }
    }

    actual fun openAccessibilitySettings() {
        val ctx = AndroidAppContext.get() ?: return
        try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    actual fun openAppDetailsSettings() {
        val ctx = AndroidAppContext.get() ?: return
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    actual fun copyToClipboard(label: String, text: String) {
        val ctx = AndroidAppContext.get() ?: return
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    actual fun notifyServiceSettingsChanged() {
        ChatTranslatorService.refreshFromSettings()
    }

    actual suspend fun httpGet(
        url: String,
        headers: kotlin.collections.Map<String, String>,
        timeoutMs: Int
    ): HttpResult = withContext(Dispatchers.IO) {
        executeHttp(url = url, method = "GET", jsonBody = null, headers = headers, timeoutMs = timeoutMs)
    }

    actual suspend fun httpPostJson(
        url: String,
        jsonBody: String,
        headers: kotlin.collections.Map<String, String>,
        timeoutMs: Int
    ): HttpResult = withContext(Dispatchers.IO) {
        val merged = LinkedHashMap<String, String>()
        merged["Content-Type"] = "application/json; charset=utf-8"
        merged.putAll(headers)
        executeHttp(url = url, method = "POST", jsonBody = jsonBody, headers = merged, timeoutMs = timeoutMs)
    }

    private fun executeHttp(
        url: String,
        method: String,
        jsonBody: String?,
        headers: kotlin.collections.Map<String, String>,
        timeoutMs: Int
    ): HttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                doInput = true
                for ((k, v) in headers) {
                    setRequestProperty(k, v)
                }
                if (jsonBody != null) {
                    doOutput = true
                    val payload = jsonBody.toByteArray(Charsets.UTF_8)
                    outputStream.use { os ->
                        os.write(payload)
                        os.flush()
                    }
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResult(statusCode = code, body = responseText, errorMessage = null)
        } catch (e: Throwable) {
            HttpResult(statusCode = 0, body = "", errorMessage = e.message ?: "Chyba sítě")
        } finally {
            conn?.disconnect()
        }
    }
}
