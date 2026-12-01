package cz.mares.prekladac

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LightScheme = lightColorScheme(
    primary = Color(0xFF00677F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB8EAFF),
    onPrimaryContainer = Color(0xFF001F28),
    secondary = Color(0xFF8B5000),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDCBE),
    onSecondaryContainer = Color(0xFF2C1600),
    background = Color(0xFFF6FAFC),
    onBackground = Color(0xFF171C1E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171C1E),
    surfaceVariant = Color(0xFFEBF2F6),
    onSurfaceVariant = Color(0xFF40484C)
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF63D3FF),
    onPrimary = Color(0xFF003544),
    primaryContainer = Color(0xFF004D61),
    onPrimaryContainer = Color(0xFFB8EAFF),
    secondary = Color(0xFFFFB870),
    onSecondary = Color(0xFF4A2800),
    secondaryContainer = Color(0xFF693C00),
    onSecondaryContainer = Color(0xFFFFDCBE),
    background = Color(0xFF0E1417),
    onBackground = Color(0xFFDEE3E6),
    surface = Color(0xFF161E22),
    onSurface = Color(0xFFDEE3E6),
    surfaceVariant = Color(0xFF212B30),
    onSurfaceVariant = Color(0xFFBFC8CC)
)

private enum class MainTab(val title: String) {
    HOME("Přehled"),
    API("Gemini API"),
    APPS("Jazyky & Chaty")
}

@Composable
fun App() {
    val darkTheme = isSystemInDarkTheme()
    val colorScheme = if (darkTheme) DarkScheme else LightScheme

    MaterialTheme(colorScheme = colorScheme) {
        val scope = rememberCoroutineScope()
        val credentialBridge = rememberCredentialBridge()

        var settings by remember { mutableStateOf(PlatformBridge.loadSettings()) }
        var permissions by remember { mutableStateOf(PlatformBridge.getPermissionStatus()) }
        var currentTab by remember { mutableStateOf(MainTab.HOME) }

        fun persistSettings(updated: AppSettings) {
            settings = updated
            PlatformBridge.saveSettings(updated)
            PlatformBridge.notifyServiceSettingsChanged()
        }

        LaunchedEffect(Unit) {
            while (true) {
                delay(1100)
                permissions = PlatformBridge.getPermissionStatus()
                val latestDisk = PlatformBridge.loadSettings()
                if (latestDisk.targetLangCode != settings.targetLangCode ||
                    latestDisk.modelId != settings.modelId ||
                    latestDisk.manualSessionActive != settings.manualSessionActive
                ) {
                    settings = settings.copy(
                        targetLangCode = latestDisk.targetLangCode,
                        modelId = latestDisk.modelId,
                        manualSessionActive = latestDisk.manualSessionActive
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 4.dp
                    ) {
                        NavigationBarItem(
                            selected = currentTab == MainTab.HOME,
                            onClick = { currentTab = MainTab.HOME },
                            icon = { Icon(Icons.Default.Translate, contentDescription = null) },
                            label = { Text(MainTab.HOME.title) }
                        )
                        NavigationBarItem(
                            selected = currentTab == MainTab.API,
                            onClick = { currentTab = MainTab.API },
                            icon = { Icon(Icons.Default.Lock, contentDescription = null) },
                            label = { Text(MainTab.API.title) }
                        )
                        NavigationBarItem(
                            selected = currentTab == MainTab.APPS,
                            onClick = { currentTab = MainTab.APPS },
                            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            label = { Text(MainTab.APPS.title) }
                        )
                    }
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TopHeroCard(
                        settings = settings,
                        permissions = permissions,
                        onToggleFloating = { enabled ->
                            persistSettings(settings.copy(floatingBarEnabled = enabled))
                        }
                    )

                    when (currentTab) {
                        MainTab.HOME -> HomeTabContent(
                            settings = settings,
                            permissions = permissions,
                            onUpdateSettings = { persistSettings(it) },
                            onSwitchToApiTab = { currentTab = MainTab.API }
                        )

                        MainTab.API -> ApiTabContent(
                            settings = settings,
                            credentialBridge = credentialBridge,
                            onSaveSettings = { updated, saveToManager ->
                                persistSettings(updated)
                                if (saveToManager && credentialBridge.isSupported && updated.apiKey.isNotBlank()) {
                                    scope.launch {
                                        credentialBridge.saveCredentials(
                                            username = "Gemini API (Překladač PM)",
                                            secret = updated.apiKey.trim()
                                        )
                                    }
                                }
                            }
                        )

                        MainTab.APPS -> LanguagesAndAppsTabContent(
                            settings = settings,
                            onUpdate = { persistSettings(it) }
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "© 2026 Created by Pavel Mareš",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TopHeroCard(
    settings: AppSettings,
    permissions: PermissionStatus,
    onToggleFloating: (Boolean) -> Unit
) {
    val allReady = !permissions.isAndroid ||
        (permissions.overlayGranted && permissions.accessibilityGranted && settings.apiKey.isNotBlank())

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0083B0), Color(0xFF00B4DB))
                            )
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Translate,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Překladač PM",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Klávesnice 4×3 • Odpověď: ${settings.activeLanguage.flag} ${settings.activeLanguage.czechName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = settings.floatingBarEnabled,
                    onCheckedChange = onToggleFloating
                )
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (allReady) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = if (allReady) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (allReady) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    val statusMsg = when {
                        settings.apiKey.isBlank() -> "Nejprve v záložce Gemini API ulož svůj API klíč."
                        permissions.isAndroid && !permissions.overlayGranted -> "Povol zobrazení plovoucí lišty nad aplikacemi."
                        permissions.isAndroid && !permissions.accessibilityGranted -> "Zapni Službu přístupnosti pro čtení a přepis chatu."
                        !settings.floatingBarEnabled -> "Plovoucí služba je momentálně vypnutá přepínačem."
                        settings.manualSessionActive -> "Ručně zapnuto z roletky • lišta čeká na otevřený chat a po odchodu sama zhasne."
                        settings.activeTriggerMode == BarTriggerMode.SMART_FOREIGN -> "Aktivní na pozadí • v českých SMS skrytá, vyskočí jen u cizinců nebo z roletky."
                        settings.activeTriggerMode == BarTriggerMode.TILE_ONLY -> "Režim roletky • zapni dlaždici Překladač PM, když ji zrovna potřebuješ."
                        else -> "Připraveno (${settings.modelId}) • zobrazuje se ve vybraných chatech."
                    }
                    Text(
                        text = statusMsg,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeTabContent(
    settings: AppSettings,
    permissions: PermissionStatus,
    onUpdateSettings: (AppSettings) -> Unit,
    onSwitchToApiTab: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var sampleInput by remember { mutableStateOf("") }
    var sampleOutput by remember { mutableStateOf("") }
    var usedModelLabel by remember { mutableStateOf("") }
    var isTranslating by remember { mutableStateOf(false) }
    var outgoingDirection by remember { mutableStateOf(true) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Kdy se má lišta ukázat",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            BarTriggerMode.entries.forEach { mode ->
                val selected = settings.activeTriggerMode == mode
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            onUpdateSettings(settings.copy(barTriggerModeId = mode.id))
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (permissions.isAndroid) {
                OutlinedButton(
                    onClick = { PlatformBridge.requestAddQuickTile() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Přidat dlaždici Překladač PM do horní roletky")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Automaticky přepnout jazyk odpovědi",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Při cizí SMS sama nastaví vlaječku pro tvou odpověď (⬆️)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.autoSwitchReplyLang,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoSwitchReplyLang = it)) }
                )
            }
        }
    }

    if (permissions.isAndroid && (!permissions.overlayGranted || !permissions.accessibilityGranted)) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Nastavení oprávnění pro S24 Ultra",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                PermissionRowItem(
                    title = "1. Plovoucí lišta nad aplikacemi",
                    subtitle = if (permissions.overlayGranted) "Povoleno" else "Nutné pro zobrazení lišty nad 4×3 klávesnicí",
                    granted = permissions.overlayGranted,
                    buttonLabel = if (permissions.overlayGranted) "Upravit" else "Povolit",
                    onClick = { PlatformBridge.openOverlaySettings() }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

                PermissionRowItem(
                    title = "2. Služba přístupnosti (Překladač PM)",
                    subtitle = if (permissions.accessibilityGranted) "Aktivní" else "V seznamu Stažené aplikace zapni Překladač PM",
                    granted = permissions.accessibilityGranted,
                    buttonLabel = if (permissions.accessibilityGranted) "Otevřít" else "Zapnout",
                    onClick = { PlatformBridge.openAccessibilitySettings() }
                )

                if (!permissions.accessibilityGranted) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Omezená nastavení v One UI 9",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = "Pokud je přepínač zašedlý, otevři Info o aplikaci, vpravo nahoře klepni na tři tečky (⋮) a zvol Povolit omezená nastavení.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { PlatformBridge.openAppDetailsSettings() },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Otevřít Info o aplikaci (⋮)")
                            }
                        }
                    }
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Rychlá volba cílového jazyka",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                settings.orderedFavoriteLanguages().forEach { lang ->
                    FilterChip(
                        selected = settings.targetLangCode == lang.code,
                        onClick = { onUpdateSettings(settings.copy(targetLangCode = lang.code)) },
                        label = { Text("${lang.flag} ${lang.shortLabel} (${lang.czechName})") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Zkušební překlad přímo tady",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (outgoingDirection) {
                            "Směr TAM: Čeština (4×3) -> ${settings.activeLanguage.flag} ${settings.activeLanguage.czechName}"
                        } else {
                            "Směr ZPĚT: Cizí zpráva -> 🇨🇿 Čeština"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = { outgoingDirection = !outgoingDirection },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.SwapVert, contentDescription = "Otočit směr")
                }
            }

            OutlinedTextField(
                value = sampleInput,
                onValueChange = { sampleInput = it },
                label = {
                    Text(
                        if (outgoingDirection) {
                            "Napiš větu česky (klidně bez diakritiky)..."
                        } else {
                            "Vlož cizojazyčnou zprávu..."
                        }
                    )
                },
                shape = RoundedCornerShape(16.dp),
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    if (settings.apiKey.isBlank()) {
                        onSwitchToApiTab()
                        return@Button
                    }
                    isTranslating = true
                    scope.launch {
                        val res = if (outgoingDirection) {
                            GeminiTranslator.translateOutgoing(sampleInput, settings)
                        } else {
                            GeminiTranslator.translateIncomingToCzech(sampleInput, settings)
                        }
                        isTranslating = false
                        when (res) {
                            is TranslationOutcome.Success -> {
                                sampleOutput = res.translatedText
                                val detectedInfo = res.detectedLangCode?.let {
                                    val dl = SupportedLanguages.resolve(it)
                                    "${dl.flag} ${dl.czechName} • "
                                }.orEmpty()
                                usedModelLabel = "$detectedInfo${res.usedModelId}"
                                if (!outgoingDirection && settings.autoSwitchReplyLang && !res.detectedLangCode.isNullOrBlank()) {
                                    onUpdateSettings(settings.copy(targetLangCode = res.detectedLangCode))
                                }
                            }
                            is TranslationOutcome.Error -> {
                                sampleOutput = "Chyba: ${res.message}"
                                usedModelLabel = ""
                            }
                        }
                    }
                },
                enabled = !isTranslating,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                if (isTranslating) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Překládám...")
                } else {
                    Text(if (settings.apiKey.isBlank()) "Zadat Gemini API klíč" else "Přeložit zprávu")
                }
            }

            if (sampleOutput.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (usedModelLabel.isNotEmpty()) "Výsledek ($usedModelLabel)" else "Výsledek",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IconButton(
                                onClick = { PlatformBridge.copyToClipboard("Překlad", sampleOutput) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Kopírovat",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = sampleOutput,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRowItem(
    title: String,
    subtitle: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            colors = if (granted) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                ButtonDefaults.buttonColors()
            },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
        ) {
            Text(buttonLabel)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiTabContent(
    settings: AppSettings,
    credentialBridge: CredentialBridge,
    onSaveSettings: (AppSettings, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    var keyDraft by remember(settings.apiKey) { mutableStateOf(settings.apiKey) }
    var modelDraft by remember(settings.modelId) { mutableStateOf(settings.modelId) }
    var showApiKey by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf("") }
    var isErrorBanner by remember { mutableStateOf(false) }
    var busyAction by remember { mutableStateOf(false) }
    var liveModels by remember { mutableStateOf<List<String>>(emptyList()) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Tvůj Gemini API klíč (Google AI Studio)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it.trim() },
                label = { Text("API klíč (začíná na AIza...)") },
                singleLine = true,
                visualTransformation = if (showApiKey) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showApiKey = !showApiKey }) {
                        Icon(
                            imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Zobrazit klíč"
                        )
                    }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (credentialBridge.isSupported) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val loaded = credentialBridge.loadCredentials()
                            if (loaded != null && loaded.second.isNotBlank()) {
                                keyDraft = loaded.second.trim()
                                val updated = settings.copy(apiKey = keyDraft, modelId = modelDraft.trim())
                                onSaveSettings(updated, false)
                                isErrorBanner = false
                                statusBanner = "API klíč byl načten ze Správce hesel a uložen."
                            } else {
                                isErrorBanner = true
                                statusBanner = "Ve Správci hesel zatím není uložený žádný klíč pro tuto aplikaci."
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("🔑 Vyplnit uložený API klíč ze Správce hesel")
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = {
                        val cleanedModel = modelDraft.trim().ifEmpty { DefaultGeminiModels.DEFAULT_MODEL_ID }
                        val updated = settings.copy(
                            apiKey = keyDraft.trim(),
                            modelId = cleanedModel
                        )
                        onSaveSettings(updated, true)
                        isErrorBanner = false
                        statusBanner = "API klíč a model '$cleanedModel' byly uloženy."
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Uložit klíč")
                }

                OutlinedButton(
                    onClick = {
                        val cleanedModel = modelDraft.trim().ifEmpty { DefaultGeminiModels.DEFAULT_MODEL_ID }
                        val tempSettings = settings.copy(
                            apiKey = keyDraft.trim(),
                            modelId = cleanedModel
                        )
                        onSaveSettings(tempSettings, false)
                        busyAction = true
                        scope.launch {
                            val result = GeminiTranslator.testApiKeyAndModel(tempSettings)
                            busyAction = false
                            when (result) {
                                is TranslationOutcome.Success -> {
                                    modelDraft = result.usedModelId
                                    onSaveSettings(tempSettings.copy(modelId = result.usedModelId), false)
                                    isErrorBanner = false
                                    statusBanner = "Spojení funguje (${result.usedModelId}): \"${result.translatedText}\""
                                }
                                is TranslationOutcome.Error -> {
                                    isErrorBanner = true
                                    statusBanner = result.message
                                }
                            }
                        }
                    },
                    enabled = !busyAction,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(if (busyAction) "Ověřuji..." else "Otestovat API")
                }
            }

            if (statusBanner.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isErrorBanner) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isErrorBanner) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Model Gemini pro překlad",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                OutlinedButton(
                    onClick = {
                        busyAction = true
                        scope.launch {
                            val res = GeminiTranslator.fetchAvailableModels(keyDraft)
                            busyAction = false
                            if (res.errorMessage != null) {
                                isErrorBanner = true
                                statusBanner = res.errorMessage
                            } else {
                                liveModels = res.models
                                isErrorBanner = false
                                statusBanner = "Načteno ${res.models.size} dostupných modelů přímo z tvého účtu."
                            }
                        }
                    },
                    enabled = !busyAction,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Načíst z API")
                }
            }

            OutlinedTextField(
                value = modelDraft,
                onValueChange = {
                    modelDraft = it.trim()
                    onSaveSettings(settings.copy(apiKey = keyDraft.trim(), modelId = modelDraft), false)
                },
                label = { Text("Aktivní ID modelu") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            DefaultGeminiModels.presets.forEach { preset ->
                val selected = modelDraft == preset.id
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            modelDraft = preset.id
                            onSaveSettings(settings.copy(apiKey = keyDraft.trim(), modelId = preset.id), false)
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 54.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${preset.title} (${preset.id})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = preset.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (liveModels.isNotEmpty()) {
                Text(
                    text = "Modely ověřené na tvém API klíči:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    liveModels.take(12).forEach { id ->
                        FilterChip(
                            selected = modelDraft == id,
                            onClick = {
                                modelDraft = id
                                onSaveSettings(settings.copy(apiKey = keyDraft.trim(), modelId = id), false)
                            },
                            label = { Text(id, fontSize = 12.sp) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Styl překladu odchozích zpráv",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ToneStyle.entries.forEach { tone ->
                    FilterChip(
                        selected = settings.toneStyleId == tone.id,
                        onClick = {
                            onSaveSettings(settings.copy(toneStyleId = tone.id), false)
                        },
                        label = { Text(tone.label) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguagesAndAppsTabContent(
    settings: AppSettings,
    onUpdate: (AppSettings) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Oblíbené jazyky pro ruční přepínání",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Vybrané vlaječky se střídají při klepnutí na jazyk na liště (automatická detekce umí přepnout i na jakýkoliv jiný světový jazyk):",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SupportedLanguages.all.forEach { lang ->
                    val isFav = lang.code in settings.favoriteLangCodes
                    FilterChip(
                        selected = isFav,
                        onClick = {
                            val nextSet = settings.favoriteLangCodes.toMutableSet()
                            if (isFav && nextSet.size > 1) {
                                nextSet.remove(lang.code)
                            } else {
                                nextSet.add(lang.code)
                            }
                            val nextTarget = if (settings.targetLangCode in nextSet) {
                                settings.targetLangCode
                            } else {
                                nextSet.first()
                            }
                            onUpdate(
                                settings.copy(
                                    favoriteLangCodes = nextSet,
                                    targetLangCode = nextTarget
                                )
                            )
                        },
                        label = { Text("${lang.flag} ${lang.czechName}") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kopírovat překlad i do schránky",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Při přepisu odesílané zprávy ji zároveň uloží do schránky",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.autoCopyOutgoing,
                    onCheckedChange = { onUpdate(settings.copy(autoCopyOutgoing = it)) }
                )
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Sledované chatovací aplikace",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Povolit úplně ve všech aplikacích",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Když je vypnuto, lišta hlídá pouze zaškrtnuté chaty níže",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.showInAllApps,
                    onCheckedChange = { onUpdate(settings.copy(showInAllApps = it)) }
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

            KnownChatApps.list.forEach { appOption ->
                val enabled = appOption.packageName in settings.enabledPackages
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = appOption.label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = appOption.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.showInAllApps || enabled,
                        enabled = !settings.showInAllApps,
                        onCheckedChange = { checked ->
                            val next = settings.enabledPackages.toMutableSet()
                            if (checked) next.add(appOption.packageName) else next.remove(appOption.packageName)
                            onUpdate(settings.copy(enabledPackages = next))
                        }
                    )
                }
            }
        }
    }
}
