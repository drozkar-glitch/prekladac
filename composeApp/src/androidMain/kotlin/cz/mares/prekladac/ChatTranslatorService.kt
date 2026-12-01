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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
                inst.updateBarFromSettings()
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

    private var popupView: View? = null

    private var currentForegroundPkg: String = ""
    private var isBusyTranslating: Boolean = false

    private var lastTappedMessageText: String? = null
    private var lastTappedAtMs: Long = 0L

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
        updateBarFromSettings()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            if (barView != null) {
                removeBarOverlay()
                updateBarFromSettings()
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
            if (resolvedAppPkg != currentForegroundPkg) {
                currentForegroundPkg = resolvedAppPkg
                if (!shouldDisplayForPackage(currentForegroundPkg, PlatformBridge.loadSettings())) {
                    removeResultPopup()
                }
                updateBarFromSettings()
            }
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
        removeResultPopup()
        removeBarOverlay()
        serviceScope.cancel()
        super.onDestroy()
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

    private fun shouldDisplayForPackage(pkg: String, settings: AppSettings): Boolean {
        if (!settings.floatingBarEnabled) return false
        if (pkg.isEmpty() || pkg == packageName || isLauncherPackage(pkg)) return false
        if (settings.showInAllApps) return true
        return pkg in settings.enabledPackages
    }

    private fun updateBarFromSettings() {
        if (!Settings.canDrawOverlays(this)) {
            removeBarOverlay()
            return
        }
        val settings = PlatformBridge.loadSettings()
        if (currentForegroundPkg.isEmpty()) {
            val detected = resolveActiveApplicationPackage("")
            if (detected.isNotEmpty()) {
                currentForegroundPkg = detected
            }
        }

        if (shouldDisplayForPackage(currentForegroundPkg, settings)) {
            ensureBarOverlayCreated()
            refreshBarLabels(settings)
            barView?.visibility = View.VISIBLE
        } else {
            barView?.visibility = View.GONE
        }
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
        val actionBgOut = if (dark) Color.parseColor("#FF00677F") else Color.parseColor("#FF00677F")
        val actionBgIn = if (dark) Color.parseColor("#FF26333A") else Color.parseColor("#FFEBF2F6")
        val actionTextIn = if (dark) Color.parseColor("#FFDEE3E6") else Color.parseColor("#FF171C1E")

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

        val spacer1 = View(this)
        val spacer2 = View(this)
        container.addView(langChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        container.addView(spacer1, LinearLayout.LayoutParams(dp(5), dp(1)))
        container.addView(btnOut, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        container.addView(spacer2, LinearLayout.LayoutParams(dp(5), dp(1)))
        container.addView(btnIn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val prefs = AndroidAppContext.prefs(this)
        val metrics = resources.displayMetrics
        val defaultX = (metrics.widthPixels - dp(172)).coerceAtLeast(dp(8))
        val defaultY = (metrics.heightPixels * 0.44f).toInt()

        val savedX = prefs.getInt("floating_bar_x", defaultX)
            .coerceIn(0, (metrics.widthPixels - dp(120)).coerceAtLeast(0))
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

        try {
            wm.addView(container, params)
            barView = container
            barParams = params
            langChipView = langChip
            btnOutView = btnOut
            btnInView = btnIn
        } catch (_: Throwable) {
        }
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
    }

    private fun onCycleTargetLanguage() {
        if (isBusyTranslating) return
        val current = PlatformBridge.loadSettings()
        val nextCode = current.nextFavoriteLanguageCode()
        val updated = current.copy(targetLangCode = nextCode)
        PlatformBridge.saveSettings(updated)
        refreshBarLabels(updated)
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
            refreshBarLabels(PlatformBridge.loadSettings())
            lastTappedMessageText = null

            when (outcome) {
                is TranslationOutcome.Success -> {
                    showIncomingPopupCard(
                        headerTitle = "🇨🇿 Překlad do češtiny (${outcome.usedModelId})",
                        bodyText = outcome.translatedText
                    )
                }
                is TranslationOutcome.Error -> {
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
        val bounds: Rect
    )

    private fun extractRecentIncomingMessages(): String {
        val rawItems = ArrayList<ScreenMessageItem>()
        val topHeaderCutoff = dp(96)
        val screenHeight = resources.displayMetrics.heightPixels

        for (root in getApplicationRoots()) {
            collectMessageTextNodes(root, topHeaderCutoff, screenHeight, rawItems)
        }
        if (rawItems.isEmpty()) return ""

        val sorted = rawItems.sortedWith(compareBy<ScreenMessageItem> { it.bounds.top }.thenBy { it.bounds.left })
        val distinctMessages = ArrayList<String>()
        for (item in sorted) {
            if (distinctMessages.none { it.equals(item.text, ignoreCase = true) }) {
                distinctMessages.add(item.text)
            }
        }

        val recent = distinctMessages.takeLast(4)
        return if (recent.size == 1) {
            recent.first()
        } else {
            recent.joinToString("\n") { "• $it" }
        }
    }

    private fun collectMessageTextNodes(
        node: AccessibilityNodeInfo?,
        topCutoffPx: Int,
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
                out.add(ScreenMessageItem(rawText, rect))
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            collectMessageTextNodes(node.getChild(i), topCutoffPx, screenHeightPx, out)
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
            "zpráva", "message", "textová zpráva", "rcs zpráva"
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
            // Pokud je text velmi dlouhý, omezíme výšku karty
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
