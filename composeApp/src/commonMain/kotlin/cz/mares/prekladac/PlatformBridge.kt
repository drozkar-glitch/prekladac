package cz.mares.prekladac

import androidx.compose.runtime.Composable

data class HttpResult(
    val statusCode: Int,
    val body: String,
    val errorMessage: String? = null
)

data class PermissionStatus(
    val isAndroid: Boolean,
    val overlayGranted: Boolean,
    val accessibilityGranted: Boolean,
    val serviceRunning: Boolean
)

interface CredentialBridge {
    val isSupported: Boolean
    suspend fun saveCredentials(username: String, secret: String)
    suspend fun loadCredentials(): Pair<String, String>?
}

@Composable
expect fun rememberCredentialBridge(): CredentialBridge

expect object PlatformBridge {
    fun loadSettings(): AppSettings
    fun saveSettings(settings: AppSettings)
    fun getPermissionStatus(): PermissionStatus
    fun openOverlaySettings()
    fun openAccessibilitySettings()
    fun openAppDetailsSettings()
    fun requestAddQuickTile()
    fun copyToClipboard(label: String, text: String)
    fun notifyServiceSettingsChanged()
    suspend fun httpGet(
        url: String,
        headers: kotlin.collections.Map<String, String> = emptyMap(),
        timeoutMs: Int = 12000
    ): HttpResult
    suspend fun httpPostJson(
        url: String,
        jsonBody: String,
        headers: kotlin.collections.Map<String, String> = emptyMap(),
        timeoutMs: Int = 18000
    ): HttpResult
}
