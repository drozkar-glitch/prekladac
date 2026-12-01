package cz.mares.prekladac

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.icu.util.ULocale
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class ChatTranslatorService : AccessibilityService() {

    companion object {
        @Volatile
        var isServiceRunning: Boolean = false
            private set

        @Volatile
        private var activeInstance: ChatTranslatorService? = null

        fun refreshFromSettings() {
            val inst = activeInstance ?: return
            inst.mainHandler.post {
                inst.scheduleConversationCheck(immediate = true)
            }
        }

        fun onManualTileToggled(enabled: Boolean) {
            val inst = activeInstance ?: return
            inst.mainHandler.post {
                inst.handleManualTileToggle(enabled)
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var barView: LinearLayout? = null
    private var barParams: WindowManager.LayoutParams? = null
    private var langChipView: TextView? = null
    private var btnOutView: TextView? = null
    private var btnInView: TextView? = null
    private var btnCloseView: TextView? = null

    private var popupView: View? = null

    private var currentForegroundPkg: String = ""
    private var isBusyTranslating: Boolean = false

    private var lastTappedMessageText: String? = null
    private var lastTappedAtMs: Long = 0L

    private var manualSessionVisitedChat: Boolean = false
    private var dismissedConversationKey: String? = null
    private var lastAutoSwitchedConversationKey: String? = null

    private var lastSnapshotHash: Int = 0
    private var cachedForeignLangCode: String? = null
    private var cachedHasComposeField: Boolean = false
    private var cachedConversationKey: String = ""

    private val inspectRunnable = Runnable {
        performSmartScreenEvaluation()
    }

    private val leaveChatCleanupRunnable = Runnable {
        val settings = PlatformBridge.loadSettings()
        if (!isMonitoredChatPackage(currentForegroundPkg, settings)) {
            removeResultPopup()
            dismissedConversationKey = null
            if (settings.manualSessionActive && manualSessionVisitedChat) {
                manualSessionVisitedChat = false
                val updated = settings.copy(manualSessionActive = false)
                PlatformBridge.saveSettings(updated)
                TranslatorTileService.requestSyncTile(this)
            }
            applyBarVisibility(shouldShow = false, settings = PlatformBridge.loadSettings())
        }
    }

    override fun onCreate() {
        super.onCreate()
        AndroidAppContext.init(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        AndroidAppContext.init(this)
        isServiceRunning = true
        activeInstance = this
        scheduleConversationCheck(immediate = true)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            if (barView != null) {
                removeBarOverlay()
                scheduleConversationCheck(immediate = true)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventPkg = event.packageName?.toString().orEmpty()

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            captureClickedBubbleIfValid(event.source, eventPkg)
        }

        val resolvedAppPkg = resolveActiveApplicationPackage(eventPkg)
        if (resolvedAppPkg.isNotEmpty() && !isIgnoredOverlayOrImePackage(resolvedAppPkg)) {
            val pkgChanged = resolvedAppPkg != currentForegroundPkg
            currentForegroundPkg = resolvedAppPkg

            val settings = PlatformBridge.loadSettings()
            if (isMonitoredChatPackage(currentForegroundPkg, settings)) {
                mainHandler.removeCallbacks(leaveChatCleanupRunnable)
                if (settings.manualSessionActive) {
                    manualSessionVisitedChat = true
                }
                scheduleConversationCheck(immediate = pkgChanged)
            } else {
                applyBarVisibility(shouldShow = false, settings = settings)
                mainHandler.removeCallbacks(leaveChatCleanupRunnable)
                mainHandler.postDelayed(leaveChatCleanupRunnable, 700L)
            }
            return
        }

        if (isMonitoredChatPackage(currentForegroundPkg, PlatformBridge.loadSettings())) {
            scheduleConversationCheck(immediate = false)
        }
    }

    override fun onInterrupt() {
        removeResultPopup()
    }

    override fun onDestroy() {
        isServiceRunning = false
        if (activeInstance === this) {
            activeInstance = null
        }
        mainHandler.removeCallbacksAndMessages(null)
        removeResultPopup()
        removeBarOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleManualTileToggle(enabled: Boolean) {
        dismissedConversationKey = null
        val settings = PlatformBridge.loadSettings()
        val detectedPkg = resolveActiveApplicationPackage(currentForegroundPkg)
        if (detectedPkg.isNotEmpty() && !isIgnoredOverlayOrImePackage(detectedPkg)) {
            currentForegroundPkg = detectedPkg
        }
        manualSessionVisitedChat = enabled && isMonitoredChatPackage(currentForegroundPkg, settings)
        scheduleConversationCheck(immediate = true)
    }

    private fun scheduleConversationCheck(immediate: Boolean) {
        mainHandler.removeCallbacks(inspectRunnable)
        if (immediate) {
            mainHandler.post(inspectRunnable)
        } else {
            mainHandler.postDelayed(inspectRunnable, 260L)
        }
    }

    private data class ChatScreenSnapshot(
        val pkg: String,
        val hasComposeBox: Boolean,
        val headerTexts: List<String>,
        val incomingTexts: List<String>,
        val conversationKey: String,
        val snapshotHash: Int
    )

    private fun performSmartScreenEvaluation() {
        if (!Settings.canDrawOverlays(this)) {
            removeBarOverlay()
            return
        }

        val settings = PlatformBridge.loadSettings()
        if (!settings.floatingBarEnabled) {
            applyBarVisibility(shouldShow = false, settings = settings)
            return
        }

        if (currentForegroundPkg.isEmpty()) {
            val detected = resolveActiveApplicationPackage("")
            if (detected.isNotEmpty() && !isIgnoredOverlayOrImePackage(detected)) {
                currentForegroundPkg = detected
            }
        }

        if (!isMonitoredChatPackage(currentForegroundPkg, settings)) {
            applyBarVisibility(shouldShow = false, settings = settings)
            return
        }

        if (settings.manualSessionActive) {
            manualSessionVisitedChat = true
            applyBarVisibility(shouldShow = true, settings = settings)
            return
        }

        val mode = settings.activeTriggerMode
        if (mode == BarTriggerMode.TILE_ONLY) {
            applyBarVisibility(shouldShow = false, settings = settings)
            return
        }

        if (mode == BarTriggerMode.ALWAYS_IN_CHATS) {
            val snap = captureChatSnapshot(currentForegroundPkg)
            val dismissed = dismissedConversationKey != null && dismissedConversationKey == snap.conversationKey
            applyBarVisibility(shouldShow = snap.hasComposeBox && !dismissed, settings = settings)
            return
        }

        // Výchozí chytrý režim SMART_FOREIGN (pouze u cizinců)
        val snapshot = captureChatSnapshot(currentForegroundPkg)
        if (!snapshot.hasComposeBox) {
            // V přehledu všech konverzací (bez řádku psaní) lištu nezobrazujeme
            removeResultPopup()
            applyBarVisibility(shouldShow = false, settings = settings)
            return
        }

        if (dismissedConversationKey != null && dismissedConversationKey == snapshot.conversationKey) {
            applyBarVisibility(shouldShow = false, settings = settings)
            return
        }

        if (snapshot.snapshotHash == lastSnapshotHash && snapshot.conversationKey == cachedConversationKey) {
            applyDetectedForeignResult(
                detectedLang = cachedForeignLangCode,
                conversationKey = snapshot.conversationKey,
                settings = settings
            )
            return
        }

        serviceScope.launch {
            val detectedLang = withContext(Dispatchers.Default) {
                OfflineForeignDetector.detectForeignLanguage(
                    context = this@ChatTranslatorService,
                    headerTexts = snapshot.headerTexts,
                    incomingMessages = snapshot.incomingTexts
                )
            }
            lastSnapshotHash = snapshot.snapshotHash
            cachedForeignLangCode = detectedLang
            cachedHasComposeField = snapshot.hasComposeBox
            cachedConversationKey = snapshot.conversationKey

            val latestSettings = PlatformBridge.loadSettings()
            if (isMonitoredChatPackage(currentForegroundPkg, latestSettings)) {
                applyDetectedForeignResult(
                    detectedLang = detectedLang,
                    conversationKey = snapshot.conversationKey,
                    settings = latestSettings
                )
            }
        }
    }

    private fun applyDetectedForeignResult(
        detectedLang: String?,
        conversationKey: String,
        settings: AppSettings
    ) {
        if (detectedLang == null) {
            applyBarVisibility(shouldShow = false, settings = settings)
            return
        }

        var effectiveSettings = settings
        if (settings.autoSwitchReplyLang &&
            lastAutoSwitchedConversationKey != conversationKey &&
            !detectedLang.equals(settings.targetLangCode, ignoreCase = true)
        ) {
            lastAutoSwitchedConversationKey = conversationKey
            effectiveSettings = settings.copy(targetLangCode = detectedLang)
            PlatformBridge.saveSettings(effectiveSettings)
        } else if (lastAutoSwitchedConversationKey != conversationKey) {
            lastAutoSwitchedConversationKey = conversationKey
        }

        applyBarVisibility(shouldShow = true, settings = effectiveSettings)
    }

    private fun applyBarVisibility(shouldShow: Boolean, settings: AppSettings) {
        if (shouldShow) {
            ensureBarOverlayCreated()
            refreshBarLabels(settings)
            barView?.visibility = View.VISIBLE
        } else {
            barView?.visibility = View.GONE
        }
    }

    private fun captureChatSnapshot(pkg: String): ChatScreenSnapshot {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val headerBottomPx = dp(142)
        val bottomCutoffPx = screenH - dp(40)

        var hasCompose = false
        val headerItems = ArrayList<Pair<String, Rect>>()
        val incomingItems = ArrayList<ScreenMessageItem>()

        for (root in getApplicationRoots()) {
            walkTreeForSnapshot(
                node = root,
                screenW = screenW,
                headerBottomPx = headerBottomPx,
                bottomCutoffPx = bottomCutoffPx,
                onEditableFound = { hasCompose = true },
                headerOut = headerItems,
                incomingOut = incomingItems
            )
        }

        val headers = headerItems
            .sortedWith(compareBy<Pair<String, Rect>> { it.second.top }.thenBy { it.second.left })
            .map { it.first }
            .distinct()
            .take(4)

        val incoming = incomingItems
            .sortedWith(compareBy<ScreenMessageItem> { it.bounds.top }.thenBy { it.bounds.left })
            .map { it.text }
            .distinct()
            .takeLast(5)

        val convTitle = headers.firstOrNull().orEmpty()
        val convKey = "$pkg|$convTitle"
        var hash = convKey.hashCode()
        hash = 31 * hash + hasCompose.hashCode()
        hash = 31 * hash + headers.hashCode()
        hash = 31 * hash + incoming.hashCode()

        return ChatScreenSnapshot(
            pkg = pkg,
            hasComposeBox = hasCompose,
            headerTexts = headers,
            incomingTexts = incoming,
            conversationKey = convKey,
            snapshotHash = hash
        )
    }

    private fun walkTreeForSnapshot(
        node: AccessibilityNodeInfo?,
        screenW: Int,
        headerBottomPx: Int,
        bottomCutoffPx: Int,
        onEditableFound: () -> Unit,
        headerOut: MutableList<Pair<String, Rect>>,
        incomingOut: MutableList<ScreenMessageItem>
    ) {
        if (node == null || !node.isVisibleToUser) return
        val cls = node.className?.toString().orEmpty()

        if (node.isEditable || cls.contains("EditText", ignoreCase = true)) {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > dp(44) && r.height() > dp(16) && r.top > headerBottomPx) {
                onEditableFound()
            }
            return
        }

        if (!cls.contains("Button", ignoreCase = true) && !cls.contains("ImageButton", ignoreCase = true)) {
            val txt = extractNodeCleanText(node)
            if (txt.isNotEmpty()) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.top in dp(20)..headerBottomPx && rect.width() >= dp(24)) {
                    if (!looksLikeTimestampOrStatus(txt)) {
                        headerOut.add(txt to rect)
                    }
                } else if (rect.top > headerBottomPx && rect.bottom <= bottomCutoffPx && rect.width() >= dp(24)) {
                    if (!looksLikeTimestampOrStatus(txt) && isIncomingLeftAligned(rect, screenW)) {
                        incomingOut.add(ScreenMessageItem(txt, rect, isIncoming = true))
                    }
                }
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            walkTreeForSnapshot(
                node = node.getChild(i),
                screenW = screenW,
                headerBottomPx = headerBottomPx,
                bottomCutoffPx = bottomCutoffPx,
                onEditableFound = onEditableFound,
                headerOut = headerOut,
                incomingOut = incomingOut
            )
        }
    }

    private fun isIncomingLeftAligned(rect: Rect, screenW: Int): Boolean {
        val leftMargin = rect.left
        val rightMargin = (screenW - rect.right).coerceAtLeast(0)
        // Příchozí bubliny ve WhatsAppu i SMS začínají u levého okraje (nebo za malým avatarem)
        return leftMargin < (screenW * 0.28f).toInt() && leftMargin <= rightMargin + dp(22)
    }

    private fun captureClickedBubbleIfValid(node: AccessibilityNodeInfo?, pkg: String) {
        if (node == null) return
        if (pkg == packageName || isIgnoredOverlayOrImePackage(pkg)) return
        if (node.isEditable || node.className?.toString()?.contains("EditText", ignoreCase = true) == true) {
            return
        }
        val text = extractNodeCleanText(node)
        if (text.length >= 2 && !looksLikeTimestampOrStatus(text)) {
            lastTappedMessageText = text
            lastTappedAtMs = SystemClock.elapsedRealtime()
        }
    }

    private fun resolveActiveApplicationPackage(fallbackEventPkg: String): String {
        try {
            val winList = windows
            if (!winList.isNullOrEmpty()) {
                for (w in winList) {
                    if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val pkg = w.root?.packageName?.toString().orEmpty()
                        if (pkg.isNotEmpty() && !isIgnoredOverlayOrImePackage(pkg)) {
                            return pkg
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return fallbackEventPkg
    }

    private fun isIgnoredOverlayOrImePackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower.contains("honeyboard") ||
            lower.contains("inputmethod") ||
            lower.contains("keyboard") ||
            lower.contains("swiftkey") ||
            lower == "com.android.systemui"
    }

    private fun isLauncherPackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower.contains("launcher") || lower == "com.sec.android.app.launcher"
    }

    private fun isMonitoredChatPackage(pkg: String, settings: AppSettings): Boolean {
        if (pkg.isEmpty() || pkg == packageName || isLauncherPackage(pkg)) return false
        if (settings.showInAllApps) return true
        return pkg in settings.enabledPackages
    }

    private fun isDarkMode(): Boolean {
        val mask = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mask == Configuration.UI_MODE_NIGHT_YES
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun ensureBarOverlayCreated() {
        if (barView != null) return
        val wm = windowManager ?: return
        val dark = isDarkMode()

        val bgColor = if (dark) Color.parseColor("#EE162026") else Color.parseColor("#F5FFFFFF")
        val strokeColor = if (dark) Color.parseColor("#5563D3FF") else Color.parseColor("#3300677F")
        val primaryPillColor = if (dark) Color.parseColor("#FF004D61") else Color.parseColor("#FFE0F6FF")
        val primaryTextColor = if (dark) Color.parseColor("#FFB8EAFF") else Color.parseColor("#FF003544")
        val actionBgOut = Color.parseColor("#FF00677F")
        val actionBgIn = if (dark) Color.parseColor("#FF26333A") else Color.parseColor("#FFEBF2F6")
        val actionTextIn = if (dark) Color.parseColor("#FFDEE3E6") else Color.parseColor("#FF171C1E")
        val dismissTextCol = if (dark) Color.parseColor("#FFAAB8C0") else Color.parseColor("#FF5C6B73")

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(bgColor)
                setStroke(dp(1), strokeColor)
            }
            elevation = dp(6).toFloat()
        }

        val langChip = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(primaryTextColor)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(primaryPillColor)
            }
        }

        val btnOut = TextView(this).apply {
            text = "⬆️"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(actionBgOut)
            }
        }

        val btnIn = TextView(this).apply {
            text = "⬇️"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setTextColor(actionTextIn)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(actionBgIn)
            }
        }

        val btnClose = TextView(this).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(dismissTextCol)
            setPadding(dp(9), dp(6), dp(9), dp(6))
        }

        container.addView(langChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        container.addView(View(this), LinearLayout.LayoutParams(dp(5), dp(1)))
        container.addView(btnOut, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        container.addView(View(this), LinearLayout.LayoutParams(dp(5), dp(1)))
        container.addView(btnIn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        container.addView(View(this), LinearLayout.LayoutParams(dp(2), dp(1)))
        container.addView(btnClose, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val prefs = AndroidAppContext.prefs(this)
        val metrics = resources.displayMetrics
        val defaultX = (metrics.widthPixels - dp(200)).coerceAtLeast(dp(8))
        val defaultY = (metrics.heightPixels * 0.44f).toInt()

        val savedX = prefs.getInt("floating_bar_x", defaultX)
            .coerceIn(0, (metrics.widthPixels - dp(140)).coerceAtLeast(0))
        val savedY = prefs.getInt("floating_bar_y", defaultY)
            .coerceIn(dp(36), (metrics.heightPixels - dp(90)).coerceAtLeast(dp(36)))

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        attachDragOrClickListener(langChip) {
            onCycleTargetLanguage()
        }
        attachDragOrClickListener(btnOut) {
            onTranslateOutgoingClicked()
        }
        attachDragOrClickListener(btnIn) {
            onTranslateIncomingClicked()
        }
        attachDragOrClickListener(btnClose) {
            onDismissBarForCurrentChat()
        }

        try {
            wm.addView(container, params)
            barView = container
            barParams = params
            langChipView = langChip
            btnOutView = btnOut
            btnInView = btnIn
            btnCloseView = btnClose
        } catch (_: Throwable) {
        }
    }

    private fun onDismissBarForCurrentChat() {
        val snap = captureChatSnapshot(currentForegroundPkg)
        dismissedConversationKey = snap.conversationKey
        removeResultPopup()

        val settings = PlatformBridge.loadSettings()
        if (settings.manualSessionActive) {
            manualSessionVisitedChat = false
            val updated = settings.copy(manualSessionActive = false)
            PlatformBridge.saveSettings(updated)
            TranslatorTileService.requestSyncTile(this)
        }
        applyBarVisibility(shouldShow = false, settings = PlatformBridge.loadSettings())
    }

    private fun attachDragOrClickListener(targetView: View, onClickAction: () -> Unit) {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startParamX = 0
        var startParamY = 0
        var downRawX = 0f
        var downRawY = 0f
        var dragging = false

        targetView.setOnTouchListener { _, event ->
            val p = barParams ?: return@setOnTouchListener false
            val root = barView ?: return@setOnTouchListener false
            val wm = windowManager ?: return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startParamX = p.x
                    startParamY = p.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val metrics = resources.displayMetrics
                        val maxW = (metrics.widthPixels - root.width).coerceAtLeast(0)
                        val maxH = (metrics.heightPixels - root.height - dp(24)).coerceAtLeast(0)
                        p.x = (startParamX + dx).coerceIn(0, maxW)
                        p.y = (startParamY + dy).coerceIn(dp(24), maxH)
                        try {
                            wm.updateViewLayout(root, p)
                        } catch (_: Throwable) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        AndroidAppContext.prefs(this).edit()
                            .putInt("floating_bar_x", p.x)
                            .putInt("floating_bar_y", p.y)
                            .apply()
                    } else {
                        onClickAction()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun refreshBarLabels(settings: AppSettings) {
        val lang = settings.activeLanguage
        langChipView?.text = if (isBusyTranslating) {
            "⏳ ${lang.shortLabel}"
        } else {
            "${lang.flag} ${lang.shortLabel}"
        }
    }

    private fun removeBarOverlay() {
        val view = barView ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: Throwable) {
        }
        barView = null
        barParams = null
        langChipView = null
        btnOutView = null
        btnInView = null
        btnCloseView = null
    }

    private fun onCycleTargetLanguage() {
        if (isBusyTranslating) return
        val current = PlatformBridge.loadSettings()
        val nextCode = current.nextFavoriteLanguageCode()
        val updated = current.copy(targetLangCode = nextCode)
        PlatformBridge.saveSettings(updated)
        refreshBarLabels(updated)
        TranslatorTileService.requestSyncTile(this)
        val lang = updated.activeLanguage
        Toast.makeText(this, "Cílový jazyk: ${lang.flag} ${lang.czechName}", Toast.LENGTH_SHORT).show()
    }

    private fun onTranslateOutgoingClicked() {
        if (isBusyTranslating) return
        val settings = PlatformBridge.loadSettings()
        if (settings.apiKey.isBlank()) {
            Toast.makeText(this, "Nejprve v Překladači PM ulož svůj Gemini API klíč.", Toast.LENGTH_LONG).show()
            return
        }

        val editNode = findMessageComposeNode()
        if (editNode == null) {
            Toast.makeText(this, "Klepni nejprve do řádku pro psaní zprávy.", Toast.LENGTH_SHORT).show()
            return
        }

        val isHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && editNode.isShowingHintText
        val sourceText = if (isHint) "" else editNode.text?.toString()?.trim().orEmpty()
        if (sourceText.isEmpty()) {
            Toast.makeText(this, "Napiš nejprve zprávu česky do řádku chatu.", Toast.LENGTH_SHORT).show()
            return
        }

        isBusyTranslating = true
        refreshBarLabels(settings)

        serviceScope.launch {
            val outcome = GeminiTranslator.translateOutgoing(sourceText, settings)
            isBusyTranslating = false
            refreshBarLabels(PlatformBridge.loadSettings())

            when (outcome) {
                is TranslationOutcome.Success -> {
                    val freshNode = findMessageComposeNode() ?: editNode
                    val replaced = replaceTextInNode(freshNode, outcome.translatedText)
                    if (settings.autoCopyOutgoing || !replaced) {
                        PlatformBridge.copyToClipboard("Překlad PM", outcome.translatedText)
                    }
                    if (!replaced) {
                        showIncomingPopupCard(
                            headerTitle = "${settings.activeLanguage.flag} Přeložená zpráva (zkopírováno)",
                            bodyText = outcome.translatedText
                        )
                    }
                }
                is TranslationOutcome.Error -> {
                    Toast.makeText(this@ChatTranslatorService, outcome.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun onTranslateIncomingClicked() {
        if (isBusyTranslating) return
        val settings = PlatformBridge.loadSettings()
        if (settings.apiKey.isBlank()) {
            Toast.makeText(this, "Nejprve v Překladači PM ulož svůj Gemini API klíč.", Toast.LENGTH_LONG).show()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val recentTapped = if (now - lastTappedAtMs <= 6500L) lastTappedMessageText else null
        val extracted = recentTapped ?: extractRecentIncomingMessages()

        if (extracted.isBlank()) {
            Toast.makeText(this, "Na obrazovce jsem nenašla žádnou příchozí zprávu.", Toast.LENGTH_SHORT).show()
            return
        }

        isBusyTranslating = true
        refreshBarLabels(settings)

        serviceScope.launch {
            val outcome = GeminiTranslator.translateIncomingToCzech(extracted, settings)
            isBusyTranslating = false
            lastTappedMessageText = null

            when (outcome) {
                is TranslationOutcome.Success -> {
                    var currentSettings = PlatformBridge.loadSettings()
                    val detectedCode = outcome.detectedLangCode
                    if (currentSettings.autoSwitchReplyLang && !detectedCode.isNullOrBlank()) {
                        currentSettings = currentSettings.copy(targetLangCode = detectedCode)
                        PlatformBridge.saveSettings(currentSettings)
                        TranslatorTileService.requestSyncTile(this@ChatTranslatorService)
                    }
                    refreshBarLabels(currentSettings)

                    val fromTitle = if (!detectedCode.isNullOrBlank()) {
                        val dl = SupportedLanguages.resolve(detectedCode)
                        "${dl.flag} ${dl.czechName} -> 🇨🇿 Čeština"
                    } else {
                        "🇨🇿 Překlad do češtiny (${outcome.usedModelId})"
                    }

                    showIncomingPopupCard(
                        headerTitle = fromTitle,
                        bodyText = outcome.translatedText
                    )
                }
                is TranslationOutcome.Error -> {
                    refreshBarLabels(PlatformBridge.loadSettings())
                    Toast.makeText(this@ChatTranslatorService, outcome.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun getApplicationRoots(): List<AccessibilityNodeInfo> {
        val roots = ArrayList<AccessibilityNodeInfo>()
        try {
            val winList = windows
            if (!winList.isNullOrEmpty()) {
                for (w in winList) {
                    if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val r = w.root
                        if (r != null && r.packageName?.toString() != packageName) {
                            roots.add(r)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        if (roots.isEmpty()) {
            val active = rootInActiveWindow
            if (active != null && active.packageName?.toString() != packageName) {
                roots.add(active)
            }
        }
        return roots
    }

    private fun findMessageComposeNode(): AccessibilityNodeInfo? {
        val candidates = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
        for (root in getApplicationRoots()) {
            collectEditableNodes(root, candidates)
        }
        if (candidates.isEmpty()) return null

        val focused = candidates.firstOrNull { it.first.isFocused }
        if (focused != null) return focused.first

        val withUserText = candidates.filter { (node, _) ->
            val hint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText
            !hint && !node.text.isNullOrBlank()
        }
        if (withUserText.isNotEmpty()) {
            return withUserText.maxByOrNull { it.second.bottom }?.first
        }

        return candidates.maxByOrNull { it.second.bottom }?.first
    }

    private fun collectEditableNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<Pair<AccessibilityNodeInfo, Rect>>
    ) {
        if (node == null || !node.isVisibleToUser) return
        val cls = node.className?.toString().orEmpty()
        if (node.isEditable || cls.contains("EditText", ignoreCase = true)) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > dp(40) && rect.height() > dp(16)) {
                out.add(node to rect)
            }
        }
        val count = node.childCount
        for (i in 0 until count) {
            collectEditableNodes(node.getChild(i), out)
        }
    }

    private fun replaceTextInNode(node: AccessibilityNodeInfo, newText: String): Boolean {
        val setArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs)) {
            return true
        }

        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            cm.setPrimaryClip(ClipData.newPlainText("Překlad PM", newText))
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val existingLen = node.text?.length ?: 0
            if (existingLen > 0) {
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, existingLen)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (_: Throwable) {
            false
        }
    }

    private data class ScreenMessageItem(
        val text: String,
        val bounds: Rect,
        val isIncoming: Boolean
    )

    private fun extractRecentIncomingMessages(): String {
        val rawItems = ArrayList<ScreenMessageItem>()
        val topHeaderCutoff = dp(125)
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels

        for (root in getApplicationRoots()) {
            collectMessageTextNodes(root, topHeaderCutoff, screenW, screenH, rawItems)
        }
        if (rawItems.isEmpty()) return ""

        val sorted = rawItems.sortedWith(compareBy<ScreenMessageItem> { it.bounds.top }.thenBy { it.bounds.left })
        val incomingOnly = sorted.filter { it.isIncoming }
        val chosenSource = if (incomingOnly.isNotEmpty()) incomingOnly else sorted

        val distinctMessages = ArrayList<String>()
        for (item in chosenSource) {
            if (distinctMessages.none { it.equals(item.text, ignoreCase = true) }) {
                distinctMessages.add(item.text)
            }
        }

        val recent = distinctMessages.takeLast(3)
        return if (recent.size == 1) {
            recent.first()
        } else {
            recent.joinToString("\n") { "• $it" }
        }
    }

    private fun collectMessageTextNodes(
        node: AccessibilityNodeInfo?,
        topCutoffPx: Int,
        screenWidthPx: Int,
        screenHeightPx: Int,
        out: MutableList<ScreenMessageItem>
    ) {
        if (node == null || !node.isVisibleToUser) return
        val cls = node.className?.toString().orEmpty()
        if (node.isEditable || cls.contains("EditText", ignoreCase = true) || cls.contains("Button", ignoreCase = true)) {
            return
        }

        val rawText = extractNodeCleanText(node)
        if (rawText.isNotEmpty()) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val inChatBody = rect.top >= topCutoffPx && rect.bottom <= (screenHeightPx - dp(36))
            if (inChatBody && rect.width() >= dp(28) && !looksLikeTimestampOrStatus(rawText)) {
                out.add(
                    ScreenMessageItem(
                        text = rawText,
                        bounds = rect,
                        isIncoming = isIncomingLeftAligned(rect, screenWidthPx)
                    )
                )
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            collectMessageTextNodes(node.getChild(i), topCutoffPx, screenWidthPx, screenHeightPx, out)
        }
    }

    private fun extractNodeCleanText(node: AccessibilityNodeInfo): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText) {
            return ""
        }
        return node.text?.toString()?.trim().orEmpty()
    }

    private fun looksLikeTimestampOrStatus(text: String): Boolean {
        val clean = text.trim()
        if (clean.length < 2) return true
        val timeRegex = Regex("^\\d{1,2}:\\d{2}(\\s*(AM|PM|dop\\.|odp\\.))?(\\s*[✓✔]+)?$", RegexOption.IGNORE_CASE)
        if (timeRegex.matches(clean)) return true

        val lower = clean.lowercase()
        val ignoredLabels = setOf(
            "dnes", "včera", "today", "yesterday", "online", "píše...", "typing...",
            "doručeno", "přečteno", "odesláno", "nepřečtené zprávy", "unread messages",
            "zpráva", "message", "textová zpráva", "rcs zpráva", "mms"
        )
        return lower in ignoredLabels
    }

    private fun showIncomingPopupCard(headerTitle: String, bodyText: String) {
        removeResultPopup()
        if (!Settings.canDrawOverlays(this)) return
        val wm = windowManager ?: return
        val dark = isDarkMode()

        val cardBg = if (dark) Color.parseColor("#F5161F24") else Color.parseColor("#FAFFFFFF")
        val borderCol = if (dark) Color.parseColor("#6663D3FF") else Color.parseColor("#4400677F")
        val titleCol = if (dark) Color.parseColor("#FF63D3FF") else Color.parseColor("#FF00677F")
        val bodyCol = if (dark) Color.parseColor("#FFECF2F5") else Color.parseColor("#FF171C1E")
        val btnBg = if (dark) Color.parseColor("#FF24323A") else Color.parseColor("#FFE8F1F5")

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(cardBg)
                setStroke(dp(1), borderCol)
            }
            elevation = dp(10).toFloat()
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleTv = TextView(this).apply {
            text = headerTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(titleCol)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val closeIconTv = TextView(this).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(bodyCol)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(6), dp(4))
            setOnClickListener { removeResultPopup() }
        }

        headerRow.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(closeIconTv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val bodyTv = TextView(this).apply {
            text = bodyText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(bodyCol)
            setLineSpacing(dp(2).toFloat(), 1.05f)
            setPadding(0, dp(8), 0, dp(10))
        }

        val scrollView = ScrollView(this).apply {
            addView(bodyTv)
        }

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        val copyBtn = TextView(this).apply {
            text = "📋 Kopírovat"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(titleCol)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(btnBg)
            }
            setOnClickListener {
                PlatformBridge.copyToClipboard("Překlad PM", bodyText)
                Toast.makeText(this@ChatTranslatorService, "Překlad zkopírován do schránky.", Toast.LENGTH_SHORT).show()
                removeResultPopup()
            }
        }

        val closeBtn = TextView(this).apply {
            text = "Zavřít"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(bodyCol)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(btnBg)
            }
            setOnClickListener { removeResultPopup() }
        }

        actionsRow.addView(copyBtn)
        actionsRow.addView(View(this), LinearLayout.LayoutParams(dp(8), dp(1)))
        actionsRow.addView(closeBtn)

        val maxScrollH = (resources.displayMetrics.heightPixels * 0.34f).toInt()
        card.addView(headerRow)
        card.addView(scrollView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            if (bodyText.length > 320) {
                height = maxScrollH
            }
        })
        card.addView(actionsRow)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val cardWidth = (resources.displayMetrics.widthPixels - dp(28)).coerceAtLeast(dp(260))
        val params = WindowManager.LayoutParams(
            cardWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(76)
        }

        try {
            wm.addView(card, params)
            popupView = card
        } catch (_: Throwable) {
        }
    }

    private fun removeResultPopup() {
        val view = popupView ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: Throwable) {
        }
        popupView = null
    }
}

private object OfflineForeignDetector {

    private val czechSlovakUniqueChars = setOf('ě', 'ř', 'ů', 'ď', 'ť', 'ň', 'ľ', 'ĺ')

    private val commonCzechWords = setOf(
        "ahoj", "cau", "čau", "dobry", "dobrý", "dekuji", "děkuji", "diky", "díky",
        "prosim", "prosím", "jsem", "jsme", "jste", "budu", "bude", "jedu", "prijedu",
        "přijedu", "cekam", "čekám", "pred", "před", "domem", "nadrazi", "nádraží",
        "letiste", "letiště", "kolik", "dnes", "zitra", "zítra", "vcera", "včera",
        "muzu", "můžu", "muzeme", "můžeme", "potrebuji", "potřebuji", "roudnice",
        "praha", "korun", "platba", "hotove", "hotově", "kartou", "jasne", "jasně",
        "urcite", "určitě", "bohuzel", "bohužel", "nevadi", "nevadí", "poradku",
        "pořádku", "nashledanou", "chvili", "chvíli", "dobrou", "hezky", "hezký",
        "vecer", "večer", "rano", "ráno", "tady", "kdyz", "když", "nebo", "protoze",
        "protože", "takze", "takže", "dobře", "dobre", "super", "zatim", "zatím"
    )

    private val neutralShortTokens = setOf(
        "ok", "okay", "ano", "ne", "jo", "jj", "nn", "aha", "hm", "hmm", "dik",
        "taxi", "sms", "mms", "rcs", "pin", "kod", "kód"
    )

    fun detectForeignLanguage(
        context: Context,
        headerTexts: List<String>,
        incomingMessages: List<String>
    ): String? {
        // 1. Kontrola mezinárodní předvolby v hlavičce chatu (+49, +44, +48, +380 apod., kromě +420 a +421)
        for (header in headerTexts) {
            val prefixLang = PhonePrefixDetector.detectForeignLangFromText(header)
            if (prefixLang != null) {
                return prefixLang
            }
            if (header.contains("+420") || header.contains("+421")) {
                // České/slovenské číslo v hlavičce -> pokračujeme jen pokud by zprávy samotné byly cizojazyčné
                break
            }
        }

        if (incomingMessages.isEmpty()) return null

        // 2. Kontrola posledních příchozích zpráv (od nejnovější)
        for (msg in incomingMessages.asReversed()) {
            val scriptLang = detectNonLatinScript(msg)
            if (scriptLang != null) return scriptLang

            if (looksCzechOrNeutral(msg)) {
                continue
            }

            val classified = classifyLatinMessageOffline(context, msg)
            if (classified != null) {
                return classified
            }
        }

        return null
    }

    private fun detectNonLatinScript(text: String): String? {
        var cyrillicCount = 0
        var hasUkSpecific = false
        var hasRuSpecific = false
        var arabicCount = 0
        var greekCount = 0
        var hebrewCount = 0
        var cjkCount = 0

        for (ch in text) {
            val lower = ch.lowercaseChar()
            when {
                ch in '\u0400'..'\u04FF' -> {
                    cyrillicCount++
                    if (lower == 'і' || lower == 'ї' || lower == 'є' || lower == 'ґ') hasUkSpecific = true
                    if (lower == 'ы' || lower == 'ъ' || lower == 'э' || lower == 'ё') hasRuSpecific = true
                }
                ch in '\u0600'..'\u06FF' -> arabicCount++
                ch in '\u0370'..'\u03FF' -> greekCount++
                ch in '\u0590'..'\u05FF' -> hebrewCount++
                ch in '\u4E00'..'\u9FFF' || ch in '\u3040'..'\u30FF' || ch in '\uAC00'..'\uD7AF' -> cjkCount++
            }
        }

        return when {
            cyrillicCount >= 2 -> when {
                hasUkSpecific -> "uk"
                hasRuSpecific -> "ru"
                else -> "uk"
            }
            arabicCount >= 2 -> "ar"
            greekCount >= 2 -> "el"
            hebrewCount >= 2 -> "he"
            cjkCount >= 2 -> "zh"
            else -> null
        }
    }

    private fun looksCzechOrNeutral(text: String): Boolean {
        val lower = text.lowercase()
        if (lower.any { it in czechSlovakUniqueChars }) return true

        val words = lower
            .split(Regex("[^\\p{L}]+"))
            .filter { it.isNotEmpty() }

        if (words.isEmpty()) return true
        if (words.all { it in neutralShortTokens }) return true
        if (words.any { it in commonCzechWords }) return true

        val totalLetters = words.sumOf { it.length }
        // Velmi krátké jednoslovné výkřiky v latince nepovažujeme automaticky za cizince
        if (words.size == 1 && totalLetters < 9) return true
        if (totalLetters < 7) return true

        return false
    }

    private fun classifyLatinMessageOffline(context: Context, text: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val tcm = context.getSystemService(TextClassificationManager::class.java) ?: return null
            val classifier = tcm.textClassifier
            val request = TextLanguage.Request.Builder(text).build()
            val response = classifier.detectLanguage(request)
            if (response.localeHypothesisCount <= 0) return null

            val topLocale: ULocale = response.getLocale(0)
            val confidence = response.getConfidenceScore(topLocale)
            val lang = topLocale.language.lowercase().substringBefore('-').substringBefore('_')

            if (lang.isBlank() || lang == "und" || lang == "cs" || lang == "cz" || lang == "sk") {
                null
            } else if (confidence >= 0.72f) {
                lang
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }
}
