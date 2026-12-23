package com.example.automation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.core.DeviceCapabilities
import com.example.core.ToolExecutionResult
import com.example.data.AetherRepository
import com.example.service.AetherAccessibilityService
import com.example.service.AetherNotificationListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class DeviceActionExecutor(
    private val context: Context,
    private val repository: AetherRepository
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private var torchEnabled = false

    private val commonAppPackages = mapOf(
        "whatsapp" to "com.whatsapp",
        "instagram" to "com.instagram.android",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "browser" to "com.android.chrome",
        "spotify" to "com.spotify.music",
        "maps" to "com.google.android.apps.maps",
        "google maps" to "com.google.android.apps.maps",
        "gmail" to "com.google.android.gm",
        "messages" to "com.google.android.apps.messaging",
        "sms" to "com.google.android.apps.messaging",
        "phone" to "com.google.android.dialer",
        "dialer" to "com.google.android.dialer"
    )

    fun inspectCapabilities(): DeviceCapabilities {
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val contacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        val callPhone = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val postNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val writeSettings = Settings.System.canWrite(context)
        val hasFlash = findTorchCameraId() != null

        return DeviceCapabilities(
            micGranted = mic,
            contactsGranted = contacts,
            callPhoneGranted = callPhone,
            notificationsPermissionGranted = postNotif,
            accessibilityConnected = AetherAccessibilityService.isConnected(),
            notificationListenerConnected = AetherNotificationListenerService.connected.value,
            writeSettingsGranted = writeSettings,
            cameraFlashAvailable = hasFlash,
            activePackage = AetherAccessibilityService.activePackage.value
        )
    }

    suspend fun execute(name: String, args: Map<String, String>): ToolExecutionResult =
        withContext(Dispatchers.IO) {
            try {
                when (name) {
                    "open_app" -> openApp(args["app_name"].orEmpty())
                    "open_settings" -> openSettings(args["section"].orEmpty())
                    "go_home" -> performGlobalAction("home")
                    "press_back" -> performGlobalAction("back")
                    "open_recents" -> performGlobalAction("recents")
                    "lock_screen" -> performGlobalAction("lock_screen")
                    "set_volume" -> setVolume(
                        stream = args["stream"].orEmpty(),
                        levelPercent = args["level_percent"]?.toIntOrNull(),
                        direction = args["direction"].orEmpty()
                    )
                    "set_brightness" -> setBrightness(args["level_percent"]?.toIntOrNull() ?: 50)
                    "toggle_flashlight" -> toggleFlashlight(args["state"].orEmpty())
                    "get_battery_status" -> getBatteryStatus()
                    "get_connectivity_status" -> getConnectivityStatus()
                    "search_contacts" -> searchContacts(args["query"].orEmpty())
                    "call_contact" -> callContact(args["target"].orEmpty())
                    "send_whatsapp_message" -> sendWhatsAppMessage(
                        phoneOrName = args["recipient"].orEmpty(),
                        message = args["message"].orEmpty()
                    )
                    "compose_sms" -> composeSms(
                        recipient = args["recipient"].orEmpty(),
                        message = args["message"].orEmpty()
                    )
                    "read_notifications" -> readNotifications()
                    "search_google" -> searchGoogle(args["query"].orEmpty())
                    "search_youtube" -> searchYouTube(args["query"].orEmpty())
                    "open_url" -> openUrl(args["url"].orEmpty())
                    "fetch_webpage_text" -> fetchWebpageText(args["url"].orEmpty())
                    "create_note" -> createNote(
                        title = args["title"].orEmpty(),
                        content = args["content"].orEmpty()
                    )
                    "list_notes" -> listNotes()
                    "set_reminder" -> setReminder(
                        title = args["title"].orEmpty(),
                        timeLabel = args["time_label"].orEmpty(),
                        hour = args["hour"]?.toIntOrNull(),
                        minute = args["minute"]?.toIntOrNull()
                    )
                    "list_reminders" -> listReminders()
                    "read_screen" -> readScreen()
                    "tap_screen_element" -> tapScreenElement(
                        target = args["target"].orEmpty(),
                        occurrenceIndex = args["occurrence_index"]?.toIntOrNull() ?: 0
                    )
                    "type_on_screen" -> typeOnScreen(
                        text = args["text"].orEmpty(),
                        targetHint = args["target_hint"],
                        submit = args["submit"].equals("true", ignoreCase = true)
                    )
                    "scroll_screen" -> scrollScreen(args["direction"].orEmpty().ifBlank { "down" })
                    else -> ToolExecutionResult(false, "Unknown tool '$name'.")
                }
            } catch (e: SecurityException) {
                ToolExecutionResult(false, "Permission required for '$name': ${e.localizedMessage}")
            } catch (e: Exception) {
                ToolExecutionResult(false, "Failed to run '$name': ${e.localizedMessage ?: "unexpected error"}")
            }
        }

    private fun openApp(rawName: String): ToolExecutionResult {
        val query = rawName.trim().lowercase()
        if (query.isEmpty()) return ToolExecutionResult(false, "App name cannot be empty.")

        if (query == "settings" || query == "system settings") {
            return openSettings("main")
        }

        val pm = context.packageManager
        // 1. Direct alias lookup
        val knownPkg = commonAppPackages[query]
        if (knownPkg != null) {
            val launch = pm.getLaunchIntentForPackage(knownPkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                return ToolExecutionResult(
                    true,
                    "Opened $rawName ($knownPkg).",
                    mapOf("package" to knownPkg)
                )
            }
        }

        // 2. Query launchable apps visible to this app
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveList = pm.queryIntentActivities(mainIntent, 0)
        val matched = resolveList.firstOrNull { info ->
            val label = info.loadLabel(pm)?.toString()?.lowercase().orEmpty()
            label == query
        } ?: resolveList.firstOrNull { info ->
            val label = info.loadLabel(pm)?.toString()?.lowercase().orEmpty()
            val pkg = info.activityInfo.packageName.lowercase()
            label.contains(query) || pkg.contains(query)
        }

        if (matched != null) {
            val pkg = matched.activityInfo.packageName
            val label = matched.loadLabel(pm)?.toString() ?: rawName
            val intent = pm.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return ToolExecutionResult(true, "Opened $label.", mapOf("package" to pkg))
            }
        }

        return ToolExecutionResult(
            false,
            "Could not find installed app '$rawName'. Make sure it is installed on this device."
        )
    }

    private fun openSettings(section: String): ToolExecutionResult {
        val action = when (section.lowercase().trim()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "audio", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
            "notifications" -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            "write_settings" -> Settings.ACTION_MANAGE_WRITE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply {
            if (action == Settings.ACTION_MANAGE_WRITE_SETTINGS) {
                data = Uri.parse("package:${context.packageName}")
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ToolExecutionResult(true, "Opened Android ${section.ifBlank { "system" }} settings.")
    }

    private fun performGlobalAction(action: String): ToolExecutionResult {
        val svc = AetherAccessibilityService.instance.value
        if (svc == null) {
            if (action == "home") {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(homeIntent)
                return ToolExecutionResult(true, "Navigated to the home screen.")
            }
            return ToolExecutionResult(
                false,
                "Aether Screen Operator (Accessibility Service) is not enabled. Enable it in Settings → Accessibility to perform '$action'."
            )
        }
        val (ok, msg) = svc.performGlobal(action)
        return ToolExecutionResult(ok, msg)
    }

    private fun setVolume(stream: String, levelPercent: Int?, direction: String): ToolExecutionResult {
        val audioManager = context.getSystemService(AudioManager::class.java)
            ?: return ToolExecutionResult(false, "Audio service unavailable.")
        val streamType = when (stream.lowercase()) {
            "ring", "ringer" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "notification", "notifications" -> AudioManager.STREAM_NOTIFICATION
            "call", "voice" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val streamLabel = when (streamType) {
            AudioManager.STREAM_RING -> "ring"
            AudioManager.STREAM_ALARM -> "alarm"
            AudioManager.STREAM_NOTIFICATION -> "notification"
            AudioManager.STREAM_VOICE_CALL -> "call"
            else -> "media"
        }
        val max = audioManager.getStreamMaxVolume(streamType).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(streamType)
        val newVol = when {
            direction.equals("mute", true) -> 0
            direction.equals("up", true) -> (current + (max * 0.2f).toInt().coerceAtLeast(1)).coerceAtMost(max)
            direction.equals("down", true) -> (current - (max * 0.2f).toInt().coerceAtLeast(1)).coerceAtLeast(0)
            direction.equals("max", true) -> max
            levelPercent != null -> ((levelPercent.coerceIn(0, 100) / 100f) * max).toInt().coerceIn(0, max)
            else -> current
        }
        audioManager.setStreamVolume(streamType, newVol, AudioManager.FLAG_SHOW_UI)
        val pct = ((newVol.toFloat() / max) * 100).toInt()
        return ToolExecutionResult(true, "Set $streamLabel volume to $pct% ($newVol/$max).")
    }

    private fun setBrightness(levelPercent: Int): ToolExecutionResult {
        if (!Settings.System.canWrite(context)) {
            return ToolExecutionResult(
                false,
                "Modify System Settings permission is required to change brightness. Open Settings → Permissions to grant it."
            )
        }
        val clamped = levelPercent.coerceIn(5, 100)
        val value = ((clamped / 100f) * 255).toInt().coerceIn(12, 255)
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
        return ToolExecutionResult(true, "Set screen brightness to $clamped%.")
    }

    private fun findTorchCameraId(): String? {
        val cm = context.getSystemService(CameraManager::class.java) ?: return null
        return try {
            cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun toggleFlashlight(state: String): ToolExecutionResult {
        val cm = context.getSystemService(CameraManager::class.java)
            ?: return ToolExecutionResult(false, "Camera service unavailable.")
        val id = findTorchCameraId()
            ?: return ToolExecutionResult(false, "This device does not report a flashlight/torch.")
        val targetOn = when (state.lowercase().trim()) {
            "on", "enable", "true" -> true
            "off", "disable", "false" -> false
            else -> !torchEnabled
        }
        cm.setTorchMode(id, targetOn)
        torchEnabled = targetOn
        return ToolExecutionResult(true, "Flashlight turned ${if (targetOn) "ON" else "OFF"}.")
    }

    private fun getBatteryStatus(): ToolExecutionResult {
        val bm = context.getSystemService(BatteryManager::class.java)
            ?: return ToolExecutionResult(false, "Battery service unavailable.")
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        val summary = "Battery is at $pct% and ${if (charging) "currently charging" else "not charging"}."
        return ToolExecutionResult(true, summary, mapOf("percent" to pct, "charging" to charging))
    }

    @SuppressLint("MissingPermission")
    private fun getConnectivityStatus(): ToolExecutionResult {
        val cm = context.getSystemService(ConnectivityManager::class.java)
            ?: return ToolExecutionResult(false, "Connectivity service unavailable.")
        val network = cm.activeNetwork
        val caps = network?.let { cm.getNetworkCapabilities(it) }
        if (caps == null) {
            return ToolExecutionResult(true, "Device is currently offline (no active internet connection).")
        }
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Active Network"
        }
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val status = "Connected via $transport (${if (validated) "internet verified" else "limited/no internet"})."
        return ToolExecutionResult(true, status, mapOf("transport" to transport, "validated" to validated))
    }

    private fun lookupContactsInternal(query: String): List<Pair<String, String>> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        val results = mutableListOf<Pair<String, String>>()
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%${query.trim()}%")
        context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && results.size < 8) {
                val n = cursor.getString(nameIdx).orEmpty()
                val p = cursor.getString(numIdx).orEmpty()
                if (n.isNotBlank() && p.isNotBlank()) {
                    results.add(n to p)
                }
            }
        }
        return results
    }

    private fun searchContacts(query: String): ToolExecutionResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return ToolExecutionResult(false, "Contacts permission is not granted. Enable it in Settings → Permissions.")
        }
        val matches = lookupContactsInternal(query)
        if (matches.isEmpty()) {
            return ToolExecutionResult(true, "No contacts found matching '$query'.")
        }
        val text = matches.joinToString("\n") { (n, p) -> "• $n: $p" }
        return ToolExecutionResult(true, "Found ${matches.size} contact(s):\n$text")
    }

    private fun resolvePhoneNumber(target: String): Pair<String, String>? {
        val cleaned = target.trim()
        if (cleaned.any { it.isDigit() } && cleaned.count { it.isDigit() } >= 6) {
            return cleaned to cleaned
        }
        val matches = lookupContactsInternal(cleaned)
        return matches.firstOrNull()
    }

    private fun callContact(target: String): ToolExecutionResult {
        val resolved = resolvePhoneNumber(target)
        val phone = resolved?.second
            ?: return ToolExecutionResult(
                false,
                "Could not resolve phone number for '$target'. Grant Contacts permission or provide a phone number."
            )
        val displayName = resolved.first
        val hasCallPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        val intent = Intent(
            if (hasCallPermission) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            Uri.parse("tel:${Uri.encode(phone)}")
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
        return if (hasCallPermission) {
            ToolExecutionResult(true, "Calling $displayName ($phone).")
        } else {
            ToolExecutionResult(true, "Opened dialer with $displayName ($phone). Tap call or grant Call Phone permission for direct dialing.")
        }
    }

    private fun sendWhatsAppMessage(phoneOrName: String, message: String): ToolExecutionResult {
        val resolved = resolvePhoneNumber(phoneOrName)
        val encodedMsg = URLEncoder.encode(message, "UTF-8")
        val intent = if (resolved != null) {
            val digitsOnly = resolved.second.replace(Regex("[^0-9+]"), "")
            Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digitsOnly?text=$encodedMsg")).apply {
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                setPackage("com.whatsapp")
                putExtra(Intent.EXTRA_TEXT, message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            context.startActivity(intent)
            ToolExecutionResult(
                true,
                "Opened WhatsApp chat${resolved?.let { " with ${it.first}" } ?: ""} with drafted message: \"$message\"."
            )
        } catch (_: Exception) {
            ToolExecutionResult(false, "WhatsApp is not installed or could not handle this message intent.")
        }
    }

    private fun composeSms(recipient: String, message: String): ToolExecutionResult {
        val resolved = resolvePhoneNumber(recipient)
        val targetNumber = resolved?.second ?: recipient.filter { it.isDigit() || it == '+' }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(targetNumber)}")).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ToolExecutionResult(
            true,
            "Opened SMS composer for ${resolved?.first ?: targetNumber} with drafted message."
        )
    }

    private fun readNotifications(): ToolExecutionResult {
        if (!AetherNotificationListenerService.connected.value) {
            return ToolExecutionResult(
                false,
                "Notification Access is not enabled. Enable 'Aether Notification Reader' in Settings → Permissions."
            )
        }
        val list = AetherNotificationListenerService.notifications.value
        if (list.isEmpty()) {
            return ToolExecutionResult(true, "You have no active notifications right now.")
        }
        val formatted = list.take(10).joinToString("\n") { n ->
            val app = n.appPackage.substringAfterLast(".")
            "• [$app] ${n.title}: ${n.text}"
        }
        return ToolExecutionResult(true, "Active notifications (${list.size}):\n$formatted")
    }

    private fun searchGoogle(query: String): ToolExecutionResult {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://www.google.com/search?q=$encoded"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ToolExecutionResult(true, "Opened Google search for '$query'.")
    }

    private fun searchYouTube(query: String): ToolExecutionResult {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://www.youtube.com/results?search_query=$encoded"
        val ytIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(ytIntent)
            ToolExecutionResult(true, "Opened YouTube search for '$query'.")
        } catch (_: Exception) {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(browserIntent)
            ToolExecutionResult(true, "Opened YouTube search in browser for '$query'.")
        }
    }

    private fun openUrl(rawUrl: String): ToolExecutionResult {
        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            rawUrl
        } else {
            "https://$rawUrl"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ToolExecutionResult(true, "Opened $normalized.")
    }

    private fun fetchWebpageText(rawUrl: String): ToolExecutionResult {
        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            rawUrl
        } else {
            "https://$rawUrl"
        }
        val request = Request.Builder()
            .url(normalized)
            .header("User-Agent", "Mozilla/5.0 (Android) AetherAssistant/1.0")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                return ToolExecutionResult(false, "Failed to fetch webpage (HTTP ${response.code}).")
            }
            val html = response.body?.string().orEmpty()
            val cleaned = html
                .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                .replace(Regex("(?is)<[^>]+>"), " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(4500)
            return if (cleaned.isNotBlank()) {
                ToolExecutionResult(true, cleaned)
            } else {
                ToolExecutionResult(false, "Webpage returned no readable text.")
            }
        }
    }

    private suspend fun createNote(title: String, content: String): ToolExecutionResult {
        val safeTitle = title.ifBlank { "Quick Note" }
        if (content.isBlank()) return ToolExecutionResult(false, "Note content cannot be empty.")
        val id = repository.addNote(safeTitle, content)
        return ToolExecutionResult(true, "Saved note '$safeTitle' (#$id).")
    }

    private suspend fun listNotes(): ToolExecutionResult {
        val notes = repository.getRecentNotes(12)
        if (notes.isEmpty()) return ToolExecutionResult(true, "You have no saved notes yet.")
        val summary = notes.joinToString("\n") { "• ${it.title}: ${it.content}" }
        return ToolExecutionResult(true, "Saved notes (${notes.size}):\n$summary")
    }

    private suspend fun setReminder(
        title: String,
        timeLabel: String,
        hour: Int?,
        minute: Int?
    ): ToolExecutionResult {
        val safeTitle = title.ifBlank { "Reminder" }
        val label = timeLabel.ifBlank {
            if (hour != null) String.format("%02d:%02d", hour.coerceIn(0, 23), (minute ?: 0).coerceIn(0, 59))
            else "Upcoming"
        }
        repository.addReminder(safeTitle, label, null)

        var alarmOpened = false
        if (hour != null && hour in 0..23) {
            try {
                val alarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_MESSAGE, safeTitle)
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, (minute ?: 0).coerceIn(0, 59))
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(alarmIntent)
                alarmOpened = true
            } catch (_: Exception) {
                alarmOpened = false
            }
        }
        return ToolExecutionResult(
            true,
            if (alarmOpened) "Reminder '$safeTitle' saved and system alarm set for $label."
            else "Reminder '$safeTitle' saved in Aether for $label."
        )
    }

    private suspend fun listReminders(): ToolExecutionResult {
        val reminders = repository.getActiveReminders(12)
        if (reminders.isEmpty()) return ToolExecutionResult(true, "You have no active reminders.")
        val summary = reminders.joinToString("\n") { "• ${it.title} (${it.scheduledLabel})" }
        return ToolExecutionResult(true, "Active reminders (${reminders.size}):\n$summary")
    }

    private fun readScreen(): ToolExecutionResult {
        val svc = AetherAccessibilityService.instance.value
            ?: return ToolExecutionResult(
                false,
                "Aether Screen Operator (Accessibility Service) is disabled. Ask the user to enable it in Settings → Permissions."
            )
        val snapshot = svc.readScreenSnapshot()
            ?: return ToolExecutionResult(false, "Unable to read the active window right now.")
        return ToolExecutionResult(true, snapshot.summaryText)
    }

    private fun tapScreenElement(target: String, occurrenceIndex: Int): ToolExecutionResult {
        val svc = AetherAccessibilityService.instance.value
            ?: return ToolExecutionResult(
                false,
                "Aether Screen Operator (Accessibility Service) is disabled. Enable it in Settings → Permissions to tap screen controls."
            )
        val (ok, msg) = svc.tapByText(target, occurrenceIndex)
        return ToolExecutionResult(ok, msg)
    }

    private fun typeOnScreen(text: String, targetHint: String?, submit: Boolean): ToolExecutionResult {
        val svc = AetherAccessibilityService.instance.value
            ?: return ToolExecutionResult(
                false,
                "Aether Screen Operator (Accessibility Service) is disabled. Enable it in Settings → Permissions to enter text on screen."
            )
        val (ok, msg) = svc.enterText(text, targetHint, submit)
        return ToolExecutionResult(ok, msg)
    }

    private fun scrollScreen(direction: String): ToolExecutionResult {
        val svc = AetherAccessibilityService.instance.value
            ?: return ToolExecutionResult(
                false,
                "Aether Screen Operator (Accessibility Service) is disabled. Enable it in Settings → Permissions to scroll."
            )
        val (ok, msg) = svc.scroll(direction)
        return ToolExecutionResult(ok, msg)
    }
}
