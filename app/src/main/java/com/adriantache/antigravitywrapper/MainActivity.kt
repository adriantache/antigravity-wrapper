package com.adriantache.antigravitywrapper

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognizerIntent
import android.util.Base64
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.adriantache.antigravitywrapper.bridge.AntigravityWebBridge
import com.adriantache.antigravitywrapper.bridge.AttachedFilePayload
import com.adriantache.antigravitywrapper.bridge.BridgeConfig
import com.adriantache.antigravitywrapper.bridge.ComposerBridgeProtocol
import com.adriantache.antigravitywrapper.bridge.ComposerState
import com.adriantache.antigravitywrapper.bridge.ModelOption
import com.adriantache.antigravitywrapper.bridge.PermissionOption
import com.adriantache.antigravitywrapper.bridge.SlashCommandOption
import com.adriantache.antigravitywrapper.bridge.UsageSection
import com.adriantache.antigravitywrapper.data.PreferencesManager
import com.adriantache.antigravitywrapper.ui.components.AntigravityWebView
import com.adriantache.antigravitywrapper.ui.components.ConnectionErrorOverlay
import com.adriantache.antigravitywrapper.ui.components.FloatingControlPill
import com.adriantache.antigravitywrapper.ui.components.FloatingControlsMenuPill
import com.adriantache.antigravitywrapper.ui.components.ModelPickerBottomSheet
import com.adriantache.antigravitywrapper.ui.components.NativeComposerBar
import com.adriantache.antigravitywrapper.ui.components.PermissionsPickerBottomSheet
import com.adriantache.antigravitywrapper.ui.components.SettingsDialog
import com.adriantache.antigravitywrapper.ui.components.SlashCommandsOverlayCard
import com.adriantache.antigravitywrapper.ui.components.UsageOverlayCard
import com.adriantache.antigravitywrapper.ui.components.dispatchEscapeEvent
import com.adriantache.antigravitywrapper.ui.components.isDirectionalKeyCode
import com.adriantache.antigravitywrapper.ui.components.normalizeDirectionalKeyEventSource
import com.adriantache.antigravitywrapper.ui.theme.AntigravityWrapperTheme
import com.adriantache.antigravitywrapper.util.DownloadHelper
import com.adriantache.antigravitywrapper.util.DownloadOutcome
import com.adriantache.antigravitywrapper.util.KeepScreenOnController
import com.adriantache.antigravitywrapper.util.NotificationHelper
import com.adriantache.antigravitywrapper.util.UrlPolicy
import com.adriantache.antigravitywrapper.util.VoiceDictationController
import com.adriantache.antigravitywrapper.util.VoiceInputHelper
import com.adriantache.antigravitywrapper.util.VoiceStartResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private lateinit var preferencesManager: PreferencesManager
    private val keepScreenOnHandler = Handler(Looper.getMainLooper())
    private var keepScreenOnTimeoutRunnable: Runnable? = null
    private val keepScreenOnController = KeepScreenOnController(
        applyFlag = { keepOn ->
            if (keepOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        },
        scheduleTimeout = { delayMs, onTimeout ->
            val runnable = Runnable {
                keepScreenOnTimeoutRunnable = null
                onTimeout()
            }
            keepScreenOnTimeoutRunnable = runnable
            keepScreenOnHandler.postDelayed(runnable, delayMs)
        },
        cancelScheduledTimeout = {
            keepScreenOnTimeoutRunnable?.let { keepScreenOnHandler.removeCallbacks(it) }
            keepScreenOnTimeoutRunnable = null
        }
    )
    val incomingUrl = mutableStateOf<String?>(null)
    @Volatile
    var isNativeInputFocused: Boolean = false

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (isNativeInputFocused && isDirectionalKeyCode(event.keyCode)) {
            normalizeDirectionalKeyEventSource(event)
            super.dispatchKeyEvent(event)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferencesManager = PreferencesManager(this)
        keepScreenOnController.setEnabled(preferencesManager.isKeepScreenOn)

        handleIncomingIntent(intent)
        NotificationHelper.createNotificationChannel(this)
        requestNotificationPermissionIfNecessary()

        // Enable edge-to-edge with matching #101010 dark theme bars
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#101010")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#101010"))
        )

        // Ensure system status and navigation bars are always visible
        WindowCompat.getInsetsController(window, window.decorView).apply {
            show(WindowInsetsCompat.Type.systemBars())
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        // Respect system cutouts by default
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        }

        setContent {
            AntigravityWrapperTheme {
                AntigravityApp(
                    activity = this,
                    preferencesManager = preferencesManager
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val extracted = NotificationHelper.extractUrlFromIntent(intent)
        if (!extracted.isNullOrBlank()) {
            incomingUrl.value = extracted
            try {
                intent?.data = null
                intent?.replaceExtras(null)
            } catch (_: Exception) {
                // Ignore if intent is immutable
            }
        }
    }

    private fun requestNotificationPermissionIfNecessary() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        keepScreenOnController.onResume()
    }

    override fun onPause() {
        keepScreenOnController.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        keepScreenOnController.onDestroy()
        super.onDestroy()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        keepScreenOnController.onUserInteraction()
    }

    fun onUserActivity() {
        keepScreenOnController.onUserInteraction()
    }

    fun applyKeepScreenOn(enable: Boolean) {
        keepScreenOnController.setEnabled(enable)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AntigravityApp(
    activity: MainActivity,
    preferencesManager: PreferencesManager
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val isTablet = configuration.screenWidthDp >= 600
    val hasHardwareKeyboard = configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    val latestHasHardwareKeyboard by rememberUpdatedState(hasHardwareKeyboard)
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val pendingIncomingUrl by activity.incomingUrl
    var currentUrl by remember {
        mutableStateOf(activity.incomingUrl.value ?: preferencesManager.serverUrl)
    }
    val latestConfiguredUrl by rememberUpdatedState(currentUrl)

    var isDesktopMode by remember { mutableStateOf(preferencesManager.isDesktopMode) }
    var isKeepScreenOn by remember { mutableStateOf(preferencesManager.isKeepScreenOn) }
    var isPullToRefreshEnabled by remember { mutableStateOf(preferencesManager.isPullToRefreshEnabled) }
    var isNativeComposerEnabled by remember { mutableStateOf(preferencesManager.isNativeComposerEnabled) }
    var isShowVoiceButtonEnabled by remember { mutableStateOf(preferencesManager.isShowVoiceButtonEnabled) }
    val latestIsNativeComposerEnabled by rememberUpdatedState(isNativeComposerEnabled)

    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var pageProgress by remember { mutableIntStateOf(0) }
    var isPageLoading by remember { mutableStateOf(true) }
    var webViewRootCanScrollUp by remember { mutableStateOf(false) }
    var innerSpaCanScrollUp by remember { mutableStateOf(false) }

    // Connection error state
    var hasConnectionError by remember { mutableStateOf(false) }
    var connectionErrorMessage by remember { mutableStateOf("") }
    var failingUrl by remember { mutableStateOf("") }

    // Native composer & bridge state (per-conversation drafts)
    var composerState by remember { mutableStateOf(ComposerState()) }
    val draftsByConversation = remember {
        mutableStateMapOf<String, String>().apply {
            putAll(preferencesManager.loadDrafts())
        }
    }
    var activeConversationKey by rememberSaveable { mutableStateOf("") }
    var draftFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    var pendingReloadReset by remember { mutableStateOf(false) }
    var awaitingWebToNativeSnapshot by remember { mutableStateOf(false) }
    var editedInWebMode by remember { mutableStateOf(false) }
    var inFlightSentText by remember { mutableStateOf<String?>(null) }
    var inFlightSendKey by remember { mutableStateOf("") }
    var attachedFileNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var isAttachingFiles by remember { mutableStateOf(false) }
    var isSendingMessage by remember { mutableStateOf(false) }
    var isVoiceListening by remember { mutableStateOf(false) }
    var lastSendWasHardwareKeyboard by remember { mutableStateOf(false) }
    var isComposerFocused by remember { mutableStateOf(false) }
    var pendingNativeFocus by remember { mutableStateOf(false) }
    val composerFocusRequester = remember { FocusRequester() }
    var composerHeightPx by remember { mutableIntStateOf(0) }
    var containerWidthPx by remember { mutableIntStateOf(0) }

    // Model & permissions bottom sheet state
    var showModelSheet by remember { mutableStateOf(false) }
    var isLoadingModels by remember { mutableStateOf(false) }
    var availableModels by remember { mutableStateOf<List<ModelOption>>(emptyList()) }
    var hasViewUsageOption by remember { mutableStateOf(false) }
    var modelSubParentName by remember { mutableStateOf<String?>(null) }
    var modelSubParentFullText by remember { mutableStateOf<String?>(null) }
    var modelSubOptions by remember { mutableStateOf<List<ModelOption>>(emptyList()) }

    var showPermissionsSheet by remember { mutableStateOf(false) }
    var isLoadingPermissions by remember { mutableStateOf(false) }
    var availablePermissions by remember { mutableStateOf<List<PermissionOption>>(emptyList()) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    // Floating Usage card & composer controls menu state (stays above composer without changing focus/keyboard state)
    var showUsageCard by remember { mutableStateOf(false) }
    var showControlsMenu by remember { mutableStateOf(false) }
    var isLoadingUsage by remember { mutableStateOf(false) }
    var blockWebViewFocusForUsage by remember { mutableStateOf(false) }
    var suppressNativeFocusUntilMs by remember { mutableLongStateOf(0L) }
    var usageSections by remember { mutableStateOf<List<UsageSection>>(emptyList()) }
    var showAllUsageSections by remember { mutableStateOf(false) }

    // Slash commands & skills autocomplete state (per-conversation cache)
    val slashCommandsByConversation = remember { mutableStateMapOf<String, List<SlashCommandOption>>() }
    val slashLoadedConversations = remember { mutableStateMapOf<String, Boolean>() }
    var isLoadingSlashCommands by remember { mutableStateOf(false) }
    var blockWebViewFocusForSlash by remember { mutableStateOf(false) }
    var slashPopupDismissedForStart by remember { mutableIntStateOf(-1) }
    var slashSelectedIndex by remember { mutableIntStateOf(0) }

    fun applyWebViewFocusBlock(wv: WebView?, block: Boolean) {
        if (wv == null) return
        if (block) {
            if (!wv.hasFocus()) {
                wv.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                wv.isFocusable = false
                wv.isFocusableInTouchMode = false
            }
        } else {
            wv.isFocusable = true
            wv.isFocusableInTouchMode = true
            wv.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
    }

    fun updateDraftFieldValue(updated: TextFieldValue) {
        draftFieldValue = updated
        val candidateKey = activeConversationKey.ifBlank { composerState.conversationKey }
        if (candidateKey.isNotBlank() && !ComposerBridgeProtocol.isTransientConversationKey(candidateKey)) {
            activeConversationKey = candidateKey
            if (updated.text.isNotEmpty()) {
                draftsByConversation[candidateKey] = updated.text
            } else {
                draftsByConversation.remove(candidateKey)
            }
        }
    }

    fun setProgrammaticDraft(updated: String, cursor: Int = updated.length) {
        val clamped = cursor.coerceIn(0, updated.length)
        updateDraftFieldValue(TextFieldValue(text = updated, selection = TextRange(clamped)))
    }

    fun flushActiveDraftNow() {
        val key = activeConversationKey.ifBlank { composerState.conversationKey }
        if (key.isNotBlank() && !ComposerBridgeProtocol.isTransientConversationKey(key)) {
            val text = draftFieldValue.text
            if (text.isNotEmpty()) {
                draftsByConversation[key] = text
            } else {
                draftsByConversation.remove(key)
            }
            preferencesManager.saveDraft(key, text)
        }
    }

    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                flushActiveDraftNow()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
        }
    }

    val handleDownloadOutcome: (DownloadOutcome) -> Unit = { outcome ->
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            when (outcome) {
                is DownloadOutcome.SavedToDownloads -> {
                    val result = snackbarHostState.showSnackbar(
                        message = "Saved ${outcome.saved.fileName} to Downloads",
                        actionLabel = "Open",
                        duration = SnackbarDuration.Long
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        DownloadHelper.openDownloadedFile(
                            context = context,
                            uri = outcome.saved.uri,
                            mimeType = outcome.saved.mimeType
                        )
                    }
                }
                is DownloadOutcome.EnqueuedInManager -> {
                    snackbarHostState.showSnackbar(
                        message = "Downloading ${outcome.fileName}...",
                        duration = SnackbarDuration.Short
                    )
                }
                is DownloadOutcome.Failed -> {
                    snackbarHostState.showSnackbar(
                        message = outcome.message.ifBlank { "Download failed" },
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }
    }

    // Bidirectional WebMessage bridge to the Antigravity iframe
    val webBridge = remember(context) {
        AntigravityWebBridge(
            context = context.applicationContext,
            configuredServerUrlProvider = { latestConfiguredUrl },
            onComposerStateChanged = { state ->
                if (state.hasComposer && state.conversationKey.isNotBlank()) {
                    val transition = ComposerBridgeProtocol.resolveConversationDraftTransition(
                        activeKey = activeConversationKey,
                        currentDraftText = draftFieldValue.text,
                        incomingState = state,
                        pendingReloadReset = pendingReloadReset,
                        existingDrafts = draftsByConversation
                    )
                    if (transition.clearPendingReloadReset) {
                        pendingReloadReset = false
                    }
                    if (transition.keysToPersist.isNotEmpty()) {
                        transition.keysToPersist.forEach { (k, v) ->
                            if (v.isNotEmpty()) {
                                draftsByConversation[k] = v
                            } else {
                                draftsByConversation.remove(k)
                            }
                        }
                        preferencesManager.saveDraftsBatch(transition.keysToPersist)
                    }
                    activeConversationKey = transition.nextActiveKey
                    if (transition.nextDraftText != draftFieldValue.text) {
                        setProgrammaticDraft(transition.nextDraftText)
                    } else if (transition.didSwitchConversation && draftFieldValue.text.isNotEmpty()) {
                        setProgrammaticDraft(transition.nextDraftText)
                    }
                    if (transition.didSwitchConversation) {
                        attachedFileNames = emptyList()
                        showUsageCard = false
                        showControlsMenu = false
                        slashPopupDismissedForStart = -1
                        slashSelectedIndex = 0
                    }
                }
                composerState = state
            },
            onModelsLoaded = { models, hasViewUsage ->
                availableModels = models
                hasViewUsageOption = hasViewUsage
                modelSubParentName = null
                modelSubParentFullText = null
                modelSubOptions = emptyList()
                isLoadingModels = false
            },
            onModelSubOptionsLoaded = { parentName, parentFullText, options ->
                modelSubParentName = parentName
                modelSubParentFullText = parentFullText
                modelSubOptions = options
                isLoadingModels = false
            },
            onModelSelectDone = {
                isLoadingModels = false
                modelSubParentName = null
                modelSubParentFullText = null
                modelSubOptions = emptyList()
                showModelSheet = false
            },
            onPermissionsLoaded = { options ->
                availablePermissions = options
                isLoadingPermissions = false
            },
            onUsageLoaded = { sections ->
                usageSections = sections
                isLoadingUsage = false
                if (!blockWebViewFocusForUsage) {
                    suppressNativeFocusUntilMs = System.currentTimeMillis() + 600L
                }
                blockWebViewFocusForUsage = false
                applyWebViewFocusBlock(webViewInstance, blockWebViewFocusForSlash)
            },
            onScrollStateChanged = { canScroll ->
                innerSpaCanScrollUp = canScroll
            },
            onSendResult = { ok, error ->
                isSendingMessage = false
                val sentSnapshot = inFlightSentText
                val sentKey = inFlightSendKey
                inFlightSentText = null
                inFlightSendKey = ""
                if (ok) {
                    if (sentKey.isNotBlank() && activeConversationKey.isNotBlank() && sentKey != activeConversationKey) {
                        draftsByConversation.remove(sentKey)
                        preferencesManager.saveDraft(sentKey, "")
                    } else {
                        val remaining = ComposerBridgeProtocol.computeRemainingDraftAfterSend(
                            currentDraft = draftFieldValue.text,
                            sentDraft = sentSnapshot
                        )
                        setProgrammaticDraft(remaining)
                        if (activeConversationKey.isNotBlank() &&
                            !ComposerBridgeProtocol.isTransientConversationKey(activeConversationKey)
                        ) {
                            if (remaining.isNotEmpty()) {
                                draftsByConversation[activeConversationKey] = remaining
                            } else {
                                draftsByConversation.remove(activeConversationKey)
                            }
                            preferencesManager.saveDraft(activeConversationKey, remaining)
                        }
                    }
                    attachedFileNames = emptyList()
                    // Dismiss on-screen soft keyboard after sending, but keep focus for hardware keyboards
                    if (!lastSendWasHardwareKeyboard && !latestHasHardwareKeyboard) {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
                    lastSendWasHardwareKeyboard = false
                } else {
                    lastSendWasHardwareKeyboard = false
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(
                            message = error?.ifBlank { null }
                                ?: "Couldn't send message — your draft was kept",
                            duration = SnackbarDuration.Short
                        )
                    }
                }
            },
            onAttachResult = { ok, names, error ->
                isAttachingFiles = false
                if (ok && names.isNotEmpty()) {
                    attachedFileNames = attachedFileNames + names
                } else if (!ok) {
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(
                            message = error?.ifBlank { null } ?: "Couldn't attach file",
                            duration = SnackbarDuration.Short
                        )
                    }
                }
            },
            onRequestNativeFocus = {
                if (shouldAcceptNativeFocusRequest(isLoadingUsage || isLoadingSlashCommands, System.currentTimeMillis(), suppressNativeFocusUntilMs)) {
                    pendingNativeFocus = true
                }
            },
            onDownloadOutcome = handleDownloadOutcome,
            onWebDraftChanged = { text, convKey, isSnapshot, hasEditor ->
                val currentIsNative = latestIsNativeComposerEnabled
                val acceptInNative = currentIsNative && isSnapshot && awaitingWebToNativeSnapshot
                if (acceptInNative) {
                    awaitingWebToNativeSnapshot = false
                }
                if (hasEditor && (!currentIsNative || acceptInNative)) {
                    if (!currentIsNative && !isSnapshot) {
                        editedInWebMode = true
                        activity.onUserActivity()
                    }
                    // Never allow an unedited empty hidden web editor to swallow a non-empty native draft
                    val shouldApply = !currentIsNative || text.isNotEmpty() || editedInWebMode
                    if (shouldApply) {
                        if (currentIsNative) {
                            editedInWebMode = false
                        }
                        val resolvedKey = convKey.takeIf { !ComposerBridgeProtocol.isTransientConversationKey(it) }
                            ?: activeConversationKey.ifBlank { composerState.conversationKey }
                        if (convKey.isNotBlank() &&
                            !ComposerBridgeProtocol.isTransientConversationKey(convKey) &&
                            activeConversationKey.isNotBlank() &&
                            convKey != activeConversationKey
                        ) {
                            if (text.isNotEmpty()) {
                                draftsByConversation[convKey] = text
                            } else {
                                draftsByConversation.remove(convKey)
                            }
                            preferencesManager.saveDraft(convKey, text)
                        } else {
                            if (resolvedKey.isNotBlank() &&
                                !ComposerBridgeProtocol.isTransientConversationKey(resolvedKey)
                            ) {
                                activeConversationKey = resolvedKey
                            }
                            if (text != draftFieldValue.text) {
                                setProgrammaticDraft(text)
                            }
                            if (resolvedKey.isNotBlank() &&
                                !ComposerBridgeProtocol.isTransientConversationKey(resolvedKey)
                            ) {
                                if (text.isNotEmpty()) {
                                    draftsByConversation[resolvedKey] = text
                                } else {
                                    draftsByConversation.remove(resolvedKey)
                                }
                                preferencesManager.saveDraft(resolvedKey, text)
                            }
                        }
                    }
                }
            },
            onSlashCommandsLoaded = { convKey, items, _ ->
                val key = convKey.ifBlank {
                    activeConversationKey.ifBlank { composerState.conversationKey }.ifBlank { "default" }
                }
                slashCommandsByConversation[key] = items
                slashLoadedConversations[key] = true
                isLoadingSlashCommands = false
                if (!blockWebViewFocusForSlash) {
                    suppressNativeFocusUntilMs = System.currentTimeMillis() + 600L
                }
                blockWebViewFocusForSlash = false
                applyWebViewFocusBlock(webViewInstance, blockWebViewFocusForUsage)
            },
            onFrameReady = { _ ->
                flushActiveDraftNow()
                pendingReloadReset = true
            }
        )
    }

    // Native file picker launcher (avoids WebView's transient user-activation block on hidden file inputs)
    val nativeFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        isAttachingFiles = true
        coroutineScope.launch {
            val (payloads, skippedLarge) = withContext(Dispatchers.IO) {
                readSelectedFiles(context, uris)
            }
            if (skippedLarge > 0) {
                snackbarHostState.showSnackbar(
                    message = "Skipped $skippedLarge file(s) over 25 MB limit",
                    duration = SnackbarDuration.Short
                )
            }
            if (payloads.isEmpty()) {
                isAttachingFiles = false
                return@launch
            }
            val posted = webBridge.attachFiles(payloads)
            if (!posted) {
                isAttachingFiles = false
                snackbarHostState.showSnackbar("Session not ready to attach files")
            }
        }
    }

    fun showMicrophonePermissionSnackbar(message: String) {
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Settings",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                try {
                    val settingsIntent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                    context.startActivity(settingsIntent)
                } catch (_: Exception) {
                    // Ignore if settings activity cannot be opened
                }
            }
        }
    }

    val latestUpdateDraftText by rememberUpdatedState<(String) -> Unit> { updated ->
        setProgrammaticDraft(updated)
    }
    val latestShowVoiceError by rememberUpdatedState<(String, Boolean) -> Unit> { message, isPermissionError ->
        if (isPermissionError) {
            showMicrophonePermissionSnackbar(message)
        } else {
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = message,
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    val voiceDictationController = remember(context) {
        VoiceDictationController(
            context = context.applicationContext,
            onListeningChanged = { listening -> isVoiceListening = listening },
            onTranscriptUpdate = { updated -> latestUpdateDraftText(updated) },
            onError = { message, isPermissionError -> latestShowVoiceError(message, isPermissionError) }
        )
    }

    DisposableEffect(voiceDictationController) {
        onDispose {
            voiceDictationController.cancel()
        }
    }

    val nativeVoiceIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotEmpty()) {
                setProgrammaticDraft(VoiceInputHelper.mergeVoiceTranscript(draftFieldValue.text, spoken))
            }
        }
    }

    fun startNativeVoiceDictation() {
        when (voiceDictationController.start(draftFieldValue.text)) {
            VoiceStartResult.STARTED -> Unit
            VoiceStartResult.FALLBACK_TO_INTENT -> {
                try {
                    val intent = VoiceInputHelper.createRecognitionIntent(
                        packageName = context.packageName,
                        prompt = "Speak your message"
                    )
                    nativeVoiceIntentLauncher.launch(intent)
                } catch (_: ActivityNotFoundException) {
                    latestShowVoiceError("Voice recognition is not available on this device", false)
                } catch (_: Exception) {
                    latestShowVoiceError("Could not start voice input", false)
                }
            }
        }
    }

    val voicePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startNativeVoiceDictation()
        } else {
            showMicrophonePermissionSnackbar("Microphone permission is required for voice input")
        }
    }

    var settledHasComposer by remember { mutableStateOf(false) }
    LaunchedEffect(
        composerState.hasComposer,
        isComposerFocused,
        isPageLoading,
        isNativeComposerEnabled,
        hasConnectionError
    ) {
        if (composerState.hasComposer) {
            settledHasComposer = true
        } else if (!isNativeComposerEnabled || hasConnectionError || isPageLoading || !isComposerFocused) {
            settledHasComposer = false
        } else {
            // Brief grace period while focused so a 1-frame web layout reflow cannot
            // unmount BasicTextField and tear down the IME InputConnection mid-word.
            delay(250L)
            if (!composerState.hasComposer) {
                settledHasComposer = false
            }
        }
    }

    val showNativeComposer = isNativeComposerEnabled &&
        (composerState.hasComposer || settledHasComposer) &&
        !hasConnectionError
    val composerHeightDp = with(density) { composerHeightPx.toDp() }
    val isSplitLayout = showNativeComposer &&
        isTablet &&
        (composerState.composerLeftFraction >= 0.06f || composerState.composerRightFraction <= 0.94f)
    val composerSpacerPx = if (isSplitLayout) {
        composerHeightDp.value.roundToInt().coerceAtLeast(0)
    } else {
        0
    }

    fun switchNativeComposerMode(enabled: Boolean, showSwitchToWebHint: Boolean = false) {
        flushActiveDraftNow()
        isNativeComposerEnabled = enabled
        preferencesManager.isNativeComposerEnabled = enabled
        webBridge.updateConfig(
            BridgeConfig(
                nativeComposerEnabled = enabled,
                showVoiceButton = isShowVoiceButtonEnabled,
                isTablet = isTablet,
                isDesktopMode = isDesktopMode,
                enhancedWebComposer = true,
                composerSpacerPx = if (enabled) composerSpacerPx else 0
            )
        )
        if (!enabled) {
            awaitingWebToNativeSnapshot = false
            editedInWebMode = false
            voiceDictationController.cancel()
            showUsageCard = false
            showControlsMenu = false
            isLoadingSlashCommands = false
            blockWebViewFocusForSlash = false
            applyWebViewFocusBlock(webViewInstance, blockWebViewFocusForUsage)
            webBridge.setDraft(draftFieldValue.text, focus = true)
            if (showSwitchToWebHint) {
                coroutineScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        message = "Switched to web input (use ⋮ to switch back)",
                        duration = SnackbarDuration.Short
                    )
                }
            }
        } else {
            awaitingWebToNativeSnapshot = true
            webBridge.requestDraft()
        }
    }

    // Push live config updates into the iframe whenever toggles, screen width, or split-view spacer change
    LaunchedEffect(isNativeComposerEnabled, isShowVoiceButtonEnabled, isTablet, isDesktopMode, composerSpacerPx) {
        webBridge.updateConfig(
            BridgeConfig(
                nativeComposerEnabled = isNativeComposerEnabled,
                showVoiceButton = isShowVoiceButtonEnabled,
                isTablet = isTablet,
                isDesktopMode = isDesktopMode,
                enhancedWebComposer = true,
                composerSpacerPx = composerSpacerPx
            )
        )
    }

    // Debounce persisting the active conversation's draft to SharedPreferences
    LaunchedEffect(activeConversationKey, draftFieldValue.text) {
        if (activeConversationKey.isNotBlank() &&
            !ComposerBridgeProtocol.isTransientConversationKey(activeConversationKey)
        ) {
            delay(400L)
            preferencesManager.saveDraft(activeConversationKey, draftFieldValue.text)
        }
    }

    // Sync initial draft when entering a conversation in Web input mode
    LaunchedEffect(activeConversationKey, isNativeComposerEnabled, composerState.hasComposer) {
        if (!isNativeComposerEnabled &&
            composerState.hasComposer &&
            activeConversationKey.isNotBlank() &&
            !ComposerBridgeProtocol.isTransientConversationKey(activeConversationKey)
        ) {
            val saved = draftsByConversation[activeConversationKey].orEmpty()
            if (saved.isNotEmpty()) {
                webBridge.setDraft(saved, focus = false)
            } else {
                webBridge.requestDraft()
            }
        }
    }

    // Hand off focus to native TextField when web UI auto-focuses its hidden editor (e.g. "+ New Conversation")
    LaunchedEffect(pendingNativeFocus, showNativeComposer) {
        if (pendingNativeFocus && showNativeComposer) {
            delay(50L)
            try {
                composerFocusRequester.requestFocus()
                keyboardController?.show()
            } catch (_: Exception) {
                // FocusRequester not yet attached
            }
            pendingNativeFocus = false
        }
    }

    // Guard against stuck sending spinner if iframe navigates mid-send
    LaunchedEffect(isSendingMessage) {
        if (isSendingMessage) {
            delay(4500L)
            if (isSendingMessage) {
                isSendingMessage = false
                inFlightSentText = null
                inFlightSendKey = ""
                snackbarHostState.showSnackbar(
                    message = "Send timed out — your draft was kept",
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    // Guard against stuck model/usage loading spinners
    LaunchedEffect(isLoadingModels) {
        if (isLoadingModels) {
            delay(3000L)
            if (isLoadingModels) {
                isLoadingModels = false
            }
        }
    }

    LaunchedEffect(showNativeComposer) {
        if (!showNativeComposer) {
            isComposerFocused = false
            activity.isNativeInputFocused = false
            showControlsMenu = false
            voiceDictationController.cancel()
        }
    }

    LaunchedEffect(isComposerFocused, showNativeComposer, showModelSheet, showPermissionsSheet, showSettingsDialog) {
        activity.isNativeInputFocused = isComposerFocused &&
            showNativeComposer &&
            !showModelSheet &&
            !showPermissionsSheet &&
            !showSettingsDialog
    }

    LaunchedEffect(activeConversationKey) {
        if (isVoiceListening) {
            voiceDictationController.cancel()
        }
    }

    LaunchedEffect(isLoadingUsage) {
        if (isLoadingUsage) {
            delay(4500L)
            if (isLoadingUsage) {
                isLoadingUsage = false
                blockWebViewFocusForUsage = false
            }
        }
    }

    fun startUsageFetch(preserveComposerFocus: Boolean) {
        val shouldBlock = shouldBlockWebViewFocusDuringUsage(
            isLoadingUsage = true,
            isComposerFocused = preserveComposerFocus
        )
        isLoadingUsage = true
        blockWebViewFocusForUsage = shouldBlock
        if (shouldBlock) {
            applyWebViewFocusBlock(webViewInstance, true)
        } else {
            suppressNativeFocusUntilMs = System.currentTimeMillis() + 5000L
        }
        if (!webBridge.requestUsage()) {
            isLoadingUsage = false
            blockWebViewFocusForUsage = false
            applyWebViewFocusBlock(webViewInstance, blockWebViewFocusForSlash)
        }
    }

    fun startSlashCommandsFetch(preserveComposerFocus: Boolean, query: String = "") {
        val shouldBlock = shouldBlockWebViewFocusDuringUsage(
            isLoadingUsage = true,
            isComposerFocused = preserveComposerFocus
        )
        isLoadingSlashCommands = true
        blockWebViewFocusForSlash = shouldBlock
        if (shouldBlock) {
            applyWebViewFocusBlock(webViewInstance, true)
        } else {
            suppressNativeFocusUntilMs = System.currentTimeMillis() + 3000L
        }
        if (!webBridge.requestSlashCommands(query)) {
            isLoadingSlashCommands = false
            blockWebViewFocusForSlash = false
            applyWebViewFocusBlock(webViewInstance, blockWebViewFocusForUsage)
        }
    }

    val activeSlashMatch = if (showNativeComposer) {
        ComposerBridgeProtocol.findActiveSlashQuery(
            text = draftFieldValue.text,
            cursorIndex = draftFieldValue.selection.end,
            hasSelection = !draftFieldValue.selection.collapsed
        )
    } else {
        null
    }
    val slashConvKey = activeConversationKey.ifBlank { composerState.conversationKey }.ifBlank { "default" }
    val cachedSlashCommands = slashCommandsByConversation[slashConvKey].orEmpty()
    val hasFetchedSlashForConv = slashLoadedConversations[slashConvKey] == true
    val filteredSlashCommands = remember(cachedSlashCommands, activeSlashMatch?.query) {
        ComposerBridgeProtocol.filterSlashCommands(
            commands = cachedSlashCommands,
            query = activeSlashMatch?.query.orEmpty()
        )
    }

    LaunchedEffect(activeSlashMatch?.startIndex) {
        if (activeSlashMatch == null || activeSlashMatch.startIndex != slashPopupDismissedForStart) {
            slashPopupDismissedForStart = -1
        }
    }

    LaunchedEffect(filteredSlashCommands) {
        slashSelectedIndex = if (filteredSlashCommands.isEmpty()) {
            0
        } else {
            slashSelectedIndex.coerceIn(0, filteredSlashCommands.lastIndex)
        }
    }

    LaunchedEffect(showNativeComposer, activeSlashMatch != null, slashConvKey, hasFetchedSlashForConv) {
        if (showNativeComposer &&
            activeSlashMatch != null &&
            !hasFetchedSlashForConv &&
            !isLoadingSlashCommands
        ) {
            startSlashCommandsFetch(preserveComposerFocus = isComposerFocused)
        }
    }

    LaunchedEffect(isLoadingSlashCommands) {
        if (isLoadingSlashCommands) {
            delay(2500L)
            if (isLoadingSlashCommands) {
                isLoadingSlashCommands = false
                blockWebViewFocusForSlash = false
                applyWebViewFocusBlock(webViewInstance, blockWebViewFocusForUsage)
            }
        }
    }

    val showSlashOverlay = showNativeComposer &&
        activeSlashMatch != null &&
        slashPopupDismissedForStart != activeSlashMatch.startIndex &&
        (isLoadingSlashCommands ||
            filteredSlashCommands.isNotEmpty() ||
            (hasFetchedSlashForConv && cachedSlashCommands.isEmpty()))

    LaunchedEffect(showSlashOverlay) {
        if (showSlashOverlay) {
            showUsageCard = false
            showControlsMenu = false
        }
    }

    fun selectSlashCommandOption(option: SlashCommandOption) {
        val match = activeSlashMatch ?: return
        val (updatedText, newCursor) = ComposerBridgeProtocol.applySlashCommandSelection(
            text = draftFieldValue.text,
            match = match,
            command = option.command
        )
        setProgrammaticDraft(updatedText, newCursor)
        slashPopupDismissedForStart = -1
        slashSelectedIndex = 0
    }

    // Only block WebView focusability while scraping Usage/Slash commands if the native composer currently owns focus.
    // Calling isFocusable = false while WebView itself holds focus triggers View.clearFocus() ->
    // rootViewRequestFocus(), which would unexpectedly focus BasicTextField and open the keyboard.
    val shouldBlockWebViewFocus = blockWebViewFocusForUsage || blockWebViewFocusForSlash
    DisposableEffect(shouldBlockWebViewFocus, webViewInstance) {
        applyWebViewFocusBlock(webViewInstance, shouldBlockWebViewFocus)
        onDispose {
            applyWebViewFocusBlock(webViewInstance, false)
        }
    }

    // Guard against stuck attaching spinner
    LaunchedEffect(isAttachingFiles) {
        if (isAttachingFiles) {
            delay(10_000L)
            if (isAttachingFiles) {
                isAttachingFiles = false
                snackbarHostState.showSnackbar(
                    message = "File attachment timed out",
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    LaunchedEffect(pendingIncomingUrl) {
        pendingIncomingUrl?.let { url ->
            flushActiveDraftNow()
            pendingReloadReset = true
            hasConnectionError = false
            currentUrl = url
            webViewInstance?.loadUrl(url)
            activity.incomingUrl.value = null
        }
    }

    // Double-back & stuck-history trackers
    var lastBackPressTime by remember { mutableLongStateOf(0L) }
    var lastGoBackIndex by remember { mutableIntStateOf(-1) }
    var lastGoBackUrl by remember { mutableStateOf("") }
    var lastGoBackTime by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isKeepScreenOn) {
        activity.applyKeepScreenOn(isKeepScreenOn)
    }

    // Network connectivity listener to automatically reconnect when network returns
    DisposableEffect(context) {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (hasConnectionError) {
                    coroutineScope.launch {
                        delay(500)
                        hasConnectionError = false
                        webViewInstance?.reload()
                    }
                }
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivityManager.registerNetworkCallback(request, networkCallback)

        onDispose {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
                // Ignore unregister exceptions
            }
        }
    }

    fun handleRootBack() {
        if (preferencesManager.isDoubleBackExitEnabled) {
            val currentTime = System.currentTimeMillis()
            if (currentTime - lastBackPressTime < 2000L) {
                activity.finish()
            } else {
                lastBackPressTime = currentTime
                // Send Escape into both the cross-origin iframe and outer frame
                webBridge.dispatchEscape()
                webViewInstance?.dispatchEscapeEvent()
                coroutineScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        message = "Press back again to exit",
                        duration = SnackbarDuration.Short
                    )
                }
            }
        } else {
            activity.finish()
        }
    }

    // Back gesture interception
    BackHandler(enabled = true) {
        if (showSlashOverlay) {
            slashPopupDismissedForStart = activeSlashMatch.startIndex
            return@BackHandler
        }
        if (showControlsMenu) {
            showControlsMenu = false
            return@BackHandler
        }
        if (showUsageCard) {
            showUsageCard = false
            isLoadingUsage = false
            blockWebViewFocusForUsage = false
            return@BackHandler
        }
        if (showModelSheet) {
            if (modelSubOptions.isNotEmpty()) {
                modelSubParentName = null
                modelSubParentFullText = null
                modelSubOptions = emptyList()
            } else {
                showModelSheet = false
            }
            return@BackHandler
        }
        if (showPermissionsSheet) {
            showPermissionsSheet = false
            return@BackHandler
        }
        if (showSettingsDialog) {
            showSettingsDialog = false
            return@BackHandler
        }

        // First ask the Antigravity SPA frame to handle in-app back navigation
        // (dismiss open web overlays, close an open sidebar, or click the mobile conversation Back button to return to the list).
        webBridge.navigateBack { handled, onConversationList ->
            if (handled) {
                lastGoBackIndex = -1
                lastGoBackUrl = ""
                focusManager.clearFocus()
                return@navigateBack
            }

            // Already on the root full-screen conversation list:
            // avoid bouncing into stale WebView history or Google auth redirects.
            if (onConversationList) {
                handleRootBack()
                return@navigateBack
            }

            val wv = webViewInstance
            if (wv != null && wv.canGoBack()) {
                val history = wv.copyBackForwardList()
                val idx = history.currentIndex
                val currUrl = if (idx >= 0) history.getItemAtIndex(idx)?.url.orEmpty() else ""
                val prevUrl = if (idx > 0) history.getItemAtIndex(idx - 1)?.url.orEmpty() else ""
                val now = System.currentTimeMillis()
                val isStuckHistoryTrap = idx == lastGoBackIndex &&
                    currUrl == lastGoBackUrl &&
                    (now - lastGoBackTime) < 2000L

                if (idx > 0 && UrlPolicy.shouldAllowBackNavigation(currUrl, prevUrl) && !isStuckHistoryTrap) {
                    lastGoBackIndex = idx
                    lastGoBackUrl = currUrl
                    lastGoBackTime = now
                    wv.goBack()
                    return@navigateBack
                }
            }

            handleRootBack()
        }
    }

    // Compute IME insets separately so WebView snaps ONCE to target IME height (eliminating
    // 60-120Hz Chromium reflow jank) while the lightweight Compose composer animates smoothly.
    val systemBarBottomPx = WindowInsets.systemBars.getBottom(density)
    val imeTargetOverlapDp = with(density) {
        (WindowInsets.imeAnimationTarget.getBottom(density) - systemBarBottomPx)
            .coerceAtLeast(0)
            .toDp()
    }
    val imeCurrentOverlapDp = with(density) {
        (WindowInsets.ime.getBottom(density) - systemBarBottomPx)
            .coerceAtLeast(0)
            .toDp()
    }
    val isImeVisible = WindowInsets.isImeVisible
    val canScrollUp = webViewRootCanScrollUp || innerSpaCanScrollUp

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color(0xFF101010),
        contentColor = Color.White,
        // Exclude animated IME from Scaffold so WebView isn't resized every animation frame
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(
                    bottom = (if (showNativeComposer) composerHeightDp else 0.dp) + imeCurrentOverlapDp
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF101010))
                .padding(innerPadding)
                .onGloballyPositioned { coords ->
                    containerWidthPx = coords.size.width
                }
        ) {
            val pullRefreshState = rememberPullToRefreshState()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        // In tablet split-view, the chat column itself reserves composerSpacerPx so
                        // the left conversations sidebar stays full-height and interactive.
                        bottom = (if (showNativeComposer && !isSplitLayout) composerHeightDp else 0.dp) +
                            imeTargetOverlapDp
                    )
                    .pullToRefresh(
                        isRefreshing = isRefreshing,
                        state = pullRefreshState,
                        enabled = isPullToRefreshEnabled && !canScrollUp && !isImeVisible,
                        onRefresh = {
                            isRefreshing = true
                            hasConnectionError = false
                            webViewInstance?.reload()
                        }
                    )
            ) {
                AntigravityWebView(
                    modifier = Modifier.fillMaxSize(),
                    url = currentUrl,
                    isDesktopMode = isDesktopMode,
                    bridge = webBridge,
                    onWebViewCreated = { webView ->
                        webViewInstance = webView
                    },
                    onPageStarted = {
                        flushActiveDraftNow()
                        pendingReloadReset = true
                        isPageLoading = true
                        hasConnectionError = false
                        attachedFileNames = emptyList()
                        isAttachingFiles = false
                        lastGoBackIndex = -1
                        lastGoBackUrl = ""
                        slashCommandsByConversation.clear()
                        slashLoadedConversations.clear()
                        isLoadingSlashCommands = false
                        blockWebViewFocusForSlash = false
                    },
                    onPageFinished = {
                        isPageLoading = false
                        isRefreshing = false
                    },
                    onProgressChanged = { progress ->
                        pageProgress = progress
                        if (progress >= 100) {
                            isPageLoading = false
                            isRefreshing = false
                        }
                    },
                    onConnectionError = { _, description, errorUrl ->
                        hasConnectionError = true
                        connectionErrorMessage = description
                        failingUrl = errorUrl
                        isRefreshing = false
                        isPageLoading = false
                    },
                    onScrollChanged = { canScroll ->
                        webViewRootCanScrollUp = canScroll
                    },
                    onDownloadOutcome = handleDownloadOutcome,
                    onPermissionDenied = { message ->
                        showMicrophonePermissionSnackbar(message)
                    }
                )

                if (isPullToRefreshEnabled) {
                    PullToRefreshDefaults.Indicator(
                        state = pullRefreshState,
                        isRefreshing = isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }

            // Native Jetpack Compose Composer Bar (slides smoothly with keyboard at full refresh rate)
            if (showNativeComposer) {
                val containerWidthDp = with(density) { containerWidthPx.toDp() }
                val splitPlacement = if (isSplitLayout && containerWidthPx > 0) {
                    val rawStartDp = containerWidthDp * composerState.composerLeftFraction
                    val rawEndDp = containerWidthDp * composerState.composerRightFraction
                    val minBarWidthDp = 320.dp.coerceAtMost(containerWidthDp)
                    val barWidthDp = (rawEndDp - rawStartDp)
                        .coerceAtLeast(minBarWidthDp)
                        .coerceAtMost(containerWidthDp)
                    val barStartDp = rawStartDp.coerceIn(
                        0.dp,
                        (containerWidthDp - barWidthDp).coerceAtLeast(0.dp)
                    )
                    barStartDp to barWidthDp
                } else {
                    null
                }

                val composerModifier = if (splitPlacement != null) {
                    Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = splitPlacement.first)
                        .width(splitPlacement.second)
                        .padding(bottom = imeCurrentOverlapDp)
                } else {
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = imeCurrentOverlapDp)
                }

                // Floating Slash Commands & Skills card directly above the input bar (preserves focus & keyboard)
                if (showSlashOverlay) {
                    val slashModifier = if (splitPlacement != null) {
                        Modifier
                            .align(Alignment.BottomStart)
                            .offset(x = splitPlacement.first)
                            .width(splitPlacement.second)
                            .padding(bottom = composerHeightDp + imeCurrentOverlapDp + 4.dp)
                    } else {
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(bottom = composerHeightDp + imeCurrentOverlapDp + 4.dp)
                    }

                    SlashCommandsOverlayCard(
                        modifier = slashModifier,
                        commands = filteredSlashCommands,
                        selectedIndex = slashSelectedIndex,
                        isLoading = isLoadingSlashCommands,
                        query = activeSlashMatch.query,
                        onSelect = ::selectSlashCommandOption,
                        onRefresh = {
                            startSlashCommandsFetch(
                                preserveComposerFocus = isComposerFocused,
                                query = ""
                            )
                        },
                        onSwitchToWebInput = {
                            switchNativeComposerMode(enabled = false, showSwitchToWebHint = true)
                        },
                        onDismiss = {
                            slashPopupDismissedForStart = activeSlashMatch.startIndex
                        }
                    )
                }

                // Floating Usage card directly above the input bar (preserves focus & keyboard)
                if (showUsageCard) {
                    val usageModifier = if (splitPlacement != null) {
                        Modifier
                            .align(Alignment.BottomStart)
                            .offset(x = splitPlacement.first)
                            .width(splitPlacement.second)
                            .padding(bottom = composerHeightDp + imeCurrentOverlapDp + 4.dp)
                    } else {
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(bottom = composerHeightDp + imeCurrentOverlapDp + 4.dp)
                    }

                    UsageOverlayCard(
                        modifier = usageModifier,
                        sections = usageSections,
                        currentModel = composerState.currentModel,
                        isLoading = isLoadingUsage,
                        showAllSections = showAllUsageSections,
                        onToggleShowAll = { showAllUsageSections = !showAllUsageSections },
                        onRefresh = {
                            startUsageFetch(preserveComposerFocus = isComposerFocused)
                        },
                        onOpenWebUsage = {
                            showUsageCard = false
                            webBridge.openUsage()
                        },
                        onDismiss = {
                            showUsageCard = false
                            isLoadingUsage = false
                            blockWebViewFocusForUsage = false
                        }
                    )
                }

                // Floating quick-controls menu directly above the composer's controls button
                val controlsMenuBoxModifier = if (splitPlacement != null) {
                    Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = splitPlacement.first)
                        .width(splitPlacement.second)
                        .padding(
                            end = 10.dp,
                            bottom = composerHeightDp + imeCurrentOverlapDp + 4.dp
                        )
                } else {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = 10.dp,
                            bottom = composerHeightDp + imeCurrentOverlapDp + 4.dp
                        )
                }

                Box(
                    modifier = controlsMenuBoxModifier,
                    contentAlignment = Alignment.BottomEnd
                ) {
                    AnimatedVisibility(
                        visible = showControlsMenu,
                        enter = fadeIn() + scaleIn(transformOrigin = TransformOrigin(1f, 1f)),
                        exit = fadeOut() + scaleOut(transformOrigin = TransformOrigin(1f, 1f))
                    ) {
                        FloatingControlsMenuPill(
                            onSwitchToWebComposer = {
                                switchNativeComposerMode(enabled = false, showSwitchToWebHint = true)
                            },
                            onRefresh = {
                                hasConnectionError = false
                                webViewInstance?.reload()
                            },
                            onOpenSettings = {
                                showSettingsDialog = true
                            },
                            onDismiss = {
                                showControlsMenu = false
                            }
                        )
                    }
                }

                NativeComposerBar(
                    modifier = composerModifier.onGloballyPositioned { coords ->
                        composerHeightPx = coords.size.height
                    },
                    value = draftFieldValue,
                    onValueChange = { updated ->
                        activity.onUserActivity()
                        updateDraftFieldValue(updated)
                    },
                    composerState = composerState,
                    attachedFileNames = attachedFileNames,
                    isAttaching = isAttachingFiles,
                    isSending = isSendingMessage,
                    showVoiceButton = isShowVoiceButtonEnabled,
                    isVoiceListening = isVoiceListening,
                    isFloatingOverlay = isSplitLayout,
                    isUsageOpen = showUsageCard,
                    isControlsMenuOpen = showControlsMenu,
                    isSlashMenuOpen = showSlashOverlay && filteredSlashCommands.isNotEmpty(),
                    focusRequester = composerFocusRequester,
                    onFocusChanged = { focused ->
                        isComposerFocused = focused
                        activity.isNativeInputFocused = focused &&
                            !showModelSheet &&
                            !showPermissionsSheet &&
                            !showSettingsDialog
                    },
                    onSlashMenuMoveSelection = { delta ->
                        if (filteredSlashCommands.isNotEmpty()) {
                            val count = filteredSlashCommands.size
                            slashSelectedIndex = ((slashSelectedIndex + delta) % count + count) % count
                        }
                    },
                    onSlashMenuConfirmSelection = {
                        val chosen = filteredSlashCommands.getOrNull(slashSelectedIndex)
                        if (chosen != null) {
                            selectSlashCommandOption(chosen)
                            true
                        } else {
                            false
                        }
                    },
                    onSlashMenuDismiss = {
                        activeSlashMatch?.let { slashPopupDismissedForStart = it.startIndex }
                    },
                    onSend = { fromHardwareKeyboard ->
                        if (isVoiceListening) {
                            voiceDictationController.cancel()
                        }
                        val currentDraft = draftFieldValue.text
                        val hasContent = currentDraft.trim().isNotEmpty() || attachedFileNames.isNotEmpty()
                        if (hasContent && !isSendingMessage) {
                            showUsageCard = false
                            showControlsMenu = false
                            lastSendWasHardwareKeyboard = fromHardwareKeyboard
                            inFlightSentText = currentDraft
                            inFlightSendKey = activeConversationKey.ifBlank { composerState.conversationKey }
                            isSendingMessage = true
                            val posted = webBridge.sendMessage(currentDraft)
                            if (!posted) {
                                isSendingMessage = false
                                inFlightSentText = null
                                inFlightSendKey = ""
                                lastSendWasHardwareKeyboard = false
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Session not ready yet")
                                }
                            }
                        }
                    },
                    onStop = {
                        webBridge.stopGeneration()
                    },
                    onOpenModelPicker = {
                        showUsageCard = false
                        showControlsMenu = false
                        showModelSheet = true
                        isLoadingModels = true
                        if (!webBridge.requestModels()) {
                            isLoadingModels = false
                        }
                    },
                    onOpenUsage = {
                        showControlsMenu = false
                        if (showUsageCard) {
                            showUsageCard = false
                            isLoadingUsage = false
                            blockWebViewFocusForUsage = false
                        } else {
                            showUsageCard = true
                            showAllUsageSections = false
                            startUsageFetch(preserveComposerFocus = isComposerFocused)
                        }
                    },
                    onOpenPermissionsPicker = {
                        showControlsMenu = false
                        showPermissionsSheet = true
                        isLoadingPermissions = true
                        if (!webBridge.requestPermissions()) {
                            isLoadingPermissions = false
                        }
                    },
                    onAttachClick = {
                        try {
                            nativeFilePickerLauncher.launch(arrayOf("*/*"))
                        } catch (_: Exception) {
                            webBridge.triggerAttach()
                        }
                    },
                    onClearAttachments = {
                        attachedFileNames = emptyList()
                        webBridge.clearAttachments()
                    },
                    onVoiceClick = {
                        if (isVoiceListening) {
                            voiceDictationController.stop()
                        } else {
                            val hasAudioPermission = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasAudioPermission) {
                                startNativeVoiceDictation()
                            } else {
                                voicePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    onToggleControlsMenu = {
                        if (showControlsMenu) {
                            showControlsMenu = false
                        } else {
                            showUsageCard = false
                            isLoadingUsage = false
                            blockWebViewFocusForUsage = false
                            showControlsMenu = true
                        }
                    }
                )
            }

            // Top progress bar during page load
            AnimatedVisibility(
                visible = isPageLoading && pageProgress < 100,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                LinearProgressIndicator(
                    progress = { pageProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Connection Error Reconnect Overlay
            if (hasConnectionError) {
                ConnectionErrorOverlay(
                    failingUrl = failingUrl.ifBlank { currentUrl },
                    errorMessage = connectionErrorMessage,
                    onRetry = {
                        hasConnectionError = false
                        webViewInstance?.reload()
                    },
                    onOpenSettings = {
                        showSettingsDialog = true
                    },
                    onResetDefault = {
                        hasConnectionError = false
                        val defaultUrl = PreferencesManager.DEFAULT_URL
                        currentUrl = defaultUrl
                        preferencesManager.serverUrl = defaultUrl
                        webViewInstance?.loadUrl(defaultUrl)
                    }
                )
            }

            // Floating quick controls pill (hidden when native composer is active, since its controls
            // button opens the same floating menu directly above the input bar)
            if (shouldShowFloatingControlPill(showNativeComposer)) {
                FloatingControlPill(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 16.dp, top = 16.dp),
                    showComposerToggle = composerState.hasComposer && !hasConnectionError,
                    isNativeComposerEnabled = isNativeComposerEnabled,
                    onToggleNativeComposer = {
                        switchNativeComposerMode(enabled = !isNativeComposerEnabled)
                    },
                    onRefresh = {
                        hasConnectionError = false
                        webViewInstance?.reload()
                    },
                    onOpenSettings = {
                        showSettingsDialog = true
                    }
                )
            }

            // Native Model Picker Bottom Sheet
            if (showModelSheet) {
                ModelPickerBottomSheet(
                    models = availableModels,
                    isLoading = isLoadingModels,
                    hasViewUsage = hasViewUsageOption,
                    subOptionsTitle = modelSubParentName,
                    subOptions = modelSubOptions,
                    onBackFromSubOptions = {
                        modelSubParentName = null
                        modelSubParentFullText = null
                        modelSubOptions = emptyList()
                    },
                    onSelect = { option ->
                        isLoadingModels = true
                        webBridge.selectModel(option)
                    },
                    onSelectSubOption = { subOption ->
                        val pFull = modelSubParentFullText ?: return@ModelPickerBottomSheet
                        val pName = modelSubParentName ?: pFull
                        isLoadingModels = true
                        webBridge.selectModelSubOption(pFull, pName, subOption)
                    },
                    onOpenUsage = {
                        showModelSheet = false
                        isLoadingModels = false
                        modelSubParentName = null
                        modelSubParentFullText = null
                        modelSubOptions = emptyList()
                        showUsageCard = true
                        showAllUsageSections = false
                        startUsageFetch(preserveComposerFocus = false)
                    },
                    onDismiss = {
                        showModelSheet = false
                        isLoadingModels = false
                        modelSubParentName = null
                        modelSubParentFullText = null
                        modelSubOptions = emptyList()
                    }
                )
            }

            // Native Permissions Picker Bottom Sheet
            if (showPermissionsSheet) {
                PermissionsPickerBottomSheet(
                    options = availablePermissions,
                    isLoading = isLoadingPermissions,
                    onSelect = { option ->
                        showPermissionsSheet = false
                        webBridge.selectPermission(option)
                    },
                    onDismiss = { showPermissionsSheet = false }
                )
            }

            // Settings Dialog
            if (showSettingsDialog) {
                SettingsDialog(
                    preferencesManager = preferencesManager,
                    currentUrl = currentUrl,
                    onDismiss = { showSettingsDialog = false },
                    onSaveAndConnect = { newUrl ->
                        showSettingsDialog = false
                        hasConnectionError = false
                        val urlChanged = newUrl != currentUrl
                        val desktopChanged = preferencesManager.isDesktopMode != isDesktopMode
                        currentUrl = newUrl
                        isDesktopMode = preferencesManager.isDesktopMode
                        isKeepScreenOn = preferencesManager.isKeepScreenOn
                        isPullToRefreshEnabled = preferencesManager.isPullToRefreshEnabled
                        val newNativeComposer = preferencesManager.isNativeComposerEnabled
                        if (newNativeComposer != isNativeComposerEnabled) {
                            switchNativeComposerMode(enabled = newNativeComposer)
                        }
                        isShowVoiceButtonEnabled = preferencesManager.isShowVoiceButtonEnabled
                        if (urlChanged) {
                            webViewInstance?.loadUrl(newUrl)
                        } else if (desktopChanged) {
                            webViewInstance?.reload()
                        }
                    },
                    onClearCache = {
                        webViewInstance?.clearCache(true)
                        CookieManager.getInstance().removeAllCookies(null)
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Cache and cookies cleared")
                        }
                    }
                )
            }
        }
    }
}

internal fun shouldShowFloatingControlPill(
    showNativeComposer: Boolean
): Boolean = !showNativeComposer

internal fun shouldBlockWebViewFocusDuringUsage(
    isLoadingUsage: Boolean,
    isComposerFocused: Boolean
): Boolean = isLoadingUsage && isComposerFocused

internal fun shouldAcceptNativeFocusRequest(
    isLoadingUsage: Boolean,
    nowMs: Long,
    suppressUntilMs: Long
): Boolean = !isLoadingUsage && nowMs >= suppressUntilMs

private const val MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024

private fun readSelectedFiles(
    context: Context,
    uris: List<Uri>
): Pair<List<AttachedFilePayload>, Int> {
    val resolver = context.contentResolver
    val payloads = mutableListOf<AttachedFilePayload>()
    var skippedLarge = 0

    for (uri in uris) {
        try {
            var displayName = "attachment"
            var reportedSize = -1L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            reportedSize = cursor.getLong(sizeIdx)
                        }
                    }
                }

            if (reportedSize > MAX_ATTACHMENT_BYTES) {
                skippedLarge++
                continue
            }

            val bytes = resolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_ATTACHMENT_BYTES) {
                        skippedLarge++
                        return@use null
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            } ?: continue

            val mimeType = resolver.getType(uri) ?: "application/octet-stream"
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            payloads.add(
                AttachedFilePayload(
                    name = displayName,
                    mimeType = mimeType,
                    base64Data = encoded
                )
            )
        } catch (_: Exception) {
            // Skip unreadable URI
        }
    }

    return payloads to skippedLarge
}
