package com.example.core

enum class VoicePhase(val label: String) {
    IDLE("Ready"),
    LISTENING("Listening"),
    THINKING("Thinking"),
    EXECUTING("Executing"),
    SPEAKING("Speaking"),
    AWAITING_CONFIRMATION("Confirm Action"),
    ERROR("Attention")
}

enum class LanguageMode(val displayName: String, val speechLocale: String, val instructionHint: String) {
    AUTO("Auto (En / Hi / Hinglish)", "en-IN", "Detect whether the user speaks English, Hindi, or Hinglish (mixed Hindi + English) and reply naturally in the same style."),
    ENGLISH("English", "en-US", "Respond concisely in clear natural English."),
    HINDI("हिन्दी (Hindi)", "hi-IN", "Respond naturally in Hindi (Devanagari script or polite conversational Hindi)."),
    HINGLISH("Hinglish", "en-IN", "Respond naturally in conversational Hinglish (Hindi + English written in Roman script).")
}

enum class AiModelOption(val modelId: String, val label: String, val subtitle: String) {
    HYDROGEN(
        modelId = "gemini-4-hydrogen",
        label = "Gemini 4 Hydrogen",
        subtitle = "Primary reasoning & multi-step planning (LOW thinking)"
    ),
    FLASH_LITE(
        modelId = "gemini-3.5-flash-lite",
        label = "Gemini 3.5 Flash-Lite",
        subtitle = "Ultra-fast latency & automatic fallback (MINIMAL thinking)"
    )
}

enum class StepStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    DENIED
}

data class ExecutionStep(
    val id: String,
    val toolName: String,
    val displayTitle: String,
    val detail: String,
    val status: StepStatus,
    val timestamp: Long = System.currentTimeMillis()
)

data class PendingConfirmation(
    val toolName: String,
    val title: String,
    val summary: String,
    val arguments: Map<String, String>
)

data class ToolExecutionResult(
    val success: Boolean,
    val message: String,
    val data: Map<String, Any?> = emptyMap()
)

data class AssistantSettings(
    val languageMode: LanguageMode = LanguageMode.AUTO,
    val continuousListening: Boolean = false,
    val wakePhraseEnabled: Boolean = false,
    val ttsEnabled: Boolean = true,
    val ttsSpeechRate: Float = 1.05f,
    val confirmSensitiveActions: Boolean = true,
    val preferredModel: AiModelOption = AiModelOption.HYDROGEN,
    val foregroundServiceEnabled: Boolean = true
)

data class DeviceCapabilities(
    val micGranted: Boolean = false,
    val contactsGranted: Boolean = false,
    val callPhoneGranted: Boolean = false,
    val notificationsPermissionGranted: Boolean = true,
    val accessibilityConnected: Boolean = false,
    val notificationListenerConnected: Boolean = false,
    val writeSettingsGranted: Boolean = false,
    val cameraFlashAvailable: Boolean = false,
    val activePackage: String? = null
)

sealed interface AiConnectionStatus {
    data object Idle : AiConnectionStatus
    data object Testing : AiConnectionStatus
    data class Connected(val modelUsed: String, val latencyMs: Long, val reply: String) : AiConnectionStatus
    data class Failed(val error: String) : AiConnectionStatus
}
