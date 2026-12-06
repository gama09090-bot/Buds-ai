package com.example.budsai.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.budsai.BudsAiApplication
import com.example.budsai.core.audio.TtsState
import com.example.budsai.core.bluetooth.BluetoothAudioState
import com.example.budsai.core.bluetooth.EarbudsBluetoothState
import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.ParsedCommand
import com.example.budsai.core.command.PendingDialogState
import com.example.budsai.core.permissions.PermissionSnapshot
import com.example.budsai.core.security.CrashGuard
import com.example.budsai.core.system.DevicePowerState
import com.example.budsai.core.system.ShizukuState
import com.example.budsai.core.voice.HeyGammaWakeWordEngine
import com.example.budsai.core.voice.SpeechRecognitionState
import com.example.budsai.core.voice.VoiceRecognitionEngine
import com.example.budsai.core.voice.WakeWordEngineState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.budsai.data.database.CommandHistoryEntity
import com.example.budsai.data.database.CustomAliasEntity
import com.example.budsai.data.database.FavoriteAppEntity
import com.example.budsai.data.database.NotificationRecordEntity
import com.example.budsai.data.database.PdfDocumentEntity
import com.example.budsai.data.preferences.AppThemeMode
import com.example.budsai.data.preferences.MicrophoneSourcePreference
import com.example.budsai.data.preferences.UserSettings
import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.features.applications.InstalledAppInfo
import com.example.budsai.features.media.ActiveMediaInfo
import com.example.budsai.features.notifications.LiveNotificationItem
import com.example.budsai.features.notifications.NotificationBridge
import com.example.budsai.features.pdf.PdfPageContent
import com.example.budsai.services.AssistantIntegrationState
import com.example.budsai.services.BudsAiVoiceInteractionService
import com.example.budsai.services.BudsAiVoiceService
import com.example.budsai.services.CommandProcessingService
import com.example.budsai.services.CommandProcessingSnapshot
import com.example.budsai.services.MicrophoneServiceSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class PdfSortOrder { NAME, DATE }

data class PdfReaderUiState(
    val activePage: PdfPageContent? = null,
    val isLoadingPage: Boolean = false,
    val isReadingAloud: Boolean = false,
    val isPaused: Boolean = false,
    val sortOrder: PdfSortOrder = PdfSortOrder.NAME,
    val searchQuery: String = "",
    val statusBanner: String = "Select a local PDF or folder using Storage Access Framework."
)

enum class WakeActivationStage {
    IDLE,
    WAKE_DETECTED,
    CONFIRMING_VOICE,
    LISTENING_COMMAND,
    PROCESSING_COMMAND,
    SUCCEEDED,
    FAILED
}

data class AssistantUiState(
    val lastSpokenText: String = "",
    val assistantReply: String = "Namaste! Say \"Hey Gamma\" (when enabled), tap the mic, or type a command.",
    val limitationNotice: String? = null,
    val lastCategory: CommandCategory? = null,
    val dialogState: PendingDialogState = PendingDialogState.Idle,
    val activeMediaInfo: ActiveMediaInfo = ActiveMediaInfo(false),
    val activationStage: WakeActivationStage = WakeActivationStage.IDLE,
    val lastCrashReport: String? = null
)

class BudsAiViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BudsAiApplication
    private val repository = app.repository
    val permissionManager = app.permissionManager

    val settings: StateFlow<UserSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UserSettings()
    )

    val recentCommands: StateFlow<List<CommandHistoryEntity>> = repository.recentCommands.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val pdfDocumentsByName: StateFlow<List<PdfDocumentEntity>> = repository.pdfDocumentsByName.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val pdfDocumentsByDate: StateFlow<List<PdfDocumentEntity>> = repository.pdfDocumentsByDate.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val recentPdfDocuments: StateFlow<List<PdfDocumentEntity>> = repository.recentPdfDocuments.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val customAliases: StateFlow<List<CustomAliasEntity>> = repository.customAliases.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val storedNotifications: StateFlow<List<NotificationRecordEntity>> = repository.notifications.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val favoriteApps: StateFlow<List<FavoriteAppEntity>> = repository.favoriteApps.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val recentApps: StateFlow<List<FavoriteAppEntity>> = repository.recentApps.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val liveNotifications: StateFlow<List<LiveNotificationItem>> = NotificationBridge.liveNotifications
    val notificationListenerConnected: StateFlow<Boolean> = NotificationBridge.listenerConnected

    val bluetoothState: StateFlow<BluetoothAudioState> = app.bluetoothAudioManager.state
    val earbudsBluetoothState: StateFlow<EarbudsBluetoothState> = app.bluetoothManager.state
    val ttsState: StateFlow<TtsState> = app.audioTtsEngine.state
    val commandProcessingState: StateFlow<CommandProcessingSnapshot> = CommandProcessingService.lastSnapshot
    val devicePowerState: StateFlow<DevicePowerState> = app.devicePowerMonitor.state
    val shizukuState: StateFlow<ShizukuState> = app.shizukuBridge.state
    val assistantIntegrationState: StateFlow<AssistantIntegrationState> =
        BudsAiVoiceInteractionService.assistantState

    private val _permissions = MutableStateFlow(permissionManager.inspect())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _assistantState = MutableStateFlow(
        AssistantUiState(lastCrashReport = CrashGuard.readLastCrashReport(application))
    )
    val assistantState: StateFlow<AssistantUiState> = _assistantState.asStateFlow()

    private val _pdfUiState = MutableStateFlow(PdfReaderUiState())
    val pdfUiState: StateFlow<PdfReaderUiState> = _pdfUiState.asStateFlow()

    private val _navigationEvent = MutableStateFlow<String?>(null)
    val navigationEvent: StateFlow<String?> = _navigationEvent.asStateFlow()

    private val voiceEngine = VoiceRecognitionEngine(application) { transcript, confidence, lang ->
        app.audioTtsEngine.releaseInputRouting()
        if (settings.value.wakeWord.enabled) {
            BudsAiVoiceService.markCommandProcessing(app)
        } else {
            BudsAiVoiceService.stop(app)
        }
        handleCommandInput(transcript, confidence, lang)
    }

    private val wakeWordEngine = HeyGammaWakeWordEngine(
        context = application,
        bluetoothAudioManager = app.bluetoothAudioManager,
        onPermissionRevoked = {
            BudsAiVoiceService.stop(app)
            _permissions.value = permissionManager.inspect()
            publishReply("Microphone permission was revoked — Hey Gamma stopped safely.", speak = false)
        }
    ) { trailingCommand ->
        onHeyGammaDetected(trailingCommand)
    }

    val speechState: StateFlow<SpeechRecognitionState> = voiceEngine.state
    val wakeWordState: StateFlow<WakeWordEngineState> = wakeWordEngine.state
    val micServiceState: StateFlow<MicrophoneServiceSnapshot> = BudsAiVoiceService.state

    init {
        app.devicePowerMonitor.startMonitoring()
        app.shizukuBridge.startMonitoring()

        BudsAiVoiceService.onStopRequested = { stopAllListening() }
        BudsAiVoiceService.onPauseRequested = { wakeWordEngine.pauseByUser() }
        BudsAiVoiceService.onResumeRequested = { wakeWordEngine.resumeByUser() }
        BudsAiVoiceService.onListenNowRequested = { startListening() }
        BudsAiVoiceService.onReleaseWakeMicRequested = { wakeWordEngine.pauseForActiveCommand() }
        BudsAiVoiceService.onHandoffReadyForCommand = { proceedAfterWakeWordHandoff() }
        BudsAiVoiceService.onCommandWatchdogTimeout = { resumedWakeWord ->
            voiceEngine.stopListening()
            app.audioTtsEngine.releaseInputRouting()
            _assistantState.value = _assistantState.value.copy(
                activationStage = WakeActivationStage.IDLE
            )
            if (resumedWakeWord && settings.value.wakeWord.enabled && !wakeWordState.value.isPausedByUser) {
                wakeWordEngine.resumeAfterCommand()
            }
        }

        app.bluetoothAudioManager.onConnectionChanged = { connected, deviceName ->
            val cfg = settings.value
            if (connected && cfg.wakeWord.autoEnableOnBluetoothConnect &&
                cfg.features.voiceRecognition &&
                permissionManager.inspect().recordAudioGranted &&
                !cfg.wakeWord.enabled
            ) {
                setWakeWordEnabled(true)
                publishReply("Connected to $deviceName — Hey Gamma auto-enabled.", speak = false)
            } else if (!connected && cfg.wakeWord.enabled) {
                app.bluetoothAudioManager.releaseBluetoothMicRouting()
                publishReply("Bluetooth earbuds disconnected — switched cleanly to Phone Microphone fallback.", speak = false)
            }
        }

        refreshInstalledApps()
        refreshSystemStates()

        viewModelScope.launch {
            devicePowerState.collect { power ->
                val cfg = settings.value
                wakeWordEngine.updateSettings(
                    settings = cfg.wakeWord,
                    languageMode = cfg.voiceLanguage,
                    devicePowerThrottled = power.shouldAutoThrottleVad
                )
            }
        }

        viewModelScope.launch {
            settings.collect { cfg ->
                app.audioTtsEngine.configure(
                    rate = cfg.speechSpeed,
                    volume = cfg.assistantVolume,
                    preferredVoiceName = cfg.ttsVoiceName
                )
                if (cfg.features.bluetoothEngine) {
                    app.bluetoothManager.start()
                    app.bluetoothAudioManager.startMonitoring()
                } else {
                    app.bluetoothManager.stop()
                    app.bluetoothAudioManager.stopMonitoring()
                }
                voiceEngine.refreshCapabilities(cfg.features.offlineModeOnly)
                val throttled = devicePowerState.value.shouldAutoThrottleVad
                wakeWordEngine.updateSettings(
                    settings = cfg.wakeWord,
                    languageMode = cfg.voiceLanguage,
                    devicePowerThrottled = throttled
                )
                if (cfg.wakeWord.enabled && cfg.features.voiceRecognition) {
                    if (!wakeWordState.value.isPausedByUser) {
                        val started = wakeWordEngine.startMonitoring(
                            settings = cfg.wakeWord,
                            languageMode = cfg.voiceLanguage,
                            devicePowerThrottled = throttled
                        )
                        if (started) {
                            BudsAiVoiceService.startWakeWordMode(app, cfg.wakeWord.wakePhrase)
                        } else if (!speechState.value.isListening) {
                            BudsAiVoiceService.stop(app)
                        }
                    }
                } else if (!speechState.value.isListening) {
                    wakeWordEngine.stopMonitoring()
                    BudsAiVoiceService.stop(app)
                }
            }
        }
    }

    fun consumeNavigationEvent() {
        _navigationEvent.value = null
    }

    fun refreshSystemStates() {
        val snap = permissionManager.inspect()
        _permissions.value = snap
        val cfg = settings.value
        if (cfg.features.bluetoothEngine) {
            app.bluetoothManager.refresh()
            app.bluetoothAudioManager.refreshState()
        }
        app.devicePowerMonitor.refresh()
        app.shizukuBridge.refreshStatus()
        voiceEngine.refreshCapabilities(cfg.features.offlineModeOnly)
        wakeWordEngine.inspectCapability(cfg.wakeWord.allowNetworkSpeechFallback)
        val media = app.mediaAndSearchEngine.inspectActiveMedia(snap.notificationAccessEnabled)
        _assistantState.value = _assistantState.value.copy(activeMediaInfo = media)
    }

    fun refreshInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            _installedApps.value = app.appLauncherEngine.discoverLaunchableApps()
        }
    }

    fun toggleListening() {
        if (speechState.value.isListening) {
            stopListening()
        } else {
            startListening()
        }
    }

    private fun onHeyGammaDetected(trailingCommand: String) {
        val cfg = settings.value
        val hasTrailing = trailingCommand.isNotBlank()
        _assistantState.value = _assistantState.value.copy(
            activationStage = WakeActivationStage.WAKE_DETECTED,
            lastSpokenText = cfg.wakeWord.wakePhrase,
            assistantReply = "Yes, I'm listening.",
            limitationNotice = null
        )

        val transitioned = BudsAiVoiceService.transitionWakeWordToCommand(
            context = app,
            wakePhrase = cfg.wakeWord.wakePhrase,
            hasTrailingCommand = hasTrailing
        )

        if (hasTrailing) {
            handleCommandInput(trailingCommand, confidence = 0.95f, language = cfg.voiceLanguage)
            return
        }

        // If the foreground service could not handle the async HAL handoff (e.g. direct trigger), proceed directly
        if (!transitioned) {
            proceedAfterWakeWordHandoff()
        }
    }

    private fun proceedAfterWakeWordHandoff() {
        val cfg = settings.value
        if (cfg.wakeWord.voiceConfirmationEnabled) {
            _assistantState.value = _assistantState.value.copy(
                activationStage = WakeActivationStage.CONFIRMING_VOICE
            )
            app.audioTtsEngine.speak(
                text = "Yes, I'm listening.",
                languageMode = VoiceLanguageMode.ENGLISH,
                flushQueue = true,
                onDone = { startListening() }
            )
        } else {
            startListening()
        }
    }

    fun startListening() {
        val cfg = settings.value
        if (!cfg.features.voiceRecognition) {
            publishReply("Voice Recognition is disabled in Feature Control Center.", speak = false)
            return
        }
        refreshSystemStates()
        if (!_permissions.value.recordAudioGranted) {
            publishReply(
                text = "Microphone permission is required for voice commands.",
                limitation = "Grant RECORD_AUDIO in the Permissions screen, or type a command below.",
                speak = false
            )
            return
        }
        wakeWordEngine.pauseForActiveCommand()
        app.audioTtsEngine.stopSpeaking()
        if (cfg.features.bluetoothEngine) {
            app.audioTtsEngine.prepareInputRouting(cfg.wakeWord.micSourcePreference)
        }
        _assistantState.value = _assistantState.value.copy(
            activationStage = WakeActivationStage.LISTENING_COMMAND
        )
        BudsAiVoiceService.startCommandCapture(
            context = app,
            returnToWakeWord = cfg.wakeWord.enabled,
            wakePhrase = cfg.wakeWord.wakePhrase
        )
        val offlineOnly = cfg.features.offlineModeOnly || !cfg.wakeWord.allowNetworkSpeechFallback
        voiceEngine.startListening(cfg.voiceLanguage, offlineOnly)
    }

    fun pauseWakeListening() {
        wakeWordEngine.pauseByUser()
        BudsAiVoiceService.pauseWakeWord(app)
    }

    fun resumeWakeListening() {
        val cfg = settings.value
        if (!cfg.wakeWord.enabled) {
            setWakeWordEnabled(true)
            return
        }
        val ok = wakeWordEngine.resumeByUser()
        if (ok) {
            BudsAiVoiceService.resumeWakeWord(app, cfg.wakeWord.wakePhrase)
        }
    }

    fun stopListening() {
        voiceEngine.stopListening()
        app.audioTtsEngine.releaseInputRouting()
        _assistantState.value = _assistantState.value.copy(
            activationStage = WakeActivationStage.IDLE
        )
        if (settings.value.wakeWord.enabled && settings.value.features.voiceRecognition && !wakeWordState.value.isPausedByUser) {
            wakeWordEngine.resumeAfterCommand()
            BudsAiVoiceService.returnToWakeWordMode(app, settings.value.wakeWord.wakePhrase)
        } else if (!settings.value.wakeWord.enabled) {
            BudsAiVoiceService.stop(app)
        }
    }

    fun stopAllListening() {
        voiceEngine.stopListening()
        wakeWordEngine.stopMonitoring()
        app.audioTtsEngine.stopSpeaking()
        app.audioTtsEngine.releaseInputRouting()
        BudsAiVoiceService.stop(app)
        _assistantState.value = _assistantState.value.copy(
            activationStage = WakeActivationStage.IDLE,
            assistantReply = "Listening stopped and microphone released."
        )
        viewModelScope.launch {
            if (settings.value.wakeWord.enabled) {
                repository.setWakeWordEnabled(false)
            }
        }
    }

    fun stopSpeaking() {
        app.audioTtsEngine.stopSpeaking()
        if (_pdfUiState.value.isReadingAloud) {
            _pdfUiState.value = _pdfUiState.value.copy(isReadingAloud = false, isPaused = false)
        }
    }

    fun handleTypedCommand(text: String) {
        if (text.isBlank()) return
        handleCommandInput(text.trim(), confidence = 1.0f, language = settings.value.voiceLanguage)
    }

    fun cancelPendingDialog() {
        _assistantState.value = _assistantState.value.copy(
            dialogState = PendingDialogState.Idle,
            assistantReply = "Cancelled.",
            limitationNotice = null
        )
    }

    fun confirmPendingDialog() {
        if (_assistantState.value.dialogState != PendingDialogState.Idle) {
            handleTypedCommand("Haan")
        }
    }

    private fun handleCommandInput(
        transcript: String,
        confidence: Float,
        language: VoiceLanguageMode
    ) {
        viewModelScope.launch {
            val cfg = repository.currentSettings()
            val currentDialog = _assistantState.value.dialogState
            val aliases = repository.getAliasesSnapshot()

            _assistantState.value = _assistantState.value.copy(
                activationStage = WakeActivationStage.PROCESSING_COMMAND
            )
            val parsedIfIdle = if (currentDialog == PendingDialogState.Idle) {
                app.commandEngine.parse(transcript, aliases, confidence, cfg.wakeWord.wakePhrase)
            } else {
                null
            }

            val turn = app.dialogStateMachine.processTurn(
                currentState = currentDialog,
                userUtterance = transcript,
                parsedIfIdle = parsedIfIdle,
                requireConfirmation = cfg.requireConfirmationForActions
            )

            _assistantState.value = _assistantState.value.copy(
                lastSpokenText = transcript,
                dialogState = turn.nextState,
                lastCategory = parsedIfIdle?.category ?: _assistantState.value.lastCategory
            )

            // Handle confirmed message sending
            val confirmedMsg = turn.confirmedMessageSend
            if (confirmedMsg != null) {
                if (!cfg.features.messageReply) {
                    publishReply("Message Reply is disabled in Feature Control Center.", speak = true)
                    return@launch
                }
                val (recipient, body, notifKey) = confirmedMsg
                val outcome = NotificationBridge.sendDirectReply(app, recipient, body, notifKey)
                publishReply(outcome.message, outcome.limitationNote, speak = true)
                repository.recordCommand(
                    transcript,
                    CommandCategory.MESSAGE_REPLY.name,
                    outcome.message,
                    language.localeTag,
                    confidence,
                    outcome.success
                )
                return@launch
            }

            // If dialog is waiting for user follow-up / confirmation, speak the prompt
            val commandToRun = turn.readyToExecute
            if (commandToRun == null) {
                publishReply(turn.spokenPrompt, speak = true)
                return@launch
            }

            executeParsedCommand(commandToRun, language)
        }
    }

    private suspend fun executeParsedCommand(command: ParsedCommand, language: VoiceLanguageMode) {
        val cfg = repository.currentSettings()
        val perm = permissionManager.inspect()
        _permissions.value = perm

        var reply = ""
        var limitation: String? = null
        var succeeded = true

        when (command.category) {
            CommandCategory.APP_OPEN -> {
                if (command.target.equals("BUDS AI PDF", ignoreCase = true)) {
                    _navigationEvent.value = "pdf"
                    reply = "Opening built-in BUDS AI PDF Reader."
                } else {
                    val result = CommandProcessingService.dispatchAndAwait(
                        context = app,
                        spokenText = command.rawText.ifBlank { "Open ${command.target}" },
                        languageMode = language,
                        speakFeedback = false,
                        recordHistory = false
                    )
                    reply = result.spokenFeedback
                    limitation = result.limitationNote
                    succeeded = result.succeeded
                }
            }

            CommandCategory.APP_CLOSE -> {
                val targetName = command.target.trim()
                val matchedApp = _installedApps.value.firstOrNull {
                    it.label.equals(targetName, ignoreCase = true) ||
                        it.normalizedLabel.contains(targetName.lowercase())
                }
                if (cfg.wakeWord.shizukuAppCloseEnabled &&
                    app.shizukuBridge.state.value.isAuthorized &&
                    matchedApp != null
                ) {
                    val shizukuResult = app.shizukuBridge.forceStopUserApp(
                        packageName = matchedApp.packageName,
                        displayLabel = matchedApp.label
                    )
                    reply = shizukuResult.message
                    succeeded = shizukuResult.success
                    if (!shizukuResult.success) {
                        navigateToHomeScreen()
                    }
                } else {
                    navigateToHomeScreen()
                    reply = if (targetName.isNotBlank()) {
                        "Minimized $targetName and returned to the Home screen."
                    } else {
                        "Returned to the Home screen."
                    }
                    limitation = "Android blocks standard apps from force-closing other apps. Enable optional Shizuku App Close in Hey Gamma Control Center for direct non-root closing."
                }
            }

            CommandCategory.APP_SEARCH -> {
                _navigationEvent.value = "apps"
                val matches = _installedApps.value.filter {
                    it.normalizedLabel.contains(command.target.lowercase())
                }
                reply = if (matches.isEmpty()) {
                    succeeded = false
                    "No installed app matched \"${command.target}\"."
                } else {
                    "Found ${matches.size} app(s): ${matches.take(4).joinToString { it.label }}."
                }
            }

            CommandCategory.MEDIA_PLAY -> {
                if (!cfg.features.musicControl) {
                    succeeded = false
                    reply = "Music Control is disabled in Feature Control Center."
                } else {
                    val outcome = app.mediaAndSearchEngine.play(perm.notificationAccessEnabled)
                    reply = outcome.message
                    limitation = outcome.limitationNote
                    succeeded = outcome.success
                }
            }

            CommandCategory.MEDIA_PAUSE -> {
                if (!cfg.features.musicControl) {
                    succeeded = false
                    reply = "Music Control is disabled in Feature Control Center."
                } else {
                    val outcome = app.mediaAndSearchEngine.pause(perm.notificationAccessEnabled)
                    reply = outcome.message
                    succeeded = outcome.success
                }
            }

            CommandCategory.MEDIA_NEXT -> {
                if (!cfg.features.musicControl) {
                    succeeded = false
                    reply = "Music Control is disabled in Feature Control Center."
                } else {
                    val outcome = app.mediaAndSearchEngine.next(perm.notificationAccessEnabled)
                    reply = outcome.message
                    succeeded = outcome.success
                }
            }

            CommandCategory.MEDIA_PREVIOUS -> {
                if (!cfg.features.musicControl) {
                    succeeded = false
                    reply = "Music Control is disabled in Feature Control Center."
                } else {
                    val outcome = app.mediaAndSearchEngine.previous(perm.notificationAccessEnabled)
                    reply = outcome.message
                    succeeded = outcome.success
                }
            }

            CommandCategory.MEDIA_INFO -> {
                val info = app.mediaAndSearchEngine.inspectActiveMedia(perm.notificationAccessEnabled)
                _assistantState.value = _assistantState.value.copy(activeMediaInfo = info)
                reply = if (info.hasActiveSession && info.title.isNotBlank()) {
                    val by = if (info.artist.isNotBlank()) " by ${info.artist}" else ""
                    "Currently ${if (info.isPlaying) "playing" else "paused"}: ${info.title}$by."
                } else {
                    succeeded = false
                    limitation = if (!perm.notificationAccessEnabled) {
                        "Grant Notification Access to inspect active MediaSession titles."
                    } else null
                    "No active media session detected right now."
                }
            }

            CommandCategory.VOLUME_UP -> {
                val outcome = app.mediaAndSearchEngine.volumeUp()
                reply = outcome.message
            }

            CommandCategory.VOLUME_DOWN -> {
                val outcome = app.mediaAndSearchEngine.volumeDown()
                reply = outcome.message
            }

            CommandCategory.YOUTUBE_SEARCH -> {
                if (!cfg.features.videoControl) {
                    succeeded = false
                    reply = "Video Control is disabled in Feature Control Center."
                } else {
                    val outcome = app.mediaAndSearchEngine.searchYouTube(command.target)
                    reply = outcome.message
                    limitation = outcome.limitationNote
                    succeeded = outcome.success
                }
            }

            CommandCategory.GOOGLE_SEARCH -> {
                if (!cfg.features.googleSearch) {
                    succeeded = false
                    reply = "Google Search is disabled in Feature Control Center."
                } else if (cfg.features.offlineModeOnly) {
                    succeeded = false
                    reply = "Offline-only mode is active. Disable it in Feature Control Center to open web searches."
                } else {
                    val outcome = app.mediaAndSearchEngine.searchGoogle(command.target)
                    reply = outcome.message
                    limitation = outcome.limitationNote
                    succeeded = outcome.success
                }
            }

            CommandCategory.MESSAGE_READ -> {
                if (!cfg.features.notificationReader) {
                    succeeded = false
                    reply = "Notification Reader is disabled in Feature Control Center."
                } else if (cfg.features.privacyMode) {
                    succeeded = false
                    reply = "Privacy Mode is ON — notification reading is paused."
                } else if (!perm.notificationAccessEnabled) {
                    succeeded = false
                    limitation = "Enable BUDS AI in Android Notification Access settings to read incoming messages."
                    reply = "Notification Access is not enabled yet. Opening Permissions guide."
                    _navigationEvent.value = "permissions"
                } else {
                    val filter = command.target.trim().lowercase()
                    val live = NotificationBridge.liveNotifications.value
                    val matchedLive = if (filter.isEmpty()) live.take(3) else live.filter {
                        it.sender.lowercase().contains(filter) || it.appName.lowercase().contains(filter)
                    }.take(3)

                    if (matchedLive.isNotEmpty()) {
                        reply = matchedLive.joinToString(" ") {
                            "${it.appName} from ${it.sender}: ${it.messageText}."
                        }
                    } else {
                        val stored = repository.getRecentNotificationsSnapshot()
                        val matchedStored = if (filter.isEmpty()) stored.take(3) else stored.filter {
                            it.sender.lowercase().contains(filter) || it.appName.lowercase().contains(filter)
                        }.take(3)
                        if (matchedStored.isNotEmpty()) {
                            reply = matchedStored.joinToString(" ") {
                                "${it.appName} from ${it.sender}: ${it.messageText}."
                            }
                        } else {
                            succeeded = false
                            reply = if (filter.isEmpty()) {
                                "Abhi koi naya readable notification nahi hai."
                            } else {
                                "${command.target} ka koi recent notification nahi mila."
                            }
                        }
                    }
                }
            }

            CommandCategory.MESSAGE_REPLY -> {
                // Handled by DialogStateMachine before reaching executeParsedCommand
                reply = "Reply flow initialized."
            }

            CommandCategory.VOICE_TYPING -> {
                if (!cfg.features.voiceKeyboard) {
                    succeeded = false
                    reply = "Voice Keyboard is disabled in Feature Control Center."
                } else if (!perm.voiceKeyboardEnabled) {
                    limitation = "Enable BUDS AI Voice Keyboard in Android System Keyboard settings first."
                    reply = "BUDS AI Voice Keyboard is built in. Opening setup instructions."
                    _navigationEvent.value = "keyboard"
                } else {
                    permissionManager.showKeyboardPicker()
                    reply = "Showing Android keyboard picker — choose BUDS AI Voice Keyboard."
                }
            }

            CommandCategory.PDF_LIST -> {
                if (!cfg.features.pdfReader) {
                    succeeded = false
                    reply = "PDF Reader is disabled in Feature Control Center."
                } else {
                    val docs = repository.getPdfSnapshot()
                    _navigationEvent.value = "pdf"
                    if (docs.isEmpty()) {
                        succeeded = false
                        reply = "Abhi koi PDF folder index nahi hua hai. PDF tab mein folder select karein."
                    } else {
                        val names = docs.take(6).joinToString(", ") { it.fileName.removeSuffix(".pdf") }
                        reply = "Aapki library mein ${docs.size} PDF files hain: $names."
                    }
                }
            }

            CommandCategory.PDF_OPEN, CommandCategory.PDF_READ -> {
                if (!cfg.features.pdfReader) {
                    succeeded = false
                    reply = "PDF Reader is disabled in Feature Control Center."
                } else {
                    val docs = repository.getPdfSnapshot()
                    val match = app.pdfSmartReaderEngine.findBestMatchingPdf(command.target, docs)
                    _navigationEvent.value = "pdf"
                    if (match == null) {
                        succeeded = false
                        reply = if (docs.isEmpty()) {
                            "No PDF files indexed yet. Select a folder in the built-in PDF Reader."
                        } else {
                            "\"${command.target}\" naam ki PDF file nahi mili."
                        }
                    } else {
                        val shouldSpeakPage = command.category == CommandCategory.PDF_READ
                        openPdfDocument(match, match.lastReadPage, autoReadAloud = shouldSpeakPage)
                        reply = if (shouldSpeakPage) {
                            "${match.fileName.removeSuffix(".pdf")} khol kar padh raha hoon."
                        } else {
                            "${match.fileName.removeSuffix(".pdf")} built-in PDF reader mein khul gaya hai."
                        }
                    }
                }
            }

            CommandCategory.PDF_NEXT_PAGE -> {
                val active = _pdfUiState.value.activePage
                if (active == null) {
                    succeeded = false
                    reply = "Abhi koi PDF khula nahi hai."
                } else if (active.pageIndex + 1 >= active.totalPages) {
                    succeeded = false
                    reply = "Yeh PDF ka aakhiri page hai."
                } else {
                    loadPdfPageByIndex(active.uriString, active.fileName, active.pageIndex + 1, autoRead = true)
                    reply = "Page ${active.pageIndex + 2} khol kar padh raha hoon."
                }
            }

            CommandCategory.PDF_PREV_PAGE -> {
                val active = _pdfUiState.value.activePage
                if (active == null) {
                    succeeded = false
                    reply = "Abhi koi PDF khula nahi hai."
                } else if (active.pageIndex <= 0) {
                    succeeded = false
                    reply = "Aap pehle page par hain."
                } else {
                    loadPdfPageByIndex(active.uriString, active.fileName, active.pageIndex - 1, autoRead = true)
                    reply = "Page ${active.pageIndex} khol kar padh raha hoon."
                }
            }

            CommandCategory.PDF_PAUSE -> {
                pausePdfReading()
                reply = "PDF reading pause kar di gayi hai."
            }

            CommandCategory.PDF_RESUME -> {
                resumePdfReading()
                reply = "PDF reading dobara shuru ki ja rahi hai."
            }

            CommandCategory.PDF_STOP -> {
                stopPdfReading()
                reply = "PDF reading band kar di gayi hai."
            }

            CommandCategory.BLUETOOTH_STATUS -> {
                val bt = app.bluetoothAudioManager.refreshState()
                reply = bt.statusDetail
            }

            CommandCategory.TELL_TIME -> {
                val nowStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
                reply = when (language) {
                    VoiceLanguageMode.HINDI -> "अभी समय $nowStr है।"
                    VoiceLanguageMode.HINGLISH -> "Abhi $nowStr baje hain."
                    VoiceLanguageMode.ENGLISH -> "It is currently $nowStr."
                }
            }

            CommandCategory.TELL_DATE -> {
                val dateStr = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())
                reply = when (language) {
                    VoiceLanguageMode.HINDI -> "आज की तारीख $dateStr है।"
                    VoiceLanguageMode.HINGLISH -> "Aaj $dateStr hai."
                    VoiceLanguageMode.ENGLISH -> "Today is $dateStr."
                }
            }

            CommandCategory.BATTERY_STATUS -> {
                val power = app.devicePowerMonitor.refresh()
                val chargingLabel = if (power.isCharging) "charging" else "not charging"
                reply = when (language) {
                    VoiceLanguageMode.HINDI -> "फ़ोन की बैटरी ${power.batteryPercent} प्रतिशत है।"
                    VoiceLanguageMode.HINGLISH -> "Phone ki battery ${power.batteryPercent} percent hai ($chargingLabel)."
                    VoiceLanguageMode.ENGLISH -> "Battery is at ${power.batteryPercent} percent and $chargingLabel."
                }
            }

            CommandCategory.DIAL_CALL -> {
                val rawTarget = command.target.trim()
                val digits = rawTarget.filter { it.isDigit() || it == '+' }
                if (digits.length >= 3 && cfg.wakeWord.shizukuDirectCallEnabled && app.shizukuBridge.state.value.isAuthorized) {
                    val outcome = app.shizukuBridge.placeDirectCallIfAuthorized(digits)
                    reply = outcome.message
                    succeeded = outcome.success
                    if (!outcome.success) {
                        openSafeDialer(digits)
                    }
                } else {
                    openSafeDialer(digits)
                    reply = if (digits.isNotEmpty()) {
                        "Opening Phone Dialer for $digits."
                    } else if (rawTarget.isNotEmpty()) {
                        "Opening Phone Dialer — select \"$rawTarget\" to call."
                    } else {
                        "Opening Phone Dialer."
                    }
                }
            }

            CommandCategory.STOP_LISTENING -> {
                reply = "Turning off listening and releasing the microphone."
                wakeWordEngine.stopMonitoring()
                BudsAiVoiceService.stop(app)
                repository.setWakeWordEnabled(false)
            }

            CommandCategory.WAKE_ASSISTANT -> {
                reply = "Yes, I'm listening."
            }

            CommandCategory.HELP -> {
                reply = "Aap bol sakte hain: Hey Gamma open YouTube, Close Instagram, Battery kitni hai, Aaj kya tarikh hai, Agla song chalao, Volume kam karo, Call 12345, ya What time is it."
            }

            CommandCategory.UNKNOWN_COMMAND -> {
                succeeded = false
                reply = "\"${command.rawText}\" samajh nahi aaya. 'Help' bolein ya supported quick commands try karein."
            }
        }

        _assistantState.value = _assistantState.value.copy(
            activationStage = if (succeeded) WakeActivationStage.SUCCEEDED else WakeActivationStage.FAILED
        )

        val speakNow = command.category !in setOf(CommandCategory.PDF_READ, CommandCategory.PDF_NEXT_PAGE, CommandCategory.PDF_PREV_PAGE, CommandCategory.PDF_RESUME)
        val shouldResumeWakeWord = command.category != CommandCategory.STOP_LISTENING && settings.value.wakeWord.enabled
        publishReply(
            text = reply,
            limitation = limitation,
            speak = speakNow,
            onSpeechFinished = {
                if (shouldResumeWakeWord) {
                    wakeWordEngine.resumeAfterCommand()
                    BudsAiVoiceService.returnToWakeWordMode(app, settings.value.wakeWord.wakePhrase)
                }
            }
        )
        repository.recordCommand(
            rawTranscript = command.rawText,
            category = command.category.name,
            response = reply,
            languageTag = language.localeTag,
            confidence = command.confidence,
            succeeded = succeeded
        )
    }

    private fun publishReply(
        text: String,
        limitation: String? = null,
        speak: Boolean,
        onSpeechFinished: (() -> Unit)? = null
    ) {
        _assistantState.value = _assistantState.value.copy(
            assistantReply = text,
            limitationNotice = limitation
        )
        if (speak && text.isNotBlank()) {
            app.audioTtsEngine.speak(text, settings.value.voiceLanguage, onDone = onSpeechFinished)
        } else {
            onSpeechFinished?.invoke()
        }
    }

    // --- Bluetooth Earbuds Discovery & Pairing ---

    fun toggleEarbudsDiscovery() {
        if (!settings.value.features.bluetoothEngine) {
            publishReply("Bluetooth Audio Engine is disabled in Feature Control Center.", speak = false)
            return
        }
        if (app.bluetoothManager.state.value.isDiscovering) {
            app.bluetoothManager.stopDiscovery()
        } else {
            app.bluetoothManager.startDiscovery()
        }
    }

    fun pairEarbudDevice(address: String) {
        val (_, msg) = app.bluetoothManager.pairDevice(address)
        publishReply(msg, speak = false)
    }

    fun createBluetoothSettingsIntent() = app.bluetoothManager.createBluetoothSettingsIntent()

    // --- App Launcher UI Actions ---

    fun launchInstalledApp(info: InstalledAppInfo) {
        val outcome = app.appLauncherEngine.launchPackage(info)
        publishReply(outcome.message, outcome.limitationNote, speak = false)
        if (outcome.success) {
            viewModelScope.launch { repository.recordAppLaunch(info.packageName, info.label) }
        }
    }

    fun toggleFavoriteApp(info: InstalledAppInfo) {
        viewModelScope.launch { repository.toggleFavoriteApp(info.packageName, info.label) }
    }

    // --- Notification & Quick Reply UI Actions ---

    fun readNotificationAloud(sender: String, appName: String, text: String) {
        if (settings.value.features.privacyMode) {
            publishReply("Disable Privacy Mode to read notifications aloud.", speak = false)
            return
        }
        app.audioTtsEngine.speak("$appName message from $sender: $text", settings.value.voiceLanguage)
    }

    fun sendQuickReplyToNotification(item: LiveNotificationItem, replyBody: String) {
        if (replyBody.isBlank()) return
        val outcome = NotificationBridge.sendDirectReply(app, item.sender, replyBody.trim(), item.key)
        publishReply(outcome.message, outcome.limitationNote, speak = true)
    }

    fun clearNotificationHistory() {
        viewModelScope.launch { repository.clearNotifications() }
    }

    // --- PDF Smart Reader Actions ---

    fun importPdfFolder(treeUri: Uri) {
        viewModelScope.launch {
            _pdfUiState.value = _pdfUiState.value.copy(
                isLoadingPage = true,
                statusBanner = "Indexing local PDF files..."
            )
            repository.setSelectedPdfFolderUri(treeUri.toString())
            val docs = app.pdfSmartReaderEngine.indexFolder(treeUri)
            if (docs.isNotEmpty()) {
                repository.savePdfDocuments(docs)
                _pdfUiState.value = _pdfUiState.value.copy(
                    isLoadingPage = false,
                    statusBanner = "Indexed ${docs.size} local PDF file(s). Say \"Meri PDF files ke naam batao\"."
                )
            } else {
                _pdfUiState.value = _pdfUiState.value.copy(
                    isLoadingPage = false,
                    statusBanner = "No .pdf files found in the selected folder."
                )
            }
        }
    }

    fun importSinglePdf(uri: Uri) {
        viewModelScope.launch {
            val doc = app.pdfSmartReaderEngine.inspectSinglePdf(uri) ?: return@launch
            repository.savePdfDocument(doc)
            openPdfDocument(doc, pageIndex = 0, autoReadAloud = false)
        }
    }

    fun openPdfDocument(doc: PdfDocumentEntity, pageIndex: Int = doc.lastReadPage, autoReadAloud: Boolean = false) {
        loadPdfPageByIndex(doc.uriString, doc.fileName, pageIndex, autoReadAloud)
    }

    fun loadPdfPageByIndex(uriString: String, fileName: String, pageIndex: Int, autoRead: Boolean = false) {
        viewModelScope.launch {
            app.audioTtsEngine.stopSpeaking()
            _pdfUiState.value = _pdfUiState.value.copy(
                isLoadingPage = true,
                isReadingAloud = false,
                isPaused = false,
                statusBanner = "Loading page ${pageIndex + 1} of $fileName..."
            )
            val content = app.pdfSmartReaderEngine.loadPage(uriString, fileName, pageIndex)
            if (content.errorMessage == null && content.totalPages > 0) {
                repository.updatePdfProgress(
                    uri = uriString,
                    page = content.pageIndex,
                    pageCount = content.totalPages,
                    isScanned = content.isScannedImagePage
                )
            }
            val banner = when {
                content.errorMessage != null -> content.errorMessage
                content.isScannedImagePage -> "Scanned / image-only PDF page detected — no embedded text layer available to read aloud."
                else -> "Page ${content.pageIndex + 1} of ${content.totalPages} ready."
            }
            _pdfUiState.value = _pdfUiState.value.copy(
                activePage = content,
                isLoadingPage = false,
                statusBanner = banner
            )
            if (autoRead && content.errorMessage == null) {
                startPdfReadingCurrentPage()
            }
        }
    }

    fun startPdfReadingCurrentPage() {
        val page = _pdfUiState.value.activePage ?: return
        if (page.isScannedImagePage || page.extractedText.isBlank()) {
            val msg = "This page is a scanned image without embedded text. BUDS AI cannot read scanned images without uploading, and keeps all PDFs strictly offline."
            _pdfUiState.value = _pdfUiState.value.copy(isReadingAloud = false, statusBanner = msg)
            app.audioTtsEngine.speak(msg, settings.value.voiceLanguage)
            return
        }
        _pdfUiState.value = _pdfUiState.value.copy(
            isReadingAloud = true,
            isPaused = false,
            statusBanner = "Reading page ${page.pageIndex + 1} aloud..."
        )
        // Speak in manageable chunks (first 3200 chars per utterance for Android TTS max length safety)
        val speakable = page.extractedText.take(3200)
        app.audioTtsEngine.speak(
            text = speakable,
            languageMode = settings.value.voiceLanguage,
            flushQueue = true,
            onDone = {
                _pdfUiState.value = _pdfUiState.value.copy(
                    isReadingAloud = false,
                    statusBanner = "Finished reading page ${page.pageIndex + 1}."
                )
            }
        )
    }

    fun pausePdfReading() {
        app.audioTtsEngine.stopSpeaking()
        _pdfUiState.value = _pdfUiState.value.copy(
            isReadingAloud = false,
            isPaused = true,
            statusBanner = "PDF reading paused."
        )
    }

    fun resumePdfReading() {
        startPdfReadingCurrentPage()
    }

    fun stopPdfReading() {
        app.audioTtsEngine.stopSpeaking()
        _pdfUiState.value = _pdfUiState.value.copy(
            isReadingAloud = false,
            isPaused = false,
            statusBanner = "PDF reading stopped."
        )
    }

    fun closeActivePdf() {
        stopPdfReading()
        _pdfUiState.value = _pdfUiState.value.copy(activePage = null)
    }

    fun setPdfSearchQuery(query: String) {
        _pdfUiState.value = _pdfUiState.value.copy(searchQuery = query)
    }

    fun setPdfSortOrder(order: PdfSortOrder) {
        _pdfUiState.value = _pdfUiState.value.copy(sortOrder = order)
    }

    fun speakPdfFileList() {
        viewModelScope.launch {
            val docs = repository.getPdfSnapshot()
            val msg = if (docs.isEmpty()) {
                "No PDF files are indexed yet."
            } else {
                "You have ${docs.size} PDF files: ${docs.take(8).joinToString(", ") { it.fileName.removeSuffix(".pdf") }}."
            }
            publishReply(msg, speak = true)
        }
    }

    // --- Settings, Feature Control, Aliases & Privacy ---

    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { repository.setThemeMode(mode) }
    fun setVoiceLanguage(mode: VoiceLanguageMode) = viewModelScope.launch { repository.setVoiceLanguage(mode) }
    fun setTtsVoice(name: String) = viewModelScope.launch { repository.setTtsVoiceName(name) }
    fun setSpeechSpeed(speed: Float) = viewModelScope.launch { repository.setSpeechSpeed(speed) }
    fun setAssistantVolume(vol: Float) = viewModelScope.launch { repository.setAssistantVolume(vol) }
    fun setRequireConfirmation(enabled: Boolean) = viewModelScope.launch { repository.setRequireConfirmation(enabled) }
    fun setPreferBluetoothMic(enabled: Boolean) = viewModelScope.launch { repository.setPreferBluetoothMic(enabled) }
    fun setAutoReadNotifications(enabled: Boolean) = viewModelScope.launch { repository.setAutoReadNotifications(enabled) }
    fun setLowPowerMotion(enabled: Boolean) = viewModelScope.launch { repository.setLowPowerMinimalMotion(enabled) }
    fun toggleAllowedNotificationPackage(pkg: String) = viewModelScope.launch { repository.toggleAllowedNotificationPackage(pkg) }
    fun updateFeatureToggle(key: String, enabled: Boolean) = viewModelScope.launch { repository.updateFeatureToggle(key, enabled) }
    fun setWakeWordEnabled(enabled: Boolean) = viewModelScope.launch {
        repository.setWakeWordEnabled(enabled)
        if (!enabled) {
            wakeWordEngine.stopMonitoring()
            if (!speechState.value.isListening) BudsAiVoiceService.stop(app)
        }
    }
    fun setWakePhrase(phrase: String) = viewModelScope.launch { repository.setWakePhrase(phrase) }
    fun setAllowBareGamma(enabled: Boolean) = viewModelScope.launch { repository.setAllowBareGamma(enabled) }
    fun setWakeWordSensitivity(v: Float) = viewModelScope.launch { repository.setWakeWordSensitivity(v) }
    fun setVadSampleRateHz(hz: Int) = viewModelScope.launch { repository.setVadSampleRateHz(hz) }
    fun setWakeVoiceConfirmation(enabled: Boolean) = viewModelScope.launch { repository.setWakeVoiceConfirmation(enabled) }
    fun setWakeSoundChime(enabled: Boolean) = viewModelScope.launch { repository.setWakeSoundChime(enabled) }
    fun setWakeVibrationEnabled(enabled: Boolean) = viewModelScope.launch { repository.setWakeVibrationEnabled(enabled) }
    fun setWakeListeningIndicator(enabled: Boolean) = viewModelScope.launch { repository.setWakeListeningIndicator(enabled) }
    fun setWakeBatterySaving(enabled: Boolean) = viewModelScope.launch { repository.setWakeBatterySaving(enabled) }
    fun setMicSourcePreference(source: MicrophoneSourcePreference) = viewModelScope.launch {
        repository.setMicSourcePreference(source)
        if (source == MicrophoneSourcePreference.PHONE_ONLY) {
            app.bluetoothAudioManager.releaseBluetoothMicRouting()
        }
    }
    fun setAutoEnableOnBluetoothConnect(enabled: Boolean) = viewModelScope.launch { repository.setAutoEnableOnBluetoothConnect(enabled) }
    fun setAllowNetworkSpeechFallback(enabled: Boolean) = viewModelScope.launch {
        repository.setAllowNetworkSpeechFallback(enabled)
        wakeWordEngine.inspectCapability(enabled)
    }
    fun setSaveVoiceHistory(enabled: Boolean) = viewModelScope.launch { repository.setSaveVoiceHistory(enabled) }
    fun setAutoStartOnBootEnabled(enabled: Boolean) = viewModelScope.launch { repository.setAutoStartOnBootEnabled(enabled) }
    fun setShizukuAppCloseEnabled(enabled: Boolean) = viewModelScope.launch { repository.setShizukuAppCloseEnabled(enabled) }
    fun setShizukuDirectCallEnabled(enabled: Boolean) = viewModelScope.launch { repository.setShizukuDirectCallEnabled(enabled) }

    // --- System Default Assistant, Unrestricted Battery & Shizuku Power Actions ---

    fun createDefaultAssistantRoleIntent(): Intent = permissionManager.createRequestAssistantRoleIntent()
    fun createUnrestrictedBatteryIntent(): Intent = app.devicePowerMonitor.createUnrestrictedBatteryIntent()
    fun createOpenShizukuIntent(): Intent = app.shizukuBridge.createOpenShizukuIntent()

    fun launchSystemAssistantOverlay(): Boolean {
        val launched = BudsAiVoiceInteractionService.requestShowAssistantSession("BUDS AI Control Center")
        if (!launched) {
            publishReply(
                "Set BUDS AI as your Default Digital Assistant first so Android binds the system overlay.",
                speak = false
            )
        }
        return launched
    }

    fun requestShizukuPermission() {
        val launched = app.shizukuBridge.requestPermission()
        if (!launched) {
            publishReply(app.shizukuBridge.state.value.detail, speak = false)
        }
    }

    fun applyShizukuBackgroundRelief() {
        val outcome = app.shizukuBridge.applyBackgroundUnrestrictedAppOps()
        app.devicePowerMonitor.refresh()
        publishReply(outcome.message, speak = false)
    }

    private fun navigateToHomeScreen() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(homeIntent) }
    }

    private fun openSafeDialer(digits: String) {
        val uri = if (digits.isNotEmpty()) Uri.parse("tel:$digits") else Uri.parse("tel:")
        val dialIntent = Intent(Intent.ACTION_DIAL, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(dialIntent) }
    }

    fun addCustomAlias(alias: String, targetCommand: String) = viewModelScope.launch { repository.addCustomAlias(alias, targetCommand) }
    fun deleteCustomAlias(id: Long) = viewModelScope.launch { repository.deleteCustomAlias(id) }
    fun clearCommandHistory() = viewModelScope.launch { repository.clearCommandHistory() }

    fun clearAllLocalData() {
        viewModelScope.launch {
            repository.clearAllLocalUserData()
            CrashGuard.clearLastCrashReport(app)
            _assistantState.value = _assistantState.value.copy(
                lastCrashReport = null,
                assistantReply = "All local command history, notification logs, and custom aliases have been erased."
            )
        }
    }

    fun dismissCrashReport() {
        CrashGuard.clearLastCrashReport(app)
        _assistantState.value = _assistantState.value.copy(lastCrashReport = null)
    }

    fun testTtsVoice() {
        val sample = when (settings.value.voiceLanguage) {
            VoiceLanguageMode.HINDI -> "नमस्ते! मैं बड्स एआई हूँ, आपके ईयरबड्स के लिए तैयार।"
            VoiceLanguageMode.HINGLISH -> "Namaste! BUDS AI aapke Bluetooth earbuds ke saath ready hai."
            VoiceLanguageMode.ENGLISH -> "Hello! BUDS AI is ready on your Bluetooth earbuds."
        }
        app.audioTtsEngine.speak(sample, settings.value.voiceLanguage)
    }

    override fun onCleared() {
        super.onCleared()
        BudsAiVoiceService.onStopRequested = null
        BudsAiVoiceService.onPauseRequested = null
        BudsAiVoiceService.onResumeRequested = null
        BudsAiVoiceService.onListenNowRequested = null
        BudsAiVoiceService.onReleaseWakeMicRequested = null
        BudsAiVoiceService.onHandoffReadyForCommand = null
        BudsAiVoiceService.onCommandWatchdogTimeout = null
        app.bluetoothAudioManager.onConnectionChanged = null
        app.bluetoothManager.stopDiscovery()
        wakeWordEngine.destroy()
        voiceEngine.destroy()
        app.audioTtsEngine.stopSpeaking()
        app.audioTtsEngine.releaseInputRouting()
        BudsAiVoiceService.stop(app)
    }
}
