package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.configureAppCheck
import com.example.ui.AetherViewModel
import com.example.ui.components.SensitiveActionDialog
import com.example.ui.screens.ActivityScreen
import com.example.ui.screens.AssistantScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AetherTheme

private enum class AetherDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    ASSISTANT(R.string.nav_assistant, Icons.Rounded.Mic, Icons.Outlined.Mic, "nav_assistant"),
    ACTIVITY(R.string.nav_activity, Icons.Rounded.History, Icons.Outlined.History, "nav_activity"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE any UI or ViewModel init.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            AetherTheme {
                AetherApp()
            }
        }
    }
}

@Composable
private fun AetherApp(viewModel: AetherViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentTab by rememberSaveable { mutableStateOf(AetherDestination.ASSISTANT) }

    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val liveTranscript by viewModel.liveTranscript.collectAsStateWithLifecycle()
    val latestResponse by viewModel.latestResponse.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val rmsLevel by viewModel.rmsLevel.collectAsStateWithLifecycle()
    val executionSteps by viewModel.executionSteps.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val activeModelUsed by viewModel.activeModelUsed.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val actionLogs by viewModel.actionLogs.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()

    // Refresh real permission/service statuses every time user returns from Android Settings.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshCapabilities()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshCapabilities()
        if (granted && currentTab == AetherDestination.ASSISTANT) {
            viewModel.startListeningSession()
        }
    }

    val genericPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshCapabilities()
    }

    // Back navigation from secondary tabs returns to Assistant home cleanly.
    BackHandler(enabled = currentTab != AetherDestination.ASSISTANT) {
        currentTab = AetherDestination.ASSISTANT
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        AetherDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        AetherDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        AetherDestination.ASSISTANT -> AssistantScreen(
                            phase = phase,
                            statusMessage = statusMessage,
                            liveTranscript = liveTranscript,
                            latestResponse = latestResponse,
                            errorMessage = errorMessage,
                            isMuted = isMuted,
                            rmsLevel = rmsLevel,
                            executionSteps = executionSteps,
                            capabilities = capabilities,
                            activeModelUsed = activeModelUsed,
                            onOrbTapped = viewModel::onOrbTapped,
                            onToggleMute = viewModel::toggleMute,
                            onEmergencyStop = viewModel::emergencyStop,
                            onResetSession = viewModel::clearSession,
                            onSubmitTextCommand = { viewModel.handleUserCommand(it, fromVoice = false) },
                            onOpenSettings = { currentTab = AetherDestination.SETTINGS },
                            onRequestMicPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        )

                        AetherDestination.ACTIVITY -> ActivityScreen(
                            actionLogs = actionLogs,
                            notes = notes,
                            reminders = reminders,
                            onClearLogs = viewModel::clearLogs,
                            onDeleteNote = viewModel::deleteNote,
                            onToggleReminderDone = viewModel::toggleReminderDone,
                            onDeleteReminder = viewModel::deleteReminder
                        )

                        AetherDestination.SETTINGS -> SettingsScreen(
                            settings = settings,
                            capabilities = capabilities,
                            connectionStatus = connectionStatus,
                            onLanguageChange = viewModel::setLanguageMode,
                            onContinuousChange = viewModel::setContinuousListening,
                            onWakePhraseChange = viewModel::setWakePhraseEnabled,
                            onTtsChange = viewModel::setTtsEnabled,
                            onSpeechRateChange = viewModel::setTtsSpeechRate,
                            onConfirmSensitiveChange = viewModel::setConfirmSensitiveActions,
                            onModelChange = viewModel::setPreferredModel,
                            onForegroundServiceChange = viewModel::setForegroundServiceEnabled,
                            onTestGeminiConnection = viewModel::testGeminiConnection,
                            onResetConversation = viewModel::clearSession,
                            onRequestMic = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onRequestContacts = { genericPermissionLauncher.launch(Manifest.permission.READ_CONTACTS) },
                            onRequestCallPhone = { genericPermissionLauncher.launch(Manifest.permission.CALL_PHONE) },
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    genericPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            onOpenAccessibilitySettings = {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            },
                            onOpenNotificationListenerSettings = {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            },
                            onOpenWriteSettings = {
                                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            }
                        )
                    }
                }
            }
        }
    }

    pendingConfirmation?.let { confirmation ->
        SensitiveActionDialog(
            confirmation = confirmation,
            onApprove = { viewModel.respondToConfirmation(true) },
            onDeny = { viewModel.respondToConfirmation(false) }
        )
    }
}
