package cz.mares.prekladac

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

class TranslatorTileService : TileService() {

    companion object {
        fun requestSyncTile(context: Context) {
            try {
                requestListeningState(
                    context,
                    ComponentName(context, TranslatorTileService::class.java)
                )
            } catch (_: Throwable) {
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        AndroidAppContext.init(this)
        syncTileVisualState()
    }

    override fun onClick() {
        super.onClick()
        AndroidAppContext.init(this)

        val perms = PlatformBridge.getPermissionStatus()
        val current = PlatformBridge.loadSettings()

        if (!Settings.canDrawOverlays(this) || !perms.accessibilityGranted || current.apiKey.isBlank()) {
            Toast.makeText(
                this,
                "Nejprve dokonči povolení nebo API klíč v aplikaci Překladač PM.",
                Toast.LENGTH_LONG
            ).show()
            openMainAppFromTile()
            return
        }

        val nextActive = !current.manualSessionActive
        val updated = current.copy(
            floatingBarEnabled = if (nextActive) true else current.floatingBarEnabled,
            manualSessionActive = nextActive
        )
        PlatformBridge.saveSettings(updated)
        syncTileVisualState(updated)
        ChatTranslatorService.onManualTileToggled(nextActive)

        if (nextActive) {
            Toast.makeText(
                this,
                "Překladač PM zapnut pro konverzaci (${updated.activeLanguage.flag} ${updated.activeLanguage.shortLabel})",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun syncTileVisualState(overrideSettings: AppSettings? = null) {
        val tile = qsTile ?: return
        val settings = overrideSettings ?: PlatformBridge.loadSettings()
        val isManualOn = settings.floatingBarEnabled && settings.manualSessionActive

        tile.label = getString(R.string.tile_label)
        tile.state = if (isManualOn) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (isManualOn) {
                "${settings.activeLanguage.flag} Aktivní v chatu"
            } else {
                "Jen u cizinců"
            }
        }
        try {
            tile.updateTile()
        } catch (_: Throwable) {
        }
    }

    private fun openMainAppFromTile() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    201,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } catch (_: Throwable) {
            startActivity(intent)
        }
    }
}
