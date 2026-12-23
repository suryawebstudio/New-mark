package com.example.ai

import android.util.Log
import com.example.automation.DeviceActionExecutor
import com.example.core.AiConnectionStatus
import com.example.core.AiModelOption
import com.example.core.LanguageMode
import com.example.core.ToolExecutionResult
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val TAG = "GeminiAgentEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_AGENT_STEPS = 8

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AgentCallbacks(
    val onThinking: (String) -> Unit,
    val onToolStarted: (stepId: String, toolName: String, args: Map<String, String>) -> Unit,
    val onToolFinished: (stepId: String, toolName: String, result: ToolExecutionResult, denied: Boolean) -> Unit,
    val onRequestConfirmation: suspend (toolName: String, args: Map<String, String>) -> Boolean,
    val onPartialText: (String) -> Unit
)

data class AgentTurnResult(
    val replyText: String,
    val executedToolCount: Int,
    val modelUsed: String
)

class GeminiAgentEngine(
    private val actionExecutor: DeviceActionExecutor
) {
    private val sessionHistory = mutableListOf<Content>()
    private var activeLanguageMode: LanguageMode = LanguageMode.AUTO
    private var preferredModel: AiModelOption = AiModelOption.HYDROGEN

    private fun buildSystemInstruction(languageMode: LanguageMode): Content = content {
        text(
            """
            You are Aether, an autonomous Android AI personal assistant and phone operator.
            Language rule: ${languageMode.instructionHint}
            You seamlessly understand English, Hindi (हिन्दी), and Hinglish (Hindi + English mixed).
            
            Core behavior:
            1. ACT using your declared tools instead of only explaining instructions.
            2. Decompose multi-step requests into concrete tool calls (e.g., search_youtube or open_app -> read_screen -> tap_screen_element -> read_screen to verify).
            3. Remember context from earlier turns in the conversation (follow-ups like "open the second result", "usko call karo", "summarize this page", "volume thoda kam karo").
            4. NEVER pretend or claim an action succeeded if a tool returned success=false. Honestly explain what failed or which permission is required (e.g. Accessibility Service, Notification Access, Contacts, Modify System Settings).
            5. Keep final spoken responses concise, natural, and crisp (1-3 short sentences ideal for voice playback), unless the user asks for a detailed summary.
            6. Ask for clarification only when essential information is truly missing.
            """.trimIndent()
        )
    }

    private fun createAgentModel(modelId: String, level: ThinkingLevel, languageMode: LanguageMode): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = buildSystemInstruction(languageMode),
            tools = AetherToolRegistry.tools
        )

    private fun createDiagnosticModel(modelId: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                maxOutputTokens = 256
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primaryModel: GenerativeModel,
        fallbackModel: GenerativeModel,
        primaryName: String,
        fallbackName: String,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel, primaryName) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model $primaryName timed out; falling back to $fallbackName", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model $primaryName hit transient error; falling back to $fallbackName", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel, fallbackName) }
    }

    fun configure(languageMode: LanguageMode, modelOption: AiModelOption) {
        activeLanguageMode = languageMode
        preferredModel = modelOption
    }

    fun resetSession() {
        sessionHistory.clear()
    }

    suspend fun testConnection(): AiConnectionStatus {
        val start = System.currentTimeMillis()
        val primaryId = preferredModel.modelId
        val primaryLevel = if (preferredModel == AiModelOption.HYDROGEN) ThinkingLevel.LOW else ThinkingLevel.MINIMAL
        val primary = createDiagnosticModel(primaryId, primaryLevel)
        val fallback = createDiagnosticModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
        return try {
            val (usedModel, text) = runWithFallback(
                primaryModel = primary,
                fallbackModel = fallback,
                primaryName = primaryId,
                fallbackName = "gemini-3.5-flash-lite"
            ) { model, name ->
                val resp = model.generateContent("Reply with exactly: Aether online")
                name to resp.text.orEmpty().trim()
            }
            val elapsed = System.currentTimeMillis() - start
            if (text.isBlank()) {
                AiConnectionStatus.Failed("Model returned an empty response.")
            } else {
                AiConnectionStatus.Connected(usedModel, elapsed, text)
            }
        } catch (e: TimeoutCancellationException) {
            AiConnectionStatus.Failed("Connection timed out. Check your internet connection and retry.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini connection test failed", e)
            AiConnectionStatus.Failed(e.localizedMessage ?: "Connection failed.")
        }
    }

    suspend fun runTurn(
        userUtterance: String,
        confirmSensitiveActions: Boolean,
        callbacks: AgentCallbacks
    ): AgentTurnResult {
        val caps = actionExecutor.inspectCapabilities()
        val primaryId = preferredModel.modelId
        val primaryLevel = if (preferredModel == AiModelOption.HYDROGEN) ThinkingLevel.LOW else ThinkingLevel.MINIMAL
        val primaryModel = createAgentModel(primaryId, primaryLevel, activeLanguageMode)
        val fallbackModel = createAgentModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, activeLanguageMode)

        val contextNote = buildString {
            append("[Device state: ")
            append("Accessibility=${if (caps.accessibilityConnected) "ON" else "OFF"}, ")
            append("Notifications=${if (caps.notificationListenerConnected) "ON" else "OFF"}, ")
            append("Contacts=${if (caps.contactsGranted) "ON" else "OFF"}, ")
            append("CallPhone=${if (caps.callPhoneGranted) "ON" else "OFF"}, ")
            append("WriteSettings=${if (caps.writeSettingsGranted) "ON" else "OFF"}")
            if (!caps.activePackage.isNullOrBlank()) {
                append(", ActiveApp=${caps.activePackage}")
            }
            append("]\n")
            append(userUtterance.trim())
        }

        val workingHistory = sessionHistory.toMutableList()
        var currentInput: Content = content("user") { text(contextNote) }
        var executedTools = 0
        var usedModelName = primaryId
        var finalReply = ""

        for (step in 1..MAX_AGENT_STEPS) {
            currentCoroutineContext().ensureActive()
            callbacks.onThinking(
                if (step == 1) "Understanding your command…" else "Planning next step ($step)…"
            )

            val (modelName, response) = runWithFallback(
                primaryModel = primaryModel,
                fallbackModel = fallbackModel,
                primaryName = primaryId,
                fallbackName = "gemini-3.5-flash-lite"
            ) { model, name ->
                val chat = model.startChat(history = workingHistory.toList())
                val resp: GenerateContentResponse = chat.sendMessage(currentInput)
                name to resp
            }
            usedModelName = modelName

            // Persist user/tool turn that produced this response
            workingHistory.add(currentInput)

            val modelContent = response.candidates.firstOrNull()?.content
            if (modelContent != null) {
                workingHistory.add(modelContent)
            }

            val functionCalls = response.functionCalls
            if (functionCalls.isEmpty()) {
                finalReply = response.text?.trim().orEmpty()
                if (finalReply.isNotEmpty()) {
                    callbacks.onPartialText(finalReply)
                }
                break
            }

            // Execute each requested tool call sequentially so actions verify cleanly.
            val responseParts = mutableListOf<FunctionResponsePart>()
            for ((idx, call) in functionCalls.withIndex()) {
                currentCoroutineContext().ensureActive()
                val stepId = "${System.currentTimeMillis()}_${step}_$idx"
                val argMap = call.args.mapValues { (_, v) -> jsonElementToString(v) }
                callbacks.onToolStarted(stepId, call.name, argMap)

                var deniedByUser = false
                val result = if (confirmSensitiveActions && AetherToolRegistry.isSensitive(call.name)) {
                    val approved = callbacks.onRequestConfirmation(call.name, argMap)
                    if (!approved) {
                        deniedByUser = true
                        ToolExecutionResult(false, "User cancelled sensitive action '${call.name}'.")
                    } else {
                        executedTools++
                        actionExecutor.execute(call.name, argMap)
                    }
                } else {
                    executedTools++
                    actionExecutor.execute(call.name, argMap)
                }

                callbacks.onToolFinished(stepId, call.name, result, deniedByUser)

                // Small settle pause after launching an app or tapping before next inspection.
                if (result.success && call.name in setOf("open_app", "search_youtube", "tap_screen_element", "scroll_screen")) {
                    delay(750L)
                }

                val responseJson = JsonObject(
                    mapOf(
                        "success" to JsonPrimitive(result.success),
                        "message" to JsonPrimitive(result.message)
                    )
                )
                responseParts.add(FunctionResponsePart(call.name, responseJson))
            }

            currentInput = content("function") {
                responseParts.forEach { part(it) }
            }
        }

        if (finalReply.isBlank()) {
            finalReply = if (executedTools > 0) {
                "Done. Completed $executedTools action${if (executedTools == 1) "" else "s"}."
            } else {
                "I couldn't produce a response for that command. Please try again."
            }
        }

        // Trim session history to keep latency fast and bounded across long conversations.
        sessionHistory.clear()
        val keepStart = (workingHistory.size - 24).coerceAtLeast(0)
        // Ensure trimmed history starts on a user turn.
        var startIdx = keepStart
        while (startIdx < workingHistory.size && workingHistory[startIdx].role != "user") {
            startIdx++
        }
        if (startIdx < workingHistory.size) {
            sessionHistory.addAll(workingHistory.subList(startIdx, workingHistory.size))
        }

        return AgentTurnResult(
            replyText = finalReply,
            executedToolCount = executedTools,
            modelUsed = usedModelName
        )
    }

    private fun jsonElementToString(element: JsonElement): String =
        when (element) {
            is JsonPrimitive -> element.contentOrNull ?: element.toString()
            else -> element.toString()
        }
}
