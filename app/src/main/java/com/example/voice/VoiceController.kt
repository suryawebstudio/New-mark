package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.core.LanguageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceController"

private val WAKE_PHRASES = listOf("hey aether", "ok aether", "aether", "hey ether", "हे ईथर", "ईथर")

class VoiceController(
    private val context: Context,
    private val onFinalTranscript: (String) -> Unit,
    private val onSpeechFinished: () -> Unit,
    private val onVoiceError: (String) -> Unit
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var currentLanguageMode = LanguageMode.AUTO
    private var continuousMode = false
    private var wakePhraseMode = false
    private var speechRate = 1.05f
    private var isMuted = false
    private var shouldRestartAfterIdle = false

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _speechAvailable = MutableStateFlow(SpeechRecognizer.isRecognitionAvailable(context))
    val speechAvailable: StateFlow<Boolean> = _speechAvailable.asStateFlow()

    init {
        mainHandler.post {
            tts = TextToSpeech(context.applicationContext, this)
            _speechAvailable.value = SpeechRecognizer.isRecognitionAvailable(context)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            applyTtsLocale(currentLanguageMode)
            tts?.setSpeechRate(speechRate)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                    mainHandler.post { onSpeechFinished() }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                    mainHandler.post { onSpeechFinished() }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    _isSpeaking.value = false
                    mainHandler.post { onSpeechFinished() }
                }
            })
        } else {
            Log.w(TAG, "TextToSpeech init failed with status=$status")
        }
    }

    fun updateConfig(
        languageMode: LanguageMode,
        continuous: Boolean,
        wakePhrase: Boolean,
        rate: Float,
        muted: Boolean
    ) {
        val langChanged = currentLanguageMode != languageMode
        currentLanguageMode = languageMode
        continuousMode = continuous
        wakePhraseMode = wakePhrase
        speechRate = rate.coerceIn(0.6f, 1.8f)
        isMuted = muted
        if (ttsReady) {
            tts?.setSpeechRate(speechRate)
            if (langChanged) applyTtsLocale(languageMode)
        }
        if (muted && _isListening.value) {
            stopListening()
        }
    }

    private fun applyTtsLocale(mode: LanguageMode) {
        val locale = when (mode) {
            LanguageMode.HINDI -> Locale("hi", "IN")
            LanguageMode.HINGLISH, LanguageMode.AUTO -> Locale("en", "IN")
            LanguageMode.ENGLISH -> Locale.US
        }
        val res = tts?.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.US)
        }
    }

    fun startListening(allowRestart: Boolean = continuousMode) {
        if (isMuted) {
            onVoiceError("Microphone is muted. Unmute to start listening.")
            return
        }
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _speechAvailable.value = false
                onVoiceError("Speech recognition service is unavailable on this device. You can type commands below.")
                return@post
            }
            // Interrupt TTS immediately if user starts speaking / taps mic.
            stopSpeaking()
            shouldRestartAfterIdle = allowRestart
            ensureRecognizer()
            _partialTranscript.value = ""
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguageMode.speechLocale)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.startListening(intent)
                _isListening.value = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SpeechRecognizer", e)
                _isListening.value = false
                onVoiceError("Could not start microphone listener: ${e.localizedMessage ?: "unknown error"}")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            shouldRestartAfterIdle = false
            _isListening.value = false
            _rmsLevel.value = 0f
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
        }
    }

    fun speak(text: String) {
        val cleaned = text
            .replace(Regex("[*_`#]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty() || !ttsReady) {
            onSpeechFinished()
            return
        }
        mainHandler.post {
            stopListening()
            _isSpeaking.value = true
            // Automatically pick Hindi voice if response contains Devanagari characters.
            val hasDevanagari = cleaned.any { it in '\u0900'..'\u097F' }
            if (hasDevanagari) {
                val res = tts?.setLanguage(Locale("hi", "IN"))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    applyTtsLocale(currentLanguageMode)
                }
            } else {
                applyTtsLocale(currentLanguageMode)
            }
            tts?.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            if (_isSpeaking.value) {
                try {
                    tts?.stop()
                } catch (_: Exception) {
                }
                _isSpeaking.value = false
            }
        }
    }

    fun interruptAndListen() {
        stopSpeaking()
        startListening(allowRestart = continuousMode)
    }

    fun release() {
        mainHandler.post {
            shouldRestartAfterIdle = false
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            }
            speechRecognizer = null
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
            tts = null
            ttsReady = false
            _isListening.value = false
            _isSpeaking.value = false
        }
    }

    private fun ensureRecognizer() {
        if (speechRecognizer != null) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    // Normalize typical SpeechRecognizer rmsdB (-2 .. 10) into 0f..1f
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _rmsLevel.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _rmsLevel.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val isRecoverableSilence = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    if (isRecoverableSilence && shouldRestartAfterIdle && !isMuted && !_isSpeaking.value) {
                        mainHandler.postDelayed({
                            if (shouldRestartAfterIdle && !isMuted && !_isSpeaking.value) {
                                startListening(allowRestart = true)
                            }
                        }, 450L)
                        return
                    }
                    val message = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Network error during speech recognition."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Try again."
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic or speak again."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard."
                        else -> "Speech recognition error ($error)."
                    }
                    if (!isRecoverableSilence) {
                        onVoiceError(message)
                    }
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val transcript = matches?.firstOrNull()?.trim().orEmpty()
                    if (transcript.isEmpty()) {
                        if (shouldRestartAfterIdle && !isMuted) {
                            mainHandler.postDelayed({ startListening(true) }, 350L)
                        }
                        return
                    }
                    _partialTranscript.value = transcript

                    if (wakePhraseMode) {
                        val lower = transcript.lowercase()
                        val matchedPhrase = WAKE_PHRASES.firstOrNull { lower.contains(it) }
                        if (matchedPhrase == null) {
                            // Ignore utterance without wake phrase and continue listening quietly.
                            if (shouldRestartAfterIdle && !isMuted) {
                                mainHandler.postDelayed({ startListening(true) }, 350L)
                            }
                            return
                        }
                        val commandAfterWake = lower.substringAfter(matchedPhrase).trim()
                        if (commandAfterWake.isEmpty()) {
                            speak("Yes, I'm listening.")
                            return
                        }
                        onFinalTranscript(transcript.substring(transcript.length - commandAfterWake.length).trim())
                    } else {
                        onFinalTranscript(transcript)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
    }
}
