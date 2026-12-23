package com.example.ai

import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.Tool

object AetherToolRegistry {

    private val sensitiveTools = setOf(
        "call_contact",
        "send_whatsapp_message",
        "compose_sms",
        "lock_screen"
    )

    fun isSensitive(toolName: String): Boolean = toolName in sensitiveTools

    fun displayTitle(toolName: String): String = when (toolName) {
        "open_app" -> "Open App"
        "open_settings" -> "Open Settings"
        "go_home" -> "Go Home"
        "press_back" -> "Navigate Back"
        "open_recents" -> "Open Recents"
        "lock_screen" -> "Lock Screen"
        "set_volume" -> "Adjust Volume"
        "set_brightness" -> "Adjust Brightness"
        "toggle_flashlight" -> "Toggle Flashlight"
        "get_battery_status" -> "Check Battery"
        "get_connectivity_status" -> "Check Connectivity"
        "search_contacts" -> "Search Contacts"
        "call_contact" -> "Call Contact"
        "send_whatsapp_message" -> "WhatsApp Message"
        "compose_sms" -> "Compose SMS"
        "read_notifications" -> "Read Notifications"
        "search_google" -> "Google Search"
        "search_youtube" -> "YouTube Search"
        "open_url" -> "Open Webpage"
        "fetch_webpage_text" -> "Read Webpage"
        "create_note" -> "Create Note"
        "list_notes" -> "View Notes"
        "set_reminder" -> "Set Reminder"
        "list_reminders" -> "View Reminders"
        "read_screen" -> "Read Screen"
        "tap_screen_element" -> "Tap Element"
        "type_on_screen" -> "Enter Text"
        "scroll_screen" -> "Scroll Screen"
        else -> toolName.replace('_', ' ')
    }

    fun confirmationSummary(toolName: String, args: Map<String, String>): String = when (toolName) {
        "call_contact" -> "Place a phone call to ${args["target"].orEmpty()}?"
        "send_whatsapp_message" -> "Open WhatsApp and prepare a message to ${args["recipient"].orEmpty()}: \"${args["message"].orEmpty()}\"?"
        "compose_sms" -> "Compose an SMS to ${args["recipient"].orEmpty()}: \"${args["message"].orEmpty()}\"?"
        "lock_screen" -> "Lock the device screen now?"
        else -> "Allow Aether to execute ${displayTitle(toolName)}?"
    }

    val tools: List<Tool> = listOf(
        Tool.functionDeclarations(
            listOf(
                FunctionDeclaration(
                    name = "open_app",
                    description = "Launch an installed Android app such as WhatsApp, Instagram, YouTube, Chrome, Spotify, Maps, Gmail, Messages, Phone, or any installed app by name.",
                    parameters = mapOf(
                        "app_name" to Schema.string("Name of the app to open (e.g., YouTube, WhatsApp, Chrome)")
                    )
                ),
                FunctionDeclaration(
                    name = "open_settings",
                    description = "Open Android system settings screen or a specific section.",
                    parameters = mapOf(
                        "section" to Schema.string("Section: main, wifi, bluetooth, display, sound, battery, accessibility, apps, notifications, write_settings")
                    )
                ),
                FunctionDeclaration(
                    name = "go_home",
                    description = "Return to the Android home screen.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "press_back",
                    description = "Press the Android Back navigation button using Accessibility Service.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "open_recents",
                    description = "Open the Android recent apps switcher.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "lock_screen",
                    description = "Lock the device screen (requires Accessibility Service on Android 9+).",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "set_volume",
                    description = "Adjust device audio volume for media, ring, alarm, notification, or call.",
                    parameters = mapOf(
                        "stream" to Schema.string("Stream type: media, ring, alarm, notification, call"),
                        "level_percent" to Schema.string("Target volume 0 to 100 as string"),
                        "direction" to Schema.string("Optional relative change: up, down, mute, max")
                    ),
                    optionalParameters = listOf("level_percent", "direction")
                ),
                FunctionDeclaration(
                    name = "set_brightness",
                    description = "Set screen brightness percentage (5 to 100). Requires Modify System Settings permission.",
                    parameters = mapOf(
                        "level_percent" to Schema.string("Brightness percentage between 5 and 100")
                    )
                ),
                FunctionDeclaration(
                    name = "toggle_flashlight",
                    description = "Turn the device camera flashlight/torch on, off, or toggle.",
                    parameters = mapOf(
                        "state" to Schema.string("on, off, or toggle")
                    )
                ),
                FunctionDeclaration(
                    name = "get_battery_status",
                    description = "Check real current battery level and charging state.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "get_connectivity_status",
                    description = "Check real Wi-Fi / Mobile data internet connectivity status.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "search_contacts",
                    description = "Search the user's Android contacts by name.",
                    parameters = mapOf(
                        "query" to Schema.string("Contact name or partial name to search")
                    )
                ),
                FunctionDeclaration(
                    name = "call_contact",
                    description = "Call a contact by name or phone number. Sensitive action.",
                    parameters = mapOf(
                        "target" to Schema.string("Contact name or phone number")
                    )
                ),
                FunctionDeclaration(
                    name = "send_whatsapp_message",
                    description = "Open WhatsApp with a drafted message to a contact or phone number. Sensitive action.",
                    parameters = mapOf(
                        "recipient" to Schema.string("Contact name or phone number"),
                        "message" to Schema.string("Message text to draft")
                    )
                ),
                FunctionDeclaration(
                    name = "compose_sms",
                    description = "Open SMS composer with a drafted message to a recipient. Sensitive action.",
                    parameters = mapOf(
                        "recipient" to Schema.string("Contact name or phone number"),
                        "message" to Schema.string("SMS text body")
                    )
                ),
                FunctionDeclaration(
                    name = "read_notifications",
                    description = "Read currently active device notifications (requires Notification Access).",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "search_google",
                    description = "Open a Google web search query in the browser.",
                    parameters = mapOf(
                        "query" to Schema.string("Search query text")
                    )
                ),
                FunctionDeclaration(
                    name = "search_youtube",
                    description = "Open YouTube and search directly for a video query.",
                    parameters = mapOf(
                        "query" to Schema.string("YouTube search query")
                    )
                ),
                FunctionDeclaration(
                    name = "open_url",
                    description = "Open a specific URL in the browser.",
                    parameters = mapOf(
                        "url" to Schema.string("URL to open")
                    )
                ),
                FunctionDeclaration(
                    name = "fetch_webpage_text",
                    description = "Fetch readable text from a webpage URL so you can read and summarize it.",
                    parameters = mapOf(
                        "url" to Schema.string("HTTPS webpage URL to read")
                    )
                ),
                FunctionDeclaration(
                    name = "create_note",
                    description = "Save a local note inside Aether.",
                    parameters = mapOf(
                        "title" to Schema.string("Short title for the note"),
                        "content" to Schema.string("Body text of the note")
                    )
                ),
                FunctionDeclaration(
                    name = "list_notes",
                    description = "Retrieve saved notes from Aether.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "set_reminder",
                    description = "Save a reminder in Aether and optionally set a device alarm when hour/minute are specified.",
                    parameters = mapOf(
                        "title" to Schema.string("Reminder description"),
                        "time_label" to Schema.string("Readable time label like '7:30 AM' or 'Tomorrow morning'"),
                        "hour" to Schema.string("Optional 24-hour value 0-23 to set an alarm"),
                        "minute" to Schema.string("Optional minute value 0-59")
                    ),
                    optionalParameters = listOf("hour", "minute")
                ),
                FunctionDeclaration(
                    name = "list_reminders",
                    description = "Retrieve active reminders saved in Aether.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "read_screen",
                    description = "Inspect what is currently visible on the phone screen (buttons, menus, text fields, labels) using Accessibility Service. Use before tapping or to verify an action completed.",
                    parameters = emptyMap()
                ),
                FunctionDeclaration(
                    name = "tap_screen_element",
                    description = "Tap a visible button, video result, menu item, or link by its visible text or description using Accessibility Service.",
                    parameters = mapOf(
                        "target" to Schema.string("Visible text, content description, or view id keyword"),
                        "occurrence_index" to Schema.string("Optional 0-based match index (e.g., 1 for second result)")
                    ),
                    optionalParameters = listOf("occurrence_index")
                ),
                FunctionDeclaration(
                    name = "type_on_screen",
                    description = "Enter text into an input field on the active screen using Accessibility Service.",
                    parameters = mapOf(
                        "text" to Schema.string("Text to type"),
                        "target_hint" to Schema.string("Optional hint or label of the target input field"),
                        "submit" to Schema.string("true to press IME enter/search after typing, else false")
                    ),
                    optionalParameters = listOf("target_hint", "submit")
                ),
                FunctionDeclaration(
                    name = "scroll_screen",
                    description = "Scroll the current screen up or down using Accessibility Service.",
                    parameters = mapOf(
                        "direction" to Schema.string("up or down")
                    )
                )
            )
        )
    )
}
