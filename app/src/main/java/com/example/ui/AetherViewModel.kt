package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AetherToolRegistry
import com.example.ai.AgentCallbacks
import com.example.ai.GeminiAgentEngine
import com.example.automation.DeviceActionExecutor
import com.example.core.AiConnectionStatus
import com.example.core.AiModelOption
import com.example.core.AssistantSettings
import com.example.core.DeviceCapabilities
import com.example.core.ExecutionStep
import com.example.core.LanguageMode
import com.example.core.PendingConfirmation
import com.example.core.StepStatus
import com.example.core.ToolExecutionResult
import com.example.core.VoicePhase
import com.example.data.ActionLogEntity
import com.example.data.AetherDatabase
import com.example.data.AetherRepository
import com.example.data.ChatMessageEntity
import com.example.data.NoteEntity
import com.example.data.ReminderEntity
import com.example.data.SettingsDataStore
import com.example.service.AetherAccessibilityService
import com.example.service.AetherNotificationListenerService
import com.example.service.VoiceSessionForegroundService
import com.example.voice.VoiceController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "AetherViewModel"

class AetherViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AetherDatabase.getInstance(application)
    val repository = AetherRepository(db)
    private val settingsStore = SettingsDataStore(application)
    private val actionExecutor = DeviceActionExecutor(application, repository)
    private val agentEngine = GeminiAgentEngine(actionExecutor)

    private val sessionId = "session_${UUID.randomUUID().toString().take(8)}"
    private var activeTaskJob: Job? = null
    private var pendingConfirmationDeferred: CompletableDeferred<Boolean>? = null

    val settings: StateFlow<AssistantSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AssistantSettings())

    val actionLogs: StateFlow<List<ActionLogEntity>> = repository.actionLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteEntity>> = repository.notes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reminders: StateFlow<List<ReminderEntity>> = repository.reminders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sessionMessages: StateFlow<List<ChatMessageEntity>> = repository.observeSessionMessages(sessionId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _phase = MutableStateFlow(VoicePhase.IDLE)
    val phase: StateFlow<VoicePhase> = _phase.asStateFlow()

    private val _statusMessage = MutableStateFlow("Tap the orb or speak a command")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _liveTranscript = MutableStateFlow("")
    val liveTranscript: StateFlow<String> = _liveTranscript.asStateFlow()

    private val _latestResponse = MutableStateFlow("")
    val latestResponse: StateFlow<String> = _latestResponse.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _executionSteps = MutableStateFlow<List<ExecutionStep>>(emptyList())
    val executionSteps: StateFlow<List<ExecutionStep>> = _executionSteps.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    private val _capabilities = MutableStateFlow(actionExecutor.inspectCapabilities())
    val capabilities: StateFlow<DeviceCapabilities> = _capabilities.asStateFlow()

    private val _activeModelUsed = MutableStateFlow(AiModelOption.HYDROGEN.modelId)
    val activeModelUsed: StateFlow<String> = _activeModelUsed.asStateFlow()

    private val _connectionStatus = MutableStateFlow<AiConnectionStatus>(AiConnectionStatus.Idle)
    val connectionStatus: StateFlow<AiConnectionStatus> = _connectionStatus.asStateFlow()

    val isForegroundServiceRunning: StateFlow<Boolean> = VoiceSessionForegroundService.isRunning

    val voiceController: VoiceController = VoiceController(
        context = application,
        onFinalTranscript = { transcript ->
            handleUserCommand(transcript, fromVoice = true)
        },
        onSpeechFinished = {
            if (_phase.value == VoicePhase.SPEAKING) {
                val cfg = settings.value
                if (cfg.continuousListening && !_isMuted.value && _capabilities.value.micGranted) {
                    _phase.value = VoicePhase.LISTENING
                    _statusMessage.value = if (cfg.wakePhraseEnabled) {
                        "Say \"Hey Aether\"…"
                    } else {
                        "Listening…"
                    }
                    voiceController.startListening(allowRestart = true)
                } else {
                    _phase.value = VoicePhase.IDLE
                    _statusMessage.value = "Ready for your next command"
                }
            }
        },
        onVoiceError = { msg ->
            if (_phase.value == VoicePhase.LISTENING) {
                _phase.value = VoicePhase.ERROR
                _statusMessage.value = msg
                _errorMessage.value = msg
            }
        }
    )

    val rmsLevel: StateFlow<Float> = voiceController.rmsLevel
    val speechAvailable: StateFlow<Boolean> = voiceController.speechAvailable

    init {
        viewModelScope.launch {
            settings.collectLatest { cfg ->
                agentEngine.configure(cfg.languageMode, cfg.preferredModel)
                voiceController.updateConfig(
                    languageMode = cfg.languageMode,
                    continuous = cfg.continuousListening,
                    wakePhrase = cfg.wakePhraseEnabled,
                    rate = cfg.ttsSpeechRate,
                    muted = _isMuted.value
                )
            }
        }
        viewModelScope.launch {
            voiceController.partialTranscript.collectLatest { partial ->
                if (partial.isNotBlank() && _phase.value == VoicePhase.LISTENING) {
                    _liveTranscript.value = partial
                }
            }
        }
        viewModelScope.launch {
            voiceController.isListening.collectLatest { listening ->
                if (listening && _phase.value != VoicePhase.THINKING && _phase.value != VoicePhase.EXECUTING) {
                    _phase.value = VoicePhase.LISTENING
                    _statusMessage.value = if (settings.value.wakePhraseEnabled) {
                        "Listening for \"Hey Aether\"…"
                    } else {
                        "Listening…"
                    }
                }
            }
        }
        viewModelScope.launch {
            AetherAccessibilityService.instance.collectLatest {
                refreshCapabilities()
            }
        }
        viewModelScope.launch {
            AetherNotificationListenerService.connected.collectLatest {
                refreshCapabilities()
            }
        }
        viewModelScope.launch {
            VoiceSessionForegroundService.stopSignal.collectLatest { ts ->
                if (ts > 0L) {
                    emergencyStop()
                }
            }
        }
    }

    fun refreshCapabilities() {
        _capabilities.value = actionExecutor.inspectCapabilities()
    }

    fun onOrbTapped() {
        _errorMessage.value = null
        when (_phase.value) {
            VoicePhase.SPEAKING -> {
                // Allow instant barge-in interrupt while Aether is speaking.
                if (_isMuted.value) {
                    voiceController.stopSpeaking()
                    _phase.value = VoicePhase.IDLE
                    _statusMessage.value = "Speech stopped (mic is muted)"
                } else {
                    voiceController.interruptAndListen()
                    _phase.value = VoicePhase.LISTENING
                    _statusMessage.value = "Listening…"
                }
            }
            VoicePhase.LISTENING -> {
                voiceController.stopListening()
                _phase.value = VoicePhase.IDLE
                _statusMessage.value = "Paused"
                VoiceSessionForegroundService.stop(getApplication())
            }
            VoicePhase.THINKING, VoicePhase.EXECUTING -> {
                emergencyStop()
            }
            VoicePhase.AWAITING_CONFIRMATION -> {
                // Keep confirmation modal visible until approved or denied.
            }
            VoicePhase.IDLE, VoicePhase.ERROR -> {
                startListeningSession()
            }
        }
    }

    fun startListeningSession() {
        refreshCapabilities()
        if (!_capabilities.value.micGranted) {
            _phase.value = VoicePhase.ERROR
            _errorMessage.value = "Microphone permission is needed for voice control. Grant it in Settings or type below."
            _statusMessage.value = "Mic permission required"
            return
        }
        if (_isMuted.value) {
            _isMuted.value = false
            voiceController.updateConfig(
                languageMode = settings.value.languageMode,
                continuous = settings.value.continuousListening,
                wakePhrase = settings.value.wakePhraseEnabled,
                rate = settings.value.ttsSpeechRate,
                muted = false
            )
        }
        _errorMessage.value = null
        if (settings.value.foregroundServiceEnabled) {
            VoiceSessionForegroundService.start(getApplication(), "Voice session active")
        }
        _phase.value = VoicePhase.LISTENING
        _statusMessage.value = if (settings.value.wakePhraseEnabled) {
            "Listening for \"Hey Aether\"…"
        } else {
            "Listening…"
        }
        voiceController.startListening(allowRestart = settings.value.continuousListening)
    }

    fun toggleMute() {
        val next = !_isMuted.value
        _isMuted.value = next
        voiceController.updateConfig(
            languageMode = settings.value.languageMode,
            continuous = settings.value.continuousListening,
            wakePhrase = settings.value.wakePhraseEnabled,
            rate = settings.value.ttsSpeechRate,
            muted = next
        )
        if (next && _phase.value == VoicePhase.LISTENING) {
            _phase.value = VoicePhase.IDLE
            _statusMessage.value = "Microphone muted"
            VoiceSessionForegroundService.stop(getApplication())
        } else if (!next && _phase.value == VoicePhase.IDLE) {
            _statusMessage.value = "Microphone unmuted"
        }
    }

    fun emergencyStop() {
        activeTaskJob?.cancel()
        activeTaskJob = null
        pendingConfirmationDeferred?.complete(false)
        pendingConfirmationDeferred = null
        _pendingConfirmation.value = null
        voiceController.stopListening()
        voiceController.stopSpeaking()
        VoiceSessionForegroundService.stop(getApplication())
        _phase.value = VoicePhase.IDLE
        _statusMessage.value = "Stopped"
    }

    fun respondToConfirmation(approved: Boolean) {
        _pendingConfirmation.value = null
        pendingConfirmationDeferred?.complete(approved)
        pendingConfirmationDeferred = null
    }

    fun handleUserCommand(rawText: String, fromVoice: Boolean = false) {
        val command = rawText.trim()
        if (command.isEmpty()) return

        activeTaskJob?.cancel()
        voiceController.stopSpeaking()
        if (!fromVoice) {
            voiceController.stopListening()
        }

        _errorMessage.value = null
        _liveTranscript.value = command
        _latestResponse.value = ""
        _executionSteps.value = emptyList()
        _phase.value = VoicePhase.THINKING
        _statusMessage.value = "Reasoning with Gemini…"

        activeTaskJob = viewModelScope.launch {
            repository.addChatMessage(sessionId, "user", command)
            try {
                val result = agentEngine.runTurn(
                    userUtterance = command,
                    confirmSensitiveActions = settings.value.confirmSensitiveActions,
                    callbacks = AgentCallbacks(
                        onThinking = { msg ->
                            _phase.value = VoicePhase.THINKING
                            _statusMessage.value = msg
                        },
                        onToolStarted = { stepId, toolName, args ->
                            _phase.value = VoicePhase.EXECUTING
                            val title = AetherToolRegistry.displayTitle(toolName)
                            val detail = args.entries.joinToString(", ") { "${it.key}: ${it.value}" }
                                .ifBlank { "Executing…" }
                            _statusMessage.value = "$title…"
                            _executionSteps.value = _executionSteps.value + ExecutionStep(
                                id = stepId,
                                toolName = toolName,
                                displayTitle = title,
                                detail = detail,
                                status = StepStatus.RUNNING
                            )
                        },
                        onToolFinished = { stepId, toolName, res: ToolExecutionResult, denied ->
                            val newStatus = when {
                                denied -> StepStatus.DENIED
                                res.success -> StepStatus.SUCCESS
                                else -> StepStatus.FAILED
                            }
                            _executionSteps.value = _executionSteps.value.map { step ->
                                if (step.id == stepId) {
                                    step.copy(status = newStatus, detail = res.message.take(180))
                                } else {
                                    step
                                }
                            }
                            viewModelScope.launch {
                                repository.addActionLog(
                                    sessionId = sessionId,
                                    toolName = AetherToolRegistry.displayTitle(toolName),
                                    argumentsSummary = toolName,
                                    resultSummary = res.message.take(240),
                                    status = newStatus.name
                                )
                            }
                            refreshCapabilities()
                        },
                        onRequestConfirmation = { toolName, args ->
                            _phase.value = VoicePhase.AWAITING_CONFIRMATION
                            _statusMessage.value = "Waiting for your approval"
                            val deferred = CompletableDeferred<Boolean>()
                            pendingConfirmationDeferred = deferred
                            _pendingConfirmation.value = PendingConfirmation(
                                toolName = toolName,
                                title = AetherToolRegistry.displayTitle(toolName),
                                summary = AetherToolRegistry.confirmationSummary(toolName, args),
                                arguments = args
                            )
                            try {
                                deferred.await()
                            } finally {
                                _pendingConfirmation.value = null
                                pendingConfirmationDeferred = null
                            }
                        },
                        onPartialText = { text ->
                            _latestResponse.value = text
                        }
                    )
                )

                _activeModelUsed.value = result.modelUsed
                _latestResponse.value = result.replyText
                val badge = if (result.executedToolCount > 0) {
                    "${result.executedToolCount} action${if (result.executedToolCount == 1) "" else "s"}"
                } else null
                repository.addChatMessage(sessionId, "model", result.replyText, badge)

                if (settings.value.ttsEnabled) {
                    _phase.value = VoicePhase.SPEAKING
                    _statusMessage.value = "Speaking…"
                    voiceController.speak(result.replyText)
                } else {
                    _phase.value = VoicePhase.IDLE
                    _statusMessage.value = "Done"
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini task timed out", e)
                val msg = "Request timed out. Please check your connection and try again."
                _errorMessage.value = msg
                _phase.value = VoicePhase.ERROR
                _statusMessage.value = "Timed out"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent turn failed", e)
                val msg = e.localizedMessage ?: "Gemini request failed."
                _errorMessage.value = msg
                _phase.value = VoicePhase.ERROR
                _statusMessage.value = "Action failed"
            }
        }
    }

    fun clearSession() {
        emergencyStop()
        agentEngine.resetSession()
        _liveTranscript.value = ""
        _latestResponse.value = ""
        _executionSteps.value = emptyList()
        _errorMessage.value = null
        viewModelScope.launch { repository.clearSessionMessages(sessionId) }
    }

    fun clearLogs() {
        viewModelScope.launch { repository.clearActionLogs() }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { repository.deleteNote(id) }
    }

    fun toggleReminderDone(id: Long, done: Boolean) {
        viewModelScope.launch { repository.setReminderDone(id, done) }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch { repository.deleteReminder(id) }
    }

    fun testGeminiConnection() {
        _connectionStatus.value = AiConnectionStatus.Testing
        viewModelScope.launch {
            _connectionStatus.value = agentEngine.testConnection()
        }
    }

    // Settings updaters
    fun setLanguageMode(mode: LanguageMode) {
        viewModelScope.launch { settingsStore.updateLanguageMode(mode) }
    }

    fun setContinuousListening(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setContinuousListening(enabled) }
    }

    fun setWakePhraseEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setWakePhraseEnabled(enabled) }
    }

    fun setTtsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setTtsEnabled(enabled) }
        if (!enabled) voiceController.stopSpeaking()
    }

    fun setTtsSpeechRate(rate: Float) {
        viewModelScope.launch { settingsStore.setTtsSpeechRate(rate) }
    }

    fun setConfirmSensitiveActions(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setConfirmSensitiveActions(enabled) }
    }

    fun setPreferredModel(model: AiModelOption) {
        viewModelScope.launch { settingsStore.setPreferredModel(model) }
    }

    fun setForegroundServiceEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setForegroundServiceEnabled(enabled) }
        if (!enabled) VoiceSessionForegroundService.stop(getApplication())
    }

    override fun onCleared() {
        activeTaskJob?.cancel()
        voiceController.release()
        VoiceSessionForegroundService.stop(getApplication())
        super.onCleared()
    }
}
